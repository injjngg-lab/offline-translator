package com.offlinetranslator.app.lang.de

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 德语这一块：只属于德语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 */
object DeModule : LangModule {
    override val lang = Lang.DE
    override val ui = DE_UI
}
