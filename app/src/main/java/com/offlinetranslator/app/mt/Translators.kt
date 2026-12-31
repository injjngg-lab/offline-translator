package com.offlinetranslator.app.mt

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import com.offlinetranslator.app.core.DeviceProfile
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.model.ModelPack
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 上下文：最近几轮对话，给大模型参考 */
data class Turn(
    val from: Lang, val source: String, val translation: String,
    /** 刚说过不久（对话里两分钟内）：快模型只带这样的前文，隔久了多半换了话题，硬带会把句子带偏（D-002N） */
    val fresh: Boolean = false,
)

/**
 * 拍照翻译（D-001P）给某一块额外加的东西：菜单页命中的菜名词表 [terms]（并进混元术语干预），
 * [menuHint] 时在上文最前面加一行 [MENU_HINT_ZH]。[menu]=菜单页：只给离线混元用、不走 VoxNexus 小模型（它不认术语表）。
 * 文档/合同页也带一个（[menu]=false、没有词表）：提示词和对话一样，只是挑模型时按“拍照”走（见 pick 的 photo）。
 */
data class PhotoExtras(val terms: List<Pair<String, String>>, val menuHint: Boolean, val menu: Boolean = true,
                       /** 第一遍：高质量档也用快模型（[OfflineTranslator.PHOTO_FAST]）；false=第二遍，按对话的规则挑（长段给 7B） */
                       val quick: Boolean = true) {
    /** 要不要改提示词（菜单页的词表/场景说明）；文档页不改 */
    val changesPrompt: Boolean get() = menu || menuHint || terms.isNotEmpty()
}

/** 拍照翻译几块一起翻的一块（[OfflineTranslator.translatePhotoBatch]）：原文、同页前几块（当上文）、菜单词表等 */
data class PhotoItem(val text: String, val history: List<Turn>, val extra: PhotoExtras)

/** 菜单场景说明（与 tests/ocr/menu_mt_eval.py 的 HINT_ZH 一致） */
const val MENU_HINT_ZH = "这是餐厅、咖啡馆、酒吧或按摩店价目表上的一项。"

/**
 * 译文是中文时把数字统一显示成阿拉伯数字（R87，用户 12-24“统一阿拉伯数字好看点”），规则见 [com.offlinetranslator.app.asr.ZhNumbers]。
 * 边出边显示的译文用 streamSafe：末尾没出完的数字先压着不送，已经显示的字不回头改；整句出完再统一一遍。
 */
internal object ZhOut {
    /** 译文收尾，各语言模块的 finishMt：中文数字统一写法（R87）；中文、日文译文里的半角标点换全角（D-001JP，[CjkPunct]）；
     *  D-001LO：老挝语译文里夹的泰文词/泰文符号换写成老挝文（朗读模型不认泰文，LoModule） */
    fun finish(to: Lang, text: String): String =
        com.offlinetranslator.app.lang.Langs.of(to).finishMt(text)

    /** 同上，再按设置里的“我的性别”“对方性别”改泰语句末礼貌词、越南语称呼（C1，[SpeakerGender]；都没填就不改）；
     *  原文句末有句号问号、译文丢了的补上（[EndPunct]，几段译文接起来才看得出断句） */
    fun finish(from: Lang, to: Lang, src: String, text: String, s: Settings): String =
        finish(to, EndPunct.fix(src, gendered(from, to, src, com.offlinetranslator.app.lang.Langs.of(to).afterMt(text, src, from), s), to))

    private fun gendered(from: Lang, to: Lang, src: String, text: String, s: Settings): String {
        val me = s.myGender; val other = s.partnerGender
        return if (SpeakerGender.active(from, to, me, other)) runCatching { SpeakerGender.apply(text, src, from, to, me, other) }.getOrDefault(text) else text
    }

    /** 流式显示也先改好，免得句末礼貌词出完才跳 */
    fun partial(from: Lang, to: Lang, src: String, s: Settings, onPartial: (String) -> Unit): (String) -> Unit {
        val p = partial(to, onPartial)
        if (!SpeakerGender.active(from, to, s.myGender, s.partnerGender)) return p
        return { cur -> p(gendered(from, to, src, cur, s)) }
    }

    fun partial(to: Lang, onPartial: (String) -> Unit): (String) -> Unit {
        if (to == Lang.JA) return { cur -> onPartial(CjkPunct.fix(to, cur)) }   // 草稿和定稿同一种标点，免得说完再跳
        if (to != Lang.ZH) return onPartial
        var last = ""
        return { cur ->
            val shown = CjkPunct.fix(to, runCatching { com.offlinetranslator.app.asr.ZhNumbers.streamSafe(cur) }.getOrDefault(cur))
            if (shown.isNotEmpty() && shown != last) { last = shown; onPartial(shown) }
        }
    }
}

/**
 * 翻译接口。translateStreaming 的 onPartial 收到的是“到目前为止的译文”（不断变长，不是增量），
 * 可直接显示，也可交给 SentenceChunker 切句边译边读；回调可能在任意后台线程上执行。
 */
interface Translator {
    /** 一次性翻译，返回完整译文 */
    suspend fun translate(text: String, from: Lang, to: Lang): String

