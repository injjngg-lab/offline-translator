package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.SpeechHold
import com.offlinetranslator.app.core.SpeechHold.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechHoldTest {
    @Test
    fun joinChinese() {
        assertEquals("屁股抬起来，腿抬高", SpeechHold.join("屁股抬起来。", "腿抬高", Lang.ZH))
        assertEquals("屁股抬起来，腿抬高。", SpeechHold.join("屁股抬起来", "腿抬高。", Lang.ZH))
        // 前半段以问号、逗号结尾时保留原标点，不再加逗号
        assertEquals("你在干嘛？想我了吗？", SpeechHold.join("你在干嘛？", "想我了吗？", Lang.ZH))
        assertEquals("今天晚上，我们去吃饭", SpeechHold.join("今天晚上，", "我们去吃饭", Lang.ZH))
    }

    @Test
    fun joinOtherLanguages() {
        assertEquals("I was thinking, maybe we could go out", SpeechHold.join("I was thinking.", "maybe we could go out", Lang.EN))
        assertEquals("Are you sure? I can wait", SpeechHold.join("Are you sure?", "I can wait", Lang.EN))
        assertEquals("今日は、早く帰る", SpeechHold.join("今日は。", "早く帰る", Lang.JA))
        assertEquals("วันนี้ ไปไหนดี", SpeechHold.join("วันนี้", "ไปไหนดี", Lang.TH))
        assertEquals("오늘은, 집에 갈게", SpeechHold.join("오늘은.", "집에 갈게", Lang.KO))
        assertEquals("Hôm nay, anh về sớm", SpeechHold.join("Hôm nay. ", " anh về sớm", Lang.VI))
    }

    @Test
    fun joinEmptyParts() {
        assertEquals("你好", SpeechHold.join("", "你好", Lang.ZH))
        assertEquals("你好。", SpeechHold.join("你好。", "  ", Lang.ZH))
        assertEquals("你好", SpeechHold.join("。", "你好", Lang.ZH))
    }

    @Test
    fun holdOnlyWhileUserStillTalkingAndNothingSpokenYet() {
        assertTrue(SpeechHold.shouldHold(alreadySpokeSome = false, userSpeaking = true, laterSegmentQueued = false))
        assertTrue(SpeechHold.shouldHold(alreadySpokeSome = false, userSpeaking = false, laterSegmentQueued = true))
        assertFalse(SpeechHold.shouldHold(alreadySpokeSome = false, userSpeaking = false, laterSegmentQueued = false))
        assertFalse(SpeechHold.shouldHold(alreadySpokeSome = true, userSpeaking = true, laterSegmentQueued = true))
    }

    @Test
    fun mergeRules() {
        assertTrue(SpeechHold.canMerge(sameSpeaker = true, unclear = false, sameGeneration = true))
        assertFalse(SpeechHold.canMerge(sameSpeaker = false, unclear = false, sameGeneration = true))
        assertFalse(SpeechHold.canMerge(sameSpeaker = true, unclear = true, sameGeneration = true))
        assertFalse(SpeechHold.canMerge(sameSpeaker = true, unclear = false, sameGeneration = false))
    }

    @Test
    fun releasesAfterContinuousQuiet() {
        val t = SpeechHold.QuietTracker(quietMs = 400, stuckMs = 30_000)
        assertEquals(Decision.WAIT, t.update(0, hearing = true, queued = false, otherProcessing = false))
        assertEquals(Decision.WAIT, t.update(200, hearing = false, queued = false, otherProcessing = false))
        assertEquals(Decision.WAIT, t.update(400, hearing = false, queued = false, otherProcessing = false))
        assertEquals(Decision.RELEASE, t.update(600, hearing = false, queued = false, otherProcessing = false))
    }

    @Test
    fun quietTimerRestartsWhenSpeechResumesOrSegmentArrives() {
        val t = SpeechHold.QuietTracker(quietMs = 400, stuckMs = 30_000)
        assertEquals(Decision.WAIT, t.update(0, hearing = false, queued = false, otherProcessing = false))
        assertEquals(Decision.WAIT, t.update(300, hearing = true, queued = false, otherProcessing = false))
        assertEquals(Decision.WAIT, t.update(500, hearing = false, queued = false, otherProcessing = false))
        // 后半句已经排队/正在处理：不放行，等它决定合并
        assertEquals(Decision.WAIT, t.update(700, hearing = false, queued = true, otherProcessing = false))
        assertEquals(Decision.WAIT, t.update(5000, hearing = false, queued = false, otherProcessing = true))
        assertEquals(Decision.WAIT, t.update(5200, hearing = false, queued = false, otherProcessing = false))
        assertEquals(Decision.RELEASE, t.update(5600, hearing = false, queued = false, otherProcessing = false))
    }

    @Test
    fun stuckHearingIsForceReleased() {
        val t = SpeechHold.QuietTracker(quietMs = 400, stuckMs = 30_000)
        assertEquals(Decision.WAIT, t.update(0, hearing = true, queued = false, otherProcessing = false))
        assertEquals(Decision.WAIT, t.update(29_000, hearing = true, queued = false, otherProcessing = false))
        assertEquals(Decision.STUCK, t.update(30_000, hearing = true, queued = false, otherProcessing = false))
    }

    @Test
    fun mergeLengthLimit() {
        assertTrue(SpeechHold.withinMergeLimit("我".repeat(160), Lang.ZH))
        assertFalse(SpeechHold.withinMergeLimit("我".repeat(161), Lang.ZH))
        assertTrue(SpeechHold.withinMergeLimit("a".repeat(480), Lang.EN))
        assertFalse(SpeechHold.withinMergeLimit("a".repeat(481), Lang.TH))
    }
}
