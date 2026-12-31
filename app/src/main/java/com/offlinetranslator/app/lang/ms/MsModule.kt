package com.offlinetranslator.app.lang.ms

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 马来语这一块：只属于马来语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的马来语分支见 docs/lang/coupling-baseline.json。
 */
object MsModule : LangModule {
    override val lang = Lang.MS
    override val ui = MS_UI
    /** Supertonic 3 没有马来语，用发音最接近的印尼语（实测回听错误率 7.5%） */
    override val ttsLangCode get() = "id"

    /** 数字先写成马来语读法（D-001MC：原样给 Supertonic 时数字念成听不懂的音，40 句只对 10 句） */
    override fun ttsText(text: String) = MsSpoken.verbalize(text)

    /** D-001HM：口语 tak/takde、书面 tidak/bukan/jangan/belum/tiada */
    override val negation = Regex("(?<![\\p{L}])(?:tidak|tak|takde|tiada|bukan|jangan|belum)(?![\\p{L}])", RegexOption.IGNORE_CASE)
}
