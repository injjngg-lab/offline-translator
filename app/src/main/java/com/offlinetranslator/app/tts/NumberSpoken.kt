package com.offlinetranslator.app.tts

import java.text.Normalizer

/**
 * 朗读前把数字（和编号里的拉丁字母）写成本语言读法（H1，D-008J；同 [ArabicSpoken]、俄语 D-001R 的思路）。
 * 只影响念的声音，屏幕上的译文不变。规则和 tests/bench/number_spoken.py 逐字一致（G-mirror，
 * NumberSpokenTest 按 app/src/test/resources/number_spoken_expected.json 核对）。
 *
 * 为什么要（tests/bench/number_tts.py，每语 80 句价格/钟点/电话/航班号/日期/百分比/小数/年份/房号/距离，念完再听回来）：
 * - 老挝、泰语 MMS 按字母念，阿拉伯数字和拉丁字母整个跳过，原样念数字 100% 丢。
 * - 中文 Matcha 数字自己念得对，但拉丁字母（CA123、B12）和 % 被跳过。
 * - 英日韩越 Supertonic 3 直接念阿拉伯数字常错：年份念成两位、四位数丢“一千”、日韩一半以上的句子数字听错。
 */
object NumberSpoken {
    /** 这些语言朗读前要先写读法（阿拉伯语、俄语各有自己的） */
    val LANGS = setOf("en", "zh", "ja", "ko", "vi", "th", "lo")

    fun verbalize(text: String, lang: String): String = when (lang) {
        "en" -> en(text)
        "zh" -> zh(text)
        "ja" -> ja(text)
        "ko" -> ko(text)
        "vi" -> vi(text)
        "th", "lo" -> thLo(text, if (lang == "th") TH else LO)
        else -> text
    }

    // ---------- 共用 ----------
    /** \d、\s、\b 按 Unicode 算（和 Python re 一致）。安卓的 ICU 正则不认 (?U)（模拟器上类初始化就报 PatternSyntaxException），
     *  ICU 默认就按 Unicode 算，所以编不过时去掉 (?U) 再编。 */
    private fun rx(p: String, vararg o: RegexOption): Regex =
        try { Regex("(?U)$p", o.toSet()) } catch (e: java.util.regex.PatternSyntaxException) { Regex(p, o.toSet()) }

    private val THOUSANDS = rx("""(?<=\d),(?=\d{3}(?!\d))""")
    private val PHONE = rx("""(?<![\d.])(?:0\d+(?:[ \-]\d+)*|\d+(?:[ \-]\d+)+)(?!\d|\.\d)""")
    private val DECIMAL = rx("""(\d+)\.(\d+)""")
    private val INT = rx("""\d+""")
    private val SPACES = rx("""\s+""")
    private val SPACE_PUNCT = rx("""\s+([.,!?])""")
    private val LATIN = Regex("[A-Za-z]")

    private fun digitOf(c: Char) = Character.digit(c, 10)

    private class TL(
        val d: List<String>, val ten: String, val twenty: String, val et: String, val hundred: String, val thousand: String,
        val tenk: String?, val hundredk: String?, val million: String,
        val hour: String, val minute: String, val month: String, val point: String, val percent: String,
        val letters: List<String>,
        val words: Map<String, String> = emptyMap(),
    )

