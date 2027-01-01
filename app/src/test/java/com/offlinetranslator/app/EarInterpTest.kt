package com.offlinetranslator.app

import com.offlinetranslator.app.core.EarClock
import com.offlinetranslator.app.core.EarFollow
import com.offlinetranslator.app.core.EarFollow.Item
import com.offlinetranslator.app.core.EarPace
import com.offlinetranslator.app.core.EarWait
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Para
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 耳机同传（R89，D-001J）：只念定下来的、不跳过、改写后接着念、落后时加速 */
class EarInterpTest {
    private fun squash(s: String) = s.filterNot { it.isWhitespace() }

    @Test
    fun speaksOnlyAfterTwoAgreeingViewsAndAtPunctuation() {
        val f = EarFollow(tight = true)
        // 第一次看到：还不知道稳不稳，不念
        assertEquals(emptyList<String>(), f.update(listOf(Item(1, "今天天气很好，我们去"))))
        // 第二次一样：念到最后一个句读（“我们去”是半句，等着）
        assertEquals(listOf("今天天气很好，"), f.update(listOf(Item(1, "今天天气很好，我们去公园"))))
        // 淡色尾巴（还会变）不念
        assertEquals(emptyList<String>(), f.update(listOf(Item(1, "今天天气很好，我们去公园散步。然后", faint = 9))))
        assertEquals(listOf("我们去公园散步。"), f.update(listOf(Item(1, "今天天气很好，我们去公园散步。然后"))))
        // 定下来：剩下的全部念完
        assertEquals(listOf("然后吃饭"), f.update(listOf(Item(1, "今天天气很好，我们去公园散步。然后吃饭", final = true))))
        assertEquals("今天天气很好，我们去公园散步。然后吃饭", f.spokenOf(1))
    }

    @Test
    fun laterMessagesWaitForEarlierOne() {
        val f = EarFollow(tight = true)
        val a = Item(1, "第一句还在说，后面")
        val b = Item(2, "第二句已经完了。", final = true)
        f.update(listOf(a, b))
        val out = f.update(listOf(a, b))
        // 第一条没定下来：只念它稳定的部分，第二条等着
        assertEquals(listOf("第一句还在说，"), out)
        assertEquals(listOf("后面跟着的话", "第二句已经完了。"), f.update(listOf(a.copy(text = "第一句还在说，后面跟着的话", final = true), b)))
    }

    @Test
    fun rewriteContinuesWithoutLosingOrRepeatingMuch() {
        val f = EarFollow(tight = true)
        f.update(listOf(Item(1, "我明天要去机场接朋友，他坐")))
        assertEquals(listOf("我明天要去机场接朋友，"), f.update(listOf(Item(1, "我明天要去机场接朋友，他坐"))))
        // 重识别把前面改了两个字（已经念出去了，收不回），后面接着念新的部分
        val out = f.update(listOf(Item(1, "我明天得去机场接朋友，他坐早上的航班。", final = true)))
        assertEquals(listOf("他坐早上的航班。"), out)
        assertTrue(f.rewrites >= 1)
    }

    @Test
    fun spacedLanguageCutsAtWordsWhenNoPunctuation() {
        val f = EarFollow(tight = false)
        val long = (1..20).joinToString(" ") { "word$it" }
        f.update(listOf(Item(1, long)))
        val out = f.update(listOf(Item(1, long)))
        assertEquals(1, out.size)
        assertTrue(out[0].startsWith("word1 ") && !out[0].endsWith(" "))
    }

    /** 模拟长段：译文一段段流式长出来、中途有一次改写，最后念出的拼起来要覆盖最终译文（不漏） */
    @Test
    fun streamingSimulationCoversFinalText() {
        val f = EarFollow(tight = true)
        val finalText = "导游说我们先去参观博物馆，大概一个小时。然后坐车去老城区，那里有很多小吃。下午三点在门口集合，请大家不要迟到。"
        val spoken = StringBuilder()
        var shown = ""
        for (n in 3..finalText.length step 3) {
            shown = finalText.substring(0, n)
            if (n == 30) shown = shown.replaceFirst("大概", "大约")   // 一次改写
            repeat(2) { f.update(listOf(Item(7, shown, faint = 2))).forEach { spoken.append(it) } }
        }
        f.update(listOf(Item(7, finalText, final = true))).forEach { spoken.append(it) }
        val got = squash(spoken.toString())
        // 改写那两个字之外逐字覆盖
        assertTrue(got, got.endsWith("请大家不要迟到。"))
        assertTrue(got.length >= finalText.length - 2)
        assertTrue(got.length <= finalText.length + 6)
    }

