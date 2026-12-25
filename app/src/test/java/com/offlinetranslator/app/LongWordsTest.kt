package com.offlinetranslator.app

import com.offlinetranslator.app.mt.LongWords
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 泰老日韩越“长词里的一截”判断（D-009W）必须与对照实现 tests/bench/long_words.py 逐条一致（long_words_expected.json 由 tests/bench/gen_long_words_expected.py 生成） */
class LongWordsTest {
    init { ZhDict.install() }

    @Test
    fun matchesPython() {
        val arr = JSONArray(javaClass.classLoader!!.getResource("long_words_expected.json")!!.readText())
        val bad = ArrayList<String>()
        var n = 0
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val t = c.getString("text")
            val low = t.lowercase()
            val hits = c.getJSONArray("hits")
            for (k in 0 until hits.length()) {
                val h = hits.getJSONArray(k)
                n++
                if (LongWords.inside(low, h.getInt(0), h.getInt(1), c.getString("lang")) != h.getBoolean(2)) bad += "$t【${t.substring(h.getInt(0), h.getInt(1))}】期望 ${h.getBoolean(2)}"
            }
        }
        assertTrue(n > 500)
        assertEquals(bad.take(20).joinToString("\n"), 0, bad.size)
    }

    @Test
    fun examples() {
        assertTrue(LongWords.inside("스포트라이트 받았어", 0, 2, "ko"))   // 스포트라이트（聚光灯）里的 스포 不是“剧透”
        assertTrue(LongWords.inside("도망가야해요", 1, 3, "ko"))   // 도망가（逃跑）里的 망가 不是“黄漫”
        assertTrue(!LongWords.inside("스포 하지 마", 0, 2, "ko"))
    }
}
