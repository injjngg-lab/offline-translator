package com.offlinetranslator.app.core

import com.offlinetranslator.app.cut.CutRule

/**
 * 切口两边是不是同一句话（D-001D）：按意思切段后仍有两三成切口落在句中，前一段最后那半句单独翻容易断着或翻错，
 * 是同一句就留到下一段开头一起翻，替换它原来的译文。中文里逗号就能连着说的小句也算同一句。识别和切段不受影响。口音英语译文盲评：不并时略差，并了以后和原来持平。
 */
class SentenceJoin(private val rule: CutRule) {
    /** 前一段最后一片 [tail] 和紧接着的一段 [next] 是不是一句话 */
    fun joins(tail: String, next: String): Boolean {
        val l = rule.units(tail)
        val r = rule.units(next)
        if (l.isEmpty() || r.isEmpty()) return false
        // 同一句话又说一遍（识别可能差一两个字）：是两句。并着翻时翻译模型会把重复的吞掉
        if (l.size >= REPEAT && l.size == r.size && l.indices.count { l[it] != r[it] } * 6 <= l.size) return false
        if (rule.lang == "en") {
            // 定稿识别听得到切口两边的声音，它打的标点和大小写最可信：前面没有句号，或后面小写开头，就是同一句
            if (tail.trim().last() !in ".?!" || next.trim().first().isLowerCase()) return true
            // 前面带着句号、后面用 And、But 起头：新的一句
            return r[0] !in STARTERS && rule.model.probs(l, r)[2] < OPEN_EN
        }
        return rule.model.probs(l, r)[2] < OPEN
    }

    /** [text] 结尾是不是能收住的地方（没停在“把/就/然后/不”、“这/那”、主语代词上） */
    fun finished(text: String): Boolean = rule.finished(text)

    /** 只看 [text] 自己，像不像停在半句上 */
    fun open(text: String): Boolean {
        val l = rule.units(text)
        if (l.isEmpty()) return false
        // 后面没有字可看时，说完的句子模型也不敢说完了，所以反过来问：很有把握后面还接着话才算半句
        return !rule.finished(text) || rule.model.probs(l, emptyList())[0] > MID
    }

    companion object {
        private const val REPEAT = 4
        private const val OPEN = 0.4f
        /** 英语 435 个切口对照人工标点：只看模型 0.4 时，切在句中的并上 38%、误并 49 处；加上标点大小写、模型收到 0.25，并上 84%、误并 39 处 */
        private const val OPEN_EN = 0.25f
        private const val MID = 0.9f
        /** 两段之间停了这么久就不当一句话 */
        const val MAX_GAP_MS = 2000L
        /** 半句最多多少个词 */
        const val MAX_WORDS = 40
        private val STARTERS = setOf("and", "but", "so", "because")
    }
}
