package com.offlinetranslator.app.lang.fr

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 法语这一块：只属于法语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 */
object FrModule : LangModule {
    override val lang = Lang.FR
    override val ui = FR_UI
    /** 数字先写成法语词再念（钟点、价格、小数、百分比），见 [FrSpoken] */
    override fun ttsText(text: String) = FrSpoken.verbalize(text)

    /**
     * 识别两档都用 Cohere 2.0 Nano（D-001FD 同卷比：法语朗读 500 句（FLEURS + Common Voice）词错 6.6% 对 6.9%、视频口语 250 句 28.8% 对 31.4%；法语专用 LinTO / NVIDIA 法语 FastConformer / 法语电视版 Parakeet 朗读集 9.3～10.0%，都不如它）。
     * 包和英语、韩语、西葡共用同一份（[ModelCatalog.ASR_KO_COHERE_NANO]），选了几种语言也只下一次。
     */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_KO_COHERE_NANO
    override val cohereLang = "fr"

    /** Nano 给不出每个词的时刻，边说边出草稿和按意思切段另用 Parakeet v3（比法语专用小模型准，和葡语共用） */
    override fun draftAsrPack() = ModelCatalog.ASR_PARAKEET_V3

    /** 自动模式 Whisper 判语种只听开头 6 秒：中文/本语言各 600 段判对率不变（99.7%+ / 98.7%+），每段省约 50 毫秒 */
    override val lidHeadSeconds = 6f
}
