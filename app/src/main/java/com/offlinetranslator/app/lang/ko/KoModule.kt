package com.offlinetranslator.app.lang.ko

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 韩语这一块：只属于韩语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的韩语分支见 docs/lang/coupling-baseline.json。
 */
object KoModule : LangModule {
    override val lang = Lang.KO
    override val ui = KO_UI
    override val pauseSeconds get() = 0.7f
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "ko")
}