    /**
     * 正文译文还在逐字流出、中途停了两拍（慢机器）：不能把流到一半的当整段念完、把原文记成念过，后面流出来的要接着念。
     * 12-29 模拟器 EarInterpDeviceTest 22% 那次：每段只念了“部落”“部落首领叫”，其余全跳过
     */
    @Test
    fun streamingBodyPausedMidwayIsNotTakenAsWhole() {
        val f = EarFollow(tight = true)
        val src = "So the chief called the boy and gave him fifty cold pieces of food."
        val full = "于是，部落首领叫来了那个男孩，然后给了他50块冷冰冰的食物。"
        val tail = Para("The chief", "")
        val spoken = StringBuilder()
        for (n in listOf(2, 2, 2, 5, 5, 5, 14, 14, 14, 22, 22, 22, full.length, full.length)) {
            val v = Item(1, full.take(n), paras = listOf(Para(src, full.take(n)), tail), draftFrom = 1, streaming = true)
            f.update(listOf(v)).forEach { spoken.append(it) }
        }
        // 翻完了，这条还开着（后面接着说）：剩下的全念
        f.update(listOf(Item(1, full, paras = listOf(Para(src, full), tail), draftFrom = 1))).forEach { spoken.append(it) }
        f.update(listOf(Item(1, full, final = true, paras = listOf(Para(src, full))))).forEach { spoken.append(it) }
        assertEquals(full, spoken.toString())
        // 不流式时照旧：停两拍的整段（后面跟着草稿尾巴）直接念
        val g = EarFollow(tight = true)
        val v = Item(2, full, paras = listOf(Para(src, full), tail), draftFrom = 1)
        g.update(listOf(v))
        assertEquals(listOf(full), g.update(listOf(v)))
    }

    /**
     * 正文流式翻译时一整句念到句号，准确版换上来、译文换了说法：只补没念过的那截原文，不从头再念
     * （12-30 模拟器：先念“于是，部落首领叫来了那个男孩。”，接着“部落首领叫来了那个男孩，并送给他50块硬币。”整句再念）
     */
    @Test
    fun sentenceReadWhileStreamingIsNotReadAgainAfterRewrite() {
        val asked = ArrayList<String>()
        val f = EarFollow(tight = true, rest = { s -> asked += s; "然后送给他50块硬币。" })
        val p0 = Para("The tribal chief then called for the boy.", "于是，部落首领叫来了那个男孩。")
        val v1 = Item(7, "", paras = listOf(p0, Para("and presented him with 50 pieces of", "")), draftFrom = 2, streaming = true)
        val first = (1..3).flatMap { f.update(listOf(v1)) }
        assertEquals(p0.translation, first.joinToString(""))
        val v2 = Item(7, "", paras = listOf(Para("The tribal chieftain called for the boy and presented him with 50 pieces of cool.",
            "部落首领叫来了那个男孩，并送给他50块硬币。")), draftFrom = 1)
        val got = (1..3).flatMap { f.update(listOf(v2)) }
        assertTrue(got.toString(), got.none { it.contains("部落首领") })
        // 准确版里找得到念过那句的主体：接着念准确版剩下的（12-30 起，不再另翻那截原文，另翻的说法啰嗦还不准）
        assertEquals(listOf("并送给他50块硬币。"), got)
        assertTrue(asked.toString(), asked.isEmpty())
    }

    /** 准确版和念过的草稿说法完全不同、找不到主体：照旧只翻没念过的那截原文 */
    @Test
    fun rewordedBeyondRecognitionStillTranslatesOnlyTheRest() {
        val asked = ArrayList<String>()
        val f = EarFollow(tight = true, rest = { s -> asked += s; "还送了他五十块硬币。" })
        val p0 = Para("The tribal chief then called for the boy.", "于是，酋长把孩子叫了过来。")
        val v1 = Item(7, "", paras = listOf(p0, Para("and presented him with 50 pieces of", "")), draftFrom = 2, streaming = true)
        (1..3).forEach { f.update(listOf(v1)) }
        val v2 = Item(7, "", paras = listOf(Para("The tribal chieftain called for the boy and presented him with 50 pieces of cool.",
            "部落首领叫来了那个男孩，并送给他50块硬币。")), draftFrom = 1)
        val got = (1..3).flatMap { f.update(listOf(v2)) }
        assertTrue(got.toString(), got.none { it.contains("部落首领") })
        assertTrue(asked.toString(), asked.any { it.contains("presented") })
    }

