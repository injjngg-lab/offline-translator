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

    /** 识别主模型：和马来语共用 Omnilingual：标准档 300M、高质量档 1B。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = if (tier == com.offlinetranslator.app.core.QualityTier.HIGH) com.offlinetranslator.app.model.ModelCatalog.ASR_OMNI_1B else com.offlinetranslator.app.model.ModelCatalog.ASR_OMNI_300M

    /** 离线朗读：Supertonic 3 多语朗读（几种语言共用一份） */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_SUPERTONIC

    /** 打字猜语言（core/TextLang）：印尼语常用小词（和马来语大部分小词一样、两边都算，靠 kamu/bisa/nggak 对 awak/boleh/tak 和这次对话选的语言来分） */
    override val guessWords: Set<String> = setOf(
        "saya", "tidak", "ini", "itu", "dan", "yang", "untuk", "dengan", "ada", "apa", "mana", "terima", "kasih", "berapa",
        "pergi", "makan", "sudah", "belum", "kamu", "aku", "bisa", "nggak", "gak", "enggak", "mau", "bagaimana", "gimana",
        "kalau", "sekali", "banget", "tolong", "permisi", "kapan", "karena", "juga", "lagi", "saja", "aja", "udah", "dong",
        "sih", "bapak", "ibu", "mas", "mbak", "kamar", "mobil", "bisakah", "harganya", "di", "ke", "dari",
    )

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** SenseVoice 不认，自动模式靠 Whisper；标成这些近亲语种也算是这种语言说的 */
    override val whisperLid get() = true
    override val whisperNear: Set<String>? get() = setOf("id", "ms", "jw", "jv", "su")
}
