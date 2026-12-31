package com.offlinetranslator.app.cut

/**
 * 边说边出的草稿多久认一次（D-021D，省电）。厨房、风雨、街边这类没人说话的声音也常被当成有人在说，原来每半秒把整段重认一遍，
 * 认出来全是空的。这一段到现在为止听着不像人声（说话检测最高的 [TOP] 窗平均不到 [SURE]），而且上一次草稿一个字也没认出来，
 * 就先隔 [SLOW] 秒认一次；一听清楚人声、或者认出了字，马上回到半秒一次。
 * 只少认草稿，说完照样整段认一遍，不丢话。收音线程调 [window] / [due]，识别线程调 [heard]。
 */
class DraftPace {
    private val recent = FloatArray(LOOK)
    private var at = 0
    private val top = FloatArray(TOP)
    private var open = false
    private var asked = false
    @Volatile private var blank = false

    /** 来一窗：[p] = 说话检测的原始分，[speaking] = 正式那路现在算不算有人在说 */
    fun window(p: Float, speaking: Boolean) {
        recent[at] = p
        at = (at + 1) % LOOK
        if (speaking && !open) {
            // 认定开口要先听一小会儿，那几窗也算
            top.fill(0f); recent.forEach(::keep); asked = false; blank = false
        } else if (speaking) keep(p)
        open = speaking
    }

    private fun keep(p: Float) {
        var low = 0
        for (i in 1 until TOP) if (top[i] < top[low]) low = i
        if (p > top[low]) top[low] = p
    }

    /** 离上次草稿又录了 [since] 个采样，该不该再认一次 */
    fun due(since: Int): Boolean = since >= if (slow) SLOW * SmartCut.RATE else SmartCut.RATE / 2

    /** 现在是不是在放慢 */
    val slow: Boolean get() = blank && top.average() < SURE

    /** 刚交出去一次草稿 */
    fun sent() { asked = true }

    /** 草稿认出来有没有字；这段还没交过草稿时是上一段晚到的结果，不算 */
    fun heard(any: Boolean) { if (asked) blank = !any }

    fun reset() { recent.fill(0f); top.fill(0f); at = 0; open = false; asked = false; blank = false }

    companion object {
        const val TOP = 4
        const val SURE = 0.6f
        const val SLOW = 2
        private const val LOOK = 12
    }
}
