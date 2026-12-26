package com.offlinetranslator.app.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 朗读期间不丢话（J1，D-015）：用 App 自己正在朗读的声音当参考，从麦克风里减掉回声（纯逻辑，单元测试覆盖）。
 *
 * Python 对照实现：tests/speech_e2e/echo_cancel.py（算法、常数一致，改一边要改另一边；实测 tests/speech_e2e/echo_bench.py）。
 * 做法参考 Speex MDF（Valin 2007）：粗对齐延迟（互相关）→ 分块频域自适应滤波估回声并减掉 → 按“回声泄漏估计”自动调学习速率
 * （有人在说话时几乎不学）→ 残余回声按频点压低 → 只有回声、没人说话的块整块压到 -30 dB。
 * 输出比输入晚一块（16 ms）。没有参考（没在朗读）时滤波器保留着，下一次朗读接着用（回声路径基本不变，第二句起就学好了）。
 */
class EchoCanceller {
    companion object {
        const val SR = 16000
        const val BLOCK = 256
        const val PARTS = 16
        const val MAX_DELAY = SR / 2
        const val DELAY_EVERY = 32
        const val DELAY_MARGIN = SR * 24 / 1000
        const val RES_FLOOR = 0.06
        const val MU0 = 0.5
        const val DELTA = 2.0 * BLOCK * 1e-5 * PARTS
        const val ECHO_MIN = 1e-6
        const val DT_RATIO = 4.0
        const val FLOOR_BLOCKS = 250
        const val FLOOR_PCT = 60
        const val COLD_RATIO = 0.3
        const val GATE_HOLD = 30
        const val GATE_FLOOR = 0.03
        const val RES_OVER = 2.0
        private const val HIST = SR * 2
        private const val STATE_MAGIC = 0x45434631  // "ECF1"
    }

    private val n = BLOCK
    private val m = PARTS
    private val nb = BLOCK + 1
    private val fft = RealFft(2 * BLOCK)

    // 自适应滤波器状态（频域，实部/虚部分开存）
    private val wRe = Array(m) { DoubleArray(nb) }
    private val wIm = Array(m) { DoubleArray(nb) }
    private val xRe = Array(m) { DoubleArray(nb) }
    private val xIm = Array(m) { DoubleArray(nb) }
    private var xHead = 0                      // xRe[xHead] 是最新一块
    private val prevX = DoubleArray(n)
    private val power = DoubleArray(nb)
    private val eh = DoubleArray(nb)
    private val yh = DoubleArray(nb)
    private var pey = 1.0
    private var pyy = 1.0
    private var leak = 0.0
    private var sumAdapt = 0.0
    private var adapted = false
    /** 轮流做梯度约束的计数（见 process） */
    private var constrainCount = 0
    private val resGain = DoubleArray(nb)
    private val prevE = DoubleArray(n)
    private val olaTail = DoubleArray(n)
    private val ratios = ArrayDeque<Double>()
    private var seeS = 0.0
    private var syyS = 0.0
    private var hold = 0
    private var gateG = 1.0
    private val win = DoubleArray(2 * n) { sqrt(0.5 - 0.5 * cos(2 * PI * it / (2 * n))) }

    // 粗对齐
    private val refBuf = FloatArray(MAX_DELAY + BLOCK * 2)
    private val refHist = FloatArray(HIST)
    private val micHist = FloatArray(HIST)
    private var histLen = 0
    var delay: Int? = null
        private set
    private var cand: Int? = null
    private var t = 0L

    // 临时数组
    private val tmp = DoubleArray(2 * n)
    private val fRe = DoubleArray(nb)
    private val fIm = DoubleArray(nb)

    init { resetFilter() }

    /**
     * 存下学好的滤波器和延迟（AudioCapture 停止收音时写文件，下次开对话直接用，第一句朗读就不用从零学）。
     * 还没找到延迟（没朗读过）时返回 null。和 Python EchoPipeline.state/load 同样只存滤波器和延迟。
     */
    fun saveState(): ByteArray? {
        val d = delay ?: return null
        val buf = java.nio.ByteBuffer.allocate(12 + m * nb * 16)
        buf.putInt(STATE_MAGIC).putInt(d).putInt(m * nb)
        for (k in 0 until m) for (j in 0 until nb) { buf.putDouble(wRe[k][j]); buf.putDouble(wIm[k][j]) }
        return buf.array()
    }

