package com.offlinetranslator.app.lang.hi

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.lang.LangModule

/**
 * 印地语这一块：只属于印地语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的印地语分支见 docs/lang/coupling-baseline.json。
 */
object HiModule : LangModule {
    override val lang = Lang.HI
    override val ui = HI_UI

    /** D-001HM：नहीं/नही/मत；句尾反问的 ना 不算否定 */
    override val negation = Regex("(?<![\\p{L}\\p{M}])(?:नहीं|नही|मत)(?![\\p{L}\\p{M}])")

    /** D-001HM：IndicConformer 字表里没有阿拉伯字母，草稿一律放开；只有识别结果真出现阿拉伯字母（乌尔都文）时才等正式那路 */
    override fun holdDraft(text: String) = SpeechRecognizer.hasArabicScript(text)

    /** 数字先写成印地语数词（D-001MC：原样给 Supertonic 时数字念成听不懂的音，40 句只对 6 句） */
    override fun ttsText(text: String) = HiSpoken.verbalize(text)

}
