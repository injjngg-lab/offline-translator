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
        val out = ArrayList<Piece>()
        Streaming(vadModelPath, rate).use { st ->
            var i = 0
            while (i < samples.size) {
                if (cancelled()) throw java.util.concurrent.CancellationException()
                val end = minOf(i + 16 * WINDOW, samples.size)
                out += st.accept(samples.copyOfRange(i, end))
                i = end
            }
            out += st.finish()
        }
        return out
    }

    /**
     * 边解码边切句（审查遗留 C8）：一块一块喂声音，切好的句子马上交出去；不攒整段声音。
     * 同一个对象只在一个协程里按顺序用。用完 [close]。
     */
    class Streaming(vadModelPath: String, private val rate: Int = AudioFileDecoder.TARGET_RATE) : AutoCloseable {
        private val vad = Vad(
            assetManager = null,
            config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadModelPath, threshold = 0.5f, minSilenceDuration = SILENCE,
                    minSpeechDuration = 0.25f, windowSize = WINDOW, maxSpeechDuration = MAX_SPEECH,
                ),
                sampleRate = rate, numThreads = 1,
            ),
        )
        /** 不够一个窗口（512 个样本）的尾巴，等下一块凑齐再喂 */
        private val rest = FloatArray(WINDOW)
        private var restN = 0

        private fun drain(out: MutableList<Piece>) {
            while (!vad.empty()) {
                val s = vad.front()
                vad.pop()
                val st = s.start.toDouble() / rate
                out += Piece(st, st + s.samples.size.toDouble() / rate, s.samples)
            }
        }

        fun accept(chunk: FloatArray): List<Piece> {
            val out = ArrayList<Piece>()
            var i = 0
            if (restN > 0) {
                val k = minOf(WINDOW - restN, chunk.size)
                System.arraycopy(chunk, 0, rest, restN, k); restN += k; i = k
                if (restN < WINDOW) return out
                vad.acceptWaveform(rest.copyOf()); restN = 0; drain(out)
            }
            while (chunk.size - i >= WINDOW) {
                vad.acceptWaveform(chunk.copyOfRange(i, i + WINDOW)); i += WINDOW
                drain(out)
            }
            if (i < chunk.size) { System.arraycopy(chunk, i, rest, 0, chunk.size - i); restN = chunk.size - i }
            return out
        }

        /** 文件读完：把最后不够一个窗口的尾巴和还没切出来的那句交出来 */
        fun finish(): List<Piece> {
            val out = ArrayList<Piece>()
            if (restN > 0) { vad.acceptWaveform(rest.copyOf(restN)); restN = 0 }
            vad.flush()
            drain(out)
            return out
        }

        override fun close() = vad.release()
    }
}
