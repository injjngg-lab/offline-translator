package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.ProperNamesAsia
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 越泰老日韩↔中专名词表（D-007N）必须与对照实现 tests/bench/proper_names_asia.py 逐句一致：
 * proper_names_asia_expected.json 由 tests/bench/proper_names_asia/gen_expected.py 生成（边界例句 + 每方向字幕/台词各 200 句）。
 */
class ProperNamesAsiaTest {
    init { ZhDict.install() }

    private val pn by lazy { ProperNamesAsia.parse(File("src/main/assets/lexicon/proper_names_asia.json").readText()) }
    private val exp by lazy { JSONObject(javaClass.classLoader!!.getResource("proper_names_asia_expected.json")!!.readText()) }

    @After
    fun tearDown() = ProperNamesAsia.install(null)

    @Test
    fun mixMatchesPython() {
        assertEquals("期望值文件和词表版本不一致，重跑 gen_expected.py", exp.getInt("version"), pn.version)
        val arr = exp.getJSONArray("cases")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val text = c.getString("text")
            val (m, got) = pn.mix(text, c.getString("src"), c.getString("tgt"))
            val e = c.getJSONArray("inserted")
            val want = (0 until e.length()).map { e.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }
            if (m != c.getString("mixed") || got != want) bad += "$text 期望 ${c.getString("mixed")} 实际 $m"
            val (mp, pins) = pn.mixPh(text, c.getString("src"), c.getString("tgt"))
            if (mp != c.getString("ph") || pins != pairs(c.getJSONArray("ph_ins"))) bad += "$text 占位符期望 ${c.getString("ph")} 实际 $mp"
        }
        assertTrue("${bad.size}/${arr.length()} 处不一致：\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
    }

    private fun pairs(e: org.json.JSONArray) = (0 until e.length()).map { e.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }

    @Test
    fun fixOutputMatchesPython() {
        val arr = exp.getJSONArray("fix")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val got = ProperNamesAsia.fixOutput(c.getString("out"), pairs(c.getJSONArray("ins")), c.getString("tgt"))
            if (c.isNull("fixed")) assertEquals(c.getString("out"), null, got) else assertEquals(c.getString("out"), c.getString("fixed"), got)
        }
        val p = exp.getJSONArray("partial")
        for (i in 0 until p.length()) {
            val c = p.getJSONObject(i)
            assertEquals(c.getString("part"), c.getString("fixed"), ProperNamesAsia.fixPartial(c.getString("part"), pairs(c.getJSONArray("ins"))))
        }
    }

    /** 用户要的效果：句子里的地名先换成标准译法；普通说法、语言名、音译名里的片段不换 */
    @Test
    fun examples() {
        ProperNamesAsia.install(pn)
        assertEquals("我想去กรุงเทพฯ和เชียงใหม่玩。", ProperNamesAsia.mixFor("我想去曼谷和清迈玩。", Lang.ZH, Lang.TH))
        assertEquals("我想去ຫຼວງພະບາງ和ວຽງຈັນ。", ProperNamesAsia.mixFor("我想去琅勃拉邦和万象。", Lang.ZH, Lang.LO))
        // 占位符做法：快模型本来就译得对的名字（新德里，D-009W 逐个实测）不换，冷门名字换成 Z1，译完换回标准译法
        val (ph, ins) = ProperNamesAsia.mixPhFor("我想去新德里，我昨天看了一个关于丹尼斯·加博尔的视频。", Lang.ZH, Lang.VI)
        assertEquals("我想去新德里，我昨天看了一个关于Z1的视频。", ph)
        assertEquals(listOf("Z1" to "Dennis Gabor"), ins)
        assertEquals("Hôm qua tôi xem video về Dennis Gabor.", ProperNamesAsia.fixOutput("Hôm qua tôi xem video về Z1.", ins, "vi"))
        assertEquals(null, ProperNamesAsia.fixOutput("Hôm qua tôi xem video.", ins, "vi"))
        assertEquals("Tôi muốn đi 河内 và 岘港.", ProperNamesAsia.mixFor("Tôi muốn đi Hà Nội và Đà Nẵng.", Lang.VI, Lang.ZH))
        assertEquals("ภาษาอังกฤษยากไหม", ProperNamesAsia.mixFor("ภาษาอังกฤษยากไหม", Lang.TH, Lang.ZH))
        assertEquals("阿曼达和加西亚是朋友。", ProperNamesAsia.mixFor("阿曼达和加西亚是朋友。", Lang.ZH, Lang.VI))
        assertEquals("패들로 엉덩이 세 대만. 세게 말고.", ProperNamesAsia.mixFor("패들로 엉덩이 세 대만. 세게 말고.", Lang.KO, Lang.ZH))
        assertEquals("我去北京。", ProperNamesAsia.mixFor("我去北京。", Lang.ZH, Lang.EN))   // 英中归 ProperNames（D-006E）
    }

    /** 速度门槛（用户 12-23 问“词表这么大会不会导致时间很长”）：每句查表平均 ≤1 毫秒 */
    @Test
    fun fastEnough() {
        val arr = exp.getJSONArray("cases")
        val list = (0 until arr.length()).map { arr.getJSONObject(it) }
        repeat(2) { for (c in list) pn.mix(c.getString("text"), c.getString("src"), c.getString("tgt")) }   // 预热
        val t0 = System.nanoTime()
        for (c in list) pn.mix(c.getString("text"), c.getString("src"), c.getString("tgt"))
        val ms = (System.nanoTime() - t0) / 1e6 / list.size
        println("ProperNamesAsia：${list.size} 句，平均每句 ${"%.4f".format(ms)} ms")
        assertTrue("每句查表 $ms ms，超过 1 ms", ms <= 1.0)
    }
}
