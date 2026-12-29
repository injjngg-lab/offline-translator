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
            "将以下文本翻译为中文，注意只需要输出翻译后的结果，不要额外解释：\n\nほな、聞き直してええ？",
            OfflineTranslator.buildPrompt("ほな、聞き直してええ？", Lang.JA, Lang.ZH, adult = false, terms = emptyList()),
        )
    }

    @Test
    fun contextTemplate() {
        assertEquals(
            "早かった。\n見てたんかい。\n参考上面的信息，把下面的文本翻译成中文，注意不需要翻译上文，也不要额外解释：\nほな、聞き直してええ？",
            OfflineTranslator.buildPrompt(
                "ほな、聞き直してええ？", Lang.JA, Lang.ZH, adult = false, terms = emptyList(),
                context = listOf("早かった。", "見てたんかい。"),
            ),
        )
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

    @Test
    fun contextTurnsFollowSetting() {
        val h = (1..6).map { Turn(Lang.ZH, "第${it}句", "line $it") }
        assertEquals(emptyList<String>(), OfflineTranslator.contextLines(h, Lang.ZH, adult = false, turns = 0))
        assertEquals(listOf("第6句"), OfflineTranslator.contextLines(h, Lang.ZH, adult = false, turns = 1))
        assertEquals((2..6).map { "第${it}句" }, OfflineTranslator.contextLines(h, Lang.ZH, adult = false, turns = 5))
    }

    @Test
    fun autoContextPicksPerModel() {
        // D-021E 大样本：自动 = 快速档 2 句、混元 5 句；手动选几句两档都按选的
        val S = com.offlinetranslator.app.core.Settings
        assertEquals(2, S.turnsFor(S.CONTEXT_AUTO, fast = true))
        assertEquals(5, S.turnsFor(S.CONTEXT_AUTO, fast = false))
        // D-001VN：快速档“自动”按方向定，越↔中不带前文（一样准、快四成）；手动选了的照选的；混元不受影响
        assertEquals(0, S.turnsFor(S.CONTEXT_AUTO, fast = true, from = "zh", to = "vi"))
        assertEquals(0, S.turnsFor(S.CONTEXT_AUTO, fast = true, from = "vi", to = "zh"))
        assertEquals(2, S.turnsFor(S.CONTEXT_AUTO, fast = true, from = "zh", to = "en"))
        // D-002T：泰→中不带，中→泰仍带 2 句
        assertEquals(0, S.turnsFor(S.CONTEXT_AUTO, fast = true, from = "th", to = "zh"))
        assertEquals(2, S.turnsFor(S.CONTEXT_AUTO, fast = true, from = "zh", to = "th"))
        assertEquals(2, S.turnsFor(2, fast = true, from = "zh", to = "vi"))
        assertEquals(5, S.turnsFor(S.CONTEXT_AUTO, fast = false, from = "zh", to = "vi"))
        assertEquals(3, S.turnsFor(3, fast = true))
        assertEquals(0, S.turnsFor(0, fast = false))
    }
}