    private val LO = TL(
        d = listOf("ສູນ", "ໜຶ່ງ", "ສອງ", "ສາມ", "ສີ່", "ຫ້າ", "ຫົກ", "ເຈັດ", "ແປດ", "ເກົ້າ"),
        ten = "ສິບ", twenty = "ຊາວ", et = "ເອັດ", hundred = "ຮ້ອຍ", thousand = "ພັນ", tenk = null, hundredk = null, million = "ລ້ານ",
        hour = "ໂມງ", minute = "ນາທີ", month = "ເດືອນ", point = "ຈຸດ", percent = "ເປີເຊັນ",
        letters = listOf("ເອ", "ບີ", "ຊີ", "ດີ", "ອີ", "ເອັຟ", "ຈີ", "ເອັຊ", "ໄອ", "ເຈ", "ເຄ", "ແອລ", "ເອັມ", "ເອັນ", "ໂອ",
            "ພີ", "ຄິວ", "ອາ", "ເອັສ", "ທີ", "ຢູ", "ວີ", "ດັບເບິລຢູ", "ເອັກ", "ວາຍ", "ແຊັດ"),
        // D-002LO：MMS 老挝语不认拉丁字母，译文里夹的英文词（WeChat、WiFi、Facebook……）整个跳过不念；常见的写成老挝语读法，
        // 不在表里的 4 个字母以上按字母念；与 number_spoken.py 的 words 一致
        words = mapOf("wechat" to "ວີແຊັດ", "wifi" to "ວາຍຟາຍ", "facebook" to "ເຟສບຸກ", "whatsapp" to "ວັອດແອັບ", "line" to "ລາຍ", "tiktok" to "ຕິກຕັອກ", "youtube" to "ຢູທູບ", "google" to "ກູໂກ", "taxi" to "ແທັກຊີ", "karaoke" to "ຄາລາໂອເກະ", "email" to "ອີເມວ", "online" to "ອອນລາຍ", "internet" to "ອິນເຕີເນັດ", "check" to "ເຊັກ", "out" to "ເອົ້າ", "in" to "ອິນ", "apple" to "ແອັບເປິ້ນ", "iphone" to "ໄອໂຟນ", "android" to "ແອນດອຍ", "sexy" to "ເຊັກຊີ", "visa" to "ວີຊາ", "shopping" to "ຊັອບປິ້ງ", "pizza" to "ພິດຊ່າ", "menu" to "ເມນູ", "grab" to "ແກັບ", "loca" to "ໂລກ້າ", "bluetooth" to "ບລູທູດ", "selfie" to "ເຊວຟີ", "video" to "ວິດີໂອ", "live" to "ລາຍ", "zoom" to "ຊູມ", "orgasm" to "ຈຸດສຸດຍອດ", "ok" to "ໂອເຄ", "okay" to "ໂອເຄ", "bye" to "ບາຍ", "app" to "ແອັບ", "sim" to "ຊິມ", "bar" to "ບາ", "spa" to "ສະປາ", "gym" to "ຍິມ", "hi" to "ຮາຍ", "hello" to "ເຮລໂລ", "sorry" to "ຊໍລີ", "happy" to "ແຮັບປີ້", "party" to "ປາຕີ້", "free" to "ຟລີ", "sale" to "ເຊວ", "size" to "ໄຊສ", "code" to "ໂຄດ", "qr" to "ຄິວອາ"),
    )
    private val TH = TL(
        d = listOf("ศูนย์", "หนึ่ง", "สอง", "สาม", "สี่", "ห้า", "หก", "เจ็ด", "แปด", "เก้า"),
        ten = "สิบ", twenty = "ยี่สิบ", et = "เอ็ด", hundred = "ร้อย", thousand = "พัน", tenk = "หมื่น", hundredk = "แสน", million = "ล้าน",
        hour = "นาฬิกา", minute = "นาที", month = "เดือน", point = "จุด", percent = "เปอร์เซ็นต์",
        letters = listOf("เอ", "บี", "ซี", "ดี", "อี", "เอฟ", "จี", "เอช", "ไอ", "เจ", "เค", "แอล", "เอ็ม", "เอ็น", "โอ",
            "พี", "คิว", "อาร์", "เอส", "ที", "ยู", "วี", "ดับเบิลยู", "เอ็กซ์", "วาย", "แซด"),
    )

    // ---------- 老挝、泰 ----------
    private fun tlBelowMillion(n0: Long, w: TL): String {
        val out = StringBuilder()
        var rest = n0
        val places: List<Pair<Long, String>>
        if (w.tenk == null) {          // 老挝语：千以上按“几百几十几 ພັນ”（20000 = ຊາວພັນ）
            val q = rest / 1000
            rest %= 1000
            if (q > 0) out.append(tlBelowMillion(q, w)).append(w.thousand)
            places = listOf(100L to w.hundred)
        } else {
            places = listOf(100000L to w.hundredk!!, 10000L to w.tenk, 1000L to w.thousand, 100L to w.hundred)
        }
        for ((v, word) in places) {
            val q = rest / v
            rest %= v
            if (q > 0) out.append(w.d[q.toInt()]).append(word)
        }
        val t = (rest / 10).toInt()
        val u = (rest % 10).toInt()
        when {
            t == 1 -> out.append(w.ten)
            t == 2 -> out.append(w.twenty)
            t > 2 -> out.append(w.d[t]).append(w.ten)
        }
        if (u > 0) out.append(if (u == 1 && n0 > 10) w.et else w.d[u])
        return out.toString()
    }

