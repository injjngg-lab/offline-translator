package com.offlinetranslator.app.asr

import com.offlinetranslator.app.i18n.tr
import com.k2fsa.sherpa.onnx.OfflineCohereTranscribeModelConfig
import com.offlinetranslator.app.lang.Langs
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineOmnilingualAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.SpokenLanguageIdentification
import com.k2fsa.sherpa.onnx.SpokenLanguageIdentificationConfig
import com.k2fsa.sherpa.onnx.SpokenLanguageIdentificationWhisperConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineQwen3AsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineZipformerCtcModelConfig
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.audio.RawHeard
import com.offlinetranslator.app.cut.Heard
import com.offlinetranslator.app.core.SeamMerge
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.AdultContext
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelCatalog.AsrKind
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.model.ModelPack
import android.util.Log
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import java.io.IOException

/**
 * 按语言和档位（[QualityTier]）加载识别模型并缓存（按模型包缓存，同一模型包只加载一次）。
 * SenseVoice 除了识别中/日（标准档）外，还负责自动模式下的语种判断。
 */
class SpeechRecognizer(
    private val models: ModelManager,
    private val tier: () -> QualityTier,
    private val threads: () -> Int,
) {
    /** 兼容旧写法：SpeechRecognizer(models) { 线程数 }，固定用标准档 */
    constructor(models: ModelManager, threads: () -> Int) : this(models, { QualityTier.STANDARD }, threads)

    /** 英语标准档识别选法（设置里的开关，ConversationController 接上；默认自动按噪声切） */
    var enAsrMode: () -> ModelCatalog.EnAsrMode = { ModelCatalog.EnAsrMode.AUTO }
    /** 设置“吵的时候英语识别”选了“更快”：吵时用 Nano 不用大号（D-010E） */
    var enNoisyFast: () -> Boolean = { false }
    /** 对话页“嘈杂环境”开关（R125，[com.offlinetranslator.app.core.Settings.noisyMode]）：开着时对话的正式识别改用语言模块声明的抗噪模型 */
    var noisyMode: () -> Boolean = { false }
    /** R115 印度口音档（[com.offlinetranslator.app.core.Settings.enIndianAccent]）：标准档安静时也用 Cohere Nano */
    var enIndianAccent: () -> Boolean = { false }

    /** 话筒自动放大倍数（AudioCapture.inputBoost：记着的倍数、停顿里不掉回 1；ConversationController 接上）：D-009E 放大 ≥8 倍的录音英语一律用抗噪模型 */
    var inputGain: () -> Float = { 1f }

    /** 放大前、人声频段的信噪比（AudioCapture.segmentSnrRaw，还量不出时 NaN；ConversationController 接上）：D-009E 英语选模型看它 */
    var inputSnrRaw: () -> Float = { Float.NaN }

    /** D-009E：英语标准档自动选模型（记着上一段的结果给草稿用）；这是对话收音用的那份 */
    private val talkRoute = ModelCatalog.EnFastRoute()

    /**
     * 全方位再审查 12-27（上轮 S6）：实时字幕、文件翻译、精确记录也用这个识别器，以前它们读的是对话话筒的放大倍数/信噪比、
     * 和对话共用“上一段吵不吵”的记忆，互相带偏。现在这些来源各记各的：在 [asSource] 里识别时不看话筒，只按这段声音自己估的信噪比。
     */
    private val sourceRoutes = java.util.concurrent.ConcurrentHashMap<String, ModelCatalog.EnFastRoute>()
    private val currentSource = ThreadLocal<String?>()

    /** 在 [block] 里（同一线程、阻塞执行）的识别算 [source] 这个来源的：不读对话话筒的放大倍数和信噪比，“吵不吵”单独记 */
    fun <T> asSource(source: String, block: () -> T): T {
        val was = currentSource.get()
        currentSource.set(source)
        try { return block() } finally { currentSource.set(was) }
    }

    private val enRoute: ModelCatalog.EnFastRoute
        get() = currentSource.get()?.let { sourceRoutes.getOrPut(it) { ModelCatalog.EnFastRoute() } } ?: talkRoute

    private fun rawSnr(): Double? =
        if (currentSource.get() != null) null else inputSnrRaw().takeIf { !it.isNaN() }?.toDouble()

    private fun gainNow(): Double = if (currentSource.get() != null) 1.0 else inputGain().toDouble()

    private val cache = HashMap<String, AsrEngine>()

    // D-004E：大 Cohere（2B）加载保险，见 [ModelCatalog.cohere2bBroken]
    private val guard2b = TinyGuard(models.root, models.appVersion, ModelCatalog.ASR_EN_COHERE.id)
    // D-001Y：TinyASR 同样的保险，见 [ModelCatalog.tinyBroken]
    private val tinyGuard = TinyGuard(models.root, models.appVersion)
    init {
        if (runCatching { guard2b.onStart() }.getOrDefault(false)) {
            ModelCatalog.cohere2bBroken = true
            Log.w("SpeechRecognizer", "大 Cohere 连着断在加载里，这一版改用 Nano")
        }
        if (runCatching { tinyGuard.onStart() }.getOrDefault(false)) ModelCatalog.tinyBroken = true
    }
    private var lid: SpokenLanguageIdentification? = null

    /**
     * 每种模型用几个线程（D-007L 提速）：一次算整句的 CTC 类编码器（SenseVoice、NeMo CTC 的 Chao Phraya / IndicConformer、
     * Omnilingual）多开线程明显快——本机 4 核 2→4 线程 SenseVoice 每句 168→114 ms、Chao Phraya 73→54 ms，结果逐字相同
     * （tests/speech_e2e/asr_threads_bench.py）；小转写器（越南语 / 泰语 Zipformer）线程一多反而更慢（越南语 54→114 ms），
     * Whisper 判语种两次测 −9% / +8% 等于没变，这些仍用最多 2 个。threads() 是允许的上限。
     * Qwen3-ASR（D-011L 提速）：本机 4 核 2→4 线程实时率 0.577→0.369（快 36%），15 段测试录音结果逐字相同 → 也按上限开。
     * NeMo 转写器（日语 HAAS、英语 Parakeet 0.6B，D-013L 提速）：编码器 6 亿参数，sherpa 2.0.4 下重扫 2→4 线程
     * HAAS 每句 1257→915 ms（−27%）、Parakeet 4601→3199 ms（−30%），结果逐字相同 → 也按上限开；
     * 越南语 Zipformer 30M 编码器小，重扫仍是 2 线程最快（3/4 线程 58→75/83 ms），不变。
     */
    private fun threadsFor(kind: AsrKind?): Int {
        // 边说边出时草稿和切段另有一份 1 线程的识别器一直在跑，正式识别要给它留一个核（D-001D）：
        // 4 核模拟器上正式 4 + 草稿 1 + 混元至少 2 个线程挤在 4 个核上，计算库的线程空转互等，草稿一次从 0.5 秒拖到 1 秒多，
        // 中文原文 6.5～9 秒不动（合批三，普通速度的机器基本每次都超）。8 核手机上 8 → 7，几乎没影响。
        val all = threads().coerceAtLeast(1)
        val cap = if (separateDraft && all >= 3) all - 1 else all
        return when (kind) {
            AsrKind.SENSE_VOICE, AsrKind.NEMO_CTC, AsrKind.NEMO_TRANSDUCER, AsrKind.OMNILINGUAL_CTC, AsrKind.QWEN3_ASR,
            AsrKind.COHERE_TRANSCRIBE, AsrKind.ZIPFORMER_CTC, AsrKind.TINY -> cap   // TinyASR：arm64 实测 1→4 线程韩语 0.069→0.030、老挝 0.068→0.029，结果逐位相同
            else -> minOf(2, cap)
        }
    }

    /** 当前档位下这种语言的专用识别模型 */
    private fun packFor(lang: Lang): ModelPack = ModelCatalog.asrPackFor(lang, tier())

    /**
     * 实际使用的模型：专用模型没下载、但 SenseVoice 已下载且支持该语言时，用 SenseVoice 兜底
     * （例如刚切换到高质量档、大模型还没下完）。
     */
    private fun effectivePackFor(lang: Lang): ModelPack {
        val pack = usablePack(lang, tier())
        // D-016L：大号 Cohere 还没下完时先用已下好的 Nano（韩语 / 英语高质量档，以及快速档本来就用 Nano 的语言，如阿拉伯语），比退回 SenseVoice 准
        if (pack.id == ModelCatalog.ASR_EN_COHERE.id && !models.isInstalled(pack) &&
            (lang == Lang.KO || lang == Lang.EN || ModelCatalog.asrPackFor(lang, QualityTier.STANDARD).id == ModelCatalog.ASR_KO_COHERE_NANO.id) &&
            models.isInstalled(ModelCatalog.ASR_KO_COHERE_NANO)
        ) return ModelCatalog.ASR_KO_COHERE_NANO
        if (pack.id != ModelCatalog.ASR_SENSEVOICE.id && !models.isInstalled(pack) &&
            lang in ModelCatalog.SENSEVOICE_LANGS && models.isInstalled(ModelCatalog.ASR_SENSEVOICE)
        ) return ModelCatalog.ASR_SENSEVOICE
        return pack
    }

    /** D-001Y：TinyASR 没下载或用不了时接着用原来的模型，见 [ModelCatalog.usableAsrPackFor] */
    private fun usablePack(lang: Lang, tier: QualityTier): ModelPack = ModelCatalog.usableAsrPackFor(lang, tier, models::isInstalled)

    /**
     * 嘈杂开关打开时这段对话录音（不是字幕、文件这些 [asSource] 来源）该用的正式识别模型，没有就 null（照常自动选）。
     * 见 [ModelCatalog.noisyModePackFor]；加载崩过等记下不用的（[gaveUp]）也不用。
     */
    private fun noisyModePack(lang: Lang): ModelPack? {
        if (currentSource.get() != null || !noisyMode()) return null
        return ModelCatalog.noisyModePackFor(lang, tier(), models::isInstalled)?.takeIf { !gaveUp(it) }
    }

    /**
     * D-001DN：嘈杂开关打开、这种语言声明了识别前降噪（[com.offlinetranslator.app.lang.LangModule.noisyDenoise]，现在孟加拉/乌尔都）、
     * 降噪模型已下载时，正式识别前对这一段轻度降噪（见 [NoisyDenoise]）；字幕、文件不做。出错就用原声，不让这句话失败。
     */
    private fun noisyDenoised(lang: Lang, samples: FloatArray): FloatArray {
        if (currentSource.get() != null || !noisyMode()) return samples
        val alpha = Langs.of(lang).noisyDenoise(tier()) ?: return samples
        if ((AudioSnr.estimate(samples) ?: 0.0) >= NoisyDenoise.SNR_GATE) return samples   // 够安静：不降噪
        val path = models.findFile(ModelCatalog.DENOISE_DPDF) { it.name.endsWith(".onnx") }?.path ?: return samples
        com.offlinetranslator.app.diag.LastUsed.step("识别前降噪@${lang.name}")
        return runCatching { NoisyDenoise.run(path, samples, alpha) }
            .onFailure { Log.w("SpeechRecognizer", "识别前降噪出错，用原声", it) }
            .getOrDefault(samples)
    }

    /** 正式识别（定稿）用哪个模型：嘈杂开关 → 老挝安静时的模型 → 按噪声自动选。三处正式识别都走这里，别各写一份 */
    private fun finalPack(lang: Lang, orig: FloatArray): ModelPack =
        noisyModePack(lang) ?: quietPackFor(lang, orig) ?: routed(lang, orig, effectivePackFor(lang))

    /** 测试用：这段录音现在正式识别会选哪个模型（不识别） */
    @Synchronized
    fun finalPackIdFor(lang: Lang, samples: FloatArray): String = finalPack(lang, samples).id

    /** 韩/越/老挝：这段录音算不算安静，放大前和整段两个信噪比都要够（D-017L，见 [ModelCatalog.quietEnough]） */
    private fun quietEnough(samples: FloatArray, minSnr: Double): Boolean =
        ModelCatalog.quietEnough(rawSnr(), gainNow(), AudioSnr.estimate(samples), minSnr)

    /** 这种语言现在听不听得了：当前档位的模型，或者没下时会用的兜底模型，有一个装好就行 */
    fun canHear(lang: Lang): Boolean = models.isInstalled(effectivePackFor(lang))

    /**
     * 只在老挝语还用原来的模型时（TinyASR 没下载或用不了）：这段录音安静（[quietEnough]）且已下载老挝文新模型时用它，
     * 否则 null（照常用老挝 FastConformer，没有就泰语 Zipformer）。
     * 和 tests/speech_e2e/app_chain.quiet_pack 一致。
     */
    private fun quietPackFor(lang: Lang, samples: FloatArray): ModelPack? {
        val q = ModelCatalog.quietAsrPackFor(lang, effectivePackFor(lang)) ?: return null
        if (!models.isInstalled(q)) return null
        return if (quietEnough(samples, ModelCatalog.QUIET_SNR_DB)) q else null
    }

    /** 识别前切掉段首段尾旁人说话；老挝、泰语（LangModule.softEdge）挨着的一点压低留着 */
    private fun gated(lang: Lang, samples: FloatArray) = AudioGate.trim(samples, Langs.of(lang).softEdge)

    /**
     * 识别一句话。SenseVoice 判断为“没有人声”时返回空字符串（调用方据此显示“没听清”）。
     */
    @Synchronized
    fun recognize(lang: Lang, samples: FloatArray): String = recognizeGated(lang, samples, gated(lang, samples))

    /**
     * R60 录音/视频文件“准确优先”：用高质量档的识别模型（普通话 Qwen3-ASR 等），不按信噪比换回快模型
     * （D-011L：Qwen3 每种条件都更准，切换只为省时间；文件翻译用户 12-21 说“更注重准确”）。高质量档模型没下载时照常识别。
     * 韩/越/老挝的切换不是为省时间、是换上去更准（韩越吵时大号 Cohere，老挝两个老挝文模型），照高质量档的规则切：
     * 以前这里直接用主模型，老挝语文件和字幕一律走了泰语模型、出的是泰文。
     */
    @Synchronized
    fun recognizeAccurate(lang: Lang, samples: FloatArray): String = recognizeAccurate(lang, samples, retry = true)

    private fun recognizeAccurate(lang: Lang, samples: FloatArray, retry: Boolean): String {
        val hi = usablePack(lang, QualityTier.HIGH)
        if (!models.isInstalled(hi)) return recognize(lang, samples)
        val pack = if (lang == Lang.ZH || lang == Lang.EN) hi
        else quietPackFor(lang, samples) ?: routed(lang, samples, hi, QualityTier.HIGH)
        val r = try {
            decode(pack, gated(lang, samples), lang)
        } catch (e: IOException) {
            if (!retry || !gaveUp(pack)) throw e
            return recognizeAccurate(lang, samples, retry = false)
        }
        AsrStatus.set(lang.chineseName, pack.title, null)
        if (pack.id == ModelCatalog.ASR_SENSEVOICE.id && isNoSpeechTag(r.lang)) return ""
        return fixZh(cleanup(r.text, lang), lang, pack)
    }

    /**
     * 边说边出草稿（R68）用的快识别：高质量档也用标准档模型（高质量的普通话模型识别一次要好几秒，草稿等不起，
     * 还会占着识别器耽误正式那次）；标准档模型没下载就不出草稿（返回空）。标准档照常识别。
     * [alive] 排到识别器时再问一次还要不要：等的时候这段已经切走了就不认（返回空）。白认一次要占着识别器一秒上下（慢机器），
     * 下一句的草稿和切段都得等它，中文原文会十几秒不动（D-001D 模拟器查到）。
     */
    fun recognizeDraft(lang: Lang, samples: FloatArray, fresh: (Int) -> Unit = {}, alive: () -> Boolean = { true }): String =
        com.offlinetranslator.app.core.PowerStats.track("草稿识别（边说边出）", samples.size) { recognizeDraftImpl(lang, samples, fresh, alive) }

    /** [fresh]：末尾有几个字/词刚说出口、多半还会改（[FreshTail]），认出字时告诉调用方一次；不知道就不叫 */
    private fun recognizeDraftImpl(lang: Lang, samples: FloatArray, fresh: (Int) -> Unit, alive: () -> Boolean): String {
        draftVerified = null
        // 草稿用自己的一份识别器（1 个线程）和自己的锁：准确版重识别整轮（日语一次 20 秒窗口）时草稿不用等它。
        // D-023L 同一台机器成对比两轮：日语原文最长不动 22.3→10.3、19.1→11.3 秒，中文 5.2→3.4、5.0→3.4 秒，
        // 说完后全部定稿 日 18→12 秒、中 10～12→3～5 秒；D-025L 起默认打开。
        if (separateDraft) {
            // D-007E（长段线查 4e3b1e7 真机：开口到出字 1.0→2.1 秒）：小声/吵时快模型草稿认不出字（段前 4 秒仍为空 30%），
            // 英语放大超过 4 倍或正式识别正走抗噪模型时，草稿改用 Cohere Nano（2 线程；云端 4 秒录音 0.4 秒、8 秒 0.9 秒，2B 太慢不用）
            val nanoPack = noisyEnDraftPack(lang, samples)
            val pack = ModelCatalog.draftAsrPackFor(lang, models::isInstalled)
            if (nanoPack != null) {
                // 发热方案 A（用户 12-28 同意，D-009S）：小模型那份（切段刚认过）每拍照出字，Nano 只在说完小半句或每 1.2 秒核一遍（用户 12-30 由 1.5 改 1.2）。
                // 小模型没下载、给不出字（太小声认不出）时照旧每拍用 Nano
                val vnx = if (models.isInstalled(pack) && ModelCatalog.asrKind(pack) != AsrKind.COHERE_TRANSCRIBE)
                    screenFirst { draftLock.withLock {
                        if (!alive()) return ""
                        if (cutting) (sameCut(samples) ?: heard(pack, lang, samples)) else decodeWith(pack, draftRecognizer(pack, lang), gated(lang, samples))
                    } }.let { cleanup(it.text, lang) }
                else ""
                // Nano 还没加载好（几百 MB，要一两秒）：后台去加载，先只用小模型出字，别把第一句的草稿全挡住（D-019D）
                if (models.isInstalled(pack) && !nanoDraftReady(nanoPack, lang)) {
                    lastDraftModel = pack.id
                    return NoisyDraftMix.settled(vnx)
                }
                val mix = noisyMix
                synchronized(mix) { mix.begin(samples) }
                val check = vnx.isBlank() || synchronized(mix) { mix.shouldCheck(samples, vnx) }
                if (!check) {
                    lastDraftModel = pack.id + "+Nano核过"
                    return synchronized(mix) { draftVerified = mix.verified; mix.compose(vnx) }
                }
                lastDraftModel = nanoPack.id
                val r = synchronized(noisyDraftLock) { if (!alive()) return ""; decodeOnce(recognizerFor(nanoPack, lang, noisyDraftCache, NOISY_DRAFT_THREADS), gated(lang, samples)) }
                val nano = cleanup(r.text, lang)
                if (vnx.isBlank()) { draftVerified = null; return NoisyDraftMix.settled(nano) }
                return synchronized(mix) { mix.checked(samples, nano, vnx); draftVerified = mix.verified; mix.compose(vnx) }
            }
            if (models.isInstalled(pack) && ModelCatalog.asrKind(pack) != AsrKind.COHERE_TRANSCRIBE) {
                lastDraftModel = pack.id
                val r = screenFirst { draftLock.withLock {
                    if (!alive()) return ""
                    // heardAudio = 这次结果实际听的那截（可能比 samples 短一点），离结尾多远按它算
                    if (cutting) (sameCut(samples) ?: heard(pack, lang, samples)).also { r ->
                        fresh(FreshTail.count(r.tokens, r.timestamps, (heardAudio ?: samples).size / AudioCapture.SAMPLE_RATE.toFloat(), lang))
                    }
                    else when (val eng = draftRecognizer(pack, lang)) {
                        // D-005S 清单 D1：韩语、老挝语 TinyASR 草稿走流式会话，只推新来的录音（不裁头尾，开头要和上次对得上）
                        // D1：流式草稿先给韩语（本地真人录音量过：长段省 55%、错字更少）；
                        // D-001LO：老挝语也量了（真人录音 24 句三句连说，每段约 29 秒）：草稿用的处理器时间省 68%、最慢一拍 4.4→1.3 秒，
                        // 说完那一刻草稿字错率 2.6→3.3%（只是草稿，正式识别不变）；单句（约 9 秒）省不到两成。泰语没量，照旧整段重认
                        is TinyEngine -> if (lang == Lang.KO || lang == Lang.LO) com.offlinetranslator.app.core.PowerStats.track("识别（每次解码）") {
                            com.offlinetranslator.app.core.CpuShare.recognizing(recThreads[eng] ?: 1) { eng.draft(samples) }
                        } else decodeWith(pack, eng, gated(lang, samples))
                        else -> {
                            val x = gated(lang, samples)
                            decodeWith(pack, eng, x).also { r ->
                                // 尾巴裁过 = 话已经停了，最后一个字不算新；只裁了头也分不清，一样照旧全显示
                                if (x.size == samples.size) fresh(FreshTail.count(r.tokens, r.timestamps, x.size / AudioCapture.SAMPLE_RATE.toFloat(), lang))
                            }
                        }
                    }
                } }
                if (pack.id == ModelCatalog.ASR_SENSEVOICE.id && isNoSpeechTag(r.lang)) return ""
                return fixZh(cleanup(r.text, lang), lang, pack)
            }
        }
        // 不用单独那份了就放掉，别两份一起占内存
        if (!separateDraft) draftLock.withLock { draftPacks.toList().forEach { dropDraft(it) } }
        return recognizeDraftShared(lang, samples)
    }

    /** 切段（D-001D）能不能用：这种语言的草稿模型下载了，而且给得出每个词的时刻 */
    fun canHearWords(lang: Lang): Boolean = wordPackFor(lang) != null

    private fun wordPackFor(lang: Lang): ModelPack? =
        ModelCatalog.draftAsrPackFor(lang, models::isInstalled).takeIf { models.isInstalled(it) && ModelCatalog.asrKind(it) in WORD_TIME_KINDS }

    /** 这一轮收音按意思切段：草稿和切段用同一截录音，谁先认都留着给另一个用（[heard]） */
    @Volatile var cutting = false
    /** 上一次给切段认的录音和结果 */
    private var heardAudio: FloatArray? = null
    private var heardResult: OfflineRecognizerResult? = null
    /** 那次识别用了多久，折成采样数 */
    private var heardCost = 0

    /** 切段用的快识别（D-001D）：草稿那份识别器，返回没加工过的文字、词元和时刻 */
    fun hearWords(lang: Lang, samples: FloatArray, enough: Int = samples.size, alive: () -> Boolean = { true }): RawHeard? =
        com.offlinetranslator.app.core.PowerStats.track("切段识别（按意思切）", samples.size) { hearWordsImpl(lang, samples, enough, alive) }

    private fun hearWordsImpl(lang: Lang, samples: FloatArray, enough: Int, alive: () -> Boolean): RawHeard? {
        val pack = wordPackFor(lang) ?: return null
        // 屏幕草稿在等这份识别器时，切段先让一让（最多 1.5 秒）：切段的识别晚一点只是晚一点下刀，屏幕上的字停住用户马上看得见
        yieldToScreen()
        val r = draftLock.withLock { if (!alive()) return null; heardOf(samples, enough, samples.size) ?: heard(pack, lang, samples) }
        if (pack.id == ModelCatalog.ASR_SENSEVOICE.id && isNoSpeechTag(r.lang)) return RawHeard("", emptyArray(), FloatArray(0))
        return RawHeard(r.text, r.tokens, r.timestamps)
    }

    /** 上一次听语种的录音和结果（切段和屏幕草稿用同一截录音，只听一次）；拿着 [draftLock] 用 */
    private var toldAudio: FloatArray? = null
    private var toldResult: OfflineRecognizerResult? = null

    /** 连续对话按意思切段能不能用（D-004D）：两种语言都给得出词的时刻、装了 SenseVoice（它判断语种，顺带认出中文） */
    fun canTellWords(a: Lang, b: Lang): Boolean =
        setOf(a, b) == setOf(Lang.ZH, Lang.EN) && models.isInstalled(ModelCatalog.ASR_SENSEVOICE) && canHearWords(a) && canHearWords(b)

    /** 调用方拿着 [draftLock]：草稿那份不限定语种的 SenseVoice */
    private fun told(samples: FloatArray): OfflineRecognizerResult {
        toldResult?.let { if (toldAudio === samples) return it }
        val sv = ModelCatalog.ASR_SENSEVOICE
        return decodeWith(sv, draftRecognizer(sv, null), samples).also { toldAudio = samples; toldResult = it }
    }

    /** 中英两种里是哪种：按 [pickLang]；判成中文却没认出几个汉字的，多半是含糊的英语，用英语的快模型再听一遍核对。拿着 [draftLock] 用 */
    private fun tellLang(r: OfflineRecognizerResult, a: Lang, b: Lang, samples: FloatArray, hint: Lang?): Lang {
        if (isNoSpeechTag(r.lang) || r.text.isBlank()) return hint ?: a
        val lang = pickLang(r.lang, r.text, a, b, hint)
        if (lang != Lang.ZH || !fewHan(r.lang, r.text, samples.size / AudioCapture.SAMPLE_RATE.toFloat())) return lang
        if (latinOnly(r.text)) return Lang.EN
        val en = wordPackFor(Lang.EN)?.let { p -> runCatching { heard(p, Lang.EN, samples).text }.getOrNull() } ?: return lang
        return if (moreEnglish(r.lang, r.text, en)) Lang.EN else lang
    }

    /** 两种语言轮流说时听一截是哪种（判断规则同 [recognizeAuto]），连同它认出的字；没人声、没出字返回 null */
    fun tellWords(a: Lang, b: Lang, samples: FloatArray, hint: Lang?): Pair<Lang, RawHeard>? {
        yieldToScreen()
        val (lang, r) = draftLock.withLock { val r = told(samples); tellLang(r, a, b, samples, hint) to r }
        if (isNoSpeechTag(r.lang) || r.text.isBlank()) return null
        return lang to RawHeard(r.text, r.tokens, r.timestamps)
    }

    /** 两种语言轮流说、已经认定这段是中文：还用听语种那份 SenseVoice 的字，不另装一份固定中文的（草稿识别器最多留两份，三份会来回重新加载） */
    fun toldWords(samples: FloatArray, alive: () -> Boolean): RawHeard? {
        yieldToScreen()
        val r = draftLock.withLock { if (!alive()) return null; told(samples) }
        return if (isNoSpeechTag(r.lang)) RawHeard("", emptyArray(), FloatArray(0)) else RawHeard(r.text, r.tokens, r.timestamps)
    }

    /** 屏幕草稿：先听是哪种语言，中文直接用这次的字，英语再用英语的快模型认 */
    fun recognizeDraftEither(a: Lang, b: Lang, samples: FloatArray, hint: Lang?, fresh: (Int) -> Unit = {}, alive: () -> Boolean): Pair<Lang, String>? {
        val (lang, r) = screenFirst { draftLock.withLock { if (!alive()) return null; val r = told(samples); tellLang(r, a, b, samples, hint) to r } }
        if (isNoSpeechTag(r.lang) || r.text.isBlank()) return null
        if (lang != Lang.ZH) return lang to recognizeDraft(lang, samples, fresh, alive)
        lastDraftModel = ModelCatalog.ASR_SENSEVOICE.id
        fresh(FreshTail.count(r.tokens, r.timestamps, samples.size / AudioCapture.SAMPLE_RATE.toFloat(), lang))
        return lang to fixZh(cleanup(r.text, lang), lang, ModelCatalog.ASR_SENSEVOICE)
    }

    private val turnLock = Any()
    private var turnSense: com.offlinetranslator.app.cut.TurnSense? = null
    private var turnBroken = false

    /** 中文停顿处只听声音判断说完没有（D-001D）；其他语言、模型没下载时是 null，切段照旧看文字。[norm] = 读 assets/cut/turn-mvn.bin */
    fun turnScorer(lang: Lang, norm: () -> ByteArray): ((FloatArray) -> Float?)? {
        if (lang != Lang.ZH || !models.isInstalled(ModelCatalog.TURN_ZH)) return null
        return { x -> synchronized(turnLock) { turnModel(norm)?.let { m -> com.offlinetranslator.app.core.CpuShare.recognizing(1) { m.score(x) } } } }
    }

    private fun turnModel(norm: () -> ByteArray): com.offlinetranslator.app.cut.TurnSense? {
        turnSense?.let { return it }
        if (turnBroken) return null
        val f = models.findFile(ModelCatalog.TURN_ZH) { it.name.endsWith(".onnx") } ?: return null
        com.offlinetranslator.app.diag.LastUsed.step("加载 ${ModelCatalog.TURN_ZH.id}", sync = true)
        val front = com.offlinetranslator.app.cut.TurnSense.Front.read(norm())
        return com.offlinetranslator.app.cut.TurnSense.load(f.path, front).also { turnSense = it; turnBroken = it == null }
    }

    /**
     * 屏幕草稿直接用切段刚认过的结果（调用方拿着 [draftLock]）：一直说话时切段每 0.5 秒从段首认一遍，屏幕草稿也从段首认一遍，
     * 同一截录音在同一份识别器上认两次，一段越长越慢（7 秒的段一次 3 秒），模拟器中文原文贴着 6 秒门槛停住（D-001D）。
     * 两边从同一处开始、切段那次最多短 0.4 秒时就拿来用，草稿晚 0.4 秒以内。开头不同（中文段首多带了录音等）就自己认。
     */
    private fun sameCut(samples: FloatArray): OfflineRecognizerResult? =
        // 慢机器放宽：重认一次要多久，就允许旧结果短多久（最多 1 秒）——等重认完，屏幕上照样晚这么久，还多占一次识别器
        heardOf(samples, samples.size - maxOf(SHARE_SHORT, minOf(heardCost, AudioCapture.SAMPLE_RATE)), samples.size + AudioCapture.SAMPLE_RATE)

    /** 上一次认的录音和 [samples] 从同一处开头、长度在 [least]～[most] 采样之间，就把那次的结果拿来用 */
    private fun heardOf(samples: FloatArray, least: Int, most: Int): OfflineRecognizerResult? {
        val a = heardAudio ?: return null
        val r = heardResult ?: return null
        if (a.size < least || a.size > most) return null
        val both = minOf(a.size, samples.size)
        if (both == 0) return null
        // 头尾各看 0.1 秒：开头可能都是没声音的 0，只看开头会把别的段认成同一段
        for (i in 0 until minOf(SHARE_CHECK, both)) if (a[i] != samples[i] || a[both - 1 - i] != samples[both - 1 - i]) return null
        return r
    }

    /** 调用方拿着 [draftLock] */
    private fun heard(pack: ModelPack, lang: Lang, samples: FloatArray): OfflineRecognizerResult {
        heardResult?.let { if (heardAudio === samples) return it }
        val engine = draftRecognizer(pack, lang)
        val t0 = System.nanoTime()
        return decodeWith(pack, engine, samples).also {
            heardAudio = samples; heardResult = it
            heardCost = ((System.nanoTime() - t0) / 1e9 * AudioCapture.SAMPLE_RATE).toInt()
        }
    }

    /**
     * 按意思切出来的一段的正式识别（D-001D）：模型照平时的规则选。模型给得出词的时刻时，连同两侧多带的声音 [before]、[after] 一起听，
     * 再按时刻只留这一段的字，切口上的词拿前面的文字 [prev] 对一下——不丢半个，也不重复；给不出时刻的（Cohere 等）：按空格分词的语言带上切口前 2 秒，
     * 和前面的文字 [prev] 比着去掉重复的词；其余只听这一段。[said]、[sure] 见 [Heard.within]。
     */
    @Synchronized
    fun recognizePiece(lang: Lang, before: FloatArray, core: FloatArray, after: FloatArray, prev: String, said: String = "", sure: Boolean = false): String {
        if (before.isEmpty() && after.isEmpty()) return recognize(lang, core)
        val pack = finalPack(lang, core)
        if (ModelCatalog.asrKind(pack) !in WORD_TIME_KINDS) {
            val lead = minOf(before.size, AudioCapture.SAMPLE_RATE * 2)
            if (lang != Lang.EN || lead == 0 || prev.isBlank()) return recognize(lang, core)
            // I3：多带了切口前 2 秒的这条路不经过 recognizeGated，背景人声复核在这里也做一次（小模型只听这一段，和主模型同时跑）
            val check = ghostCheckStart(lang, pack, core)
            val r = try {
                decode(pack, before.copyOfRange(before.size - lead, before.size) + core, lang)
            } catch (e: Throwable) {
                check?.cancel(true); throw e
            }
            AsrStatus.set(lang.label, pack.title, null)
            val (text, how) = SeamMerge.trimHead(prev, fixZh(cleanup(r.text, lang), lang, pack), lead.toFloat() / AudioCapture.SAMPLE_RATE)
            // 对不上：不知道多带的 2 秒里是哪几个词，留着会重复一截，只听这一段再认一次（真机切口约五分之一对不上）
            if (how == "plain") { check?.cancel(true); return recognize(lang, core) }
            return if (ghostEn(text, check, core)) "" else text
        }
        val r = decode(pack, before + core + after, lang)
        AsrStatus.set(lang.label, pack.title, null)
        if (pack.id == ModelCatalog.ASR_SENSEVOICE.id && isNoSpeechTag(r.lang)) return ""
        // 英语模型给的时刻比真实晚约 0.27 秒
        val lag = if (lang == Lang.EN) 0.27 else 0.0
        val from = before.size / 16000.0
        var text = Heard.within(r.tokens, r.timestamps, if (before.isEmpty()) -1.0 else from + lag,
            if (after.isEmpty()) Double.MAX_VALUE else from + core.size / 16000.0 + lag, lang == Lang.ZH, prev, said, sure)
        // 录音差时带着前一段一起听，模型会把这一段开头几个字整个跳过：看着像漏了就单独再听一遍，补回来（约一成多的段）
        if (lang == Lang.ZH && (if (before.isEmpty()) text.isBlank() else Heard.suspect(r.tokens, r.timestamps, from, from + core.size / 16000.0))) {
            text = Heard.refill(text, decode(pack, core, lang).text, if (before.isEmpty()) "" else prev)
        }
        com.offlinetranslator.app.diag.AsrTrace.pieceCut(r.tokens, r.timestamps, if (before.isEmpty()) -1.0 else from + lag,   // 诊断记录（R115），只读
            if (after.isEmpty()) Double.MAX_VALUE else from + core.size / 16000.0 + lag, before.size, core.size, after.size, text, prev)
        if (ghostZh(pack, text, core)) return ""
        return fixZh(cleanup(text, lang), lang, pack)
    }

    /** 最近一次正式识别 / 草稿识别用的模型（诊断记录用） */
    @Volatile var lastModel: String? = null
        private set
    @Volatile var lastDraftModel: String? = null
        private set
    /**
     * 最近一次草稿里 Nano 核过的那截（发热方案 A，D-009S）：不是 null 时，草稿译文只翻这截，后面小模型的尾巴只显示不翻。
     * null = 这次草稿整段都由同一个模型认（照旧）。同一时间只做一拍草稿，调用方认完马上读。
     */
    @Volatile var draftVerified: String? = null
        private set
    /** 吵时英语草稿“小模型出字 + Nano 核”的这一段状态 */
    private val noisyMix = NoisyDraftMix()

    /**
     * 草稿和切段共用这一份快识别器，锁按先来后到（公平锁）：普通锁不排队，切段在后台一连串地认（停顿打分、看草稿、下刀前复核），
     * 每次放开锁马上又抢回去，屏幕草稿可能一直等不到，慢机器上中文原文 7～10 秒不动（D-001D 模拟器逐拍记录）。
     */
    private val draftLock = ReentrantLock(true)
    /**
     * 正在等 [draftLock] 的屏幕草稿有几个：切段（[hearWords]）看到有就先让。只靠公平锁不够：切段在后台一个接一个地认，
     * 屏幕草稿每次只排到一回，混元同时在翻时每次识别要一秒多，模拟器上中文原文仍 6.5～8.6 秒不动（合批三，D-001D）。
     */
    private val SHARE_SHORT = AudioCapture.SAMPLE_RATE * 2 / 5
    private val SHARE_CHECK = 1600
    private val screenWaiting = java.util.concurrent.atomic.AtomicInteger(0)

    /** 切段的识别让屏幕草稿先用（最多等 1.5 秒） */
    private fun yieldToScreen() {
        var waited = 0
        while (screenWaiting.get() > 0 && waited < 1500) { Thread.sleep(20); waited += 20 }
    }

    private inline fun <T> screenFirst(block: () -> T): T {
        screenWaiting.incrementAndGet()
        // 屏幕草稿识别时把这个线程调高一档：草稿那份识别器只用 1 个线程、就在调用的线程上算，混元同时在翻时
        // （中译英一段 6～7 秒）大家平分处理器，草稿一次从 0.7 秒拖到 3 秒（D-001D 模拟器）。调高后系统先让它算，混元只慢一点点
        val before = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrDefault(0)
        runCatching { android.os.Process.setThreadPriority(SCREEN_PRIORITY) }
        try { return block() } finally {
            screenWaiting.decrementAndGet()
            runCatching { android.os.Process.setThreadPriority(before) }
        }
    }
    /** 屏幕草稿识别时的线程优先级（比一般后台线程高，比收音、界面低） */
    private val SCREEN_PRIORITY = android.os.Process.THREAD_PRIORITY_DISPLAY
    /**
     * 吵时草稿 Nano 核对用几个线程：原来 2 个（每拍都跑，要快）；方案 A 后不是每拍跑了，改 1 个（发热下一批第 1 条，用户 12-28“可以就这样”）。
     * 云端同机 5 秒录音：2 线程快 27%，但处理器时间多 33%。真机单次多久看一键自测的 asr_threads 和诊断包。
     */
    private val NOISY_DRAFT_THREADS = 1
    /** 吵的时候出草稿的 Nano 单独一把锁：它一次 0.4～0.9 秒、半秒一拍，和切段共用一把锁时切段的识别排不上，只能拖到 16 秒硬切（D-001D） */
    private val noisyDraftLock = Any()
    @Volatile private var nanoLoading = false

    /** 吵时草稿那份 Nano 加载好没有；没有就开个后台线程去加载，返回 false。加载失败的下次再试 */
    private fun nanoDraftReady(pack: ModelPack, lang: Lang): Boolean {
        if (nanoLoading) return false
        if (synchronized(noisyDraftLock) { recognizerKey(pack, lang) in noisyDraftCache }) return true
        nanoLoading = true
        Thread({
            try {
                synchronized(noisyDraftLock) { recognizerFor(pack, lang, noisyDraftCache, NOISY_DRAFT_THREADS) }
            } catch (e: Throwable) {
                android.util.Log.w("SpeechRecognizer", "吵时草稿模型加载失败", e)
            } finally { nanoLoading = false }
        }, "nano-draft-load").start()
        return false
    }
    private val noisyDraftCache = HashMap<String, AsrEngine>()
    private val draftCache = HashMap<String, AsrEngine>()
    private val draftPacks = ArrayList<String>()

    /**
     * 草稿那份识别器最多留两种模型（一场对话就两种语言）：换到第三种就把最久没用的那种放掉（R96；原来两种一起放，
     * 英语一吵换 Nano 时连中文那份也放了，下一句中文的草稿要多等一次加载）。
     * 不放的话换几次语言内存一直涨（云端模拟器 6 GB 内存，英→中→日 第三种加载时 App 涨到 4.3 GB 被系统杀掉）。调用方拿着 draftLock。
     */
    /** 英语标准档草稿该不该换 Cohere Nano：自动模式下按同一规则现在就算吵（[ModelCatalog.EnFastRoute.decide]），或上一段正式识别走的是抗噪模型 */
    private fun noisyEnDraftPack(lang: Lang, samples: FloatArray): ModelPack? {
        if (lang != Lang.EN) return null
        // 高质量档正式识别固定用大号，没有“上一段走哪个”可跟，只看现在吵不吵（R96：原来高质量档吵时草稿也只用小模型）
        val std = tier() == QualityTier.STANDARD
        val forced = noisyModePack(lang) != null   // 嘈杂开关开着：正式识别每句都用抗噪模型，草稿也按“吵”走（小模型出字 + Nano 核对）
        if (std && !forced && enAsrMode() != ModelCatalog.EnAsrMode.AUTO) return null
        val nano = ModelCatalog.ASR_EN_COHERE_NANO
        if (!models.isInstalled(nano)) return null
        // 提前防热（发热下一批第 3 条）：手机快热了，草稿只用小模型（正式识别照旧按吵不吵选）
        if (com.offlinetranslator.app.core.ThermalGuard.warm()) return null
        val noisy = forced || (std && !enRoute.lastFast) ||
            !ModelCatalog.EnFastRoute.decide(rawSnr(), gainNow(), AudioSnr.estimate(samples))
        return if (noisy) nano else null
    }

    private fun draftRecognizer(pack: ModelPack, lang: Lang?): AsrEngine {
        // 按识别器算（不是按模型包）：SenseVoice 固定中文、固定韩语是两份（R94）
        val key = recognizerKey(pack, lang)
        if (!draftPacks.remove(key)) while (draftPacks.size >= 2) dropDraft(draftPacks.first())
        draftPacks.add(key)   // 最近用的放最后
        return recognizerFor(pack, lang, draftCache, 1)
    }

    /** 放掉草稿用的一份识别器。调用方拿着 draftLock */
    private fun dropDraft(key: String) {
        warmedAt.keys.removeAll { it.startsWith("draft|${key.substringBefore('@')}|") }
        draftCache.remove(key)?.release()
        draftPacks.remove(key)
    }

    @Synchronized
    private fun recognizeDraftShared(lang: Lang, samples: FloatArray): String {
        // 草稿一律用这种语言最快的那个模型，不按噪声换成抗噪的大模型（英语吵时的大模型识别一次要一两秒，
        // 草稿半秒一次等不起，还占着识别器耽误准确版；RW14）。停顿处的准确版照常按噪声选模型。
        val pack = ModelCatalog.draftAsrPackFor(lang, models::isInstalled)
        if (!models.isInstalled(pack)) return if (tier() != QualityTier.HIGH) recognize(lang, samples) else ""
        lastDraftModel = pack.id + "（共用）"
        val r = decode(pack, gated(lang, samples), lang)
        if (pack.id == ModelCatalog.ASR_SENSEVOICE.id && isNoSpeechTag(r.lang)) return ""
        return fixZh(cleanup(r.text, lang), lang, pack)
    }

    /** 高质量档这种语言的识别模型下载了没有（文件翻译界面提示用） */
    fun hasAccurateModel(lang: Lang): Boolean = models.isInstalled(usablePack(lang, QualityTier.HIGH))

    /**
     * [orig] 是原段（老挝语安静判断看它的信噪比），[x] 是 [AudioGate.trim] 切掉首尾旁人说话后的段（交给识别）。
     * D-008L：噪声矩阵 talker 20 dB 中 34.4→31.0、英 41.4→39.1、泰 29.6→28.2，干净不变；
     * 只切同一段里首尾明显更轻且真有声音的部分，不丢整段（用户 12-17：可能有多人对话）。和 app_chain.loudness_gate 一致。
     */
    /**
     * 按这段录音的噪声在专用模型和 SenseVoice 之间二选一：英语标准档按设置选 VoxNexus / SenseVoice（D-010L）；
     * （12-28 起普通话两档都全程用小米，不再按噪声切 Qwen3-ASR。）其他情况、或快模型都没下载时原样返回 [pack]。
     */
    private fun routed(lang: Lang, orig: FloatArray, pack: ModelPack, level: QualityTier = tier()): ModelPack {
        // D-014L：韩语标准档 / 越南语两档，吵时（估不出也算）换 Cohere（Nano / 2.0），安静时用快模型；没下载就照旧。
        // D-016L：老挝语没被 quietPackFor 接走的段（不够安静）都换老挝 FastConformer（门槛正无穷），没下载仍用泰语 Zipformer
        ModelCatalog.noisyAsrPackFor(lang, level, pack)?.let { noisy ->
            if (!models.isInstalled(noisy)) return pack
            return if (quietEnough(orig, ModelCatalog.fastMinSnrDb(lang))) pack else noisy
        }
        if (lang != Lang.EN || level != QualityTier.STANDARD || pack.id != ModelCatalog.ASR_EN_VNX.id) return pack
        // D-004E：很吵时换 Cohere Nano（2B 在 arm64 崩，见 ModelCatalog.ASR_EN_COHERE_NANO），没下载就 Unified / SenseVoice
        val noisy = ModelCatalog.noisyEnPack(enNoisyFast(), models::isInstalled)
        if (!models.isInstalled(noisy)) return pack
        // R115 印度口音档：安静时用的“快模型”换成 Nano（没下载就照旧小模型）
        val quiet = ModelCatalog.ASR_EN_COHERE_NANO.takeIf { enIndianAccent() && models.isInstalled(it) } ?: pack
        val mode = enAsrMode()
        if (mode != ModelCatalog.EnAsrMode.AUTO) return if (ModelCatalog.useEnFast(mode, null)) quiet else noisy
        // D-009E（真机诊断 4e3b1e7）：看放大前的信噪比 + 放大 ≥8 倍算吵，不再有迟滞
        val raw = rawSnr(); val gain = gainNow(); val snr = AudioSnr.estimate(orig)
        val was = enRoute.lastFast
        val fast = enRoute.useFast(raw, gain, snr)
        if (fast != was) Log.i("EnRoute", "英语选模型 → ${if (fast) "快模型" else "抗噪模型"}：放大前信噪比=$raw 放大=$gain 整段信噪比=$snr")
        return if (fast) quiet else noisy
    }

    /** 这个模型刚才加载不了、已经记下不用（TinyASR / 大 Cohere）：再选一次就会选到替补 */
    private fun gaveUp(pack: ModelPack): Boolean = when {
        ModelCatalog.asrKind(pack) == AsrKind.TINY -> ModelCatalog.tinyBroken
        pack.id == ModelCatalog.ASR_EN_COHERE.id -> ModelCatalog.cohere2bBroken
        else -> false
    }

    private fun recognizeGated(lang: Lang, orig: FloatArray, x: FloatArray, retry: Boolean = true): String {
        val pack = finalPack(lang, orig)
        // 英语吵时的小模型复核和主模型同时跑（12-28 真机 b70b46e：先后跑让识别中位 0.35→0.58 秒）
        val check = ghostCheckStart(lang, pack, x)
        val r = try {
            decode(pack, x, lang)
        } catch (e: IOException) {
            check?.cancel(true)
            // 加载不了时 recognizerFor 已记下不用它：这句马上改用替补模型重来，不让这句话丢掉
            if (!retry || !gaveUp(pack)) throw e
            return recognizeGated(lang, orig, x, retry = false)
        }
        AsrStatus.set(lang.label, pack.title, if (pack.id == ModelCatalog.ASR_SENSEVOICE.id && pack.id != packFor(lang).id) tr("{0} 还没下载", packFor(lang).title) else null)
        if (pack.id == ModelCatalog.ASR_SENSEVOICE.id && isNoSpeechTag(r.lang)) return ""
        if (ghostZh(pack, r.text, x)) return ""
        // I3：越南语快速档只出一个没意思的语气词、又占了很长一段 → 多半是噪声（见 [VnGhost]）
        if (pack.id == ModelCatalog.ASR_VI.id && VnGhost.isGhost(r.text, x.size.toDouble() / AudioCapture.SAMPLE_RATE)) return ""
        if (ghostEn(r.text, check, orig)) return ""
        // G2：泰语识别不出空格，按录音里的停顿补上，翻译才断得开句（见 [ThaiSpacer]）
        val text = if (pack.id == ModelCatalog.ASR_TH.id) ThaiSpacer.spaced(r.tokens, r.timestamps, x) ?: r.text else r.text
        return fixZh(cleanup(text, lang), lang, pack)
    }

    /**
     * I3（12-27）：英语快速档吵时 Cohere（Nano / 2B）听出的段，让 VoxNexus 小模型再听一遍；两边的词对不上（[EnGhost]），
     * 多半是背景人声、电视被编成了通顺英文 → 当没听清（不翻译、气泡显示“没听清”几秒，诊断记一行）。
     * 小模型 24M，平时就是英语主模型、已经加载好；没下载或出错时不复核、保留原结果。
     * 真机（12-28 b70b46e）一段 15–30 秒的话小模型要 0.2 秒上下，先后跑会把识别拖慢这么多 → 改成和主模型同时跑（[ghostCheckStart]），
     * 等主模型出完再取小模型的结果，耗时约等于两者里慢的那个（主模型）；也不再把“上一次用的模型”记成小模型（以前耗时行会写错）。
     */
    private fun ghostEn(text: String, check: java.util.concurrent.Future<String>?, orig: FloatArray? = null): Boolean {
        if (check == null) return false
        if (EnGhost.words(text).isEmpty()) { check.cancel(true); return false }
        return runCatching {
            val heard = check.get(5, java.util.concurrent.TimeUnit.SECONDS)
            // D-028E：对不上时再让 SenseVoice 判语种，说是英语就留下（很小声时小模型常整段认不出，真话被丢）
            val lid = if (EnGhost.ghost(text, heard) && orig != null) ghostLid(orig) else null
            val g = EnGhost.ghost(text, heard, lid)
            if (orig != null) ghostReuseProbe(text, heard, EnGhost.ghost(text, heard), orig)
            EnGhost.note(text, heard, g)
            if (!g && EnGhost.ghost(text, heard)) { EnGhost.kept++; Log.i("EnGhost", "小模型对不上（${"%.2f".format(EnGhost.agree(text, heard))}），SenseVoice 判 ${lid ?: "不出"}，留下") }
            if (g) Log.i("EnGhost", "当没听清：两边对上 ${"%.2f".format(EnGhost.agree(text, heard))}，SenseVoice 判 $lid")
            g
        }.getOrDefault(false)
    }

    /** SenseVoice 判这段是什么语言（不限定语种那份，草稿和判语种本来就用它）；没下载或出错返回 null（拿不准，留下） */
    private fun ghostLid(x: FloatArray): String? {
        val sv = ModelCatalog.ASR_SENSEVOICE
        if (!models.isInstalled(sv)) return null
        return runCatching {
            val r = if (separateDraft) draftLock.withLock { decodeOnce(draftRecognizer(sv, null), x) } else decodeOnce(recognizerFor(sv, null), x)
            r.lang.ifBlank { null }   // “没有人声”也照样交回去：两个模型都说没人说话才算确定是噪声
        }.getOrNull()
    }

    /** 要复核就先在主线程拿好小模型识别器（识别器缓存不是线程安全的），再交给后台线程解码；不用复核返回 null */
    private fun ghostCheckStart(lang: Lang, pack: ModelPack, x: FloatArray): java.util.concurrent.Future<String>? {
        val vnx = ModelCatalog.ASR_EN_VNX
        if (lang != Lang.EN || tier() != QualityTier.STANDARD || ModelCatalog.asrKind(pack) != ModelCatalog.AsrKind.COHERE_TRANSCRIBE) return null
        if (packFor(Lang.EN).id != vnx.id || !models.isInstalled(vnx)) return null
        val rec = runCatching { recognizerFor(vnx, Lang.EN) }.getOrNull() ?: return null
        return runCatching { ghostPool.submit<String> { decodeOnce(rec, x).text } }.getOrNull()
    }

    /** 英语复核小模型用的后台线程（一次只复核一段） */
    private val ghostPool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "en-ghost-check").apply { isDaemon = true } }

    /**
     * 发热下一批第 2 条（用户 12-28“可以就这样”）：正式识别里小模型复核想直接用切段刚认过的同一截录音的结果，不再认一遍。
     * 协调者要求“先比对复用的结果和现在正式识别出的结果，两边一样才上”：这一版只比对、不替换——
     * 切段那份结果和这段录音同一个开头、长短差不到 0.4 秒时，记一行 ghost_reuse（两份文字一不一样、当不当没听清一不一样，不记内容），
     * 结果照旧用刚认的。诊断包和时间线测试里两边一致了，再改成直接用切段那份。
     */
    private fun ghostReuseProbe(text: String, check: String, verdict: Boolean, audio: FloatArray) {
        if (!separateDraft || !draftLock.tryLock()) return
        val hit = try { heardOf(audio, audio.size - SHARE_SHORT, audio.size + SHARE_SHORT) } finally { draftLock.unlock() }
        val r = hit ?: return
        val reused = r.text
        val sameText = EnGhost.words(reused) == EnGhost.words(check)
        val sameVerdict = EnGhost.ghost(text, reused) == verdict
        ghostReuseStats.let { synchronized(it) { it[0]++; if (sameText) it[1]++; if (sameVerdict) it[2]++ } }
        com.offlinetranslator.app.diag.DiagJournal.record("ghost_reuse", mapOf("sameText" to sameText, "sameVerdict" to sameVerdict,
            "agree" to "%.2f".format(EnGhost.agree(check, reused))))
    }

    /** ghost_reuse 比对计数：[次数, 文字一样, 结论一样]（时间线测试读） */
    val ghostReuseStats = IntArray(3)

    /**
     * 小米普通话模型只听出一两个字时让 SenseVoice 复核（见 [ZhRescue]）：它也没听到字就当没人说话。
     * 用草稿那份识别器（中文草稿本来就是它，已经加载好）；没下载或出错时不复核、保留原结果。
     */
    private fun ghostZh(pack: ModelPack, text: String, x: FloatArray): Boolean {
        val sv = ModelCatalog.ASR_SENSEVOICE
        if (pack.id != ModelCatalog.ASR_ZH_XM.id || !ZhRescue.doubtful(text) || !models.isInstalled(sv)) return false
        return runCatching {
            val r = if (separateDraft) draftLock.withLock { decodeOnce(draftRecognizer(sv, Lang.ZH), x) }
            else decodeOnce(recognizerFor(sv, Lang.ZH), x)
            isNoSpeechTag(r.lang) || ZhRescue.letters(cleanup(r.text, Lang.ZH)) == 0
        }.getOrDefault(false)
    }

    /**
     * 自动模式：不知道是谁在说，先用 SenseVoice（自带语种判断）识别，判断出是 a 还是 b；
     * - 判断出的语言在当前档位由 SenseVoice 识别：直接用这次的文字；
     * - 判断出的语言有专用模型（如高质量档的英语/日语 Parakeet）：用专用模型重新识别同一段音频，
     *   专用模型没下载或加载失败时仍用 SenseVoice 的文字；
     * - 判断是越南语/泰语这类 SenseVoice 不支持的语言：用对应模型重新识别。
     *   有越南语/泰语时，SenseVoice 说是中/英/日/韩还要用 Whisper 复核一次（见 [pickLangAssisted]）。
     * 需要 a、b 至少有一个是中/英/日。
     *
     * @param lastSpeakerLang 上一句（已完成的）说话方的语言；语种标签和文字都判断不了时，
     *   按“对话通常轮流说”推断这一句是另一方说的。不知道就传 null。
     * @param draft 边说边出的草稿：普通话直接用判断语种那次 SenseVoice 的文字，不再用小米多认一遍（和按键说话的草稿一致）
     * @return 判断出的语言和识别文字；SenseVoice 判断为没有人声时文字为空字符串。
     */
    @Synchronized
    fun recognizeAuto(a: Lang, b: Lang, samples: FloatArray, lastSpeakerLang: Lang? = null, draft: Boolean = false): Pair<Lang, String> {
        if (!canAutoDetect(a, b)) throw IOException(tr("自动识别需要其中一种语言是中文、英语、日语或韩语（泰语和老挝语之间分不出来）"))
        val x = AudioGate.trim(samples)   // 切掉段首段尾旁人说话；语种判断和识别都用它，老挝安静判断用原段
        // 有老挝/印地/马来语：SenseVoice 不认识它们（印地、马来一律标成英语），改用 Whisper 判断语种，再用该语言的模型识别。
        // Whisper 语种模型没下载时，若另一种是 SenseVoice 能判断的语言（中/日/韩），仍按原来的办法判断
        if ((a in ModelCatalog.WHISPER_LID_LANGS || b in ModelCatalog.WHISPER_LID_LANGS) &&
            (models.isInstalled(ModelCatalog.LID_WHISPER) || !(isSenseVoice(a) || isSenseVoice(b)))
        ) {
            // 只听开头几秒的语言（LangModule.lidHeadSeconds，量过不掉判对率才给）截一下再判，省 Whisper 时间
            val head = listOfNotNull(Langs.of(a).lidHeadSeconds, Langs.of(b).lidHeadSeconds).minOrNull()
            val lidIn = if (head != null && x.size > (head * AudioCapture.SAMPLE_RATE).toInt()) x.copyOf((head * AudioCapture.SAMPLE_RATE).toInt()) else x
            val code = runCatching { whisperLang(lidIn) }
                .onFailure { android.util.Log.w("SpeechRecognizer", "Whisper 语种判断失败", it) }
                .getOrDefault("")
            // 中文（12-25 起日语、韩语也是）+ 老挝/印地/马来：Whisper 把中文（尤其外放、嘈杂时）听成英语/日语等别的语言时，以前一律算对方语言，
            // 真人录音实测 12.5% 的中文被当成老挝/印地语。Whisper 说的既不是中文、也不是对方那一族语言时，
            // 再看 SenseVoice（它认中文很准）：说是中文就按中文（D-006L，lid-speed 报告：中文判对 87.5%→96%）
            if (needsSenseVoiceCheck(code, a, b) && models.isInstalled(ModelCatalog.ASR_SENSEVOICE)) {
                val r = runCatching { decode(ModelCatalog.ASR_SENSEVOICE, x) }.getOrNull()
                val own = r?.let { pickLangWhisperChecked(code, it.lang, a, b, lastSpeakerLang) }
                // 标准档的中文就用 SenseVoice，直接拿这次的文字；日语、韩语和高质量档中文按平时的选法认
                if (r != null && own != null && own.code in ASIAN_TAGS && !(own == Lang.ZH && packFor(own).id == ModelCatalog.ASR_SENSEVOICE.id)) {
                    return own to if (isNoSpeechTag(r.lang)) "" else recognizeGated(own, samples, x)
                }
                if (r != null && own == Lang.ZH) {
                    AsrStatus.set(Lang.ZH.label, ModelCatalog.ASR_SENSEVOICE.title)
                    if (isNoSpeechTag(r.lang)) return Lang.ZH to ""
                    return Lang.ZH to fixZh(cleanup(r.text, Lang.ZH), Lang.ZH, ModelCatalog.ASR_SENSEVOICE)
                }
            }
            val picked = pickLangWhisper(code, a, b, lastSpeakerLang)
            return picked to recognizeGated(picked, samples, if (Langs.of(picked).softEdge) gated(picked, samples) else x)
        }
        val r = decode(ModelCatalog.ASR_SENSEVOICE, x)
        var picked = pickLang(r.lang, r.text, a, b, lastSpeakerLang)
        // 越南语/泰语 + 中英日韩：SenseVoice 不认识越南语/泰语，常把它们标成粤语/中文（真人录音实测越南语 76%、泰语 60%）。
        // 它说是中/英/日/韩时用 Whisper 复核；语种模型没下载或出错时维持 SenseVoice 的判断
        if ((isSenseVoice(picked) || taggedThirdLang(r.lang, a, b)) && ModelCatalog.needsWhisperAssist(listOf(a, b)) && models.isInstalled(ModelCatalog.LID_WHISPER)) {
            val code = runCatching { whisperLang(x) }
                .onFailure { android.util.Log.w("SpeechRecognizer", "Whisper 语种复核失败", it) }
                .getOrDefault("")
            picked = pickLangAssisted(r.lang, r.text, code, a, b, lastSpeakerLang)
        }
        // 两种语言都是 SenseVoice 能判断的语言时，它说“没有人声”就不再做别的；
        // 有越南语/泰语时 SenseVoice 的判断不可靠，仍交给对应模型识别
        if (isNoSpeechTag(r.lang) && isSenseVoice(a) && isSenseVoice(b)) return picked to ""
        if (!isSenseVoice(picked)) return picked to recognizeGated(picked, samples, if (Langs.of(picked).softEdge) gated(picked, samples) else x)
        // R96：大号没下完时先用已装好的 Nano（和按键说话同一套兜底），原来自动模式直接退到 SenseVoice
        val pack = noisyModePack(picked) ?: effectivePackFor(picked).let { if (models.isInstalled(it)) routed(picked, samples, it) else it }
        if (draft && pack.id == ModelCatalog.ASR_ZH_XM.id)
            return picked to fixZh(cleanup(senseVoiceText(r, picked, x), picked), picked, ModelCatalog.ASR_SENSEVOICE)
        if (pack.id == ModelCatalog.ASR_SENSEVOICE.id || !models.isInstalled(pack)) {
            AsrStatus.set(
                picked.label, ModelCatalog.ASR_SENSEVOICE.title,
                packFor(picked).let { if (!models.isInstalled(it)) tr("{0} 还没下载", it.title) else null },
            )
            return picked to fixZh(cleanup(senseVoiceText(r, picked, x), picked), picked, ModelCatalog.ASR_SENSEVOICE)
        }
        // 专用模型加载或识别出错（如内存不足）时不让这句话失败，退回 SenseVoice 的结果
        // 专用模型的结果同样要过后处理（英语的口语钟点、常见听错）：以前这条路漏了，高质量档自动模式下英语后处理不生效
        val text = try {
            val t = decode(pack, x, picked).text
            (if (ghostZh(pack, t, x)) "" else fixZh(cleanup(t, picked), picked, pack)).also { AsrStatus.set(picked.label, pack.title) }
        } catch (e: Exception) {
            android.util.Log.w("SpeechRecognizer", "专用识别模型出错，退回 SenseVoice", e)
            AsrStatus.set(picked.label, ModelCatalog.ASR_SENSEVOICE.title, tr("{0} 加载或识别出错（{1}）", pack.title, e.message ?: e.javaClass.simpleName))
            fixZh(cleanup(senseVoiceText(r, picked, x), picked), picked, ModelCatalog.ASR_SENSEVOICE)
        }
        return picked to text
    }

    /**
     * 自动模式里 SenseVoice 已经认过一遍、判断出是 [picked]：标签对得上就直接用这次的文字（不多花时间）；
     * 对不上（外放、嘈杂时常标成粤语/日语/韩语，文字也跟着写错）就按判断出的语言固定语种再认一遍（R94）。
     * 标成英语但按“夹英文词的中文”算中文的（见 [pickLang] J9）保留原文字，免得英文词丢掉。
     */
    private fun senseVoiceText(auto: OfflineRecognizerResult, picked: Lang, x: FloatArray): String {
        val want = senseVoiceLang(picked)
        val tag = auto.lang.replace(Regex("[<|>]"), "").trim().lowercase()
        if (want == AUTO_LANG || tag == want || (picked == Lang.ZH && tag == "en")) return auto.text
        return runCatching { decode(ModelCatalog.ASR_SENSEVOICE, x, picked).text }.getOrDefault(auto.text)
    }

    /**
     * [lang] 是已知的说话语言（按了哪个语言的按钮），决定用哪份识别器（见 [recognizerKey]）；
     * 不传 = 还不知道是哪种语言：SenseVoice 自己判断语种，Cohere 按阿拉伯语
     */
    private fun decode(pack: ModelPack, samples: FloatArray, lang: Lang? = null): OfflineRecognizerResult {
        val rec = recognizerFor(pack, lang)
        lastModel = pack.id
        com.offlinetranslator.app.diag.LastUsed.step("识别 ${pack.id}${lang?.let { "@" + it.name } ?: ""}")
        val t0 = System.nanoTime()
        val r = decodeWith(pack, rec, lang?.let { noisyDenoised(it, samples) } ?: samples)
        com.offlinetranslator.app.diag.AsrTrace.onDecoded(pack.id, lang?.code, samples.size, r.text, r.tokens, r.timestamps, t0)   // 诊断记录（R115），只读
        // D-001Y：韩语耳语 TinyASR 常整段不出字，换 SenseVoice 补听一遍；只在正式识别这条路补，草稿不拿识别锁、不能动共用的识别器（见 [TinyText.koNeedsRescue]）
        if (pack.id == ModelCatalog.ASR_KO_TINY.id && models.isInstalled(ModelCatalog.ASR_SENSEVOICE) &&
            TinyText.koNeedsRescue(r.text, samples.size.toDouble() / AudioCapture.SAMPLE_RATE, AudioSnr.estimate(samples))
        ) {
            val sv = runCatching { decodeOnce(recognizerFor(ModelCatalog.ASR_SENSEVOICE, lang), samples) }
                .onFailure { Log.w("SpeechRecognizer", "韩语补听出错，用原来的结果", it) }.getOrNull()
            if (sv != null && !isNoSpeechTag(sv.lang) && TinyText.koRescueBetter(r.text, sv.text)) {
                lastModel = ModelCatalog.ASR_SENSEVOICE.id
                return sv
            }
        }
        // D-001T：老挝语 TinyASR 吵时常整段不出字，换老挝语 FastConformer 再听一遍（见 [TinyText.loNeedsRescue]）；同样只在正式识别这条路补
        if (pack.id == ModelCatalog.ASR_LO_TINY.id && TinyText.loNeedsRescue(r.text) && models.isInstalled(ModelCatalog.ASR_LO_RESCUE)) {
            val fc = runCatching { decodeOnce(recognizerFor(ModelCatalog.ASR_LO_RESCUE, lang), samples) }
                .onFailure { Log.w("SpeechRecognizer", "老挝语再听出错，用原来的结果", it) }.getOrNull()
            if (fc != null && TinyText.loRescueBetter(fc.text)) {
                lastModel = ModelCatalog.ASR_LO_RESCUE.id
                return fc
            }
        }
        return r
    }

    /** 按模型的脾气解一段：正式识别和草稿都走这里，免得草稿那条路漏掉切段（小米超过 20 秒会让 App 退出） */
    private fun decodeWith(pack: ModelPack, rec: AsrEngine, samples: FloatArray): OfflineRecognizerResult {
        // Cohere 类模型 sherpa 每秒最多出 6 个词元，阿拉伯语说得密会被截掉后半句：被截就补底噪重解（CohereCap）
        if (ModelCatalog.asrKind(pack) == AsrKind.COHERE_TRANSCRIBE) {
            return CohereCap.decode(samples, { it.tokens.size }) { decodeOnce(rec, it) }
        }
        if (ModelCatalog.asrKind(pack) == AsrKind.ZIPFORMER_CTC) return decodeZhXm(rec, samples)
        return decodeOnce(rec, samples)
    }

    /** 小米普通话模型（[ZhRescue]）：偏小声的段先调足音量；一次最多听 20 秒，更长的切开分别认再接起来 */
    private fun decodeZhXm(rec: AsrEngine, samples: FloatArray): OfflineRecognizerResult {
        val x = ZhRescue.boost(samples)
        val cuts = ZhRescue.pieces(x)
        if (cuts.size == 1) return decodeOnce(rec, ZhRescue.padded(x))
        val rs = cuts.map { (a, b) -> decodeOnce(rec, ZhRescue.padded(x.copyOfRange(a, b))) }
        return rs[0].copy(
            text = ZhRescue.join(rs.map { it.text }),
            tokens = rs.flatMap { it.tokens.toList() }.toTypedArray(),
            timestamps = rs.flatMapIndexed { i, r -> r.timestamps.map { it + cuts[i][0] / AudioCapture.SAMPLE_RATE.toFloat() } }.toFloatArray(),
        )
    }

    /** 只在亲密模式开时才用的识别热词（目前只有越南语成人词，D-001O），按识别器存 */
    private val intimateHotwords = java.util.Collections.synchronizedMap(java.util.WeakHashMap<AsrEngine, String>())

    /** 每个识别器开了几个线程，解码时报给 [com.offlinetranslator.app.core.CpuShare]，翻译让出这些核（TinyASR 也一样） */
    private val recThreads = java.util.Collections.synchronizedMap(java.util.WeakHashMap<AsrEngine, Int>())

    /**
     * B4（12-27）：认“我的词表”的识别器 → 它认的语言（英语 VoxNexus、越南语 Zipformer 当热词；韩语、老挝 TinyASR 当上下文偏向）。
     * 整张新词表不给（英语 782 条时普通录音错字 12.79→13.01%，还冒出 Rome→room），只给用户自己加的这种语言的词，最多 [USER_HOT_MAX] 个。
     */
    private val userHotLang = java.util.Collections.synchronizedMap(java.util.WeakHashMap<AsrEngine, Lang>())

    private fun decodeOnce(rec: AsrEngine, samples: FloatArray): OfflineRecognizerResult =
        com.offlinetranslator.app.core.PowerStats.track("识别（每次解码）", samples.size) {
            com.offlinetranslator.app.core.CpuShare.recognizing(recThreads[rec] ?: 2) {
                val intimate = AdultContext.forced
                val user = userHotLang[rec]?.let { userHotwords(com.offlinetranslator.app.mt.UserWords.all, it, intimate) }
                val hot = listOfNotNull(if (intimate) intimateHotwords[rec] else null, user).filter { it.isNotEmpty() }.joinToString("/")
                rec.decode(samples, hot.ifEmpty { null })
            }
        }

    /**
     * 一键自测用（发热下一批第 1 条）：这种语言正式识别会用的模型（英语再加吵时的 Nano），各开 [counts] 个线程认同一段录音，
     * 记每次用时和整个进程的处理器时间（先认一遍预热，再取两遍平均）。只量不改设置：真机数字回来再定正式识别用几个线程。
     * 每份临时识别器量完就放掉。返回每行：模型、线程数、现在默认的线程数、每次毫秒、每次处理器毫秒。
     */
    @Synchronized
    fun threadSweep(lang: Lang, samples: FloatArray, counts: List<Int>): List<Map<String, Any>> {
        val packs = listOfNotNull(effectivePackFor(lang), if (lang == Lang.EN) ModelCatalog.ASR_EN_COHERE_NANO else null)
            .filter { models.isInstalled(it) }.distinctBy { it.id }
        val out = ArrayList<Map<String, Any>>()
        val x = gated(lang, samples)
        for (pack in packs) for (n in counts) {
            val tmp = HashMap<String, AsrEngine>()
            runCatching {
                val rec = recognizerFor(pack, lang, tmp, n)
                decodeWith(pack, rec, x)
                val c0 = android.os.Process.getElapsedCpuTime()
                val t0 = System.nanoTime()
                repeat(2) { decodeWith(pack, rec, x) }
                val wall = (System.nanoTime() - t0) / 2_000_000
                val cpu = (android.os.Process.getElapsedCpuTime() - c0) / 2
                out.add(mapOf("model" to pack.id, "threads" to n, "default" to threadsFor(ModelCatalog.asrKind(pack)),
                    "ms" to wall, "cpu_ms" to cpu, "audio_s" to x.size / AudioCapture.SAMPLE_RATE.toDouble()))
            }.onFailure { Log.w("SpeechRecognizer", "自测量线程数出错 ${pack.id} $n", it) }
            tmp.values.forEach { it.release() }
        }
        return out
    }

    /** 现在内存里有哪些识别模型（R103 资源使用：换语言后核对旧的放没放掉；诊断用） */
    @Synchronized
    fun loadedSummary(): String = buildString {
        append("识别=").append(cache.keys.sorted().joinToString(","))
        append(" 草稿=").append(runCatching { draftPacks.toList() }.getOrDefault(emptyList()).joinToString(","))
        append(" 吵时草稿=").append(synchronized(noisyDraftLock) { noisyDraftCache.keys.toList() }.joinToString(","))
        if (lid != null) append(" 语种判断=whisper")
    }

    /** 只保留当前两种语言（当前档位）需要的模型，其余释放掉省内存 */
    @Synchronized
    fun retainOnly(langs: Collection<Lang>) {
        val keep = ModelCatalog.keepPacksFor(langs, tier(), models::isInstalled).map { it.id }.toSet()
        warmedAt.clear()
        cache.keys.filterNot { ModelCatalog.keepRecognizer(it, keep, langs) }.forEach { cache.remove(it)?.release() }
        // R96：草稿那份和语种判断模型原来不管，换了语言还占着内存（Nano 约 500 MB、Whisper 约 200 MB）
        draftLock.withLock { draftPacks.filterNot { ModelCatalog.keepRecognizer(it, keep, langs) }.forEach { dropDraft(it) } }
        synchronized(noisyDraftLock) { noisyDraftCache.keys.filterNot { ModelCatalog.keepRecognizer(it, keep, langs) }.forEach { noisyDraftCache.remove(it)?.release() } }
        talkRoute.reset(); sourceRoutes.clear()   // 上一对语言时“吵不吵”的判断不带过来
        if (ModelCatalog.LID_WHISPER.id !in keep) { lid?.release(); lid = null }
        if (Lang.ZH !in langs) synchronized(turnLock) { turnSense?.close(); turnSense = null }
        if (cache.keys.none { it == ModelCatalog.ASR_ZH_XM.id }) { zhPunct?.close(); zhPunct = null }
        if (cache.keys.none { it.substringBefore('@') == ModelCatalog.ASR_VI.id }) synchronized(viPunctLock) { viPunct?.close(); viPunct = null }
    }

    /** Whisper base 判断这段话是什么语言，返回 Whisper 的语言代码（如 "hi"、"ms"、"id"、"th"） */
    private fun whisperLang(samples: FloatArray): String {
        val l = lid ?: run {
            val pack = ModelCatalog.LID_WHISPER
            if (!models.isInstalled(pack)) throw IOException(tr("缺少模型：{0}", pack.title))
            fun onnx(prefix: String) = models.findOnnx(pack, prefix)?.path ?: throw IOException(tr("模型文件不完整：{0}", pack.title))
            com.offlinetranslator.app.diag.LastUsed.step("加载语种判断 ${pack.id}", sync = true)
            SpokenLanguageIdentification(
                assetManager = null,
                config = SpokenLanguageIdentificationConfig(
                    whisper = SpokenLanguageIdentificationWhisperConfig(encoder = onnx("base-encoder"), decoder = onnx("base-decoder")),
                    numThreads = threadsFor(null),
                ),
            ).also { lid = it }
        }
        val stream = l.createStream()
        try {
            stream.acceptWaveform(samples, AudioCapture.SAMPLE_RATE)
            return com.offlinetranslator.app.core.CpuShare.recognizing(threadsFor(null)) { l.compute(stream) }
        } finally {
            stream.release()
        }
    }

    @Synchronized
    fun preload(lang: Lang, draft: Boolean = true) {
        // D-012L 提速：主模型 + 按信噪比/档位会切到的备用模型都先加载，并各识别半秒静音预热——
        // 模型权重是用到才从存储读进内存的，以前备用模型（老挝文模型、普通话高质量档的 SenseVoice、英语抗噪档）
        // 第一次被切到的那句要多等加载+首次推理（老挝文模型 292 MB）。
        // 审查 S1：每次按下说话都会调到这里，刚热过的模型不再重跑半秒静音（原来每按一次主模型、备用模型、草稿模型各解码一遍，
        // 还占着识别锁，这一轮的提前识别/正式识别要排在后面）。过 [WARM_KEEP_NS] 或模型被放掉后再热
        (listOf(effectivePackFor(lang)) + alternatesFor(lang)).distinctBy { it.id }.forEach { p ->
            if (!warmRecently("${p.id}|${lang.code}")) runCatching { decode(p, FloatArray(AudioCapture.SAMPLE_RATE / 2), lang) }
                .onSuccess { markWarm("${p.id}|${lang.code}") }
        }
        // 草稿那份识别器也先加载预热，第一句边说边出不用等加载。
        // 自动判断谁在说时草稿直接用判断语种那次的文字、也不按意思切段，用不到这份，不加载（省一份 SenseVoice 的内存，审查遗留）
        if (separateDraft && draft) runCatching {
            val pack = ModelCatalog.draftAsrPackFor(lang, models::isInstalled)
            if (models.isInstalled(pack) && ModelCatalog.asrKind(pack) != AsrKind.COHERE_TRANSCRIBE && !warmRecently("draft|${pack.id}|${lang.code}")) {
                draftLock.withLock { decodeOnce(draftRecognizer(pack, lang), FloatArray(AudioCapture.SAMPLE_RATE / 2)) }
                markWarm("draft|${pack.id}|${lang.code}")
            }
        }
    }

    private val warmedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val WARM_KEEP_NS = 3 * 60 * 1_000_000_000L
    private fun warmRecently(key: String): Boolean = warmedAt[key]?.let { System.nanoTime() - it < WARM_KEEP_NS } == true
    private fun markWarm(key: String) { warmedAt[key] = System.nanoTime() }

    /** 这种语言在当前档位可能被切到的备用识别模型（见 [quietPackFor]、[routed]），只列已下载的 */
    private fun alternatesFor(lang: Lang): List<ModelPack> {
        val out = mutableListOf<ModelPack>()
        val p = effectivePackFor(lang)
        ModelCatalog.quietAsrPackFor(lang, p)?.let { out += it }
        // D-004E：英语标准档吵时换 Cohere Nano（没下载就 Unified / SenseVoice），也提前加载
        if (lang == Lang.EN && tier() == QualityTier.STANDARD && p.id == ModelCatalog.ASR_EN_VNX.id) {
            out += ModelCatalog.noisyEnPack(enNoisyFast(), models::isInstalled)
            if (enIndianAccent()) out += ModelCatalog.ASR_EN_COHERE_NANO   // R115 印度口音档安静时也用它
        }
        // D-001Y：韩语耳语时补听用的（[TinyText.koNeedsRescue]）；换成 TinyASR 前它本来就是主模型，内存不比原来多
        if (p.id == ModelCatalog.ASR_KO_TINY.id) out += ModelCatalog.ASR_SENSEVOICE
        // D-001T：老挝语没出字时再听用的（[TinyText.loNeedsRescue]）
        if (p.id == ModelCatalog.ASR_LO_TINY.id) out += ModelCatalog.ASR_LO_RESCUE
        ModelCatalog.noisyAsrPackFor(lang, tier(), p)?.let { out += it }   // D-014L 韩/越吵时用的 Cohere
        noisyModePack(lang)?.let { out += it }   // R125 嘈杂开关开着时每句都用它，先加载好
        return out.filter { models.isInstalled(it) }
    }

    /** 自动模式预加载：除两种语言各自的模型外，还要加载负责判断语种的 SenseVoice。[byWords] = 按意思切段（[canTellWords]） */
    @Synchronized
    fun preloadAuto(a: Lang, b: Lang, byWords: Boolean = false) {
        if (byWords) {
            // 按意思切段：语种由草稿那份 SenseVoice 边听边判断，正式识别已经知道是哪种语言，不再单独加载一份
            runCatching { tellWords(a, b, FloatArray(AudioCapture.SAMPLE_RATE / 2), null); hearWords(Lang.EN, FloatArray(AudioCapture.SAMPLE_RATE / 2)) }
        } else if (a in ModelCatalog.WHISPER_LID_LANGS || b in ModelCatalog.WHISPER_LID_LANGS) {
            if (models.isInstalled(ModelCatalog.LID_WHISPER)) runCatching { whisperLang(FloatArray(AudioCapture.SAMPLE_RATE)) }
        } else if (canAutoDetect(a, b)) {
            runCatching { recognizerFor(ModelCatalog.ASR_SENSEVOICE) }
            // 越南语/泰语的复核模型也先加载，免得第一句多等
            if (ModelCatalog.needsWhisperAssist(listOf(a, b)) && models.isInstalled(ModelCatalog.LID_WHISPER)) {
                runCatching { whisperLang(FloatArray(AudioCapture.SAMPLE_RATE)) }
            }
        }
        preload(a, draft = false)
        preload(b, draft = false)
    }

    /**
     * SenseVoice、Qwen3-ASR、小米 Zipformer 的中文结果做同音纠错（刚交→肛交 等，见 ChineseHomophoneFixer）；纠错表未加载时原样返回。
     * 普通对话里（不在成人语境）只在证据足够时才改成成人词。
     * 对话处在成人语境时再做一轮只在这种场合才成立的纠错（玩低了→玩滴蜡、那射→内射）。
     */
    private fun fixZh(text: String, lang: Lang, pack: ModelPack): String =
        // D-001W：各语言最后再纠一遍新词（写好的错写；中文按读音连声调都一样的，团拨→团播）
        // R87（用户 12-24）：中文里的数字最后统一显示成阿拉伯数字（三百块 → 300块），各模型、两档都做
        // 最后是各语言自己的后处理（语言模块 afterAsr，默认不改）
        com.offlinetranslator.app.lang.Langs.of(lang).afterAsr(
            ZhNumbers.out(lang, com.offlinetranslator.app.mt.NewWords.fixAsrText(fixBase(text, lang, pack), lang)))

    /** 小米普通话模型配的标点模型，和识别模型一起加载、一起放掉；打不开时只是没有标点 */
    private var zhPunct: ZhPunct? = null

    /** 越南语 Zipformer 配的补标点模型（[ViPunct]），和识别模型一起加载、一起放掉；没下载或打不开时只是没有标点 */
    private var viPunct: ViPunct? = null
    /** 这次打开后试过加载、没成（文件坏了）：不再每句重试 */
    private var viPunctFailed = false
    private val viPunctLock = Any()

    /** 标点模型下载好了就加载（识别模型先下好、标点包后到也能用上） */
    private fun viPunctNow(): ViPunct? {
        synchronized(viPunctLock) {
            viPunct?.let { return it }
            if (viPunctFailed || !models.isInstalled(ModelCatalog.PUNCT_VI)) return null
            val m = models.findFile(ModelCatalog.PUNCT_VI) { it.name == "cun-capu.onnx" }
            val v = models.findFile(ModelCatalog.PUNCT_VI) { it.name == "vocab.json" }
            viPunct = if (m != null && v != null) ViPunct.load(m, v) else null
            if (viPunct == null) {
                viPunctFailed = true
                Log.w("SpeechRecognizer", "越南语标点模型打不开，越南语识别结果不带标点")
            }
            return viPunct
        }
    }

    private fun fixBase(raw: String, lang: Lang, pack: ModelPack): String {
        // D-001VN：越南语 Zipformer 的结果不带标点、全小写，翻译会把问句当陈述句、两句粘成一句
        if (pack.id == ModelCatalog.ASR_VI.id && lang == Lang.VI && raw.isNotEmpty()) return viPunctNow()?.restore(raw) ?: raw
        // D-035L：小米的结果不带标点、英文全大写
        val text = if (pack.id == ModelCatalog.ASR_ZH_XM.id && raw.isNotEmpty()) ZhPunct.fixCase(raw).let { zhPunct?.punctuate(it) ?: it } else raw
        // 英语：口语钟点（640 → 6:40）、被拆开的常见专名（Chicago or Hare → Chicago O'Hare）
        if (lang == Lang.EN) return runCatching { EnglishAsrFixer.fix(text) }.getOrDefault(text)
        // D-015L：Qwen3-ASR 的中文结果也纠（同批 9297 句高质量档结果：改 58 句全部改对，真人普通录音 5100 句 0 改动）
        if (lang != Lang.ZH || pack.id !in HOMOPHONE_FIXED || text.isEmpty()) return text
        val fixer = ChineseHomophoneFixer.current ?: return text
        return runCatching {
            // 对话不在成人语境、这句自己也没有明确成人说法：按 cold 规则纠错，免得把普通话改成成人词（取票→去嫖）
            val cold = !AdultContext.peek(text, Lang.ZH)
            // D-001O（12-24 热词误听复查）：只因亲密模式/成人语境才放宽、这句本身没有明确成人说法时，两字整换要声调一样
            // （识别乱写的 事有→湿疣、禁令→淋病 不改；这句本身露骨时照旧）
            val lit = !cold && (com.offlinetranslator.app.mt.TermGlossary.current?.isAdult(text, Lang.ZH) ?: false)
            val fixed = ChineseHomophoneFixer.correctCommon(fixer.correct(text, cold, tone = !cold && !lit).first)
            if (AdultContext.peek(fixed, Lang.ZH)) fixer.correctAdult(fixed) else fixed
        }.getOrDefault(text)
    }

    /** Cohere 的语言代码（阿拉伯语、英语，D-014L 起韩语、越南语）；其他模型不按语言区分 */
    private fun cohereLang(lang: Lang?): String = lang?.let { com.offlinetranslator.app.lang.Langs.of(it).cohereLang } ?: when (lang) {
        Lang.EN -> "en"
        Lang.KO -> "ko"
        Lang.VI -> "vi"
        // 12-29 同类排查：Cohere 必须指定语言（不指定 sherpa 直接不出字），以后哪种语言接 Cohere 忘了在模块里写 cohereLang，
        // 也按它自己的代码传（Cohere 2.0 支持的 14 种），不再一律当阿拉伯语；不知道语种时才按阿拉伯语
        else -> lang?.code?.takeIf { it in COHERE_LANGS } ?: "ar"
    }

    private val COHERE_LANGS = setOf("en", "fr", "de", "es", "it", "pt", "nl", "pl", "el", "ar", "ja", "zh", "vi", "ko")

    /**
     * 识别器缓存的键：同一个模型包、语种参数不同要各建一份（sherpa 只能在建识别器时定语种，每段传 language 对 SenseVoice 不生效）。
     * SenseVoice 不知道语种时（自动模式判断语种）键就是包名。
     */
    private fun recognizerKey(pack: ModelPack, lang: Lang?): String = when (ModelCatalog.asrKind(pack)) {
        AsrKind.COHERE_TRANSCRIBE -> "${pack.id}@${cohereLang(lang)}"
        AsrKind.SENSE_VOICE -> senseVoiceLang(lang).let { if (it == AUTO_LANG) pack.id else "${pack.id}@$it" }
        else -> pack.id
    }

    private fun recognizerFor(pack: ModelPack, lang: Lang? = null, into: HashMap<String, AsrEngine> = cache,
                              threadsOverride: Int? = null): AsrEngine {
        val key = recognizerKey(pack, lang)
        into[key]?.let { return it }
        if (!models.isInstalled(pack)) throw IOException(tr("缺少模型：{0}", pack.title))
        // Qwen3-ASR 没有 tokens.txt（用 tokenizer 目录），所以按需查找
        val tokens: String by lazy {
            models.findFile(pack) { it.name == "tokens.txt" }?.path ?: throw IOException(tr("模型文件不完整：{0}", pack.title))
        }
        fun onnx(prefix: String) = models.findOnnx(pack, prefix)?.path
            ?: throw IOException(tr("模型文件不完整：{0}", pack.title))
        val kind = ModelCatalog.asrKind(pack)
        if (kind == AsrKind.TINY) return loadTiny(pack, lang, threadsOverride ?: threadsFor(kind)).also { into[key] = it }
        // D-002E 提速：Parakeet Unified 0.6B 编码器大（0.6B），和 SenseVoice 一样一次算整句，按上限开线程
        // （sherpa 文档同结构的 v2 在 RK3588 上 2→4 线程实时率 0.14→0.09）；HAAS 等其他转写器照旧最多 2 个
        val nThreads = threadsOverride ?: if (pack.id == ModelCatalog.ASR_EN_UNIFIED.id) threads().coerceAtLeast(1) else threadsFor(kind)
        val modelConfig = when (kind) {
            AsrKind.TINY -> throw IllegalStateException(pack.id)   // 上面已经返回，不走 sherpa
            AsrKind.SENSE_VOICE -> OfflineModelConfig(
                // R94（12-25 真机）：以前一律 auto，按了中文按钮它仍在中英日韩粤里猜，短声音常出成日语、韩语。
                // 已知语种就固定：真人 326 句 干净/外放/嘈杂 17.8/32.1/53.1 → 17.6/28.5/46.1%，韩语 240 句 12.8/20.5/42.8 → 12.0/19.7/39.0%，速度不变
                senseVoice = OfflineSenseVoiceModelConfig(model = onnx("model"), language = senseVoiceLang(lang), useInverseTextNormalization = true),
                tokens = tokens, numThreads = nThreads,
            )
            // Parakeet TDT-CTC 混合模型：官方示例按 NeMo CTC 加载，不填 modelType
            AsrKind.NEMO_CTC -> OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = onnx("model")),
                tokens = tokens, numThreads = nThreads,
            )
            // Parakeet TDT：官方示例 modelType = "nemo_transducer"（是否 TDT 由原生库读模型元数据判断）
            AsrKind.NEMO_TRANSDUCER -> OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(encoder = onnx("encoder"), decoder = onnx("decoder"), joiner = onnx("joiner")),
                tokens = tokens, numThreads = nThreads, modelType = "nemo_transducer",
            )
            AsrKind.QWEN3_ASR -> OfflineModelConfig(
                qwen3Asr = OfflineQwen3AsrModelConfig(
                    convFrontend = models.findFile(pack) { it.name == "conv_frontend.onnx" }?.path
                        ?: throw IOException(tr("模型文件不完整：{0}", pack.title)),
                    encoder = onnx("encoder"),
                    decoder = onnx("decoder"),
                    tokenizer = models.dirOf(pack).walkTopDown().firstOrNull { it.isDirectory && it.name == "tokenizer" }?.path
                        ?: throw IOException(tr("模型文件不完整：{0}", pack.title)),
                ),
                tokens = "", numThreads = nThreads,
            )
            // Moonshine v2（韩语）：编码器 + 合并解码器，都是 .ort 格式
            AsrKind.MOONSHINE_V2 -> OfflineModelConfig(
                moonshine = OfflineMoonshineModelConfig(
                    encoder = models.findFile(pack) { it.name.startsWith("encoder_model") }?.path
                        ?: throw IOException(tr("模型文件不完整：{0}", pack.title)),
                    mergedDecoder = models.findFile(pack) { it.name.startsWith("decoder_model_merged") }?.path
                        ?: throw IOException(tr("模型文件不完整：{0}", pack.title)),
                ),
                tokens = tokens, numThreads = nThreads,
            )
            AsrKind.OMNILINGUAL_CTC -> OfflineModelConfig(
                omnilingual = OfflineOmnilingualAsrCtcModelConfig(model = onnx("model")),
                tokens = tokens, numThreads = nThreads,
            )
            AsrKind.ZIPFORMER_CTC -> OfflineModelConfig(
                zipformerCtc = OfflineZipformerCtcModelConfig(model = onnx("ctc")),
                tokens = tokens, numThreads = nThreads,
            )
            AsrKind.ZIPFORMER_TRANSDUCER -> OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(encoder = onnx("encoder"), decoder = onnx("decoder"), joiner = onnx("joiner")),
                tokens = tokens, numThreads = nThreads, modelType = "transducer",
            )
            // Cohere Transcribe：按语言指定 ar / en（阿拉伯语夹英语单词时不会整句被转成英语）；编码器外置权重 .onnx.data 要在同一目录
            AsrKind.COHERE_TRANSCRIBE -> OfflineModelConfig(
                cohereTranscribe = OfflineCohereTranscribeModelConfig(encoder = onnx("encoder"), decoder = onnx("decoder"), language = cohereLang(lang)),
                tokens = tokens, numThreads = nThreads,
            )
        }
        modelConfig.provider = OrtTuning.provider(models.filesDir())   // R103：识别线程不空转等活
        val config = OfflineRecognizerConfig(modelConfig = modelConfig)
        if (pack.id in ModelCatalog.NEMO_FEAT128) config.featConfig = FeatureConfig(featureDim = 128)   // D-013L：HAAS 日语 v1.5
        if (pack.id in ModelCatalog.NEMO_FEAT64) config.featConfig = FeatureConfig(featureDim = 64)   // D-001R：GigaAM 多语 v2（俄语高质量档）
        var userHot: Lang? = null
        if (pack.id == ModelCatalog.ASR_EN_VNX.id) {
            // D-001E（12-20 英语专项，快速档）：VoxNexus 英语改束搜索（贪心→束宽 [ModelCatalog.EN_VNX_BEAM]）。
            // 真人 1000 句 安静/外放/嘈杂 18.1/34.2/47.1 → 17.5/33.3/44.8%，日常口语 22.3→21.0%；24M 小模型，多花的时间很少
            config.decodingMethod = "modified_beam_search"
            config.maxActivePaths = ModelCatalog.EN_VNX_BEAM
            // B4（12-27）：我的词表当热词。词表文件按模型 tokens.txt 生成（tests/bench/gen_vnx_bpe_vocab.py）；没有热词时结果和原来逐句一样
            runCatching {
                val vocab = models.assetFile("asr/voxnexus-en-24m.bpe.vocab")
                modelConfig.modelingUnit = "bpe"
                modelConfig.bpeVocab = vocab.path
                config.hotwordsScore = 2.0f
                userHot = Lang.EN
            }.onFailure { android.util.Log.w("SpeechRecognizer", "英语热词词表加载失败，我的词表不进识别", it) }
        }
        var viHot: String? = null
        if (pack.id == ModelCatalog.ASR_VI.id) {
            // 越南语成人词热词（1327 条，大写，因为模型输出大写）。实测敏感词听对率 90/84/74% → 97/92/87%，每句 0.10 → 0.13 秒。
            // D-001O（12-24 热词误听复查）：只在亲密模式开时按每段话传给解码（createStream(hotwords)，与热词文件结果逐句一致）。
            // 真人普通录音 2000 句开热词反而略差（干净 9.18→9.23%、加噪 10.79→10.90%），还会凭空冒出成人词
            // （tràng pháo tay 掌声→phá thai 堕胎、hệ thần kinh 神经系统→hành kinh 月经）；亲密台词 2.58→2.20%。
            // 束搜索和 bpe 词表照旧（两种模式同一个识别器，不重新加载）。文件缺失时退回普通解码
            runCatching {
                val hot = models.assetFile("asr/hotwords-vi.txt")
                val vocab = models.assetFile("asr/zipformer-vi-30M.bpe.vocab")
                config.decodingMethod = "modified_beam_search"
                config.maxActivePaths = 4
                config.hotwordsScore = 2.0f
                modelConfig.modelingUnit = "bpe"
                modelConfig.bpeVocab = vocab.path
                viHot = hotwordsArg(hot.readLines())
                userHot = Lang.VI
            }.onFailure { android.util.Log.w("SpeechRecognizer", "越南语热词加载失败，使用普通解码", it) }
        }
        com.offlinetranslator.app.diag.LastUsed.step("加载识别模型 $key", sync = true)
        val is2b = pack.id == ModelCatalog.ASR_EN_COHERE.id
        if (is2b) guard2b.beforeLoad()
        val t0 = System.nanoTime()
        val rec = try {
            SherpaEngine(OfflineRecognizer(assetManager = null, config = config), split = pack.id == ModelCatalog.ASR_VI.id, edgePad = EdgePad.samplesFor(pack.id))
        } catch (e: Throwable) {
            if (!is2b) throw e
            // 报错但没崩（内存不够、文件坏）：只在这次打开 App 期间不用，下次再试。以前这里不删标记，下次启动会被当成崩过、从此不用
            ModelCatalog.cohere2bBroken = true
            Log.w("SpeechRecognizer", "大 Cohere 加载失败，这次先用 Nano", e)
            throw IOException(tr("模型文件不完整：{0}", pack.title), e)
        } finally {
            if (is2b) guard2b.afterLoad()
        }
        if (is2b) guard2b.worked()
        com.offlinetranslator.app.diag.DiagJournal.record("loaded", mapOf("what" to "识别模型 $key", "ms" to (System.nanoTime() - t0) / 1_000_000))
        into[key] = rec
        if (pack.id == ModelCatalog.ASR_ZH_XM.id && zhPunct == null) {
            zhPunct = models.findFile(pack) { it.name == "punct-vocab.txt" }?.let { ZhPunct.load(File(onnx("punct")), it) }
            if (zhPunct == null) Log.w("SpeechRecognizer", "中文标点模型打不开，普通话识别结果不带标点")
        }
        if (pack.id == ModelCatalog.ASR_VI.id) viPunctNow()   // 趁加载识别模型一起备好，第一句不多等
        recThreads[rec] = nThreads
        viHot?.let { intimateHotwords[rec] = it }
        userHot?.let { userHotLang[rec] = it }
        return rec
    }

    /** 加载 TinyASR（D-001Y）。加载不了就记下 [ModelCatalog.tinyBroken]（这次打开 App 期间不再试），抛 IOException */
    private fun loadTiny(pack: ModelPack, lang: Lang?, threads: Int): AsrEngine {
        fun file(ok: (File) -> Boolean) = models.findFile(pack, ok)?.path ?: throw IOException(tr("模型文件不完整：{0}", pack.title))
        val model = file { it.name.endsWith(".tzf") }
        val vad = file { it.name == "silero_vad.onnx" }
        com.offlinetranslator.app.diag.LastUsed.step("加载识别模型 ${pack.id}", sync = true)
        tinyGuard.beforeLoad()
        val t0 = System.nanoTime()
        val e = try {
            TinyEngine.load(model, vad, (lang ?: if (pack.id == ModelCatalog.ASR_LO_TINY.id) Lang.LO else Lang.KO).code, threads)
        } finally {
            tinyGuard.afterLoad()
        }
        if (e == null) {
            ModelCatalog.tinyBroken = true
            Log.w("SpeechRecognizer", "TinyASR 加载失败，退回原来的模型")
            throw IOException(tr("模型文件不完整：{0}", pack.title))
        }
        tinyGuard.worked()
        recThreads[e] = threads
        userHotLang[e] = lang ?: if (pack.id == ModelCatalog.ASR_LO_TINY.id) Lang.LO else Lang.KO
        com.offlinetranslator.app.diag.DiagJournal.record("loaded", mapOf("what" to "识别模型 ${pack.id}", "ms" to (System.nanoTime() - t0) / 1_000_000))
        return e
    }

    companion object {
        /** 中文结果要做同音纠错的识别模型 */
        private val HOMOPHONE_FIXED = setOf(ModelCatalog.ASR_SENSEVOICE.id, ModelCatalog.ASR_KO_QWEN3.id, ModelCatalog.ASR_ZH_XM.id)

        /** SenseVoice 自己判断语种 */
        const val AUTO_LANG = "auto"

        /**
         * 已知说话语言时给 SenseVoice 的语种参数。中/日/韩固定；英语仍用 auto：固定英语时会在纯噪声里多编词
         * （197 段纯环境噪声/音乐：auto 1045 字、固定英语 1290 字；固定中文 664、日语 495、韩语 676 都比 auto 少），
         * 英语只在专用模型没下载时才走到这里，冒出来的外文字由 [dropForeign] 去掉。
         */
        fun senseVoiceLang(lang: Lang?): String = when (lang) {
            Lang.ZH, Lang.JA, Lang.KO -> lang.code
            else -> AUTO_LANG
        }

        private const val KANA = "\\u3041-\\u3096\\u309d\\u309e\\u30a1-\\u30fa\\u30fc-\\u30fe\\uff66-\\uff9f"
        private const val HANGUL = "\\u1100-\\u11ff\\u3130-\\u318f\\uac00-\\ud7a3"
        private const val HAN = "\\u3400-\\u4dbf\\u4e00-\\u9fff"
        private const val THAI = "\\u0e00-\\u0e7f"
        private const val LAO = "\\u0e80-\\u0eff"
        private val FOREIGN: Map<Lang, Regex> = Lang.entries.associateWith { l ->
            Regex("[" + when (l) {
                Lang.ZH -> KANA + HANGUL + THAI + LAO
                Lang.JA -> HANGUL + THAI + LAO
                Lang.KO -> KANA + HAN + THAI + LAO
                Lang.TH, Lang.LO -> KANA + HANGUL + HAN   // 老挝语没下专用模型时用泰语模型，出的就是泰文，不能去
                else -> KANA + HANGUL + HAN + THAI + LAO
            } + "]+")
        }

        /**
         * 选了哪种语言就只出那种语言的字（R94，用户 12-25“我已经选定了中文和英语，那就只能是识别中文和英语”）：
         * 去掉这种语言不会用到的文字；去完只剩标点就当没听清（空）。拉丁字母和数字各语言都留（中文里夹 OK、WiFi 是正常说法）。
         */
        fun dropForeign(text: String, lang: Lang): String {
            val re = FOREIGN.getValue(lang)
            if (!re.containsMatchIn(text)) return text
            val t = re.replace(text, "").trim()
            return if (t.any { it.isLetterOrDigit() }) t else ""
        }

        /**
         * D-001R 俄语 GigaAM 听到纯噪声爱出东西：40 段纯噪声 36 段出字，多是单个字母（«Д»«П.»）或背景电视里的英语。
         * 整段只有不到两个字母、或一半以上字母是拉丁字母，就当没听清；这样 36 段降到 11 段（tests/speech_e2e/app_chain.py ru_noise_only）。
         * D-004R：GigaAM 把数字直接写成阿拉伯数字，念电话号码、钟点、房间号（«314-й кабинет»«14:00»«0233921839»）字母不到两个，
         * 以前整句被当成噪声丢掉（俄语整链路 2024 句里这类整句空了十几句）。带数字、又没有拉丁字母的不算噪声（纯噪声 141 段没有出过数字）。
         */
        fun ruNoiseOnly(text: String): Boolean {
            val letters = text.filter { it.isLetter() }
            if (letters.length <= 1) return text.none { it in '0'..'9' } || letters.any { it in 'a'..'z' || it in 'A'..'Z' }
            return letters.count { it in 'a'..'z' || it in 'A'..'Z' } * 2 > letters.length
        }

        /** Qwen3-ASR 没听出话时会漏出提示词残片（整段只有 user / assistant，或开头带 language Chinese） */
        private val PROMPT_ONLY = Regex("(?i)^[^\\p{L}\\p{N}]*(user|assistant|system)[^\\p{L}\\p{N}]*$")
        private val PROMPT_HEAD = Regex("(?i)^language (none|chinese|cantonese|english|japanese|korean)(?![A-Za-z])\\s*")

        const val USER_HOT_MAX = 40

        /**
         * 我的词表里这种语言的词 → 识别热词参数（/ 分隔）。只在亲密模式用的词，亲密模式开时才给；越南语模型输出大写，词也转大写；英语只给纯英文字母的（带 é 这类字母词表编不了，整批热词会失效）；
         * 最多 [USER_HOT_MAX] 个（实测 40 个普通录音不变差，几百个开始变差）。没有就返回 null
         */
        fun userHotwords(words: List<com.offlinetranslator.app.mt.UserWords.Word>, lang: Lang, intimate: Boolean): String? =
            words.asSequence().filter { it.src == lang && (intimate || !it.adult) }
                .map { it.form.trim().replace('/', ' ') }.filter { it.isNotEmpty() && (lang != Lang.EN || it.all { c -> c.code < 128 }) }
                .map { if (lang == Lang.VI) it.uppercase() else it }.distinct().take(USER_HOT_MAX).joinToString("/").ifEmpty { null }

        /** 热词文件的行 → createStream(hotwords) 的参数（sherpa 用 / 分隔多条；空行、注释去掉） */
        fun hotwordsArg(lines: List<String>): String =
            lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.joinToString("/")

        /** 给得出每个词时刻的识别模型（切段要用，D-001D） */
        // 小米普通话（ZIPFORMER_CTC）也给每个字的时刻：比 SenseVoice 中位早约 0.04 秒，可以不补；超过 19 秒切块认时，后面几块已加上块的起点（[decodeZhXm]），尾巴补的静音不挪时刻
        private val WORD_TIME_KINDS = setOf(AsrKind.SENSE_VOICE, AsrKind.NEMO_CTC, AsrKind.NEMO_TRANSDUCER, AsrKind.ZIPFORMER_TRANSDUCER, AsrKind.ZIPFORMER_CTC)

        /** 草稿识别用单独一份识别器（见 [recognizeDraft]）；D-025L 起默认开，时间线测试关掉它做对照 */
        @Volatile var separateDraft = true
        /** 识别允许的最多线程数：翻译默认 4 线程，手机 8 核，识别和上一句的翻译同时跑也不抢核（原来一律 2） */
        fun threadCap(settingsThreads: Int): Int = minOf(4, settingsThreads)

        /**
         * SenseVoice 能否识别并判断这种语言（中/英/日）。与档位无关：
         * 即使当前档位该语言用的是专用模型，自动模式仍靠 SenseVoice 判断语种。
         */
        fun isSenseVoice(l: Lang) = l in ModelCatalog.SENSEVOICE_LANGS

        /**
         * 自动模式能否使用：两种语言至少一种是 SenseVoice 能判断的语言（中/英/日/韩），
         * 或者有一种是老挝/印地/马来语（靠 Whisper 判断）。泰语和老挝语 Whisper 也分不出来（老挝语都判成泰语）。
         */
        fun canAutoDetect(a: Lang, b: Lang): Boolean {
            if (setOf(a, b) == setOf(Lang.TH, Lang.LO)) return false
            return isSenseVoice(a) || isSenseVoice(b) ||
                a in ModelCatalog.WHISPER_LID_LANGS || b in ModelCatalog.WHISPER_LID_LANGS
        }

        private val HAN_CHAR = Regex("[\\u4e00-\\u9fff]")
        private val EN_WORD = Regex("[a-z']+")
        private fun asianTag(code: String) = "ja" in code || "ko" in code

        /**
         * 中英轮流说时，SenseVoice 判成中文但字少得可疑（两个以下，或每秒不到 2.5 个；或标成日语韩语）：含糊、很短的英语常这样。
         * Python 对照：tests/speech_e2e/app_chain.py 的 few_han / latin_only / more_english
         */
        fun fewHan(code: String, text: String, seconds: Float): Boolean =
            asianTag(code) || HAN_CHAR.findAll(text).count() <= maxOf(2f, 2.5f * seconds)

        /** 判成中文，出的却全是英文（两个词以上） */
        fun latinOnly(text: String): Boolean = !HAN_CHAR.containsMatchIn(text) && Regex("[A-Za-z]{2,}").findAll(text).count() >= 2

        /** 英语的快模型认出的词比汉字多：算英语 */
        fun moreEnglish(code: String, text: String, english: String): Boolean {
            val han = HAN_CHAR.findAll(text).count()
            val words = EN_WORD.findAll(english.lowercase()).count()
            return words >= 1 && (asianTag(code) || han <= 2 || han < words)
        }

        /**
         * 按 Whisper 的语种代码判断是 a 还是 b。实测 Whisper base：马来语常被标成印尼语（id），老挝语一律标成泰语（th），
         * 印地语偶尔标成乌尔都语（ur），所以先归并；判断出的语言不在这一对里时，认为是这一对里较少见的那种（新语言），
         * 两种都是新语言或都不是时，按对话轮流推断。
         */
        fun pickLangWhisper(code: String, a: Lang, b: Lang, lastSpeakerLang: Lang? = null): Lang {
            val pair = listOf(a, b)
            val c = code.trim().lowercase()
            // 12-30 起新接的语言：语言模块给了 Whisper 代码表的，先按它认（本语言自己的代码优先；乌尔都语和印地语 Whisper 分不清，
            // 这一对里有乌尔都语就归乌尔都语，没有才按下面的老规则归印地语）
            pair.firstOrNull { it.code == c && com.offlinetranslator.app.lang.Langs.of(it).whisperCodes != null }?.let { return it }
            if (pair.none { it.code == c }) {
                pair.firstOrNull { com.offlinetranslator.app.lang.Langs.of(it).whisperCodes?.contains(c) == true }?.let { return it }
            }
            val mapped = when (c) {
                "hi", "ur" -> Lang.HI
                // 12-29 印尼语：这一对里是印尼语就归印尼语（爪哇语、巽他语也归它）；马来语和印尼语同时选时各认各的代码
                "ms" -> if (Lang.MS in pair || Lang.ID !in pair) Lang.MS else Lang.ID
                "id", "jw", "jv", "su" -> if (Lang.ID in pair) Lang.ID else Lang.MS
                // 菲律宾语：Whisper 的代码是 tl；宿务语等它没有单独代码
                "tl", "fil" -> Lang.TL
                "lo" -> Lang.LO
                "th" -> if (Lang.TH in pair) Lang.TH else Lang.LO
                "yue", "zh" -> Lang.ZH
                // 12-29 西葡法德：Whisper 偶尔标成的近亲语种归回去（加利西亚语/加泰罗尼亚语、奥克语/布列塔尼语/海地克里奥尔语、卢森堡语/荷兰语等）；
                // 这一对里本来就有那种语言时不归并（西语 + 葡语时 gl 两边都像，交给后面的规则）
                "gl" -> if (Lang.PT in pair && Lang.ES !in pair) Lang.PT else if (Lang.ES in pair && Lang.PT !in pair) Lang.ES else null
                "ca" -> if (Lang.ES in pair) Lang.ES else if (Lang.FR in pair) Lang.FR else null
                "oc", "br", "ht" -> Lang.FR
                "lb", "nl", "yi", "af" -> Lang.DE
                else -> Lang.fromCode(c)
            }
            if (mapped != null && mapped in pair) return mapped
            if (c.isNotEmpty()) {
                val rare = pair.filter { it in ModelCatalog.WHISPER_LID_LANGS }
                if (rare.size == 1) return rare[0]
            }
            return when (lastSpeakerLang) {
                a -> b
                b -> a
                else -> b
            }
        }

        /** Whisper 常把这几种语言标成的近亲语种（标成这些就认为是对方说的，不再问 SenseVoice） */
        private fun whisperFamily(l: Lang): Set<String> = com.offlinetranslator.app.lang.Langs.of(l).whisperCodes ?: when (l) {
            Lang.HI -> setOf("hi", "ur")
            Lang.LO -> setOf("lo", "th", "km", "vi")
            Lang.MS -> setOf("ms", "id", "jw", "jv", "su")
            Lang.ES -> setOf("es", "gl", "ca", "pt", "it")
            Lang.PT -> setOf("pt", "gl", "es", "it")
            Lang.FR -> setOf("fr", "oc", "br", "ht", "ca")
            Lang.DE -> setOf("de", "lb", "nl", "yi", "af")
            Lang.ID -> setOf("id", "ms", "jw", "jv", "su")
            Lang.TL -> setOf("tl", "fil", "id", "ms", "jw")
            else -> setOf(l.code)
        }

        /**
         * 中/日/韩 + 老挝/印地/马来 的自动模式：Whisper 说的既不是中日韩那一方、也不是对方那一族语言时（常见是 en/ja/ko 等），
         * 要再问 SenseVoice 一次（见 [pickLangWhisperChecked]）。原来只有中文这样做，日语、韩语吵时同样整句被当成老挝语
         * （12-25 真人各 120 句，韩语对老挝语 干净/外放/嘈杂 91/70/57% → 98/97/93%）。SenseVoice 会把印地语标成英语，所以英语 + 印地语不能这样做。
         */
        fun needsSenseVoiceCheck(whisperCode: String, a: Lang, b: Lang): Boolean {
            val own = checkedSide(a, b) ?: return false
            val other = if (own == a) b else a
            val c = whisperCode.trim().lowercase().let { if (it == "yue") "zh" else it }
            return c.isNotEmpty() && c != own.code && c !in whisperFamily(other)
        }

        /** 这一对里能靠 SenseVoice 复核的那一方（中/日/韩，且另一方要靠 Whisper 判断），没有就 null */
        private fun checkedSide(a: Lang, b: Lang): Lang? = when {
            a.code in ASIAN_TAGS && b in ModelCatalog.WHISPER_LID_LANGS -> a
            b.code in ASIAN_TAGS && a in ModelCatalog.WHISPER_LID_LANGS -> b
            else -> null
        }

        /**
         * [needsSenseVoiceCheck] 为真时的判断：SenseVoice 标的就是中/日/韩那一方 → 那一方，否则按 [pickLangWhisper]。
         * 不认“粤语”标签：老挝语录音 Whisper 判偏时 SenseVoice 大多标成粤语（lid_bench：老挝外放/嘈杂 91.5/88.3 → 93.1/91.4，中文只差 0–0.4）。
         */
        fun pickLangWhisperChecked(whisperCode: String, svCode: String, a: Lang, b: Lang, lastSpeakerLang: Lang? = null): Lang {
            if (needsSenseVoiceCheck(whisperCode, a, b)) {
                val sv = svCode.replace("<", "").replace(">", "").replace("|", "").trim().lowercase()
                checkedSide(a, b)?.let { if (it.code == sv) return it }
            }
            return pickLangWhisper(whisperCode, a, b, lastSpeakerLang)
        }

        /**
         * 夹着至少两个阿拉伯字母（乌尔都文）：印地语识别结果整句或部分被写成乌尔都文时为 true。
         * CI 上见过两种文字混着出的（"یह कितने کا ہै"），这种也要改写成天城文。
         */
        fun hasArabicScript(text: String): Boolean =
            text.count { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' } >= 2

        /** 文字大部分是阿拉伯字母（乌尔都文）：印地语识别结果被写成乌尔都文时为 true */
        fun isMostlyArabicScript(text: String): Boolean {
            val letters = text.filter { it.isLetter() }
            return letters.isNotEmpty() && letters.count { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' } > letters.length / 2
        }

        /** SenseVoice 的语种标签 "<|nospeech|>" 表示这段音频里没有人声 */
        fun isNoSpeechTag(code: String): Boolean =
            code.replace(Regex("[<|>]"), "").trim().lowercase() == "nospeech"

        /** 只有语气词、没有实际内容（噪声常被识别成这些） */
        private val FILLERS = setOf(
            "嗯", "呃", "额", "唔", "恩", "啊", "哼", "嗯嗯", "啊啊", "呃呃",
            "え", "あ", "ん", "う", "えー", "あー", "うー", "んー", "ええと",
            "um", "uh", "hmm", "hm", "mm", "mhm", "erm", "er", "ah",
            "그", "아", "어", "음", "으", "오", "흠", "에", "아아", "어어", "으음",
            "ừm", "ờm", "อืม", "เอ่อ", "อ่า", "ອືມ", "ເອີ",
            // 俄语（H4）：э/м 单个字母本来就算没听清，这里补拉长的写法；“ну”“ага”有意思（“嗯对”），不放
            "ээ", "эээ", "эм", "мм", "ммм", "хм", "гм",
        )
        private val MARKS = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK)
        /** 单独一个字母就是完整回答的：越南语“ừ”（嗯，对） */
        private val ONE_LETTER_ANSWERS = setOf('ừ')

        /**
         * 识别结果是否“没听清”：空白、只有标点符号、只有一个无意义的字符（单个字母/假名/泰文字母），
         * 或者只有语气词。单个汉字（“好”“对”“是”）、单个韩文字（“네”是、“왜”为什么）、单个数字（问几个人答“3”）
         * 都是有意义的回答，不算没听清。噪声 197 段实测韩语单字多出“그”“아”，在语气词里；没有一段出单个数字。
         */
        fun isUnclear(text: String): Boolean {
            val t = text.replace(Regex("<\\|[^|]*\\|>"), "")
            // 泰文、老挝文、印地文的元音和声调是附加符号，不算字母但要算进长度：“ดี”（好）“มี”（有）“ບໍ່”（不）都只有一个辅音字母
            val meaningful = t.filter { it.isLetterOrDigit() || it.category in MARKS }
            if (meaningful.none { it.isLetterOrDigit() }) return true
            if (meaningful.length == 1) {
                val c = meaningful[0]
                val han = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN
                val whole = han || c in '\uac00'..'\ud7a3' || c.isDigit() || c.lowercaseChar() in ONE_LETTER_ANSWERS
                if (!whole || c.toString() in FILLERS) return true
            }
            val words = t.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}ー]+")).filter { it.isNotEmpty() }
            return words.isNotEmpty() && words.all { it in FILLERS }
        }

        private val ASIAN_TAGS = setOf("zh", "ja", "ko")

        /**
         * 根据 SenseVoice 给出的语种标签（如 "<|zh|>"）和识别文字，判断说话的是 a 还是 b。
         * 标签和文字都判断不了时：如果知道上一句是谁说的（[lastSpeakerLang]），
         * 按对话轮流的习惯判断为另一方；否则判断为 b。
         */
        fun pickLang(code: String, text: String, a: Lang, b: Lang, lastSpeakerLang: Lang? = null): Lang {
            val c = code.replace(Regex("[<|>]"), "").trim().lowercase().let { if (it == "yue") "zh" else it }
            val pair = listOf(a, b)
            // D-011L J9：中文 + 英语时，SenseVoice 常把“中文夹英文词”标成英语（CS-Dialogue 干净/外放/嘈杂 7/15/27% 被判成英语、交给英语模型、
            // 中文全丢）；它写出来的文字里有 2 个以上汉字就按中文（夹杂句判对 93/86/74%→98/95/87%，英语母语者真人录音判成中文 ≤0.4%）
            if (c == "en" && Lang.ZH in pair && Lang.EN in pair && text.count { it in '\u4e00'..'\u9fff' } >= 2) return Lang.ZH
            // 日语、韩语夹英文词同理：写出来有 2 个以上假名 / 韩文字，就不是英语
            if (c == "en" && Lang.EN in pair) {
                if (Lang.JA in pair && text.count { it in '\u3040'..'\u30ff' } >= 2) return Lang.JA
                if (Lang.KO in pair && text.count { it in '\uac00'..'\ud7a3' } >= 2) return Lang.KO
            }
            pair.firstOrNull { isSenseVoice(it) && it.code == c }?.let { return it }
            // 判断出的语种不是这一对里 SenseVoice 能识别的那种：如果另一种是越南语/泰语，那就是它
            pair.firstOrNull { !isSenseVoice(it) }?.let { return it }
            // 两种都是中英日韩但标签对不上：按文字字符判断
            val byScript = when {
                text.any { it in '\u3040'..'\u30ff' } -> Lang.JA
                text.any { it in '\uac00'..'\ud7a3' || it in '\u1100'..'\u11ff' || it in '\u3130'..'\u318f' } -> Lang.KO
                text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } -> Lang.ZH
                text.any { it in 'a'..'z' || it in 'A'..'Z' } -> Lang.EN
                else -> null
            }
            if (byScript != null && byScript in pair) return byScript
            // 英语 + 中/日/韩，写出来的却是第三种亚洲文字（吵时中文常被听成韩语）→ 不是英语。真人各 120 句，
            // 中文（对英语）外放/嘈杂 87/62% → 97/82%，英语 100/99 → 93/96（12-25 各语言排查）
            if (Lang.EN in pair && byScript != null && byScript != Lang.EN) return pair.first { it != Lang.EN }
            return when (lastSpeakerLang) {
                a -> b
                b -> a
                else -> b
            }
        }

        /**
         * 越南语/泰语 + 中英日韩的自动模式：先按 SenseVoice 的标签判断（[pickLang]）。
         * 判成越南语/泰语一方就定了；判成中/英/日/韩一方时，[whisperCode]（Whisper 的语种代码）认出是越南语/泰语才改判。
         * 泰语常被 Whisper 标成老挝/高棉/缅甸语（另一方不是越南语时还有越南语），一并算泰语。
         * 实测（tests/speech_e2e/lid_bench.py，真人为主，干净/外放/嘈杂）：越南语 24/51/56% → 99/96/93%，
         * 泰语 40/63/73% → 96/89/92%，中文保持 99.6/96/88%；只看 Whisper 的话外放、嘈杂的中文会掉到 86%/82%。
         * SenseVoice 标成第三种语言时也复核（[taggedThirdLang]，12-25）。
         */
        fun pickLangAssisted(code: String, text: String, whisperCode: String, a: Lang, b: Lang, lastSpeakerLang: Lang? = null): Lang {
            val base = pickLang(code, text, a, b, lastSpeakerLang)
            val pair = listOf(a, b)
            if (!ModelCatalog.needsWhisperAssist(pair)) return base
            val w = whisperCode.trim().lowercase()
            if (!isSenseVoice(base)) {
                if (!taggedThirdLang(code, a, b)) return base
                val other = pair.first { isSenseVoice(it) }
                return if ((if (w == "yue") "zh" else w) == other.code) other else base
            }
            val x = pair.first { it in ModelCatalog.WHISPER_ASSIST_LANGS }
            val near = when {
                x == Lang.VI -> setOf("vi")
                Lang.VI in pair -> setOf("th", "lo", "km", "my")
                else -> setOf("th", "lo", "km", "my", "vi")
            }
            return if (w in near) x else base
        }

        /**
         * 有越南语/泰语时，SenseVoice 标的是这一对以外的中英日韩（中文说得吵，标成韩语、英语）：以前直接当成越南语/泰语，
         * 整句交给错的模型。改成也问 Whisper，它说是中/英/日/韩那一方就按那一方。
         */
        fun taggedThirdLang(code: String, a: Lang, b: Lang): Boolean {
            val c = code.replace(Regex("[<|>]"), "").trim().lowercase().let { if (it == "yue") "zh" else it }
            // 泰语吵时 SenseVoice 标英语、Whisper 说中文的很多（23 句里泰语占 15 句），这种不改判；英语 + 泰语也没收益
            if (a == Lang.TH || b == Lang.TH) {
                val other = if (a == Lang.TH) b else a
                if (other == Lang.EN || other == Lang.ZH && c == "en") return false
            }
            return ModelCatalog.SENSEVOICE_LANGS.any { it.code == c } && c != a.code && c != b.code
        }

        private const val JA_CHARS = "\\u3040-\\u30ff\\u3400-\\u4dbf\\u4e00-\\u9fff\\uff66-\\uff9f々、。？！0-9"
        private val JA_INNER_SPACE = Regex("(?<=[$JA_CHARS])\\s+(?=[$JA_CHARS])")
        private val JA_LONE_LOWER = Regex("(?<![A-Za-z])[a-z](?![A-Za-z])")

        /**
         * 去掉模型输出的标签；越南语等模型输出全大写，翻译模型对全大写文字理解很差（自动化测试已证实），
         * 所以转成正常大小写：整体小写、句首大写。
         */
        fun cleanup(text: String, lang: Lang): String {
            var t = text.replace(Regex("<\\|[^|]*\\|>"), "").replace("<unk>", "").trim()
            // D-001LO：TinyASR 出的老挝文是拆开写的（ໍາ、ຫນ、ຫມ），先统一成标准写法，词表、数字规则、专名表才对得上
            if (lang == Lang.LO) t = com.offlinetranslator.app.core.LaoText.norm(t)
            if (lang == Lang.ZH || lang == Lang.KO) t = PROMPT_HEAD.replace(t, "").let { if (PROMPT_ONLY.matches(it)) "" else it }
            t = dropForeign(t, lang)
            if (lang == Lang.RU && ruNoiseOnly(t)) return ""
            // SenseVoice 的日语结果常在词与词之间夹空格（「嘘、そんな した よ」）：日文字符之间的空格去掉，英文单词之间的保留
            if (lang == Lang.JA) t = JA_INNER_SPACE.replace(t, "")
            // 12-22 真机：HAAS 把单个英文字母（罩杯、代号）出成小写「私のdから」「gは2つ」→ 孤立的单个小写字母改大写
            if (lang == Lang.JA) t = JA_LONE_LOWER.replace(t) { it.value.uppercase() }
            // Omnilingual 输出全小写：马来语句首大写
            if (lang == Lang.MS && t.isNotEmpty() && t[0].isLowerCase()) t = t.replaceFirstChar { it.titlecase(lang.locale) }
            val letters = t.filter { it.isLetter() }
            val mostlyUpper = letters.length >= 3 && letters.count { it.isUpperCase() } > letters.length * 0.8
            if (!mostlyUpper || lang == Lang.ZH || lang == Lang.JA || lang == Lang.TH || lang == Lang.KO ||
                lang == Lang.LO || lang == Lang.HI) return t
            val lower = t.lowercase(lang.locale)
            return lower.replaceFirstChar { it.titlecase(lang.locale) }
        }
    }

    @Synchronized
    fun release() {
        warmedAt.clear()
        cache.values.forEach { it.release() }
        cache.clear()
        draftLock.withLock { draftCache.values.forEach { it.release() }; draftCache.clear(); draftPacks.clear() }
        synchronized(noisyDraftLock) { noisyDraftCache.values.forEach { it.release() }; noisyDraftCache.clear() }
        lid?.release()
        lid = null
        zhPunct?.close()
        zhPunct = null
        synchronized(viPunctLock) { viPunct?.close(); viPunct = null; viPunctFailed = false }
        synchronized(turnLock) { turnSense?.close(); turnSense = null }
    }
}
