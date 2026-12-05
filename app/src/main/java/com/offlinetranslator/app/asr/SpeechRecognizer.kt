package com.offlinetranslator.app.asr

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import java.io.IOException

/** 按语言加载识别模型并缓存；中英日共用一个 SenseVoice 实例 */
class SpeechRecognizer(private val models: ModelManager, private val threads: () -> Int) {
    private val cache = HashMap<String, OfflineRecognizer>()

    @Synchronized
    fun recognize(lang: Lang, samples: FloatArray): String {
        val rec = recognizerFor(lang)
        val stream = rec.createStream()
        try {
            stream.acceptWaveform(samples, AudioCapture.SAMPLE_RATE)
            rec.decode(stream)
            return cleanup(rec.getResult(stream).text, lang)
        } finally {
            stream.release()
        }
    }

    /** 只保留当前两种语言需要的模型，其余释放掉省内存 */
    @Synchronized
    fun retainOnly(langs: Collection<Lang>) {
        val keep = langs.map { ModelCatalog.asrPackFor(it).id }.toSet()
        cache.keys.filter { it !in keep }.forEach { cache.remove(it)?.release() }
    }

    @Synchronized
    fun preload(lang: Lang) {
        runCatching { recognizerFor(lang) }
    }

    private fun recognizerFor(lang: Lang): OfflineRecognizer {
        val pack = ModelCatalog.asrPackFor(lang)
        cache[pack.id]?.let { return it }
        if (!models.isInstalled(pack)) throw IOException("缺少模型：${pack.title}")
        val tokens = models.findFile(pack) { it.name == "tokens.txt" }?.path
            ?: throw IOException("模型文件不完整：${pack.title}")
        val modelConfig = if (pack.id == ModelCatalog.ASR_SENSEVOICE.id) {
            val model = models.findOnnx(pack, "model") ?: throw IOException("模型文件不完整：${pack.title}")
            OfflineModelConfig(
                // 语种设为 auto：一个实例同时服务中英日，模型自己判断语种，准确度几乎不受影响
                senseVoice = OfflineSenseVoiceModelConfig(model = model.path, language = "auto", useInverseTextNormalization = true),
                tokens = tokens, numThreads = threads(),
            )
        } else {
            val enc = models.findOnnx(pack, "encoder")
            val dec = models.findOnnx(pack, "decoder")
            val joi = models.findOnnx(pack, "joiner")
            if (enc == null || dec == null || joi == null) throw IOException("模型文件不完整：${pack.title}")
            OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(encoder = enc.path, decoder = dec.path, joiner = joi.path),
                tokens = tokens, numThreads = threads(), modelType = "transducer",
            )
        }
        val rec = OfflineRecognizer(assetManager = null, config = OfflineRecognizerConfig(modelConfig = modelConfig))
        cache[pack.id] = rec
        return rec
    }

    companion object {
        /**
         * 去掉模型输出的标签；越南语等模型输出全大写，翻译模型对全大写文字理解很差（自动化测试已证实），
         * 所以转成正常大小写：整体小写、句首大写。
         */
        fun cleanup(text: String, lang: Lang): String {
            val t = text.replace(Regex("<\\|[^|]*\\|>"), "").trim()
            val letters = t.filter { it.isLetter() }
            val mostlyUpper = letters.length >= 3 && letters.count { it.isUpperCase() } > letters.length * 0.8
            if (!mostlyUpper || lang == Lang.ZH || lang == Lang.JA || lang == Lang.TH) return t
            val lower = t.lowercase(lang.locale)
            return lower.replaceFirstChar { it.titlecase(lang.locale) }
        }
    }

    @Synchronized
    fun release() {
        cache.values.forEach { it.release() }
        cache.clear()
    }
}
