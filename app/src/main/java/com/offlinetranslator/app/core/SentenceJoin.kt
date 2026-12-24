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
        // 前面已经带着句号、后面用 and、but 起头：多半是新的一句，不并
        if (rule.lang == "en" && tail.trim().last() in ".?!" && r[0] in STARTERS) return false
        return rule.model.probs(l, r)[2] < OPEN
    }

    /** 只看 [text] 自己，像不像停在半句上 */
    fun open(text: String): Boolean {
        val l = rule.units(text)
        if (l.isEmpty()) return false
        // 后面没有字可看时，说完的句子模型也不敢说完了，所以反过来问：很有把握后面还接着话才算半句
        return !rule.finished(text) || rule.model.probs(l, emptyList())[0] > MID
    }

    companion object {
        private const val OPEN = 0.4f
        private const val MID = 0.9f
        /** 两段之间停了这么久就不当一句话 */
        const val MAX_GAP_MS = 2000L
        /** 半句最多多少个词 */
        const val MAX_WORDS = 40
        private val STARTERS = setOf("and", "but", "so", "because")
    }
}
