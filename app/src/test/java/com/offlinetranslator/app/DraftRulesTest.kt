package com.offlinetranslator.app

import com.offlinetranslator.app.core.DraftRules
import com.offlinetranslator.app.core.Para
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RW14 回放：长段话第二段起也要边说边出（用户 12-22 真机“下一段很长一段话它要等说完才显示”） */
class DraftRulesTest {
    @Test
    fun busyPipelineDoesNotBlockDraft() {
        // 前面有 2 段在排队、1 段在处理：草稿照出
        assertTrue(DraftRules.mayStart(drafting = false, queued = 2, processing = true))
        assertFalse(DraftRules.mayStart(drafting = true, queued = 0, processing = false))
    }

    @Test
    fun draftSurvivesUntilItsSpeechIsCut() {
        assertTrue(DraftRules.alive(3, 3, 5, 5))
        assertFalse(DraftRules.alive(3, 4, 5, 5))   // 这段话切出去了
        assertFalse(DraftRules.alive(3, 3, 5, 6))   // 停顿时提前识别接手
    }

    @Test
    fun draftAttachesToTheBubbleBeingExtended() {
        assertEquals(7L, DraftRules.hostOf(9, 7, recognizing = true))
        assertEquals(9L, DraftRules.hostOf(9, null, recognizing = false))
        assertNull(DraftRules.hostOf(9, null, recognizing = true))
    }

    /** 一个气泡的小模型：正文 + 后面那截草稿，按 App 的规则走，查各种先后顺序下不重复、不错位、不留旧草稿 */
    private class Bubble {
        var body = ""
        var tail = ""
        var tailEpoch = 0
        var epoch = 0          // 正在说的是第几段话
        fun draft(e: Int, text: String) { if (DraftRules.alive(e, epoch, 0, 0)) { tail = text; tailEpoch = e } }
        fun cut(): Int = epoch++
        fun accurate(segEpoch: Int, text: String) {
            if (tail.isNotEmpty() && DraftRules.folds(tailEpoch, segEpoch)) tail = ""
            body += text
        }
        fun release() { if (tail.isNotEmpty() && DraftRules.staleOnRelease(tailEpoch, epoch)) tail = "" }
        val shown get() = body + tail
    }

    @Test
    fun accurateVersionArrivingLateKeepsNewerDraft() {
        val b = Bubble()
        b.draft(0, "a")
        val s0 = b.cut()
        b.draft(1, "b")            // 第二段的草稿先到
        b.accurate(s0, "A")        // 第一段的准确版后到：不能把第二段的草稿吃掉，也不能重复
        assertEquals("Ab", b.shown)
        b.accurate(b.cut(), "B")
        assertEquals("AB", b.shown)
    }

    @Test
    fun lateDraftOfFinishedSpeechIsDropped() {
        val b = Bubble()
        val s0 = b.cut()
        b.accurate(s0, "A")        // 准确版先回来
        b.draft(0, "a")            // 这段话的旧草稿晚到：不上屏
        assertEquals("A", b.shown)
    }

    @Test
    fun quickSegmentsInAnyOrderEndClean() {
        // 连着三段，草稿和准确版交错
        val b = Bubble()
        b.draft(0, "a"); val s0 = b.cut()
        b.draft(1, "b"); val s1 = b.cut()
        b.draft(2, "c")
        b.accurate(s0, "A")
        assertEquals("Ac", b.shown)   // 第二段的草稿已被第三段的顶掉，第三段的留着
        b.accurate(s1, "B")
        assertEquals("ABc", b.shown)
        val s2 = b.cut()
        b.accurate(s2, "C")
        b.release()
        assertEquals("ABC", b.shown)
    }

    @Test
    fun stopDropsDraftNobodyWillReplace() {
        val b = Bubble()
        b.accurate(b.cut(), "A")
        b.draft(1, "b")
        b.cut()                    // 收音停了，这截话太短没切出来
        b.draft(1, "bb")           // 停了以后才做完的草稿：不上屏
        b.release()
        assertEquals("A", b.shown)
    }