    private fun tlNumber(n: Long, w: TL): String {
        if (n == 0L) return w.d[0]
        if (n < 1_000_000L) return tlBelowMillion(n, w)
        val hi = n / 1_000_000L
        val lo = n % 1_000_000L
        return tlNumber(hi, w) + w.million + (if (lo > 0) tlBelowMillion(lo, w) else "")
    }

    private fun tlDigitwise(s: String, w: TL) = s.filter { it.isDigit() }.map { w.d[digitOf(it)] }.joinToString(" ")
    private fun tlN(s: String, w: TL) = if (s.length <= 12) tlNumber(s.toLong(), w) else tlDigitwise(s, w)

    private const val LOCAL_DIGITS = "໐໑໒໓໔໕໖໗໘໙๐๑๒๓๔๕๖๗๘๙"
    private val TL_CLOCK = rx("""(?<![\d.])(\d{1,2}):(\d{2})(?!\d)""")
    private val TL_DATE = rx("""(?<![\d./])(\d{1,2})/(\d{1,2})(?![\d/])""")
    private val TL_WORD = rx("""(?<![A-Za-z])[A-Za-z]{2,}(?![A-Za-z])""")
    private val TL_CODE = rx("""(?<![A-Za-z])([A-Za-z]{1,3})[ \-]?(\d*)(?![A-Za-z])""")
    private val TL_PERCENT = rx("""\s*%""")
    private val NON_DIGIT = rx("""\D""")

    private fun thLo(text0: String, w: TL): String {
        // MMS 的字表里没有合写的 ำ/ຳ 和 ໜ/ໝ（“ทำ”“น้ำ”“ໜຶ່ງ”“ທັງໝົດ”会丢音），NFKC 拆成字表里有的 ํา/ໍາ、ຫນ/ຫມ（读音不变）
        val text = Normalizer.normalize(text0, Normalizer.Form.NFKC)
        var t = String(CharArray(text.length) { i ->
            val c = text[i]
            val k = LOCAL_DIGITS.indexOf(c)
            if (k >= 0) '0' + (k % 10) else c
        })
        if (t.none { it.isDigit() } && !LATIN.containsMatchIn(t)) return text
        t = THOUSANDS.replace(t, "")
        t = TL_CLOCK.replace(t) { m ->
            val (h, mm) = m.destructured
            " ${tlN(h, w)} ${w.hour}" + (if (mm == "00") "" else " ${tlN(mm, w)} ${w.minute}") + " "
        }
        t = TL_DATE.replace(t) { m -> " ${tlN(m.groupValues[1], w)} ${w.month} ${tlN(m.groupValues[2], w)} " }
        t = PHONE.replace(t) { m ->
            val s = m.value
            val dig = NON_DIGIT.replace(s, "")
            if (s.startsWith("0") && dig.length >= 2 || dig.length >= 7) " ${tlDigitwise(dig, w)} " else s
        }
        if (w.words.isNotEmpty()) {
            t = TL_WORD.replace(t) { m ->
                val x = m.value.lowercase()
                w.words[x]?.let { " $it " }
                    ?: if (x.length >= 4) " " + x.map { w.letters[it - 'a'] }.joinToString(" ") + " " else m.value
            }
        }
        t = TL_CODE.replace(t) { m ->
            val letters = m.groupValues[1].lowercase().map { w.letters[it - 'a'] }.joinToString(" ")
            val num = m.groupValues[2]
            if (num.isEmpty()) " $letters " else " $letters ${if (num.length >= 3) tlDigitwise(num, w) else tlN(num, w)} "
        }
        t = DECIMAL.replace(t) { m -> "${tlN(m.groupValues[1], w)} ${w.point} ${tlDigitwise(m.groupValues[2], w)}" }
        t = TL_PERCENT.replace(t, " " + w.percent)
        t = INT.replace(t) { m -> tlN(m.value, w) }
        t = Normalizer.normalize(t, Normalizer.Form.NFKC)   // 写进去的读法里也有 ໜ（ໜຶ່ງ），同样拆开
        return SPACE_PUNCT.replace(SPACES.replace(t, " "), "$1").trim()
    }

