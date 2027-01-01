package com.offlinetranslator.app.core

/**
 * “停顿多久算说完”的默认值，按说话的语言定（R67，用户 12-22：“默认选择对应语言调成母语者通常停顿时间，不要默认一秒”）。
 *
 * 定法：用各语言真人连续说话的录音、App 同款说话检测量句内停顿（tests/speech_e2e/pause_bench.py，
 * 报告 tests/speech_e2e/reports/pause-d019.md），取“约七成停顿比它短”的那个值，收在 0.6～0.8 秒之间。
 * 剩下三成更长的停顿（想词、换话题）没有哪个值能全避开（1.0 秒也有两成多），靠并句兜住：
 * 接着说的话并回同一个气泡、带前文重译；朗读仍等安静满 1 秒（[SpeechHold.SPEAK_QUIET_SECONDS]），不会没说完就念。
 */
object PauseDefaults {
    /** 没量过的语言用它（和普通话、英语一样取上限，偏稳） */
    const val FALLBACK = 0.8f

    /** 各语言的值写在自己的模块里（[com.offlinetranslator.app.lang.LangModule.pauseSeconds]），没写的用 [FALLBACK] */
    fun secondsFor(lang: Lang): Float = com.offlinetranslator.app.lang.Langs.of(lang).pauseSeconds

    /** 这一轮可能说好几种语言（自动判断说话方）时取最长的，免得把停顿长的那种切碎 */
    fun secondsFor(langs: Collection<Lang>): Float = langs.maxOfOrNull { secondsFor(it) } ?: FALLBACK

    /** 提前那路（草稿停拍、提前识别翻译、长段先切）最短等的停顿 */
    const val EARLY_SECONDS = 0.5f
    /** 说英语时等 0.6 秒（用户 12-23 定：“英语0.6，其他的0.5”；英语母语者句中停顿中位数 0.59 秒，0.5 秒时一半以上还没说完） */
    const val EARLY_SECONDS_EN = 0.6f

    /** 提前那路等多长的停顿：比正式停顿 [silence] 短 [lead] 秒，但不短于上面的下限；正式停顿不比下限长时不提前（返回 0） */
    fun earlyPause(silence: Float, english: Boolean, lead: Float = 0.5f): Float {
        val floor = if (english) EARLY_SECONDS_EN else EARLY_SECONDS
        return if (silence <= floor) 0f else (silence - lead).coerceAtLeast(floor)
    }
}
