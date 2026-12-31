package com.offlinetranslator.app.lang.vi

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 越南语这一块：只属于越南语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的越南语分支见 docs/lang/coupling-baseline.json。
 */
object ViModule : LangModule {
    override val lang = Lang.VI
    override val ui = VI_UI
    override val pauseSeconds get() = 0.6f
    override val openSeconds get() = com.offlinetranslator.app.core.TurnWindow.SHORT_OPEN_SECONDS   // D-001JP 等：短窗量过更好
    override val negation: Regex? = Regex("(?<![\\p{L}])(?:không|chưa|chẳng|đừng)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    override val greeting: String? get() = "Xin chào"
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "vi")
}