    /** 接着用存下的滤波器；格式不对（版本变了、文件坏了）返回 false，照常从零学 */
    fun loadState(bytes: ByteArray): Boolean {
        if (bytes.size != 12 + m * nb * 16) return false
        val buf = java.nio.ByteBuffer.wrap(bytes)
        if (buf.int != STATE_MAGIC) return false
        val d = buf.int
        if (buf.int != m * nb || d !in 0 until MAX_DELAY) return false
        resetFilter()
        for (k in 0 until m) for (j in 0 until nb) { wRe[k][j] = buf.double; wIm[k][j] = buf.double }
        delay = d
        adapted = true
        sumAdapt = m * 3 + 1.0
        return true
    }

    /** 滤波器、压制状态全部清零（延迟变了时用）；粗对齐的历史不清 */
    fun resetFilter() {
        for (k in 0 until m) { wRe[k].fill(0.0); wIm[k].fill(0.0); xRe[k].fill(0.0); xIm[k].fill(0.0) }
        xHead = 0
        prevX.fill(0.0)
        power.fill(1.0)
        eh.fill(0.0); yh.fill(0.0)
        pey = 1.0; pyy = 1.0; leak = 0.0
        sumAdapt = 0.0; adapted = false; constrainCount = 0
        resGain.fill(1.0)
        prevE.fill(0.0); olaTail.fill(0.0)
        ratios.clear()
        seeS = 0.0; syyS = 0.0; hold = 0; gateG = 1.0
    }

    /**
     * 一块（[BLOCK] 点）：[mic] 麦克风，[ref] 同一时刻送去播放的朗读声（没播时全 0）。返回去掉回声后的一块。
     */
    fun push(mic: FloatArray, ref: FloatArray): FloatArray {
        System.arraycopy(refBuf, BLOCK, refBuf, 0, refBuf.size - BLOCK)
        System.arraycopy(ref, 0, refBuf, refBuf.size - BLOCK, BLOCK)
        System.arraycopy(refHist, BLOCK, refHist, 0, HIST - BLOCK)
        System.arraycopy(ref, 0, refHist, HIST - BLOCK, BLOCK)
        System.arraycopy(micHist, BLOCK, micHist, 0, HIST - BLOCK)
        System.arraycopy(mic, 0, micHist, HIST - BLOCK, BLOCK)
        histLen = min(HIST, histLen + BLOCK)
        t++
        if (t % DELAY_EVERY == 0L && histLen >= SR && meanSq(refHist, HIST - SR, HIST) > 1e-6) {
            val d0 = estimateDelay(micHist, refHist, HIST - histLen)
            if (d0 != null) {
                val d = max(0, d0 - DELAY_MARGIN)
                val tol = SR * 16 / 1000
                val cur = delay
                if (cur == null || abs(d - cur) > tol) {
                    val c = cand
                    if (cur == null || (c != null && abs(d - c) <= tol)) {
                        delay = d; cand = null; resetFilter()
                    } else cand = d
                } else cand = null
            }
        }
        val dl = delay ?: 0
        val end = refBuf.size - dl
        val aligned = DoubleArray(n) { refBuf[end - BLOCK + it].toDouble() }
        val micD = DoubleArray(n) { mic[it].toDouble() }
        val out = process(micD, aligned)
        return FloatArray(n) { out[it].toFloat() }
    }

    private fun meanSq(a: FloatArray, from: Int, to: Int): Double {
        var s = 0.0
        for (i in from until to) s += a[i] * a[i]
        return s / (to - from)
    }