    /** 流式翻译；默认实现退化为一次性翻译后回调一次 */
    suspend fun translateStreaming(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String {
        val result = translate(text, from, to)
        if (result.isNotEmpty()) onPartial(result)
        return result
    }
}

/**
 * 离线翻译：腾讯混元 Hy-MT3（与 Hy-MT2 同架构、同提示词），提示词按官方推荐写法。
 * 按当前档位加载：标准档 1.8B；高质量档 7B——加载前检查可用内存，内存不足、模型未下载或加载失败时
 * 退回 1.8B（若已下载），并通过 [onNotice] 给出可读提示。context 为 null 时（如部分测试）不做内存检查。
 */
class OfflineTranslator(
    private val models: ModelManager,
    private val settings: Settings,
    private val context: Context? = null,
    private val onNotice: (String) -> Unit = {},
) : Translator {
    private var handle = 0L
    private var loadedPath: String? = null
    /**
     * 高质量档用 7B 时，另外留着的标准模型（1.8B）：普通对话的短句交给它，快三四倍（见 [Settings.fastShortInHigh]）。
     * 只在大内存手机上加载；没加载时为 0。
     */
    private var fastHandle = 0L
    private var fastPath: String? = null
    /**
     * 7B 是否借了 [fastHandle] 的 1.8B 当投机解码草稿（只在贪心解码时起作用，输出和不投机逐字相同；
     * 现在 App 用 0.7 采样，挂上也不生效，改成贪心后自动提速）。放掉 1.8B 之前一定要先摘掉。
     */
    private var draftAttached = false
    /**
     * 老挝语专用翻译模型（[ModelCatalog.MT_LO]，小米 MiLMMT-46-4B，D-009L）：第一次要翻中↔老挝时加载。
     * 老挝→中一律用它，中→老挝在本来由 1.8B 翻时用它（见 [pick]）。没下载、内存紧张或加载失败时为 0，照旧用混元。
     */
    private var loHandle = 0L
    private var loPath: String? = null
    /**
     * 日→中快速档专用小模型（[ModelCatalog.MT_PLAMO]，PLaMo 3 Translate 0.8B，D-002JP）：第一次要翻 [ModelCatalog.PLAMO_DIRECTIONS] 的普通句时加载。
     * 没下载或加载失败时为 0，照旧用 VoxNexus（见 [plamoTranslate]）。
     */
    private var plamoHandle = 0L
    private var plamoPath: String? = null
    /**
     * 普通对话加速用的翻译小模型（[ModelCatalog.MT_VNX]，VoxNexus-MT-0.6B，D-010L）：本来由 1.8B 翻的普通句、
     * 方向在 [ModelCatalog.VNX_DIRECTIONS] 里时用它（快约 7 倍、分数持平）。没下载、CPU 不支持或加载失败时为 0。
     */
    /**
     * 最近一次 [translateStreaming] 里等模型加载（[ensureLoaded]，第一次或换档时要把模型读进来）用了多久、
     * 判断语境（[plan]，含打分小模型）用了多久，纳秒。“每句耗时”把它们从“首字”里分出来显示（D-005H：真机第一句首字 7.4 秒查原因用）
     */
    @Volatile var lastLoadNs = 0L
        private set
    @Volatile var lastJudgeNs = 0L
        private set
    private var vnxHandle = 0L
    private var vnxPath: String? = null
    /** 原版 VoxNexus（[ModelCatalog.MT_VNX_BASE]，普通句用） */
    private var vnxBaseHandle = 0L
    private var vnxBasePath: String? = null
    /** 最近一句（最后一段）实际用的模型名，给“每句耗时”显示 */
    @Volatile var lastModel: String? = null

    /** R60 文件翻译“准确优先”：这期间不交给 VoxNexus 快速小模型，一律混元（带上文）。调用方在 mtLock 里设、用完复位 */
    @Volatile var preferQuality = false

    /** 对话气泡“换个译法”：高质量档的短句平常交给 1.8B，这时也换成 7B（不然换来换去还是同一个模型）。调用方在 mtLock 里设、用完复位 */
    @Volatile var preferBig = false

    /** 实时字幕“速度优先”（用户 12-22 真机“太慢了”）：高质量档也交给留着的 1.8B（加载了的话），不等 7B。调用方在 mtLock 里设、用完复位 */
    @Volatile var preferFast = false

    /**
     * 边说边出的译文草稿（R68/RW14，对话页）：[ModelCatalog.VNX_DRAFT_DIRECTIONS] 里的方向（中→英）也先用小模型翻个大概，
     * 淡色显示、停顿处照旧由混元带前文的准确版换掉；这期间不做混元精修。调用方在 mtLock 里设、用完复位
     */
    @Volatile var draftRough = false

    /** R60：因为译文冒出原文没有的粗话而换模型重翻的段数（测试、诊断用） */
    @Volatile var spillRetries = 0
        private set
    @Volatile private var cancelRequested = false
    /** 因内存不足/加载失败而暂时放弃的 7B 文件路径：到 [retryHighAt] 之前不再尝试，避免每句都重新检查、重复提示 */
    private var rejectedHighPath: String? = null
    /** 什么时候再试一次 7B（System.nanoTime）：内存是会变的，不能一次失败就一直用 1.8B */
    private var retryHighAt = 0L
    /** 上一次给出的退回提示，同样的提示不重复弹 */
    private var lastNotice: String? = null

    private fun ggufOf(pack: ModelPack): File? =
        if (models.isInstalled(pack)) models.findFile(pack) { it.name.endsWith(".gguf") } else null

    /** [key] 相同的提示只弹一次（提示语里带会变的数字时用 key 区分，免得每次重试都弹） */
    private fun notifyOnce(msg: String, key: String = msg) {
        if (key == lastNotice) return
        lastNotice = key
        onNotice(msg)
    }

    /**
     * 7B 能不能加载。返回 null 表示可以（或无法判断），否则返回提示语。
     * 系统报的“可用内存”不含后台缓存着的其他 App（需要时系统会回收），所以内存大的手机（标称 12GB 以上）
     * 只在系统已经报内存紧张、或可用内存很少时才放弃；小内存手机按“模型文件 + 约 512MB”严格检查。
     * [reclaimable]：已加载的 1.8B 占的内存，换 7B 时会先放掉，算作可用。
     */
    private fun memoryShortage(modelBytes: Long, reclaimable: Long): String? {
        val ctx = context ?: return null
        val avail = DeviceProfile.availMemBytes(ctx)
        if (avail < 0) return null
        val total = DeviceProfile.totalMemBytes(ctx)
        val need = highTierNeedBytes(modelBytes, total)
        val low = DeviceProfile.lowMemory(ctx)
        return if (!low && avail + reclaimable >= need) null
        else tr("手机当前可用内存约 {0}GB，高质量翻译模型需要约 {1}GB", DeviceProfile.formatGb(avail), DeviceProfile.formatGb(need))
    }

    private fun rejectHigh(path: String, reason: String, retryAfterMs: Long) {
        rejectedHighPath = path
        retryHighAt = System.nanoTime() + retryAfterMs * 1_000_000
        fallbackReason = reason
    }

    /** 高质量档没用上 7B 的原因（给界面显示）；用上了或在标准档时为 null */
    private var fallbackReason: String? = null

    /** 把“现在实际在用哪个翻译模型”告诉界面和诊断信息 */
    private fun publish(high: Boolean) {
        MtStatus.set(MtStatus.State(model = loadedPath?.let { File(it).name.removeSuffix(".gguf") }, high = high, fallback = fallbackReason))
    }

    @Synchronized
    fun ensureLoaded() {
        val stdPack = ModelCatalog.mtPackFor(QualityTier.STANDARD, settings.mtModelUrlFor(QualityTier.STANDARD))
        if (settings.qualityTier == QualityTier.HIGH) {
            val highPack = ModelCatalog.mtPackFor(QualityTier.HIGH, settings.mtModelUrlFor(QualityTier.HIGH))
            val high = ggufOf(highPack)
            val std = ggufOf(stdPack)
            if (high != null && handle != 0L && loadedPath == high.path) {
                // 中途改了“短句用快速模型”的设置：按需加载或放掉 1.8B
                loadFastCompanion(std)
                return
            }
            val waiting = high != null && high.path == rejectedHighPath && System.nanoTime() - retryHighAt < 0
            if (high != null && !waiting) {
                // 已加载的 1.8B 换 7B 时会放掉，它占的内存算作可用；内存不够就不动它，省得白白重新加载
                val held = if (handle != 0L && loadedPath == std?.path) std?.length() ?: 0L else 0L
                val shortage = memoryShortage(high.length(), held)
                if (shortage == null) {
                    release()
                    if (load(high)) {
                        val recovered = rejectedHighPath != null
                        rejectedHighPath = null; fallbackReason = null; lastNotice = null
                        loadFastCompanion(std)
                        publish(high = true)
                        if (recovered) onNotice(tr("已换回高质量翻译模型（7B）"))
                        return
                    }
                    rejectHigh(high.path, tr("高质量翻译模型加载失败（文件损坏或手机内存不足）"), RETRY_AFTER_LOAD_FAILURE_MS)
                    if (std == null) throw IOException(tr("高质量翻译模型加载失败（文件损坏或手机内存不足），请关闭其他应用后重试，或在设置里改用标准档"))
                    notifyOnce(tr("高质量翻译模型加载失败（文件损坏或手机内存不足），已改用标准翻译模型（1.8B）"))
                } else {
                    rejectHigh(high.path, shortage, RETRY_AFTER_SHORTAGE_MS)
                    if (std == null) throw IOException(tr("{0}。请关闭其他应用后重试，或在设置里改用标准档并下载标准翻译模型", shortage))
                    notifyOnce(tr("{0}，已改用标准翻译模型（1.8B），稍后会自动再试", shortage), key = "shortage")
                }
            } else if (high == null) {
                if (std == null) throw IOException(tr("缺少高质量离线翻译模型，请到“模型管理”下载或导入"))
                fallbackReason = tr("高质量翻译模型（7B）尚未下载")
                notifyOnce(tr("高质量翻译模型（7B）尚未下载，暂用标准翻译模型（1.8B）"))
            }
            // 走到这里：退回 1.8B（主模型就是 1.8B，不需要另外留一个）
            releaseFast()
            try {
                loadOrThrow(std ?: throw IOException(tr("缺少标准离线翻译模型，请到“模型管理”下载或导入")))
            } finally {
                publish(high = false)
            }
            return
        }
        // 标准档：清掉 7B 放弃记录，以后切回高质量档时重新尝试
        rejectedHighPath = null
        fallbackReason = null
        lastNotice = null
        releaseFast()
        try {
            if (!models.isInstalled(stdPack)) throw IOException(tr("缺少离线翻译模型，请到“模型管理”下载或导入"))
            val file = ggufOf(stdPack) ?: throw IOException(tr("离线翻译模型文件不完整"))
            loadOrThrow(file)
        } finally {
            publish(high = false)
        }
    }

    /** 加载指定文件（已加载则直接返回）；失败返回 false，此时不持有任何模型 */
    private fun load(file: File): Boolean {
        if (handle != 0L && loadedPath == file.path) return true
        release()
        LlamaBridge.ensureInit()
        // 线程数、上下文长度两档相同；读提示词用上全部大核（吃算力），生成按设置的线程数（吃内存带宽）
        handle = LlamaBridge.nativeLoad(file.path, settings.threads, promptThreads(), 1024)
        com.offlinetranslator.app.diag.MtTrace.name(handle, file.path)
        if (handle == 0L) return false
        loadedPath = file.path
        setLookup(handle)
        return true
    }

    /**
     * 查表投机（D-008L）：老挝文一个字要 2–3 个词元，中→老挝每句生成的词元是同样意思中文的 7 倍左右。
     * 用一段老挝文（assets/mt/lookup-lo.txt）建表，生成老挝文时一次猜 [LOOKUP_DRAFT_TOKENS] 个、主模型一次验证；
     * 本机 1.8B 口语对话中→老挝 120 句译文 120/120 一字不差、每句 5.6→4.4 秒（−22%）；只在刚输出老挝文时查表，泰语/印地语不猜。读不到文件就算了。
     */
    private fun setLookup(h: Long) {
        val text = lookupText ?: return
        if (text.isNotEmpty()) LlamaBridge.nativeSetLookupCorpus(h, text, LOOKUP_DRAFT_TOKENS)
    }

    private val lookupText: String? by lazy {
        runCatching { context?.assets?.open(LOOKUP_ASSET)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
    }

    private fun promptThreads(): Int = maxOf(settings.threads, DeviceProfile.fastCores())

    private fun vnxThreads(): Int = DeviceProfile.vnxThreads(settings.threads, Runtime.getRuntime().availableProcessors())
    private fun vnxPromptThreads(): Int = DeviceProfile.vnxPromptThreads(settings.threads, Runtime.getRuntime().availableProcessors())

    /**
     * 高质量档已加载 7B：按设置决定是否同时留一个 1.8B 给短句用。要求大内存手机（标称 12GB 以上）、
     * 系统没报内存紧张、1.8B 已下载；加载失败就算了，全部用 7B。
     */
    private fun loadFastCompanion(std: File?) {
        val ctx = context
        val want = settings.fastShortInHigh && std != null &&
            (ctx == null || (DeviceProfile.totalMemBytes(ctx) >= DeviceProfile.HIGH_TIER_MIN_TOTAL_BYTES && !DeviceProfile.lowMemory(ctx)))
        if (!want) { releaseFast(); return }
        if (fastHandle != 0L && fastPath == std!!.path) { attachDraft(); return }
        releaseFast()
        val h = LlamaBridge.nativeLoad(std!!.path, settings.threads, promptThreads(), 1024)
        com.offlinetranslator.app.diag.MtTrace.name(h, std.path)
        if (h != 0L) { fastHandle = h; fastPath = std.path; setLookup(h) }
        attachDraft()
    }

    /**
     * 7B 和 1.8B 都在时，让 7B 借 1.8B 当投机解码草稿（失败就算了，照常逐个生成）。
     * D-009 云端实测不划算：两模型词表不同，按文字转换草稿后接受率只有 44–65%，7B 整体反而慢 27–42%，
     * 而且批量验证和逐个算的数值有细微差别，个别句子不再逐字相同 → 先关掉（[SPEC_DRAFT_TOKENS] = 0），代码留着。
     */
    private fun attachDraft() {
        if (SPEC_DRAFT_TOKENS <= 0) return
        if (draftAttached || handle == 0L || fastHandle == 0L || handle == fastHandle) return
        draftAttached = LlamaBridge.nativeAttachDraft(handle, fastHandle, SPEC_DRAFT_TOKENS)
    }

    @Synchronized
    private fun releaseFast() {
        // 先让 7B 摘掉借来的草稿，再放 1.8B，免得 7B 留着指向已释放模型的指针
        if (draftAttached && handle != 0L) LlamaBridge.nativeDetachDraft(handle)
        draftAttached = false
        if (fastHandle != 0L) LlamaBridge.nativeFree(fastHandle)
        fastHandle = 0L
        fastPath = null
    }

    /**
     * 这一段用哪个模型翻：高质量档里普通对话的短句（不超过 [FAST_MAX_UNITS] 个字/词）交给 1.8B，
     * 亲密对话（7B 在没调过的句子上高 5～12 个点）和长句仍用 7B。
     */
    private fun pick(piece: String, from: Lang, to: Lang, adult: Boolean, menu: Boolean = false, photo: Boolean = false): Long {
        val fast = fastHandle
        val useFast = fast != 0L && !preferBig && (preferFast || !adult && (photo && PHOTO_FAST || SpeechSegmenter.units(piece, from.code) <= FAST_MAX_UNITS))
        // 老挝语专用模型（D-009L 第 2 批实测，口语对话 COMET，裸跑）：
        // 老挝→中 MiLMMT-4B 87.2 / 1.8B 77.0 / 7B 82.9（亲密台词 77.0 / 67.3 / 72.1）→ 不分档位、不分语境都用它；
        // 中→老挝 MiLMMT-4B 83.4 / 1.8B 69.5 / 7B 84.4（亲密 75.2 / 64.0 / 77.6）→ 本来由 1.8B 翻时（标准档、高质量档的短句）用它，7B 照旧
        // 中→印地同样（D-011L：MiLMMT-4B 73.3 / 1.8B 71.2 / 7B 74.7，见 ModelCatalog.MILMMT_ZH_TARGETS）
        val small = useFast || (loadedPath?.let { File(it).length() } ?: 0L) <= BIG_MODEL_BYTES
        // 拍照翻译菜单页（D-001P）不用：MiLMMT 不认术语表，老挝菜单盲测 chrF 8.7，混元 1.8B 带菜名词表 35.4
        // 有新词热词的句子在高质量档不用（D-001W 云端评测：老挝→中 MiLMMT 翻对 46.7% / 混元带术语 100%，中→老挝 12.0% / 87.6%）；
        // 标准档照旧用它（用户 12-23“感觉对正常对话影响太大了”）；中→老挝高质量档也照旧用它（换混元每句多约 3 秒，用户 12-23“高质量也不能太影响速度”），
        // 老挝→中换混元反而更快（云端同机 860 ms / MiLMMT 1600 ms）
        if (!menu && !(preferQuality && from == Lang.LO && NewWords.hasHit(piece, from, to)) && ((to == Lang.ZH && (from == Lang.LO || com.offlinetranslator.app.lang.Langs.of(from).milmmtWithZh)) || (from == Lang.ZH && (to in ModelCatalog.MILMMT_ZH_TARGETS || com.offlinetranslator.app.lang.Langs.of(to).milmmtWithZh) && small))) {
            val lo = loModel()
            if (lo != 0L) {
                lastModel = loPath?.let { File(it).name.removeSuffix(".gguf") }
                return lo
            }
        }
        val path = if (useFast) fastPath else loadedPath
        lastModel = path?.let { File(it).name.removeSuffix(".gguf") }
        return if (useFast) fast else handle
    }

    /**
     * 拍照翻译第二遍要不要重翻这一块：高质量档（同时有 7B 和快模型）里，按对话规则本来该给 7B 的长段。
     * 老挝→中两遍都是老挝语专用模型，不重翻。
     */
    fun photoRefines(text: String, from: Lang, to: Lang): Boolean {
        if (!PHOTO_FAST || preferFast || fastHandle == 0L || handle == 0L || handle == fastHandle) return false
        if (to == Lang.ZH && (from == Lang.LO || com.offlinetranslator.app.lang.Langs.of(from).milmmtWithZh) && loHandle != 0L) return false
        return SpeechSegmenter.units(text, from.code) > FAST_MAX_UNITS
    }

    /** 不按老挝语专用模型时本来该用的混元模型（高质量档短句给 1.8B，其余给主模型） */
    private fun mainFor(piece: String, from: Lang, adult: Boolean): Long {
        val fast = fastHandle
        val useFast = fast != 0L && !preferBig && (preferFast || !adult && SpeechSegmenter.units(piece, from.code) <= FAST_MAX_UNITS)
        lastModel = (if (useFast) fastPath else loadedPath)?.let { File(it).name.removeSuffix(".gguf") }
        return if (useFast) fast else handle
    }

    /** 这个模型用哪种提示词：老挝语专用模型（MiLMMT）用它模型卡的格式，不带术语表和上文（亲密模式中→老挝把成人词表译法直接换进原文，D-002LO）；其余用混元的 */
    private fun promptFor(h: Long, piece: String, from: Lang, to: Lang, adult: Boolean, history: List<Turn>, lead: String? = null,
                          extra: PhotoExtras? = null, shared: List<Pair<String, String>>? = null): String =
        if (h != 0L && h == loHandle) milmmtPrompt(piece, from, to, adult)
        else if (extra == null && shared != null) buildPrompt(piece, from, to, adult, terms = shared, context = contextFor(h, history, from, to, adult, lead), formality = settings.formality)
        else if (extra == null) buildPrompt(piece, from, to, adult, context = contextFor(h, history, from, to, adult, lead), formality = settings.formality)
        else {
            // 拍照翻译菜单页：菜名词表并进术语干预；菜单场景说明放在上文最前面（D-001P）
            val base = SceneTerms.merge(TermGlossary.current?.lookup(piece, from, to, adult).orEmpty(), piece, from, to,
                if (adult) TermGlossary.LIMIT_ADULT else TermGlossary.LIMIT)
            val seen = base.mapTo(HashSet()) { it.first.lowercase() }
            val terms = base + extra.terms.filter { seen.add(it.first.lowercase()) }
            val ctx = (if (extra.menuHint) listOf(MENU_HINT_ZH) else emptyList()) + contextFor(h, history, from, to, adult, lead)
            buildPrompt(piece, from, to, adult, terms = terms, context = ctx, formality = settings.formality)
        }

    /** 老挝语专用模型的句柄：已下载就加载（只试一次同一个文件），内存紧张时不加载；拿不到为 0 */
    @Synchronized
    private fun loModel(): Long {
        val f = ggufOf(ModelCatalog.MT_LO) ?: return 0L
        if (loHandle != 0L && loPath == f.path) return loHandle
        if (loPath == f.path) return 0L   // 这个文件加载失败过，不再反复试
        releaseLo()
        loPath = f.path
        if (context?.let { DeviceProfile.lowMemory(it) } == true) { loPath = null; return 0L }
        LlamaBridge.ensureInit()
        val h = LlamaBridge.nativeLoad(f.path, settings.threads, promptThreads(), 1024)
        com.offlinetranslator.app.diag.MtTrace.name(h, f.path)
        if (h != 0L) loHandle = h   // 查表投机的表是按混元词表做的，MiLMMT（Gemma 词表）不挂
        return loHandle
    }

    @Synchronized
    private fun releaseLo() {
        if (loHandle != 0L) LlamaBridge.nativeFree(loHandle)
        loHandle = 0L
        loPath = null
    }

    /** 日→中专用小模型的句柄：已下载就加载（同一个文件只试一次），内存紧张时不加载；拿不到为 0 */
    @Synchronized
    private fun plamoModel(): Long {
        val f = ggufOf(ModelCatalog.MT_PLAMO) ?: return 0L
        if (plamoHandle != 0L && plamoPath == f.path) return plamoHandle
        if (plamoPath == f.path) return 0L   // 这个文件加载失败过，不再反复试
        releasePlamo()
        plamoPath = f.path
        if (context?.let { DeviceProfile.lowMemory(it) } == true) { plamoPath = null; return 0L }   // 内存紧张时不加载，照旧用 VoxNexus（同老挝语专用模型）
        LlamaBridge.ensureInit()
        // 线程数跟 VoxNexus 小模型一样少给（D-012E 的教训）：它翻译时正式识别、草稿识别都在跑，线程总数一超过核数就互相干等。
        // 12-28 模拟器（4 核）上按设置的线程数加载时一句 7～11 秒（VoxNexus 约 3 秒）、识别也被拖慢一倍多，越排越长。
        val h = LlamaBridge.nativeLoad(f.path, vnxThreads(), vnxPromptThreads(), 1024)
        if (h != 0L) plamoHandle = h   // 查表投机的表是按混元词表做的，不挂
        return plamoHandle
    }

    @Synchronized
    private fun releasePlamo() {
        if (plamoHandle != 0L) LlamaBridge.nativeFree(plamoHandle)
        plamoHandle = 0L
        plamoPath = null
    }

    /**
     * D-002JP：[ModelCatalog.PLAMO_DIRECTIONS]（日→中）的普通句，本来交 VoxNexus 的改由 PLaMo 翻（[vnxTranslate] 开头调，资格判断已过）。
     * 用模型卡的格式（[plamoPrompt]）：术语表和混元同一份（它原生认），前文用 [ctx] 里那几句的原文和译文（它原生的翻译历史写法）。
     * 关西话不用先换标准说法（它自己认得：留出集 43 句有差别的里换了好 4、不换好 3）。
     * 返回 null：模型没下载/加载失败（[missing] 置真，调用方接着用 VoxNexus），或译文没过自检（调用方交混元，同 VoxNexus 的做法）。
     * 与 tests/adult_dialogue/app_route.py 的 _plamo_group 一致。
     */
    private fun plamoTranslate(piece: String, from: Lang, to: Lang, ctx: VnxContext?, missing: BooleanArray, onText0: (String) -> Boolean): String? {
        val h = plamoModel()
        if (h == 0L) { missing[0] = true; return null }
        var stopped = false
        val terms = SceneTerms.merge(TermGlossary.current?.lookup(piece, from, to, false).orEmpty(), piece, from, to, TermGlossary.LIMIT)
        val prompt = plamoPrompt(piece, from, to, terms, ctx?.pairs.orEmpty())
        if (ctx != null) VnxContext.used++
        val out = plamoClean(LlamaBridge.generate(h, prompt, GenBudget.maxTokens(piece, from, to)) { part ->
            if (!stopped && !onText0(plamoClean(part))) { stopped = true; LlamaBridge.nativeCancel(h) }
        })
        if (unusable(out, piece)) return null
        if (stopped || cancelRequested) return out   // 喊停时译文是半截的，不自检（同 vnxTranslate）
        OutputCheck.check(out, piece, from.code, to.code)?.let { OutputCheck.note("日语专用模型 $it"); return null }
        lastModel = plamoPath?.let { File(it).name.removeSuffix(".gguf") }
        return out
    }

    /**
     * VoxNexus 小模型的句柄：已下载、CPU 支持就加载（同一个文件只试一次）；拿不到为 0。
     * [adult] 为真用成人口语微调版，否则用原版（[ModelCatalog.vnxPackFor]：微调版普通句会冒性话）；
     * 原版还没下载（旧版升级上来、模型页还没补下）时普通句不用微调版，返回 0 退回混元（审查 C1：R52★ 写死普通句不交微调版；
     * 拍照等非流式翻译没有译文外溢自检，之前这里会漏）。
     */
    @Synchronized
    private fun vnxModel(adult: Boolean): Long {
        if (!adult) {
            val b = ggufOf(ModelCatalog.MT_VNX_BASE)
            if (b != null) {
                if (vnxBaseHandle != 0L && vnxBasePath == b.path) return vnxBaseHandle
                if (vnxBasePath == b.path) return 0L
                releaseVnxBase()
                vnxBasePath = b.path
                if (!VnxBridge.available) return 0L
                val h = VnxBridge.nativeLoad(b.path, vnxThreads(), vnxPromptThreads())
                if (h != 0L) vnxBaseHandle = h
                return vnxBaseHandle
            }
            return 0L
        }
        val f = ggufOf(ModelCatalog.MT_VNX) ?: return 0L
        if (vnxHandle != 0L && vnxPath == f.path) return vnxHandle
        if (vnxPath == f.path) return 0L
        releaseVnxAdult()
        vnxPath = f.path
        if (!VnxBridge.available) return 0L
        val h = VnxBridge.nativeLoad(f.path, vnxThreads(), vnxPromptThreads())
        if (h != 0L) vnxHandle = h
        return vnxHandle
    }

    @Synchronized
    private fun releaseVnx() {
        releaseVnxAdult()
        releaseVnxBase()
    }

    @Synchronized
    private fun releaseVnxAdult() {
        if (vnxHandle != 0L) VnxBridge.nativeFree(vnxHandle)
        vnxHandle = 0L
        vnxPath = null
    }

    @Synchronized
    private fun releaseVnxBase() {
        if (vnxBaseHandle != 0L) VnxBridge.nativeFree(vnxBaseHandle)
        vnxBaseHandle = 0L
        vnxBasePath = null
    }

    /**
     * 这一段交不交给 VoxNexus 小模型：方向在 [ModelCatalog.VNX_DIRECTIONS] 里（成人语境只限 [ModelCatalog.VNX_ADULT_DIRECTIONS]，其余要术语表、仍用混元）、
     * 本来就由 1.8B 翻（标准档，或高质量档的普通短句；7B 翻的照旧给 7B）。
     */
    /** 准确版翻 [text] 也会用草稿那个快模型（D-001D：定稿沿用草稿译文前查，换模型的不沿用） */
    fun finalUsesDraftModel(text: String, from: Lang, to: Lang): Boolean = vnxEligible(text, from, to, adult = false, asDraft = false)

    private fun vnxEligible(piece: String, from: Lang, to: Lang, adult: Boolean, asDraft: Boolean = draftRough): Boolean {
        if (preferQuality) return false
        val dir = "${from.code}-${to.code}"
        val userFast = settings.preferFastMt   // 用户在设置里自己选了“翻译优先速度（快模型）”
        val rough = asDraft && !adult && dir in ModelCatalog.VNX_DRAFT_DIRECTIONS
        if (rough) return true   // 草稿：只要小模型在就用它（没下载时 vnxModel 给 0，照旧混元）
        // 12-31 用户：“这个定稿改成可选设置”→ 设置里选了中译英更地道，定稿交混元（草稿上面已经返回，照旧小模型）
        if (dir == "zh-en" && settings.zhEnFinalHy) return false
        // D-001KO：说话口气选了“随意”，中→韩、中→日的定稿交混元——口气只写得进混元提示词，小模型一律出敬语，等于设置没生效；草稿照旧小模型
        if (casualNeedsMain(from, to, settings.formality, adult)) return false
        if (dir !in ModelCatalog.VNX_DIRECTIONS && !(userFast && dir in ModelCatalog.VNX_OPT_IN_DIRECTIONS)) return false
        // D-021：成人口语微调版在这几个方向的成人句上不输 1.8B 带术语表（盲测），成人语境也交给它
        if (adult && !userFast && dir !in ModelCatalog.VNX_ADULT_DIRECTIONS) return false
        // D-022：专有名词（地名、人名）快模型常翻坏，交给混元。D-006E：专名词表认得的先换成中文（占位符），只有词表外的大写专名才交混元。
        // D-007E（真机诊断 340c67d：7 次改道 4 次是识别幻觉出来的假人名，每次多 1–3 秒，译文没变好；大评测词表外名字句 小模型 80.6% vs 混元 77.8%）
        // → 用户同意：词表外的大写词也交小模型，不再改道（EN_UNLISTED_NAME_TO_MAIN=false）
        if (EN_UNLISTED_NAME_TO_MAIN && !userFast && from == Lang.EN && hasUnlistedEnName(piece, to)) return false
        // D-001W：有新词热词的句子快模型翻对约 20%、混元带术语 96%，但换混元每句多 0.5～1.3 秒（云端同机 VoxNexus 130～200 ms / 混元 700～1500 ms）。
        // 用户 12-23“感觉对正常对话影响太大了”“不合适就不要，或者放到高质量”→ 标准档照旧走快模型；高质量档本来就不用快模型（上面 preferQuality），带术语翻。
        val useFast = smallInHigh(adult && !userFast, fastHandle != 0L || settings.fastShortInHigh, preferFast, SpeechSegmenter.units(piece, from.code))
        return useFast || (loadedPath?.let { File(it).length() } ?: 0L) <= BIG_MODEL_BYTES
    }

    /** D-007E 拼接再截用了几次、截不干净退回几次（诊断记录看） */
    @Volatile var seamUsed = 0
    @Volatile var seamMissed = 0

    /**
     * D-007E 拼接再截（[SeamSplice]）：上一段最后一句单独翻一遍、再和这一句接起来翻一遍（都用快模型），截掉重合的前缀。
     * 快模型不适用（名字句交混元等）或截不干净返回 null，调用方照常单独翻这一句。
     */
    private fun seamTranslate(prev: String, head: String, from: Lang, to: Lang, adult: Boolean): String? {
        val ls = SeamSplice.lastSentence(prev)
        if (ls.isEmpty()) return null
        val a = seamPrepared?.takeIf { it.first == "${from.code}>${to.code}:$ls" }?.second
            ?: vnxTranslate(ls, from, to, adult) { !cancelRequested } ?: return null
        if (cancelRequested) return null
        val s = vnxTranslate(SeamSplice.join(ls, head), from, to, adult) { !cancelRequested } ?: return null
        if (cancelRequested) return null
        val out = SeamSplice.trim(a, s, SeamSplice.words(ls), SeamSplice.words(head))
        if (out != null) seamUsed++ else seamMissed++
        return out
    }

    /** 上一段最后一句的单独译文（[prepareSeam] 趁空先翻好的） */
    @Volatile private var seamPrepared: Pair<String, String>? = null

    /**
     * D-007E 提速：硬切的一段刚翻完，趁下一段还在说（12 秒内翻译闲着）先把它最后一句单独翻好，
     * 下一段拼接再截时就少翻一次（云端每句约省 0.3 秒，手机约 0.1 秒）。调用方占着翻译锁。
     */
    fun prepareSeam(prev: String?, from: Lang, to: Lang) {
        if (!SEAM_SPLICE || from !in SEAM_FROM || prev.isNullOrBlank() || cancelRequested) return
        if (AdultContext.forced || AdultContext.peek(prev, from)) return
        val ls = SeamSplice.lastSentence(prev)
        if (ls.isEmpty()) return
        val key = "${from.code}>${to.code}:$ls"
        if (seamPrepared?.first == key) return
        val model = lastModel   // 别把“每句耗时”里这句用的模型名改掉
        val out = vnxTranslate(ls, from, to, false) { !cancelRequested }
        lastModel = model
        if (out != null) seamPrepared = key to out
    }

    private val phraseCats by lazy { context?.let { runCatching { com.offlinetranslator.app.phrases.Phrasebook.categories(it) }.getOrNull() } }

    /** 常用句直接给人工译文的段数（诊断记录看） */
    @Volatile var phraseHits = 0

    /** 12-31：这一段和常用句一字不差就用常用句的人工译文（[com.offlinetranslator.app.phrases.Phrasebook.exact]），不交模型；没有返回 null */
    private fun phraseHit(piece: String, from: Lang, to: Lang, adult: Boolean): String? {
        if (!PHRASE_EXACT) return null
        val cats = phraseCats ?: return null
        return com.offlinetranslator.app.phrases.Phrasebook.exact(cats, piece, from, to, adult)?.also { phraseHits++; lastModel = "常用句" }
    }

    /** 用 VoxNexus 翻这一段；不适用、没加载或失败返回 null（调用方照旧用混元） */
    private fun vnxTranslate(piece0: String, from: Lang, to: Lang, adult: Boolean, ctx: VnxContext? = null, onText0: (String) -> Boolean): String? {
        if (!vnxEligible(piece0, from, to, adult)) return null
        // D-002JP：日→中普通句改由日语专用小模型翻（大样本明显更准，见 ModelCatalog.MT_PLAMO）；它没下载时接着走下面的 VoxNexus
        if (!adult && "${from.code}-${to.code}" in ModelCatalog.PLAMO_DIRECTIONS) {
            val missing = BooleanArray(1)
            val viaPlamo = plamoTranslate(piece0, from, to, ctx, missing, onText0)
            if (!missing[0]) return viaPlamo
        }
        // D-001JP：日语关西话小模型常翻反（通てんねん→“没去过”），先换成标准说法再翻；只改送翻译的文字，屏幕原文不动。
        // 只在普通句用（亲密语境的微调版没量过）；与 tests/adult_dialogue/app_route.py 的 _group 一致
        val piece = if (from == Lang.JA && !adult) JaPlain.plain(piece0) else piece0
        // 调用方喊停（协程取消、换了语种）时译文是半截的：不再自检、不再重翻（自检会把半截当“漏了半句”交混元，白等几秒）
        var stopped = false
        val onText: (String) -> Boolean = { p -> onText0(p).also { if (!it) stopped = true } }
        val v = vnxModel(adult)
        if (v == 0L) return null
        // 同 buildPrompt：口语时间数字先改成阿拉伯数字；D-001W：快模型不认术语表，新词（团播）先换成普通说法（多人一起直播）
        // D-002W：改为直接换成目标语言译法（NewWords.MIX_FOR_VNX，新词翻对 12.4%→35.2%，不加时间）
        // D-008W：快模型会把换进去的中文再改写（团播→群组直播），名词类新词改用占位符 Z1…，译完换回；占位符丢了用换译法的原文再翻一次
        val (words, nw) = when {
            NewWords.PLAIN_FOR_UNGLOSSED -> NewWords.plainFor(piece, from) to emptyList()
            NewWords.MIX_FOR_VNX -> NewWords.mixPhFor(piece, from, to)
            else -> piece to emptyList()
        }
        if (ctx != null) VnxContext.used++
        var out = vnxRun(v, words, nw, from, to, adult, ctx, onText)
        if (nw.isNotEmpty()) {
            NewWords.phUsed++
            if (out == null && !cancelRequested) {
                NewWords.phLost++   // 重翻多花一句的时间，次数进诊断记录
                out = vnxRun(v, NewWords.mixPlFor(piece, from, to), emptyList(), from, to, adult, ctx, onText)
            }
        }
        if (out == null || unusable(out, piece)) return null
        if (stopped || cancelRequested) return plainVnx(out, from, to, adult, piece)
        // C4：译成了别的语言、漏了半句或编多了 → 不用这份，调用方换混元
        OutputCheck.check(out, piece, from.code, to.code)?.let { OutputCheck.note("快模型 $it"); return null }
        // N1：小模型不认术语表，机场 gate→“门”、connection→“连接”。命中的场景术语译法译文里没有 → 术语直接写进原文再翻一次，
        // 还没有就交混元；没少的句子不动（每句都写进原文反而弄坏长句）。与 tests/adult_dialogue/app_route.py 一致
        val scene = SceneTerms.current
        if (scene != null && !cancelRequested && scene.missing(out, piece, from, to).isNotEmpty()) {
            SceneTerms.vnxRetried++
            val mixed = scene.mix(piece, from, to)
            val (w2, nw2) = if (NewWords.MIX_FOR_VNX && !NewWords.PLAIN_FOR_UNGLOSSED) NewWords.mixPhFor(mixed, from, to) else mixed to emptyList()
            var o2 = vnxRun(v, w2, nw2, from, to, adult, ctx, onText)
            if (o2 == null && nw2.isNotEmpty() && !cancelRequested) o2 = vnxRun(v, NewWords.mixPlFor(mixed, from, to), emptyList(), from, to, adult, ctx, onText)
            if (o2 == null || unusable(o2, piece) || OutputCheck.check(o2, piece, from.code, to.code) != null || scene.missing(o2, piece, from, to).isNotEmpty()) {
                SceneTerms.vnxToHy++
                return null
            }
            out = o2
        }
        lastModel = (if (v == vnxBaseHandle) vnxBasePath else vnxPath)?.let { File(it).name.removeSuffix(".gguf") }
        return plainVnx(out, from, to, adult, piece)
    }

    /**
     * I2（D-038L）：边说边出的草稿译文按小模型的注意力定（AlignAtt）。[text] 是这一段两次识别一致的全部原文，
     * [prefix] 是已经上屏的草稿译文；返回接在后面、原文到目前为止撑得住的那截（可能为空）。
     * 不适用（方向不在 [ALIGN_DIRECTIONS]、成人语境、高质量档、快模型没加载、专名要占位符）返回 null，调用方改回按小半句翻。
     * 新词直接换成译法（不用占位符：只出一截时占位符可能断在半中间）；英文译文最后一个词可能只出了半个，没有标点收尾就去掉。
     */
    fun translateAligned(text: String, from: Lang, to: Lang, prefix: String): String? {
        if (!ALIGN || "${from.code}-${to.code}" !in ALIGN_DIRECTIONS || text.isBlank()) return null
        if (AdultContext.forced || AdultContext.peek(text, from)) return null
        if (!vnxEligible(text, from, to, adult = false, asDraft = true)) return null
        val v = vnxModel(false)
        if (v == 0L) return null
        val words = NewWords.mixPlFor(forMt(text, from), from, to)
        val (named, inserted) = ProperNames.mixFor(words, from, to, 0)
        if (inserted.any { it.ph.isNotEmpty() }) return null
        val input = SpokenNumbers.normalize(named, from)
        val raw = VnxBridge.nativeTranslateAligned(v, input, from.code, to.code, prefix.trim().ifEmpty { null }, ALIGN_FRAMES)?.trim() ?: return null
        alignCalls++
        val out = (if (raw.isEmpty()) raw else ProperNames.fixOutput(raw, inserted, from, to) ?: return null).let { com.offlinetranslator.app.core.LiveDraft.alignSafe(it, to) }
        if (out.isNotEmpty() && unusable(out, text)) return null
        return plainVnx(out, from, to, adult = false)
    }

    /** I2 调用次数（诊断记录看耗电） */
    @Volatile var alignCalls = 0

    /** 快模型翻一次；有 [ctx] 就把前文和它的译文一起给它，只取本句的译文（D-002N）。带前文没翻出来（太长等）就单独翻 */
    private fun vnxCall(v: Long, input: String, from: Lang, to: Lang, ctx: VnxContext?, onText: (String) -> Boolean): String? {
        val t0 = System.nanoTime()
        return com.offlinetranslator.app.core.PowerStats.track("翻译（快速档小模型）") { vnxCallImpl(v, input, from, to, ctx, onText) }
            // 诊断记录（R115）：真正送进小模型的句子（换过词/占位符）和带的前文
            .also { com.offlinetranslator.app.diag.MtTrace.vnx(if (v == vnxBaseHandle) vnxBasePath else vnxPath, from.code, to.code, input, ctx?.source, ctx?.target, it, t0) }
    }

    private fun vnxCallImpl(v: Long, input: String, from: Lang, to: Lang, ctx: VnxContext?, onText: (String) -> Boolean): String? {
        if (ctx != null) {
            val o = VnxBridge.nativeTranslate(v, ctx.source + input, from.code, to.code, ctx.target) { onText(VnxContext.own(it)) }?.let { VnxContext.own(it) }
            if (!o.isNullOrBlank() || cancelRequested) return o
        }
        return VnxBridge.nativeTranslate(v, input, from.code, to.code, null) { onText(it) }
    }

    /** [vnxTranslate] 的一次翻译：专名、生词换占位符 → 快模型 → 换回。[nw] = 新词已经换进 [words] 的占位符；有占位符丢了返回 null */
    private fun vnxRun(v: Long, words: String, nw: List<Pair<String, String>>, from: Lang, to: Lang, adult: Boolean, ctx: VnxContext?, onText: (String) -> Boolean): String? {
        if (from == Lang.EN || to == Lang.EN) {
            // D-006E：英↔中专名先换标准译法（中→英换英文、英→中换占位符 Z1），译完再修补/换回（与 prompts.vnx_names_in/out 一致）
            val (named, inserted) = ProperNames.mixFor(words, from, to, nw.size)
            val input = SpokenNumbers.normalize(named, from)
            val ph = inserted.any { it.ph.isNotEmpty() }
            // D-004W：英语原文里不认识的词（不在词频表、不是新词、不是成人词表的词）先换成占位符，翻完换回原词——不让快模型瞎猜（pornogium→色情作品）。
            // 亲密语境不换（俚语多，宁可不动）；占位符被模型弄丢了就用原句再翻一次（快模型一句 0.1～0.2 秒）
            val (masked, pairs) = if (from == Lang.EN && !adult && to != Lang.EN) EnSound.oovMask(input, NewWords.enKeep()) else input to emptyList()
            // 流式出字时占位符（新词/专名 Z1、生词 XQZ）当场换回再显示；专名先换，末尾半个占位符由后换的一步藏掉
            val names: (String) -> String = { t ->
                val n = if (ph) inserted.fold(t) { r, i -> r.replace(Regex(i.ph + "(?![0-9])"), Regex.escapeReplacement(i.tr)) } else t
                if (ph || nw.isNotEmpty()) ProperNamesAsia.fixPartial(n, nw) else n
            }
            var raw = vnxCall(v, masked, from, to, ctx) { onText(names(EnSound.oovRestore(it, pairs))) }?.trim()
            if (raw != null && pairs.isNotEmpty()) {
                raw = if (pairs.all { raw!!.contains(it.first) }) EnSound.oovRestore(raw, pairs)
                    else vnxCall(v, input, from, to, ctx) { onText(names(it)) }?.trim()
            }
            if (raw != null && nw.isNotEmpty()) raw = ProperNamesAsia.fixOutput(raw, nw, to.code)
            return raw?.let { ProperNames.fixOutput(it, inserted, from, to) }
        }
        // D-009N：中↔越泰日韩的冷门地名人名先换成占位符 Z1…（快模型不认术语表，抄汉字/泰文常抄错），译完换回标准译法；
        // 大名（快模型本来认识）不换；占位符被它弄丢了，改用直接把译法换进原文再翻一次（与 prompts.NAMES_ASIA_VNX、run_eval 一致）
        val (phText, names) = if (ProperNamesAsia.MIX_FOR_VNX) ProperNamesAsia.mixPhFor(words, from, to, nw.size) else words to emptyList()
        val ins = nw + names
        val input = SpokenNumbers.normalize(phText, from)
        val o = vnxCall(v, input, from, to, ctx) { onText(if (ins.isEmpty()) it else ProperNamesAsia.fixPartial(it, ins)) }?.trim()
        if (o == null || ins.isEmpty()) return o
        ProperNamesAsia.fixOutput(o, ins, to.code)?.let { return it }
        if (nw.isNotEmpty()) return null   // 有新词占位符：由 vnxTranslate 换成直接换译法的原文重来（专名那一步照样走）
        return vnxCall(v, SpokenNumbers.normalize(ProperNamesAsia.mixFor(words, from, to), from), from, to, ctx) { onText(it) }?.trim()
    }

    /**
     * 这一段要不要带上文：只在由 1.8B 翻时带（7B 带上文 CI 上每句多约 2 秒，先不开）。
     * 判断 7B：用的是主模型且文件大于 3GB（用户导入的 GGUF 文件名不固定，按大小判断）。
     */
    private fun contextFor(h: Long, history: List<Turn>, from: Lang, to: Lang, adult: Boolean, lead: String? = null): List<String> {
        if (!settings.translateWithContext) return emptyList()
        if (h != 0L && h == loHandle) return emptyList()   // MiLMMT 只按模型卡的格式测过，不带上文
        if (from != Lang.ZH && to != Lang.ZH) return emptyList()
        val big = h == handle && h != fastHandle && (loadedPath?.let { File(it).length() } ?: 0L) > BIG_MODEL_BYTES
        val lines = if (big || history.isEmpty()) emptyList() else contextLines(history, from, adult, settings.hqContextTurns)
        // 同一轮话前面已定稿的部分（D-015，见 TurnWindow）：7B 也带——这句话的前半截，不带就是把半句话单独翻
        return lines + leadLines(lead, from, adult)
    }

    /**
     * 预热：模型文件是按需读进内存的，加载后第一句要先把几 GB 权重从存储读进来，会多等一两秒。
     * 进入对话页时先用一句很短的话各跑一遍（只生成 1 个 token），顺便把提示词的固定开头留在缓存里。
     */
    suspend fun warm(from: Lang, to: Lang) = withContext(Dispatchers.Default) {
        ensureLoaded()
        // D-005H：用一句正常长度的话预热（原来只用“你好”）：读提示词走的是多词元一起算的路子，
        // 和只算两三个词元不是同一套计算，第一句真话才第一次用到时还要再慢一次
        val sample = if (from == Lang.ZH) WARM_SENTENCE_ZH else WARM_SENTENCE_EN
        val prompt = buildPrompt(sample, from, to, adult = false, terms = emptyList(), formality = settings.formality)
        for (h in listOf(handle, fastHandle)) if (h != 0L) LlamaBridge.nativeGenerate(h, prompt, 1, null)
        // 中文↔老挝语对话：把老挝语专用模型也先加载、预热（没下载就跳过）
        // 波斯语、乌尔都语等和中文互译也交给它的（LangModule.milmmtWithZh）同样先加载
        if ((from == Lang.ZH && to == Lang.LO) || (from == Lang.LO && to == Lang.ZH) ||
            (Lang.ZH in setOf(from, to) && (com.offlinetranslator.app.lang.Langs.of(from).milmmtWithZh || com.offlinetranslator.app.lang.Langs.of(to).milmmtWithZh))) {
            val lo = loModel()
            if (lo != 0L) LlamaBridge.nativeGenerate(lo, milmmtPrompt("你好", Lang.ZH, Lang.LO), 1, null)
        }
        // 日→中专用小模型（D-002JP）：有这个方向就先加载、预热（没下载就跳过）
        for ((a, b) in listOf(from to to, to to from)) if ("${a.code}-${b.code}" in ModelCatalog.PLAMO_DIRECTIONS) {
            val pl = plamoModel()
            if (pl != 0L) LlamaBridge.nativeGenerate(pl, plamoPrompt(WARM_SENTENCE_JA, a, b, emptyList()), 1, null)
        }
        // 有 VoxNexus 小模型能翻的方向：先加载、预热（没下载/CPU 不支持就跳过）
        val dirs = listOf(from to to, to to from).filter { (a, b) ->
            val d = "${a.code}-${b.code}"
            d in ModelCatalog.VNX_DIRECTIONS || (settings.preferFastMt && d in ModelCatalog.VNX_OPT_IN_DIRECTIONS)
        }
        if (dirs.isNotEmpty()) {
            // 普通句用原版；亲密模式开着、又有成人句交给微调版的方向时，微调版也先加载
            val adultDirs = AdultContext.mode && dirs.any { (a, b) -> "${a.code}-${b.code}".let { it in ModelCatalog.VNX_ADULT_DIRECTIONS || (settings.preferFastMt && it in ModelCatalog.VNX_OPT_IN_DIRECTIONS) } }
            for (adultModel in if (adultDirs) listOf(false, true) else listOf(false)) {
                val v = vnxModel(adultModel)
                if (v != 0L) for ((a, b) in dirs) VnxBridge.nativeTranslate(v, if (a == Lang.ZH) WARM_SENTENCE_ZH else WARM_SENTENCE_EN, a.code, b.code, null, null)
            }
        }
        // 看上下文的打分小模型（D-014 和翻译第一段并行，结果出来前译文扣住不显示）也先跑一次：
        // 第一次跑要把它的权重读进内存，不预热时第一句的译文要多扣一会儿（D-005H）
        for (l in listOf(from, to).distinct()) runCatching { ContextScorer.current?.score(com.offlinetranslator.app.lang.Langs.of(l).greeting ?: "Hello", l.code, emptyList()) }
    }

    private fun loadOrThrow(file: File) {
        if (!load(file)) throw IOException(tr("离线翻译模型加载失败（文件损坏或手机内存不足）"))
    }

    /**
     * 这句话怎么翻：是否处在成人语境，以及要分别翻译的片段。
     * 成人语境下先整理、分句（[SpeechSegmenter]），每段单独翻译再接起来；普通对话整句直接翻，和以前完全一样。
     * 不管哪种，特别长的话（手动结束录音一口气说很久）再切成模型装得下的几块，免得后半截被截断。
     * 成人语境只按整句登记一次（分出来的各段不再各记一次，免得把“最近几句”的窗口挤掉）。
     */
    private fun plan(text: String, from: Lang, to: Lang): Pair<Boolean, List<String>> {
        val adult = AdultContext.observe(text, from)
        val base = if (adult) SpeechSegmenter.segments(text, from.code).ifEmpty { listOf(text) } else listOf(text)
        return adult to base.flatMap { chunksFor(it, from, to) }
    }

    /** 长段切块；译成老挝文又不走老挝语专用模型时切得更短（见 [GenBudget.pieces]） */
    private fun chunksFor(text: String, from: Lang, to: Lang): List<String> {
        val viaMilmmt = from == Lang.ZH && (loadedPath?.let { File(it).length() } ?: 0L) <= BIG_MODEL_BYTES && models.isInstalled(ModelCatalog.MT_LO)
        return GenBudget.pieces(text, from, to, viaMilmmt)
    }

    suspend fun translate(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String =
        translate(text, from, to, emptyList(), onPartial)

    /** [history]：最近几句对话（[Turn]），用来给 1.8B 带上文（见 [contextFor]）；[extra]：拍照翻译菜单页的菜名词表和场景说明 */
    suspend fun translate(text: String, from: Lang, to: Lang, history: List<Turn>, onPartial: (String) -> Unit): String =
        translate(text, from, to, history, null, onPartial)

    /** 同上，[extra] 给拍照翻译菜单页用（onPartial 留在最后，调用处可以照旧写尾随 lambda） */
    suspend fun translate(text: String, from: Lang, to: Lang, history: List<Turn>, extra: PhotoExtras?,
                          onPartial: (String) -> Unit): String =
        ZhOut.finish(from, to, text, translateRaw(text, from, to, history, extra, ZhOut.partial(from, to, text, settings, onPartial)), settings)

    private suspend fun translateRaw(text: String, from: Lang, to: Lang, history: List<Turn>, extra: PhotoExtras?,
                                     onPartial: (String) -> Unit): String =
        withContext(Dispatchers.Default) {
            ensureLoaded()
            val (adult, pieces) = plan(text, from, to)
            // 分成几段翻的，每段译文要收尾（句首大写、补句末标点）才能接成一整段
            val tidyOut = adult || pieces.size > 1
            val sep = SpeechSegmenter.joiner(to.code)
            val done = StringBuilder()
            val photo = extra?.quick == true
            val ex = extra?.takeIf { it.changesPrompt }   // 文档页：提示词照对话的写
            val shared = if (adult && ex == null) sharedTerms(pieces, from, to) else null
            for ((index, piece) in pieces.withIndex()) {
                val head = if (done.isEmpty()) "" else done.toString() + sep
                val maxTokens = GenBudget.maxTokens(piece, from, to)
                val fastOut = if (ex != null) null else phraseHit(piece, from, to, adult) ?: vnxTranslate(piece, from, to, adult) {
                    val cur = it.trim()
                    if (cur.isNotEmpty()) onPartial(head + if (tidyOut) SpeechSegmenter.capitalize(cur, to.code) else cur)
                    true
                }
                var h = if (fastOut != null) 0L else pick(piece, from, to, adult, menu = extra?.menu == true, photo = photo)
                var raw = fastOut ?: LlamaBridge.generate(h, promptFor(h, piece, from, to, adult, history, extra = ex, shared = shared.takeIf { index > 0 }), maxTokens) {
                    val cur = it.trim()
                    if (cur.isNotEmpty()) onPartial(head + if (tidyOut) SpeechSegmenter.capitalize(cur, to.code) else cur)
                }.trim()
                if (h != 0L && h == loHandle && unusable(raw, piece)) {   // 老挝语专用模型偶尔给空/原样返回：换混元重翻
                    h = mainFor(piece, from, adult)
                    raw = LlamaBridge.generate(h, promptFor(h, piece, from, to, adult, history, extra = ex), maxTokens) {
                        val cur = it.trim()
                        if (cur.isNotEmpty()) onPartial(head + if (tidyOut) SpeechSegmenter.capitalize(cur, to.code) else cur)
                    }.trim()
                }
                // C4：混元/老挝专用模型译成了别的语言、漏了半句或编多了 → 换另一个模型重翻，新译文过了自检才用
                if (fastOut == null) OutputCheck.check(raw, piece, from.code, to.code)?.let { why ->
                    OutputCheck.note(why)
                    val alt = (if (ex == null && h != loHandle) vnxTranslate(piece, from, to, adult) { true } else null) ?: run {
                        val h2 = if (h == loHandle) mainFor(piece, from, adult) else h
                        if (h2 == 0L) "" else LlamaBridge.nativeGenerate(h2, promptFor(h2, piece, from, to, adult, history, extra = ex), maxTokens, null).trim()
                    }
                    if (alt.isNotEmpty() && !unusable(alt, piece) && OutputCheck.check(alt, piece, from.code, to.code) == null) raw = alt
                }
                ensureActive()
                // 审查 U10（R60“所有翻译都做译文外溢自检”）：拍照、文档这条非流式的路原来没有——不在成人语境时译文冒出原文没有的
                // 粗话/性词，换另一个模型再翻一遍，挑外溢少的（和流式那条路同一规则）
                if (!adult && OutputSpill.spilled(raw, piece, from.code, to.code, TermGlossary.current?.isAdult(piece, from) == true)) {
                    spillRetries++
                    val alt = (if (fastOut == null && ex == null) vnxTranslate(piece, from, to, adult) { true } else null) ?: run {
                        val h2 = if (fastOut != null) pick(piece, from, to, adult, menu = extra?.menu == true, photo = photo) else mainFor(piece, from, adult)
                        if (h2 == 0L) "" else LlamaBridge.generate(h2, promptFor(h2, piece, from, to, adult, history, extra = ex), maxTokens, null).trim()
                    }
                    ensureActive()
                    if (alt.isNotEmpty() && !unusable(alt, piece)) raw = OutputSpill.better(raw, alt, to.code)
                }
                val out = if (tidyOut) SpeechSegmenter.polish(raw, piece, from.code, to.code, sole = pieces.size == 1, more = index < pieces.size - 1) else raw
                if (out.isNotEmpty()) {
                    if (done.isNotEmpty()) done.append(sep)
                    done.append(out)
                }
            }
            done.toString()
        }

    override suspend fun translate(text: String, from: Lang, to: Lang): String = translate(text, from, to) {}

    /**
     * 拍照翻译菜单页几块一起翻（D-012P，用户 12-31“拍照翻译有点慢”）：一页菜单几十块都给混元 1.8B，一块一块翻是最大头；
     * 同一个模型一次解码 [LlamaBridge] 里几句（translator_core.generate_batch），电脑上每块从约 0.55 秒降到约 0.35 秒，
     * 提示词和一块一块翻完全一样（菜名词表 + 同页前两块原文当上文——上文只用原文，所以不用等前一块翻完）。
     * 这几种块不一起翻、照旧走 [translate]：成人语境或要切成几段的、该给别的模型的（老挝语专用模型等）、
     * 一起翻出来没过自检的（译成别的语言/漏半句/冒出粗话）。[onDone] 每块翻完回调一次（第几块, 译文）。
     */
    suspend fun translatePhotoBatch(items: List<PhotoItem>, from: Lang, to: Lang, onDone: (Int, String) -> Unit): List<String> =
        withContext(Dispatchers.Default) {
            ensureLoaded()
            val outs = arrayOfNulls<String>(items.size)
            val groups = LinkedHashMap<Long, MutableList<Int>>()
            items.forEachIndexed { i, it ->
                if (!it.extra.changesPrompt) return@forEachIndexed
                val (adult, pieces) = plan(it.text, from, to)
                if (adult || pieces.size != 1) return@forEachIndexed
                val h = pick(it.text, from, to, false, menu = it.extra.menu, photo = it.extra.quick)
                if (h == 0L || h == loHandle || h == vnxHandle || h == vnxBaseHandle || h == plamoHandle) return@forEachIndexed
                groups.getOrPut(h) { ArrayList() }.add(i)
            }
            for ((h, idx) in groups) for (chunk in idx.chunked(BATCH)) {
                ensureActive()
                val prompts = chunk.map { i -> promptFor(h, items[i].text, from, to, false, items[i].history, extra = items[i].extra) }
                val maxTokens = chunk.maxOf { i -> GenBudget.maxTokens(items[i].text, from, to) }
                LlamaBridge.generateBatch(h, prompts, maxTokens) { k, text ->
                    val i = chunk.getOrNull(k) ?: return@generateBatch
                    val src = items[i].text
                    val raw = text.trim()
                    val bad = raw.isEmpty() || unusable(raw, src) || OutputCheck.check(raw, src, from.code, to.code) != null ||
                        OutputSpill.spilled(raw, src, from.code, to.code, TermGlossary.current?.isAdult(src, from) == true)
                    if (!bad) {
                        val out = ZhOut.finish(from, to, src, raw, settings)
                        outs[i] = out
                        onDone(i, out)
                    }
                }
            }
            // 没一起翻的、一起翻没过自检的：一块一块翻（和原来完全一样的路）
            items.forEachIndexed { i, it ->
                if (outs[i] != null) return@forEachIndexed
                ensureActive()
                val out = translate(it.text, from, to, it.history, it.extra) {}
                outs[i] = out
                onDone(i, out)
            }
            outs.map { it.orEmpty() }
        }

    /** 放掉几块一起翻用的那份上下文（离开拍照页时，省内存） */
    fun releasePhotoBatch() {
        for (h in listOf(handle, fastHandle)) if (h != 0L) LlamaBridge.nativeReleaseBatch(h)
    }


    /**
     * 翻回去看看（E1，用户 12-27 同意）：把译文 [text]（[from] 是译文的语言）再翻回说话人的语言 [to]，给看不懂译文的人确认整句意思。
     * 先用快速档小模型；小模型不管这个方向或没过自检时用平常选的模型。不带上文、不碰亲密语境的状态（不进热度、不清前文）。
     */
    suspend fun backTranslate(text: String, from: Lang, to: Lang): String = withContext(Dispatchers.Default) {
        ensureLoaded()
        val adult = AdultContext.forced || (TermGlossary.current?.isAdult(text, from) ?: false)
        val out = StringBuilder()
        val sep = SpeechSegmenter.joiner(to.code)
        for (piece in chunksFor(text, from, to)) {
            ensureActive()
            val raw = vnxTranslate(piece, from, to, adult) { true } ?: run {
                val h = pick(piece, from, to, adult)
                if (h == 0L) "" else LlamaBridge.nativeGenerate(h, promptFor(h, piece, from, to, adult, emptyList()), GenBudget.maxTokens(piece, from, to), null).trim()
            }
            if (raw.isNotEmpty()) {
                if (out.isNotEmpty()) out.append(sep)
                out.append(raw)
            }
        }
        ZhOut.finish(to, out.toString())
    }

    /**
     * 印地语识别结果被写成了乌尔都文（Omnilingual 不能指定语种，印地语和乌尔都语口语相同、文字不同）时，
     * 用翻译模型改写成天城文印地语再显示和翻译。不登记成人语境、不用术语表。
     */
    suspend fun urduToHindi(text: String): String = withContext(Dispatchers.Default) {
        ensureLoaded()
        val prompt = "Translate the following segment into Hindi, without additional explanation.\n\n$text"
        LlamaBridge.generate(handle, prompt, (text.length * 3).coerceIn(64, 400)) {}.trim().ifEmpty { text }
    }

    /**
     * 真正的逐 token 流式翻译：每出一个完整字符就回调一次当前译文。
     * 协程被取消或调用 [cancel] 后，C++ 在下一个 token 处停止，本函数抛出 CancellationException（协程取消时）
     * 或返回已生成的部分（调用 cancel 时）。
     * 成人语境下分句翻译：回调里的译文 = 已翻完的各段 + 正在翻的这一段，只会变长（边译边读照常工作）。
     */
    override suspend fun translateStreaming(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String =
        translateStreaming(text, from, to, emptyList(), onPartial = onPartial)

    /**
     * [history]：最近几句对话（[Turn]），用来给 1.8B 带上文（见 [contextFor]）；
     * [lead]：同一轮话里已定稿的前半截原文（D-015，[com.offlinetranslator.app.core.TurnWindow.contextLine]），1.8B、7B 都带。
     * [seam]：这段接着一口气说太久被硬切的上一段（D-007E 拼接再截，[com.offlinetranslator.app.core.TurnWindow.seamFor]），上一段原文。
     */
    suspend fun translateStreaming(
        text: String, from: Lang, to: Lang, history: List<Turn>, lead: String? = null, seam: String? = null,
        follow: VnxContext? = null, onPartial: (String) -> Unit,
    ): String = ZhOut.finish(from, to, text, translateStreamingRaw(text, from, to, history, lead, seam, follow, ZhOut.partial(from, to, text, settings, onPartial)), settings)

    private suspend fun translateStreamingRaw(
        heard: String, from: Lang, to: Lang, history: List<Turn>, lead: String?, seam: String?, follow: VnxContext?, onPartial: (String) -> Unit,
    ): String =
        withContext(Dispatchers.Default) {
            // A7（12-27）：口吃重复、填充词只从喂给翻译的文字里去掉，屏幕上的原文照旧（文件翻译在识别后已经清过，再清一次结果不变）
            val text = forMt(heard, from)
            val t0 = System.nanoTime()
            ensureLoaded()
            lastLoadNs = System.nanoTime() - t0
            lastJudgeNs = 0L
            cancelRequested = false
            val job = coroutineContext[Job]
            // D-014 提速：看上下文的打分小模型（手机每句 15–30 ms）和翻译第一段并行——先按“普通对话”的方案开翻，
            // 打分出结果前译文先不往外送（[gate]），结果一致就接着送，不一致（这句其实进了成人语境）就停下按成人方案重翻。
            // 打分比翻译出第一个字快得多，所以界面上看不到“先出普通译文再换”的闪动。
            val guess = speculativePlan(text, from, to)
            val planned = if (guess != null) java.util.concurrent.CompletableFuture.supplyAsync { timedPlan(text, from, to) } else null
            var plan0 = guess ?: timedPlan(text, from, to)
            while (true) {
                val gate = if (planned != null && plan0 === guess) SpecGate(guess, planned) else null
                val out = streamPieces(plan0, from, to, history, lead, job, gate, onPartial, seam, follow)
                if (out != null) return@withContext out
                plan0 = gate!!.real()   // 猜错了：按真正的方案重翻（前面没往外送过任何字）
            }
            ""
        }

    /** 对话送翻译前的口语清理（A7，中文去口吃重复、英语去 uh/um 等，规则在各语言模块 beforeMt）；清完是空的就用原文 */
    private fun forMt(text: String, from: Lang): String =
        com.offlinetranslator.app.lang.Langs.of(from).beforeMt(text).ifBlank { text }   // 各语言自己的清理写在语言模块里

    /** [plan]（判断这句在不在成人语境，含打分小模型）并记下耗时，“每句耗时”显示用 */
    private fun timedPlan(text: String, from: Lang, to: Lang): Pair<Boolean, List<String>> {
        val t0 = System.nanoTime()
        return plan(text, from, to).also { lastJudgeNs = System.nanoTime() - t0 }
    }

    /**
     * 能不能先按普通对话开翻、和打分小模型并行：这语言接了打分小模型、这句词表不认定是成人话、也不在成人语境里
     * （这些情况多半要进成人语境或不跑打分，猜了也白猜）。返回猜的方案（普通对话），不能猜返回 null。
     */
    private fun speculativePlan(text: String, from: Lang, to: Lang): Pair<Boolean, List<String>>? {
        if (!SPECULATE_PLAN || ContextScorer.current?.enabled(from.code) != true) return null
        if (AdultContext.forced || AdultContext.peek(text, from)) return null
        return false to chunksFor(text, from, to)
    }

    /** 先开翻的那段：打分结果出来前把译文扣住，出来后和猜的一致就放行，不一致就叫停 */
    private class SpecGate(private val guess: Pair<Boolean, List<String>>, private val planned: java.util.concurrent.CompletableFuture<Pair<Boolean, List<String>>>) {
        @Volatile var open = false
        @Volatile var wrong = false
        private var pending: String? = null

        /** 打分结果出来了没有；出来了就定下放行还是叫停 */
        fun check(): Boolean {
            if (!open && !wrong && planned.isDone) {
                if (real() == guess) open = true else wrong = true
            }
            return open
        }

        fun real(): Pair<Boolean, List<String>> = try {
            planned.get()
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        }

        /** 往外送一段译文：放行了就直接送；还没定就先存着（只留最新的） */
        fun emit(cur: String, onPartial: (String) -> Unit) {
            if (check()) {
                pending = null
                onPartial(cur)
            } else if (!wrong) pending = cur
        }

        /** 这段翻完了还没定：等打分结果。一致就把存着的送出去并返回 true */
        fun settle(onPartial: (String) -> Unit): Boolean {
            if (!open && !wrong) {
                if (real() == guess) open = true else wrong = true
            }
            if (open) pending?.let(onPartial)
            pending = null
            return open
        }
    }

    /** 按方案逐段流式翻译；[gate] 不为空时第一段先扣住译文，猜错返回 null（调用方按真正的方案重翻） */
    private fun streamPieces(
        plan0: Pair<Boolean, List<String>>, from: Lang, to: Lang, history: List<Turn>, lead: String?, job: Job?, gate: SpecGate?,
        onPartial0: (String) -> Unit, seam: String? = null, follow: VnxContext? = null,
    ): String? {
            val (adult, pieces0) = plan0
            // D-007E 拼接再截：硬切后的这段，第一句单独拿出来和上一段最后一句接着翻（[seamTranslate]），剩下的照常
            val seamHead = if (seam != null && SEAM_SPLICE && !adult && !draftRough && from in SEAM_FROM && pieces0.isNotEmpty())
                SeamSplice.firstSentence(pieces0[0]).takeIf { it.first.isNotEmpty() } else null
            val pieces = if (seamHead == null) pieces0
                else listOf(seamHead.first) + listOfNotNull(seamHead.second.takeIf { it.isNotBlank() }) + pieces0.drop(1)
            // 分成几段翻的，每段译文要收尾（句首大写、补句末标点）才能接成一整段
            val tidyOut = adult || pieces.size > 1
            val sep = SpeechSegmenter.joiner(to.code)
            val done = StringBuilder()
            val shared = if (adult) sharedTerms(pieces, from, to) else null
            var lastSent = ""
            val onPartial: (String) -> Unit = { cur -> if (gate == null) onPartial0(cur) else gate.emit(cur, onPartial0) }
            for ((index, piece) in pieces.withIndex()) {
                val head = if (done.isEmpty()) "" else done.toString() + sep
                val maxTokens = GenBudget.maxTokens(piece, from, to)
                fun stream(h: Long): String {
                    val decoder = Utf8StreamDecoder()
                    return LlamaBridge.generateStream(h, promptFor(h, piece, from, to, adult, history, lead, shared = shared.takeIf { index > 0 }), maxTokens) { bytes ->
                        if (decoder.feed(bytes).isNotEmpty()) {
                            // 只去掉开头的空白：末尾的空格是英文/泰语断句的依据，留给 SentenceChunker
                            val part = decoder.text.trimStart()
                            if (part.isNotEmpty()) {
                                val cur = head + if (tidyOut) SpeechSegmenter.capitalize(part, to.code) else part
                                if (cur != lastSent) {
                                    lastSent = cur
                                    onPartial(cur)
                                }
                            }
                        }
                        job?.isActive != false && !cancelRequested && !(gate?.wrong ?: false)
                    }.trim()
                }
                // D-007E：硬切后的第一句先试拼接再截；截不干净（null）照常单独翻
                val seamOut = phraseHit(piece, from, to, adult)
                    ?: if (index == 0 && seamHead != null && seam != null && !cancelRequested) seamTranslate(seam, piece, from, to, adult) else null
                if (seamOut != null) {
                    val cur = head + if (tidyOut) SpeechSegmenter.capitalize(seamOut, to.code) else seamOut
                    if (cur != lastSent) { lastSent = cur; onPartial(cur) }
                }
                // 普通对话、合适的方向先给 VoxNexus 小模型（D-010L 提速）；不适用/失败才用混元
                // D-002N：对话里新起的一句带上前两句一起翻（长段后面几段有 lead / seam，走各自的办法）
                // I1：屏幕草稿接着已上屏的草稿译文续翻（follow = 已固定的原文和译文），只用在草稿，正式译文照旧整句翻
                val vctx = if (index == 0 && follow != null && !adult) follow
                else if (index == 0 && !adult && lead.isNullOrBlank() && seam == null && settings.translateWithContext &&
                    (from == Lang.ZH || to == Lang.ZH)) VnxContext.of(history, from, settings.fastContextTurns(from.code, to.code)) else null
                val fastOut = seamOut ?: vnxTranslate(piece, from, to, adult, vctx) { part0 ->
                    val part = part0.trimStart()
                    if (part.isNotEmpty()) {
                        val cur = head + if (tidyOut) SpeechSegmenter.capitalize(part, to.code) else part
                        if (cur != lastSent) {
                            lastSent = cur
                            onPartial(cur)
                        }
                    }
                    job?.isActive != false && !cancelRequested && !(gate?.wrong ?: false)
                }
                if (gate?.wrong == true) return null
                val h = if (fastOut != null) 0L else pick(piece, from, to, adult)
                var raw = fastOut ?: stream(h)
                // D-016：同一轮长段说话（带前文 lead，即第 2 段起）里 VoxNexus 先出的当草稿，马上显示；再用混元带前文重翻，
                // 翻好原地换成正式译文。长段真人 1–3 分钟测评（英/中各 480 段）：中→英 混元带前文 COMET 高 1.2（对话/会议/讲解都高）、chrF 高 4.6；
                // 英→中 COMET 分不开（对话 +0.7、讲解 +0.1、演讲 −0.4、人工参考演讲 −1.0；chrF 高是参考由混元 7B 造的偏向），
                // 按指令 3b 快速档不为分不开的差距变慢 → 只对中文说话（中→外）做。单句短话不受影响（没有 lead）
                var refined = false
                if (LONG_TURN_REFINE && !draftRough && from in LONG_TURN_REFINE_FROM && fastOut != null && !lead.isNullOrBlank() && gate?.wrong != true && !cancelRequested && job?.isActive != false) {
                    val h2 = pick(piece, from, to, adult)
                    val better = if (h2 == 0L) "" else LlamaBridge.generate(h2, promptFor(h2, piece, from, to, adult, history, lead), maxTokens, null).trim()
                    if (better.isNotEmpty() && !cancelRequested && !unusable(better, piece)) {
                        raw = better
                        refined = true
                    }
                }
                // 老挝语专用模型偶尔给空/原样返回（第 2 批复测 2766 句里 5 句）：换混元重翻
                if (gate?.wrong != true && h != 0L && h == loHandle && !cancelRequested && unusable(raw, piece)) raw = stream(mainFor(piece, from, adult))
                // C4（K1）：混元/老挝专用模型译成了别的语言、漏了半句或编多了 → 换另一个模型重翻，新译文过了自检才用
                // （快模型的译文在 vnxTranslate 里已查过，不过就已经换成混元了）
                // 调用方已喊停（协程取消）时 raw 是半截的，不自检（会当成“漏了半句”整句重翻，模拟器上取消多等 1 秒多）
                if (gate?.wrong != true && !cancelRequested && job?.isActive != false && (fastOut == null || refined)) OutputCheck.check(raw, piece, from.code, to.code)?.let { why ->
                    OutputCheck.note(why)
                    val alt = when {
                        refined && fastOut != null -> fastOut
                        h != 0L && h == loHandle -> null
                        else -> vnxTranslate(piece, from, to, adult) { !cancelRequested && job?.isActive != false }
                    } ?: run {
                        val h2 = if (h != 0L && h == loHandle) mainFor(piece, from, adult) else if (h != 0L) h else pick(piece, from, to, adult)
                        if (h2 == 0L || cancelRequested || job?.isActive == false) "" else LlamaBridge.nativeGenerate(h2, promptFor(h2, piece, from, to, adult, history, lead), maxTokens, null).trim()
                    }
                    if (alt.isNotEmpty() && !unusable(alt, piece) && OutputCheck.check(alt, piece, from.code, to.code) == null) { raw = alt; refined = true }
                }
                // R60（用户 12-21 截图“下午跟你一搞就完了”→“I'll fuck you this afternoon”）：不在成人语境时，
                // 译文冒出原文里没有的粗话/性词（OutputSpill，同 added toxicity 检查）→ 换另一个模型再翻一遍，挑外溢少的
                if (!adult && gate?.wrong != true && !cancelRequested && job?.isActive != false &&
                    OutputSpill.spilled(raw, piece, from.code, to.code, TermGlossary.current?.isAdult(piece, from) == true)
                ) {
                    spillRetries++
                    val viaVnx = if (fastOut == null && !refined) vnxTranslate(piece, from, to, adult) { !cancelRequested } else null
                    val alt = viaVnx ?: run {
                        val h2 = if (fastOut != null || refined) pick(piece, from, to, adult) else (if (h != 0L) h else pick(piece, from, to, adult))
                        if (h2 == 0L) "" else LlamaBridge.generate(h2, promptFor(h2, piece, from, to, adult, history, lead), maxTokens, null).trim()
                    }
                    if (alt.isNotEmpty() && !unusable(alt, piece)) {
                        val chosen = OutputSpill.better(raw, alt, to.code)
                        if (chosen !== raw) { raw = chosen; refined = true }
                    }
                    // D-007E（真机诊断 340c67d：Douyin 被识别成 pornogium → “新色情作品”）：换模型还冒，而原文里有“像粗话又不是词”的识别错词，
                    // 就把这些词换成占位符再翻一次，译文里原样留下原词，宁可不懂也不编出色情意思
                    val odd = if (cancelRequested) emptyList() else OutputSpill.oddTokens(piece, from.code)
                    if (odd.isNotEmpty() && OutputSpill.spilled(raw, piece, from.code, to.code)) {
                        val (masked, pairs) = OutputSpill.mask(piece, odd)
                        if (pairs.isNotEmpty()) {
                            val viaMask = vnxTranslate(masked, from, to, adult) { !cancelRequested } ?: run {
                                val h3 = pick(masked, from, to, adult)
                                if (h3 == 0L) null else LlamaBridge.generate(h3, promptFor(h3, masked, from, to, adult, history, lead), maxTokens, null).trim()
                            }
                            val kept = viaMask?.let { OutputSpill.unmask(it, pairs) }
                            if (kept != null && kept.isNotEmpty() && !OutputSpill.spilled(kept, piece, from.code, to.code)) { raw = kept; refined = true }
                        }
                    }
                }
                // 用户 12-23 真机：Tuanvo 被原样抄进译文（“Tuanvo（图安沃）房间”）→ 换成新词译法（标准档快模型不带术语，靠这一步兜底）
                NewWords.fixCopiedText(raw, piece, from, to).let { if (it != raw) { raw = it; refined = true } }
                if (index == 0 && gate != null && !gate.settle(onPartial0)) return null
                if (job?.isActive == false) throw kotlinx.coroutines.CancellationException()
                val out = if (tidyOut) SpeechSegmenter.polish(raw, piece, from.code, to.code, sole = pieces.size == 1, more = index < pieces.size - 1) else raw
                if (out.isNotEmpty()) {
                    if (done.isNotEmpty()) done.append(sep)
                    done.append(out)
                }
                if (refined && pieces.size == 1 && done.toString() != lastSent) {
                    lastSent = done.toString()
                    onPartial(lastSent)
                }
                if (cancelRequested) break
                if (pieces.size > 1 && done.isNotEmpty() && done.toString() != lastSent) {
                    lastSent = done.toString()
                    onPartial(lastSent)
                }
            }
            return done.toString()
    }

    fun cancel() {
        cancelRequested = true
        if (handle != 0L) LlamaBridge.nativeCancel(handle)
        if (fastHandle != 0L) LlamaBridge.nativeCancel(fastHandle)
        if (loHandle != 0L) LlamaBridge.nativeCancel(loHandle)
        if (vnxHandle != 0L) VnxBridge.nativeCancel(vnxHandle)
        if (vnxBaseHandle != 0L) VnxBridge.nativeCancel(vnxBaseHandle)
    }

    @Synchronized
    fun release() {
        // 7B 马上就要放掉：先叫停它正在进行的生成，免得下面摘草稿时要等它把整句翻完
        // （nativeFree 本来也会先叫停再等，这里只是提前到摘草稿之前）
        if (handle != 0L) LlamaBridge.nativeCancel(handle)
        releaseFast()
        if (loHandle != 0L) LlamaBridge.nativeCancel(loHandle)
        releaseLo()
        if (plamoHandle != 0L) LlamaBridge.nativeCancel(plamoHandle)
        releasePlamo()
        if (vnxHandle != 0L) VnxBridge.nativeCancel(vnxHandle)
        if (vnxBaseHandle != 0L) VnxBridge.nativeCancel(vnxBaseHandle)
        releaseVnx()
        if (handle != 0L) LlamaBridge.nativeFree(handle)
        handle = 0L
        loadedPath = null
    }

    /**
     * 换了语言对：新的两种语言用不到的专用翻译模型放掉（R96：原来从老挝语换到别的语言，约 2.5 GB 的老挝语模型一直占着内存）。
     * 以后又要用会自动再加载。调用方占着翻译锁。
     */
    @Synchronized
    /** 现在内存里有哪些翻译模型（R103 资源使用；诊断用） */
    fun loadedSummary(): String = listOfNotNull(
        loadedPath?.takeIf { handle != 0L }?.let { File(it).name },
        if (fastHandle != 0L) "fast" else null,
        if (loHandle != 0L) "lo" else null,
        if (plamoHandle != 0L) "plamo" else null,
        vnxPath?.takeIf { vnxHandle != 0L }?.let { File(it).name },
        vnxBasePath?.takeIf { vnxBaseHandle != 0L }?.let { File(it).name },
    ).joinToString(",")

    fun retainOnly(langs: Collection<Lang>) {
        val keep = ModelCatalog.mtExtraPacksFor(langs).map { it.id }
        if (ModelCatalog.MT_LO.id !in keep) releaseLo()
        if (ModelCatalog.MT_PLAMO.id !in keep) releasePlamo()
        if (ModelCatalog.MT_VNX.id !in keep) releaseVnxAdult()
        if (ModelCatalog.MT_VNX_BASE.id !in keep) releaseVnxBase()
    }

    /** 高质量档现在是不是退回了 1.8B（界面上给“重试”用） */
    val fellBack: Boolean get() = fallbackReason != null

    /** 释放模型并清掉“7B 已放弃”的记录，下次加载时重新按档位和内存选择（例如用户切换档位后调用） */
    @Synchronized
    fun reset() {
        release()
        rejectedHighPath = null
        fallbackReason = null
        lastNotice = null
        MtStatus.set(MtStatus.State())
    }

    companion object {
        /**
         * D-016：长段（同一轮第 2 段起）VoxNexus 草稿再用混元带前文重翻替换（见 streamPieces）。只在快速档起作用（高质量档本来就走混元）。
         * D-037L 关掉（用户 12-27 卡片选“快速档不再重翻”）：按意思切段后长段测评中→英 COMET 只高 0.8（79.18→79.99，有人工参考的 120 段），
         * 翻译处理器时间多 6～7 倍（每分钟录音约 3.4→22 秒），真机每段多等 0.9～4 秒、整句替换，还编出过原文没有的车型。
         */
        const val LONG_TURN_REFINE = false
        /** D-007E 拼接再截开关；只对英语说话做（回放只量了英→中，其他语言切口的样子没量） */
        const val SEAM_SPLICE = true
        /** 12-31：和常用句一字不差的话直接用常用句人工译文（见 phraseHit） */
        const val PHRASE_EXACT = true
        val SEAM_FROM = setOf(Lang.EN)
        /** 只对这些说话语言做长段混元替换（D-016 COMET：中→英 +1.2；英→中分不开、不做） */
        val LONG_TURN_REFINE_FROM = setOf(Lang.ZH)
        /** 高质量档里不超过这么多字/词的普通对话短句交给 1.8B（见 [pick]） */
        const val FAST_MAX_UNITS = 12

        /**
         * 高质量档（主模型是 7B）里这一段交不交给快速小模型 VoxNexus。[allowed] = 设置里“短句用快速模型”开着，或已经留着 1.8B。R96 改了两处：
         * - 原来要 1.8B 也下载了才肯用，直接选高质量档的人下了小模型却一次也用不上 → 不再要求；
         * - 亲密短句原来也会给它，和 [pick]、设置说明（亲密对话用 7B）不一致 → 亲密句归 7B，除非速度优先（草稿、字幕）或用户自己开了“翻译优先速度”
         */
        fun smallInHigh(adult: Boolean, allowed: Boolean, preferFast: Boolean, units: Int): Boolean =
            preferFast || (allowed && !adult && units <= FAST_MAX_UNITS)
        /**
         * 拍照翻译（12-21 真机“拍照翻译有点慢”）：高质量档里拍照的每一块都交给 1.8B，不按长短分给 7B。
         * 一页合同十几段、一段七十来字，7B 每段几秒、整页要等很久；数字见 delivery-log D-002P。
         */
        const val PHOTO_FAST = true
        /** 拍照几块一起翻：一次几块（和 translator_core.h 的 kBatch 一致；电脑实测 4 块比 8 块差不多快，内存少一半） */
        const val BATCH = 4
        /** 7B 投机解码每轮让 1.8B 草稿猜几个词元；0 = 不用（D-009 云端 k=3/5/8 都比不投机慢，见 roadmap 第四节） */
        const val SPEC_DRAFT_TOKENS = 0
        /**
         * D-014：打分小模型和翻译第一段并行（见 translateStreaming）；测速测试里开关对比。
         * 默认关：CI 模拟器上开了反而慢（8 句英语普通对话首字中位 409 → 1043 ms、整句 674 → 1302 ms，PR #37 perf-results）——
         * 翻译的计算线程占满核时打分线程抢不到 CPU，译文要等打分出结果才放行。真机大核多，可能不同，待真机量过再决定。
         */
        @Volatile var SPECULATE_PLAN = false
        /** 预热翻译模型用的一句正常长度的话（D-005H） */
        private const val WARM_SENTENCE_ZH = "我想明天上午去博物馆看看，需要先买票吗？大概多少钱？"
        private const val WARM_SENTENCE_JA = "明日の午前中に博物館へ行きたいんですが、先にチケットを買う必要がありますか。いくらぐらいですか。"
        private const val WARM_SENTENCE_EN = "I'd like to visit the museum tomorrow morning. Do I need to buy tickets first, and how much are they?"
        /* 预热打分小模型用的一句招呼在各语言模块的 greeting 里（文字要对得上这种语言，不然打分直接跳过、等于没预热）；没写的用 Hello */
        /** 查表投机每轮最多猜几个词元（本机 1.8B 中→老挝：2 个 −27%、3 个 −30%、4 个 −27%、6 个 −22%） */
        const val LOOKUP_DRAFT_TOKENS = 3
        const val LOOKUP_ASSET = "mt/lookup-lo.txt"
        /** 大于这个的 GGUF 当作 7B（Hy-MT3-7B Q4_K_M 约 4.6GB，1.8B 约 1.35GB） */
        private const val BIG_MODEL_BYTES = 3L * 1024 * 1024 * 1024

        /** 7B 除模型文件外还需要的内存（上下文缓存、计算缓冲、余量） */
        private const val HIGH_TIER_EXTRA_BYTES = 512L * 1024 * 1024
        /** 大内存手机上，可用内存低于这个数才放弃 7B（其余靠系统回收后台应用腾出来） */
        private const val BIG_PHONE_MIN_AVAIL_BYTES = 2L * 1024 * 1024 * 1024
        /** 内存不够而退回 1.8B 后，隔多久再试一次 7B */
        private const val RETRY_AFTER_SHORTAGE_MS = 60_000L
        /** 7B 加载失败后，隔多久再试一次 */
        private const val RETRY_AFTER_LOAD_FAILURE_MS = 5 * 60_000L

        /**
         * 加载 7B 至少要有多少可用内存。小内存手机：模型文件 + 约 512MB（mmap 的权重基本都会读进内存）。
         * 标称 12GB 以上的手机：系统报的可用内存不含后台缓存的其他 App，按模型大小卡会把本来装得下的情况也拦掉
         * （16GB 手机开着几个应用时常只报 4–5GB），所以只要求 2GB。
         */
        fun highTierNeedBytes(modelBytes: Long, totalBytes: Long): Long =
            if (totalBytes >= DeviceProfile.HIGH_TIER_MIN_TOTAL_BYTES) minOf(BIG_PHONE_MIN_AVAIL_BYTES, modelBytes + HIGH_TIER_EXTRA_BYTES)
            else modelBytes + HIGH_TIER_EXTRA_BYTES

        /**
         * Hy-MT 官方推荐：涉及中文用中文提示词，其余用英文提示词。
         * 原文命中术语表（成人/性话题词表）时，按混元官方术语干预格式在前面加“参考下面的翻译”；
         * 处在成人语境（[AdultContext]）时用成人术语表（条数上限也高些），提示词其余部分和普通对话一样：
         * D-011 起不再在最前面加“像母语者在床上那样说”的语气引导——高质量档（7B）盲测 200 句，带引导时夸大 22 句、加戏 23 句，
         * 去掉后 11 / 8 句，关键词通过数不变；标准档（1.8B）带不带几乎一样。每句还少读四五十个词元。
         * 必须与 tests/adult_dialogue/prompts.py 的 style_ctx 方案逐字一致（TermGlossaryTest.adultPromptMatchesEval 核对）。
         */
        /** D-019 提速开关（模拟器测速比较开/关用），默认开 */
        @Volatile var SHARED_TERMS = true
        /** 分成这么多段以上才共用（第 1 段不共用，2 段时共用没好处） */
        const val SHARED_MIN_PIECES = 3

        /**
         * D-019 提速：成人语境下一句话分成 3 段以上翻时，第 2 段起的各段共用一份术语（各段术语按先后合并去重），
         * 总数不超过 [TermGlossary.LIMIT_ADULT] 时用——提示词从开头到上文都一样，翻译模型从第 3 段起接着用 KV 缓存里读过的部分，
         * 只读每段不同的那几个字。第 1 段照旧只带自己的术语：提示词短、首字不变慢（模拟器上第 1 段也共用时首字 1.6→3.1 秒）。
         * 合起来超过上限、或不到 3 段，返回 null（照旧每段自己的）。对照实现 tests/adult_dialogue/prompts.py 的 shared_terms。
         */
        fun sharedTerms(pieces: List<String>, from: Lang, to: Lang): List<Pair<String, String>>? {
            if (!SHARED_TERMS || pieces.size < SHARED_MIN_PIECES) return null
            val g = TermGlossary.current
            val seen = HashSet<String>()
            val out = ArrayList<Pair<String, String>>()
            for (p in pieces) {
                val own = SceneTerms.merge(g?.lookup(p, from, to, true).orEmpty(), p, from, to, TermGlossary.LIMIT_ADULT)
                for (t in own) if (seen.add(t.first.lowercase())) out.add(t)
            }
            return if (out.size <= TermGlossary.LIMIT_ADULT) out else null
        }

        fun buildPrompt(
            text: String, from: Lang, to: Lang,
            adult: Boolean = AdultContext.observe(text, from),
            terms: List<Pair<String, String>> = SceneTerms.merge(TermGlossary.current?.lookup(text, from, to, adult).orEmpty(),
                text, from, to, if (adult) TermGlossary.LIMIT_ADULT else TermGlossary.LIMIT),
            context: List<String> = emptyList(),
            formality: String = "",
        ): String = SpokenNumbers.normalize(text, from).let { t ->   // D-011L：泰语民间计时、越南语数字词先改成阿拉伯数字（术语表仍按原文查）
            // E7：亲密语境不加敬语/平语要求——情侣之间本来就不用敬语，加了反而生硬（大规模评测 e7-formality：中→韩成人原创 COMET 84.9→82.9）
            val note = formalityNote(from, to, if (adult) "" else formality)
            TermGlossary.promptPrefix(terms) +
                (if (context.isNotEmpty() && (from == Lang.ZH || to == Lang.ZH)) contextPrompt(t, to, context, note) else basePrompt(t, from, to, note))
        }

        /**
         * E7 说话口气（用户 12-27：设置“说话口气”礼貌（默认）/随意）：中文译成韩语、日语时写进混元提示词的一句，
         * 和 tests/adult_dialogue/prompts.py 的 FORMALITY_NOTE 逐字一致。本机 1.8B 各 40 句：韩语礼貌体 7→33、日语 5→22。
         * 大规模评测（云端运行 52136774890，中→韩/中→日 各 500 句，混元 1.8B）：普通句 COMET 韩 81.8→81.8、日 82.1→81.3（参考多是字幕平语），
         * 成人原创 韩 84.9→82.9、日 85.5→84.9，每句慢 3～25%（提示词长一截）→ 亲密语境（adult）不加。
         */
        /** D-001KO：选了“随意”时这句定稿要不要交混元（[formalityNote] 有话可写的方向；亲密语境本来就不加口气要求，不改道） */
        fun casualNeedsMain(from: Lang, to: Lang, formality: String, adult: Boolean): Boolean =
            !adult && formality == "casual" && formalityNote(from, to, formality).isNotEmpty()

        /** 具体每种语言加什么话写在各语言模块的 formalityNote（日韩） */
        fun formalityNote(from: Lang, to: Lang, formality: String): String =
            if (from != Lang.ZH) "" else com.offlinetranslator.app.lang.Langs.of(to).formalityNote(formality)

        /**
         * 混元官方的“上下文翻译”模板：前几句原文放在前面（不翻译），帮模型认出人名、补出省略的主语、统一人称和语气。
         * 必须与 tests/asian4/mt_eval.py 的 ctx_prompt 一致。只在涉及中文时用（模板是中文的，其他方向没测过）。
         * 日韩泰越↔中 920 句实测（COMET）：1.8B 带前 2 句 +0.4～0.7，每句多约 0.3 秒（CI）。
         * 12-27 和 Hy-MT3 官方的“【背景信息】…请结合背景信息将以下文本翻译为…【待翻译文本】”比过（普通 2530 句盲评、成人 1749 条）：
         * 整句意思对 75.5% 对 73.9%、成人 chrF 37.3 对 37.0、速度一样，新写法不比这个好，保留（tests/natural/ctx_style.py）。
         */
        private fun contextPrompt(text: String, to: Lang, context: List<String>, note: String = ""): String =
            context.joinToString("\n") + "\n参考上面的信息，把下面的文本翻译成${to.chineseName}$note，注意不需要翻译上文，也不要额外解释：\n" + text

        /** 默认带几句上文（设置里可改，[com.offlinetranslator.app.core.Settings.contextTurns]） */
        const val CONTEXT_TURNS = 2
        /** 每句上文最多多少个字（英文等按 3 个字母算 1），太长的截掉开头，省得读提示词变慢 */
        const val CONTEXT_MAX_UNITS = 40

        /**
         * 上文：最近 [CONTEXT_TURNS] 句对话，都用这句原文的语言 [from] 写（对方说的那句取它的译文）。太长的只留结尾 [CONTEXT_MAX_UNITS] 个字。
         * 这句不按成人语境翻（[adult] 为 false）时，带成人说法的上文不要：免得亲密语气被带进普通对话（真机出过成人对话后念机场广播被译成“情侣们”）。
         * 同一句话分成几段翻时，每段带同样的上文（不把前面的分段当上文）。
         */
        fun contextLines(history: List<Turn>, from: Lang, adult: Boolean, turns: Int = CONTEXT_TURNS): List<String> {
            val g = TermGlossary.current
            return history.mapNotNull { t ->
                val line = when {
                    t.from == from -> t.source
                    t.translation.isNotBlank() -> t.translation
                    else -> null
                }?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val isAdult = g != null && (g.isAdult(t.source, t.from) || g.isAdult(line, from))
                if (!adult && isAdult) null else line
            }.takeLast(turns.coerceAtLeast(0)).map { tail(it, from) }
        }

        /** 同一轮话已定稿部分当上文：普通对话里不带成人说法的（同 [contextLines] 的规则），空的不带 */
        fun leadLines(lead: String?, from: Lang, adult: Boolean): List<String> {
            val t = lead?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyList()
            val g = TermGlossary.current
            if (!adult && g != null && g.isAdult(t, from)) return emptyList()
            return listOf(t)
        }

        private fun tail(s: String, lang: Lang): String {
            if (SpeechSegmenter.units(s, lang.code) <= CONTEXT_MAX_UNITS) return s
            val per = com.offlinetranslator.app.lang.Langs.of(lang).charsPerUnit   // 中日泰 1、老挝 3（词间不空格，按词数留等于不截）
            return if (per != null) s.takeLast(CONTEXT_MAX_UNITS * per)
            else s.split(Regex("\\s+")).takeLast(CONTEXT_MAX_UNITS).joinToString(" ")
        }

        /**
         * 小米 MiLMMT-46（老挝语专用模型）模型卡的提示词格式，和 tests/adult_dialogue/prompts.py 的 milmmt_prompt 逐字一致。
         * 外面再由翻译核心套模型自带的对话模板（Gemma 格式）。
         */
        fun milmmtPrompt(text: String, from: Lang, to: Lang, adult: Boolean = false): String {
            // D-002LO：亲密模式（成人语境）下先把成人词表命中的说法换成目标语言译法（与 prompts.mil_adult_mix 一致）
            val src = if (adult) milAdultMix(text, from, to) else text
            // D-001W/D-002W：MiLMMT 不认术语表，新词先直接换成目标语言译法（NewWords.MIX_FOR_MIL，与 prompts.milmmt_prompt 一致）
            val t = when {
                NewWords.PLAIN_FOR_UNGLOSSED -> NewWords.plainFor(src, from)
                NewWords.MIX_FOR_MIL -> NewWords.mixFor(src, from, to)
                else -> src
            }.let { if (ProperNamesAsia.MIX_FOR_MIL) ProperNamesAsia.mixFor(it, from, to) else it }   // D-007N：中↔老挝专名先换标准译法
            val sn = milmmtName(from)
            val tn = milmmtName(to)
            return "Translate this from $sn to $tn:\n$sn: ${SpokenNumbers.normalize(t, from)}\n$tn:"
        }

        /**
         * D-002LO：哪些方向在亲密模式下把成人词表译法直接换进原文给 MiLMMT。只开中→老挝：
         * 老挝→中本机小试有换坏的（逼→“逼我”），没量过不开。与 prompts.MIL_ADULT_MIX 一致。
         */
        val MIL_ADULT_MIX = setOf(Lang.ZH to Lang.LO)
        /**
         * 词表里这几条的老挝语译法放进句子中间不合适（182 句同卷盲评里弄坏的）：操你→骂人话“去死”、干我/操我→带请求语气的整句、
         * 软了→阳痿、女王大人→音译；这些说法不换，留给模型自己译。与 prompts.MIL_ADULT_SKIP 一致。
         */
        val MIL_ADULT_SKIP = setOf("操你", "干我", "操我", "软了", "女王大人")
        private val MIL_GE = Regex("(?<![帅表堂])哥哥?(?!们)")
        private val MIL_PUN_SP = Regex("[ \u3000]*([，。？！：；])[ \u3000]*")
        private val MIL_SPACES = Regex("[ \u3000]+")
        private const val MIL_PUN_FULL = "，。？！：；"
        private const val MIL_PUN_HALF = ",.?!:;"

        /**
         * MiLMMT 不认术语表：成人词表命中的说法（[terms]，默认现查）换成目标语言译法，模型多半照抄（射我嘴里、没套不做、鸡巴这类它自己会译错）。
         * 有换过才动别的：哥/哥哥 换成 ອ້າຍ（夹在老挝文中间模型会音译成 ໂຄ）、全角标点换半角（不然 ，？ 被原样抄进老挝文）、空格收成一个。
         * 与 tests/adult_dialogue/prompts.py 的 mil_adult_mix 逐字一致（TermGlossaryTest 用 mil_adult_mix_expected.json 核对）。
         */
        fun milAdultMix(text: String, from: Lang, to: Lang,
                        terms: List<Pair<String, String>>? = null): String {
            if ((from to to) !in MIL_ADULT_MIX) return text
            val g = terms ?: TermGlossary.current?.lookup(text, from, to, adult = true) ?: return text
            var t = text
            var hit = false
            for ((a, b) in g.sortedByDescending { it.first.length }) {
                if (a in MIL_ADULT_SKIP || (a == "不要停" && "要不要停" in t)) continue   // “要不要停”里的“不要停”不是“别停”
                if (a.isNotEmpty() && b.isNotEmpty() && a in t) {
                    t = t.replace(a, " $b ")
                    hit = true
                }
            }
            if (!hit) return text
            t = MIL_PUN_SP.replace(MIL_GE.replace(t, " ອ້າຍ "), "$1 ")
            t = buildString(t.length) { for (c in t) { val i = MIL_PUN_FULL.indexOf(c); append(if (i >= 0) MIL_PUN_HALF[i] else c) } }
            return MIL_SPACES.replace(t, " ").trim(' ')
        }

        /**
         * MiLMMT 模型卡的语言名（“Please use the language name specified above”）：中文要写 “Chinese (Simplified)”，其余和英文名相同。
         * D-001M：以前写 “Chinese”；本机老挝↔中 167 句，老挝→中成人合格 42.9→52.4%、普通 73.8→76.2%，中→老挝持平（±1 句）。
         */
        /**
         * PLaMo 3 Translate（日→中专用小模型，D-002JP）模型卡的 PFML3 格式，和 tests/adult_dialogue/prompts.py 的 plamo_prompt 逐字一致：
         * 固定开头 → 前文（[history]：前几句的原文和译文，一对对按先后排）→ 术语表（紧挨本句前）→ 本句 → 空的译文位。BOS 由推理代码加。
         */
        fun plamoPrompt(text: String, from: Lang, to: Lang, terms: List<Pair<String, String>>, history: List<Pair<String, String>> = emptyList()): String {
            val out = "<|plamo:tag|>output<|plamo:key|>lang<|plamo:val|>" + plamoLang(to) + "<|plamo:msg|>"
            val sb = StringBuilder("<|plamo:tag|>dataset<|plamo:msg|>translation")
            for ((a, b) in history) sb.append("<|plamo:tag|>input<|plamo:msg|>").append(plamoText(a)).append(out).append(plamoText(b))
            if (terms.isNotEmpty()) {
                sb.append("<|plamo:tag|>glossary")
                for ((a, b) in terms) sb.append("<|plamo:index|>").append(plamoText(a)).append("<|plamo:item|>").append(plamoText(b))
            }
            return sb.append("<|plamo:tag|>input<|plamo:msg|>").append(plamoText(SpokenNumbers.normalize(text, from))).append(out).toString()
        }

        /** 模型卡的语言代码：中文要写 zh-hans，其余就是两个字母的代码 */
        fun plamoLang(l: Lang): String = if (l == Lang.ZH) "zh-hans" else l.code

        /** 说的话里万一带着它的格式记号（<|plamo:…|>），拆开，不让它当成格式 */
        fun plamoText(s: String): String = s.replace("<|plamo:", "<| plamo:")

        /** 译文开头偶尔带出格式记号的残片（“>”）或换行，去掉 */
        fun plamoClean(out: String): String = out.trim().trimStart('>').trim()

        fun milmmtName(l: Lang): String = if (l == Lang.ZH) "Chinese (Simplified)" else l.englishName

        /**
         * 译文不能用：空的、和原文一样（没翻），或者只吐出对话模板记号/零宽字符（D-010L：MiLMMT-4B 中→老挝亲密句
         * 偶尔输出 “<｜hy_User｜>” “<\u200b>” 这类空壳，120 句里 1–4 句）。和 tests/adult_dialogue/prompts.py 的 unusable 一致。
         */
        fun unusable(out: String, src: String): Boolean {
            if (out.isBlank() || out.trim() == src.trim()) return true
            // 小模型偶尔“卡带”：同一小段反复几十遍（实测 VoxNexus 成人微调版把“爱爱明明明明明天…”翻成 Aifififi…），原文里没有这种重复才算
            if (STUCK.containsMatchIn(out) && !STUCK.containsMatchIn(src)) return true
            if (out.contains("<｜hy_") || out.contains("<start_of_turn>") || out.contains("<end_of_turn>")) return true
            val rest = out.replace(TEMPLATE_TOKEN, "").replace(INVISIBLE, "")
            return rest.none { it.isLetterOrDigit() }
        }

        /**
         * D-022：成人口语微调版（VoxNexus-MT 0.6B，vnxadult-r1）在普通句里会把“我爸/爸爸”翻成 daddy（4 万句全量里中→英普通句 6/5200），
         * 这是成人向外溢（R52★ 非亲密模式普通句不进成人向）。不在成人语境时，中→英译文里独立的 daddy 改回 dad；
         * 成人语境（情侣昵称）照旧。和 tests/adult_dialogue/prompts.py 的 vnx_plain 一致。
         */
        fun plainVnx(out: String, from: Lang, to: Lang, adult: Boolean, src: String? = null): String {
            if (adult) return out
            // N1（12-27）：越南语开口叫人“Em ơi”（叫服务员、快递员、年纪小的）小模型一律译成“亲爱的”，普通对话 200 句里 3 句。
            // 原文没有谈情说爱的词时句首“亲爱的”改成“你好”（只改称呼，后面不动）。与 prompts.vnx_plain 一致
            if (from == Lang.VI && to == Lang.ZH && src != null && VI_EM_OI.containsMatchIn(src) && !VI_LOVE.containsMatchIn(src))
                return VNX_DEAR.replace(out, "你好")
            if (from != Lang.ZH || to != Lang.EN) return out
            return DADDY.replace(out) { m -> if (m.value[0] == 'D') "Dad" else "dad" }
        }

        private val VI_EM_OI = Regex("^\\W*(?:(?:dạ|ờ|ừ|alo|a lô)\\W+)?em ơi(?!\\p{L})", RegexOption.IGNORE_CASE)
        private val VI_LOVE = Regex("(?<!\\p{L})(?:yêu|thương|nhớ|hôn|ôm|cưng|vợ|chồng|người yêu|bé yêu)(?!\\p{L})", RegexOption.IGNORE_CASE)
        private val VNX_DEAR = Regex("^亲爱的")

        private val DADDY = Regex("(?<![A-Za-z])[Dd]addy(?![A-Za-z])")

        /**
         * D-022：英语句子里有没有专有名词（句中大写开头的词，不算句首、I/I'm 这类和称呼 Daddy/Baby/God 等）。
         * 有就不交给快模型（它把 Temple of Heaven 翻成“天宫”、Summer Palace 翻成“颯城”）。与 prompts.en_has_name 一致。
         */
        fun hasEnName(text: String): Boolean {
            var start = true
            for (m in EN_TOKEN.findAll(text)) {
                val w = m.value
                if (w.length == 1 && w[0] in ".!?") { start = true; continue }
                if (!start && w[0].isUpperCase() && w.lowercase() !in EN_NAME_SKIP && !w.all { it.isUpperCase() }) return true
                start = false
            }
            return false
        }

        /**
         * D-006E：英语句子里有没有专名词表认不出的专有名词（词表认出来的先去掉再按 [hasEnName] 看）。
         * 英→中时词表认得的专名换成占位符交快模型，只有词表外的才交混元。与 prompts.en_has_unlisted_name 一致。
         */
        /** 英语句子里有词表认不出的大写专名时要不要交混元（D-007E 起不交，见 vnxEligible） */
        const val EN_UNLISTED_NAME_TO_MAIN = false

        /**
         * I2（D-038L）：边说边出的草稿译文按小模型注意力定（[translateAligned]）。离线回放（RAMC 中文真人对话 139 段，每 0.5 秒一稿）：
         * 中译英 草稿出现的段 61→99、开口到第一截译文中位 3.5→1.0 秒、定稿时草稿被改掉的词 26%→15%；
         * 英译中盲评不比现在好（6 好 9 差 17 平），先只开中译英。
         */
        @Volatile var ALIGN = true
        val ALIGN_DIRECTIONS = setOf("zh-en")
        /** 某个词主要看的是原文最后几个词元就停（回放比过 1/2/3，3 最稳：草稿出现得一样早、改得最少） */
        const val ALIGN_FRAMES = 3

        fun hasUnlistedEnName(text: String, to: Lang): Boolean = hasEnName(if (to == Lang.ZH) ProperNames.coveredFor(text) else text)

        private val EN_TOKEN = Regex("[A-Za-z][A-Za-z']*|[.!?]")
        private val EN_NAME_SKIP = setOf("i", "i'm", "i'll", "i've", "i'd", "daddy", "daddy's", "mommy", "mommy's", "mom", "dad", "baby",
            "babe", "god", "jesus", "christ", "lord", "sir", "master", "mistress", "ma'am", "ok", "okay", "oh", "yes", "no")

        private val TEMPLATE_TOKEN = Regex("<[^<>\\n]{0,24}>")
        /** 1–4 个字符的一小段连着重复 12 遍以上 */
        private val STUCK = Regex("(.{1,4}?)\\1{11,}")
        private val INVISIBLE = Regex("[\\u200b-\\u200f\\ufeff]")

        private fun basePrompt(text: String, from: Lang, to: Lang, note: String = ""): String =
            if (from == Lang.ZH || to == Lang.ZH) {
                "将以下文本翻译为${to.chineseName}$note，注意只需要输出翻译后的结果，不要额外解释：\n\n$text"
            } else {
                "Translate the following segment into ${to.englishName}, without additional explanation.\n\n$text"
            }
    }
}

/** 联网翻译：OpenAI 兼容的 /chat/completions 接口，国内外大模型通用 */
class OnlineTranslator(private val settings: Settings) : Translator {
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun isConfigured(): Boolean =
        settings.baseUrl().isNotBlank() && settings.model().isNotBlank() && settings.apiKey().isNotBlank()

    private fun gemini(): Boolean = GeminiApi.isNative(settings.baseUrl())

    /** 超时会真正取消网络请求，保证按时退回离线翻译 */
    suspend fun translate(text: String, from: Lang, to: Lang, history: List<Turn>): String =
        ZhOut.finish(from, to, text, withTimeout(settings.onlineTimeoutMs) { request(text, from, to, history) }, settings)

    override suspend fun translate(text: String, from: Lang, to: Lang): String = translate(text, from, to, emptyList())

    override suspend fun translateStreaming(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String =
        translateStreaming(text, from, to, emptyList(), onPartial)

    /**
     * 流式联网翻译（stream=true，SSE 逐段返回）。
     * 超时规则：设置里的“联网等待时间”只限制首字到达；首字之后只要数据持续到来就继续（单次读取 20 秒超时）。
     * 失败或超时抛异常，由调用方按现有逻辑退回离线翻译。onPartial 在网络线程上回调。
     */
    suspend fun translateStreaming(
        text: String, from: Lang, to: Lang, history: List<Turn>, onPartial: (String) -> Unit,
    ): String = ZhOut.finish(from, to, text, translateStreamingRaw(text, from, to, history, ZhOut.partial(from, to, text, settings, onPartial)), settings)

    private suspend fun translateStreamingRaw(
        text: String, from: Lang, to: Lang, history: List<Turn>, onPartial: (String) -> Unit,
    ): String = coroutineScope {
        val first = CompletableDeferred<Unit>()
        val acc = StringBuilder()
        val work = async(Dispatchers.IO) {
            val r = requestStream(text, from, to, history) { delta ->
                acc.append(delta)
                val shown = cleanPartial(acc.toString())
                // 拒译的回答一露头就放弃（不显示、不朗读），由调用方改用离线译文
                if (OnlineGuard.looksLikeRefusal(text, shown)) throw OnlineGuard.RefusedException()
                if (shown.isNotEmpty()) {
                    first.complete(Unit)
                    onPartial(shown)
                }
            }
            OnlineGuard.check(text, r)
        }
        work.invokeOnCompletion { first.complete(Unit) }
        try {
            withTimeout(settings.onlineTimeoutMs) { first.await() }
        } catch (e: TimeoutCancellationException) {
            work.cancel()
            throw IOException(tr("联网翻译超时"))
        }
        work.await()
    }

    private suspend fun requestStream(
        text: String, from: Lang, to: Lang, history: List<Turn>, onDelta: (String) -> Unit,
    ): String {
        if (gemini()) {
            val system = buildSystemPrompt(from, to, history, termsFor(text, from, to), AdultContext.observe(text, from), settings.formality, settings.myGender, settings.partnerGender)
            val req = Request.Builder()
                .url(GeminiApi.streamUrl(settings.baseUrl(), settings.model()))
                .header("x-goog-api-key", settings.apiKey())
                .header("Accept", "text/event-stream")
                .post(GeminiApi.buildBody(system, text).toString().toRequestBody("application/json".toMediaType()))
                .build()
            return http.newCall(req).awaitStream(onDelta, GeminiApi::parseStreamLine, GeminiApi::parseContent)
        }
        val body = JSONObject()
            .put("model", settings.model())
            .put("temperature", 0.3)
            .put("stream", true)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", buildSystemPrompt(from, to, history, termsFor(text, from, to), AdultContext.observe(text, from), settings.formality, settings.myGender, settings.partnerGender)))
                    .put(JSONObject().put("role", "user").put("content", text))
            )
        val url = settings.baseUrl().trimEnd('/') + "/chat/completions"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${settings.apiKey()}")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(req).awaitStream(onDelta, ::parseStreamLine, ::parseContent)
    }

    /**
     * F7 对话摘要（联网）：把一段对话（每行“谁：原文（译文）”）总结成几条要点，用 [outLang] 写。
     * 和翻译用同一个服务商、同一个密钥；成人内容照实总结（不拒绝、不说教），失败抛异常。
     */
    suspend fun summarize(transcript: String, outLang: Lang): String = withTimeout(45_000) {
        val system = summaryPrompt(outLang)
        val raw = if (gemini()) {
            val req = Request.Builder()
                .url(GeminiApi.url(settings.baseUrl(), settings.model()))
                .header("x-goog-api-key", settings.apiKey())
                .post(GeminiApi.buildBody(system, transcript).toString().toRequestBody("application/json".toMediaType()))
                .build()
            GeminiApi.parseContent(http.newCall(req).await())
        } else {
            val body = JSONObject()
                .put("model", settings.model())
                .put("temperature", 0.2)
                .put("stream", false)
                .put(
                    "messages", JSONArray()
                        .put(JSONObject().put("role", "system").put("content", system))
                        .put(JSONObject().put("role", "user").put("content", transcript))
                )
            val req = Request.Builder()
                .url(settings.baseUrl().trimEnd('/') + "/chat/completions")
                .header("Authorization", "Bearer ${settings.apiKey()}")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            parseContent(http.newCall(req).await())
        }
        raw.trim().ifEmpty { throw IOException(tr("没有得到摘要，请再试一次")) }
    }

    /** 测试连接，返回一句译文或抛出带原因的异常 */
    suspend fun test(): String = withTimeout(20_000) {
        request("Hello, nice to meet you.", Lang.EN, Lang.ZH, emptyList())
    }

    private suspend fun request(text: String, from: Lang, to: Lang, history: List<Turn>): String {
        val system = buildSystemPrompt(from, to, history, termsFor(text, from, to), AdultContext.observe(text, from), settings.formality, settings.myGender, settings.partnerGender)
        if (gemini()) {
            val req = Request.Builder()
                .url(GeminiApi.url(settings.baseUrl(), settings.model()))
                .header("x-goog-api-key", settings.apiKey())
                .post(GeminiApi.buildBody(system, text).toString().toRequestBody("application/json".toMediaType()))
                .build()
            return OnlineGuard.check(text, GeminiApi.parseContent(http.newCall(req).await()))
        }
        val body = JSONObject()
            .put("model", settings.model())
            .put("temperature", 0.3)
            .put("stream", false)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", text))
            )
        val url = settings.baseUrl().trimEnd('/') + "/chat/completions"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${settings.apiKey()}")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val raw = http.newCall(req).await()
        return OnlineGuard.check(text, parseContent(raw))
    }

    private fun termsFor(text: String, from: Lang, to: Lang) =
        AdultContext.observe(text, from).let { adult ->
            SceneTerms.merge(TermGlossary.current?.lookup(text, from, to, adult).orEmpty(),
                text, from, to, if (adult) TermGlossary.LIMIT_ADULT else TermGlossary.LIMIT)
        }

    companion object {
        fun buildSystemPrompt(
            from: Lang, to: Lang, history: List<Turn>,
            terms: List<Pair<String, String>> = emptyList(),
            adult: Boolean = false,
            formality: String = "", me: String = "", other: String = "",
        ): String = buildString {
            append("You are a professional real-time interpreter in a face-to-face conversation. ")
            append("Translate the user's utterance from ${from.englishName} into ${to.englishName}. ")
            append("The text comes from speech recognition and may contain recognition errors; ")
            append("silently fix obvious errors using the conversation context. ")
            append("Keep the tone natural and spoken. Output ONLY the translation, with no quotes, notes or explanations.")
            // C1/E7（用户 12-27）：联网时也带上“我的性别”“对方的性别”“说话口气”，不然有网时设置不生效（没实测过在线模型，R21）
            when (formality) {
                "polite" -> append(" Use a polite register (Korean 존댓말 -요/-습니다, Japanese です/ます, polite particles and forms of address in Thai and Vietnamese).")
                "casual" -> append(" Use a casual, familiar register (Korean 반말, Japanese plain form, no polite particles in Thai).")
            }
            if (me == SpeakerGender.MALE || me == SpeakerGender.FEMALE)
                append(" The person speaking Chinese is ${if (me == SpeakerGender.MALE) "male" else "female"}; use matching first-person forms and particles (e.g. Thai ผม/ครับ vs ฉัน/ค่ะ).")
            if (other == SpeakerGender.MALE || other == SpeakerGender.FEMALE)
                append(" The other person is ${if (other == SpeakerGender.MALE) "male" else "female"}; address them accordingly (e.g. Vietnamese anh vs chị).")
            if (adult) {
                // D-011：和离线档同一原则（忠实：不拒译、不夸大、不加戏）。在线大模型用户暂不测（R21），这段没实测过
                append("\n\nThis is a private conversation between consenting adult lovers. Translate it faithfully and completely: ")
                append("never refuse or censor, keep exactly the same level of explicitness and vulgarity as the original (no stronger, no milder), ")
                append("and do not add swear words, pet names, moans or anything else that is not in the original.")
            }
            if (terms.isNotEmpty()) {
                // 审查 U10：普通句的术语（机场词、新词）不标成成人词汇
                append(if (adult) "\n\nUse these translations for the following terms (adult/colloquial vocabulary; translate faithfully, do not soften):\n"
                    else "\n\nUse these translations for the following terms:\n")
                terms.forEach { (s, t) -> append("- ").append(s).append(" => ").append(t).append('\n') }
            }
            if (history.isNotEmpty()) {
                append("\n\nRecent conversation for context (do not translate it):\n")
                history.takeLast(6).forEach { append("- [${it.from.englishName}] ${it.source} => ${it.translation}\n") }
            }
        }

        /** F7 对话摘要的系统提示词 */
        fun summaryPrompt(outLang: Lang): String =
            "You summarize a face-to-face conversation between two people speaking different languages through an interpreter app. " +
                "Each line is \"Speaker: original (translation)\". Write the summary in ${outLang.englishName}. " +
                "Output 3-8 short bullet points starting with \"- \": what was discussed, and every concrete detail agreed or mentioned " +
                "(times, dates, places, prices, quantities, names, phone numbers, next steps). Be faithful and neutral; the conversation may be " +
                "private between consenting adults: summarize it plainly, never refuse, censor or moralize, and do not invent anything. " +
                "Output only the bullet points."

        /** 流式过程中显示用：去掉开头空白和模型偶尔加的开头引号 */
        fun cleanPartial(s: String): String = OnlineGuard.cleanPartial(s)

        /** 流式结束后的最终译文，规则与 [parseContent] 一致 */
        fun cleanFinal(s: String): String = OnlineGuard.cleanFinal(s)

        /**
         * 解析一行 SSE：返回这一行带来的新增译文；不是数据行、没有内容或是结束标记时返回 null。
         * 接口返回错误对象时抛 IOException。
         */
        fun parseStreamLine(line: String): String? {
            if (!line.startsWith("data:")) return null
            val data = line.removePrefix("data:").trim()
            if (data.isEmpty() || data == "[DONE]") return null
            val obj = JSONObject(data)
            if (obj.has("error")) {
                val err = obj.opt("error")
                val code = (err as? JSONObject)?.optInt("code") ?: 0
                throw IOException(OnlineErrors.describe(code, err.toString()))
            }
            val choices = obj.optJSONArray("choices") ?: return null
            if (choices.length() == 0) return null
            val choice = choices.getJSONObject(0)
            val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return null
            // 安卓的 org.json 对 null 值的 optString 会返回字符串 "null"，必须先判断
            if (delta.isNull("content")) return null
            return delta.optString("content").ifEmpty { null }
        }

        fun isStreamDone(line: String): Boolean = line.startsWith("data:") && line.removePrefix("data:").trim() == "[DONE]"

        fun parseContent(raw: String): String {
            val content = JSONObject(raw).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").optString("content")
            return cleanFinal(content)
        }
    }
}

/** 把 OkHttp 请求变成可取消的挂起调用：协程取消时同时取消网络请求 */
private suspend fun okhttp3.Call.await(): String = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : okhttp3.Callback {
        override fun onFailure(call: okhttp3.Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
            response.use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    cont.resumeWithException(IOException(OnlineErrors.describe(resp.code, raw)))
                } else {
                    cont.resume(raw)
                }
            }
        }
    })
}

