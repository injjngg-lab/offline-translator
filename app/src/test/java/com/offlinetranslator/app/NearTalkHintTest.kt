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
        assertEquals(NearTalkHint.TEXT, h.onSegment(11.0, min))
        // 冷却期内继续吵也不再提示
        repeat(5) { assertNull(h.onSegment(5.0, (2 + it) * min)) }
    }

    @Test fun afterCooldownHintsAgainButAtMostThreeTimes() {
        val h = NearTalkHint()
        var t = 0L
        var n = 0
        repeat(40) {
            if (h.onSegment(6.0, t) != null) n++
            t += 4 * min
        }
        assertEquals(NearTalkHint.MAX_PER_SESSION, n)
    }

    @Test fun unknownSnrIgnored() {
        val h = NearTalkHint()
        assertNull(h.onSegment(null, 0))
        assertNull(h.onSegment(5.0, min))
        assertNull(h.onSegment(null, 2 * min))
        assertNotNull(h.onSegment(5.0, 3 * min))
    }
}
