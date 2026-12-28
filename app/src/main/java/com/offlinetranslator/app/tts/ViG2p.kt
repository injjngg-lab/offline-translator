package com.offlinetranslator.app.tts

import java.io.InputStream
import java.text.Normalizer
import java.util.zip.GZIPInputStream

/**
 * 越南语朗读 VietTiny 的“文字 → 读音符号”（D-002R）：照模型仓库自带的 data/vi/g2p.py 一行行搬过来
 * （Apache-2.0；那份又是照它网页版 g2p.js 写的），电脑对照版 tests/bench/vi_g2p.py 直接加载原版，两边逐句核对。
 *
 * 做的事：数字、日期、钟点、电话、单位、网址、缩写先写成越南语的词（英文句子写成英文词）→ 查词典
 * （lexicon.txt.gz：越南语和常见英文词的读音、缩写读法、越南语复合词、英文多音词怎么选）→ 词典里没有的词
 * 交给一个小模型按字母猜读音（[learnFn]，没有就用词典里的碎片拼）。
 *
 * 原版的正则按 JavaScript 的含义写（\b \w \d 只认 ASCII），手机和电脑两个正则引擎对这几个的理解不一样，
 * 所以都经 [rx] 换成明确的写法；\s 也换成原版认的那组空白字符。
 */
internal class ViG2p(lexiconGz: InputStream, private val learnFn: ((String) -> String?)? = null) {
    private val words = HashMap<String, String>(160_000)      // 词 → 读音（有两种时用制表符隔开：越南语里的读法、英文里的读法）
    private val caps = HashMap<String, String>()              // 全大写缩写 → "="（当普通词念）、"*"（按英文字母念）或读法
    private val cost = HashMap<String, Int>()                 // 越南语词（含多音节词）的代价，用来判断哪几个音节是一个词
    private val two = HashMap<String, Triple<String, String, Int>>()  // 英文多音词：两种读音和基础分
    private val weight = HashMap<String, Int>()               // 多音词按前后词加减的分
    private val learned = HashMap<String, String>()

    /** 按字母猜读音的小模型输出的符号表（第 0 类是“空”） */
    val sounds: String

    init {
        val parts = GZIPInputStream(lexiconGz).use { it.readBytes() }.toString(Charsets.UTF_8).split("\n\n")
        for (line in parts[0].split('\n')) {
            val t = line.indexOf('\t')
            if (t > 0) words[line.substring(0, t)] = line.substring(t + 1)
        }
        for (line in parts[1].trim().split('\n')) {
            val t = line.indexOf('\t')
            if (t > 0) caps[line.substring(0, t)] = line.substring(t + 1)
        }
        sounds = parts[2].trimEnd()
        if (parts.size > 3) for (line in parts[3].trim().split('\n')) {
            val t = line.indexOf('\t')
            if (t > 0) cost[line.substring(0, t)] = line.substring(t + 1).toInt()
        }
        if (parts.size > 4) for (line in parts[4].trim().split('\n')) {
            val r = line.split('\t')
            if (r.size == 4) two[r[0]] = Triple(r[1], r[2], r[3].toInt()) else if (r.size == 2) weight[r[0]] = r[1].toInt()
        }
    }

