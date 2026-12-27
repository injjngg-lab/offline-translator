package com.offlinetranslator.app.cut

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.tanh

/**
 * TEN 说话检测（D-001D）：每 16 毫秒给一个“有人在说话”的概率。小声录音比 Silero 准：真机外放英文视频，认出同样多的停顿时误丢的说话 14% → 8%。
 *
 * 为什么自己算、不用 sherpa 自带的 TEN：它每步只喂 256 个采样、梅尔刻度也和官方不一样，小声放大后的录音上和官方版只有 0.65 相关，
 * 等于没换；照官方的算法（768 个采样的窗、每步走 256、HTK 梅尔刻度）是 0.98（音高那一项和 sherpa 一样按 0 算）。
 * 网络只有 7 万多个参数，纯 Kotlin 每步零点几毫秒。权重由官方 onnx 导出（assets/cut/ten-vad.bin，Apache 2.0 附加条款见 licenses）。
 */
class TenVad private constructor(private val w: List<FloatArray>) {
    private val mean get() = w[0]
    private val scale get() = w[1]
    private val window get() = w[2]
    private val history = FloatArray(WIN)
    private var before = 0f
    private val feats = FloatArray(3 * DIM)
    private val h1 = FloatArray(HID)
    private val c1 = FloatArray(HID)
    private val h2 = FloatArray(HID)
    private val c2 = FloatArray(HID)
    private val re = FloatArray(FFT)
    private val im = FloatArray(FFT)
    private val gate = FloatArray(HID * 4)

    fun reset() {
        history.fill(0f); before = 0f; feats.fill(0f)
        h1.fill(0f); c1.fill(0f); h2.fill(0f); c2.fill(0f)
    }

    /** 一窗 512 个采样（两步）的概率：取大的那个 */
    fun window(x: FloatArray): Float = com.offlinetranslator.app.core.PowerStats.track("说话检测（TEN）") { max(step(x, 0), step(x, HOP)) }

    /** 喂 [x] 从 [at] 起的 256 个采样 */
    fun step(x: FloatArray, at: Int): Float {
        System.arraycopy(history, HOP, history, 0, WIN - HOP)
        for (i in 0 until HOP) history[WIN - HOP + i] = x[at + i] * 32768f
        re.fill(0f); im.fill(0f)
        var last = before
        for (i in 0 until WIN) { re[i] = (history[i] - 0.97f * last) * window[i]; last = history[i] }
        before = last
        fft(re, im)
        System.arraycopy(feats, DIM, feats, 0, 2 * DIM)
        for (b in 0 until MEL) {
            val l = EDGES[b]
            val tri = TRI[b]
            var s = 0f
            for (q in tri.indices) { val i = l + 1 + q; s += (re[i] * re[i] + im[i] * im[i]) * tri[q] }
            feats[2 * DIM + b] = (ln(s + 1e-10f) - LOG_FULL - mean[b]) * scale[b]
        }
        feats[2 * DIM + MEL] = -mean[MEL] * scale[MEL]
        return net()
    }

    private fun net(): Float {
        // 3×3 卷积 → 16 路 → 三取一最大值 → 两层隔二取一的分组卷积，变成 16 路 × 5
        val a = FloatArray(DIM - 2)
        for (j in a.indices) for (r in 0 until 3) for (k in 0 until 3) a[j] += w[3][r * 3 + k] * feats[r * DIM + j + k]
        var x = Array(CH) { ch ->
            val y = FloatArray(a.size) { max(0f, a[it] * w[4][ch] + w[5][ch]) }
            FloatArray((y.size - 3) / 2 + 1) { max(y[2 * it], max(y[2 * it + 1], y[2 * it + 2])) }
        }
        x = conv(x, w[6], w[7], w[8], 1, 1)
        x = conv(x, w[9], w[10], w[11], 0, 1)
        val n = x[0].size
        val flat = FloatArray(CH * n) { x[it % CH][it / CH] }
        lstm(flat, w[12], w[13], w[14], h1, c1)
        lstm(h1, w[15], w[16], w[17], h2, c2)
        val both = h2 + h1
        var out = w[21][0]
        for (i in 0 until MID) {
            var s = w[19][i]
            for (j in both.indices) s += both[j] * w[18][j * MID + i]
            if (s > 0) out += s * w[20][i]
        }
        return 1f / (1f + exp(-out))
    }

