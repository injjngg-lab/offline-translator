package com.offlinetranslator.app

import com.offlinetranslator.app.cut.FaintGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 很小声时放宽说话检测的门槛，不能把没人说话的底噪也放进来（同一组数在 tests/speech_e2e/test_faint_gate.py） */
class FaintGateTest {
    @Test
    fun noiseAloneNeverOpens() {
        val g = FaintGate()
        repeat(2000) { assertFalse(g.allow(if (it % 7 == 0) 0.49f else 0.36f, true)) }
        // 偶尔蹦一窗高分也不算
        repeat(50) { assertFalse(g.allow(if (it % 10 == 0) 0.9f else 0.3f, true)) }
    }

    @Test
    fun speechOpensForTenSeconds() {
        val g = FaintGate()
        assertFalse(g.allow(0.6f, true))
        assertTrue(g.allow(0.6f, true))
        assertEquals(312, (1..400).count { g.allow(0.33f, true) })
        assertFalse(g.allow(0.33f, true))
        g.allow(0.7f, true); g.allow(0.7f, true)
        assertFalse("声音不小就用平常的门槛", g.allow(0.33f, false))
        assertTrue(g.allow(0.33f, true))
        g.reset()
        assertFalse(g.allow(0.33f, true))
    }
}
