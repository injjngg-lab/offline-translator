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
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicLong

/**
 * 朗读：英/日/越用 Supertonic 3、中文用 Kokoro 多语 v1.1（sherpa-onnx 离线模型）边生成边播放；
 * 泰语（没有可商用的离线模型），或离线模型未下载、加载失败时，改用手机系统自带的朗读引擎。
 *
 * 两种用法：
 * - [speak]：念一整段，挂起到念完（原有接口）；
 * - [enqueue]：边译边读，把切好的分句依次放进播放队列，立即返回；[stopNow] 立即停止并清空（用于插话），
 *   [isSpeaking] 表示队列是否在念或还有待念的句子。
 */
class Speaker(
    private val context: Context,
    private val models: ModelManager,
    /** 中文 Kokoro 音色编号（见 [KokoroVoices]），每句朗读时读取，设置改了立即生效 */
    private val zhVoiceSid: () -> Int = { KokoroVoices.ZH_DEFAULT_SID },
    private val threads: () -> Int,
) {
    private val engines = HashMap<String, OfflineTts>()
    /** 加载失败的离线模型包（文件损坏等）：本次运行内改用系统朗读，不再反复尝试；重新下载后可再试 */
    private val brokenPacks = java.util.Collections.synchronizedMap(HashMap<String, Long>())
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

    /** 该语言当前是否走系统朗读（没有离线朗读模型、模型未下载或加载失败） */
    fun usesSystemVoice(lang: Lang): Boolean = !hasOfflineVoice(lang)

    /** 重新检查需要系统朗读的语言是否都有语音（用户装完语音包回到 App 时可调用） */
    suspend fun refreshSystemVoices(): Set<Lang> {
        val missing = Lang.entries.filter { usesSystemVoice(it) && !systemSupports(it) }.toSet()
        _missingSystemVoices.value = missing
        return missing
    }

    /**
     * 把一句加入播放队列，按加入顺序依次念，立即返回。
     * 泰语走系统朗读，中/英/日/越走离线模型（未下载或加载失败时退回系统朗读）。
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
            speakAny(item.text, item.lang, item.speed)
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

    fun hasOfflineVoice(lang: Lang): Boolean = ModelCatalog.ttsPackFor(lang)?.let { pack ->
        models.isInstalled(pack) && !isBroken(pack)
    } == true

    /** 加载失败过的模型包：若之后重新下载过（.done 时间变了），允许再试一次 */
    private fun isBroken(pack: com.offlinetranslator.app.model.ModelPack): Boolean {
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
        if (hasOfflineVoice(lang)) {
            val engine = try {
                withContext(Dispatchers.Default) { engineFor(lang) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // OfflineTts 构造失败抛 IllegalArgumentException；文件缺失抛 IOException；内存不足可能是 OutOfMemoryError
                ModelCatalog.ttsPackFor(lang)?.let { brokenPacks[it.id] = System.currentTimeMillis() }
                android.util.Log.w("Speaker", "离线朗读模型加载失败，改用系统朗读：${lang.code}", e)
                _errors.tryEmit("${lang.label}离线朗读模型加载失败，已改用系统朗读（可到“模型管理”重新下载）")
                refreshSystemVoices()
                null
            }
            if (engine != null) {
                withContext(Dispatchers.Default) { speakOffline(engine, text, lang, speed) }
                return
            }
        }
        speakSystem(text, lang, speed)
    }

    /** 提前加载离线朗读模型（Kokoro 首次加载需要一两秒），失败不抛异常，朗读时会退回系统朗读 */
    fun preload(lang: Lang) {
        if (!hasOfflineVoice(lang)) return
        runCatching { engineFor(lang) }.onFailure { e ->
            ModelCatalog.ttsPackFor(lang)?.let { brokenPacks[it.id] = System.currentTimeMillis() }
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
    }

    @Synchronized
    private fun engineFor(lang: Lang): OfflineTts {
        val pack = ModelCatalog.ttsPackFor(lang) ?: throw IOException("该语言没有离线朗读模型")
        engines[pack.id]?.let { return it }
        fun f(name: String) = models.findFile(pack) { it.name == name }?.path ?: throw IOException("朗读模型缺少 $name")
        fun onnx(prefix: String) = models.findOnnx(pack, prefix)?.path ?: throw IOException("朗读模型缺少 $prefix")
        val cfg = if (pack.id == ModelCatalog.TTS_KOKORO_ZH.id) {
            // 写法对照 sherpa-onnx v1.13.7 官方示例（kotlin-api-examples/test_tts.kt 的 testKokoroZhEn、
            // android/SherpaOnnxTts 的 kokoro-multi-lang 示例）：
            // - lexicon 传英、中两个词典，逗号分隔；
            // - dictDir 不填：1.12.15 起不再需要，填了只会打日志；
            // - lang 不填：填了会让句中的英文单词也按该语言交给 espeak 处理；不填时中文走 lexicon-zh，
            //   其余文字按模型自带的 en-us 处理，最适合中文里夹英文的译文；
            // - ruleFsts 负责中文电话号码、日期、数字的读法。
            val dataDir = models.findDir(pack, "espeak-ng-data")?.path ?: throw IOException("朗读模型缺少 espeak-ng-data")
            OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = onnx("model"),
                        voices = f("voices.bin"),
                        tokens = f("tokens.txt"),
                        dataDir = dataDir,
                        lexicon = listOf("lexicon-us-en.txt", "lexicon-zh.txt").joinToString(",") { f(it) },
                    ),
                    numThreads = threads(),
                ),
                ruleFsts = listOf("phone-zh.fst", "date-zh.fst", "number-zh.fst").joinToString(",") { f(it) },
            )
        } else {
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
        return tts.generateWithConfig(text, generationConfig(lang, 1.0f)).samples.size
    }

    /**
     * 各模型的生成参数：
     * - Kokoro（中文）：sid 为设置里的中文音色；不传 lang（理由见 [engineFor]）；
     * - Supertonic：单一音色 sid=0，用 extra["lang"] 指定语言。
     */
    private fun generationConfig(lang: Lang, speed: Float): GenerationConfig =
        if (ModelCatalog.ttsPackFor(lang)?.id == ModelCatalog.TTS_KOKORO_ZH.id) {
            val sid = zhVoiceSid().let { if (KokoroVoices.isZhVoice(it)) it else KokoroVoices.ZH_DEFAULT_SID }
            GenerationConfig(speed = speed, sid = sid)
        } else {
            GenerationConfig(speed = speed, sid = 0, extra = mapOf("lang" to lang.code))
        }

    private fun speakOffline(tts: OfflineTts, text: String, lang: Lang, speed: Float) {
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
        // 生成与播放分开：合成线程把每批音频放进队列马上继续合成下一批，播放线程负责写入 AudioTrack。
        // Kokoro 合成较慢（实时率约 0.5–1），若在回调里阻塞写入，句与句之间会出现明显停顿。
        val chunks = LinkedBlockingQueue<FloatArray>()
        val end = FloatArray(0)
        val written = AtomicLong(0)
        val writer = Thread({
            try {
                while (true) {
                    val c = chunks.take()
                    if (c === end || stopRequested) break
                    var off = 0
                    while (off < c.size && !stopRequested) {
                        val n = t.write(c, off, c.size - off, AudioTrack.WRITE_BLOCKING)
                        if (n <= 0) break // 出错或已释放
                        off += n
                    }
                    written.addAndGet(off.toLong())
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
            val callback: (FloatArray) -> Int = { samples ->
                if (stopRequested) 0 else {
                    // JNI 每次回调都新建数组，可以直接放进队列
                    chunks.put(samples)
                    generated += samples.size
                    1
                }
            }
            // 边生成边播放：Kokoro 按句子分批生成，每批回调一次；Supertonic 同理
            val gen = generationConfig(lang, speed)
            try {
                tts.generateWithConfigAndCallback(text, gen, callback)
            } finally {
                chunks.put(end)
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
