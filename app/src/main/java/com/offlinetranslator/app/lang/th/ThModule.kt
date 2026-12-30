package com.offlinetranslator.app.lang.th

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 泰语这一块：只属于泰语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的泰语分支见 docs/lang/coupling-baseline.json。
 */
object ThModule : LangModule {
    override val lang = Lang.TH
    override val ui = TH_UI
    override val pauseSeconds get() = 0.6f
    override val softEdge get() = true
    override val noSpaces get() = true
    override val charsPerUnit: Int? get() = 1
    /** D-002T：ห้าม（不许）、มิได้（没有，较正式）、เปล่า（没有 / 句尾“是不是”）丢了意思也反；TurnWindowTest 里两条泰语用例管着 */
    override val atomicNegation: String? get() = "ไม่|อย่า|ห้าม|มิได้|เปล่า"
    override val negation: Regex? = Regex("ไม่|อย่า|ห้าม|มิได้|เปล่า")
    override val greeting: String? get() = "สวัสดี"
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "th")
}
