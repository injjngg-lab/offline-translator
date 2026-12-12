package com.offlinetranslator.app.core

import android.content.Context
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.history.HistoryStore
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.OnlineTranslator
import com.offlinetranslator.app.mt.Turn
import com.offlinetranslator.app.tts.SentenceChunker
import com.offlinetranslator.app.tts.Speaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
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
import java.io.IOException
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
)

data class UiState(
    val activeSide: Side? = null,
    /** 自动模式正在听（不分哪一方，自动判断语种） */
    val autoListening: Boolean = false,
    val level: Float = 0f,
    val hearingSpeech: Boolean = false,
    val speaking: Boolean = false,
    val busy: Boolean = false,
    val messages: List<Message> = emptyList(),
    val notice: String? = null,
)

/**
 * 对话主流程：收音 →（排队）识别 → 翻译 → （排队）朗读。
 * - 收音和处理分开：处理上一句时继续听下一句，不丢话；
 * - 朗读时暂停收音，念完自动恢复；
 * - 点击任意一方按钮：立即停止朗读并切换到该方收音。
 */
class ConversationController(context: Context, val settings: Settings, val models: ModelManager) {
    companion object {
        /** “没听清”的消息显示多久后自动移除 */
        const val UNCLEAR_DISMISS_MS = 4000L

        /** 比这更短的声音段当作噪声直接丢弃（不显示“没听清”，避免满屏提示） */
        const val MIN_SEGMENT_SECONDS = 0.4f
    }

