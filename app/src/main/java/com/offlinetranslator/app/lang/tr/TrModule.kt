package com.offlinetranslator.app.lang.tr

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 土耳其语这一块（12-30 第一拨扩充语言）：只属于土耳其语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 选型数字和测试集见 tests/lang/wave1/README.md。
 */
object TrModule : LangModule {
    override val lang = Lang.TR
    override val ui = TR_UI

    /** 识别两档都用土耳其语专用 ufakzeka-kulak（31.6M，快测 10.2%、实时率 0.03；Omnilingual 300M 28.7%） */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_TR_KULAK

    /** Whisper 判语种：土耳其语偶尔被标成阿塞拜疆语、土库曼语 */
    override val whisperCodes = setOf("tr", "az", "tk")

    /** 识别结果偶尔全小写开头：句首改大写（土耳其语 i → İ） */
    override fun afterAsr(text: String): String =
        if (text.isNotEmpty() && text[0].isLowerCase()) text.replaceFirstChar { it.titlecase(lang.locale) } else text

    /** 否定词：değil、yok、hayır、hiç、asla，和动词否定后缀（-mıyor/-medi/-mamış/-mayacak/-mayın 等；-ma/-me 太多别的词也这样结尾，不算） */
    override val negation = Regex("(?<![\\p{L}\\p{M}])(?:değil\\p{L}*|yok\\p{L}*|hayır|hiç\\p{L}*|asla|\\p{L}{2,}(?:mıyor|miyor|muyor|müyor|madı|medi|mamış|memiş|mayacak|meyecek|mayın|meyin)\\p{L}*)(?![\\p{L}\\p{M}])")

    override val greeting: String? get() = "Merhaba"

    /** 朗读用 App 已有的 Supertonic 3（土耳其语回听 10.8%），数字先写成读法 */
    override fun ttsPack() = ModelCatalog.TTS_SUPERTONIC
    override fun ttsText(text: String) = TrSpoken.verbalize(text)

    /** 打字猜语言（core/TextLang）：土耳其语常用小词（几种语言共有的词两边都算、互相抵掉） */
    override val guessWords: Set<String> = setOf(
        "bir", "ve", "bu", "şu", "ne", "evet", "hayır", "teşekkür", "teşekkürler", "ederim", "lütfen", "nerede", "kaç", "merhaba",
        "nasıl", "iyi", "çok", "var", "yok", "mi", "mı", "mu", "mü", "ben", "sen", "biz", "siz", "için", "ile", "ama", "değil",
        "burada", "şimdi", "tamam", "affedersiniz", "günaydın", "hoşça", "kal", "istiyorum", "lira", "tuvalet", "nedir", "olur",
    )
    /** 只有土耳其语才用的字母（有就 +2） */
    override val guessMarks: Regex? = Regex("[ğĞışŞİ]")
}
