package com.offlinetranslator.app

import com.offlinetranslator.app.core.LiveCaption
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 实时字幕灰字“两次一致”和两行排版：和 tests/media_cap/live_caption.py 逐条一致（G-mirror） */
class LiveCaptionTest {
    private val data by lazy { JSONObject(javaClass.classLoader!!.getResource("live_caption_expected.json")!!.readText()) }

    @Test
    fun grayAgreementMatchesPython() {
        val arr = data.getJSONArray("agree")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val g = LiveCaption.GrayAgreement(c.getString("lang"))
            val ticks = c.getJSONArray("ticks")
            val out = c.getJSONArray("out")
            for (k in 0 until ticks.length()) {
                val (stable, tail) = g.feed(ticks.getString(k))
                val exp = out.getJSONArray(k)
                assertEquals("第 $i 组第 $k 拍 稳定部分", exp.getString(0), stable)
                assertEquals("第 $i 组第 $k 拍 尾巴", exp.getString(1), tail)
            }
        }
    }

    @Test
    fun layoutMatchesPython() {
        val arr = data.getJSONArray("layout")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val got = LiveCaption.layout(c.getString("text"), c.getString("lang"), c.getInt("cols"))
            val exp = c.getJSONArray("out")
            assertEquals("第 $i 条行数", exp.length(), got.size)
            for (k in 0 until exp.length()) assertEquals("第 $i 条第 $k 行", exp.getString(k), got[k])
        }
    }

    @Test
    fun fillersAndFragmentsMatchPython() {
        val fil = data.getJSONArray("fillers")
        for (i in 0 until fil.length()) {
            val c = fil.getJSONObject(i)
            assertEquals("填充词第 $i 条", c.getString("out"), LiveCaption.dropFillers(c.getString("text"), c.getString("lang")))
        }
        val noise = data.getJSONArray("noise")
        for (i in 0 until noise.length()) {
            val c = noise.getJSONObject(i)
            assertEquals("无内容声音第 $i 条 ${c.getString("lang")} ${c.getString("text")}", c.getBoolean("out"), LiveCaption.isNoise(c.getString("text"), c.getString("lang")))
        }
        val frag = data.getJSONArray("fragment")
        for (i in 0 until frag.length()) {
            val c = frag.getJSONObject(i)
            assertEquals("碎句第 $i 条 ${c.getString("text")}", c.getBoolean("out"), LiveCaption.isFragment(c.getString("text"), c.getString("lang")))
        }
    }

    @Test
    fun minShowMatchesPython() {
        val arr = data.getJSONArray("min_show")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            assertEquals("最短显示 ${c.getString("text")}", c.getLong("out"), LiveCaption.minShowMs(c.getString("text")))
        }
    }

    @Test
    fun shownNeverShrinksWithoutTwoAgreeingRevisions() {
        val g = LiveCaption.GrayAgreement("zh")
        g.feed("我们明天去机场")
        assertEquals("我们明天去机场", g.feed("我们明天去机场吧").first)
        // 只有一次改口：已显示的不收回
        assertEquals("我们明天去机场", g.feed("我们后天去机场吧").first)
        g.reset()
        assertEquals("", g.feed("新的一句").first)
    }

    @Test
    fun linesFitWidth() {
        for (l in LiveCaption.layout("我们明天早上八点在酒店门口集合然后一起坐大巴去机场", "zh", 16, 5))
            assertTrue(l, LiveCaption.displayWidth(l) <= 16)
    }
}
