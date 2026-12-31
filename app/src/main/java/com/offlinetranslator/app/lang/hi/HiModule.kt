package com.offlinetranslator.app.lang.hi

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.lang.LangModule

/**
 * 印地语这一块：只属于印地语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 * 还在公共代码里、没搬过来的印地语分支见 docs/lang/coupling-baseline.json。
 */
object HiModule : LangModule {
    override val lang = Lang.HI

    /** 译文补句末标点（EndPunct） */
    override fun endMark(kind: Char): String? = if (kind == '.') "।" else kind.toString()
    override val ui = HI_UI

    /** D-001HM：नहीं/नही/मत；句尾反问的 ना 不算否定 */
    override val negation = Regex("(?<![\\p{L}\\p{M}])(?:नहीं|नही|मत)(?![\\p{L}\\p{M}])")

    /** D-001HM：IndicConformer 字表里没有阿拉伯字母，草稿一律放开；只有识别结果真出现阿拉伯字母（乌尔都文）时才等正式那路 */
    override fun holdDraft(text: String) = SpeechRecognizer.hasArabicScript(text)

    /** 数字先写成印地语数词（D-001MC：原样给 Supertonic 时数字念成听不懂的音，40 句只对 6 句） */
    override fun ttsText(text: String) = HiSpoken.verbalize(text)

    /** 识别主模型：两档同一个印地语模型。模型包只在 ModelCatalog 定义一次，这里只引用 */
    override fun asrPack(tier: com.offlinetranslator.app.core.QualityTier) = com.offlinetranslator.app.model.ModelCatalog.ASR_HI

    /** 离线朗读：Supertonic 3 多语朗读（几种语言共用一份） */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_SUPERTONIC

    /** 打字猜语言：本语言自己的字母（Unicode 范围），一看就知道 */
    override val scriptRanges: List<IntRange> = listOf(0x0900..0x097F)

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** 识别结果全大写时不改大小写 */
    override val asrKeepCase get() = true
    /** SenseVoice 不认印地语，自动模式靠 Whisper；Whisper 偶尔标成乌尔都语 */
    override val whisperLid get() = true
    override val whisperNear: Set<String>? get() = setOf("hi", "ur")
}
