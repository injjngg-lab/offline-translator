package com.offlinetranslator.app

import com.offlinetranslator.app.asr.ZhNumbers
import com.offlinetranslator.app.core.Lang
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** asr/ZhNumbers.kt 和 tests/bench/zh_numbers.py 逐条一致（zh_numbers_expected.json 由 gen_zh_numbers_expected.py 生成）。 */
class ZhNumbersTest {
    private val root by lazy { JSONObject(javaClass.classLoader!!.getResource("zh_numbers_expected.json")!!.readText()) }

    @Before fun loadKeep() {
        val f = listOf(File("src/main/assets/asr/zh_num_keep.txt"), File("app/src/main/assets/asr/zh_num_keep.txt")).first { it.exists() }
        ZhNumbers.keep = ZhNumbers.parseKeep(f.readText())
    }

    private fun check(name: String, min: Int, f: (String) -> String) {
        val arr = root.getJSONArray(name)
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val got = f(c.getString("text"))
            if (got != c.getString("out")) bad += "${c.getString("text")} 应为 ${c.getString("out")}，实际 $got"
        }
        assertTrue("$name 和 zh_numbers.py 不一致（${bad.size}/${arr.length()}）：\n" + bad.joinToString("\n"), bad.isEmpty())
        assertTrue(arr.length() >= min)
    }

    @Test fun matchesPython() = check("normalize", 60) { ZhNumbers.normalize(it) }

    @Test fun streamSafeMatchesPython() = check("stream_safe", 10) { ZhNumbers.streamSafe(it) }

    /** 用户给的例子和不许改的说法（R87） */
    @Test fun userExamples() {
        assertEquals("300块", ZhNumbers.normalize("三百块"))
        assertEquals("一个人", ZhNumbers.normalize("一个人"))
        assertEquals("三心二意", ZhNumbers.normalize("三心二意"))
        assertEquals("五十岚优今年28岁", ZhNumbers.normalize("五十岚优今年二十八岁"))
        assertEquals("three hundred 三百块", ZhNumbers.out(Lang.EN, "three hundred 三百块"))
    }

    /** 边出边显示：已经显示的字不回头改（每一步都是下一步的开头），最后一步是整句的开头 */
    @Test fun streamSafeOnlyGrows() {
        for (full in listOf("票价是三百块钱，明天八点四十出发，一共二十来个人。", "他是五十岚先生，今年三十五岁，住在八千代市十五年了", "小鹏S九T和蔚来ET五T，航班MU五七三五")) {
            var prev = ""
            for (n in 1..full.length) {
                val cur = ZhNumbers.streamSafe(full.substring(0, n))
                assertTrue("第 $n 字时“$prev”→“$cur”回头改了", cur.startsWith(prev))
                prev = cur
            }
            assertTrue(ZhNumbers.normalize(full).startsWith(prev))
        }
    }

    /** G5：日语识别结果只改字母加数字型号，其他汉字数字不动 */
    @Test fun japaneseModelsOnly() {
        assertEquals("M16ライフルで三人", ZhNumbers.out(com.offlinetranslator.app.core.Lang.JA, "M十六ライフルで三人"))
        assertEquals("小鹏S9T", ZhNumbers.out(com.offlinetranslator.app.core.Lang.ZH, "小鹏S九T"))
        assertEquals("S九T", ZhNumbers.out(com.offlinetranslator.app.core.Lang.EN, "S九T"))
    }
}
