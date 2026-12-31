package com.offlinetranslator.app.core

import kotlin.math.roundToLong

/**
 * 译文里的价格带上货币名、后面附“约合人民币”（用户 12-31：“价格应该加上货币”）。
 * 例：越南菜单“Phở bò 50.000đ”→“牛肉粉 50,000越南盾（约 14 元人民币）”；只写数字的价目牌按页面上的货币符号或当地语言推断货币。
 *
 * 只改显示：译文原样存（朗读、记录、导出都用原样的），对话气泡、拍照结果、选中文字翻译显示时才加。只在译成中文时加。
 *  1. 原文只有一种外币、译文却写成“15,000元”（像人民币）→ 改成“15,000韩元”（原 MenuTerms.fixCurrency 的做法推广到所有货币）；
 *  2. 译文里“金额 + 货币名/符号”后面加（约 N 元人民币）；已经加过的不再加。
 */
object PriceNote {
    // ---- 原文里认货币（只看带数字的写法，不会把普通词当钱） ----
    private const val N = "[0-9]"
    /** 词尾：Java 的 \\b 不认 đ 这类非英文字母，改用“后面不是字母” */
    private const val WB = "(?!\\p{L})"
    private val SRC: List<Pair<String, Regex>> = listOf(
        "HKD" to Regex("HK\\$\\s*$N|$N\\s*HKD"),
        "SGD" to Regex("S\\$\\s*$N|$N\\s*SGD"),
        "TWD" to Regex("NT\\$\\s*$N|$N\\s*TWD"),
        "AUD" to Regex("A\\$\\s*$N|$N\\s*AUD"),
        "CAD" to Regex("C\\$\\s*$N|$N\\s*CAD"),
        "USD" to Regex("(?<![A-Za-z])(?:US)?\\$\\s*$N|$N\\s*(?:USD|(?i:dollars?)$WB|đô(?: la)?$WB|ดอลลาร์|달러|ドル|долл)"),
        "EUR" to Regex("€\\s*$N|$N\\s*(?:€|EUR$WB|(?i:euros?)$WB|евро|ユーロ|유로)"),
        "GBP" to Regex("£\\s*$N|$N\\s*(?:£|GBP$WB)"),
        "JPY" to Regex("$N\\s*(?:円|JPY$WB|(?i:yen)$WB|엔)|[¥￥]\\s*$N"),
        "KRW" to Regex("$N\\s*(?:원|KRW$WB|(?i:won)$WB)|[₩￦]\\s*$N"),
        "THB" to Regex("$N\\s*(?:บาท|THB$WB|(?i:baht)$WB|฿)|฿\\s*$N"),
        "LAK" to Regex("$N\\s*(?:ກີບ|LAK$WB|(?i:kip)$WB|₭)|₭\\s*$N"),
        "VND" to Regex("$N\\s*(?:đ$WB|₫|đồng|(?i:vnd|vnđ)$WB|(?i:dong)$WB)|₫\\s*$N"),
        "MYR" to Regex("RM\\s*$N|$N\\s*(?:MYR$WB|(?i:ringgit)$WB)"),
        "IDR" to Regex("Rp\\.?\\s*$N|$N\\s*(?:IDR$WB|(?i:rupiah)$WB)"),
        "PHP" to Regex("₱\\s*$N|PHP\\s*$N|$N\\s*(?:₱|PHP$WB|(?i:piso)$WB)"),
        "INR" to Regex("₹\\s*$N|INR\\s*$N|$N\\s*(?:₹|INR$WB|(?i:rupees?)$WB|रुपये|रुपए)"),
        "RUB" to Regex("₽\\s*$N|$N\\s*(?:₽|руб|RUB$WB)"),
        "TRY" to Regex("₺\\s*$N|$N\\s*(?:₺|TL$WB|TRY$WB|(?i:lira)$WB)"),
        "AED" to Regex("AED\\s*$N|$N\\s*(?:AED$WB|(?i:dirhams?)$WB|درهم)"),
        "SAR" to Regex("SAR\\s*$N|$N\\s*(?:SAR$WB|(?i:riyals?)$WB|ريال)"),
        "KHR" to Regex("៛\\s*$N|$N\\s*(?:៛|KHR$WB|(?i:riels?)$WB)"),
        "BDT" to Regex("৳\\s*$N|$N\\s*(?:৳|টাকা|BDT$WB|(?i:taka)$WB)"),
        "PKR" to Regex("PKR\\s*$N|$N\\s*(?:PKR$WB|روپے)"),
    )
    /** 原文里像是人民币的写法：有就不把译文的“元”改成外币 */
    private val SRC_CNY = Regex("人民币|RMB|CNY|(?i:yuan)$WB|$N\\s*元")