    // 任何后台异常都只提示，不让 App 闪退
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> notice(friendly(e, "出了点小问题，请再试一次")) }
    )
    private val ids = AtomicLong(1)

    // 识别可能和翻译同时跑，少占核
    private val recognizer = SpeechRecognizer(models, { settings.qualityTier }) { minOf(2, settings.threads) }
    // 高质量档内存不足、模型缺失时会退回 1.8B，并通过 notice 告诉用户
    private val offline = OfflineTranslator(models, settings, context.applicationContext) { notice(it) }
    private val online = OnlineTranslator(settings)
    val speaker = Speaker(context.applicationContext, models, zhVoiceSid = { settings.zhVoiceSid }) { 2 }
    /** 对话记录（仅存本机） */
    val historyStore: HistoryStore = HistoryStore.get(context.applicationContext)

    private var capture: AudioCapture? = null
    /** 收音开关的锁：startListening/stopListening 可能来自主线程，也可能来自朗读结束后的后台线程 */
    private val listenLock = Any()
    /** 每次开始收音加一；旧一轮收音的迟到回调（电平、出错）据此忽略，不影响新一轮 */
    @Volatile private var listenSession = 0L

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    /** side 为 null 表示自动模式，识别时再判断是谁在说 */
    private data class Segment(val id: Long, val side: Side?, val samples: FloatArray)

    private val segments = Channel<Segment>(Channel.UNLIMITED)
    /** 每次打断朗读加一；正在翻译的句子据此不再把后续分句送去朗读 */
    @Volatile private var speakGeneration = 0
    /** 最近送去朗读的是哪一方的话（念完后自动切换到另一方用） */
    @Volatile private var lastSpokenSide: Side? = null

    init {
        scope.launch {
            for (s in segments) {
                // 单句出任何错都只影响这一句，处理循环必须活着，后面的话照常翻译
                try {
                    process(s)
                } catch (e: Throwable) {
                    rethrowIfStopped(e)
                    markFailed(s.id, e, "处理失败，请再说一遍")
                    _state.update { it.copy(busy = !segments.isEmpty) }
                }
            }
        }
        // 朗读状态：念的时候暂停收音；整个队列念完稍等一下再恢复（避免录进扬声器余音），并按设置自动切换说话方
        scope.launch {
            speaker.isSpeaking.collectLatest { speaking ->
                if (speaking) {
                    capture?.paused = true
                    _state.update { it.copy(speaking = true) }
                } else {
                    val gen = speakGeneration
                    delay(300)
                    _state.update { it.copy(speaking = false) }
                    capture?.paused = false
                    val side = lastSpokenSide
                    if (settings.autoSwitch && !autoMode && gen == speakGeneration && side != null &&
                        _state.value.activeSide == side
                    ) {
                        startListening(other(side))
                    }
                }
            }
        }
        scope.launch { speaker.errors.collect { notice(it) } }
    }

    /** 把一段译文送去朗读（边译边读时每个分句调用一次） */
    private fun speak(text: String, lang: Lang, side: Side, gen: Int = speakGeneration) {
        if (!settings.speakEnabled || text.isBlank() || gen != speakGeneration) return
        lastSpokenSide = side
        speaker.enqueue(text, lang, settings.ttsSpeed)
    }

    fun langOf(side: Side) = if (side == Side.ME) settings.myLang else settings.partnerLang

    /** 当前语言对需要、但还没装好的模型包 */
    fun missingPacks() = ModelCatalog.packsFor(listOf(settings.myLang, settings.partnerLang), settings.mtModelUrl, settings.qualityTier)
        .filterNot { models.isInstalled(it) }

    /** 当前语言组合能否用自动模式 */
    fun canAutoDetect() = SpeechRecognizer.canAutoDetect(settings.myLang, settings.partnerLang)

    /** 自动模式是否生效（打开了且语言组合支持） */
    val autoMode: Boolean get() = settings.autoDetect && canAutoDetect()

    fun setAutoMode(on: Boolean) {
        stopListening()
        interruptSpeaking()
        if (on && !canAutoDetect()) {
            notice("自动识别需要其中一种语言是中文、英语或日语"); return
        }
        settings.autoDetect = on
    }

    /**
     * 点击某一方的按钮：没在听这一方就开始听，正在听就停止。
     * 自动模式下两个按钮作用相同：开始/停止自动识别。
     */
    fun toggle(side: Side) {
        val s = _state.value
        if (autoMode) {
            if (s.autoListening && !s.speaking) stopListening() else startListening(null)
        } else {
            if (s.activeSide == side && !s.speaking) stopListening() else startListening(side)
        }
    }

    /**
     * side 为 null：自动模式，不分哪一方。
     * 不阻塞调用线程：说话检测器的创建、等上一轮收音结束、打开麦克风都在后台进行。
     */
    fun startListening(side: Side?) {
        interruptSpeaking()
        val vadPack = ModelCatalog.VAD
        if (!models.isInstalled(vadPack)) {
            notice("请先到“模型管理”下载所需模型"); return
        }
        val c = synchronized(listenLock) {
            capture ?: run {
                val vadFile = models.findFile(vadPack) { it.name.endsWith(".onnx") }
                if (vadFile == null) null else AudioCapture(vadFile.path).also { capture = it }
            }
        }
        if (c == null) {
            notice("说话检测模型不完整，请到“模型管理”重新下载"); return
        }
        synchronized(listenLock) {
            // stop 不等待，上一轮在后台收尾；新一轮会在后台先等它结束
            if (c.isRunning) c.stop()
            val session = ++listenSession
            _state.update { it.copy(activeSide = side, autoListening = side == null, hearingSpeech = false, level = 0f) }
            c.paused = false
            c.start(
                scope = scope,
                silence = settings.silenceSeconds,
                onLevel = { lv -> if (session == listenSession) _state.update { it.copy(level = lv) } },
                onSpeechStart = { if (session == listenSession) _state.update { it.copy(hearingSpeech = true) } },
                onSegment = { samples -> onSegment(side, samples) },
                onError = { msg ->
                    notice(msg)
                    if (session == listenSession) {
                        _state.update { it.copy(activeSide = null, autoListening = false, level = 0f, hearingSpeech = false) }
                    }
                },
            )
        }
        // 提前加载识别模型，第一句话不用等
        scope.launch(Dispatchers.Default) {
            if (side == null) recognizer.preloadAuto(settings.myLang, settings.partnerLang) else recognizer.preload(langOf(side))
        }
    }

    /** 收音线程回调：一句话说完 */
    private fun onSegment(side: Side?, samples: FloatArray) {
        _state.update { it.copy(hearingSpeech = false) }
        // 太短的多半是咳嗽、碰撞声，直接丢弃
        if (samples.size < AudioCapture.SAMPLE_RATE * MIN_SEGMENT_SECONDS) return
        enqueue(side, samples)
    }

    private fun enqueue(side: Side?, samples: FloatArray) {
        val id = ids.getAndIncrement()
        val s = side ?: Side.ME  // 自动模式先占位，识别后改成真正说话的一方
        addMessage(Message(id, s, langOf(s), langOf(other(s))))
        segments.trySend(Segment(id, side, samples))
    }

    /** 不阻塞：收音在后台收尾（最后半句仍会交给识别） */
    fun stopListening() {
        synchronized(listenLock) {
            listenSession++
            capture?.stop()
        }
        _state.update { it.copy(activeSide = null, autoListening = false, level = 0f, hearingSpeech = false) }
    }

    /** 打断正在进行和排队中的朗读 */
    fun interruptSpeaking() {
        speakGeneration++
        speaker.stopNow()
        capture?.paused = false
        _state.update { it.copy(speaking = false) }
    }

    fun replay(msg: Message) {
        interruptSpeaking()
        speak(msg.translation, msg.toLang, msg.side)
    }

    /** 重播对话记录里的一句 */
    fun replayText(text: String, lang: Lang, side: Side) {
        interruptSpeaking()
        speak(text, lang, side)
    }

    fun clear() {
        interruptSpeaking()
        _state.update { it.copy(messages = emptyList()) }
        // 清空屏幕后另起一段对话记录
        scope.launch { runCatching { historyStore.startSession(settings.myLang, settings.partnerLang) } }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    /** 语言改变后释放用不到的模型，节省内存 */
    fun onLanguagesChanged() {
        stopListening()
        val langs = listOf(settings.myLang, settings.partnerLang)
        scope.launch(Dispatchers.Default) {
            recognizer.retainOnly(langs)
            speaker.retainOnly(langs)
        }
    }

    /** 切换离线模型档位：释放旧档位的识别和翻译模型，下次按新档位加载 */
    fun onQualityTierChanged() {
        onLanguagesChanged()
        scope.launch(Dispatchers.Default) {
            offline.reset()
        }
    }

    /** 提前加载翻译模型（较大，加载需要几秒） */
    fun warmUp() {
        scope.launch(Dispatchers.Default) {
            // 先加载小的识别模型，再加载大的翻译模型，错开内存高峰
            if (autoMode) recognizer.preloadAuto(settings.myLang, settings.partnerLang)
            else langsInUse().forEach { recognizer.preload(it) }
            runCatching { offline.ensureLoaded() }.onFailure { notice(it.message ?: "离线翻译模型加载失败") }
            // 中文 Kokoro 朗读模型首次加载要一两秒，提前加载；失败时朗读自动退回系统朗读
            langsInUse().forEach { speaker.preload(it) }
        }
    }

    private fun langsInUse() = listOf(settings.myLang, settings.partnerLang)
    private fun other(side: Side) = if (side == Side.ME) Side.PARTNER else Side.ME

    private suspend fun process(seg: Segment) {
        _state.update { it.copy(busy = true) }
        try {
            val (side, text) = try {
                val known = seg.side
                if (known != null) {
                    known to recognizer.recognize(langOf(known), seg.samples)
                } else {
                    // 自动模式：识别的同时判断说的是哪种语言，从而知道是谁在说；
                    // 判断不了时按“轮流说话”参考上一句的说话方
                    val (lang, t) = recognizer.recognizeAuto(
                        settings.myLang, settings.partnerLang, seg.samples, lastSpeakerLang(),
                    )
                    (if (lang == settings.myLang) Side.ME else Side.PARTNER) to t
                }
            } catch (e: Throwable) {
                rethrowIfStopped(e)
                markFailed(seg.id, e, "识别失败，请再说一遍")
                return
            }
            val from = langOf(side)
            val to = langOf(other(side))
            updateMessage(seg.id) { it.copy(side = side, fromLang = from, toLang = to) }
            if (SpeechRecognizer.isUnclear(text)) {
                markUnclear(seg.id); return
            }
            updateMessage(seg.id) { it.copy(source = text, status = MsgStatus.TRANSLATING) }

            // 流式翻译：译文逐字显示；每凑满一个分句就开始朗读（边译边读）
            val gen = speakGeneration
            val chunker = SentenceChunker(to)
            var spokeAny = false
            val onPartial: (String) -> Unit = { partial ->
                updateMessage(seg.id) { it.copy(translation = partial) }
                chunker.push(partial).forEach { spokeAny = true; speak(it, to, side, gen) }
            }
            var viaOnline = false
            var result: String? = null
            if (settings.onlineEnabled && online.isConfigured()) {
                result = try {
                    online.translateStreaming(text, from, to, history()) { onPartial(it) }.takeIf { it.isNotBlank() }
                } catch (e: Throwable) {
                    rethrowIfStopped(e)
                    notice("联网翻译未及时返回，已改用离线翻译"); null
                }
                if (result != null) {
                    viaOnline = true
                } else {
                    // 联网中途失败：已念出的收不回，清掉排队、从头切句，改用离线重译
                    if (spokeAny) speaker.stopNow()
                    chunker.reset()
                    updateMessage(seg.id) { it.copy(translation = "") }
                }
            }
            val finalText: String = result ?: try {
                offline.translateStreaming(text, from, to) { onPartial(it) }
            } catch (e: Throwable) {
                rethrowIfStopped(e)
                markFailed(seg.id, e, "翻译失败，请再说一遍")
                return
            }
            if (finalText.isBlank()) {
                updateMessage(seg.id) { it.copy(status = MsgStatus.FAILED, error = "没有得到译文，请再说一遍") }
                return
            }
            updateMessage(seg.id) { it.copy(translation = finalText, status = MsgStatus.DONE, online = viaOnline) }
            chunker.flush(finalText).forEach { speak(it, to, side, gen) }
            scope.launch {
                runCatching { historyStore.append(side, from, to, text, finalText) }
            }
        } finally {
            _state.update { it.copy(busy = !segments.isEmpty) }
        }
    }

    /** 上一条成功翻译的消息是哪种语言说的（自动模式判断语种的参考） */
    private fun lastSpeakerLang(): Lang? =
        _state.value.messages.lastOrNull { it.status == MsgStatus.DONE }?.fromLang

    /** 标为“没听清”，几秒后自动移除（期间被清空或状态改变则不处理） */
    private fun markUnclear(id: Long) {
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

    private fun markFailed(id: Long, e: Throwable, fallback: String) =
        updateMessage(id) { it.copy(status = MsgStatus.FAILED, error = friendly(e, fallback)) }

    /** 只把我们自己写的、给用户看的说明（IOException 的中文提示）透出，其他技术报错换成温和的话 */
    private fun friendly(e: Throwable, fallback: String): String {
        val msg = e.message
        return if (e is IOException && !msg.isNullOrBlank() && msg.any { it.code > 0x2E80 }) msg else fallback
    }

    private fun history(): List<Turn> = _state.value.messages
        .filter { it.status == MsgStatus.DONE }
        .takeLast(6)
        .map { Turn(it.fromLang, it.source, it.translation) }

    private fun addMessage(m: Message) = _state.update { it.copy(messages = (it.messages + m).takeLast(200)) }
    private fun updateMessage(id: Long, f: (Message) -> Message) =
        _state.update { s -> s.copy(messages = s.messages.map { if (it.id == id) f(it) else it }) }

    private fun notice(text: String) = _state.update { it.copy(notice = text) }

    suspend fun testOnline(): String = online.test()

    /** 供自动化测试使用：跳过麦克风，直接把一句录音送进“识别→翻译→朗读”流程 */
    /** side 传 null 表示按自动模式处理（自动判断是谁在说） */
    fun submitAudio(side: Side?, samples: FloatArray) = enqueue(side, samples)

    /** 供自动化截图使用：直接显示一组示例对话 */
    fun showDemoMessages(list: List<Message>) = _state.update { it.copy(messages = list) }

    fun release() {
        stopListening()
        capture?.release()
        recognizer.release()
        offline.release()
        speaker.release()
    }
}
