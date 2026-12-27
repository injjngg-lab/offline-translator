package com.offlinetranslator.app.core

/**
 * 打字/粘贴/选中文字时猜是哪种语言（F1、F2，12-20）。只看文字用的字母表，不跑模型，瞬间出结果：
 * - 泰文、老挝文、天城文（印地）、韩文、阿拉伯文各有自己的字母，一看就知道；
 * - 有假名的是日语；只有汉字的是中文（日语纯汉字短句会当成中文，界面上可以一点改方向）；
 * - 拉丁字母：带越南语特有声调字母的是越南语；英语和马来语分不开，按 [prefer] 里排在前面的那个（通常是当前对方语言）。
 * 猜不出（全是数字、符号）返回 null。
 */
object TextLang {
    private val VI_MARKS = Regex("[ăâđêôơưĂÂĐÊÔƠƯạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]")
    private val MS_WORDS = setOf(
        "saya", "awak", "anda", "boleh", "tidak", "tak", "ini", "itu", "dan", "yang", "untuk", "dengan", "ada",
        "apa", "mana", "terima", "kasih", "sila", "berapa", "nak", "mahu", "pergi", "makan", "sudah", "belum",
    )
    private val EN_WORDS = setOf(
        "the", "is", "are", "you", "i", "a", "to", "and", "of", "it", "what", "where", "how", "can", "please",
        "this", "that", "my", "your", "do", "have", "thanks", "thank", "want", "need", "go",
    )

    fun guess(text: String, prefer: List<Lang> = emptyList()): Lang? {
        var han = 0; var kana = 0; var hangul = 0; var thai = 0; var lao = 0; var deva = 0; var arab = 0; var cyr = 0; var latin = 0
        for (ch in text) {
            val c = ch.code
            when {
                c in 0x3040..0x30FF || c in 0x31F0..0x31FF -> kana++
                c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF -> han++
                c in 0xAC00..0xD7AF || c in 0x1100..0x11FF || c in 0x3130..0x318F -> hangul++
                c in 0x0E00..0x0E7F -> thai++
                c in 0x0E80..0x0EFF -> lao++
                c in 0x0900..0x097F -> deva++
                c in 0x0600..0x06FF || c in 0x0750..0x077F || c in 0x08A0..0x08FF || c in 0xFB50..0xFDFF || c in 0xFE70..0xFEFF -> arab++
                c in 0x0400..0x04FF -> cyr++   // 西里尔字母（俄语，D-001R）
                ch.isLetter() && c < 0x2000 -> latin++
            }
        }
        val scripts = listOf(
            Lang.TH to thai, Lang.LO to lao, Lang.HI to deva, Lang.KO to hangul, Lang.AR to arab, Lang.RU to cyr,
        )
        val best = scripts.maxByOrNull { it.second }!!
        val nonLatin = thai + lao + deva + hangul + arab + cyr + han + kana
        if (nonLatin == 0 && latin == 0) return null
        // 一个汉字/假名/泰文字母大致抵一个拉丁单词：日语里夹 WeChat、中文里夹 Hilton 时按非拉丁那种算
        val latinWords = if (latin == 0) 0 else Regex("[\\p{L}&&[^\\u0E00-\\u0EFF\\u0900-\\u097F\\u0400-\\u04FF\\u0600-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF\\u3040-\\u30FF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]]+")
            .findAll(text).count()
        if (nonLatin > 0 && nonLatin >= latinWords) {
            if (kana > 0 && kana * 10 >= (han + kana)) return Lang.JA
            if (best.second > han) return best.first
            if (han > 0) return Lang.ZH
            return best.first
        }
        if (VI_MARKS.containsMatchIn(text)) return Lang.VI
        val words = text.lowercase().split(Regex("[^a-z']+")).filter { it.isNotEmpty() }
        val ms = words.count { it in MS_WORDS }
        val en = words.count { it in EN_WORDS }
        if (ms > en) return Lang.MS
        if (en > ms) return Lang.EN
        return prefer.firstOrNull { it == Lang.EN || it == Lang.MS || it == Lang.VI } ?: Lang.EN
    }

    /**
     * 对话页打字：这段文字是谁说的。猜出的语言是“我”的语言就算我说，是对方的就算对方说；
     * 都不是（或猜不出）就按 [fallback]（输入框里当前选的方向）。
     */
    fun sideFor(text: String, myLang: Lang, partnerLang: Lang, fallback: Side): Side {
        val g = guess(text, listOf(partnerLang, myLang)) ?: return fallback
        return when (g) {
            myLang -> Side.ME
            partnerLang -> Side.PARTNER
            else -> fallback
        }
    }

    /**
     * 别的 App 里选中文字翻译：从哪种语言翻成哪种。
     * 猜出的是我的语言 → 翻成对方语言；否则（外文）→ 翻成我的语言。猜不出按对方语言 → 我的语言。
     */
    fun directionFor(text: String, myLang: Lang, partnerLang: Lang): Pair<Lang, Lang> {
        val g = guess(text, listOf(partnerLang)) ?: partnerLang
        return if (g == myLang) myLang to partnerLang else g to myLang
    }
}