    /** 只写数字的价目牌按原文语言猜货币（一种语言基本只用一种货币的才猜；英语、西语、阿拉伯语等不猜） */
    val LANG_DEFAULT = mapOf(
        "vi" to "VND", "th" to "THB", "lo" to "LAK", "ko" to "KRW", "ja" to "JPY", "ms" to "MYR", "id" to "IDR",
        "tl" to "PHP", "hi" to "INR", "ru" to "RUB", "tr" to "TRY", "bn" to "BDT", "ur" to "PKR",
        "de" to "EUR", "fr" to "EUR", "it" to "EUR",
    )

    /** 原文里出现的外币（按出现的种类，去重） */
    fun currenciesIn(src: String): Set<String> {
        // “HK$5”的 $ 前面挨着字母，美元那条不会再算一次
        return SRC.filter { it.second.containsMatchIn(src) }.map { it.first }.toSet()
    }

    // ---- 译文（中文）里认金额 ----
    private val ZH_NAMES: List<Pair<String, String>> = listOf(
        "越南盾" to "VND", "越盾" to "VND", "韩元" to "KRW", "韩币" to "KRW", "韩圆" to "KRW", "日元" to "JPY", "日圆" to "JPY",
        "泰铢" to "THB", "老挝基普" to "LAK", "基普" to "LAK", "美元" to "USD", "美金" to "USD", "欧元" to "EUR", "英镑" to "GBP",
        "马来西亚林吉特" to "MYR", "林吉特" to "MYR", "令吉" to "MYR", "马币" to "MYR", "印尼盾" to "IDR", "印度尼西亚盾" to "IDR",
        "菲律宾比索" to "PHP", "印度卢比" to "INR", "巴基斯坦卢比" to "PKR", "卢布" to "RUB", "土耳其里拉" to "TRY", "里拉" to "TRY",
        "迪拉姆" to "AED", "沙特里亚尔" to "SAR", "里亚尔" to "SAR", "港币" to "HKD", "港元" to "HKD", "新台币" to "TWD",
        "新加坡元" to "SGD", "新币" to "SGD", "澳元" to "AUD", "加元" to "CAD", "加拿大元" to "CAD", "瑞士法郎" to "CHF",
        "柬埔寨瑞尔" to "KHR", "瑞尔" to "KHR", "缅元" to "MMK", "塔卡" to "BDT", "雷亚尔" to "BRL", "埃及镑" to "EGP",
    ).sortedByDescending { it.first.length }
    /** 按原文语言才知道是哪国的：卢比、比索、盾、块（越南语口语“50 nghìn”常被译成“5万盾”） */
    private fun ambiguous(name: String, srcLang: String): String? = when (name) {
        "卢比" -> if (srcLang == "ur") "PKR" else "INR"
        "比索" -> if (srcLang == "es") "MXN" else "PHP"
        "盾" -> if (srcLang == "id") "IDR" else "VND"
        else -> null
    }
    private val PREFIX_SYM = listOf("US$" to "USD", "HK$" to "HKD", "NT$" to "TWD", "S$" to "SGD", "A$" to "AUD", "C$" to "CAD",
        "$" to "USD", "€" to "EUR", "£" to "GBP", "₩" to "KRW", "￦" to "KRW", "₫" to "VND", "₭" to "LAK", "฿" to "THB",
        "₹" to "INR", "₽" to "RUB", "₱" to "PHP", "₺" to "TRY", "RM" to "MYR", "Rp" to "IDR")
    private val SUFFIX_SYM = listOf("₫" to "VND", "đ" to "VND", "VND" to "VND", "€" to "EUR", "円" to "JPY", "원" to "KRW",
        "บาท" to "THB", "ກີບ" to "LAK", "฿" to "THB", "₭" to "LAK", "USD" to "USD", "EUR" to "EUR")

