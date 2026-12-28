package com.offlinetranslator.app.tts

import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.regex.Pattern

/**
 * 英语文字 → 读音符号和每个词的词性（D-002R，英语朗读 nano-edge 用）。
 *
 * 照原仓库 nano_frontend.py 搬的（它本身是 Kokoro 的英语前端 misaki 0.9.4 + spaCy 切词和词性标注的纯数据版）：
 * 切词 → 词性 → 查词典（按词性选读音、-s/-ed/-ing 词干、数字和钱数读法、the/to/a 随后面的音变）→ 词典没有的查
 * 预先算好的读音大表、再没有的用小网络猜 → 按 510 个符号一段切开。对照实现 tests/bench/en_g2p.py。
 * [dir] 里要有 tokenizer.json、tagger.json、tagger.safetensors、g2p.safetensors、lexicon-us.tsv.gz、espeak-us.tsv.gz。
 */
internal class EnG2p(dir: File, cache: File = dir) {
    class Tok(
        var text: String,
        var tag: String,
        var whitespace: String,
        var phonemes: String? = null,
        var isHead: Boolean = true,
        var alias: String? = null,
        var stress: Double? = null,
        var currency: String? = null,
        var prespace: Boolean = false,
    )

    class Chunk(val phonemes: String, val tokens: List<Tok>)

    private class Ctx(val futureVowel: Boolean? = null, val futureTo: Boolean = false)

    private val tokenizer = EnTokenizer(File(dir, "tokenizer.json"))
    private val tagger = EnTagger(File(dir, "tagger.json"), File(dir, "tagger.safetensors"), tokenizer)
    private val guesser = EnGuesser(File(dir, "g2p.safetensors"))
    private val lexicon = SortedTsv(File(dir, "lexicon-us.tsv.gz"), File(cache, "lexicon-us.sorted"))
    private val table = SortedTsv(File(dir, "espeak-us.tsv.gz"), File(cache, "espeak-us.sorted"))

    // ───────────────────────── 词典 ─────────────────────────

    /** 词典里的一条：一个读音，或按词性分的几个读音（值可以是 null） */
    private fun raw(tier: Char, word: String): Any? {
        if (word.isEmpty() || '\t' in word || '\n' in word) return null
        val v = lexicon.get("$tier\t$word\t") ?: return null
        if (!v.startsWith("{")) return v
        val o = JSONObject(v)
        val m = HashMap<String, String?>()
        for (k in o.keys()) m[k] = if (o.isNull(k)) null else o.getString(k)
        return m
    }

    /** 原版把词典“长”了一遍：小写词补一个首字母大写的写法，首字母大写的补一个小写的；这里查的时候现算 */
    private fun entry(tier: Char, x: String): Any? {
        raw(tier, x)?.let { return it }
        if (x.length < 2) return null
        val lower = x.lowercase()
        if (x == lower) {
            val k = capitalize(x)
            if (k != x) return raw(tier, k)
        } else if (x == capitalize(lower)) {
            return raw(tier, lower)
        }
        return null
    }

    private fun gold(w: String) = entry('g', w)
    private fun silver(w: String) = entry('s', w)

    private fun getNnp(word: String): String? {
        val sb = StringBuilder()
        for (c in word) {
            if (!c.isLetter()) continue
            sb.append(raw('g', c.uppercase()) as? String ?: return null)
        }
        val ps = applyStress(sb.toString(), 0.0) ?: return null
        val at = ps.lastIndexOf(SECONDARY)
        return if (at < 0) ps else ps.substring(0, at) + PRIMARY + ps.substring(at + 1)
    }

    private fun special(word: String, tag: String, stress: Double?, ctx: Ctx?): String? {
        if (tag == "ADD" && word in ADD_SYMBOLS) return lookup(ADD_SYMBOLS.getValue(word), null, -0.5, ctx)
        if (word in SYMBOLS) return lookup(SYMBOLS.getValue(word), null, null, ctx)
        if ('.' in word.trim('.') && word.replace(".", "").let { it.isNotEmpty() && it.all(Char::isLetter) } &&
            word.split('.').maxOf { it.length } < 3
        ) return getNnp(word)
        when (word) {
            "a", "A" -> return if (tag == "DT") "ɐ" else "ˈA"
            "am", "Am", "AM" -> {
                if (tag.startsWith("NN")) return getNnp(word)
                if (ctx?.futureVowel == null || word != "am" || (stress != null && stress > 0)) return gold("am") as? String
                return "ɐm"
            }
            "an", "An", "AN" -> {
                if (word == "AN" && tag.startsWith("NN")) return getNnp(word)
                return "ɐn"
            }
            "by", "By", "BY" -> if (parentTag(tag) == "ADV") return "bˈI"
            "used", "Used", "USED" -> {
                val u = gold("used") as? Map<*, *> ?: return null
                return (if (tag in setOf("VBD", "JJ") && ctx?.futureTo == true) u["VBD"] else u["DEFAULT"]) as? String
            }
        }
        if (word == "I" && tag == "PRP") return "${SECONDARY}I"
        if (word == "to" || word == "To" || (word == "TO" && tag in setOf("TO", "IN"))) {
            return when (ctx?.futureVowel) { null -> gold("to") as? String; false -> "tə"; true -> "tʊ" }
        }
        if (word == "in" || word == "In" || (word == "IN" && tag != "NNP")) {
            return (if (ctx?.futureVowel == null || tag != "IN") PRIMARY.toString() else "") + "ɪn"
        }
        if (word == "the" || word == "The" || (word == "THE" && tag == "DT")) return if (ctx?.futureVowel == true) "ði" else "ðə"
        if (tag == "IN" && RX_VS.matcher(word).matches()) return lookup("versus", null, null, ctx)
        return null
    }

