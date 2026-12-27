package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Para
import com.offlinetranslator.app.core.Paragraphs
import com.offlinetranslator.app.core.TurnWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** R69 长段分小段、原文译文一一对应（用户 12-22 真机：“长段显示怎么一直是一个段，这样长了翻译和原文不好对应”） */
class ParagraphsTest {
    private fun g(vararg p: Para) = Paragraphs.group(p.toList(), Lang.JA, Lang.ZH)

    @Test
    fun shortPiecesJoinAndLongOnesSplit() {
        val a = Para("この調子だと世界記録更新だ。", "照这样下去，就能刷新世界纪录了。")
        val b = Para("給水したら一気にスパートだ!さあ、スペシャルドリンクですよ。", "喝完水就全力冲刺！来，特制饮料。")
        val c = Para("ありがとうございます。", "谢谢。")
        val r = g(a, b, c)
        assertEquals(2, r.size)
        assertEquals(a.translation + b.translation, r[0].translation)
        assertEquals(c, r[1])
        // 后面再来话，已经显示的段不重排
        assertEquals(r[0], g(a, b, c, Para("後ろから次のランナーが見えてきましたよ!", "后面的选手来了！"))[0])
    }

    @Test
    fun oneLongPieceSplitsOnlyWhenSentencesLineUp() {
        val src = "この調子だと世界記録更新だ。給水したら一気にスパートだ!さあ、スペシャルドリンクですよ。大丈夫、私の力を信じてくれれば元気百倍になります!"
        val good = "照这样能刷新世界纪录。喝完水就一口气冲刺！来，这是特制饮料哦。没关系，相信我的力量就能精神百倍！"
        val r = g(Para(src, good))
        assertTrue(r.size >= 2)
        assertEquals(src, r.joinToString("") { it.source })
        assertEquals(good, r.joinToString("") { it.translation })
        // 句子数对不上（D-028L，真机 25 秒长段 9 句对 7 句，整段不拆就成了十几行原文加十行译文）：
        // 两边刚好在差不多的进度都说完一句的地方才断开，内容一个字不少
        val loose = g(Para(src, "照这样能刷新世界纪录，喝完水就冲刺。相信我就能精神百倍！"))
        assertEquals(2, loose.size)
        assertEquals("大丈夫、私の力を信じてくれれば元気百倍になります!", loose[1].source)
        assertEquals("相信我就能精神百倍！", loose[1].translation)
        assertEquals(src, loose.joinToString("") { it.source })
        // 进度对不上（译文只有一句）：不拆，不配错
        assertEquals(1, g(Para(src, "照这样能刷新世界纪录喝完水就冲刺相信我就能精神百倍！")).size)
        assertEquals(1, g(Para(src, "好。照这样能刷新世界纪录喝完水就冲刺相信我就能精神百倍！")).size)
    }

    @Test
    fun historyLinesRoundTrip() {
        val p = listOf(Para("a", "甲"), Para("b", "乙"))
        val (s, t) = Paragraphs.lines(p)!!
        assertEquals(p, Paragraphs.fromLines(s, t))
        assertNull(Paragraphs.lines(p.take(1)))
        // 旧记录、行数对不上：整句算一段
        assertEquals(1, Paragraphs.fromLines("a\nb", "甲").size)
    }

    @Test
    fun turnKeepsPiecesPaired() {
        val t = TurnWindow(Lang.JA, Lang.ZH, maxOpenSamples = 1000)
        t.admit(FloatArray(600))
        t.openSource = "一"; t.openTranslation = "1"; t.openPieces = listOf("一"); t.openOuts = listOf("1")
        assertTrue(t.admit(FloatArray(600)))   // 定稿
        t.openSource = "二三"; t.openTranslation = "23"
        assertEquals(listOf(Para("一", "1"), Para("二", "2"), Para("三", "")), t.paras(listOf("二", "三"), listOf("2", "")))
        // 联网整段翻、没有分段译文：未定稿部分算一段
        assertEquals(listOf(Para("一", "1"), Para("二三", "23")), t.paras(listOf("二", "三"), emptyList()))
    }
}
