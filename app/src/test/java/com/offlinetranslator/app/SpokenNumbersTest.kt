package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.SpokenNumbers
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 口语时间数字改写（D-011L J5）必须与 tests/bench/spoken_numbers.py 逐句一致。
 * spoken_numbers_expected.json 由 tests/bench/gen_spoken_numbers_expected.py 生成：边界句 + 仓库测试集里会被改写的全部泰语/越南语句子 + 不改写的样本。
 */
class SpokenNumbersTest {
    @Test
    fun matchesPythonReference() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("spoken_numbers_expected.json")!!.readText())
        val failures = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val got = SpokenNumbers.normalize(c.getString("text"), Lang.fromCode(c.getString("lang"))!!)
            if (got != c.getString("norm")) failures += "${c.getString("text")} 期望 ${c.getString("norm")} 实际 $got"
        }
        assertTrue("共 ${cases.length()} 句，不一致 ${failures.size} 句：\n" + failures.take(20).joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun keyExamples() {
        assertEquals("19:30 ร้านปิดแล้ว", SpokenNumbers.normalize("หนึ่งทุ่มครึ่งร้านปิดแล้ว", Lang.TH))
        assertEquals("เขาทุ่มเทมาก", SpokenNumbers.normalize("เขาทุ่มเทมาก", Lang.TH))
        assertEquals("350.000 một đêm.", SpokenNumbers.normalize("Ba trăm năm mươi nghìn một đêm.", Lang.VI))
        assertEquals("50 năm rồi", SpokenNumbers.normalize("năm mươi năm rồi", Lang.VI))
        assertEquals("seven thirty", SpokenNumbers.normalize("seven thirty", Lang.EN))
        assertEquals("Встретимся в 7:30 у метро.", SpokenNumbers.normalize("Встретимся в полвосьмого у метро.", Lang.RU))
        assertEquals("7:45 буду дома.", SpokenNumbers.normalize("Без четверти восемь буду дома.", Lang.RU))
        assertEquals("половина второго урока прошла", SpokenNumbers.normalize("половина второго урока прошла", Lang.RU))
    }
}