    private fun isKnown(word: String): Boolean {
        if (gold(word) != null || word in SYMBOLS || silver(word) != null) return true
        if (word.isEmpty() || !word.all(Char::isLetter) || !word.all(::lexChar)) return false
        if (word.length == 1) return true
        if (word == word.uppercase() && gold(word.lowercase()) != null) return true
        return word.substring(1) == word.substring(1).uppercase()
    }

    private fun lookup(word0: String, tag0: String?, stress: Double?, ctx: Ctx?): String? {
        var word = word0
        var tag = tag0
        var isNnp = false
        if (word == word.uppercase() && gold(word) == null) {
            word = word.lowercase()
            isNnp = tag == "NNP"
        }
        var e: Any? = gold(word)
        if (e == null && !isNnp) e = silver(word)
        var ps: String?
        if (e is Map<*, *>) {
            if (ctx != null && ctx.futureVowel == null && e.containsKey("None")) tag = "None"
            else if (!e.containsKey(tag)) tag = parentTag(tag)
            ps = (if (e.containsKey(tag)) e[tag] else e["DEFAULT"]) as? String
        } else {
            ps = e as? String
        }
        if (ps == null || (isNnp && PRIMARY !in ps)) return getNnp(word)
        return applyStress(ps, stress)
    }

    private fun addS(stem: String?): String? = when {
        stem.isNullOrEmpty() -> null
        stem.last() in "ptkfθ" -> stem + "s"
        stem.last() in "szʃʒʧʤ" -> stem + "ᵻz"
        else -> stem + "z"
    }

    private fun stemS(word: String, tag: String?, stress: Double?, ctx: Ctx?): String? {
        if (word.length < 3 || !word.endsWith("s")) return null
        val stem = when {
            !word.endsWith("ss") && isKnown(word.dropLast(1)) -> word.dropLast(1)
            (word.endsWith("'s") || (word.length > 4 && word.endsWith("es") && !word.endsWith("ies"))) && isKnown(word.dropLast(2)) -> word.dropLast(2)
            word.length > 4 && word.endsWith("ies") && isKnown(word.dropLast(3) + "y") -> word.dropLast(3) + "y"
            else -> return null
        }
        return addS(lookup(stem, tag, stress, ctx))
    }

    private fun addEd(stem: String?): String? = when {
        stem.isNullOrEmpty() -> null
        stem.last() in "pkfθʃsʧ" -> stem + "t"
        stem.last() == 'd' -> stem + "ᵻd"
        stem.last() != 't' -> stem + "d"
        stem.length < 2 -> stem + "ɪd"
        stem[stem.length - 2] in US_TAUS -> stem.dropLast(1) + "ɾᵻd"
        else -> stem + "ᵻd"
    }

    private fun stemEd(word: String, tag: String?, stress: Double?, ctx: Ctx?): String? {
        if (word.length < 4 || !word.endsWith("d")) return null
        val stem = when {
            !word.endsWith("dd") && isKnown(word.dropLast(1)) -> word.dropLast(1)
            word.length > 4 && word.endsWith("ed") && !word.endsWith("eed") && isKnown(word.dropLast(2)) -> word.dropLast(2)
            else -> return null
        }
        return addEd(lookup(stem, tag, stress, ctx))
    }

    private fun addIng(stem: String?): String? = when {
        stem.isNullOrEmpty() -> null
        stem.length > 1 && stem.last() == 't' && stem[stem.length - 2] in US_TAUS -> stem.dropLast(1) + "ɾɪŋ"
        else -> stem + "ɪŋ"
    }

    private fun stemIng(word: String, tag: String?, stress: Double?, ctx: Ctx?): String? {
        if (word.length < 5 || !word.endsWith("ing")) return null
        val stem = when {
            word.length > 5 && isKnown(word.dropLast(3)) -> word.dropLast(3)
            isKnown(word.dropLast(3) + "e") -> word.dropLast(3) + "e"
            word.length > 5 && RX_DOUBLED.matcher(word).find() && isKnown(word.dropLast(4)) -> word.dropLast(4)
            else -> return null
        }
        return addIng(lookup(stem, tag, stress, ctx))
    }

