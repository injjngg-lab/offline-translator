package com.offlinetranslator.app

import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.audio.BesideTail
import com.offlinetranslator.app.audio.afterCut
import com.offlinetranslator.app.core.Lang
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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

    /** 按 (秒, 音量) 拼一段，最后 [rest] 秒是没交出去的 */
    private fun tail(rest: Double, vararg parts: Pair<Double, Float>): Boolean {
        val x = parts.flatMap { (sec, a) -> List((sec * 16000).toInt()) { a } }.toFloatArray()
        return BesideTail.only(x, (rest * 16000).toInt())
    }

    /** D-011D：先切后剩下的只有旁边很轻的人声就不交（和 tests/speech_e2e/test_beside_gate.py 同一组数） */
    @Test fun softTailIsNotAnotherSentence() {
        assertTrue(tail(0.8, 2.0 to 0.1f, 0.4 to 0.01f, 0.8 to 0.012f))      // 停下后一直是低 18 dB 的旁人声
        assertFalse(tail(0.8, 2.0 to 0.1f, 0.4 to 0.03f, 0.8 to 0.03f))      // 只轻 10 dB：说话的人声音变轻
        assertFalse(tail(0.8, 2.0 to 0.1f, 0.4 to 0.0005f, 0.8 to 0.01f))    // 从安静里冒出来：远的那位接了一句短话
        assertFalse(tail(1.2, 2.0 to 0.1f, 0.4 to 0.01f, 0.4 to 0.0005f, 0.8 to 0.01f)) // 旁人声停了、远的那位才开口
        assertFalse(tail(0.05, 2.0 to 0.1f, 0.05 to 0.001f))                 // 太短不判
    }
}
