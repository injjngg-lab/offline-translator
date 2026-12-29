package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.LiveDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun followGivesFixedSourceAndTranslation() {
        // I1：续翻时把已固定的原文和已上屏的译文当开头；没有固定的不给
        val was = LiveDraft.FOLLOW
        LiveDraft.FOLLOW = true
        try {
        val d = LiveDraft(Lang.EN, Lang.ZH)
        assertEquals(null, d.follow())
        d.putFixed("Well, I think we should go,", "嗯，我觉得我们该走了，")
        assertEquals("Well, I think we should go, " to "嗯，我觉得我们该走了，", d.follow())
        val z = LiveDraft(Lang.ZH, Lang.EN)
        z.putFixed("我们今天下午去公园散步，", "We're going for a walk in the park this afternoon,")
        assertEquals("我们今天下午去公园散步，" to "We're going for a walk in the park this afternoon,", z.follow())
        // 太长的老句子不带（只带最近 FOLLOW_UNITS 以内的）
        z.putFixed("一".repeat(LiveDraft.FOLLOW_UNITS + 1) + "，", "long")
        assertEquals(null, z.follow())
        } finally { LiveDraft.FOLLOW = was }
    }

    @Test
    fun settledLimitsWhatGetsTranslated() {
        // 发热方案 A（D-009S）：吵时英语草稿只翻 Nano 核过的那截，小模型补的尾巴照常显示但不翻
        val d = LiveDraft(Lang.EN, Lang.ZH, eager = true)
        d.feed("I think we should go home now", "I think we should")
        val t = d.feed("I think we should go home now please", "I think we should")
        assertEquals("I think we should go home now please", d.latest)
        assertFalse(t.tail.contains("home"))
        assertFalse(t.fixed.any { it.contains("home") })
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

    /** D-001D 跳动：已经两次一致的开头不跟着后面的识别回头改，后面新说的照旧马上出 */
    @Test
    fun agreedHeadStaysWhileTailGrows() {
        val d = LiveDraft(Lang.EN, Lang.ZH, eager = true, steady = true)
        d.feed("The tribal chief then called for the")
        d.feed("The tribal chief then called for the boy")
        assertEquals("The tribal chief then called for the boy", d.latest)
        // 这一拍把前面认成了 chieftain called：开头不跟着改，新说的 and presented 接在后面
        d.feed("The tribal chieftain called for the boy and presented")
        assertEquals("The tribal chief then called for the boy and presented", d.latest)
        // 又认回原样、接着说：照常显示
        d.feed("The tribal chief then called for the boy and presented him with")
        assertEquals("The tribal chief then called for the boy and presented him with", d.latest)
        // 来回换的那几个词（模拟器里 chief then called / chieftain called 一直交替）：屏幕上已经显示的不跟着换
        val f = LiveDraft(Lang.EN, Lang.ZH, eager = true, steady = true)
        f.feed("The tribal chief then called for the")
        f.feed("The tribal chieftain called for the boy.")
        assertEquals("The tribal chief then called for the boy.", f.latest)
        // 第一块就对不上：当成换了窗口，从这次识别开始
        d.feed("Yesterday we went")
        d.feed("Yesterday we went")
        d.feed("Yesterday we went")
        assertEquals("Yesterday we went", d.latest)
    }

    @Test
    fun agreedHeadStaysChinese() {
        val d = LiveDraft(Lang.ZH, Lang.EN, eager = true, steady = true)
        d.feed("开放时间早上9点")
        d.feed("开放时间早上9点至下午")
        d.feed("开饭时间早上9点至下午5点")
        assertEquals("开放时间早上9点至下午5点", d.latest)
    }

    /** 定稿原文和草稿最后翻的那截尾巴一样：尾巴译文也沿用，不再被准确版换一遍措辞 */
    @Test
    fun finishKeepsTailTranslationWhenSourceSame() {
        val d = LiveDraft(Lang.ZH, Lang.EN, eager = true, steady = true)
        d.feed("开放时间早上9点至下午5点")
        d.putTail("Opening hours are from 9 a.m. to 5 p.m.", "开放时间早上9点至下午5点")
        assertEquals(listOf("开放时间早上9点至下午5点。" to "Opening hours are from 9 a.m. to 5 p.m."), d.finish("开放时间早上9点至下午5点。", withTail = true))
        assertEquals(null, d.finish("开饭时间早上9点至下午5点。", withTail = true).last().second)
        assertEquals(null, d.finish("开放时间早上9点至下午5点。").last().second)
    }

    /** 12-28 真机 b70b46e：草稿多一个逗号翻成“他不是，只是个年轻的舞者”，定稿没逗号——句中标点不同就不沿用、重翻；句末标点、小数点不算 */
    @Test
    fun finishRetranslatesWhenInnerPunctuationDiffers() {
        val d = LiveDraft(Lang.EN, Lang.ZH, eager = true, steady = true)
        d.feed("because he isn't, a young dancer")
        d.putTail("因为他不是，只是个年轻的舞者", "because he isn't, a young dancer")
        assertEquals(null, d.finish("because he isn't a young dancer.", withTail = true).last().second)
        assertEquals("因为他不是，只是个年轻的舞者", d.finish("Because he isn't, a young dancer.", withTail = true).last().second)
        assertEquals(",", LiveDraft.innerPunct("because he isn't, a young dancer."))
        assertEquals("", LiveDraft.innerPunct("It costs 9.5 dollars, 1,000 times!".substringBefore(",")))
        assertEquals("", LiveDraft.innerPunct("开放时间早上9点至下午5点。"))
        assertEquals(",", LiveDraft.innerPunct("好的，我们走吧。"))
        // D-001VN：句末一边是问号一边不是，不能沿用草稿译文
        assertTrue(LiveDraft.asks("Mai đi Đà Nẵng còn vé không chị?"))
        assertTrue(LiveDraft.asks("他说“还有吗？”"))
        assertFalse(LiveDraft.asks("Mai đi Đà Nẵng còn vé không chị"))
        assertFalse(LiveDraft.asks("What? No."))
    }

    @Test
    fun alignHandsWholeStableSourceAndKeepsWhatIsShown() {
        // I2（D-038L）：按注意力定译文时，两次一致的全部原文整段交出去，不等标点；定下的译文接着往后长，不回头改
        val d = LiveDraft(Lang.ZH, Lang.EN, eager = true, steady = true, align = true)
        assertTrue(d.aligning)
        d.feed("我们今天下午去公园")
        val t = d.feed("我们今天下午去公园散步")
        assertTrue(t.fixed.isEmpty() && t.tail.isEmpty())
        assertTrue(t.aligned.isNotEmpty() && "我们今天下午去公园散步".startsWith(t.aligned))
        d.putAligned("This afternoon we")
        assertEquals("This afternoon we" to 0, d.translation())
        assertEquals("This afternoon we", d.alignedSoFar())
        // 原文长了才再问，没长不白翻
        assertEquals("我们今天下午去公园散步", d.feed("我们今天下午去公园散步").aligned)
        assertEquals("", d.feed("我们今天下午去公园散步").aligned)
        d.feed("我们今天下午去公园散步，然后一起吃饭")
        val u = d.feed("我们今天下午去公园散步，然后一起吃饭吧")
        assertTrue(u.aligned.length > t.aligned.length)
        d.putAligned("went for a walk in the park,")
        assertEquals("This afternoon we went for a walk in the park,", d.translation().first)
        assertEquals(1, d.paras("我们今天下午去公园散步，然后一起吃饭吧").size)
        // 定稿不沿用草稿译文（整句重翻）
        assertTrue(d.finish("我们今天下午去公园散步，然后一起吃饭吧。", withTail = true).all { it.second == null })
        // 翻不了时改回按小半句：已定下的作废
        d.dropAlign()
        assertFalse(d.aligning)
        assertEquals("", d.translation().first)
        // 不是“只出定下来的”时不开
        assertFalse(LiveDraft(Lang.ZH, Lang.EN, eager = true, steady = false, align = true).aligning)
    }

    @Test
    fun alignSafeDropsHalfWord() {
        assertEquals("I think", LiveDraft.alignSafe("I think we", Lang.EN))
        assertEquals("I think,", LiveDraft.alignSafe("I think,", Lang.EN))
        assertEquals("", LiveDraft.alignSafe("Well", Lang.EN))
        assertEquals("我们今天", LiveDraft.alignSafe("我们今天", Lang.ZH))
    }
}
