package com.offlinetranslator.app.file

import com.offlinetranslator.app.audio.AutoGain
import com.offlinetranslator.app.cut.SpeechGate
import com.offlinetranslator.app.cut.TenVad

/**
 * F6 录音/视频文件翻译：整段声音先用说话检测（TEN，和对话、字幕同一个）切成一句一句，
 * 再逐句识别、翻译（由调用方做，复用对话的识别模型和翻译链路）。
 * 切句参数比对话宽松：停顿 0.6 秒算一句、一句最长 12 秒（文件不用等人说完，切细一点字幕好看、翻译也准）。
 * R60：最长从 20 秒改 12 秒——单段太长识别容易漏句（Qwen3-ASR 包单段也有长度上限）；电话录音一段话常一口气说很久。
 * H3（D-002D）：Silero 换 TEN，检测听 [AutoGain] 逐窗放大过的声音——会议、隔空录的文件多半很小声，原来整句整句漏掉。
 * 切出来的仍是原声，识别时整段乘一个倍数（recognizeClip）。量尺 tests/media_cap/front_bench.py。
 */
object FileSegmenter {
    private const val WINDOW = 512
    const val THRESHOLD = 0.4f
    const val SILENCE = 0.6f
    const val MAX_SPEECH = 12f
    /** 边解码边切时留多少秒原声（一句最长 12 秒，切完前最多再晚 1 秒左右） */
    const val KEEP_SEC = 20f

    class Piece(val start: Double, val end: Double, val samples: FloatArray)

    /** [samples]：16 kHz 单声道 */
    fun segment(vad: TenVad, samples: FloatArray, rate: Int = AudioFileDecoder.TARGET_RATE, cancelled: () -> Boolean = { false }): List<Piece> {
        val gain = AutoGain(keepHead = true).also { it.reset() }
        val gate = SpeechGate(THRESHOLD, SILENCE, maxSpeech = MAX_SPEECH)
        val out = ArrayList<Piece>()
        fun add(r: LongRange?) {
            if (r == null) return
            val from = r.first.toInt()
            val to = minOf(r.last.toInt() + 1, samples.size)
            if (to > from) out += Piece(from.toDouble() / rate, to.toDouble() / rate, samples.copyOfRange(from, to))
        }
        for (i in samples.indices step WINDOW) {
            if (cancelled()) throw java.util.concurrent.CancellationException()
            // 最后不满一窗的补 0
            val w = samples.copyOfRange(i, minOf(i + WINDOW, samples.size)).copyOf(WINDOW)
            gain.push(w)
            // 满 1 秒：放大一步到位，头 1 秒补听一遍（D-017D）
            val again = if (out.isEmpty()) gain.settle() else null
            if (again != null) replay(vad, gate, again) { add(it) } else add(gate.push(vad.window(w)))
        }
        if (out.isEmpty()) gain.settle(last = true)?.let { h -> replay(vad, gate, h) { add(it) } }
        add(gate.finish())
        return out
    }

    /** 开头的录音换成放大到位的 [x]，从头再听一遍（[AutoGain.settle]） */
    private fun replay(vad: TenVad, gate: SpeechGate, x: FloatArray, add: (LongRange?) -> Unit) {
        gate.reset()
        vad.warm(x)
        for (at in 0..x.size - WINDOW step WINDOW) add(gate.push(vad.window(x.copyOfRange(at, at + WINDOW))))
    }

    /**
     * 边解码边切句（审查遗留 C8）：一块一块喂声音，切好的句子马上交出去，不攒整段声音；规则和 [segment] 一样
     * （TEN 听 [AutoGain] 放大过的声音，切出来的是原声）。只留最近 [KEEP_SEC] 秒原声（一句最长 [MAX_SPEECH] 秒，够用）。
     * 同一个对象只在一个协程里按顺序用。
     */
    class Streaming(private val vad: TenVad, private val rate: Int = AudioFileDecoder.TARGET_RATE) : AutoCloseable {
        private val gain = AutoGain(keepHead = true).also { it.reset() }
        /** 已经切出过一句：开头不再重听 */
        private var began = false
        private val gate = SpeechGate(THRESHOLD, SILENCE, maxSpeech = MAX_SPEECH)
        /** 不够一个窗口（512 个样本）的尾巴，等下一块凑齐再喂 */
        private val rest = FloatArray(WINDOW)
        private var restN = 0
        /** 原声：buf[0] 是第 [base] 个采样点 */
        private var buf = FloatArray(rate * 4)
        private var bufN = 0
        private var base = 0L
        /** 真正读到的采样点数（最后补的 0 不算） */
        private var real = 0L

        private fun keep(w: FloatArray) {
            val keepN = (KEEP_SEC * rate).toInt()
            if (bufN + w.size > keepN) {
                val drop = bufN + w.size - keepN
                System.arraycopy(buf, drop, buf, 0, bufN - drop); bufN -= drop; base += drop
            }
            if (bufN + w.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, bufN + w.size))
            System.arraycopy(w, 0, buf, bufN, w.size); bufN += w.size
        }

        private fun cut(r: LongRange?, out: MutableList<Piece>) {
            if (r == null) return
            began = true
            val from = maxOf(r.first, base)
            val to = minOf(r.last + 1, real, base + bufN)
            if (to > from) out += Piece(from.toDouble() / rate, to.toDouble() / rate, buf.copyOfRange((from - base).toInt(), (to - base).toInt()))
        }

        private fun window(w: FloatArray, out: MutableList<Piece>) {
            keep(w)
            val x = w.copyOf()
            gain.push(x)   // 放大的是给说话检测听的那份，切出来的仍是原声
            val again = if (began) null else gain.settle()
            if (again != null) replay(vad, gate, again) { cut(it, out) } else cut(gate.push(vad.window(x)), out)
        }

        fun accept(chunk: FloatArray): List<Piece> {
            val out = ArrayList<Piece>()
            real += chunk.size
            var i = 0
            if (restN > 0) {
                val k = minOf(WINDOW - restN, chunk.size)
                System.arraycopy(chunk, 0, rest, restN, k); restN += k; i = k
                if (restN < WINDOW) return out
                window(rest.copyOf(), out); restN = 0
            }
            while (chunk.size - i >= WINDOW) { window(chunk.copyOfRange(i, i + WINDOW), out); i += WINDOW }
            if (i < chunk.size) { System.arraycopy(chunk, i, rest, 0, chunk.size - i); restN = chunk.size - i }
            return out
        }

        /** 文件读完：最后不满一窗的补 0（和 [segment] 一样），再把还没说完的那句交出来 */
        fun finish(): List<Piece> {
            val out = ArrayList<Piece>()
            if (restN > 0) { window(rest.copyOf(restN).copyOf(WINDOW), out); restN = 0 }
            if (!began) gain.settle(last = true)?.let { h -> replay(vad, gate, h) { cut(it, out) } }
            cut(gate.finish(), out)
            return out
        }

        override fun close() {}
    }
}
