package com.offlinetranslator.app.mt

/**
 * 拼接再截（D-007E，必须与 tests/bench/seam_splice.py 一致，SeamSpliceTest 核对）。
 *
 * 真机诊断：一口气说太久，录音每 12 秒被硬切一刀，切口常在句子中间；识别还会在切口补个句号，快模型（VoxNexus，不吃上文）
 * 把后半截当独立的一句翻，就出“来看看这张低门槛入场券吧”这种错话。
 * 做法：硬切后的下一段，把它第一句和上一段最后一句接起来一起交给快模型翻，再从译文里截掉和“上一句单独译文”重合的前缀，
 * 只显示新的部分。截不干净（重合不到一半、截完太短、截完什么也不剩）就照旧单独翻这一句。
 * 回放（两次真机诊断 51 处切口，Claude 逐条看）：接上的 33 处里 14 处变好、1 处变差；退回混元带上文不比快模型好还慢，所以退回快模型。
 */
object SeamSplice {
    private val SENT = Regex("(?<=[.?!])\\s+")
    const val MIN_WORDS = 4
    private const val PUN = "，。！？、,.!?；;：: \"“”…—"
    private const val CUT = "，。！？,!?；;：—"
    const val MIN_COV = 0.5
    const val MIN_LEN_RATIO = 0.8

    fun words(s: String): Int = s.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

    private fun sentences(text: String): List<String> = text.trim().split(SENT).filter { it.isNotEmpty() }

    /** 上一段的最后一句（太短就带上倒数第二句） */
    fun lastSentence(text: String): String {
        val ss = sentences(text)
        if (ss.isEmpty()) return ""
        var out = ss.last()
        if (words(out) < MIN_WORDS && ss.size > 1) out = ss[ss.size - 2] + " " + out
        return out
    }

    /** 这一段的第一句（太短就多带几句）和剩下的部分 */
    fun firstSentence(text: String): Pair<String, String> {
        val ss = sentences(text)
        if (ss.isEmpty()) return "" to ""
        var head = ss[0]
        var i = 1
        while (words(head) < MIN_WORDS && i < ss.size) { head += " " + ss[i]; i++ }
        return head to ss.drop(i).joinToString(" ")
    }

    /** 上一句去掉切口补的句末标点，接上这一句（句首字母改小写；I、缩写词不改） */
    fun join(prev: String, head: String): String {
        val a = prev.trimEnd().trimEnd('.', '…').trimEnd()
        val w = head.split(" ", limit = 2)[0]
        val keep = w == "I" || w.startsWith("I'") || (w.length > 1 && w[1].isUpperCase())
        val b = if (keep || head.isEmpty()) head else head[0].lowercaseChar() + head.substring(1)
        return "$a $b"
    }

    /**
     * 在 [spliced]（上一句+这一句一起翻的译文）里截掉和 [prevOut]（上一句单独译文）重合的前缀。
     * 切点只取 spliced 里的标点后面，取“2×重合字数 − 前缀字数”最大的那个。截不干净返回 null。
     */
    fun trim(prevOut: String, spliced: String, prevWords: Int, headWords: Int): String? {
        val a = prevOut.filter { it !in PUN }
        val n = a.length
        val m = spliced.length
        if (n == 0 || m == 0) return null
        var prev = IntArray(m + 1)
        for (i in 1..n) {
            val cur = IntArray(m + 1)
            val ai = a[i - 1]
            for (j in 1..m) cur[j] = if (ai == spliced[j - 1]) prev[j - 1] + 1 else maxOf(prev[j], cur[j - 1])
            prev = cur
        }
        var bestScore: Int? = null
        var bestK = 0
        var cnt = 0
        for (k in 1..m) {
            val ch = spliced[k - 1]
            if (ch !in PUN) cnt++
            if (ch in CUT) {
                val sc = 2 * prev[k] - cnt
                if (bestScore == null || sc > bestScore) { bestScore = sc; bestK = k }
            }
        }
        if (bestScore == null || bestScore <= 0 || prev[bestK] < MIN_COV * n) return null
        val rest = spliced.substring(bestK).trimStart { it in PUN }
        if (rest.isEmpty()) return null
        val est = m.toDouble() * headWords / maxOf(1, prevWords + headWords)
        if (rest.length < MIN_LEN_RATIO * est) return null
        return rest
    }
}
