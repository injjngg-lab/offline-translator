package com.offlinetranslator.app.core

import java.io.InputStream
import java.text.Normalizer

/**
 * 译文下面附读音（12-31 第 8 条，默认关）：用拉丁字母写出外文怎么念，自己照着也能说。
 * 中文给拼音（带声调）、韩文按“文化观光部式”罗马字、泰文由朗读用的读音表转成带声调符号的拼法、
 * 老挝文按拼写规则拼（大致读音，不标声调）、俄文按通用转写、印地文按常用拉丁拼法。
 * 日文用 Kuromoji 分词词典查汉字读法（词典约 13 MB，只在开着附读音、语言里有日语时才在后台加载，关掉或换走日语就放掉）。
 * 本来就用拉丁字母的语言（英、越、西、法…）不加；阿拉伯字母不写元音，暂不加。
 *
 * 全是查表和规则，不用模型：中文表约 2 万字，泰文读音表 6 万词（和泰语朗读共用同一份文件，第一次用时读入）。
 */
object Romanize {
    @Volatile var enabled: Boolean = false

    /** 支持附读音的语言 */
    val SUPPORTED = setOf("zh", "ko", "th", "lo", "ru", "hi", "ja")

    @Volatile private var pinyin: Map<Char, String>? = null
    @Volatile private var thai: com.offlinetranslator.app.tts.ThaiG2p? = null
    private var opener: ((String) -> InputStream)? = null

    /** 启动时给一个读 assets 的办法（真正读表要等第一次用到） */
    fun init(open: (String) -> InputStream) { opener = open }

    /** 给测试用：直接塞表 */
    internal fun usePinyin(map: Map<Char, String>) { pinyin = map }
    internal fun useThai(g: com.offlinetranslator.app.tts.ThaiG2p) { thai = g }

    /** [text] 的读音；不支持的语言、没有可注的字返回 null */
    fun of(text: String, lang: String): String? {
        if (text.isBlank()) return null
        val out = when (lang) {
            "zh" -> zh(text)
            "ko" -> ko(text)
            "th" -> th(text)
            "lo" -> lo(text)
            "ru" -> ru(text)
            "hi" -> hi(text)
            "ja" -> ja(text)
            else -> null
        } ?: return null
        val t = out.replace(Regex("\\s+"), " ").trim()
        return t.takeIf { it.isNotEmpty() && it != text.trim() }
    }

    // ---------------- 中文 → 拼音 ----------------
    private fun pinyinMap(): Map<Char, String>? {
        pinyin?.let { return it }
        val open = opener ?: return null
        return synchronized(this) {
            pinyin ?: runCatching {
                val m = HashMap<Char, String>(24_000)
                open("zh_fix/char_pinyin_tone.tsv").bufferedReader(Charsets.UTF_8).useLines { ls ->
                    for (l in ls) {
                        val t = l.indexOf('\t')
                        if (t == 1) m[l[0]] = l.substring(2).trim().split(' ', ',', '/')[0]
                    }
                }
                m as Map<Char, String>
            }.getOrNull().also { pinyin = it }
        }
    }

    private const val TONE_A = "āáǎà"; private const val TONE_O = "ōóǒò"; private const val TONE_E = "ēéěè"
    private const val TONE_I = "īíǐì"; private const val TONE_U = "ūúǔù"; private const val TONE_V = "ǖǘǚǜ"

    /** yi1 → yī，lv4 → lǜ */
    fun toneMark(syl: String): String {
        val tone = syl.lastOrNull()?.digitToIntOrNull()
        var s = (if (tone != null) syl.dropLast(1) else syl).replace("u:", "v").replace("ü", "v")
        if (tone == null || tone !in 1..4) return s.replace('v', 'ü')
        val idx = when {
            'a' in s -> s.indexOf('a')
            'e' in s -> s.indexOf('e')
            "ou" in s -> s.indexOf('o')
            else -> s.indexOfLast { it in "iouv" }
        }
        if (idx < 0) return s.replace('v', 'ü')
        val c = s[idx]
        val rep = when (c) { 'a' -> TONE_A; 'o' -> TONE_O; 'e' -> TONE_E; 'i' -> TONE_I; 'u' -> TONE_U; 'v' -> TONE_V; else -> null }
            ?.get(tone - 1) ?: c
        s = s.substring(0, idx) + rep + s.substring(idx + 1)
        return s.replace('v', 'ü')
    }

