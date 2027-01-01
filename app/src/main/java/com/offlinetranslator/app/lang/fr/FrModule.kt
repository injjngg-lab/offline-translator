package com.offlinetranslator.app.lang.fr

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 法语这一块：只属于法语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 */
object FrModule : LangModule {
    override val lang = Lang.FR
    override val ui = FR_UI
    /** 数字先写成法语词再念（钟点、价格、小数、百分比），见 [FrSpoken] */
    override fun ttsText(text: String) = FrSpoken.verbalize(text)

    /**
     * 识别两档都用 Cohere 2.0 Nano（D-001FD 同卷比：法语朗读 500 句（FLEURS + Common Voice）词错 6.6% 对 6.9%、视频口语 250 句 28.8% 对 31.4%；法语专用 LinTO / NVIDIA 法语 FastConformer / 法语电视版 Parakeet 朗读集 9.3～10.0%，都不如它）。
     * 包和英语、韩语、西葡共用同一份（[ModelCatalog.ASR_KO_COHERE_NANO]），选了几种语言也只下一次。
     */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_KO_COHERE_NANO
    override val cohereLang = "fr"

    /** Nano 给不出每个词的时刻，边说边出草稿和按意思切段另用 Parakeet v3（比法语专用小模型准，和葡语共用） */
    override fun draftAsrPack() = ModelCatalog.ASR_PARAKEET_V3

    /** 自动模式 Whisper 判语种只听开头 6 秒：中文/本语言各 600 段判对率不变（99.7%+ / 98.7%+），每段省约 50 毫秒 */
    override val lidHeadSeconds = 6f

    /** 离线朗读：Supertonic 3 多语朗读（几种语言共用一份） */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_SUPERTONIC

    /** 打字猜语言（core/TextLang）：法语常用小词（几种语言共有的词两边都算、互相抵掉） */
    override val guessWords: Set<String> = setOf(
        "le", "la", "les", "un", "une", "et", "est", "je", "tu", "vous", "nous", "il", "elle", "merci", "bonjour",
        "plaît", "où", "comment", "combien", "veux", "voudrais", "peux", "pouvez", "avez", "très", "mais", "avec", "pour",
        "du", "des", "mon", "ma", "ne", "pas", "oui", "non", "aussi", "ici", "ce", "ça", "au", "revoir", "monsieur",
        "madame", "que", "qui", "dans", "sur", "en",
    )
    /** 只有法语才用的字母（有就 +2） */
    override val guessMarks: Regex? = Regex("[œŒùÙèÈëËîÎïÏ]")
    /** 法语的省音写法（l'hôtel、j'ai、c'est、qu'est-ce、d'accord），每个这样的词 +1 */
    override val guessWordPattern: Regex? = Regex("^(?:[ljcdnmts]|qu)'\\p{L}")
    /** â ê ô：越南语、法语、葡萄牙语都用（另两种没有别的迹象时算越南语，见 TextLang） */
    override val guessSharedMarks: Regex? = Regex("[âêôÂÊÔ]")

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** SenseVoice 不认，自动模式靠 Whisper；标成这些近亲语种也算是这种语言说的 */
    override val whisperLid get() = true
    override val whisperNear: Set<String>? get() = setOf("fr", "oc", "br", "ht", "ca")
}
