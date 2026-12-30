package com.offlinetranslator.app.lang.en

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 英语这一块：只属于英语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的英语分支见 docs/lang/coupling-baseline.json。
 */
object EnModule : LangModule {
    override val lang = Lang.EN
    override val ui = EN_UI
    override val pauseSeconds get() = 0.8f
    override val openSeconds get() = com.offlinetranslator.app.core.TurnWindow.SHORT_OPEN_SECONDS   // D-001JP 等：短窗量过更好
    override val negation: Regex? = Regex("\\b(?:not|no|never|cannot)\\b|n't", RegexOption.IGNORE_CASE)
    override fun beforeMt(text: String) = com.offlinetranslator.app.asr.EnDisfluency.clean(text)
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "en")
}
