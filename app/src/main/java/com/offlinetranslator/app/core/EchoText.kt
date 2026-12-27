package com.offlinetranslator.app.core

/**
 * 朗读期间收进来的一段话，识别出来的字是不是“自己朗读的回声”（J1，D-015；纯逻辑，单元测试覆盖）。
 * 回声消除后偶尔还会漏一点朗读声，被识别成和正在念的译文几乎一样的字：这一段的字（中日泰老挝按字、其他按词）
 * 有 [THRESHOLD] 以上能在最近念过的译文里找到，就当回声扔掉。
 * Python 对照：tests/speech_e2e/echo_bench.py 的 overlap（“消回声+文字过滤”一栏）。
 */
object EchoText {
    const val THRESHOLD = 0.6
    /** 太短（1 个字/词）不判，免得把“好”“OK”这种回答当回声 */
    private const val MIN_TOKENS = 2

    private val tight = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsThai}\\p{IsLao}]")

    fun tokens(text: String): List<String> {
        val t = text.lowercase().replace(Regex("[^\\p{L}\\p{N}\\p{M}\\s]|_"), " ")
        return if (tight.containsMatchIn(t)) t.filter { !it.isWhitespace() }.map { it.toString() }
        else t.split(Regex("\\s+")).filter { it.isNotEmpty() }
    }

    /** [heard] 里有多少字/词出现在 [spoken] 里（按次数配对；每句各自分字/分词） */
    fun overlap(heard: String, spoken: List<String>): Double {
        val a = tokens(heard)
        if (a.isEmpty()) return 0.0
        val bag = HashMap<String, Int>()
        for (sp in spoken) for (x in tokens(sp)) bag[x] = (bag[x] ?: 0) + 1
        var hit = 0
        for (x in a) {
            val c = bag[x] ?: 0
            if (c > 0) { hit++; bag[x] = c - 1 }
        }
        return hit.toDouble() / a.size
    }

    fun looksLikeEcho(heard: String, recentlySpoken: List<String>): Boolean {
        if (tokens(heard).size < MIN_TOKENS || recentlySpoken.isEmpty()) return false
        return overlap(heard, recentlySpoken) >= THRESHOLD
    }
}
