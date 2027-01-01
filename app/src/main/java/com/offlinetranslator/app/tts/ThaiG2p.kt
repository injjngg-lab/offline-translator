package com.offlinetranslator.app.tts

import java.io.InputStream
import java.util.PriorityQueue
import java.util.regex.Matcher
import java.util.regex.Pattern
import java.util.zip.GZIPInputStream

/**
 * 泰语朗读用的“文字 → 读音符号”（D-002R）。MakHam 泰语朗读模型不认泰文，只认一串读音符号。
 *
 * 照原作者用的 FastThaiG2P 的做法重写（电脑对照版 tests/bench/thai_g2p.py，两边逐行对应，改一边必须改另一边）：
 * 规范化（数字、钟点、单位、字母）→ 按词典切词（词典最大匹配，切点只能落在泰文字符簇边界）→ 查读音表 → 表里没有的按拼写规则拼。
 * 读音表在安装包里（assets/tts/th-g2p.tsv.gz.dat，6.2 万词，第一行是模型认的符号表）。
 */
class ThaiG2p(data: InputStream) {
    private val ph = HashMap<String, String>(90_000)
    private val vocab = HashMap<Char, Long>()
    private var maxWord = 1

    init {
        GZIPInputStream(data).bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                if (line.startsWith("#v\t")) {               // 第一行：模型认的符号，按编号排
                    line.substring(3).split('\t').forEachIndexed { i, c -> if (c.length == 1) vocab[c[0]] = i.toLong() }
                    continue
                }
                val t = line.indexOf('\t')
                if (t <= 0) continue
                val w = line.substring(0, t)
                ph[w] = line.substring(t + 1)
                if (w.length > maxWord) maxWord = w.length
            }
        }
    }

    /** 词典里从 start 开始的所有词的结束位置（短的在前） */
    private fun prefixes(text: String, start: Int): List<Int> {
        val out = ArrayList<Int>(4)
        val end = minOf(text.length, start + maxWord)
        for (e in start + 1..end) if (ph.containsKey(text.substring(start, e))) out += e
        return out
    }

    private fun skipEnd(text: String, begin: Int, ok: BooleanArray): Int {
        nonThaiEnd(text, begin)?.let { return it }
        for (pos in begin + 1 until text.length) {
            if (!ok[pos]) continue
            for (e in prefixes(text, pos)) {
                // 后面接得上一个“像样的词”（不是一两个光辅音）就在这里断
                if (ok[e] && !(e - pos <= 2 && (pos until e).all { isCons(text[it]) })) return pos
            }
            if (nonThaiEnd(text, pos) != null) return pos
        }
        return text.length
    }

    fun tokenize(text: String): List<String> {
        val out = ArrayList<String>()
        if (text.isEmpty()) return out
        val n = text.length
        val ok = tccEnds(text)
        var graph = HashMap<Int, MutableList<Int>>()
        var size = 0
        val heap = PriorityQueue<Int>()
        heap.add(0)
        var end = 0
        while (heap.peek()!! < n) {
            val begin = heap.poll()!!
            for (e in prefixes(text, begin)) {
                if (!ok[e]) continue
                graph.getOrPut(begin) { ArrayList() }.add(e)
                size++
                if (!heap.contains(e)) heap.add(e)
                if (size > MAX_GRAPH) break
            }
            if (heap.size == 1) {                            // 只剩一个候选，前面这段没有歧义了
                val path = bfs(graph, end, heap.peek()!!)
                size = 0
                graph = HashMap()
                for (i in 1 until path.size) {
                    out += text.substring(end, path[i])
                    end = path[i]
                }
            } else if (heap.isEmpty()) {                     // 词典里没有，整段当生词
                end = skipEnd(text, begin, ok)
                size = 0
                graph = HashMap()
                out += text.substring(begin, end)
                heap.add(end)
            }
        }
        return out
    }

    private fun bfs(graph: Map<Int, List<Int>>, start: Int, goal: Int): List<Int> {
        val seen = hashSetOf(start)
        val queue = ArrayList<List<Int>>()
        queue += listOf(start)
        var qi = 0
        while (qi < queue.size) {
            val path = queue[qi++]
            for (p in graph[path.last()].orEmpty()) {
                if (p == goal) return path + p
                if (seen.add(p)) queue += path + p
            }
        }
        return listOf(start, goal)
    }

    /** 重复号 ๆ：把前一个词再念一遍 */
    internal fun expandRepeat(text: String): String {
        val toks = ArrayList<String>()
        for (t in tokenize(text)) {
            if ('ๆ' in t && t != "ๆ") {
                t.split('ๆ').forEachIndexed { i, part ->
                    if (i > 0) toks += "ๆ"
                    if (part.isNotEmpty()) toks += part
                }
            } else {
                toks += t
            }
        }
        val out = ArrayList<String>()
        var rep = 0
        for (t in toks.asReversed()) {
            if (t == "ๆ") {
                rep++
            } else if (rep == 0) {
                out += t
            } else if (!t.all { it.isWhitespace() }) {
                repeat(rep + 1) { out += t }
                rep = 0
            }
        }
        return out.asReversed().joinToString("")
    }

    /** 整句的读音符号串：词之间空格，音节之间点 */
    fun phonemes(text: String): String {
        val out = ArrayList<String>()
        for (t in tokenize(normalize(text, this))) {
            if (t.isBlank()) continue
            // 标点照原版的写法：后面带一个平调符号，问号变成喉塞
            val p = ph[t] ?: if (t.any { it in 'ก'..'๎' }) spell(t) else t.replace("?", "ʔ") + "→"
            if (p.isNotEmpty()) out += p
        }
        return out.joinToString(" ")
    }

    /** 交给模型的符号编号：头尾各一个 0，中间最多 [limit] 个 */
    fun ids(text: String, limit: Int = 508): LongArray {
        val body = ArrayList<Long>()
        for (c in phonemes(text)) {
            val id = vocab[c] ?: continue
            if (body.size >= limit) break
            body += id
        }
        return LongArray(body.size + 2) { if (it == 0 || it == body.size + 1) 0L else body[it - 1] }
    }

    /**
     * 同一套切词和读音表，换成 Vachana（Piper 式男声模型）认的写法：声调写成元音上的附加符号，音节连写，
     * 只留句号逗号，原文的空格多停一拍。
     */
    fun vachanaSymbols(text: String): String {
        val out = ArrayList<String>()
        for (t in tokenize(normalize(text, this))) {
            if (t.isBlank()) {
                if (out.isNotEmpty() && out.last().isNotEmpty()) out += ""
                continue
            }
            var p = ph[t]
            if (p == null) {
                if (t.any { it in 'ก'..'๎' }) {
                    p = spell(t)
                } else {
                    val mark = t.firstOrNull { it == '.' || it == ',' }
                    if (mark != null && out.isNotEmpty()) {       // 标点贴着前一个词
                        if (out.last().isEmpty()) out.removeAt(out.size - 1)
                        out[out.size - 1] = out.last() + mark
                    }
                    continue
                }
            }
            if (p.isNotEmpty()) out += p.split(' ').joinToString(" ") { vachanaWord(it) }
        }
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.size - 1)
        return out.joinToString(" ")
    }

    /** Vachana 的输入编号：开头 1、结尾 2，每个符号后面垫一个 0 */
    fun vachanaIds(text: String, limit: Int = 600): LongArray {
        val ids = ArrayList<Long>()
        ids += 1L
        ids += 0L
        for (c in vachanaSymbols(text).take(limit)) {
            val id = VACHANA_IDS[c] ?: continue
            ids += id
            ids += 0L
        }
        ids += 2L
        return ids.toLongArray()
    }

    companion object {
        @Volatile private var sharedOne: ThaiG2p? = null

        /** 朗读和“译文附读音”共用一份（读音表约 6 万词，读入后占约 10 MB，不存两份） */
        fun shared(open: () -> InputStream): ThaiG2p =
            sharedOne ?: synchronized(this) { sharedOne ?: open().use { ThaiG2p(it) }.also { sharedOne = it } }

        private const val MAX_GRAPH = 50

        private val VACHANA_TONE = mapOf('→' to "", '↓' to "\u0300", '↘' to "\u0302", '↑' to "\u0301", '↗' to "\u030C")
        private val VACHANA_IDS: Map<Char, Long> = mapOf(
            ' ' to 3L, ',' to 8L, '.' to 10L, 'a' to 14L, 'b' to 15L, 'd' to 17L, 'e' to 18L, 'f' to 19L, 'h' to 20L, 'i' to 21L,
            'j' to 22L, 'k' to 23L, 'l' to 24L, 'm' to 25L, 'n' to 26L, 'o' to 27L, 'p' to 28L, 'r' to 30L, 's' to 31L, 't' to 32L,
            'u' to 33L, 'w' to 35L, 'ŋ' to 44L, 'ɔ' to 54L, 'ɕ' to 55L, 'ə' to 59L, 'ɛ' to 61L, 'ɯ' to 79L, 'ʔ' to 109L, 'ː' to 122L,
            'ʰ' to 145L, '\u0300' to 161L, '\u0301' to 162L, '\u0302' to 163L, '\u030C' to 164L,
        )
        private const val VOWELS = "aiueoɯɛɔə"

        /** 一个词的读音串（音节用点隔开、末尾是声调箭头）→ Vachana 的写法 */
        fun vachanaWord(word: String): String {
            val sb = StringBuilder()
            for (s0 in word.split('.')) {
                var syl = s0
                var tone = ""
                if (syl.isNotEmpty() && VACHANA_TONE.containsKey(syl.last())) {
                    tone = VACHANA_TONE.getValue(syl.last())
                    syl = syl.dropLast(1)
                }
                syl = syl.replace("ʨ", "tɕ").replace("ɤ", "ə").replace("ia", "iə").replace("ɯa", "ɯə").replace("ua", "uə")
                val i = syl.indexOfFirst { it in VOWELS }
                sb.append(if (i < 0) syl else syl.substring(0, i + 1) + tone + syl.substring(i + 1))
            }
            return sb.toString()
        }

        // ───────────────────────── 1. 规范化 ─────────────────────────
        private val DIGITS = arrayOf("ศูนย์", "หนึ่ง", "สอง", "สาม", "สี่", "ห้า", "หก", "เจ็ด", "แปด", "เก้า")
        private val LETTERS = mapOf(
            'A' to "เอ", 'B' to "บี", 'C' to "ซี", 'D' to "ดี", 'E' to "อี", 'F' to "เอฟ", 'G' to "จี", 'H' to "เอช", 'I' to "ไอ", 'J' to "เจ",
            'K' to "เค", 'L' to "แอล", 'M' to "เอ็ม", 'N' to "เอ็น", 'O' to "โอ", 'P' to "พี", 'Q' to "คิว", 'R' to "อาร์", 'S' to "เอส", 'T' to "ที",
            'U' to "ยู", 'V' to "วี", 'W' to "ดับเบิลยู", 'X' to "เอ็กซ์", 'Y' to "วาย", 'Z' to "แซด",
        )
        private val ABBR = mapOf(
            "ม.ค." to "มกราคม", "ก.พ." to "กุมภาพันธ์", "มี.ค." to "มีนาคม", "เม.ย." to "เมษายน", "พ.ค." to "พฤษภาคม", "มิ.ย." to "มิถุนายน",
            "ก.ค." to "กรกฎาคม", "ส.ค." to "สิงหาคม", "ก.ย." to "กันยายน", "ต.ค." to "ตุลาคม", "พ.ย." to "พฤศจิกายน", "ธ.ค." to "ธันวาคม",
            "พ.ศ." to "พุทธศักราช", "ค.ศ." to "คริสต์ศักราช", "น.ส." to "นางสาว", "นส." to "นางสาว", "ดร." to "ด็อกเตอร์",
            "ผศ." to "ผู้ช่วยศาสตราจารย์", "รศ." to "รองศาสตราจารย์", "นพ." to "นายแพทย์", "พญ." to "แพทย์หญิง", "ทพ." to "ทันตแพทย์",
            "ทพญ." to "ทันตแพทย์หญิง", "ภก." to "เภสัชกร", "ภญ." to "เภสัชกรหญิง", "พล.อ." to "พลเอก", "พล.ท." to "พลโท", "พล.ต." to "พลตรี",
            "พ.อ." to "พันเอก", "พ.ท." to "พันโท", "พ.ต." to "พันตรี", "ร.อ." to "ร้อยเอก", "ร.ท." to "ร้อยโท", "ร.ต." to "ร้อยตรี",
            "พล.ต.อ." to "พลตำรวจเอก", "พล.ต.ท." to "พลตำรวจโท", "พล.ต.ต." to "พลตำรวจตรี", "พ.ต.อ." to "พันตำรวจเอก",
            "พ.ต.ท." to "พันตำรวจโท", "พ.ต.ต." to "พันตำรวจตรี", "ร.ต.อ." to "ร้อยตำรวจเอก", "ร.ต.ท." to "ร้อยตำรวจโท",
            "ร.ต.ต." to "ร้อยตำรวจตรี", "ด.ต." to "ดาบตำรวจ", "ม.ร.ว." to "หม่อมราชวงศ์", "ม.ล." to "หม่อมหลวง",
            "กทม." to "กรุงเทพมหานคร", "รร." to "โรงเรียน", "ร.ร." to "โรงเรียน", "รพ." to "โรงพยาบาล", "ร.พ." to "โรงพยาบาล",
            "บจก." to "บริษัทจำกัด", "ฯลฯ" to "เป็นต้น",
        )
        private val SYMBOLS = mapOf("%" to "เปอร์เซ็นต์", "°C" to "องศาเซลเซียส", "°F" to "องศาฟาเรนไฮต์", "°" to "องศา", "@" to " แอท ", "/" to " ทับ ")
        private val EN_WORDS = mapOf(
            "thb" to "บาท", "usd" to "ดอลลาร์", "eur" to "ยูโร", "vat" to "แวต", "pin" to "พิน", "ram" to "แรม", "wifi" to "ไวไฟ", "otp" to "โอทีพี",
            "covid" to "โควิด", "fifa" to "ฟีฟ่า", "line" to "ไลน์", "facebook" to "เฟซบุ๊ก", "instagram" to "อินสตาแกรม", "amazon" to "อมาซอน",
            "twitter" to "ทวิตเตอร์", "google" to "กูเกิล", "youtube" to "ยูทูบ", "tiktok" to "ติ๊กต็อก", "gmail" to "จีเมล", "hotmail" to "ฮอตเมล",
            "email" to "อีเมล", "com" to "คอม", "net" to "เน็ต", "app" to "แอป", "lazada" to "ลาซาด้า", "shopee" to "ช้อปปี้", "grab" to "แกร็บ",
            "uber" to "อูเบอร์", "whatsapp" to "วอทส์แอป", "paypal" to "เพย์พาล", "promptpay" to "พร้อมเพย์", "truemoney" to "ทรูมันนี่",
        )
        private val UNITS = mapOf(
            "km" to "กิโลเมตร", "cm" to "เซนติเมตร", "mm" to "มิลลิเมตร", "ml" to "มิลลิลิตร", "kwh" to "กิโลวัตต์ชั่วโมง", "kw" to "กิโลวัตต์",
            "mb" to "เมกะไบต์", "gb" to "กิกะไบต์", "tb" to "เทราไบต์", "kb" to "กิโลไบต์", "mbps" to "เมกะบิตต่อวินาที",
            "กม." to "กิโลเมตร", "ซม." to "เซนติเมตร", "มม." to "มิลลิเมตร", "ตร.กม." to "ตารางกิโลเมตร", "ตร.ม." to "ตารางเมตร",
            "ตร.ซม." to "ตารางเซนติเมตร", "ตร.ว." to "ตารางวา", "ลบ.ม." to "ลูกบาศก์เมตร", "มล." to "มิลลิลิตร", "กก." to "กิโลกรัม",
            "มก." to "มิลลิกรัม", "kg" to "กิโลกรัม", "mg" to "มิลลิกรัม",
        )
        private val EMAIL_SEP = mapOf('@' to " แอท ", '.' to " ดอท ", '-' to " ขีด ", '_' to " ขีดล่าง ")
        private val EMAIL_WORDS = mapOf(
            "gmail" to "จีเมล", "hotmail" to "ฮอตเมล", "yahoo" to "ยาฮู", "outlook" to "เอาต์ลุก", "com" to "คอม", "net" to "เน็ต",
            "org" to "ออร์ก", "mail" to "เมล", "email" to "อีเมล",
        )

        private fun alt(keys: Collection<String>) = keys.sortedByDescending { it.length }.joinToString("|") { Pattern.quote(it) }

        private val RX_EMAIL = Pattern.compile("[A-Za-z0-9._-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
        private val RX_EN = Pattern.compile("(" + alt(EN_WORDS.keys) + ")", Pattern.CASE_INSENSITIVE)
        private val RX_UNIT = Pattern.compile("(?<=[0-9]) *(" + alt(UNITS.keys) + ")")
        private val RX_SYMBOL = Pattern.compile(alt(SYMBOLS.keys))
        private val RX_TIME = Pattern.compile("([0-9]{1,2}):([0-9]{2})(?: *(?:นาฬิกา|น\\.))?")
        private val RX_PHONE = Pattern.compile("[0-9]{2,4}[-.][0-9]{3,4}[-.][0-9]{3,4}")
        private val RX_ALNUM = Pattern.compile("[A-Za-z]+-?[0-9]+[-0-9A-Za-z]*|[0-9]+-?[A-Za-z]+[-0-9A-Za-z]*")
        private val RX_COMMA_NUM = Pattern.compile("-?[0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]+)?")
        private val RX_NUM = Pattern.compile("-?[0-9]+(?:\\.[0-9]+)?")
        private val RX_ABBR = Pattern.compile(alt(ABBR.keys))
        private val RX_LATIN = Pattern.compile("[A-Za-z]+")
        private val RX_AM = Pattern.compile("ํ([่-๋]?)า")

        /** 字母或数字（泰文辅音、元音字母算，声调和上下元音符号不算）；用来判断“词的开头” */
        private fun isWord(c: Char) = Character.isLetterOrDigit(c) || c == '_'

        private fun sub(rx: Pattern, text: String, needStart: Boolean = false, fn: (Matcher) -> String): String {
            val m = rx.matcher(text)
            val sb = StringBuilder()
            var last = 0
            while (m.find()) {
                if (needStart && m.start() > 0 && isWord(text[m.start() - 1])) continue
                sb.append(text, last, m.start()).append(fn(m))
                last = m.end()
            }
            return sb.append(text, last, text.length).toString()
        }

        private fun groupThai(n: Int): String {
            if (n == 0) return ""
            val sb = StringBuilder()
            var rest = n
            for ((place, name) in listOf(100000 to "แสน", 10000 to "หมื่น", 1000 to "พัน", 100 to "ร้อย", 10 to "สิบ", 1 to "")) {
                val d = rest / place
                rest %= place
                if (d == 0) continue
                when (place) {
                    1 -> sb.append(if (n > 1 && d == 1) "เอ็ด" else DIGITS[d])
                    10 -> sb.append(if (d == 1) "สิบ" else if (d == 2) "ยี่สิบ" else DIGITS[d] + "สิบ")
                    else -> sb.append(DIGITS[d]).append(name)
                }
            }
            return sb.toString()
        }

        internal fun intThai(v: Long): String {
            if (v == 0L) return "ศูนย์"
            if (v < 0) return "ลบ" + intThai(-v)
            val parts = ArrayList<String>()
            var n = v
            var k = 0
            while (n > 0) {
                val g = (n % 1000000).toInt()
                n /= 1000000
                if (g > 0) parts += groupThai(g) + "ล้าน".repeat(k)
                k++
            }
            return parts.asReversed().joinToString("")
        }

        private fun digitsThai(s: String) = s.map { DIGITS[it - '0'] }.joinToString("")

        private fun decimalThai(s: String): String {
            val dot = s.indexOf('.')
            if (dot < 0) return intThai(s.toLong())
            val a = s.substring(0, dot)
            return intThai(if (a.isEmpty() || a == "-") 0 else a.toLong()) + "จุด" + digitsThai(s.substring(dot + 1))
        }

        private fun number(text: String): String {
            val neg = text.startsWith("-")
            val raw = text.trimStart('-')
            val dot = raw.indexOf('.')
            val a = if (dot < 0) raw else raw.substring(0, dot)
            val b = if (dot < 0) "" else raw.substring(dot + 1)
            if (a.length >= 7) {                             // 七位以上当编号，一个个念
                return (if (neg) "ลบ" else "") + digitsThai(a) + (if (b.isNotEmpty()) "จุด" + digitsThai(b) else "")
            }
            return decimalThai(text)
        }

        private fun letterOrDigit(c: Char, other: (Char) -> String): String =
            if (c in '0'..'9') DIGITS[c - '0'] else LETTERS[c.uppercaseChar()] ?: other(c)

        private fun email(s: String): String {
            val out = StringBuilder()
            val tok = StringBuilder()
            fun flush() {
                if (tok.isEmpty()) return
                out.append(EMAIL_WORDS[tok.toString().lowercase()] ?: tok.map { c -> letterOrDigit(c) { it.toString() } }.joinToString(""))
                tok.setLength(0)
            }
            for (c in s) {
                val sep = EMAIL_SEP[c]
                if (sep != null) {
                    flush()
                    out.append(sep)
                } else {
                    tok.append(c)
                }
            }
            flush()
            return out.toString()
        }

        fun normalize(input: String, g2p: ThaiG2p? = null): String {
            var text = sub(RX_AM, input) { it.group(1)!! + "ำ" }    // 拆开写的 ํา 合回 ำ，不然词典查不到（ทำ、น้ำ）
            if ('ๆ' in text && g2p != null) text = g2p.expandRepeat(text)
            "๐๑๒๓๔๕๖๗๘๙".forEachIndexed { i, c -> text = text.replace(c, '0' + i) }
            text = sub(RX_EMAIL, text) { email(it.group()) }
            text = sub(RX_EN, text, needStart = true) { EN_WORDS.getValue(it.group().lowercase()) }
            text = sub(RX_UNIT, text) { UNITS.getValue(it.group(1)!!) }
            text = sub(RX_SYMBOL, text) { SYMBOLS.getValue(it.group()) }
            text = sub(RX_TIME, text, needStart = true) {
                val mi = it.group(2)!!.toLong()
                intThai(it.group(1)!!.toLong()) + "นาฬิกา" + (if (mi != 0L) intThai(mi) + "นาที" else "")
            }
            text = sub(RX_PHONE, text) { m -> m.group().split('-', '.').joinToString(" ") { digitsThai(it) } }
            text = sub(RX_ALNUM, text) { m -> m.group().map { c -> letterOrDigit(c) { if (it == '-') " " else it.toString() } }.joinToString("") }
            text = sub(RX_COMMA_NUM, text) { decimalThai(it.group().replace(",", "")) }
            text = sub(RX_NUM, text) { number(it.group()) }
            text = sub(RX_ABBR, text) { ABBR.getValue(it.group()) }
            text = sub(RX_LATIN, text) { m -> m.group().map { LETTERS.getValue(it.uppercaseChar()) }.joinToString("") }
            return text.replace("-", " ")
        }

        // ───────────────────────── 2. 切词用的字符簇 ─────────────────────────
        private val RX_TCC: Pattern = Pattern.compile(
            """
            เc็ck
            เcctาะk
            เccีtยะk
            เccีtย(?=[เ-ไก-ฮ]|$)k
            เcc็ck
            เcิc์ck
            เcิtck
            เcีtยะ?k
            เcืtอะ?k
            เc[ิีุู]tย(?=[เ-ไก-ฮ]|$)k
            เctา?ะ?k
            cัtวะk
            c[ัื]tc[ุิะ]?k
            c[ิุู]์
            c[ะ-ู]tk
            cรรc์
            c็
            ct[ะาำ]?k
            ck
            แc็c
            แcc์
            แctะ
            แcc็c
            แccc์
            โctะ
            [เ-ไ]ct
            ก็
            อึ
            หึ
            """.trimIndent().replace("k", "(cc?[dิ]?[์])?").replace("c", "[ก-ฮ]").replace("t", "[่-๋]?").replace("d", "ูุ")
                .trim().split('\n').joinToString("|"),
        )
        private val RX_NONTHAI = Pattern.compile("[-a-zA-Z]+|[0-9]+([,.][0-9]+)*|[ \\t]+|\\r?\\n|[^\\u0E00-\\u0E7F \\t\\r\\n]+")

        private fun matchEnd(rx: Pattern, text: String, p: Int): Int? {
            val m = rx.matcher(text)
            m.region(p, text.length)
            return if (m.lookingAt() && m.end() > p) m.end() else null
        }

        private fun nonThaiEnd(text: String, p: Int) = matchEnd(RX_NONTHAI, text, p)

        /** 哪些位置可以下刀（字符簇的结尾） */
        internal fun tccEnds(text: String): BooleanArray {
            val ok = BooleanArray(text.length + 1)
            var p = 0
            while (p < text.length) {
                p = matchEnd(RX_TCC, text, p) ?: (p + 1)
                ok[p] = true
            }
            return ok
        }

        private fun isCons(c: Char) = c in 'ก'..'ฮ'

        // ───────────────────────── 4. 生词按泰文拼写规则拼读 ─────────────────────────
        private val MID = mapOf('ก' to "k", 'จ' to "ʨ", 'ด' to "d", 'ฎ' to "d", 'ต' to "t", 'ฏ' to "t", 'บ' to "b", 'ป' to "p", 'อ' to "ʔ")
        private val HIGH = mapOf(
            'ข' to "kʰ", 'ฃ' to "kʰ", 'ฉ' to "ʨʰ", 'ฐ' to "tʰ", 'ถ' to "tʰ", 'ผ' to "pʰ", 'ฝ' to "f", 'ศ' to "s", 'ษ' to "s", 'ส' to "s", 'ห' to "h",
        )
        private val LOW = mapOf(
            'ค' to "kʰ", 'ฅ' to "kʰ", 'ฆ' to "kʰ", 'ง' to "ŋ", 'ช' to "ʨʰ", 'ซ' to "s", 'ฌ' to "ʨʰ", 'ญ' to "j", 'ฑ' to "tʰ", 'ฒ' to "tʰ",
            'ณ' to "n", 'ท' to "tʰ", 'ธ' to "tʰ", 'น' to "n", 'พ' to "pʰ", 'ฟ' to "f", 'ภ' to "pʰ", 'ม' to "m", 'ย' to "j", 'ร' to "r",
            'ล' to "l", 'ว' to "w", 'ฬ' to "l", 'ฮ' to "h",
        )
        private val FINAL: Map<Char, String> = HashMap<Char, String>().apply {
            for ((cs, s) in listOf("กขคฆ" to "k", "จชซฎฏฐฑฒดตถทธศษส" to "t", "บปพฟภ" to "p", "นณญรลฬ" to "n", "ม" to "m", "ง" to "ŋ", "ย" to "j", "ว" to "w")) {
                for (c in cs) put(c, s)
            }
        }
        private const val SONOR = "งญนมยรลว"
        private val CLUSTER2 = mapOf('ร' to "กขคตปพดฟบท", 'ล' to "กขคปพผฟบ", 'ว' to "กขค")   // 第二个辅音 → 能和它连读的第一个辅音
        private const val TONE_MARK = "่้๊๋"
        private const val LEAD = "เแโใไ"
        private const val NUCLEUS = "ะัาำิีึืุู็"
        private val RX_SILENT = Regex("[ก-ฮ][ิุ]?์")
        private val RX_NOT_THAI = Regex("[^ก-ฮะ-ูเ-๋]")

        private fun cls(c: Char) = if (c in MID) "mid" else if (c in HIGH) "high" else "low"
        private fun snd(c: Char) = MID[c] ?: HIGH[c] ?: LOW[c] ?: ""

        /** i 处是不是写出来的元音或声调符号（有的话前面两个辅音才算一个声母） */
        private fun hasNucleus(s: String, i: Int) = i < s.length && (s[i] in NUCLEUS || s[i] in TONE_MARK)

        /** 前面两个辅音算不算一个声母：后面紧跟写出来的元音、声调，或者当元音用的 อ ว */
        private fun joins(s: String, i: Int) = hasNucleus(s, i) || (i < s.length && s[i] in "อว" && i + 1 < s.length)

        /** i 处的辅音是不是当前音节的韵尾：后面没有它自己的元音才是 */
        private fun finalOk(s: String, i: Int): Boolean {
            if (i >= s.length || !isCons(s[i])) return false
            val j = i + 1
            if (j >= s.length) return true
            if (s[j] == 'อ' && (j + 1 >= s.length || isCons(s[j + 1]))) return false   // 后面的 อ 是它的元音（ดอก 的 ด）
            return !(s[j] in NUCLEUS || s[j] in TONE_MARK)
        }

        private class Ini(val sound: String, val cls: String, val next: Int)

        /** 从 i 读声母 */
        private fun initial(s: String, i: Int): Ini {
            val c = s[i]
            val nxt = if (i + 1 < s.length) s[i + 1] else null
            if (c == 'ห' && nxt != null && nxt in SONOR && joins(s, i + 2)) return Ini(LOW.getValue(nxt), "high", i + 2)   // ห 带低辅音：按高辅音算
            if (c == 'อ' && nxt == 'ย' && joins(s, i + 2)) return Ini("j", "mid", i + 2)
            if (nxt != null && CLUSTER2[nxt]?.contains(c) == true && joins(s, i + 2)) return Ini(snd(c) + LOW.getValue(nxt), cls(c), i + 2)
            return Ini(snd(c), cls(c), i + 1)
        }

        /** 前置元音后面的声母：เกรียน 这种两个辅音连读的也认 */
        private fun initialAfterLead(s: String, i: Int): Ini {
            val c = s[i]
            val nxt = if (i + 1 < s.length) s[i + 1] else null
            val after = if (i + 2 < s.length) s[i + 2] else null
            val open = after == null || !isCons(after) || finalOk(s, i + 2)
            if (c == 'ห' && nxt != null && nxt in SONOR && open) return Ini(LOW.getValue(nxt), "high", i + 2)
            if (nxt != null && CLUSTER2[nxt]?.contains(c) == true && open) return Ini(snd(c) + LOW.getValue(nxt), cls(c), i + 2)
            return Ini(snd(c), cls(c), i + 1)
        }

        private fun tone(cls: String, mark: Char?, live: Boolean, long: Boolean): String = when {
            mark == '่' -> if (cls == "low") "↘" else "↓"
            mark == '้' -> if (cls == "low") "↑" else "↘"
            mark == '๊' -> "↑"
            mark == '๋' -> "↗"
            live -> if (cls == "high") "↗" else "→"
            cls == "low" -> if (long) "↘" else "↑"
            else -> "↓"
        }

        /** 词典里没有的泰文按拼写规则拼成读音符号；不是泰文（标点等）返回空串 */
        fun spell(word: String): String {
            val s = RX_NOT_THAI.replace(RX_SILENT.replace(word, "").replace("เเ", "แ").replace("ํา", "ำ"), "")
            val out = ArrayList<String>()
            val n = s.length
            var i = 0
            var carry = ""                                   // 前一个音节是“高/中辅音 + 没写的 a”时，把高低带给后面的响音
            var closed = false
            while (i < n) {
                if (closed && i == n - 1 && isCons(s[i])) break   // 闭音节后面多出来的一个辅音不念（จุรณ、ตรึงศ）
                var lead: Char? = null
                if (s[i] in LEAD) {
                    lead = s[i]
                    i++
                }
                if (i >= n || !isCons(s[i])) {
                    if (lead == null) i++                    // 落单的符号，跳过
                    continue
                }
                val start = i
                val ini = if (lead == null) initial(s, i) else initialAfterLead(s, i)
                i = ini.next
                var cl = ini.cls
                if (carry.isNotEmpty() && i == start + 1 && s[start] in SONOR) cl = carry
                carry = ""
                var mark: Char? = null
                var vowel: String
                var long = false
                var fin = ""
                fun takeMark() {
                    while (i < n && (s[i] in TONE_MARK || s[i] == '็')) {
                        if (s[i] in TONE_MARK) mark = s[i]
                        i++
                    }
                }
                val shortSign = i < n && s[i] == '็'
                takeMark()
                val c: Char? = if (i < n) s[i] else null
                if (lead == 'ใ' || lead == 'ไ') {
                    vowel = "a"
                    fin = "j"
                    if (c == 'ย') i++
                } else if (lead == 'เ') {
                    if (c == 'ี' || c == 'ื') {              // เ-ีย เ-ือ
                        i++
                        takeMark()
                        if (i < n && (s[i] == 'ย' || s[i] == 'อ')) {
                            vowel = if (c == 'ี') "ia" else "ɯa"
                            long = true
                            i++
                            if (i < n && s[i] == 'ะ') i++
                        } else {
                            vowel = "eː"
                            long = true
                        }
                    } else if (c == 'ิ') {                   // เ-ิ-
                        i++
                        takeMark()
                        vowel = "ɤː"
                        long = true
                    } else if (c == 'า') {
                        i++
                        if (i < n && s[i] == 'ะ') {
                            i++
                            vowel = "ɔ"
                        } else {
                            vowel = "a"
                            fin = "w"
                        }
                    } else if (c == 'อ' && !hasNucleus(s, i + 1)) {
                        i++
                        if (i < n && s[i] == 'ะ') {
                            i++
                            vowel = "ɤ"
                        } else {
                            vowel = "ɤː"
                            long = true
                        }
                    } else if (c == 'ย' && i + 1 >= n) {
                        i++
                        vowel = "ɤː"
                        long = true
                        fin = "j"
                    } else if (c == 'ะ') {
                        i++
                        vowel = "e"
                    } else if (shortSign) {
                        vowel = "e"
                    } else {
                        vowel = "eː"
                        long = true
                    }
                } else if (lead == 'แ') {
                    if (c == 'ะ') {
                        i++
                        vowel = "ɛ"
                    } else if (shortSign) {
                        vowel = "ɛ"
                    } else {
                        vowel = "ɛː"
                        long = true
                    }
                } else if (lead == 'โ') {
                    if (c == 'ะ') {
                        i++
                        vowel = "o"
                    } else {
                        vowel = "oː"
                        long = true
                    }
                } else if (c == 'ะ') {
                    i++
                    vowel = "a"
                } else if (c == 'ั') {
                    i++
                    takeMark()
                    if (i < n && s[i] == 'ว' && (!hasNucleus(s, i + 1) || s[i + 1] == 'ะ')) {
                        i++
                        vowel = "ua"
                        long = true
                        if (i < n && s[i] == 'ะ') i++
                    } else {
                        vowel = "a"
                    }
                } else if (c == 'า') {
                    i++
                    vowel = "aː"
                    long = true
                } else if (c == 'ำ') {
                    i++
                    vowel = "a"
                    fin = "m"
                } else if (c != null && c in "ิีึืุู") {
                    i++
                    takeMark()
                    when (c) {
                        'ิ' -> vowel = "i"
                        'ี' -> { vowel = "iː"; long = true }
                        'ึ' -> vowel = "ɯ"
                        'ื' -> { vowel = "ɯː"; long = true }
                        'ุ' -> vowel = "u"
                        else -> { vowel = "uː"; long = true }
                    }
                    if (c == 'ื' && i < n && s[i] == 'อ' && !hasNucleus(s, i + 1)) i++
                } else if (c == 'ร' && i + 1 < n && s[i + 1] == 'ร') {   // -รร-
                    i += 2
                    vowel = "a"
                    if (!finalOk(s, i)) fin = "n"
                } else if (c == 'อ' && !hasNucleus(s, i + 1)) {
                    i++
                    if (shortSign) {
                        vowel = "ɔ"
                    } else {
                        vowel = "ɔː"
                        long = true
                    }
                } else if (c == 'ว' && finalOk(s, i + 1) && !hasNucleus(s, i + 1)) {
                    i++
                    vowel = "ua"
                    long = true
                } else if (finalOk(s, i)) {
                    vowel = "o"                              // 两个辅音夹着没写的 o
                } else {
                    vowel = if (i < n) "a" else "ɔː"         // 光一个辅音：词中间念 a，落单的念字母名
                    long = i >= n
                    if (i < n && cl != "low" && lead == null) carry = cl
                }
                takeMark()
                val openOnly = (i > 0 && s[i - 1] == 'ะ') || lead == 'ใ' || lead == 'ไ'   // 写了 ะ 的音节后面不再带韵尾
                if (fin.isEmpty() && !openOnly && finalOk(s, i)) {
                    fin = FINAL[s[i]] ?: ""
                    i++
                    if (mark == '่' && (vowel == "ɔː" || vowel == "eː" || vowel == "ɛː")) {   // 带第一声调号又有韵尾的，多数念短
                        vowel = vowel.substring(0, 1)
                        long = false
                    }
                }
                val live = fin == "n" || fin == "m" || fin == "ŋ" || fin == "j" || fin == "w" || (fin.isEmpty() && long)
                val t = tone(cl, mark, live, long)
                if (fin.isEmpty() && !long && i >= n) fin = "ʔ"     // 词尾的短元音收喉塞（读音表里就是这么标的）
                closed = fin.isNotEmpty() && fin != "ʔ"
                out += ini.sound + vowel + fin + t
            }
            return out.joinToString(".")
        }
    }
}
