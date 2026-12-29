package com.offlinetranslator.app.lang.lo

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 老挝语这一块：只属于老挝语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的老挝语分支见 docs/lang/coupling-baseline.json。
 */
object LoModule : LangModule {
    override val lang = Lang.LO
    override val ui = LO_UI
    override val pauseSeconds get() = 0.6f
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "lo")
}