    private fun process(mic: DoubleArray, ref: DoubleArray): DoubleArray {
        // 新一块参考进历史
        xHead = (xHead + m - 1) % m
        for (i in 0 until n) { tmp[i] = prevX[i]; tmp[n + i] = ref[i] }
        fft.forward(tmp, xRe[xHead], xIm[xHead])
        System.arraycopy(ref, 0, prevX, 0, n)
        // 估回声
        fRe.fill(0.0); fIm.fill(0.0)
        for (k in 0 until m) {
            val xi = (xHead + k) % m
            val ar = wRe[k]; val ai = wIm[k]; val br = xRe[xi]; val bi = xIm[xi]
            for (j in 0 until nb) {
                fRe[j] += ar[j] * br[j] - ai[j] * bi[j]
                fIm[j] += ar[j] * bi[j] + ai[j] * br[j]
            }
        }
        fft.inverse(fRe, fIm, tmp)
        val y = DoubleArray(n) { tmp[n + it] }
        val e = DoubleArray(n) { mic[it] - y[it] }
        val eRe = DoubleArray(nb); val eIm = DoubleArray(nb)
        for (i in 0 until n) { tmp[i] = 0.0; tmp[n + i] = e[i] }
        fft.forward(tmp, eRe, eIm)
        val yRe = DoubleArray(nb); val yIm = DoubleArray(nb)
        for (i in 0 until n) { tmp[i] = 0.0; tmp[n + i] = y[i] }
        fft.forward(tmp, yRe, yIm)
        val yf = DoubleArray(nb) { yRe[it] * yRe[it] + yIm[it] * yIm[it] }
        val rf = DoubleArray(nb) { eRe[it] * eRe[it] + eIm[it] * eIm[it] }
        var sxx = 0.0; var see = 0.0; var syy = 0.0; var sey = 0.0; var sdd = 0.0
        for (i in 0 until n) {
            sxx += ref[i] * ref[i]; see += e[i] * e[i]; syy += y[i] * y[i]; sey += e[i] * y[i]; sdd += mic[i] * mic[i]
        }
        // 参考功率（所有分块加起来）平滑
        for (j in 0 until nb) {
            var p = 0.0
            for (k in 0 until m) p += xRe[k][j] * xRe[k][j] + xIm[k][j] * xIm[k][j]
            power[j] = 0.65 * power[j] + 0.35 * p
        }
        // 泄漏估计
        var pe = 0.0; var py = 0.0
        for (j in 0 until nb) {
            val ec = rf[j] - eh[j]
            val yc = yf[j] - yh[j]
            pe += ec * yc; py += yc * yc
            eh[j] = 0.95 * eh[j] + 0.05 * rf[j]
            yh[j] = 0.95 * yh[j] + 0.05 * yf[j]
        }
        py = sqrt(py)
        pe /= (py + 1e-9)
        val a = max(max(0.0, min(1.0, 0.0001 + 0.0002 * sxx / (n * 1000.0 + 1))), 0.005)
        pey = (1 - a) * pey + a * pe
        pyy = (1 - a) * pyy + a * py
        if (pyy < 1e-12) pyy = 1e-12
        if (pey < 0.005 * pyy) pey = 0.005 * pyy
        if (pey > pyy) pey = pyy
        leak = min(pey / pyy, 0.5)
        var rer = (0.0001 * sxx + 3.0 * leak * syy) / (see + 1e-9)
        val lo = sey * sey / (1 + see * syy)
        if (rer < lo) rer = lo
        rer = min(rer, 0.5)
        val step = DoubleArray(nb)
        if (!adapted) {
            if (sxx > n * 1e-4 && see < 1.5 * sdd + 1e-9) sumAdapt += 1.0
            if (sumAdapt > m * 3) adapted = true
            if (sxx > n * 1e-5) {
                val f = min(1.0, 2 * sdd / (see + sdd + 1e-9))
                for (j in 0 until nb) step[j] = MU0 / (power[j] + DELTA) * f
            }
        } else {
            for (j in 0 until nb) {
                val ee = rf[j] + 1e-9
                var r = min(leak * yf[j], 0.5 * ee)
                r = 0.7 * r + 0.3 * rer * ee
                step[j] = 2 * MU0 * r / (ee * (power[j] + DELTA))
            }
        }
        if (sxx > n * 1e-7) {
            val gRe = DoubleArray(nb) { step[it] * eRe[it] }
            val gIm = DoubleArray(nb) { step[it] * eIm[it] }
            // D-016 提速：梯度约束每块只做第 0 段 + 轮到的一段（Speex MDF 做法），其余段直接在频域累加（和 echo_cancel.py 同）
            val rot = if (m > 1) 1 + constrainCount % (m - 1) else 0
            constrainCount++
            for (k in 0 until m) {
                val xi = (xHead + k) % m
                val br = xRe[xi]; val bi = xIm[xi]; val wr = wRe[k]; val wi = wIm[k]
                if (k == 0 || k == rot) {
                    for (j in 0 until nb) {
                        // conj(X) * G
                        fRe[j] = wr[j] + (br[j] * gRe[j] + bi[j] * gIm[j])
                        fIm[j] = wi[j] + (br[j] * gIm[j] - bi[j] * gRe[j])
                    }
                    fft.inverse(fRe, fIm, tmp)
                    for (i in n until 2 * n) tmp[i] = 0.0   // 梯度约束
                    fft.forward(tmp, wr, wi)
                } else {
                    for (j in 0 until nb) {
                        wr[j] += br[j] * gRe[j] + bi[j] * gIm[j]
                        wi[j] += br[j] * gIm[j] - bi[j] * gRe[j]
                    }
                }
            }
        }
        val out = suppress(e, yf)
        val g = gate(see, syy)
        for (i in 0 until n) out[i] *= g
        return out
    }

