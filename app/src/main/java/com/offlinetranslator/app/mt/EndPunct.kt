package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang

/**
 * 原文这一段以句号、问号、感叹号收尾，译文却没有句末标点时，给译文补上（66eb58f 真机中文包，12-31）。
 *
 * 起因：快速档小翻译模型常把句末句号丢掉（“我们到处找到他他应该不接。”→“…he probably won’t answer”），
 * 一轮话里几段译文用空格接起来就成了 “won’t answer What does he mean?”、“Give me some electricity Right?”，
 * 看不出哪儿断句；92d7847、cb24401 包里同样有，是老问题。各语言作译文都一样，所以放在译文收尾这一处统一补。
 *
 * 只在原文末尾是 。！？.!?（含全角、阿拉伯问号）且译文最后一个字是文字或数字时补；原文以省略号、逗号收尾（半句）不补。
 * 泰语、老挝语不写句号（靠空格分句），不补。补的标点按译文语言：中日用全角，印地/孟加拉用 ।，阿拉伯/波斯问号用 ؟。
 */
object EndPunct {
    private const val QUESTION = "?？؟"
    private const val EXCLAIM = "!！"
    private const val PERIOD = "。.．"

    fun fix(src: String, out: String, to: Lang): String {
        if (to == Lang.TH || to == Lang.LO) return out
        val s = src.trimEnd { it.isWhitespace() || it in "\"'”’」』）)" }
        val t = out.trimEnd()
        if (s.isEmpty() || t.isEmpty()) return out
        val last = s.last()
        // 原文以 ... 收尾（三个点）是半句，不补
        if (s.endsWith("..") || s.endsWith("…")) return out
        val kind = when (last) {
            in QUESTION -> '?'
            in EXCLAIM -> '!'
            in PERIOD -> '.'
            else -> return out
        }
        if (!wordChar(t.last())) return out
        val mark = when (to) {
            Lang.ZH, Lang.JA -> when (kind) { '?' -> "？"; '!' -> "！"; else -> "。" }
            Lang.HI, Lang.BN -> if (kind == '.') "।" else kind.toString()
            Lang.AR, Lang.FA -> if (kind == '?') "؟" else kind.toString()
            else -> kind.toString()
        }
        return t + mark
    }

    /** 文字、数字，或印地文等附在字母上的元音符号（“हैं”最后一个是符号不是字母） */
    private fun wordChar(c: Char): Boolean = Character.isLetterOrDigit(c) || when (Character.getType(c).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false
    }
}
