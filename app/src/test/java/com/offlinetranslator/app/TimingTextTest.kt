package com.offlinetranslator.app

import com.offlinetranslator.app.core.timingText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-005H：“每句耗时”一行——按住说话松手显示实际“松手后”，首字里分出等上一句/加载/判断语境（用户 12-22 真机截图） */
class TimingTextTest {
    private val ms = 1_000_000L

    @Test
    fun pauseSegmentShowsSilenceSetting() {
        val t = timingText(0.8f, 0, 0, 800 * ms, 800 * ms, 950 * ms, 1100 * ms, "hy-mt3-1.8b")
        assertEquals("停顿判断 0.8s · 识别 0.8s · 翻译 0.3s（hy-mt3-1.8b，首字 0.1s）", t)
    }

    @Test
    fun pushToTalkReleaseShowsActualWaitNotSetting() {
        val t = timingText(0.8f, 0, 0, 200 * ms, 200 * ms, 700 * ms, 1400 * ms, "hy-mt3-1.8b", releaseWaitNs = 30 * ms)
        assertTrue(t, t.startsWith("松手后 0.0s · "))
        assertFalse(t, t.contains("停顿判断"))
    }

    @Test
    fun waitsSplitOutOfFirstToken() {
        // 截图里那句：翻译 8.0s、首字 7.4s——现在写出其中多少是等加载、判断语境
        val t = timingText(0.8f, 0, 0, 800 * ms, 800 * ms, 8200 * ms, 8800 * ms, "mt-vnx-0.6b-adult-r1-q4_0",
            waits = Triple(20 * ms, 6500 * ms, 300 * ms))
        assertTrue(t, t.contains("首字 7.4s：其中加载模型 6.5s、判断语境 0.3s）"))
        assertFalse(t, t.contains("等上一句"))   // 不到 0.1 秒不显示
    }

    @Test
    fun noWaitsNoExtraText() {
        val t = timingText(0.8f, 0, 0, 100 * ms, 100 * ms, 600 * ms, 1200 * ms, "x", waits = Triple(0L, 10 * ms, 20 * ms))
        assertTrue(t, t.endsWith("（x，首字 0.5s）"))
    }
}