    private fun zh(text: String): String? {
        val m = pinyinMap() ?: return null
        val sb = StringBuilder()
        var any = false
        for (ch in text) {
            val p = m[ch]
            if (p != null) {
                if (sb.isNotEmpty() && !sb.last().isWhitespace()) sb.append(' ')
                sb.append(toneMark(p)); any = true
            } else if (ch in "，。！？、；：,.!?;:") {
                sb.append(when (ch) { '，', '、' -> ','; '。' -> '.'; '！' -> '!'; '？' -> '?'; '；' -> ';'; '：' -> ':'; else -> ch })
            } else if (!ch.isWhitespace() && ch.code < 0x3000) {
                if (sb.isNotEmpty() && sb.last().isLetter() && !ch.isLetterOrDigit()) sb.append(ch)
                else { if (sb.isNotEmpty() && !sb.last().isWhitespace() && sb.last().code > 0x2000) sb.append(' '); sb.append(ch) }
            } else if (ch.isWhitespace()) sb.append(' ')
        }
        return if (any) sb.toString() else null
    }

    // ---------------- 日文 → 罗马字 ----------------
    @Volatile private var jaTok: com.atilika.kuromoji.ipadic.Tokenizer? = null

    /** 日语词典在不在内存里（给测试和记录用） */
    val jaLoaded: Boolean get() = jaTok != null

    private fun jaTokenizer(): com.atilika.kuromoji.ipadic.Tokenizer? {
        jaTok?.let { return it }
        return synchronized(this) { jaTok ?: runCatching { com.atilika.kuromoji.ipadic.Tokenizer() }.getOrNull().also { jaTok = it } }
    }

    /** 开着附读音、两种语言里有日语时提前在后台加载（第一次约 1 秒）；否则放掉词典 */
    fun prepareFor(langs: Collection<String>) {
        if (enabled && "ja" in langs) { if (jaTok == null) Thread({ jaTokenizer() }, "romanize-ja").start() }
        else releaseJa()
    }

    fun releaseJa() { synchronized(this) { jaTok = null } }

    private fun ja(text: String): String? {
        val tok = jaTokenizer() ?: return null
        val words = ArrayList<String>()
        for (t in tok.tokenize(text)) {
            val surf = t.surface
            val reading = t.reading?.takeIf { it != "*" } ?: surf
            val pos = t.partOfSpeechLevel1
            val r = when {
                pos == "助詞" && surf == "は" -> "wa"
                pos == "助詞" && surf == "へ" -> "e"
                pos == "助詞" && surf == "を" -> "o"
                pos == "記号" -> surf.map { when (it) { '。' -> '.'; '、' -> ','; '？' -> '?'; '！' -> '!'; else -> it } }.joinToString("")
                else -> kanaToRomaji(reading)
            }
            if (r.isEmpty()) continue
            if (pos == "記号" && words.isNotEmpty()) words[words.size - 1] = words.last() + r
            // 助动词、接尾词、动词后的 て/た 接在前一个词上（ikimashita、tabete）
            else if (((pos == "助動詞" && t.baseForm != "です") || t.partOfSpeechLevel2 == "接尾" || (pos == "助詞" && t.partOfSpeechLevel2 == "接続助詞")) &&
                words.isNotEmpty() && words.last().last().isLetter()) words[words.size - 1] = words.last() + r
            else words.add(r)
        }
        return words.joinToString(" ").takeIf { it.any { c -> c.isLetter() } }
    }