    private const val NUM_D = "[0-9](?:[0-9.,]*[0-9])?"
    private const val DIG = "$NUM_D(?:\\s?[万千亿])?"
    private const val HANNUM = "[零〇一二两三四五六七八九十百千万亿][零〇一二两三四五六七八九十百千万亿点]*"
    private const val AMT = "(?:$DIG|$HANNUM)"
    private val NAME_ALT = (ZH_NAMES.map { it.first } + listOf("卢比", "比索", "盾")).joinToString("|") { Regex.escape(it) }
    private val PRE_ALT = PREFIX_SYM.joinToString("|") { Regex.escape(it.first) }
    private val SUF_ALT = SUFFIX_SYM.joinToString("|") { Regex.escape(it.first) }
    private const val RANGE = "\\s?[-–~～至到]\\s?"
    /** 组：1 区间起点、2 金额、3 货币名 | 4 前缀符号、5 起点、6 金额 | 7 起点、8 金额、9 后缀符号 */
    private val MONEY = Regex(
        "(?:($AMT)$RANGE)?($AMT)\\s?($NAME_ALT)" +
            "|($PRE_ALT)\\s?(?:($NUM_D)$RANGE(?:$PRE_ALT)?\\s?)?($DIG)" +
            "|(?:($NUM_D)$RANGE)?($NUM_D)\\s?($SUF_ALT)(?![A-Za-z])"
    )
    private val YUAN = Regex("($DIG|$HANNUM)\\s?元(?!人民币)")

    /** 零小数位的货币：50.000 一定是五万 */
    private val ZERO_DEC = setOf("VND", "KRW", "JPY", "IDR", "LAK", "KHR", "MMK")

    /**
     * 显示用：[out] 是 [src] 译成中文的译文。不是译成中文、原文是中文、开关关着都原样返回。
     */
    fun apply(src: String, out: String, srcLang: String, tgtLang: String): String {
        if (!FxRates.enabled || tgtLang != "zh" || srcLang == "zh" || out.isEmpty()) return out
        if (!out.any { it.isDigit() || it in "零〇一二两三四五六七八九十百千万亿" }) return out
        val cur = currenciesIn(src)
        var t = out
        // 1. 原文只有一种外币、译文写成“N元”→ 换成那种货币名
        if (cur.size == 1 && !SRC_CNY.containsMatchIn(src)) {
            val name = zhName(cur.first())
            if (name != null) t = YUAN.replace(t) { it.groupValues[1] + name }
        }
        return annotate(t, srcLang, cur)
    }

    /**
     * 拍照的价格块（整块只有价格，原来原样显示）：带上货币名和约合人民币。
     * 只写数字（“50,000”）时：这一页只出现一种货币符号就用它，否则按原文语言猜（猜不到就原样）。
     */
    fun priceBlock(text: String, srcLang: String, tgtLang: String, pageCurrencies: Set<String>): String {
        if (!FxRates.enabled || tgtLang != "zh" || srcLang == "zh") return text
        val own = currenciesIn(text)
        if (own.isNotEmpty()) return annotate(zhCurrency(text, own.first()), srcLang, own)
        val bare = Regex("^\\s*($NUM_D)\\s*[.,-]?\\s*$").find(text) ?: return text
        val code = pageCurrencies.singleOrNull() ?: LANG_DEFAULT[srcLang] ?: return text
        val name = zhName(code) ?: return text
        val num = bare.groupValues[1]
        val v = parseAmount(num, code) ?: return text
        val note = cnyNote(v, null, code) ?: return text
        return "$num$name$note"
    }

