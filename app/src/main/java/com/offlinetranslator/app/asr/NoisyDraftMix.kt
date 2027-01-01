package com.offlinetranslator.app.asr

/**
 * 吵的时候英语屏幕草稿怎么出（用户 12-28 同意的发热方案 A，D-009S）：
 * 以前吵时每 0.5 秒用 Cohere Nano 从段首重认一遍（b70b46e 真机 507 秒开麦里草稿识别占 270 秒），
 * 同一截录音切段那边本来就每拍用小模型（VoxNexus）认一遍。现在：
 *  - 屏幕上的字每拍照出，用小模型那份（切段刚认过，等于不花钱）；
 *  - Nano 只在小模型认出一个说完的小半句（多了一个句中/句末标点）时、或离上次核对已多了 [CHECK_SAMPLES]（1.2 秒，用户 12-30 由 1.5 秒改）录音时认一次，
 *    核过的这截换成 Nano 的字；之后小模型新出的尾巴按词对齐接在后面（[compose]）；
 *    小模型新尾巴的最后一个词先不显示（最常被改，少跳）；
 *  - 草稿译文只翻 Nano 核过的那截（[verified]），不拿小模型的错词去翻。
 * 纯逻辑，不碰模型：调用方（SpeechRecognizer）负责认，单元测试 NoisyDraftMixTest。
 */
class NoisyDraftMix {
    /** 这一段开头的一小截录音：段首变了就是新的一段，状态清零 */
    private var head: FloatArray? = null
    /** 上次 Nano 核对时：录音多长、Nano 认出的字、小模型当时认出的字、小模型当时有几个断句标点 */
    private var checkedAt = -1
    private var nanoText = ""
    private var vnxAtCheck = ""
    private var breaksAtCheck = 0

    /** Nano 核过的那截（草稿译文只翻这截）；这一段还没核过是空 */
    val verified: String get() = nanoText

    /** 新的一拍：[samples] 是这段从头到现在的录音。段首和上一拍不同就当成新的一段 */
    fun begin(samples: FloatArray) {
        val h = head
        val n = minOf(HEAD, samples.size)
        val same = h != null && samples.size >= h.size && (0 until h.size).all { h[it] == samples[it] }
        if (!same || samples.size < checkedAt) {
            head = samples.copyOf(n)
            checkedAt = -1
            nanoText = ""
            vnxAtCheck = ""
            breaksAtCheck = 0
        } else if (h.size < n) head = samples.copyOf(n)
    }

    /** 这一拍要不要让 Nano 核一遍：小模型多认出一个说完的小半句，或者离上次核对多了 1.2 秒录音（第一次从段首算） */
    fun shouldCheck(samples: FloatArray, vnx: String): Boolean {
        if (words(vnx).isEmpty()) return false
        val since = samples.size - maxOf(checkedAt, 0)
        if (since >= CHECK_SAMPLES) return true
        return breaks(vnx) > breaksAtCheck
    }

    /** Nano 核完了：记下这次的结果 */
    fun checked(samples: FloatArray, nano: String, vnx: String) {
        checkedAt = samples.size
        nanoText = nano.trim()
        vnxAtCheck = vnx.trim()
        breaksAtCheck = breaks(vnx)
    }

    /**
     * 屏幕上显示的草稿：Nano 核过的字 + 小模型在那之后新认出的尾巴；还没核过就是小模型的字。
     * 刚说出口的最后一个词先不显示（下一拍或 Nano 核对时自然出来），它最常被改（D-016D，数字见交付记录）。
     */
    fun compose(vnx: String): String {
        val now = words(vnx)
        if (checkedAt < 0) return (if (now.size > 1) now.dropLast(1) else now).joinToString(" ")
        val nano = words(nanoText)
        val rest = rest(nano, now, words(vnxAtCheck)).dropLast(1).let { it.drop(repeated(nano, it)) }
        return if (rest.isEmpty()) settled(nanoText) else (nano + rest).joinToString(" ")
    }

    companion object {
        /** 最多隔多久核一次（采样数，16 kHz） */
        const val CHECK_SAMPLES = 16000 * 6 / 5  // 1.2 秒（用户 12-30“吵的时候 nano 1.2秒核对一次”）
        private const val HEAD = 1600
        /** 小模型和 Nano 对上的地方离 Nano 末尾最多隔几个词还算可信 */
        private const val NEAR = 2
        /** 小半句结束的标点（小模型英语出标点） */
        private const val BREAK_CHARS = ",.?!;:"

        fun words(t: String): List<String> = t.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

        /** Nano 最后一个词后面没有句末标点，多半只听到一半，先不显示；整段只有一个词时照样显示，第一个字不晚出 */
        fun settled(nano: String): String {
            val w = words(nano)
            return (if (w.size > 1 && w.last().last() !in ".?!") w.dropLast(1) else w).joinToString(" ")
        }

        /**
         * 小模型这拍的字 [now] 里，Nano 核过的 [nano] 之后的那截。先直接和 Nano 的字对：对上的地方离 Nano 末尾不超过 [NEAR] 个词就从那里接；
         * 对不上再拿小模型核对时的字 [old] 对（Nano 比小模型多听出词时，那样接会把词重复一遍，如 of of these）
         */
        private fun rest(nano: List<String>, now: List<String>, old: List<String>): List<String> {
            val at = lastMatch(nano, now)
            val over = if (at == null) 0 else nano.lastIndex - at.first
            return if (at != null && over <= NEAR) now.drop(at.second + 1 + over) else tail(now, old)
        }

        /** [rest] 开头有几个词和 [nano] 末尾重复（最多看 3 个） */
        private fun repeated(nano: List<String>, rest: List<String>): Int =
            (minOf(3, nano.size, rest.size) downTo 1).firstOrNull { k -> nano.takeLast(k).map(::key) == rest.take(k).map(::key) } ?: 0

        private fun key(w: String) = w.lowercase().filter { it.isLetterOrDigit() || it == '\'' }

        fun breaks(t: String): Int = words(t).count { w -> w.last() in BREAK_CHARS }

        /**
         * [now] 里接在 [old] 对得上的部分之后的词（按词对齐，不按字符位置：Nano 用的录音裁过头尾，小模型的没裁）。
         * 用最长公共子序列找 [old] 和 [now] 最后一个对上的词；一个都对不上就按 [old] 的词数跳过。
         */
        fun tail(now: List<String>, old: List<String>): List<String> {
            if (old.isEmpty()) return now
            return now.drop(lastMatch(old, now)?.let { it.second + 1 } ?: old.size)
        }

        /** 按最长公共子序列对齐，[old] 和 [now] 最后一个对上的词各在第几个；一个都对不上是空 */
        private fun lastMatch(old: List<String>, now: List<String>): Pair<Int, Int>? {
            val a = old.map(::key)
            val b = now.map(::key)
            // dp[i][j] = a[i..] 和 b[j..] 的最长公共子序列长度
            val dp = Array(a.size + 1) { IntArray(b.size + 1) }
            for (i in a.indices.reversed()) for (j in b.indices.reversed())
                dp[i][j] = if (a[i].isNotEmpty() && a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            var i = 0
            var j = 0
            var last: Pair<Int, Int>? = null
            while (i < a.size && j < b.size) {
                when {
                    a[i].isNotEmpty() && a[i] == b[j] && dp[i][j] == dp[i + 1][j + 1] + 1 -> { last = i to j; i++; j++ }
                    dp[i + 1][j] >= dp[i][j + 1] -> i++
                    else -> j++
                }
            }
            return last
        }
    }
}
