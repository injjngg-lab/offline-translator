package com.offlinetranslator.app

import com.offlinetranslator.app.core.CaptionCut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class CaptionCutTest {
    private fun tone(n: Int, amp: Float) = FloatArray(n) { (amp * sin(it * 0.3)).toFloat() }

    @Test
    fun noCutBeforeSixSeconds() {
        val x = tone(16000 * 5, 0.5f)
        assertEquals(-1, CaptionCut.forcedCut(x, x.size))
    }

    @Test
    fun cutsAtQuietestPlaceInLastTwoSeconds() {
        val x = tone(16000 * 7, 0.5f)
        // 5.5–5.7 秒是静音
        for (i in (16000 * 5.5).toInt() until (16000 * 5.7).toInt()) x[i] = 0f
        val c = CaptionCut.forcedCut(x, x.size)
        assertTrue("切点 $c 应在静音段里", c in (16000 * 5.5).toInt()..(16000 * 5.7).toInt())
    }

    @Test
    fun cutStaysInSearchWindow() {
        val x = tone(16000 * 8, 0.5f)
        for (i in 0 until 16000) x[i] = 0f // 静音在很早以前，不该切到那里
        val c = CaptionCut.forcedCut(x, x.size)
        assertTrue(c >= 16000 * 6)
    }
}
