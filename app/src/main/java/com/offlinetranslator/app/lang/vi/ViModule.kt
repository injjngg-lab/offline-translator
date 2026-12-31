package com.offlinetranslator.app.lang.vi

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 越南语这一块：只属于越南语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的越南语分支见 docs/lang/coupling-baseline.json。
 */
object ViModule : LangModule {
    override val lang = Lang.VI
    override val ui = VI_UI
    override val pauseSeconds get() = 0.6f
    override val openSeconds get() = com.offlinetranslator.app.core.TurnWindow.SHORT_OPEN_SECONDS   // D-001JP 等：短窗量过更好
    override val negation: Regex? = Regex("(?<![\\p{L}])(?:không|chưa|chẳng|đừng)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    override val greeting: String? get() = "Xin chào"
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "vi")
    /**
     * 嘈杂环境开关（R125）：定稿用大号 Cohere 2.0（2B，language="vi"）。整链路 d016l-vi-2b 真人 安静/外放/嘈杂
     * Zipformer 10.1/21.2/34.7% → 大号 9.1/13.3/26.6%，从录音翻译 COMET 79.3/70.6/63.3 → 80.2/76.8/69.1。大号用不了时不换。
     */
    override fun noisyAsrPacks(tier: com.offlinetranslator.app.core.QualityTier) =
        listOf(com.offlinetranslator.app.model.ModelCatalog.ASR_KO_COHERE)
}
