package com.offlinetranslator.app

import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.audio.afterCut
import com.offlinetranslator.app.core.Lang
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** D-007H 长段先切：正式那路切出的整段去掉已经先交出去的部分，不重复、不丢 */
class LongTurnCutTest {
    private val seg = FloatArray(10) { it.toFloat() }

    @Test fun noOverlapKeepsSegment() {
        assertSame(seg, afterCut(100, seg, -1))
        assertSame(seg, afterCut(100, seg, 100))
    }

    @Test fun trimsAlreadySentPrefix() {
        assertArrayEquals(floatArrayOf(4f, 5f, 6f, 7f, 8f, 9f), afterCut(100, seg, 104), 0f)
    }

    @Test fun allSentGivesNull() {
        assertNull(afterCut(100, seg, 110))
        assertNull(afterCut(100, seg, 200))
    }

    /** D-008H：长段先切门槛 2 秒，可能说日语时 3 秒（日语句中停顿多） */
    @Test fun cutSecondsByLanguage() {
        assertEquals(2f, AudioCapture.longTurnCutSeconds(listOf(Lang.ZH)), 0f)
        assertEquals(2f, AudioCapture.longTurnCutSeconds(listOf(Lang.ZH, Lang.TH)), 0f)
        assertEquals(3f, AudioCapture.longTurnCutSeconds(listOf(Lang.JA)), 0f)
        assertEquals(3f, AudioCapture.longTurnCutSeconds(listOf(Lang.ZH, Lang.JA)), 0f)
    }
}
