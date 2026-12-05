package com.offlinetranslator.app.core

import java.util.Locale

/** 支持的五种语言。chineseName/englishName 用于拼翻译提示词，nativeName 显示给对方看。 */
enum class Lang(
    val code: String,
    val label: String,
    val chineseName: String,
    val englishName: String,
    val nativeName: String,
    val locale: Locale,
) {
    ZH("zh", "中文", "中文", "Chinese", "中文", Locale.SIMPLIFIED_CHINESE),
    EN("en", "英语", "英语", "English", "English", Locale.US),
    JA("ja", "日语", "日语", "Japanese", "日本語", Locale.JAPAN),
    VI("vi", "越南语", "越南语", "Vietnamese", "Tiếng Việt", Locale("vi", "VN")),
    TH("th", "泰语", "泰语", "Thai", "ภาษาไทย", Locale("th", "TH"));

    /** 对方看的“请说话”提示，用对方自己的语言 */
    val tapToSpeak: String
        get() = when (this) {
            ZH -> "点击说话"
            EN -> "Tap to speak"
            JA -> "タップして話す"
            VI -> "Nhấn để nói"
            TH -> "แตะเพื่อพูด"
        }

    val listening: String
        get() = when (this) {
            ZH -> "正在听…"
            EN -> "Listening…"
            JA -> "聞いています…"
            VI -> "Đang nghe…"
            TH -> "กำลังฟัง…"
        }

    companion object {
        fun fromCode(code: String?): Lang? = entries.firstOrNull { it.code == code }
    }
}

enum class Side { ME, PARTNER }
