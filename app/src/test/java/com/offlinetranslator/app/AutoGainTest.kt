package com.offlinetranslator.app

import com.offlinetranslator.app.audio.AutoGain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 录音太小声时自动放大（D-026L）。例子和数字同 tests/speech_e2e/app_chain.py 的 AutoGain（Python 算出来的） */
class AutoGainTest {
    private fun win(a: Float) = FloatArray(512) { if (it % 2 == 0) a else -a }

    @Test
    fun normalLevelIsLeftUntouched() {
        val g = AutoGain()
        repeat(100) {
            val x = win(0.1f)
            assertEquals(1f, g.push(x), 0f)
            assertEquals(0.1f, x[0], 0f)
            assertEquals(-0.1f, x[511], 0f)
        }
    }

    @Test
    fun quietSpeechIsRaisedPausesAreNotAndLoudSoundDropsAtOnce() {
        val g = AutoGain()
        val seq = List(35) { 0.003f } + List(10) { 0.0003f } + List(3) { 0.003f } + List(2) { 0.2f }
        val gains = ArrayList<Float>()
        val last = ArrayList<Float>()
        for (a in seq) {
            val x = win(a)
            gains += g.push(x)
            last += kotlin.math.abs(x[511])
        }
        // 前 1 秒不动，之后每窗涨 6%
        assertEquals(1f, gains[29], 1e-6f)
        assertEquals(1.06f, gains[30], 1e-4f)
        assertEquals(1.33823f, gains[34], 1e-3f)
        assertEquals(0.004014f, last[34], 1e-5f)
        // 停顿：先留几窗（词尾），之后不放大
        assertEquals(1.41852f, gains[35], 1e-3f)
        assertEquals(1f, gains[41], 0f)
        assertEquals(0.0003f, last[42], 1e-6f)
        // 又开口：接着涨
        assertEquals(1.06f, gains[45], 1e-4f)
        assertEquals(1.19102f, gains[47], 1e-3f)
        // 突然很响：马上回到 1 倍，不削波
        assertEquals(1f, gains[48], 0f)
        assertTrue(last[48] <= 0.21f)
        assertEquals(0.2f, last[49], 0f)
    }

    @Test
    fun veryQuietSpeechGetsAboutTenTimes() {
        // 真机那种：人声约 −50 dBFS（最响的窗 0.006），底噪 −65 dBFS（0.00056）：放大约 8 倍，底噪放大后不超过 −45 dBFS
        val g = AutoGain()
        var gain = 1f
        repeat(400) { i -> gain = g.push(win(if (i % 20 < 14) 0.006f else 0.00056f)) }
        val speech = win(0.006f)
        gain = g.push(speech)
        assertTrue("放大 $gain 倍", gain in 7f..10.1f)
        assertTrue(kotlin.math.abs(speech[511]) > 0.04f)
    }
}
