package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.PauseDefaults
import com.offlinetranslator.app.core.SpeechHold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** R67：停顿判断默认值按语言定，不再一律 1 秒；朗读仍等安静满 1 秒 */
class PauseDefaultsTest {
    @Test
    fun perLanguage() {
        assertEquals(0.8f, PauseDefaults.secondsFor(Lang.ZH), 0f)
        assertEquals(0.8f, PauseDefaults.secondsFor(Lang.EN), 0f)
        assertEquals(0.7f, PauseDefaults.secondsFor(Lang.KO), 0f)
        for (l in listOf(Lang.JA, Lang.VI, Lang.TH, Lang.LO)) assertEquals(0.6f, PauseDefaults.secondsFor(l), 0f)
        for (l in Lang.entries) assertTrue(PauseDefaults.secondsFor(l) in 0.6f..0.8f)
    }

    @Test
    fun autoModeTakesLonger() {
        assertEquals(0.8f, PauseDefaults.secondsFor(listOf(Lang.ZH, Lang.VI)), 0f)
        assertEquals(0.7f, PauseDefaults.secondsFor(listOf(Lang.JA, Lang.KO)), 0f)
    }

    @Test
    fun speakingStillWaitsOneSecond() {
        assertEquals(400.0, SpeechHold.settleMs(0.6f).toDouble(), 2.0)
        assertEquals(0L, SpeechHold.settleMs(1.0f))
        assertEquals(0L, SpeechHold.settleMs(1.5f))
    }
}
