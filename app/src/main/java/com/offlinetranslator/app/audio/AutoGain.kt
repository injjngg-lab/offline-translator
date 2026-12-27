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
 * 1. 记最近 8 秒每窗的音量（只在人声频段 300–3400 Hz 量，D-029L）；去掉最响的八分之一（约 1 秒；D-028L 起 5%，D-031L 加大）之后最响的一窗当作“说话有多响”，最轻的一窗当作“底噪有多响”。
 *    去掉最响的 5% 是 D-028L 加的：真机上视频里一声短响（32 毫秒）曾被当成“说话有这么响”，放大停了 8 秒，那 8 秒的话整段漏掉；
 * 2. 放大倍数 = 让“说话那么响”的窗到 [TARGET]，最多 [MAX] 倍，而且底噪放大后不超过 [NOISE_CEIL]（不把底噪放成“像有人说话”）；
 *    不到 1 倍按 1 倍——正常音量的录音一个采样都不改；
 * 3. 这一窗只比底噪响一点点（[GATE] 倍以内）并且连着 [HANG] 窗都这样：是停顿，这几窗不放大——否则放大后的底噪和回响会把
 *    句间停顿填满；倍数照样记着，再开口马上用回（D-028L：原来要重新爬 1 秒多，每句开头那一秒偏轻）；
 * 4. 某一窗放大后会超过 [LIMIT]（突然一声响）：只把这一窗压到 [LIMIT]，不影响后面；
 * 5. 全是 0 的窗（刚开麦）不算数；每次开始收音从头量（[reset]）；
 * 6. 记着的倍数往上每窗最多涨 [RISE] 倍（约 1 秒涨 16 dB），往下马上降；窗内从旧倍数线性过渡到新倍数，不产生咔哒声。
 *
 * 和 tests/speech_e2e/app_chain.py 的 AutoGain 同一套规则（AutoGainTest 用同样的例子核对）。
 */
class AutoGain {
    companion object {
        /** [need] 到这么多算“很小声”（约 −60 dBFS 以下，团播真机通道模拟 −58 dB 中位 72、−61 dB 中位 96），切段说话检测换更低门槛（CutKit） */
        const val FAINT_NEED = 80f
        /** 看最近多少窗（250 窗 = 8 秒） */
        const val SPAN = 250
        /** 攒够这么多窗（1 秒）才开始放大 */
        const val MIN_WINDOWS = 31
        /** “说话那么响”的窗放大到这个均方根（约 −26 dBFS） */
        const val TARGET = 0.05f
        /** 最多放大多少倍（D-032L 16 → 32：比真机那次再小 6 dB 的录音 16 倍不够，说话检测认不出） */
        const val MAX = 32f
        /** 底噪放大后不超过这个均方根（约 −39 dBFS；D-032L 随上限一起放宽一倍） */
        const val NOISE_CEIL = 0.011f
        const val RISE = 1.06f
        const val GATE = 1.6f
        const val HANG = 6
        /**
         * 人声频段连着 [HUSH] 窗都不到这么响（约 −86 dBFS，差不多 1 个最小刻度）= 没有声音，交出全 0（D-001D 12-27）。
         * 几乎静音的麦克风（模拟器、被静音）偶尔跳一下的杂音放大 32 倍后被当成有人说话，切出一段，后面的话并了进去；
         * 最小声的真机录音说话也有 −67 dBFS，差得远
         */
        const val SILENT = 5e-5f
        const val HUSH = 10
        /** 最响的 1/SKIP（八分之一，约 1 秒）不算数：D-031L 从 5% 加大，现场每隔一两秒一声 0.2 秒的短响也不压低倍数 */
        const val SKIP = 8
        /** 单窗放大后的均方根上限（约 −20 dBFS，比“说话那么响”高 6 dB）：D-031L 从 0.25 降下来，短响放大后不再比人声响 14 dB 把说话检测带偏 */
        const val LIMIT = 0.10f

        // 二阶巴特沃斯，16 kHz：高通 300 Hz、低通 3400 Hz（和 Python 对照同一组系数）
        private const val HB0 = 0.9200661584291678
        private const val HB1 = -1.8401323168583357
        private const val HB2 = 0.9200661584291678
        private const val HA1 = -1.8337326589246477
        private const val HA2 = 0.8465319747920235
        private const val LB0 = 0.22711796393486466
        private const val LB1 = 0.45423592786972933
        private const val LB2 = 0.22711796393486466
        private const val LA1 = -0.2766646145182034
        private const val LA2 = 0.185136470257662
    }

    // 人声频段滤波器的状态（先高通 300 Hz 再低通 3400 Hz）
    private var h1 = 0.0
    private var h2 = 0.0
    private var l1 = 0.0
    private var l2 = 0.0

    private val rms = FloatArray(SPAN)
    private val ordered = FloatArray(SPAN)
    private var count = 0
    private var pos = 0
    private var quiet = 0
    private var hush = HUSH
    /** 记着的放大倍数（停顿里实际不放大，这个值不掉）：≥ 某个数说明录音整体很小声 */
    @Volatile var boost = 1f
        private set

