package com.offlinetranslator.app

import com.offlinetranslator.app.asr.ThaiSpacer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** G2：泰语识别没空格，两个词元之间停了 ≥0.25 秒才补空格；停得短不补；对不上时不动原文（和 app_chain.th_spaced 同一套算法） */
class ThaiSpacerTest {
    private fun tone(sec: Double) = FloatArray((sec * 16000).toInt()) { (0.3 * sin(2 * PI * 200 * it / 16000)).toFloat() }
    private fun quiet(sec: Double) = FloatArray((sec * 16000).toInt()) { if (it % 2 == 0) 1e-4f else -1e-4f }

    @Test fun longPauseGetsSpace() {
        val x = tone(0.5) + quiet(0.4) + tone(0.5)
        assertEquals("ไปไหน มาครับ", ThaiSpacer.spaced(arrayOf(" ", "ไป", "ไหน", "มา", "ครับ"), floatArrayOf(0f, 0.1f, 0.3f, 0.95f, 1.15f), x))
    }

    @Test fun shortPauseNoSpace() {
        val x = tone(0.5) + quiet(0.12) + tone(0.5)
        assertEquals("ไปไหนมาครับ", ThaiSpacer.spaced(arrayOf(" ", "ไป", "ไหน", "มา", "ครับ"), floatArrayOf(0f, 0.1f, 0.3f, 0.65f, 0.85f), x))
    }

    @Test fun mismatchedTimesKeepOriginal() {
        assertNull(ThaiSpacer.spaced(arrayOf("ไป", "ไหน"), floatArrayOf(0f), tone(1.0)))
        assertNull(ThaiSpacer.spaced(arrayOf("ไป"), floatArrayOf(0f), tone(0.05)))
    }
}
