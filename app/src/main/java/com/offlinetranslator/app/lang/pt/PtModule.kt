package com.offlinetranslator.app.lang.pt

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 葡萄牙语这一块：只属于葡萄牙语的参数和规则写这里（结构约定见 docs/lang/README.md）。
 */
object PtModule : LangModule {
    override val lang = Lang.PT
    override val ui = PT_UI

    /** 朗读前数字写成词（D-001SP：Supertonic 直接念数字句回听错三成，写成词后约 4%） */
    override fun ttsText(text: String) = PtSpoken.verbalize(text)

    /**
     * 识别两档都用 Cohere 2.0 Nano（D-001SP 同卷比 Parakeet v3 和葡萄牙语专用模型，葡语日常口语（巴西口述访谈）15.7% 对 19.7%、视频口语 19.6% 对 22.2%，速度相当）。
     * 包和英语、韩语共用同一份（[ModelCatalog.ASR_KO_COHERE_NANO]），选了几种语言也只下一次。
     */
    override fun asrPack(tier: QualityTier) = ModelCatalog.ASR_KO_COHERE_NANO
    override val cohereLang = "pt"

    /** Nano 给不出每个词的时刻，边说边出草稿和按意思切段另用快模型：葡语没有更快又不差的：FastConformer 日常口语 24.4% 对 Parakeet v3 19.7%，所以用和法德共用的 Parakeet v3 */
    override fun draftAsrPack() = ModelCatalog.ASR_PARAKEET_V3

    /** 离线朗读：Supertonic 3 多语朗读（几种语言共用一份） */
    override fun ttsPack() = com.offlinetranslator.app.model.ModelCatalog.TTS_SUPERTONIC

    /** 打字猜语言（core/TextLang）：葡萄牙语常用小词（几种语言共有的词两边都算、互相抵掉） */
    override val guessWords: Set<String> = setOf(
        "o", "os", "as", "uma", "um", "e", "é", "está", "estou", "você", "obrigado", "obrigada", "por", "favor", "olá",
        "onde", "como", "quanto", "quero", "posso", "tenho", "muito", "mas", "com", "para", "do", "da", "meu", "minha",
        "eu", "não", "sim", "também", "aqui", "isso", "isto", "bom", "dia", "até", "tudo", "bem", "em", "na", "que",
    )
    /** 只有葡萄牙语才用的字母（有就 +2） */
    override val guessMarks: Regex? = Regex("[ãõÃÕ]")
    /** â ê ô：越南语、法语、葡萄牙语都用（另两种没有别的迹象时算越南语，见 TextLang） */
    override val guessSharedMarks: Regex? = Regex("[âêôÂÊÔ]")

    // ── 识别（第三批解耦，从 SpeechRecognizer / ModelCatalog 搬来） ──
    /** SenseVoice 不认，自动模式靠 Whisper；标成这些近亲语种也算是这种语言说的 */
    override val whisperLid get() = true
    override val whisperNear: Set<String>? get() = setOf("pt", "gl", "es", "it")
}
