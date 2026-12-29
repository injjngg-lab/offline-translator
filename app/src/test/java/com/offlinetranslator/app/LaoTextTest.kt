package com.offlinetranslator.app

import com.offlinetranslator.app.core.LaoText
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * D-001LO 老挝文写法统一、泰文换写老挝文必须与 Python 对照实现一致
 * （tests/speech_e2e/app_chain.py lo_norm、tests/bench/th2lo.py）。
 * lao_text_expected.json 由 `python3 tests/bench/gen_lao_text_expected.py` 生成。
 */
class LaoTextTest {
    private val expected = JSONObject(javaClass.classLoader!!.getResource("lao_text_expected.json")!!.readText())

    private fun each(key: String, f: (String) -> String) {
        val cases = expected.getJSONArray(key)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            assertEquals("$key: ${c.getString("text")}", c.getString("out"), f(c.getString("text")))
        }
    }

    @Test fun normMatchesPython() = each("norm") { LaoText.norm(it) }

    @Test fun thaiToLaoMatchesPython() = each("th2lo") { LaoText.thaiToLao(it) }

    @Test fun outMatchesPython() = each("out") { LaoText.out(it) }

    /** 识别结果清理时老挝语统一成标准写法，别的语言不动 */
    @Test fun normIsIdempotentAndLaoOnly() {
        assertEquals("ສຳຄັນ ໜຶ່ງ", LaoText.norm(LaoText.norm("ສໍາຄັນ ຫນຶ່ງ")))
        assertEquals("ทำ น้ำ", LaoText.norm("ทำ น้ำ"))
    }
}
