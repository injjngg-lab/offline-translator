package com.offlinetranslator.app.lang.tl

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 菲律宾语（他加禄语）这一块：只属于菲律宾语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 选型数字和测试集见 tests/lang/tl/README.md。
 */
object TlModule : LangModule {
    override val lang = Lang.TL
    override val ui = TL_UI

    /** 识别模型出的是全小写：句首改大写 */
    override fun afterAsr(text: String): String =
        if (text.isNotEmpty() && text[0].isLowerCase()) text.replaceFirstChar { it.titlecase(lang.locale) } else text

    /** 数字先写成读法：朗读模型遇到阿拉伯数字整个跳过不念 */
    override fun ttsText(text: String) = TlSpoken.verbalize(text)
}
