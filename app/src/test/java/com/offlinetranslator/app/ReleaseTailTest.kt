package com.offlinetranslator.app

import com.offlinetranslator.app.core.ReleaseTail
import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseTailTest {
    /** 喂一串概率，返回第几毫秒停（和 ptt_tail_bench.release_tail_ms 同样的例子） */
    private fun waitMs(probs: List<Float>, t: ReleaseTail = ReleaseTail()): Int {
        for (p in probs) if (t.feed(p)) return t.waitedMs
        return -1
    }

    @Test
    fun stopsAfterQuietRunOrMax() {
        // 松手时已经安静：连续 3 窗（96 ms）就停
        assertEquals(96, waitMs(listOf(0.01f, 0.02f, 0.05f, 0.9f)))
        // 松手时还在说最后一个字：说完再安静 96 ms
        assertEquals(64 + 96, waitMs(listOf(0.95f, 0.8f, 0.1f, 0.2f, 0.3f)))
        // 中间冒一下又安静：重新计
        assertEquals(32 * 6, waitMs(listOf(0.1f, 0.1f, 0.6f, 0.1f, 0.1f, 0.1f)))
        // 一直像说话（嘈杂处）：最多 350 ms，按窗算到 352
        assertEquals(352, waitMs(List(30) { 0.9f }))
        // 门限边上：等于 0.35 算说话
        assertEquals(32 * 4, waitMs(listOf(0.35f, 0.34f, 0.0f, 0.0f)))
    }
}
