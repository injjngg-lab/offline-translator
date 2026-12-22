package com.offlinetranslator.app.core

import com.offlinetranslator.app.mt.SpeechSegmenter

/** 一小段原文和它自己的译文 */
data class Para(val source: String, val translation: String)

/**
 * 长段话分成几小段显示，每段原文挨着自己的译文（R69，用户 12-22 真机：“长段显示怎么一直是一个段，
 * 这样长了翻译和原文不好对应”）。只管显示和记录：识别、翻译照样带着前文做，不因为分小段变差。
 *
 * 进来的是翻译时本来就一一对应的小段（[TurnWindow.paras]，按说话停顿切的）：太短的往后并，
 * 说完一句而且够长就另起一段。分段只看前面的原文，后面接着说不会让已经显示的段重新排。
 */
object Paragraphs {
    /** 够这么长、又刚好说完一句，就另起一段（中日泰老按字，其他语言 3 个字母算 1） */
    const val MIN_UNITS = 30
    /** 到这么长，没说完一句也另起一段 */
    const val MAX_UNITS = 60

    private const val ENDS = "。！？!?．؟…"
    private const val CLOSERS = "”’」』）)\"'"

    fun group(raw: List<Para>, from: Lang, to: Lang): List<Para> {
        val out = ArrayList<Para>()
        for (p in raw.flatMap { splitLong(it, from, to) }) {
            if (p.source.isBlank() && p.translation.isBlank()) continue
            val last = out.lastOrNull()
            if (last != null && !closed(last.source, from)) {
                out[out.size - 1] = Para(joinSource(last.source, p.source, from), TurnWindow.joinTranslation(last.translation, p.translation, to))
            } else {
                out.add(Para(p.source.trim(), p.translation.trim()))
            }
        }
        return out
    }

    /** 小段的原文接起来：句号是整轮识别给的，留着（[SpeechHold.join] 会把它当成停顿切出来的假句号换成逗号） */
    private fun joinSource(a: String, b: String, from: Lang): String =
        if (endsSentence(a)) TurnWindow.joinTranslation(a, b, from) else SpeechHold.join(a, b, from)

    private fun closed(source: String, from: Lang): Boolean {
        val n = SpeechSegmenter.units(source, from.code)
        return n >= MAX_UNITS || (n >= MIN_UNITS && endsSentence(source))
    }

    private fun endsSentence(s: String): Boolean {
        val c = s.trimEnd().trimEnd { it in CLOSERS }.lastOrNull() ?: return false
        return c in ENDS || c == '.'
    }

    /**
     * 一口气说得太长、中间没切开的一段：原文和译文的句子数一样、各句长短也对得上，才按句拆开一一对应；
     * 对不上就不拆，宁可长一点也不配错。
     */
    private fun splitLong(p: Para, from: Lang, to: Lang): List<Para> {
        if (SpeechSegmenter.units(p.source, from.code) <= MAX_UNITS) return listOf(p)
        val a = sentences(p.source)
        val b = sentences(p.translation)
        if (a.size < 2 || a.size != b.size) return listOf(p)
        val na = a.sumOf { it.length }.toFloat()
        val nb = b.sumOf { it.length }.toFloat()
        // 走到每一句结尾时，两边进度差太多说明其实错开了
        var sa = 0
        var sb = 0
        for (i in a.indices) {
            sa += a[i].length
            sb += b[i].length
            if (kotlin.math.abs(sa / na - sb / nb) > MAX_DRIFT) return listOf(p)
        }
        return a.zip(b) { x, y -> Para(x, y) }
    }

    private const val MAX_DRIFT = 0.2f

    internal fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c in ENDS || (c == '.' && (i + 1 == text.length || text[i + 1].isWhitespace()))) {
                while (i + 1 < text.length && (text[i + 1] in ENDS || text[i + 1] in CLOSERS)) i++
                out.add(text.substring(start, i + 1).trim())
                start = i + 1
            }
            i++
        }
        text.substring(start).trim().takeIf { it.isNotEmpty() }?.let { out.add(it) }
        return out.filter { it.isNotEmpty() }
    }

    /** 存对话记录：几小段就分几行，原文和译文行数一样、一行对一行；只有一段返回 null（照旧存整句） */
    fun lines(paras: List<Para>): Pair<String, String>? {
        if (paras.size < 2) return null
        fun flat(s: String) = s.replace('\n', ' ').trim()
        return paras.joinToString("\n") { flat(it.source) } to paras.joinToString("\n") { flat(it.translation) }
    }

    /** 从对话记录里还原：两边行数一样才一一对应，否则整句算一段 */
    fun fromLines(source: String, translation: String): List<Para> {
        val a = source.split('\n')
        val b = translation.split('\n')
        return if (a.size > 1 && a.size == b.size) a.zip(b) { x, y -> Para(x, y) } else listOf(Para(source, translation))
    }
}