    /**
     * 草稿念过一句，准确版原文换上来（识别换了说法）但译文还是草稿那句：不再从句读退回去重念
     * （12-30 模拟器日志：念完“于是，部落首领叫来了那个男孩。”0.3 秒又念“部落首领叫来了那个男孩。”）
     */
    @Test
    fun staleTranslationUnderNewSourceIsNotReadAgain() {
        val f = EarFollow(tight = true)
        val a = Para("The tribal chieftain called for the boy and presented him with 50 pieces of cold.", "部落首领叫来了那个男孩，并给了他50块冰块。")
        val d = Para("The tribal chief then called for the boy.", "于是，部落首领叫来了那个男孩。")
        val v1 = Item(2, "", final = true, paras = listOf(a, d, Para("and presented him with 50 pieces of", "")), draftFrom = 1)
        val first = (1..3).flatMap { f.update(listOf(v1)) }
        assertEquals(a.translation + d.translation, first.joinToString(""))
        val d2 = Para("The tribal chieftain called for the boy and presented him with fifty pieces of cold.", d.translation)
        val v2 = Item(2, "", paras = listOf(a, d2, Para("The tribal", "")), draftFrom = 2, streaming = true)
        val got = f.update(listOf(v2)) + f.update(listOf(v2))
        assertTrue(got.toString(), got.none { it.contains("部落首领") })
        // 这条定下来了（两遍并进一个气泡时就是这样），译文还没重翻：后半句不能算念过
        val v3 = v2.copy(paras = listOf(a, d2), draftFrom = 2, streaming = false, final = true)
        f.update(listOf(v3))
        // 重翻好了：只补后半句（没给单独翻的办法时按比例从句读接着念），前半句不再念、后半句不漏
        val d3 = d2.copy(translation = "部落首领叫来了那个男孩，并给了他50块冰块。")
        val tail = (1..3).flatMap { f.update(listOf(v3.copy(paras = listOf(a, d3)))) }
        assertTrue(tail.toString(), tail.any { it.contains("冰块") } && tail.none { it.contains("部落首领") })
    }

    /**
     * 草稿挂在旧气泡后面念过，切段后这截话进了新气泡：新气泡里对得上的不再念（12-30 模拟器：几乎每段先按草稿念一遍、
     * 零点几秒后新气泡出来又整句念一遍，念出字数 169%）。对不上的照念（宁可重复不漏）
     */
    @Test
    fun draftSpokenOnOldBubbleIsNotRepeatedInNewBubble() {
        val f = EarFollow(tight = true)
        val a = Para("The chief called the boy and gave him fifty pieces of food.", "部落首领叫来男孩，给了他五十块食物。")
        val d = Para("So the chief called the boy.", "于是，部落首领叫来了那个男孩。")
        val v1 = Item(1, "", paras = listOf(a, d, Para("And gave", "")), draftFrom = 1)
        f.update(listOf(v1))
        assertEquals(listOf("部落首领叫来男孩，给了他五十块食物。", "于是，部落首领叫来了那个男孩。"), f.update(listOf(v1)))
        // 切段：旧气泡只剩自己的正文、定下来了；新气泡是这段的准确版，后面接着新的草稿
        val x = Item(1, a.translation, final = true, paras = listOf(a))
        val y = Item(2, "", paras = listOf(Para("So the chief called the boy, and gave him fifty", "部落首领叫来了那个男孩，给了他五十"), Para("cold", "")),
            draftFrom = 1, streaming = true)
        f.update(listOf(x, y))
        val got = f.update(listOf(x, y.copy(paras = listOf(Para("So the chief called the boy, and gave him fifty cold pieces.", "部落首领叫来了那个男孩，给了他五十块冷食。")), final = true)))
        assertTrue(got.toString(), got.none { it.contains("部落首领") })
        // 新气泡开头对不上（不是那截话）：照念
        val g = EarFollow(tight = true)
        g.update(listOf(v1)); g.update(listOf(v1))
        val z = Item(3, "我们明天见。", final = true, paras = listOf(Para("See you tomorrow.", "我们明天见。")))
        g.update(listOf(x, z))
        assertEquals("我们明天见。", g.spokenOf(3))
    }

