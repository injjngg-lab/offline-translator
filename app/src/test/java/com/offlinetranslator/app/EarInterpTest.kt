package com.offlinetranslator.app

import com.offlinetranslator.app.core.EarClock
import com.offlinetranslator.app.core.EarFollow
import com.offlinetranslator.app.core.EarFollow.Item
import com.offlinetranslator.app.core.EarPace
import com.offlinetranslator.app.core.Lang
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
