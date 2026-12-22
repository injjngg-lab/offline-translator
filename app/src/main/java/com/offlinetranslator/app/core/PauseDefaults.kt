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

    fun secondsFor(lang: Lang): Float = when (lang) {
        Lang.ZH, Lang.EN -> 0.8f
        Lang.KO -> 0.7f
        Lang.JA, Lang.VI, Lang.TH, Lang.LO -> 0.6f
        else -> FALLBACK
    }

    /** 这一轮可能说好几种语言（自动判断说话方）时取最长的，免得把停顿长的那种切碎 */
    fun secondsFor(langs: Collection<Lang>): Float = langs.maxOfOrNull { secondsFor(it) } ?: FALLBACK
}
