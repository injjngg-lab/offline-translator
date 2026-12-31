package com.offlinetranslator.app.tts

/**
 * 朗读声音跟着“我的性别”（排查清单 M7，用户 12-27 “可以做”）。
 *
 * 只管念给对方听的那一边（我说的话译成对方语言后念出来，相当于替我说话）：设置里填了男就用男声、女就用女声，
 * 没填（默认）保持原来的声音。念给我听的（对方的话译成我的语言）不变。
 * Supertonic 3（英日韩越印地马来阿拉伯）的 voice.bin 有 10 个音色：0–4 女声（F1–F5，基频中位 167–225 Hz），
 * 5–9 男声（M1–M5，87–136 Hz）；原来固定用 0（F1）。男声挑 9（M5）：英日韩越各 40 句先比 5 个男声，M5 最稳；
 * 再各 80 句复核，数字全对 英 94/日 80/韩 92/越 89%，女声 F1 是 96/80/94/89%，整句错不比女声高（M1 日语只有 48%）。
 * 记录见 test-records/tts-numbers/。
 * 英语 nano-edge、越南语 VietTiny、泰语 MakHam/Vachana（D-002R 换的新模型）各有自己的男女声，见下面三个函数。
 * 中文小雅、老挝 MMS 只有一个音色，系统朗读拿不到可靠的男女信息，这几种照旧。
 */
object TtsVoice {
    const val SUPERTONIC_DEFAULT = 0   // F1，原来的声音
    const val SUPERTONIC_FEMALE = 0    // F1
    const val SUPERTONIC_MALE = 9      // M5：5 个男声里回听最稳（见上）

    /** gender：""（没填）/ "m" / "f"，和设置里“我的性别”同一套取值 */
    fun supertonicSid(gender: String): Int = when (gender) {
        "m" -> SUPERTONIC_MALE
        "f" -> SUPERTONIC_FEMALE
        else -> SUPERTONIC_DEFAULT
    }

    /** 英语 nano-edge（D-002R）：没填或女 → af_heart（原来的声音）；男 → am_michael（200 句回听 2.3%，三个男声里最稳） */
    fun nanoEdgeVoice(gender: String): String = if (gender == "m") NanoEdgeVoice.MALE_VOICE else NanoEdgeVoice.DEFAULT_VOICE

    /** 越南语 VietTiny（D-002R）：没填或男 → hai_dang（盲听时选的声音）；女 → ngoc_huyen（200 句回听 7.3%） */
    fun vietTinyVoice(gender: String): String = if (gender == "f") VietTinyVoice.FEMALE_VOICE else VietTinyVoice.DEFAULT_VOICE

    /** 泰语（D-002R）：只有填了男、并且下载了可选的男声包（Vachana）才换男声；其余都是 MakHam 女声 */
    fun thaiUsesMale(gender: String, maleInstalled: Boolean): Boolean = gender == "m" && maleInstalled

    /** 念 [lang] 这种语言时用谁的性别：不是我的语言（念给对方听）→ 我的性别；是我的语言 → 不跟（""） */
    fun genderFor(lang: String, myLang: String, myGender: String): String = if (lang != myLang) myGender else ""

    /**
     * 加上设置“朗读声音”（12-31）：念给对方听的 [outChoice]（"" = 跟我的性别）、念给我听的 [inChoice]（"" = 原来的声音），
     * 选了女/男就用选的。
     */
    fun genderFor(lang: String, myLang: String, myGender: String, outChoice: String, inChoice: String): String =
        if (lang != myLang) outChoice.ifEmpty { myGender } else inChoice
}
