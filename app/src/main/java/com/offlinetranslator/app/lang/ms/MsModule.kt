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

    /** 识别主模型：两档同一个马来语模型。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = com.offlinetranslator.app.model.ModelCatalog.ASR_MS

    /** 离线朗读：Supertonic 没有马来语，按印尼语念（见 ttsLangCode），回听错误率 7.5%（MMS 马来语 24.5%） */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_SUPERTONIC

    /** 打字猜语言（core/TextLang）：马来语常用小词（印尼语也有的介词同样算马来语，不然“Di mana tandas”会被判成印尼语；tandas/kereta/macam 是马来语才这么说） */
    override val guessWords: Set<String> = setOf(
        "saya", "awak", "anda", "boleh", "tidak", "tak", "ini", "itu", "dan", "yang", "untuk", "dengan", "ada",
        "apa", "mana", "terima", "kasih", "sila", "berapa", "nak", "mahu", "pergi", "makan", "sudah", "belum",
        // 印尼语也有的介词同样算马来语（不然“Di mana tandas”会因为 di 多一分被判成印尼语）；tandas/kereta/macam 是马来语才这么说
        "di", "ke", "dari", "tandas", "kereta", "macam", "cik", "encik",
    )

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** SenseVoice 不认马来语，自动模式靠 Whisper；Whisper 常标成印尼语、爪哇语、巽他语 */
    override val whisperLid get() = true
    override val whisperNear: Set<String>? get() = setOf("ms", "id", "jw", "jv", "su")
    /** Omnilingual 输出全小写：句首大写 */
    override fun asrTidy(text: String) = if (text.isNotEmpty() && text[0].isLowerCase()) text.replaceFirstChar { it.titlecase(lang.locale) } else text
}