    private fun gate(see: Double, syy: Double): Double {
        seeS = 0.5 * seeS + 0.5 * see
        syyS = 0.5 * syyS + 0.5 * syy
        val g: Double
        if (syyS < n * ECHO_MIN) {
            hold = 0
            g = 1.0
        } else {
            val r = seeS / (syyS + 1e-12)
            val floor = if (ratios.size >= 20) percentile(ratios, FLOOR_PCT) else COLD_RATIO
            if (ratios.size >= 20 && r > DT_RATIO * floor) {
                hold = GATE_HOLD
            } else {
                ratios.addLast(r)
                if (ratios.size > FLOOR_BLOCKS) ratios.removeFirst()
            }
            g = if (hold > 0) { hold--; 1.0 } else GATE_FLOOR
        }
        gateG = if (g > gateG) g else 0.5 * gateG + 0.5 * g
        return gateG
    }

    private fun suppress(e: DoubleArray, yf: DoubleArray): DoubleArray {
        for (i in 0 until n) { tmp[i] = prevE[i] * win[i]; tmp[n + i] = e[i] * win[n + i] }
        val re = DoubleArray(nb); val im = DoubleArray(nb)
        fft.forward(tmp, re, im)
        val lk = max(leak, 0.05)
        for (j in 0 until nb) {
            val p = re[j] * re[j] + im[j] * im[j] + 1e-12
            val res = RES_OVER * lk * yf[j]
            val g = (1.0 - res / (p + 1e-12)).coerceIn(RES_FLOOR, 1.0)
            resGain[j] = if (g < resGain[j]) g else 0.7 * resGain[j] + 0.3 * g
            re[j] *= resGain[j]; im[j] *= resGain[j]
        }
        fft.inverse(re, im, tmp)
        val out = DoubleArray(n) { olaTail[it] + tmp[it] * win[it] }
        for (i in 0 until n) olaTail[i] = tmp[n + i] * win[n + i]
        System.arraycopy(e, 0, prevE, 0, n)
        return out
    }
}

/** numpy.percentile 默认（线性插值）同款 */
internal fun percentile(values: Collection<Double>, pct: Int): Double {
    val s = values.sorted()
    if (s.isEmpty()) return 0.0
    val pos = (s.size - 1) * pct / 100.0
    val lo = pos.toInt()
    val hi = min(lo + 1, s.size - 1)
    return s[lo] + (s[hi] - s[lo]) * (pos - lo)
}

/**
 * GCC-PHAT 找参考到麦克风的延迟（样本数，0..[EchoCanceller.MAX_DELAY)）；没有明显的峰返回 null。
 * [mic]、[ref] 等长，只用 [from] 之后的部分。
 */
