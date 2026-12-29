package com.offlinetranslator.app.lang.es

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 西班牙语这一块：只属于西班牙语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 */
object EsModule : LangModule {
    override val lang = Lang.ES
    override val ui = ES_UI

    /** 朗读前数字写成词（D-001SP：Supertonic 直接念数字句回听错三成，写成词后约 4%） */
    override fun ttsText(text: String) = EsSpoken.verbalize(text)
}
