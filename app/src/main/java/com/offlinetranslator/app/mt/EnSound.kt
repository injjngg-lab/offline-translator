package com.offlinetranslator.app.mt

import android.content.Context
import org.json.JSONObject

/**
 * 英语专名读音模糊纠错、全场人名统一、不认识的词原样保留（D-004W，与 tests/bench/en_sound.py 逐条一致）。
 *
 * 起因：用户 12-23 真机外放英语团播视频，Tuanbo 先后被认成 Tuan Bowl / twinn bowl / Twan Bull / twine bowl，补一个写法下次又换一个；
 * Douyin 听成 pornogium（被译成“色情作品”）；同一个人名前后 5 种写法。
 * 1. 读音编码 [phonWord] + 加权编辑距离 [dist]：元音互换 0.3、同类辅音 0.4、塞音之间 0.6，按较长一方归一（[score]）；
 * 2. 识别结果里每 1–3 个词的窗口和词条读音比（[soundFind]）：窗口里要有罕见词/不认识的词/缩写，并且同句或前文有场景词才换；
 *    全是常用词的窗口不换（he signs a contract 和 he sets to a contract 读音分不开，宁可不改）；
 * 3. [NameBook]：一段对话里第一次出现的人名写法为准，之后读音近的统一成它；
 * 4. [oovMask]：不认识的小写词翻译前换成占位符，翻完换回原词，不让小模型瞎猜。
 */
object EnSound {
    private const val VOWELS = "AEIOU"
    private val CLS = listOf("pb", "td", "kg", "fv", "szSZ", "CJ", "mnN", "lr", "T")
    private const val PLOS = "pbtdkg"
    private val LET = mapOf(
        'a' to "ei", 'b' to "bi", 'c' to "si", 'd' to "di", 'e' to "i", 'f' to "ef", 'g' to "ji", 'h' to "eich", 'i' to "ai", 'j' to "jei",
        'k' to "kei", 'l' to "el", 'm' to "em", 'n' to "en", 'o' to "ou", 'p' to "pi", 'q' to "kyu", 'r' to "ar", 's' to "es", 't' to "ti",
        'u' to "yu", 'v' to "vi", 'w' to "dabelyu", 'x' to "eks", 'y' to "wai", 'z' to "zi",
    )
    private val RULES = listOf(
        "tion" to "Sn", "sion" to "Zn", "ough" to "o", "augh" to "a", "eigh" to "ei", "igh" to "ai", "ph" to "f", "gh" to "",
        "ck" to "k", "sch" to "sk", "tch" to "C", "ch" to "C", "sh" to "S", "th" to "T", "wh" to "w", "qu" to "kw", "x" to "ks", "dg" to "J",
    )
    val TOKEN = Regex("[A-Za-z]+(?:['’][A-Za-z]+)?")
    val STOP = ("a an the and or but to of in on at for with by from as is are was were be been am i you he she it we they me him her us them " +
        "my your his its our their this that these those so if not no does did have has had will would can could just like oh yeah uh um")
        .split(" ").toSet()
    private const val COMMON = 3.5      // zipf ≥ 3.5 算常用词
    private const val REAL = 2.0        // 单个词 zipf ≥ 2.0 是正经词（bonobo 2.4）：只有几乎一样才换
    private const val EDGE = 5.5        // 几个词的窗口两头是极常用词（want、now）不算：别把旁边的词吞进来
    private const val MIN_LEN = 0.75    // 窗口读音至少是目标读音长度的 3/4（dunno、Doun 这类短词太容易“像”）
    private val TITLES = "mr mrs ms miss dr doctor professor prof president sir madam uncle aunt auntie teacher coach captain officer".split(" ").toSet()
    private const val NAME_COMMON = 4.5 // 人名统一：zipf ≥ 4.5 的常用词（German、Town、Time）不参与

