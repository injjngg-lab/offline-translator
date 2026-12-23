package com.offlinetranslator.app.core

/**
 * 切口两侧重叠录音的文字去重（D-033L；对话和实时字幕共用）。
 *
 * 一大段话没停顿被从中间切开时，切口两边的词常常丢或认错（12-23 真机：必切后段首 1.2 秒丢 22% 的词）。
 * 办法是让后一段多带切口前的一截录音（每侧不少于 1 秒，短了重叠里只有三四个词、对不上反而更差），
 * 两段各自识别后，在文字上把重叠部分对齐、去重、接起来。
 *
 * 纯文字算法，不依赖模型；按空格分词的语言用（英、越、韩等）。Python 对照 tests/speech_e2e/seam_merge.py，
 * SeamMergeMirrorTest 逐例核对两边一致。
 */
object SeamMerge {
    /** 合并结果。[how]：lcs 对上了；head1 后一段第一个词是半截；frag 半截词相接；dup1 单词重复；plain 没对上、原样相接（没核实的接缝，上层不要并成一句） */
    /** [keepB]：后一段从第几个词起是前一段没有的（[trimHead] 用它只去掉后一段开头重复的词、不动前一段） */
    data class Result(val words: List<String>, val how: String, val dropA: Int = 0, val dropB: Int = 0, val keepB: Int = 0) {
        val verified get() = how != "plain"
    }

    private const val PUNCT = ".,!?;:\"“”‘’()[]…—-"
    private val STOP = setOf(
        "the", "a", "an", "of", "to", "and", "in", "is", "it", "that", "i", "you", "he", "she", "they", "we", "for", "on", "with",
        "as", "at", "be", "this", "are", "was", "so", "but", "or", "just", "like", "yeah", "right",
    )

    /** 是不是常见虚词（句子中间接上来时首字母可以放心改小写的那些） */
    fun isFunctionWord(tok: String): Boolean = key(tok) in STOP && tok !in I_FORMS

    /** 比较用的词形：小写、去两头标点、去撇号 */
    fun key(tok: String): String = tok.lowercase().trim { it in PUNCT || it == '\'' }.replace("’", "'").replace("'", "")

    /** 两个字符串的相似度（最长公共子串递归，和 Python difflib 的 ratio 一致） */
    fun ratio(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        return 2.0 * matched(a, 0, a.length, b, 0, b.length) / (a.length + b.length)
    }

    private fun matched(a: String, alo: Int, ahi: Int, b: String, blo: Int, bhi: Int): Int {
        if (alo >= ahi || blo >= bhi) return 0
        var bi = alo
        var bj = blo
        var size = 0
        var prev = IntArray(bhi - blo + 1)
        for (i in alo until ahi) {
            val cur = IntArray(bhi - blo + 1)
            for (j in blo until bhi) {
                if (a[i] == b[j]) {
                    val k = prev[j - blo] + 1
                    cur[j - blo + 1] = k
                    if (k > size) {
                        size = k; bi = i - k + 1; bj = j - k + 1
                    }
                }
            }
            prev = cur
        }
        if (size == 0) return 0
        return size + matched(a, alo, bi, b, blo, bj) + matched(a, bi + size, ahi, b, bj + size, bhi)
    }

    /** 两个词像不像：2 一样；1 近似（听错、半截词）；0 不像 */
    fun wsim(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        if (a == b) return 2
        val m = minOf(a.length, b.length)
        if (m >= 3 && (a.startsWith(b) || b.startsWith(a) || a.endsWith(b) || b.endsWith(a))) return 1
        if (m >= 4 && ratio(a, b) >= 0.75) return 1
        return 0
    }

    private class Pair3(val ia: Int, val jb: Int, val sim: Int)

