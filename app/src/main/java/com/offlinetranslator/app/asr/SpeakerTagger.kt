package com.offlinetranslator.app.asr

import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager

/**
 * 旁听“区分说话人”用的声纹提取（D-016S）：3D-Speaker CAM++ 中英 advanced（28 MB，sherpa-onnx 自带接口）。
 * 云端 2 线程每句约 29 ms（每秒语音 8 ms），比 ERes2NetV2 快 6 倍、分错率只多约 1–2 点（tests/speaker/reports/speaker-2026-12-20.md）。
 * 模型没下载时 [embed] 返回 null（旁听照常，只是不标说话人）。
 */
class SpeakerTagger(private val models: ModelManager) {
    private var extractor: SpeakerEmbeddingExtractor? = null
    private var failed = false

    val installed: Boolean get() = models.isInstalled(ModelCatalog.SPEAKER)

    @Synchronized
    private fun get(): SpeakerEmbeddingExtractor? {
        extractor?.let { return it }
        if (failed || !installed) return null
        val f = models.findFile(ModelCatalog.SPEAKER) { it.name.endsWith(".onnx") } ?: return null
        return runCatching {
            SpeakerEmbeddingExtractor(config = SpeakerEmbeddingExtractorConfig(model = f.path, numThreads = 2))
        }.onFailure { failed = true }.getOrNull().also { extractor = it }
    }

    /** 这段录音的声纹；太短（< 0.3 秒）或模型不可用时返回 null */
    fun embed(samples: FloatArray, sampleRate: Int = 16000): FloatArray? {
        if (samples.size < sampleRate * 3 / 10) return null
        val ex = get() ?: return null
        return synchronized(this) {
            runCatching {
                val s = ex.createStream()
                try {
                    s.acceptWaveform(samples, sampleRate)
                    s.inputFinished()
                    if (ex.isReady(s)) ex.compute(s) else null
                } finally {
                    s.release()
                }
            }.getOrNull()
        }
    }

    @Synchronized
    fun release() {
        extractor?.release()
        extractor = null
        failed = false
    }
}
