package com.offlinetranslator.app.lang.ko

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 韩语这一块：只属于韩语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的韩语分支见 docs/lang/coupling-baseline.json。
 */
object KoModule : LangModule {
    override val lang = Lang.KO
    override val ui = KO_UI
    override val pauseSeconds get() = 0.7f
    /** 안/못 可能单独成一个词（“안 가요”→“가요”），也可能和后面连写（못해요、안돼요）；안녕、안에 不是否定 */
    override val negation: Regex? = Regex("(?<!\\p{L})(?:못|안(?!\\p{L})|안(?=[돼되된해했할])|마세요|마십시오|마라|마요|말아)|않|없|아니|지마")
    override fun formalityNote(formality: String) = when (formality) {
        "polite" -> "，使用敬语（-요/-습니다 结尾）"
        "casual" -> "，使用半语（平语，不用 -요/-습니다）"
        else -> ""
    }
    override val greeting: String? get() = "안녕하세요"
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "ko")
    /**
     * 嘈杂环境开关（R125）：定稿用大号 Cohere 2.0（2B，language="ko"，和英语同一份文件）。整链路 d014l-kovi 真人
     * 安静/外放/嘈杂 6.2/11.7/22.8%，现用 TinyASR（ko1-base）6.3/20.0/29.1%。大号用不了时不换（Nano 吵时不比 TinyASR 准）。
     */
    override fun noisyAsrPacks(tier: com.offlinetranslator.app.core.QualityTier) =
        listOf(com.offlinetranslator.app.model.ModelCatalog.ASR_KO_COHERE)
}
