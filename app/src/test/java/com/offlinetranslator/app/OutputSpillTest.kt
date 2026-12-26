package com.offlinetranslator.app

import com.offlinetranslator.app.mt.OutputSpill
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R60 译文粗话外溢检查必须与 tests/bench/output_spill.py 一致（词表逐字相同、每条用例结果相同）。
 * output_spill_expected.json 由 `python3 tests/bench/output_spill.py --gen` 生成。
 */
class OutputSpillTest {
    private val expected = JSONObject(javaClass.classLoader!!.getResource("output_spill_expected.json")!!.readText())

    @Test
    fun listsMatchPython() {
        val v = expected.getJSONObject("VULGAR")
        val keys = v.keys().asSequence().toSet()
        assertEquals(keys, OutputSpill.VULGAR.keys)
        for (k in keys) {
            val arr = v.getJSONArray(k)
            assertEquals(k, (0 until arr.length()).map { arr.getString(it) }, OutputSpill.VULGAR[k])
        }
        val z = expected.getJSONArray("ZH_NORMAL")
        assertEquals((0 until z.length()).map { z.getString(it) }, OutputSpill.ZH_NORMAL)
    }

    @Test
    fun casesMatchPython() {
        val cases = expected.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val src = c.getString("src"); val out = c.getString("out")
            val f = c.getString("src_lang"); val t = c.getString("to")
            assertEquals(out, c.getInt("out_hits"), OutputSpill.hits(out, t))
            assertEquals(src, c.getInt("src_hits"), OutputSpill.hits(src, f))
            assertEquals("$src → $out", c.getBoolean("spilled"), OutputSpill.spilled(out, src, f, t))
            if (c.has("odd")) {
                val odd = c.getJSONArray("odd")
                assertEquals(src, (0 until odd.length()).map { odd.getString(it) }, OutputSpill.oddTokens(src, f))
                assertEquals(src, c.getString("masked"), OutputSpill.mask(src, OutputSpill.oddTokens(src, f)).first)
            }
        }
    }

    /** D-007E 真机诊断：识别错词 pornogium 换成占位符翻，译文里原样留下 */
    @Test
    fun oddTokenKeptAsIs() {
        val (m, pairs) = OutputSpill.mask("He's making a solid new pornogium.", listOf("pornogium"))
        assertEquals("He's making a solid new Z1.", m)
        assertEquals("他正在做一个很棒的新pornogium。", OutputSpill.unmask("他正在做一个很棒的新Z1。", pairs))
        assertEquals(null, OutputSpill.unmask("他正在做一个很棒的新作品。", pairs))
    }

    /** 用户 12-21 截图原句：普通电话录音被译成 fuck you */
    @Test
    fun userScreenshotCase() {
        assertTrue(OutputSpill.spilled("And this afternoon we'll just fuck you and it's over.", "下午跟跟你一搞就完了", "zh", "en"))
        assertFalse(OutputSpill.spilled("I'll be done with you this afternoon.", "下午跟你一搞就完了", "zh", "en"))
        // 原文自己就是成人话（词表认定）时照原意翻，不算外溢（R37）
        assertFalse(OutputSpill.spilled("I want to fuck you.", "我想要你", "zh", "en", srcAdult = true))
    }
}
