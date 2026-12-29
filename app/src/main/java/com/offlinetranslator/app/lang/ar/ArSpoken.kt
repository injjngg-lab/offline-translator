package com.offlinetranslator.app.lang.ar

/**
 * 阿拉伯语送翻译前的改写（D-001AR）：嘴上说的数字、钟点改成阿拉伯数字，海湾、埃及、黎凡特口语高频词换成标准语写法。
 * 只改喂给翻译的文字，屏幕上的识别结果不变。必须与 tests/lang/ar/ar_spoken.py 逐句一致
 * （ArSpokenTest 用 tests/lang/ar/gen_ar_spoken_expected.py 生成的期望值核对）。规则、不动的情况、没收的词见 Python 文件开头。
 *
 * 为什么要有：快速档小模型认得标准语写法，认不得口语——تمانية وتلاتين（38 度）译成“凌晨三点”、غرفة تمانمية وأربعة（804 房间）
 * 译成“四间”、أبي أطلب（我要点）译成“爸爸”、بكام（多少钱）、قديش（多少）、باجر（明天）都翻错；改写后都对。
 */
object ArSpoken {
    private val DIAC = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]")
    private val ALEF = Regex("[أإآٱ]")

    internal fun key(w: String): String = ALEF.replace(DIAC.replace(w, ""), "ا").replace('ة', 'ه').replace('ى', 'ي')

    private fun tab(vararg spec: Pair<Int, String>): Map<String, Int> =
        spec.flatMap { (v, ws) -> ws.split(' ').filter { it.isNotEmpty() }.map { key(it) to v } }.toMap()

    private fun keys(ws: String): Set<String> = ws.split(' ').filter { it.isNotEmpty() }.map { key(it) }.toSet()

    private val UNIT_FULL = tab(
        2 to "اثنين اثنان اتنين تنين ثنين اثنتين اثنتان ثنتين تنتين",
        3 to "ثلاثة تلاتة تلاته", 4 to "أربعة", 5 to "خمسة", 6 to "ستة", 7 to "سبعة", 8 to "ثمانية تمانية تمنية ثمنية", 9 to "تسعة", 10 to "عشرة",
    )
    private val UNIT_SHORT = tab(3 to "ثلاث تلات تلت", 4 to "أربع", 5 to "خمس", 7 to "سبع", 8 to "ثمان ثماني تمن تمان", 9 to "تسع", 10 to "عشر")
    private val ONE = tab(1 to "واحد واحدة وحدة وحده")
    private val SIX_SHORT = key("ست")
    private val TEEN = tab(
        11 to "أحدعش إحدعش احدعشر حدعش حداشر احداشر أحدعشر هدعش",
        12 to "اثنعش اتنعش اثناعشر اتناشر اطنعش ثنعش طنعش اثنعشر",
        13 to "ثلاثطعش ثلطعش تلتاشر تلاتاشر تلطعش ثلاثتعش",
        14 to "أربعطعش اربعتاشر أربعتعش",
        15 to "خمسطعش خمستاشر خمسطاشر خمستعش",
        16 to "ستطعش ستاشر سطعش ستعش",
        17 to "سبعطعش سبعتاشر سبعتعش",
        18 to "ثمنطعش ثمانطعش تمنتاشر تمنطعش ثمنتعش",
        19 to "تسعطعش تسعتاشر تسعتعش",
    )
    private val TEN = tab(
        20 to "عشرين عشرون", 30 to "ثلاثين ثلاثون تلاتين", 40 to "أربعين أربعون", 50 to "خمسين خمسون", 60 to "ستين ستون",
        70 to "سبعين سبعون", 80 to "ثمانين ثمانون تمانين", 90 to "تسعين تسعون",
    )
    private val HUNDRED = tab(
        200 to "ميتين مئتين مئتان مائتين مائتان ميتان",
        300 to "ثلاثمية ثلاثمئة ثلاثمائة تلتمية تلاتمية ثلثمية",
        400 to "أربعمية أربعمئة أربعمائة ربعمية",
        500 to "خمسمية خمسمئة خمسمائة",
        600 to "ستمية ستمئة ستمائة",
        700 to "سبعمية سبعمئة سبعمائة",
        800 to "ثمانمية ثمانمئة ثمانمائة تمانمية تمنمية ثمنمية ثمانيمية",
        900 to "تسعمية تسعمئة تسعمائة",
    )
    private val HUNDRED_SURE = keys("مئة مائة")
    private val HUNDRED_MAYBE = keys("مية ميه ميت")
    private val THOUSAND = keys("ألف آلاف الاف تلاف")
    private val TWO_THOUSAND = keys("ألفين ألفان")
    private val MILLION = keys("مليون ملايين")
    private val TWO_MILLION = keys("مليونين")
    private val ZERO = key("صفر")
    private val TEEN_TAIL = keys("عشر عشرة")
    private val FIVE_TAIL = keys("خمس خمسة")
    private val HOUR = key("الساعة")
    private val HALF = keys("نص نصف")
    private val QUARTER = key("ربع")
    private val THIRD = keys("تلت ثلث")
    private val EXCEPT = keys("إلا الا")
    private val POLITE = keys("شكر مبروك سلامة تحية رحمة مرة")
    private val COUNTED = keys(
        "جنيه دولار ريال درهم دينار ليرة يوان يورو ألف آلاف مليون كيلو متر جرام غرام سنة سنين سنوات يوم أيام ايام ساعة ساعات دقيقة دقايق دقائق " +
            "شهر شهور أشهر أسبوع أسابيع مرة مرات شخص أشخاص نفر أنفار محطات ليالي ليلة بالمية بالمئة درجة قطعة قطع حبة حبات",
    )
    private val RANGE_LINK = keys("و أو او إلى الى ل لين لحد")

    private const val L = "\\u0621-\\u065F\\u0670-\\u06D3"
    private val TOKEN = Regex("[$L]+|[0-9]+(?:[.:][0-9]+)?|[ \\t\\r\\n]+|.", RegexOption.DOT_MATCHES_ALL)
    private val HAS_AR = Regex("[\\u0600-\\u06FF]")
    private val ALL_DIGITS = Regex("[0-9]+")

    private fun isWord(t: String): Boolean = t.isNotEmpty() && (t[0] in '\u0621'..'\u064A' || t[0] in '\u0670'..'\u06D3')
    private fun sp(s: String): Boolean = s.isNotEmpty() && s.all { it == ' ' || it == '\t' || it == '\r' || it == '\n' }

    private class Tok(val raw: String) {
        val word = isWord(raw)
        val k = if (word) key(raw) else raw
    }

    /** 类别：u 个位全写 / s 个位短写 / 1 / 6s / t 十几 / T 整十 / h 几百 / H 百 / M 可能是百 / k 千 / 2k / m 百万 / 2m / 0 */
    private fun lookup(k: String): Pair<String, Int>? {
        UNIT_FULL[k]?.let { return "u" to it }
        UNIT_SHORT[k]?.let { return "s" to it }
        ONE[k]?.let { return "1" to it }
        if (k == SIX_SHORT) return "6s" to 6
        TEEN[k]?.let { return "t" to it }
        TEN[k]?.let { return "T" to it }
        HUNDRED[k]?.let { return "h" to it }
        if (k in HUNDRED_SURE) return "H" to 100
        if (k in HUNDRED_MAYBE) return "M" to 100
        if (k in THOUSAND) return "k" to 1000
        if (k in TWO_THOUSAND) return "2k" to 2000
        if (k in MILLION) return "m" to 1000000
        if (k in TWO_MILLION) return "2m" to 2000000
        if (k == ZERO) return "0" to 0
        return null
    }

    private val PREFIXES = listOf("وب", "ول", "و", "ب", "ل")
    private val NO_B = setOf("s", "6s", "1", "0")
    private val L_OK = setOf("u", "t", "T", "h", "2k")

    /** 拆前缀 → (前缀, 类别, 值)。前缀只认 و、ب、وب、ل、ول；短写法不拆 ب；ل 只拆完整写法 */
    private fun split(k: String): Triple<String, String, Int>? {
        lookup(k)?.let { return Triple("", it.first, it.second) }
        for (p in PREFIXES) {
            if (k.startsWith(p) && k.length > p.length + 1) {
                val hit = lookup(k.substring(p.length)) ?: continue
                if ('ب' in p && hit.first in NO_B) continue
                if ('ل' in p && (hit.first !in L_OK || hit.second == 6)) continue   // لست / لستة 是“我不是”
                return Triple(p, hit.first, hit.second)
            }
        }
        return null
    }

    private fun nextWord(toks: List<Tok>, i: Int): Int {
        var j = i + 1
        while (j < toks.size && sp(toks[j].raw)) j++
        return if (j < toks.size) j else -1
    }

    private fun prevWord(toks: List<Tok>, i: Int): Int {
        var j = i - 1
        while (j >= 0 && sp(toks[j].raw)) j--
        return j
    }

    private class Parsed(val prefix: String, val value: Long, val last: Int, val preK: Long?, val tail: String)

    private val SMALL = setOf("u", "s", "1", "6s")
    private val BIG = setOf("k", "m", "2k", "2m")

    private fun parse(toks: List<Tok>, i: Int): Parsed? {
        if (!toks[i].word) return null
        val (prefix, kind, v) = split(toks[i].k) ?: return null
        if ((kind == "k" || kind == "m") && prefix.isEmpty()) {
            val nx = nextWord(toks, i)
            if (nx >= 0 && toks[nx].k in POLITE) return null
        }
        var total = 0L
        var cur = 0L
        var last = i
        var preK: Long? = null
        val seen = ArrayList<String>()

        fun add(kind: String, v: Int) {
            when (kind) {
                "u", "s", "1", "6s", "t", "T", "h", "0" -> cur += v
                "H", "M" -> cur = if (cur in 1..9) cur * 100 else cur + 100
                "k" -> { preK = if (cur != 0L) cur else 1L; total += (if (cur != 0L) cur else 1L) * 1000; cur = 0 }
                "2k" -> total += 2000
                "m" -> { total += (if (cur != 0L) cur else 1L) * 1000000; cur = 0 }
                "2m" -> total += 2000000
            }
        }

        add(kind, v)
        seen.add(kind)
        while (true) {
            val j = nextWord(toks, last)
            if (j < 0 || !toks[j].word) break
            val nk = toks[j].k
            val prev = seen.last()
            if (nk in TEEN_TAIL && prev in SMALL && cur % 100 in 1..9) {
                cur += 10
                seen[seen.size - 1] = "t"
                last = j
                continue
            }
            val (p, k2, v2) = split(nk) ?: break
            if (p.isEmpty() && (k2 == "k" || k2 == "m" || k2 == "H" || k2 == "M") && prev !in BIG) {
                if ((k2 == "H" || k2 == "M") && !((prev == "u" || prev == "s" || prev == "6s") && cur in 3..9)) break
                add(k2, v2); seen.add(k2); last = j
                continue
            }
            if (p != "و") break
            val ok = when (prev) {
                "k", "2k", "m", "2m" ->
                    k2 in setOf("u", "s", "1", "6s", "t", "T", "h", "H", "M", "2k", "k") && !((prev == "k" || prev == "2k") && (k2 == "2k" || k2 == "k"))
                "h", "H", "M" -> k2 in setOf("u", "s", "1", "6s", "t", "T")
                "u", "s", "1", "6s" -> k2 == "T" && cur % 100 in 1..9
                else -> false
            }
            if (!ok) break
            add(k2, v2); seen.add(k2); last = j
        }
        val value = total + cur
        if (seen.size == 1) {
            val nx = nextWord(toks, last)
            val nxk = if (nx >= 0 && toks[nx].word) toks[nx].k else ""
            val pv = prevWord(toks, i)
            val afterHour = pv >= 0 && toks[pv].k == HOUR
            if (kind == "1" && !afterHour) return null
            if (kind == "k" || kind == "m") return null          // 单独的“千、百万”模型认得，不动
            val pvk = if (pv >= 0 && toks[pv].word) toks[pv].k else ""
            if (value == 10L && prefix.isEmpty() && pvk.startsWith("ال") && lookup(pvk.substring(2)) != null) return null   // الثلاث عشرة：带冠词的十几不拆开改
            if ((kind == "6s" || kind == "M") && !afterHour && prefix != "ب" && nxk !in COUNTED) return null
            if (kind == "0") {   // صفر 只在一串单个数字里才改
                val near = listOf(pv, nx).filter { it >= 0 && toks[it].word }.map { toks[it].k }
                if (prefix.isNotEmpty() || near.none { (lookup(it)?.first ?: "") in setOf("u", "s", "1", "6s", "0") }) return null
            }
        }
        return Parsed(prefix, value, last, preK, seen.last())
    }

    private fun minutes(k: String): Int = when {
        k == QUARTER -> 15
        k in THIRD -> 20
        k in TEEN_TAIL -> 10
        k in FIVE_TAIL -> 5
        else -> 0
    }

    /** 前面是 الساعة、值 1–12 → (H:MM, 新的最后下标) */
    private fun clock(toks: List<Tok>, i: Int, value: Long, last: Int): Pair<String, Int>? {
        val pv = prevWord(toks, i)
        if (pv < 0 || toks[pv].k != HOUR || value !in 1..12) return null
        var h = value.toInt()
        var m = 0
        var end = last
        val j = nextWord(toks, last)
        if (j >= 0 && toks[j].word) {
            val k = toks[j].k
            if (k in EXCEPT) {
                val j2 = nextWord(toks, j)
                val k2 = if (j2 >= 0 && toks[j2].word) toks[j2].k else ""
                val minus = minutes(k2)
                if (minus != 0) { h = if (h - 1 == 0) 12 else h - 1; m = 60 - minus; end = j2 }
            } else if (k.startsWith("و")) {
                val r = k.substring(1)
                val plus = if (r in HALF) 30 else minutes(r)
                if (plus != 0) { m = plus; end = j }
            }
        }
        return "$h:" + m.toString().padStart(2, '0') to end
    }

    private class Num(val pos: Int, val value: Long, val preK: Long?, val single: Boolean)

    private fun numbers(text: String): String {
        val toks = TOKEN.findAll(text).map { Tok(it.value) }.toList()
        val out = ArrayList<String>()
        val nums = ArrayList<Num>()
        var i = 0
        while (i < toks.size) {
            val t = toks[i]
            val r = if (t.word) parse(toks, i) else null
            if (r == null) {
                out.add(t.raw)
                i++
                continue
            }
            val lead = if (r.prefix.isNotEmpty()) r.prefix + " " else ""
            val ck = if (r.prefix.isEmpty()) clock(toks, i, r.value, r.last) else null
            if (ck != null) {
                nums.add(Num(out.size, r.value, null, false))
                out.add(ck.first)
                i = ck.second + 1
                continue
            }
            val j = nextWord(toks, r.last)
            if (j >= 0 && toks[j].word && toks[j].k.startsWith("و") && toks[j].k.substring(1) in HALF) {
                val half = when (r.tail) { "k", "2k" -> 500L; "m", "2m" -> 500000L; else -> 0L }   // 三千半 = 3500、三百万半 = 3500000
                if (half != 0L || r.value in 13..999) {
                    out.add(lead + (if (half != 0L) (r.value + half).toString() else r.value.toString() + ".5"))
                    i = j + 1
                    continue
                }
            }
            nums.add(Num(out.size, r.value, r.preK, r.last == i && r.value < 10 && r.prefix.isEmpty()))
            out.add(lead + r.value)
            i = r.last + 1
        }
        // 连着三个以上单个数字拼成一串（中间只隔空白）
        var k = 0
        while (k < nums.size) {
            val run = arrayListOf(nums[k])
            while (k + run.size < nums.size) {
                val a = run.last()
                val b = nums[k + run.size]
                if (a.single && b.single && (a.pos + 1 until b.pos).all { sp(out[it]) || out[it].isEmpty() }) run.add(b) else break
            }
            if (run.size >= 3 && nums[k].single) {
                out[run[0].pos] = run.joinToString("") { it.value.toString() }
                for (x in 1 until run.size) {
                    out[run[x].pos] = ""
                    for (q in run[x - 1].pos + 1 until run[x].pos) out[q] = ""
                }
            }
            k += run.size
        }
        // “十五到十八千”：前一个数补上千
        for (x in 0 until nums.size - 1) {
            val a = nums[x]
            val b = nums[x + 1]
            val bk = b.preK ?: continue
            if (bk == 0L || a.preK != null || a.value >= 1000 || bk >= 1000 || a.value >= bk) continue
            val mid = (a.pos + 1 until b.pos).map { out[it] }.filter { !sp(it) }.map { key(it) }
            if (mid.size <= 1 && (mid.isEmpty() || mid[0] in RANGE_LINK) && ALL_DIGITS.matches(out[a.pos])) {
                if (mid.isNotEmpty() || out[b.pos].startsWith("و ")) out[a.pos] = (a.value * 1000).toString()
            }
        }
        return out.joinToString("")
    }

    // 口语高频词 → 标准语写法（和 Python 的 WORDS 一一对应）
    private val WORDS: Map<String, String> = listOf(
        "هنا" to "هني هون هنيه", "غدا" to "باجر بكره بكرا", "الآن" to "الحين هلق دلوقتي دلوقت هسه", "كثيرا" to "وايد كتير",
        "كيف حالك" to "شلونك شلونج شلونكم كيفك ازيك", "أريد" to "بدي عايز عاوز عايزه عاوزه ابغي ابغا", "تريد" to "بدك تبي تبغي",
        "نريد" to "بدنا نبغي", "كم" to "قديش اديش", "مباشرة" to "دغري", "نقود" to "مصاري", "أحد" to "حدا", "بكم السعر" to "بكام",
        "جائع" to "جعان جوعان", "كيف" to "ازاي شلون", "جدا" to "اوي", "اليوم" to "النهارده", "أمس" to "امبارح مبارح", "أين" to "فين وين",
        "لماذا" to "ليه ليش", "يخجل" to "يتكسف بيتكسف", "غضبت" to "اتعصبت", "أيضا" to "كمان", "للنساء" to "للنسوان", "النساء" to "النسوان",
    ).flatMap { (v, ks) -> ks.split(' ').map { key(it) to v } }.toMap()
    private val WANT = key("أبي")
    private val NOT = key("ما")
    private val LEFT = key("شمال")
    private val TURN = keys("لف بتلف وبتلف تلف لفي خد خش ادخل عالشمال")

    private fun words(text: String): String {
        val ts = TOKEN.findAll(text).map { it.value }.toList()
        val ks = ts.map { if (isWord(it)) key(it) else it }

        fun near(i: Int, step: Int): String {
            var j = i + step
            while (j in ts.indices && sp(ts[j])) j += step
            return if (j in ts.indices && isWord(ts[j])) ks[j] else ""
        }

        val out = ArrayList<String>()
        for (i in ts.indices) {
            val t = ts[i]
            val k = ks[i]
            when {
                !isWord(t) -> out.add(t)
                k == WANT && near(i, -1) == NOT -> {        // ما أبي → لا أريد
                    var q = out.size - 1
                    while (q >= 0 && sp(out[q])) q--
                    if (q >= 0) out[q] = "لا"
                    out.add("أريد")
                }
                k == WANT && near(i, 1).startsWith("ا") -> out.add("أريد أن")   // 后面是“我…”的动词才当“我要”
                k == LEFT && near(i, -1) in TURN -> out.add("يسار")             // 拐弯后面的 شمال 是“左”
                k in WORDS -> out.add(WORDS.getValue(k))
                k.startsWith("و") && k.substring(1) in WORDS -> out.add("و" + WORDS.getValue(k.substring(1)))
                else -> out.add(t)
            }
        }
        return out.joinToString("")
    }

    private val HALF_DIALECT = Regex("(?<![$L])ونص(?![$L])")
    private val POUND = Regex("(?<![$L])(جنيه|جنيها|جنيهات)(?![$L])(?![ \\t\\r\\n]+(?:مصري|مصرية|إسترليني|استرليني|سوداني|ذهب))")

    fun normalize(text: String): String {
        if (!HAS_AR.containsMatchIn(text)) return text
        var t = words(numbers(text))
        t = HALF_DIALECT.replace(t, "ونصف")
        t = POUND.replace(t) { it.groupValues[1] + " مصري" }
        return t
    }
}
