package com.offlinetranslator.app.lang.zh

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 中文（普通话）这一块：只属于中文（普通话）的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的中文（普通话）分支见 docs/lang/coupling-baseline.json。
 */
object ZhModule : LangModule {
    override val lang = Lang.ZH
    override val ui = ZH_UI
    override val pauseSeconds get() = 0.8f
    override val openSeconds get() = com.offlinetranslator.app.core.TurnWindow.SHORT_OPEN_SECONDS   // D-001JP 等：短窗量过更好
    override val noSpaces get() = true
    override val joinWithoutSpace get() = true
    override val charsPerUnit: Int? get() = 1
    override val negation: Regex? = Regex("[不没別别未]")
    override val greeting: String? get() = "你好"
    override fun beforeMt(text: String) = com.offlinetranslator.app.asr.ZhDisfluency.clean(text)
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "zh")
}
