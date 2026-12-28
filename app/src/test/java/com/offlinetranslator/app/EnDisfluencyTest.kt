package com.offlinetranslator.app

import com.offlinetranslator.app.asr.EnDisfluency
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

/** A7 英语口语填充词/口吃清理必须与 tests/bench/en_disfluency.py 逐句一致（en_disfluency_expected.json 由它 --gen 生成） */
class EnDisfluencyTest {
    @Test
    fun matchesPythonReference() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("en_disfluency_expected.json")!!.readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            assertEquals(c.getString("text"), c.getString("clean"), EnDisfluency.clean(c.getString("text")))
        }
    }

    @Test
    fun keepsMeaningfulRepeats() {
        assertEquals("it lasted me for about a day, a day and a half", EnDisfluency.clean("it lasted me for about a day, a day and a half"))
        assertEquals("I know that that is true.", EnDisfluency.clean("I know that that is true."))
        assertEquals("Uh huh, she looked at me.", EnDisfluency.clean("Uh huh, she looked at me."))
    }
}
