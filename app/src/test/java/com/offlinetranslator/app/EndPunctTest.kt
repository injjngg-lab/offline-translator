package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.TurnWindow
import com.offlinetranslator.app.mt.EndPunct
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

/** 译文补句末标点必须与 tests/bench/end_punct.py 逐句一致（end_punct_expected.json 由它生成）；66eb58f 真机中文包的原句 */
class EndPunctTest {
    @Test
    fun matchesPythonReference() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("end_punct_expected.json")!!.readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val to = Lang.entries.first { it.code == c.getString("to") }
            assertEquals(c.getString("src"), c.getString("fixed"), EndPunct.fix(c.getString("src"), c.getString("out"), to))
        }
    }

    /** 真机：几段译文接起来不再是 “won’t answer What does he mean?” */
    @Test
    fun joinedPiecesShowSentenceBreak() {
        val a = EndPunct.fix("我们到处找到他他应该不接。", "but he probably won’t answer", Lang.EN)
        val b = EndPunct.fix("什么叫他？", "What does he mean?", Lang.EN)
        assertEquals("but he probably won’t answer. What does he mean?", TurnWindow.joinTranslation(a, b, Lang.EN))
        assertEquals("Give me some electricity. Right?",
            TurnWindow.joinTranslation(EndPunct.fix("喂个电。", "Give me some electricity", Lang.EN), EndPunct.fix("对吧？", "Right", Lang.EN), Lang.EN))
    }
}
