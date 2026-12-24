package com.offlinetranslator.app.asr

/**
 * 中文识别结果里的汉字数字改写成阿拉伯数字（D-017L）。和 tests/bench/zh_numbers.py 逐条一致
 * （ZhNumbersTest 用 zh_numbers_expected.json 核对），改规则两边一起改。
 *
 * 为什么：普通话高质量档的 Qwen3-ASR 把数字全写成汉字，快速档 SenseVoice 写阿拉伯数字；翻译模型拿到汉字数字
 * 更容易把金额、时间译错。只改有把握的三类：带“十百千万”的多位数、四位年份、个位数 + 明确量词和钟点。
 * “一下子”“十分”“千万”“三千五”“一万二”、约数（二十来个）、一位一位念的号码都不动。
 */
object ZhNumbers {
    private val D = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
    private val U = mapOf('十' to 10, '百' to 100, '千' to 1000)
    private const val DIG = "零〇一二两三四五六七八九"
    private const val NUM = "[${DIG}十百千万]"
    private val HAS_NUM = Regex(NUM)
    private val HAS_UNIT = Regex("[十百千万]")
    private val COMPOUND = Regex("(?<![${DIG}十百千万亿第幺])($NUM{2,})(?![${DIG}十百千万亿])")
    private const val SKIP_AFTER = "来多几余把"
    private val SKIP_WORDS = setOf("十分", "千万", "万一", "百万", "十万", "一十", "万千", "千百", "百千", "万万", "十百", "百十", "千千", "百百", "十十")
    private const val UNITS = "(?:分钟|小时|秒钟|公斤|公里|公分|厘米|毫米|毫升|英寸|英里|块钱|号线|块|元|岁|寸|度|楼|排|折|斤|米|克|页|路)"
    // “一”只在不会撞词的量词前改（一块儿、一度、一路、一排不动）
    private const val UNITS_ONE = "(?:分钟|小时|秒钟|公斤|公里|公分|厘米|毫米|毫升|英寸|英里|块钱|号线)"
    private val SINGLE = Regex("(?<![${DIG}十百千万亿第幺点])(?:([二两三四五六七八九])(?=$UNITS)|(一)(?=$UNITS_ONE))")
    private val YEAR = Regex("(?<![${DIG}幺])([$DIG]{4})(?=年)")
    // 钟点：N点半、N点M（M 是两位以上的分钟数，或后面明写“分”）；“一点都不”“三点一四”“有一点”不动
    private val CLOCK = Regex(
        "(?<![${DIG}十百千万亿第幺有])([一二两三四五六七八九]|十[一二]?)(点)" +
            "(半|[一二三四五]?十[一二三四五六七八九]?|[零〇][一二三四五六七八九]|[一二三四五六七八九](?=分))(?![${DIG}十百千万亿])",
    )
    private val HOUR_ONLY = Regex("(?<![${DIG}十百千万亿第幺有\\d])([一二两三四五六七八九])(?=点(?:\\d|半))")

    /** 万以内的汉字数 → 整数；一位一位念的号码、“三千五”这类省略说法返回 null */
    private fun sect(t: String): Int? {
        if (t.isEmpty()) return 0
        var tot = 0
        var cur: Int? = null
        var lastUnit = 10000
        var zero = false
        for ((i, ch) in t.withIndex()) {
            val d = D[ch]
            if (d != null) {
                if (cur != null) return null
                if (d == 0) {
                    if (zero || i == t.length - 1) return null
                    zero = true
                    continue
                }
                cur = d
            } else {
                val u = U[ch] ?: return null
                if (u >= lastUnit) return null
                if (cur == null) {
                    if (ch != '十' || (i != 0 && !zero)) return null
                    cur = 1
                }
                tot += cur * u
                lastUnit = u
                cur = null
                zero = false
            }
        }
        if (cur != null) {
            if (lastUnit > 10 && lastUnit != 10000 && !zero) return null
            tot += cur
        }
        return tot
    }

    private fun value(s: String): Int? {
        val k = s.indexOf('万')
        if (k < 0) return sect(s)
        val a = s.substring(0, k)
        val b = s.substring(k + 1)
        if ('万' in b || a.isEmpty() || (b.length == 1 && b[0] in D)) return null
        val va = sect(a) ?: return null
        val vb = sect(b) ?: return null
        if (va == 0) return null
        return va * 10000 + vb
    }

    private fun clockHour(h: String): String = if (h.length == 1 && h[0] in D) D[h[0]].toString() else sect(h).toString()

    fun normalize(text: String): String {
        if (text.isEmpty() || !HAS_NUM.containsMatchIn(text)) return text
        var out = YEAR.replace(text) { m -> m.groupValues[1].map { D[it] }.joinToString("") }
        // 钟点先做（“十点十分”“十一点二十”里的“十分”“二十”要跟着钟点一起改）
        out = CLOCK.replace(out) { m ->
            val h = m.groupValues[1]
            val mm = m.groupValues[3]
            if (mm == "半") return@replace clockHour(h) + "点半"
            val zero = mm[0] == '零' || mm[0] == '〇'
            val v = if (mm.length == 1 && mm[0] in D) D[mm[0]] else sect(if (zero) mm.substring(1) else mm)
            if (v == null || v >= 60) m.value else "${clockHour(h)}点${if (zero) "0" else ""}$v"
        }
        val base = out
        out = COMPOUND.replace(base) { m ->
            val s = m.groupValues[1]
            if (!HAS_UNIT.containsMatchIn(s) || s in SKIP_WORDS || s == "十") return@replace s
            val end = m.range.last + 1
            val nxt = if (end < base.length) base[end] else null
            if (nxt != null && nxt in SKIP_AFTER) return@replace s
            if (s.startsWith("十分") && nxt != '钟') return@replace s
            if (s == "一千零一" && nxt == '夜') return@replace s
            val before = base.substring(maxOf(0, m.range.first - 3), m.range.first)
            if (nxt == '之' || before == "百分之" || before == "千分之") return@replace s
            val v = value(s)
            if (v == null || v < 10) s else if (s.endsWith("万")) "${v / 10000}万" else v.toString()
        }
        out = HOUR_ONLY.replace(out) { m -> D[m.groupValues[1][0]].toString() }
        out = SINGLE.replace(out) { m -> D[(m.groupValues[1].ifEmpty { m.groupValues[2] })[0]].toString() }
        return out
    }
}