    /**
     * 词频表的紧凑存法（17 万词）：按词排好接成一个长字符串 + 每个词的起点 + 每个词的 zipf×10（一个字节），二分查找。
     * 用 HashMap 要约 20 MB 内存，这样约 3 MB，查一次十几次比较（微秒以内）。
     */
    private class Freq(val blob: String, val starts: IntArray, val z: ByteArray) {
        val size get() = z.size
        fun get(w: String): Double {
            var lo = 0
            var hi = size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val c = cmp(w, starts[mid], starts[mid + 1])
                if (c == 0) return z[mid] / 10.0
                if (c > 0) lo = mid + 1 else hi = mid - 1
            }
            return 0.0
        }
        private fun cmp(w: String, a: Int, b: Int): Int {
            val n = minOf(w.length, b - a)
            for (k in 0 until n) { val d = w[k] - blob[a + k]; if (d != 0) return d }
            return w.length - (b - a)
        }
    }

    @Volatile private var freq: Freq? = null
    @Volatile private var keep: Set<String> = emptySet()
    val loaded get() = (freq?.size ?: 0) > 0

    /** 启动时（后台线程）：词频表 + 成人词表里的英语词（不当成不认识的词） */
    fun load(context: Context) {
        runCatching {
            install(context.assets.open("lexicon/en_freq.tsv").bufferedReader().use { it.readText() },
                context.assets.open("lexicon/adult_lexicon.json").bufferedReader().use { it.readText() })
        }.onFailure { android.util.Log.w("EnSound", "英语词频表加载失败", it) }
            .onSuccess { android.util.Log.i("EnSound", "英语词频表加载：${freq?.size ?: 0} 个词") }
    }

    fun install(freqTsv: String, adultJson: String?) {
        val rows = ArrayList<Pair<String, Int>>(170_000)
        for (l in freqTsv.lineSequence()) {
            if (l.isEmpty() || l.startsWith("#")) continue
            val t = l.indexOf('\t')
            if (t > 0) rows += l.substring(0, t) to l.substring(t + 1).trim().toInt()
        }
        rows.sortWith { x, y -> x.first.compareTo(y.first) }   // String.compareTo 按字符比，和 Freq.cmp 一致
        val sb = StringBuilder()
        val starts = IntArray(rows.size + 1)
        val zs = ByteArray(rows.size)
        var last: String? = null
        var n = 0
        for ((w, v) in rows) {
            if (w == last) continue   // 重复的词只留第一条
            starts[n] = sb.length; sb.append(w); zs[n] = v.coerceIn(0, 127).toByte(); n++; last = w
        }
        starts[n] = sb.length
        val m = Freq(sb.toString(), starts.copyOf(n + 1), zs.copyOf(n))
        val k = HashSet<String>()
        if (adultJson != null) {
            val root = JSONObject(adultJson)
            val forms = ArrayList<String>()
            val cs = root.getJSONArray("concepts")
            for (i in 0 until cs.length()) {
                val en = cs.getJSONObject(i).optJSONObject("forms")?.optJSONArray("en") ?: continue
                for (j in 0 until en.length()) forms += en.getString(j)
            }
            for (sec in listOf("term_only", "ctx_only", "weak")) {
                val en = root.optJSONObject(sec)?.optJSONArray("en") ?: continue
                for (j in 0 until en.length()) forms += en.getString(j)
            }
            val w = Regex("[a-z]+")
            for (f in forms) w.findAll(f.lowercase()).forEach { k += it.value }
        }
        keep = k
        freq = m
    }

    fun zipf(w: String): Double = freq?.get(w.lowercase().replace('’', '\'')) ?: 0.0

    private val SUFFIXES = listOf("'s" to "", "s" to "", "es" to "", "ed" to "", "ed" to "e", "ing" to "", "ing" to "e", "ly" to "", "er" to "",
        "est" to "", "ies" to "y", "ied" to "y", "ness" to "", "able" to "", "able" to "e")

    /** 词频表里有，或者去掉常见词尾后有 */
    fun known(w0: String): Boolean {
        val w = w0.lowercase().replace('’', '\'')
        if (zipf(w) > 0.0) return true
        for ((suf, rep) in SUFFIXES) {
            if (w.endsWith(suf) && w.length - suf.length >= 3 && zipf(w.substring(0, w.length - suf.length) + rep) > 0.0) return true
        }
        return false
    }

    /** 与 Python str.isupper() 一致：有字母、字母全大写（撇号等不算） */
    private fun isUpperWord(w: String) = w.any { it.isLetter() } && w.filter { it.isLetter() }.all { it.isUpperCase() }

    fun isAcronym(w: String) = w.length in 2..5 && isUpperWord(w)

    private fun isVowelLower(c: Char) = c in "aeiou"

    fun phonWord(w: String): String {
        var raw = w.filter { it in 'A'..'Z' || it in 'a'..'z' }
        if (raw.isEmpty()) return ""
        if (isAcronym(raw) || (raw.length <= 4 && raw.none { it.lowercaseChar() in "aeiouy" })) {
            raw = raw.lowercase().map { LET[it] ?: "" }.joinToString("")
        }
        var s = raw.lowercase()
        if (s.length > 3 && s.endsWith("e") && s[s.length - 2] !in "aeiouy") s = s.dropLast(1)
        for ((a, b) in RULES) s = s.replace(a, b)
        s = buildString { for (i in s.indices) append(if (s[i] == 'c' && i + 1 < s.length && s[i + 1] in "eiy") 's' else s[i]) }.replace('c', 'k')
        s = buildString { for (i in s.indices) append(if (s[i] == 'g' && i + 1 < s.length && s[i + 1] in "eiy") 'J' else s[i]) }.replace('j', 'J')
        s = buildString {
            for (i in s.indices) {
                val c = s[i]
                val yCons = c == 'y' && i + 1 < s.length && isVowelLower(s[i + 1]) && (i == 0 || isVowelLower(s[i - 1]))
                append(if (yCons) 'Y' else c)
            }
        }.replace('y', 'i')
        val out = StringBuilder()
        for (ch in s) {
            val c = when (ch) { 'a' -> 'A'; 'e' -> 'E'; 'i' -> 'I'; 'o' -> 'O'; 'u' -> 'U'; 'Y' -> 'y'; else -> ch }
            if (out.isNotEmpty() && (out.last() == c || (c in VOWELS && out.last() in VOWELS))) continue
            out.append(c)
        }
        return out.toString()
    }

    fun phon(text: String): String = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString("") { phonWord(it) }

    private fun sub(a: Char, b: Char): Double {
        if (a == b) return 0.0
        val va = a in VOWELS; val vb = b in VOWELS
        if (va && vb) return 0.3
        if (va || vb) return 1.0
        for (c in CLS) if (a in c && b in c) return 0.4
        if (a in PLOS && b in PLOS) return 0.6
        if ((a in "wy" && b in "wy") || (a in "hy" && b in "hy")) return 0.5
        return 1.0
    }

    private fun ind(c: Char) = if (c in VOWELS) 0.3 else if (c in "hwyr") 0.4 else 0.9

    fun dist(a: String, b: String): Double {
        var prev = DoubleArray(b.length + 1)
        for (j in b.indices) prev[j + 1] = prev[j] + ind(b[j])
        for (ca in a) {
            val cur = DoubleArray(b.length + 1)
            cur[0] = prev[0] + ind(ca)
            for (j in b.indices) cur[j + 1] = minOf(prev[j + 1] + ind(ca), cur[j] + ind(b[j]), prev[j] + sub(ca, b[j]))
            prev = cur
        }
        return prev[b.length]
    }

    fun score(a: String, b: String) = dist(a, b) / maxOf(a.length, b.length, 1)

    /** 一个读音纠错目标：sounds 是读法，scene 是场景词，acr = 只认缩写样子的窗口（MCN） */
    class Target(val form: String, sounds: List<String>, val scene: Regex, val acr: Boolean = false, val rare: Double = 0.22, val oov: Double = 0.26,
                 own: Collection<String> = emptyList()) {
        val ph = sounds.map { phon(it) }
        /** 这个词条自己的写法/错写：碰到的窗口不按读音改（twan bo now 不会改成 tuanbo bo now） */
        val own: Set<String> = own.mapTo(HashSet()) { it.lowercase() }
    }

    data class Hit(val score: Double, val start: Int, val end: Int, val form: String)

        /** 互不重叠的命中，按分数挑（与 en_sound.sound_find 一致）。[skip]：整段就是某个词条写法/错写的窗口不改 */
    fun soundFind(text: String, targets: List<Target>, prev: String = "", skip: Set<String> = emptySet(), maxw: Int = 3): List<Hit> {
        if (!loaded) return emptyList()
        val live = targets.filter { it.scene.containsMatchIn("$prev $text") }
        if (live.isEmpty()) return emptyList()
        // 整句全大写：按小写算，不把 MEAN、DANA 当缩写按字母读
        val src = if (text.none { it in 'a'..'z' }) text.lowercase() else text
        val toks = TOKEN.findAll(src).map { Triple(it.range.first, it.range.last + 1, it.value) }.toList()
        val low = toks.map { it.third.lowercase() }
        // 每个词的读音、词频、是否缩写只算一次（窗口读音 = 各词读音连起来，和 phon(整段) 一样）：每句少算两三倍
        val tph = toks.map { phonWord(it.third) }
        val tz = toks.map { zipf(it.third) }
        val tacr = toks.map { isAcronym(it.third) }
        val prot = live.map { t ->
            val ps = HashSet<Int>()
            for (x in low.indices) for (y in x + 1..minOf(x + 5, low.size)) if (low.subList(x, y).joinToString(" ") in t.own) for (k in x until y) ps += k
            ps
        }
        val best = ArrayList<Hit>()
        for (i in toks.indices) {
            for (j in i until minOf(i + maxw, toks.size)) {
                val ws = toks.subList(i, j + 1).map { it.third }
                if (ws.first().lowercase() in STOP || ws.last().lowercase() in STOP) continue
                if (ws.joinToString(" ").lowercase() in skip) continue
                val p = tph.subList(i, j + 1).joinToString("")
                if (p.length < 3) continue
                val z = tz.subList(i, j + 1)
                if (ws.size > 1 && maxOf(z.first(), z.last()) >= EDGE) continue
                val acr = tacr.subList(i, j + 1).any { it }
                val a = toks[i].first; val b = toks[j].second
                for ((ti, t) in live.withIndex()) {
                    if (t.acr && !acr || (i..j).any { it in prot[ti] }) continue
                    if (acr && !t.acr) continue   // 缩写（DNA）只给缩写类目标（MCN）
                    if (p.length < MIN_LEN * t.ph[0].length || p.length > 1.8 * t.ph.maxOf { it.length }) continue
                    val lim = when {
                        ws.size == 1 && z[0] >= REAL && !acr -> 0.12
                        z.min() == 0.0 -> t.oov
                        z.min() < COMMON || acr -> t.rare
                        else -> 0.1
                    }
                    val s = t.ph.minOf { score(p, it) }
                    if (s > lim) continue
                    if (!t.scene.containsMatchIn(prev + " " + text.substring(0, a) + " " + text.substring(b))) continue
                    best += Hit(s, a, b, t.form)
                }
            }
        }
        // 与 Python 的 best.sort() 一致：先比分数，再比起止位置，再比写法
        best.sortWith(compareBy<Hit>({ it.score }, { it.start }, { it.end }, { it.form }))
        val taken = ArrayList<Hit>()
        for (x in best) if (taken.all { x.end <= it.start || x.start >= it.end }) taken += x
        return taken.sortedBy { it.start }
    }

    fun soundFix(text: String, targets: List<Target>, prev: String = "", skip: Set<String> = emptySet()): String {
        val hs = soundFind(text, targets, prev, skip)
        if (hs.isEmpty()) return text
        val sb = StringBuilder()
        var last = 0
        for (h in hs) {
            sb.append(text, last, h.start).append(h.form)
            last = h.end
        }
        return sb.append(text, last, text.length).toString()
    }

    private val SENT_START = Regex("(?:^|[.!?]\\s+|[\"“]\\s*)$")
    private val POSS = Regex("['’]s$")

    /** 一段对话里的人名：第一次出现的写法为准，之后读音很近的统一成它（与 en_sound.NameBook 一致） */
    class NameBook {
        private val names = ArrayList<List<Pair<String, String>>>()

        private fun isName(text: String, m: MatchResult): String? {
            val w = m.value.replace(POSS, "")
            if (w.isEmpty() || !w[0].isUpperCase() || isUpperWord(w) || w.length < 2 || w.lowercase() in STOP) return null
            if (SENT_START.containsMatchIn(text.substring(0, m.range.first))) return null
            return w
        }

        private data class Tok(val start: Int, val end: Int, val w: String)

        private fun runs(text: String): List<List<Tok>> {
            val runs = ArrayList<List<Tok>>()
            var cur = ArrayList<Tok>()
            for (m in TOKEN.findAll(text)) {
                val w = isName(text, m)
                if (w != null && (cur.isEmpty() || text.substring(cur.last().end, m.range.first).isBlank())) {
                    cur += Tok(m.range.first, m.range.first + w.length, w)
                    if (w != m.value) { runs += cur; cur = ArrayList() }
                    continue
                }
                if (cur.isNotEmpty()) runs += cur
                cur = ArrayList()
                if (w != null) cur += Tok(m.range.first, m.range.first + w.length, w)
            }
            if (cur.isNotEmpty()) runs += cur
            return runs
        }

        private fun match(ws: List<String>): List<String>? {
            val ph = ws.map { phonWord(it) }
            for (reg in names) {
                val rw = reg.map { it.first }
                if (rw == ws) return null
                if (reg.size == ws.size && ws.size >= 2) {
                    val same = rw.indices.count { rw[it] == ws[it] && rw[it].lowercase() !in TITLES }
                    if (same >= 1 && rw.indices.all { i ->
                            val (a, pa) = reg[i]; val b = ws[i]; val pb = ph[i]
                            a == b || (pa.take(1) == pb.take(1) && score(pa, pb) <= 0.35 && zipf(a) < NAME_COMMON && zipf(b) < NAME_COMMON)
                        }) return rw
                }
                if (ws.size == 1) {
                    for ((a, pa) in reg) {
                        if (a != ws[0] && pa.length >= 4 && ph[0].length >= 4 && pa[0] == ph[0][0] && score(pa, ph[0]) <= 0.12 &&
                            zipf(a) < NAME_COMMON && zipf(ws[0]) < NAME_COMMON) return listOf(a)
                    }
                }
            }
            return null
        }

        @Synchronized
        fun unify(text: String): String {
            if (!loaded) return text
            val sb = StringBuilder()
            var last = 0
            for (run in runs(text)) {
                val ws = run.map { it.w }
                val to = match(ws)
                if (to == null) {
                    if (names.none { r -> r.map { it.first } == ws }) names += ws.map { it to phonWord(it) }
                    continue
                }
                sb.append(text, last, run.first().start).append(to.joinToString(" "))
                last = run.last().end
            }
            return sb.append(text, last, text.length).toString()
        }
    }

    // 安卓的正则（ICU）不认 (?U)，用 \p{L}\p{N}_ 写出 Python \w 的意思
    private val OOV_TOKEN = Regex("(?<![\\p{L}\\p{M}\\p{N}_'’-])[a-z][a-z]{4,}(?![\\p{L}\\p{M}\\p{N}_'’-])")
    val PLACEHOLDERS = listOf("XQZ", "XQV", "XQJ")

    /** 不认识的小写词换成占位符（最多 3 个）：返回 (换过的句子, [(占位符, 原词)])；[extra] 另外放过的词（新词表写法） */
    fun oovMask(text: String, extra: Set<String> = emptySet()): Pair<String, List<Pair<String, String>>> {
        if (!loaded) return text to emptyList()
        val pairs = ArrayList<Pair<String, String>>()
        val out = OOV_TOKEN.replace(text) { m ->
            val w = m.value
            if (pairs.size >= PLACEHOLDERS.size || w in extra || w in keep || known(w)) w
            else { val ph = PLACEHOLDERS[pairs.size]; pairs += ph to w; ph }
        }
        return out to pairs
    }

    fun oovRestore(out: String, pairs: List<Pair<String, String>>): String {
        var s = out
        for ((ph, w) in pairs) s = s.replace(ph, w)
        return s
    }
}
