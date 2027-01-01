package com.offlinetranslator.app.lang.ru

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/**
 * 俄语这一块：只属于俄语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的俄语分支见 docs/lang/coupling-baseline.json。
 */
object RuModule : LangModule {
    override val lang = Lang.RU
    override val ui = RU_UI
    /** H4：俄语否定词（не 可写作独立词；нет/ни/нельзя/никогда/никто/ничего 都是整词） */
    override val negation: Regex? = Regex("(?<![\\p{L}])(?:не|нет|ни|нельзя|никогда|никто|ничего)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    override val greeting: String? get() = "Здравствуйте"
    /** D-001R：数字先写成俄语词（数字句回听错 26.8→4.9%） */
    override fun ttsText(text: String) = com.offlinetranslator.app.tts.RussianSpoken.verbalize(text)

    /** 识别主模型：标准档、高质量档各一个俄语模型（D-001R）。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = if (tier == com.offlinetranslator.app.core.QualityTier.HIGH) com.offlinetranslator.app.model.ModelCatalog.ASR_RU_HQ else com.offlinetranslator.app.model.ModelCatalog.ASR_RU

    /** 离线朗读：Supertonic 3 多语朗读（几种语言共用一份） */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_SUPERTONIC

    /** 打字猜语言：本语言自己的字母（Unicode 范围），一看就知道 */
    override val scriptRanges: List<IntRange> = listOf(0x0400..0x04FF)

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** SenseVoice 不认俄语，自动模式靠 Whisper */
    override val whisperLid get() = true
    /** 识别结果只剩一两个字母或大半是拉丁字母（噪声里编出来的）当没听清 */
    override fun asrTidy(text: String) = if (com.offlinetranslator.app.asr.SpeechRecognizer.ruNoiseOnly(text)) "" else text
}