    private fun getWord(word0: String, tag: String, stress: Double?, ctx: Ctx?): String? {
        special(word0, tag, stress, ctx)?.let { return it }
        var word = word0
        val wl = word.lowercase()
        if (word.length > 1 && word.replace("'", "").let { it.isNotEmpty() && it.all(Char::isLetter) } && word != wl &&
            (tag != "NNP" || word.length > 7) && gold(word) == null && silver(word) == null &&
            (word == word.uppercase() || word.substring(1) == word.substring(1).lowercase()) &&
            (gold(wl) != null || silver(wl) != null || !stemS(wl, tag, stress, ctx).isNullOrEmpty() ||
                !stemEd(wl, tag, stress, ctx).isNullOrEmpty() || !stemIng(wl, tag, stress, ctx).isNullOrEmpty())
        ) word = wl
        if (isKnown(word)) return lookup(word, tag, stress, ctx)
        if (word.endsWith("s'") && isKnown(word.dropLast(2) + "'s")) return lookup(word.dropLast(2) + "'s", tag, stress, ctx)
        if (word.endsWith("'") && isKnown(word.dropLast(1))) return lookup(word.dropLast(1), tag, stress, ctx)
        stemS(word, tag, stress, ctx)?.let { return it }
        stemEd(word, tag, stress, ctx)?.let { return it }
        stemIng(word, tag, stress ?: 0.5, ctx)?.let { return it }
        return null
    }

    private fun getNumber(word0: String, currency: String?, isHead: Boolean): String? {
        val m = RX_NUM_SUFFIX.matcher(word0)
        val suffix = if (m.find()) m.group() else null
        var word = if (suffix != null) word0.dropLast(suffix.length) else word0
        val result = ArrayList<String>()
        if (word.startsWith("-")) {
            result += lookup("minus", null, null, null) ?: ""
            word = word.substring(1)
        }
        fun extendWords(words: String) {
            for (w in RX_NOT_LOWER.split(words, -1)) {
                if (w != "and") result += lookup(w, null, if (w == "point") -2.0 else null, null) ?: ""
            }
        }
        fun extendNum(num: String) {
            if (num.isNotEmpty() && num.all { it in '0'..'9' }) extendWords(EnNumbers.cardinal(num))
        }
        val ordinalSuffix = suffix in ORDINALS
        if (isDigits(word) && ordinalSuffix) {
            extendWords(EnNumbers.ordinal(word))
        } else if (result.isEmpty() && word.length == 4 && currency !in CURRENCIES && isDigits(word)) {
            extendWords(EnNumbers.year(word.toInt()))
        } else if (!isHead && '.' !in word) {
            val num = word.replace(",", "")
            if (num.isEmpty()) return null
            if (num[0] == '0' || num.length > 3) {
                for (n in num) extendNum(n.toString())
            } else if (num.length == 3 && !num.endsWith("00")) {
                extendNum(num.substring(0, 1))
                if (num[1] == '0') {
                    result += lookup("O", null, -2.0, null) ?: ""
                    extendNum(num.substring(2))
                } else {
                    extendNum(num.substring(1))
                }
            } else {
                extendNum(num)
            }
        } else if (word.count { it == '.' } > 1 || !isHead) {
            for (num in word.replace(",", "").split('.')) {
                if (num.isEmpty()) continue
                if (num[0] == '0' || (num.length != 2 && num.drop(1).any { it != '0' })) {
                    for (n in num) extendNum(n.toString())
                } else {
                    extendNum(num)
                }
            }
        } else if (currency in CURRENCIES && isCurrency(word)) {
            val units = CURRENCIES.getValue(currency!!)
            var pairs = word.replace(",", "").split('.').zip(units).map { (n, u) -> (if (n.isEmpty()) "0" else n) to u }
            if (pairs.any { !isDigits(it.first) }) return null
            if (pairs.size > 1) {
                if (isZero(pairs[1].first)) pairs = pairs.take(1) else if (isZero(pairs[0].first)) pairs = pairs.drop(1)
            }
            for ((i, p) in pairs.withIndex()) {
                if (i > 0) result += lookup("and", null, null, null) ?: ""
                extendNum(p.first)
                val one = p.first.trimStart('0') == "1"
                result += (if (!one && p.second != "pence") stemS(p.second + "s", null, null, null) else lookup(p.second, null, null, null)) ?: ""
            }
        } else {
            val words = if (isDigits(word)) {
                EnNumbers.cardinal(word)
            } else if ('.' !in word) {
                val n = word.replace(",", "")
                if (!isDigits(n)) return null
                if (ordinalSuffix) EnNumbers.ordinal(n) else EnNumbers.cardinal(n)
            } else {
                val w = word.replace(",", "")
                if (w[0] == '.') "point " + w.substring(1).filter { it in '0'..'9' }.map { EnNumbers.cardinal(it.toString()) }.joinToString(" ")
                else EnNumbers.decimal(w)
            }
            extendWords(words)
        }
        if (result.isEmpty()) return null
        val joined = result.joinToString(" ")
        return when (suffix) {
            "s", "'s" -> addS(joined)
            "ed", "'d" -> addEd(joined)
            "ing" -> addIng(joined)
            else -> joined
        }
    }

    private fun appendCurrency(ps: String, currency: String?): String {
        val unit = CURRENCIES[currency ?: return ps] ?: return ps
        val c = stemS(unit.first() + "s", null, null, null) ?: return ps
        return "$ps $c"
    }

