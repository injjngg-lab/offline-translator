package com.offlinetranslator.app.lang.ar

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 阿拉伯语这一块：只属于阿拉伯语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的阿拉伯语分支见 docs/lang/coupling-baseline.json。
 */
object ArModule : LangModule {
    override val lang = Lang.AR
    override val ui = AR_UI
    override val rtl get() = true
    /** Supertonic 念阿拉伯数字几乎全错，先把数字、编号里的字母展开成读法 */
    override fun ttsText(text: String) = com.offlinetranslator.app.tts.ArabicSpoken.verbalize(text)
}
