package com.offlinetranslator.app.core

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import com.offlinetranslator.app.asr.ChineseHomophoneFixer
import com.offlinetranslator.app.asr.SpeakerTagger
import com.offlinetranslator.app.asr.AudioSnr
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.history.HistoryStore
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.audio.SmartLine
import com.offlinetranslator.app.audio.SmartPiece
import com.offlinetranslator.app.cut.CutPace
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.mt.AdultContext
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.OnlineTranslator
import com.offlinetranslator.app.mt.Turn
import com.offlinetranslator.app.tts.SentenceChunker
import com.offlinetranslator.app.tts.OnlineVoice
import com.offlinetranslator.app.tts.Speaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 一条消息的处理状态。
 * - UNCLEAR：没听清。识别结果为空或明显无效（只有标点/单个无意义字符/语气词，或模型判断没有人声）。
 *   界面显示“没听清，请再说一遍”；几秒后（[ConversationController.UNCLEAR_DISMISS_MS]）自动移除，
 *   不打断聆听，也不会朗读、不进入翻译上下文。
 * - FAILED：识别或翻译出错，error 里是给用户看的说明；聆听不受影响。
 */
enum class MsgStatus { RECOGNIZING, TRANSLATING, DONE, FAILED, UNCLEAR }

data class Message(
    val id: Long,
    val side: Side,
    val fromLang: Lang,
    val toLang: Lang,
    val source: String = "",
    val translation: String = "",
    val status: MsgStatus = MsgStatus.RECOGNIZING,
    val online: Boolean = false,
    val error: String? = null,
    /** 各步耗时（设置里打开“显示每句耗时”时才有），显示在译文下面 */
    val timing: String? = null,
    /**
     * 灰字：还没确认说完（停顿时先显示，见 [UiState.preview]），或已确认说完但显示的还是灰字时的旧内容、新译文还没跟上。
     * 界面上变淡、不能点；变成正式时同一个气泡慢慢加深（不换气泡、不闪）。
     */
    val draft: Boolean = false,
    /** 边说边出草稿（R68）：这一轮还在说，接在正文后面的原文/译文草稿；停顿处并进正文、换成准确版 */
    val tailSource: String = "",
    val tailTranslation: String = "",
    /** 显示的译文末尾有多少个字符还会变（显示得淡一些） */
    val faint: Int = 0,
    /** 这一段正要并进哪个气泡（识别完再定）：先不单独画，免得长段说话时下面老是闪出一个新气泡 */
    val attachedTo: Long? = null,
    /** [tailSource] 是第几段话的草稿（见 ConversationController.draftEpoch）：处理到那一段时才并进正文 */
    val tailEpoch: Int = 0,
    /** 长段话按小段对应的原文和译文（R69，见 [Paragraphs]）；空 = 只有一段，看 [source]/[translation] */
    val paras: List<Para> = emptyList(),
    /** 草稿按小段对应的原文和译文（R74）；空 = 草稿只有 [tailSource]/[tailTranslation] 一整段 */
    val tailParas: List<Para> = emptyList(),
    /** 旁听“区分说话人”（D-016S）：第几个人说的（从 0 起，界面显示“说话人 编号+1”）；null = 没分（没开、模型没下载、太短） */
    val speaker: Int? = null,
    /** 什么时候说的（毫秒，加进对话时记下）；0 = 不知道 */
    val at: Long = 0L,
) {
    /** 界面显示的一小段一小段：正文 + 还在说的草稿 */
    fun shownParas(): List<Para> = Paragraphs.group(rawParas(), fromLang, toLang)

    private fun rawParas(): List<Para> {
        val body = paras.ifEmpty { if (source.isBlank() && translation.isBlank()) emptyList() else listOf(Para(source, translation)) }
        return if (tailSource.isEmpty() && tailTranslation.isEmpty()) body else body + tailParas.ifEmpty { listOf(Para(tailSource, tailTranslation)) }
    }

    /** 界面显示的原文/译文：正文 + 还在说的草稿 */
    val fullSource: String get() = if (tailSource.isEmpty()) source else SpeechHold.join(source, tailSource, fromLang)
    val fullTranslation: String get() =
        if (tailTranslation.isEmpty()) translation else TurnWindow.joinTranslation(translation, tailTranslation, toLang)

    /** 草稿并进正文（内容不变、尾巴仍淡），等准确版来换 */
    fun foldTail(): Message = if (tailSource.isEmpty() && tailTranslation.isEmpty()) this
        else copy(source = fullSource, translation = fullTranslation, paras = rawParas(), tailSource = "", tailTranslation = "", tailParas = emptyList())
    /**
     * 后面那段的草稿已经挂在尾巴上了（[tailEpoch] 比正在处理的段新）：不能整条尾巴并进正文，只把处理的这段（和更早的）草稿接到正文后面，
     * 尾巴随后由 settlePending 重排成只剩后面那段。以前这时直接丢掉这段的草稿译文，屏幕上已经出来的译文整截消失、再从头一个个字长回来（D-007D）。
     */
    fun foldDraft(src: String, tr: String, ps: List<Para>): Message = if (src.isEmpty() && tr.isEmpty()) this
        else copy(source = SpeechHold.join(source, src, fromLang), translation = TurnWindow.joinTranslation(translation, tr, toLang),
            paras = copy(tailSource = "", tailTranslation = "").rawParas() + ps.ifEmpty { listOf(Para(src, tr)) })
    /**
     * 这一段另起一个气泡时：它的草稿原来挂在上一个气泡后面，整个搬过来当灰字，等准确版来换。
     * 以前是先从上一个气泡收掉、过一会儿（标点、复用检查等做完）新气泡才有字，屏幕上这一段先整截没了再出来（D-009D，模拟器英文时间线 38.1 秒）。
     */
    fun takeDraft(src: String, tr: String, ps: List<Para>): Message =
        if (src.isEmpty() || source.isNotEmpty() || translation.isNotEmpty()) this
        else copy(source = src, translation = tr, paras = ps.takeIf { it.size > 1 }.orEmpty(), status = MsgStatus.TRANSLATING, draft = true, faint = 0)
    fun dropTail(): Message = if (tailSource.isEmpty() && tailTranslation.isEmpty()) this
        else copy(tailSource = "", tailTranslation = "", faint = 0, tailParas = emptyList())
}

data class UiState(
    val activeSide: Side? = null,
    /** 自动模式正在听（不分哪一方，自动判断语种） */
    val autoListening: Boolean = false,
    /** 这一轮是“手动结束”方式：不按停顿断句，要再点一下才结束 */
    val manualRecording: Boolean = false,
    /** 按住说话（R54）：手指正按在按钮上；松开才算这一方说完（中间停顿照样分段先识别翻译、灰字，只是不念） */
    val holding: Boolean = false,
    val hearingSpeech: Boolean = false,
    val speaking: Boolean = false,
    val busy: Boolean = false,
    val messages: List<Message> = emptyList(),
    val notice: String? = null,
    /**
     * 停顿时先显示的灰字气泡（D-010，设置“停顿时先显示灰字”）：提前识别出字、开始提前翻译时出现，
     * 还没确认说完，不进对话记录、不朗读。为了不闪（用户 12-17 要求“尽量不要闪，实在没办法过渡要自然”）：
     * 用户接着说时灰字不先消失，下次停顿识别出新内容时原地换掉（译文只在新译文不比旧的短、或译完时才换，不会先缩短再变长）；
     * 正式那路切出这句时，用同一个 id 进 [messages]，灰字内容留着，等识别、翻译跟上再原地变成正式的。
     */
    val preview: Message? = null,
    /** 耳机同传正在生效（旁听 + 开关开 + 戴着耳机，R89） */
    val earInterp: Boolean = false,
    /** 排查清单第十节 M2：麦克风被来电或别的软件占用，暂时听不到（收音没停，放开后自动接着听） */
    val micInterrupted: Boolean = false,
    /** M8：连续对话很久没人说话，自动暂停了（点一下继续） */
    val idlePaused: Boolean = false,
) {
    /** 界面要画的气泡：正式的加上灰字那条 */
    val shown: List<Message> get() {
        val own = if (messages.any { it.attachedTo != null }) messages.filter { it.attachedTo == null } else messages
        return preview?.let { own + it } ?: own
    }
}

/**
 * 对话主流程：收音 →（排队）识别 → 翻译 → （排队）朗读。
 * - 收音和处理分开：处理上一句时继续听下一句，不丢话；
 * - 朗读时暂停收音，念完自动恢复；
 * - 还没说完不抢着念：一句话被停顿切成两段时，前半段的译文先压着不念，后半段来了并成一句重新翻译再念
 *   （规则见 [SpeechHold]）；后面其实没话了，安静一小会儿就照常念；
 * - 点击任意一方按钮：立即停止朗读并切换到该方收音；
 * - 手动结束方式（设置里打开）：点一下开始录，中间停顿不断句，再点一下结束，整段一起识别、翻译、朗读。
 */
class ConversationController(context: Context, val settings: Settings, val models: ModelManager) {
    companion object {
        /** [recognizeClip] 的来源：各记各的“吵不吵” */
        const val CLIP_FILE = "file"
        const val CLIP_CAPTION = "caption"
        const val CLIP_REFINE = "refine"
        /** 按意思切段的总开关（D-001D；整机测试对比用） */
        @Volatile var SMART_CUT = true
        /** 多久以内说的话算“刚说过”，快模型翻下一句时带上（D-002N） */
        private const val CONTEXT_FRESH_MS = 120_000L

        /** 声音太小的提示：信噪比低于多少、连着几段 */
        private const val QUIET_SEGS = 2
        /** 放大到这么多倍以上算“声音太小”（D-032L 放大上限提到 32 倍后单独定，仍是原来的 16 倍那一档） */
        private const val QUIET_BOOST = 15.5f
        /** 念过的译文记多久（J1 回声文字过滤用） */
        const val SPOKEN_KEEP_NS = 20_000_000_000L

        /** “没听清”的消息显示多久后自动移除 */
        const val UNCLEAR_DISMISS_MS = 4000L
        /** 清除历史和诊断数据时，等收音收尾、等手上那句算完各最多等多久 */
        const val WIPE_WAIT_MS = 20_000L

        /** M8：连续对话多久没人说话就自动暂停（省电、免得忘了关一直开着麦克风；设置里可关） */
        const val IDLE_PAUSE_MS = 15 * 60_000L
        /** M8：多久看一次有没有人说话 */
        const val IDLE_CHECK_MS = 30_000L
        /** 整机测试用：把 15 分钟、30 秒改短 */
        @Volatile var idlePauseMs = IDLE_PAUSE_MS
        @Volatile var idleCheckMs = IDLE_CHECK_MS

        /** 比这更短的声音段当作噪声直接丢弃（不显示“没听清”，避免满屏提示） */
        const val MIN_SEGMENT_SECONDS = 0.4f
        /** 切到后台超过这么久再回来，就把翻译模型再预热一遍（系统可能已经把权重挤出内存），D-005H */
        const val REWARM_AFTER_HIDDEN_NS = 60_000_000_000L
        /** 按下到松开短于这个时间算“点一下”（不是按住说话），R54 */
        const val TAP_MAX_MS = 350L
        /** 按住说话松手后再录这么久才结束收音：松手常比最后一个字的尾音快一点 */
        /** 停止收音交出的最后半句比提前那段最多长这么多（没满的停顿 1 秒 + 松手补录 + 余量）时，才当成“只多了安静”（D-002H） */
        const val MAX_RELEASE_EXTRA_SECONDS = 2.0f


        /** 朗读被压着时，多久看一次“用户说完了没有” */
        private const val HOLD_POLL_MS = 200L
        /** 耳机同传多久看一次屏幕上的译文 */
        private const val EAR_TICK_MS = 150L
        /** 剩下那截原文最多等翻译多久，过了就按比例对位接着念 */
        private const val EAR_REST_WAIT_MS = 4000L
        /** 单独翻好的半截最多留多少条（一句话念到一半才用得上，几十条足够） */
        private const val EAR_REST_KEEP = 64

        /** 手动结束方式下，比“停顿多久算说完”再多停这么久，就当作换了一句（另起一个气泡） */
        const val TURN_PAUSE_EXTRA_SECONDS = 1.0f

        /** 译文逐字显示时，最快多久刷新一次界面（太频繁会让整个列表反复重画、画面发闪） */
        private const val PARTIAL_UI_MS = 50L
        /** 半句按省略号翻的译文在缓存里另记一份（和整句的分开） */
        private const val OPEN_KEY = "\u2026open"
        /** 定稿时沿用草稿里原文没变的小半句译文（D-001D 跳动修法二，见 reusePlan） */
        private const val REUSE_DRAFT_CLAUSES = true

        /** 停顿时提前识别：提前那路的停顿判断比正式的短多少秒（实测见 tests/speech_e2e/early_asr_bench.py） */
        const val EARLY_ASR_LEAD_SECONDS = 0.5f
        /** 草稿翻译一次超过这么久（没有快模型的方向、慢手机），就只翻说完的小半句 */
        /** 提前识别、长段先切最短停这么久 */
        const val EARLY_PAUSE_SECONDS = 0.5f
    }