internal fun estimateDelay(mic: FloatArray, ref: FloatArray, from: Int = 0, maxDelay: Int = EchoCanceller.MAX_DELAY): Int? {
    val len = mic.size - from
    var nfft = 1
    while (nfft < len + maxDelay) nfft *= 2
    val f = RealFft(nfft)
    val a = DoubleArray(nfft); val b = DoubleArray(nfft)
    for (i in 0 until len) { a[i] = mic[from + i].toDouble(); b[i] = ref[from + i].toDouble() }
    val h = nfft / 2 + 1
    val mr = DoubleArray(h); val mi = DoubleArray(h); val rr = DoubleArray(h); val ri = DoubleArray(h)
    f.forward(a, mr, mi)
    f.forward(b, rr, ri)
    val cr = DoubleArray(h); val ci = DoubleArray(h)
    for (j in 0 until h) {
        val re = mr[j] * rr[j] + mi[j] * ri[j]
        val im = mi[j] * rr[j] - mr[j] * ri[j]
        val mag = sqrt(re * re + im * im) + 1e-9
        cr[j] = re / mag; ci[j] = im / mag
    }
    val c = DoubleArray(nfft)
    f.inverse(cr, ci, c)
    var k = 0
    for (i in 1 until maxDelay) if (c[i] > c[k]) k = i
    // 峰之外（前后 32 点以外）的标准差
    var s = 0.0; var s2 = 0.0; var cnt = 0
    for (i in 0 until maxDelay) if (i < k - 32 || i >= k + 32) { s += c[i]; s2 += c[i] * c[i]; cnt++ }
    val mean = s / max(cnt, 1)
    val std = sqrt(max(0.0, s2 / max(cnt, 1) - mean * mean))
    return if (c[k] < 4 * (std + 1e-12)) null else k
}

/** 实数 FFT（长度 2 的幂），和 numpy.fft.rfft / irfft 同样的缩放：正变换不缩放，反变换除以 n */
internal class RealFft(private val size: Int) {
    private val cosT = DoubleArray(size / 2) { cos(2 * PI * it / size) }
    private val sinT = DoubleArray(size / 2) { -sin(2 * PI * it / size) }
    private val rev = IntArray(size).also { r ->
        var bits = 0
        while ((1 shl bits) < size) bits++
        for (i in 0 until size) {
            var x = i; var y = 0
            for (b in 0 until bits) { y = (y shl 1) or (x and 1); x = x shr 1 }
            r[i] = y
        }
    }
    private val bufRe = DoubleArray(size)
    private val bufIm = DoubleArray(size)

    private fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        for (i in 0 until size) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= size) {
            val half = len / 2
            val stepT = size / len
            var i = 0
            while (i < size) {
                for (k in 0 until half) {
                    val wr = cosT[k * stepT]
                    val wi = if (inverse) -sinT[k * stepT] else sinT[k * stepT]
                    val a = i + k; val b = a + half
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                }
                i += len
            }
            len = len shl 1
        }
    }

    /** x（size 点实数）→ 前 size/2+1 个频点 */
    fun forward(x: DoubleArray, outRe: DoubleArray, outIm: DoubleArray) {
        System.arraycopy(x, 0, bufRe, 0, size)
        bufIm.fill(0.0)
        transform(bufRe, bufIm, false)
        val h = size / 2 + 1
        System.arraycopy(bufRe, 0, outRe, 0, h)
        System.arraycopy(bufIm, 0, outIm, 0, h)
    }

    /** 前 size/2+1 个频点 → size 点实数（共轭对称补全，除以 size） */
    fun inverse(re: DoubleArray, im: DoubleArray, out: DoubleArray) {
        val h = size / 2
        for (j in 0..h) { bufRe[j] = re[j]; bufIm[j] = im[j] }
        bufIm[0] = 0.0; bufIm[h] = 0.0
        for (j in 1 until h) { bufRe[size - j] = re[j]; bufIm[size - j] = -im[j] }
        transform(bufRe, bufIm, true)
        for (i in 0 until size) out[i] = bufRe[i] / size
    }
}