    /** 放大前、人声频段里最近 8 秒“说话那么响”的窗比最轻的窗高多少 dB（D-032L）；攒不够 1 秒时是 NaN */
    @Volatile var snrDb = Float.NaN
        private set

    /** 说话那么响的窗要放大多少倍才到目标音量（不封顶；[boost] 封顶在 MAX，分不出“小声”和“很小声”）；攒不够时 1 */
    @Volatile var need = 1f
        private set

    /** 现在的放大倍数（1 = 没放大） */
    @Volatile var gain = 1f
        private set

    /** 处理一窗（原地改 [x] 的前 [n] 个采样），返回这一窗结束时的放大倍数 */
    fun push(x: FloatArray, n: Int = x.size): Float {
        if (n <= 0) return gain
        var sum = 0.0
        for (i in 0 until n) sum += x[i].toDouble() * x[i]
        val full = sqrt(sum / n).toFloat()
        // 全是 0 的窗（刚开麦头几十毫秒，D-029L）不算数：算进去“底噪”就成了 0，停顿判断 8 秒内都不灵
        if (full == 0f) { hush++; return gain }
        // 音量只在人声频段量（D-029L）：低频杂音、高频嘶声不算“说话有多响”，也不算“底噪有多响”
        var bs = 0.0
        for (i in 0 until n) {
            val x0 = x[i].toDouble()
            val y1 = HB0 * x0 + h1
            h1 = HB1 * x0 - HA1 * y1 + h2
            h2 = HB2 * x0 - HA2 * y1
            val y2 = LB0 * y1 + l1
            l1 = LB1 * y1 - LA1 * y2 + l2
            l2 = LB2 * y1 - LA2 * y2
            bs += y2 * y2
        }
        val r = sqrt(bs / n).toFloat()
        hush = if (r < SILENT) hush + 1 else 0
        rms[pos] = r
        pos = (pos + 1) % SPAN
        if (count < SPAN) count++
        System.arraycopy(rms, 0, ordered, 0, count)
        java.util.Arrays.sort(ordered, 0, count)
        val top = ordered[count - 1 - count / SKIP]
        val low = ordered[0]
        var want = 1f
        if (count >= MIN_WINDOWS && top > 0f) {
            need = TARGET / top
            want = minOf(need, MAX, NOISE_CEIL / maxOf(low, 1e-7f)).coerceAtLeast(1f)
            quiet = if (r < low * GATE) quiet + 1 else 0
            snrDb = if (low > 0f) (20.0 * kotlin.math.log10((top / low).toDouble())).toFloat() else Float.NaN
        }
        boost = if (want >= boost) minOf(want, boost * RISE) else want
        if (hush > HUSH) {
            x.fill(0f, 0, n)
            gain = 1f
            return 1f
        }
        var g = if (quiet > HANG) 1f else boost
        // 这一窗太响被压下来时整窗直接用压低后的倍数（D-031L）：从旧倍数慢慢过渡的话，窗的前半截还是按旧倍数放大，一声响照样冲到很响
        val limited = full * g > LIMIT
        if (limited) g = maxOf(LIMIT / full, 1f)
        val prev = gain
        gain = g
        if (g == 1f && prev == 1f) return g
        val from = if (limited && g < prev) g else prev
        val step = (g - from) / n
        for (i in 0 until n) {
            val y = x[i] * (from + step * i)
            x[i] = if (y > 1f) 1f else if (y < -1f) -1f else y
        }
        return g
    }

    fun reset() {
        count = 0
        pos = 0
        quiet = 0
        hush = HUSH
        h1 = 0.0; h2 = 0.0; l1 = 0.0; l2 = 0.0
        boost = 1f
        gain = 1f
        snrDb = Float.NaN
        need = 1f
    }
}

/**
 * 滤掉 120 Hz 以下的声音再交给说话检测和识别（D-029L，用户 12-23 同意：“交给识别的声音只滤掉最低频”）。
 * 手机外放、桌面震动、风声的能量多在 100 Hz 以下，真机录音里这一截比人声主频带还响；人声基本不在这里，滤掉对识别没坏处
 * （真机 22 段录音本地重识别，词错误率 33.0% → 28.9%）。二阶巴特沃斯高通，原地处理；和 tests/speech_e2e/app_chain.py 的 LowCut 同一组系数。
 */
class LowCut {
    private var z1 = 0.0
    private var z2 = 0.0

    fun push(x: FloatArray, n: Int = x.size) {
        for (i in 0 until n) {
            val v = x[i].toDouble()
            val y = B0 * v + z1
            z1 = B1 * v - A1 * y + z2
            z2 = B2 * v - A2 * y
            x[i] = y.toFloat()
        }
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }

    private companion object {
        const val B0 = 0.9672272827147773
        const val B1 = -1.9344545654295546
        const val B2 = 0.9672272827147773
        const val A1 = -1.9333802258799302
        const val A2 = 0.9355289049791784
    }
}
