package com.offlinetranslator.app.core

import kotlin.math.ln
import kotlin.math.sqrt

/**
 * 离线对话要点（第三批 13，12-31）：没网或没开联网增强时，从这次对话里挑出最要紧的几句原话。
 *
 * App 里现在没有通用大模型（离线翻译模型只会翻译，不会总结），所以离线版是“挑句子”而不是“重写”：
 * - 每句都用“我的语言”那一版（我说的看原文，对方说的看译文），读起来一种语言；
 * - 反复出现的话题词（中日泰老按相邻两个字、其他语言按词）多的句子分高；带数字/时间/价格的、问句加分；
 * - “好的”“谢谢”“嗯”这类太短的不选，几乎一样的两句只留一句；
 * - 选出的句子按原来先后排；另把对方问过、还没在后面被回答的问题单列。
 * 纯函数，不依赖安卓，单元测试直接测。
 */
object OfflineSummary {
    data class Line(val side: Side, val text: String)

    data class Result(val points: List<Line>, val questions: List<Line>)

    private val NO_SPACE = setOf("zh", "ja", "th", "lo", "ko")
    private val DIGIT = Regex("[0-9０-９]|[一二三四五六七八九十百千万两]+(点|号|块|元|个|岁|分钟|小时|天|月|年)")
    private val QUESTION = Regex("[?？]\\s*$|吗[。.]?$|呢[。.]?$")
    private val FILLER = Regex("^(好的?|嗯+|哦+|啊+|对+|是的?|谢谢(你)?|没问题|行|可以|ok|okay|yes|no|yeah|thanks?( you)?|sure|right|hello|hi|你好)[。.!！,，]*$", RegexOption.IGNORE_CASE)

    /** 要点条数：句子越多挑越多，3～8 条 */
    fun pointCount(n: Int): Int = (n / 4).coerceIn(3, 8)

    fun summarize(lines: List<Line>, langCode: String): Result {
        val usable = lines.map { it.copy(text = it.text.trim()) }
            .filter { it.text.length >= minLen(langCode) && !FILLER.matches(it.text) }
        if (usable.isEmpty()) return Result(emptyList(), emptyList())
        val toks = usable.map { tokens(it.text, langCode) }
        val df = HashMap<String, Int>()
        toks.forEach { s -> s.forEach { df[it] = (df[it] ?: 0) + 1 } }
        val scores = usable.indices.map { i ->
            val t = toks[i]
            var sc = t.sumOf { k -> val d = df[k] ?: 0; if (d >= 2) ln(1.0 + d) else 0.0 } / sqrt(t.size.coerceAtLeast(1).toDouble())
            if (DIGIT.containsMatchIn(usable[i].text)) sc += 1.5
            if (QUESTION.containsMatchIn(usable[i].text)) sc += 0.6
            sc
        }
        val want = pointCount(usable.size)
        val picked = ArrayList<Int>()
        for (i in usable.indices.sortedByDescending { scores[it] }) {
            if (picked.size >= want) break
            if (picked.any { similar(toks[it], toks[i]) }) continue
            picked.add(i)
        }
        picked.sort()
        val points = picked.map { usable[it] }
        // 对方问过、后面两句里我没接话的问题（可能还没答复，单列提醒）
        val questions = usable.indices.filter { i ->
            usable[i].side == Side.PARTNER && QUESTION.containsMatchIn(usable[i].text) &&
                usable.drop(i + 1).take(2).none { it.side == Side.ME }
        }.map { usable[it] }.filter { q -> points.none { it === q || it.text == q.text } }.takeLast(3)
        return Result(points, questions)
    }

    /** 排成文字：[me]/[other] 是界面语言的“我”“对方”，[head]/[askHead] 是两节标题 */
    fun format(r: Result, me: String, other: String, head: String, askHead: String): String = buildString {
        fun who(l: Line) = if (l.side == Side.ME) me else other
        append(head).append('\n')
        r.points.forEach { append("• ").append(who(it)).append("：").append(it.text).append('\n') }
        if (r.questions.isNotEmpty()) {
            append('\n').append(askHead).append('\n')
            r.questions.forEach { append("• ").append(it.text).append('\n') }
        }
    }.trimEnd()

    private fun minLen(lang: String) = if (lang in NO_SPACE) 4 else 8

    internal fun tokens(text: String, lang: String): Set<String> {
        val t = text.lowercase()
        return if (lang in NO_SPACE) {
            val cs = t.filter { it.isLetterOrDigit() }
            if (cs.length < 2) setOf(cs) else (0 until cs.length - 1).map { cs.substring(it, it + 2) }.toSet()
        } else {
            t.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in STOP }.toSet()
        }
    }

    private fun similar(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val inter = a.count { it in b }
        return inter.toDouble() / (a.size + b.size - inter) > 0.6
    }

    private val STOP = setOf(
        "the", "and", "you", "that", "this", "for", "are", "was", "with", "have", "but", "not", "what", "can", "will",
        "your", "just", "there", "they", "from", "about", "would", "could", "it's", "i'm", "don", "yes", "okay",
    )
}
