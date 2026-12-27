package com.offlinetranslator.app.core

/**
 * 实时字幕的切段节奏（R55 V1）：参数和 tests/media_cap/caption_bench.py 的 roll 做法相同（云端基线：
 * 出字中位 0.3–0.7 秒，见 roadmap 三之〇V）。
 *
 * - 说话中每 [TICK_MS] 把还没定稿的这段重新识别一次出灰字（识别忙就跳过这一拍）；
 * - 停顿（说话检测判定说完）就定稿这段；
 * - 一直不停（影视、歌曲常见）超过 [CUT_MS] 就在最近 [SEARCH_MS] 里最安静的 100 毫秒处切一刀定稿，剩下的接着听。
 */
object CaptionCut {
    const val RATE = 16000
    const val TICK_MS = 500
    const val CUT_MS = 6000
    const val SEARCH_MS = 2000
    /** 没定稿的声音短于这个就不出灰字（太短识别不出东西，白占识别） */
    const val MIN_GRAY_MS = 600
    /** 定稿时短于这个的尾巴直接丢（只是呼吸、杂音） */
    const val MIN_FINAL_MS = 100
    /**
     * 双门槛说话检测（D-011V）：高门槛判说完、低门槛判开始；同 front_bench.CAPTION["T"]。
     * 低门槛（TEN，D-002D）：0.3 几乎不漏句，但纯音乐、餐厅人声有 95% 的时间当成说话、白白识别；0.4 错字一样、降到约 74%
     */
    const val VAD_HIGH = 0.5f
    const val VAD_LOW = 0.4f

    /** [from, to) 里 100 毫秒能量最低处（采样点，半帧步进），同 caption_bench.quiet_cut */
    fun quietCut(x: FloatArray, from: Int, to: Int, rate: Int = RATE): Int {
        val f = rate / 10
        var best = Double.MAX_VALUE
        var at = to
        var s = from
        val last = maxOf(from + 1, to - f)
        while (s < last) {
            var e = 0.0
            val end = minOf(s + f, x.size)
            for (i in s until end) e += x[i].toDouble() * x[i]
            e /= maxOf(1, end - s)
            if (e < best) { best = e; at = s + f / 2 }
            s += f / 2
        }
        return at.coerceIn(from, to)
    }

    /** 没定稿的这段该不该强制切；该切返回切点（相对这段开头的采样点），否则 -1 */
    fun forcedCut(open: FloatArray, n: Int, rate: Int = RATE): Int {
        if (n < CUT_MS * rate / 1000) return -1
        val lo = maxOf(0, n - SEARCH_MS * rate / 1000)
        return quietCut(open, lo, n, rate)
    }
}
