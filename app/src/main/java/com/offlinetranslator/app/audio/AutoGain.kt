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
 * 6. 记着的倍数往上每窗最多涨 [RISE] 倍（约 1 秒涨 16 dB），往下马上降；窗内从旧倍数线性过渡到新倍数，不产生咔哒声；
 * 7. 开始收音满 1 秒那一刻例外：直接到位，头 1 秒放大后再给说话检测补听一遍（[settle]，D-017D）。
 *
 * 和 tests/speech_e2e/app_chain.py 的 AutoGain 同一套规则（AutoGainTest 用同样的例子核对）。
 */
/** [keepHead] = 记住开头几秒没放大的录音，[head] 用 */
class AutoGain(private val keepHead: Boolean = false) {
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
         * 人声频段连着 [HUSH] 窗都不到这么响 = 没有声音，交出全 0（D-001D 12-27）：几乎静音的麦克风（模拟器、被静音）
         * 偶尔跳一下的杂音放大 32 倍后被当成有人说话，切出一段，后面的话并了进去。
         * 开麦后还没听到过比 [SILENT_START]（约 −86 dBFS）响的声音时按它算；听到过就放宽到 [SILENT]（约 −90 dBFS）——
         * 一直按 −86 算会误伤特别小声的话（说话 −71 dBFS 的录音每段多漏 2～7 句），−90 在 −74 以上一句不多漏
         */
        const val SILENT_START = 5e-5f
        const val SILENT = 3e-5f
        const val HUSH = 10
        /** 最响的 1/SKIP（八分之一，约 1 秒）不算数：D-031L 从 5% 加大，现场每隔一两秒一声 0.2 秒的短响也不压低倍数 */
        const val SKIP = 8
        /** 单窗放大后的均方根上限（约 −20 dBFS，比“说话那么响”高 6 dB）：D-031L 从 0.25 降下来，短响放大后不再比人声响 14 dB 把说话检测带偏 */
        const val LIMIT = 0.10f
        /** 开头这一截最多记这么久（[head]）：倍数从 1 涨到 [MAX] 约 3 秒 */
        private const val HEAD_WINDOWS = 160
        /** 不到 1 秒就停下时（按一下说“好的”），至少有这么多窗才量得出该放大多少（[settle]） */
        private const val SETTLE_WINDOWS = 8
    }

    private val band = VoiceBand()

    /** 开始收音以来没放大的录音（只记 [HEAD_WINDOWS] 窗）；[late] = 记满那一刻补平好的，等 [head] 来取 */
    private var raw: FloatArray? = null
    private var rawN = 0
    private var late: FloatArray? = null
    private var want = 1f
    private var settled = false
    /** 开头已经按放大到位交过一遍（[settle]） */
    private var lifted = false

    /**
     * 开始收音以来的录音按现在该有的倍数一样大地放大（D-002D，12-27 真机“八月初八”没出）：倍数要攒 1 秒、再爬 2 秒才到位，
     * 开头几个字比后面轻 20～30 dB，稍有一点杂音识别就整个跳过它们。说话检测照旧听逐窗放大的，送识别的换成这一份。
     * 模拟很小声时开麦就说：英语 212 句词错 29.7 → 26.7%、一个字没出 8 → 1 句，中文 204 句开头 5 个字错 6.2 → 4.5%。
     * 前 5 秒里随时能取，之后只能再取一次；不用放大时是 null。
     */
    fun head(): FloatArray? {
        val x = raw ?: return late.also { late = null }
        val k = want
        // 没放大过就不用换；放大过、后来发现够响（开麦先静了一会再正常说话）的换回原声，头几个字不留放大过头的样子
        if (k <= 1f && !lifted) return null
        val out = x.copyOf(rawN)
        for (a in 0 until rawN step 512) {
            val b = minOf(a + 512, rawN)
            var sum = 0.0
            for (i in a until b) sum += out[i].toDouble() * out[i]
            val g = minOf(k, LIMIT / maxOf(sqrt(sum / (b - a)).toFloat(), 1e-7f)).coerceAtLeast(1f)
            for (i in a until b) out[i] = (out[i] * g).coerceIn(-1f, 1f)
        }
        return out
    }

    /**
     * 每处理完一窗叫一次：开始收音满 [MIN_WINDOWS] 窗那一刻（[last] = 收音停了，不满也算）倍数直接到位，不再从 1 慢慢爬 2 秒，
     * 返回到这时为止、一样大地放大过的录音，说话检测从头补听；其余时候、不用放大时是 null（D-017D）。
     * 原来每次开麦（每按一次按钮）头 3 秒都放大不够，录音极小时三秒内说完的短句说话检测认不出，整句不出：
     * 泰、韩 400 句人声压低 40 dB，一段没切出 32 → 16 句，剩下的多半比底噪还小；只有噪声时切出的段不多。
     */
    fun settle(last: Boolean = false): FloatArray? {
        if (settled || raw == null || count < (if (last) SETTLE_WINDOWS else MIN_WINDOWS)) return null
        settled = true
        if (count < MIN_WINDOWS) measure()
        if (want <= 1f) return null
        lifted = true
        boost = want
        gain = if (quiet > HANG) 1f else want
        return head()
    }

    /** 收音暂停过：前面的录音不接着算，倍数也早到位了 */
    fun dropHead() {
        raw = null
        late = null
    }

    private val rms = FloatArray(SPAN)
    private val ordered = FloatArray(SPAN)
    private var count = 0
    private var pos = 0
    private var quiet = 0
    private var hush = HUSH
    private var heard = false
    /** 记着的放大倍数（停顿里实际不放大，这个值不掉）：≥ 某个数说明录音整体很小声 */
    @Volatile var boost = 1f
        private set

    /** 放大前、人声频段里最近 8 秒“说话那么响”的窗比最轻的窗高多少 dB（D-032L）；攒不够 1 秒时是 NaN */
    @Volatile var snrDb = Float.NaN
        private set

    /** 说话那么响的窗要放大多少倍才到目标音量（不封顶；[boost] 封顶在 MAX，分不出“小声”和“很小声”）；攒不够时 1 */
    @Volatile var need = 1f
        private set

    /** 放大到 [MAX] 倍还不够响：说话人自己的轻重差别也留在录音里，不能再拿音量判断是不是旁人（BesideGate、BesideTail） */
    val capped: Boolean get() = need > MAX

    /** 现在的放大倍数（1 = 没放大） */
    @Volatile var gain = 1f
        private set

    /** 处理一窗（原地改 [x] 的前 [n] 个采样），返回这一窗结束时的放大倍数 */
    fun push(x: FloatArray, n: Int = x.size): Float {
        if (n <= 0) return gain
        raw?.let {
            if (rawN + n <= it.size) { System.arraycopy(x, 0, it, rawN, n); rawN += n } else { late = head(); raw = null }
        }
        var sum = 0.0
        for (i in 0 until n) sum += x[i].toDouble() * x[i]
        val full = sqrt(sum / n).toFloat()
        // 全是 0 的窗（刚开麦头几十毫秒，D-029L）不算数：算进去“底噪”就成了 0，停顿判断 8 秒内都不灵
        if (full == 0f) { hush++; return gain }
        // 音量只在人声频段量（D-029L）：低频杂音、高频嘶声不算“说话有多响”，也不算“底噪有多响”
        val r = band.rms(x, 0, n)
        if (r >= SILENT_START) heard = true
        hush = if (r < (if (heard) SILENT else SILENT_START)) hush + 1 else 0
        rms[pos] = r
        pos = (pos + 1) % SPAN
        if (count < SPAN) count++
        want = 1f
        if (count >= MIN_WINDOWS) {
            val low = measure()
            quiet = if (r < low * GATE) quiet + 1 else 0
        }
        boost = if (want >= boost) minOf(want, boost * RISE) else want
        if (hush > HUSH) {
            x.fill(0f, 0, n)
            raw?.fill(0f, rawN - n, rawN)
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

    /** 按听到的这些窗量该放大多少，返回最轻的一窗 */
    private fun measure(): Float {
        System.arraycopy(rms, 0, ordered, 0, count)
        java.util.Arrays.sort(ordered, 0, count)
        val top = ordered[count - 1 - count / SKIP]
        val low = ordered[0]
        if (top <= 0f) return 0f
        need = TARGET / top
        want = minOf(need, MAX, NOISE_CEIL / maxOf(low, 1e-7f)).coerceAtLeast(1f)
        snrDb = if (low > 0f) (20.0 * kotlin.math.log10((top / low).toDouble())).toFloat() else Float.NaN
        return low
    }

    fun reset() {
        settled = false
        lifted = false
        raw = if (keepHead) FloatArray(HEAD_WINDOWS * 512) else null
        rawN = 0
        late = null
        want = 1f
        count = 0
        pos = 0
        quiet = 0
        hush = HUSH
        heard = false
        band.reset()
        boost = 1f
        gain = 1f
        snrDb = Float.NaN
        need = 1f
    }
}

/** 人声频段（先高通 300 Hz 再低通 3400 Hz）的音量；一窗接一窗地喂 */
private class VoiceBand {
    private var h1 = 0.0
    private var h2 = 0.0
    private var l1 = 0.0
    private var l2 = 0.0

    fun rms(x: FloatArray, at: Int, n: Int): Float {
        var bs = 0.0
        for (i in at until at + n) {
            val x0 = x[i].toDouble()
            val y1 = HB0 * x0 + h1
            h1 = HB1 * x0 - HA1 * y1 + h2
            h2 = HB2 * x0 - HA2 * y1
            val y2 = LB0 * y1 + l1
            l1 = LB1 * y1 - LA1 * y2 + l2
            l2 = LB2 * y1 - LA2 * y2
            bs += y2 * y2
        }
        return sqrt(bs / n).toFloat()
    }

    fun reset() {
        h1 = 0.0; h2 = 0.0; l1 = 0.0; l2 = 0.0
    }

    private companion object {
        // 二阶巴特沃斯，16 kHz：高通 300 Hz、低通 3400 Hz（和 Python 对照同一组系数）
        const val HB0 = 0.9200661584291678
        const val HB1 = -1.8401323168583357
        const val HB2 = 0.9200661584291678
        const val HA1 = -1.8337326589246477
        const val HA2 = 0.8465319747920235
        const val LB0 = 0.22711796393486466
        const val LB1 = 0.45423592786972933
        const val LB2 = 0.22711796393486466
        const val LA1 = -0.2766646145182034
        const val LA2 = 0.185136470257662
    }
}

/**
 * 一段话送去识别前整段乘同一个倍数（H3，D-002D）：说话检测听 [AutoGain] 逐窗放大过的声音，识别听原声乘固定倍数——
 * 逐窗放大时停顿不放大、说话放大，句子里音量忽高忽低，识别差 1～2 点（字幕和文件回放，英语 26 段 35 分钟）；
 * 固定倍数也不改变这段的信噪比，“吵不吵”照原声判断。量法和 [AutoGain] 一样：人声频段每 512 个采样一窗，
 * 去掉最响的八分之一后最响的一窗放大到 [AutoGain.TARGET]，最多 [AutoGain.MAX] 倍，也不让最响的采样超过 [PEAK]；正常音量原样返回。
 * 量尺 tests/media_cap/front_bench.py 的 level 是同一套规则。
 */
object ClipGain {
    private const val WINDOW = 512
    private const val PEAK = 0.7f

    fun of(x: FloatArray): Float {
        val n = x.size / WINDOW
        if (n < 4) return 1f
        val band = VoiceBand()
        val rms = FloatArray(n) { band.rms(x, it * WINDOW, WINDOW) }
        rms.sort()
        var peak = 0f
        for (v in x) peak = maxOf(peak, kotlin.math.abs(v))
        return minOf(AutoGain.TARGET / maxOf(rms[n - 1 - n / AutoGain.SKIP], 1e-6f), AutoGain.MAX, PEAK / maxOf(peak, 1e-6f)).coerceAtLeast(1f)
    }

    /** 说话本来就够响（放大不到这么多倍）的段，送识别换回原声（[loud]） */
    const val LOUD = 2f

    /**
     * 这段原声 [raw] 本来就够响时返回该乘的倍数，不够响返回 null、照旧用逐窗放大过的（D-018D）。
     * 没人说话时倍数会慢慢爬高，正常音量一开口头约 1 秒被 [AutoGain.LIMIT] 压得一样响，前面背景里的人声也放大了，识别听错或多写字。
     */
    fun loud(raw: FloatArray): Float? = of(raw).takeIf { it < LOUD }

    fun scaled(x: FloatArray, k: Float): FloatArray = if (k == 1f) x else FloatArray(x.size) { (x[it] * k).coerceIn(-1f, 1f) }

    /** 原地放大，返回放大了多少倍 */
    fun apply(x: FloatArray): Float {
        val k = of(x)
        if (k > 1f) for (i in x.indices) x[i] *= k
        return k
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
