package com.offlinetranslator.app.core

/**
 * 本次对话的专名表（J6，纯逻辑，单元测试覆盖）：用户点开一句原文、把认错的字（多半是人名地名）改掉后，
 * 记下“认错的写法 → 改过的写法”，这次对话后面再识别出同样的写法（中文还认同音的写法）就自动换成改过的。
 *
 * 依据：微软面对面翻译用户研究（Hara & Iqbal, CHI 2015）56.5% 的人提到人名地名认不出，设计建议第一条就是“能手动改人名再翻”；
 * 离线识别模型对人名最弱，换模型也救不完（roadmap 第六节“即时翻译调研”J6）。
 *
 * 规则（宁可少换，不能把普通话换坏）：
 * - 只学“替换”的地方（原来有字、改成了别的字），纯加字/删字不学；改成的写法至少 2 个字（中日韩泰老按字，其他按字母），最多 12 个词/字。
 * - 往后只在同一种语言里换：完全一样的写法直接换（用空格分词的语言要求整词）；中文另外认“读音完全相同”的写法
 *   （[syllables] 给拼音，没给就只认完全一样的）；用空格分词的语言另外认拼写很接近的整词（编辑距离 ≤ 长度的 1/5、至少 5 个字母）。
 * - 新改的优先；最多记 [MAX] 条。清空对话时一起清掉。
 */
