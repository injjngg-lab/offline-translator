package com.offlinetranslator.app.lang.ja

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 日语这一块：只属于日语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的日语分支见 docs/lang/coupling-baseline.json。
 */
object JaModule : LangModule {
    override val lang = Lang.JA
    override val ui = JA_UI
    override val pauseSeconds get() = 0.6f
    override val openSeconds get() = com.offlinetranslator.app.core.TurnWindow.SHORT_OPEN_SECONDS   // D-001JP 等：短窗量过更好
    override val noSpaces get() = true
    override val joinWithoutSpace get() = true
    override val charsPerUnit: Int? get() = 1
    override val atomicNegation: String? get() = "ません|なかっ|ない"
    override val negation: Regex? = Regex("ません|なかっ|ない")
    override fun formalityNote(formality: String) = when (formality) {
        "polite" -> "，使用敬体（です/ます）"
        "casual" -> "，使用简体（普通体，不用です/ます）"
        else -> ""
    }
    override val greeting: String? get() = "こんにちは"
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "ja")
}