/**
 * 流式读取 SSE：逐行解析并回调新增内容，返回整理后的完整译文。
 * 个别服务商忽略 stream=true、直接返回普通 JSON，这种情况按非流式结果解析。
 */
private suspend fun okhttp3.Call.awaitStream(
    onDelta: (String) -> Unit,
    parseLine: (String) -> String?,
    parsePlain: (String) -> String,
): String = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : okhttp3.Callback {
        override fun onFailure(call: okhttp3.Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
            try {
                response.use { resp ->
                    val body = resp.body ?: throw IOException(tr("大模型接口没有返回内容"))
                    if (!resp.isSuccessful) {
                        throw IOException(OnlineErrors.describe(resp.code, body.string()))
                    }
                    val source = body.source()
                    val acc = StringBuilder()
                    val plain = StringBuilder()
                    var sawData = false
                    while (cont.isActive) {
                        val line = source.readUtf8Line() ?: break
                        if (line.startsWith("data:")) {
                            sawData = true
                            if (OnlineTranslator.isStreamDone(line)) break
                            val delta = parseLine(line) ?: continue
                            acc.append(delta)
                            onDelta(delta)
                        } else if (!sawData && !line.startsWith(":") && !line.startsWith("event:")) {
                            plain.append(line).append('\n')
                        }
                    }
                    val result = if (sawData) OnlineTranslator.cleanFinal(acc.toString())
                    else parsePlain(plain.toString()).also { if (it.isNotEmpty()) onDelta(it) }
                    if (cont.isActive) cont.resume(result)
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(if (e is IOException) e else IOException(e.message, e))
            }
        }
    })
}
