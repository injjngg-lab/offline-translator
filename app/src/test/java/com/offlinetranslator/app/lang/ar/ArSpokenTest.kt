package com.offlinetranslator.app.lang.ar

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.SpokenNumbers
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阿拉伯语送翻译前的改写（D-001AR）必须与 tests/lang/ar/ar_spoken.py 逐句一致。
 * ar_spoken_expected.json 由 tests/lang/ar/gen_ar_spoken_expected.py 生成：边界句 + 仓库测试集里所有阿拉伯语句子。
 */
class ArSpokenTest {
    @Test
    fun matchesPythonReference() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("lang/ar/ar_spoken_expected.json")!!.readText())
        val failures = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val got = ArSpoken.normalize(c.getString("text"))
            if (got != c.getString("norm")) failures += "${c.getString("text")} 期望 ${c.getString("norm")} 实际 $got"
        }
        assertTrue("共 ${cases.length()} 句，不一致 ${failures.size} 句：\n" + failures.take(20).joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun keyExamples() {
        // 口语数字、房号、钟点
        assertEquals("حرارتي كانت 38 الصبح", ArSpoken.normalize("حرارتي كانت تمانية وتلاتين الصبح"))
        assertEquals("غرفة 804", ArSpoken.normalize("غرفة تمانمية وأربعة"))
        assertEquals("الصعود يبدأ الساعة 9:45", ArSpoken.normalize("الصعود يبدأ الساعة عشرة إلا ربع"))
        assertEquals("دي ب 1200 جنيه مصري", ArSpoken.normalize("دي بألف وميتين جنيه"))
        // 不该动的
        assertEquals("ألف شكر", ArSpoken.normalize("ألف شكر"))
        assertEquals("المية سخنة", ArSpoken.normalize("المية سخنة"))
        assertEquals("لست متأكدا", ArSpoken.normalize("لست متأكدا"))
        assertEquals("أبي يشتغل في البنك", ArSpoken.normalize("أبي يشتغل في البنك"))
        assertEquals("你好 hello", ArSpoken.normalize("你好 hello"))
        // 口语高频词
        assertEquals("ألو، أريد أن أطلب توصيل.", ArSpoken.normalize("ألو، أبي أطلب توصيل."))
        assertEquals("آخر كلام بكم السعر؟", ArSpoken.normalize("آخر كلام بكام؟"))
    }

    @Test
    fun wiredThroughTheLanguageModule() {
        // 公共入口（翻译各条路都走它）到阿拉伯语模块是通的，别的语言不受影响
        assertEquals("غرفة 804", SpokenNumbers.normalize("غرفة تمانمية وأربعة", Lang.AR))
        assertEquals("غرفة تمانمية وأربعة", SpokenNumbers.normalize("غرفة تمانمية وأربعة", Lang.ZH))
    }
}