    // ---------- 英语 ----------
    private val EN_ONES = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val EN_TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val EN_ORD = mapOf("one" to "first", "two" to "second", "three" to "third", "five" to "fifth", "eight" to "eighth",
        "nine" to "ninth", "twelve" to "twelfth")

    private fun enBelow1000(n0: Int): String {
        var n = n0
        val out = ArrayList<String>(2)
        if (n >= 100) {
            out += EN_ONES[n / 100] + " hundred"
            n %= 100
        }
        if (n >= 20) out += EN_TENS[n / 10] + (if (n % 10 > 0) "-" + EN_ONES[n % 10] else "")
        else if (n > 0) out += EN_ONES[n]
        return out.joinToString(" ")
    }

    fun enNumber(n0: Long): String {
        if (n0 == 0L) return "zero"
        var n = n0
        val parts = ArrayList<String>(4)
        for ((v, name) in listOf(1_000_000_000L to "billion", 1_000_000L to "million", 1000L to "thousand")) {
            if (n >= v) {
                parts += enBelow1000((n / v).toInt()) + " " + name
                n %= v
            }
        }
        if (n > 0) parts += enBelow1000(n.toInt())
        return parts.joinToString(" ")
    }

    private fun enPair(n: Int) = if (n < 10) "oh " + EN_ONES[n] else enNumber(n.toLong())

    private fun enYear(n: Int): String {
        val hi = n / 100
        val lo = n % 100
        if (n in 2000..2009) return "two thousand" + (if (lo > 0) " " + EN_ONES[lo] else "")
        return enNumber(hi.toLong()) + (if (lo == 0) " hundred" else " " + enPair(lo))
    }

    private fun enOrdinal(n: Long): String {
        val w = enNumber(n)
        val lastToken = w.substringAfterLast(' ')
        val sep = if ('-' in lastToken) "-" else " "
        val i = w.lastIndexOf(sep)
        val head = if (i >= 0) w.substring(0, i) else ""
        val glue = if (i >= 0) sep else ""
        var last = if (i >= 0) w.substring(i + 1) else w
        last = when {
            last in EN_ORD -> EN_ORD.getValue(last)
            last.endsWith("y") -> last.dropLast(1) + "ieth"
            else -> last + "th"
        }
        return head + glue + last
    }

    private fun enDigits(s: String) = s.filter { it.isDigit() }.map { EN_ONES[digitOf(it)] }.joinToString(" ")
    private fun enN(s: String) = if (s.length <= 12) enNumber(s.toLong()) else enDigits(s)

    private val EN_LETTERS = rx("""(?<![A-Za-z])([A-Z]{1,3})(\d{3,})(?![\dA-Za-z])""")
    private val EN_CLOCK = rx("""(?<![\d.])(\d{1,2}):(\d{2})(?!\d)(\s*(?:[ap]\.?m\.?)?)""", RegexOption.IGNORE_CASE)
    private val EN_ORDINAL = rx("""(?<![\d.])(\d+)(?:st|nd|rd|th)\b""")
    private val EN_YEAR = rx("""(?i)\b(in|since|year|from|until|till|by|before|after|around|of|born|back to)(\s+)(1[1-9]\d\d|20\d\d)\b(?![.,]\d|\s*%)""")
    private val LETTER_DIGIT = rx("""(?<=[A-Za-z])(?=\d)""")
    private val EN_PERCENT = rx("""(\d+)\s*%""")

