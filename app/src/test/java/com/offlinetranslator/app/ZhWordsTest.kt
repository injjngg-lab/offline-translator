package com.offlinetranslator.app

import com.offlinetranslator.app.asr.JiebaLite
import com.offlinetranslator.app.mt.ZhWords
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/** 单元测试里装上 App 自带的分词词典（真机由 ChineseHomophoneFixer.load 装）；查中文词边界的测试都要先装 */
object ZhDict {
    private val dict by lazy { GZIPInputStream(File("src/main/assets/zh_fix/jieba_words.gz.dat").inputStream()).use { JiebaLite.read(it) } }
    private val long by lazy { com.offlinetranslator.app.mt.LongWords.install(File("src/main/assets/lexicon/long_words.json").readText()) }
    /** 同时装上泰老日韩越的长词清单（D-009W，真机由 LongWords.load 装） */
    fun install() { ZhWords.dict = dict; long }
}

/** 中文词边界判断（D-009W）必须与对照实现 tests/bench/zh_words.py 逐条一致（zh_words_expected.json 由 tests/bench/gen_zh_words_expected.py 生成） */
class ZhWordsTest {
    init { ZhDict.install() }

    @Test
    fun matchesPython() {
        val arr = JSONArray(javaClass.classLoader!!.getResource("zh_words_expected.json")!!.readText())
        val bad = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val t = c.getString("text")
            val hits = c.getJSONArray("hits")
            for (k in 0 until hits.length()) {
                val h = hits.getJSONArray(k)
                val a = h.getInt(0); val b = h.getInt(1)
                if (ZhWords.ok(t, a, b) != h.getBoolean(2)) bad += "$t【${t.substring(a, b)}】ok 期望 ${h.getBoolean(2)}"
                if (ZhWords.accident(t, a, b) != h.getBoolean(3)) bad += "$t【${t.substring(a, b)}】accident 期望 ${h.getBoolean(3)}"
            }
        }
        assertEquals(bad.take(20).joinToString("\n"), 0, bad.size)
    }
}