    /** 第一声提前（用户 12-24 嫌 11 秒太长）：草稿里固定下来的小半句先念，不等停顿切段出准确版 */
    @Test
    fun fixedDraftClausesAreSpokenFirst() {
        val f = EarFollow(tight = true)
        val p1 = Para("I went to the market this morning,", "我今天早上去了市场，")
        val v1 = listOf(Item(1, "", paras = listOf(p1, Para("and bought", ""))))
        assertEquals(emptyList<String>(), f.update(v1))          // 第一次看到不念
        assertEquals(listOf("我今天早上去了市场，"), f.update(v1))  // 两次一样：整句念（后面跟着没翻的尾巴）
        val p2 = Para("and bought some apples and pears,", "买了一些苹果和梨，")
        val v2 = listOf(Item(1, "", paras = listOf(p1, p2, Para("then I", ""))))
        f.update(v2)
        assertEquals(listOf("买了一些苹果和梨，"), f.update(v2))
        // 停顿处准确版换上来：措辞不同，按原文对位，只念草稿没念到的
        val acc = Para("I went to the market this morning and bought some apples and pears, then I went home.", "今天早上我去市场买了些苹果和梨，然后回家了。")
        assertEquals(listOf("然后回家了。"), f.update(listOf(Item(1, acc.translation, final = true, paras = listOf(acc)))))
        assertTrue(f.rewrites >= 1)
    }

    /** 准确版的识别也改了几个词：靠原文结尾几个字对位，不漏不整段重念 */
    @Test
    fun accurateVersionWithDifferentRecognitionStillAligns() {
        val f = EarFollow(tight = true)
        val p1 = Para("We will meet at the gate at nine,", "我们九点在门口见，")
        val v = listOf(Item(1, "", paras = listOf(p1, Para("so please", ""))))
        f.update(v); f.update(v)
        val acc = Para("We'll meet at the gate at nine, so please don't be late.", "我们九点在门口集合，所以请不要迟到。")
        val out = f.update(listOf(Item(1, acc.translation, final = true, paras = listOf(acc))))
        assertEquals(listOf("所以请不要迟到。"), out)
    }

    /** 一段切出去后准确版还没来：没固定的尾巴挡着后面（不跳过），准确版来了先补它，再念下一段的草稿 */
    @Test
    fun foldedDraftWaitsForAccurateThenContinues() {
        val f = EarFollow(tight = true)
        val a1 = Para("The museum opens at ten,", "博物馆十点开门，")
        val v1 = listOf(Item(1, "", paras = listOf(a1, Para("tickets are", ""))))
        f.update(v1); assertEquals(listOf("博物馆十点开门，"), f.update(v1))
        // 切段：草稿并进正文（没翻的尾巴译文为空），下一段的草稿接在后面
        val b1 = Para("and it is free on Sundays,", "周日免费，")
        val v2 = listOf(Item(1, "", paras = listOf(a1, Para("tickets are twenty dollars", ""), b1, Para("so", ""))))
        f.update(v2)
        assertEquals(emptyList<String>(), f.update(v2))   // 前面“tickets are…”还没译文：挡住，不先念后面的
        val acc = Para("The museum opens at ten, tickets are twenty dollars", "博物馆十点开门，门票二十美元")
        val v3 = listOf(Item(1, "", paras = listOf(acc, b1, Para("so", ""))))
        f.update(v3)
        assertEquals(listOf("门票二十美元", "周日免费，"), f.update(v3))
        assertEquals("博物馆十点开门，门票二十美元周日免费，", f.spokenOf(1))
    }

