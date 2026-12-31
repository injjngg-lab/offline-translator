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

    /** 识别主模型：两档都用菲律宾语 FastConformer。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = com.offlinetranslator.app.model.ModelCatalog.ASR_TL_FC

    /** 离线朗读：本语言离线朗读模型 */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_TL_MMS

    /** 打字猜语言（core/TextLang）：菲律宾语常用小词（几种语言共有的词两边都算、互相抵掉） */
    override val guessWords: Set<String> = setOf(
        "ang", "ng", "mga", "sa", "ako", "ka", "ko", "mo", "siya", "kami", "tayo", "po", "opo", "hindi", "oo", "salamat",
        "magkano", "saan", "nasaan", "ano", "paano", "kailan", "bakit", "ito", "iyan", "na", "pa", "ba", "lang", "naman",
        "din", "rin", "may", "wala", "gusto", "puwede", "pwede", "kumusta", "magandang", "at", "kung", "si", "ni", "ay",
        "dito", "doon", "ikaw", "namin", "natin", "yung", "nang", "kayo", "ninyo", "paki", "sige",
    )

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** SenseVoice 不认，自动模式靠 Whisper；标成这些近亲语种也算是这种语言说的 */
    override val whisperLid get() = true
    override val whisperNear: Set<String>? get() = setOf("tl", "fil", "id", "ms", "jw")
}
