package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.ProperNames
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 专名词表（D-006E）必须与对照实现 tests/bench/proper_names.py 逐句一致：
 * proper_names_expected.json 由 tests/bench/proper_names/gen_expected.py 生成（名字测试句 1502 句、普通字幕句 800 句、边界例句）。
 */
class ProperNamesTest {
    init { ZhDict.install() }

    private val pn by lazy { ProperNames.parse(File("src/main/assets/lexicon/proper_names.json").readText()) }
    private val exp by lazy { JSONObject(javaClass.classLoader!!.getResource("proper_names_expected.json")!!.readText()) }

    @After
    fun tearDown() = ProperNames.install(null)

    private fun ins(a: JSONArray) = (0 until a.length()).map { a.getJSONArray(it).let { p -> ProperNames.Inserted(p.getString(0), p.getString(1)) } }

    @Test
    fun mixMatchesPython() {
        assertEquals("期望值文件和词表版本不一致，重跑 gen_expected.py", exp.getInt("version"), pn.version)
        ProperNames.install(pn)
        val arr = exp.getJSONArray("cases")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val from = Lang.fromCode(c.getString("src"))!!
            val to = if (from == Lang.ZH) Lang.EN else Lang.ZH
            val text = c.getString("text")
            val (m, got) = pn.mix(text, from, to)
            if (m != c.getString("mixed")) bad += "$text 期望 ${c.getString("mixed")} 实际 $m"
            if (got != ins(c.getJSONArray("inserted"))) bad += "$text 换进去的期望 ${c.getJSONArray("inserted")} 实际 $got"
            if (from == Lang.EN) {
                val cov = pn.coveredCaps(text)
                if (cov != c.getString("covered")) bad += "$text 去专名期望 ${c.getString("covered")} 实际 $cov"
                val u = OfflineTranslator.hasUnlistedEnName(text, Lang.ZH)
                if (u != c.getBoolean("unlisted")) bad += "$text 词表外专名期望 ${c.getBoolean("unlisted")} 实际 $u"
            }
        }
        assertTrue("${bad.size}/${arr.length()} 处不一致：\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun fixOutputMatchesPython() {
        val arr = exp.getJSONArray("fix")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val got = ProperNames.fixOutput(c.getString("out"), ins(c.getJSONArray("inserted")), Lang.fromCode(c.getString("src"))!!, Lang.fromCode(c.getString("tgt"))!!)
            if (c.isNull("fixed")) assertNull(c.getString("out"), got) else assertEquals(c.getString("out"), c.getString("fixed"), got)
        }
        val p = exp.getJSONArray("partial")
        for (i in 0 until p.length()) {
            val c = p.getJSONObject(i)
            assertEquals(c.getString("part"), c.getString("fixed"), ProperNames.fixPartial(c.getString("part"), ins(c.getJSONArray("inserted"))))
        }
    }

    /** 用户 12-23 要的例子：名胜、人名不再因为专名交混元；词表外的大写专名照旧交混元；普通词不被误换 */
    @Test
    fun examples() {
        ProperNames.install(pn)
        assertEquals("我们明天去the Terracotta Army玩吧。", pn.mix("我们明天去兵马俑玩吧。", Lang.ZH, Lang.EN).first)
        // D-009W：快模型本来就译得对的名字（故宫、周杰伦，云端逐个实测）不再换，免得混写坏了整句
        assertEquals("我们明天去故宫玩吧。", pn.mix("我们明天去故宫玩吧。", Lang.ZH, Lang.EN).first)
        assertEquals("我最喜欢周杰伦的歌。", pn.mix("我最喜欢周杰伦的歌。", Lang.ZH, Lang.EN).first)
        assertEquals("这个花园很漂亮。", pn.mix("这个花园很漂亮。", Lang.ZH, Lang.EN).first)
        assertEquals("Let's visit Z1 tomorrow." to listOf(ProperNames.Inserted("Z1", "颐和园")), pn.mix("Let's visit the Summer Palace tomorrow.", Lang.EN, Lang.ZH))
        assertFalse(OfflineTranslator.hasUnlistedEnName("Let's visit the Temple of Heaven tomorrow.", Lang.ZH))
        assertTrue(OfflineTranslator.hasUnlistedEnName("I met John at the bar.", Lang.ZH))
        assertEquals("We stayed in a white house.", pn.mix("We stayed in a white house.", Lang.EN, Lang.ZH).first)
        assertEquals("明天我们去颐和园吧。", ProperNames.fixOutput("明天我们去Z1吧。", listOf(ProperNames.Inserted("Z1", "颐和园")), Lang.EN, Lang.ZH))
    }
}
