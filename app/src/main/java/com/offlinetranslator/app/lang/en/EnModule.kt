package com.offlinetranslator.app.lang.en

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 英语这一块：只属于英语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的英语分支见 docs/lang/coupling-baseline.json。
 */
object EnModule : LangModule {
    override val lang = Lang.EN
    override val ui = EN_UI
    override val pauseSeconds get() = 0.8f
    override val openSeconds get() = com.offlinetranslator.app.core.TurnWindow.SHORT_OPEN_SECONDS   // D-001JP 等：短窗量过更好
    override val negation: Regex? = Regex("\\b(?:not|no|never|cannot)\\b|n't", RegexOption.IGNORE_CASE)
    override fun beforeMt(text: String) = com.offlinetranslator.app.asr.EnDisfluency.clean(text)
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "en")
    /**
     * 嘈杂环境开关（R125）：每句定稿都用大号 Cohere 2.0（2B）。hims 真人 1000 句同批 安静/外放/嘈杂 词错：
     * 大号 13.9/20.6/32.7，Nano 14.9/25.6/38.3；整链路 d002e-cohere 全用大号 10.6/17.1/27.1、现自动切换 13.6/17.7/27.3
     * （安静也不更差）。代价每句识别慢约 2.6 倍（对 Nano）。大号在这台手机用不了时退回 Nano。
     */
    override fun noisyAsrPacks(tier: com.offlinetranslator.app.core.QualityTier) =
        listOf(com.offlinetranslator.app.model.ModelCatalog.ASR_EN_COHERE, com.offlinetranslator.app.model.ModelCatalog.ASR_EN_COHERE_NANO)
}