    // 任何后台异常都只提示，不让 App 闪退
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> notice(friendly(e, tr("出了点小问题，请再试一次"))) }
    )
    private val ids = AtomicLong(1)

    /**
     * 对话记录的写入一条接一条按发起的先后做（审查 A9 遗留）：原来各自 scope.launch，清空对话时“压着没念的那句存进旧记录”
     * 和“另起一段新记录”谁先谁后不定，旧的一句可能被写进清空后的新记录段。写入里面会挂起（读盘、等锁），
     * 只限并发数保证不了先后，所以排进一个队列由一个协程依次做。
     */
    private val historyQueue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    init { scope.launch { for (job in historyQueue) runCatching { job() } } }

    private fun saveHistory(job: suspend () -> Unit) { historyQueue.trySend(job) }

    /** 等排在前面的记录写完（整机测试用：clear() 另起一段是排队异步做的，测试直接往记录里写之前先等它做完，免得新的一段插到中间） */
    internal suspend fun awaitHistory() {
        val done = CompletableDeferred<Unit>()
        historyQueue.trySend { done.complete(Unit) }
        withTimeoutOrNull(10_000) { done.await() }
    }

    // 识别可能和翻译同时跑：大编码器最多 4 线程，小转写器最多 2 线程（按模型分，见 SpeechRecognizer.threadsFor）
    private val recognizer = SpeechRecognizer(models, { settings.qualityTier }) { SpeechRecognizer.threadCap(settings.threads) }
        .apply { enAsrMode = { settings.enAsrMode }; enNoisyFast = { ModelCatalog.NOISY_OFF_EN_NANO && !settings.noisyMode }; noisyMode = { settings.noisyMode }; enIndianAccent = { settings.enIndianAccent }; inputGain = { capture?.takeIf { it.isRunning }?.inputBoost ?: 1f }; inputSnrRaw = { capture?.takeIf { it.isRunning }?.segmentSnrRaw ?: Float.NaN } }
    init { ModelCatalog.noisyMode = settings.noisyMode }

    /**
     * 对话页“嘈杂环境”开关（R125）：存设置、更新下载清单/内存保留用的标记，再把开关要用的抗噪模型先加载好（第一句不用等）。
     * 模型还没下载时这一句照常自动选，返回 false（界面提示“正在下载”）；下载在对话页 onPairReady 里按 Wi‑Fi 规则自动开始。
     */
    fun setNoisyMode(on: Boolean): Boolean {
        settings.noisyMode = on
        ModelCatalog.noisyMode = on
        val ready = !on || langsInUse().all { l -> com.offlinetranslator.app.lang.Langs.of(l).noisyAsrPacks(settings.qualityTier).let { it.isEmpty() || ModelCatalog.noisyModePackFor(l, settings.qualityTier, models::isInstalled) != null } }
        if (missingPacks().isEmpty()) scope.launch(Dispatchers.Default) {
            if (autoMode) recognizer.preloadAuto(settings.myLang, settings.partnerLang, canTell())
            else langsInUse().forEach { recognizer.preload(it, draft = false) }
            if (!on) recognizer.retainOnly(langsInUse())   // 关掉后放掉只为开关加载的大号模型
        }
        return ready
    }

    /** 测试用：这段录音这种语言现在正式识别会选哪个模型 */
    internal fun finalAsrPackId(lang: Lang, samples: FloatArray): String = recognizer.finalPackIdFor(lang, samples)

    // 高质量档内存不足、模型缺失时会退回 1.8B，并通过 notice 告诉用户
    private val offline = OfflineTranslator(models, settings, context.applicationContext) { notice(it) }
    private val appContext: Context = context.applicationContext
    private val online = OnlineTranslator(settings)
    val speaker = Speaker(
        context.applicationContext, models, threads = { 2 }, onlineVoice = OnlineVoice(settings, appContext),
        // M7：念给对方听的语言跟“我的性别”。设置项 myGender 由排查线（优化清单 C1）加在同一份 settings 里，这里直接读键，
        // 两边谁先合并都能编译；没填（默认）是 ""，声音和原来一样
        voiceGender = { lang ->
            val g = appContext.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("myGender", "") ?: ""
            com.offlinetranslator.app.tts.TtsVoice.genderFor(lang.code, settings.myLang.code, g, settings.ttsVoiceOut, settings.ttsVoiceIn)
        },
    )
    /** 对话记录（仅存本机） */
    val historyStore: HistoryStore = HistoryStore.get(context.applicationContext)

    /** 旁听“区分说话人”（D-016S）：声纹提取 + 在线分人 */
    private val tagger = SpeakerTagger(models)
    private val speakers = SpeakerTracker(settings.listenSpeakers)

    private var capture: AudioCapture? = null
    /** 开始听时回调（App 用来启动“对话进行中”前台服务，R48）；在调用 startListening 的线程上执行 */
    @Volatile var onListenStart: (() -> Unit)? = null
    /**
     * 点说话时没有麦克风权限（引导页点了“跳过”、或在系统设置里收回了）：界面在时由它当场向系统申请（审查 B4：
     * 原来只弹 3 秒提示，要杀掉重开才会再问）。返回 true 表示已经去申请了，这次不往下走。
     */
    @Volatile var onNeedMic: (() -> Boolean)? = null
    /** 对话界面是否可见（MainActivity onStart/onStop 设置）；不可见时不刷音量条 */
    @Volatile var uiVisible = true
        set(v) {
            val was = field
            field = v
            if (!v) hiddenAt = System.nanoTime()
            // 切到别的软件久了再回来：系统可能已把模型权重从内存里挤出去，回来先再热一遍（D-005H）
            else if (!was && hiddenAt > 0L && System.nanoTime() - hiddenAt > REWARM_AFTER_HIDDEN_NS) rewarm()
        }
    @Volatile private var hiddenAt = 0L
    /** 翻译模型最近一次预热完成的时刻；0 = 还没热过 */
    @Volatile private var warmedAt = 0L
    private val warming = java.util.concurrent.atomic.AtomicBoolean(false)
    /** 收音开关的锁：startListening/stopListening 可能来自主线程，也可能来自朗读结束后的后台线程 */
    private val listenLock = Any()
    /** 每次开始收音加一；旧一轮收音的迟到回调（电平、出错）据此忽略，不影响新一轮 */
    @Volatile private var listenSession = 0L
    /** 两边语言换过几次（换语言、对调都算；只改别的设置不算）。每段话记下录音那一轮开始时的值，见 Segment.langGen */
    private var langGenCount = 0
    private var langGenFor: Pair<Lang, Lang>? = null
    private val langGenLock = Any()
    private val langGen: Int get() = synchronized(langGenLock) {
        val now = settings.myLang to settings.partnerLang
        if (langGenFor != now) { if (langGenFor != null) langGenCount++; langGenFor = now }
        langGenCount
    }
    /** 清空对话：之前说的、还没处理完的话也一并作废（和换语言同一个版本号） */
    private fun voidQueued() = synchronized(langGenLock) { langGenCount++ }

    private val _state = MutableStateFlow(UiState())
    // M3：被系统回收后重新打开，把最近一段对话放回来（排在对话记录队列里，和之后的写入有先后；要在 historyStore、_state 之后）
    // 整机测试（仪器测试）里不自动放回：各测试类按“对话页是空的”写；要测时测试里直接调 restoreRecent
    init { if (runCatching { Class.forName("androidx.test.platform.app.InstrumentationRegistry") }.isFailure) restoreRecent() }
    val state: StateFlow<UiState> = _state

    /**
     * 麦克风音量（RMS，约 0~0.3），每 32 毫秒一次。单独一路、不放进 [state]（R66 流畅度）：
     * 放在整页共用的状态里时，正在听的时候对话页整页每秒重组约 30 次；现在只有按钮光圈在绘制阶段读它。
     */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level

    /** 只给界面流畅度测试用（SmoothnessTest）：模拟收音时音量变化 */
    internal fun setLevelForTest(v: Float) { _level.value = v }

    /** 只给界面流畅度测试用（SmoothnessTest）：模拟译文逐字更新 */
    internal fun updateStateForTest(f: (UiState) -> UiState) { _state.update(f) }

    /** side 为 null 表示自动模式，识别时再判断是谁在说 */
    /** more：手动结束方式下一轮录音的后续几块（samples 是第一块），识别后接成一整段 */
    private class Segment(
        val id: Long, val side: Side?, val samples: FloatArray, val more: List<FloatArray> = emptyList(),
        /** 朗读期间（或刚念完）收进来的（J1：可能混着没消干净的朗读回声） */
        val duringTts: Boolean = false,
        /** 停止收音（按住说话松手、点一下结束）交出的最后半句，不是停顿切出来的：耗时行不写“停顿判断” */
        val byStop: Boolean = false,
        /** 按住说话松手后多录了多久（耗时行显示） */
        val stopTailMs: Long = 0L,
        /** 排进队列的时刻（说话检测判断这句说完的时刻），算“每句耗时”用；几段并成一段时是第一段的 */
        val queuedAt: Long = System.nanoTime(),
        /** 几段排着队的话并成这一段一起处理（D-018L），耗时行显示 */
        val parts: Int = 1,
        /** 停了多久（秒）切出来的（耗时行显示） */
        val pause: Float = 0f,
        /** 这是第几段话（草稿编号，见 draftEpoch）：只收走这一段和更早的草稿，后面正在说的那段的草稿留着 */
        val epoch: Int = Int.MAX_VALUE,
        /** 收音诊断（R71 第三批）：每段的切段原因、收音时钟起止、放大倍数等（见 CaptureDiag）；几段并成一段时按顺序都留着 */
        val cuts: List<Map<String, Any?>> = emptyList(),
        /** 开头有多少采样是上一段已经交过的（D-033L 切口重叠，见 AudioCapture.segmentOverlap） */
        val overlap: Int = 0,
        /** 这段话录下来时的语言设置是第几版（见 langGen）：处理时已经换过语言就作废，不拿新语言去识别翻译旧话 */
        val langGen: Int = 0,
        /** 旁听“区分说话人”：这段的声纹（排队时就在后台算，处理到它时多半已经算好） */
        val voice: Deferred<FloatArray?>? = null,
        /** 按意思切出来的段（D-001D）：两侧多带的声音、起止时刻 */
        val smart: com.offlinetranslator.app.audio.SmartPiece? = null,
        /** 排队时手指还按着（按住说话）：中间停多久都算同一轮 */
        val held: Boolean = false,
        /** 这段话说完的时刻（毫秒，nanoTime 口径）：切出来的时刻减去等的那段停顿 */
        val endMs: Long = smart?.endMs ?: (queuedAt / 1_000_000 - (pause * 1000).toLong()),
        /** 这段话开口的时刻，看和上一句隔了多久用（D-012D） */
        val startMs: Long = smart?.startMs ?: (endMs - (samples.size - overlap) * 1000L / AudioCapture.SAMPLE_RATE),
    ) {
        /** 一口气说太久被硬切的（不是停顿切的，切口多在句中；D-008E 拼接再截）。收音记了切段原因（"force"）就按它认，没记时退回“停顿 0 秒” */
        val forcedCut: Boolean get() = !byStop && more.isEmpty() && smart == null &&
            (cuts.lastOrNull()?.get("cut")?.let { it == "force" } ?: (pause == 0f))
        /** 去掉开头重叠那截的同一段（按字写的语言不做文字去重，直接不要重叠） */
        fun stripped() = Segment(id, side, samples.copyOfRange(overlap.coerceIn(0, samples.size), samples.size), more, duringTts, byStop, stopTailMs,
            queuedAt, parts, pause, epoch, cuts, 0, langGen, voice, smart, held, endMs, startMs)
    }

    /** 手动结束方式下的一轮录音：说话检测切出来的各段先攒着，结束时一起处理 */
    private class ManualTake(val side: Side?, val session: Long) {
        private val parts = ArrayList<FloatArray>()
        /** 每段交过来的时刻（毫秒），用来估算段与段之间停了多久 */
        private val times = ArrayList<Long>()
        private var total = 0L
        @Volatile var failed = false

        /** 返回目前攒了多少采样 */
        @Synchronized
        fun add(samples: FloatArray): Long {
            parts.add(samples)
            times.add(System.nanoTime() / 1_000_000)
            total += samples.size
            return total
        }

        /** 取走攒下的各段，以及每段之前停了多少秒（第一段为 0） */
        @Synchronized
        fun drain(): Pair<List<FloatArray>, List<Float>> {
            val gaps = parts.indices.map { i ->
                if (i == 0) 0f
                else ((times[i] - times[i - 1]) / 1000f - parts[i].size.toFloat() / AudioCapture.SAMPLE_RATE).coerceAtLeast(0f)
            }
            val out = ArrayList(parts) to gaps
            parts.clear(); times.clear(); total = 0
            return out
        }
    }

    private val segments = Channel<Segment>(Channel.UNLIMITED)

    /**
     * 停顿时提前识别（R29）：说话检测停顿到一半先切出的候选音频，在后台先识别。正式那段切出来时，
     * 只有音频逐个采样完全一样（同一方、同样的语种参考）才用这个结果，所以识别结果和原来必然一样。见 [AudioCapture] / EarlyCut。
     */
    private class EarlyAsr(val audio: FloatArray, val side: Side?, val hint: Lang?, val result: Deferred<Pair<Lang, String>>) {
        /**
         * D-015：提前那一刻有压着的上一句时，连同上一句未定稿的几段录音一起识别的结果（[TurnWindow.peekWindow]）。
         * 只有正式那段并进的还是同一轮、未定稿段数没变（[turn]、[openCount]）时才用。
         */
        var window: Deferred<String?>? = null
        var turn: TurnWindow? = null
        var openCount = -1
    }
    @Volatile private var early: EarlyAsr? = null

    /**
     * 停顿时提前翻译（R29，接着提前识别做）：提前识别出了字、前面又没有别的句子在处理时，马上在后台把它翻好。
     * 正式那句识别出的文字、语言方向和它一样（中间也没有并句）就直接用这份译文，否则作废，
     * 并把亲密语境退回提前翻译之前的状态（[AdultContext.snapshot]），所以结果和不提前时一样。
     * 离线翻译模型同一时间只跑一句：提前翻译和正式翻译都在 [mtLock] 里跑。
     */
    private class EarlyMt(val text: String, val from: Lang, val to: Lang) {
        lateinit var job: Deferred<String>
        /** 开始翻译前的亲密语境；还没开始就被取消时是 null（不用退回） */
        @Volatile var before: AdultContext.Snapshot? = null
        /** 退回亲密语境，只退一次 */
        fun rollback() = synchronized(this) { before?.let { AdultContext.restore(it) }; before = null }
        var partial: String = ""
        /** 正式那句接手后，把后续的流式译文转给它（和 partial 一起在 synchronized(this) 里读写） */
        var listener: ((String) -> Unit)? = null
    }
    @Volatile private var specMt: EarlyMt? = null

    /** 灰字气泡对应的提前识别（见 [UiState.preview]）；在 [specLock] 里改 */
    private class Preview(val id: Long, val side: Side?, val who: Side) {
        @Volatile var early: EarlyAsr? = null
        /** 显示的译文是上一次提前识别的（用户又接着说了）：新译文不比它短或译完才换上 */
        @Volatile var stale = false
    }
    @Volatile private var preview: Preview? = null
    @Volatile private var previewUiAt = 0L
    private val specLock = Any()
    private val mtLock = Mutex()

    /**
     * 草稿译文“插队”（D-022L 提速）：准确版一轮话常常要连着翻好几小段（中文说话每段还要混元翻一遍），整轮都占着 [mtLock]，
     * 这期间草稿译文进不来——一分钟连续说话整链路测试里中文译文中途最长 7.9 秒不动。草稿只是一小截、用小模型零点几秒就翻完，
     * 所以让准确版在两小段之间顺手把等着的草稿翻掉（[serveMtGuests]），不放锁、不加并行（并行在 4 核上量过反而更慢）。
     * 只有草稿走这条路；别的排队者（预热、作废提前翻译等）照旧按先来后到等锁，不会插到一轮话中间。
     */
    private class MtGuest(val ctx: kotlin.coroutines.CoroutineContext, val run: suspend () -> Unit) {
        val claimed = java.util.concurrent.atomic.AtomicBoolean(false)
        val done = CompletableDeferred<Unit>()
    }
    private val mtGuests = java.util.concurrent.ConcurrentLinkedQueue<MtGuest>()

    /** 占着 [mtLock] 的一方在两小段之间调：把等着的草稿译文翻掉 */
    private suspend fun serveMtGuests() {
        var served = 0
        while (served < 2) {   // 一次最多代翻两截：草稿一直来也不能把准确版晾着
            val g = mtGuests.poll() ?: return
            if (!g.claimed.compareAndSet(false, true)) continue
            served++
            // 用草稿那边的协程上下文跑（AdultContext.document 的标记在上下文里），Job 仍是这边的
            try { withContext(g.ctx) { g.run() } } finally { g.done.complete(Unit) }
        }
    }

    /** 草稿译文用：翻译器空着就直接用；被占着就登记，由占用方在两小段之间代翻，或者等到锁自己翻，哪个先到算哪个 */
    private suspend fun <T> withMtOrAsGuest(body: suspend () -> T): T {
        if (mtLock.tryLock()) { try { return body() } finally { mtLock.unlock() } }
        var out: Result<T>? = null
        val g = MtGuest(currentCoroutineContext().minusKey(Job)) { out = runCatching { body() } }
        mtGuests.add(g)
        try {
            coroutineScope {
                val own = launch {
                    mtLock.withLock {
                        if (g.claimed.compareAndSet(false, true)) { try { g.run() } finally { g.done.complete(Unit) } }
                    }
                }
                g.done.await()
                own.cancel()
            }
        } finally {
            mtGuests.remove(g)
        }
        return (out ?: throw CancellationException("草稿译文没翻成")).getOrThrow()
    }
    /** 每次打断朗读加一；正在翻译的句子据此不再把后续分句送去朗读 */
    @Volatile private var speakGeneration = 0
    /** 最近送去朗读的是哪一方的话（念完后自动切换到另一方用） */
    @Volatile private var lastSpokenSide: Side? = null

    /**
     * 一句译好了但先不念的话（用户还在接着说）。同一时刻最多压一句。
     * chunks 是已经切好、等着念的分句；pending 是这句翻译完成后等着写入对话记录的（原文, 译文），没译完时为 null。
     */
    private class Hold(val msgId: Long, val side: Side, val from: Lang, val to: Lang, val gen: Int) {
        /** 这一轮已定稿部分的分句（D-015，见 [TurnWindow]）：后面并句重译时不再变，放行时先念 */
        val committed = ArrayList<String>()
        /** 未定稿部分的分句：并句重译时作废、换成新译文的 */
        val chunks = ArrayList<String>()
        var pending: Pair<String, String>? = null
    }

    /**
     * 最近几个气泡各自的一轮话（D-015）：未定稿几段的录音和识别结果、已定稿的原文和译文。
     * 下一段话并进来时拿它整体重识别、只重译未定稿部分（见 [TurnWindow]）。在 [holdLock] 里读写。
     */
    private val turns = object : LinkedHashMap<Long, TurnWindow>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TurnWindow>?) = size > 4
    }

    /** 新的一段并进上一句时用：上一句的气泡、它的一轮话、要保留的已定稿分句、提前识别算好的整轮结果（可能没有） */
    private class Merge(val id: Long, val turn: TurnWindow, val committed: List<String>, val openChunks: List<String>,
                        /** 上一句已译完、还没存进对话记录的内容：并句没成（没听清、回声、翻译失败）时要照存，不能丢（4e3b1e7 真机少存 5 个气泡） */
                        val pending: Pair<String, String>? = null,
                        /** 上一句压着时的朗读批次：没并成、放行时照它念，中间被打断过就不念了 */
                        val gen: Int = 0)

    /** 本次对话的专名表（J6）：用户改过原文里的人名地名，后面的识别结果自动换成改过的写法；清空对话时清掉 */
    val names = SessionNames { s -> ChineseHomophoneFixer.current?.syllables(s) }

    /** 保护 hold、speechStartedId，以及“压着的分句”和“直接念的分句”之间的先后顺序 */
    private val holdLock = Any()
    private var hold: Hold? = null
    /** 最近一条已经开始念的消息；它后面的分句直接念，不再压 */
    private var speechStartedId = -1L
    /** 已经说完、还没轮到处理的话有几句 */
    private val queued = AtomicInteger(0)
    /** 正在处理（识别/翻译）的消息；合并进上一句后是上一句的 id */
    @Volatile private var processingId: Long? = null

    /** G4（12-27）：译文跟不上原文超过 5 秒时在诊断里记下当时在等什么（[StallWatch]），只记不改行为 */
    private val stallWatch = StallWatch { k, f -> com.offlinetranslator.app.diag.DiagJournal.record(k, f) }
    init {
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(500)
                runCatching {
                    val st = _state.value
                    val active = st.hearingSpeech || st.autoListening || st.activeSide != null || st.holding ||
                        processingId != null || queued.get() > 0
                    if (!active) { stallWatch.reset(); return@runCatching }
                    val shown = st.shown
                    stallWatch.sample(System.currentTimeMillis(),
                        shown.joinToString("\n") { it.source + it.tailSource }, shown.joinToString("\n") { it.translation + it.tailTranslation }, stallReason())
                }
            }
        }
    }

    private fun stallReason(): String = when {
        queued.get() > 0 -> StallWatch.QUEUE
        mtLock.isLocked -> StallWatch.TRANSLATE
        processingId != null -> StallWatch.RECOGNIZE
        synchronized(holdLock) { turns.values.lastOrNull()?.carrySource?.isNotEmpty() == true } -> StallWatch.CARRY
        else -> StallWatch.CUT
    }
    /** 正在处理的这句开始时对话记录的清除版本（见 [HistoryStore.wipe]）：中途清除过就不写回去 */
    @Volatile private var processEpoch = 0
    /** 正在翻译的打字、改原文有几句（清除时要等它们完） */
    private val typing = AtomicInteger(0)
    /** 有新的朗读被压住时叫醒看门狗 */
    private val holdSignal = Channel<Unit>(Channel.CONFLATED)

    /** 声音路由：有没有戴耳机、收音用哪个麦克风 */
    val earRoute = com.offlinetranslator.app.audio.EarRoute(appContext)
    /** 耳机同传此刻是否生效（旁听 + 设置开 + 戴着耳机） */
    @Volatile var earOn = false
        private set
    @Volatile private var ear: EarFollow? = null
    private val earClock = EarClock()
    /** 自动朗读排着还没念完的估多少秒（落后时自动加快用，念完归零）。init 里的协程会用到，要放在 init 之前 */
    private val readClock = EarClock()
    /** 点了结束以后不再念（跟念照样往前走，只是不出声；再开始听时从新的话念起） */
    @Volatile private var earMuted = true
    /** 跟念交出一段和点结束清空，两边不能交错（否则清空以后又塞进去一段） */
    private val earLock = Any()
    /** 念过前半截的话，剩下那截原文单独翻的结果（原文 → 译文；空串 = 翻不了） */
    private val earRest = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val earRestSince = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** 打开耳机同传之前的消息不念（只念打开以后对方说的） */
    @Volatile private var earStartId = 0L
    /** 最近交去念的几段（时间毫秒、文字、语速），测试和诊断用 */
    val earLog = java.util.concurrent.CopyOnWriteArrayList<Triple<Long, String, Float>>()
    /** 自动朗读交去念的文字（只在模拟器喂录音时记，测试用）：毫秒时刻、文字 */
    val sayLog = java.util.concurrent.CopyOnWriteArrayList<Pair<Long, String>>()

    init {
        scope.launch {
            // 从队列里取出来、但并不进上一段的那一段，下一圈先处理它
            var carry: Segment? = null
            while (true) {
                var s = carry ?: segments.receiveCatching().getOrNull() ?: break
                carry = null
                // D-018L：同一个人连着说、已经排着队的几段并成一段处理——整轮只识别一次、只翻一次。
                // 原来每段各自把整轮重识别、重翻一遍，处理一段比说一段还慢时越说越落后（用户 12-22 真机“衔接太慢”）
                while (true) {
                    val n = segments.tryReceive().getOrNull() ?: break
                    val c = coalesce(s, n)
                    if (c == null) { carry = n; break }
                    queued.decrementAndGet()
                    s = c
                }
                // 先标记“正在处理”再减排队数，中间不留“既没排队也没在处理”的空档
                // （和 startEarlyMt 用同一把锁：提前翻译要么在这之前登记好、由这一句接手，要么看到正在处理就不做）
                processEpoch = historyStore.epoch
                synchronized(specLock) { processingId = s.id }
                queued.decrementAndGet()
                // 单句出任何错都只影响这一句，处理循环必须活着，后面的话照常翻译
                try {
                    process(s)
                } catch (e: Throwable) {
                    rethrowIfStopped(e)
                    // 译到一半出错的那句如果正压着，不再念半截
                    synchronized(holdLock) { if (hold?.pending == null) hold = null }
                    // 并句后这一段自己的气泡已经去掉、内容在上一句的气泡里：标那个气泡，别让它一直停在“翻译中”（审查 A9）
                    markFailed(processingId ?: s.id, e, tr("处理失败，请再说一遍"))
                    _state.update { it.copy(busy = !segments.isEmpty) }
                } finally {
                    processingId = null
                }
            }
        }
        // 看门狗：有朗读被压着时，等用户真的说完（持续安静一小会儿、后面没有别的话）就放行，不会一直压着不念
        scope.launch {
            while (true) {
                holdSignal.receive()
                var tracked: Hold? = null
                var tracker = newTracker()
                while (true) {
                    delay(HOLD_POLL_MS)
                    val h = synchronized(holdLock) { hold } ?: break
                    if (h !== tracked) {
                        tracked = h
                        tracker = newTracker()
                    }
                    // 按住说话已经松手、最后半句也处理完了：用户明确说完了，不用再等“安静一小会儿”，马上念（R54 提速）
                    if (pttEnded && queued.get() == 0 && processingId == null) {
                        pttEnded = false
                        releaseHold(h)
                        continue
                    }
                    // 正在处理的是后面的话：它识别完会自己决定合并还是放行
                    val busyWithOther = processingId.let { it != null && it != h.msgId }
                    try {
                        // 看门狗自己还要再等 RELEASE_QUIET_MS，提前这么多放手，合起来正好安静满 1 秒
                        when (tracker.update(System.nanoTime() / 1_000_000, userSpeaking() || settling(SpeechHold.RELEASE_QUIET_MS), queued.get() > 0, busyWithOther)) {
                            SpeechHold.Decision.WAIT -> Unit
                            SpeechHold.Decision.RELEASE -> releaseHold(h)
                            SpeechHold.Decision.STUCK -> {
                                _state.update { it.copy(hearingSpeech = false) }
                                releaseHold(h)
                            }
                        }
                    } catch (e: Throwable) {
                        rethrowIfStopped(e)
                    }
                }
            }
        }
        // 朗读状态：念的时候暂停收音；整个队列念完稍等一下再恢复（避免录进扬声器余音），并按设置自动切换说话方
        scope.launch {
            speaker.isSpeaking.collectLatest { speaking ->
                if (earOn) {
                    // 耳机同传：声音只在耳机里，麦克风录不到，念的时候照常听、不消回声、不显示“正在朗读”（不打断对方的话）
                    capture?.cancelEcho = false
                    capture?.paused = false
                    if (!speaking) earClock.drained(System.nanoTime() / 1_000_000)
                    _state.update { it.copy(speaking = false) }
                    return@collectLatest
                }
                if (speaking) {
                    // J1：能消回声时朗读期间照常听（系统朗读另见下面）；不能时照旧暂停、清掉灰字（暂停会丢掉说到一半的话）
                    val keep = keepListeningWhileSpeaking() && !speaker.systemSpeaking.value
                    capture?.cancelEcho = keep
                    capture?.paused = !keep
                    if (!keep) clearPreview()
                    _state.update { it.copy(speaking = true) }
                } else {
                    readClock.drained(System.nanoTime() / 1_000_000)
                    val gen = speakGeneration
                    delay(300)
                    _state.update { it.copy(speaking = false) }
                    capture?.paused = false
                    val side = lastSpokenSide
                    if (settings.autoSwitch && !autoMode && !listenMode && gen == speakGeneration && side != null &&
                        _state.value.activeSide == side
                    ) {
                        startListening(other(side))
                    }
                }
            }
        }
        // 系统朗读引擎拿不到声音数据，消不了回声：它念的时候暂停收音
        scope.launch {
            speaker.systemSpeaking.collect { sys ->
                if (earOn) return@collect
                if (!_state.value.speaking && !sys) return@collect
                val keep = keepListeningWhileSpeaking() && !sys
                capture?.cancelEcho = keep
                if (sys) capture?.paused = true else if (keep && speaker.isSpeaking.value) capture?.paused = false
            }
        }
        scope.launch { speaker.errors.collect { notice(it) } }
        // 耳机同传（R89）：跟着屏幕上的译文念；耳机插拔时重新判断
        scope.launch {
            while (true) {
                delay(EAR_TICK_MS)
                if (earOn) try { earTick() } catch (e: Throwable) { rethrowIfStopped(e) }
            }
        }
        runCatching { earRoute.watch { refreshEar() } }
    }

    /** 朗读关掉时没有“念晚了”的代价，多等一会儿再放行，接着说的话更容易并进同一个气泡（D-015） */
    private fun newTracker() =
        SpeechHold.QuietTracker(quietMs = if (speakAllowed() || earOn) SpeechHold.RELEASE_QUIET_MS else SpeechHold.RELEASE_QUIET_SILENT_MS)

    /**
     * 朗读时继续听（J1）：设置打开，而且不是“自动切换说话方”的按钮模式（那种模式念完就换另一方听，
     * 念的时候还按这一方的语言听会认错人）。
     */
    private fun keepListeningWhileSpeaking(): Boolean = settings.listenWhileSpeaking && (autoMode || listenMode || !settings.autoSwitch)

    /** 把一段译文送去朗读（边译边读时每个分句调用一次） */
    /** 要不要自动念译文：对话看“朗读”开关，旁听只看旁听页自己的“朗读开/不朗读”（[ControlRules.speakAllowed]） */
    private fun speakAllowed(): Boolean = ControlRules.speakAllowed(settings.speakEnabled, listenMode, settings.listenSpeak, earOn)

    /**
     * [force]：用户自己点的朗读（重播、常用句、朗读按钮）——对话页“朗读”开关关着也照样念；
     * 开关只管自动朗读（12-22 用户：常用句“没有朗读按钮，不会朗读”，因为朗读默认关后这里一律不念）。
     */
    private fun speak(text: String, lang: Lang, side: Side, gen: Int = speakGeneration, force: Boolean = false) {
        if ((!speakAllowed() && !force) || text.isBlank() || gen != speakGeneration) return
        // 设置“自动朗读念谁的话”：只管自动念，用户手动点的（force）照念
        if (!force && !ControlRules.speakSide(settings.speakWho, side, listenMode)) return
        lastSpokenSide = side
        synchronized(spokenRecent) {
            val now = System.nanoTime()
            spokenRecent.addLast(now to text)
            while (spokenRecent.isNotEmpty() && now - spokenRecent.first().first > SPOKEN_KEEP_NS) spokenRecent.removeFirst()
        }
        if (force) { speaker.enqueue(text, lang, settings.ttsSpeed); return }
        // 模拟器测试（喂录音时）记下每次自动朗读交去念的文字，查对话模式有没有重复念 / 漏念
        if (com.offlinetranslator.app.audio.AudioCapture.testFeed != null) sayLog.add(System.nanoTime() / 1_000_000 to text)
        // 落后时自动加快（D-006J）：按交出去时前面还排着多少算加快多少；底数（朗读语速）轮到念时再取，中途改了马上生效
        val now = System.nanoTime() / 1_000_000
        val back = readClock.backlog(now)
        readClock.push(now, text, lang, settings.ttsSpeed, settings.readAuto)
        speaker.enqueuePaced(text, lang) { EarPace.rate(back, settings.ttsSpeed, settings.readAuto) }
    }

    /** 最近念过的译文分句（J1：朗读期间收进来的话和它们几乎一样就当回声扔掉，见 [EchoText]） */
    private val spokenRecent = ArrayDeque<Pair<Long, String>>()

    private fun recentlySpoken(): List<String> = synchronized(spokenRecent) {
        val now = System.nanoTime()
        spokenRecent.filter { now - it.first <= SPOKEN_KEEP_NS }.map { it.second }
    }

    /** 用户此刻是不是正在说话（收音开着、没有因朗读暂停、说话检测认为有人在说） */
    private fun userSpeaking(): Boolean {
        val c = capture ?: return false
        // 按住说话：手指没松开就算还在说（中间停顿也是），译文先压着、后面的段并进同一个气泡，松开后才念
        if (pushToTalk && c.isRunning) return true
        return _state.value.hearingSpeech && !c.paused && c.isRunning
    }

    /**
     * 停顿判断按语言缩短后（R67，0.6–0.8 秒），切出来只表示“先识别、翻译、显示”；朗读和并句仍按安静满
     * [SpeechHold.SPEAK_QUIET_SECONDS] 秒才算真说完，不会因为停顿判断变短就“没说完就念”。这是满 1 秒的时刻（毫秒）。
     */
    @Volatile private var settleUntilMs = 0L
    private fun settling(leadMs: Long = 0L): Boolean =
        capture?.isRunning == true && !pttEnded && System.nanoTime() / 1_000_000 < settleUntilMs - leadMs

    /**
     * 边译边读的每个分句走这里：用户还在说（或后面已经有话在排队）就先压着不念，
     * 否则直接念。一句话一旦开始念，后面的分句都直接念；一旦被压，后面的分句都跟着压。
     */
    private fun speakOrHold(msgId: Long, text: String, from: Lang, to: Lang, side: Side, gen: Int) {
        if (!speakAllowed() || text.isBlank() || gen != speakGeneration) return
        if (!ControlRules.speakSide(settings.speakWho, side, listenMode)) return
        synchronized(holdLock) {
            val h = hold
            if (h != null && h.msgId == msgId) {
                h.chunks.add(text)
            } else if (h == null &&
                SpeechHold.shouldHold(speechStartedId == msgId, userSpeaking() || settling(), queued.get() > 0)
            ) {
                hold = Hold(msgId, side, from, to, gen).also { it.chunks.add(text) }
                holdSignal.trySend(Unit)
            } else {
                speechStartedId = msgId
                speak(text, to, side, gen)
            }
        }
    }

    /** 把压着的朗读放行、照常念出来（expected 不为空时，只有压着的还是它才放行） */
    private fun releaseHold(expected: Hold? = null) {
        synchronized(holdLock) {
            val h = hold
            if (h != null && (expected == null || h === expected)) {
                hold = null
                flushLocked(h)
            }
        }
    }

    /**
     * 必须在 holdLock 里调用：按顺序念出压着的分句，并补存对话记录。
     * [takenBy] = 正要处理、会另起一个气泡的是第几段：它的草稿还挂在这个气泡后面，留给它识别完一次搬走（见 process，D-009D）
     */
    private fun flushLocked(h: Hold, takenBy: Int? = null) {
        if (h.committed.isNotEmpty() || h.chunks.isNotEmpty()) speechStartedId = h.msgId
        // 这一轮说完了（或下一段不并进来）：还接在后面的旧草稿收掉，免得留一截没人换的灰字
        val now = draftEpoch.get()
        updateMessage(h.msgId) { if (DraftRules.staleOnRelease(it.tailEpoch, now, takenBy)) it.dropTail() else it }
        h.committed.forEach { speak(it, h.to, h.side, h.gen) }
        h.chunks.forEach { speak(it, h.to, h.side, h.gen) }
        h.committed.clear()
        h.chunks.clear()
        savePending(h)
    }

    /** 压着的那句如果已经译完，把它写进对话记录（只写一次） */
    private fun savePending(h: Hold) {
        val p = h.pending ?: return
        h.pending = null
        val since = historyStore.epoch
        saveHistory { historyStore.append(h.side, h.from, h.to, p.first, p.second, since = since) }
    }

    /** 并句后整轮翻译失败：并进来之前上一句的译文照存进对话记录 */
    private fun saveMergedPending(m: Merge?) {
        val p = m?.pending ?: return
        val t = m.turn
        val since = processEpoch
        saveHistory { historyStore.append(_state.value.messages.firstOrNull { it.id == m.id }?.side ?: Side.ME, t.from, t.to, p.first, p.second, since = since) }
    }

    /** 这条消息不再压着（翻译失败等情况）：压着的分句作废 */
    private fun dropHold(msgId: Long) {
        synchronized(holdLock) { if (hold?.msgId == msgId) hold = null }
    }

    /**
     * 新的一段话来了，取走压着的上一句（D-015 起在识别之前调用，好把前面几段的录音一起识别）：
     * 能合并（同一个人接着说的、期间没被打断、上一句已经译完、录音还留着）就返回 [Merge]，上一句压着的未定稿分句作废，
     * 由调用方把整轮重识别、重译；不能合并就把上一句的朗读放行，返回 null。没有压着的话也返回 null。
     * [unclear] 为 true（这一段没听清）时一律不合并。[seg] = 新来的这段话。
     */
    private fun takeMergeable(side: Side, from: Lang, seg: Segment, unclear: Boolean = false, speaker: Int? = null, voice: FloatArray? = null): Merge? =
        synchronized(holdLock) {
            val h = hold
            if (h == null) {
                null
            } else {
                hold = null
                val prev = _state.value.messages.firstOrNull { it.id == h.msgId }
                val turn = turns[h.msgId]
                // 旁听区分说话人：换了一个人说就不并进上一个人的气泡（有一边没分出人时照旧）。
                // 分成另一个人、但和上一个气泡的人还挺像（≥ KEEP_MERGE）时照样并：同屋单麦同一人接着说常被分错，
                // 断开后前后半句各自识别翻译、耳机同传也念得零碎（D-044L）
                val sameVoice = speaker == null || prev?.speaker == null || prev.speaker == speaker ||
                    (voice != null && (speakers.similarity(voice, prev.speaker) ?: 0.0) >= SpeakerTracker.KEEP_MERGE)
                // 杂音让说话检测一直以为“还在说”时，上一句会一直压着；真隔了很久才说的不并进去（D-012D）
                val far = turn != null && !seg.held && !seg.byStop && SpeechHold.farApart(turn.heardToMs, seg.startMs)
                if (prev != null && prev.status == MsgStatus.DONE && turn != null && turn.from == from && (!turn.full || seg.smart != null && turn.mayStay) && !far &&
                    SpeechHold.canMerge(h.side == side && h.from == from && sameVoice, unclear, h.gen == speakGeneration)
                ) {
                    Merge(h.msgId, turn, ArrayList(h.committed), ArrayList(h.chunks), h.pending, h.gen)
                } else {
                    flushLocked(h, takenBy = seg.epoch)
                    null
                }
            }
        }

    /** 自动模式下先识别出语种才知道是谁在说，这时再决定并不并（没听清时放行上一句） */
    /**
     * 朗读关掉时（或这句没有分句要念）也要能并句：这句译完时用户还在说、或后面已经有话在排队，就挂一个空的“压着”，
     * 下一段来了照样并进这个气泡；安静下来由看门狗放行（只存对话记录）。原来朗读关掉时从不并句，长段话每段一个气泡、互不带前文。
     */
    private fun holdForMerge(id: Long, side: Side, from: Lang, to: Lang, gen: Int) {
        synchronized(holdLock) {
            if (hold == null && speechStartedId != id && gen == speakGeneration && (userSpeaking() || settling() || queued.get() > 0)) {
                hold = Hold(id, side, from, to, gen)
                holdSignal.trySend(Unit)
            }
        }
    }

    fun langOf(side: Side) = if (side == Side.ME) settings.myLang else settings.partnerLang

    /** 当前语言对需要、但还没装好的模型包 */
    fun missingPacks() =
        ModelCatalog.missingFor(listOf(settings.myLang, settings.partnerLang), settings.mtModelUrl, settings.qualityTier, models::isInstalled)

    /** 快速档先用起来、后台再补下的大件里还没装的（E9，见 [ModelCatalog.laterPacksFor]） */
    fun missingLater() = ModelCatalog.laterPacksFor(listOf(settings.myLang, settings.partnerLang), settings.qualityTier).filterNot { models.isInstalled(it) }

    /** 默认一起下载、缺了不挡对话的包里还没装的 */
    fun missingExtras() = defaultExtras().filterNot { models.isInstalled(it) }

    /** 当前语言对、档位默认一起下载、缺了不挡对话的包（声纹模型、草稿小模型） */
    fun defaultExtras() =
        ModelCatalog.defaultExtrasFor(settings.listenDiarize, listOf(settings.myLang, settings.partnerLang), settings.qualityTier, models::isInstalled)

    /** 当前这对、这一档要的全部模型（必需 + 默认一起下 + 拍照认字），R114 */
    fun pairAllPacks() = com.offlinetranslator.app.model.LanguagePacks.forLangs(
        listOf(settings.myLang, settings.partnerLang), settings.qualityTier, settings.mtModelUrl, settings.listenDiarize, models::isInstalled,
    )

    /** 全部常用语言这一档要的模型，当前这对排前面（后台排队下载用），R114 */
    fun commonAllPacks() = com.offlinetranslator.app.model.LanguagePacks.orderForDownload(
        pairAllPacks(),
        com.offlinetranslator.app.model.LanguagePacks.forLangs(settings.commonLangs, settings.qualityTier, settings.mtModelUrl, settings.listenDiarize, models::isInstalled),
    )

    /** 当前语言组合能否用自动模式 */
    fun canAutoDetect() = SpeechRecognizer.canAutoDetect(settings.myLang, settings.partnerLang)

    /** 自动模式是否生效（打开了且语言组合支持） */
    val autoMode: Boolean get() = settings.autoDetect && canAutoDetect()

    fun setAutoMode(on: Boolean) {
        stopListening()
        interruptSpeaking()
        if (on && !canAutoDetect()) {
            notice(tr("自动识别需要其中一种语言是中文、英语、日语或韩语（泰语和老挝语之间分不出来）")); return
        }
        settings.autoDetect = on
    }

    /** 旁听模式（D-016S）：只按对方语言听、整屏字幕、默认不朗读 */
    val listenMode: Boolean get() = settings.listenMode

    fun setListenMode(on: Boolean) {
        stopListening()
        interruptSpeaking()
        settings.listenMode = on
        speakers.reset()
        refreshEar()
    }

    // ============================== 耳机同传（R89，D-001J） ==============================

    /** 看看耳机同传该不该生效（进出旁听、改开关、插拔耳机、开始听时调用） */
    fun refreshEar(rebuild: Boolean = false) {
        val want = listenMode && settings.earInterp && earRoute.headphonesOn()
        if (want == earOn) {
            // 换了语言（审查线 12-25）：开着的耳机同传要按新语言重来——念的进度、单独翻好的半截都是旧语言的，
            // 等法也按新的对方语言选；只念换语言以后的新话
            if (want && rebuild) synchronized(earLock) { startEar() }
            return
        }
        earOn = want
        if (want) {
            synchronized(earLock) { startEar() }
            earMuted = _state.value.activeSide == null
            // 正在念的（按“朗读开”念的）念完不再暂停收音
            capture?.paused = false
            capture?.cancelEcho = false
        } else {
            ear = null
            // 耳机拔了 / 断了：排队的不再外放（外放会被麦克风录进去），字幕照常
            if (listenMode && settings.earInterp && speaker.isSpeaking.value) {
                speaker.stopNow()
                notice(tr("耳机断开了，已停止念译文，字幕照常显示"))
            }
            earRoute.stopHeadsetMic()
        }
        _state.update { it.copy(earInterp = want, speaking = if (want) false else it.speaking) }
    }

    /** 耳机同传从头来：新的跟念、清掉单独翻好的半截、只念现在以后的新话 */
    private fun startEar() {
        val from = settings.partnerLang
        val wait = if (EarWait.usedFor(from)) EarWait(cutKit(from)?.rule, TurnWindow.isTight(from)) else null
        ear = EarFollow(TurnWindow.isTight(settings.myLang), ::translateEarRest, wait)
        earRest.clear(); earRestSince.clear()
        earStartId = _state.value.messages.maxOfOrNull { it.id } ?: 0L
        earClock.reset()
    }

    /** 耳机同传换语速、开关自动加快（旁听页和设置里）：排着还没念的也马上按新的念 */
    fun setEarSpeed(speed: Float) { settings.earSpeed = speed }
    fun setEarAuto(on: Boolean) { settings.earAuto = on }

    /** 每 150 毫秒看一次屏幕上的译文，把定下来的新部分按顺序交去念 */
    private fun earTick() = synchronized(earLock) {
        val f = ear ?: return@synchronized
        val msgs = _state.value.messages
        val lastId = msgs.lastOrNull { it.side == Side.PARTNER }?.id
        val ongoing = userSpeaking() || settling() || queued.get() > 0 || processingId != null
        val held = synchronized(holdLock) { hold?.msgId }
        // 还没切出第一段时，边说边出的草稿挂在灰字那条（preview）上，不在 messages 里：也要看（第一声就靠它）
        val pv = _state.value.preview?.takeIf { p -> p.id > earStartId && p.side == Side.PARTNER && msgs.none { it.id == p.id } }
        val items = (msgs.asSequence()
            .filter { it.id > earStartId && it.side == Side.PARTNER && it.attachedTo == null &&
                it.status != MsgStatus.FAILED && it.status != MsgStatus.UNCLEAR } + listOfNotNull(pv))
            .map { m ->
                val final = m !== pv && m.status == MsgStatus.DONE && !m.draft && m.id != held && !(m.id == lastId && ongoing)
                // 正文 + 边说边出草稿的小段：草稿里固定下来的小半句先念（第一声不等停顿切段）；灰字（draft）的正文本身就是草稿拼的
                val body = m.paras.ifEmpty { if (m.source.isBlank() && m.translation.isBlank()) emptyList() else listOf(Para(m.source, m.translation)) }
                val tail = if (m.tailSource.isEmpty() && m.tailTranslation.isEmpty()) emptyList() else m.tailParas.ifEmpty { listOf(Para(m.tailSource, m.tailTranslation)) }
                // 灰字那条（还没切出第一段）整条都是草稿；其他的正文是准确版，草稿小段接在后面
                EarFollow.Item(m.id, m.translation, m.faint, final, body + tail, draftFrom = if (m === pv || m.draft) 0 else body.size,
                    streaming = m !== pv && m.status == MsgStatus.TRANSLATING)
            }.toList()
        val tick = System.nanoTime() / 1_000_000
        val out = f.update(items, tick, earClock.backlog(tick), earClock.idle(tick))
        if (out.isEmpty() || earMuted) return@synchronized
        // 模拟器测试（喂录音时）才打：每次交去念时各条消息的样子，查重复念 / 跳读用（不在真机日志里留对话内容）
        if (com.offlinetranslator.app.audio.AudioCapture.testFeed != null) runCatching {
            val d = items.joinToString(" ‖ ") { m ->
                "#${m.id}${if (m.final) "F" else ""}${if (m.streaming) "S" else ""} d=${m.draftFrom} [${f.debugOf(m.id)}] " +
                    m.parts().joinToString(" | ") { q -> "${q.source.takeLast(40)}=>${q.translation.takeLast(30)}" }
            }
            android.util.Log.i("EarDbg", "念 ${out.joinToString("／")} ← $d")
        }
        val to = settings.myLang
        for (t in out) {
            val now = System.nanoTime() / 1_000_000
            val back = earClock.backlog(now)
            val rate = earClock.push(now, t, to, settings.earSpeed, settings.earAuto)
            earLog.add(Triple(now, t, rate))
            while (earLog.size > 400) earLog.removeAt(0)
            runCatching { com.offlinetranslator.app.diag.DiagJournal.record("ear", mapOf("chars" to t.length, "rate" to rate, "backlog" to back, "rewrites" to f.rewrites)) }
            // 加快多少按交出去时排了多少算；底数（用户选的耳机语速）轮到念时再取，中途换档排着的也马上变
            speaker.enqueueEar(t, to) { EarPace.rate(back, settings.earSpeed, settings.earAuto) }
        }
    }

    /** 耳机同传：念过前半截的话，剩下那截原文用快模型单独翻（约 0.1～0.3 秒）。还在翻返回 null；翻不了、等太久返回空串 */
    private fun translateEarRest(raw: String): String? {
        if (earMuted) return ""
        earRest[raw]?.let { return it }
        val now = System.nanoTime() / 1_000_000
        val since = earRestSince.putIfAbsent(raw, now)
        if (since != null) return if (now - since > EAR_REST_WAIT_MS) "" else null
        trimEarRest()
        val from = settings.partnerLang
        val to = settings.myLang
        scope.launch(Dispatchers.Default) {
            val t = try {
                AdultContext.document { translateDetachedInDocument(raw, from, to, emptyList(), false, { }, fast = true, rough = true) }
            } catch (e: Throwable) { rethrowIfStopped(e); "" }
            earRest[raw] = t
        }
        return null
    }

    /**
     * 单独翻好的半截只在刚念到那几句时有用；一场连着听几个小时两张表会一直涨（全方位再审查第 16 条）。
     * 超过 [EAR_REST_KEEP] 条就按开始翻的先后去掉最旧的一半；已被去掉、后台才翻完写回来的也一起清。
     */
    private fun trimEarRest() {
        if (earRestSince.size <= EAR_REST_KEEP) return
        earRestSince.entries.sortedBy { it.value }.take(earRestSince.size - EAR_REST_KEEP / 2).forEach { earRestSince.remove(it.key) }
        earRest.keys.retainAll(earRestSince.keys)
    }

    /** 旁听时区分说话人：开着、但声纹模型还没下载 */
    fun speakerModelMissing(): Boolean = listenMode && settings.listenDiarize && !tagger.installed

    private fun diarizing(side: Side?): Boolean = listenMode && settings.listenDiarize && side == Side.PARTNER && tagger.installed

    /** 用户长按把这句改成别的说话人（编号从 0 起）；后面的话按改过的声音来分 */
    fun setSpeaker(id: Long, label: Int) {
        speakers.relabel(id, label)
        updateMessage(id) { it.copy(speaker = label) }
    }

    /** 区分说话人的人数上限改了 */
    fun onListenSpeakersChanged() {
        speakers.maxSpeakers = settings.listenSpeakers
    }

    /**
     * 点击某一方的按钮：没在听这一方就开始听，正在听就停止。
     * 自动模式下两个按钮作用相同：开始/停止自动识别。旁听模式下只听对方。
     */
    fun toggle(side: Side) {
        val s = _state.value
        if (listenMode) {
            if (s.activeSide == Side.PARTNER && (!s.speaking || earOn)) stopListening() else startListening(Side.PARTNER)
        } else if (autoMode) {
            if (s.autoListening && !s.speaking) stopListening() else startListening(null)
        } else {
            if (s.activeSide == side && !s.speaking) stopListening() else startListening(side)
        }
    }

    /** 普通对话（两个按钮）上次听的是哪一方：耳机按键开始时接着听这一方（[headsetPress]） */
    @Volatile private var lastSide: Side? = null

    /**
     * 耳机按一下（E8，R104）：正在听就停止，没在听就开始（听哪一方见 [HeadsetKey.startSide]）。
     * 返回 true = 开始听，false = 停止。按住说话的“按住”状态不归耳机管，这里只做点一下开/关。
     */
    fun headsetPress(): Boolean {
        val s = _state.value
        val listening = s.activeSide != null || s.autoListening
        if (listening) {
            stopListening()
            runCatching { com.offlinetranslator.app.diag.DiagJournal.record("headset", mapOf("action" to "stop")) }
            return false
        }
        startListening(HeadsetKey.startSide(listenMode, autoMode, lastSide))
        runCatching { com.offlinetranslator.app.diag.DiagJournal.record("headset", mapOf("action" to "start")) }
        return true
    }

    /** 按住说话进行中（R54）：手指按着按钮。只在收音线程外读写，[userSpeaking] 用它决定压着朗读、并句 */
    @Volatile private var pushToTalk = false
    /** 按住说话松手后结束收音的那一轮（[pressEnd]）；它收音彻底结束时置 [pttEnded] */
    @Volatile private var pttEndSession = -1L
    /** 按住说话已松手、最后半句已交出：压着的朗读一等队列空就念，不再等安静判断 */
    @Volatile private var pttEnded = false

    /**
     * 按钮按下（R54，按住说话）：立即打断朗读、开始听这一方，先按“按住”算——停顿照样切段、提前识别翻译、灰字，
     * 但不算说完，译文压着不念。松开时调 [pressEnd]。
     * 这一方本来就在“点一下”的连续听（上一次是短按），按下就是结束（返回 false，松开时什么也不做）。
     */
    fun pressStart(side: Side): Boolean {
        val s = _state.value
        if (s.activeSide == side && !s.holding && !s.speaking) {
            stopListening()
            return false
        }
        startListening(side, hold = true)
        return true
    }

    /**
     * 按钮松开。[heldMs] 按了多久：短于 [TAP_MAX_MS] 算“点一下”——照旧边听边按停顿断句（或手动结束方式），再点一下结束；
     * 否则是按住说话说完了：立刻结束收音（不补录、不做停顿判断，用户 12-22），最后半句交给识别，
     * 前面压着的译文并好后照常朗读。
     */
    /** 按住说话松手后多录多少毫秒（设置“松手后多录”，默认 0.2 秒） */
    fun pttTailMs(): Long = (settings.pttTailSeconds * 1000).toLong()

    fun pressEnd(side: Side, heldMs: Long) {
        if (!pushToTalk || _state.value.activeSide != side) return
        if (heldMs < TAP_MAX_MS) {
            if (settings.manualStop) {
                // 手动结束方式要从开头攒录音：按下那一下还没开始说，重新开一轮就行
                startListening(side)
            } else {
                pushToTalk = false
                _state.update { it.copy(holding = false) }
            }
            return
        }
        pushToTalk = false
        _state.update { it.copy(holding = false) }
        val session = listenSession
        pttEndSession = session
        // 用户 12-22：“按住按钮结束录音为什么还要停顿判断”“算了默认0.2秒，设置里可调”——松手就是说完了，不等说话检测判断，
        // 按设置再多录一小会儿（默认 0.2 秒，防截尾字）就停止收音、最后半句马上交出去识别（D-004H）
        val tail = pttTailMs()
        scope.launch {
            if (tail > 0) delay(tail)
            if (session == listenSession) stopListening()
        }
    }

    /**
     * 连续对话模式（R54）：点一下打开就开始听，自动判断这句是两种语言里的哪一种、翻译、朗读（朗读可单独关）。
     * 关掉回到默认的按住说话双按钮。返回是否真的打开了。
     */
    fun setContinuous(on: Boolean): Boolean {
        setAutoMode(on)
        if (on && autoMode) {
            // 和原来点大按钮一样直接开始听（缺说话检测模型时 startListening 自己提示）；不拿“缺哪些包”拦：
            // 缺的可能只是提速用的可选模型（如换了文件名的 VoxNexus），拦了会让开关点了没反应
            startListening(null)
            return true
        }
        return false
    }

    /** 朗读开关（对话页上的“朗读”）：关掉时立即停掉正在念的 */
    fun setSpeakEnabled(on: Boolean) {
        settings.speakEnabled = on
        if (!on) stopSpeaking()
        // 朗读关着时不提前加载朗读模型（见 warmUp）：一打开就在后台加载，第一句念时不用等
        else preloadVoices()
    }

    /** 旁听页的“朗读开/不朗读” */
    fun setListenSpeak(on: Boolean) {
        settings.listenSpeak = on
        if (on) preloadVoices() else stopSpeaking()
    }

    private fun preloadVoices() {
        scope.launch(Dispatchers.Default) { langsInUse().forEach { speaker.preload(it) } }
    }

    /** 一键开始（小组件、快捷开关、通知栏“继续对话”）。返回是否进了连续对话 */
    fun quickStart(): Boolean = when (ControlRules.quickStart(listenMode, canAutoDetect())) {
        ControlRules.QuickStart.LISTEN_IN -> { startListening(Side.PARTNER); false }
        ControlRules.QuickStart.CONTINUOUS -> setContinuous(true)
        ControlRules.QuickStart.MY_SIDE -> { startListening(Side.ME); false }
    }

    /**
     * side 为 null：自动模式，不分哪一方。[hold]：按住说话（见 [pressStart]）。
     * 不阻塞调用线程：说话检测器的创建、等上一轮收音结束、打开麦克风都在后台进行。
     */
    fun startListening(side: Side?, hold: Boolean = false) {
        if (AudioCapture.testFeed == null &&
            androidx.core.content.ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            onNeedMic?.invoke() == true
        ) return
        if (side != null && !listenMode) lastSide = side
        if (warmedAt == 0L) rewarm()
        refreshEar()
        // 耳机同传：正在听时重新开始（换语言等）不打断还没念完的（每句都要念完，用户 12-24“旧的跳过不行”）
        if (!earOn) interruptSpeaking()
        earMuted = false
        // 用户自己点了按钮（常见是朗读中途打断接着说）：这次朗读不再触发“念完自动切到另一方”
        lastSpokenSide = null
        val vadPack = ModelCatalog.VAD
        if (!models.isInstalled(vadPack)) {
            notice(tr("请先到“模型管理”下载所需模型")); return
        }
        quietSegs = 0
        quietHinted = false
        val c = synchronized(listenLock) {
            capture ?: AudioCapture(::newVad).also {
                capture = it
                it.audioManager = appContext.getSystemService(android.media.AudioManager::class.java)
                it.echo = speaker.echo
                it.echoStore = java.io.File(appContext.filesDir, "echo_filter.bin")
            }
        }
        // 切到其他应用、锁屏时继续听（R48）：在用户点开始、界面可见时启动前台服务（后台启动不了）
        onListenStart?.invoke()
        synchronized(listenLock) {
            // stop 不等待，上一轮在后台收尾；新一轮会在后台先等它结束
            if (c.isRunning) c.stop()
            val session = ++listenSession
            draftsOpen = true
            // 按住说话：松手才算说完，但中间停顿照样分段先识别翻译（长段说话边说边译，D-015），所以不用手动结束方式攒着
            val ptt = hold && side != null
            pushToTalk = ptt
            pttEnded = false
            // 手动结束方式：这一轮说话检测切出来的各段先攒着，等用户再点一下（收音彻底结束）才一起处理
            // 只管短按：旁听、连续对话是边听边出，不攒（[ControlRules.holdUntilTap]）
            val take = if (ControlRules.holdUntilTap(settings.manualStop, ptt, listenMode, side == null)) ManualTake(side, session) else null
            _state.update {
                it.copy(activeSide = side, autoListening = side == null, manualRecording = take != null, holding = ptt,
                    hearingSpeech = false, micInterrupted = false, idlePaused = false)
            }
            lastHeardMs = System.currentTimeMillis()
            // M8：连续对话（不是旁听、不是按住/短按）很久没人说话就自动暂停
            if (side == null && !listenMode && settings.idlePause) watchIdle(session)
            _level.value = 0f
            c.paused = false
            // 耳机同传：默认手机麦克风收对方（连着蓝牙耳机也不切过去）；设置里改用耳机麦克风时指定它（蓝牙要切通话模式）
            c.preferredMic = if (earOn) earRoute.micFor(settings.earMic).also { if (settings.earMic) earRoute.startHeadsetMic(it) } else null
            // 按住说话：第一段话从录音开头补起（按下就开口时开头不丢，用户 12-22“点击按钮开头存在漏录”）
            c.holdStart = ptt
            // 停顿判断按说话的语言定（R67）：知道谁在说就按他的语言，自动判断时取两种语言里长的
            val silence = settings.silenceFor(if (side != null) listOf(langOf(side)) else listOf(settings.myLang, settings.partnerLang))
            val gen = langGen
            settleUntilMs = 0L
            // 按意思切段（D-001D）：知道说的是中文或英语、停顿时间没自己调过时用；其他语言、自动判断是谁在说、手动结束时照旧按停顿切
            val spoken = side?.let { langOf(it) }
            // 连续对话说中文和英语：边听边认是谁（D-004D）
            val either = side == null && take == null && canTell()
            val smart = either || SMART_CUT && spoken != null && take == null && settings.silenceCustom == null &&
                com.offlinetranslator.app.cut.CutKit.supports(spoken.code) && recognizer.canHearWords(spoken)
            telling = either
            recognizer.cutting = smart
            com.offlinetranslator.app.audio.CaptureDiag.rawEnabled = settings.diagKeepAudio
            com.offlinetranslator.app.refine.ConvAudio.enabled = settings.saveConvAudio
            c.start(
                scope = scope,
                silence = silence,
                // 界面不可见（切到后台）时不刷音量条：每秒几十次状态更新白占 CPU，后台识别翻译少被抢（D-001B 提速）
                onLevel = { lv -> if (session == listenSession && uiVisible) { _level.value = lv } },
                onSpeechStart = { speechStartMs = System.nanoTime() / 1_000_000 - DraftRules.SPEECH_CONFIRM_MS; lastHeardMs = System.currentTimeMillis(); if (session == listenSession) _state.update { it.copy(hearingSpeech = true) } },
                onInterrupted = { v ->
                    if (session == listenSession) {
                        _state.update { it.copy(micInterrupted = v, hearingSpeech = if (v) false else it.hearingSpeech) }
                        if (v) { _level.value = 0f; notice(tr("麦克风被来电或其他应用占用，暂时听不到；放开后会自动接着听")) }
                        else lastHeardMs = System.currentTimeMillis()
                    }
                },
                onSegment = { samples ->
                    if (take != null) onManualSegment(take, samples)
                    else onSegment(side, samples, stopTailMs = if (pttEndSession == session) pttTailMs() else 0L, gen = gen)
                },
                earlySilence = if (take == null && settings.earlyAsr) earlySilenceFor(silence, (if (side != null) listOf(langOf(side)) else listOf(settings.myLang, settings.partnerLang)).any { it == Lang.EN }) else 0f,
                onEarlySegment = { samples -> if (session == listenSession) onEarlySegment(side, samples) },
                // 边说边出草稿（R68）；手动结束方式结束才处理，不出
                onDraft = if (take == null && settings.earlyPreview) { samples -> if (session == listenSession) onDraftAudio(side, samples) } else null,
                // 长段先切门槛（D-008H）：知道谁在说就按他的语言，自动判断时两种语言都算
                longCutSeconds = AudioCapture.longTurnCutSeconds(
                    if (side != null) listOf(langOf(side)) else listOf(settings.myLang, settings.partnerLang)),
                smart = if (smart) ({ cutKit(spoken ?: settings.partnerLang) }) else null,
                two = if (either) ::twoWay else null,
                hear = { x, enough, alive -> spoken?.let { recognizer.hearWords(it, x, enough, alive) } },
                turn = if (smart && spoken != null) recognizer.turnScorer(spoken) { appContext.assets.open("cut/turn-mvn.bin").use { it.readBytes() } } else null,
                onSpeechEnd = {
                    if (session == listenSession) {
                        settleUntilMs = System.nanoTime() / 1_000_000 +
                            (if (settings.silenceCustom == null) SpeechHold.settleMs(if (smart) minOf(c.segmentPause, silence) else silence) else 0L)  // 用户自己调过的照他的
                        _state.update { it.copy(hearingSpeech = false) }
                    }
                },
                onError = { msg ->
                    take?.failed = true
                    notice(msg)
                    if (session == listenSession) {
                        pushToTalk = false
                        _state.update {
                            it.copy(activeSide = null, autoListening = false, manualRecording = false, holding = false, hearingSpeech = false,
                                micInterrupted = false)
                        }
                        _level.value = 0f
                    }
                },
                // 收音结束时还没说完的半句会作为最后一段交出（在这之前）；没有交出的灰字到这里收起
                onStopped = {
                    if (take != null) {
                        finishManual(take)
                    } else {
                        // 收音停了：正在做的草稿作废；这段话要是没切出来（太短被丢），接在气泡后面的那截草稿也收掉
                        val open = endDraft()
                        settlePending(only = open)
                        clearPreview()
                        // 按住说话松手：最后半句已经在这之前交出排队，压着的译文处理完就念
                        if (pttEndSession == session) { pttEnded = true; holdSignal.trySend(Unit) }
                    }
                },
            )
        }
        // 提前加载识别模型，第一句话不用等
        scope.launch(Dispatchers.Default) {
            if (side == null) recognizer.preloadAuto(settings.myLang, settings.partnerLang, canTell()) else recognizer.preload(langOf(side))
        }
    }

    /**
     * 提前那路的停顿判断：比正式的短 [EARLY_ASR_LEAD_SECONDS] 秒；
     * 不短于 [EARLY_PAUSE_SECONDS]：停顿判断按语言缩短后（R67），灰字和长段先切仍在停 0.5 秒时做，和原来一样，不会切得更碎。
     * D-006 起连翻译也提前做，提前 0.5 秒比 0.4 秒更划算：命中率 中 86→81%、泰 92→89%、越 75→68%，
     * 但每次命中多省 0.1 秒（识别 + 翻译一般超过 0.5 秒），三种语言按“命中率 × 提前量”算都是 0.5 秒更快。
     */
    private fun earlySilenceFor(silence: Float, english: Boolean = false): Float =
        PauseDefaults.earlyPause(silence, english, EARLY_ASR_LEAD_SECONDS)

    /** 这一轮连续对话按意思切段、边听边认是哪种语言（D-004D） */
    @Volatile private var telling = false

    private fun canTell() = SMART_CUT && settings.silenceCustom == null && recognizer.canTellWords(settings.myLang, settings.partnerLang)

    private fun twoWay(): com.offlinetranslator.app.audio.TwoWay? {
        val a = settings.myLang
        val b = settings.partnerLang
        fun of(code: String) = if (code == a.code) a else b
        return com.offlinetranslator.app.audio.TwoWay(
            mapOf(a.code to (cutKit(a) ?: return null), b.code to (cutKit(b) ?: return null)),
            tell = { x, hint -> recognizer.tellWords(a, b, x, hint?.let(::of))?.let { (l, h) -> com.offlinetranslator.app.audio.TwoWay.Told(l.code, h.takeIf { l == Lang.ZH }) } },
            hear = { code, x, alive -> of(code).let { if (it == Lang.ZH) recognizer.toldWords(x, alive) else recognizer.hearWords(it, x, alive = alive) } },
        )
    }

    /** 自动模式判断语种时参考的“上一句是谁说的”（提前识别和正式识别必须用同一个参考，结果才一样） */
    private fun autoHint(): Lang? {
        // 上一句的朗读还压着，说明多半是同一个人接着说的，这时把参考反过来，判断不了就算同一个人
        val heldLang = synchronized(holdLock) { hold?.from }
        return when (heldLang) {
            null -> lastSpeakerLang()
            settings.myLang -> settings.partnerLang
            else -> settings.myLang
        }
    }

    /**
     * 收音线程回调：停顿到一半先切出一段（正式那路还没认定说完）。只在前面没有正在识别/翻译、也没有排队的句子时
     * 才提前识别，免得和正在进行的翻译抢 CPU；新的候选来了，旧的作废。
     */
    private fun onEarlySegment(side: Side?, samples: FloatArray) {
        if (samples.size < AudioCapture.SAMPLE_RATE * MIN_SEGMENT_SECONDS) return
        if (queued.get() > 0 || processingId != null) return
        synchronized(specLock) { draftHalt.incrementAndGet() }   // 提前识别真的接手了，才让正在做的那一拍草稿作废
        val hint = if (side == null) autoHint() else null
        val earlyOverlap = (capture?.segmentOverlap ?: 0).coerceIn(0, samples.size)
        // 压着的上一句还能并（同一方/自动模式）：提前把整轮的录音拼好，识别完这一段接着识别整轮（D-015）
        val pending = synchronized(holdLock) {
            hold?.let { h -> turns[h.msgId]?.takeIf { (side == null || h.side == side) && !it.full }?.let { t -> Triple(t, t.openCount, t.peekWindow(samples, earlyOverlap)) } }
        }
        val job = scope.async(Dispatchers.Default, start = CoroutineStart.LAZY) {
            if (side != null) {
                val lang = langOf(side)
                // 已知是同一方接着说、整轮就是要识别的：单独这一段先不识别（正式那段用整轮的结果）
                if (pending != null && pending.third !== samples) lang to "" else lang to recognizer.recognize(lang, samples)
            } else {
                recognizer.recognizeAuto(settings.myLang, settings.partnerLang, samples, hint)
            }
        }
        early?.result?.cancel()
        early?.window?.cancel()
        val e = EarlyAsr(samples, side, hint, job)
        if (pending != null) {
            val (turn, count, audio) = pending
            e.turn = turn
            e.openCount = count
            e.window = scope.async(Dispatchers.Default, start = CoroutineStart.LAZY) {
                val (lang, _) = job.await()
                if (lang != turn.from) null else if (audio === samples) null else recognizer.recognize(lang, audio)
            }
        }
        early = e
        job.start()
        e.window?.start()
        scope.launch {
            e.awaitOrNull()?.let { startEarlyMt(e, side, it.first, it.second) }
            // D-020：能并进压着的上一句时不提前翻译；整轮重识别出来后，把未定稿的几段按正式翻译的顺序先打好分
            val w = e.window
            if (pending != null && w != null) prescoreOpen(e, pending.first, w)
        }
    }

    /**
     * D-020 提速：并句（压着的上一句接着说）时正式那路会把整轮未定稿部分按段（[TurnWindow.splitOpen]）逐段翻译、逐段过一遍
     * [AdultContext.observe]，每段一次看上下文打分（模拟器约 30–40 ms/段）。停顿时整轮已经重识别好了（[EarlyAsr.window]），
     * 空闲时按同样的分段、同样的先后先把分打好；以前这条路只打了单独那一段（还常是空的），并句时一次也命中不了。
     * 不改结果：分数进 [ContextScorer] 的缓存，文字或上文对不上就照旧现算。
     */
    private suspend fun prescoreOpen(e: EarlyAsr, turn: TurnWindow, window: Deferred<String?>) {
        val raw = awaitWindow(window)?.takeIf { it.isNotBlank() } ?: return
        if (holdDraft(turn.from, raw) || early !== e || processingId != null) return
        val text = names.apply(raw, turn.from)
        if (SpeechRecognizer.isUnclear(text)) return
        val todo = synchronized(holdLock) {
            // 正式那路先把这一段录音并进来（admit）再切：按并进来以后的段数切，切法才一样
            val pieces = turn.splitOpen(text, pendingSegments = 1)
            pieces.filterIndexed { i, p -> turn.cached(p, turn.contextFor(pieces, i)) == null }
        }
        withContext(Dispatchers.Default) { runCatching { AdultContext.prescoreAll(todo, turn.from) } }
    }

    /** 联网翻译开着（会走联网）时不提前翻：联网每句都要花对方的额度，也不占离线模型 */
    /**
     * 拍照翻译（D-001P）翻一块文字（菜名/段落/条款）：有网且开了联网增强时联网优先、离线同时跑兜底（[OnlineFirst]）；
     * 离线和对话共用一把翻译锁、同一套按语言方向自动挑模型（[OfflineTranslator.translate]）。
     * [context]：同一页前几块的（原文, 译文），当上文带给模型。返回 (译文, 是否联网译的)。
     * 亲密语境：调用方用 [AdultContext.snapshot]/[AdultContext.restore] 隔开，拍照内容不影响对话（见 PhotoSession）。
     */
    suspend fun translateBlock(text: String, from: Lang, to: Lang, context: List<Pair<String, String>>,
                               extra: com.offlinetranslator.app.mt.PhotoExtras? = null, onPartial: (String) -> Unit): Pair<String, Boolean> {
        val history = context.map { Turn(from, it.first, it.second) }
        val offlineRun: suspend ((String) -> Unit) -> String = { cb -> mtLock.withLock { offline.translate(text, from, to, history, extra, cb) } }
        if (onlineActive()) {
            val r = OnlineFirst().run(
                online = { cb -> online.translateStreaming(text, from, to, history, cb) },
                offline = offlineRun,
                onPartial = onPartial,
                onSwitch = { onPartial("") },
            )
            r.error?.let { lastOnlineError = it.message }
            return r.text to r.viaOnline
        }
        return offlineRun(onPartial) to false
    }

    /**
     * 拍照翻译菜单页几块一起翻（D-012P，见 [com.offlinetranslator.app.mt.OfflineTranslator.translatePhotoBatch]）。
     * 联网翻译开着时返回 null（联网每块单独请求，调用方照旧一块一块 [translateBlock]）。
     */
    suspend fun translateBlocks(items: List<com.offlinetranslator.app.mt.PhotoItem>, from: Lang, to: Lang,
                                onDone: (Int, String) -> Unit): List<String>? {
        if (onlineActive()) return null
        return mtLock.withLock { offline.translatePhotoBatch(items, from, to, onDone) }
    }

    /** 离开拍照页：放掉几块一起翻用的那份上下文 */
    fun releasePhotoBatch() {
        scope.launch(Dispatchers.Default) { runCatching { mtLock.withLock { offline.releasePhotoBatch() } } }
    }

    /** 拍照翻译页打开时：后台加载并预热离线翻译模型（和对话共用翻译锁，不和正在翻的抢） */
    suspend fun prepareTranslate(from: Lang, to: Lang) {
        runCatching { mtLock.withLock { offline.ensureLoaded(); offline.warm(from, to) } }
    }

    /** 拍照翻译第二遍：这一块要不要用高质量模型重翻（联网时不重翻，联网已经是最好的） */
    fun photoRefines(text: String, from: Lang, to: Lang): Boolean = !onlineActive() && offline.photoRefines(text, from, to)

    /** 拍照翻译用：联网翻译现在能不能用（界面显示“联网翻译”标记） */
    fun onlineAvailable(): Boolean = onlineActive()

    private fun onlineActive(): Boolean = settings.onlineEnabled && online.isConfigured() && Network.isOnline(appContext)

    /**
     * 印地语被写成乌尔都文的那种句子，正式那路要先改写成天城文（见下面 urduToHindi），提前翻译、草稿对不上就不做。
     * D-001HM：原来印地语一律不提前翻、不出草稿（旧的通用识别模型常出乌尔都文）；现用的印地语专用模型只出天城文，
     * 所以只挡真出了阿拉伯字母的句子，其余和别的语言一样边说边出。
     */
    private fun holdDraft(lang: Lang, text: String) = com.offlinetranslator.app.lang.Langs.of(lang).holdDraft(text)

    /** 提前识别出字以后，条件都满足就在后台先翻译（见 [EarlyMt]） */
    private fun startEarlyMt(e: EarlyAsr, side: Side?, lang: Lang, text: String) {
        synchronized(specLock) { startEarlyMtLocked(e, side, lang, text) }
    }

    private fun startEarlyMtLocked(e: EarlyAsr, side: Side?, lang: Lang, text: String) {
        if (early !== e || queued.get() > 0 || processingId != null) return
        if (text.isBlank() || SpeechRecognizer.isUnclear(text)) return
        val who = side ?: if (lang == settings.myLang) Side.ME else Side.PARTNER
        val from = langOf(who)
        if (from != lang) return
        if (holdDraft(lang, text) || synchronized(holdLock) { hold } != null || onlineActive()) {
            // D-018：不提前翻译时也先把打分小模型的分算好（空闲时才算，不和别的句子的翻译抢核），正式那句直接用
            scope.launch(Dispatchers.Default) { runCatching { AdultContext.prescore(text, from) } }
            return
        }
        val to = langOf(other(who))
        val m = EarlyMt(text, from, to)
        // 停顿时提前翻（之后多半直接当准确版用）：屏幕草稿里原文没变的小半句、尾巴也沿用已显示的译文（D-001D 跳动修法二，见 reusePlan）
        val reuse = if (mayReuse()) draft?.takeIf { it.who == who && it.live.from == from && it.live.to == to }
            .let { d -> if (d == null) reuseSkip("early", "noDraft") else planReuse({ t -> synchronized(d) { d.live.finish(t, withTail = true) } }, 0, text, from, to, "early") } else null
        m.job = scope.async(Dispatchers.Default, start = CoroutineStart.LAZY) {
            val r = mtLock.withLock {
                m.before = AdultContext.snapshot()
                val show: (String) -> Unit = { p ->
                    synchronized(m) {
                        m.partial = p
                        m.listener?.invoke(p)
                    }
                    previewTranslation(e, p, done = false)
                }
                if (reuse == null) offline.translateStreaming(text, from, to, history(from, to), onPartial = show) else {
                    val head = reuse.keptTr.fold("") { a, t -> TurnWindow.joinTranslation(a, t, to) }
                    if (reuse.rest.isBlank()) head.also(show) else {
                        val rest = offline.translateStreaming(reuse.rest, from, to, history(from, to), lead = reuse.keptSrc.joinToString("\n")) { p ->
                            show(TurnWindow.joinTranslation(head, p, to))
                        }
                        if (rest.isBlank()) "" else TurnWindow.joinTranslation(head, rest, to)
                    }
                }
            }
            previewTranslation(e, r, done = true)
            // 停顿时连朗读的第一段也先合成好（D-007）：正式念的第一段和它一样就直接播，见 Speaker.prefetch
            if (speakAllowed() && specMt === m) firstSpokenChunk(r, to)?.let { speaker.prefetch(it, to, settings.ttsSpeed) }
            r
        }
        specMt?.let { dropEarlyMt(it) }
        specMt = m
        if (settings.earlyPreview) showPreview(e, side, who, from, to, text)
        m.job.start()
    }

    /** 出灰字气泡，或原地更新已有的灰字（在 [specLock] 里调） */
    private fun showPreview(e: EarlyAsr, side: Side?, who: Side, from: Lang, to: Lang, text: String) {
        val old = preview?.takeIf { it.side == side && it.who == who }
        val p = old ?: Preview(ids.getAndIncrement(), side, who)
        p.early = e
        p.stale = old != null
        preview = p
        previewUiAt = 0L
        _state.update { st ->
            val prev = st.preview?.takeIf { it.id == p.id }
            st.copy(preview = (prev ?: Message(p.id, who, from, to, status = MsgStatus.TRANSLATING, draft = true))
                .copy(source = text, fromLang = from, toLang = to))
        }
    }

    /** 提前翻译出了字：灰字跟着更新（限刷新频率；接着说过的旧译文不先缩短，见 [Preview.stale]） */
    private fun previewTranslation(e: EarlyAsr, partial: String, done: Boolean) {
        val p = preview ?: return
        if (p.early !== e) return
        val now = System.nanoTime() / 1_000_000
        if (!done && now - previewUiAt < PARTIAL_UI_MS) return
        _state.update { st ->
            val m = st.preview?.takeIf { it.id == p.id } ?: return@update st
            if (p.stale && !done && partial.length < m.translation.length) return@update st
            p.stale = false
            previewUiAt = now
            st.copy(preview = m.copy(translation = partial, faint = 0))
        }
    }

    /** 一段还没切出来的话的草稿（R68）；[epoch] 变了（这段已经切出来）就作废 */
    private class Draft(val epoch: Int, val who: Side, val live: LiveDraft) {
        /** 等着翻的：新说完的小半句（按顺序）、最新的尾巴（只留最新一份）。读写、以及动 [live] 都要锁住这个对象 */
        val fixedTodo = ArrayDeque<String>()
        var tailTodo: String? = null
        /** I2：最新一份两次一致的全部原文，按注意力定译文（只留最新一份） */
        var alignTodo: String? = null
        val translating = java.util.concurrent.atomic.AtomicBoolean(false)
    }
    @Volatile private var draft: Draft? = null
    /** 正在出草稿的是哪一段（[draftEpoch]）；-1 = 没在出 */
    private val drafting = AtomicInteger(-1)
    private val draftEpoch = AtomicInteger(0)
    /** 停顿时提前识别接手了：正在做的这一拍草稿作废（不盖掉更准的提前结果），接着说还接着用同一份草稿 */
    private val draftHalt = AtomicInteger(0)
    /** 上次草稿翻译用了多久（毫秒）：这个方向没有快模型、翻得慢时只翻说完的小半句，不翻尾巴 */

    /**
     * 收音线程回调：话还没停，先把目前为止的录音重识别一次出草稿（R68，见 [LiveDraft]）。同一时间只做一个，
     * 上次没做完就跳过这一拍。
     *
     * ★返工（用户 12-22 真机 2e8e691：“上一段显示出来，下一段很长一段话它要等说完才显示”“说了尽量做到同声传译”）：
     * 原来前面有话在排队、在识别翻译时草稿一律让路。长段话每几秒切出一段，手机上处理一段（整轮重识别 + 翻译）要好几秒，
     * 于是第二段起草稿几乎总被挡住或做到一半作废，只有第一段边说边出。现在草稿不看前面忙不忙，照出（见 [DraftRules]）。
     */
    private fun onDraftAudio(side: Side?, samples: FloatArray) {
        if (!draftsOpen) { diagDraftSkip("closed"); return }   // 收音已经停了：晚到的草稿没有准确版来收，不能上屏
        val epoch = draftEpoch.get()
        // 上一段的草稿还占着位置（多半在排队等识别器，轮到时发现那段已经切走就不认了）：不挡这一段的第一拍（D-005D）。
        // 自动判断语种那条路轮到时不会放弃，照旧等它做完
        val busy = drafting.get()
        val blocked = busy == epoch || side == null && busy >= 0
        if (!DraftRules.mayStart(blocked, queued.get(), processingId != null)) { diagDraftSkip(if (blocked) "draftBusy" else "accurateBusy"); return }
        if (!drafting.compareAndSet(busy, epoch)) { diagDraftSkip("draftBusy"); return }
        val halt = draftHalt.get()
        // 第一拍来的时候这段话已经说了 samples 这么长
        draftStats.getOrPut(epoch) { DraftStat(System.nanoTime() / 1_000_000 - samples.size * 1000L / AudioCapture.SAMPLE_RATE, speechStartMs) }.tries++
        scope.launch(Dispatchers.Default) {
            try {
                runDraft(side, samples, epoch, halt)
            } catch (e: Throwable) {
                rethrowIfStopped(e)   // 草稿出错不影响正式流程
            } finally {
                drafting.compareAndSet(epoch, -1)
            }
        }
    }

    /**
     * 这段话的草稿到此为止（切出去了、收音停了、对话清空了），返回它的编号。和草稿上屏用同一把锁（[specLock]）：
     * 草稿要么在这之前已经上屏（随后由这一段的准确版收走），要么看到编号变了就不上屏——不会有“晚到的旧草稿”盖在新内容上。
     */
    /** 正在收音（开始收音置真、停止收音置假）：只有这期间才出草稿 */
    @Volatile private var draftsOpen = false

    private fun endDraft(said: String = ""): Int = synchronized(specLock) {
        // 这段切出去了，但准确版可能还要排一会儿队：草稿先记下，后面几段的草稿接在它后面显示（RW14），准确版出来再销掉
        draft?.let { d ->
            synchronized(d) { d.live.reveal() }
            val src = draftSource(d)
            if (src.isNotBlank()) {
                val t = pend(d, src, said)
                pendingTails[d.epoch] = t
                // 还没有正式气泡、挂在灰字上的：灰字里多出来的下一句开头当场裁掉（它马上原地转正，留着会和下一段的草稿重复）
                if (t.said.isNotEmpty() && preview?.who == d.who) _state.update { st ->
                    val (ps, pt) = pendingPrefix(d.epoch + 1, d.who, d.live.from)
                    st.copy(preview = st.preview?.copy(source = ps, translation = pt, faint = 0,
                        paras = pendingParas(d.epoch + 1, d.who, d.live.from, emptyList()).takeIf { it.size > 1 }.orEmpty()))
                }
            }
        }
        draft = null
        draftEpoch.getAndIncrement().also { now -> pendingTails.headMap(now - 32).clear() }
    }

    /**
     * 已经切出去、准确版还没出来的各段话的草稿（按段的编号排）。以前新一段的草稿一上屏就把前一段的草稿顶掉，
     * 前面处理得慢时屏幕上的字不涨反缩，等准确版追上来才“突然出一大段”（用户 12-22 真机；模拟器日语时间线原文 10 秒不动）。
     * 读写都在 [specLock] 里。
     */
    private class PendingTail(val who: Side, val from: Lang, val source: String, val translation: String, val paras: List<Para> = emptyList(),
        /** 回头切的段：没裁过的草稿原文、切口左边单独认出来的字（见 [DraftRules.keepSaid]）；不是就都是空 */
        val whole: String = source, val said: String = "",
        /** 定稿原文按这份草稿的小半句切开，开头没变的沿用草稿译文（[LiveDraft.finish]，D-001D 跳动修法二） */
        val finish: ((String) -> List<Pair<String, String?>>)? = null)

    /** 切出去的这段草稿记成什么样；[said] 不空时裁到切口 */
    private fun pend(d: Draft, src: String, said: String): PendingTail = synchronized(d) {
        val fin: (String) -> List<Pair<String, String?>> = { t -> synchronized(d) { d.live.finish(t, withTail = true) } }
        val all = d.live.paras(src)
        val tr = d.live.translation().first
        if (said.isBlank()) return@synchronized PendingTail(d.who, d.live.from, src, tr, all, finish = fin)
        val full = all.ifEmpty { listOf(Para(src, tr)) }
        val kept = DraftRules.keepSaid(full, said)
        if (kept == full) return@synchronized PendingTail(d.who, d.live.from, src, tr, all, finish = fin)
        PendingTail(d.who, d.live.from, kept.fold("") { a, p -> SpeechHold.join(a, p.source, d.live.from) },
            kept.fold("") { a, p -> TurnWindow.joinTranslation(a, p.translation, d.live.to) }, kept, src, said, fin)
    }

    /** 前面还在等准确版的几段草稿的小段，接上 [cur]（正在说的这段的小段） */
    private fun pendingParas(epoch: Int, who: Side, from: Lang, cur: List<Para>, after: Int = -1): List<Para> =
        pendingTails.tailMap(after, false).headMap(maxOf(epoch, after + 1)).values.filter { it.who == who && it.from == from }
            .flatMap { it.paras.ifEmpty { listOf(Para(it.source, it.translation)) } } + cur
    private val pendingTails = java.util.TreeMap<Int, PendingTail>()
    /** 准确版已经出到第几段（编号）：这之前的草稿归正式流程收，不再重排 */
    private var settledUpTo = -1

    /**
     * 灰字气泡原地转成正式气泡时（一轮话的第一段）：哪个气泡、里面已经是到第几段为止的草稿。后面几段的草稿接在它尾巴上时不能再带这几段，
     * 不然同一段话在正文和尾巴里各出一遍，准确版出来又缩回去（D-007D，模拟器中文时间线 9.2～10.4 秒）。读写都在 [specLock] 里。
     */
    private var carried: Pair<Long, Int>? = null
    private fun carriedUpTo(id: Long): Int = carried?.takeIf { it.first == id }?.second ?: -1

    /** 灰字转正的那段，切出去以后草稿译文又多翻了一截：直接长在它自己的正文里（只涨不缩） */
    private fun growCarried(epoch: Int) = synchronized(specLock) {
        val (id, upTo) = carried?.takeIf { it.second == epoch } ?: return@synchronized
        updateMessage(id) { m ->
            if (!m.draft || m.status != MsgStatus.TRANSLATING) return@updateMessage m
            val (_, t) = pendingPrefix(upTo + 1, m.side, m.fromLang)
            if (t.length < m.translation.length) m
            else m.copy(translation = t, faint = 0, paras = pendingParas(upTo + 1, m.side, m.fromLang, emptyList()).takeIf { it.size > 1 }.orEmpty())
        }
    }

    /** 第 [epoch] 段之前、同一个人说的、还在等准确版的草稿，按先后接起来：（原文，译文）。要在 [specLock] 里调 */
    private fun pendingPrefix(epoch: Int, who: Side, from: Lang, after: Int = -1): Pair<String, String> {
        var src = ""
        var out = ""
        for (t in pendingTails.tailMap(after, false).headMap(maxOf(epoch, after + 1)).values) {
            if (t.who != who || t.from != from) continue
            src = SpeechHold.join(src, t.source, from)
            out = TurnWindow.joinTranslation(out, t.translation, langOf(other(who)))
        }
        return src to out
    }

    /**
     * 这些编号的草稿不用等了（准确版出来了，或者那段话太短被丢掉、收音停了）：销掉，并把屏幕上还挂着的草稿重排一遍——
     * 只留还在等的那几段和正在说的这段。
     */
    private fun settlePending(upTo: Int? = null, only: Int? = null) = synchronized(specLock) {
        if (upTo != null) {
            // 没带编号排进来的段（手动结束的整段录音等）编号是 Int.MAX_VALUE：按“到目前为止切出去的都算数”记，不能把 MAX 记下来——
            // 记了以后 settledUpTo 再也回不来，之后所有草稿都被当成“已经有准确版收了”，收音停下时留在屏幕上没人清
            // （PushToTalkDeviceTest.b3 偶发“还留着没换掉的草稿”，D-022L 查到）
            val u = minOf(upTo, draftEpoch.get() - 1)
            pendingTails.headMap(u, true).clear()
            settledUpTo = maxOf(settledUpTo, u)
        }
        if (only != null) pendingTails.remove(only)
        val d = draft
        _state.update { st ->
            if (st.messages.none { (it.tailSource.isNotEmpty() || it.tailTranslation.isNotEmpty()) && it.tailEpoch > settledUpTo }) st
            else st.copy(messages = st.messages.map { m ->
                if ((m.tailSource.isEmpty() && m.tailTranslation.isEmpty()) || m.tailEpoch <= settledUpTo) return@map m
                val (ps, pt) = pendingPrefix(m.tailEpoch, m.side, m.fromLang, carriedUpTo(m.id))
                val own = pendingTails[m.tailEpoch]?.takeIf { it.who == m.side && it.from == m.fromLang }
                val curS = if (d != null && d.epoch == m.tailEpoch) draftSource(d) else own?.source.orEmpty()
                val curT = if (d != null && d.epoch == m.tailEpoch) synchronized(d) { d.live.translation().first } else own?.translation.orEmpty()
                val curP = if (d != null && d.epoch == m.tailEpoch) synchronized(d) { d.live.paras(curS) }
                    else own?.let { o -> o.paras.ifEmpty { listOf(Para(o.source, o.translation)) } }.orEmpty()
                val src = SpeechHold.join(ps, curS, m.fromLang)
                val out = TurnWindow.joinTranslation(pt, curT, m.toLang)
                if (src.isBlank() && out.isBlank()) m.dropTail()
                else m.copy(tailSource = src, tailTranslation = out, faint = minOf(m.faint, out.length),
                    tailParas = pendingParas(m.tailEpoch, m.side, m.fromLang, curP, carriedUpTo(m.id)))
            })
        }
    }

    /** 每段话的草稿做了几次、开口后多久第一次上屏（“显示每句耗时”里写出来，真机上一眼看出边说边出有没有起作用） */
    /**
     * [t0] 这段录音的起点（被 12 秒必切等切开时是切点）；[speechT0] 这次连着说话开口的时刻（onSpeechStart）。
     * 草稿首次上屏两种口径都记：firstMs 从 t0 算，firstFromSpeechMs 从开口算（4e3b1e7 分析：必切后 firstMs 看起来变慢，其实是起点变了）
     */
    private class DraftStat(val t0: Long, val speechT0: Long = 0L) {
        @Volatile var tries = 0; @Volatile var firstMs = -1L; @Volatile var mtFirstMs = -1L; @Volatile var firstFromSpeechMs = -1L
        /** 这段的草稿最近一拍实际用的识别模型 */
        @Volatile var model: String? = null
    }
    /** 最近一次“开始有人说”的时刻（毫秒，nanoTime 口径），草稿计时用 */
    @Volatile private var speechStartMs = 0L

    private fun diagDraftSkip(why: String) =
        runCatching { com.offlinetranslator.app.diag.DiagJournal.record("draft_skip", mapOf("why" to why, "epoch" to draftEpoch.get())) }
    private val draftStats = java.util.concurrent.ConcurrentHashMap<Int, DraftStat>()
    /** 每个气泡（一轮话）里各段的耗时，按气泡编号记（只在开着“显示每句耗时”时记） */
    private val turnLog = java.util.concurrent.ConcurrentHashMap<Long, MutableList<String>>()

    private fun draftNote(epoch: Int): String? {
        val st = draftStats.remove(epoch) ?: return null
        draftStats.keys.removeAll { it < epoch - 8 }
        return if (st.firstMs >= 0) tr("边说边出 %d 次，开口后 %.1fs 出字").format(st.tries, st.firstMs / 1000.0)
        else tr("边说边出没出字（试了 %d 次）").format(st.tries)
    }

    private fun draftAlive(epoch: Int, halt: Int) = DraftRules.alive(epoch, draftEpoch.get(), halt, draftHalt.get())

    private suspend fun runDraft(side: Side?, samples: FloatArray, epoch: Int, halt: Int) {
        val tD = System.nanoTime()
        var fresh = 0
        val (lang, raw) = if (side != null) langOf(side).let { it to recognizer.recognizeDraft(it, samples, { n -> fresh = n }) { draftAlive(epoch, halt) } }
        else if (telling) recognizer.recognizeDraftEither(settings.myLang, settings.partnerLang, samples, autoHint(), { n -> fresh = n }) { draftAlive(epoch, halt) } ?: return
        else if (settings.qualityTier == QualityTier.HIGH) return   // 自动判断语种要用正式模型，高质量档太慢，不出草稿
        else recognizer.recognizeAuto(settings.myLang, settings.partnerLang, samples, autoHint(), draft = true)
        capture?.draftHeard(!SpeechRecognizer.isUnclear(raw))
        // 同一时间只做一拍草稿，这时读到的就是这一拍用的模型（自动判断语种走正式识别那条路）
        draftStats[epoch]?.model = if (side != null || telling) recognizer.lastDraftModel else recognizer.lastModel
        // 发热方案 A（D-009S）：吵时英语草稿只有 Nano 核过的那截拿去翻，小模型补的尾巴只显示（按了哪边说话时才有；两边自动判断时照旧整段翻）
        val settled = if (side != null) recognizer.draftVerified else null
        if (holdDraft(lang, raw) || SpeechRecognizer.isUnclear(raw) || !draftAlive(epoch, halt)) return
        val who = side ?: if (lang == settings.myLang) Side.ME else Side.PARTNER
        val from = langOf(who)
        val to = langOf(other(who))
        if (from != lang) return
        val d = draft?.takeIf { it.epoch == epoch && it.who == who && it.live.from == from && it.live.to == to }
            ?: Draft(epoch, who, LiveDraft(from, to, eager = true, steady = !settings.showDraftGray,
                align = com.offlinetranslator.app.mt.OfflineTranslator.ALIGN && !settings.intimateMode &&
                    "${from.code}-${to.code}" in com.offlinetranslator.app.mt.OfflineTranslator.ALIGN_DIRECTIONS)).also { draft = it }
        // 只有小模型能翻的方向才出译文草稿（老挝语等只出原文）：慢模型翻草稿会占着翻译器、拖慢准确版
        val dir = "${from.code}-${to.code}"
        val quick = if (settings.intimateMode) dir in ModelCatalog.VNX_ADULT_DIRECTIONS
        else dir in ModelCatalog.VNX_DIRECTIONS || dir in ModelCatalog.VNX_DRAFT_DIRECTIONS
        synchronized(d) {
            val shownRaw = names.apply(raw, from)
            val todo = d.live.feed(shownRaw, settled?.let { names.apply(it, from) } ?: shownRaw, fresh)
            if (quick) {
                d.fixedTodo.addAll(todo.fixed)
                if (todo.tail.isNotEmpty()) d.tailTodo = todo.tail
                if (todo.aligned.isNotEmpty()) d.alignTodo = todo.aligned
            }
        }
        if (draftSource(d).isBlank()) return
        showDraft(d, side, halt)
        diagDraft("asr", epoch, samples.size, d, tD)
        // 译文另起一路翻（RW14）：识别这一路不等翻译——以前翻译在等准确版用完翻译器时，原文也跟着十几秒不动
        if (quick && d.translating.compareAndSet(false, true)) {
            scope.launch(Dispatchers.Default) {
                try {
                    translateDraft(d, side, halt)
                } catch (e: Throwable) {
                    rethrowIfStopped(e)
                } finally {
                    d.translating.set(false)
                }
            }
        }
    }

    /** 把这份草稿等着翻的小半句按顺序翻完，再翻最新的尾巴；翻的时候又来了新的就接着翻 */
    private suspend fun translateDraft(d: Draft, side: Side?, halt: Int) {
        val from = d.live.from
        val to = d.live.to
        // 这段话已经切出去、但准确版还在排队（[pendingTails] 里还挂着它）时，草稿译文接着翻、接着显示：
        // 以前一切出去就不翻了，准确版落后十几秒时这段的译文就空着十几秒（D-022L 时间线：中文说话译文最长 12 秒不动）
        fun waiting() = d.epoch < draftEpoch.get() && synchronized(specLock) { pendingTails.containsKey(d.epoch) }
        // 翻完一截：还在说就上屏；已经切出去、在等准确版就把挂着的草稿按新译文重排；都不是返回 false（不用再翻）
        fun shown(): Boolean {
            if (draftAlive(d.epoch, halt)) { showDraft(d, side, halt); return true }
            val still = synchronized(specLock) {
                val p = pendingTails[d.epoch] ?: return@synchronized false
                pendingTails[d.epoch] = pend(d, p.whole, p.said)
                true
            }
            if (still) { growCarried(d.epoch); settlePending() }
            return still
        }
        while (draftAlive(d.epoch, halt) || waiting()) {
            val aligned = synchronized(d) { d.alignTodo.also { d.alignTodo = null } }
            if (aligned != null) {
                // I2（D-038L）：两次一致的全部原文交给小模型，接着已上屏的草稿译文，只定原文撑得住的那截
                val tA = System.nanoTime()
                val prefix = synchronized(d) { d.live.alignedSoFar() }
                val more = withMtOrAsGuest {
                    val before = AdultContext.snapshot()
                    try { offline.translateAligned(aligned, from, to, prefix) } finally { AdultContext.restore(before) }
                }
                synchronized(d) {
                    if (more == null) {
                        // 翻不了（成人语境、专名要占位符等）：这段改回按小半句翻，下一拍识别起按老办法交
                        d.live.dropAlign()
                        diagDraftSkip("align_off")
                    } else d.live.putAligned(more)
                }
                diagDraft("mt", d.epoch, aligned.length, d, tA)
                if (!shown()) return
                continue
            }
            val fixed = synchronized(d) { d.fixedTodo.removeFirstOrNull() }
            val tail = if (fixed != null) null else synchronized(d) { d.tailTodo.also { d.tailTodo = null } }
            val text = fixed ?: tail ?: return
            val tD = System.nanoTime()
            // I1（12-27）：接着已上屏的草稿译文续翻，已上屏的不再因为单独翻小半句而前后不接
            val follow = synchronized(d) { d.live.follow() }?.let { (s, t) -> com.offlinetranslator.app.mt.VnxContext(s, t) }
            val t = AdultContext.document { translateDetachedInDocument(text, from, to, emptyList(), false, { }, fast = true, rough = true, follow = follow) }
            synchronized(d) {
                if (fixed != null) d.live.putFixed(fixed, t)
                // 尾巴翻完时已经有新说完的小半句在等：这份尾巴过时了，不显示
                else if (t.isNotBlank() && d.fixedTodo.isEmpty()) d.live.putTail(t, text)
            }
            diagDraft("mt", d.epoch, text.length, d, tD)
            if (!shown()) return   // 切出去后：把挂着的草稿按新的译文重排一遍
        }
    }


    /**
     * 草稿上屏：接在这一轮话的气泡后面——同一方上一句还压着（会并进去），或者上一段正在处理、它要并进的那个气泡；
     * 都没有（这一轮的第一段）就用灰字气泡。
     */
    /**
     * 草稿显示的原文：最近一次识别的全文，说到哪显示到哪（RW14：等两次识别一致才显示会落后两三秒）。
     * 泰语、老挝语不分词、每次识别前面也会大改（近一半被回头改），仍只显示两次一致的部分。
     */
    private fun draftSource(d: Draft): String =
        // 不显示淡色字时（R72，默认）原文也只出两次识别一致的部分，出来了基本不再改
        if (!settings.showDraftLiveSource || d.live.from == Lang.TH || d.live.from == Lang.LO) d.live.source else d.live.latest.ifBlank { d.live.source }

    private fun showDraft(d: Draft, side: Side?, halt: Int) {
        val (text, faint) = synchronized(d) { d.live.translation() }
        synchronized(specLock) {
            if (!draftAlive(d.epoch, halt)) return
            draftStats[d.epoch]?.let {
                val now = System.nanoTime() / 1_000_000
                if (it.firstMs < 0) { it.firstMs = now - it.t0; DraftRules.firstFromSpeech(now, it.t0, it.speechT0)?.let { v -> it.firstFromSpeechMs = v } }
                if (it.mtFirstMs < 0 && text.isNotBlank()) it.mtFirstMs = now - it.t0
            }
            val msgs = _state.value.messages
            fun fits(id: Long) = msgs.any { it.id == id && it.side == d.who && it.fromLang == d.live.from }
            val host = if (preview != null) null else {
                val held = synchronized(holdLock) { hold?.takeIf { it.side == d.who && it.from == d.live.from }?.msgId }
                held ?: processingId?.let { pid -> msgs.firstOrNull { it.id == pid } }
                    ?.let { DraftRules.hostOf(it.id, it.attachedTo, it.status == MsgStatus.RECOGNIZING) }?.takeIf { fits(it) }
            }
            // 前面已经切出去、还在等准确版的几段：它们的草稿接在前面一起显示，屏幕上的字只涨不缩
            val after = host?.let { carriedUpTo(it) } ?: -1
            val (waitS, waitT) = pendingPrefix(d.epoch, d.who, d.live.from, after)
            val ownS = draftSource(d)
            val shownS = SpeechHold.join(waitS, ownS, d.live.from)
            val shownT = TurnWindow.joinTranslation(waitT, text, d.live.to)
            val shownP = pendingParas(d.epoch, d.who, d.live.from, synchronized(d) { d.live.paras(ownS) }, after)
            if (host != null) {
                _state.update { st ->
                    st.copy(messages = st.messages.map {
                        if (it.id == host) it.copy(tailSource = shownS, tailTranslation = shownT, faint = faint, tailEpoch = d.epoch, tailParas = shownP)
                        else if (it.tailEpoch == d.epoch) it.dropTail()
                        // 别的气泡上挂着的、已经接进上面这一截的旧草稿：收掉，免得同一段话出现两处
                        else if (it.tailEpoch < d.epoch && it.side == d.who && it.fromLang == d.live.from &&
                            pendingTails.containsKey(it.tailEpoch)) it.dropTail()
                        else it
                    })
                }
                return
            }
            val p = preview?.takeIf { it.side == side && it.who == d.who } ?: Preview(ids.getAndIncrement(), side, d.who)
            p.early = null   // 停顿时的提前翻译已经过时（用户接着说了），不让它再改这个气泡
            p.stale = true
            preview = p
            _state.update { st ->
                val m = st.preview?.takeIf { it.id == p.id }
                    ?: Message(p.id, d.who, d.live.from, d.live.to, status = MsgStatus.TRANSLATING, draft = true)
                st.copy(preview = m.copy(source = shownS, translation = shownT.ifEmpty { m.translation }, paras = shownP.takeIf { it.size > 1 }.orEmpty(),
                    faint = if (text.isEmpty()) m.faint else faint))
            }
        }
    }

    /** 收掉接在正文后面的草稿；[which]：只收编号符合的（默认全收），后面正在说的那段的草稿留着 */
    private fun clearDraftTails(which: (Int) -> Boolean = { true }) =
        _state.update { s ->
            if (s.messages.none { (it.tailSource.isNotEmpty() || it.tailTranslation.isNotEmpty()) && which(it.tailEpoch) }) s
            else s.copy(messages = s.messages.map { if (which(it.tailEpoch)) it.dropTail() else it })
        }

    /** 灰字作废（这段太短被丢掉、收音结束没有正式的句子、开始朗读等）：淡出 */
    private fun clearPreview() {
        // 正文后面的草稿也收起；已经切出来、正等着并进去的那段不动（它处理时自己换成准确版）
        if (queued.get() == 0 && processingId == null) clearDraftTails()
        synchronized(specLock) {
            if (preview == null) return
            preview = null
        }
        _state.update { if (it.preview == null) it else it.copy(preview = null) }
    }

    /** 正式那段切出来了：同一方有灰字就交出来，正式气泡沿用它的 id 和内容（之后识别、翻译跟上再原地变正式） */
    private fun takePreview(side: Side?): Long? {
        val p = synchronized(specLock) { preview.also { preview = null } } ?: return null
        if (p.side != side) {
            _state.update { if (it.preview == null) it else it.copy(preview = null) }
            return null
        }
        return p.id
    }

    /** 清掉亲密语境；正在跑的提前翻译一并作废（等它停下再清一次，免得它在清完之后又记进一句） */
    fun resetAdultContext() {
        clearPreview()
        specMt?.let { specMt = null; it.job.cancel() }
        AdultContext.reset()
        scope.launch(start = CoroutineStart.UNDISPATCHED) { mtLock.withLock { AdultContext.reset() } }
    }

    /** 整句译文按边译边读的切法，第一段念什么（和正式翻译完时 chunker.push + flush 的结果一样） */
    private fun firstSpokenChunk(translation: String, to: Lang): String? {
        if (translation.isBlank()) return null
        val c = SentenceChunker(to)
        return (c.push(translation) + c.flush(translation)).firstOrNull { it.isNotBlank() }
    }

    /** 作废一份提前翻译：停掉它，并把亲密语境退回它开始之前（在 [mtLock] 里排队做，排在之后的翻译前面） */
    private fun dropEarlyMt(m: EarlyMt) {
        speaker.cancelPrefetch()
        m.job.cancel()
        // UNDISPATCHED：当场排进 mtLock 的队，保证排在之后开始的翻译前面（Mutex 先来先得）
        scope.launch(start = CoroutineStart.UNDISPATCHED) { mtLock.withLock { m.rollback() } }
    }

    /** 同上，但等它真的停下、退回完了再返回（正式翻译之前用） */
    private suspend fun dropEarlyMtNow(m: EarlyMt) {
        speaker.cancelPrefetch()
        m.job.cancel()
        runCatching { m.job.join() }
        mtLock.withLock { m.rollback() }
    }

    /** 取走和这一段音频完全一样的提前识别结果；对不上的作废 */
    private fun takeEarly(seg: Segment, hint: Lang?): EarlyAsr? {
        val e = early ?: return null
        early = null
        val same = seg.more.isEmpty() && e.side == seg.side && e.hint == hint &&
            e.audio.size == seg.samples.size && e.audio.contentEquals(seg.samples)
        if (!same) {
            e.result.cancel()
            e.window?.cancel()
        }
        return e.takeIf { same }
    }

    /** 等提前识别的结果；它出错或被取消就返回 null，照原来的方式再识别一次 */
    private suspend fun EarlyAsr.awaitOrNull(): Pair<Lang, String>? =
        try { result.await() } catch (e: Throwable) { rethrowIfStopped(e); null }

    /** 收音线程回调：一句话说完 */
    private fun onSegment(asked: Side?, samples: FloatArray, stopTailMs: Long = 0L, gen: Int = langGen) {
        // 连续对话按意思切的段，收音时已经认出是哪种语言说的
        val side = asked ?: capture?.smartPiece?.takeIf { it.samples === samples }?.lang?.let { if (it == settings.myLang.code) Side.ME else Side.PARTNER }
        // “有人在说”的状态不在这里清，由收音随后回调的 onSpeechEnd 清：这样是先排队、后清状态，
        // 中间没有“既没人说也没排队”的空档（压着的朗读靠这两个状态决定何时放行）；
        // 一口气说太长被硬切成两段时用户其实还在说，状态也保持不变。
        // 太短的多半是咳嗽、碰撞声，直接丢弃
        val epoch = endDraft(capture?.smartPiece?.takeIf { it.samples === samples }?.said.orEmpty())   // 这段话的草稿到此为止
        if (samples.size < AudioCapture.SAMPLE_RATE * MIN_SEGMENT_SECONDS) {
            // 太短丢掉的段也记一行（诊断时能看出哪些声音被当成咳嗽、碰撞声扔了）
            runCatching { com.offlinetranslator.app.diag.DiagJournal.record("drop", mapOf("why" to "short", "sec" to samples.size / 16000.0) + (capture?.diag?.takeSeg() ?: emptyMap())) }
            settlePending(only = epoch); clearPreview(); return
        }
        // D-002H：停止收音（按住说话松手、点一下结束）交出的最后半句 = 提前那段 + 一截安静时，截到提前那段一样长，
        // 提前识别/翻译的结果就能直接用（省一次识别，而且和停顿满了正式切句的结果一致）
        val e = early
        val c = capture
        val cut = c?.diag?.takeSeg()
        val trimmed = if (e != null && c != null && e.side == side) {
            SpeechHold.trimToEarly(samples, e.audio, c.speechSinceEarly, (AudioCapture.SAMPLE_RATE * MAX_RELEASE_EXTRA_SECONDS).toInt())
        } else null
        enqueue(side, trimmed ?: samples, carry = takePreview(asked), byStop = c?.flushing == true, stopTailMs = stopTailMs,
            pause = c?.segmentPause ?: 0f, epoch = epoch, cuts = listOfNotNull(cut),
            overlap = if (trimmed == null) c?.segmentOverlap ?: 0 else minOf(c?.segmentOverlap ?: 0, trimmed.size), gen = gen,
            smart = c?.smartPiece?.takeIf { it.samples === samples && trimmed == null })
    }

    private fun enqueue(side: Side?, samples: FloatArray, more: List<FloatArray> = emptyList(), carry: Long? = null, byStop: Boolean = false, stopTailMs: Long = 0L,
                        pause: Float = 0f, epoch: Int = Int.MAX_VALUE, cuts: List<Map<String, Any?>> = emptyList(), overlap: Int = 0, gen: Int = langGen,
                        smart: com.offlinetranslator.app.audio.SmartPiece? = null) {
        val id = carry ?: ids.getAndIncrement()
        val s = side ?: Side.ME  // 自动模式先占位，识别后改成真正说话的一方
        // 同一方上一句还压着：多半会并进去，先不单独画一个气泡（识别完不并时再画出来，见 process）
        val host = if (carry == null && side != null) synchronized(holdLock) { hold?.takeIf { it.side == side }?.msgId } else null
        val placeholder = Message(id, s, langOf(s), langOf(other(s)), attachedTo = host)
        if (carry != null) {
            synchronized(specLock) { carried = id to minOf(epoch, draftEpoch.get() - 1) }
            // 灰字气泡原地进对话（同一 id、同一次界面更新，列表里不会先消失再出现；内容先留着，仍是灰字）
            _state.update { st ->
                val m = st.preview?.takeIf { it.id == id } ?: placeholder
                st.copy(preview = null, messages = (st.messages + m).takeLast(200))
            }
        } else {
            addMessage(placeholder)
        }
        queued.incrementAndGet()
        val tts = capture?.cancelEcho == true && speaker.echo.active()
        // 旁听区分说话人：声纹排队时就开始算（CAM++ 每句约 30 ms），处理到这句时多半已经好了，不拖慢出字
        val voice = if (diarizing(side) && more.isEmpty()) scope.async(Dispatchers.Default) { tagger.embed(samples) } else null
        if (segments.trySend(Segment(id, side, samples, more, duringTts = tts, byStop = byStop, stopTailMs = stopTailMs, pause = pause, epoch = epoch, cuts = cuts, overlap = overlap, langGen = gen, voice = voice, smart = smart, held = pushToTalk)).isFailure) queued.decrementAndGet()
    }

    /**
     * 排着队的下一段 [b] 能并进 [a] 一起处理时返回并好的一段（D-018L），不能并返回 null。
     * 只并同一方（按钮/轮流模式知道是谁说的）、都不是手动结束的多块录音、[a] 不是松手交出的最后半句（之后是新的一轮）；
     * 并起来不超过这种语言的整轮窗口（TurnWindow.openSecondsFor），免得一段太长、首字变慢。
     * 两段中间垫一小段安静（和整轮重识别拼段一样），被并掉的那段的“识别中”气泡去掉。
     */
    private fun coalesce(a: Segment, b: Segment): Segment? {
        val side = a.side ?: return null
        if (b.side != side || a.more.isNotEmpty() || b.more.isNotEmpty() || a.byStop || a.langGen != b.langGen) return null
        // 旁听区分说话人时不并：排着队的两段可能是两个人说的，并了就分不开
        if (a.voice != null || b.voice != null) return null
        // 后一段开头带着切口重叠（D-033L）时两段本来就紧挨着：去掉重叠那截直接接上，不垫静音
        val near = b.smart != null && b.smart.near   // 按意思切的、紧挨着的两段：直接接上
        val out = (if (b.overlap > 0 || near) {
            val n = a.samples.size + b.samples.size - b.overlap
            if (n > TurnWindow.openSecondsFor(langOf(side)) * TurnWindow.SAMPLE_RATE) null
            else a.samples + b.samples.copyOfRange(b.overlap.coerceAtMost(b.samples.size), b.samples.size)
        } else TurnWindow.joinQueued(a.samples, b.samples, langOf(side))) ?: return null
        removeMessage(b.id)
        return Segment(a.id, side, out, duringTts = a.duringTts || b.duringTts, byStop = b.byStop, stopTailMs = b.stopTailMs,
            queuedAt = a.queuedAt, parts = a.parts + b.parts, pause = b.pause, epoch = b.epoch, cuts = a.cuts + b.cuts, overlap = a.overlap, langGen = a.langGen,
            held = a.held || b.held, startMs = a.startMs, endMs = b.endMs,
            smart = if (a.smart != null && b.smart != null) com.offlinetranslator.app.audio.SmartPiece(out, a.smart.before, b.smart.after, b.smart.keepOpen,
                b.smart.waited, b.smart.why, a.smart.startMs, b.smart.endMs, b.smart.behind, near = a.smart.near) else null)
    }

    /** 手动结束方式的收音回调：先攒着；录得太久就自动结束，免得占满内存 */
    private fun onManualSegment(take: ManualTake, samples: FloatArray) {
        val total = take.add(samples)
        if (total > AudioCapture.SAMPLE_RATE.toLong() * SpeechHold.MANUAL_MAX_SECONDS && take.session == listenSession) {
            notice(tr("已经录了 {0} 分钟，先翻译这一段", SpeechHold.MANUAL_MAX_SECONDS / 60))
            stopListening()
        }
    }

    /**
     * 手动结束方式：这一轮收音彻底结束（用户再点了一下，或切到另一方、出错）。
     * 把攒下的各段拼成几块（每块不超过 [SpeechHold.MANUAL_CHUNK_SECONDS] 秒，识别模型一次听太长会变差），作为一句话排队处理。
     */
    private fun finishManual(take: ManualTake) {
        val (all, pauses) = take.drain()
        val total = all.sumOf { it.size }
        if (total < AudioCapture.SAMPLE_RATE * MIN_SEGMENT_SECONDS) {
            if (!take.failed) notice(tr("没有录到说话声，请再点一下重新说"))
            return
        }
        // 中间停得久（多半是换人说了，或者另起一个话题）就拆成几句，各自一个气泡、各自判断是谁在说
        val turns = SpeechHold.splitTurns(pauses, (settings.silenceCustom ?: SpeechHold.SPEAK_QUIET_SECONDS) + TURN_PAUSE_EXTRA_SECONDS)
        for (t in turns) {
            val parts = t.map { all[it] }
            if (parts.sumOf { it.size } < AudioCapture.SAMPLE_RATE * MIN_SEGMENT_SECONDS) continue
            enqueueManualTurn(take.side, parts)
        }
    }

    /** 手动结束方式下的一句（一段连续说的话）：拼成不超过 20 秒的几块，排队处理 */
    private fun enqueueManualTurn(side: Side?, parts: List<FloatArray>) {
        val gap = AudioCapture.SAMPLE_RATE * 3 / 10
        val groups = SpeechHold.packSegments(parts.map { it.size }, AudioCapture.SAMPLE_RATE * SpeechHold.MANUAL_CHUNK_SECONDS, gap)
        val chunks = groups.map { g ->
            if (g.size == 1) {
                parts[g[0]]
            } else {
                val out = FloatArray(g.sumOf { parts[it].size } + gap * (g.size - 1))
                var pos = 0
                g.forEachIndexed { k, i ->
                    if (k > 0) pos += gap
                    parts[i].copyInto(out, pos)
                    pos += parts[i].size
                }
                out
            }
        }
        enqueue(side, chunks.first(), chunks.drop(1))
    }

    /**
     * 不阻塞：收音在后台收尾（最后半句仍会交给识别）。
     * 压着没念的译文不在这里处理：最后半句来了会合并，没有就由看门狗稍后放行。
     */
    fun stopListening() {
        synchronized(listenLock) {
            listenSession++
            draftsOpen = false
            pushToTalk = false
            capture?.stop()
        }
        earRoute.stopHeadsetMic()
        // 耳机同传点结束：马上停声、清掉排队的，最后半句处理完也不再念（用户 12-24“点击结束还在继续念”）；字幕照常出完
        if (earOn) synchronized(earLock) {
            earMuted = true
            speaker.stopNow()
            earClock.reset()
        }
        _state.update { it.copy(activeSide = null, autoListening = false, manualRecording = false, holding = false, hearingSpeech = false,
            micInterrupted = false) }
        _level.value = 0f
    }

    /** M8：上次听到有人说话（或刚开始听、刚念完、麦克风刚恢复）的时刻 */
    @Volatile private var lastHeardMs = 0L

    /**
     * M8（排查清单第十节，用户 12-27 同意）：连续对话 [IDLE_PAUSE_MS] 没人说话就暂停收音，对话页提示“点一下继续”。
     * 正在念、还有句子在处理、麦克风被占用时不算闲着。设置里“很久没人说话自动暂停”可关（[Settings.idlePause]）。
     */
    private fun watchIdle(session: Long) {
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(idleCheckMs)
                if (session != listenSession || !settings.idlePause) return@launch
                val st = _state.value
                if (!st.autoListening) return@launch
                if (st.speaking || st.busy || st.hearingSpeech || st.micInterrupted) { lastHeardMs = System.currentTimeMillis(); continue }
                if (System.currentTimeMillis() - lastHeardMs >= idlePauseMs) {
                    stopListening()
                    _state.update { it.copy(idlePaused = true) }
                    runCatching { com.offlinetranslator.app.diag.DiagJournal.record("event", mapOf("what" to "idle_pause", "sec" to idlePauseMs / 1000)) }
                    return@launch
                }
            }
        }
    }

    /** M8：对话页“点一下继续”：接着连续对话 */
    fun resumeAfterIdle() {
        _state.update { it.copy(idlePaused = false) }
        startListening(null)
    }

    /** M8：用户手动关掉暂停提示（不继续） */
    fun dismissIdlePause() = _state.update { it.copy(idlePaused = false) }

    /** 打断正在进行和排队中的朗读 */
    fun interruptSpeaking() {
        speakGeneration++
        // 压着没念的也一并作废（译文已经显示在屏幕上，对话记录照常保存）
        synchronized(holdLock) {
            hold?.let { savePending(it) }
            hold = null
        }
        speaker.stopNow()
        capture?.paused = false
        _state.update { it.copy(speaking = false) }
    }

    /** 只停掉朗读（朗读提示条上的“停止”），收音状态不变 */
    fun stopSpeaking() {
        lastSpokenSide = null
        interruptSpeaking()
    }

    fun replay(msg: Message) {
        interruptSpeaking()
        speak(msg.translation, msg.toLang, msg.side, force = true)
    }

    /** 重播对话记录里的一句 */
    fun replayText(text: String, lang: Lang, side: Side) {
        interruptSpeaking()
        speak(text, lang, side, force = true)
    }

    fun clear() {
        // 正在处理和排着队的话作废：屏幕都清空了，不再念出一句看不到的话、也不存进新的一段记录（审查 A9）
        voidQueued()
        endDraft()
        synchronized(specLock) { pendingTails.clear() }
        interruptSpeaking()
        names.clear()
        speakers.reset()
        synchronized(holdLock) { turns.clear() }
        // 清空对话就是另起话题：不把前面的亲密语境带过来
        resetAdultContext()
        _state.update { it.copy(messages = emptyList()) }
        settings.convClearedAt = System.currentTimeMillis()
        // 清空屏幕后另起一段对话记录
        saveHistory { historyStore.startSession(settings.myLang, settings.partnerLang) }
    }

    /**
     * 排查清单第十节 M3（用户 12-27 同意）：App 在后台被系统回收（内存紧张）后再打开，对话页原来是空的、上文也没了。
     * 启动时看最近一段对话：还算同一段（30 分钟内）、语言对没变、之后没清空过，就把最近 [SessionRules.RESTORE_MAX] 句放回对话页，
     * 翻译照常拿它们当上文，之后的句子也续写在同一段记录里。用户已经开始说话（对话页不空）就不动。
     */
    internal fun restoreRecent() {
        saveHistory {
            val last = historyStore.listSessions().firstOrNull()
            val now = System.currentTimeMillis()
            if (!com.offlinetranslator.app.history.SessionRules.shouldRestore(last, now, settings.myLang, settings.partnerLang, settings.convClearedAt)) return@saveHistory
            if (_state.value.messages.isNotEmpty()) return@saveHistory
            val s = historyStore.getSession(last!!.id) ?: return@saveHistory
            val msgs = s.utterances.takeLast(com.offlinetranslator.app.history.SessionRules.RESTORE_MAX).map { u ->
                Message(ids.getAndIncrement(), u.side, u.srcLang, u.dstLang, u.srcText, u.dstText, MsgStatus.DONE, at = u.timestamp)
            }
            if (msgs.isEmpty()) return@saveHistory
            var put = false
            _state.update { if (it.messages.isEmpty()) { put = true; it.copy(messages = msgs) } else it }
            if (put) {
                historyStore.resume(s.id)
                runCatching { com.offlinetranslator.app.diag.DiagJournal.record("event", mapOf("what" to "restore", "n" to msgs.size, "agoSec" to (now - last.lastActiveAt) / 1000)) }
            }
        }
    }

    /**
     * “清除历史和诊断数据”（R92）：停下收音和朗读，作废手上和排队的话，等正在算的那句真的停下，再清空屏幕和全部对话记录。
     * 等它停下是为了不让旧内容在清完之后又写回诊断记录；最多等 [WIPE_WAIT_MS]，真等不到也不会写进对话记录（[HistoryStore.epoch]）。
     */
    suspend fun wipe() {
        withContext(Dispatchers.Main) { stopListening() }
        val c = synchronized(listenLock) { capture }
        withTimeoutOrNull(WIPE_WAIT_MS) { c?.awaitStopped() }
        withContext(Dispatchers.Main) { clear() }
        withTimeoutOrNull(WIPE_WAIT_MS) {
            while (queued.get() > 0 || processingId != null || drafting.get() >= 0 || typing.get() > 0) delay(50)
        }
        // 排在前面还没写完的记录先写完再清，清完不会再冒出来
        val wiped = CompletableDeferred<Unit>()
        historyQueue.trySend { runCatching { historyStore.wipe() }.fold({ wiped.complete(Unit) }, { wiped.completeExceptionally(it) }) }
        wiped.await()
        lastSource = null
        draftStats.clear()
        com.offlinetranslator.app.asr.EnGhost.clear()   // I3：最近一次“当没听清”的两边原话也是对话内容
        com.offlinetranslator.app.mt.NewWords.Scene.reset()   // 新词场景判断用的“刚说过的话”也是对话内容
        // 等的时候可能又冒出来的（翻译出错的气泡等）一并收掉
        clearPreview()
        _state.update { it.copy(messages = emptyList(), preview = null, busy = false) }
    }

    /**
     * 改原文（J6）：用户把一句识别错的原文（多半是人名地名）改掉。记进本次对话专名表，马上用改过的原文重新翻译（带同样的上文），
     * 译文原地换掉；这句不再并句（一轮话就此结束）。压着没念的译文作废，改完的译文不自动朗读（点气泡可重播）。
     */
    fun editSource(id: Long, newText: String) {
        val m = _state.value.messages.firstOrNull { it.id == id } ?: return
        val text = newText.trim()
        if (m.status != MsgStatus.DONE || text.isEmpty() || text == m.source.trim()) return
        names.learn(m.source, text, m.fromLang)
        redoTranslation(m, text, another = false)
    }

    /**
     * 换个译法（D-003N）：原文没听错、但译文意思不对或看不懂时，不用快速小模型，换大一号的模型带着前两句重翻。
     * 译文原地换掉，不自动朗读；换了模型译出来还是一样就提示一句。
     */
    /**
     * 第二轮排查 E4：长按译文点“这句译错了”。把原文、译文、方向、档位、当时用的识别和翻译模型记进诊断记录（kind=bad），
     * 上传诊断时一起带回，diag_report.py 单列一节并给出能直接放进回归集的一行。记在诊断记录里，清除诊断数据时一起清掉（D-004G）。
     */
    fun reportBadTranslation(id: Long) {
        val m = _state.value.messages.firstOrNull { it.id == id } ?: return
        if (m.translation.isBlank() && m.source.isBlank()) return
        val since = historyStore.epoch
        val tier = settings.qualityTier.name
        scope.launch(Dispatchers.IO) {
            // 这句处理时记下的那几行（可能并进过几段）：取用的模型、识别原样、录音文件名
            val mine = com.offlinetranslator.app.diag.DiagJournal.snapshot().mapNotNull { line ->
                runCatching { org.json.JSONObject(line) }.getOrNull()?.takeIf { o ->
                    o.optLong("msg", -1L) == id && o.optString("kind") in setOf("turn", "text")
                }
            }
            fun all(key: String) = mine.mapNotNull { o -> o.opt(key)?.toString()?.takeIf { it.isNotBlank() && it != "null" } }.distinct()
            if (since != historyStore.epoch) return@launch   // 点完马上清除过：不写回去
            com.offlinetranslator.app.diag.DiagJournal.record("bad", mapOf(
                "msg" to id, "side" to m.side.name, "from" to m.fromLang.code, "to" to m.toLang.code,
                "src" to m.source, "dst" to m.translation, "online" to m.online, "tier" to tier,
                "heard" to all("heard").joinToString(" / ").ifBlank { null },
                "asrModel" to (all("asrModel").joinToString(" / ").ifBlank { null }
                    ?: com.offlinetranslator.app.diag.LastUsed.get(com.offlinetranslator.app.diag.LastUsed.ASR)?.first),
                "mtModel" to (all("model").joinToString(" / ").ifBlank { null }
                    ?: com.offlinetranslator.app.diag.LastUsed.get(com.offlinetranslator.app.diag.LastUsed.MT)?.first),
                "typed" to mine.any { it.optString("kind") == "text" },
                "audio" to all("audio").joinToString(" ").ifBlank { null },
                "turnT" to mine.firstOrNull()?.optLong("t"),
            ))
            notice(tr("已记下这句，上传诊断数据时会一起带上"))
        }
    }

    fun retranslate(id: Long) {
        val m = _state.value.messages.firstOrNull { it.id == id } ?: return
        if (m.status != MsgStatus.DONE || m.source.isBlank()) return
        redoTranslation(m, m.source.trim(), another = true)
    }

    /**
     * 翻回去看看（E1）：气泡 [id] 的译文用快速档小模型翻回说话人的语言，只给界面显示：不改气泡、不进对话记录、不朗读。
     * [part] 给了就只翻这一小段（长段分小段时每段各自翻回去，用户 12-28），要是这句译文里没有这段就不翻。
     * 和别的翻译一样排在 [mtLock] 里（同一时间只跑一句）。没翻出来返回空。只在用户点的时候跑，平时不占处理器。
     */
    suspend fun backTranslate(id: Long, part: String? = null): String {
        val m = _state.value.messages.firstOrNull { it.id == id } ?: return ""
        val text = if (part == null) m.translation.trim() else part.trim().takeIf { t -> t in m.fullTranslation || m.shownParas().any { it.translation.trim() == t } }.orEmpty()
        if (m.status != MsgStatus.DONE || text.isEmpty()) return ""
        return try {
            mtLock.withLock { offline.backTranslate(text, m.toLang, m.fromLang) }.trim()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ""
        }
    }

    /**
     * 点词查义（12-31 第 11 条）：一个词单独翻成另一种语言看意思。和“翻回去看看”同一条路：不带上文、不碰亲密语境、不进对话。
     * 同一个词查过就直接用记住的。
     */
    suspend fun lookupWord(word: String, from: Lang, to: Lang): String {
        val w = word.trim()
        if (w.isEmpty() || from == to) return ""
        val key = "${from.code}>${to.code}:$w"
        wordCache[key]?.let { return it }
        return try {
            mtLock.withLock { offline.backTranslate(w, from, to) }.trim().also { if (it.isNotEmpty()) wordCache[key] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ""
        }
    }
    private val wordCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** 气泡 [m] 按原文 [text] 重翻；[another] = 换大一号的模型（换个译法），否则照平常的走 */
    private fun redoTranslation(m: Message, text: String, another: Boolean) {
        val id = m.id
        synchronized(holdLock) {
            turns.remove(id)
            if (hold?.msgId == id) hold = null
        }
        val from = m.fromLang
        val to = m.toLang
        val before = _state.value.messages.takeWhile { it.id != id }
            .filter { it.status == MsgStatus.DONE && ControlRules.samePair(it.fromLang, it.toLang, from, to) }.takeLast(6).map { asTurn(it, m.at) }
        updateMessage(id) { it.copy(source = text, status = MsgStatus.TRANSLATING, error = null, timing = null, paras = emptyList()) }
        val since = historyStore.epoch
        typing.incrementAndGet()
        scope.launch {
            val old = m.translation
            try {
                var lastUi = 0L
                val out = mtLock.withLock {
                    offline.preferQuality = another
                    offline.preferBig = another
                    try {
                        offline.translateStreaming(text, from, to, before) { p ->
                            val now = System.nanoTime() / 1_000_000
                            // 新译文不比旧的短时再换上（不先缩短再变长）
                            if (p.length >= old.length && now - lastUi >= PARTIAL_UI_MS) {
                                lastUi = now
                                updateMessage(id) { it.copy(translation = p) }
                            }
                        }
                    } finally { offline.preferQuality = false; offline.preferBig = false }
                }
                if (another && out.trim() == old.trim()) notice(tr("再翻了一次，译法还是一样"))
                // 改原文后的重翻走离线：原来的“联网翻译”标记去掉
                if (out.isNotBlank()) updateMessage(id) { it.copy(online = false) }
                if (out.isBlank()) throw IOException(tr("没有得到译文，请再试一次"))
                updateMessage(id) { it.copy(translation = out, status = MsgStatus.DONE) }
                // 对话记录里换掉原来那句（不再新记一句、旧的留着）；排进记录队列，和别的句子按先后写
                val oldSrc = m.source
                saveHistory { historyStore.replaceOrAppend(m.side, from, to, oldSrc, old, text, out, since = since) }
            } catch (e: Throwable) {
                rethrowIfStopped(e)
                // 重翻失败：原文留着改过的，译文退回旧的，提示一下
                updateMessage(id) { it.copy(translation = old, status = MsgStatus.DONE) }
                notice(friendly(e, tr("重新翻译失败，请再试一次")))
            }
        }.invokeOnCompletion { typing.decrementAndGet() }
    }

    /**
     * 文字输入翻译（F1，12-20）：打字、粘贴或用系统手写输入的一段话，当作 [side] 说的，走和说话一样的翻译
     * （同一套离线模型/联网优先、术语表、亲密语境判断、按段带上文），结果进同一个对话气泡，照常朗读、能出示、存进对话记录。
     * 不经过识别，所以不会听错；也不碰收音（正在听就继续听）。
     */
    fun submitText(side: Side, raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val from = langOf(side)
        val to = langOf(other(side))
        // 打字前压着没念的上一句先放行，这句另起一轮（不和说话并句）
        releaseHold()
        val id = ids.getAndIncrement()
        addMessage(Message(id, side, from, to, source = text, status = MsgStatus.TRANSLATING))
        val gen = speakGeneration
        val since = historyStore.epoch
        typing.incrementAndGet()
        scope.launch {
            _state.update { it.copy(busy = true) }
            val t0 = System.nanoTime()
            try {
                val turn = TurnWindow(from, to)
                turn.openSource = text
                val pieces = turn.splitOpen(text)
                val chunker = SentenceChunker(to)
                var lastUi = 0L
                var tFirst = 0L
                val onPartial: (String) -> Unit = { p ->
                    if (tFirst == 0L && p.isNotBlank()) tFirst = System.nanoTime()
                    val now = System.nanoTime() / 1_000_000
                    if (now - lastUi >= PARTIAL_UI_MS) {
                        lastUi = now
                        updateMessage(id) { it.copy(translation = p) }
                    }
                    chunker.push(p).forEach { speak(it, to, side, gen) }
                }
                val offlineRun: suspend ((String) -> Unit) -> String = { cb ->
                    mtLock.withLock { translatePieces(turn, pieces, from, to, cb) }
                }
                var viaOnline = false
                val out = if (onlineActive()) {
                    val r = OnlineFirst().run(
                        online = { cb -> online.translateStreaming(text, from, to, history(from, to), cb) },
                        offline = offlineRun,
                        onPartial = onPartial,
                        onSwitch = { speaker.stopNow(); chunker.reset(); updateMessage(id) { it.copy(translation = "") } },
                    )
                    viaOnline = r.viaOnline
                    r.error?.let { lastOnlineError = it.message; noticeOnlineFallback(it) }
                    r.text
                } else {
                    offlineRun(onPartial)
                }
                if (out.isBlank()) throw IOException(tr("没有得到译文，请再试一次"))
                val timing = if (settings.showTiming) {
                    val head = if (tFirst > 0) tr("，首字 %.1fs").format((tFirst - t0) / 1e9) else ""
                    tr("文字输入 · 翻译 %.1fs（%s%s）").format((System.nanoTime() - t0) / 1e9, if (viaOnline) tr("联网") else (offline.lastModel ?: "?"), head)
                } else null
                updateMessage(id) { it.copy(translation = out, status = MsgStatus.DONE, online = viaOnline, timing = timing) }
                if (since == historyStore.epoch) com.offlinetranslator.app.diag.DiagJournal.record("text", mapOf("msg" to id, "side" to side.name, "from" to from.code, "to" to to.code,
                    "src" to text, "dst" to out, "model" to (if (viaOnline) "online" else offline.lastModel), "mtMs" to (System.nanoTime() - t0) / 1_000_000))
                chunker.flush(out).forEach { speak(it, to, side, gen) }
                runCatching { historyStore.append(side, from, to, text, out, since = since) }
            } catch (e: Throwable) {
                rethrowIfStopped(e)
                markFailed(id, e, tr("翻译失败，请再试一次"))
            } finally {
                _state.update { it.copy(busy = !segments.isEmpty) }
            }
        }.invokeOnCompletion { typing.decrementAndGet() }
    }

    /**
     * 打字框一打开就在后台把翻译模型准备好（F1 提速）：用户打字要好几秒，模型（1.8B 约 1–2 秒、7B 更久）
     * 趁这时候从存储读进内存，点“翻译”时不用再等加载。已经加载过就什么都不做。
     */
    fun prepareTyping() {
        scope.launch(Dispatchers.Default) { runCatching { mtLock.withLock { offline.ensureLoaded() } } }
    }

    /**
     * 常用句（F3）：句子九种语言都已写好，不用翻译模型，直接进对话气泡、朗读、存记录。
     * [source] 是 [side] 一方语言的说法，[target] 是另一方语言的说法。
     */
    fun addPhrase(side: Side, source: String, target: String, speakNow: Boolean = true) {
        val from = langOf(side)
        val to = langOf(other(side))
        releaseHold()
        val id = ids.getAndIncrement()
        addMessage(Message(id, side, from, to, source = source, translation = target, status = MsgStatus.DONE))
        interruptSpeaking()
        // 点常用句就是要念给对方听：朗读开关关着也念；从选中文字小窗“放进对话”的不念（小窗一关就会被掐断，只念出半句）
        if (speakNow) speak(target, to, side, force = true)
        saveHistory { historyStore.append(side, from, to, source, target) }
    }

    /**
     * 别的 App 里选中文字翻译（F2）：只翻这段文字，不进对话、不带对话上文，也不改变对话的亲密语境（翻完退回原样）。
     * 联网可用时联网优先、离线在后台兜底，和对话一样。
     */
    suspend fun translateDetached(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String =
        translateDetached(text, from, to, emptyList(), false, onPartial)

    /**
     * 实时字幕跟随亲密模式开关（R55；用户 12-24 原话“实时字幕跟随亲密模式开关”）：开着时和对话一样从第一句起按成人语境翻；
     * 关着时按文档规则（只认这句自己的明确成人说法，普通视频不外溢）。字幕翻完都退回原来的语境状态，不影响同时进行的对话。
     */
    private suspend fun <T> captionScope(block: suspend () -> T): T =
        if (settings.intimateMode) block() else AdultContext.document(block)

    /**
     * 实时字幕：速度优先（高质量档也用快的模型，见 OfflineTranslator.preferFast）；亲密语境跟随开关（[captionScope]）。
     * 只走离线（审查 12-24）：边说边出的草稿每 0.5 秒就有一截，以前开了联网增强时每截都联网——免费档每分钟次数很快用完，
     * 草稿还要等网络；联网只留给一句说完后的修正版（[translatePolish]，每句一次）。
     */
    suspend fun translateLive(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String =
        captionScope { translateDetachedInDocument(text, from, to, emptyList(), false, onPartial, fast = true, offlineOnly = true) }

    /**
     * 实时字幕一句说完后的修正版：不用快速小模型，用混元 1.8B 带前面几句当上文整句重翻（高质量档也不等 7B，字幕等不起）。
     * 先出的草稿由 [translateLive] 给，这里的结果出来后替换它。
     */
    suspend fun translatePolish(text: String, from: Lang, to: Lang, history: List<Turn>): String =
        captionScope { translateDetachedInDocument(text, from, to, history, true, { }, fast = true) }

    /**
     * [history]：前面几句（F6 文件翻译里是同一个录音里前面已翻好的句子），像对话一样当上文带给翻译模型（R60 长对话要结合上下文）。
     * [accurate]：准确优先（R60，文件翻译默认）：不用快速小模型（VoxNexus），用混元带上文翻。
     */
    suspend fun translateDetached(
        text: String, from: Lang, to: Lang, history: List<Turn>, accurate: Boolean, onPartial: (String) -> Unit,
    ): String =
        // R52：文件、网页、别的 App 里的文字不是两个人的对话，不管亲密模式开没开都按“关”的规则（见 AdultContext.document）
        AdultContext.document { translateDetachedInDocument(text, from, to, history, accurate, onPartial) }

    private suspend fun translateDetachedInDocument(
        text: String, from: Lang, to: Lang, history: List<Turn>, accurate: Boolean, onPartial: (String) -> Unit,
        fast: Boolean = false, rough: Boolean = false, offlineOnly: Boolean = false,
        follow: com.offlinetranslator.app.mt.VnxContext? = null,
    ): String {
        val turn = TurnWindow(from, to)
        turn.openSource = text
        val pieces = turn.splitOpen(text)
        val offlineRun: suspend ((String) -> Unit) -> String = { cb ->
            val locked: suspend (suspend () -> String) -> String = { b -> if (rough) withMtOrAsGuest(b) else mtLock.withLock { b() } }
            locked {
                val before = AdultContext.snapshot()
                offline.preferQuality = accurate
                offline.preferFast = fast
                offline.draftRough = rough
                try {
                    val outs = ArrayList<String>()
                    for (i in pieces.indices) {
                        val lead = turn.contextFor(pieces, i).joinToString("\n").ifEmpty { null }
                        val t = offline.translateStreaming(pieces[i], from, to, history, lead = lead, follow = if (i == 0) follow else null) { p ->
                            cb((outs + p).fold("") { acc, s -> TurnWindow.joinTranslation(acc, s, to) })
                        }
                        outs.add(t)
                    }
                    outs.fold("") { acc, s -> TurnWindow.joinTranslation(acc, s, to) }
                } finally {
                    offline.preferQuality = false
                    offline.preferFast = false
                    offline.draftRough = false
                    AdultContext.restore(before)
                }
            }
        }
        // 草稿（每说一小截翻一次）和实时字幕的草稿不走联网：否则免费额度很快用完，正式那句反而退回离线（审查 C3）
        return if (!offlineOnly && !rough && onlineActive()) {
            OnlineFirst().run(
                online = { cb -> online.translateStreaming(text, from, to, history, cb) },
                offline = offlineRun,
                onPartial = onPartial,
                onSwitch = { onPartial("") },
            ).text
        } else {
            offlineRun(onPartial)
        }
    }

    /**
     * R110 精确记录的一行翻译：准确优先（不用快速小模型，混元带前面几行当上文；联网增强开着时联网优先）。
     * 是两个人的对话，亲密语境跟随开关（和实时字幕一样，见 [captionScope]）；翻完退回原来的语境状态。
     */
    suspend fun translateRefine(text: String, from: Lang, to: Lang, history: List<Turn>): String =
        captionScope { translateDetachedInDocument(text, from, to, history, true, { }) }

    /** F7 对话摘要能不能用（要联网增强填了密钥、且现在有网） */
    fun canSummarize(): Boolean = settings.onlineEnabled && online.isConfigured() && Network.isOnline(appContext)

    /**
     * F7 对话摘要（联网）：把这次对话（屏幕上已完成的句子）交给联网大模型总结成几条要点，用“我”的语言写。
     * 没网时用 [summarizeOffline] 挑要点。
     */
    suspend fun summarize(): String {
        val done = _state.value.messages.filter { it.status == MsgStatus.DONE && it.source.isNotBlank() }
        if (done.isEmpty()) throw IOException(tr("还没有对话内容"))
        val transcript = done.joinToString("\n") { m ->
            val who = if (m.side == Side.ME) tr("我") else tr("对方")
            "$who: ${m.source} (${m.translation})"
        }
        return online.summarize(transcript, settings.myLang)
    }

    /**
     * 离线对话要点（不联网也能用）：从屏幕上已完成的句子里挑最要紧的几句，用“我”的语言那一版（见 [OfflineSummary]）。
     * 没有通用大模型，所以是挑原话、不是重写。
     */
    fun summarizeOffline(): String {
        val my = settings.myLang
        val done = _state.value.messages.filter { it.status == MsgStatus.DONE && it.source.isNotBlank() }
        if (done.isEmpty()) throw IOException(tr("还没有对话内容"))
        val lines = done.mapNotNull { m ->
            val t = when { m.fromLang == my -> m.source; m.toLang == my -> m.translation; else -> m.translation.ifBlank { m.source } }
            t.takeIf { it.isNotBlank() }?.let { OfflineSummary.Line(m.side, it) }
        }
        val r = OfflineSummary.summarize(lines, my.code)
        if (r.points.isEmpty()) return tr("这次对话都是很短的应答，没有可以提炼的要点。")
        return OfflineSummary.format(r, tr("我"), tr("对方"), tr("要点（离线，摘自原话）"), tr("对方问过、可能还没答复的："))
    }

    /** F6 文件翻译：说话检测模型文件（没下载返回 null） */
    fun vadModelPath(): String? =
        models.findFile(ModelCatalog.VAD) { it.name.endsWith(".onnx") }?.path

    /**
     * F6 文件翻译的一句识别：[lang] 给定就按它识别；null 表示两种语言都可能，自动判断（和对话自动模式一样）。
     * [piece] = 按意思切出来的那一段（[samples] 是它的声音），[prev] = 前一段的原文。
     * 文件翻译时不收音，识别模型和对话共用。声音小时先把 [samples] 原地放大到正常音量（[com.offlinetranslator.app.audio.ClipGain]）。
     */
    fun recognizeClip(lang: Lang?, samples: FloatArray, accurate: Boolean = false, pair: Pair<Lang, Lang>? = null,
        source: String = CLIP_FILE, piece: SmartPiece? = null, prev: String = ""): Pair<Lang, String> {
        val k = com.offlinetranslator.app.audio.ClipGain.apply(samples)
        // 两侧多带的声音放大同样多，不然切口处忽大忽小
        if (piece != null && k > 1f) for (y in listOf(piece.before, piece.after)) for (i in y.indices) y[i] *= k
        // 录音/视频/字幕不是当前这场对话：识别后的纠错也按“文档”规则，不跟对话的亲密语境走（审查 C2，和翻译那半一致）
        // 选模型也不看对话话筒的放大倍数/信噪比，“吵不吵”按来源各记各的（全方位再审查 12-27）
        var r = recognizer.asSource(source) { AdultContext.documentBlocking {
            var x = if (lang != null) lang to (if (accurate) recognizer.recognizeAccurate(lang, samples) else recognizer.recognize(lang, samples))
            else recognizer.recognizeAuto(pair?.first ?: settings.myLang, pair?.second ?: settings.partnerLang, samples, null)
            // 两种都有（自动判断）：先判断出语言，准确优先时再用这种语言的高质量识别模型重识别一遍
            if (lang == null && accurate && x.second.isNotBlank() && recognizer.hasAccurateModel(x.first)) {
                x = x.first to recognizer.recognizeAccurate(x.first, samples).ifBlank { x.second }
            }
            // 按意思切出来的（字幕，[captionLine]）：切口两侧多带声音一起听再按时刻剪，切口上的字不丢
            if (piece != null && !accurate && x.first == Lang.ZH && x.second.isNotBlank() && (piece.before.isNotEmpty() || piece.after.isNotEmpty())) {
                x = x.first to recognizer.recognizePiece(x.first, piece.before, piece.samples, piece.after, prev, piece.said, piece.sure).ifBlank { x.second }
            }
            x
        } }
        val heard = if (SpeechRecognizer.isUnclear(r.second)) "" else r.second
        // R60：电话录音、口语里的口吃重复（交交交、跟跟你、明天上午明天上午）先清掉再翻译
        val clean = if (r.first == Lang.ZH) com.offlinetranslator.app.asr.ZhDisfluency.clean(heard) else heard
        return r.first to clean
    }

    /** R110 精确记录：这两种语言能不能自动判断是哪种（不能时按对话记录里的时间对上） */
    fun canAutoDetect(a: Lang, b: Lang) = SpeechRecognizer.canAutoDetect(a, b)

    /** R110 精确记录：这段声音的声纹（区分说话人模型没下载、太短时 null） */
    fun speakerEmbedding(samples: FloatArray): FloatArray? = tagger.embed(samples)

    /** R110 精确记录：区分说话人模型下载了没有 */
    fun hasSpeakerModel(): Boolean = tagger.installed

    /** 麦克风正在收音（对话进行中）：精确记录整理时先等一等，不和对话抢识别、翻译 */
    fun micActive(): Boolean = capture?.isRunning == true

    /** 这种语言现在有没有能用的识别模型（实时字幕选语言时用） */
    fun canHear(lang: Lang): Boolean = recognizer.canHear(lang)

    /** F6 文件翻译：这种语言有没有下载高质量档的识别模型（没有时“准确优先”只能用现有模型） */
    fun hasAccurateAsr(lang: Lang): Boolean = recognizer.hasAccurateModel(lang)

    /** 离线翻译主模型下载了没有（选中文字翻译只要它；老挝等专用小模型没下时自动用主模型） */
    fun canTranslateOffline(): Boolean =
        models.isInstalled(ModelCatalog.mtPackFor(settings.qualityTier, settings.mtModelUrl)) ||
            models.isInstalled(ModelCatalog.mtPackFor(QualityTier.STANDARD, settings.mtModelUrl))

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    /** “周围有点吵”提示上点了“不再提示” */
    fun muteNearTalk() { settings.nearTalkHint = false; dismissNotice() }

    /** 现在显示的是不是“周围有点吵”提示（界面给它加“不再提示”、多留几秒） */
    fun isNearTalkNotice(text: String?) = text != null && text == tr(NearTalkHint.TEXT)

    /** 对话的两种语言换了（实时字幕开着时由 CaptureService 接上） */
    @Volatile var onPairChanged: (() -> Unit)? = null

    /** 语言改变后释放用不到的模型，节省内存 */
    /** 现在内存里有哪些识别、翻译模型（R103 资源使用核对；诊断用） */
    /** 一键自测：正式识别各线程数的用时（见 [SpeechRecognizer.threadSweep]） */
    fun asrThreadSweep(lang: Lang, samples: FloatArray, counts: List<Int>) = recognizer.threadSweep(lang, samples, counts)

    fun loadedModels(): String = recognizer.loadedSummary() + " 翻译=" + offline.loadedSummary()

    /** 放掉所有识别模型，下次用时重新加载（耗电量尺换识别设置后做对比用；不在听时调用） */
    fun reloadRecognizers() = recognizer.release()

    fun onLanguagesChanged() = switchModels(tierChanged = false)

    private fun switchModels(tierChanged: Boolean) {
        // 先记“语言换过了”再停收音：收尾时交出的最后半句和还排着队的话都是按旧语言说的，处理到时作废（审查 A3）
        langGen
        stopListening()
        // 耳机同传开着时换语言（自己的语言、对方语言、对调都算）：跟念从头来（念的进度、等法、单独翻好的半截都按新语言）
        if (!tierChanged) refreshEar(rebuild = true)
        // 换了语言（包括对调）多半是换了场合：不把前面的亲密语境带过来
        resetAdultContext()
        // 桌面小组件上写着语言对，跟着换（F4）
        com.offlinetranslator.app.widget.QuickWidget.refresh(appContext)
        // 实时字幕开着：翻成哪种语言、自动判断的两种语言跟着换
        onPairChanged?.invoke()
        val langs = listOf(settings.myLang, settings.partnerLang)
        scope.launch(Dispatchers.Default) {
            recognizer.retainOnly(langs)
            speaker.retainOnly(langs)
            // 等提前翻译停下再换模型。换档位时全放掉；和换语言一起只热一遍（以前分两个任务，翻译模型可能加载两遍）
            mtLock.withLock { if (tierChanged) offline.reset() else offline.retainOnly(langs) }
            // 换了语言对：新方向（小模型、提示词开头缓存）马上热一遍，第一句不用等（D-005H）
            warmedAt = 0L
            if (missingPacks().isEmpty()) warmTranslator()
        }
    }

    /** 切换离线模型档位：释放旧档位的识别和翻译模型，下次按新档位加载 */
    fun onQualityTierChanged() {
        switchModels(tierChanged = true)
    }

    /**
     * 设置里改了“计算线程数”：线程数在加载模型时就定了，已经加载的都放掉，按新的线程数重新加载预热。
     * 以前要重启 App 才生效，手机发热时调低没有用。
     */
    fun onThreadsChanged() {
        scope.launch(Dispatchers.Default) {
            mtLock.withLock { offline.reset() }
            recognizer.release()
            speaker.retainOnly(emptyList())
            warmedAt = 0L
            if (missingPacks().isEmpty()) warmUp()
        }
    }

    /** 高质量档退回了标准翻译模型时，用户点“重试”：马上再试一次 7B（平时每隔一会儿也会自动再试） */
    fun retryHighTier() {
        if (_state.value.busy) { notice(tr("正在翻译，等这一句完了再试")); return }
        scope.launch(Dispatchers.Default) {
            // 和换档一样先等正在跑的翻译（草稿、提前翻译、字幕、拍照）停下再动模型，否则会释放正在用的原生句柄（审查 A3）
            mtLock.withLock { offline.reset(); runCatching { offline.ensureLoaded() } }
                .onSuccess { if (com.offlinetranslator.app.mt.MtStatus.state.value.high) notice(tr("已启用高质量翻译模型（7B）")) }
                .onFailure { notice(it.message ?: tr("离线翻译模型加载失败")) }
        }
    }

    /** 提前加载翻译模型（较大，加载需要几秒） */
    fun warmUp() {
        scope.launch(Dispatchers.Default) {
            // 先加载小的识别模型，再加载大的翻译模型，错开内存高峰
            if (autoMode) recognizer.preloadAuto(settings.myLang, settings.partnerLang, canTell())
            else langsInUse().forEach { recognizer.preload(it) }
            val loaded = mtLock.withLock { runCatching { offline.ensureLoaded() } }.onFailure { notice(it.message ?: tr("离线翻译模型加载失败")) }.isSuccess
            // 翻译模型预热：权重是用到才从存储读进内存的，不预热的话第一句要多等好几秒。
            // D-005H（用户 12-22 真机第一句翻译 8 秒、首字 7.4 秒，之后的句子 1 秒多）：预热排在朗读模型加载之前——
            // 原来要等两种语言的朗读模型都建好（建模型时几个核全忙）才预热，刚打开就说话时第一句又冷又抢 CPU；
            // 预热也进 mtLock 排队，和正式翻译不同时跑同一个模型（VoxNexus 小模型同一句柄不能两处同时用）
            if (loaded) warmTranslator()
            // 离线朗读模型首次加载要一点时间，提前加载；失败时朗读自动退回系统朗读。
            // 朗读关着就不提前建（省内存、不和翻译抢 CPU），打开朗读后第一次念时再加载
            if (speakAllowed()) langsInUse().forEach { speaker.preload(it) }
        }
    }

    private fun langsInUse() = listOf(settings.myLang, settings.partnerLang)

    /** 设置里刚打开亲密模式又没走换语言流程时补热：成人句的翻译小模型（微调版）提前读进内存（D-024） */
    fun prewarmTranslator() {
        if (missingPacks().isNotEmpty()) return
        scope.launch(Dispatchers.Default) { warmTranslator() }
    }

    /** 预热翻译模型（在 [mtLock] 里排队）；已经有一次在热就不重复 */
    private suspend fun warmTranslator() {
        if (!warming.compareAndSet(false, true)) return
        try {
            runCatching { mtLock.withLock { offline.warm(settings.partnerLang, settings.myLang) } }
                .onSuccess { warmedAt = System.nanoTime() }
        } finally {
            warming.set(false)
        }
    }

    /**
     * 还没热过（刚打开 App 就按按钮）或切回前台时再热一遍：按住说话的这一两秒正好用来把模型读进内存，
     * 松手时第一句不用再等冷加载（D-005H，用户 12-22“第一句时间长的问题想想能不能解决”）
     */
    private fun rewarm() {
        if (warming.get()) return
        scope.launch(Dispatchers.Default) { warmTranslator() }
    }

    /** 正式翻译开始前花在别处的时间（纳秒）：等上一句让出翻译模型、等模型加载、判断语境。“每句耗时”从首字里分出来显示 */
    private class MtWaits {
        @Volatile var lock = 0L
        @Volatile var load = 0L
        @Volatile var judge = 0L
        @Volatile var taken = false
        /** 这一轮未定稿部分分了几段、这次真翻了几段（其余沿用上次译文；整轮重识别改了前面段的字就要重翻），D-018L */
        @Volatile var pieces = 0
        @Volatile var fresh = 0
        /** 每小段 [字符数, 模型, 毫秒, 是否沿用上次译文]（诊断记录） */
        val log = java.util.Collections.synchronizedList(ArrayList<List<Any?>>())
    }

    /**
     * “每句耗时”一行：停顿判断（按住说话松手交出的是“松手后”） · 排队 · 识别 · 翻译（模型，首字：其中等待各项）。
     * D-005H：原来“停顿判断”直接印设置值（按住说话松手时其实不按它等），首字里也混着等上一句、等加载的时间，看不出慢在哪
     */
    private fun timingLine(
        queued: Long, start: Long, asr: Long, mt: Long, first: Long, done: Long, model: String?,
        earlyAsr: Boolean = false, earlyMt: Boolean = false, byStop: Boolean = false, stopTailMs: Long = 0L,
        waits: MtWaits? = null, merged: Int = 1, pause: Float = 0f, draft: String? = null,
    ): String {
        fun sec(a: Long, b: Long) = "%.1fs".format((b - a) / 1e9)
        // 松手/点停结束的那句没有等停顿（用户 12-22 看到“停顿判断 0.8s”问为什么还要等）
        val parts = mutableListOf(if (byStop) tr("按键结束 %.1fs").format(stopTailMs / 1000.0) else tr("停顿判断 %.1fs").format(pause))
        if (start - queued > 100_000_000L) parts += tr("排队 ") + sec(queued, start)
        parts += tr("识别 ") + sec(start, asr) + (if (earlyAsr) tr("（停顿时已提前识别）") else "") +
            (if (merged > 1) tr("（排队的 %d 段并在一起）").format(merged) else "")
        // D-005H：首字里混着的等待（等上一句让出模型、等加载、判断语境），≥0.1 秒的写出来，一眼看出慢在哪
        val w = waits?.takeIf { it.taken }
        val waitText = if (w == null) "" else listOfNotNull(
            (tr("等上一句 ") + sec(0, w.lock)).takeIf { w.lock >= 100_000_000L },
            (tr("加载模型 ") + sec(0, w.load)).takeIf { w.load >= 100_000_000L },
            (tr("判断语境 ") + sec(0, w.judge)).takeIf { w.judge >= 100_000_000L },
        ).joinToString(tr("、"))
        val head = if (first > 0) tr("，首字 ") + sec(mt, first) + (if (waitText.isNotEmpty()) tr("：其中") + waitText else "") else ""
        val pieceText = w?.takeIf { it.pieces > 1 }?.let { tr("，翻了 %d/%d 段").format(it.fresh, it.pieces) } ?: ""
        parts += tr("翻译 ") + sec(mt, done) + "（" + (model ?: "?") + head + pieceText + "）" + (if (earlyMt) tr("（停顿时已提前翻译）") else "")
        if (draft != null) parts += draft
        return parts.joinToString(" · ")
    }
    private fun other(side: Side) = if (side == Side.ME) Side.PARTNER else Side.ME
    /** 吵的时候提示拿近一点说（D-001Q，C10） */
    private val nearTalk = NearTalkHint()
    /** 最近处理完的一段话：谁说的、整轮原文（下一段紧接着必切点另起气泡时，切口去重用，D-033L） */
    @Volatile private var lastSource: Pair<Side, String>? = null

    private fun cutAsset(name: String): ByteArray = appContext.assets.open("cut/$name").use { it.readBytes() }

    /** 实时字幕、文件翻译用的说话检测（TEN，安装包里带的，不分语言） */
    fun newVad() = com.offlinetranslator.app.cut.CutKit.vad(::cutAsset)

    /**
     * 实时字幕按意思切段（D-006D）：只有中文用——英语同样量过，准确没好处（20.0 对 19.5%）还慢一点，照旧按停顿切。
     * 模型没下载、读不出来返回 null，照旧按停顿切。
     */
    fun captionLine(lang: Lang, onOpen: () -> Unit, onPiece: (SmartPiece) -> Unit, onClosed: () -> Unit, onDraft: (FloatArray) -> Unit): SmartLine? {
        if (lang != Lang.ZH || !SMART_CUT || !recognizer.canHearWords(lang)) return null
        val kit = cutKit(lang) ?: return null
        recognizer.cutting = true
        return SmartLine(kit, { x, enough, alive -> recognizer.hearWords(lang, x, enough, alive) }, onOpen, onPiece, onClosed, onDraft, fromStart = false,
            turn = recognizer.turnScorer(lang) { cutAsset("turn-mvn.bin") }, pace = CutPace.CAPTION)
    }

    /** 实时字幕正在说的这段（按意思切段时）：和切段共用一次识别 */
    fun captionDraft(lang: Lang, samples: FloatArray): String =
        recognizer.asSource(CLIP_CAPTION) { AdultContext.documentBlocking { recognizer.recognizeDraft(lang, samples) } }

    /** 按意思切段的模型（D-001D，安装包里带的）；读不出来返回 null，照旧按停顿切 */
    private fun cutKit(lang: Lang) = runCatching {
        com.offlinetranslator.app.cut.CutKit.of(lang.code, ::cutAsset)
    }.onFailure { android.util.Log.w("SmartCut", "切段模型读不出来，照旧按停顿切", it) }.getOrNull()

    private fun joiner(lang: Lang): SentenceJoin? = cutKit(lang)?.let { SentenceJoin(it.rule) }

    /** 识别一段话：按意思切的段连同两侧多带的声音一起听（[prev] = 前面已经显示的原文，个别模型去重用） */
    private fun recognizeSegment(lang: Lang, seg: Segment, prev: String): String =
        seg.smart?.let { recognizer.recognizePiece(lang, it.before, seg.samples, it.after, prev, it.said, it.sure) } ?: recognizer.recognize(lang, seg.samples)

    /** 这段的结尾像不像停在半句上（是就把最后半句单独分一片，下一段来了好接着一起翻） */
    private fun openEnded(seg: Segment, lang: Lang, heard: String): Boolean =
        if (seg.smart != null) joiner(lang)?.open(heard) == true else seg.forcedCut

    private suspend fun process(seg0: Segment) {
        if (seg0.langGen != langGen) {
            // 这段话是换语言之前说的：现在的语言设置已经不是它的了，拿新语言去识别翻译只会出一个乱码气泡还存进记录，直接作废
            clearDraftTails { DraftRules.folds(it, seg0.epoch) }.also { settlePending(upTo = seg0.epoch) }
            removeMessage(seg0.id)
            runCatching { com.offlinetranslator.app.diag.DiagJournal.record("drop", mapOf("msg" to seg0.id, "why" to "lang", "sec" to seg0.samples.size / 16000.0)) }
            _state.update { it.copy(busy = !segments.isEmpty) }
            return
        }
        // 切口重叠（D-033L）：按字写的语言（中日泰老挝）不做文字去重，直接不要开头重叠那截
        val seg = if (seg0.overlap > 0 && seg0.side?.let { TurnWindow.isTight(langOf(it)) } == true) seg0.stripped() else seg0
        var samples = seg.samples
        var ov = seg.overlap
        _state.update { it.copy(busy = true) }
        val tStart = System.nanoTime()
        var earlyUsed = false
        try {
            // 识别。D-015：这一段要是接着上一句说的（上一句还压着、能并），连同上一句未定稿的几段录音一起识别（见 TurnWindow）
            var merge: Merge? = null
            var windowText: String? = null
            var voiceEmb: FloatArray? = null
            var voiceDecision: SpeakerTracker.Decision? = null
            val (side, heardRaw) = try {
                val known = seg.side
                if (known != null) {
                    val lang = langOf(known)
                    // 旁听区分说话人：先看这段是谁说的，换了人就不并进上一个气泡
                    voiceEmb = seg.voice?.let { runCatching { it.await() }.onFailure { e -> rethrowIfStopped(e) }.getOrNull() }
                    voiceDecision = voiceEmb?.let { speakers.classify(it, seg.samples.size / AudioCapture.SAMPLE_RATE.toDouble()) }
                    merge = if (seg.more.isEmpty()) takeMergeable(known, lang, seg, speaker = voiceDecision?.label, voice = voiceEmb) else { releaseHold(); null }
                    val e = takeEarly(seg, null)
                    val m = merge
                    if (m != null) {
                        val window = synchronized(holdLock) { m.turn.peekWindow(samples, ov) }
                        // 提前识别算好了整轮（同一轮、段数没变）就直接用
                        val pre = e?.takeIf { it.turn === m.turn && it.openCount == m.turn.openCount }?.window?.let { awaitWindow(it) }
                        windowText = pre ?: if (window === seg.samples) {
                            e?.awaitOrNull()?.second?.takeIf { it.isNotEmpty() } ?: recognizeSegment(lang, seg, m.turn.source())
                        } else {
                            recognizer.recognize(lang, window)
                        }
                        earlyUsed = pre != null
                        // D-031L：重识别把前面已经显示的几段改差了（变短、数字变了、否定词没了）就留旧的
                        // 只在这次识别的录音确实含前面几段时才比：新段单独识别（超过整轮窗口）时拿上一段的字去比，
                        // 会把上一段的字插进新段（审查 A1）
                        if (window !== seg.samples) windowText = synchronized(holdLock) { m.turn.steady(windowText!!) }
                        known to windowText!!
                    } else {
                        val pre = e?.awaitOrNull()?.second?.takeIf { it.isNotEmpty() }
                        earlyUsed = pre != null
                        val texts = pre?.let { listOf(it) } ?: (listOf(recognizeSegment(lang, seg, lastSource?.takeIf { it.first == known }?.second.orEmpty())) + seg.more.map { recognizer.recognize(lang, it) })
                        known to SpeechHold.joinRecognized(texts, lang) { SpeechRecognizer.isUnclear(it) }
                    }
                } else {
                    // 自动模式：识别的同时判断说的是哪种语言，从而知道是谁在说；
                    // 判断不了时按“轮流说话”参考上一句的说话方（例外见 autoHint）
                    val hint = autoHint()
                    // 手动结束方式下一轮录音可能有好几块：用最长的一块判断语种，其余各块按这个语种识别
                    val all = listOf(seg.samples) + seg.more
                    val pick = all.indices.maxByOrNull { all[it].size } ?: 0
                    val e = takeEarly(seg, hint)
                    val pre = e?.awaitOrNull()
                    earlyUsed = pre != null
                    val (lang, picked0) = pre ?: recognizer.recognizeAuto(
                        settings.myLang, settings.partnerLang, all[pick], hint,
                    )
                    // 听出来是按字写的语言：开头那截重叠不能靠文字去重，去掉重叠重新识别这一段
                    val restrip = ov > 0 && seg.more.isEmpty() && TurnWindow.isTight(lang)
                    if (restrip) { samples = seg.stripped().samples; ov = 0 }
                    val picked = if (restrip) recognizer.recognize(lang, samples) else picked0
                    val texts = all.indices.map { if (it == pick) picked else recognizer.recognize(lang, all[it]) }
                    val who = if (lang == settings.myLang) Side.ME else Side.PARTNER
                    val single = SpeechHold.joinRecognized(texts, lang) { SpeechRecognizer.isUnclear(it) }
                    // 判断出是谁、听清了，再看能不能并进压着的上一句；能并就整轮重识别
                    val m = if (seg.more.isEmpty()) takeMergeable(who, lang, seg, SpeechRecognizer.isUnclear(single)) else { releaseHold(); null }
                    merge = m
                    if (m != null) {
                        val window = synchronized(holdLock) { m.turn.peekWindow(samples, ov) }
                        val pw = e?.takeIf { !restrip && it.turn === m.turn && it.openCount == m.turn.openCount }?.window?.let { awaitWindow(it) }
                        windowText = pw ?: if (window === samples) single else recognizer.recognize(lang, window)
                        who to windowText!!
                    } else {
                        who to single
                    }
                }
            } catch (e: Throwable) {
                rethrowIfStopped(e)
                // 上一句已经被取来准备并句（hold 取走了）：它译好、显示过的内容照常存进对话记录，不跟着这次识别出错一起丢（审查 A9）
                saveMergedPending(merge)
                releaseHold()
                // 这段的草稿可能还挂在上一个气泡后面等着搬过来：没人来换了，收掉
                clearDraftTails { DraftRules.folds(it, seg.epoch) }.also { settlePending(upTo = seg.epoch) }
                markFailed(seg.id, e, tr("识别失败，请再说一遍"))
                return
            }
            if (seg.langGen != langGen) {
                // 识别的这会儿换了语言或清空了对话：这句作废（不翻、不念、不存），被取来并句的上一句照常存
                saveMergedPending(merge)
                clearDraftTails { DraftRules.folds(it, seg.epoch) }.also { settlePending(upTo = seg.epoch) }
                removeMessage(seg.id)
                runCatching { com.offlinetranslator.app.diag.DiagJournal.record("drop", mapOf("msg" to seg.id, "why" to "lang", "at" to "asr")) }
                return
            }
            val from = langOf(side)
            val to = langOf(other(side))
            // 气泡满了、听到的又不是接着上一句说的：上一句照常放行，这段另起一个气泡（D-022D）
            merge?.let { m ->
                val smart = seg.smart ?: return@let
                if (synchronized(holdLock) { m.turn.closes(names.apply(heardRaw, from), smart.startMs - m.turn.endMs) }) { letGo(m, side, from, to, seg.epoch); merge = null; windowText = null }
            }
            val tAsr = System.nanoTime()
            val asrModel = recognizer.lastModel
            val windowSec = merge?.let { m -> synchronized(holdLock) { m.turn.peekWindow(samples, ov) }.size / 16000.0 }
            // 这一段（和更早还没换掉）的草稿先记下来，下面收掉挂着的草稿以后，准确版没翻到那么长之前屏幕上还留着它（D-007D）
            val (heldS, heldT, heldP) = synchronized(specLock) {
                val e = minOf(seg.epoch, draftEpoch.get() - 1) + 1
                val (a, b) = pendingPrefix(e, side, from)
                Triple(a, b, pendingParas(e, side, from, emptyList()))
            }
            // 没并进上一句：自己画一个气泡，接在上一句后面的草稿收掉
            // 收掉和搬进新气泡是同一次界面更新，中间没有空档（D-009D）
            val alone = merge == null
            _state.update { st ->
                st.copy(messages = st.messages.map { m ->
                    val x = if (alone && DraftRules.folds(m.tailEpoch, seg.epoch)) m.dropTail() else m
                    if (x.id != seg.id) x
                    else x.copy(side = side, fromLang = from, toLang = to, attachedTo = if (alone) null else x.attachedTo)
                        .let { if (alone) it.takeDraft(heldS, heldT, heldP) else it }
                })
            }
            if (alone) settlePending(upTo = seg.epoch)
            // 印地语被识别模型（整句或部分）写成乌尔都文：用翻译模型改写成天城文（出错就保留原样，翻译模型照样能翻乌尔都文）
            val heardHi = if (from == Lang.HI && SpeechRecognizer.hasArabicScript(heardRaw)) {
                runCatching { offline.urduToHindi(heardRaw) }.onFailure { rethrowIfStopped(it) }.getOrDefault(heardRaw)
            } else heardRaw
            // 用户这次对话改过的人名地名（J6）：同样的（中文还有同音的）写法换成改过的
            val heard = names.apply(heardHi, from)
            val unclear = SpeechRecognizer.isUnclear(heard)
            val merged = merge
            if (seg.duringTts && EchoText.looksLikeEcho(heard, recentlySpoken())) {
                // 朗读回声没消干净、被当成有人在说（J1）：悄悄扔掉，上一句照常
                if (merged != null) restoreHold(merged, side, from, to)
                clearDraftTails { DraftRules.folds(it, seg.epoch) }.also { settlePending(upTo = seg.epoch) }
                removeMessage(seg.id)
                runCatching { com.offlinetranslator.app.diag.DiagJournal.record("drop", mapOf("msg" to seg.id, "why" to "echo", "heard" to heard, "cut" to seg.cuts.lastOrNull()?.get("cut"))) }
                return
            }
            // D-001Q（C10 近讲引导）：连着几段都吵，提示拿近一点说（朗读期间的段有回声，不算）
            if (!seg.duringTts && settings.nearTalkHint) nearTalk.onSegment(AudioSnr.estimate(seg.samples), System.currentTimeMillis())?.let { notice(tr(it)) }
            if (unclear) {
                // 并进来的整轮反而没听清（几乎不会）：上一句照常放行
                if (merged != null) restoreHold(merged, side, from, to)
                clearDraftTails { DraftRules.folds(it, seg.epoch) }.also { settlePending(upTo = seg.epoch) }
                markUnclear(seg.id, seg, heard); return
            }
            // 这一轮话：并进上一句的沿用它（可能先把未定稿部分定稿），否则新开一轮
            val turn: TurnWindow
            val keepChunks: List<String>
            if (merged != null) {
                turn = merged.turn
                val committedNow = synchronized(holdLock) {
                    turn.admit(samples, ov, cut = openEnded(seg, from, heard), next = heard, gapMs = seg.smart?.let { it.startMs - turn.endMs } ?: 0L)
                        .also { seg.smart?.let { p -> turn.endMs = p.endMs; turn.endPaused = !p.keepOpen; turn.endSentence = p.why == "sentence" } }
                }
                keepChunks = if (committedNow) merged.committed + DraftRules.dropCarried(merged.openChunks, turn.carryOut) else merged.committed
            } else {
                turn = TurnWindow(from, to, ends = if (seg.smart != null) joiner(from) else null)
                seg.smart?.let { p -> turn.endMs = p.endMs; turn.endPaused = !p.keepOpen; turn.endSentence = p.why == "sentence" }
                // 紧接着上一个气泡的必切点：上一个气泡的原文留给切口去重用
                if (ov > 0) lastSource?.takeIf { it.first == side }?.let { turn.seamTail = it.second; turn.tailCut = true }
                if (seg.more.isEmpty()) synchronized(holdLock) { turn.admit(samples, ov, cut = openEnded(seg, from, heard)) }
                keepChunks = emptyList()
            }
            turn.heardToMs = seg.endMs
            // 切口重叠（D-033L）：这段开头带着切口前的录音，识别出来的重复词按前面已显示的原文去掉
            val deduped = synchronized(holdLock) { turn.trimSeam(heard) }
            // 上一段硬切留下的半句接在前面（D-033L 第 3 步），和这一段开头当同一片翻
            val text = synchronized(holdLock) { turn.withCarry(deduped) }   // 要翻译的：未定稿部分
            turn.openSource = text
            if (turn.openHeadOverlap > 0) runCatching {
                com.offlinetranslator.app.diag.DiagJournal.record("seam", mapOf("msg" to (merged?.id ?: seg.id), "overlapSec" to turn.openHeadOverlap / 16000.0,
                    "how" to turn.lastSeam, "droppedChars" to heard.length - deduped.length))
            }
            val id = merged?.id ?: seg.id
            // 旁听区分说话人：听清了才把这段的声纹记到这个人身上（并句时记在上一个气泡上）
            val emb = voiceEmb
            val who = voiceDecision?.let { d ->
                val label = _state.value.messages.firstOrNull { it.id == id }?.speaker.takeIf { merged != null } ?: d.label
                if (emb != null) speakers.commit(id, label, emb, seg.samples.size / AudioCapture.SAMPLE_RATE.toDouble()) else label
            }
            if (who != null) updateMessage(id) { it.copy(speaker = who) }
            val shownSource = turn.source(text)     // 屏幕上的：整轮原文
            lastSource = side to shownSource
            val lead = turn.contextLine()           // 已定稿部分当上文
            val gen = speakGeneration
            // 离线按段增量翻（D-015 M4，见 TurnWindow）：每段带前 2 段原文当上文，没变的段直接用上次的译文
            val pieces = turn.splitOpen(text)
            val reuse = reusePlan(seg.epoch, turn, pieces, from, to)
            // 并句时每小段各显示各的译文（R69）：没翻到的先留着上次的（新来的那段先用草稿）；联网是整段翻的，不分
            var live: MutableList<String>? = null
            if (merged != null) {
                removeMessage(seg.id)
                if (seg.smart?.said?.isNotEmpty() == true) settlePending()   // 草稿里多带的下一句开头先裁掉，再并进正文
                var drafted = ""
                // 这一段自己的草稿并进正文，等下面的准确版来换；后面正在说的那段的草稿不动
                updateMessage(id) { if (DraftRules.folds(it.tailEpoch, seg.epoch)) { drafted = it.tailTranslation; it.foldTail() }
                    else { drafted = heldT; it.foldDraft(heldS, heldT, heldP) } }
                settlePending(upTo = seg.epoch)
                if (!onlineActive()) {
                    val old = turn.openOuts
                    live = MutableList(pieces.size) { i ->
                        val own = if (i == pieces.lastIndex) drafted else if (pieces.size == old.size + 1) old[i] else ""
                        // 第一片接着上一段留下的半句：半句原来的译文先留着，整句翻好再换
                        if (turn.tailJoined(i) && turn.carryOut.isNotEmpty()) TurnWindow.joinTranslation(turn.carryOut, own, to) else own
                    }
                }
                processingId = id
                // 已定稿部分的分句继续压着（安静下来时先念它们），未定稿部分的分句等新译文
                if (keepChunks.isNotEmpty()) {
                    synchronized(holdLock) {
                        if (hold == null) {
                            hold = Hold(id, side, from, to, gen).also { it.committed.addAll(keepChunks) }
                            holdSignal.trySend(Unit)
                        } else {
                            // 极少见：期间又有别的压着——按顺序先念已定稿的
                            keepChunks.forEach { speak(it, to, side, gen) }
                        }
                    }
                }
            }
            // 灰字原地转正（D-010，不闪）：提前翻译对得上时已显示的译文就是它的开头，直接变正式；
            // 对不上（用户接着说过）时旧译文先留着当灰字，新译文不比它短时再换上，不会先缩短再变长、也不闪一下空白。
            // 并句时同样：整轮旧译文先留着，新译文（定稿译文 + 未定稿新译文）不比它短时再换（D-015）
            val keepShown = merged == null && specMt.let { sp -> sp != null && sp.text == text && sp.from == from && sp.to == to }
            var staleLen = 0
            updateMessage(id) {
                val sameText = it.source == shownSource
                val own = (it.draft || merged != null) && it.translation.isNotEmpty()
                // 刚自己画出来的气泡是空的：草稿译文原来挂在上一个气泡后面，搬过来当旧译文（D-007D）
                val old = if (own) it.translation else if (merged == null && it.source.isEmpty()) heldT else ""
                staleLen = if (!(own && keepShown && sameText)) old.length else 0
                it.copy(
                    side = side, fromLang = from, toLang = to, source = shownSource,
                    translation = old,
                    status = MsgStatus.TRANSLATING, online = false, error = null,
                    draft = (it.draft || (merged == null && !own)) && staleLen > 0,
                    paras = live?.let { l -> turn.paras(pieces, l.toList()) } ?: it.paras,
                )
            }

            // 流式翻译：译文逐字显示；每凑满一个分句就开始朗读（边译边读；用户还在说时先压着，见 speakOrHold）
            val chunker = SentenceChunker(to)
            var lastUi = 0L
            var tFirst = 0L
            val tMt = System.nanoTime()
            val onPartial: (String) -> Unit = { partial ->
                if (tFirst == 0L && partial.isNotBlank()) tFirst = System.nanoTime()
                val now = System.nanoTime() / 1_000_000
                val shown = turn.translation(partial)
                // 旧译文还比新译文长：整段的先不换（见上）；分了小段的每段自己换（见 translatePieces 的 onPiece）
                val stale = staleLen > 0 && shown.length < staleLen
                val l = live
                if ((!stale || l != null) && (partial.isEmpty() || now - lastUi >= PARTIAL_UI_MS)) {
                    lastUi = now
                    if (!stale) staleLen = 0
                    val ps = when {
                        l != null -> turn.paras(pieces, l.toList())
                        merged != null -> turn.paras(listOf(text), listOf(partial))
                        else -> null
                    }
                    updateMessage(id) {
                        it.copy(translation = if (stale) it.translation else shown, draft = stale && it.draft, faint = 0, paras = ps ?: it.paras)
                    }
                }
                chunker.push(partial).forEach { speakOrHold(id, it, from, to, side, gen) }
            }
            var viaOnline = false
            val outs = arrayOfNulls<String>(pieces.size)   // 离线翻好的每一段
            val onPiece: (Int, String, Boolean) -> Unit = { i, t, done ->
                if (done) outs[i] = t
                live?.let { l -> if (done || t.length >= l[i].length) l[i] = t }   // 新译文不比旧的短时再换，不先缩短再变长
            }
            val waits = MtWaits()
            val offlineRun: suspend ((String) -> Unit) -> String = { cb ->
                val tAsk = System.nanoTime()
                mtLock.withLock {
                    waits.lock = System.nanoTime() - tAsk
                    translatePieces(turn, pieces, from, to, cb, waits, onPiece, reuse).also {
                        // D-007E：硬切的一段，趁下一段还在说先把最后一句单独翻好（下一段拼接再截用）
                        // 半句会留给下一段接着翻（长段线 D-034L）就不用先翻（同一气泡里不再拼接再截）；另起气泡时 seamFor 照旧现翻
                        if (seg.forcedCut && !turn.wouldHoldTail(pieces)) runCatching { offline.prepareSeam(pieces.lastOrNull(), from, to) }
                    }
                }
            }
            // 联网翻译把已定稿部分当作上一句对话带上
            val onlineHistory = { history(from, to) + listOfNotNull(lead?.let { Turn(from, turn.committedSource, turn.committedTranslation) }) }
            // 停顿时已经提前翻好（或正在翻）这一句：接着用；对不上就作废、退回亲密语境
            val spec = specMt?.also { specMt = null }
            val useSpec = spec != null && merged == null && spec.text == text && spec.from == from && spec.to == to && !onlineActive() &&
                !(turn.endsOpen() && OpenTail.mark(pieces.lastOrNull().orEmpty(), from) != pieces.lastOrNull().orEmpty())   // 停在半句上：提前翻的是带句号的原文，按省略号重翻（D-027E）
            var specText: String? = null
            if (spec != null && useSpec) {
                synchronized(spec) {
                    spec.listener = onPartial
                    if (spec.partial.isNotEmpty()) onPartial(spec.partial)
                }
                specText = try { spec.job.await() } catch (e: Throwable) { rethrowIfStopped(e); null }
                if (specText == null) dropEarlyMtNow(spec)
            } else if (spec != null) {
                dropEarlyMtNow(spec)
            }
            val earlyMtUsed = specText != null
            if (specText != null && pieces.size == 1) turn.remember(pieces[0], turn.contextFor(pieces, 0), specText)
            val finalText: String = if (specText != null) specText else try {
                if (onlineActive()) {
                    // 联网优先，离线在后台同时跑：联网失败马上接上离线译文（见 OnlineFirst）
                    val r = OnlineFirst().run(
                        online = { cb -> online.translateStreaming(text, from, to, onlineHistory(), cb) },
                        offline = offlineRun,
                        onPartial = onPartial,
                        onSwitch = {
                            // 联网中途失败：已念出的收不回，清掉排队（压着没念的也清掉）、从头切句，改用离线译文
                            val spokeAny = synchronized(holdLock) {
                                hold?.takeIf { it.msgId == id }?.chunks?.clear()
                                speechStartedId == id
                            }
                            if (spokeAny) speaker.stopNow()
                            chunker.reset()
                            updateMessage(id) { it.copy(translation = turn.translation("")) }
                        },
                    )
                    viaOnline = r.viaOnline
                    r.error?.let { lastOnlineError = it.message; noticeOnlineFallback(it) }
                    r.text
                } else {
                    offlineRun(onPartial)
                }
            } catch (e: Throwable) {
                rethrowIfStopped(e)
                dropHold(id)
                saveMergedPending(merged)
                markFailed(id, e, tr("翻译失败，请再说一遍"))
                return
            }
            if (finalText.isBlank()) {
                dropHold(id)
                saveMergedPending(merged)
                updateMessage(id) { it.copy(status = MsgStatus.FAILED, error = tr("没有得到译文，请再说一遍")) }
                return
            }
            if (seg.langGen != langGen) {
                // 翻译的这会儿换了语言或清空了对话：不念、不存；没并句的气泡去掉，并进上一句的那个气泡保持原样
                dropHold(id)
                saveMergedPending(merged)
                if (merged == null) removeMessage(id) else updateMessage(id) { it.copy(status = MsgStatus.DONE) }
                runCatching { com.offlinetranslator.app.diag.DiagJournal.record("drop", mapOf("msg" to id, "why" to "lang", "at" to "mt")) }
                return
            }
            turn.openTranslation = finalText
            turn.openPieces = pieces
            turn.openOuts = when {
                specText != null -> listOf(finalText)
                viaOnline -> emptyList()
                else -> outs.filterNotNull()
            }
            val paras = turn.paras()
            val saved = Paragraphs.lines(Paragraphs.group(paras, from, to))   // 对话记录也分小段对应
            val fullSource = turn.source()
            val fullTranslation = turn.translation()
            if (seg.more.isEmpty()) synchronized(holdLock) { turns[id] = turn }
            // 一轮话并在一个气泡里时，耗时行以前只剩最后一段的；把每一段的“排队/识别/翻译/开口后出字”都留下（D-023L，
            // 用户 12-23 真机截图：大气泡里只看得到最后一句“排队 3.1s、边说边出没出字”，中间几段有没有边说边出看不出来）
            // R71：耗时行不管“显示每句耗时”开没开都算出来记进诊断记录，只有开着才显示
            val tEnd = System.nanoTime()
            val ds = draftStats[seg.epoch]
            val log = turnLog.getOrPut(id) { java.util.Collections.synchronizedList(ArrayList()) }
            if (turnLog.size > 16) turnLog.keys.filter { it != id }.sorted().dropLast(8).forEach { turnLog.remove(it) }
            log += "%.1f/%.1f/%.1f/%s".format((tStart - seg.queuedAt) / 1e9, (tAsr - tStart) / 1e9, (tEnd - tMt) / 1e9,
                if (ds == null) "?" else if (ds.firstMs >= 0) "%.1f".format(ds.firstMs / 1000.0) else "—")
            val line = timingLine(seg.queuedAt, tStart, tAsr, tMt, tFirst, tEnd, if (viaOnline) tr("联网") else offline.lastModel, earlyUsed, earlyMtUsed, byStop = seg.byStop, stopTailMs = seg.stopTailMs,
                waits = waits.takeIf { !viaOnline && !earlyMtUsed }, merged = seg.parts, pause = seg.pause, draft = draftNote(seg.epoch))
            val timingText = if (log.size > 1) line + "\n" + tr("这一轮共 %d 段，每段 排队/识别/翻译/开口后出字（秒）：").format(log.size) + synchronized(log) { log.joinToString(" · ") } else line
            val timing = if (settings.showTiming) timingText else null
            quietHint(seg)
            diagTurn(id, seg, side, from, to, heardRaw, fullSource, fullTranslation, timingText, if (viaOnline) "online" else offline.lastModel,
                mapOf("asrMs" to (tAsr - tStart) / 1_000_000, "mtMs" to (tEnd - tMt) / 1_000_000,
                    "firstMs" to (if (tFirst > 0) (tFirst - tMt) / 1_000_000 else null), "queueMs" to (tStart - seg.queuedAt) / 1_000_000,
                    "draftFirstMs" to ds?.firstMs?.takeIf { it >= 0 }, "draftTries" to ds?.tries, "draftMtFirstMs" to ds?.mtFirstMs?.takeIf { it >= 0 }, "draftFirstFromSpeechMs" to ds?.firstFromSpeechMs?.takeIf { it >= 0 },
                    "earlyAsr" to earlyUsed, "earlyMt" to earlyMtUsed, "merged" to seg.parts, "byStop" to seg.byStop, "pause" to seg.pause.toDouble(),
                    "asrModel" to asrModel, "draftAsrModel" to ds?.model,
                    // 开口不在这段里（一直没停顿、被切开的后面几段）：没有“开口到出字”，只有从切点算的 draftFirstMs
                    "draftCont" to ds?.let { it.speechT0 > 0 && it.speechT0 < it.t0 - DraftRules.SPEECH_START_SLACK_MS },
                    // 并进上一句时识别的是整轮窗口（heard 是整轮的字），windowSec = 实际送去识别的录音长度；没并时就是这一段
                    "asrScope" to (if (windowText != null) "window" else "segment"), "windowSec" to windowSec,
                    "pieces" to waits.log.toList(), "mtWaitMs" to waits.lock / 1_000_000,
                    "bubbleChars" to fullSource.length, "bubbleSegs" to turn.openCount))
            updateMessage(id) { it.copy(translation = fullTranslation, status = MsgStatus.DONE, online = viaOnline, timing = timing, draft = false, faint = 0, paras = paras) }
            // 译文里原样留着的外语词（如“すみません”）后台查词义，界面显示成“すみません（对不起）”（D-006H）
            lookUpGlosses(fullTranslation, from, to)
            chunker.flush(finalText).forEach { speakOrHold(id, it, from, to, side, gen) }
            // 朗读关掉时也留着并句的机会（D-015）
            if (seg.more.isEmpty()) holdForMerge(id, side, from, to, gen)
            // 这句的朗读还压着（可能马上被后半句合并）：对话记录等放行时再存，合并了就只存合并后的整句
            val held = synchronized(holdLock) {
                val h = hold
                if (h != null && h.msgId == id) {
                    h.pending = saved ?: (fullSource to fullTranslation)
                    true
                } else {
                    false
                }
            }
            if (!held) {
                val since = processEpoch
                scope.launch {
                    runCatching { historyStore.append(side, from, to, saved?.first ?: fullSource, saved?.second ?: fullTranslation, since = since) }
                }
            }
        } finally {
            _state.update { it.copy(busy = !segments.isEmpty) }
        }
    }

    /** 等提前识别的整轮结果；出错、被取消或语种对不上返回 null */
    private suspend fun awaitWindow(d: Deferred<String?>): String? =
        try { d.await() } catch (e: Throwable) { rethrowIfStopped(e); null }

    /** 并句后又不并了（整轮没听清）：把上一句的分句重新压回去，交给看门狗照常放行 */
    private fun restoreHold(m: Merge, side: Side, from: Lang, to: Lang) {
        synchronized(holdLock) {
            val h = Hold(m.id, side, from, to, speakGeneration).also { it.committed.addAll(m.committed); it.chunks.addAll(m.openChunks); it.pending = m.pending }
            if (hold == null) {
                hold = h
                holdSignal.trySend(Unit)
            } else {
                flushLocked(h)
            }
        }
    }

    /** 取来准备并句的上一句 [m] 最后没并：照“不能并”的样子放行（念出来、存记录）。[takenBy] 见 [flushLocked] */
    private fun letGo(m: Merge, side: Side, from: Lang, to: Lang, takenBy: Int) {
        synchronized(holdLock) {
            flushLocked(Hold(m.id, side, from, to, m.gen).also { it.committed.addAll(m.committed); it.chunks.addAll(m.openChunks); it.pending = m.pending }, takenBy)
        }
    }

    /** 上一条成功翻译的消息是哪种语言说的（自动模式判断语种的参考） */
    private fun lastSpeakerLang(): Lang? =
        _state.value.messages.lastOrNull { it.status == MsgStatus.DONE }?.fromLang

    /** 标为“没听清”，几秒后自动移除（期间被清空或状态改变则不处理） */
    private fun markUnclear(id: Long, seg: Segment? = null, heard: String? = null) {
        // 被当成“没听清”丢掉的段也记一行（4e3b1e7 真机诊断：这些段以前不进记录，查漏听时看不到）
        runCatching {
            com.offlinetranslator.app.diag.DiagJournal.record("unclear", mapOf("msg" to id, "heard" to heard,
                "audioSec" to seg?.let { (it.samples.size + it.more.sumOf { m -> m.size }) / 16000.0 },
                "audio" to seg?.let { if (settings.diagKeepAudio) com.offlinetranslator.app.diag.DiagJournal.saveClip("${System.currentTimeMillis()}-$id-unclear", it.samples, it.more) else null },
                "cuts" to seg?.let { org.json.JSONArray(it.cuts.map { c -> org.json.JSONObject(c.filterValues { v -> v != null }) }) }))
        }
        updateMessage(id) { it.copy(status = MsgStatus.UNCLEAR, source = "", translation = "", error = null) }
        scope.launch {
            delay(UNCLEAR_DISMISS_MS)
            _state.update { s -> s.copy(messages = s.messages.filterNot { it.id == id && it.status == MsgStatus.UNCLEAR }) }
        }
    }

    /**
     * 只有控制器整体关闭（release）时才让协程取消继续向上传；
     * 其他取消（例如联网翻译超时、朗读被打断抛出的取消异常）当作普通错误处理，处理循环不能因此停掉。
     */
    private fun rethrowIfStopped(e: Throwable) {
        if (e is CancellationException && !scope.isActive) throw e
    }

    private fun markFailed(id: Long, e: Throwable, fallback: String) {
        updateMessage(id) { it.dropTail().copy(status = MsgStatus.FAILED, error = friendly(e, fallback), attachedTo = null) }
        // R71：出错原因原样记进诊断记录（界面只显示温和的话，开发者要看真正的异常）
        com.offlinetranslator.app.diag.DiagJournal.record("fail", mapOf("msg" to id, "shown" to friendly(e, fallback),
            "error" to (e.javaClass.simpleName + ": " + (e.message ?: "")).take(500),
            "stack" to e.stackTrace.take(8).joinToString(" | ")))
    }

    /**
     * 声音太小的提示（D-029L，真机 12-23：外放视频录到的人声约 −57 dBFS，放大顶到上限信噪比也只有 9 dB，漏听、听错都从这来）：
     * 放大已经顶到上限，连着 [QUIET_SEGS] 段都这样就提示一次；每次开始收音最多提示一次。
     */
    private var quietSegs = 0
    private var quietHinted = false
    private fun quietHint(seg: Segment) {
        val boost = capture?.inputBoost ?: return
        // D-031L：只看放大倍数顶没顶到上限，不再要求“估出的信噪比低于 10”——停顿不放大的录音上信噪比会虚高 20 dB，
        // 真机第二次测试倍数全程顶格，却到 13 分半才凑齐三段，那时已经漏了三成多
        quietSegs = if (boost >= QUIET_BOOST) quietSegs + 1 else 0
        if (quietSegs >= QUIET_SEGS && !quietHinted) {
            quietHinted = true
            notice(tr("声音太小，容易漏听、听错：请把手机靠近声音，或把音量调大"))
        }
    }

    /** R71：一句话处理完，记进诊断记录（方向、识别原文、最终原文/译文、耗时、模型、档位），开着“附带录音”时存这段录音 */
    /** 草稿每次上屏记一行（R71 第三批）：stage=asr 识别完上屏（n=送去识别的采样数），stage=mt 译文翻完（n=这次翻的字数） */
    private fun diagDraft(stage: String, epoch: Int, n: Int, d: Draft, t0: Long) = runCatching {
        val (tl, _) = synchronized(d) { d.live.translation() }
        com.offlinetranslator.app.diag.DiagJournal.record("draft", mapOf("stage" to stage, "epoch" to epoch, "n" to n,
            "srcLen" to draftSource(d).length, "dstLen" to tl.length,
            // R115：每一拍草稿的文字本身（以前只有长度，看不出草稿和定稿差在哪）
            "src" to draftSource(d).takeLast(400), "latest" to synchronized(d) { d.live.latest }.takeLast(400), "dst" to tl.takeLast(400), "ms" to (System.nanoTime() - t0) / 1_000_000,
            "sinceStartMs" to draftStats[epoch]?.let { System.nanoTime() / 1_000_000 - it.t0 }))
    }

    private fun diagTurn(
        id: Long, seg: Segment, side: Side, from: Lang, to: Lang, heard: String, src: String, dst: String,
        timing: String, model: String?, extra: Map<String, Any?>,
    ) = runCatching {
        if (processEpoch != historyStore.epoch) return@runCatching   // 处理途中整个清除过：不写回去
        val clip = if (settings.diagKeepAudio) com.offlinetranslator.app.diag.DiagJournal.saveClip("${System.currentTimeMillis()}-$id", seg.samples, seg.more) else null
        com.offlinetranslator.app.diag.DiagJournal.record("turn", mapOf(
            "msg" to id, "side" to side.name, "from" to from.code, "to" to to.code, "auto" to (seg.side == null),
            "tier" to settings.qualityTier.name, "heard" to heard, "src" to src, "dst" to dst,
            "timing" to timing, "model" to model, "audio" to clip,
            "audioSec" to (seg.samples.size + seg.more.sumOf { it.size }) / 16000.0,
            // gainNow 是写这行那一刻的倍数（旧字段 gain）；这段录音实际用的倍数看 cuts 里每段的 gainMin/gainMed/gainMax
            "gainNow" to (capture?.inputGain ?: 1f), "snrAfterGain" to AudioSnr.estimate(seg.samples),
            "cuts" to org.json.JSONArray(seg.cuts.map { org.json.JSONObject(it.filterValues { v -> v != null }) }),
            "cut" to seg.cuts.lastOrNull()?.get("cut"),
        ) + extra.mapValues { (_, v) -> if (v is List<*>) org.json.JSONArray(v.map { x -> if (x is List<*>) org.json.JSONArray(x) else x }) else v })
    }

    /** 只把我们自己写的、给用户看的说明（IOException 的中文提示）透出，其他技术报错换成温和的话 */
    private fun friendly(e: Throwable, fallback: String): String {
        val msg = e.message
        // 认“自家说明”交给界面语言那边判断：原来只看有没有中日韩字，英、越、泰、老挝界面下自家说明认不出，全变成笼统的话
        return if (e is IOException && !msg.isNullOrBlank() && com.offlinetranslator.app.i18n.L10n.looksFriendly(msg)) msg else fallback
    }

    /**
     * 一轮话未定稿部分按段翻（D-015 M4）：逐段翻、逐段显示（[onPartial] 收到的是未定稿部分到目前为止的整段译文，只会变长）。
     * 每段带前 [TurnWindow.CONTEXT_PIECES] 段原文当上文；上文不够两段时再带最近几句对话（原来的上文规则）。
     */
    private suspend fun translatePieces(turn: TurnWindow, pieces: List<String>, from: Lang, to: Lang, onPartial: (String) -> Unit,
                                        waits: MtWaits? = null, onPiece: (Int, String, Boolean) -> Unit = { _, _, _ -> }, reuse: Reuse? = null): String {
        fun joined(parts: List<String>) = parts.fold("") { acc, t -> TurnWindow.joinTranslation(acc, t, to) }
        val outs = ArrayList<String>()
        waits?.pieces = pieces.size
        for (i in pieces.indices) {
            if (i > 0) serveMtGuests()   // 两小段之间：先把等着的草稿译文翻掉（调用方都占着 mtLock）
            val piece = pieces[i]
            val ctx = turn.contextFor(pieces, i)
            // 最后一片停在半句上：原文末尾换成省略号再翻，不让模型自己补完（D-027E，[OpenTail]）；缓存另记一份，不沿用草稿译文
            val openEnd = i == pieces.lastIndex && turn.endsOpen()
            val src = if (openEnd) OpenTail.mark(piece, from) else piece
            val key = if (src != piece) piece + OPEN_KEY else piece
            val hit = turn.cached(key, ctx)
            if (hit == null && waits != null) waits.fresh++
            val tp = System.nanoTime()
            val r = reuse?.takeIf { it.idx == i && hit == null && src == piece }
            val t = hit ?: if (r != null) {
                // 草稿里已经显示、原文没变的小半句沿用原译文，只翻后面新说的和识别改了的（前面那几句当上文带上）
                val head = joined(r.keptTr)
                if (r.rest.isBlank()) head else {
                    val hist = if (ctx.size >= TurnWindow.CONTEXT_PIECES) emptyList() else history(from, to)
                    val rest = offline.translateStreaming(r.rest, from, to, hist, lead = (ctx + r.keptSrc).joinToString("\n")) { p ->
                        val now = TurnWindow.joinTranslation(head, p, to)
                        onPiece(i, now, false)
                        onPartial(joined(outs + now))
                    }
                    if (waits != null && !waits.taken) { waits.load = offline.lastLoadNs; waits.judge = offline.lastJudgeNs; waits.taken = true }
                    if (rest.isBlank()) "" else TurnWindow.joinTranslation(head, rest, to)
                }
            } else run {
                val hist = if (ctx.size >= TurnWindow.CONTEXT_PIECES) emptyList() else history(from, to)
                offline.translateStreaming(src, from, to, hist, lead = ctx.joinToString("\n").ifEmpty { null }, seam = turn.seamFor(pieces, i)) { p0 ->
                    val p = if (src != piece) OpenTail.unmark(p0) else p0
                    onPiece(i, p, false)
                    onPartial(joined(outs + p))
                }.let { if (src != piece) OpenTail.unmark(it) else it }.also {
                    // 第一段真正翻的：记下它等加载、判断语境的时间（首字出在它身上）
                    if (waits != null && !waits.taken) { waits.load = offline.lastLoadNs; waits.judge = offline.lastJudgeNs; waits.taken = true }
                }
            }
            if (hit == null && t.isNotBlank()) turn.remember(key, ctx, t)
            // D-008E 验收用：上一段留下的半句接上这一段开头整句翻好了，记下半句原来的译文和整句新译文（替换前后比）
            if (turn.tailJoined(i)) runCatching {
                com.offlinetranslator.app.diag.DiagJournal.record("carry", mapOf("src" to turn.carrySource, "old" to turn.carryOut,
                    "piece" to piece, "new" to t, "model" to (if (hit == null) offline.lastModel else "cache")))
            }
            waits?.log?.add(listOf(piece.length, if (hit == null) offline.lastModel else null, (System.nanoTime() - tp) / 1_000_000, hit != null))
            outs.add(t)
            onPiece(i, t, true)
            onPartial(joined(outs))
        }
        return joined(outs)
    }

    /** 定稿时沿用草稿译文的计划：第 [idx] 片开头 [keptSrc] 这几个小半句用草稿译文 [keptTr]，只翻 [rest] */
    private class Reuse(val idx: Int, val keptSrc: List<String>, val keptTr: List<String>, val rest: String)

    /**
     * D-001D 跳动修法二（用户 12-26“说完一段段落跳动都太影响用户使用了”）：模拟器逐下记录里，中文译文跳动的大头是
     * 准确版把措辞不同但意思一样的草稿译文整段换掉。草稿已经把这一整句一次翻过、原文一字没变（不计标点）时，沿用屏幕上的译文。
     * 只沿用前几个小半句、后面另翻再拼的做法盲评明显更差（见 planReuse），不用。
     * 只在标准档、没开亲密语境、没联网时用：这时草稿和准确版走的是同一类快模型；高质量档、亲密语境的准确版用的模型更好，整段重翻。
     * 接着上一段半句、硬切切口重翻的那片不沿用（开头和草稿看到的不是同一段录音）。
     */
    private fun reusePlan(epoch: Int, turn: TurnWindow, pieces: List<String>, from: Lang, to: Lang): Reuse? {
        if (pieces.isEmpty()) return null
        if (!mayReuse()) return reuseSkip("final", "off tier=${settings.qualityTier} adult=${AdultContext.mode} online=${onlineActive()}")
        val fin = synchronized(specLock) { pendingTails[epoch]?.takeIf { it.from == from }?.finish } ?: return reuseSkip("final", "noDraft")
        val i = pieces.lastIndex
        if (turn.tailJoined(i) || turn.seamFor(pieces, i) != null) return reuseSkip("final", "seam")
        return planReuse(fin, i, pieces[i], from, to, "final")
    }

    /** 没沿用草稿译文的原因记进诊断（模拟器时间线测试打出来，查跳动用） */
    private fun reuseSkip(at: String, why: String, clauses: Int = 0): Reuse? {
        runCatching { com.offlinetranslator.app.diag.DiagJournal.record("reuse_skip", mapOf("at" to at, "why" to why, "clauses" to clauses)) }
        return null
    }

    private fun mayReuse(): Boolean = REUSE_DRAFT_CLAUSES && settings.qualityTier == QualityTier.STANDARD && !AdultContext.mode && !onlineActive()

    private fun planReuse(fin: (String) -> List<Pair<String, String?>>, i: Int, text: String, from: Lang, to: Lang, at: String): Reuse? {
        val plan = runCatching { fin(text) }.getOrNull() ?: return reuseSkip(at, "error")
        val kept = plan.takeWhile { it.second != null }
        if (kept.isEmpty()) return reuseSkip(at, "changed", plan.size)
        // 只沿用“草稿把这整句一次翻过、原文一字没变、准确版也用同一个快模型”的：12-26 盲评（英 322 / 中 204 条译文不同的句子），
        // 前几个小半句各翻各的再拼起来，比整句一起翻差很多（整句好 166/127、拼的好 53/20，让人误解 24/11 → 43/30 条），整句意思第一，不拼
        if (kept.size != 1 || plan.size != 1) return reuseSkip(at, "notWhole", plan.size)
        if (!offline.finalUsesDraftModel(text, from, to)) return reuseSkip(at, "model")
        val rest = plan.drop(kept.size).fold("") { a, c -> SpeechHold.join(a, c.first, from) }
        runCatching {
            com.offlinetranslator.app.diag.DiagJournal.record("reuse", mapOf("at" to at, "kept" to kept.size, "clauses" to plan.size, "restLen" to rest.length, "to" to to.code))
        }
        return Reuse(i, kept.map { it.first }, kept.map { it.second!! }, rest)
    }

    /**
     * 译文里原样留下没翻的外语词：单独翻一遍查词义，记进 [ForeignGloss]，界面显示时加括号（D-006H，用户 12-22
     * “有些词没翻译，这样固然好但我希望在后面加个（翻译）”）。不进对话上文、不改亲密语境（走 [translateDetached]）；
     * 同一个词只查一次。查词排在后面的句子之后也没关系，查到界面会自己补上。
     */
    private fun lookUpGlosses(translation: String, from: Lang, to: Lang) {
        val miss = ForeignGloss.missing(translation, from, to)
        if (miss.isEmpty()) return
        scope.launch(Dispatchers.Default) {
            for (w in miss) {
                val g = try { translateDetached(w, from, to) {} } catch (e: Throwable) { rethrowIfStopped(e); null } ?: continue
                ForeignGloss.remember(w, from, to, g)
            }
        }
    }

    /** 最近几句对话当上文。只要现在这两种语言之间的（R96）：换过语言后，前一对语言的话会被当成这一对的原文塞进提示词 */
    private fun history(from: Lang, to: Lang): List<Turn> = _state.value.messages
        .filter { it.status == MsgStatus.DONE && ControlRules.samePair(it.fromLang, it.toLang, from, to) }
        .takeLast(6)
        .map { asTurn(it, System.currentTimeMillis()) }

    /** 当前文用；[now] = 要翻的那句是什么时候说的 */
    private fun asTurn(m: Message, now: Long) = Turn(m.fromLang, m.source, m.translation, fresh = m.at > 0 && now - m.at in 0..CONTEXT_FRESH_MS)

    // ---- 双机对话（R105）：另一台手机上识别翻译好的句子，在这里照样显示 ----
    private val remoteIds = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val remoteDone = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Long, Boolean>())

    /** 这条是不是从另一台手机传来的（双机对话时不再传回去） */
    fun isRemote(id: Long): Boolean = remoteIds.containsValue(id)

    /**
     * 另一台手机传来的一句：[key] 相同就原地更新（边说边出），定下来（[done]）后按朗读开关念一次译文。
     * 不走本机识别翻译、不占模型，只是显示。
     */
    fun upsertRemote(key: String, side: Side, from: Lang, to: Lang, source: String, translation: String, done: Boolean) {
        if (source.isBlank() && translation.isBlank()) return
        val status = if (done) MsgStatus.DONE else MsgStatus.TRANSLATING
        val known = remoteIds[key]
        val id = known ?: ids.getAndIncrement().also { remoteIds[key] = it }
        if (known == null || _state.value.messages.none { it.id == id }) {
            addMessage(Message(id, side, from, to, source = source, translation = translation, status = status))
        } else {
            updateMessage(id) { it.copy(source = source, translation = translation, status = status) }
        }
        if (done && translation.isNotBlank() && remoteDone.add(id)) {
            // 双机对话里对方手机传来的定稿：也存进这台的对话记录（和本机说的一样，可在记录里翻看、导出、删除）
            val since = historyStore.epoch
            saveHistory { historyStore.append(side, from, to, source, translation, since = since) }
            if (speakAllowed()) speak(translation, to, side)
        }
    }

    /** 另一台手机删了这句（没听清自动消失等）：这边也去掉 */
    fun removeRemote(key: String) {
        val id = remoteIds.remove(key) ?: return
        remoteDone.remove(id)
        removeMessage(id)
    }

    /** 另一台手机清空了对话、或双机对话结束：去掉所有传来的、还没定下来的句子（定下来的留着，记录里也有） */
    fun clearRemote(keepDone: Boolean = false) {
        val gone = remoteIds.values.toHashSet()
        val drop = if (keepDone) gone.filterNot { it in remoteDone }.toHashSet() else gone
        remoteIds.entries.removeIf { it.value in drop }
        remoteDone.removeAll(drop)
        _state.update { s -> s.copy(messages = s.messages.filterNot { it.id in drop }) }
    }

    private fun addMessage(m0: Message) {
        val m = if (m0.at > 0) m0 else m0.copy(at = System.currentTimeMillis())
        _state.update { it.copy(messages = (it.messages + m).takeLast(200)) }
    }
    private fun removeMessage(id: Long) = _state.update { s -> s.copy(messages = s.messages.filterNot { it.id == id }) }
    private fun updateMessage(id: Long, f: (Message) -> Message) =
        _state.update { s -> s.copy(messages = s.messages.map { if (it.id == id) f(it) else it }) }

    private fun notice(text: String) = _state.update { it.copy(notice = text) }

    /** 最近一次联网翻译失败的原因（设置页/排查用） */
    @Volatile var lastOnlineError: String? = null
        private set
    private var lastFallbackNoticeAt = 0L

    /**
     * 联网失败已无感换成离线：不每句都弹提示（打扰对话），同类提示 1 分钟最多一次；
     * 额度用完、密钥不对这类要用户知道的，说清原因。
     */
    private fun noticeOnlineFallback(e: Throwable) {
        com.offlinetranslator.app.diag.DiagJournal.record("online_fail", mapOf("error" to (e.javaClass.simpleName + ": " + e.message.orEmpty()).take(300)))
        val now = System.currentTimeMillis()
        if (now - lastFallbackNoticeAt < 60_000) return
        lastFallbackNoticeAt = now
        val msg = e.message.orEmpty()
        notice(
            when {
                // 出错说明已按界面语言写（R57），所以按同一句译文来认，不认中文关键字
                tr("免费额度暂时用完了（每分钟/每天有上限），稍后自动恢复") in msg -> tr("联网免费额度暂时用完，先用离线翻译")
                tr("密钥不对，请到设置里检查") in msg || tr("密钥没有权限（可能没开通这个模型）") in msg ->
                    tr("联网密钥有问题，先用离线翻译（设置里可测试连接）")
                e is com.offlinetranslator.app.mt.OnlineGuard.RefusedException ||
                    e is com.offlinetranslator.app.mt.GeminiApi.BlockedException || tr("请求被拒绝") in msg ->
                    tr("联网模型不肯翻这句，已用离线翻译")
                else -> tr("联网慢或不通，已用离线翻译")
            }
        )
    }

    suspend fun testOnline(): String = online.test()

    private val onlineVoiceForTest = OnlineVoice(settings, appContext)

    /** 设置页“测试朗读”：用联网音色念一句中文，返回出错原因（null = 成功） */
    suspend fun testOnlineVoice(): String? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        if (!Network.isOnline(appContext)) tr("手机现在没网") else onlineVoiceForTest.test(Lang.ZH)
    }

    /** 供自动化测试使用：跳过麦克风，直接把一句录音送进“识别→翻译→朗读”流程 */
    /** side 传 null 表示按自动模式处理（自动判断是谁在说） */
    fun submitAudio(side: Side?, samples: FloatArray) = enqueue(side, samples)

    /** 供自动化测试使用：模拟“停顿到一半先切出的一段”（停顿时提前识别和翻译），之后再用 [submitAudio] 送正式那段 */
    fun submitEarlyAudio(side: Side?, samples: FloatArray) = onEarlySegment(side, samples)

    /** 供自动化测试使用：和收音切出一段话走同一条路（[submitAudio] 不算“切出一段”，草稿编号不变） */
    fun submitSpokenAudio(side: Side?, samples: FloatArray) = onSegment(side, samples)

    /** 供自动化测试使用：模拟“话还没停，目前为止的录音”（边说边出草稿，R68） */
    fun submitDraftAudio(side: Side?, samples: FloatArray) = onDraftAudio(side, samples)

    /** 供自动化测试使用：空闲时识别一段录音用多少毫秒（判断这台机器快慢的参照） */
    fun benchRecognizeMs(side: Side, samples: FloatArray): Long {
        // 草稿那份识别器也先加载好（App 里打开对话页时 warmUp 已经做了；测试直接开讲，不先加载第一句草稿要多等一次加载）
        runCatching { recognizer.recognizeDraft(langOf(side), samples) }
        val t = System.nanoTime()
        recognizer.recognize(langOf(side), samples)
        return (System.nanoTime() - t) / 1_000_000
    }

    /** 供自动化截图使用：直接显示一组示例对话 */
    fun showDemoMessages(list: List<Message>) = _state.update { it.copy(messages = list) }

    /** 整机测试用：放掉已加载的翻译模型（下次翻译时照常重新加载），给只测识别的测试腾内存（模拟器只有 6 GB） */
    internal fun releaseTranslators() = offline.release()

    fun release() {
        stopListening()
        earRoute.unwatch()
        capture?.release()
        recognizer.release()
        offline.release()
        speaker.release()
        tagger.release()
    }
}
