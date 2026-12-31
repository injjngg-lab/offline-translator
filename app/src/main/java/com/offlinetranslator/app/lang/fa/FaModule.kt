package com.offlinetranslator.app.lang.fa

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 波斯语这一块（12-30 第一拨扩充语言）：只属于波斯语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 选型数字和测试集见 tests/lang/wave1/README.md。
 */
object FaModule : LangModule {
    override val lang = Lang.FA

    /** 译文补句末标点（EndPunct） */
    override fun endMark(kind: Char): String? = if (kind == '?') "؟" else kind.toString()
    override val ui = FA_UI
    override val rtl get() = true

    /**
     * 识别两档先都用波斯语专用 Shenava-Koochik v1.5（114M，快测 26.4%、实时率 0.025；Omnilingual 300M 33.2%）。
     * 高质量档候选 Nava（Whisper turbo 微调，16.4%、但 1 GB、实时率 0.61）按“快速档优先”往后放。
     */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_FA_KOOCHIK

    /** Whisper 判语种：波斯语偶尔被标成普什图语、塔吉克语 */
    override val whisperCodes = setOf("fa", "ps", "tg")

    /** 翻译简单测试（12-30，口语对话 150 句/方向，COMET）：波斯→中 MiLMMT 77.1 / 混元 1.8B 70.4 / 7B 75.1，中→波斯 76.1 / 74.1 / 75.4；外→中差距大，交 MiLMMT */
    override val milmmtWithZh: Boolean get() = true

    /** 识别结果里的阿拉伯写法 ي ك 统一成波斯写法 ی ک（翻译模型、词表按波斯写法认） */
    override fun afterAsr(text: String): String = text.replace('\u064A', '\u06CC').replace('\u0643', '\u06A9')

    /** 否定词：نه、نیست…、هیچ…、نمی…（现在时否定）、نباید、ن 开头的常用否定动词 */
    override val negation = Regex("(?<![\\p{L}\\p{M}])(?:نه|نیست\\p{L}*|هیچ\\p{L}*|نمی[\\u200C ]?\\p{L}+|نباید|نکن\\p{L}*|ندار\\p{L}*|نخواه\\p{L}*|نشد\\p{L}*|نبود\\p{L}*)(?![\\p{L}\\p{M}])")

    override val greeting: String? get() = "سلام"

    /** 朗读：MMS 波斯语（Supertonic 3 没有波斯语）；数字先写成读法（MMS 遇到数字不念） */
    override fun ttsPack() = ModelCatalog.TTS_FA_MMS
    override fun ttsText(text: String) = FaSpoken.verbalize(text)

    /** 打字猜语言：阿拉伯字母（阿拉伯、波斯、乌尔都语共用，按特有字母再分，见 lang/shared/ArabicScript） */
    override val scriptRanges: List<IntRange> get() = com.offlinetranslator.app.lang.shared.ArabicScript.RANGES
    override fun resolveScript(text: String, prefer: List<Lang>): Lang = com.offlinetranslator.app.lang.shared.ArabicScript.resolve(text, prefer)
}
