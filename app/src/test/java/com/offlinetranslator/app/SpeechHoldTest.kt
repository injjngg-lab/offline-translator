package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.SpeechHold
import com.offlinetranslator.app.core.SpeechHold.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    /** 手动结束录音：相邻的段拼成不超过上限的几块，顺序不变、一段不落 */
    @Test
    fun manualTakeIsPackedIntoChunks() {
        val sr = 16000
        assertEquals(listOf(listOf(0)), SpeechHold.packSegments(listOf(3 * sr), 20 * sr, sr / 3))
        assertEquals(
            listOf(listOf(0, 1, 2), listOf(3), listOf(4, 5)),
            SpeechHold.packSegments(listOf(6 * sr, 6 * sr, 6 * sr, 15 * sr, 6 * sr, 4 * sr), 20 * sr, sr / 3),
        )
        // 单独一段就超长（说话检测最长 25 秒一段）：自己成一块
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), SpeechHold.packSegments(listOf(2 * sr, 25 * sr, 2 * sr), 20 * sr, sr / 3))
        assertEquals(emptyList<List<Int>>(), SpeechHold.packSegments(emptyList(), 20 * sr, sr / 3))
    }

    /** 各块识别结果接成一整段：没听清的块跳过；全没听清就交回第一块 */
    @Test
    fun recognizedChunksAreJoined() {
        val unclear: (String) -> Boolean = { it.isBlank() || it == "嗯" }
        assertEquals("今天我想去海边，你要不要一起去？", SpeechHold.joinRecognized(listOf("今天我想去海边。", "", "你要不要一起去？"), Lang.ZH, unclear))
        assertEquals("I went to the beach, and then we had dinner.", SpeechHold.joinRecognized(listOf("I went to the beach.", "and then we had dinner."), Lang.EN, unclear))
        assertEquals("嗯", SpeechHold.joinRecognized(listOf("嗯", ""), Lang.ZH, unclear))
        assertEquals("", SpeechHold.joinRecognized(emptyList(), Lang.ZH, unclear))
    }

    @Test
    fun joinDropsTheBrokenHalfOfAWordCutBetweenTwoChunks() {
        // 真机 12-14：录音被硬切在词中间，两块各自听成一整个词
        assertEquals("you were with the manager and I didn't want to barge in",
            SpeechHold.join("you were with the manager", "ger and I didn't want to barge in", Lang.EN))
        assertEquals("And tonight I'd like you to kiss me",
            SpeechHold.join("And tonight", "night I'd like you to kiss me", Lang.EN))
        assertEquals("Max, you live in a flat, exactly wild night for the dog",
            SpeechHold.join("Max, you live in a flat, exactly", "ly wild night for the dog", Lang.EN))
        // 正常的重复（yeah, yeah）、完全不相干的两块照旧加逗号接上
        assertEquals("yeah, yeah, right", SpeechHold.join("yeah", "yeah, right", Lang.EN))
        assertEquals("I went home, and slept", SpeechHold.join("I went home.", "and slept", Lang.EN))
        // 中文不受影响
        assertEquals("今天天气很好，天气预报说明天下雨", SpeechHold.join("今天天气很好", "天气预报说明天下雨", Lang.ZH))
    }

    /** D-002H：停止收音交出的最后半句 = 提前那段 + 安静 → 截成提前那段；多了说话、不是前缀、太长就不截 */
    @Test
    fun trimToEarlyOnlyWhenTailIsSilence() {
        val early = FloatArray(1600) { (it % 7) * 0.01f }
        val tail = FloatArray(800)
        val whole = early + tail
        assertSame(early, SpeechHold.trimToEarly(whole, early, speechSinceEarly = false, maxExtraSamples = 1000))
        // 提前切句后又听到说话：多出来的不是安静
        assertNull(SpeechHold.trimToEarly(whole, early, speechSinceEarly = true, maxExtraSamples = 1000))
        // 多出来的太长（超过没满的停顿 + 补录）
        assertNull(SpeechHold.trimToEarly(whole, early, speechSinceEarly = false, maxExtraSamples = 500))
        // 起点不同（不是前缀）
        val other = FloatArray(1600) { (it % 5) * 0.01f } + tail
        assertNull(SpeechHold.trimToEarly(other, early, speechSinceEarly = false, maxExtraSamples = 1000))
        // 正式那段和提前那段一样长（停顿满了正式切句）：不用截，走原来的逐采样比对
        assertNull(SpeechHold.trimToEarly(early.copyOf(), early, speechSinceEarly = false, maxExtraSamples = 1000))
        // 正式那段更短：不截
        assertNull(SpeechHold.trimToEarly(early.copyOf(1000), early, speechSinceEarly = false, maxExtraSamples = 1000))
    }

    /** D-012D：杂音让上一句一直压着时，隔很久才说的不并进去；几秒内接着说的照并 */
    @Test
    fun farApartSentencesDoNotMerge() {
        assertFalse(SpeechHold.farApart(10_000, 12_500))
        assertFalse(SpeechHold.farApart(10_000, 15_000))
        assertTrue(SpeechHold.farApart(10_000, 17_000))
        assertFalse(SpeechHold.farApart(10_000, 9_000))   // 排着队一起来的
        assertFalse(SpeechHold.farApart(0, 99_000))       // 不知道上一句什么时候说完
    }
}
