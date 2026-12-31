package com.offlinetranslator.app.core

/**
 * 打字/粘贴/选中文字时猜是哪种语言（F1、F2，12-20）。只看文字用的字母表，不跑模型，瞬间出结果：
 * - 泰文、老挝文、天城文（印地）、孟加拉文、韩文、阿拉伯文各有自己的字母，一看就知道；阿拉伯字母再按特有字母分阿拉伯、波斯、乌尔都语
 *   （12-30，见 [arabicScript]）；
 * - 有假名的是日语；只有汉字的是中文（日语纯汉字短句会当成中文，界面上可以一点改方向）；
 * - 拉丁字母：带越南语特有声调字母的是越南语；其余（英、马来、西、葡、法、德、印尼、菲律宾、土耳其、意大利）看各语言的特有字母和常用小词，
 *   分不出时按 [prefer] 里排在前面的那个（通常是当前对方语言）。
 * 猜不出（全是数字、符号）返回 null。
 */
object TextLang {
    /** 只有越南语才有的字母（â ê ô 法语、葡萄牙语也用，单独算，见 [VI_SHARED]） */
    private val VI_MARKS = Regex("[ăđơưĂĐƠƯạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]")
    private val VI_SHARED = Regex("[âêôÂÊÔ]")
    private val MS_WORDS = setOf(
        "saya", "awak", "anda", "boleh", "tidak", "tak", "ini", "itu", "dan", "yang", "untuk", "dengan", "ada",
        "apa", "mana", "terima", "kasih", "sila", "berapa", "nak", "mahu", "pergi", "makan", "sudah", "belum",
        // 印尼语也有的介词同样算马来语（不然“Di mana tandas”会因为 di 多一分被判成印尼语）；tandas/kereta/macam 是马来语才这么说
        "di", "ke", "dari", "tandas", "kereta", "macam", "cik", "encik",
    )
    private val EN_WORDS = setOf(
        "the", "is", "are", "you", "i", "a", "to", "and", "of", "it", "what", "where", "how", "can", "please",
        "this", "that", "my", "your", "do", "have", "thanks", "thank", "want", "need", "go",
    )
    // 12-29 西葡法德：每种语言的常用小词（几种语言共有的词两边都算、互相抵掉）和只有它才用的字母
    private val ES_WORDS = setOf(
        "el", "la", "los", "las", "una", "y", "es", "está", "estoy", "eres", "usted", "gracias", "por", "favor", "hola",
        "dónde", "donde", "cómo", "qué", "cuánto", "quiero", "puedo", "tengo", "muy", "pero", "con", "para", "del", "mi",
        "yo", "tú", "hay", "buenos", "días", "sí", "también", "aquí", "esto", "eso", "hasta", "luego", "señor", "no", "que", "en",
    )
    private val PT_WORDS = setOf(
        "o", "os", "as", "uma", "um", "e", "é", "está", "estou", "você", "obrigado", "obrigada", "por", "favor", "olá",
        "onde", "como", "quanto", "quero", "posso", "tenho", "muito", "mas", "com", "para", "do", "da", "meu", "minha",
        "eu", "não", "sim", "também", "aqui", "isso", "isto", "bom", "dia", "até", "tudo", "bem", "em", "na", "que",
    )
    private val FR_WORDS = setOf(
        "le", "la", "les", "un", "une", "et", "est", "je", "tu", "vous", "nous", "il", "elle", "merci", "bonjour",
        "plaît", "où", "comment", "combien", "veux", "voudrais", "peux", "pouvez", "avez", "très", "mais", "avec", "pour",
        "du", "des", "mon", "ma", "ne", "pas", "oui", "non", "aussi", "ici", "ce", "ça", "au", "revoir", "monsieur",
        "madame", "que", "qui", "dans", "sur", "en",
    )
    private val DE_WORDS = setOf(
        "der", "die", "das", "ein", "eine", "und", "ist", "ich", "du", "sie", "wir", "ihr", "danke", "bitte", "hallo",
        "guten", "tag", "wo", "wie", "viel", "was", "möchte", "kann", "können", "haben", "habe", "sehr", "aber", "mit",
        "für", "nicht", "ja", "nein", "auch", "hier", "es", "gibt", "zu", "auf", "den", "dem", "im", "bin", "sind",
        "wiedersehen", "herr", "frau", "entschuldigung",
    )
    // 12-29 印尼语、菲律宾语。印尼语和马来语大部分小词一样（两边都算），靠各自特有的说法（kamu/bisa/nggak 对 awak/boleh/tak）
    // 和这次对话选的语言来分
    private val ID_WORDS = setOf(
        "saya", "tidak", "ini", "itu", "dan", "yang", "untuk", "dengan", "ada", "apa", "mana", "terima", "kasih", "berapa",
        "pergi", "makan", "sudah", "belum", "kamu", "aku", "bisa", "nggak", "gak", "enggak", "mau", "bagaimana", "gimana",
        "kalau", "sekali", "banget", "tolong", "permisi", "kapan", "karena", "juga", "lagi", "saja", "aja", "udah", "dong",
        "sih", "bapak", "ibu", "mas", "mbak", "kamar", "mobil", "bisakah", "harganya", "di", "ke", "dari",
    )
    private val TL_WORDS = setOf(
        "ang", "ng", "mga", "sa", "ako", "ka", "ko", "mo", "siya", "kami", "tayo", "po", "opo", "hindi", "oo", "salamat",
        "magkano", "saan", "nasaan", "ano", "paano", "kailan", "bakit", "ito", "iyan", "na", "pa", "ba", "lang", "naman",
        "din", "rin", "may", "wala", "gusto", "puwede", "pwede", "kumusta", "magandang", "at", "kung", "si", "ni", "ay",
        "dito", "doon", "ikaw", "namin", "natin", "yung", "nang", "kayo", "ninyo", "paki", "sige",
    )
    // 12-30 土耳其语、意大利语
    private val TR_WORDS = setOf(
        "bir", "ve", "bu", "şu", "ne", "evet", "hayır", "teşekkür", "teşekkürler", "ederim", "lütfen", "nerede", "kaç", "merhaba",
        "nasıl", "iyi", "çok", "var", "yok", "mi", "mı", "mu", "mü", "ben", "sen", "biz", "siz", "için", "ile", "ama", "değil",
        "burada", "şimdi", "tamam", "affedersiniz", "günaydın", "hoşça", "kal", "istiyorum", "lira", "tuvalet", "nedir", "olur",
    )
    private val IT_WORDS = setOf(
        "il", "lo", "gli", "di", "che", "non", "sono", "sei", "è", "per", "grazie", "prego", "dove", "quanto", "costa",
        "buongiorno", "buonasera", "ciao", "questo", "questa", "vorrei", "posso", "ho", "hai", "molto", "bene", "anche", "qui",
        "scusi", "scusa", "favore", "sì", "come", "stai", "mi", "ti", "ci", "della", "del", "nel", "alla", "arrivederci", "bagno",
        "conto", "un", "una", "e", "ma", "con", "dov'è", "c'è", "com'è", "cos'è", "quant'è", "l'ho",
    )
    private val LATIN_WORDS: List<Pair<Lang, Set<String>>> = listOf(
        Lang.EN to EN_WORDS, Lang.MS to MS_WORDS, Lang.ES to ES_WORDS, Lang.PT to PT_WORDS, Lang.FR to FR_WORDS, Lang.DE to DE_WORDS,
        Lang.ID to ID_WORDS, Lang.TL to TL_WORDS, Lang.TR to TR_WORDS, Lang.IT to IT_WORDS,
    )
    private val LATIN_MARKS: List<Pair<Lang, Regex>> = listOf(
        Lang.ES to Regex("[ñÑ¿¡]"), Lang.PT to Regex("[ãõÃÕ]"), Lang.FR to Regex("[œŒùÙèÈëËîÎïÏ]"), Lang.DE to Regex("[äöüÄÖÜß]"),
        Lang.TR to Regex("[ğĞışŞİ]"),
    )
    /** 法语的省音写法（l'hôtel、j'ai、c'est、qu'est-ce、d'accord） */
    private val FR_ELISION = Regex("^(?:[ljcdnmts]|qu)'\\p{L}")
    private val WORD_SPLIT = Regex("[^\\p{L}']+")
    private fun isLatinLang(l: Lang) = l == Lang.VI || LATIN_WORDS.any { it.first == l }

