package com.offlinetranslator.app.cut

/**
 * 很小声时能不能用更低的门槛（[CutKit.FAINT]）：最近 [KEEP] 秒内确实听到过人说话才行（D-001D 12-27）。
 * 安静房间里没人说话时，底噪也会被放大到 32 倍，说话检测给它的分在 0.3～0.4，直接降门槛会把底噪当成有人一直在说
 * （白噪、粉噪、低频噪 −60～−80 dB 平均 29% 的时间误报，最高 90%）；底噪的分到不了 0.5，人声隔一会儿就会到。
 * 加上这一条误报回到 0.3%，团播真机通道模拟 −61 / −64 dB 照样盖住 99.7 / 96.2%（一直降是 99.7 / 96.6，不降是 97.9 / 86.9）。
 */
class FaintGate(private val threshold: Float = SURE) {
    private var run = 0
    private var since = Int.MAX_VALUE

    /** 来一窗：[p] = 说话检测的原始分。返回这一窗要不要用更低的门槛 */
    fun allow(p: Float, faint: Boolean): Boolean {
        run = if (p >= threshold) run + 1 else 0
        if (run >= SURE_WINDOWS) since = 0 else if (since < Int.MAX_VALUE) since++
        return faint && since <= KEEP * SmartCut.RATE / SmartCut.WINDOW
    }

    fun reset() { run = 0; since = Int.MAX_VALUE }

    companion object {
        const val SURE = 0.5f
        const val SURE_WINDOWS = 2
        const val KEEP = 10
    }
}