    /** 词典这一层：一个词（或几个连着的小词拼成的词）的读音，查不到返回 null */
    private fun lex(tk: Tok, ctx: Ctx): String? {
        var word = (tk.alias ?: tk.text).replace('‘', '\'').replace('’', '\'')
        word = Normalizer.normalize(word, Normalizer.Form.NFKC)
        if (word.any { it.isDigit() && it !in '0'..'9' }) {
            word = word.map { c -> if (c.isDigit()) Character.getNumericValue(c).let { n -> if (n in 0..9) ('0' + n) else c } else c }.joinToString("")
        }
        val stress = if (word == word.lowercase()) null else if (word == word.uppercase()) 2.0 else 0.5
        getWord(word, tk.tag, stress, ctx)?.let { return applyStress(appendCurrency(it, tk.currency), tk.stress) }
        if (isNumber(word, tk.isHead)) return applyStress(getNumber(word, tk.currency, tk.isHead), tk.stress)
        return null
    }

    // ───────────────────────── 词典没有的：读音大表 + 小网络 ─────────────────────────

    private fun tableGet(key: String): String? = if (key.isEmpty() || '\t' in key || '\n' in key) null else table.get("$key\t")

    /** 一串字母（中间可以有撇号）；返回（读音，是不是全从表里来的） */
    private fun word(w0: String): Pair<String?, Boolean> {
        val w = w0.replace('’', '\'').trim('\'')
        val parts = RX_CAMEL.split(w).filter { it.isNotEmpty() }
        if (parts.size > 1) {
            val got = parts.map { word(it) }.toMutableList()
            if (parts[0] == "Mc") got[0] = (if (got[1].first?.take(1) in setOf("k", "ɡ")) "mə" else "mək") to true
            return got.mapNotNull { it.first }.filter { it.isNotEmpty() }.joinToString(" ") to got.all { it.second }
        }
        val lower = w.lowercase()
        tableGet(lower)?.let { return it to true }
        tableGet(EnGuesser.foldAccents(lower))?.let { return it to true }
        val cut = w.lastIndexOf('\'')
        if (cut > 0) {
            val head = w.substring(0, cut)
            val tail = w.substring(cut + 1).lowercase()
            CONTRACTION_ENDS[tail]?.let { end ->
                val (ps, ok) = word(head)
                if (tail == "s") {
                    if (ps.isNullOrEmpty()) return ps to ok
                    return ps + (if (RX_SIBILANT.matcher(head.lowercase()).find()) "ᵻz" else "z") to ok
                }
                return (ps ?: "") + end to ok
            }
        }
        if ('\'' in w) {
            val first = w.substringBefore('\'')
            val got = word(w.substringAfter('\''))
            val lead = APOSTROPHE_PREFIX[first.lowercase()]
            if (lead == null) {
                val got0 = word(first)
                return (got0.first ?: "") + (got.first ?: "") to (got0.second && got.second)
            }
            return lead + (got.first ?: "") to got.second
        }
        return guesser.guess(w.replace("æ", "ae").replace("œ", "oe").replace("Æ", "Ae").replace("Œ", "Oe")) to false
    }

    private fun number(d: String): Pair<String?, Boolean> {
        tableGet(d)?.let { return it to true }
        return phonemes(EnNumbers.cardinal(d)) to false
    }

    /** 词典查不到时：整词在读音大表里就用它，否则拆成字母段、数字段、符号一段段读 */
    private fun fallback(tk: Tok): String? {
        val text = tk.text
        if (!RX_CAMEL.matcher(text).find()) tableGet(text.lowercase())?.let { return it }
        val runs = ArrayList<String>()
        RX_RUNS.matcher(text).let { m -> while (m.find()) runs += m.group() }
        fun kind(r: String): String = when {
            r[0].isLetter() -> "L"
            r[0].isDigit() -> "D"
            r.all { it.isWhitespace() } -> " "
            else -> r
        }
        val out = StringBuilder()
        for ((i, r) in runs.withIndex()) {
            val k = kind(r)
            val prev = if (i > 0) kind(runs[i - 1]) else ""
            val nxt = if (i + 1 < runs.size) kind(runs[i + 1]) else ""
            when {
                k == "L" || k == "D" -> {
                    val ps = if (k == "L") word(r).first else number(r).first
                    if (!ps.isNullOrEmpty()) {
                        if (out.isNotEmpty() && (prev == "L" || prev == "D") && prev != k) out.append(' ')
                        out.append(ps)
                    }
                }
                k == "-" -> out.append(if (prev == "D" && nxt == "D") " " + (word("dash").first ?: "") + " " else if (prev == "L" && nxt == "L") "" else " ")
                k == "–" -> out.append(' ')
                k.length == 1 && k[0] in PUNCTS -> out.append(k)
                k in SYMBOL_WORDS -> out.append(' ').append(word(SYMBOL_WORDS.getValue(k)).first ?: "").append(' ')
                k == " " -> out.append(' ')
            }
        }
        return RX_SPACES.matcher(out).replaceAll(" ").trim(' ').ifEmpty { null }
    }

    // ───────────────────────── 整句 ─────────────────────────

