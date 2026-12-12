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
    fun recognize(lang: Lang, samples: FloatArray): String = cleanup(decode(lang, samples).text, lang)

    /**
     * 自动模式：不知道是谁在说，先用 SenseVoice（自带语种判断）识别，
     * 判断出是 a 还是 b；如果判断是越南语/泰语这类 SenseVoice 不支持的语言，再用对应模型重新识别。
     * 需要 a、b 至少有一个是中/英/日。
     */
    @Synchronized
    fun recognizeAuto(a: Lang, b: Lang, samples: FloatArray): Pair<Lang, String> {
        val svLang = listOf(a, b).firstOrNull { isSenseVoice(it) }
            ?: throw IOException("自动识别需要其中一种语言是中文、英语或日语")
        val r = decode(svLang, samples)
        val picked = pickLang(r.lang, r.text, a, b)
        val text = if (isSenseVoice(picked)) cleanup(r.text, picked) else recognize(picked, samples)
        return picked to text
    }

    private fun decode(lang: Lang, samples: FloatArray): com.k2fsa.sherpa.onnx.OfflineRecognizerResult {
        val rec = recognizerFor(lang)
        val stream = rec.createStream()
        try {
            stream.acceptWaveform(samples, AudioCapture.SAMPLE_RATE)
            rec.decode(stream)
            return rec.getResult(stream)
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
        fun isSenseVoice(l: Lang) = ModelCatalog.asrPackFor(l).id == ModelCatalog.ASR_SENSEVOICE.id

        /** 自动模式能否使用：两种语言至少一种由 SenseVoice 识别（它能判断语种） */
        fun canAutoDetect(a: Lang, b: Lang) = isSenseVoice(a) || isSenseVoice(b)

        /**
         * 根据 SenseVoice 给出的语种标签（如 "<|zh|>"）和识别文字，判断说话的是 a 还是 b。
         */
        fun pickLang(code: String, text: String, a: Lang, b: Lang): Lang {
            val c = code.replace(Regex("[<|>]"), "").trim().lowercase().let { if (it == "yue") "zh" else it }
            val pair = listOf(a, b)
            pair.firstOrNull { isSenseVoice(it) && it.code == c }?.let { return it }
            // 判断出的语种不是这一对里 SenseVoice 能识别的那种：如果另一种是越南语/泰语，那就是它
            pair.firstOrNull { !isSenseVoice(it) }?.let { return it }
            // 两种都是中英日但标签对不上：按文字字符判断
            val byScript = when {
                text.any { it in '\u3040'..'\u30ff' } -> Lang.JA
                text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } -> Lang.ZH
                text.any { it in 'a'..'z' || it in 'A'..'Z' } -> Lang.EN
                else -> null
            }
            return if (byScript != null && byScript in pair) byScript else b
        }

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
