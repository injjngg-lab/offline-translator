package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.Turn
import org.junit.Assert.assertEquals
import org.junit.Test

/** 离线翻译带上文（日韩泰越专项）：提示词须与 tests/asian4/mt_eval.py 的 ctx_prompt 逐字一致 */
class TranslateContextTest {
    @Test
    fun noContextIsUnchanged() {
        assertEquals(
            "这是两个人面对面的日常口语对话。请像中文母语者平时说话那样翻译：自然、口语化、简短，该省略的省略，语气词和称呼按目标语言的习惯说法，不要书面腔，不要逐字直译。\n将以下文本翻译为中文，注意只需要输出翻译后的结果，不要额外解释：\n\nほな、聞き直してええ？",
            OfflineTranslator.buildPrompt("ほな、聞き直してええ？", Lang.JA, Lang.ZH, adult = false, terms = emptyList()),
        )
    }

    @Test
    fun contextTemplate() {
        assertEquals(
            "这是两个人面对面的日常口语对话。请像中文母语者平时说话那样翻译：自然、口语化、简短，该省略的省略，语气词和称呼按目标语言的习惯说法，不要书面腔，不要逐字直译。\n早かった。\n見てたんかい。\n参考上面的信息，把下面的文本翻译成中文，注意不需要翻译上文，也不要额外解释：\nほな、聞き直してええ？",
            OfflineTranslator.buildPrompt(
                "ほな、聞き直してええ？", Lang.JA, Lang.ZH, adult = false, terms = emptyList(),
                context = listOf("早かった。", "見てたんかい。"),
            ),
        )
    }

    @Test
    fun talkPrefixOnlyForeignToChineseAndNotAdult() {
        val zh2ja = OfflineTranslator.buildPrompt("你好", Lang.ZH, Lang.JA, adult = false, terms = emptyList())
        assertEquals("将以下文本翻译为日语，注意只需要输出翻译后的结果，不要额外解释：\n\n你好", zh2ja)
        val adult = OfflineTranslator.buildPrompt("Hello", Lang.EN, Lang.ZH, adult = true, terms = emptyList())
        assertEquals(false, adult.contains("日常口语对话"))
        assertEquals("", OfflineTranslator.talkPrefix(Lang.EN, Lang.JA))
    }

    @Test
    fun contextOnlyWhenChineseInvolved() {
        val p = OfflineTranslator.buildPrompt("Hello", Lang.EN, Lang.JA, adult = false, terms = emptyList(), context = listOf("Hi"))
        assertEquals("Translate the following segment into Japanese, without additional explanation.\n\nHello", p)
    }

    @Test
    fun contextLinesUseSourceLanguage() {
        val h = listOf(
            Turn(Lang.ZH, "你好", "こんにちは"),
            Turn(Lang.JA, "傘、開いて。", "把伞打开。"),
            Turn(Lang.ZH, "好的", "はい"),
        )
        // 日语这句的上文：对方说的中文取日语译文，自己说的取原文；只要最近 2 句
        assertEquals(listOf("傘、開いて。", "はい"), OfflineTranslator.contextLines(h, Lang.JA, adult = false))
        assertEquals(listOf("把伞打开。", "好的"), OfflineTranslator.contextLines(h, Lang.ZH, adult = false))
    }

    @Test
    fun longContextKeepsTail() {
        val long = "あ".repeat(30) + "い".repeat(30)
        val out = OfflineTranslator.contextLines(listOf(Turn(Lang.JA, long, "")), Lang.JA, adult = false)
        assertEquals(OfflineTranslator.CONTEXT_MAX_UNITS, out.single().length)
        assertEquals('い', out.single().last())
    }
}

class JapaneseCleanupTest {
    @Test
    fun removesSpacesBetweenJapaneseWords() {
        val f = { s: String -> com.offlinetranslator.app.asr.SpeechRecognizer.cleanup(s, Lang.JA) }
        assertEquals("嘘、そんなしたよ、今ペイペイで送るわ。", f("嘘、そんな した よ、今ペイペイ で 送る わ。"))
        assertEquals("30分も待てないんだけど。", f("30 分 も 待て な いん だ けど。"))
        // 英文单词之间的空格保留
        assertEquals("Wi-Fi の password", f("Wi-Fi の password").let { it })
        assertEquals("good night", f("good night"))
    }
}
