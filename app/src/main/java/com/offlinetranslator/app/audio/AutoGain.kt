package com.offlinetranslator.app.audio

import kotlin.math.sqrt

/**
 * 录音太小声时自动放大，再交给说话检测和识别（D-026L）。
 *
 * 来由（用户 12-23 真机诊断数据，英语视频外放给手机听）：录到的人声只有约 −50 dBFS（正常贴近说话约 −25），
 * 说话检测（Silero）对音量敏感，这么小的声音它有四成时间认不出是人在说话：一句话说到一半被当成“说完了”，
 * 接下来几秒又迟迟不算“开始说”，整句整句漏掉（对照视频文稿，后半段漏了约三成）。同一批录音放大 10 倍后只剩 7% 认不出。
 *
 * 做法（每 512 个采样一窗）：
 * 1. 记最近 8 秒每窗的音量；去掉最响的 5%（约 0.4 秒）之后最响的一窗当作“说话有多响”，最轻的一窗当作“底噪有多响”。
 *    去掉最响的 5% 是 D-028L 加的：真机上视频里一声短响（32 毫秒）曾被当成“说话有这么响”，放大停了 8 秒，那 8 秒的话整段漏掉；
 * 2. 放大倍数 = 让“说话那么响”的窗到 [TARGET]，最多 [MAX] 倍，而且底噪放大后不超过 [NOISE_CEIL]（不把底噪放成“像有人说话”）；
 *    不到 1 倍按 1 倍——正常音量的录音一个采样都不改；
 * 3. 这一窗只比底噪响一点点（[GATE] 倍以内）并且连着 [HANG] 窗都这样：是停顿，这几窗不放大——否则放大后的底噪和回响会把
 *    句间停顿填满；倍数照样记着，再开口马上用回（D-028L：原来要重新爬 1 秒多，每句开头那一秒偏轻）；
 * 4. 某一窗放大后会超过 [LIMIT]（突然一声响）：只把这一窗压到 [LIMIT]，不影响后面；
 * 5. 记着的倍数往上每窗最多涨 [RISE] 倍（约 1 秒涨 16 dB），往下马上降；窗内从旧倍数线性过渡到新倍数，不产生咔哒声。
 *
 * 和 tests/speech_e2e/app_chain.py 的 AutoGain 同一套规则（AutoGainTest 用同样的例子核对）。
 */
class AutoGain {
    companion object {
        /** 看最近多少窗（250 窗 = 8 秒） */
        const val SPAN = 250
        /** 攒够这么多窗（1 秒）才开始放大 */
        const val MIN_WINDOWS = 31
        /** “说话那么响”的窗放大到这个均方根（约 −26 dBFS） */
        const val TARGET = 0.05f
        const val MAX = 16f
        /** 底噪放大后不超过这个均方根（约 −45 dBFS） */
        const val NOISE_CEIL = 0.0056f
        const val RISE = 1.06f
        const val GATE = 1.6f
        const val HANG = 6
        /** 最响的 1/SKIP（5%）不算数 */
        const val SKIP = 20
        /** 单窗放大后的均方根上限（约 −12 dBFS） */
        const val LIMIT = 0.25f
    }

    private val rms = FloatArray(SPAN)
    private val ordered = FloatArray(SPAN)
    private var count = 0
    private var pos = 0
    private var quiet = 0
    private var base = 1f

    /** 现在的放大倍数（1 = 没放大） */
    @Volatile var gain = 1f
        private set

    /** 处理一窗（原地改 [x] 的前 [n] 个采样），返回这一窗结束时的放大倍数 */
    fun push(x: FloatArray, n: Int = x.size): Float {
        if (n <= 0) return gain
        var sum = 0.0
        for (i in 0 until n) sum += x[i].toDouble() * x[i]
        val r = sqrt(sum / n).toFloat()
        rms[pos] = r
        pos = (pos + 1) % SPAN
        if (count < SPAN) count++
        System.arraycopy(rms, 0, ordered, 0, count)
        java.util.Arrays.sort(ordered, 0, count)
        val top = ordered[count - 1 - count / SKIP]
        val low = ordered[0]
        var want = 1f
        if (count >= MIN_WINDOWS && top > 0f) {
            want = minOf(TARGET / top, MAX, NOISE_CEIL / maxOf(low, 1e-7f)).coerceAtLeast(1f)
            quiet = if (r < low * GATE) quiet + 1 else 0
        }
        base = if (want >= base) minOf(want, base * RISE) else want
        var g = if (quiet > HANG) 1f else base
        if (r * g > LIMIT) g = maxOf(LIMIT / r, 1f)
        val prev = gain
        gain = g
        if (g == 1f && prev == 1f) return g
        val step = (g - prev) / n
        for (i in 0 until n) {
            val y = x[i] * (prev + step * i)
            x[i] = if (y > 1f) 1f else if (y < -1f) -1f else y
        }
        return g
    }

    fun reset() {
        count = 0
        pos = 0
        quiet = 0
        base = 1f
        gain = 1f
    }
}
