package com.offlinetranslator.app.lang.tl

/**
 * 菲律宾语朗读前把数字写成读法（D-001IT）。只影响念的声音，屏幕上的译文不变。菲律宾语用的朗读模型遇到数字整个跳过不念。
 * 和电脑上的对照实现 tests/lang/tl/tl_spoken.py 逐字一样（期望值 lang/tl/spoken_expected.json，TlModuleTest 核对）。
 * 规则：钟点用西班牙语借词（alas-siyete kuwarenta）；千位分隔 1,250；小数 38.5 → punto；其余用他加禄语本族词；
 * 字母后面的数字、0 开头或 9 位以上的逐位念；% → porsiyento。
 */
object TlSpoken {
    private val ONES = arrayOf("sero", "isa", "dalawa", "tatlo", "apat", "lima", "anim", "pito", "walo", "siyam")
    private val TEENS = arrayOf("sampu", "labing-isa", "labindalawa", "labintatlo", "labing-apat", "labinlima", "labing-anim",
        "labimpito", "labingwalo", "labinsiyam")
    private val TENS = arrayOf("", "sampu", "dalawampu", "tatlumpu", "apatnapu", "limampu", "animnapu", "pitumpu", "walumpu", "siyamnapu")
    /** 钟点用的西班牙语借词 */
    private val ES = arrayOf("", "uno", "dos", "tres", "kuwatro", "singko", "sais", "siyete", "otso", "nuwebe", "diyes", "onse", "dose",
        "trese", "katorse", "kinse", "disisais", "disisiyete", "disiotso", "disinuwebe", "bente")
    private val ES_TENS = mapOf(2 to "bente", 3 to "trenta", 4 to "kuwarenta", 5 to "singkuwenta")

    /** 数词接“百/千/百万”：元音结尾加 -ng，n 结尾加 -g，其余用 na（apat na raan） */
    private fun link(word: String, nxt: String): String = when {
        word.last() in "aeiou" -> word + "ng " + nxt
        word.last() == 'n' -> word + "g " + nxt
        else -> word + " na " + (if (nxt == "daan") "raan" else nxt)
    }

    private fun below100(n: Int): String = when {
        n < 10 -> ONES[n]
        n < 20 -> TEENS[n - 10]
        else -> TENS[n / 10] + (if (n % 10 > 0) "'t " + ONES[n % 10] else "")
    }

    private fun below1000(n: Int): String {
        val out = ArrayList<String>()
        if (n / 100 > 0) out.add(link(ONES[n / 100], "daan"))
        if (n % 100 > 0) out.add(below100(n % 100))
        return out.joinToString(" at ")
    }

    fun number(n: Long): String {
        if (n == 0L) return ONES[0]
        if (n > 999_999_999_999L) return digits(n.toString())
        val parts = ArrayList<String>()
        for ((div, name) in listOf(1_000_000_000L to "bilyon", 1_000_000L to "milyon", 1000L to "libo")) {
            val q = (n / div % 1000).toInt()
            if (q > 0) parts.add(link(below1000(q), name))
        }
        val rest = (n % 1000).toInt()
        if (rest > 0) parts.add(below1000(rest))
        if (parts.size > 1 && " at " !in parts.last()) return parts.dropLast(1).joinToString(" ") + " at " + parts.last()
        return parts.joinToString(" ")
    }

    fun digits(s: String): String = s.filter { it in '0'..'9' }.map { ONES[it - '0'] }.joinToString(" ")

    /** 1–59 的西班牙语借词读法（钟点的分钟） */
    private fun es(n: Int): String {
        if (n <= 20) return ES[n]
        val t = n / 10
        val u = n % 10
        if (t == 2) return if (u > 0) "bente " + ES[u] else "bente"
        return ES_TENS.getValue(t) + (if (u > 0) "'y " + ES[u] else "")
    }

    fun clock(h: Int, m: Int): String {
        val h12 = if (h % 12 == 0) 12 else h % 12
        val head = if (h12 == 1) "ala-una" else "alas-" + ES[h12]
        return when (m) {
            0 -> head
            30 -> "$head y medya"
            else -> head + " " + es(m)
        }
    }

    private val HAS = Regex("[0-9]")
    /** 前面已经写了 alas / ala 的（“Alas 4:00”）一起换掉，不念两遍 */
    private val CLOCK = Regex("(?:(?<![A-Za-z])[Aa]las?[ -])?(?<![0-9:])(?<![0-9][.,])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![.,:]?[0-9])")
    private val AFTER_LETTER = Regex("(?<=[A-Za-z])([0-9]+)")
    private val NUM = Regex("(?<![0-9.,])([0-9]{1,3}(?:,[0-9]{3})+(?![0-9])|[0-9]+)(?:[.,]([0-9]+))?")
    private val PCT = Regex("[ \\t]*%")
    private val SPACES = Regex(" {2,}")

    private fun whole(s: String): String =
        if (s.length >= 9 || (s.length > 1 && s[0] == '0')) digits(s) else number(s.toLong())

    fun verbalize(text: String): String {
        if (!HAS.containsMatchIn(text)) return text
        var t = CLOCK.replace(text) { m -> clock(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }
        t = AFTER_LETTER.replace(t) { m -> " " + digits(m.groupValues[1]) }
        t = NUM.replace(t) { m ->
            val w = m.groupValues[1]
            val frac = m.groupValues[2]
            val head = if (',' in w) w.replace(",", "").let { if (it.length > 12) digits(it) else number(it.toLong()) } else whole(w)
            head + (if (frac.isNotEmpty()) " punto " + digits(frac) else "")
        }
        t = PCT.replace(t, " porsiyento")
        return SPACES.replace(t, " ").trim()
    }
}