    /** 乌尔都语才用的字母（ٹ ڈ ڑ ں ے ۓ ہ ھ） */
    private val UR_MARKS = Regex("[\\u0679\\u0688\\u0691\\u06BA\\u06D2\\u06D3\\u06C1\\u06BE]")
    /** 波斯语、乌尔都语用、阿拉伯语不用的字母（پ چ ژ گ，和波斯写法的 ی ک） */
    private val FA_MARKS = Regex("[\\u067E\\u0686\\u0698\\u06AF\\u06CC\\u06A9]")
    /** 阿拉伯语才用的写法（ة、阿拉伯写法的 ي ك、ى） */
    private val AR_MARKS = Regex("[\\u0629\\u064A\\u0643\\u0649]")

    /**
     * 阿拉伯字母写的是哪种语言（12-30）：有乌尔都语特有字母就是乌尔都语；有波斯语字母（乌尔都语也用）、没有阿拉伯语写法的是波斯语；
     * 其余阿拉伯语。短句看不出时，[prefer] 里有这三种之一的按它（通常是这次对话选的语言）。
     */
    private fun arabicScript(text: String, prefer: List<Lang>): Lang {
        val ur = UR_MARKS.findAll(text).count()
        val fa = FA_MARKS.findAll(text).count()
        val ar = AR_MARKS.findAll(text).count()
        val pref = prefer.firstOrNull { it.code == "ar" || it.code == "fa" || it.code == "ur" }
        return when {
            ur > 0 -> Lang.UR
            fa > ar -> if (pref == Lang.UR) Lang.UR else Lang.FA
            ar > 0 -> Lang.AR
            else -> pref ?: Lang.AR
        }
    }