    private val NOTE = Regex("（约 [^（）]{1,24} 元人民币）")
    /** 去掉加上的（约 N 元人民币），给翻译当上文用 */
    fun strip(s: String): String = if ('约' in s) NOTE.replace(s, "") else s

    /** 价格块里“15,000원”“₩15,000”→“15,000韩元” */
    private fun zhCurrency(text: String, code: String): String {
        val name = zhName(code) ?: return text
        val m = Regex("([0-9][0-9.,]*)").find(text) ?: return text
        return m.groupValues[1] + name
    }

    fun zhName(code: String): String? = when (code) {
        "VND" -> "越南盾"; "KRW" -> "韩元"; "JPY" -> "日元"; "THB" -> "泰铢"; "LAK" -> "基普"; "USD" -> "美元"
        "EUR" -> "欧元"; "GBP" -> "英镑"; "MYR" -> "林吉特"; "IDR" -> "印尼盾"; "PHP" -> "菲律宾比索"; "INR" -> "卢比"
        "RUB" -> "卢布"; "TRY" -> "里拉"; "AED" -> "迪拉姆"; "SAR" -> "里亚尔"; "HKD" -> "港币"; "TWD" -> "新台币"
        "SGD" -> "新加坡元"; "AUD" -> "澳元"; "CAD" -> "加元"; "KHR" -> "瑞尔"; "BDT" -> "塔卡"; "PKR" -> "卢比"
        else -> null
    }

    private fun annotate(t: String, srcLang: String, srcCur: Set<String>): String {
        val sb = StringBuilder()
        var last = 0
        for (m in MONEY.findAll(t)) {
            val g = m.groupValues
            val (from, amt, code) = when {
                g[3].isNotEmpty() -> Triple(g[1], g[2], ZH_NAMES.firstOrNull { it.first == g[3] }?.second ?: ambiguous(g[3], srcLang))
                g[4].isNotEmpty() -> Triple(g[5], g[6], prefixCode(g[4], srcCur))
                else -> Triple(g[7], g[8], SUFFIX_SYM.firstOrNull { it.first == g[9] }?.second)
            }
            if (code == null) continue
            // 已经加过（或译文自己写了人民币）就不再加
            val after = t.substring(m.range.last + 1).trimStart()
            if (after.startsWith("（约") || after.startsWith("(约") || after.startsWith("（合") || after.startsWith("人民币")) continue
            val v = parseAmount(amt, code) ?: continue
            val v0 = from.takeIf { it.isNotEmpty() }?.let { parseAmount(it, code) }
            val note = cnyNote(v, v0, code) ?: continue
            sb.append(t, last, m.range.last + 1).append(note)
            last = m.range.last + 1
        }
        if (last == 0) return t
        return sb.append(t, last, t.length).toString()
    }

    /** “$”在原文是港币/新币等时按原文算 */
    private fun prefixCode(sym: String, srcCur: Set<String>): String? {
        val c = PREFIX_SYM.firstOrNull { it.first == sym }?.second ?: return null
        if (sym == "$") srcCur.singleOrNull { it in setOf("HKD", "SGD", "TWD", "AUD", "CAD") }?.let { return it }
        return c
    }

    /** （约 14 元人民币）/（约 14～22 元人民币）；算不出或不到 0.05 元返回 null */
    fun cnyNote(v: Double, v0: Double?, code: String): String? {
        val y = FxRates.toCny(v, code) ?: return null
        if (y < 0.05) return null
        val y0 = v0?.let { FxRates.toCny(it, code) }?.takeIf { it >= 0.05 && it < y }
        return if (y0 != null) "（约 ${fmtRange(y0, y)} 元人民币）" else "（约 ${fmtYuan(y)} 元人民币）"
    }