    private fun en(text: String): String {
        if (text.none { it.isDigit() }) return text
        var t = THOUSANDS.replace(text, "")
        t = EN_CLOCK.replace(t) { m ->
            val (h, mm, ampm) = m.destructured
            enNumber(h.toLong()) + when {
                mm == "00" && ampm.isBlank() -> " o'clock"
                mm == "00" -> ""
                else -> " " + enPair(mm.toInt())
            } + ampm
        }
        t = PHONE.replace(t) { m ->
            val dig = NON_DIGIT.replace(m.value, "")
            if ((m.value.startsWith("0") && dig.length >= 3) || dig.length >= 7) enDigits(dig) else m.value
        }
        t = EN_LETTERS.replace(t) { m -> m.groupValues[1].toList().joinToString(" ") + " " + enDigits(m.groupValues[2]) }
        t = EN_ORDINAL.replace(t) { m -> enOrdinal(m.groupValues[1].toLong()) }
        t = EN_YEAR.replace(t) { m -> m.groupValues[1] + m.groupValues[2] + enYear(m.groupValues[3].toInt()) }
        t = LETTER_DIGIT.replace(t, " ")
        t = DECIMAL.replace(t) { m -> "${enN(m.groupValues[1])} point ${enDigits(m.groupValues[2])}" }
        t = EN_PERCENT.replace(t) { m -> m.groupValues[1] + " percent" }
        t = INT.replace(t) { m -> enN(m.value) }
        return t
    }

    // ---------- 中文：数字由 Matcha 自带规则念；拉丁字母和 % 会被跳过 ----------
    private val ZH_LETTER = mapOf(
        'A' to "诶", 'B' to "比", 'C' to "西", 'D' to "迪", 'E' to "伊", 'F' to "艾弗", 'G' to "吉", 'H' to "艾尺", 'I' to "艾", 'J' to "杰",
        'K' to "开", 'L' to "艾勒", 'M' to "艾姆", 'N' to "恩", 'O' to "欧", 'P' to "皮", 'Q' to "丘", 'R' to "阿尔", 'S' to "艾斯", 'T' to "提",
        'U' to "优", 'V' to "维", 'W' to "达不溜", 'X' to "艾克斯", 'Y' to "歪", 'Z' to "贼",
    )
    private val ZH_PERCENT = rx("""(\d+(?:\.\d+)?)\s*[%％]""")
    /** 只换“像编号的”字母：全大写 1–4 个、或紧挨着数字的（CA123、B12、5G）；普通英文单词不动 */
    private val ZH_CODE = rx("""(?<![A-Za-z])(?:[A-Z]{1,4}(?![a-z])|[A-Za-z]{1,3}(?=\d)|(?<=\d)[A-Za-z]{1,2})(?![A-Za-z])""")

    private fun zh(text: String): String {
        var t = ZH_PERCENT.replace(text) { m -> "百分之" + m.groupValues[1] }
        t = ZH_CODE.replace(t) { m -> m.value.uppercase().map { ZH_LETTER.getValue(it) }.joinToString("") }
        return t
    }

    // ---------- 日语：写成假名读法 ----------
    private val JA_D = listOf("ゼロ", "いち", "に", "さん", "よん", "ご", "ろく", "なな", "はち", "きゅう")
    private val JA_100 = mapOf(1 to "ひゃく", 3 to "さんびゃく", 6 to "ろっぴゃく", 8 to "はっぴゃく")
    private val JA_1000 = mapOf(1 to "せん", 3 to "さんぜん", 8 to "はっせん")
    private val JA_HOUR = mapOf(4 to "よ", 7 to "しち", 9 to "く")
    private val JA_MONTH = mapOf(4 to "し", 7 to "しち", 9 to "く")
    private val JA_DAY = mapOf(1 to "ついたち", 2 to "ふつか", 3 to "みっか", 4 to "よっか", 5 to "いつか", 6 to "むいか", 7 to "なのか",
        8 to "ようか", 9 to "ここのか", 10 to "とおか", 14 to "じゅうよっか", 20 to "はつか", 24 to "にじゅうよっか")
    private val JA_FUN = mapOf(1 to "いっぷん", 3 to "さんぷん", 4 to "よんぷん", 6 to "ろっぷん", 8 to "はっぷん")