    /** 在 A 的最后 K 个词和 B 的前 K 个词之间找最好的“尾对头”对齐 */
    private fun overlapAlign(a: List<String>, b: List<String>, k: Int): kotlin.Pair<Double, List<Pair3>> {
        val ta = a.takeLast(k)
        val hb = b.take(k)
        val off = a.size - ta.size
        val ka = ta.map { key(it) }
        val kb = hb.map { key(it) }
        val n = ka.size
        val m = kb.size
        val h = Array(n + 1) { DoubleArray(m + 1) }
        val bt = Array(n + 1) { CharArray(m + 1) }   // 0 = 无；d / u / l
        var best = 0.0
        var bi = 0
        var bj = 0
        for (i in 1..n) for (j in 1..m) {
            val s = wsim(ka[i - 1], kb[j - 1])
            var sc = if (s == 2) 2.0 else if (s == 1) 1.0 else -1.5
            if (s == 2 && ka[i - 1] in STOP) sc = 1.2   // 虚词对上不值钱
            var v = 0.0
            var d = 0.toChar()
            val dv = h[i - 1][j - 1] + sc
            if (dv > v) { v = dv; d = 'd' }
            val uv = h[i - 1][j] - 1.0
            if (uv > v) { v = uv; d = 'u' }
            val lv = h[i][j - 1] - 1.0
            if (lv > v) { v = lv; d = 'l' }
            h[i][j] = v
            bt[i][j] = d
            if (d != 0.toChar()) {
                // 对齐结束处离 A 的结尾越远，越不像真重叠
                val adj = v - 0.7 * maxOf(0, n - i - 1)
                if (adj > best) { best = adj; bi = i; bj = j }
            }
        }
        if (best <= 0) return 0.0 to emptyList()
        val pairs = ArrayList<Pair3>()
        var i = bi
        var j = bj
        while (i > 0 && j > 0 && bt[i][j] != 0.toChar()) {
            when (bt[i][j]) {
                'd' -> {
                    val s = wsim(ka[i - 1], kb[j - 1])
                    if (s != 0) pairs.add(Pair3(off + i - 1, j - 1, s))
                    i--; j--
                }
                'u' -> i--
                else -> j--
            }
        }
        pairs.reverse()
        if (pairs.isEmpty()) return 0.0 to emptyList()
        // 对齐开始处离 B 的开头越远越可疑
        return (best - 0.7 * maxOf(0, pairs[0].jb - 1)) to pairs
    }

    /**
     * [a]、[b] 是按空格分好的词（带标点）。[ovWords] = 重叠里大约有多少个词（重叠秒数 × 语速）。
     * [overlap] = 两段录音确实有重叠（没有重叠时不做“后一段第一个词像前一段某个词就去掉”这条）。
     */
    fun merge(a: List<String>, b: List<String>, ovWords: Double = 6.0, minScore: Double = 2.6, overlap: Boolean = true): Result {
        if (a.isEmpty() || b.isEmpty()) return Result(a + b, "plain")
        val k = (ovWords * 1.6).toInt() + 4
        val (sc, found) = overlapAlign(a, b, k)
        var pairs = found
        val exact = pairs.filter { it.sim == 2 }
        val strong = exact.filter { key(a[it.ia]) !in STOP }
        var ok = sc >= minScore && (exact.size >= 2 || (strong.isNotEmpty() && key(a[strong[0].ia]).length >= 5))
        // 只对上一个实词也认：它得在 A 的最后 3 个词、B 的前 3 个词里（重叠区里常常只有一两个词听得清）
        if (!ok && strong.size == 1 && key(a[strong[0].ia]).length >= 4 && a.size - 1 - strong[0].ia <= 2 && strong[0].jb <= 2) {
            ok = true
            pairs = strong
        }
        if (ok) {
            // 第一对之前用 A 的；最后一对之后用 B 的；两对之间两边都有的取离自己段边缘更远的那边
            val out = ArrayList<String>()
            for (i in 0 until pairs[0].ia) out.add(a[i])
            for ((n, p) in pairs.withIndex()) {
                val da = a.size - 1 - p.ia
                val db = p.jb
                out.add(if (db > da || (db == da && p.sim == 2)) b[p.jb] else a[p.ia])
                if (n + 1 < pairs.size) {
                    val ga = (p.ia + 1 until pairs[n + 1].ia).toList()
                    val gb = (p.jb + 1 until pairs[n + 1].jb).toList()
                    val fromA = { ga.forEach { out.add(a[it]) } }
                    val fromB = { gb.forEach { out.add(b[it]) } }
                    if (ga.isNotEmpty() && gb.isNotEmpty()) {
                        // 两边在这里说法不同：离自己段边缘只有 0–1 个词的那边多半是切坏的，丢掉；都离得远就两边都留
                        val ea = a.size - 1 - ga.last()
                        val eb = gb.first()
                        when {
                            eb <= 1 && ea > 1 -> fromA()
                            ea <= 1 && eb > 1 -> fromB()
                            ea <= 1 && eb <= 1 -> if (ea >= eb) fromA() else fromB()
                            ga.any { i -> gb.any { j -> wsim(key(a[i]), key(b[j])) != 0 } } -> if (eb > ea) fromB() else fromA()
                            else -> { fromA(); fromB() }
                        }
                    } else {
                        fromA(); fromB()
                    }
                }
            }
            for (j in pairs.last().jb + 1 until b.size) out.add(b[j])
            return Result(out, "lcs", dropA = a.size - 1 - pairs.last().ia, dropB = pairs[0].jb, keepB = pairs.last().jb + 1)
        }
        val aLast = key(a.last())
        val bFirst = key(b[0])
        // 没对上，但 B 的第一个词像 A 最后几个词里某个词的半截或走样（B 的录音从这个词中间开始）：去掉 B 的第一个词
        if (overlap && bFirst.length >= 3) {
            for (t in a.takeLast(4)) {
                val kk = key(t)
                if (kk.isNotEmpty() && kk != bFirst &&
                    (wsim(kk, bFirst) != 0 || (minOf(kk.length, bFirst.length) >= 4 && ratio(kk, bFirst) >= 0.66))
                ) return Result(a + b.drop(1), "head1", dropB = 1, keepB = 1)
            }
        }
        if (aLast.isNotEmpty() && bFirst.isNotEmpty() && aLast != bFirst && bFirst.length >= 2 && aLast.length > bFirst.length && aLast.endsWith(bFirst)) {
            return Result(a + b.drop(1), "frag", dropB = 1, keepB = 1)
        }
        if (aLast.isNotEmpty() && aLast == bFirst && aLast !in STOP) return Result(a.dropLast(1) + b, "dup1", dropA = 1, keepB = 1)
        return Result(a + b, "plain")
    }