    private fun fmtRange(a: Double, b: Double): String = "${fmtYuan(a)}～${fmtYuan(b)}"
    fun fmtYuan(y: Double): String = when {
        y >= 10_000 -> "${trim1(y / 10_000)} 万"
        y >= 10 -> y.roundToLong().toString()
        else -> trim1(y)
    }
    private fun trim1(x: Double): String {
        val r = (x * 10).roundToLong() / 10.0
        return if (r == Math.floor(r)) r.toLong().toString() else r.toString()
    }

    /**
     * 金额：阿拉伯数字（50,000 / 50.000 / 12.50 / 1.5万）或中文数字（五万、一点五万、三千五）。
     * 分隔符后正好 3 位就是千分位（价格没有 3 位小数），否则是小数点。
     */
    fun parseAmount(s0: String, code: String): Double? {
        val s = s0.replace(" ", "")
        if (s.isEmpty()) return null
        if (!s[0].isDigit()) return parseHan(s)
        var mult = 1.0
        var body = s
        when (s.last()) {
            '万' -> { mult = 1e4; body = s.dropLast(1) }
            '千' -> { mult = 1e3; body = s.dropLast(1) }
            '亿' -> { mult = 1e8; body = s.dropLast(1) }
        }
        body = body.trimEnd('.', ',')
        val seps = body.indices.filter { body[it] == '.' || body[it] == ',' }
        val num = if (seps.isEmpty()) body.toDoubleOrNull() else {
            val lastSep = seps.last()
            val tail = body.length - lastSep - 1
            if (tail == 3 && (mult == 1.0 || code in ZERO_DEC || seps.size > 1)) body.replace(".", "").replace(",", "").toDoubleOrNull()
            else body.substring(0, lastSep).replace(".", "").replace(",", "").plus(".").plus(body.substring(lastSep + 1)).toDoubleOrNull()
        }
        return num?.times(mult)?.takeIf { it > 0 }
    }

    private val HAN_DIGIT = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5,
        '六' to 6, '七' to 7, '八' to 8, '九' to 9)

    /** 简单中文数字：五万、三千五百、一点五万、十二 */
    internal fun parseHan(s: String): Double? {
        val dot = s.indexOf('点')
        if (dot >= 0) {
            val unitEnd = s.indexOfFirst { it in "万千亿" }.takeIf { it > dot }
            val intPart = parseHanInt(s.substring(0, dot)) ?: return null
            val frac = s.substring(dot + 1, unitEnd ?: s.length).map { HAN_DIGIT[it] ?: return null }.joinToString("")
            val v = "$intPart.$frac".toDoubleOrNull() ?: return null
            return when (unitEnd?.let { s[it] }) { '万' -> v * 1e4; '千' -> v * 1e3; '亿' -> v * 1e8; else -> v }
        }
        return parseHanInt(s)?.toDouble()?.takeIf { it > 0 }
    }

    private fun parseHanInt(s: String): Long? {
        if (s.isEmpty()) return null
        var total = 0L
        var section = 0L
        var digit = -1L
        var lastUnit = 1L
        for (c in s) {
            val d = HAN_DIGIT[c]
            if (d != null) { digit = d.toLong(); continue }
            val unit = when (c) { '十' -> 10L; '百' -> 100L; '千' -> 1000L; '万' -> 10_000L; '亿' -> 100_000_000L; else -> return null }
            if (unit >= 10_000) {
                section += if (digit >= 0) digit else 0
                total = (total + section) * unit
                section = 0
            } else {
                section += (if (digit >= 0) digit else 1) * unit
            }
            lastUnit = unit
            digit = -1
        }
        // “三千五”：末尾单独的数字按上一位的十分之一算
        if (digit >= 0) section += if (lastUnit >= 10 && s.length >= 2 && s[s.length - 2] != '零') digit * (lastUnit / 10) else digit
        return total + section
    }
}
