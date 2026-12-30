package com.offlinetranslator.app.lang.es

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 西班牙语这一块：只属于西班牙语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 */
object EsModule : LangModule {
    override val lang = Lang.ES
    override val ui = ES_UI

    /** 朗读前数字写成词（D-001SP：Supertonic 直接念数字句回听错三成，写成词后约 4%） */
    override fun ttsText(text: String) = EsSpoken.verbalize(text)

    /**
     * 识别两档都用 Cohere 2.0 Nano（D-001SP 同卷比 Parakeet v3 和西班牙语专用模型，西语日常口语（墨西哥电台对话）9.9% 对 18.7%，速度相当）。
     * 包和英语、韩语共用同一份（[ModelCatalog.ASR_KO_COHERE_NANO]），选了几种语言也只下一次。
     */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_KO_COHERE_NANO
    override val cohereLang = "es"

    /** Nano 给不出每个词的时刻，边说边出草稿和按意思切段另用快模型：西语 FastConformer：日常口语比 Parakeet v3 还准（14.6% 对 18.7%）、快约 5 倍 */
    override fun draftAsrPack() = ModelCatalog.ASR_ES_FASTCONF
}
