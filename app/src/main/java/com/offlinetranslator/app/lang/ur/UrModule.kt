package com.offlinetranslator.app.lang.ur

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 乌尔都语这一块（12-30 第一拨扩充语言）：只属于乌尔都语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 选型数字和测试集见 tests/lang/wave1/README.md。和印地语说起来几乎一样、文字不同：靠听分不出，按用户选的语言二选一。
 */
object UrModule : LangModule {
    override val lang = Lang.UR

    /** 乌尔都语句号是 ۔、问号是 ؟（12-31 同类排查补上，之前照搬半角 .） */
    override fun endMark(kind: Char): String? = when (kind) { '.' -> "۔"; '?' -> "؟"; else -> kind.toString() }
    override val ui = UR_UI
    override val rtl get() = true

    /**
     * 识别两档先都用 AI4Bharat IndicConformer 乌尔都语单语版（约 120M，快测 21.6%；Omnilingual 300M 38.2%）。
     * 600M 多语版 18.1%，同孟加拉语，改成共用编码器后再考虑。
     */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_UR_IC

    /**
     * 嘈杂开关打开时识别前轻度降噪（DPDFNet 掩码 0.2 次方，D-001DN）：乌尔都 每语料 100 句（放大后再降噪，和 App 一样）：嘈杂 38.7→33.2、远讲 34.6→29.0、耳语 46.5→43.0，外放/干净/小声持平（云端运行 52941970932 / 52968909659）。
     * 0.3 次方外放 +2.3、0.5 次方 +6.7，所以取 0.2。
     */
    override fun noisyDenoise(tier: QualityTier): Float? = 0.2f

    /**
     * Whisper 判语种：乌尔都语和印地语 Whisper 分不清（常标成 hi），也会标成旁遮普语、信德语。
     * 这一对里选的是乌尔都语时，这些代码都归乌尔都语（以前 Whisper 说 ur 一律当印地语，见 SpeechRecognizer.pickLangWhisper）。
     */
    override val whisperCodes = setOf("ur", "hi", "pa", "sd")

    /** 翻译简单测试（12-30，口语对话 150 句/方向，COMET）：乌尔都→中 MiLMMT 74.6 / 混元 1.8B 69.7 / 7B 71.5，中→乌尔都 70.6 / 69.7 / 70.2；外→中差距大，交 MiLMMT */
    override val milmmtWithZh: Boolean get() = true

    /** 否定词：نہیں、نہ、مت、کبھی（都是单独的词） */
    override val negation = Regex("(?<![\\p{L}\\p{M}])(?:نہیں|نہ|مت|کبھی)(?![\\p{L}\\p{M}])")

    override val greeting: String? get() = "السلام علیکم"

    /** 朗读：MMS 乌尔都语（阿拉伯字母版，回听 23.6%）；数字先写成读法（MMS 遇到数字不念） */
    override fun ttsPack() = ModelCatalog.TTS_UR_MMS
    override fun ttsText(text: String) = UrSpoken.verbalize(text)

    /** 混元分词：每个中文字对应的乌尔都文词元约 2.52 个，按 × 3 给会截掉长句结尾 */
    override val hyFragmentedScript: Boolean get() = true

    /** 打字猜语言：阿拉伯字母（阿拉伯、波斯、乌尔都语共用，按特有字母再分，见 lang/shared/ArabicScript） */
    override val scriptRanges: List<IntRange> get() = com.offlinetranslator.app.lang.shared.ArabicScript.RANGES
    override fun resolveScript(text: String, prefer: List<Lang>): Lang = com.offlinetranslator.app.lang.shared.ArabicScript.resolve(text, prefer)
}