    /** 真机 0.1.0-b62bc61：草稿念过、准确版换了说法就退回句读重念，一共多念 18%。改成只翻、只念没念过的那截原文 */
    @Test
    fun spokenPartIsNotRepeatedWhenAccurateVersionRewords() {
        val asked = ArrayList<String>()
        var ready = false
        val f = EarFollow(tight = true, rest = { raw -> asked += raw; if (ready) "然后就回家了。" else null })
        val p1 = Para("I went to the market this morning, and bought some apples and pears,", "我今天早上去了市场，买了一些苹果和梨，")
        val v1 = listOf(Item(1, "", paras = listOf(p1, Para("then I", ""))))
        f.update(v1)
        assertEquals(listOf("我今天早上去了市场，买了一些苹果和梨，"), f.update(v1))
        // 准确版整句换了语序：按比例退到句读会把后半句重念一遍
        val acc = Para("I went to the market this morning and bought some apples and pears, then I went home.", "今早买了苹果和梨的那趟市场之行结束后，我就回家了。")
        val next = Para("It was raining outside,", "外面在下雨，")
        val v2 = listOf(Item(1, "", paras = listOf(acc, next, Para("so", ""))))
        assertEquals(emptyList<String>(), f.update(v2))   // 先等准确版两次一样
        assertEquals(emptyList<String>(), f.update(v2))   // 还在翻：后面的也等着，顺序不乱
        assertEquals(setOf("then I went home."), asked.toSet())
        ready = true
        assertEquals(listOf("然后就回家了。", "外面在下雨，"), f.update(v2))
        assertEquals("我今天早上去了市场，买了一些苹果和梨，然后就回家了。外面在下雨，", f.spokenOf(1))
        // 念完以后译文再改说法，不重念
        val again = listOf(Item(1, "", final = true, paras = listOf(acc.copy(translation = "我今早去市场买了苹果和梨，然后回了家。"), next)))
        assertEquals(emptyList<String>(), f.update(again))
    }

    /** 准确版和下一段并成一句重翻（切口半句留到下一段）：前半句念过，只念新接上来的 */
    @Test
    fun carriedSentenceOnlySpeaksTheNewPart() {
        val f = EarFollow(tight = true, rest = { raw -> if (raw.startsWith("because")) "因为路上堵车了。" else "" })
        val a = Para("We are going to be late tonight", "我们今晚会迟到。")
        f.update(listOf(Item(1, "", paras = listOf(a, Para("because", "")))))
        assertEquals(listOf("我们今晚会迟到。"), f.update(listOf(Item(1, "", paras = listOf(a, Para("because", ""))))))
        val merged = Para("We are going to be late tonight because of the traffic.", "因为交通拥堵，我们今天晚上要晚到。")
        val v = listOf(Item(1, merged.translation, final = true, paras = listOf(merged)))
        assertEquals(listOf("因为路上堵车了。"), f.update(v))
    }

    /** 那一截翻不出来（空串）：退回按比例对位，宁可重复也不漏 */
    @Test
    fun fallsBackWhenRestCannotBeTranslated() {
        val f = EarFollow(tight = true, rest = { "" })
        val p1 = Para("I went to the market this morning,", "我今天早上去了市场，")
        val v1 = listOf(Item(1, "", paras = listOf(p1, Para("and bought", ""))))
        f.update(v1); f.update(v1)
        val acc = Para("I went to the market this morning, then I went home.", "今天早上我去市场了，然后回家了。")
        assertEquals(listOf("然后回家了。"), f.update(listOf(Item(1, acc.translation, final = true, paras = listOf(acc)))))
    }

    @Test
    fun rawRestStartsAtWordBoundary() {
        assertEquals("then I went home.", EarFollow.rawFrom("Pears, then I went home.", 5))
        assertEquals("then I went home.", EarFollow.rawFrom("Pears, then I went home.", 7))   // 落在 then 中间：从词头算起
        assertEquals("然后回家了。", EarFollow.rawFrom("我去了市场，然后回家了。", 5))
        assertEquals("", EarFollow.rawFrom("all done.", 7))
    }

