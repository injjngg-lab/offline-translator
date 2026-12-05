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
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/**
 * 朗读：有离线模型的语言用 sherpa-onnx 边生成边播放；
 * 泰语或模型缺失时改用手机系统自带的朗读引擎。
 */
class Speaker(private val context: Context, private val models: ModelManager, private val threads: () -> Int) {
    private val engines = HashMap<String, OfflineTts>()
    @Volatile private var stopRequested = false
    @Volatile private var track: AudioTrack? = null

    private var systemTts: TextToSpeech? = null
    private val systemReady = CompletableDeferred<Boolean>()

    init {
        systemTts = TextToSpeech(context) { status -> systemReady.complete(status == TextToSpeech.SUCCESS) }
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
        track?.let { runCatching { it.pause(); it.flush() } }
        systemTts?.stop()
    }

    @Synchronized
    private fun engineFor(lang: Lang): OfflineTts {
        val pack = ModelCatalog.ttsPackFor(lang) ?: throw IOException("该语言没有离线朗读模型")
        engines[pack.id]?.let { return it }
        val cfg = if (pack.id == ModelCatalog.TTS_ZH.id) {
            val dir = models.findFile(pack) { it.name == "lexicon.txt" }?.parentFile ?: throw IOException("朗读模型不完整")
            val acoustic = models.findFile(pack) { it.name.startsWith("model-steps") && it.name.endsWith(".onnx") }
                ?: throw IOException("朗读模型不完整")
            val vocoder = models.findFile(pack) { it.name.startsWith("vocos") } ?: throw IOException("缺少声码器文件")
            val fsts = listOf("phone-zh.fst", "date-zh.fst", "number-zh.fst")
                .map { java.io.File(dir, it) }.filter { it.exists() }.joinToString(",") { it.path }
            OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    matcha = OfflineTtsMatchaModelConfig(
                        acousticModel = acoustic.path,
                        vocoder = vocoder.path,
                        lexicon = java.io.File(dir, "lexicon.txt").path,
                        tokens = java.io.File(dir, "tokens.txt").path,
                        dataDir = models.findDir(pack, "espeak-ng-data")?.path ?: "",
                    ),
                    numThreads = threads(),
                ),
                ruleFsts = fsts,
            )
        } else {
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

    /** 供自动化测试使用：只生成不播放，返回采样点数 */
    fun synthesize(text: String, lang: Lang): Int {
        val tts = engineFor(lang)
        return if (lang == Lang.ZH) {
            tts.generate(text, sid = 0, speed = 1f).samples.size
        } else {
            tts.generateWithConfig(text, GenerationConfig(extra = mapOf("lang" to lang.code))).samples.size
        }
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
            if (lang == Lang.ZH) {
                tts.generateWithCallback(text, sid = 0, speed = speed, callback = callback)
            } else {
                val gen = GenerationConfig(speed = speed, sid = 0, extra = mapOf("lang" to lang.code))
                tts.generateWithConfigAndCallback(text, gen, callback)
            }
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
        if (!systemReady.await()) throw IOException("手机没有可用的系统朗读引擎")
        val tts = systemTts ?: return
        val ok = tts.setLanguage(lang.locale)
        if (ok < TextToSpeech.LANG_AVAILABLE) {
            throw IOException("系统朗读不支持${lang.label}，请在手机“文字转语音”设置里下载${lang.label}语音包")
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
        })
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        done.await()
    }

    @Synchronized
    fun retainOnly(langs: Collection<Lang>) {
        val keep = langs.mapNotNull { ModelCatalog.ttsPackFor(it)?.id }.toSet()
        engines.keys.filter { it !in keep }.forEach { engines.remove(it)?.release() }
    }

    @Synchronized
    fun release() {
        stop()
        engines.values.forEach { it.release() }
        engines.clear()
        systemTts?.shutdown()
        systemTts = null
    }
}