    fun guess(text: String, prefer: List<Lang> = emptyList()): Lang? {
        var han = 0; var kana = 0; var hangul = 0; var thai = 0; var lao = 0; var deva = 0; var arab = 0; var cyr = 0; var latin = 0; var beng = 0
        for (ch in text) {
            val c = ch.code
            when {
                c in 0x3040..0x30FF || c in 0x31F0..0x31FF -> kana++
                c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF -> han++
                c in 0xAC00..0xD7AF || c in 0x1100..0x11FF || c in 0x3130..0x318F -> hangul++
                c in 0x0E00..0x0E7F -> thai++
                c in 0x0E80..0x0EFF -> lao++
                c in 0x0900..0x097F -> deva++
                c in 0x0980..0x09FF -> beng++
                c in 0x0600..0x06FF || c in 0x0750..0x077F || c in 0x08A0..0x08FF || c in 0xFB50..0xFDFF || c in 0xFE70..0xFEFF -> arab++
                c in 0x0400..0x04FF -> cyr++   // 西里尔字母（俄语，D-001R）
                ch.isLetter() && c < 0x2000 -> latin++
            }
        }
        val scripts = listOf(
            Lang.TH to thai, Lang.LO to lao, Lang.HI to deva, Lang.KO to hangul, Lang.AR to arab, Lang.RU to cyr, Lang.BN to beng,
        )
        val best = scripts.maxByOrNull { it.second }!!
        val nonLatin = thai + lao + deva + hangul + arab + cyr + han + kana + beng
        if (nonLatin == 0 && latin == 0) return null
        // 一个汉字/假名/泰文字母大致抵一个拉丁单词：日语里夹 WeChat、中文里夹 Hilton 时按非拉丁那种算
        val latinWords = if (latin == 0) 0 else Regex("[\\p{L}&&[^\\u0E00-\\u0EFF\\u0900-\\u09FF\\u0400-\\u04FF\\u0600-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF\\u3040-\\u30FF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]]+")
            .findAll(text).count()
        if (nonLatin > 0 && nonLatin >= latinWords) {
            if (kana > 0 && kana * 10 >= (han + kana)) return Lang.JA
            val top = if (best.first == Lang.AR) arabicScript(text, prefer) else best.first
            if (best.second > han) return top
            if (han > 0) return Lang.ZH
            return top
        }
        if (VI_MARKS.containsMatchIn(text)) return Lang.VI
        val words = text.lowercase().replace('’', '\'').split(WORD_SPLIT).filter { it.isNotEmpty() }
        val score = HashMap<Lang, Int>()
        for ((l, set) in LATIN_WORDS) score[l] = words.count { it in set }
        for ((l, re) in LATIN_MARKS) if (re.containsMatchIn(text)) score[l] = (score[l] ?: 0) + 2
        score[Lang.FR] = (score[Lang.FR] ?: 0) + words.count { FR_ELISION.containsMatchIn(it) }
        // â ê ô：越南语、法语、葡萄牙语都用；另两种没有别的迹象时算越南语（“Tôi tên Nam”）
        if (VI_SHARED.containsMatchIn(text)) {
            if ((score[Lang.FR] ?: 0) == 0 && (score[Lang.PT] ?: 0) == 0) return Lang.VI
            score[Lang.FR] = (score[Lang.FR] ?: 0) + 1; score[Lang.PT] = (score[Lang.PT] ?: 0) + 1
        }
        val top = score.values.maxOrNull() ?: 0
        // 这次对话的两种语言优先：别的语言要明显更像（多两处以上迹象）才改判，免得英语对话里打一句“no problem”被当成西班牙语
        val pref = prefer.filter { isLatinLang(it) }.maxByOrNull { score[it] ?: 0 }
        if (pref != null && top - (score[pref] ?: 0) < 2) return pref
        if (top == 0) return Lang.EN
        return LATIN_WORDS.first { score[it.first] == top }.first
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
