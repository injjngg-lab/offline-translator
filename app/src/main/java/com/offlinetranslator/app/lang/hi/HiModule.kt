package com.offlinetranslator.app.lang.hi

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 印地语这一块：只属于印地语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的印地语分支见 docs/lang/coupling-baseline.json。
 */
object HiModule : LangModule {
    override val lang = Lang.HI
    override val ui = HI_UI

}
