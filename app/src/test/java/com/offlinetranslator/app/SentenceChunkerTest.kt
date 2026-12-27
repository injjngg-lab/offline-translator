package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.tts.SentenceChunker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceChunkerTest {
    /** 模拟流式译文：每次多一个字符地喂入，收集全部分句 */
    private fun stream(c: SentenceChunker, text: String, step: Int = 1): List<String> {
        val out = ArrayList<String>()
        var n = 0
        while (n < text.length) {
            n = minOf(text.length, n + step)
            out += c.push(text.substring(0, n))
        }
        out += c.flush(text)
        return out
    }

    /** 分句拼起来（去掉空白）必须与原文一致：不丢字、不重复 */
    private fun assertLossless(text: String, chunks: List<String>) {
        assertEquals(text.filterNot { it.isWhitespace() }, chunks.joinToString("").filterNot { it.isWhitespace() })
    }

    @Test
    fun chineseSplitsAtSentenceEndImmediately() {
        val c = SentenceChunker(Lang.ZH)
        assertEquals(emptyList<String>(), c.push("直走，在第二个路口"))
        // 全角句号一出现就切，不用等下一个字
        assertEquals(listOf("直走，在第二个路口左转。"), c.push("直走，在第二个路口左转。"))
        assertEquals(listOf("步行大约五分钟。"), c.flush("直走，在第二个路口左转。步行大约五分钟。"))
    }

    @Test
    fun shortClausesAreMerged() {
        // “好的，”太短，不单独念，与后文合并
        val text = "好的，没问题，我马上帮您安排一辆出租车，大概十分钟到。"
        val chunks = stream(SentenceChunker(Lang.ZH, minChars = 5), text)
        assertEquals(listOf("好的，没问题，", "我马上帮您安排一辆出租车，", "大概十分钟到。"), chunks)
        assertLossless(text, chunks)
    }

    @Test
    fun minCharsIsConfigurable() {
        val text = "好的，没问题，我马上安排。"
        assertEquals(listOf("好的，", "没问题，", "我马上安排。"), stream(SentenceChunker(Lang.ZH, minChars = 1), text))
        assertEquals(listOf("好的，没问题，我马上安排。"), stream(SentenceChunker(Lang.ZH, minChars = 100), text))
    }

    @Test
    fun japanesePunctuation() {
        val text = "すみません、一番近い駅はどこですか？少し遠いです。"
        val chunks = stream(SentenceChunker(Lang.JA), text)
        assertEquals(listOf("すみません、一番近い駅はどこですか？", "少し遠いです。"), chunks)
    }

    @Test
    fun englishWaitsForSpaceAfterPeriod() {
        val c = SentenceChunker(Lang.EN)
        // 句号在末尾时还不能确定（可能是 3.5），先等
        assertEquals(emptyList<String>(), c.push("It costs 3."))
        assertEquals(emptyList<String>(), c.push("It costs 3.5 dollars"))
        assertEquals(listOf("It costs 3.5 dollars."), c.push("It costs 3.5 dollars. Th"))
        assertEquals(listOf("Thank you!"), c.flush("It costs 3.5 dollars. Thank you!"))
    }

    @Test
    fun englishAbbreviationsAndNumbersDoNotSplit() {
        val text = "Mr. Smith lives in the U.S. and earns 1,000 dollars a week. He is happy."
        val chunks = stream(SentenceChunker(Lang.EN), text)
        assertEquals(listOf("Mr. Smith lives in the U.S. and earns 1,000 dollars a week.", "He is happy."), chunks)
    }

    @Test
    fun englishCommaClauseNeedsMinLength() {
        val text = "Excuse me, could you tell me where the station is, please?"
        val chunks = stream(SentenceChunker(Lang.EN), text)
        assertEquals(listOf("Excuse me, could you tell me where the station is,", "please?"), chunks)
        assertLossless(text, chunks)
    }

    @Test
    fun closingQuoteStaysWithSentence() {
        val chunks = stream(SentenceChunker(Lang.EN), "He said \"Go left.\" Then stop.")
        assertEquals(listOf("He said \"Go left.\"", "Then stop."), chunks)
        val zh = stream(SentenceChunker(Lang.ZH), "他说：“往左走。”然后停下。")
        assertEquals("他说：“往左走。”然后停下。", zh.joinToString(""))
        assertTrue(zh.none { it.isEmpty() })
    }

    @Test
    fun vietnamese() {
        val text = "Xin lỗi, ga tàu điện ngầm gần nhất ở đâu? Cảm ơn bạn rất nhiều."
        val chunks = stream(SentenceChunker(Lang.VI), text)
        assertEquals(listOf("Xin lỗi, ga tàu điện ngầm gần nhất ở đâu?", "Cảm ơn bạn rất nhiều."), chunks)
    }

    @Test
    fun thaiSplitsAtSpaces() {
        val text = "สวัสดีครับ ยินดีต้อนรับสู่ร้านของเรา วันนี้อยากทานอะไรครับ"
        val chunks = stream(SentenceChunker(Lang.TH), text)
        assertEquals(listOf("สวัสดีครับ ยินดีต้อนรับสู่ร้านของเรา", "วันนี้อยากทานอะไรครับ"), chunks)
        assertLossless(text, chunks)
    }

    @Test
    fun thaiShortPiecesMergeAndShortThresholdSplitsEach() {
        val text = "ครับ ได้ครับ ขอบคุณมาก"
        assertEquals(listOf("ครับ", "ได้ครับ", "ขอบคุณมาก"), stream(SentenceChunker(Lang.TH, minChars = 1), text))
    }

    @Test
    fun newlineIsSentenceEnd() {
        assertEquals(listOf("第一行", "第二行"), stream(SentenceChunker(Lang.ZH), "第一行\n第二行"))
    }

    @Test
    fun feedingInBigStepsGivesSameResult() {
        val text = "Excuse me, could you tell me where the station is, please? It is about five minutes on foot. Thanks!"
        val oneByOne = stream(SentenceChunker(Lang.EN), text, 1)
        for (step in listOf(2, 3, 7, 1000)) assertEquals(oneByOne, stream(SentenceChunker(Lang.EN), text, step))
    }

    @Test
    fun punctuationOnlyTailIsDropped() {
        val c = SentenceChunker(Lang.ZH)
        assertEquals(listOf("你好。"), c.push("你好。"))
        assertEquals(emptyList<String>(), c.flush("你好。」"))
    }

    @Test
    fun flushWithoutPunctuationReturnsRest() {
        assertEquals(listOf("谢谢"), SentenceChunker(Lang.ZH).flush("谢谢"))
        assertEquals(emptyList<String>(), SentenceChunker(Lang.ZH).flush(""))
    }

    @Test
    fun resetStartsOver() {
        val c = SentenceChunker(Lang.ZH)
        c.push("第一句话说完了。第二")
        c.reset()
        assertEquals(listOf("全新的一句。"), c.push("全新的一句。"))
    }
}
