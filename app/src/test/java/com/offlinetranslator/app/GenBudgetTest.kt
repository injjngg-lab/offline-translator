package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.GenBudget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 每段译文的生成上限：中/日/韩 → 老挝/印地要给够（全面审查 12-24：以前按字数 × 3，长句译文被截断） */
class GenBudgetTest {
    private val zh30 = "我们明天早上八点在酒店大堂集合然后一起坐车去机场可以吗"   // 约 30 个字

    @Test
    fun zhToLaoGetsEnoughRoom() {
        // 同样意思的老挝译文约是中文字数的 5–7 倍词元
        assertTrue(GenBudget.maxTokens(zh30, Lang.ZH, Lang.LO) >= zh30.length * 7)
        assertTrue(GenBudget.maxTokens(zh30, Lang.ZH, Lang.HI) >= zh30.length * 7)
        assertTrue(GenBudget.maxTokens(zh30, Lang.JA, Lang.LO) >= zh30.length * 7)
        assertEquals(96, GenBudget.maxTokens("好", Lang.ZH, Lang.LO))
        assertEquals(400, GenBudget.maxTokens(zh30.repeat(3), Lang.ZH, Lang.LO))   // 上限不变（上下文 1024）
    }

    @Test
    fun longChineseToLaoIsCutSoNothingIsTruncated() {
        val long = "我们明天早上八点在酒店大堂集合，然后一起坐车去机场，路上大概要一个小时，到了以后先去柜台办手续，你把护照准备好，行李不要超过二十公斤。"
        assertTrue(long.length in 51..100)
        // 混元翻老挝文（高质量档，或老挝语模型没下载）：每块都不会顶到 400 的上限，字一个不少
        val cut = GenBudget.pieces(long, Lang.ZH, Lang.LO, viaMilmmt = false)
        assertTrue(cut.size > 1 && cut.all { it.length * 8 <= 400 })
        assertEquals(long, cut.joinToString(""))
        // 老挝语专用模型、其他目标语言照旧整段翻
        assertEquals(listOf(long), GenBudget.pieces(long, Lang.ZH, Lang.LO, viaMilmmt = true))
        for (to in listOf(Lang.EN, Lang.VI, Lang.TH, Lang.JA, Lang.KO)) assertEquals(listOf(long), GenBudget.pieces(long, Lang.ZH, to, false))
    }

    /** 12-25 复查：韩语按 3 个字母算 1，以前切到“50”实际是 150 个字母，照样顶到上限、后半句丢掉 */
    @Test
    fun longKoreanAndJapaneseToLaoAreCutToo() {
        val ko = "내일 아침 여덟 시에 호텔 로비에서 만나서 같이 버스를 타고 공항으로 가요. 한 시간쯤 걸리니까 여권을 미리 준비해 주시고 짐은 이십 킬로를 넘으면 안 돼요, 도착하면 먼저 카운터에서 수속을 하고 그다음에 커피를 마시러 갑시다."
        val ja = "明日の朝八時にホテルのロビーで集合して、それから一緒にバスで空港へ行きます。一時間ぐらいかかるので、パスポートを準備しておいてください。荷物は二十キロを超えないようにお願いします。"
        for ((text, from) in listOf(ko to Lang.KO, ja to Lang.JA)) for (to in listOf(Lang.LO, Lang.HI)) {
            val cut = GenBudget.pieces(text, from, to, viaMilmmt = false)
            assertTrue("$from→$to ${cut.map { it.length }}", cut.size > 1 && cut.all { it.length * 8 <= 400 })
            assertEquals(text.filterNot { it == ' ' }, cut.joinToString("").filterNot { it == ' ' })
        }
        assertEquals(listOf("내일 아침 여덟 시에 만나요."), GenBudget.pieces("내일 아침 여덟 시에 만나요.", Lang.KO, Lang.LO, false))
    }

    @Test
    fun otherDirectionsUnchanged() {
        assertEquals((zh30.length * 3).coerceIn(64, 400), GenBudget.maxTokens(zh30, Lang.ZH, Lang.EN))
        assertEquals((zh30.length * 3).coerceIn(64, 400), GenBudget.maxTokens(zh30, Lang.ZH, Lang.TH))
        assertEquals(64, GenBudget.maxTokens("好", Lang.ZH, Lang.EN))
        val en = "Shall we meet in the hotel lobby at eight tomorrow morning and take the bus together?"
        assertEquals((en.length * 3).coerceIn(64, 400), GenBudget.maxTokens(en, Lang.EN, Lang.LO))
        assertEquals(400, GenBudget.maxTokens(en.repeat(3), Lang.LO, Lang.ZH))
    }

    /** 12-30 全面核对：孟加拉、乌尔都在混元里每个中文字约 2.9/2.5 个词元，按 × 3 给长句会丢结尾；波斯 1.8 个，照旧 */
    @Test
    fun bengaliAndUrduGetRoomAndLongSentencesAreCut() {
        val long = "我们明天早上八点在酒店大堂集合，然后一起坐车去机场，路上大概要一个小时，到了以后先去柜台办手续，你把护照准备好，行李不要超过二十公斤。"
        for (to in listOf(Lang.BN, Lang.UR)) {
            assertTrue(GenBudget.maxTokens(zh30, Lang.ZH, to) >= zh30.length * 7)
            val cut = GenBudget.pieces(long, Lang.ZH, to, viaMilmmt = false)
            assertTrue("$to ${cut.map { it.length }}", cut.size > 1 && cut.all { it.length * 8 <= 400 })
            assertEquals(long, cut.joinToString(""))
        }
        assertEquals((zh30.length * 3).coerceIn(64, 400), GenBudget.maxTokens(zh30, Lang.ZH, Lang.FA))
        assertEquals(listOf(long), GenBudget.pieces(long, Lang.ZH, Lang.FA, false))
        assertEquals((zh30.length * 3).coerceIn(64, 400), GenBudget.maxTokens(zh30, Lang.ZH, Lang.TR))
    }
}
