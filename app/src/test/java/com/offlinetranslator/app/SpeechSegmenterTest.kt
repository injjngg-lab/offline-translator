package com.offlinetranslator.app

import com.offlinetranslator.app.mt.SpeechSegmenter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分句翻译的整理/拆分/收尾规则必须与评测脚本 tests/adult_dialogue/segment.py 逐条一致
 * （segment_expected.json 由 gen_segment_expected.py 生成：全部测试集原文 + 真机截图长句 + 边界情况）。
 */
class SpeechSegmenterTest {
    private val root by lazy { JSONObject(javaClass.classLoader!!.getResource("segment_expected.json")!!.readText()) }
    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    @Test
    fun tidyAndSegmentsMatchReference() {
        val arr = root.getJSONArray("segments")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val lang = c.getString("lang")
            val text = c.getString("text")
            val tidy = SpeechSegmenter.tidy(text, lang)
            if (tidy != c.getString("tidy")) bad += "整理 [$lang] $text\n  期望 ${c.getString("tidy")}\n  实际 $tidy"
            val segs = SpeechSegmenter.segments(text, lang)
            val exp = c.getJSONArray("segments").strings()
            if (segs != exp) bad += "分句 [$lang] $text\n  期望 $exp\n  实际 $segs"
            if (SpeechSegmenter.isQuestion(text, lang) != c.getBoolean("question")) bad += "问句判断 [$lang] $text 期望 ${c.getBoolean("question")}"
        }
        assertTrue("与 segment.py 不一致（${bad.size} 处）：\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
        assertTrue(arr.length() > 500)
    }

    @Test
    fun polishAndJoinMatchReference() {
        val arr = root.getJSONArray("polish")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val got = SpeechSegmenter.polish(c.getString("out"), c.getString("piece"), c.getString("src"), c.getString("tgt"))
            if (got != c.getString("polished")) bad += "收尾 ${c.getString("out")}（原文 ${c.getString("piece")}）期望 ${c.getString("polished")} 实际 $got"
            val sole = SpeechSegmenter.polish(c.getString("out"), c.getString("piece"), c.getString("src"), c.getString("tgt"), sole = true)
            if (sole != c.getString("sole")) bad += "单段收尾 ${c.getString("out")}（原文 ${c.getString("piece")}）期望 ${c.getString("sole")} 实际 $sole"
            if (c.has("more")) {
                val more = SpeechSegmenter.polish(c.getString("out"), c.getString("piece"), c.getString("src"), c.getString("tgt"), more = true)
                if (more != c.getString("more")) bad += "后面还有块的收尾 ${c.getString("out")}（原文 ${c.getString("piece")}）期望 ${c.getString("more")} 实际 $more"
            }
        }
        val joins = root.getJSONArray("join")
        for (i in 0 until joins.length()) {
            val c = joins.getJSONObject(i)
            val got = SpeechSegmenter.join(c.getJSONArray("pieces").strings(), c.getString("tgt"))
            if (got != c.getString("joined")) bad += "拼接 ${c.getString("tgt")} 期望 ${c.getString("joined")} 实际 $got"
        }
        assertTrue("与 segment.py 不一致（${bad.size} 处）：\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
    }

    /** 真机截图里的长句：重复并掉、漏掉的断句补上、每段单独翻译 */
    @Test
    fun screenshotSentenceIsSplitIntoShortPieces() {
        val segs = SpeechSegmenter.segments("屁股抬起来啊，自己动自己动用劲嗯压下去爽不爽，爸爸操的你爽不爽啊，告诉爸爸爸爸在干嘛。", "zh")
        assertEquals(listOf("屁股抬起来", "自己动用劲", "压下去爽不爽", "爸爸操的你爽不爽", "告诉爸爸爸爸在干嘛。"), segs)
        assertEquals("Does it feel good?", SpeechSegmenter.polish("does it feel good", "爽不爽", "zh", "en"))
        assertEquals("Ass up.", SpeechSegmenter.polish("ass up", "屁股抬起来", "zh", "en"))
        assertEquals("Ass up", SpeechSegmenter.polish("ass up", "屁股抬起来", "zh", "en", sole = true))
        assertEquals("Ass up. Ride it.", SpeechSegmenter.join(listOf("Ass up.", "", "Ride it."), "en"))
    }

    /** 普通短句不动 */
    @Test
    fun shortSentencesAreLeftAlone() {
        for (t in listOf("嘴张开，用手把逼扒开。", "爸爸爸爸在干嘛", "13813813800打这个电话", "你吃吗啡吗", "慢一点……对，就这样，别停。")) {
            assertEquals(listOf(t), SpeechSegmenter.segments(t, "zh"))
        }
    }

    /** 特别长的话切成模型装得下的几块：不丢字、每块不超长、尽量在句末断；不长的原样返回 */
    @Test
    fun longSpeechIsChunked() {
        val short = "今天天气不错，我们去公园走走吧。"
        assertEquals(listOf(short), SpeechSegmenter.chunks(short, "zh"))
        val zh = (1..12).joinToString("") { "这是第${it}句话，说的是今天发生的事情，内容比较长一点。" }
        val zc = SpeechSegmenter.chunks(zh, "zh")
        assertTrue(zc.size >= 3)
        assertEquals(zh, zc.joinToString(""))
        assertTrue(zc.all { it.length <= SpeechSegmenter.CHUNK_MAX && it.endsWith("。") })
        // 没有任何标点的长串也能切开，不丢字
        val raw = "啊".repeat(250)
        val rc = SpeechSegmenter.chunks(raw, "zh")
        assertEquals(raw, rc.joinToString(""))
        assertTrue(rc.all { it.length <= SpeechSegmenter.CHUNK_MAX })
        val en = (1..10).joinToString(" ") { "This is sentence number $it, and it talks about what happened today in some detail." }
        val ec = SpeechSegmenter.chunks(en, "en")
        assertTrue(ec.size >= 3)
        assertEquals(en, ec.joinToString(" "))
        assertTrue(ec.all { it.length <= SpeechSegmenter.CHUNK_MAX * 3 })
        // 越南语识别结果没有标点：按词切，不把词切断
        val vi = (1..80).joinToString(" ") { "xin chào" }
        val vc = SpeechSegmenter.chunks(vi, "vi")
        assertEquals(vi, vc.joinToString(" "))
        assertTrue(vc.size >= 3 && vc.all { it.length <= SpeechSegmenter.CHUNK_MAX * 3 && !it.startsWith(" ") && !it.endsWith(" ") })
    }
}