    /** 切成句子；“Dr. Smith”“TP. Huế”这种缩写后面的点不算句子结束 */
    fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            var end = -1
            if (i > 0 && isSpace(c) && text[i - 1] in ".!?…" && !abbrBefore(text, i)) {
                end = i
                while (end < n && isSpace(text[end])) end++
            } else if (c == '\n') {
                end = i
                while (end < n && text[end] == '\n') end++
            }
            if (end >= 0) {
                out += text.substring(start, i)
                start = end
                i = end
            } else {
                i++
            }
        }
        out += text.substring(start)
        return out.filter { HAS_WORD.containsMatchIn(it) }
    }

    fun isEnglish(text: String): Boolean {
        val s = sub("""(?<=\p{Ll})(?=\p{Lu})""", sub("[’‘]", nfc(text)) { "'" }) { " " }.lowercase()
        val w = rx("""[\p{L}\p{M}]+(?:'\p{L}+)*""").findAll(s).map { it.value }.toList()
        if (w.count { VI_MARK.containsMatchIn(Normalizer.normalize(it, Normalizer.Form.NFD)) } > w.size / 10.0) return false
        var n = 0
        for (x in w) {
            val e = words[x]?.split('\t')
            if ('\'' in x || (if (e != null) e.size > 1 || EN_SOUND.containsMatchIn(e[0]) else x.length > 2)) n++
        }
        return n > 1 && n >= 0.6 * w.size
    }

    private fun normal(s: String): String = if (isEnglish(s)) normalizeEnglish(s) else normalizeVi(s)

    /** 写成词之后的样子（测试和排查用） */
    fun normalize(text: String): String = sentences(text).joinToString(" ") { normal(it) }

    private fun entry(w: String): List<String>? {
        (words[w] ?: learned[w])?.let { return it.split('\t') }
        if (!w.endsWith("'s")) return null
        val p = entry(w.dropLast(2))?.last()
        if (p.isNullOrEmpty()) return null
        return listOf(p + (if (p.last() in "szʃʒ") "ᵻz" else if (p.last() in "ptkfθ") "s" else "z"))
    }

    private fun learn(w: String, english: Boolean) {
        val fn = learnFn ?: return
        val key = w.removeSuffix("'s")
        val x = plainLetters(key)
        if (entry(w) != null || !rx("^[a-z']{2,30}$").containsMatchIn(x) || !(english || rx("^[a-z]{4,}$").containsMatchIn(key))) return
        val out = fn(x)
        if (!out.isNullOrEmpty()) learned[key] = out
    }

    /** 词典里没有的词：用最少的已知碎片拼（长的优先），单个字母按字母名念 */
    private fun guess(w: String): String {
        val n = w.length
        if (n == 0) return ""
        val bestCost = DoubleArray(n + 1)
        val best = arrayOfNulls<List<String>>(n + 1)
        best[n] = emptyList()
        for (i in n - 1 downTo 0) {
            for (j in n downTo i + 1) {
                val part = w.substring(i, j)
                val e = if (j - i > 1) words[part]?.split('\t') else null
                val rest = best[j]
                if (rest == null || (j - i > 1 && e == null)) continue
                val c = bestCost[j] + (if (e != null) 1 + 1.0 / (j - i) else 2.2)
                if (best[i] == null || c < bestCost[i]) {
                    val p = e?.last() ?: (LETTER[part] ?: "").split(" ").joinToString(" ") { words[it]?.split('\t')?.first() ?: "" }
                    best[i] = listOf(p) + rest
                    bestCost[i] = c
                }
            }
        }
        return best[0]!!.filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** 英文多音词（read、content…）：按前后各三个词打分选读音 */
    private fun reading(tok: List<String>, i: Int): String {
        val w = tok[i]
        val (first, second, base) = two.getValue(w)
        var score = base
        val f = ArrayList<String>()
        for ((name, j) in listOf("a" to i - 1, "b" to i - 2, "c" to i - 3, "x" to i + 1, "y" to i + 2, "z" to i + 3)) {
            val v = if (j in tok.indices) tok[j].trimStart('§') else "^"
            f += name + v
            if (v.length > 4 && name in "abxy") f += name + "~" + v.takeLast(2)
        }
        for (k in f) score += (weight["$w:$k"] ?: 0) + (if (w != "read" && w != "content") weight[k] ?: 0 else 0)
        for (v in tok.toSet()) score += weight["$w:*$v"] ?: 0
        return if (score > 0) second else first
    }

    /** 每个词是不是接着前一个音节的同一个越南语词（học → sinh）：按代价最小的切法 */
    private fun joined(tok: List<String>): BooleanArray {
        val out = BooleanArray(tok.size)
        var i = 0
        while (i < tok.size) {
            var j = i
            while (j < tok.size && tok[j] !in PUNCT) j++
            val len = j - i
            val bestCost = IntArray(len + 1)
            val bestK = IntArray(len + 1)
            for (e in 1..len) {
                var set = false
                for (k in 1..minOf(4, e)) {
                    val c = cost[tok.subList(i + e - k, i + e).joinToString(" ")] ?: (if (k == 1) 40 else continue)
                    if (!set || bestCost[e - k] + c < bestCost[e]) {
                        bestCost[e] = bestCost[e - k] + c
                        bestK[e] = k
                        set = true
                    }
                }
            }
            var e = len
            while (e > 0) {
                for (k in 1 until bestK[e]) out[i + e - k] = true
                e -= bestK[e]
            }
            i = j + 1
        }
        return out
    }

    /** 一句话 → 读音符号 */
    fun phonemize(text: String): String {
        val english = isEnglish(text)
        val tok = WORD.findAll(normal(text)).map { it.value }.toList()
        for (w in tok) learn(w, english)
        val entry = tok.map { entry(it) }
        val join = if (english) BooleanArray(tok.size) else joined(tok)
        val compound = BooleanArray(tok.size) { join[it] || (it + 1 < tok.size && join[it + 1]) }  // “máy in”的 in 不是英文
        // 两种语言里拼法一样的词（a、do、can）挨着英文词时按英文念
        val en = BooleanArray(tok.size) {
            val w = tok[it]
            val e = entry[it]
            english || w[0] == '§' || '\'' in w ||
                (if (e != null) EN_SOUND.containsMatchIn(e[0]) || (ASCII_WORD.containsMatchIn(w) && !SYLLABLE.containsMatchIn(w))
                else ASCII_WORD4.containsMatchIn(w))
        }
        for (step in intArrayOf(1, -1)) {
            val order = if (step == 1) tok.indices else tok.indices.reversed()
            for (i in order) {
                val e = entry[i]
                if (!en[i] && !compound[i] && e != null && e.size > 1 && (i - step) in tok.indices && en[i - step]) en[i] = true
            }
        }
        val out = StringBuilder()
        for (i in tok.indices) {
            val w = tok[i]
            val e = entry[i]
            if (w in PUNCT) {
                out.append(w)
                continue
            }
            val p = if (w[0] == '§') {
                w.drop(1).map { EN_LETTER.getValue(it.toString()) }.joinToString(" ")
            } else if (en[i] && w in two) {
                reading(tok, i)
            } else if (e != null) {
                if (en[i]) e.last() else e[0]
            } else {
                guess(if (english) plainLetters(w) else w)
            }
            if (p.isNotEmpty()) {
                if (out.isNotEmpty()) out.append(' ')
                out.append(p)
            }
        }
        return out.toString()
    }

    /** 整段文字 → 每句的读音符号（没有可念内容的句子去掉） */
    fun phonemes(text: String): List<String> = sentences(text).map { phonemize(it) }.filter { HAS_SOUND.containsMatchIn(it) }

    // ---- 越南语句子：写成词 ----

    private fun normalizeVi(text: String): String {
        var s = sub("""https?:\/\/""", clean(text), "i") { "" }
        s = sub("""\b[\w.+-]+@[\w-]+(\.[\w-]+)+""", s) { m ->
            sub("[_+-]", m.value.replaceFirst("@", " a còng ").replace(".", " chấm ")) { " " }
        }
        s = sub("""\b(?:[a-z0-9-]+\.)+(?:com|vn|org|net|io|edu|gov|co)\b(\/[\w\/.-]*)?""", s, "i") { m ->
            sub("""\/$""", m.value) { "" }.replace(".", " chấm ").replace("/", " trên ").replace("-", " ")
        }
        for ((p, to) in ABBR) s = p.replace(s) { to(it) }
        // 模型自己的名字、连着念会糊的几个字母缩写
        s = sub("""\bviet\s?tiny(?:([\s-]?tts)\b|\b)""", s, "i") { if (g(it, 1).isNotEmpty()) "việt tai ni, ti ti ét" else "việt tai ni" }
        s = sub("""(?<=\p{L})-tts\b""", s, "i") { ", TTS" }
        s = sub("""(?<=[^\s.!?:]\s{1,50})(\p{Lu}\p{L}*\p{Ll}) TTS\b""", s) { g(it, 1) + ", TTS" }
        s = sub("""\b(?:LAN|NLP|OEM|UI)\b""", s) { SPELL.getValue(it.value) }

        // 日期
        fun full(x: String, d: String, m: String, y: String) =
            if (okDate(d, m)) "ngày ${integer(d)} tháng ${integer(m)} năm ${integer(y)}" else x
        s = sub("""(ngày\s+)?\b(\d{1,2})([\/.-])(\d{1,2})\3(\d{4})\b""", s, "i") { full(it.value, g(it, 2), g(it, 4), g(it, 5)) }
        s = sub("""(ngày\s+)?\b(\d{4})-(\d{1,2})-(\d{1,2})\b""", s, "i") { full(it.value, g(it, 4), g(it, 3), g(it, 2)) }
        s = sub("""(tháng\s+|quý\s+)?(?<![\d\/])(\d{1,2})\/(\d{4})\b""", s, "i") {
            if (g(it, 2).toInt() in 1..12) "${g(it, 1).ifEmpty { "tháng " }}${integer(g(it, 2))} năm ${integer(g(it, 3))}" else it.value
        }
        s = sub(
            """((?:ngày|mùng|hôm nay|hôm qua|ngày mai|sáng|trưa|chiều|tối|đêm|sáng nay|chiều nay|tối nay|rằm|lễ|từ|đến|trước|sau|chủ nhật|thứ (?:hai|ba|tư|năm|sáu|bảy|\d)),?\s+|\()?(?<![\d\/.,])(\d{1,2})\/(\d{1,2})(?![\d\/])""",
            s, "i",
        ) {
            val p = g(it, 1)
            val d = g(it, 2)
            val mo = g(it, 3)
            if (okDate(d, mo) && it.value != "24/7" && (p.isNotEmpty() || (d.toInt() > 12 && !(d == "24" && mo == "7")))) {
                "$p${integer(d)} tháng ${integer(mo)}"
            } else {
                "$p${plain(d)} trên ${plain(mo)}"
            }
        }

        // 钟点
        s = sub("""\b(\d{1,2}):(\d{2})(?::(\d{2}))?\b""", s) {
            if (g(it, 1).toInt() < 25 && g(it, 2).toInt() < 60) {
                "${integer(g(it, 1))} giờ ${integer(g(it, 2))} phút" + (if (g(it, 3).isNotEmpty()) " ${integer(g(it, 3))} giây" else "")
            } else {
                it.value
            }
        }
        s = sub("""\b(\d{1,2})\s?[hg](\d{2})(?:\s?(?:p|ph|phút))?(?![\p{L}\d])""", s, "i") { "${integer(g(it, 1))} giờ ${integer(g(it, 2))} phút" }

        // A.R.G.U.S. → ARGUS；505-127-5223 这种是号码，不是范围
        s = sub("""(?<![\p{L}.])(?:\p{Lu}\.){2,}\p{Lu}?(?!\p{L})""", s) { it.value.replace(".", "") + (if (it.value.endsWith(".")) " " else "") }
        s = sub("""(?<![\d.,])\d+(?:-\d+){2,}(?![\d.,])""", s) { m -> m.value.split("-").joinToString(", ") { digits(it) } }

        // 钱写在数字前面、范围、负号、1m75
        s = sub("""([\$€])\s?($NUM)(\s?(?:nghìn|ngàn|triệu|tỷ|tỉ))?""", s) {
            if (g(it, 3).isNotEmpty()) "${g(it, 2)}${g(it, 3)} ${if (g(it, 1) == "$") "đô la" else "euro"}" else "${g(it, 2)} ${g(it, 1)}"
        }
        s = sub("""\b(\d)m(\d{1,2})\b(?!\s?[²2])""", s) {
            val b = g(it, 2)
            if (b == "2" || b == "3" || b == "23") it.value
            else "${DIGIT[g(it, 1).toInt()]} mét ${if (b.length == 1) DIGIT[b.toInt()] else integer(b)}"
        }
        s = sub("""(?<![\d.])(\d{4})[ -](\d{4})(?![\d.])""", s) {
            val a = g(it, 1)
            if ((a == "1800" || a == "1900") && g(it, 2).toInt() !in 1900..2100) "${digits(a)} ${digits(g(it, 2))}" else it.value
        }
        s = sub("""(?<![\d.])(0\d{2,3})[ .-](\d{3})[ .-](\d{3,4})(?![\d.])""", s) { m -> (1..3).joinToString(", ") { digits(g(m, it)) } }
        s = sub("""(\d)\s[-−]\s(?=\d[\d.,]*\s?=)""", s) { g(it, 1) + " trừ " }
        s = sub("""(\d(?:[\d.,]*\d)?\s?(?:%|h|k|km|kg|g|m|cm|đ|tr|triệu|tỷ)?)\s?[-–—]\s?(?=\d)""", s) { g(it, 1) + " đến " }
        s = sub("""(^|[\s(])[-−](?=\d)""", s) { g(it, 1) + "âm " }
        s = sub("""\+(?=\d{8})""", s) { " cộng " }

        // 带单位的数字，然后是其余数字
        s = sub("""($NUM)(\s?)($UNITS)(?![\p{L}\d²³])""", s, "i") {
            val n = g(it, 1)
            val u = g(it, 3)
            // “5 K”“2 s”中间有空格的多半是字母，不是单位
            if (g(it, 2).isNotEmpty() && u.length == 1 && rx("[a-z]", "i").containsMatchIn(u) && u !in "mgl") "${number(n)} $u"
            else " ${number(n)} ${UNIT.getValue(u.lowercase())} "
        }
        s = sub(
            """(?<!\p{L})([Tt]hứ|[Tt]hế kỷ|[Cc]hương|[Pp]hần|[Tt]ập|[Kk]hóa|[Hh]ạng|[Cc]ấp|[Qq]uý|[Kk]ỳ|[Ll]ần|[Vv]ua|[Đđ]ời|[Ll]oại|[Đđ]iều)\s+([IVXL]+)(?!\p{L})""",
            s,
        ) { "${g(it, 1)} ${integer(roman(g(it, 2)).toString())}" }
        s = sub("""(?<=\p{L})(?=\d)|(?<=\d)(?=\p{L})""", s) { " " }
        s = sub(NUM, s) { " ${number(it.value)} " }

        // 符号和标点
        s = sub("""(?<=\p{L})\/(?=\p{L})""", s) { " " }
        s = sub("""[ \t]x[ \t](?=(?:một|hai|ba|bốn|năm|sáu|bảy|tám|chín|mười)(?![a-zA-Z0-9_]))""", s) { " nhân " }
        s = sub("""\*+|_+""", s) { " " }
        s = sub("""[\&+=@~≈≥≤><×÷²#%]""", s) { SYMBOL[it.value] ?: "undefined" }.replace("/", " trên ")
        s = sub("""\s[-–—]+\s""", s) { ", " }
        s = sub("[-–—]", s) { " " }
        s = sub("""(?<!\p{L})'|'(?!\p{L})""", s) { " " }
        s = sub("""…|\.{2,}""", s) { "." }
        s = sub("""[;:()\[\]\{\}]""", s) { "," }
        s = sub("""[^\p{L}\p{M}\s,.?!§']""", s) { " " }

        // 全大写的词：当缩写按字母念，除非整句都是大写
        val shout = isShout(text)
        s = sub("""(?<![\p{L}§])\p{Lu}{2,}(?!\p{L})""", s) {
            val w = it.value
            val low = w.lowercase()
            val c = caps[w]
            if (shout || !rx("^[A-ZĐ]+$").containsMatchIn(w)) low
            else if (c == "*") "§$low"
            else if (!c.isNullOrEmpty() && c != "=") c
            else if (c == "=" || (w.length > 3 && low in words)) low
            else low.map { ch -> LETTER.getValue(ch.toString()) }.joinToString(" ")
        }.lowercase()
        return tidy(sub("""(?<![\p{L}§'])[bcdfghjklmnpqrstvwxzđ](?![\p{L}'])""", s) { LETTER.getValue(it.value) })
    }

    // ---- 英文句子：写成词 ----

    private fun normalizeEnglish(text: String): String {
        var s = sub("""https?:\/\/""", clean(text), "i") { "" }
        s = sub("""\b(?:[\w.+-]+@)?(?:[a-z0-9-]+\.)+(?:com|vn|org|net|io|edu|gov|co|ai|dev)\b(?:\/[\w\/.-]*)?""", s, "i") { m ->
            val a = sub("""^www\.""", sub("""\/$""", m.value) { "" }, "i") { "§www." }
            sub("[_+-]", a.replace("@", " at ").replace(".", " dot ").replace("/", " slash ")) { " " }
        }
        s = sub("""\be\.g\.,?""", s, "i") { "for example" }
        s = sub("""\bi\.e\.,?""", s, "i") { "that is" }
        s = sub("""\betc\b\.?""", s, "i") { "et cetera" }
        s = sub("""(?<=\d\s?)([ap])\.?m\b\.?""", s, "i") { " §${g(it, 1).lowercase()}m " }
        s = sub("""\b([A-Z][a-z]+) St\b\.?""", s) { g(it, 1) + " Street" }
        s = sub("""\b(Mrs?|Ms|Dr|Prof|Gen|Capt|Lt|Sgt|St|vs|Jr|Sr)\b\.?""", s) { EN_TITLE.getValue(g(it, 1)) }
        s = sub("""(?<![A-Za-z.])(?:[A-Z]\.){2,}[A-Z]?(?![A-Za-z])""", s) { it.value.replace(".", "") + (if (it.value.endsWith(".")) " " else "") }

        // 日期和钟点
        s = sub("""\b(\d{4})-(\d{2})-(\d{2})\b""", s) {
            if (g(it, 2).toInt() in 1..12 && g(it, 3).toInt() <= 31) "${MONTHS[g(it, 2).toInt() - 1]} ${enOrdinal(g(it, 3))}, ${enYear(g(it, 1))}" else it.value
        }
        s = sub("""\b(\d{1,2})\/(\d{1,2})\/(\d{4})\b""", s) {
            val (m, d) = if (g(it, 1).toInt() > 12) g(it, 2) to g(it, 1) else g(it, 1) to g(it, 2)
            if (okDate(d, m)) "${MONTHS[m.toInt() - 1]} ${enOrdinal(d)}, ${enYear(g(it, 3))}" else it.value
        }
        s = sub("""\b($MONTH)\s+(\d{1,2})(?:st|nd|rd|th)?(?![\d:.,]*\d)""", s) { "${g(it, 1)} ${enOrdinal(g(it, 2))}" }
        s = sub("""\b($MONTH)\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(?=\d{4}\b)""", s) { "${g(it, 1)} ${enOrdinal(g(it, 2))}, " }
        s = sub("""\b(\d{1,2}):(\d{2})(?::(\d{2}))?(?!\d)(\s?§[ap]m)?""", s) {
            val h = g(it, 1)
            val m = g(it, 2)
            val c = g(it, 3)
            val p = g(it, 4)
            if (h.toInt() > 24 || m.toInt() > 59) {
                it.value
            } else {
                val minutes = if (m == "00") (if (p.isNotEmpty()) "" else "o'clock") else if (m[0] == '0') "oh ${EN_ONES[m.toInt()]}" else enInteger(m)
                "${enInteger(h)} $minutes${if (c.isNotEmpty()) " and ${enInteger(c)} seconds" else ""}$p"
            }
        }

        // 序数、年代、钱、范围、分数
        s = sub("""\b(\d+)(?:st|nd|rd|th)\b""", s, "i") { enOrdinal(g(it, 1)) }
        s = sub("""(?<![\d.,])'?(\d{2}|1[1-9]\d0|20\d0)'?s\b""", s) {
            val n = g(it, 1)
            sub("y$", if (n.length == 4) enYear(n) else enInteger(n)) { "ie" } + "s"
        }
        s = sub("""([\$€£])\s?($EN_NUM)(?:\s?(thousand|million|billion|trillion|k|m|bn)\b)?""", s, "i") {
            val n = g(it, 2)
            val k = g(it, 3)
            val (one, cent) = when (g(it, 1)) { "$" -> "dollar" to "cent"; "€" -> "euro" to "cent"; else -> "pound" to "penny" }
            if (k.isNotEmpty()) {
                "${enNumber(n)} ${mapOf("k" to "thousand", "m" to "million", "bn" to "billion")[k.lowercase()] ?: k} ${one}s"
            } else {
                val plainN = n.replace(",", "")
                val a = plainN.substringBefore('.')
                val b = if ('.' in plainN) plainN.substringAfter('.') else ""
                val w = "${enInteger(a)} $one${if (a.toLong() == 1L) "" else "s"}"
                if (b.length == 2 && b.toInt() != 0) {
                    "${if (a.toLong() != 0L) "$w and " else ""}${enInteger(b)} ${if (b.toInt() == 1) cent else if (cent == "penny") "pence" else cent + "s"}"
                } else if (b.isNotEmpty() && b.toLong() != 0L) {
                    "${enNumber(n)} ${one}s"
                } else {
                    w
                }
            }
        }
        s = sub("""\b1\/2\b""", s) { " a half " }
        s = sub("""\b1\/4\b""", s) { " a quarter " }
        s = sub("""\b3\/4\b""", s) { " three quarters " }
        s = sub("""(?<![\d.])\d+(?:-\d+){2,}(?![\d.,])""", s) { m -> m.value.split("-").joinToString(", ") { enDigits(it) } }
        s = sub("""(\d)\s?[-–—]\s?(?=\d)""", s) { g(it, 1) + " to " }
        s = sub("""(^|[\s(])[-−](?=\d)""", s) { g(it, 1) + "minus " }

        // 带单位的数字、年份、其余数字
        s = sub("""(?<![\d.,])($EN_NUM)\s?($EN_UNITS)(?![\p{L}\d])""", s, "i") {
            val u = EN_UNIT.getValue(g(it, 2).lowercase())
            " ${enNumber(g(it, 1))} ${if (g(it, 1) == "1") u else enPlural(u)} "
        }
        s = sub("""(?<=\p{L})(?=\d)|(?<=\d)(?=\p{L})""", s) { " " }
        s = sub("""(?<![\d.,])(1[1-9]\d\d|20\d\d)(?!\d|[.,]\d)""", s) { " ${enYear(it.value)} " }
        s = sub(EN_NUM, s) { " ${enNumber(it.value)} " }

        // 符号和标点；词里面的撇号留着
        s = sub("""[*_]+""", s) { " " }
        s = sub("""[\&+=@~≈><×÷#%\/]""", s) { EN_SYMBOL.getValue(it.value) }
        s = sub("""\s[-–—]+\s|—""", s) { ", " }
        s = sub("[-–−]", s) { " " }
        s = sub("""…|\.{2,}""", s) { "." }
        s = sub("""[;:()\[\]\{\}]""", s) { "," }
        s = sub("""(?<!\p{L})'|'(?!\p{L})""", s) { " " }
        s = sub("""[^\p{L}\p{M}\s,.?!§']""", s) { " " }
        s = sub("""(?<=\p{Ll})(?=\p{Lu})""", s) { " " }

        // 全大写的词：按字母念，除非它是个词或者整句都是大写
        val shout = isShout(text)
        s = sub("""(?<![\p{L}§'])\p{Lu}{2,}(?![\p{L}'])""", s) {
            val w = it.value
            val low = w.lowercase()
            if (shout || !rx("^[A-Z]+$").containsMatchIn(w)) low
            else if (w == "US" || w == "IT") "§$low"
            else if (low in EN_SMALL || caps[w] == "=" || (w.length > 3 && low in words)) low
            else "§$low"
        }.lowercase()
        return tidy(sub("""(?<![\p{L}§'])[b-hj-z](?![\p{L}'])""", s) { "§" + it.value })
    }

    companion object {
        private const val WS = """\t-\r \x{85}\x{A0}\x{1680}\x{2000}-\x{200A}\x{2028}\x{2029}\x{202F}\x{205F}\x{3000}"""
        private const val WB = "(?:(?<![a-zA-Z0-9_])(?=[a-zA-Z0-9_])|(?<=[a-zA-Z0-9_])(?![a-zA-Z0-9_]))"
        private val cache = java.util.concurrent.ConcurrentHashMap<String, Regex>()

        /** 原版按 JavaScript 含义写的正则 → 手机和电脑含义相同的写法（\b \w \d 只认 ASCII，\s 用原版那组空白，\/ 就是 /） */
        internal fun convert(pattern: String): String {
            val out = StringBuilder(pattern.length + 16)
            var cls = false
            var i = 0
            while (i < pattern.length) {
                val c = pattern[i]
                if (c == '\\' && i + 1 < pattern.length) {
                    when (pattern[i + 1]) {
                        'w' -> out.append(if (cls) "a-zA-Z0-9_" else "[a-zA-Z0-9_]")
                        'd' -> out.append(if (cls) "0-9" else "[0-9]")
                        's' -> out.append(if (cls) WS else "[$WS]")
                        '/' -> out.append('/')
                        'b' -> out.append(WB)
                        else -> out.append(c).append(pattern[i + 1])
                    }
                    i += 2
                    continue
                }
                if (c == '[' && cls) out.append("\\[") else out.append(c)
                cls = c == '[' || (cls && c != ']')
                i++
            }
            return out.toString()
        }

        private fun rx(pattern: String, flags: String = ""): Regex = cache.getOrPut("$flags\u0000$pattern") {
            if ('i' in flags) Regex(convert(pattern), RegexOption.IGNORE_CASE) else Regex(convert(pattern))
        }

        private inline fun sub(pattern: String, s: String, flags: String = "", crossinline to: (MatchResult) -> String): String =
            rx(pattern, flags).replace(s) { to(it) }

        private fun g(m: MatchResult, i: Int): String = m.groups[i]?.value ?: ""

        private fun nfc(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)

        private fun isSpace(c: Char): Boolean = c in '\t'..'\r' || c == ' ' || c == '\u0085' || c == '\u00A0' || c == '\u1680' ||
            c in '\u2000'..'\u200A' || c == '\u2028' || c == '\u2029' || c == '\u202F' || c == '\u205F' || c == '\u3000'

        private val ABBR_END = Regex("""(?:^|[^\p{L}])(?:Mrs?|Ms|Dr|Prof|Gen|Capt|Lt|Sgt|St|vs|TP|GS|PGS|TS|Th\.?S|BS|Q|P)$""")

        /** [at] 前面是不是“缩写加点”（Dr.、TP.、Th.S.） */
        private fun abbrBefore(text: String, at: Int): Boolean {
            if (text[at - 1] != '.') return false
            val end = at - 1
            return ABBR_END.containsMatchIn(text.substring(maxOf(0, end - 5), end))
        }

        private val DIGIT = "không một hai ba bốn năm sáu bảy tám chín".split(" ")
        private val LETTER = mapOf(
            "a" to "a", "b" to "bê", "c" to "xê", "d" to "đê", "đ" to "đê", "e" to "e", "f" to "ép", "g" to "gờ", "h" to "hát", "i" to "i",
            "j" to "giây", "k" to "ca", "l" to "lờ", "m" to "mờ", "n" to "nờ", "o" to "ô", "p" to "phê", "q" to "qui", "r" to "rờ", "s" to "ét",
            "t" to "tê", "u" to "u", "v" to "vê", "w" to "vê kép", "x" to "ích", "y" to "y", "z" to "dét",
        )
        private val EN_LETTER = mapOf(
            "a" to "ˈeɪ", "b" to "bˈiː", "c" to "sˈiː", "d" to "dˈiː", "e" to "ˈiː", "f" to "ˈɛf", "g" to "dʒˈiː", "h" to "ˈeɪtʃ", "i" to "ˈaɪ",
            "j" to "dʒˈeɪ", "k" to "kˈeɪ", "l" to "ˈɛl", "m" to "ˈɛm", "n" to "ˈɛn", "o" to "ˈoʊ", "p" to "pˈiː", "q" to "kjˈuː", "r" to "ˈɑːɹ",
            "s" to "ˈɛs", "t" to "tˈiː", "u" to "jˈuː", "v" to "vˈiː", "w" to "dˈʌbəljˌuː", "x" to "ˈɛks", "y" to "wˈaɪ", "z" to "zˈiː",
        )
        private val UNIT = linkedMapOf(
            "km" to "ki lô mét", "m" to "mét", "cm" to "xen ti mét", "mm" to "mi li mét", "kg" to "ki lô gam", "g" to "gam", "mg" to "mi li gam",
            "l" to "lít", "ml" to "mi li lít", "ha" to "héc ta", "km/h" to "ki lô mét trên giờ", "m/s" to "mét trên giây", "m2" to "mét vuông",
            "m²" to "mét vuông", "km2" to "ki lô mét vuông", "km²" to "ki lô mét vuông", "m3" to "mét khối", "m³" to "mét khối", "%" to "phần trăm",
            "°c" to "độ xê", "°f" to "độ ép", "°" to "độ", "đ" to "đồng", "₫" to "đồng", "vnd" to "việt nam đồng", "vnđ" to "việt nam đồng",
            "$" to "§usd", "usd" to "§usd", "€" to "euro", "eur" to "euro", "k" to "nghìn", "tr" to "triệu", "h" to "giờ", "p" to "phút",
            "s" to "giây", "gb" to "gigabyte", "mb" to "megabyte", "kb" to "kilobyte", "tb" to "terabyte", "v" to "vê", "w" to "oát",
            "kw" to "ki lô oát", "kwh" to "ki lô oát giờ", "hz" to "héc", "mbps" to "megabits per second",
        )
        private val SYMBOL = mapOf(
            "&" to " và ", "+" to " cộng ", "=" to " bằng ", "@" to " a còng ", "~" to " khoảng ", "≈" to " khoảng ", "≥" to " lớn hơn hoặc bằng ",
            "≤" to " nhỏ hơn hoặc bằng ", ">" to " lớn hơn ", "<" to " nhỏ hơn ", "×" to " nhân ", "÷" to " chia ", "²" to " bình phương",
            "#" to " thăng ", "%" to " phần trăm ",
        )
        private val EN_ORD = mapOf("one" to "first", "two" to "second", "three" to "third", "five" to "fifth", "eight" to "eighth", "nine" to "ninth", "twelve" to "twelfth")
        private val EN_TITLE = mapOf(
            "Mr" to "mister", "Mrs" to "missus", "Ms" to "miss", "Dr" to "doctor", "Prof" to "professor", "Gen" to "general", "Capt" to "captain",
            "Lt" to "lieutenant", "Sgt" to "sergeant", "St" to "saint", "vs" to "versus", "Jr" to "junior", "Sr" to "senior",
        )
        private val EN_UNIT = linkedMapOf(
            "km/h" to "kilometer per hour", "mph" to "mile per hour", "km" to "kilometer", "cm" to "centimeter", "mm" to "millimeter", "m" to "meter",
            "kg" to "kilogram", "g" to "gram", "mg" to "milligram", "lb" to "pound", "lbs" to "pound", "ft" to "foot", "ml" to "milliliter",
            "l" to "liter", "gb" to "gigabyte", "mb" to "megabyte", "kb" to "kilobyte", "tb" to "terabyte", "hz" to "hertz", "mhz" to "megahertz",
            "ghz" to "gigahertz", "kw" to "kilowatt", "hrs" to "hour", "hr" to "hour", "min" to "minute", "sec" to "second",
            "°c" to "degree celsius", "°f" to "degree fahrenheit", "°" to "degree", "%" to "percent",
        )
        private val EN_SYMBOL = mapOf(
            "&" to " and ", "+" to " plus ", "=" to " equals ", "@" to " at ", "~" to " about ", "≈" to " about ", ">" to " greater than ",
            "<" to " less than ", "×" to " times ", "÷" to " divided by ", "#" to " number ", "%" to " percent ", "/" to " slash ",
        )
        private val SPELL = mapOf("LAN" to "lan", "NLP" to "en eo pi", "OEM" to "âu i em", "UI" to "iu ai")
        private val ABBR: List<Pair<Regex, (MatchResult) -> String>> = listOf(
            rx("""\bTP\.?\s*HCM\b""", "i") to { _: MatchResult -> "thành phố hồ chí minh" },
            rx("""\bTP\.\s*(?=\p{Lu})""") to { _: MatchResult -> "thành phố " },
            rx("""\bTPHCM\b""") to { _: MatchResult -> "thành phố hồ chí minh" },
            rx("""\bv\.v\.?""", "i") to { _: MatchResult -> "vân vân" },
            rx("""\bGS\.\s*TS\.?""") to { _: MatchResult -> "giáo sư tiến sĩ " },
            rx("""\bPGS\.\s*TS\.?""") to { _: MatchResult -> "phó giáo sư tiến sĩ " },
            rx("""\bTh\.?S\b\.?""") to { _: MatchResult -> "thạc sĩ" },
            rx("""\bTS\.\s*(?=\p{Lu})""") to { _: MatchResult -> "tiến sĩ " },
            rx("""\bBS\.\s*(?=\p{Lu})""") to { _: MatchResult -> "bác sĩ " },
            rx("""\bQ\.\s*(?=\d)""") to { _: MatchResult -> "quận " },
            rx("""\bP\.\s*(?=\d)""") to { _: MatchResult -> "phường " },
            rx("""\bSĐT\b""") to { _: MatchResult -> "số điện thoại" },
            rx("""\bzalo\b""", "i") to { _: MatchResult -> "da lô" },
            rx("""(?<=\p{Ll})(?=\p{Lu})""") to { _: MatchResult -> " " },
            rx("""(nghìn|ngàn|triệu|tỷ|tỉ)\s?(?:\$|usd\b)""", "i") to { m: MatchResult -> g(m, 1) + " đô la" },
            rx("""(nghìn|ngàn|triệu|tỷ|tỉ)\s?(?:₫|đ(?!\p{L})|vnđ\b|vnd\b)""", "i") to { m: MatchResult -> g(m, 1) + " đồng" },
        )
        private val ROMAN = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50)
        private const val NUM = """\d+(?:\.\d{3})+(?:,\d+)?(?![\d])|\d+(?:,\d{3}){2,}(?!\d)|\d+,000(?!\d)|\d+[.,]\d+|\d+"""
        private const val EN_NUM = """\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+\.\d+|\d+"""
        private val EN_ONES =
            "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(" ")
        private val EN_TENS = "_ _ twenty thirty forty fifty sixty seventy eighty ninety".split(" ")
        private val MONTHS = "January February March April May June July August September October November December".split(" ")
        private val MONTH = MONTHS.joinToString("|")
        private val EN_SMALL = ("in on at to of is it be we he me my by do go if no or so up us an as am the and not you all new now for but are " +
            "was has had can get out see who why how yes oh ok").split(" ").toSet()

        private fun unitPattern(keys: Collection<String>): String =
            keys.sortedByDescending { it.length }.joinToString("|") { it.replace("$", "\\$") }

        private val UNITS = unitPattern(UNIT.keys)
        private val EN_UNITS = unitPattern(EN_UNIT.keys)

        // 只在英文读音里出现的音（ây 是 əɪ，所以 ə 后面的 ɪ 不算）
        private val EN_SOUND = Regex("""[æɚɑʌʒθðɾɡʊᵻɐd]|(?<!t)ʃ|[iuɔɜ]ː|aɪ|eɪ|ɔɪ|(?<!ə)ɪ""")
        private val VI_MARK = Regex("[\u0300\u0301\u0302\u0303\u0306\u0309\u031b\u0323đ]")
        private val WORD = rx("""§[a-z]+|[\p{L}\p{M}]+(?:'\p{L}+)*|[,.?!]""")
        private val SYLLABLE = Regex("""^(ngh|ng|nh|ch|gh|gi|kh|ph|qu|th|tr|[bcdđghklmnprstvx])?[aeiouy]{1,3}(ch|nh|ng|[cmnpt])?$""")
        private val ASCII_WORD = Regex("^[a-z]+$")
        private val ASCII_WORD4 = Regex("^[a-z]{4,}$")
        private val HAS_WORD = rx("""[\p{L}\d]""")
        private val HAS_SOUND = rx("""[^\s,.?!]""")
        private val PUNCT = setOf(",", ".", "?", "!")

        /** 按字母猜读音的小模型认的字母表（第 0 个是补位） */
        const val LETTERS = "\u0000abcdefghijklmnopqrstuvwxyz'"

        /** 小模型的输出 [1, 长度, 类别数] → 读音：每一步取分最高的一类，连着重复的和“空”去掉 */
        internal fun decodeLetters(data: FloatArray, steps: Int, classes: Int, sounds: String): String {
            val out = StringBuilder()
            var prev = 0
            for (t in 0 until steps) {
                var best = 0
                for (k in 1 until classes) if (data[t * classes + k] > data[t * classes + best]) best = k
                if (best != 0 && best != prev && best - 1 < sounds.length) out.append(sounds[best - 1])
                prev = best
            }
            return out.toString()
        }

        internal fun plainLetters(w: String): String =
            Normalizer.normalize(w, Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "").replace("đ", "d")

        private fun digits(s: String): String = s.map { DIGIT[it - '0'] }.joinToString(" ")

        private fun below1000(n: Int, full: Boolean): String {
            val h = n / 100
            val t = n / 10 % 10
            val u = n % 10
            val out = ArrayList<String>()
            if (h != 0 || full) { out += DIGIT[h]; out += "trăm" }
            if (t > 1) { out += DIGIT[t]; out += "mươi" } else if (t == 1) out += "mười" else if (u != 0 && (h != 0 || full)) out += "lẻ"
            if (u != 0) out += if (u == 1 && t > 1) "mốt" else if (u == 5 && t != 0) "lăm" else DIGIT[u]
            return out.joinToString(" ")
        }

        /** 一串数字 → 越南语的读法：2026 → hai nghìn không trăm hai mươi sáu */
        internal fun integer(s: String): String {
            if (s.length > 15) return digits(s)
            var n = s.toLong()
            if (n == 0L) return DIGIT[0]
            val groups = ArrayList<Int>()
            while (n != 0L) { groups += (n % 1000).toInt(); n /= 1000 }
            val out = ArrayList<String>()
            for (i in groups.indices.reversed()) {
                if (groups[i] != 0) { out += below1000(groups[i], i < groups.size - 1); out += listOf("", "nghìn", "triệu", "tỷ", "nghìn tỷ")[i] }
            }
            return out.filter { it.isNotEmpty() }.joinToString(" ")
        }

        /** 光秃秃的一串数字：电话、编号一位位念 */
        private fun plain(s: String): String =
            if ((s.length > 1 && s[0] == '0') || (s.length > 6 && !s.endsWith("000"))) digits(s) else integer(s)

        internal fun number(s: String): String {
            if (rx("""^\d+(\.\d{3})+(,\d+)?$""").containsMatchIn(s) && !rx("""^0\d""").containsMatchIn(s)) {
                val a = s.substringBefore(',')
                val b = if (',' in s) s.substringAfter(',') else ""
                return integer(a.replace(".", "")) + (if (b.isNotEmpty()) " phẩy " + digits(b) else "")
            }
            if (rx("""^\d+(,\d{3}){2,}$""").containsMatchIn(s) || rx("""^[1-9]\d*,000$""").containsMatchIn(s)) return integer(s.replace(",", ""))
            rx("""^(\d+)([.,])(\d+)$""").find(s)?.let { m -> return "${plain(g(m, 1))} ${if (g(m, 2) == ",") "phẩy" else "chấm"} ${digits(g(m, 3))}" }
            return if ('.' in s) digits(s.replace(".", "")) else plain(s)
        }

        private fun okDate(d: String, m: String): Boolean = d.toInt() in 1..31 && m.toInt() in 1..12

        private fun roman(s: String): Int {
            val v = s.map { ROMAN.getValue(it) }
            return v.indices.sumOf { val next = if (it + 1 < v.size) v[it + 1] else 0; if (v[it] < next) -v[it] else v[it] }
        }

        private fun tidy(text: String): String {
            var s = sub("""\s+""", text) { " " }
            s = sub("""\s+([,.?!])""", s) { g(it, 1) }
            s = sub("""([,.?!])(?=[^\s,.?!])""", s) { g(it, 1) + " " }
            s = sub("""([,.?!])(?:\s*[,.?!])+""", s) { m -> ("?!.".firstOrNull { it in m.value } ?: ',').toString() }
            return sub("""^[\s,.?!]+|[\s,]+$""", s) { "" }
        }

        private fun clean(text: String): String {
            var s = sub("[\u200b-\u200d\ufeff]", nfc(text)) { "" }
            s = sub("[’‘`]", s) { "'" }
            return sub("""[\r\n]+""", s) { ". " }
        }

        private fun isShout(text: String): Boolean =
            !rx("""\p{Ll}""").containsMatchIn(text) && rx("""\p{Lu}{2,}\s+\p{Lu}{2,}""").containsMatchIn(text)

        private fun enDigits(s: String): String = s.map { EN_ONES[it - '0'] }.joinToString(" ")

        internal fun enInteger(s: String): String {
            if (s.length > 15) return enDigits(s)
            var n = s.toLong()
            if (n == 0L) return "zero"
            val groups = ArrayList<Int>()
            while (n != 0L) { groups += (n % 1000).toInt(); n /= 1000 }
            val out = ArrayList<String>()
            for (i in groups.indices.reversed()) {
                val v = groups[i]
                if (v == 0) continue
                val h = v / 100
                val r = v % 100
                if (h != 0) { out += EN_ONES[h]; out += "hundred" }
                if (r >= 20) out += EN_TENS[r / 10]
                if (r != 0 && (r < 20 || r % 10 != 0)) out += EN_ONES[if (r < 20) r else r % 10]
                out += listOf("", "thousand", "million", "billion", "trillion")[i]
            }
            return out.filter { it.isNotEmpty() }.joinToString(" ")
        }

        internal fun enOrdinal(s: String): String {
            val all = enInteger(s)
            val cut = all.lastIndexOf(' ')
            val a = if (cut >= 0) all.substring(0, cut) else ""
            val w = all.substring(cut + 1)
            return (a + " " + (EN_ORD[w] ?: if (w.endsWith("y")) w.dropLast(1) + "ieth" else w + "th")).trim()
        }

        internal fun enYear(s: String): String {
            val a = s.substring(0, 2).toInt()
            val b = s.substring(2).toInt()
            if (a == 20 && b < 10) return enInteger(s)
            return "${enInteger(a.toString())} ${if (b == 0) "hundred" else if (b < 10) "oh " + EN_ONES[b] else enInteger(b.toString())}"
        }

        private fun enPlural(w: String): String {
            if (w.endsWith("foot")) return w.dropLast(4) + "feet"
            if (w.endsWith("hertz") || w.endsWith("percent")) return w
            val sp = w.indexOf(' ')
            return if (sp < 0) w + "s" else w.substring(0, sp) + "s" + w.substring(sp)
        }

        private fun enNumber(s: String): String {
            val t = s.replace(",", "")
            val a = t.substringBefore('.')
            val b = if ('.' in t) t.substringAfter('.') else ""
            val i = if ((a.length > 1 && a[0] == '0') || (a.length > 6 && s == a)) enDigits(a) else enInteger(a)
            return if (b.isNotEmpty()) "$i point ${enDigits(b)}" else i
        }
    }
}
