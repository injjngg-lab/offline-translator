package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.CjkPunct
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

/** 中日文译文半角标点换全角必须与 tests/bench/cjk_punct.py 逐句一致（cjk_punct_expected.json 由它 --gen 生成） */
class CjkPunctTest {
    @Test
    fun matchesPythonReference() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("cjk_punct_expected.json")!!.readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val to = Lang.entries.first { it.code == c.getString("to") }
            assertEquals(c.getString("text"), c.getString("fixed"), CjkPunct.fix(to, c.getString("text")))
        }
    }

    @Test
    fun keepsNumbersAndLinks() {
        assertEquals("一共1,000日元，可以吗？", CjkPunct.fix(Lang.ZH, "一共1,000日元,可以吗?"))
        assertEquals("比分是2:1。", CjkPunct.fix(Lang.ZH, "比分是2:1。"))
        assertEquals("Yes, really?", CjkPunct.fix(Lang.EN, "Yes, really?"))
    }

    /** 一个字一个字往外出时，已经换成全角的不会再变回去 */
    @Test
    fun stableWhileStreaming() {
        val full = "诶,没有啊,其实有啊?好的!"
        val done = CjkPunct.fix(Lang.ZH, full)
        for (k in 1..full.length) {
            val part = CjkPunct.fix(Lang.ZH, full.substring(0, k))
            assertEquals(done.substring(0, part.length), part)
        }
    }
}