    private val KANA2 = mapOf(
        "キャ" to "kya", "キュ" to "kyu", "キョ" to "kyo", "シャ" to "sha", "シュ" to "shu", "ショ" to "sho", "シェ" to "she",
        "チャ" to "cha", "チュ" to "chu", "チョ" to "cho", "チェ" to "che", "ニャ" to "nya", "ニュ" to "nyu", "ニョ" to "nyo",
        "ヒャ" to "hya", "ヒュ" to "hyu", "ヒョ" to "hyo", "ミャ" to "mya", "ミュ" to "myu", "ミョ" to "myo", "リャ" to "rya",
        "リュ" to "ryu", "リョ" to "ryo", "ギャ" to "gya", "ギュ" to "gyu", "ギョ" to "gyo", "ジャ" to "ja", "ジュ" to "ju",
        "ジョ" to "jo", "ジェ" to "je", "ビャ" to "bya", "ビュ" to "byu", "ビョ" to "byo", "ピャ" to "pya", "ピュ" to "pyu",
        "ピョ" to "pyo", "ティ" to "ti", "ディ" to "di", "ファ" to "fa", "フィ" to "fi", "フェ" to "fe", "フォ" to "fo",
        "ウィ" to "wi", "ウェ" to "we", "ヴァ" to "va", "トゥ" to "tu",
    )
    private val KANA1 = mapOf(
        'ア' to "a", 'イ' to "i", 'ウ' to "u", 'エ' to "e", 'オ' to "o", 'カ' to "ka", 'キ' to "ki", 'ク' to "ku", 'ケ' to "ke", 'コ' to "ko",
        'サ' to "sa", 'シ' to "shi", 'ス' to "su", 'セ' to "se", 'ソ' to "so", 'タ' to "ta", 'チ' to "chi", 'ツ' to "tsu", 'テ' to "te", 'ト' to "to",
        'ナ' to "na", 'ニ' to "ni", 'ヌ' to "nu", 'ネ' to "ne", 'ノ' to "no", 'ハ' to "ha", 'ヒ' to "hi", 'フ' to "fu", 'ヘ' to "he", 'ホ' to "ho",
        'マ' to "ma", 'ミ' to "mi", 'ム' to "mu", 'メ' to "me", 'モ' to "mo", 'ヤ' to "ya", 'ユ' to "yu", 'ヨ' to "yo",
        'ラ' to "ra", 'リ' to "ri", 'ル' to "ru", 'レ' to "re", 'ロ' to "ro", 'ワ' to "wa", 'ヲ' to "o", 'ン' to "n",
        'ガ' to "ga", 'ギ' to "gi", 'グ' to "gu", 'ゲ' to "ge", 'ゴ' to "go", 'ザ' to "za", 'ジ' to "ji", 'ズ' to "zu", 'ゼ' to "ze", 'ゾ' to "zo",
        'ダ' to "da", 'ヂ' to "ji", 'ヅ' to "zu", 'デ' to "de", 'ド' to "do", 'バ' to "ba", 'ビ' to "bi", 'ブ' to "bu", 'ベ' to "be", 'ボ' to "bo",
        'パ' to "pa", 'ピ' to "pi", 'プ' to "pu", 'ペ' to "pe", 'ポ' to "po", 'ヴ' to "vu",
        'ァ' to "a", 'ィ' to "i", 'ゥ' to "u", 'ェ' to "e", 'ォ' to "o", 'ャ' to "ya", 'ュ' to "yu", 'ョ' to "yo",
    )

