package com.offlinetranslator.app.tts

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.model.ModelPack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 解压后的英文发音词典文件名（词典内容变了就改版本号） */

/**
 * 朗读：英/日/越用 Supertonic 3、中文用 Piper 小雅（sherpa-onnx 离线模型）边生成边播放；
 * 离线模型未下载、加载失败时，改用手机系统自带的朗读引擎。
 * 泰语默认用系统朗读；手机没有泰语语音、且下载了可选的 MMS 泰语模型（[ModelCatalog.TTS_TH_MMS]）时改用该模型。
 *
 * 两种用法：
 * - [speak]：念一整段，挂起到念完（原有接口）；
 * - [enqueue]：边译边读，把切好的分句依次放进播放队列，立即返回；[stopNow] 立即停止并清空（用于插话），
 *   [isSpeaking] 表示队列是否在念或还有待念的句子。
 */
class Speaker(
    private val context: Context,
    private val models: ModelManager,
    private val threads: () -> Int,
    /** 联网朗读（中英文用小米 MiMo 在线音色）；null 或没开、没网、出错时照旧离线 */
    private val onlineVoice: OnlineVoice? = null,
    /** M7：念某种语言时用的性别（""=原来的声音，"m"/"f"），见 [TtsVoice]；轮到念时再取，改设置马上生效 */
    private val voiceGender: (Lang) -> String = { "" },
) {
    private val engines = HashMap<String, Voice>()
    /** 加载失败的离线模型包（文件损坏等）：本次运行内改用系统朗读，不再反复尝试；重新下载后可再试 */
    private val brokenPacks = java.util.Collections.synchronizedMap(HashMap<String, Long>())
    @Volatile private var stopRequested = false
    @Volatile private var track: AudioTrack? = null
    /** 离线朗读模型同一时间只合成一句（正式朗读、提前合成、释放模型都在这把锁里；拿着它时不调 [engineFor]） */
    private val genLock = ReentrantLock()

    /**
     * 停顿时提前合成（R29，D-007）：对话这边已经提前翻好一句时（停顿还没判定完），先把译文第一段的声音合成好放在这里；
     * 正式朗读的第一段文字、语言、语速、模型都一样就直接播这份，不一样就扔掉。只留最近一份。
     * 用的是同一个模型、同样的参数、同一段文字，只是提前合成，念出来的内容不变。
     */
    private class Prefetch(val key: String) {
        val chunks = LinkedBlockingQueue<FloatArray>()
        val done = CountDownLatch(1)
        @Volatile var cancelled = false
        @Volatile var generated = 0L
    }
    @Volatile private var prefetched: Prefetch? = null
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 最近一句离线朗读：从开始念到第一批声音可以播放用了多久（毫秒）、是否用了提前合成的声音（测试和每句耗时用） */
    @Volatile var lastFirstAudioMs: Long = -1
        private set
    @Volatile var lastUsedPrefetch: Boolean = false
        private set
    /** 一共用上了几次提前合成的声音 */
    @Volatile var prefetchHits: Int = 0
        private set

    private var systemTts: TextToSpeech? = null
    private val systemReady = CompletableDeferred<Boolean>()
    /** 系统朗读当前设置的语言，避免每句都 setLanguage */
    @Volatile private var systemLocale: Locale? = null
    /**
     * 手机系统朗读没有语音的语言（与是否改用离线模型无关，只反映系统本身）。
     * 用来决定泰语是否改用可选的 MMS 离线模型；与 [missingSystemVoices] 分开，避免两者互相依赖来回切换。
     */
    @Volatile private var systemLacking: Set<Lang> = emptySet()

    // ---- 播放队列 ----
    private data class QueueItem(
        val text: String, val lang: Lang, val speed: Float, val generation: Int,
        /** 轮到念的时候再算语速（耳机同传：用户中途换了语速，排着的也马上按新的念） */
        val speedOf: (() -> Float)? = null,
        /** 去掉头尾空白（耳机同传，见 [SilenceTrim]） */
        val trim: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<QueueItem>(Channel.UNLIMITED)
    private val queueLock = Any()
    @Volatile private var generation = 0

    /**
     * 朗读声的时间轴（J1，D-015）：离线模型、联网朗读写进喇叭的每批声音都记一份，收音那边拿来消回声。
     * 系统朗读引擎拿不到声音数据，念的时候 [systemSpeaking] 为 true（收音照旧暂停）。
     */
    val echo = com.offlinetranslator.app.audio.EchoReference()
    private val _systemSpeaking = MutableStateFlow(false)
    val systemSpeaking: StateFlow<Boolean> = _systemSpeaking.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    /** 播放队列正在念，或还有排队待念的句子 */
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _missingSystemVoices = MutableStateFlow<Set<Lang>>(emptySet())
    /**
     * 需要系统朗读、但手机上没有可用语音的语言（例如没装中文/泰语语音包，或根本没有朗读引擎）。
     * 界面可据此提示用户去系统“文字转语音”设置里下载语音包；这些语言的句子会被跳过，不会崩溃。
     */
    val missingSystemVoices: StateFlow<Set<Lang>> = _missingSystemVoices.asStateFlow()

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** 播放队列里朗读失败的原因（给界面提示用） */
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    init {
        systemTts = TextToSpeech(context) { status ->
            systemReady.complete(status == TextToSpeech.SUCCESS)
            scope.launch { refreshSystemVoices() }
        }
        scope.launch {
            for (item in queue) playQueued(item)
        }
    }

    /** 该语言当前是否走系统朗读（没有离线朗读模型、模型未下载或加载失败） */
    fun usesSystemVoice(lang: Lang): Boolean = !hasOfflineVoice(lang)

    /** 重新检查需要系统朗读的语言是否都有语音（用户装完语音包、下载完模型回到 App 时可调用） */
    suspend fun refreshSystemVoices(): Set<Lang> {
        systemLacking = Lang.entries.filter { !systemSupports(it) }.toSet()
        val missing = Lang.entries.filter { usesSystemVoice(it) && it in systemLacking }.toSet()
        _missingSystemVoices.value = missing
        return missing
    }

    /**
     * 把一句加入播放队列，按加入顺序依次念，立即返回。
     * 中/英/日/越走离线模型（未下载或加载失败时退回系统朗读）；泰语走系统朗读（手机没有泰语语音时见 [offlinePackFor]）。
     */
    fun enqueue(text: String, lang: Lang, speed: Float = 1.0f) {
        if (text.isBlank()) return
        _isSpeaking.value = true
        queue.trySend(QueueItem(text, lang, speed, generation))
    }

    /** 耳机同传：语速轮到念时再算（[speedOf]），念的声音去掉头尾空白 */
    fun enqueueEar(text: String, lang: Lang, speedOf: () -> Float) = enqueuePaced(text, lang, trim = true, speedOf = speedOf)

    /** 语速轮到念时再算（[speedOf]：用户中途改了语速，排着的也马上按新的念）；[trim] 去掉头尾空白 */
    fun enqueuePaced(text: String, lang: Lang, trim: Boolean = false, speedOf: () -> Float) {
        if (text.isBlank()) return
        _isSpeaking.value = true
        queue.trySend(QueueItem(text, lang, 1.0f, generation, speedOf, trim))
    }

    /** 这一句念的时候去不去头尾空白（念的队列一次只念一句） */
    @Volatile private var trimSilence = false

    /**
     * 提前把这一段合成好（见 [Prefetch]）。走联网朗读或系统朗读的语言不做；正在念别的句子时不做（不和它抢）。
     * 立即返回，在后台合成。
     */
    fun prefetch(text: String, lang: Lang, speed: Float = 1.0f) {
        if (text.isBlank() || onlineVoice?.canSpeak(lang) == true) return
        val pack = offlinePackFor(lang) ?: return
        val key = prefetchKey(text, lang, speed, pack)
        if (prefetched?.key == key) return
        cancelPrefetch()
        val p = Prefetch(key)
        prefetched = p
        prefetchScope.launch {
            try {
                val tts = runCatching { engineFor(pack) }.getOrNull()
                if (tts == null || p.cancelled || !genLock.tryLock()) {
                    p.cancelled = true
                    return@launch
                }
                try {
                    if (p.cancelled) return@launch
                    val callback = AudioChunkCallback { samples ->
                        if (p.cancelled) false else {
                            p.chunks.put(samples)
                            p.generated += samples.size
                            true
                        }
                    }
                    if (engines[pack.id] === tts) tts.generate(spoken(text, lang), generationConfig(pack, lang, speed), callback)
                } finally {
                    genLock.unlock()
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                p.cancelled = true
                android.util.Log.w("Speaker", "提前合成失败（正式朗读时照常合成）", e)
            } finally {
                p.chunks.put(PREFETCH_END)
                p.done.countDown()
            }
        }
    }

    /** 扔掉提前合成的声音（译文作废、打断朗读时） */
    fun cancelPrefetch() {
        prefetched?.let { it.cancelled = true }
        prefetched = null
    }

    private fun prefetchKey(text: String, lang: Lang, speed: Float, pack: ModelPack) = "${pack.id}|${lang.code}|$speed|$text"

    /** 取走和这一段完全一样、没出错的提前合成 */
    private fun takePrefetch(text: String, lang: Lang, speed: Float, pack: ModelPack): Prefetch? {
        val p = prefetched ?: return null
        if (p.key != prefetchKey(text, lang, speed, pack)) return null
        prefetched = null
        return p.takeUnless { it.cancelled }
    }

    /** 立即停止正在念的句子并清空队列（任何一方开口时调用） */
    fun stopNow() {
        cancelPrefetch()
        synchronized(queueLock) {
            generation++
            stopRequested = true
        }
        while (queue.tryReceive().isSuccess) { /* 清空排队 */ }
        stopOutput()
        _isSpeaking.value = false
        dropFocus()
    }

    // ---- 音频焦点（审查 U3，R43 的 K3）：念的时候让音乐/导航压低音量，来电或别的 App 抢走焦点时马上停，通话中不念 ----
    private val audioManager by lazy { runCatching { context.getSystemService(android.media.AudioManager::class.java) }.getOrNull() }
    @Volatile private var hasFocus = false
    private val focusRequest by lazy {
        android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            .setOnAudioFocusChangeListener(
                { change ->
                    if (change == android.media.AudioManager.AUDIOFOCUS_LOSS || change == android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stopNow()
                },
                android.os.Handler(android.os.Looper.getMainLooper()),
            )
            .build()
    }

    /** 念之前申请焦点；返回 false 表示正在通话/响铃且系统不给焦点，这一句不念 */
    private fun gainFocus(): Boolean {
        val am = audioManager ?: return true
        if (hasFocus) return true
        val granted = runCatching { am.requestAudioFocus(focusRequest) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED }.getOrDefault(true)
        hasFocus = granted
        if (granted) return true
        val mode = runCatching { am.mode }.getOrDefault(android.media.AudioManager.MODE_NORMAL)
        return mode != android.media.AudioManager.MODE_IN_CALL && mode != android.media.AudioManager.MODE_RINGTONE
    }

    private fun dropFocus() {
        if (!hasFocus) return
        hasFocus = false
        runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) }
    }

    private suspend fun playQueued(item: QueueItem) {
        try {
            synchronized(queueLock) {
                if (item.generation != generation) return
                stopRequested = false
            }
            _isSpeaking.value = true
            if (!gainFocus()) return
            trimSilence = item.trim
            speakAny(item.text, item.lang, item.speedOf?.let { f -> runCatching { f() }.getOrNull() } ?: item.speed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _errors.tryEmit(e.message ?: tr("朗读失败，下一句会接着念；总是失败可到设置 → 朗读里换个声音或重新下载朗读模型"))
        } finally {
            if (queue.isEmpty) { _isSpeaking.value = false; dropFocus() }
        }
    }

    /** 系统朗读是否支持该语言（用于提示用户去下载系统语音包） */
    suspend fun systemSupports(lang: Lang): Boolean {
        if (!systemReady.await()) return false
        val r = systemTts?.isLanguageAvailable(lang.locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
        return r >= TextToSpeech.LANG_AVAILABLE
    }

    fun hasOfflineVoice(lang: Lang): Boolean = offlinePackFor(lang) != null

    /**
     * 该语言当前要用的离线朗读模型包，null 表示用系统朗读：
     * - 有主模型（[ModelCatalog.ttsPackFor]）且已下载、没有加载失败过 → 主模型；
     * - 英语、越南语：主模型不能用、但装着 Supertonic → Supertonic；
     * - 泰语：系统没有泰语语音、且已下载可选的 MMS 泰语模型 → MMS；否则系统朗读。
     */
    private fun offlinePackFor(lang: Lang): ModelPack? {
        if (lang == Lang.TH) {
            // 填了“我的性别=男”、念给对方听、并且下载了可选的泰语男声包 → 男声；否则照旧女声
            val male = ModelCatalog.TTS_TH_M
            if (TtsVoice.thaiUsesMale(genderOf(lang), models.isInstalled(male) && !isBroken(male))) return male
        }
        ModelCatalog.ttsPackFor(lang)?.let { pack ->
            if (models.isInstalled(pack) && !isBroken(pack)) return pack
        }
        if (lang == Lang.EN || lang == Lang.VI) {
            // 英语、越南语的新包（nano-edge、VietTiny）还没下载或加载不了：老用户手里的 Supertonic 照样能念，不退回系统朗读
            val old = ModelCatalog.TTS_SUPERTONIC
            if (models.isInstalled(old) && !isBroken(old)) return old
        }
        if (lang == Lang.TH && lang in systemLacking) {
            val mms = ModelCatalog.TTS_TH_MMS
            if (models.isInstalled(mms) && !isBroken(mms)) return mms
        }
        return null
    }

    private fun genderOf(lang: Lang): String = runCatching { voiceGender(lang) }.getOrDefault("")

    /** 加载失败过的模型包：若之后重新下载过（.done 时间变了），允许再试一次 */
    private fun isBroken(pack: ModelPack): Boolean {
        val failedAt = brokenPacks[pack.id] ?: return false
        val installedAt = java.io.File(models.dirOf(pack), ".done").lastModified()
        if (installedAt > failedAt) { brokenPacks.remove(pack.id); return false }
        return true
    }

    suspend fun speak(text: String, lang: Lang, speed: Float) {
        if (text.isBlank()) return
        stopRequested = false
        speakAny(text, lang, speed)
    }

    /** 有离线模型就用离线模型；模型加载失败时记下并当场改用系统朗读，不让这句话丢掉 */
    private suspend fun speakAny(text: String, lang: Lang, speed: Float) {
        onlineVoice?.takeIf { it.canSpeak(lang) }?.let { v ->
            // 规定时间内没出声或出错就当这句没念，往下改用离线朗读（同一句不会念两遍：出过声就算念了）
            val spoke = withContext(Dispatchers.IO) {
                v.speak(text, lang, speed, stopped = { stopRequested }, echo = echo) { track = it }
            }
            if (spoke || stopRequested) return
        }
        if (speakOfflineOrNull(text, lang, speed)) return
        try {
            _systemSpeaking.value = true
            try { speakSystem(text, lang, speed) } finally { _systemSpeaking.value = false }
        } catch (e: IOException) {
            // 系统刚发现没有该语言的语音（例如泰语）：若因此可以改用离线模型（MMS 泰语），这句当场改用它念
            if (stopRequested || !speakOfflineOrNull(text, lang, speed)) throw e
        }
    }

    /** 用离线模型念；没有可用的离线模型或加载失败时返回 false（由调用方改用系统朗读） */
    private suspend fun speakOfflineOrNull(text: String, lang: Lang, speed: Float): Boolean {
        val pack = offlinePackFor(lang) ?: return false
        val engine = try {
            withContext(Dispatchers.Default) { engineFor(pack) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // OfflineTts 构造失败抛 IllegalArgumentException；文件缺失抛 IOException；内存不足可能是 OutOfMemoryError
            brokenPacks[pack.id] = System.currentTimeMillis()
            android.util.Log.w("Speaker", "离线朗读模型加载失败，改用系统朗读：${lang.code}", e)
            _errors.tryEmit(tr("{0}离线朗读模型加载失败，已改用系统朗读（可到“模型管理”重新下载）", lang.label))
            refreshSystemVoices()
            return false
        }
        withContext(Dispatchers.Default) { speakOffline(engine, pack, text, lang, speed) }
        return true
    }

    /** 提前加载离线朗读模型（首次加载需要一点时间），失败不抛异常，朗读时会退回系统朗读 */
    fun preload(lang: Lang) {
        val pack = offlinePackFor(lang) ?: return
        runCatching { engineFor(pack) }.onFailure { e ->
            brokenPacks[pack.id] = System.currentTimeMillis()
            android.util.Log.w("Speaker", "预加载离线朗读模型失败：${lang.code}", e)
        }
    }

    fun stop() {
        stopRequested = true
        stopOutput()
    }

    private fun stopOutput() {
        track?.let { runCatching { it.pause(); it.flush() } }
        runCatching { systemTts?.stop() }
        onlineVoice?.cancelCurrent()
    }

    private var thaiG2p: ThaiG2p? = null

    @Synchronized
    private fun engineFor(pack: ModelPack): Voice {
        engines[pack.id]?.let { return it }
        if (pack.id == ModelCatalog.TTS_TH.id || pack.id == ModelCatalog.TTS_TH_M.id) {
            // 泰语 MakHam（女声）/ Vachana（男声，可选）（D-002R）：sherpa 不认，读音转换（ThaiG2p，读音表在安装包里，两个共用一份）
            // + 直接用 onnxruntime 跑
            val model = models.findFile(pack) { it.name.endsWith(".onnx") }?.path ?: throw IOException(tr("朗读模型不完整"))
            com.offlinetranslator.app.diag.LastUsed.step("加载朗读模型 ${pack.id}", sync = true)
            val g2p = thaiG2p ?: ThaiG2p.shared { context.assets.open(THAI_G2P_ASSET) }.also { thaiG2p = it }
            val voice = if (pack.id == ModelCatalog.TTS_TH.id) MakhamVoice(model, threads(), g2p) else VachanaVoice(model, threads(), g2p)
            return voice.also { engines[pack.id] = it }
        }
        if (pack.id == ModelCatalog.TTS_EN.id) {
            // 英语 nano-edge（D-002R）：读音转换（EnG2p，数据在模型包里）+ 三个小模型直接用 onnxruntime 跑
            val dir = models.findFile(pack) { it.name == "text_encoder.onnx" }?.parentFile ?: throw IOException(tr("朗读模型不完整"))
            com.offlinetranslator.app.diag.LastUsed.step("加载朗读模型 ${pack.id}", sync = true)
            return NanoEdgeVoice(dir, dir, threads()) { TtsVoice.nanoEdgeVoice(genderOf(Lang.EN)) }.also { engines[pack.id] = it }
        }
        if (pack.id == ModelCatalog.TTS_VI.id) {
            // 越南语 VietTiny（D-002R）：读音转换（ViG2p，词典在模型包里）+ 两个小模型直接用 onnxruntime 跑
            val dir = models.findFile(pack) { it.name == "viettiny_int8.onnx" }?.parentFile ?: throw IOException(tr("朗读模型不完整"))
            com.offlinetranslator.app.diag.LastUsed.step("加载朗读模型 ${pack.id}", sync = true)
            return VietTinyVoice(dir, threads()) { TtsVoice.vietTinyVoice(genderOf(Lang.VI)) }.also { engines[pack.id] = it }
        }
        fun f(name: String) = models.findFile(pack) { it.name == name }?.path ?: throw IOException(tr("朗读模型缺少 {0}", name))
        fun onnx(prefix: String) = models.findOnnx(pack, prefix)?.path ?: throw IOException(tr("朗读模型缺少 {0}", prefix))
        val cfg = when (pack.id) {
            ModelCatalog.TTS_ZH.id -> {
                // Piper 小雅（VITS）：model + lexicon + tokens；中文电话号码、日期、数字的读法靠包里的规则 FST，缺哪个就不传哪个
                val dir = models.findFile(pack) { it.name == "lexicon.txt" }?.parentFile ?: throw IOException(tr("朗读模型不完整"))
                val model = models.findFile(pack) { it.name.startsWith("zh_CN") && it.name.endsWith(".onnx") }
                    ?: throw IOException(tr("朗读模型不完整"))
                val fsts = listOf("phone.fst", "date.fst", "number.fst")
                    .map { java.io.File(dir, it) }.filter { it.exists() }.joinToString(",") { it.path }
                OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        vits = OfflineTtsVitsModelConfig(
                            model = model.path,
                            lexicon = java.io.File(dir, "lexicon.txt").path,
                            tokens = java.io.File(dir, "tokens.txt").path,
                        ),
                        numThreads = threads(),
                    ),
                    ruleFsts = fsts,
                )
            }
            ModelCatalog.TTS_TH_MMS.id, ModelCatalog.TTS_LO_MMS.id, ModelCatalog.TTS_TL_MMS.id,
            ModelCatalog.TTS_FA_MMS.id, ModelCatalog.TTS_BN_MMS.id, ModelCatalog.TTS_UR_MMS.id -> {
                // MMS 泰语/老挝语 VITS：按字符建模，只需 model.onnx 和 tokens.txt（无 lexicon、无 espeak-ng-data）
                OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        vits = OfflineTtsVitsModelConfig(
                            model = f("model.onnx"),
                            tokens = f("tokens.txt"),
                        ),
                        numThreads = threads(),
                    ),
                )
            }
            else -> OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    supertonic = OfflineTtsSupertonicModelConfig(
                        durationPredictor = onnx("duration_predictor"),
                        textEncoder = onnx("text_encoder"),
                        vectorEstimator = onnx("vector_estimator"),
                        vocoder = onnx("vocoder"),
                        ttsJson = f("tts.json"),
                        unicodeIndexer = f("unicode_indexer.bin"),
                        voiceStyle = f("voice.bin"),
                    ),
                    numThreads = threads(),
                ),
            )
        }
        com.offlinetranslator.app.diag.LastUsed.step("加载朗读模型 ${pack.id}", sync = true)
        val tts = SherpaVoice(OfflineTts(assetManager = null, config = cfg))
        engines[pack.id] = tts
        return tts
    }

    /** 供自动化测试使用：只生成不播放，返回采样点数（只支持当前有离线模型的语言） */
    fun synthesize(text: String, lang: Lang): Int {
        val pack = offlinePackFor(lang) ?: throw IOException(tr("该语言没有可用的离线朗读模型"))
        val tts = engineFor(pack)
        return genLock.withLock { tts.generate(spoken(text, lang), generationConfig(pack, lang, 1.0f), null) }
    }

    /**
     * 各模型的生成参数：
     * - Supertonic：单一音色 sid=0，用 extra["lang"] 指定语言；
     * - Piper 小雅（中文）、MMS（泰语、老挝语）：单说话人 sid=0，不需要 lang。
     */
    /** 交给离线模型念的文字（阿拉伯语、俄语、英中日韩越泰老挝的读法展开都在各自语言模块） */
    // D-008J 等：各语言把数字（和编号里的字母）写成读法的规则在语言模块 ttsText 里；老挝/泰 MMS 不写就整个不念（系统朗读不走这里）
    private fun spoken(text: String, lang: Lang): String = com.offlinetranslator.app.lang.Langs.of(lang).ttsText(text)

    /** Supertonic 3 的语言代码（马来语借印尼语等写在语言模块 ttsLangCode） */
    private fun supertonicLang(lang: Lang): String = com.offlinetranslator.app.lang.Langs.of(lang).ttsLangCode

    private fun generationConfig(pack: ModelPack, lang: Lang, speed: Float): GenerationConfig =
        if (pack.id == ModelCatalog.TTS_SUPERTONIC.id) {
            GenerationConfig(
                speed = speed,
                sid = TtsVoice.supertonicSid(genderOf(lang)),
                extra = mapOf("lang" to supertonicLang(lang)),
            )
        } else {
            GenerationConfig(speed = speed, sid = 0)
        }

    private fun speakOffline(tts: Voice, pack: ModelPack, text: String, lang: Lang, speed: Float) {
        val t0 = System.nanoTime()
        val rate = tts.sampleRate()
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(PlaybackPrefs.attributes())   // 12-31：用听筒念时按通话放
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        PlaybackPrefs.apply(t, context)   // 12-31 朗读音量、用听筒念
        track = t
        // 停顿时已经提前合成（或正在合成）这一段：等它合成完直接播（第一段很短，一般在停顿判定完之前就合成好了）；
        // 它没合成出来（被打断、模型忙、出错）就照常合成
        val pre = takePrefetch(text, lang, speed, pack)?.takeIf { p ->
            while (!p.done.await(20, TimeUnit.MILLISECONDS)) {
                if (stopRequested) p.cancelled = true
            }
            !p.cancelled && p.generated > 0
        }
        lastUsedPrefetch = pre != null
        if (pre != null) prefetchHits++
        lastFirstAudioMs = -1
        // 生成与播放分开：合成线程把每批音频放进队列马上继续合成下一批，播放线程负责写入 AudioTrack。
        // 合成较慢的模型（如 MMS 泰语，实时率约 0.7）若在回调里阻塞写入，句与句之间会出现明显停顿。
        val chunks = pre?.chunks ?: LinkedBlockingQueue<FloatArray>()
        val end = PREFETCH_END
        val written = AtomicLong(0)
        val echoStream = echo.open(rate)
        val trim = if (trimSilence) SilenceTrim(rate) else null
        val writer = Thread({
            try {
                while (true) {
                    val got = chunks.take()
                    if (stopRequested) break
                    val c = if (trim == null) got else if (got === end) trim.finish() else trim.feed(got)
                    if (got === end && c.isEmpty()) break
                    if (c.isEmpty()) continue
                    if (lastFirstAudioMs < 0) lastFirstAudioMs = (System.nanoTime() - t0) / 1_000_000
                    var off = 0
                    echoStream.write(c)
                    while (off < c.size && !stopRequested) {
                        val n = t.write(c, off, c.size - off, AudioTrack.WRITE_BLOCKING)
                        if (n <= 0) break // 出错或已释放
                        off += n
                    }
                    written.addAndGet(off.toLong())
                    if (got === end) break
                }
            } catch (e: InterruptedException) {
            } catch (e: IllegalStateException) {
                // AudioTrack 已被释放
            }
        }, "tts-writer")
        var generated = 0L
        try {
            t.play()
            writer.start()
            // sherpa-onnx 的 JNI 按方法签名 invoke([F)Ljava/lang/Integer; 查找回调。
            // Kotlin lambda 编译后只有 invoke(Object)Object，发布版会直接崩溃（SIGABRT），
            // 所以必须用显式类（AudioChunkCallback），并在 proguard-rules.pro 里保留它的 invoke。
            val callback = AudioChunkCallback { samples ->
                if (stopRequested) false else {
                    // JNI 每次回调都新建数组，可以直接放进队列
                    chunks.put(samples)
                    generated += samples.size
                    true
                }
            }
            if (pre != null) {
                generated = pre.generated  // 已经合成完、结束标记也在队列里
            } else {
                // 边生成边播放：按句子分批生成，每批回调一次
                val gen = generationConfig(pack, lang, speed)
                try {
                    // 审查 A7：换语言时 retainOnly 可能刚把这个模型放掉（它在同一把锁里放）——拿到锁后确认模型还在表里再合成，
                    // 不在就不念这一句（原来会在已释放的原生对象上合成，闪退）
                    genLock.withLock { if (engines[pack.id] === tts) tts.generate(spoken(text, lang), gen, callback) }
                } finally {
                    chunks.put(end)
                }
            }
            // 等排队的音频全部写进去（上限：剩余音频时长 + 3 秒，防止异常时卡住队列）
            val pendingMs = (generated - written.get()).coerceAtLeast(0) * 1000 / rate.coerceAtLeast(1)
            writer.join(pendingMs + 3000)
            // 等缓冲里的声音播完再返回，保证“念完才恢复收音”
            if (!stopRequested) {
                val deadline = System.currentTimeMillis() + 3000
                while (!stopRequested && t.playbackHeadPosition < written.get() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20)
                }
            }
        } finally {
            pre?.cancelled = true
            chunks.clear()
            chunks.offer(end)
            runCatching { t.pause(); t.flush() }
            writer.join(1000)
            runCatching { t.stop() }
            t.release()
            track = null
        }
    }

    private suspend fun speakSystem(text: String, lang: Lang, speed: Float) {
        if (!systemReady.await()) {
            markMissing(lang)
            throw IOException(tr("手机没有可用的系统朗读引擎"))
        }
        val tts = systemTts ?: return
        if (systemLocale != lang.locale) {
            val ok = tts.setLanguage(lang.locale)
            if (ok < TextToSpeech.LANG_AVAILABLE) {
                systemLocale = null
                markMissing(lang)
                throw IOException(tr("系统朗读不支持{0}，请在手机“文字转语音”设置里下载{0}语音包", lang.label))
            }
            systemLocale = lang.locale
            systemLacking = systemLacking - lang
            _missingSystemVoices.update { it - lang }
        }
        tts.setSpeechRate(speed)
        // 12-31 朗读音量、用听筒念（系统朗读按参数调音量；听筒按通话类型放）
        runCatching { tts.setAudioAttributes(PlaybackPrefs.attributes()) }
        val params = android.os.Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, PlaybackPrefs.volume)
        }
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { if (utteranceId == id) done.complete(Unit) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { if (utteranceId == id) done.complete(Unit) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { if (utteranceId == id) done.complete(Unit) }
            override fun onError(utteranceId: String?, errorCode: Int) { if (utteranceId == id) done.complete(Unit) }
        })
        if (stopRequested) return
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS) {
            throw IOException(tr("系统朗读失败，请在手机设置里检查“文字转语音”引擎是否装好"))
        }
        // 与 stopNow 竞争：若刚好在调用 speak 前后被要求停止，这里补一次停止
        if (stopRequested) { runCatching { tts.stop() }; return }
        // 个别系统朗读引擎不回调 onDone，设上限避免队列卡死
        val limitMs = 5_000L + (text.length * 400L / speed.coerceAtLeast(0.3f)).toLong()
        withTimeoutOrNull(limitMs) { done.await() }
    }

    private fun markMissing(lang: Lang) {
        systemLacking = systemLacking + lang
        // 若因此改用离线模型（MMS 泰语），就不算“缺系统语音”，不提示用户去装语音包
        if (usesSystemVoice(lang)) _missingSystemVoices.update { it + lang }
    }

    @Synchronized
    fun retainOnly(langs: Collection<Lang>) {
        val keep = langs.mapNotNull { offlinePackFor(it)?.id }.toSet()
        cancelPrefetch()
        genLock.withLock { engines.keys.filter { it !in keep }.forEach { engines.remove(it)?.release() } }
    }

    @Synchronized
    fun release() {
        stopNow()
        queue.close()
        scope.cancel()
        prefetchScope.cancel()
        genLock.withLock { engines.values.forEach { it.release() } }
        engines.clear()
        systemTts?.shutdown()
        systemTts = null
    }

    private companion object {
        /** 声音队列的结束标记（提前合成和正式合成共用） */
        val PREFETCH_END = FloatArray(0)

        /** 泰语读音表（6.2 万词 + 模型符号表，gzip；后缀 .dat 防止打包时被再压一遍） */
        const val THAI_G2P_ASSET = "tts/th-g2p.tsv.gz.dat"
    }
}
