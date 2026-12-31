package com.offlinetranslator.app.lang.ar

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 阿拉伯语这一块：只属于阿拉伯语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的阿拉伯语分支见 docs/lang/coupling-baseline.json。
 */
object ArModule : LangModule {
    override val lang = Lang.AR

    /** 译文补句末标点（EndPunct） */
    override fun endMark(kind: Char): String? = if (kind == '?') "؟" else kind.toString()
    override val ui = AR_UI
    override val rtl get() = true
    /** 否定词（标准语 لا/لم/لن/ليس/غير，口语 ما/مش/مو/مب/مفيش/مافي），都是整词；前面粘的 و、ف 也认 */
    override val negation = Regex("(?<![\\p{L}\\p{M}])[وف]?(?:لا|لم|لن|ليس|ليست|لست|غير|ما|مش|مو|مب|مفيش|مافي|ماكو|بلاش)(?![\\p{L}\\p{M}])")
    override val greeting: String? get() = "مرحبا"
    /** 口语数字、钟点改成阿拉伯数字，海湾/埃及/黎凡特高频词换成标准语写法（小模型只认标准语，见 [ArSpoken]） */
    override fun spokenNumbers(text: String) = ArSpoken.normalize(text)
    /** Supertonic 念阿拉伯数字几乎全错，先把数字、编号里的字母展开成读法 */
    override fun ttsText(text: String) = com.offlinetranslator.app.tts.ArabicSpoken.verbalize(text)

    /** 识别主模型：标准档 Cohere 2.0 Nano（D-001AR，和韩语、英语同一份包，language="ar"）；高质量档大号，加载崩过退回 Nano。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = if (tier == com.offlinetranslator.app.core.QualityTier.HIGH) if (com.offlinetranslator.app.model.ModelCatalog.AR_USE_COHERE && !com.offlinetranslator.app.model.ModelCatalog.cohere2bBroken) com.offlinetranslator.app.model.ModelCatalog.ASR_AR_COHERE else com.offlinetranslator.app.model.ModelCatalog.ASR_KO_COHERE_NANO else com.offlinetranslator.app.model.ModelCatalog.ASR_KO_COHERE_NANO

    /** 离线朗读：Supertonic 3 多语朗读（几种语言共用一份） */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_SUPERTONIC

    /** 打字猜语言：阿拉伯字母（阿拉伯、波斯、乌尔都语共用，按特有字母再分，见 lang/shared/ArabicScript） */
    override val scriptRanges: List<IntRange> get() = com.offlinetranslator.app.lang.shared.ArabicScript.RANGES
    override fun resolveScript(text: String, prefer: List<Lang>): Lang = com.offlinetranslator.app.lang.shared.ArabicScript.resolve(text, prefer)

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** SenseVoice 不认阿拉伯语，自动模式靠 Whisper */
    override val whisperLid get() = true
}