    /**
     * 把词再拆细（I'm、U.S.、3rd 这类），再把中间没有空格的小词归成一组。原版里一组只剩一个词时会拆回单个词，
     * 所以这里统一用列表，只有一个元素的就是单个词。
     */
    private fun retokenize(tokens: List<Tok>): List<MutableList<Tok>> {
        val words = ArrayList<MutableList<Tok>>()
        val grouped = ArrayList<Boolean>()                  // 这一项是不是“还能往后接”的词组
        var currency: String? = null
        for ((i, token) in tokens.withIndex()) {
            val tks = ArrayList<Tok>()
            val m = RX_SUBTOKEN.matcher(token.text)
            while (m.find()) if (m.end() > m.start()) tks += Tok(m.group(), token.tag, "", stress = token.stress)
            if (tks.isEmpty()) tks += Tok(token.text, token.tag, "", stress = token.stress)
            tks.last().whitespace = token.whitespace
            for ((j, tk) in tks.withIndex()) {
                if (tk.tag == "$" && tk.text in CURRENCIES) {
                    currency = tk.text
                    tk.phonemes = ""
                } else if (tk.tag == ":" && (tk.text == "-" || tk.text == "–")) {
                    tk.phonemes = "—"
                } else if (tk.tag in PUNCT_TAGS && !tk.text.all { it.lowercaseChar() in 'a'..'z' }) {
                    tk.phonemes = PUNCT_TAG_PHONEMES[tk.tag] ?: tk.text.filter { it in PUNCTS }
                } else if (currency != null) {
                    if (tk.tag != "CD") currency = null
                    else if (j + 1 == tks.size && (i + 1 == tokens.size || tokens[i + 1].tag != "CD")) tk.currency = currency
                } else if (j > 0 && j < tks.size - 1 && tk.text == "2" && tks[j - 1].text.last().isLetter() && tks[j + 1].text.first().isLetter()) {
                    tk.alias = "to"
                }
                if (tk.alias != null || tk.phonemes != null) {
                    words += mutableListOf(tk)
                    grouped += false
                } else if (words.isNotEmpty() && grouped.last() && words.last().last().whitespace.isEmpty()) {
                    tk.isHead = false
                    words.last() += tk
                } else {
                    words += mutableListOf(tk)
                    grouped += tk.whitespace.isEmpty()
                }
            }
        }
        return words
    }

    private fun tokenContext(ctx: Ctx, ps: String?, token: Tok): Ctx {
        var vowel = ctx.futureVowel
        if (!ps.isNullOrEmpty()) {
            for (c in ps) {
                if (c in NON_QUOTE_PUNCTS) { vowel = null; break }
                if (c in VOWELS) { vowel = true; break }
                if (c in CONSONANTS) { vowel = false; break }
            }
        }
        return Ctx(vowel, token.text == "to" || token.text == "To" || (token.text == "TO" && token.tag in setOf("TO", "IN")))
    }

    private fun merge(tokens: List<Tok>, withPhonemes: Boolean = false): Tok {
        val stress = tokens.mapNotNull { it.stress }.toSet()
        val currency = tokens.mapNotNull { it.currency }
        var ps: String? = null
        if (withPhonemes) {
            val sb = StringBuilder()
            for (tk in tokens) {
                if (tk.prespace && sb.isNotEmpty() && !sb.last().isWhitespace() && !tk.phonemes.isNullOrEmpty()) sb.append(' ')
                sb.append(tk.phonemes ?: "")
            }
            ps = sb.toString()
        }
        val text = StringBuilder()
        for (tk in tokens.dropLast(1)) text.append(tk.text).append(tk.whitespace)
        text.append(tokens.last().text)
        var best = tokens[0]
        var bestW = -1
        for (tk in tokens) {
            val w = tk.text.sumOf { c -> (if (c.toString() == c.toString().lowercase()) 1 else 2).toInt() }
            if (w > bestW) { bestW = w; best = tk }
        }
        return Tok(
            text.toString(), best.tag, tokens.last().whitespace, ps, isHead = tokens[0].isHead, alias = null,
            stress = if (stress.size == 1) stress.first() else null, currency = currency.maxOrNull(), prespace = tokens[0].prespace,
        )
    }

    private fun resolve(tokens: List<Tok>) {
        val text = StringBuilder()
        for (tk in tokens.dropLast(1)) text.append(tk.text).append(tk.whitespace)
        text.append(tokens.last().text)
        val kinds = HashSet<Int>()
        for (c in text) if (c !in SUBTOKEN_JUNKS) kinds += if (c.isLetter()) 0 else if (c in '0'..'9') 1 else 2
        val prespace = ' ' in text || '/' in text || kinds.size > 1
        for ((i, tk) in tokens.withIndex()) {
            if (tk.phonemes == null) {
                if (i == tokens.size - 1 && tk.text.length == 1 && tk.text[0] in NON_QUOTE_PUNCTS) tk.phonemes = tk.text
                else if (tk.text.all { it in SUBTOKEN_JUNKS }) tk.phonemes = ""
            } else if (i > 0) {
                tk.prespace = prespace
            }
        }
        if (prespace) return
        val idx = tokens.indices.filter { !tokens[it].phonemes.isNullOrEmpty() }
            .map { Triple(PRIMARY in tokens[it].phonemes!!, stressWeight(tokens[it].phonemes!!), it) }
        if (idx.size == 2 && tokens[idx[0].third].text.length == 1) {
            val i = idx[1].third
            tokens[i].phonemes = applyStress(tokens[i].phonemes, -0.5)
            return
        }
        if (idx.size < 2 || idx.count { it.first } <= (idx.size + 1) / 2) return
        for (t in idx.sortedWith(compareBy({ it.first }, { it.second }, { it.third })).take(idx.size / 2)) {
            tokens[t.third].phonemes = applyStress(tokens[t.third].phonemes, -0.5)
        }
    }

