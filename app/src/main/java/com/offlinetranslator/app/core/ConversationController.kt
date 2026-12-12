package com.offlinetranslator.app.core

import android.content.Context
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.OnlineTranslator
import com.offlinetranslator.app.mt.Turn
import com.offlinetranslator.app.tts.Speaker
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

enum class MsgStatus { RECOGNIZING, TRANSLATING, DONE, FAILED }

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
    // 任何后台异常都只提示，不让 App 闪退
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> notice(e.message ?: "发生错误：${e.javaClass.simpleName}") }
    )
    private val ids = AtomicLong(1)

    private val recognizer = SpeechRecognizer(models) { minOf(2, settings.threads) }  // 识别可能和翻译同时跑，少占核
    private val offline = OfflineTranslator(models, settings)
    private val online = OnlineTranslator(settings)
    val speaker = Speaker(context.applicationContext, models) { 2 }

    private var capture: AudioCapture? = null

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    /** side 为 null 表示自动模式，识别时再判断是谁在说 */
    private data class Segment(val id: Long, val side: Side?, val samples: FloatArray)
    private data class SpeakJob(val text: String, val lang: Lang, val side: Side)

    private val segments = Channel<Segment>(Channel.UNLIMITED)
    private val speakQueue = Channel<SpeakJob>(Channel.UNLIMITED)
    @Volatile private var speakGeneration = 0

    init {
        scope.launch { for (s in segments) process(s) }
        scope.launch(Dispatchers.IO) {
            for (job in speakQueue) {
                val gen = speakGeneration
                if (!settings.speakEnabled) continue
                capture?.paused = true
                _state.update { it.copy(speaking = true) }
                try {
                    if (gen == speakGeneration) speaker.speak(job.text, job.lang, settings.ttsSpeed)
                } catch (e: Exception) {
                    notice(e.message ?: "朗读失败")
                } finally {
                    if (speakQueue.isEmpty) {
                        // 念完稍等一下再恢复收音，避免把扬声器的余音录进去
                        if (gen == speakGeneration) kotlinx.coroutines.delay(300)
                        _state.update { it.copy(speaking = false) }
                        capture?.paused = false
                        if (settings.autoSwitch && !autoMode && gen == speakGeneration) {
                            // 一方说完、念完后自动切换到另一方
                            val other = if (job.side == Side.ME) Side.PARTNER else Side.ME
                            if (_state.value.activeSide == job.side) startListening(other)
                        }
                    }
                }
            }
        }
    }

    fun langOf(side: Side) = if (side == Side.ME) settings.myLang else settings.partnerLang

    /** 当前语言对需要、但还没装好的模型包 */
    fun missingPacks() = ModelCatalog.packsFor(listOf(settings.myLang, settings.partnerLang), settings.mtModelUrl)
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

    /** side 为 null：自动模式，不分哪一方 */
    fun startListening(side: Side?) {
        interruptSpeaking()
        val vadPack = ModelCatalog.VAD
        if (!models.isInstalled(vadPack)) {
            notice("请先到“模型管理”下载所需模型"); return
        }
        val vadFile = models.findFile(vadPack) { it.name.endsWith(".onnx") } ?: return
        if (capture == null) capture = AudioCapture(vadFile.path)
        val c = capture!!
        if (c.isRunning) c.stop()
        _state.update { it.copy(activeSide = side, autoListening = side == null, hearingSpeech = false) }
        // 提前加载识别模型，第一句话不用等
        scope.launch(Dispatchers.Default) {
            if (side == null) langsInUse().forEach { recognizer.preload(it) } else recognizer.preload(langOf(side))
        }
        c.paused = false
        c.start(
            scope = scope,
            silence = settings.silenceSeconds,
            onLevel = { lv -> _state.update { it.copy(level = lv) } },
            onSpeechStart = { _state.update { it.copy(hearingSpeech = true) } },
            onSegment = { samples ->
                _state.update { it.copy(hearingSpeech = false) }
                val id = ids.getAndIncrement()
                val s = side ?: Side.ME  // 自动模式先占位，识别后改成真正说话的一方
                addMessage(Message(id, s, langOf(s), langOf(other(s))))
                segments.trySend(Segment(id, side, samples))
            },
            onError = { msg ->
                notice(msg)
                _state.update { it.copy(activeSide = null, autoListening = false, level = 0f) }
            },
        )
    }

    fun stopListening() {
        capture?.stop()
        _state.update { it.copy(activeSide = null, autoListening = false, level = 0f, hearingSpeech = false) }
    }

    /** 打断正在进行和排队中的朗读 */
    fun interruptSpeaking() {
        speakGeneration++
        while (speakQueue.tryReceive().isSuccess) { /* 清空排队 */ }
        speaker.stop()
        capture?.paused = false
        _state.update { it.copy(speaking = false) }
    }

    fun replay(msg: Message) {
        interruptSpeaking()
        if (msg.translation.isNotBlank()) speakQueue.trySend(SpeakJob(msg.translation, msg.toLang, msg.side))
    }

    fun clear() {
        interruptSpeaking()
        _state.update { it.copy(messages = emptyList()) }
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

    /** 提前加载翻译模型（较大，加载需要几秒） */
    fun warmUp() {
        scope.launch(Dispatchers.Default) {
            // 先加载小的识别模型，再加载大的翻译模型，错开内存高峰
            langsInUse().forEach { recognizer.preload(it) }
            runCatching { offline.ensureLoaded() }.onFailure { notice(it.message ?: "离线翻译模型加载失败") }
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
                    // 自动模式：识别的同时判断说的是哪种语言，从而知道是谁在说
                    val (lang, t) = recognizer.recognizeAuto(settings.myLang, settings.partnerLang, seg.samples)
                    (if (lang == settings.myLang) Side.ME else Side.PARTNER) to t
                }
            } catch (e: Exception) {
                updateMessage(seg.id) { it.copy(status = MsgStatus.FAILED, error = e.message) }
                return
            }
            val from = langOf(side)
            val to = langOf(other(side))
            updateMessage(seg.id) { it.copy(side = side, fromLang = from, toLang = to) }
            if (text.isBlank()) {
                removeMessage(seg.id); return
            }
            updateMessage(seg.id) { it.copy(source = text, status = MsgStatus.TRANSLATING) }

            var onlineResult: String? = null
            if (settings.onlineEnabled && online.isConfigured()) {
                onlineResult = runCatching { online.translate(text, from, to, history()) }
                    .onFailure { notice("联网翻译未及时返回，已改用离线翻译") }
                    .getOrNull()?.takeIf { it.isNotBlank() }
            }
            val viaOnline = onlineResult != null
            val result: String = onlineResult ?: try {
                offline.translate(text, from, to) { partial ->
                    updateMessage(seg.id) { it.copy(translation = partial) }
                }
            } catch (e: Exception) {
                updateMessage(seg.id) { it.copy(status = MsgStatus.FAILED, error = e.message) }
                return
            }
            updateMessage(seg.id) { it.copy(translation = result, status = MsgStatus.DONE, online = viaOnline) }
            speakQueue.trySend(SpeakJob(result, to, side))
        } finally {
            _state.update { it.copy(busy = !segments.isEmpty) }
        }
    }

    private fun history(): List<Turn> = _state.value.messages
        .filter { it.status == MsgStatus.DONE }
        .takeLast(6)
        .map { Turn(it.fromLang, it.source, it.translation) }

    private fun addMessage(m: Message) = _state.update { it.copy(messages = (it.messages + m).takeLast(200)) }
    private fun removeMessage(id: Long) = _state.update { s -> s.copy(messages = s.messages.filterNot { it.id == id }) }
    private fun updateMessage(id: Long, f: (Message) -> Message) =
        _state.update { s -> s.copy(messages = s.messages.map { if (it.id == id) f(it) else it }) }

    private fun notice(text: String) = _state.update { it.copy(notice = text) }

    suspend fun testOnline(): String = online.test()

    /** 供自动化测试使用：跳过麦克风，直接把一句录音送进“识别→翻译→朗读”流程 */
    /** side 传 null 表示按自动模式处理（自动判断是谁在说） */
    fun submitAudio(side: Side?, samples: FloatArray) {
        val id = ids.getAndIncrement()
        val s = side ?: Side.ME
        addMessage(Message(id, s, langOf(s), langOf(other(s))))
        segments.trySend(Segment(id, side, samples))
    }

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
