package com.offlinetranslator.app.tts

/**
 * 阿拉伯语朗读前把数字和拉丁字母写成阿拉伯文读法（D-001A）。
 *
 * arabic-bench 朗读实测：Supertonic 3 念阿拉伯语正文清楚（回听 19.6%），但句子里的阿拉伯数字和拉丁字母几乎全念错，
 * 例如“رحلتي رقم EK 307 إلى دبي، البوابة B12” → 回听成“إي كي تفهم السماء … بفلناش”。译成阿拉伯语的旅行句里航班号、
 * 登机口、时间、价格很常见，这些正是关键信息，所以朗读前先展开成文字（只影响念的声音，屏幕上的译文不变）。
 * 读法用标准阿拉伯语、阳性计数、不带格位元音（口语里大家都听得懂）。
 */
object ArabicSpoken {
    private val ONES = arrayOf(
        "صفر", "واحد", "اثنان", "ثلاثة", "أربعة", "خمسة", "ستة", "سبعة", "ثمانية", "تسعة",
        "عشرة", "أحد عشر", "اثنا عشر", "ثلاثة عشر", "أربعة عشر", "خمسة عشر", "ستة عشر", "سبعة عشر", "ثمانية عشر", "تسعة عشر",
    )
    private val TENS = arrayOf("", "", "عشرون", "ثلاثون", "أربعون", "خمسون", "ستون", "سبعون", "ثمانون", "تسعون")
    private val HUNDREDS = arrayOf("", "مئة", "مئتان", "ثلاثمئة", "أربعمئة", "خمسمئة", "ستمئة", "سبعمئة", "ثمانمئة", "تسعمئة")

    /** 拉丁字母的阿拉伯语读法（航班号、登机口、车牌常见） */
    private val LETTERS = mapOf(
        'A' to "إيه", 'B' to "بي", 'C' to "سي", 'D' to "دي", 'E' to "إي", 'F' to "إف", 'G' to "جي", 'H' to "إتش",
        'I' to "آي", 'J' to "جيه", 'K' to "كيه", 'L' to "إل", 'M' to "إم", 'N' to "إن", 'O' to "أو", 'P' to "بي",
        'Q' to "كيو", 'R' to "آر", 'S' to "إس", 'T' to "تي", 'U' to "يو", 'V' to "في", 'W' to "دبليو", 'X' to "إكس",
        'Y' to "واي", 'Z' to "زد",
    )

    private const val AR_DIGITS = "٠١٢٣٤٥٦٧٨٩"
    private const val FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹"

    /** 0–999 */
    private fun below1000(n: Int): String {
        val parts = ArrayList<String>(3)
        val h = n / 100
        val r = n % 100
        if (h > 0) parts += HUNDREDS[h]
        if (r in 1..19) parts += ONES[r]
        else if (r >= 20) parts += if (r % 10 == 0) TENS[r / 10] else "${ONES[r % 10]} و${TENS[r / 10]}"
        return if (parts.isEmpty()) ONES[0] else parts.joinToString(" و")
    }

    /** 整数读法（0 到 999,999,999）；超出范围逐位念 */
    fun number(n: Long): String {
        if (n < 0 || n > 999_999_999L) return n.toString().map { ONES[it - '0'] }.joinToString(" ")
        if (n < 1000) return below1000(n.toInt())
        val parts = ArrayList<String>(3)
        val millions = (n / 1_000_000).toInt()
        val thousands = ((n / 1000) % 1000).toInt()
        val rest = (n % 1000).toInt()
        if (millions > 0) parts += scale(millions, "مليون", "مليونان", "ملايين")
        if (thousands > 0) parts += scale(thousands, "ألف", "ألفان", "آلاف")
        if (rest > 0) parts += below1000(rest)
        return parts.joinToString(" و")
    }

    private fun scale(k: Int, one: String, two: String, few: String): String = when {
        k == 1 -> one
        k == 2 -> two
        k in 3..10 -> "${below1000(k)} $few"
        else -> "${below1000(k)} $one"
    }

    /** 一串数字：以 0 开头或超过 9 位（电话号码、编号）逐位念，否则按整数念 */
    private fun digits(s: String): String =
        if ((s.length > 1 && s[0] == '0') || s.length > 9) s.map { ONES[it - '0'] }.joinToString(" ")
        else number(s.toLong())

    private val TIME = Regex("(?<![0-9])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![0-9])")
    private val DECIMAL = Regex("(?<![0-9])([0-9]+)[.,٫]([0-9]+)(?![0-9])")
    private val GROUPED = Regex("(?<![0-9])([0-9]{1,3}(?:,[0-9]{3})+)(?![0-9])")
    private val NUM = Regex("[0-9]+")
    private val CODE = Regex("(?<![A-Za-z])([A-Z]{1,3})(?=[\\s-]?[0-9])|(?<=[0-9])([A-Z]{1,2})(?![A-Za-z])")

    /** 朗读用的文字：阿拉伯/波斯数字统一，时间、小数、千分位、编号里的大写字母、其余数字依次展开 */
    fun verbalize(text: String): String {
        var t = buildString(text.length) {
            for (c in text) append(
                when (c) {
                    in AR_DIGITS -> '0' + AR_DIGITS.indexOf(c)
                    in FA_DIGITS -> '0' + FA_DIGITS.indexOf(c)
                    else -> c
                },
            )
        }
        if (t.none { it in '0'..'9' }) return t
        val src = t
        t = TIME.replace(t) { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            // 前面已经写了“الساعة”（点钟）就不再加
            val lead = if (src.substring(0, m.range.first).trimEnd().endsWith("الساعة")) "" else "الساعة "
            lead + number(h.toLong()) + when (min) {
                0 -> ""
                30 -> " والنصف"
                15 -> " والربع"
                else -> " و${number(min.toLong())} دقيقة"
            }
        }
        t = GROUPED.replace(t) { m -> number(m.groupValues[1].replace(",", "").toLong()) }
        t = DECIMAL.replace(t) { m -> "${digits(m.groupValues[1])} فاصلة ${digits(m.groupValues[2])}" }
        t = CODE.replace(t) { m -> (m.groupValues[1] + m.groupValues[2]).map { LETTERS[it] ?: it.toString() }.joinToString(" ") + " " }
        t = NUM.replace(t) { m -> " ${digits(m.value)} " }
        return t.replace(Regex("[ \\t]{2,}"), " ").replace(Regex(" +([.,،؛؟!?])"), "$1").trim()
    }
}
