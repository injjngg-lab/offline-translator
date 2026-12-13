package com.offlinetranslator.app.core

/**
 * “还没说完就开始朗读”的判断逻辑（纯逻辑，不依赖安卓，单元测试覆盖）。
 *
 * 一句话因为中间停顿被切成两段时：前半段照常识别、翻译，但只要用户还在说（或后半段已经在排队），
 * 译文先不念（“压着”）；后半段识别出来后和前半段合成一句重新翻译，再一起念。
 * 如果后面其实没有话了（只是咳嗽、杂音），安静 [RELEASE_QUIET_MS] 后把压着的译文照常念出来。
 */
object SpeechHold {
    /** 持续安静这么久（没人在说、没有排队的话、没有别的话在处理）就把压着的朗读放行 */
    const val RELEASE_QUIET_MS = 400L

    /**
     * “有人在说”持续超过这个时间却一直没有新的话送来，认为状态卡住了，强制放行。
     * 说话检测最长 25 秒就会切一段，正常情况下到不了这里。
     */
    const val STUCK_HEARING_MS = 30_000L

    /** 一段译文是现在念还是先压着：这句话已经念出去一部分就不再压（否则合并后会重复念） */
    fun shouldHold(alreadySpokeSome: Boolean, userSpeaking: Boolean, laterSegmentQueued: Boolean): Boolean =
        !alreadySpokeSome && (userSpeaking || laterSegmentQueued)

    /** 新识别出的一段能否并进压着的上一句：同一个人说的、听清了、期间没有被打断 */
    fun canMerge(sameSpeaker: Boolean, unclear: Boolean, sameGeneration: Boolean): Boolean =
        sameSpeaker && !unclear && sameGeneration

    /** 合并后的原文超过这个长度就不再合并（一直说个不停时，避免一句越并越长、反复重译） */
    const val MAX_MERGED_CHARS_CJK = 160
    const val MAX_MERGED_CHARS_OTHER = 480

    fun withinMergeLimit(merged: String, lang: Lang): Boolean = merged.length <= when (lang) {
        Lang.ZH, Lang.JA, Lang.KO -> MAX_MERGED_CHARS_CJK
        else -> MAX_MERGED_CHARS_OTHER
    }

    private const val KEEP_END = "？！?!，、,;；:：…—-"
    private const val FULL_STOPS = "。.．｡"

    /** 把被停顿切开的两段原文接成一句：去掉前半段句末的句号，用逗号接上后半段 */
    fun join(first: String, second: String, lang: Lang): String {
        val a = first.trim()
        val b = second.trim()
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val head = a.trimEnd { it in FULL_STOPS || it.isWhitespace() }
        if (head.isEmpty()) return b
        val keep = head.last() in KEEP_END
        return when (lang) {
            Lang.ZH -> head + (if (keep) "" else "，") + b
            Lang.JA -> head + (if (keep) "" else "、") + b
            // 泰语不用逗号，分句之间空一格
            Lang.TH -> "$head $b"
            else -> head + (if (keep) " " else ", ") + b
        }
    }

    enum class Decision { WAIT, RELEASE, STUCK }

    /** 看门狗用：每隔一小会儿喂一次当前状态，告诉调用方压着的朗读该不该放行 */
    class QuietTracker(
        private val quietMs: Long = RELEASE_QUIET_MS,
        private val stuckMs: Long = STUCK_HEARING_MS,
    ) {
        private var quietSince = -1L
        private var hearingSince = -1L

        /**
         * @param hearing 说话检测认为有人正在说
         * @param queued 有已经说完、还没开始处理的话在排队
         * @param otherProcessing 正在处理的是别的话（它处理到一半时会自己决定合并还是放行）
         */
        fun update(nowMs: Long, hearing: Boolean, queued: Boolean, otherProcessing: Boolean): Decision {
            if (queued || otherProcessing) {
                quietSince = -1L
                hearingSince = -1L
                return Decision.WAIT
            }
            if (hearing) {
                quietSince = -1L
                if (hearingSince < 0) hearingSince = nowMs
                return if (nowMs - hearingSince >= stuckMs) Decision.STUCK else Decision.WAIT
            }
            hearingSince = -1L
            if (quietSince < 0) quietSince = nowMs
            return if (nowMs - quietSince >= quietMs) Decision.RELEASE else Decision.WAIT
        }
    }
}
