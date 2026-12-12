package com.offlinetranslator.app.tts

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
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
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

/**
 * 朗读：英/日/越用 sherpa-onnx 离线模型边生成边播放；
 * 中文、泰语（没有可商用的离线模型）或模型缺失时改用手机系统自带的朗读引擎。
 *
 * 两种用法：
 * - [speak]：念一整段，挂起到念完（原有接口）；
 * - [enqueue]：边译边读，把切好的分句依次放进播放队列，立即返回；[stopNow] 立即停止并清空（用于插话），
 *   [isSpeaking] 表示队列是否在念或还有待念的句子。
 */
class Speaker(private val context: Context, private val models: ModelManager, private val threads: () -> Int) {
    private val engines = HashMap<String, OfflineTts>()
    @Volatile private var stopRequested = false
    @Volatile private var track: AudioTrack? = null

    private var systemTts: TextToSpeech? = null
    private val systemReady = CompletableDeferred<Boolean>()
    /** 系统朗读当前设置的语言，避免每句都 setLanguage */
    @Volatile private var systemLocale: Locale? = null

    // ---- 播放队列 ----
    private data class QueueItem(val text: String, val lang: Lang, val speed: Float, val generation: Int)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<QueueItem>(Channel.UNLIMITED)
    private val queueLock = Any()
    @Volatile private var generation = 0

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

    /** 该语言是否走系统朗读（没有离线朗读模型） */
    fun usesSystemVoice(lang: Lang): Boolean = ModelCatalog.ttsPackFor(lang) == null

    /** 重新检查需要系统朗读的语言是否都有语音（用户装完语音包回到 App 时可调用） */
    suspend fun refreshSystemVoices(): Set<Lang> {
        val missing = Lang.entries.filter { usesSystemVoice(it) && !systemSupports(it) }.toSet()
        _missingSystemVoices.value = missing
        return missing
    }

    /**
     * 把一句加入播放队列，按加入顺序依次念，立即返回。
     * 中文/泰语走系统朗读，英/日/越走离线模型（未下载时也退回系统朗读）。
     */
    fun enqueue(text: String, lang: Lang, speed: Float = 1.0f) {
        if (text.isBlank()) return
        _isSpeaking.value = true
        queue.trySend(QueueItem(text, lang, speed, generation))
    }

    /** 立即停止正在念的句子并清空队列（任何一方开口时调用） */
    fun stopNow() {
        synchronized(queueLock) {
            generation++
            stopRequested = true
        }
        while (queue.tryReceive().isSuccess) { /* 清空排队 */ }
        stopOutput()
        _isSpeaking.value = false
    }