    private fun conv(x: Array<FloatArray>, k: FloatArray, p: FloatArray, bias: FloatArray, padL: Int, padR: Int): Array<FloatArray> {
        val n = (x[0].size + padL + padR - 3) / 2 + 1
        // 越界当 0（原来用 getOrNull，每次都装箱成 Float 对象，每秒十几万个，D-005S 耗电）
        val d = Array(CH) { ch -> val xc = x[ch]; FloatArray(n) { i -> var s = 0f; for (t in 0 until 3) { val j = 2 * i + t - padL; s += (if (j >= 0 && j < xc.size) xc[j] else 0f) * k[ch * 3 + t] }; s } }
        return Array(CH) { o -> FloatArray(n) { i -> var s = bias[o]; for (ch in 0 until CH) s += p[o * CH + ch] * d[ch][i]; if (s > 0) s else 0f } }
    }

    /** ONNX 的排法：门的顺序是 输入、输出、遗忘、候选 */
    private fun lstm(x: FloatArray, wx: FloatArray, wh: FloatArray, b: FloatArray, h: FloatArray, c: FloatArray) {
        val n = x.size
        for (i in 0 until HID * 4) {
            var s = b[i] + b[HID * 4 + i]
            for (j in 0 until n) s += wx[i * n + j] * x[j]
            for (j in 0 until HID) s += wh[i * HID + j] * h[j]
            gate[i] = s
        }
        for (i in 0 until HID) {
            c[i] = sig(gate[2 * HID + i]) * c[i] + sig(gate[i]) * tanh(gate[3 * HID + i])
            h[i] = sig(gate[HID + i]) * tanh(c[i])
        }
    }

    private fun sig(v: Float) = 1f / (1f + exp(-v))

    companion object {
        const val HOP = 256
        private const val WIN = 768
        private const val FFT = 1024
        private const val MEL = 40
        private const val DIM = 41
        private const val CH = 16
        private const val HID = 64
        private const val MID = 32
        private const val LOG_FULL = 20.794415f
        private val EDGES = IntArray(MEL + 2).also { e ->
            val top = 2595 * log10(1 + 8000 / 700.0)
            for (i in e.indices) e[i] = (700 * (10.0.pow(top * i / (MEL + 1) / 2595) - 1) * (FFT + 1) / 16000).toInt()
        }
        /** 每个梅尔带的三角权重（下标从 EDGES[b]+1 起），算法和原来逐个现算一样，只是先算好 */
        private val TRI = Array(MEL) { b ->
            val l = EDGES[b]; val c = EDGES[b + 1]; val r = EDGES[b + 2]
            FloatArray(maxOf(0, r - l - 1)) { q -> val i = l + 1 + q; if (i <= c) (i - l) / (c - l).toFloat() else (r - i) / (r - c).toFloat() }
        }
        private val COS = FloatArray(FFT / 2) { cos(2 * PI * it / FFT).toFloat() }
        private val SIN = FloatArray(FFT / 2) { sin(2 * PI * it / FFT).toFloat() }

        private fun fft(re: FloatArray, im: FloatArray) {
            var j = 0
            for (i in 1 until FFT) {
                var bit = FFT shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j or bit
                if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t }
            }
            var len = 2
            while (len <= FFT) {
                val half = len / 2
                val hop = FFT / len
                var i = 0
                while (i < FFT) {
                    for (k in 0 until half) {
                        val c = COS[k * hop]
                        val s = -SIN[k * hop]
                        val p = i + k
                        val q = p + half
                        val r = re[q] * c - im[q] * s
                        val m = re[q] * s + im[q] * c
                        re[q] = re[p] - r; im[q] = im[p] - m
                        re[p] += r; im[p] += m
                    }
                    i += len
                }
                len = len shl 1
            }
        }

        /** 文件：每组权重先是个数（4 字节整数），再是 32 位浮点 */
        fun read(bytes: ByteArray): TenVad {
            val b = ByteBuffer.wrap(bytes)
            val out = ArrayList<FloatArray>()
            while (b.hasRemaining()) out.add(FloatArray(b.int) { b.float })
            return TenVad(out)
        }

        /** 把门槛换算到 0.5：[threshold] 处正好是 0.5，两边各自拉直 */
        fun scaled(p: Float, threshold: Float): Float =
            min(1f, if (p >= threshold) 0.5f + 0.5f * (p - threshold) / (1 - threshold) else 0.5f * p / threshold)
    }
}
