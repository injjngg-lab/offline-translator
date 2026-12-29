package com.offlinetranslator.app.lang.pt

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 葡萄牙语这一块：只属于葡萄牙语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 */
object PtModule : LangModule {
    override val lang = Lang.PT
    override val ui = PT_UI

    /** 朗读前数字写成词（D-001SP：Supertonic 直接念数字句回听错三成，写成词后约 4%） */
    override fun ttsText(text: String) = PtSpoken.verbalize(text)
}
