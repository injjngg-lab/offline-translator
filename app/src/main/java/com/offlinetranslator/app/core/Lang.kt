package com.offlinetranslator.app.core

import com.offlinetranslator.app.lang.Langs
import java.util.Locale

/** 支持的二十二种语言（2026-12-13 新增老挝语、印地语、马来语；12-20 新增阿拉伯语；12-26 新增俄语；12-29 新增西班牙语、葡萄牙语、法语、德语、印尼语、菲律宾语；12-30 新增土耳其语、意大利语、波斯语、孟加拉语、乌尔都语）。chineseName/englishName 用于拼翻译提示词，nativeName 显示给对方看。 */
enum class Lang(
    val code: String,
    /** 中文名（旧字段，界面显示请用 [label]，会随界面语言变） */
    val zhLabel: String,
    val chineseName: String,
    val englishName: String,
    val nativeName: String,
    val locale: Locale,
) {
    ZH("zh", "中文", "中文", "Chinese", "中文", Locale.SIMPLIFIED_CHINESE),
    EN("en", "英语", "英语", "English", "English", Locale.US),
    JA("ja", "日语", "日语", "Japanese", "日本語", Locale.JAPAN),
    VI("vi", "越南语", "越南语", "Vietnamese", "Tiếng Việt", Locale("vi", "VN")),
    TH("th", "泰语", "泰语", "Thai", "ภาษาไทย", Locale("th", "TH")),
    KO("ko", "韩语", "韩语", "Korean", "한국어", Locale.KOREA),
    LO("lo", "老挝语", "老挝语", "Lao", "ພາສາລາວ", Locale("lo", "LA")),
    HI("hi", "印地语", "印地语", "Hindi", "हिन्दी", Locale("hi", "IN")),
    MS("ms", "马来语", "马来语", "Malay", "Bahasa Melayu", Locale("ms", "MY")),
    AR("ar", "阿拉伯语", "阿拉伯语", "Arabic", "العربية", Locale("ar")),
    RU("ru", "俄语", "俄语", "Russian", "Русский", Locale("ru", "RU")),
    ES("es", "西班牙语", "西班牙语", "Spanish", "Español", Locale("es", "ES")),
    PT("pt", "葡萄牙语", "葡萄牙语", "Portuguese", "Português", Locale("pt", "BR")),
    FR("fr", "法语", "法语", "French", "Français", Locale.FRANCE),
    DE("de", "德语", "德语", "German", "Deutsch", Locale.GERMANY),
    ID("id", "印尼语", "印尼语", "Indonesian", "Bahasa Indonesia", Locale("id", "ID")),
    TL("tl", "菲律宾语", "菲律宾语", "Filipino", "Filipino", Locale("fil", "PH")),
    // 12-30 第一拨扩充语言（用户：“按照主流程度”继续扩充；排在前面十七种之后，低优先）
    TR("tr", "土耳其语", "土耳其语", "Turkish", "Türkçe", Locale("tr", "TR")),
    IT("it", "意大利语", "意大利语", "Italian", "Italiano", Locale.ITALY),
    FA("fa", "波斯语", "波斯语", "Persian", "فارسی", Locale("fa", "IR")),
    BN("bn", "孟加拉语", "孟加拉语", "Bengali", "বাংলা", Locale("bn", "BD")),
    UR("ur", "乌尔都语", "乌尔都语", "Urdu", "اردو", Locale("ur", "PK"));

    /** 界面上显示的语言名，按界面语言写（R57） */
    val label: String get() = com.offlinetranslator.app.i18n.L10n.langName(this)

    // 下面这些给对方看的文字现在由各语言模块提供（lang/<代码>/XxUi.kt），新加语言不用再改这里

    /** 文字从右往左写（阿拉伯语）：对方半屏和气泡按右到左排版、右对齐 */
    val rtl: Boolean get() = Langs.of(this).rtl

    /** 对方看的“请说话”提示，用对方自己的语言 */
    val tapToSpeak: String get() = Langs.of(this).ui.tapToSpeak

    val listening: String get() = Langs.of(this).ui.listening

    /** 手动结束录音方式下，正在录音时的提示 */
    val tapToFinish: String get() = Langs.of(this).ui.tapToFinish

    /** 同上，窄按钮用的短版 */
    val tapToFinishShort: String get() = Langs.of(this).ui.tapToFinishShort

    /** 自动模式下未开始时的提示 */
    val tapToStartAuto: String get() = Langs.of(this).ui.tapToStartAuto

    val speakingLabel: String get() = Langs.of(this).ui.speakingLabel

    /** 朗读中按钮上方的提示：点一下就停掉朗读、直接开始说（面对面模式对方半屏用对方语言） */
    val speakingInterrupt: String get() = Langs.of(this).ui.speakingInterrupt

    /** 同上，窄按钮用的短版 */
    val speakingInterruptShort: String get() = Langs.of(this).ui.speakingInterruptShort

    /** 空白对话区的说明（轮流模式） */
    val emptyHintManual: String get() = Langs.of(this).ui.emptyHintManual

    /** 按住说话（R54）：按钮待命时的提示，用对方自己的语言 */
    val holdToSpeak: String get() = Langs.of(this).ui.holdToSpeak

    /** 按住说话进行中：松开就结束、翻译 */
    val releaseToFinish: String get() = Langs.of(this).ui.releaseToFinish

    /** 空白对话区的说明（自动模式） */
    val emptyHintAuto: String get() = Langs.of(this).ui.emptyHintAuto

    /** 面对面模式时，在自己这半屏说明上半屏为什么是倒的 */
    val flipNote: String get() = Langs.of(this).ui.flipNote

    /** 没听清时卡片内的温和提示（用该半屏语言） */
    val unclearHint: String get() = Langs.of(this).ui.unclearHint

    /** 识别或翻译出错时卡片内的温和提示（不出现技术报错） */
    val failedHint: String get() = Langs.of(this).ui.failedHint

    /** 全屏大字卡片上的按钮，用阅读者的语言 */
    val replayLabel: String get() = Langs.of(this).ui.replayLabel

    val copyLabel: String get() = Langs.of(this).ui.copyLabel

    val copiedLabel: String get() = Langs.of(this).ui.copiedLabel

    val closeLabel: String get() = Langs.of(this).ui.closeLabel

    /** 全屏卡片底部的小提示 */
    val tapToReplayHint: String get() = Langs.of(this).ui.tapToReplayHint

    companion object {
        fun fromCode(code: String?): Lang? = entries.firstOrNull { it.code == code } ?: when (code) {
            // 安卓/Java 的 Locale 有时给旧代码：印尼语 in、菲律宾语 fil
            "in" -> ID
            "fil" -> TL
            else -> null
        }
    }
}

enum class Side { ME, PARTNER }
