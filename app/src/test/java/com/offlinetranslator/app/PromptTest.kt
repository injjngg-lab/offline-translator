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
            "将以下文本翻译为中文，注意只需要输出翻译后的结果，不要额外解释：\n\nสวัสดี",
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

    @Test
    fun unusableCatchesTemplateShells() {
        // D-010L：MiLMMT-4B 中→老挝偶尔只吐模板记号/零宽字符，要当成不能用、换混元重翻
        assertTrue(OfflineTranslator.unusable("<｜hy_User｜>", "就喜欢被狠狠操是吧"))
        assertTrue(OfflineTranslator.unusable("<\u200b>\n\n<\u200b>\n\n<\u200b>", "叫大声点"))
        assertTrue(OfflineTranslator.unusable("  ", "你好"))
        assertTrue(OfflineTranslator.unusable("hi", "hi"))
        assertFalse(OfflineTranslator.unusable("ສະບາຍດີ", "你好"))
        assertFalse(OfflineTranslator.unusable("I ❤️ you", "我爱你"))
        assertFalse(OfflineTranslator.unusable("你好 <b>", "hi"))
        // R60：VoxNexus 成人微调版把“爱爱明明明明明天…”翻成 Aifififi…（卡带）
        assertTrue(OfflineTranslator.unusable("Ai" + "fi".repeat(40), "爱爱明明明明明天下你到了3点钟左右跟我打的电话"))
        assertFalse(OfflineTranslator.unusable("ha".repeat(14) + ", so funny", "哈".repeat(14) + "，太好笑了"))
        assertFalse(OfflineTranslator.unusable("Haha, no no no no.", "哈哈，不不不不"))
    }

    // E7：说话口气只在普通对话加；亲密语境（adult）不加敬语/平语要求（e7-formality 大规模评测）
    @Test
    fun formalityOnlyOutsideIntimate() {
        assertEquals(
            "将以下文本翻译为韩语，使用敬语（-요/-습니다 结尾），注意只需要输出翻译后的结果，不要额外解释：\n\n你吃饭了吗",
            OfflineTranslator.buildPrompt("你吃饭了吗", Lang.ZH, Lang.KO, adult = false, terms = emptyList(), formality = "polite"),
        )
        assertFalse(OfflineTranslator.buildPrompt("你吃饭了吗", Lang.ZH, Lang.KO, adult = true, terms = emptyList(), formality = "polite").contains("敬语"))
        assertFalse(OfflineTranslator.buildPrompt("你吃饭了吗", Lang.ZH, Lang.JA, adult = true, terms = emptyList(), formality = "casual").contains("简体"))
    }
}
