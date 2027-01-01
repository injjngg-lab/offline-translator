package com.offlinetranslator.app

import com.offlinetranslator.app.cut.DraftPace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 没人说话的背景声少认几次草稿（D-021D）；有人说话时一次都不能少 */
class DraftPaceTest {
    private val hop = 512
    private val rate = 16000

    /** 一段 [sec] 秒、说话检测一直给 [p] 分的声音，草稿认出来有没有字由 [any] 定；返回交了几次草稿 */
    private fun drafts(pace: DraftPace, sec: Double, p: (Int) -> Float, any: (Int) -> Boolean): Int {
        var since = 0
        var n = 0
        for (k in 0 until (sec * rate / hop).toInt()) {
            pace.window(p(k), true)
            since += hop
            if (pace.due(since)) { since = 0; pace.sent(); n++; pace.heard(any(n)) }
        }
        return n
    }

    @Test
    fun blankNoiseIsDraftedLess() {
        // 8 秒的杂音：半秒一次要认 15 次，现在第一次照旧、认出来是空的就两秒一次
        assertEquals(4, drafts(DraftPace(), 8.0, { 0.45f }, { false }))
    }

    @Test
    fun speechIsNeverSlowed() {
        // 说话检测听得清：草稿一时没认出字也不放慢
        assertEquals(15, drafts(DraftPace(), 8.0, { if (it % 3 == 0) 0.9f else 0.3f }, { false }))
        // 说得很小声、检测拿不准，但认得出字：也不放慢
        assertEquals(15, drafts(DraftPace(), 8.0, { 0.45f }, { true }))
    }

    @Test
    fun realVoiceAfterNoiseGoesBackAtOnce() {
        val pace = DraftPace()
        pace.window(0.45f, true)
        pace.sent(); pace.heard(false)
        assertTrue(pace.slow)
        repeat(DraftPace.TOP) { pace.window(0.9f, true) }
        assertFalse(pace.slow)
        assertTrue(pace.due(rate / 2))
    }

    @Test
    fun lateAnswerOfTheLastPieceDoesNotSlowTheNext() {
        val pace = DraftPace()
        pace.window(0.45f, true); pace.sent()
        pace.window(0.1f, false)
        pace.window(0.45f, true)
        pace.heard(false)   // 上一段的草稿这时才认完
        assertFalse(pace.slow)
        // 没说话那几窗里最清楚的也算进下一段：认定开口本来就晚一拍
        repeat(4) { pace.window(0.9f, false) }
        pace.window(0.45f, true); pace.sent(); pace.heard(false)
        assertFalse(pace.slow)
    }
}
