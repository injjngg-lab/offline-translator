package com.offlinetranslator.app

import com.offlinetranslator.app.mt.OutputCheck
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * C4 译文自检（译错语言、长度不对）必须与 tests/bench/output_check.py 一致（常数相同、每条用例结果相同）。
 * output_check_expected.json 由 `python3 tests/bench/output_check.py --gen` 生成。
 */
class OutputCheckTest {
    private val expected = JSONObject(javaClass.classLoader!!.getResource("output_check_expected.json")!!.readText())

    private fun JSONObject.optStr(key: String): String? = if (isNull(key)) null else getString(key)

    @Test
    fun constantsMatchPython() {
        val e = expected.getJSONObject("EXPECT")
        assertEquals(e.keys().asSequence().toSet(), OutputCheck.EXPECT.keys)
        for (k in e.keys()) {
            val a = e.getJSONArray(k)
            assertEquals(k, (0 until a.length()).map { a.getString(it) }.toSet(), OutputCheck.EXPECT[k])
        }
        val l = expected.getJSONObject("LEN_LIMITS")
        assertEquals(l.keys().asSequence().toSet(), OutputCheck.LEN_LIMITS.keys)
        for (k in l.keys()) {
            val a = l.getJSONArray(k)
            assertEquals(k, a.getDouble(0), OutputCheck.LEN_LIMITS[k]!!.first, 0.0)
            assertEquals(k, a.getDouble(1), OutputCheck.LEN_LIMITS[k]!!.second, 0.0)
        }
        assertEquals(expected.getInt("MIN_UNITS"), OutputCheck.MIN_UNITS)
    }

    @Test
    fun casesMatchPython() {
        val cases = expected.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val src = c.getString("src"); val out = c.getString("out")
            val f = c.getString("from"); val t = c.getString("to")
            val tag = "$src → $out"
            assertEquals(tag, c.optStr("wrong_lang"), OutputCheck.wrongLang(out, t))
            assertEquals(tag, c.getDouble("units_src"), OutputCheck.units(src, f), 1e-9)
            assertEquals(tag, c.getDouble("units_out"), OutputCheck.units(out, t), 1e-9)
            assertEquals(tag, c.optStr("length"), OutputCheck.badLength(out, src, f, t))
            assertEquals(tag, c.optStr("check"), OutputCheck.check(out, src, f, t))
        }
    }
}