class SessionNames(private val syllables: (String) -> List<String>? = { null }) {
    companion object {
        const val MAX = 40
        private const val MAX_SPAN = 12

        fun tight(lang: Lang) = lang == Lang.ZH || lang == Lang.JA || lang == Lang.TH || lang == Lang.LO

        /** 分词：中日泰老按字，其他按空格（标点各自成词） */
        fun tokens(s: String, lang: Lang): List<String> =
            if (tight(lang)) s.map { it.toString() }
            else Regex("[\\p{L}\\p{M}\\p{N}'’-]+|[^\\s\\p{L}\\p{M}\\p{N}]").findAll(s).map { it.value }.toList()

        /** 被替换的一处：旧串 [a0, a1)、新串 [b0, b1)（下标按词） */
        data class Span(val a0: Int, val a1: Int, val b0: Int, val b1: Int)

        /** 两串词的最长公共子序列对齐，返回被替换（两边都非空）的地方 */
        fun replacedSpans(a: List<String>, b: List<String>): List<Span> {
            val n = a.size
            val m = b.size
            if (n * m > 400_000) return emptyList()
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
            val out = ArrayList<Span>()
            var i = 0
            var j = 0
            var si = 0
            var sj = 0
            fun close() {
                if (i > si && j > sj) out += Span(si, i, sj, j)
            }
            while (i < n || j < m) {
                if (i < n && j < m && a[i] == b[j]) {
                    close(); i++; j++; si = i; sj = j
                } else if (j < m && (i == n || dp[i][j + 1] >= dp[i + 1][j])) {
                    j++
                } else {
                    i++
                }
            }
            close()
            return out
        }

        fun editDistance(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val cur = IntArray(b.length + 1)
                cur[0] = i
                for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = cur
            }
            return prev[b.length]
        }
    }

    data class Name(val lang: Lang, val wrong: String, val right: String)

    private val names = ArrayList<Name>()

    val all: List<Name> @Synchronized get() = names.toList()

    @Synchronized
    fun clear() = names.clear()

    /** 用户把一句原文从 [old] 改成 [new]：学到的专名（可能为空） */
    @Synchronized
    fun learn(old: String, new: String, lang: Lang): List<Name> {
        val sep = if (tight(lang)) "" else " "
        val ta = tokens(old, lang)
        val tb = tokens(new, lang)
        val learned = replacedSpans(ta, tb).mapNotNull { sp ->
            var (a0, a1, b0, b1) = sp
            // 中日泰老只改了一个字（“老王”→“老黄”）：带上旁边没改的一个字，免得只记一个字、到处乱换
            if (tight(lang) && b1 - b0 < 2) {
                if (a0 > 0 && b0 > 0 && ta[a0 - 1] == tb[b0 - 1] && ta[a0 - 1].any { it.isLetterOrDigit() }) { a0--; b0-- }
                else if (a1 < ta.size && b1 < tb.size && ta[a1] == tb[b1] && ta[a1].any { it.isLetterOrDigit() }) { a1++; b1++ }
            }
            if (a1 - a0 > MAX_SPAN || b1 - b0 > MAX_SPAN) return@mapNotNull null
            val wrong = ta.subList(a0, a1).joinToString(sep).trim()
            val right = tb.subList(b0, b1).joinToString(sep).trim()
            if (right.count { it.isLetterOrDigit() } < 2 || wrong.none { it.isLetterOrDigit() } || wrong == right) null
            else Name(lang, wrong, right)
        }
        for (n in learned) {
            // 以前改成的写法这次又被改了（老王→老黄，再改成老汪）：旧的那条跟着改成新写法
            for (k in names.indices) {
                val o = names[k]
                if (o.lang == lang && o.right == n.wrong && o.wrong != n.right) names[k] = o.copy(right = n.right)
            }
            names.removeAll { it.lang == lang && (it.wrong == n.wrong || it.wrong == n.right) }
            names.add(n)
        }
        while (names.size > MAX) names.removeAt(0)
        return learned
    }

    /** 识别结果用这次对话改过的专名换一遍 */
    @Synchronized
    fun apply(text: String, lang: Lang): String {
        if (names.isEmpty() || text.isEmpty()) return text
        var t = text
        for (n in names.asReversed()) {
            if (n.lang != lang) continue
            t = if (tight(lang)) applyTight(t, n, lang) else applySpaced(t, n)
        }
        return t
    }

    private fun applyTight(text: String, n: Name, lang: Lang): String {
        var t = text.replace(n.wrong, n.right)
        if (lang != Lang.ZH) return t
        // 中文：读音和改过的写法完全相同的几个字也换（“章伟”“张维”→“张伟”）
        val target = syllables(n.right) ?: return t
        val len = n.right.length
        if (len < 2) return t
        val sb = StringBuilder()
        var i = 0
        while (i < t.length) {
            if (i + len <= t.length) {
                val w = t.substring(i, i + len)
                if (w != n.right && w.all { it.code >= 0x4E00 } && syllables(w) == target) {
                    sb.append(n.right); i += len; continue
                }
            }
            sb.append(t[i]); i++
        }
        return sb.toString()
    }

    private fun applySpaced(text: String, n: Name): String {
        val esc = Regex.escape(n.wrong)
        var t = Regex("(?<![\\p{L}\\p{N}])$esc(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).replace(text) { n.right }
        // 拼写很接近的整词（只看同样词数、至少 5 个字母的）：按词滑动比较
        val k = n.right.split(' ').size
        val letters = n.right.count { it.isLetter() }
        if (letters < 5) return t
        val words = Regex("[\\p{L}\\p{M}'’-]+").findAll(t).toList()
        if (words.size < k) return t
        val sb = StringBuilder()
        var last = 0
        var i = 0
        while (i + k <= words.size) {
            val a = words[i].range.first
            val b = words[i + k - 1].range.last + 1
            val gapOk = (i until i + k - 1).all { j -> t.substring(words[j].range.last + 1, words[j + 1].range.first).isBlank() }
            val w = t.substring(a, b)
            val d = if (gapOk) editDistance(w.lowercase().replace(Regex("\\s+"), " "), n.right.lowercase()) else Int.MAX_VALUE
            if (d in 1..letters / 5) {
                sb.append(t, last, a).append(n.right)
                last = b
                i += k
            } else {
                i++
            }
        }
        sb.append(t, last, t.length)
        t = sb.toString()
        return t
    }
}
