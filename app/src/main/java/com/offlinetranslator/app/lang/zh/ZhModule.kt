package com.offlinetranslator.app.lang.zh

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 中文（普通话）这一块：只属于中文（普通话）的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的中文（普通话）分支见 docs/lang/coupling-baseline.json。
 */
object ZhModule : LangModule {
    override val lang = Lang.ZH

    /** 译文补句末标点（EndPunct） */
    override fun endMark(kind: Char): String? = when (kind) { '?' -> "？"; '!' -> "！"; else -> "。" }
    override val ui = ZH_UI
    override val pauseSeconds get() = 0.8f
    override val openSeconds get() = com.offlinetranslator.app.core.TurnWindow.SHORT_OPEN_SECONDS   // D-001JP 等：短窗量过更好
    override val noSpaces get() = true
    override val joinWithoutSpace get() = true
    override val charsPerUnit: Int? get() = 1
    override val negation: Regex? = Regex("[不没別别未]")
    override val greeting: String? get() = "你好"
    override fun beforeMt(text: String) = com.offlinetranslator.app.asr.ZhDisfluency.clean(text)
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "zh")

    /** 识别主模型：高质量档普通话也全程用小米（用户 12-28 同意：吵时 Qwen3-ASR 慢 12～16 倍，同一批 7797 句却不更准，云端运行 51983133472）。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = com.offlinetranslator.app.model.ModelCatalog.ASR_ZH_XM

    /** 离线朗读：中文 Piper 小雅，没下载或加载失败时退回系统朗读 */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_ZH

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** SenseVoice 固定按中文认 */
    override val senseVoiceLang: String? get() = "zh"
    /** 识别结果去掉假名、谚文、泰文、老挝文（汉字留着） */
    override val asrForeignChars get() = com.offlinetranslator.app.lang.shared.ScriptChars.KANA + com.offlinetranslator.app.lang.shared.ScriptChars.HANGUL + com.offlinetranslator.app.lang.shared.ScriptChars.THAI + com.offlinetranslator.app.lang.shared.ScriptChars.LAO
    /** Qwen3-ASR 没听出话时漏出的提示词残片要去掉 */
    override val asrPromptEcho get() = true
    /** 识别结果全大写时不改大小写（这种文字不分大小写） */
    override val asrKeepCase get() = true
}
