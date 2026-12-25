package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.LiveDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** R68 边说边出草稿：两次一致才翻、说完的小半句固定、只有尾巴会变 */
class LiveDraftTest {
    @Test
    fun clausesNeedLengthAndFollowingWords() {
        // 太短的不单独断；最后一个标点后面没字，不算说完
        assertEquals(listOf("好的，我们今天下午去公园，") to "然后吃饭。",
            LiveDraft.clauses("好的，我们今天下午去公园，然后吃饭。", Lang.ZH))
        assertEquals(emptyList<String>() to "我们今天下午去公园散步。", LiveDraft.clauses("我们今天下午去公园散步。", Lang.ZH))
        assertEquals(listOf("Well, I think we should go,") to "because it is late.",
            LiveDraft.clauses("Well, I think we should go, because it is late.", Lang.EN))
        assertEquals(emptyList<String>() to "", LiveDraft.clauses("", Lang.ZH))
    }

    @Test
    fun translationWaitsBeforeShowing() {
        // 用户 12-25：译文晚一点上屏、少跳。说完的小半句翻好后到点才显示，前一句没到时间后一句也不出；原文不受影响
        var now = 0L
        val d = LiveDraft(Lang.ZH, Lang.EN, steady = true, holdMs = 1000, clock = { now })
        d.putFixed("我们今天下午去公园散步，", "We're going for a walk in the park this afternoon,")
        assertEquals("", d.translation().first)
        assertTrue(d.holding())
        now = 600
        d.putFixed("然后一起吃个饭。", "and then have dinner together.")
        now = 1000
        assertEquals("We're going for a walk in the park this afternoon,", d.translation().first)
        assertEquals("", d.paras("我们今天下午去公园散步，然后一起吃个饭。")[1].translation)
        now = 1600
        assertTrue(!d.holding())
        assertTrue(d.translation().first.endsWith("dinner together."))
        // 只出准确版：草稿译文一律不显示
        val f = LiveDraft(Lang.ZH, Lang.EN, steady = true, holdMs = LiveDraft.ONLY_FINAL, clock = { now })
        f.putFixed("我们今天下午去公园散步，", "We're going for a walk.")
        assertEquals("", f.translation().first)
    }

    @Test
    fun nothingUntilTwoResultsAgree() {
        val d = LiveDraft(Lang.ZH, Lang.EN)
        val a = d.feed("我们今天下午")
        assertEquals("", d.source)
        assertTrue(a.fixed.isEmpty() && a.tail.isEmpty())
        val b = d.feed("我们今天下午去公园")
        assertEquals("我们今天下午", d.source)
        assertEquals("我们今天下午", b.tail)
        // 没变长就不再翻
        assertEquals("", d.feed("我们今天下午去公圆").let { if (d.source == "我们今天下午") it.tail else "" })
    }

    @Test
    fun finishedClauseStaysPut() {
        val d = LiveDraft(Lang.ZH, Lang.EN)
        d.feed("我们今天下午去公园散步，然后")
        val t = d.feed("我们今天下午去公园散步，然后一起")
        assertEquals(listOf("我们今天下午去公园散步，"), t.fixed)
        d.putFixed(t.fixed[0], "We're going for a walk in the park this afternoon,")
        d.feed("我们今天下午去公园散步，然后一起吃晚饭再回家")
        val u = d.feed("我们今天下午去公园散步，然后一起吃晚饭再回家吧")
        assertTrue(u.fixed.isEmpty())
        assertEquals("然后一起吃晚饭再回家", u.tail)
        d.putTail("then have dinner together")
        val (all, faint) = d.translation()
        assertEquals("We're going for a walk in the park this afternoon, then have dinner together", all)
        assertEquals("then have dinner together", all.takeLast(faint))
    }

    @Test
    fun finishReusesFixedClauses() {
        val d = LiveDraft(Lang.ZH, Lang.EN)
        d.feed("我们今天下午去公园散步，然后")
        d.putFixed(d.feed("我们今天下午去公园散步，然后一起").fixed[0], "Walk in the park,")
        // 只有标点变了照样沿用；后面的要翻
        assertEquals(
            listOf("我们今天下午去公园散步。" to "Walk in the park,", "然后一起吃晚饭吧。" to null),
            d.finish("我们今天下午去公园散步。然后一起吃晚饭吧。"),
        )
        assertEquals(listOf(null), d.finish("我们明天再去吧。").map { it.second })
    }

    @Test
    fun revisedEarlierTextDoesNotRepeatClause() {
        val d = LiveDraft(Lang.JA, Lang.ZH, breaks = LiveDraft.BREAKS)
        d.feed("駐車場は地下にあって、そこもシャッターが閉まってて、カード")
        val a = d.feed("駐車場は地下にあって、そこもシャッターが閉まってて、カードを")
        a.fixed.forEach { d.putFixed(it, "译") }
        assertEquals(2, a.fixed.size)
        // 识别把前两句并成了一句（中间的顿号没了）：已经翻过的不再当新的一句
        d.feed("駐車場は地下にあってそこもシャッターが閉まってて、カードを差してもらわないと開かないと、言われ")
        val b = d.feed("駐車場は地下にあってそこもシャッターが閉まってて、カードを差してもらわないと開かないと、言われた")
        assertEquals(listOf("カードを差してもらわないと開かないと、"), b.fixed)
    }