    @Test
    fun paceCurve() {
        // D-005J 新曲线：排队 ≤1 秒不加速，3 秒 1.2 倍，8 秒起 1.5 倍封顶
        assertEquals(1.0f, EarPace.factor(0.0), 1e-6f)
        assertEquals(1.0f, EarPace.factor(1.0), 1e-6f)
        assertEquals(1.1f, EarPace.factor(2.0), 1e-4f)
        assertEquals(1.2f, EarPace.factor(3.0), 1e-4f)
        assertEquals(1.35f, EarPace.factor(5.5), 1e-4f)
        assertEquals(1.5f, EarPace.factor(8.0), 1e-4f)
        assertEquals(1.5f, EarPace.factor(60.0), 1e-4f)
        // 耳机语速选“快”（1.4）或“稍快”（1.2）落后时也不超过 1.5；旧的朗读语速比 1.5 还快时照用户的，不再加
        assertEquals(1.5f, EarPace.rate(30.0, 1.4f), 1e-4f)
        assertEquals(1.5f, EarPace.rate(30.0, 1.2f), 1e-4f)
        assertEquals(1.8f, EarPace.rate(30.0, 1.8f), 1e-4f)
        // 不会比用户设的慢
        assertEquals(0.8f, EarPace.rate(0.5, 0.8f), 1e-4f)
        // “落后时自动加快”关掉：一直按选的语速
        assertEquals(1.2f, EarPace.rate(30.0, 1.2f, auto = false), 1e-4f)
        assertEquals(0.8f, EarPace.rate(30.0, 0.8f, auto = false), 1e-4f)
    }

    @Test
    fun clockSpeedsUpWhenFallingBehind() {
        val c = EarClock()
        val s = "这是一句大约二十个字的中文译文用来测试排队"
        val r1 = c.push(0, s, Lang.ZH, 1.0f)
        assertEquals(1.0f, r1, 1e-6f)   // 前面没人排队：句子再长也不加速（真机：九成时间在加速，听不清）
        var r = r1
        repeat(4) { r = c.push(100, s, Lang.ZH, 1.0f) }
        assertTrue(r > r1)
        assertTrue(r <= EarPace.MAX_FACTOR + 1e-4f)
        // 很久以后：念完了，不再加速
        assertEquals(1.0f, c.push(1_000_000, "好的谢谢", Lang.ZH, 1.0f), 1e-6f)
    }

    @Test
    fun draftLongerThanFinalIsNotSpokenAgain() {
        // 回头切：草稿念到了下一句的开头，准确版只到这一句——这一句不再念
        val f = EarFollow(tight = true)
        f.update(listOf(Item(1, "首领把男孩叫到面前，问他想要什么。然后他说，")))
        val first = f.update(listOf(Item(1, "首领把男孩叫到面前，问他想要什么。然后他说，")))
        assertEquals("首领把男孩叫到面前，问他想要什么。然后他说，", first.joinToString(""))
        assertEquals(emptyList<String>(), f.update(listOf(Item(1, "首领把男孩叫到面前，问他想要什么。", final = true))))
    }

    // ---------- D-005J：草稿小半句什么时候念、新语速、去空白、两处 bug ----------

    private fun en(vararg p: Pair<String, String>) = p.map { (a, b) -> Para(a, b) }

    /** 看两次（第二次才算稳） */
    private fun EarFollow.twice(item: Item, now: Long, backlog: Double = 0.0, idle: Double = 0.5): List<String> {
        update(listOf(item), now, backlog, idle)
        return update(listOf(item), now + 150, backlog, idle)
    }

    @Test
    fun englishDraftWaitsForWholeSentenceAfterFirstVoice() {
        val f = EarFollow(tight = true, wait = EarWait(null, tight = false))
        // 开口第一声：有逗号隔开、够 4 个词的小半句就念
        val a = Item(1, "", paras = en("So yesterday I went to the market," to "所以昨天我去了市场，", "and I bought" to ""), draftFrom = 0)
        assertEquals(listOf("所以昨天我去了市场，"), f.twice(a, 0))
        // 后面没说完（没有句号、也没逗号）：耳机空着也先等着
        val b = Item(1, "", paras = en("So yesterday I went to the market," to "所以昨天我去了市场，",
            "and I bought some apples because" to "我买了一些苹果，因为", "they were" to ""), draftFrom = 0)
        assertEquals(emptyList<String>(), f.twice(b, 1_000))
        // 等满 3 秒也只在小句边界断：这里停在 because 上，不断
        assertEquals(emptyList<String>(), f.twice(b, 4_500))
        // 一句说完：马上念
        val c = Item(1, "", paras = en("So yesterday I went to the market," to "所以昨天我去了市场，",
            "and I bought some apples." to "我买了一些苹果。", "They were cheap" to ""), draftFrom = 0)
        assertEquals(listOf("我买了一些苹果。"), f.twice(c, 5_000))
    }

