package com.offlinetranslator.app

import com.offlinetranslator.app.tts.NumberSpoken
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 朗读前数字读法（H1，D-008J）：和 Python 对照 tests/bench/number_spoken.py 逐字一致（期望值由 gen_number_spoken_expected.py 生成）。 */
class NumberSpokenTest {
    private val cases by lazy { JSONArray(javaClass.classLoader!!.getResource("number_spoken_expected.json")!!.readText()) }

    @Test
    fun sameAsPythonMirror() {
        val bad = ArrayList<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val got = NumberSpoken.verbalize(c.getString("text"), c.getString("lang"))
            if (got != c.getString("spoken")) bad += "[${c.getString("lang")}] ${c.getString("text")}\n  期望 ${c.getString("spoken")}\n  实际 $got"
        }
        assertTrue("${bad.size}/${cases.length()} 条和 Python 对照不一致：\n" + bad.take(10).joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun keyReadings() {
        assertEquals("ทั้งหมด ยี่สิบเอ็ด บาท", NumberSpoken.verbalize("ทั้งหมด 21 บาท", "th"))
        assertEquals("ລາຄາ ຊາວພັນ ກີບ", NumberSpoken.verbalize("ລາຄາ 20000 ກີບ", "lo"))
        assertEquals("I was born in nineteen ninety-nine.", NumberSpoken.verbalize("I was born in 1999.", "en"))
        assertEquals("电量还剩百分之57，航班西诶123", NumberSpoken.verbalize("电量还剩57%，航班CA123", "zh"))
        assertEquals("全部でにせんはっぴゃくよんじゅうなな円です。", NumberSpoken.verbalize("全部で2847円です。", "ja"))
        assertEquals("표 스무 장 주세요.", NumberSpoken.verbalize("표 20장 주세요.", "ko"))
        assertEquals("Pin còn năm mươi bảy phần trăm.", NumberSpoken.verbalize("Pin còn 57%.", "vi"))
        // 没有数字的句子原样返回；其他语言不动
        assertEquals("Hello there.", NumberSpoken.verbalize("Hello there.", "en"))
        assertEquals("Привет 5", NumberSpoken.verbalize("Привет 5", "ru"))
    }
}
