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
    /** 否定词（标准语 لا/لم/لن/ليس/غير，口语 ما/مش/مو/مب/مفيش/مافي），都是整词；前面粘的 و、ف 也认 */
    override val negation = Regex("(?<![\\p{L}\\p{M}])[وف]?(?:لا|لم|لن|ليس|ليست|لست|غير|ما|مش|مو|مب|مفيش|مافي|ماكو|بلاش)(?![\\p{L}\\p{M}])")
    override val greeting: String? get() = "مرحبا"
    /** 口语数字、钟点改成阿拉伯数字，海湾/埃及/黎凡特高频词换成标准语写法（小模型只认标准语，见 [ArSpoken]） */
    override fun spokenNumbers(text: String) = ArSpoken.normalize(text)
    /** Supertonic 念阿拉伯数字几乎全错，先把数字、编号里的字母展开成读法 */
    override fun ttsText(text: String) = com.offlinetranslator.app.tts.ArabicSpoken.verbalize(text)
}