    /** 一轮话太长、下一段另起气泡时放行上一个气泡：正要处理的那段的草稿先留着，等它一次搬走；再后面的和没人接手的照旧收（D-009D） */
    @Test
    fun releaseForANewBubbleKeepsTheDraftBeingMoved() {
        assertFalse(DraftRules.staleOnRelease(tailEpoch = 7, currentEpoch = 8, takenBy = 7))
        assertFalse(DraftRules.staleOnRelease(tailEpoch = 6, currentEpoch = 8, takenBy = 7))
        assertTrue(DraftRules.staleOnRelease(tailEpoch = 8, currentEpoch = 9, takenBy = 7))
        assertTrue(DraftRules.staleOnRelease(tailEpoch = 7, currentEpoch = 8))
        assertFalse(DraftRules.staleOnRelease(tailEpoch = 8, currentEpoch = 8, takenBy = 7))
    }

    /** b62bc61 真机包：一直没停顿，“开口到出字”记成了 47 秒 */
    @Test fun firstFromSpeechOnlyWhenSpeechStartsInThisSegment() {
        assertEquals(900L, DraftRules.firstFromSpeech(now = 10_900, segStart = 9_000, speechStart = 10_000))   // 段起点往前补了 1 秒
        assertEquals(1_300L, DraftRules.firstFromSpeech(now = 10_900, segStart = 10_000, speechStart = 9_600))  // 稍早一点照算
        assertNull(DraftRules.firstFromSpeech(now = 60_000, segStart = 58_900, speechStart = 13_000))           // 切开的后面几段
        assertNull(DraftRules.firstFromSpeech(now = 10_900, segStart = 9_000, speechStart = 0))
    }

    /** 上一段停在半句、并到这一段一起翻：那半句原来的译文不再念，前面已经说完的照念 */
    @Test
    fun carriedHalfIsNotSpokenTwice() {
        assertEquals(listOf("他昨天来了。"), DraftRules.dropCarried(listOf("他昨天来了。", "因为我们"), "因为我们"))
        // 半句和前一句凑在同一个分句里：只去掉后半截
        assertEquals(listOf("他昨天来了，"), DraftRules.dropCarried(listOf("他昨天来了，因为我们。 "), "因为我们"))
        assertEquals(listOf("He came yesterday."), DraftRules.dropCarried(listOf("He came yesterday. Because we"), "because we"))
        // 半句占了好几个分句
        assertEquals(listOf("好。"), DraftRules.dropCarried(listOf("好。", "如果明天，", "我们"), "如果明天，我们"))
        assertEquals(emptyList<String>(), DraftRules.dropCarried(listOf("因为我们"), "因为我们"))
        // 对不上、没有留着的半句：原样
        assertEquals(listOf("他来了。"), DraftRules.dropCarried(listOf("他来了。"), "因为"))
        assertEquals(listOf("他来了。"), DraftRules.dropCarried(listOf("他来了。"), ""))
    }

    @Test
    fun draftIsTrimmedToTheCut() {
        val en = listOf(Para("The chief called the boy.", "首领叫来男孩。"), Para("Then he left.", "然后他走了。"), Para("So the next one", ""))
        // 切在第二句后面：下一句的开头不留
        assertEquals(en.take(2), DraftRules.keepSaid(en, "the chief called the boy, then he left"))
        // 没翻的尾巴跨在切口上：按词裁
        assertEquals(listOf(Para("I said we should go", "")), DraftRules.keepSaid(listOf(Para("I said we should go But then", "")), "I said we should go."))
        // 翻过的小段跨在切口上：大半在左边就整段留，否则不留
        assertEquals(en.take(1), DraftRules.keepSaid(en, "The chief called the boy. The"))
        // 草稿比切口短、没有复核文字：原样
        assertEquals(en, DraftRules.keepSaid(en, "The chief called the boy. Then he left. So the next one is here"))
        assertEquals(en, DraftRules.keepSaid(en, ""))
        assertEquals(listOf(Para("我们先去车站", "")), DraftRules.keepSaid(listOf(Para("我们先去车站然后", "")), "我们先去车站。"))
    }
}
