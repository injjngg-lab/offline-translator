package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang

/**
 * 中文、日文译文里的半角标点换成全角（D-001JP，12-28）。快速小翻译模型译成中文/日文时约七成句子带半角标点
 * （“今天的连衣裙,非常适合你。”“喝醉了吗?”），各语言→中、中→日都一样；在译文收尾（[ZhOut]，草稿和定稿同一处）统一换：
 * , ? ! : ; → ，？！：；（日文的逗号换成 、）。
 *
 * 只换紧挨着汉字、假名（或全角标点、引号）的；句尾的 ? ! 只要整句里有汉字假名也换。数字中间的（1,000、3:30）、网址、
 * 后面还是英文的英文专名（Yahoo! JAPAN）不动。换掉的标点后面多出来的空格一起去掉。
 * 和 tests/bench/cjk_punct.py 逐字一致（CjkPunctTest 用 cjk_punct_expected.json 核对）。
 */
object CjkPunct {
    private const val HALF = ",?!:;"
    private const val FULL = "，？！：；"
    private const val CLOSERS = "?!\"'”’」』)"

    private fun kanaHan(c: Char): Boolean = c in '\u3040'..'\u30ff' || c in '\u3400'..'\u4dbf' || c in '\u4e00'..'\u9fff'

    private fun cjk(c: Char): Boolean = kanaHan(c) || c in '\uff00'..'\uffef' || c in '\u3000'..'\u303f' || c in "“”‘’…—"

    fun fix(to: Lang, text: String): String {
        if (to != Lang.ZH && to != Lang.JA) return text
        if (text.none { it in HALF } || text.none { kanaHan(it) }) return text
        val n = text.length
        val out = StringBuilder(n)
        var i = 0
        while (i < n) {
            val c = text[i]
            val k = HALF.indexOf(c)
            if (k < 0) { out.append(c); i++; continue }
            val prev: Char? = if (i > 0) text[i - 1] else null
            var j = i + 1
            while (j < n && text[j] == ' ') j++
            val next: Char? = if (j < n) text[j] else null
            val near = (prev != null && cjk(prev)) || (next != null && cjk(next))
            val tail = (c == '?' || c == '!') && (next == null || next in CLOSERS) && prev != null && prev != ' '
            if (near || tail) {
                out.append(if (c == ',' && to == Lang.JA) '、' else FULL[k])
                i = if (j < n || j == i + 1) j else i + 1   // 后面的空格一起去掉（句尾空格留着）
            } else { out.append(c); i++ }
        }
        return out.toString()
    }
}
