package com.offlinetranslator.app

import com.offlinetranslator.app.core.OfflineSummary
import com.offlinetranslator.app.core.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineSummaryTest {
    private fun me(t: String) = OfflineSummary.Line(Side.ME, t)
    private fun you(t: String) = OfflineSummary.Line(Side.PARTNER, t)

    private val talk = listOf(
        me("你好"),
        you("你好，欢迎光临，几位？"),
        me("两位，有靠窗的位子吗？"),
        you("有的，这边请。"),
        me("好的"),
        you("这是菜单，今天的特价是烤鸭，一份一百二十八元。"),
        me("烤鸭要一份，再来一份炒青菜。"),
        you("烤鸭大概要等二十分钟，可以吗？"),
        me("可以，没问题。"),
        you("饮料要什么？"),
        me("两杯冰柠檬茶。"),
        you("一共一百八十六元，现在付还是吃完付？"),
    )

    @Test
    fun picksFactSentencesInOrderAndSkipsFiller() {
        val r = OfflineSummary.summarize(talk, "zh")
        val texts = r.points.map { it.text }
        assertTrue(r.points.size in 3..8)
        assertTrue(texts.any { "一百二十八" in it })
        assertTrue(texts.none { it == "好的" || it == "你好" || it == "可以，没问题。" })
        // 保持原来先后
        assertEquals(texts, talk.map { it.text }.filter { it in texts })
    }

    @Test
    fun unansweredPartnerQuestionShows() {
        val r = OfflineSummary.summarize(talk, "zh")
        val all = r.points.map { it.text } + r.questions.map { it.text }
        assertTrue(all.any { "现在付还是吃完付" in it })
    }

    @Test
    fun englishAndFormat() {
        val en = listOf(
            you("Hi there, how can I help you today?"), me("I would like to check in, my booking number is 4471."),
            you("Thank you, the booking is for three nights in a double room."), me("Okay."),
            you("Breakfast is from seven to ten on the second floor."), me("Is the breakfast included in the room price?"),
        )
        val r = OfflineSummary.summarize(en, "en")
        assertTrue(r.points.any { "4471" in it.text })
        val s = OfflineSummary.format(r, "Me", "Them", "Key points", "Open questions")
        assertTrue(s.startsWith("Key points\n• "))
        assertTrue("Okay." !in s)
    }

    @Test
    fun emptyWhenOnlyFiller() {
        val r = OfflineSummary.summarize(listOf(me("好的"), you("谢谢"), me("嗯")), "zh")
        assertTrue(r.points.isEmpty())
    }
}