    /** 一行文字 → 一个个词（带读音、词性、后面有没有空格） */
    private fun g2p(text0: String): List<Tok> {
        val text = RX_LINK.matcher(text0.trimStart()).replaceAll("$1")
        val doc = tokenizer.tokenize(text)
        val tags = tagger.tags(doc)
        val words = retokenize(doc.indices.map { Tok(doc[it].text, tags[it], doc[it].whitespace) })
        var ctx = Ctx()
        for (w in words.asReversed()) {
            if (w.size == 1) {
                val t = w[0]
                if (t.phonemes == null) t.phonemes = lex(t, ctx)
                if (t.phonemes == null) t.phonemes = fallback(t)
                ctx = tokenContext(ctx, t.phonemes, t)
                continue
            }
            var left = 0
            var right = w.size
            var shouldFallback = false
            while (left < right) {
                val part = w.subList(left, right)
                val tk = if (part.any { it.alias != null || it.phonemes != null }) null else merge(part)
                val ps = if (tk == null) null else lex(tk, ctx)
                if (ps != null) {
                    w[left].phonemes = ps
                    for (x in left + 1 until right) w[x].phonemes = ""
                    ctx = tokenContext(ctx, ps, tk!!)
                    right = left
                    left = 0
                } else if (left + 1 < right) {
                    left++
                } else {
                    right--
                    val last = w[right]
                    if (last.phonemes == null) {
                        if (last.text.all { it in SUBTOKEN_JUNKS }) last.phonemes = ""
                        else { shouldFallback = true; break }
                    }
                    left = 0
                }
            }
            if (shouldFallback) {
                w[0].phonemes = fallback(merge(w))
                for (j in 1 until w.size) w[j].phonemes = ""
            } else {
                resolve(w)
            }
        }
        val out = ArrayList<Tok>()
        for (w in words) {
            val t = if (w.size == 1) w[0] else merge(w, withPhonemes = true)
            t.phonemes = t.phonemes?.replace('ɾ', 'T')?.replace('ʔ', 't')
            out += t
        }
        return out
    }

    /** 一段文字的读音符号串（不分段）；数字写成英文词后再读时用 */
    private fun phonemes(text: String): String = g2p(text).joinToString("") { (it.phonemes ?: "") + it.whitespace }

    /** 整段文字 → 每段最多 510 个读音符号 */
    fun chunks(text: String): List<Chunk> {
        val out = ArrayList<Chunk>()
        for (line in RX_NEWLINES.split(text.trim())) {
            if (line.isBlank()) continue
            var tks = ArrayList<Tok>()
            var pcount = 0
            fun flush(list: List<Tok>) {
                val ps = toPs(list)
                if (ps.isNotEmpty()) out += Chunk(ps.take(510), list.toList())
            }
            for (t in g2p(line)) {
                if (t.phonemes == null) t.phonemes = ""
                var nextPs = t.phonemes + (if (t.whitespace.isNotEmpty()) " " else "")
                val nextCount = pcount + nextPs.trimEnd().length
                if (nextCount > 510) {
                    val z = waterfallLast(tks, nextCount)
                    flush(tks.subList(0, z))
                    tks = ArrayList(tks.subList(z, tks.size))
                    pcount = toPs(tks).length
                    if (tks.isEmpty()) nextPs = nextPs.trimStart()
                }
                tks += t
                pcount += nextPs.length
            }
            if (tks.isNotEmpty()) flush(tks)
        }
        return out
    }

    /** 模型的输入：读音符号编号，和每个符号所属词的词性编号（词后面的空格记成 <sp>），两头各垫一个 0 */
    fun modelInput(chunk: Chunk, vocab: Map<Char, Long>, tagset: Map<String, Long>): Pair<LongArray, LongArray>? {
        if (chunk.phonemes.isEmpty()) return null
        val ids = ArrayList<Long>()
        ids += 0L
        for (c in chunk.phonemes) vocab[c]?.let { ids += it }
        ids += 0L
        val sp = tagset.getValue("<sp>")
        val tags = ArrayList<Long>()
        tags += 0L
        for (t in chunk.tokens) {
            val id = tagset[t.tag.ifEmpty { "<none>" }] ?: 0L
            repeat((t.phonemes ?: "").count { it in vocab }) { tags += id }
            if (t.whitespace.isNotEmpty()) tags += sp
        }
        while (tags.size > 1 && tags.last() == sp) tags.removeAt(tags.size - 1)
        tags += 0L
        return ids.toLongArray() to (if (tags.size == ids.size) tags.toLongArray() else LongArray(ids.size))
    }

