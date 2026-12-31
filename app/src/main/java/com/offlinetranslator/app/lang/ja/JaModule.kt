package com.offlinetranslator.app.lang.ja

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 日语这一块：只属于日语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的日语分支见 docs/lang/coupling-baseline.json。
 */
object JaModule : LangModule {
    override val lang = Lang.JA

    /** 译文补句末标点（EndPunct） */
    override fun endMark(kind: Char): String? = when (kind) { '?' -> "？"; '!' -> "！"; else -> "。" }
    override val ui = JA_UI
    override val pauseSeconds get() = 0.6f
    override val openSeconds get() = com.offlinetranslator.app.core.TurnWindow.SHORT_OPEN_SECONDS   // D-001JP 等：短窗量过更好
    override val noSpaces get() = true
    override val joinWithoutSpace get() = true
    override val charsPerUnit: Int? get() = 1
    override val atomicNegation: String? get() = "ません|なかっ|ない"
    override val negation: Regex? = Regex("ません|なかっ|ない")
    override fun formalityNote(formality: String) = when (formality) {
        "polite" -> "，使用敬体（です/ます）"
        "casual" -> "，使用简体（普通体，不用です/ます）"
        else -> ""
    }
    override val greeting: String? get() = "こんにちは"
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "ja")

    /** 识别主模型：两档都用 HAAS 日语。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = com.offlinetranslator.app.model.ModelCatalog.ASR_JA_HAAS15

    /** 离线朗读：Supertonic 3 多语朗读（几种语言共用一份） */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_SUPERTONIC

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** SenseVoice 固定按日语认 */
    override val senseVoiceLang: String? get() = "ja"
    /** 识别结果去掉谚文、泰文、老挝文（汉字、假名留着） */
    override val asrForeignChars get() = com.offlinetranslator.app.lang.shared.ScriptChars.HANGUL + com.offlinetranslator.app.lang.shared.ScriptChars.THAI + com.offlinetranslator.app.lang.shared.ScriptChars.LAO
    private const val JA_CHARS = "\\u3040-\\u30ff\\u3400-\\u4dbf\\u4e00-\\u9fff\\uff66-\\uff9f々、。？！0-9"
    private val JA_INNER_SPACE = Regex("(?<=[$JA_CHARS])\\s+(?=[$JA_CHARS])")
    private val JA_LONE_LOWER = Regex("(?<![A-Za-z])[a-z](?![A-Za-z])")
    /**
     * SenseVoice 的日语结果常在词与词之间夹空格（「嘘、そんな した よ」）：日文字符之间的空格去掉，英文单词之间的保留；
     * 12-22 真机：HAAS 把单个英文字母（罩杯、代号）出成小写「私のdから」「gは2つ」→ 孤立的单个小写字母改大写
     */
    override fun asrTidy(text: String) = JA_LONE_LOWER.replace(JA_INNER_SPACE.replace(text, "")) { it.value.uppercase() }
    /** 识别结果全大写时不改大小写（这种文字不分大小写） */
    override val asrKeepCase get() = true
}
