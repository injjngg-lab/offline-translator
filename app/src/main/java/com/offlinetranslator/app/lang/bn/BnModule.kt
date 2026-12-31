package com.offlinetranslator.app.lang.bn

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 孟加拉语这一块（12-30 第一拨扩充语言）：只属于孟加拉语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 选型数字和测试集见 tests/lang/wave1/README.md。
 */
object BnModule : LangModule {
    override val lang = Lang.BN

    /** 译文补句末标点（EndPunct） */
    override fun endMark(kind: Char): String? = if (kind == '.') "।" else kind.toString()
    override val ui = BN_UI

    /**
     * 识别两档先都用 AI4Bharat IndicConformer 孟加拉语单语版（约 120M，快测 23.7%；Omnilingual 300M 42.4%）。
     * 600M 多语版好约 3 个点，但第三方包每种语言一份 659 MB，要改成共用编码器才划算，往后放。
     */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_BN_IC

    /** Whisper 判语种：孟加拉语偶尔被标成阿萨姆语 */
    override val whisperCodes = setOf("bn", "as")

    /** 否定词：না、নয়、নেই、নাই、নি、কখনো（都是单独的词） */
    override val negation = Regex("(?<![\\p{L}\\p{M}])(?:না|নয়|নয়|নেই|নাই|নি|কখনো|কখনও)(?![\\p{L}\\p{M}])")

    override val greeting: String? get() = "নমস্কার"

    /** 朗读：MMS 孟加拉语（回听 31.5%，coqui 女声 34.5%）；数字先写成读法（MMS 遇到数字不念） */
    override fun ttsPack() = ModelCatalog.TTS_BN_MMS
    override fun ttsText(text: String) = BnSpoken.verbalize(text)

    /** 混元分词：每个中文字对应的孟加拉文词元约 2.91 个，按 × 3 给会截掉长句结尾 */
    override val hyFragmentedScript: Boolean get() = true

    /** 打字猜语言：本语言自己的字母（Unicode 范围），一看就知道 */
    override val scriptRanges: List<IntRange> = listOf(0x0980..0x09FF)
}