    companion object {
        private const val PRIMARY = 'ˈ'
        private const val SECONDARY = 'ˌ'
        private const val VOWELS = "AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻ"
        private const val CONSONANTS = "bdfhjklmnpstvwzðŋɡɹɾʃʒʤʧθ"
        private const val DIPHTHONGS = "AIOQWYʤʧ"
        private const val US_TAUS = "AIOWYiuæɑəɛɪɹʊʌ"
        private const val PUNCTS = ";:,.!?—…\"“”"
        private const val NON_QUOTE_PUNCTS = ";:,.!?—…"
        private const val SUBTOKEN_JUNKS = "',-._‘’/"
        private val PUNCT_TAGS = setOf(".", ",", "-LRB-", "-RRB-", "``", "\"\"", "''", ":", "$", "#", "NFP")
        private val PUNCT_TAG_PHONEMES = mapOf("-LRB-" to "(", "-RRB-" to ")", "``" to "“", "\"\"" to "”", "''" to "”")
        private val CURRENCIES = mapOf("$" to listOf("dollar", "cent"), "£" to listOf("pound", "pence"), "€" to listOf("euro", "cent"))
        private val ORDINALS = setOf("st", "nd", "rd", "th")
        private val ADD_SYMBOLS = mapOf("." to "dot", "/" to "slash")
        private val SYMBOLS = mapOf("%" to "percent", "&" to "and", "+" to "plus", "@" to "at")
        private val CONTRACTION_ENDS = mapOf("s" to "", "ll" to "l", "d" to "d", "ve" to "v", "re" to "ɹ", "t" to "t", "m" to "m")
        private val SYMBOL_WORDS = mapOf("+" to "plus", "°" to "degrees", "%" to "percent", "&" to "and", "=" to "equals", "@" to "at", "/" to "slash")
        private val APOSTROPHE_PREFIX = mapOf("o" to "O", "d" to "d", "l" to "l")

        // 这些正则不用 \w \d \s \b：它们在安卓上按 Unicode 算、在电脑上按 ASCII 算
        private const val WS = " \\t\\n\\u000B\\f\\r\\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000"
        private val RX_SUBTOKEN: Pattern = Pattern.compile(
            "^['‘’]+|\\p{Lu}(?=\\p{Lu}\\p{Ll})|(?:^-)?(?:\\p{Nd}?[,.]?\\p{Nd})+|[-_]+|['‘’]{2,}|\\p{L}*?(?:['‘’]\\p{L})*?\\p{Ll}(?=\\p{Lu})" +
                "|\\p{L}+(?:['‘’]\\p{L})*|[^-_\\p{L}'‘’\\p{Nd}]|['‘’]+$",
        )
        private val RX_RUNS: Pattern = Pattern.compile("\\p{L}+(?:['’]\\p{L}+)*|\\p{Nd}+|[$WS]+|.", Pattern.DOTALL)
        private val RX_CAMEL: Pattern = Pattern.compile("(?<=[a-z])(?=[A-Z])")
        private val RX_LINK: Pattern = Pattern.compile("\\[([^\\]]+)\\]\\(([^\\)]*)\\)")
        private val RX_VS: Pattern = Pattern.compile("(?i)vs\\.?")
        private val RX_DOUBLED: Pattern = Pattern.compile("([bcdgklmnprstvxz])\\1ing$|cking$")
        private val RX_NUM_SUFFIX: Pattern = Pattern.compile("[a-z']+$")
        private val RX_NOT_LOWER: Pattern = Pattern.compile("[^a-z]+")
        private val RX_SIBILANT: Pattern = Pattern.compile("(s|x|z|sh|ch)$")
        private val RX_SPACES: Pattern = Pattern.compile(" +")
        private val RX_NEWLINES: Pattern = Pattern.compile("\\n+")

        private fun capitalize(s: String): String = if (s.isEmpty()) s else s.substring(0, 1).uppercase() + s.substring(1).lowercase()
        private fun lexChar(c: Char): Boolean = c == '\'' || c == '-' || c in 'A'..'Z' || c in 'a'..'z'
        private fun isDigits(s: String): Boolean = s.isNotEmpty() && s.all { it in '0'..'9' }
        private fun isZero(s: String): Boolean = s.all { it == '0' }
        private fun isCurrency(word: String): Boolean {
            if ('.' !in word) return true
            if (word.count { it == '.' } > 1) return false
            return word.substringAfter('.').length < 3
        }

        private fun parentTag(tag: String?): String? = when {
            tag == null -> null
            tag.startsWith("VB") -> "VERB"
            tag.startsWith("NN") -> "NOUN"
            tag.startsWith("ADV") || tag.startsWith("RB") -> "ADV"
            tag.startsWith("ADJ") || tag.startsWith("JJ") -> "ADJ"
            else -> tag
        }

        private fun stressWeight(ps: String): Int = ps.sumOf { c -> (if (c in DIPHTHONGS) 2 else 1).toInt() }

        private fun isNumber(word0: String, isHead: Boolean): Boolean {
            if (word0.none { it in '0'..'9' }) return false
            var word = word0
            for (s in listOf("ing", "'d", "ed", "'s", "st", "nd", "rd", "th", "s")) {
                if (word.endsWith(s)) { word = word.dropLast(s.length); break }
            }
            return word.withIndex().all { (i, c) -> c in '0'..'9' || c == ',' || c == '.' || (isHead && i == 0 && c == '-') }
        }

        /** 加重音、降重音；[stress] 的含义同原版（2 = 全大写的词，0.5 = 首字母大写，-0.5 / -2 = 降一级 / 去掉） */
        internal fun applyStress(ps: String?, stress: Double?): String? {
            if (ps == null || stress == null) return ps
            fun restress(mark: Char): String {
                val at = ps.indexOfFirst { it in VOWELS }
                return ps.substring(0, at) + mark + ps.substring(at)
            }
            val none = PRIMARY !in ps && SECONDARY !in ps
            return when {
                stress < -1 -> ps.replace(PRIMARY.toString(), "").replace(SECONDARY.toString(), "")
                stress == -1.0 || ((stress == 0.0 || stress == -0.5) && PRIMARY in ps) -> ps.replace(SECONDARY.toString(), "").replace(PRIMARY, SECONDARY)
                (stress == 0.0 || stress == 0.5 || stress == 1.0) && none -> if (ps.none { it in VOWELS }) ps else restress(SECONDARY)
                stress >= 1 && PRIMARY !in ps && SECONDARY in ps -> ps.replace(SECONDARY, PRIMARY)
                stress > 1 && none -> if (ps.none { it in VOWELS }) ps else restress(PRIMARY)
                else -> ps
            }
        }

        private fun toPs(tokens: List<Tok>): String = tokens.joinToString("") { (it.phonemes ?: "") + (if (it.whitespace.isNotEmpty()) " " else "") }.trim()

        /** 太长要切时，从后往前找最近的句末标点，其次分号冒号，再次逗号破折号 */
        private fun waterfallLast(tokens: List<Tok>, nextCount: Int): Int {
            for (w in listOf("!.?…", ":;", ",—")) {
                var z = tokens.indexOfLast { it.phonemes?.length == 1 && it.phonemes!![0] in w }
                if (z < 0) continue
                z++
                if (z < tokens.size && (tokens[z].phonemes == ")" || tokens[z].phonemes == "”")) z++
                if (nextCount - toPs(tokens.subList(0, z)).length <= 510) return z
            }
            return tokens.size
        }
    }
}

