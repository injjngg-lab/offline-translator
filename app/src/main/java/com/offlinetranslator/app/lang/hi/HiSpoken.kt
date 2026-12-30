package com.offlinetranslator.app.lang.hi

/**
 * 印地语朗读前把数字写成读法（D-001MC，12-30 模型调用核对）。只影响念的声音，屏幕上的译文不变。
 * 和电脑上的对照实现 tests/lang/hi/hi_spoken.py 逐字一样（期望值 lang/hi/spoken_expected.json，HiSpokenTest 核对）。
 * 起因：Supertonic 3 念印地语时阿拉伯数字原样给它，40 句只有 6 句数字念对（念成听不懂的音），写成数词后 22/40（回听打分只认数字，实际更好）。
 * 规则：0–99 查表（每个都不规则）；सौ / हज़ार / लाख / करोड़（印度计数，1,00,000 和 100,000 都认）；钟点 10:30 → दस बजकर तीस मिनट、
 * 整点 → दस बजे（后面原有的 बजे 并掉）；₹/Rs → रुपये、पैसे；小数 → दशमलव + 逐位；% → प्रतिशत；电话、编号、拉丁字母后的数字逐位念。
 */
object HiSpoken {
    private val TABLE = ("शून्य एक दो तीन चार पाँच छह सात आठ नौ दस ग्यारह बारह तेरह चौदह पंद्रह सोलह सत्रह अठारह उन्नीस बीस " +
        "इक्कीस बाईस तेईस चौबीस पच्चीस छब्बीस सत्ताईस अट्ठाईस उनतीस तीस इकतीस बत्तीस तैंतीस चौंतीस पैंतीस छत्तीस सैंतीस अड़तीस उनतालीस चालीस " +
        "इकतालीस बयालीस तैंतालीस चवालीस पैंतालीस छियालीस सैंतालीस अड़तालीस उनचास पचास इक्यावन बावन तिरपन चौवन पचपन छप्पन सत्तावन अट्ठावन उनसठ साठ " +
        "इकसठ बासठ तिरसठ चौंसठ पैंसठ छियासठ सड़सठ अड़सठ उनहत्तर सत्तर इकहत्तर बहत्तर तिहत्तर चौहत्तर पचहत्तर छिहत्तर सतहत्तर अठहत्तर उन्यासी अस्सी " +
        "इक्यासी बयासी तिरासी चौरासी पचासी छियासी सत्तासी अट्ठासी नवासी नब्बे इक्यानवे बानवे तिरानवे चौरानवे पंचानवे छियानवे सत्तानवे अट्ठानवे निन्यानवे").split(" ")

    /** 再大逐位念 */
    private const val MAX = 9_999_999_999L

    private fun below1000(n: Int): String {
        val out = ArrayList<String>()
        if (n / 100 > 0) out.add(TABLE[n / 100] + " सौ")
        if (n % 100 > 0) out.add(TABLE[n % 100])
        return out.joinToString(" ")
    }

    fun number(n: Long): String {
        if (n < 100) return TABLE[n.toInt()]
        if (n > MAX) return digits(n.toString())
        val parts = ArrayList<String>()
        val cr = (n / 10_000_000).toInt()
        if (cr > 0) parts.add(below1000(cr) + " करोड़")
        for ((div, name) in listOf(100_000L to "लाख", 1000L to "हज़ार")) {
            val q = (n / div % 100).toInt()
            if (q > 0) parts.add(TABLE[q] + " " + name)
        }
        val rest = (n % 1000).toInt()
        if (rest > 0) parts.add(below1000(rest))
        return parts.joinToString(" ")
    }

    fun digits(s: String): String = s.filter { it in '0'..'9' }.map { TABLE[it - '0'] }.joinToString(" ")

    private val HAS = Regex("[0-9०-९]")
    private val CLOCK = Regex("(?<![0-9:.,])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![.,:]?[0-9])( ?बजे)?")
    private val RUPEE = Regex("(?:₹|\\bRs\\.?|\\bINR)\\s?([0-9]{1,3}(?:,[0-9]{2,3})+|[0-9]+)(?:\\.([0-9]{1,2}))?(?![0-9])( ?(?:रुपये|रुपए|रुपया))?")
    private val PHONE = Regex("(?<![0-9.,])[0-9]{2,5}(?:[- ][0-9]{2,8}){1,3}(?![0-9.,]?[0-9])")
    private val AFTER_LETTER = Regex("(?<=[A-Za-z])([0-9]+)")
    private val NUM = Regex("(?<![0-9.,])([0-9]{1,3}(?:,[0-9]{2,3})+(?![0-9])|[0-9]+)(?:\\.([0-9]+))?")
    private val PCT = Regex("[ \\t]*%")
    private val SPACES = Regex(" {2,}")

    private fun whole(s: String): String =
        if (s.length >= 9 || (s.length > 1 && s[0] == '0')) digits(s) else number(s.toLong())

    private fun amount(s: String): String = s.replace(",", "").let { if (it.length > 10 || it.toLong() > MAX) digits(it) else number(it.toLong()) }

    private fun phone(s: String): String {
        val n = s.count { it in '0'..'9' }
        return if (n >= 10 || (s[0] == '0' && n >= 9)) digits(s) else s
    }

    fun verbalize(text: String): String {
        if (!HAS.containsMatchIn(text)) return text
        var t = buildString(text.length) { for (c in text) append(if (c in '०'..'९') '0' + (c - '०') else c) }
        t = CLOCK.replace(t) { m ->
            val h = m.groupValues[1].toLong()
            val mi = m.groupValues[2].toLong()
            if (mi == 0L) number(h) + " बजे" else number(h) + " बजकर " + number(mi) + " मिनट"
        }
        t = RUPEE.replace(t) { m ->
            val w = m.groupValues[1]
            val p = m.groupValues[2]
            val c = if (p.isEmpty()) 0L else (if (p.length == 2) p else p + "0").toLong()
            if (w.replace(",", "").all { it == '0' } && c > 0) number(c) + " पैसे"
            else amount(w) + " रुपये" + (if (c > 0) " " + number(c) + " पैसे" else "")
        }
        t = PHONE.replace(t) { m -> phone(m.value) }
        t = AFTER_LETTER.replace(t) { m -> " " + digits(m.groupValues[1]) }
        t = NUM.replace(t) { m ->
            val w = m.groupValues[1]
            val frac = m.groupValues[2]
            (if (',' in w) amount(w) else whole(w)) + (if (frac.isNotEmpty()) " दशमलव " + digits(frac) else "")
        }
        t = PCT.replace(t, " प्रतिशत")
        return SPACES.replace(t, " ").trim()
    }
}