    private fun jaBelow10000(n0: Int): String {
        var n = n0
        val out = StringBuilder()
        val k = n / 1000; n %= 1000
        if (k > 0) out.append(JA_1000[k] ?: (JA_D[k] + "せん"))
        val h = n / 100; n %= 100
        if (h > 0) out.append(JA_100[h] ?: (JA_D[h] + "ひゃく"))
        val t = n / 10
        val u = n % 10
        if (t > 0) out.append(if (t == 1) "" else JA_D[t]).append("じゅう")
        if (u > 0) out.append(JA_D[u])
        return out.toString()
    }

    fun jaNumber(n0: Long): String {
        if (n0 == 0L) return "ゼロ"
        var n = n0
        val out = StringBuilder()
        for ((v, name) in listOf(1_000_000_000_000L to "ちょう", 100_000_000L to "おく", 10_000L to "まん")) {
            val q = n / v
            n %= v
            if (q > 0) out.append(if (q == 1L) "いち" else jaBelow10000(q.toInt())).append(name)
        }
        if (n > 0) out.append(jaBelow10000(n.toInt()))
        return out.toString()
    }

    private fun jaMinute(m: Int): String {
        val t = m / 10
        val u = m % 10
        val head = if (t > 0) (if (t == 1) "" else JA_D[t]) + "じゅう" else ""
        if (u == 0) return if (t > 0) (if (t <= 1) "" else JA_D[t]) + "じゅっぷん" else "ゼロふん"
        return head + (JA_FUN[u] ?: (JA_D[u] + "ふん"))
    }

    private fun jaHour(h: Int) = (JA_HOUR[h] ?: jaNumber(h.toLong())) + "じ"
    private fun jaN(s: String) = if (s.length <= 12) jaNumber(s.toLong()) else jaDigits(s)
    private fun jaDigits(s: String) = s.filter { it.isDigit() }.map { JA_D[digitOf(it)] }.joinToString("")

    private val JA_HM = rx("""(\d{1,2})時(\d{1,2})分""")
    private val JA_CLOCK = rx("""(?<![\d.])(\d{1,2}):(\d{2})(?!\d)""")
    private val JA_H = rx("""(\d{1,2})時""")
    private val JA_M = rx("""(\d{1,2})分""")
    private val JA_MON = rx("""(\d{1,2})月""")
    private val JA_DAYRE = rx("""(\d{1,2})日""")
    private val GROUP_SPLIT = Regex("[ \\-]")
    private val AFTER_LETTERS_3 = rx("""(?<=[A-Za-z])(\d{3,})""")
    private val JA_PERCENT = rx("""(\d+)\s*[%％]""")

    private fun ja(text: String): String {
        if (text.none { it.isDigit() }) return text
        var t = Normalizer.normalize(text, Normalizer.Form.NFKC)
        t = THOUSANDS.replace(t, "")
        t = JA_HM.replace(t) { m -> jaHour(m.groupValues[1].toInt()) + jaMinute(m.groupValues[2].toInt()) }
        t = JA_CLOCK.replace(t) { m -> jaHour(m.groupValues[1].toInt()) + (if (m.groupValues[2] == "00") "" else jaMinute(m.groupValues[2].toInt())) }
        t = JA_H.replace(t) { m -> jaHour(m.groupValues[1].toInt()) }
        t = JA_M.replace(t) { m -> jaMinute(m.groupValues[1].toInt()) }
        t = JA_MON.replace(t) { m -> m.groupValues[1].toInt().let { (JA_MONTH[it] ?: jaNumber(it.toLong())) + "がつ" } }
        t = JA_DAYRE.replace(t) { m -> m.groupValues[1].toInt().let { JA_DAY[it] ?: (jaNumber(it.toLong()) + "にち") } }
        t = PHONE.replace(t) { m ->
            val groups = m.value.split(GROUP_SPLIT)
            val dig = groups.joinToString("")
            if ((dig.startsWith("0") && dig.length >= 3) || dig.length >= 7) groups.filter { it.isNotEmpty() }.joinToString("の") { jaDigits(it) }
            else m.value
        }
        t = AFTER_LETTERS_3.replace(t) { m -> jaDigits(m.groupValues[1]) }
        t = DECIMAL.replace(t) { m -> jaN(m.groupValues[1]) + "てん" + jaDigits(m.groupValues[2]) }
        t = JA_PERCENT.replace(t) { m -> jaN(m.groupValues[1]) + "パーセント" }
        t = INT.replace(t) { m -> jaN(m.value) }
        return t
    }

