package com.offlinetranslator.app

import com.offlinetranslator.app.asr.ZhDisfluency
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

/** R60 中文口语重复清理必须与 tests/bench/zh_disfluency.py 逐句一致（zh_disfluency_expected.json 由它 --gen 生成） */
class ZhDisfluencyTest {
    @Test
    fun matchesPythonReference() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("zh_disfluency_expected.json")!!.readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            assertEquals(c.getString("text"), c.getString("clean"), ZhDisfluency.clean(c.getString("text")))
        }
    }

    @Test
    fun userScreenshotCase() {
        assertEquals("下午跟你一搞就完了", ZhDisfluency.clean("下午跟跟你一搞就完了"))
        assertEquals("明天上午钱交就说", ZhDisfluency.clean("明天上午钱交交交就说"))
        assertEquals("谢谢你", ZhDisfluency.clean("谢谢谢谢你"))
    }
}
