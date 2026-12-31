package com.offlinetranslator.app.lang.lo

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 老挝语这一块：只属于老挝语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的老挝语分支见 docs/lang/coupling-baseline.json。
 */
object LoModule : LangModule {
    override val lang = Lang.LO

    /** 译文补句末标点（EndPunct） */
    override fun endMark(kind: Char): String? = null
    override val ui = LO_UI
    override val pauseSeconds get() = 0.6f
    override val softEdge get() = true
    override val noSpaces get() = true
    /** 词间不空格，按词数留等于不截 → 3 个字母算 1 */
    override val charsPerUnit: Int? get() = 3
    override val atomicNegation: String? get() = "ບໍ່|ຢ່າ"
    override val negation: Regex? = Regex("ບໍ່|ຢ່າ")
    /** D-001LO：老挝语译文里夹的泰文词/泰文符号换写成老挝文（朗读模型不认泰文）；老挝语不走中文数字和全角标点 */
    override fun finishMt(out: String) = com.offlinetranslator.app.core.LaoText.out(out)
    override val greeting: String? get() = "ສະບາຍດີ"
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "lo")

    /** 识别主模型：两档主模型 TinyASR（D-001Y），用不了时老挝语 Zipformer。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = if (com.offlinetranslator.app.model.ModelCatalog.tinyBroken) com.offlinetranslator.app.model.ModelCatalog.ASR_LO else com.offlinetranslator.app.model.ModelCatalog.ASR_LO_TINY

    /** 离线朗读：本语言离线朗读模型 */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_LO_MMS

    /** 打字猜语言：本语言自己的字母（Unicode 范围），一看就知道 */
    override val scriptRanges: List<IntRange> = listOf(0x0E80..0x0EFF)

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** 识别结果去掉假名、谚文、汉字（老挝语没下专用模型时用泰语模型，出的是泰文，不能去） */
    override val asrForeignChars get() = com.offlinetranslator.app.lang.shared.ScriptChars.KANA + com.offlinetranslator.app.lang.shared.ScriptChars.HANGUL + com.offlinetranslator.app.lang.shared.ScriptChars.HAN
    /** 识别结果全大写时不改大小写（这种文字不分大小写） */
    override val asrKeepCase get() = true
    /** D-001LO：TinyASR 出的老挝文是拆开写的（ໍາ、ຫນ、ຫມ），先统一成标准写法，词表、数字规则、专名表才对得上 */
    override fun asrRawFix(text: String) = com.offlinetranslator.app.core.LaoText.norm(text)
    /** SenseVoice 不认老挝语，自动模式靠 Whisper；Whisper 一律标成泰语，也常标成高棉语、越南语 */
    override val whisperLid get() = true
    override val whisperNear: Set<String>? get() = setOf("lo", "th", "km", "vi")
}