    /** 片假名/平假名 → 平文式罗马字（ありがとう → arigatou，コーヒー → koohii） */
    fun kanaToRomaji(kana0: String): String {
        val kana = kana0.map { if (it in 'ぁ'..'ゖ') it + 0x60 else it }.joinToString("")
        val sb = StringBuilder()
        var i = 0
        var geminate = false
        var afterN = false
        while (i < kana.length) {
            val c = kana[i]
            if (c == 'ッ') { geminate = true; afterN = false; i++; continue }
            if (c == 'ー') { afterN = false; sb.lastOrNull { it in "aeiou" }?.let { sb.append(it) }; i++; continue }
            val two = if (i + 1 < kana.length) kana.substring(i, i + 2) else ""
            val r = KANA2[two]?.also { i += 2 } ?: KANA1[c]?.also { i++ } ?: run { i++; c.toString() }
            if (geminate && r.isNotEmpty() && r[0] !in "aeiouny") sb.append(if (r.startsWith("ch")) 't' else r[0])
            geminate = false
            // ん + 元音/y 写 n'，免得读错（kon'ya）
            if (afterN && r.isNotEmpty() && r[0] in "aeiouy") sb.append('\'')
            afterN = c == 'ン'
            sb.append(r)
        }
        return sb.toString()
    }

    // ---------------- 韩文 → 罗马字 ----------------
    private val KO_INIT = arrayOf("g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h")
    private val KO_VOW = arrayOf("a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i")
    private val KO_FIN = arrayOf("", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "l", "l", "l", "p", "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t")
    /** 收音后面接 ㅇ 开头的字时连读：收音按声母念 */
    private val KO_FIN_LINK = arrayOf("", "g", "kk", "ks", "n", "nj", "nh", "d", "r", "lg", "lm", "lb", "ls", "lt", "lp", "lh", "m", "b", "bs", "s", "ss", "", "j", "ch", "k", "t", "p", "h")

