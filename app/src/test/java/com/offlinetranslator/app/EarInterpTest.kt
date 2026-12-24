package com.offlinetranslator.app

import com.offlinetranslator.app.core.EarClock
import com.offlinetranslator.app.core.EarFollow
import com.offlinetranslator.app.core.EarFollow.Item
import com.offlinetranslator.app.core.EarPace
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

    @Test
    fun paceCurve() {
        assertEquals(1.0f, EarPace.factor(0.0), 1e-6f)
        assertEquals(1.0f, EarPace.factor(2.0), 1e-6f)
        assertEquals(1.25f, EarPace.factor(5.0), 1e-4f)
        assertEquals(1.5f, EarPace.factor(8.0), 1e-4f)
        assertEquals(2.0f, EarPace.factor(15.0), 1e-4f)
        assertEquals(2.0f, EarPace.factor(60.0), 1e-4f)
        // 用户把语速调到 1.5 也不超过 2.0
        assertEquals(2.0f, EarPace.rate(30.0, 1.5f), 1e-4f)
        // 不会比用户设的慢
        assertEquals(0.8f, EarPace.rate(0.5, 0.8f), 1e-4f)
    }

    @Test
    fun clockSpeedsUpWhenFallingBehind() {
        val c = EarClock()
        val s = "这是一句大约二十个字的中文译文用来测试排队"
        val r1 = c.push(0, s, Lang.ZH, 1.0f)
        assertTrue(r1 > 1.0f)   // 本身约 4.7 秒 > 2 秒
        var r = r1
        repeat(4) { r = c.push(100, s, Lang.ZH, 1.0f) }
        assertTrue(r > r1)
        assertTrue(r <= EarPace.MAX_FACTOR + 1e-4f)
        // 很久以后：念完了，不再加速
        assertEquals(1.0f, c.push(1_000_000, "好的谢谢", Lang.ZH, 1.0f), 1e-6f)
    }
}
