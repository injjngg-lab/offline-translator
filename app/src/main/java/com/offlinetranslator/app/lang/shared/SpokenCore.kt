package com.offlinetranslator.app.lang.shared

/**
 * 朗读前把数字写成读法的公共骨架（12-30 土耳其、意大利、波斯、孟加拉、乌尔都语共用；各语言只给自己的数词和钟点读法，见 lang/<代码>/XxSpoken.kt）。
 * 和电脑上的对照实现 tests/lang/shared/spoken_core.py 逐字一样（各语言期望值 app/src/test/resources/lang/<代码>/spoken_expected.json）。
 *
 * 为什么要有：MMS 朗读模型（波斯、孟加拉、乌尔都语）遇到数字整个跳过不念；Supertonic 念土耳其、意大利语数字也常念错。只影响念的声音，屏幕上的译文不变。
 * 处理顺序：先把波斯/阿拉伯/孟加拉数字换成 0-9（٫ 当小数点、٬ 当千位分隔）→ 百分号（土耳其语 %10 写在前面）→ 钟点 7:40 →
 * 紧跟在拉丁字母后的数字（航班号 PR358）逐位念 → 带千位分隔的数（1,250 / 1.250 / 南亚写法 1,25,000）、小数 → 剩下的整数。
 * 0 开头或 9 位以上不带分隔的数字（电话号码）逐位念；超过 12 位逐位念。
 */
abstract class SpokenRules {
    /** 0–9 单念 */
    protected abstract val digitWords: Array<String>
    /** 小数点的读法 */
    protected abstract val pointWord: String
    protected abstract val percentWord: String
    /** 百分比读法放在数字前面（土耳其语 yüzde on） */
    protected open val percentBefore: Boolean get() = false

    abstract fun number(n: Long): String
    abstract fun clock(h: Int, m: Int): String

    /** 各语言写完后的小整理（默认不动；乌尔都语去掉钟点后面重复的 بجے） */
    protected open fun tidy(t: String): String = t

    fun digits(s: String): String = s.filter { it in '0'..'9' }.map { digitWords[it - '0'] }.joinToString(" ")

    private fun whole(w: String): String {
        if (',' in w || '.' in w) {
            val d = w.replace(",", "").replace(".", "")
            return if (d.length > 12) digits(d) else number(d.toLong())
        }
        if (w.length >= 9 || (w.length > 1 && w[0] == '0')) return digits(w)
        return number(w.toLong())
    }

    fun verbalize(text: String): String {
        if (!HAS.containsMatchIn(text)) return text
        val sb = StringBuilder(text.length)
        for (c in text) sb.append(native(c))
        var t = sb.toString()
        if (percentBefore) {
            t = PCT_SUFFIX.replace(t) { m -> "%" + m.groupValues[1] }
            t = PCT_PREFIX.replace(t, percentWord + " ")
        }
        t = CLOCK.replace(t) { m -> clock(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }
        t = AFTER_LETTER.replace(t) { m -> " " + digits(m.groupValues[1]) }
        t = NUM.replace(t) { m ->
            val frac = m.groupValues[2]
            whole(m.groupValues[1]) + (if (frac.isNotEmpty()) " $pointWord " + digits(frac) else "")
        }
        if (!percentBefore) t = PCT.replace(t, " $percentWord")
        return SPACES.replace(tidy(t), " ").trim()
    }

    companion object {
        private fun native(c: Char): Char = when (c) {
            in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
            in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
            in '\u09E6'..'\u09EF' -> '0' + (c - '\u09E6')
            '\u066B' -> '.'
            '\u066C' -> ','
            else -> c
        }
        private val HAS = Regex("[0-9\\u06F0-\\u06F9\\u0660-\\u0669\\u09E6-\\u09EF]")
        private val PCT_SUFFIX = Regex("(?<![0-9.,])([0-9](?:[0-9.,]*[0-9])?)[ \\t]*[%\\u066A]")
        private val PCT_PREFIX = Regex("[%\\u066A][ \\t]*(?=[0-9])")
        private val PCT = Regex("[ \\t]*[%\\u066A]")
        private val CLOCK = Regex("(?<![0-9:.,])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![0-9:])")
        private val AFTER_LETTER = Regex("(?<=[A-Za-z])([0-9]+)")
        private val NUM = Regex("(?<![0-9.,])([0-9]{1,2}(?:,[0-9]{2})+,[0-9]{3}(?![0-9])|[0-9]{1,3}(?:[.,][0-9]{3})+(?![0-9])|[0-9]+)(?:[.,]([0-9]+))?")
        private val SPACES = Regex(" {2,}")
    }
}
