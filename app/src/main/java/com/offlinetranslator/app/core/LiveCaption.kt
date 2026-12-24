package com.offlinetranslator.app.core

import java.text.Normalizer

/**
 * 实时字幕纯逻辑（R55 V1/V2）：灰字“两次一致才显示”+ 两行排版。
 *
 * 和 tests/media_cap/live_caption.py 逐条对应（G-mirror：改一边要改另一边；
 * app/src/test/resources/live_caption_expected.json 由 tests/media_cap/gen_live_caption_expected.py 生成，
 * LiveCaptionTest 逐条核对）。
 *
 * 滚动重识别每 0.5 秒出一次灰字，句尾几个字常常这次这样、下次那样，屏幕一直跳。
 * 做法同 LocalAgreement-2：只显示连续两次结果开头相同的部分；显示过的不往回收（定稿改了才换）。
 */
object LiveCaption {
    val CHAR_LANGS = setOf("zh", "ja", "th", "lo", "yue", "ko_char")
    const val MAX_LINES = 2
    /** 泰/老挝前置元音（เ แ โ ใ ไ / ເ ແ ໂ ໃ ໄ）：带上后一个字，不在它后面断行 */
    private val LEADING_VOWELS = setOf(0x0E40, 0x0E41, 0x0E42, 0x0E43, 0x0E44, 0x0EC0, 0x0EC1, 0x0EC2, 0x0EC3, 0x0EC4)

    private fun isMark(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
        Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
        else -> false
    }

