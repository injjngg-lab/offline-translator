package com.offlinetranslator.app

import com.offlinetranslator.app.core.NearTalkHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NearTalkHintTest {
    private val min = 60_000L

    @Test fun quietNeverHints() {
        val h = NearTalkHint()
        repeat(20) { assertNull(h.onSegment(30.0, it * min)) }
    }

    @Test fun oneNoisySegmentDoesNotHint() {
        val h = NearTalkHint()
        assertNull(h.onSegment(8.0, 0))
        assertNull(h.onSegment(25.0, min))
        assertNull(h.onSegment(25.0, 2 * min))
        assertNull(h.onSegment(8.0, 3 * min))   // 最近三段里只有一段吵
    }

    @Test fun twoOfThreeNoisyHintsOnce() {
        val h = NearTalkHint()
        assertNull(h.onSegment(9.0, 0))
        assertEquals(NearTalkHint.TEXT, h.onSegment(8.0, min))
        // 冷却期内继续吵也不再提示
        repeat(5) { assertNull(h.onSegment(5.0, (2 + it) * min)) }
    }

    @Test fun atMostOncePerSession() {
        // 用户 12-29：一次使用过程中只提示一次
        val h = NearTalkHint()
        var t = 0L
        var n = 0
        repeat(40) {
            if (h.onSegment(6.0, t) != null) n++
            t += 15 * min
        }
        assertEquals(1, n)
    }

    @Test fun elevenToThirteenDbNoLongerHints() {
        // 门槛 13→10 dB：安静房间里离得稍远（估 11～12 dB）不再弹
        val h = NearTalkHint()
        repeat(10) { assertNull(h.onSegment(11.5, it * min)) }
    }

    @Test fun unknownSnrIgnored() {
        val h = NearTalkHint()
        assertNull(h.onSegment(null, 0))
        assertNull(h.onSegment(5.0, min))
        assertNull(h.onSegment(null, 2 * min))
        assertNotNull(h.onSegment(5.0, 3 * min))
    }
}