    private suspend fun playQueued(item: QueueItem) {
        try {
            synchronized(queueLock) {
                if (item.generation != generation) return
                stopRequested = false
            }
            _isSpeaking.value = true
            if (hasOfflineVoice(item.lang)) {
                withContext(Dispatchers.Default) { speakOffline(item.text, item.lang, item.speed) }
            } else {
                speakSystem(item.text, item.lang, item.speed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _errors.tryEmit(e.message ?: "朗读失败")
        } finally {
            if (queue.isEmpty) _isSpeaking.value = false
        }
    }

    /** 系统朗读是否支持该语言（用于提示用户去下载系统语音包） */
    suspend fun systemSupports(lang: Lang): Boolean {
        if (!systemReady.await()) return false
        val r = systemTts?.isLanguageAvailable(lang.locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
        return r >= TextToSpeech.LANG_AVAILABLE
    }

    fun hasOfflineVoice(lang: Lang): Boolean = ModelCatalog.ttsPackFor(lang)?.let { models.isInstalled(it) } == true

    suspend fun speak(text: String, lang: Lang, speed: Float) {
        if (text.isBlank()) return
        stopRequested = false
        if (hasOfflineVoice(lang)) {
            withContext(Dispatchers.Default) { speakOffline(text, lang, speed) }
        } else {
            speakSystem(text, lang, speed)
        }
    }

    fun stop() {
        stopRequested = true
        stopOutput()
    }

    private fun stopOutput() {
        track?.let { runCatching { it.pause(); it.flush() } }
        runCatching { systemTts?.stop() }
    }

    @Synchronized
    private fun engineFor(lang: Lang): OfflineTts {
        val pack = ModelCatalog.ttsPackFor(lang) ?: throw IOException("该语言没有离线朗读模型")
        engines[pack.id]?.let { return it }
        val cfg = run {
            fun f(name: String) = models.findFile(pack) { it.name == name }?.path ?: throw IOException("朗读模型缺少 $name")
            fun onnx(prefix: String) = models.findOnnx(pack, prefix)?.path ?: throw IOException("朗读模型缺少 $prefix")
            OfflineTtsConfig(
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
        val tts = OfflineTts(assetManager = null, config = cfg)
        engines[pack.id] = tts
        return tts
    }

    /** 供自动化测试使用：只生成不播放，返回采样点数（只支持有离线模型的语言） */
    fun synthesize(text: String, lang: Lang): Int {
        val tts = engineFor(lang)
        return tts.generateWithConfig(text, GenerationConfig(extra = mapOf("lang" to lang.code))).samples.size
    }

    private fun speakOffline(text: String, lang: Lang, speed: Float) {
        val tts = engineFor(lang)
        val rate = tts.sampleRate()
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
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
        track = t
        var written = 0
        try {
            t.play()
            val callback: (FloatArray) -> Int = { samples ->
                if (stopRequested) 0 else {
                    t.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                    written += samples.size
                    1
                }
            }
            val gen = GenerationConfig(speed = speed, sid = 0, extra = mapOf("lang" to lang.code))
            tts.generateWithConfigAndCallback(text, gen, callback)
            // 等缓冲里的声音播完再返回，保证“念完才恢复收音”
            if (!stopRequested) {
                val deadline = System.currentTimeMillis() + 3000
                while (!stopRequested && t.playbackHeadPosition < written && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20)
                }
            }
        } finally {
            runCatching { t.stop() }
            t.release()
            track = null
        }
    }

    private suspend fun speakSystem(text: String, lang: Lang, speed: Float) {
        if (!systemReady.await()) {
            markMissing(lang)
            throw IOException("手机没有可用的系统朗读引擎")
        }
        val tts = systemTts ?: return
        if (systemLocale != lang.locale) {
            val ok = tts.setLanguage(lang.locale)
            if (ok < TextToSpeech.LANG_AVAILABLE) {
                systemLocale = null
                markMissing(lang)
                throw IOException("系统朗读不支持${lang.label}，请在手机“文字转语音”设置里下载${lang.label}语音包")
            }
            systemLocale = lang.locale
            _missingSystemVoices.update { it - lang }
        }
        tts.setSpeechRate(speed)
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
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            throw IOException("系统朗读失败")
        }
        // 与 stopNow 竞争：若刚好在调用 speak 前后被要求停止，这里补一次停止
        if (stopRequested) { runCatching { tts.stop() }; return }
        // 个别系统朗读引擎不回调 onDone，设上限避免队列卡死
        val limitMs = 5_000L + (text.length * 400L / speed.coerceAtLeast(0.3f)).toLong()
        withTimeoutOrNull(limitMs) { done.await() }
    }

    private fun markMissing(lang: Lang) = _missingSystemVoices.update { it + lang }

    @Synchronized
    fun retainOnly(langs: Collection<Lang>) {
        val keep = langs.mapNotNull { ModelCatalog.ttsPackFor(it)?.id }.toSet()
        engines.keys.filter { it !in keep }.forEach { engines.remove(it)?.release() }
    }

    @Synchronized
    fun release() {
        stopNow()
        queue.close()
        scope.cancel()
        engines.values.forEach { it.release() }
        engines.clear()
        systemTts?.shutdown()
        systemTts = null
    }
}