    @Test
    fun japaneseAndKoreanBreakOnlyAtSentenceEnd() {
        val ja = "綾乃ちゃんにばかり、答えを出させようとしてたんだから。ごめんね"
        assertEquals(listOf("綾乃ちゃんにばかり、答えを出させようとしてたんだから。") to "ごめんね", LiveDraft.clauses(ja, Lang.JA))
        assertEquals(2, LiveDraft.clauses(ja, Lang.JA, breaks = LiveDraft.BREAKS).first.size)
        assertEquals(LiveDraft.SENTENCE_BREAKS, LiveDraft.breaksFor(Lang.KO))
        assertEquals(LiveDraft.BREAKS, LiveDraft.breaksFor(Lang.ZH))
    }

    @Test
    fun eagerTailDoesNotWaitForAgreement() {
        // 紧跟模式：第一次识别就把尾巴拿去翻；固定的小半句仍要两次一致
        val d = LiveDraft(Lang.ZH, Lang.EN, eager = true)
        val a = d.feed("我们今天下午")
        assertTrue(a.fixed.isEmpty())
        assertEquals("我们今天下午", a.tail)
        d.feed("我们今天下午去公园散步，然后一起")
        val c = d.feed("我们今天下午去公园散步，然后一起吃")
        assertEquals(listOf("我们今天下午去公园散步，"), c.fixed)
        assertEquals("然后一起吃", c.tail)
        // 没变就不白翻
        d.putFixed(c.fixed[0], "We're going for a walk in the park this afternoon,")
        assertEquals("", d.feed("我们今天下午去公园散步，然后一起吃").tail)
    }

    /** R72（用户 12-23：“不要这个老是跳来跳去的灰色的字”）：只出定下来的，尾巴不翻不显示，固定的译文出来后不变 */
    @Test
    fun steadyShowsOnlyFinishedClauses() {
        val d = LiveDraft(Lang.ZH, Lang.EN, eager = true, steady = true)
        assertEquals("", d.feed("我们今天下午去公园散步，然后").tail)
        val t = d.feed("我们今天下午去公园散步，然后一起")
        assertEquals(listOf("我们今天下午去公园散步，"), t.fixed)
        assertEquals("", t.tail)
        assertEquals("" to 0, d.translation())
        d.putFixed(t.fixed[0], "We're going for a walk in the park this afternoon,")
        val shown = d.translation()
        assertEquals(0, shown.second)
        d.feed("我们今天下午去公园散步，然后一起吃晚饭再回家")
        val u = d.feed("我们今天下午去公园散步，然后一起吃晚饭再回家吧")
        assertEquals("", u.tail)
        assertEquals(shown, d.translation())
    }

    /** 只出定下来的：两次一致的原文末尾有标点就可以交出去，不用等后面有字；很长没标点就整截交 */
    @Test
    fun steadyBreaksAtAgreedPunctuationAndForcesLongRuns() {
        val d = LiveDraft(Lang.EN, Lang.ZH, eager = true, steady = true)
        d.feed("Well I think we should go now, because")
        val t = d.feed("Well I think we should go now, because it is")
        assertEquals(listOf("Well I think we should go now,"), t.fixed)
        d.putFixed(t.fixed[0], "嗯，我觉得我们现在该走了，")
        val long = "because it is getting really late and the last train leaves in about ten minutes from here"
        val u1 = d.feed("Well I think we should go now, $long")
        val u = d.feed("Well I think we should go now, $long so")
        val forced = u1.fixed + u.fixed
        assertTrue(forced.isNotEmpty() && forced[0].startsWith("because it is"))
        // 交出去的不会再交第二遍
        val again = d.feed("Well I think we should go now, $long so we").fixed
        assertTrue(again.none { it.startsWith("because it is") })
    }

    /**
     * D-028L（用户 12-23 真机录屏：长段说话时中文最长 17 秒不动）：识别回头改了前面一个词，
     * 后面新说的话照样两次一致就交出去翻，不被前面卡住；分小段显示时也不重复、不丢字
     */
    @Test
    fun steadyKeepsGoingWhenAnEarlierWordChanges() {
        val d = LiveDraft(Lang.EN, Lang.ZH, eager = true, steady = true)
        d.feed("And like the dedicated team of experts, but")
        val t = d.feed("And like the dedicated team of experts, but I was")
        assertEquals(listOf("And like the dedicated team of experts,"), t.fixed)
        d.putFixed(t.fixed[0], "还有那支专业的专家团队，")
        // 开头的 And 没了（少一个词），后面接着说
        d.feed("Like the dedicated team of experts, but I was looking at the people, and they")
        val u = d.feed("Like the dedicated team of experts, but I was looking at the people, and they were")
        assertEquals(listOf("but I was looking at the people,"), u.fixed)
        val paras = d.paras("Like the dedicated team of experts, but I was looking at the people, and they were")
        assertEquals("but I was looking at the people, and they were", paras.last().source)
    }

    /** D-030L：这一拍识别少认了末尾几个词，屏幕上的原文不缩回去；连着几拍都短才跟着变 */
    @Test
    fun latestDoesNotShrinkForABeat() {
        val d = LiveDraft(Lang.EN, Lang.ZH, eager = true, steady = true)
        d.feed("day, and participate in those competitive PK battles. So the poor guy")
        assertEquals("day, and participate in those competitive PK battles. So the poor guy", d.latest)
        d.feed("day")
        assertEquals("day, and participate in those competitive PK battles. So the poor guy", d.latest)
        d.feed("day, and participate in those competitive PK battles. So the poor guy is")
        assertEquals("day, and participate in those competitive PK battles. So the poor guy is", d.latest)
        // 一直短：留两拍后认它
        d.feed("day, and")
        d.feed("day, and")
        d.feed("day, and")
        assertEquals("day, and", d.latest)
    }
}
