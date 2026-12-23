package com.offlinetranslator.app.core

/**
 * 按住说话松手后还要录多久（D-003H，R29 提速 + 不截尾字）。
 *
 * 原来松手后固定再录 0.25 秒：说完停了一会儿才松手（最常见）时这 0.25 秒白等；最后一个字还没说完就松手
 * （拖长音、松得急）时又可能截掉尾字。现在松手后逐窗看说话检测模型给的“是说话”概率：连续 [quietMs] 毫秒
 * 都低于 [pQuiet] 就停，一直像在说话最多等 [maxMs]（嘈杂人声处常一直像在说话，上限定 0.35 秒，比原来固定 0.25 秒只多 0.1 秒）。
 *
 * **App 现在不用**（D-004H，用户 12-22“按住按钮结束录音为什么还要停顿判断”→松手立即停止收音）。留着规则和单测，
 * 以后要做“松手后补录”的可选项时直接用；测出的数字在报告里。
 *
 * 对照实现：tests/speech_e2e/ptt_tail_bench.py 的 release_tail_ms（改这里要同步改那边），实测见
 * tests/speech_e2e/reports/ptt-tail-d003h.md。
 */
class ReleaseTail(
    private val pQuiet: Float = P_QUIET,
    private val quietMs: Int = QUIET_MS,
    private val maxMs: Int = MAX_MS,
    private val frameMs: Int = FRAME_MS,
) {
    private var elapsed = 0
    private var run = 0

    /** 喂松手后的一窗（[frameMs] 毫秒）说话概率；返回 true = 该停止收音了 */
    fun feed(prob: Float): Boolean {
        elapsed += frameMs
        run = if (prob < pQuiet) run + frameMs else 0
        return run >= quietMs || elapsed >= maxMs
    }

    /** 已经等了多少毫秒（量耗时用） */
    val waitedMs get() = elapsed

    companion object {
        /** 一窗 512 采样 = 32 毫秒 */
        const val FRAME_MS = 32
        const val P_QUIET = 0.35f
        const val QUIET_MS = 96
        const val MAX_MS = 350
    }
}
