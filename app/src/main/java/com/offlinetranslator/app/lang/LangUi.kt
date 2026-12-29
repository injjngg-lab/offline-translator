package com.offlinetranslator.app.lang

/**
 * 给对方看的按钮、提示文字，用这种语言本身写（面对面模式对方半屏、全屏大字卡片用）。
 * 每个语言模块（[LangModule.ui]）各写一份，新加语言只在自己的模块里填，不再改 core/Lang.kt。
 * 自己这一侧的界面文字走 tr()/assets/i18n，不在这里。
 */
data class LangUi(
    /** 对方看的“请说话”提示，用对方自己的语言 */
    val tapToSpeak: String,
    val listening: String,
    /** 手动结束录音方式下，正在录音时的提示 */
    val tapToFinish: String,
    /** 同上，窄按钮用的短版 */
    val tapToFinishShort: String,
    /** 自动模式下未开始时的提示 */
    val tapToStartAuto: String,
    val speakingLabel: String,
    /** 朗读中按钮上方的提示：点一下就停掉朗读、直接开始说（面对面模式对方半屏用对方语言） */
    val speakingInterrupt: String,
    /** 同上，窄按钮用的短版 */
    val speakingInterruptShort: String,
    /** 空白对话区的说明（轮流模式） */
    val emptyHintManual: String,
    /** 按住说话（R54）：按钮待命时的提示，用对方自己的语言 */
    val holdToSpeak: String,
    /** 按住说话进行中：松开就结束、翻译 */
    val releaseToFinish: String,
    /** 空白对话区的说明（自动模式） */
    val emptyHintAuto: String,
    /** 面对面模式时，在自己这半屏说明上半屏为什么是倒的 */
    val flipNote: String,
    /** 没听清时卡片内的温和提示（用该半屏语言） */
    val unclearHint: String,
    /** 识别或翻译出错时卡片内的温和提示（不出现技术报错） */
    val failedHint: String,
    /** 全屏大字卡片上的按钮，用阅读者的语言 */
    val replayLabel: String,
    val copyLabel: String,
    val copiedLabel: String,
    val closeLabel: String,
    /** 全屏卡片底部的小提示 */
    val tapToReplayHint: String,
)
