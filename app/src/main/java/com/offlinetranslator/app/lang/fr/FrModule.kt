package com.offlinetranslator.app.lang.fr

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 法语这一块：只属于法语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 */
object FrModule : LangModule {
    override val lang = Lang.FR
    override val ui = FR_UI
    /** 数字先写成法语词再念（钟点、价格、小数、百分比），见 [FrSpoken] */
    override fun ttsText(text: String) = FrSpoken.verbalize(text)
}
