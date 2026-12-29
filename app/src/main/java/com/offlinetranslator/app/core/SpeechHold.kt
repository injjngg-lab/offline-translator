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
     * 朗读关掉时多等这么久才放行（D-015）：不念就没有“念晚了”的代价，等久一点，停顿两秒内接着说的话还并进同一个气泡、
     * 带着前文一起识别和翻译（原来朗读关掉时根本不并句）。
     */
    const val RELEASE_QUIET_SILENT_MS = 2000L

    /**
     * “有人在说”持续超过这个时间却一直没有新的话送来，认为状态卡住了，强制放行。
     * 说话检测最长 25 秒就会切一段，正常情况下到不了这里。
     */
    const val STUCK_HEARING_MS = 30_000L

    /** 安静满这么久（秒）才算真说完、可以念（原来的统一停顿判断；用户嫌过 0.7 秒“还没说完就开始朗读”） */
    const val SPEAK_QUIET_SECONDS = 1.0f

    /** 停顿判断是 [silence] 秒时，切出来之后还要再安静多少毫秒才满 [SPEAK_QUIET_SECONDS] */
    fun settleMs(silence: Float): Long = ((SPEAK_QUIET_SECONDS - silence).coerceAtLeast(0f) * 1000).toLong()

    /** 一段译文是现在念还是先压着：这句话已经念出去一部分就不再压（否则合并后会重复念） */
    fun shouldHold(alreadySpokeSome: Boolean, userSpeaking: Boolean, laterSegmentQueued: Boolean): Boolean =
        !alreadySpokeSome && (userSpeaking || laterSegmentQueued)

    /** 新识别出的一段能否并进压着的上一句：同一个人说的、听清了、期间没有被打断 */
    fun canMerge(sameSpeaker: Boolean, unclear: Boolean, sameGeneration: Boolean): Boolean =
        sameSpeaker && !unclear && sameGeneration

    /**
     * 新一句开口离上一句说完超过这么久（毫秒）就另起一个气泡（D-012D）。安静时压着的上一句最多等约 3 秒就放行，本来就并不进来；
     * 周围有杂音时说话检测一直以为“还在说”，上一句一直压着，隔十几秒的新一句也会被并进去。
     */
    const val MAX_GAP_MS = 5000L

    /** [heardToMs] = 上一句说完的时刻（0 = 不知道，不拦），[startMs] = 新一句开口的时刻 */
    fun farApart(heardToMs: Long, startMs: Long): Boolean = heardToMs > 0 && startMs - heardToMs > MAX_GAP_MS

    /**
     * 合并后的原文超过这个长度就不再合并（一直说个不停时，避免一句越并越长、反复重译）。
     * D-015 起 App 不再用它拒绝并句：未定稿部分按录音长度定稿（[TurnWindow.MAX_OPEN_SECONDS]），重译的只有未定稿部分。
     */
    const val MAX_MERGED_CHARS_CJK = 160
    const val MAX_MERGED_CHARS_OTHER = 480

    fun withinMergeLimit(merged: String, lang: Lang): Boolean = merged.length <= when (lang) {
        Lang.ZH, Lang.JA, Lang.KO -> MAX_MERGED_CHARS_CJK
        else -> MAX_MERGED_CHARS_OTHER
    }

    private const val KEEP_END = "？！?!，、,;；:：…—-؟،؛"
    private const val FULL_STOPS = "。.．｡।"

    /** 把被停顿切开的两段原文接成一句：去掉前半段句末的句号，用逗号接上后半段 */
    fun join(first: String, second: String, lang: Lang): String {
        val a = first.trim()
        var b = second.trim()
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val head = a.trimEnd { it in FULL_STOPS || it.isWhitespace() }
        if (head.isEmpty()) return b
        // 一口气说太久被说话检测硬切在一个词中间时，前后两块各自把这个词听成一整个词：
        // "manager" + "ger and I…"、"tonight" + "night"。后一块开头那个词正好是前一块最后一个词的后半截，就去掉
        val cut = brokenWordTail(head, b)
        if (cut > 0) {
            b = b.substring(cut).trimStart { it.isWhitespace() || it == ',' || it == '.' }
            if (b.isEmpty()) return a
            return "$head $b"
        }
        val keep = head.last() in KEEP_END
        return when (lang) {
            Lang.ZH -> head + (if (keep) "" else "，") + b
            Lang.JA -> head + (if (keep) "" else "、") + b
            // 泰语、老挝语不用逗号，分句之间空一格
            Lang.TH, Lang.LO -> "$head $b"
            // 阿拉伯语用阿拉伯逗号
            Lang.AR -> head + (if (keep) " " else "، ") + b
            else -> head + (if (keep) " " else ", ") + b
        }
    }

    private val LAST_WORD = Regex("([\\p{L}']+)$")
    private val FIRST_WORD = Regex("^([\\p{L}']+)")

    /**
     * [b] 开头的那个词是不是 [head] 最后一个词的后半截（且比它短、至少 2 个字母）：是就返回要去掉的长度，否则 0。
     * 只看用空格分词的语言（中日韩泰文字里没有词边界，Regex 匹配到的是一长串，长度条件不会成立）。
     */
    internal fun brokenWordTail(head: String, b: String): Int {
        val last = LAST_WORD.find(head)?.value ?: return 0
        val first = FIRST_WORD.find(b)?.value ?: return 0
        if (first.length < 2 || first.length >= last.length || first.length > 12) return 0
        if (first.any { it.code > 0x2FF } || last.any { it.code > 0x2FF }) return 0
        return if (last.endsWith(first, ignoreCase = true)) first.length else 0
    }

    /** 手动结束录音：识别时每块最长这么多秒（识别模型一次听太长会变差） */
    const val MANUAL_CHUNK_SECONDS = 20
    /** 手动结束录音：一轮最多录这么久，到了自动结束 */
    const val MANUAL_MAX_SECONDS = 180

    /**
     * 手动结束录音时，说话检测把一轮录音切成了若干段（去掉了中间的安静）。识别前把相邻的段拼成不超过 [maxSamples] 的几块：
     * 返回每块包含哪几段（下标）。块内各段之间由调用方垫 [gapSamples] 的静音；单独一段就超长的自己成一块。
     */
    fun packSegments(sizes: List<Int>, maxSamples: Int, gapSamples: Int): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        var cur = ArrayList<Int>()
        var curSize = 0
        sizes.forEachIndexed { i, n ->
            if (cur.isNotEmpty() && curSize + gapSamples + n > maxSamples) {
                out += cur
                cur = ArrayList()
                curSize = 0
            }
            curSize += (if (cur.isEmpty()) 0 else gapSamples) + n
            cur.add(i)
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    /** 把各块识别出的文字接成一整段：没听清的块（[unclear] 为 true）跳过；全都没听清就返回第一块，由调用方照“没听清”处理 */
    fun joinRecognized(texts: List<String>, lang: Lang, unclear: (String) -> Boolean): String {
        val good = texts.filterNot(unclear)
        if (good.isEmpty()) return texts.firstOrNull().orEmpty()
        return good.reduce { a, b -> join(a, b, lang) }
    }

    enum class Decision { WAIT, RELEASE, STUCK }

    /** 看门狗用：每隔一小会儿喂一次当前状态，告诉调用方压着的朗读该不该放行 */
    /**
     * 停止收音时交出的最后半句能不能直接当成提前那段（D-002H，R29 提速）：
     * 提前那段是它的前缀（起点相同）、多出来的部分不超过 [maxExtraSamples]（最多就是没满的停顿 + 松手补录），
     * 而且提前切句之后说话检测没再听到说话（[speechSinceEarly] 为 false）——多出来的只是安静。
     * 能就返回提前那段（识别结果就能复用，而且和停顿满了正式切句的结果一致）；不能返回 null，照旧识别整段。
     * 真人录音实测（tests/speech_e2e/ptt_release_bench.py，SenseVoice）：带着这截安静去识别，中文 25%、英语 45% 的句子
     * 结果会变（有好有坏、没有规律），截掉才和原来一模一样。
     */
    fun trimToEarly(samples: FloatArray, early: FloatArray, speechSinceEarly: Boolean, maxExtraSamples: Int): FloatArray? {
        if (speechSinceEarly || early.isEmpty()) return null
        val extra = samples.size - early.size
        if (extra <= 0 || extra > maxExtraSamples) return null
        for (i in early.indices) if (samples[i] != early[i]) return null
        return early
    }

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

    /**
     * 手动结束方式：按段与段之间的停顿把一轮录音拆成几句。
     * pauses[i] 是第 i 段之前停了几秒（第一段为 0）；停顿达到 splitAt 秒就另起一句。返回每句包含的段下标。
     */
    fun splitTurns(pauses: List<Float>, splitAt: Float): List<List<Int>> {
        val out = ArrayList<MutableList<Int>>()
        pauses.forEachIndexed { i, p ->
            if (out.isEmpty() || p >= splitAt) out.add(mutableListOf(i)) else out.last().add(i)
        }
        return out
    }
}