/** 数字写成英文词（原版用的 num2words 英语规则：百位后带 and、千位用逗号隔开） */
internal object EnNumbers {
    private val ONES = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val SCALES = listOf("", "thousand", "million", "billion", "trillion", "quadrillion", "quintillion")

    private fun under100(v: Int): String = if (v < 20) ONES[v] else TENS[v / 10] + (if (v % 10 != 0) "-" + ONES[v % 10] else "")

    private fun under1000(v: Int): String {
        val h = v / 100
        val r = v % 100
        if (h == 0) return under100(r)
        return ONES[h] + " hundred" + (if (r != 0) " and " + under100(r) else "")
    }

    /** 一串数字（最多 21 位，再长就一位位读） */
    fun cardinal(digits: String): String {
        val d = digits.trimStart('0')
        if (d.isEmpty()) return "zero"
        if (d.length > 21) return d.map { ONES[it - '0'] }.joinToString(" ")
        val groups = ArrayList<Pair<Int, Int>>()
        var end = d.length
        var scale = 0
        while (end > 0) {
            val g = d.substring(maxOf(0, end - 3), end).toInt()
            if (g != 0) groups += g to scale
            end -= 3
            scale++
        }
        groups.reverse()
        val parts = groups.map { (g, s) -> under1000(g) + (if (s > 0) " " + SCALES[s] else "") }
        if (parts.size == 1) return parts[0]
        val (g, s) = groups.last()
        return parts.dropLast(1).joinToString(", ") + (if (s == 0 && g < 100) " and " else ", ") + parts.last()
    }

    fun cardinal(n: Int): String = cardinal(n.toString())

    fun ordinal(digits: String): String {
        val c = cardinal(digits)
        val sp = c.lastIndexOf(' ')
        val head = if (sp >= 0) c.substring(0, sp) + " " else ""
        val tail = c.substring(sp + 1)
        val hyAt = tail.lastIndexOf('-')
        val hy = if (hyAt >= 0) tail.substring(0, hyAt) + "-" else ""
        val word = tail.substring(hyAt + 1)
        val last = mapOf("one" to "first", "two" to "second", "three" to "third", "five" to "fifth", "eight" to "eighth", "nine" to "ninth",
            "twelve" to "twelfth")[word] ?: if (word.endsWith("y")) word.dropLast(1) + "ieth" else word + "th"
        return head + hy + last
    }

    fun year(n: Int): String {
        val high = n / 100
        val low = n % 100
        if (high == 0 || (high % 10 == 0 && low < 10) || high >= 100) return cardinal(n)
        val tail = if (low == 0) "hundred" else if (low < 10) "oh-" + cardinal(low) else cardinal(low)
        return cardinal(high) + " " + tail
    }

    /** 带小数点的数："12.30" → twelve point three */
    fun decimal(s: String): String {
        val whole = s.substringBefore('.')
        val frac = s.substringAfter('.', "").filter { it in '0'..'9' }.trimEnd('0')
        val head = cardinal(whole.filter { it in '0'..'9' }.ifEmpty { "0" })
        return head + (if (frac.isNotEmpty()) " point " + frac.map { ONES[it - '0'] }.joinToString(" ") else "")
    }
}
