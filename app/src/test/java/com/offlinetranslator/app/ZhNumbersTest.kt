package com.offlinetranslator.app

import com.offlinetranslator.app.asr.ZhNumbers
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

/** asr/ZhNumbers.kt 和 tests/bench/zh_numbers.py 逐条一致（zh_numbers_expected.json 由 gen_zh_numbers_expected.py 生成）。 */
class ZhNumbersTest {
    @Test fun matchesPython() {
        val arr = JSONObject(javaClass.classLoader!!.getResource("zh_numbers_expected.json")!!.readText()).getJSONArray("normalize")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val got = ZhNumbers.normalize(c.getString("text"))
            if (got != c.getString("out")) bad += "${c.getString("text")} 应为 ${c.getString("out")}，实际 $got"
        }
        assertTrue("和 zh_numbers.py 不一致（${bad.size}/${arr.length()}）：\n" + bad.joinToString("\n"), bad.isEmpty())
        assertTrue(arr.length() >= 50)
    }
}
