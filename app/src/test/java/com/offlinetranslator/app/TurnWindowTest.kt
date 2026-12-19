package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.TurnWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-015：长段说话的“定稿 + 未定稿”一轮话（TurnWindow） */
class TurnWindowTest {
    private fun sec(s: Float) = FloatArray((s * TurnWindow.SAMPLE_RATE).toInt()) { 0.1f }

    @Test
    fun windowGrowsUntilLimitThenCommits() {
        val t = TurnWindow(Lang.EN, Lang.ZH)
        assertFalse(t.admit(sec(6f)))
        t.openSource = "So the thing is"
        t.openTranslation = "问题是"
        // 第二段：两段一起重新识别（中间垫 0.2 秒静音）
        val w = t.peekWindow(sec(5f))
        assertEquals((11.2f * TurnWindow.SAMPLE_RATE).toInt(), w.size)
        assertFalse(t.admit(sec(5f)))
        assertEquals(2, t.openCount)
        assertEquals(w.size, t.windowAudio().size)
        t.openSource = "So the thing is, we never booked the hotel"
        t.openTranslation = "问题是，我们根本没订酒店"
        assertNull(t.contextLine())
        // 第三段 10 秒：拼起来超过 20 秒 → 前两段定稿，只重识别这一段
        val third = sec(10f)
        assertSame(third, t.peekWindow(third))
        assertTrue(t.admit(third))
        assertEquals(1, t.openCount)
        assertEquals("So the thing is, we never booked the hotel", t.committedSource)
        assertEquals("问题是，我们根本没订酒店", t.committedTranslation)
        assertEquals("So the thing is, we never booked the hotel", t.contextLine())
        t.openSource = "and the flight was cancelled."
        assertEquals("So the thing is, we never booked the hotel, and the flight was cancelled.", t.source())
        assertEquals("问题是，我们根本没订酒店航班也取消了。", t.translation("航班也取消了。"))
    }

    @Test
    fun singleLongSegmentStandsAlone() {
        val t = TurnWindow(Lang.ZH, Lang.EN)
        val long = sec(25f)   // 说话检测最长 25 秒硬切
        assertSame(long, t.peekWindow(long))
        assertFalse(t.admit(long))
        t.openSource = "我们先去酒店"
        t.openTranslation = "Let's go to the hotel first"
        assertTrue(t.admit(sec(2f)))
        assertEquals("Let's go to the hotel first", t.committedTranslation)
        assertEquals("Let's go to the hotel first and then eat", t.translation("and then eat"))
    }

    @Test
    fun contextKeepsOnlyTheTail() {
        val t = TurnWindow(Lang.ZH, Lang.EN)
        t.admit(sec(1f))
        t.openSource = "一".repeat(100)
        t.commit()
        assertEquals(TurnWindow.CONTEXT_UNITS, t.contextLine()!!.length)
        val e = TurnWindow(Lang.EN, Lang.ZH)
        e.admit(sec(1f))
        e.openSource = (1..100).joinToString(" ") { "w$it" }
        e.commit()
        assertTrue(e.contextLine()!!.startsWith("w"))
        assertTrue(e.contextLine()!!.endsWith("w100"))
    }

    @Test
    fun joinTranslationBySpacing() {
        assertEquals("你好世界", TurnWindow.joinTranslation("你好", "世界", Lang.ZH))
        assertEquals("Hello world", TurnWindow.joinTranslation("Hello", "world", Lang.EN))
        assertEquals("Hello", TurnWindow.joinTranslation("Hello", " ", Lang.EN))
        assertEquals("สวัสดีครับ", TurnWindow.joinTranslation("สวัสดี", "ครับ", Lang.TH))
    }
}
