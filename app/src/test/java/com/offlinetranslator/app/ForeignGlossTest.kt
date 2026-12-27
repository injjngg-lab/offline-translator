package com.offlinetranslator.app

import com.offlinetranslator.app.core.ForeignGloss
import com.offlinetranslator.app.core.Lang
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** D-006H：译文里没翻的外语词后面加（词义），用户 12-22 真机截图日→中“すみません”“すみませんが” */
class ForeignGlossTest {
    @Before fun reset() = ForeignGloss.clear()

    private val shot = "为什么日本人会这么常说“すみません”。那么，首先让我们从“すみませんが”所拥有的各种含义出发来进行梳理吧。"

    @Test
    fun findsKanaLeftInChineseTranslation() {
        assertEquals(listOf("すみません", "すみませんが"), ForeignGloss.spans(shot, Lang.JA, Lang.ZH))
        assertEquals(emptyList<String>(), ForeignGloss.spans("我想去故宫。", Lang.JA, Lang.ZH))   // 汉字不算
    }

    @Test
    fun addsGlossAfterQuoteOnceKnown() {
        assertEquals(shot, ForeignGloss.apply(shot, Lang.JA, Lang.ZH))   // 没查到前原样
        ForeignGloss.remember("すみません", Lang.JA, Lang.ZH, "对不起。")
        ForeignGloss.remember("すみませんが", Lang.JA, Lang.ZH, "不好意思，")
        assertEquals(
            "为什么日本人会这么常说“すみません”（对不起）。那么，首先让我们从“すみませんが”（不好意思）所拥有的各种含义出发来进行梳理吧。",
            ForeignGloss.apply(shot, Lang.JA, Lang.ZH),
        )
        assertEquals(emptyList<String>(), ForeignGloss.missing(shot, Lang.JA, Lang.ZH))
    }

    @Test
    fun skipsUselessGlosses() {
        ForeignGloss.remember("レストラン", Lang.JA, Lang.ZH, "レストラン")   // 没翻出来
        ForeignGloss.remember("iPhone", Lang.EN, Lang.ZH, "iPhone")          // 品牌名原样
        assertEquals("有レストラン。", ForeignGloss.apply("有レストラン。", Lang.JA, Lang.ZH))
        assertEquals("我买了iPhone。", ForeignGloss.apply("我买了iPhone。", Lang.EN, Lang.ZH))
        assertEquals(emptyList<String>(), ForeignGloss.missing("有レストラン。", Lang.JA, Lang.ZH))   // 记过，不再查
    }

    @Test
    fun keepsExistingParenthesesAndSameScriptPairs() {
        ForeignGloss.remember("すみません", Lang.JA, Lang.ZH, "对不起")
        assertEquals("说すみません（对不起）吧", ForeignGloss.apply("说すみません（对不起）吧", Lang.JA, Lang.ZH))
        assertEquals(emptyList<String>(), ForeignGloss.spans("Xin chào bạn", Lang.EN, Lang.VI))   // 英越同是拉丁字母，看不出来
        assertEquals(emptyList<String>(), ForeignGloss.spans("東京に行きます", Lang.ZH, Lang.JA))  // 日文本来写汉字
    }

    @Test
    fun englishTargetUsesHalfWidthParens() {
        ForeignGloss.remember("撒娇", Lang.ZH, Lang.EN, "act cute")
        assertEquals("She likes to 撒娇 (act cute).", ForeignGloss.apply("She likes to 撒娇.", Lang.ZH, Lang.EN))
    }
}