    @Test
    fun busyEarWaitsLongerBeforeCuttingAtClause() {
        val f = EarFollow(tight = true, wait = EarWait(null, tight = false))
        val a = Item(1, "", paras = en("Well, first of all," to "嗯，首先，", "we walked around the old park together," to "我们一起在老公园里走了走，",
            "and then" to ""), draftFrom = 0)
        // 不是第一声（前面刚念过、耳机里还排着 5 秒）：小半句先等着
        f.update(listOf(Item(0, "前面的话。", final = true)), 0)
        assertEquals(emptyList<String>(), f.update(listOf(Item(0, "前面的话。", final = true), a), 100, 5.0, 0.0))
        assertEquals(emptyList<String>(), f.update(listOf(Item(0, "前面的话。", final = true), a), 250, 5.0, 0.0))
        // 正在念：等 5 秒还不断
        assertEquals(emptyList<String>(), f.update(listOf(Item(0, "前面的话。", final = true), a), 5_000, 5.0, 0.0))
        // 满 12 秒：在逗号处断开，前两段一起念
        assertEquals(listOf("嗯，首先，", "我们一起在老公园里走了走，"), f.update(listOf(Item(0, "前面的话。", final = true), a), 12_500, 5.0, 0.0))
    }

    @Test
    fun noWaitForOtherLanguages() {
        assertTrue(EarWait.usedFor(Lang.EN))
        assertTrue(EarWait.usedFor(Lang.JA))
        assertTrue(!EarWait.usedFor(Lang.VI) && !EarWait.usedFor(Lang.TH) && !EarWait.usedFor(Lang.LO) && !EarWait.usedFor(Lang.KO))
        // 不给等法：草稿小半句定下来就念（越泰老挝韩照旧）
        val f = EarFollow(tight = true)
        val a = Item(1, "", paras = en("toi di cho mua tao" to "我去市场买苹果", "roi" to ""), draftFrom = 0)
        assertEquals(listOf("我去市场买苹果"), f.twice(a, 0))
    }

    @Test
    fun openParaEndingAtPeriodDoesNotMarkUntranslatedSourceAsSaid() {
        // 审查线 12-25：开着的消息最后一段译文停在句号上念完了，原文已经多说了 “I”（还没翻进来）——
        // 原来把整段原文记成念过，译文换了说法时只单独翻 “went home.”，“I” 丢了
        val asked = ArrayList<String>()
        val f = EarFollow(tight = true, rest = { raw -> asked += raw; "我回家了。" })
        val a = Item(1, "", paras = en("Hello there, nice to meet you. I" to "你好，很高兴见到你。"))
        f.update(listOf(a))
        assertEquals(listOf("你好，很高兴见到你。"), f.update(listOf(a)))
        val b = Item(1, "", paras = en("Hello there, nice to meet you. I went home." to "嗨，见到你很高兴。我回家了。"))
        f.update(listOf(b))
        f.update(listOf(b.copy(final = true)))
        assertTrue(asked.none { it == "went home." })
        // 只单独翻没念过的那截（从 “I” 起），念过的问候不再念一遍
        assertEquals(listOf("I went home."), asked.distinct())
        assertEquals("你好，很高兴见到你。我回家了。", f.spokenOf(1))
    }

    @Test
    fun clockKnowsWhenEarWentIdle() {
        val c = EarClock()
        assertEquals(Double.MAX_VALUE, c.idle(0), 0.0)
        c.push(1_000, "好的谢谢你", Lang.ZH, 1.0f)
        assertEquals(0.0, c.idle(1_200), 1e-9)
        // 播放器比估的早念完
        c.drained(1_500)
        assertEquals(0.0, c.backlog(1_500), 1e-9)
        assertEquals(5.0, c.idle(6_500), 1e-6)
    }

    @Test
    fun trimsHeadAndTailSilenceButKeepsInnerPauses() {
        val t = com.offlinetranslator.app.tts.SilenceTrim(1000)   // 1000 采样/秒：留 40 个采样
        val head = t.feed(FloatArray(100) + FloatArray(10) { 0.5f } + FloatArray(100))
        assertEquals(50, head.size)   // 开头 100 个静音只留 40，末尾 100 个先扣着
        assertEquals(0, t.feed(FloatArray(50)).size)
        assertEquals(155, t.feed(FloatArray(5) { 0.5f }).size)   // 中间的停顿（150）原样放出去
        assertEquals(0, t.feed(FloatArray(100)).size)
        assertEquals(40, t.finish().size)   // 结尾 100 个静音只留 40
    }
}
