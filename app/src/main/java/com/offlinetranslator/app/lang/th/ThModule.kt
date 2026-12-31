package com.offlinetranslator.app.lang.th

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.tts.NumberSpoken

/**
 * 泰语这一块：只属于泰语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的泰语分支见 docs/lang/coupling-baseline.json。
 */
object ThModule : LangModule {
    override val lang = Lang.TH

    /** 译文补句末标点（EndPunct） */
    override fun endMark(kind: Char): String? = null
    override val ui = TH_UI
    override val pauseSeconds get() = 0.6f
    override val softEdge get() = true
    override val noSpaces get() = true
    override val charsPerUnit: Int? get() = 1
    /** D-002T：ห้าม（不许）、มิได้（没有，较正式）、เปล่า（没有 / 句尾“是不是”）丢了意思也反；TurnWindowTest 里两条泰语用例管着 */
    override val atomicNegation: String? get() = "ไม่|อย่า|ห้าม|มิได้|เปล่า"
    override val negation: Regex? = Regex("ไม่|อย่า|ห้าม|มิได้|เปล่า")
    override val greeting: String? get() = "สวัสดี"
    override fun ttsText(text: String) = NumberSpoken.verbalize(text, "th")

    /** 识别主模型：两档都用泰语 Zipformer。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = com.offlinetranslator.app.model.ModelCatalog.ASR_TH

    /** 离线朗读：MakHam（D-002R）；没下载或加载失败时退回系统朗读或可选的 MMS 泰语（见 Speaker） */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_TH

    /** 打字猜语言：本语言自己的字母（Unicode 范围），一看就知道 */
    override val scriptRanges: List<IntRange> = listOf(0x0E00..0x0E7F)

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** 识别结果去掉假名、谚文、汉字（泰文、老挝文都留：老挝语没下专用模型时用泰语模型） */
    override val asrForeignChars get() = com.offlinetranslator.app.lang.shared.ScriptChars.KANA + com.offlinetranslator.app.lang.shared.ScriptChars.HANGUL + com.offlinetranslator.app.lang.shared.ScriptChars.HAN
    /** 识别结果全大写时不改大小写（这种文字不分大小写） */
    override val asrKeepCase get() = true
    /** SenseVoice 常把泰语标成粤语/中文：和中英日韩配对时要 Whisper 复核（真人录音 60% 被当成中文） */
    override val whisperAssist get() = true
}
