package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.OnlineTranslator
import com.offlinetranslator.app.mt.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptTest {
    // 与 tests/host/mt_test.py 的 build_prompt 完全一致，保证电脑上测出的翻译效果就是 App 的效果
    @Test
    fun chinesePromptWhenChineseInvolved() {
        assertEquals(
            "将以下文本翻译为英语，注意只需要输出翻译后的结果，不要额外解释：\n\n你好",
            OfflineTranslator.buildPrompt("你好", Lang.ZH, Lang.EN),
        )
        assertEquals(
            // 外语→中文的普通句子带日常口语引导（D-006L，与 tests/host/mt_test.py TALK_ZH 一致）
            "这是两个人面对面的日常口语对话。请像中文母语者平时说话那样翻译：自然、口语化、简短，该省略的省略，语气词和称呼按目标语言的习惯说法，不要书面腔，不要逐字直译。\n将以下文本翻译为中文，注意只需要输出翻译后的结果，不要额外解释：\n\nสวัสดี",
            OfflineTranslator.buildPrompt("สวัสดี", Lang.TH, Lang.ZH),
        )
    }

    @Test
    fun englishPromptOtherwise() {
        assertEquals(
            "Translate the following segment into Vietnamese, without additional explanation.\n\nHello",
            OfflineTranslator.buildPrompt("Hello", Lang.EN, Lang.VI),
        )
    }

    @Test
    fun allTwentyDirectionsProducePrompt() {
        for (a in Lang.entries) for (b in Lang.entries) if (a != b) {
            val p = OfflineTranslator.buildPrompt("x", a, b)
            assertTrue(p.endsWith("\n\nx"))
            assertTrue(p.contains(b.chineseName) || p.contains(b.englishName))
        }
    }

    @Test
    fun onlineSystemPromptHasLanguagesAndContext() {
        val p = OnlineTranslator.buildSystemPrompt(Lang.JA, Lang.ZH, listOf(Turn(Lang.ZH, "你好", "こんにちは")))
        assertTrue(p.contains("from Japanese into Chinese"))
        assertTrue(p.contains("你好 => こんにちは"))
        assertFalse(OnlineTranslator.buildSystemPrompt(Lang.EN, Lang.ZH, emptyList()).contains("Recent conversation"))
    }

    @Test
    fun parseOpenAiCompatibleResponse() {
        val raw = """{"id":"x","choices":[{"index":0,"message":{"role":"assistant","content":"  “你好，很高兴见到你。” "}}]}"""
        assertEquals("你好，很高兴见到你。", OnlineTranslator.parseContent(raw))
    }
}
