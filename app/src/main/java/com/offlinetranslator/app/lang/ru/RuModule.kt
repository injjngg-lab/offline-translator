package com.offlinetranslator.app.lang.ru

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 俄语这一块：只属于俄语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的俄语分支见 docs/lang/coupling-baseline.json。
 */
object RuModule : LangModule {
    override val lang = Lang.RU
    override val ui = RU_UI
    /** H4：俄语否定词（не 可写作独立词；нет/ни/нельзя/никогда/никто/ничего 都是整词） */
    override val negation: Regex? = Regex("(?<![\\p{L}])(?:не|нет|ни|нельзя|никогда|никто|ничего)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    override val greeting: String? get() = "Здравствуйте"
    /** D-001R：数字先写成俄语词（数字句回听错 26.8→4.9%） */
    override fun ttsText(text: String) = com.offlinetranslator.app.tts.RussianSpoken.verbalize(text)
}
