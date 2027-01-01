package com.offlinetranslator.app.lang.it

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 意大利语这一块（12-30 第一拨扩充语言）：只属于意大利语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 选型数字和测试集见 tests/lang/wave1/README.md。
 */
object ItModule : LangModule {
    override val lang = Lang.IT
    override val ui = IT_UI

    /** 识别两档都用和西葡法德俄共用的 Parakeet v3（只存一份；快测 11.9%，Omnilingual 300M 21.5%） */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_PARAKEET_V3

    /** Whisper 判语种：意大利语偶尔被标成拉丁语 */
    override val whisperCodes = setOf("it", "la")

    /** 否定词（non、né、mai、niente、nessuno、nulla、neanche、nemmeno、neppure） */
    override val negation = Regex("(?<![\\p{L}\\p{M}])(?:non|né|mai|niente|nessun[oa]?|nulla|neanche|nemmeno|neppure)(?![\\p{L}\\p{M}])", RegexOption.IGNORE_CASE)

    override val greeting: String? get() = "Ciao"

    /** 朗读用 App 已有的 Supertonic 3（意大利语回听 3.3%），数字先写成读法 */
    override fun ttsPack() = ModelCatalog.TTS_SUPERTONIC
    override fun ttsText(text: String) = ItSpoken.verbalize(text)

    /** 打字猜语言（core/TextLang）：意大利语常用小词（几种语言共有的词两边都算、互相抵掉） */
    override val guessWords: Set<String> = setOf(
        "il", "lo", "gli", "di", "che", "non", "sono", "sei", "è", "per", "grazie", "prego", "dove", "quanto", "costa",
        "buongiorno", "buonasera", "ciao", "questo", "questa", "vorrei", "posso", "ho", "hai", "molto", "bene", "anche", "qui",
        "scusi", "scusa", "favore", "sì", "come", "stai", "mi", "ti", "ci", "della", "del", "nel", "alla", "arrivederci", "bagno",
        "conto", "un", "una", "e", "ma", "con", "dov'è", "c'è", "com'è", "cos'è", "quant'è", "l'ho",
    )
}