    /** 和 Python 的 str.islower 一样：至少有一个分大小写的字母，而且没有大写 */
    private fun isLower(s: String) = s.any { it.isLowerCase() } && s.none { it.isUpperCase() }

    private val I_FORMS = setOf("I", "I'm", "I've", "I'll", "I'd")

    /**
     * 两段文字相接。[overlapSeconds] = 后一段多带了切口前多少秒录音（0 = 没有重叠）；
     * [midSentence] = 这个切口是硬切的（不是停顿切的）：前一段段尾的句号是识别模型补的，对上了就去掉，并把后一段首字母改小写。
     */
    fun join(a: String, b: String, overlapSeconds: Float, midSentence: Boolean = true, wordsPerSecond: Double = 3.6): Result {
        var ta = a.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        var tb = b.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (midSentence && overlapSeconds > 0f && ta.isNotEmpty() && tb.isNotEmpty()) {
            val last = ta.last()
            if (last.isNotEmpty() && last.last() in ".!?") ta = ta.dropLast(1) + last.trimEnd('.', '!', '?')
            val f = tb[0]
            if (f.isNotEmpty() && f[0].isUpperCase() && f !in I_FORMS && (f.length < 2 || isLower(f.drop(1)))) {
                tb = listOf(f.take(1).lowercase() + f.drop(1)) + tb.drop(1)
            }
            ta = ta.filter { it.isNotEmpty() }
        }
        return merge(ta, tb, ovWords = maxOf(2.0, overlapSeconds * wordsPerSecond), overlap = overlapSeconds > 0f)
    }

    /** [trimHead] 只看前一段最后这么多个词 */
    private const val TAIL_WORDS = 30

    /**
     * 前一段 [a] 已经显示、不再改（定稿的，或在上一个气泡里）：只把后一段 [b] 开头和它重复的词去掉，返回 (去重后的后一段, 怎么对上的)。
     * 没对上（plain）原样返回；去完什么都不剩时也原样返回（宁可重复几个词，不能让一段话变成空的）。
     */
    fun trimHead(a: String, b: String, overlapSeconds: Float, wordsPerSecond: Double = 3.6): kotlin.Pair<String, String> {
        val ta = a.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.takeLast(TAIL_WORDS)
        val tb = b.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (ta.isEmpty() || tb.isEmpty() || overlapSeconds <= 0f) return b to "plain"
        val r = merge(ta, tb, ovWords = maxOf(2.0, overlapSeconds * wordsPerSecond), overlap = true)
        if (r.keepB <= 0 || r.keepB >= tb.size) return b to "plain"
        return tb.drop(r.keepB).joinToString(" ") to r.how
    }
}
