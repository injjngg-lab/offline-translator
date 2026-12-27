package com.offlinetranslator.app.file

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

/**
 * F6 录音/视频文件翻译：整段声音先用说话检测（Silero，和对话同一个模型）切成一句一句，
 * 再逐句识别、翻译（由调用方做，复用对话的识别模型和翻译链路）。
 * 切句参数比对话宽松：停顿 0.6 秒算一句、一句最长 12 秒（文件不用等人说完，切细一点字幕好看、翻译也准）。
 * R60：最长从 20 秒改 12 秒——单段太长识别容易漏句（Qwen3-ASR 包单段也有长度上限）；电话录音一段话常一口气说很久。
 */
object FileSegmenter {
    private const val WINDOW = 512
    const val SILENCE = 0.6f
    const val MAX_SPEECH = 12f

    class Piece(val start: Double, val end: Double, val samples: FloatArray)

    fun segment(vadModelPath: String, samples: FloatArray, rate: Int = AudioFileDecoder.TARGET_RATE, cancelled: () -> Boolean = { false }): List<Piece> {
        val vad = Vad(
            assetManager = null,
            config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadModelPath, threshold = 0.5f, minSilenceDuration = SILENCE,
                    minSpeechDuration = 0.25f, windowSize = WINDOW, maxSpeechDuration = MAX_SPEECH,
                ),
                sampleRate = rate, numThreads = 1,
            ),
        )
        val out = ArrayList<Piece>()
        try {
            fun drain() {
                while (!vad.empty()) {
                    val s = vad.front()
                    vad.pop()
                    val st = s.start.toDouble() / rate
                    out += Piece(st, st + s.samples.size.toDouble() / rate, s.samples)
                }
            }
            var i = 0
            while (i < samples.size) {
                if (cancelled()) throw java.util.concurrent.CancellationException()
                val end = minOf(i + WINDOW, samples.size)
                vad.acceptWaveform(samples.copyOfRange(i, end))
                drain()
                i = end
            }
            vad.flush()
            drain()
        } finally {
            vad.release()
        }
        return out
    }
}