    private fun ko(text: String): String? {
        val sb = StringBuilder()
        var any = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c in '\uAC00'..'\uD7A3') {
                val code = c - '\uAC00'
                val ini = code / 588; val vow = (code % 588) / 28; val fin = code % 28
                val next = text.getOrNull(i + 1)
                val nextIni = if (next != null && next in '\uAC00'..'\uD7A3') (next - '\uAC00') / 588 else -1
                // 词首的 ㄹ 念 r 不标准，按习惯写 r；词中 ㄹㄹ 写 ll
                sb.append(KO_INIT[ini]).append(KO_VOW[vow])
                if (fin != 0) {
                    val plain = KO_FIN[fin]
                    sb.append(when {
                        nextIni == 11 -> KO_FIN_LINK[fin]
                        fin == 8 && nextIni == 5 -> "l"
                        // 鼻音化：收音 k/t/p 后面接 ㄴ/ㅁ 念 ng/n/m（감사합니다 → gamsahamnida）
                        (nextIni == 2 || nextIni == 6) && plain == "p" -> "m"
                        (nextIni == 2 || nextIni == 6) && plain == "k" -> "ng"
                        (nextIni == 2 || nextIni == 6) && plain == "t" -> "n"
                        else -> plain
                    })
                }
                any = true
            } else sb.append(c)
            i++
        }
        return if (any) sb.toString().replace("lr", "ll") else null
    }

    // ---------------- 泰文 → 带声调的拼法 ----------------
    private fun thaiG2p(): com.offlinetranslator.app.tts.ThaiG2p? {
        thai?.let { return it }
        val open = opener ?: return null
        return synchronized(this) {
            thai ?: runCatching { com.offlinetranslator.app.tts.ThaiG2p.shared { open("tts/th-g2p.tsv.gz.dat") } }.getOrNull().also { thai = it }
        }
    }

    private fun th(text: String): String? {
        val g = thaiG2p() ?: return null
        val ipa = runCatching { g.phonemes(text) }.getOrNull() ?: return null
        return thaiIpaToLatin(ipa)
    }

    private val TH_MAP = listOf(
        "tɕʰ" to "ch", "tɕ" to "j", "kʰ" to "kh", "tʰ" to "th", "pʰ" to "ph", "ŋ" to "ng", "ʔ" to "",
        "ɯa" to "uea", "ɯː" to "ue", "ɯ" to "ue", "ɤː" to "oe", "ɤ" to "oe", "ɛː" to "ae", "ɛ" to "ae", "ɔː" to "o", "ɔ" to "o",
        "aː" to "aa", "iː" to "ii", "uː" to "uu", "eː" to "e", "oː" to "o",
    )
    private val TONE_MARK = mapOf('↓' to '\u0300', '↘' to '\u0302', '↑' to '\u0301', '↗' to '\u030C')

    /** sa↓.wat↓.diː→ kʰrap↑ → sà-wàt-dii khráp */
    internal fun thaiIpaToLatin(ipa: String): String = ipa.trim().split(Regex("\\s+")).joinToString(" ") { word ->
        word.split('.').filter { it.isNotEmpty() }.joinToString("-") { syl ->
            val tone = syl.lastOrNull()?.let { TONE_MARK[it] }
            var s = syl.trimEnd('↓', '↘', '↑', '↗', '→')
            for ((a, b) in TH_MAP) s = s.replace(a, b)
            // 收尾的 j/w 写成 i/o（raj → rai，tʰaw → thao）
            s = s.replace(Regex("j$"), "i").replace(Regex("(?<=[aeiou])w$"), "o").replace('j', 'y')
            if (tone != null) {
                val v = s.indexOfFirst { it in "aeiou" }
                if (v >= 0) s = Normalizer.normalize(s.substring(0, v + 1) + tone + s.substring(v + 1), Normalizer.Form.NFC)
            }
            s
        }
    }

    // ---------------- 老挝文 → 大致读音 ----------------
    private val LO_INIT = mapOf(
        'ກ' to "k", 'ຂ' to "kh", 'ຄ' to "kh", 'ງ' to "ng", 'ຈ' to "ch", 'ສ' to "s", 'ຊ' to "s", 'ຍ' to "ny", 'ດ' to "d", 'ຕ' to "t",
        'ຖ' to "th", 'ທ' to "th", 'ນ' to "n", 'ບ' to "b", 'ປ' to "p", 'ຜ' to "ph", 'ຝ' to "f", 'ພ' to "ph", 'ຟ' to "f", 'ມ' to "m",
        'ຢ' to "y", 'ຣ' to "r", 'ລ' to "l", 'ວ' to "v", 'ຫ' to "h", 'ອ' to "", 'ຮ' to "h", 'ໜ' to "n", 'ໝ' to "m",
    )
    private val LO_FIN = mapOf('ກ' to "k", 'ງ' to "ng", 'ດ' to "t", 'ນ' to "n", 'ບ' to "p", 'ມ' to "m", 'ຍ' to "i", 'ວ' to "o")
    private const val LO_TONES = "່້໊໋"
    private const val LO_PRE = "ເແໂໃໄ"
    private const val LO_ABOVE = "ະັາິີຶືຸູົຳໍຽ"

    private fun isLoCons(c: Char) = c in LO_INIT

    private fun lo(text: String): String? {
        val sb = StringBuilder()
        var any = false
        var i = 0
        val s = text.filter { it !in LO_TONES && it != '\u0EC6' }
        while (i < s.length) {
            val c = s[i]
            if (c !in LO_PRE && !isLoCons(c)) { sb.append(if (c == 'ໆ') "" else c.toString()); i++; continue }
            // 一个音节：前置元音? + 声母(可带 ຫ 前缀 / ຼ) + 元音符号* + 尾音?
            var pre: Char? = null
            if (c in LO_PRE) { pre = c; i++ }
            if (i >= s.length || !isLoCons(s[i])) { sb.append(pre ?: ""); continue }
            var ini = LO_INIT.getValue(s[i])
            if (s[i] == 'ຫ' && i + 1 < s.length && s[i + 1] in "ງຍນມລວຣ" && (i + 2 >= s.length || s[i + 2] !in LO_FIN.keys || (s.getOrNull(i + 2) ?: ' ') in LO_ABOVE)) {
                ini = LO_INIT.getValue(s[i + 1]); i++
            }
            i++
            if (i < s.length && s[i] == 'ຼ') { ini = if (ini == "h") "l" else ini + "l"; i++ }
            // ອ 作声母不发音；ວ 在两个辅音间多半是元音 ua
            val vs = StringBuilder()
            while (i < s.length && s[i] in LO_ABOVE) { vs.append(s[i]); i++ }
            var v = vs.toString()
            var tailVowel = ""
            // ເ-ຍ / ເ-ືອ / -ົວ / -ວ- 之类把后面的辅音当元音的写法
            if (pre == 'ເ' && v == "" && i < s.length && s[i] == 'ຍ') { tailVowel = "ia"; i++ }
            else if (v == "ື" && i < s.length && s[i] == 'ອ') { tailVowel = "uea"; i++ }
            else if (v == "ົ" && i < s.length && s[i] == 'ວ') { tailVowel = "ua"; i++ }
            else if (v == "" && pre == null && i + 1 < s.length && s[i] == 'ວ' && isLoCons(s[i + 1]) && (s.getOrNull(i + 2) ?: ' ') !in LO_ABOVE) { tailVowel = "ua"; i++ }
            else if (pre == 'ເ' && v == "ົາ") { tailVowel = "ao"; v = "" }
            else if (v == "ໍ" && i < s.length && s[i] == 'ອ') { i++ }
            // 辅音后直接跟 ອ 再跟尾音（ຂອບ、ຫ້ອງ、ຂ້ອຍ）：ອ 是元音 o
            else if (v == "" && pre == null && i + 1 < s.length && s[i] == 'ອ' && s[i + 1] in LO_FIN.keys && (s.getOrNull(i + 2) ?: ' ') !in LO_ABOVE) { tailVowel = "o"; i++ }
            var vowel = tailVowel.ifEmpty {
                when (pre) {
                    'ເ' -> when (v) { "", "ະ", "ັ" -> "e"; "ີ", "ິ" -> "oe"; else -> "e" }
                    'ແ' -> "ae"
                    'ໂ' -> "o"
                    'ໃ', 'ໄ' -> "ai"
                    else -> when (v) {
                        "ະ", "ັ" -> "a"; "າ" -> "aa"; "ິ" -> "i"; "ີ" -> "ii"; "ຶ" -> "ue"; "ື" -> "uee"; "ຸ" -> "u"; "ູ" -> "uu"
                        "ົ" -> "o"; "ຳ" -> "am"; "ໍ" -> "o"; "ັຽ", "ຽ" -> "ia"; "" -> "o"
                        else -> v.map { x -> when (x) { 'າ' -> "aa"; 'ິ' -> "i"; 'ີ' -> "ii"; 'ຸ' -> "u"; 'ູ' -> "uu"; 'ັ' -> "a"; else -> "" } }.joinToString("")
                    }
                }
            }
            // 尾音：后面那个辅音若不是下一个音节的声母（后面不跟元音符号/ຼ）就当尾音
            var fin = ""
            if (vowel != "am" && i < s.length && s[i] in LO_FIN.keys) {
                val nxt = s.getOrNull(i + 1)
                val startsNext = nxt != null && (nxt in LO_ABOVE || nxt == 'ຼ')
                if (!startsNext) { fin = LO_FIN.getValue(s[i]); i++ }
            }
            if (vowel == "aa" && (fin == "i" || fin == "o")) vowel = "a"   // ບາຍ → bai，ລາວ → lao
            if (ini.isEmpty() && vowel.isEmpty()) continue
            if (sb.isNotEmpty() && sb.last().isLetter()) sb.append('-')
            sb.append(ini).append(vowel).append(fin)
            any = true
        }
        return if (any) sb.toString() else null
    }

    // ---------------- 俄文 → 拉丁字母 ----------------
    private val RU = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "",
        'э' to "e", 'ю' to "yu", 'я' to "ya",
    )

    private fun ru(text: String): String? {
        if (text.none { it in '\u0400'..'\u04FF' }) return null
        val sb = StringBuilder()
        for ((k, ch) in text.withIndex()) {
            val low = ch.lowercaseChar()
            val r = RU[low]
            if (r == null) { sb.append(ch); continue }
            // 词首和元音后的 е 念 ye
            val prev = text.getOrNull(k - 1)?.lowercaseChar()
            val rr = if (low == 'е' && (prev == null || !prev.isLetter() || prev in "аеёиоуыэюяъь")) "ye" else r
            sb.append(if (ch.isUpperCase() && rr.isNotEmpty()) rr.replaceFirstChar { it.uppercaseChar() } else rr)
        }
        return sb.toString()
    }

    // ---------------- 印地文 → 拉丁字母 ----------------
    private val HI_CONS = mapOf<String, String>(
        "क" to "k", "ख" to "kh", "ग" to "g", "घ" to "gh", "ङ" to "ng", "च" to "ch", "छ" to "chh", "ज" to "j", "झ" to "jh", "ञ" to "ny",
        "ट" to "t", "ठ" to "th", "ड" to "d", "ढ" to "dh", "ण" to "n", "त" to "t", "थ" to "th", "द" to "d", "ध" to "dh", "न" to "n",
        "प" to "p", "फ" to "ph", "ब" to "b", "भ" to "bh", "म" to "m", "य" to "y", "र" to "r", "ल" to "l", "व" to "v", "श" to "sh",
        "ष" to "sh", "स" to "s", "ह" to "h", "क़" to "q", "ख़" to "kh", "ग़" to "gh", "ज़" to "z", "ड़" to "r", "ढ़" to "rh", "फ़" to "f",
    )
    private val HI_VOW = mapOf('अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri", 'ए' to "e",
        'ऐ' to "ai", 'ओ' to "o", 'औ' to "au")
    private val HI_MATRA = mapOf('ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo", 'ृ' to "ri", 'े' to "e", 'ै' to "ai",
        'ो' to "o", 'ौ' to "au", 'ॉ' to "o")

    private fun hi(text0: String): String? {
        val text = Normalizer.normalize(text0, Normalizer.Form.NFC)
        if (text.none { it in '\u0900'..'\u097F' }) return null
        val words = text.split(Regex("(?<=\\s)|(?=\\s)"))
        return words.joinToString("") { w -> if (w.isBlank()) w else hiWord(w) }
    }

    private fun hiWord(w: String): String {
        val sb = StringBuilder()
        var i = 0
        var pendingA = false
        fun flushA(final: Boolean) { if (pendingA && !final) sb.append('a'); pendingA = false }
        while (i < w.length) {
            val c = w[i]
            var key = c.toString()
            if (i + 1 < w.length && w[i + 1] == '\u093C') { key = "$c\u093C"; i++ }
            val cons = HI_CONS[key] ?: HI_CONS[c.toString()]
            when {
                cons != null -> { flushA(false); sb.append(cons); pendingA = true }
                c == '्' -> pendingA = false
                c in HI_MATRA -> { pendingA = false; sb.append(HI_MATRA.getValue(c)) }
                c in HI_VOW -> { flushA(false); sb.append(HI_VOW.getValue(c)) }
                c == 'ं' || c == 'ँ' -> { flushA(false); sb.append('n') }
                c == 'ः' -> { flushA(false); sb.append('h') }
                c == '।' -> { flushA(true); sb.append('.') }
                else -> { flushA(true); sb.append(c) }
            }
            i++
        }
        // 词尾不念的 a 去掉（नमस्ते 照样 namaste，कमल → kamal）
        flushA(true)
        return sb.toString()
    }
}
