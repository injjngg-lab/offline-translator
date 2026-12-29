package com.offlinetranslator.app.lang.es

/**
 * 西班牙语朗读前把数字写成西语词（D-001SP，思路同 俄语 RussianSpoken）。只影响念的声音，屏幕上的译文不变。
 *
 * 规则和对照实现 tests/lang/shared/es_pt_spoken.py 一样（那边和 num2words 逐个比过 0–10 万）：
 * 钟点 7:40 → «siete cuarenta»、9:05 → «nueve cero cinco»（整点只念小时）；千位分隔 1.250 / 1,250 → 1250；
 * 小数 38,5 → «treinta y ocho coma cinco»（写点的念 punto）；% → «por ciento»；
 * 其余整数按基数词，mil / millones 前 uno 缩成 un（veintiún mil、treinta y un mil）。
 */
object EsSpoken {
    private val ONES = arrayOf(
        "cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce", "trece",
        "catorce", "quince", "dieciséis", "diecisiete", "dieciocho", "diecinueve", "veinte", "veintiuno", "veintidós",
        "veintitrés", "veinticuatro", "veinticinco", "veintiséis", "veintisiete", "veintiocho", "veintinueve",
    )
    private val TENS = arrayOf("", "", "", "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa")
    private val HUNDREDS = arrayOf("", "ciento", "doscientos", "trescientos", "cuatrocientos", "quinientos", "seiscientos",
        "setecientos", "ochocientos", "novecientos")

    /** 1–999；apoc=true 表示后面跟 mil / millones：uno → un、veintiuno → veintiún */
    private fun below1000(n: Int, apoc: Boolean = false): String {
        if (n == 100) return "cien"
        val out = ArrayList<String>(2)
        val h = n / 100
        val r = n % 100
        if (h > 0) out += HUNDREDS[h]
        if (r in 1..29) {
            out += when {
                apoc && r == 1 -> "un"
                apoc && r == 21 -> "veintiún"
                else -> ONES[r]
            }
        } else if (r >= 30) {
            val u = r % 10
            out += TENS[r / 10] + if (u > 0) " y " + (if (apoc && u == 1) "un" else ONES[u]) else ""
        }
        return out.joinToString(" ")
    }

    private fun thousands(n: Int): String = if (n == 1) "mil" else below1000(n, true) + " mil"

    /** 非负整数 → 西语基数词；超过 999 999 999 999 的原样返回数字 */
    fun number(n: Long): String {
        if (n == 0L) return ONES[0]
        if (n < 0 || n > 999_999_999_999L) return n.toString()
        val mm = n / 1_000_000L
        val th = ((n % 1_000_000L) / 1000L).toInt()
        val u = (n % 1000L).toInt()
        val out = ArrayList<String>(3)
        if (mm == 1L) out += "un millón"
        else if (mm > 1L) {   // 百万这一段自己可以上千（mil millones）
            val seg = ArrayList<String>(2)
            val mth = (mm / 1000L).toInt()
            val mu = (mm % 1000L).toInt()
            if (mth > 0) seg += thousands(mth)
            if (mu > 0) seg += below1000(mu, true)
            out += seg.joinToString(" ") + " millones"
        }
        if (th > 0) out += thousands(th)
        if (u > 0) out += below1000(u)
        return out.joinToString(" ")
    }

    /** 航班号、门牌这类字母后面紧跟的数字：一个一个念（AM583 → AM cinco ocho tres） */
    private val CODE = Regex("""(?<=[A-Za-z])(\d+)""")
    private val PERCENT = Regex("""(?<=\d)\s?%""")
    private val CLOCK = Regex("""(?<!\d)(\d{1,2}):(\d{2})(?!\d)""")
    private val THOUSANDS = Regex("""(?<![\d.,])(\d{1,3})((?:[.,]\d{3})+)(?!\d)""")
    private val DECIMAL = Regex("""(\d+)([.,])(\d{1,2})(?!\d)""")
    private val DIGITS = Regex("""\d+""")
    private val SEP = Regex("""[.,]""")

    private fun n(s: String): String = if (s.length <= 12) s.toLongOrNull()?.let { number(it) } ?: s else s

    fun verbalize(text: String): String {
        if (text.none { it.isDigit() }) return text
        var t = CODE.replace(text) { m -> " " + m.value.map { ONES[it - '0'] }.joinToString(" ") }
        if (t.none { it.isDigit() }) return t
        t = PERCENT.replace(t, " por ciento")
        t = CLOCK.replace(t) { m ->
            val (h, mm) = m.destructured
            when {
                mm == "00" -> n(h)
                mm[0] == '0' -> "${n(h)} cero ${n(mm)}"
                else -> "${n(h)} ${n(mm)}"
            }
        }
        t = THOUSANDS.replace(t) { m -> m.groupValues[1] + SEP.replace(m.groupValues[2], "") }
        t = DECIMAL.replace(t) { m -> "${n(m.groupValues[1])} ${if (m.groupValues[2] == ",") "coma" else "punto"} ${n(m.groupValues[3])}" }
        return DIGITS.replace(t) { m -> n(m.value) }
    }
}
