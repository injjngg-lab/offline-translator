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
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "ja")
}
