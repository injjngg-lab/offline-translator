package com.offlinetranslator.app

import com.offlinetranslator.app.mt.JaPlain
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

/** 日语关西话换标准说法必须与 tests/bench/ja_plain.py 逐句一致（ja_plain_expected.json 由它 --gen 生成） */
class JaPlainTest {
    @Test
    fun matchesPythonReference() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("ja_plain_expected.json")!!.readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            assertEquals(c.getString("text"), c.getString("plain"), JaPlain.plain(c.getString("text")))
        }
    }

    @Test
    fun leavesStandardJapaneseAlone() {
        for (s in listOf("田中さんは来ません。", "このへんに郵便局はありますか？", "ええ、そうです。", "たいへんですね。", "じゃあ夜、前に言ってたとこ行かない？"))
            assertEquals(s, JaPlain.plain(s))
    }
}
