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
    override val softEdge get() = true
    override val noSpaces get() = true
    /** 词间不空格，按词数留等于不截 → 3 个字母算 1 */
    override val charsPerUnit: Int? get() = 3
    override val atomicNegation: String? get() = "ບໍ່|ຢ່າ"
    override val negation: Regex? = Regex("ບໍ່|ຢ່າ")
    /** D-001LO：老挝语译文里夹的泰文词/泰文符号换写成老挝文（朗读模型不认泰文）；老挝语不走中文数字和全角标点 */
    override fun finishMt(out: String) = com.offlinetranslator.app.core.LaoText.out(out)
    override val greeting: String? get() = "ສະບາຍດີ"
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "lo")
}
