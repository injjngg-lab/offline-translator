package com.offlinetranslator.app.lang.de

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 德语这一块：只属于德语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 */
object DeModule : LangModule {
    override val lang = Lang.DE
    override val ui = DE_UI
    /** 数字先写成德语词再念（钟点、价格、小数、百分比），见 [DeSpoken] */
    override fun ttsText(text: String) = DeSpoken.verbalize(text)

    /**
     * 识别两档都用 Cohere 2.0 Nano（D-001FD 同卷比：德语朗读 500 句词错 4.7% 对 6.0%、口语（视频 + 电话）353 句 28.9% 对 35.5%；德语专用 NVIDIA FastConformer 7.2% / 43.1%）。
     * 包和英语、韩语、西葡共用同一份（[ModelCatalog.ASR_KO_COHERE_NANO]），选了几种语言也只下一次。
     */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_KO_COHERE_NANO
    override val cohereLang = "de"

    /** Nano 给不出每个词的时刻，边说边出草稿和按意思切段另用 Parakeet v3（比德语专用小模型准，和葡语共用） */
    override fun draftAsrPack() = ModelCatalog.ASR_PARAKEET_V3

    /** 自动模式 Whisper 判语种只听开头 6 秒：中文/本语言各 600 段判对率不变（99.7%+ / 98.7%+），每段省约 50 毫秒 */
    override val lidHeadSeconds = 6f
}
