package com.offlinetranslator.app

import com.offlinetranslator.app.ocr.AsterPrep
import com.offlinetranslator.app.ocr.Ctc
import com.offlinetranslator.app.ocr.DbPost
import com.offlinetranslator.app.ocr.Flatten
import com.offlinetranslator.app.ocr.InkFit
import com.offlinetranslator.app.ocr.OcrBlock
import com.offlinetranslator.app.ocr.OcrFix
import com.offlinetranslator.app.ocr.OcrLayout
import com.offlinetranslator.app.ocr.Quad
import com.offlinetranslator.app.ocr.Rtl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 拍照翻译（D-001P）纯计算部分和 Python 对照实现逐项一致（G-mirror）：
 * 期望值 app/src/test/resources/ocr_expected.json 由 tests/ocr/gen_ocr_expected.py 生成。
 */
class OcrCoreMirrorTest {
    private val exp: JSONObject by lazy {
        JSONObject(javaClass.classLoader!!.getResource("ocr_expected.json")!!.readText())
    }

    private fun quad(a: JSONArray) = Quad((0 until 4).map { a.getJSONArray(it).let { p -> p.getDouble(0).toFloat() to p.getDouble(1).toFloat() } })

    @Test
    fun layoutBlocksMatchPython() {
        val cases = exp.getJSONArray("layout")
        assertTrue(cases.length() > 0)
        for (k in 0 until cases.length()) {
            val c = cases.getJSONObject(k)
            val qs = c.getJSONArray("quads").let { a -> (0 until a.length()).map { quad(a.getJSONArray(it)) } }
            val ts = c.getJSONArray("texts").let { a -> (0 until a.length()).map { a.getString(it) } }
            val got = OcrLayout.blocks(qs, ts, c.optBoolean("rtl"))
            val want = c.getJSONArray("blocks")
            assertEquals("${c.getString("name")} 块数", want.length(), got.size)
            for (i in got.indices) {
                val w = want.getJSONObject(i)
                val name = "${c.getString("name")} 块 $i"
                assertEquals(name, w.getString("text"), got[i].text)
                assertEquals(name, w.getBoolean("price"), got[i].price)
                val wl = w.getJSONArray("lines").let { a -> (0 until a.length()).map { a.getInt(it) } }
                assertEquals(name, wl, got[i].lines)
                val lo = if (w.isNull("label_of")) null else w.getInt("label_of")
                assertEquals(name, lo, got[i].labelOf)
            }
            if (c.has("fragments")) {
                val wf = c.getJSONArray("fragments").let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }
                val fr = OcrLayout.fragments(got)
                assertEquals("${c.getString("name")} 碎片", wf, fr)
                val wd = c.getJSONArray("draw_boxes")
                val gd = OcrLayout.drawBoxes(got, fr)
                assertEquals(wd.length(), gd.size)
                for (i in gd.indices) {
                    val name = "${c.getString("name")} 画框 $i"
                    if (wd.isNull(i)) { assertTrue(name, gd[i] == null); continue }
                    val w = wd.getJSONArray(i)
                    val g = gd[i]!!
                    for (j in 0 until 4) assertTrue("$name ${g[j]} vs ${w.getDouble(j)}", abs(g[j] - w.getDouble(j).toFloat()) < 0.5f)
                }
            }
        }
    }

    @Test
    fun rtlOrderMatchesPython() {
        val r = exp.getJSONArray("rtl")
        assertTrue(r.length() > 0)
        for (i in 0 until r.length()) r.getJSONObject(i).let { assertEquals(it.getString("in"), it.getString("out"), Rtl.logical(it.getString("in"))) }
    }

    @Test
    fun cleanAndPriceMatchPython() {
        val cl = exp.getJSONArray("clean")
        for (i in 0 until cl.length()) cl.getJSONObject(i).let { assertEquals(it.getString("out"), OcrLayout.clean(it.getString("in"))) }
        val pr = exp.getJSONArray("price")
        for (i in 0 until pr.length()) pr.getJSONObject(i).let { assertEquals(it.getString("in"), it.getBoolean("out"), OcrLayout.isPrice(it.getString("in"))) }
    }

    @Test
    fun dbPostMatchesPython() {
        val db = exp.getJSONArray("dbpost")
        for (k in 0 until db.length()) {
            val c = db.getJSONObject(k)
            val pa = c.getJSONArray("prob")
            val prob = FloatArray(pa.length()) { pa.getDouble(it).toFloat() }
            val got = DbPost.boxes(prob, c.getInt("w"), c.getInt("h"), c.getDouble("thresh").toFloat(), c.getDouble("box_thresh").toFloat(),
                c.getDouble("unclip").toFloat(), c.getDouble("sx").toFloat(), c.getDouble("sy").toFloat())
            val want = c.getJSONArray("boxes")
            assertEquals("图 $k 框数", want.length(), got.size)
            for (i in got.indices) {
                val w = quad(want.getJSONArray(i))
                for (j in 0 until 4) {
                    assertTrue("图 $k 框 $i 角 $j ${got[i].pts[j]} vs ${w.pts[j]}",
                        abs(got[i].pts[j].first - w.pts[j].first) < 0.6f && abs(got[i].pts[j].second - w.pts[j].second) < 0.6f)
                }
            }
        }
    }

    @Test
    fun ctcMatchesPython() {
        val chars = exp.getJSONArray("ctc_chars").let { a -> (0 until a.length()).map { a.getString(it) } }
        val cs = exp.getJSONArray("ctc")
        for (k in 0 until cs.length()) {
            val c = cs.getJSONObject(k)
            val d = c.getJSONArray("data")
            val data = FloatArray(d.length()) { d.getDouble(it).toFloat() }
            val (t, s) = Ctc.decode(data, 0, c.getInt("t"), c.getInt("c"), chars)
            assertEquals(c.getString("text"), t)
            assertEquals(c.getDouble("score"), s.toDouble(), 1e-3)
        }
    }

    @Test
    fun asterPrepMatchesPython() {
        val inv = exp.getJSONArray("aster_invert")
        for (k in 0 until inv.length()) {
            val c = inv.getJSONObject(k)
            val g = c.getJSONArray("gray")
            val gray = FloatArray(g.length()) { g.getDouble(it).toFloat() }
            assertEquals("反色判断第 $k 组", c.getBoolean("out"), AsterPrep.shouldInvert(gray, c.getInt("w"), c.getInt("h")))
        }
        val cuts = exp.getJSONArray("aster_cuts")
        for (k in 0 until cuts.length()) {
            val c = cuts.getJSONObject(k)
            val a = c.getJSONArray("ink")
            val ink = FloatArray(a.length()) { a.getDouble(it).toFloat() }
            val want = c.getJSONArray("out").let { o -> (0 until o.length()).map { o.getJSONArray(it).let { p -> p.getInt(0) to p.getInt(1) } } }
            assertEquals("切段第 $k 组", want, AsterPrep.cuts(ink))
        }
    }

    @Test
    fun flattenMatchesPython() {
        val fl = exp.getJSONArray("flatten")
        assertTrue(fl.length() > 0)
        for (k in 0 until fl.length()) {
            val c = fl.getJSONObject(k)
            val pa = c.getJSONArray("px")
            val px = IntArray(pa.length()) { pa.getInt(it) }
            val want = c.getJSONArray("out")
            val got = Flatten.apply(Flatten.gray(px), c.getInt("w"), c.getInt("h"))
            var bad = 0
            for (i in got.indices) if (got[i] != want.getInt(i)) bad++
            assertEquals("拉平第 $k 组不同像素数", 0, bad)
        }
    }

    @Test
    fun postFixMatchesPython() {
        val cs = exp.getJSONArray("post_fix")
        for (k in 0 until cs.length()) {
            val c = cs.getJSONObject(k)
            assertEquals("${c.getString("lang")} ${c.getString("in")}", c.getString("out"), OcrFix.apply(c.getString("in"), c.getString("lang")))
        }
    }

    /** 译文底框贴字（D-012P）：行小图找笔画范围、背景色/字色和 Python 一致 */
    @Test
    fun inkFitMatchesPython() {
        val cs = exp.getJSONArray("ink_fit")
        assertTrue(cs.length() > 0)
        for (k in 0 until cs.length()) {
            val c = cs.getJSONObject(k)
            val pa = c.getJSONArray("px")
            val px = IntArray(pa.length()) { (0xFF shl 24) or pa.getInt(it) }
            val got = InkFit.fit(px, c.getInt("w"), c.getInt("h"))
            if (c.isNull("out")) { assertEquals("贴字第 $k 组应找不到笔画", null, got); continue }
            val w = c.getJSONArray("out")
            assertTrue("贴字第 $k 组应找到笔画", got != null)
            val f = got!!
            val fr = listOf(f.top, f.bottom, f.left, f.right)
            for (j in 0 until 4) assertEquals("贴字第 $k 组比例 $j", w.getDouble(j), fr[j].toDouble(), 1e-4)
            fun rgb(a: JSONArray) = (0xFF shl 24) or (a.getInt(0) shl 16) or (a.getInt(1) shl 8) or a.getInt(2)
            assertEquals("贴字第 $k 组背景色", rgb(w.getJSONArray(4)), f.bg)
            assertEquals("贴字第 $k 组字色", rgb(w.getJSONArray(5)), f.fg)
        }
    }

    /** 不翻的块（乱码、本来就是中文）、贴字后的画框和 Python 一致 */
    @Test
    fun skipAndInkBlocksMatchPython() {
        val sk = exp.getJSONObject("skip")
        val c = (0 until exp.getJSONArray("layout").length()).map { exp.getJSONArray("layout").getJSONObject(it) }.first { it.getString("name") == sk.getString("name") }
        val qs = c.getJSONArray("quads").let { a -> (0 until a.length()).map { quad(a.getJSONArray(it)) } }
        val ts = c.getJSONArray("texts").let { a -> (0 until a.length()).map { a.getString(it) } }
        val blocks: List<OcrBlock> = OcrLayout.blocks(qs, ts, false)
        val scores = sk.getJSONArray("scores").let { a -> (0 until a.length()).map { a.getDouble(it).toFloat() } }
        val wantJunk = sk.getJSONArray("junk").let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }
        assertEquals(wantJunk, OcrLayout.junk(blocks, scores))
        val ink = sk.getJSONArray("ink").let { a -> (0 until a.length()).map { if (a.isNull(it)) null else quad(a.getJSONArray(it)) } }
        val got = OcrLayout.inkBlocks(blocks, qs, ink)
        val want = sk.getJSONArray("ink_boxes")
        assertEquals(want.length(), got.size)
        for (i in got.indices) for (j in 0 until 4)
            assertEquals("贴字画框 $i 第 $j 个", want.getJSONArray(i).getDouble(j), got[i].box[j].toDouble(), 0.05)
        val it2 = exp.getJSONArray("in_target")
        for (k in 0 until it2.length()) it2.getJSONObject(k).let {
            assertEquals("${it.getString("text")} ${it.getString("from")}>${it.getString("to")}", it.getBoolean("out"),
                OcrLayout.inTarget(it.getString("text"), it.getString("from"), it.getString("to")))
        }
    }

    /** 译文字色和 Python 一致，并且和底色对比度都不低于 4.5:1（WCAG 正文标准） */
    @Test
    fun inkTextColorMatchesPython() {
        val cs = exp.getJSONArray("ink_color")
        fun rgb(a: JSONArray) = (0xFF shl 24) or (a.getInt(0) shl 16) or (a.getInt(1) shl 8) or a.getInt(2)
        for (k in 0 until cs.length()) {
            val c = cs.getJSONObject(k)
            val got = InkFit.textColor(rgb(c.getJSONArray("bg")), rgb(c.getJSONArray("fg")))
            assertEquals("字色第 $k 组", rgb(c.getJSONArray("out")), got)
            assertTrue("字色第 $k 组对比度 ${InkFit.ratio(got, rgb(c.getJSONArray("bg")))}", InkFit.ratio(got, rgb(c.getJSONArray("bg"))) >= InkFit.MIN_RATIO)
        }
    }

    @Test
    fun inkBoldColorsMatchPython() {
        val cs = exp.getJSONArray("ink_bold")
        fun rgb(a: JSONArray) = ((if (a.length() > 3) a.getInt(3) else 0xFF) shl 24) or (a.getInt(0) shl 16) or (a.getInt(1) shl 8) or a.getInt(2)
        for (k in 0 until cs.length()) {
            val c = cs.getJSONObject(k)
            val got = InkFit.boldColors(rgb(c.getJSONArray("bg")), rgb(c.getJSONArray("fg")))
            val o = c.getJSONArray("out")
            for (j in 0 until 3) assertEquals("醒目第 $k 组第 $j 色", rgb(o.getJSONArray(j)), got[j])
            assertTrue("醒目第 $k 组对比度 ${InkFit.ratio(got[1], got[0])}", InkFit.ratio(got[1], got[0]) >= InkFit.BOLD_RATIO)
        }
    }
}