    /** 切成可比较的小块：中日泰老按字（空格跟着前一个字），其余按词（带后面的空格） */
    fun tokens(text: String?, lang: String): List<String> {
        val s = text ?: ""
        if (lang in CHAR_LANGS) {
            val out = ArrayList<String>()
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                val ch = String(Character.toChars(cp))
                // 空格、泰/老挝上下元音符和声调符跟着前一个字；前置元音带上后一个字
                if (out.isNotEmpty() && (Character.isWhitespace(cp) || isMark(cp) ||
                        out.last().codePointBefore(out.last().length) in LEADING_VOWELS)
                ) out[out.size - 1] = out.last() + ch
                else if (!Character.isWhitespace(cp)) out.add(ch)
                i += Character.charCount(cp)
            }
            return out
        }
        return Regex("\\S+\\s*").findAll(s).map { it.value }.toList()
    }

    private fun isPunctOrSymbol(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
        Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
        Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
        Character.OTHER_PUNCTUATION, Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL,
        Character.MODIFIER_SYMBOL, Character.OTHER_SYMBOL -> true
        else -> false
    }

    /** 比较用：去掉标点、空白、大小写差别 */
    fun key(tok: String): String {
        val t = Normalizer.normalize(tok, Normalizer.Form.NFKC).lowercase()
        val sb = StringBuilder()
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            if (!Character.isWhitespace(cp) && !isPunctOrSymbol(cp)) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    /**
     * 两串小块开头一致到哪：返回 (a 里几块, b 里几块)。纯标点块跳过不比，大小写不算差别；
     * 结束在最后一个对上的有字块之后。
     */
    fun agree(a: List<String>, b: List<String>): Pair<Int, Int> {
        var i = 0
        var j = 0
        var na = 0
        var nb = 0
        while (true) {
            while (i < a.size && key(a[i]).isEmpty()) i++
            while (j < b.size && key(b[j]).isEmpty()) j++
            if (i >= a.size || j >= b.size || key(a[i]) != key(b[j])) return na to nb
            i++; j++
            na = i; nb = j
        }
    }

    /** cur 的开头和 shown 全部有字块一致 */
    fun covers(shown: List<String>, cur: List<String>): Boolean {
        val na = agree(shown, cur).first
        return shown.subList(na, shown.size).all { key(it).isEmpty() }
    }

    private fun contentCount(t: List<String>): Int = t.count { key(it).isNotEmpty() }

    /** 一段没定稿录音的灰字。每拍 feed(新识别结果) 返回 (稳定部分, 未稳定尾巴)。 */
    class GrayAgreement(private val lang: String) {
        private var prev: List<String> = emptyList()
        private var shown: List<String> = emptyList()

        fun feed(text: String?): Pair<String, String> {
            val cur = tokens(text, lang)
            val n = agree(prev, cur).second
            val m = agree(shown, cur).second
            var ok = covers(shown, cur)
            if (ok && n > m) {
                shown = cur.subList(0, n).toList()       // 一致部分变长了：用这次的写法
            } else if (ok) {
                shown = cur.subList(0, m).toList()       // 和已显示的不冲突：沿用这次写法
            } else if (contentCount(cur.subList(0, n)) >= contentCount(shown)) {
                shown = cur.subList(0, n).toList()       // 连着两次都改了口、改后一致部分不比原来短：才收回重显
                ok = true
            }
            prev = cur
            val tail = if (ok) cur.subList(shown.size, cur.size) else emptyList()
            return shown.joinToString("").trimEnd() to tail.joinToString("").trimEnd()
        }

        fun reset() {
            prev = emptyList(); shown = emptyList()
        }
    }

    private val FILLERS = Regex("""(?i)(^|[\s,.;!?])(?:uh+|um+|uhm+|erm+|hmm+|mm+|ah+)(?=[\s,.;!?]|$)[,.]?""")

    /** 英语口头填充词（uh、um、hmm…）不上字幕，同 live_caption.drop_fillers */
    fun dropFillers(text: String, lang: String): String {
        if (lang != "en") return text
        var t = text
        repeat(3) { t = FILLERS.replace(t) { m -> m.groupValues[1] } }
        t = t.replace(Regex("\\s{2,}"), " ").replace(Regex("^[\\s,.]+"), "").trim()
        return if (t.any { it.isLetterOrDigit() }) t else ""
    }

    /** 显示宽度：中日韩全角字 2，上下附加符号 0，其余 1（同 Python unicodedata.east_asian_width 的 W/F） */
    fun charWidth(cp: Int): Int = when {
        Character.getType(cp).toByte() == Character.NON_SPACING_MARK ||
            Character.getType(cp).toByte() == Character.ENCLOSING_MARK -> 0
        isWide(cp) -> 2
        else -> 1
    }

    private fun isWide(cp: Int): Boolean =
        (cp in 0x1100..0x115F) || (cp in 0x2E80..0x303E) || (cp in 0x3041..0x33FF) ||
            (cp in 0x3400..0x4DBF) || (cp in 0x4E00..0x9FFF) || (cp in 0xA000..0xA4CF) ||
            (cp in 0xAC00..0xD7A3) || (cp in 0xF900..0xFAFF) || (cp in 0xFE30..0xFE4F) ||
            (cp in 0xFF00..0xFF60) || (cp in 0xFFE0..0xFFE6) || (cp in 0x20000..0x3FFFD)

    fun displayWidth(s: String): Int {
        var w = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i); w += charWidth(cp); i += Character.charCount(cp)
        }
        return w
    }

    /** 排成最多 maxLines 行，只留最后几行（新字在下面）。maxCols 按半角宽度算。 */
    fun layout(text: String?, lang: String, maxCols: Int, maxLines: Int = MAX_LINES): List<String> {
        val s = (text ?: "").replace(Regex("\\s+"), " ").trim()
        if (s.isEmpty()) return emptyList()
        val lines = ArrayList<String>()
        var cur = ""
        for (t in tokens(s, lang)) {
            val cand = cur + t
            if (displayWidth(cand.trimEnd()) <= maxCols || cur.isEmpty()) {
                cur = cand
                while (displayWidth(cur.trimEnd()) > maxCols) {
                    var cut = 0
                    var w = 0
                    var i = 0
                    while (i < cur.length) {
                        val cp = cur.codePointAt(i)
                        w += charWidth(cp)
                        if (w > maxCols) { cut = i; break }
                        i += Character.charCount(cp)
                    }
                    if (cut < 1) cut = Character.charCount(cur.codePointAt(0))
                    lines.add(cur.substring(0, cut).trimEnd())
                    cur = cur.substring(cut)
                }
            } else {
                lines.add(cur.trimEnd())
                cur = t
            }
        }
        if (cur.isNotBlank()) lines.add(cur.trimEnd())
        return lines.takeLast(maxLines)
    }

    // 只有声音、没有话的内容（喘息、呻吟、尖叫、哼声）被识别出来的样子：整句只由这些字/词组成才算。
    // 有意思的应答不在里面（嗯好、不要、うん、ええ、응、yeah、ừ……照常出字幕）。和 live_caption.py 逐字一致
    private const val NOISE_ZH = "啊阿呃额嗯恩唔哦噢喔哈呵嘿呜嗚嗷呼嘶哼嗬吁唉哎呀"
    private val NOISE_CHARS = mapOf(
        "zh" to NOISE_ZH, "yue" to NOISE_ZH,
        "ja" to "あぁアァんンうぅウゥおぉオォはハふフひヒっッえぇエェー",
        "ko" to "아으음하흐헉악흑윽앙읏",
    )
    private val NOISE_KEEP = mapOf("ja" to setOf("うん", "ううん", "ええ", "おう", "はあ"))
    private val NOISE_WORD = Regex("^(?:a+h*|aa+h+|o+h+|oo+|u+h+|m+h*|h+m+|(?:ha)+h*|(?:he){2,}h*|heh+|u+gh+|a+r*gh+|o+w+|e+h+|hu+h+|whoa+|á+|à+|ơ+|ớ+|ư+|ứ+)$")
    private val NOISE_TH = Regex("^(?:อ[๊้๋]?า+ก*|อ๊ะ|อื้อ+|อืม+|อือ+|ฮือ+|ฮึ+|ອາ+|ອື+ມ*)+$")
    // 日语拟声里还会出现的假名（すぅ、うわああ、うぐっ、ゴホッ）：这些字也能组成正经词（すぐ、わく），所以只在带小字/长音/促音、
    // 或同一小截重复（すんすん）时才算没有内容
    private const val NOISE_JA_EXT = "わワすスくクむムぐグゃャこコごゴげゲほホ"
    private const val NOISE_JA_MARK = "ぁぃぅぇぉァィゥェォゃャっッー"
    // 识别模型没听到话时编出来的说明，不是台词
    private val NOISE_DROP = setOf("台詞なし", "セリフなし", "无台词", "無台詞")
    // 中文模式下单独冒出来的英文虚词/单个字母（把喘气、咳嗽听成 “The.” “I.” “H.”），整截只有它才算
    private val ZH_STRAY_EN = setOf("the", "a", "an", "i", "it", "its", "and")
    private val CJK_ALL = (NOISE_ZH + NOISE_CHARS.getValue("ja") + NOISE_CHARS.getValue("ko")).toSet()
    private val TRIPLE = Regex("(.)\\1\\1")
    private val ZZZ = Regex("z{2,}")

    /** 按空白、标点切成小截（每截去掉大小写差别）（live_caption._pieces） */
    private fun pieces(text: String): List<String> {
        val t = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase()
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            if (Character.isWhitespace(cp) || isPunctOrSymbol(cp)) {
                if (cur.isNotEmpty()) { out.add(cur.toString()); cur.setLength(0) }
            } else cur.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    /** 同一个字连着三个以上（うわあああ），或整截是两三个字重复两次以上（すんすん、ゲホゲホ）；ここ这种一字叠一次不算 */
    private fun repeats(p: String): Boolean {
        if (TRIPLE.containsMatchIn(p)) return true
        val n = p.length
        return (2..3).any { k -> n % k == 0 && n / k >= 2 && p == p.substring(0, k).repeat(n / k) }
    }

    private fun pieceNoise(p: String, lang: String): Boolean {
        if (NOISE_KEEP[lang]?.contains(p) == true) return false
        val own = NOISE_CHARS.getValue(lang)
        if (p.all { it in own }) return true
        if (lang == "ja" && p.all { it in own || it in NOISE_JA_EXT } && (p.any { it in NOISE_JA_MARK } || repeats(p))) return true
        if (lang == "zh" || lang == "yue") {
            // 中文视频里把呻吟、喘气听成别的语言：整截只有日韩拟声字（うあ、はぁ）、英文拟声词（Oh、Mmm）；正经的日韩语句子不动（自动判断语言可能还没切过去）
            if (p.all { it in CJK_ALL }) return true
            if (NOISE_WORD.matches(p) || p in ZH_STRAY_EN || (p.length == 1 && p[0] in 'a'..'z')) return true
        }
        return NOISE_WORD.matches(p) || ZZZ.matches(p)
    }

    /**
     * 整句只是喘息、呻吟、尖叫这类没有内容的声音：不出字幕、不送翻译（live_caption.py is_noise；
     * 用户 12-22：“喘息、尖叫、嚎叫这类没有内容的声音不出字幕，过滤掉”）。空串不算；只有标点（中文模型把喘气听成“.”）算。
     * 12-24 按 OpenSLR 99 成人无内容声音实测补：中文模式下的日韩拟声、日语すぅ/うわああ类、“台詞なし”。
     */
    fun isNoise(text: String?, lang: String): Boolean {
        val t = text.orEmpty()
        if (t.isBlank()) return false
        val bare = key(t)
        if (bare.isEmpty()) return true
        if (bare in NOISE_DROP) return true
        if (NOISE_CHARS.containsKey(lang)) {
            if (NOISE_KEEP[lang]?.contains(bare) == true) return false
            return pieces(t).all { pieceNoise(it, lang) }
        }
        if (lang == "th" || lang == "lo") return NOISE_TH.matches(bare)
        val words = Regex("\\S+").findAll(t).map { key(it.value) }.filter { it.isNotEmpty() }.toList()
        return words.isNotEmpty() && words.all { NOISE_WORD.matches(it) }
    }

    /** 定稿太碎（中日泰老 ≤4 字、其他 ≤2 词），且不是问句：先不单独成行，并到下一句前面（live_caption.py is_fragment） */
    fun isFragment(text: String?, lang: String): Boolean {
        val t = text.orEmpty().trim()
        if (t.isEmpty() || t.last() == '?' || t.last() == '？') return false
        val n = tokens(t, lang).count { key(it).isNotEmpty() }
        return n in 1..(if (lang in CHAR_LANGS) 4 else 2)
    }

    /**
     * 一句字幕至少留在屏幕上多久（毫秒）：按读完它要的时间——中日韩泰老每字约 0.16 秒、其他文字每字母约 0.06 秒，
     * 再加 0.4 秒反应，最少 0.8 秒、最多 2 秒（再长就拖住后面的字幕、不够实时了）。同 live_caption.min_show_ms。
     */
    fun minShowMs(text: String?): Long {
        var ms = 400.0
        for (c in text.orEmpty()) {
            if (c.isWhitespace() || !c.isLetterOrDigit()) continue
            ms += if (charWidth(c.code) == 2 || c.code in 0x0E00..0x0EFF) 160.0 else 60.0
        }
        return ms.coerceIn(800.0, 2000.0).toLong()
    }
}
