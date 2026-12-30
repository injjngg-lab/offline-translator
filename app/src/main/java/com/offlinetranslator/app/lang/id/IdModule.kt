package com.offlinetranslator.app.lang.id

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 印尼语这一块：只属于印尼语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 选型数字和测试集见 tests/lang/id/README.md。
 */
object IdModule : LangModule {
    override val lang = Lang.ID
    override val ui = ID_UI

    /** 识别模型出的是全小写：句首改大写（翻译模型对句首大写的句子更稳） */
    override fun afterAsr(text: String): String =
        if (text.isNotEmpty() && text[0].isLowerCase()) text.replaceFirstChar { it.titlecase(lang.locale) } else text

    /** 数字先写成印尼语读法（钟点、千位分隔、小数、电话逐位） */
    override fun ttsText(text: String) = IdSpoken.verbalize(text)
}