    // ---------- 韩语：汉字词数字 + 固有词数字（시/장/명/개/살… 99 以内） ----------
    private val KO_D = listOf("영", "일", "이", "삼", "사", "오", "육", "칠", "팔", "구")
    private val KO_PHONE_D = listOf("공") + KO_D.drop(1)
    private val KO_NATIVE_1 = listOf("", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉")
    private val KO_NATIVE_10 = listOf("", "열", "스물", "서른", "마흔", "쉰", "예순", "일흔", "여든", "아흔")
    private val KO_NATIVE_COUNTERS = listOf("시간", "시", "장", "명", "개", "살", "잔", "병", "마리", "권", "대", "사람")

    private fun koBelow10000(n0: Int): String {
        var n = n0
        val out = StringBuilder()
        for ((v, name) in listOf(1000 to "천", 100 to "백", 10 to "십")) {
            val q = n / v
            n %= v
            if (q > 0) out.append(if (q == 1) "" else KO_D[q]).append(name)
        }
        if (n > 0) out.append(KO_D[n])
        return out.toString()
    }

    fun koNumber(n0: Long): String {
        if (n0 == 0L) return "영"
        var n = n0
        val out = StringBuilder()
        for ((v, name) in listOf(1_000_000_000_000L to "조", 100_000_000L to "억", 10_000L to "만")) {
            val q = n / v
            n %= v
            if (q > 0) out.append(if (q == 1L && v == 10_000L) "" else koBelow10000(q.toInt())).append(name).append(' ')
        }
        if (n > 0) out.append(koBelow10000(n.toInt()))
        return out.toString().trim()
    }

    private fun koNative(n: Int): String = if (n == 20) "스무" else KO_NATIVE_10[n / 10] + KO_NATIVE_1[n % 10]
    private fun koN(s: String) = if (s.length <= 12) koNumber(s.toLong()) else koDigits(s)
    private fun koDigits(s: String, d: List<String> = KO_D) = s.filter { it.isDigit() }.map { d[digitOf(it)] }.joinToString("")

    private val KO_CLOCK = rx("""(?<![\d.])(\d{1,2}):(\d{2})(?!\d)""")
    private val KO_MONTH = rx("""(?<![\d.])(6|10)(\s*)월""")
    private val KO_NATIVE = rx("""(?<![\d.])(\d{1,2})(\s*)(""" + KO_NATIVE_COUNTERS.joinToString("|") + ")")
    private val KO_PERCENT = rx("""(\d+)\s*[%％]""")

    private fun ko(text: String): String {
        if (text.none { it.isDigit() }) return text
        var t = Normalizer.normalize(text, Normalizer.Form.NFKC)
        t = THOUSANDS.replace(t, "")
        t = KO_CLOCK.replace(t) { m ->
            koNative(m.groupValues[1].toInt()) + " 시" + (if (m.groupValues[2] == "00") "" else " " + koNumber(m.groupValues[2].toLong()) + " 분")
        }
        t = KO_MONTH.replace(t) { m -> if (m.groupValues[1] == "6") "유월" else "시월" }
        t = PHONE.replace(t) { m ->
            val groups = m.value.split(GROUP_SPLIT)
            val dig = groups.joinToString("")
            if ((dig.startsWith("0") && dig.length >= 3) || dig.length >= 7) groups.filter { it.isNotEmpty() }.joinToString(" ") { koDigits(it, KO_PHONE_D) }
            else m.value
        }
        t = AFTER_LETTERS_3.replace(t) { m -> " " + koDigits(m.groupValues[1]) }
        t = KO_NATIVE.replace(t) { m ->
            val n = m.groupValues[1].toInt()
            (if (n in 1..99) koNative(n) else koNumber(n.toLong())) + " " + m.groupValues[3]
        }
        t = DECIMAL.replace(t) { m -> koN(m.groupValues[1]) + " 점 " + koDigits(m.groupValues[2]) }
        t = KO_PERCENT.replace(t) { m -> koN(m.groupValues[1]) + " 퍼센트" }
        t = INT.replace(t) { m -> koN(m.value) }
        return t
    }

    // ---------- 越南语：mốt / lăm / linh ----------
    private val VI_D = listOf("không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín")

    private fun viBelow1000(n: Int, full: Boolean): String {
        val h = n / 100
        val r = n % 100
        val t = r / 10
        val u = r % 10
        val out = ArrayList<String>(4)
        if (h > 0 || full) out += VI_D[h] + " trăm"
        if (t == 0) {
            if (u > 0) out += (if (h > 0 || full) "linh " else "") + VI_D[u]
        } else {
            out += if (t == 1) "mười" else VI_D[t] + " mươi"
            when {
                u == 1 && t > 1 -> out += "mốt"
                u == 5 -> out += "lăm"
                u > 0 -> out += VI_D[u]
            }
        }
        return out.joinToString(" ")
    }

    fun viNumber(n0: Long): String {
        if (n0 == 0L) return "không"
        var n = n0
        val parts = ArrayList<String>(4)
        var higher = false
        for ((v, name) in listOf(1_000_000_000L to "tỷ", 1_000_000L to "triệu", 1000L to "nghìn", 1L to "")) {
            val q = n / v
            n %= v
            if (q > 0) {
                parts += (viBelow1000(q.toInt(), higher) + (if (name.isNotEmpty()) " $name" else "")).trim()
                higher = true
            }
        }
        return parts.joinToString(" ")
    }

    private fun viN(s: String) = if (s.length <= 12) viNumber(s.toLong()) else viDigits(s)
    private fun viDigits(s: String) = s.filter { it.isDigit() }.map { VI_D[digitOf(it)] }.joinToString(" ")

    private val VI_CLOCK = rx("""(?<![\d.,])(\d{1,2}):(\d{2})(?!\d)""")
    private val VI_DATE = rx("""(?<![\d./])(\d{1,2})/(\d{1,2})(?![\d/])""")
    private val VI_DOT_THOUSANDS = rx("""(?<![\d.,])\d{1,3}(?:\.\d{3})+(?![\d,]|\.\d)""")
    private val VI_DECIMAL = rx("""(\d+)[.,](\d+)""")
    private val VI_PERCENT = rx("""(\d+)\s*[%％]""")

    private fun vi(text: String): String {
        if (text.none { it.isDigit() }) return text
        var t = Normalizer.normalize(text, Normalizer.Form.NFC)
        t = VI_CLOCK.replace(t) { m ->
            viNumber(m.groupValues[1].toLong()) + " giờ" + (if (m.groupValues[2] == "00") "" else " " + viNumber(m.groupValues[2].toLong()) + " phút")
        }
        t = VI_DATE.replace(t) { m -> viNumber(m.groupValues[1].toLong()) + " tháng " + viNumber(m.groupValues[2].toLong()) }
        t = PHONE.replace(t) { m ->
            val groups = m.value.split(GROUP_SPLIT)
            val dig = groups.joinToString("")
            if ((dig.startsWith("0") && dig.length >= 3) || dig.length >= 7) groups.filter { it.isNotEmpty() }.joinToString(", ") { viDigits(it) }
            else m.value
        }
        t = AFTER_LETTERS_3.replace(t) { m -> " " + viDigits(m.groupValues[1]) }
        t = LETTER_DIGIT.replace(t, " ")
        // 越南语千分位是点（1.250.000）；英文写法的逗号千分位也认；剩下的点/逗号是小数（phẩy）
        t = VI_DOT_THOUSANDS.replace(t) { m -> m.value.replace(".", "") }
        t = THOUSANDS.replace(t, "")
        t = VI_DECIMAL.replace(t) { m ->
            val frac = m.groupValues[2]
            viN(m.groupValues[1]) + " phẩy " +
                (if (frac.length <= 2 && !frac.startsWith("0")) viNumber(frac.toLong()) else viDigits(frac))
        }
        t = VI_PERCENT.replace(t) { m -> viN(m.groupValues[1]) + " phần trăm" }
        t = INT.replace(t) { m -> viN(m.value) }
        return t
    }
}
