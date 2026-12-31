package com.offlinetranslator.app

import com.offlinetranslator.app.diag.MicSourceProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class MicSourceProbeTest {
    private val sr = 16000

    /** 前 0.6 秒小底噪，后 2 秒一半时间有响声：人声只看响的那一半，比底噪高约 40 dB */
    @Test
    fun speechVsNoise() {
        val quiet = sr * 6 / 10
        val x = FloatArray(quiet + sr * 2)
        for (i in x.indices) x[i] = 0.001f * sin(2 * PI * 50 * i / sr).toFloat()
        for (i in quiet until x.size) if ((i - quiet) / (sr / 4) % 2 == 0) x[i] = 0.1f * sin(2 * PI * 300 * i / sr).toFloat()
        val lv = MicSourceProbe.measure(x, quiet)
        assertEquals(-23.0, lv.speechDb, 1.0)   // 0.1 正弦的均方根 ≈ −23 dBFS
        assertEquals(-63.0, lv.noiseDb, 1.5)
        assertEquals(-20.0, lv.peakDb, 0.5)
        assertTrue(lv.snrDb > 35)
    }

    @Test
    fun silenceIsFloor() {
        val lv = MicSourceProbe.measure(FloatArray(sr), sr / 2)
        assertEquals(-120.0, lv.speechDb, 0.01)
        assertEquals(-120.0, lv.noiseDb, 0.01)
    }

    @Test
    fun unprocessedOnlyWhenSupported() {
        assertTrue(MicSourceProbe.candidates(false).none { it.first == "UNPROCESSED" })
        assertTrue(MicSourceProbe.candidates(true).any { it.first == "UNPROCESSED" })
        assertEquals("VOICE_RECOGNITION", MicSourceProbe.candidates(false).first().first)
    }
}
