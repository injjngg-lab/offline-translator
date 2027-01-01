package com.offlinetranslator.app.asr

/**
 * 英语口语填充词和口吃重复清理（A7，12-27）：对话里只改送给翻译的文字，屏幕原文不改（见 Translators.translateStreamingRaw）。
 * 只删明显的：uh/um/erm/hmm 这类填充词（uh huh、mm-hmm 这类附和留着）；中间没有标点、紧挨着说了两遍的虚词（I I、and and）
 * 和两三个词的短语（they put they put）。中间有逗号的重复（a day, a day and a half）、实词单词重复（very very、had had、that that）都不动。
 * 和 tests/bench/en_disfluency.py 逐字一致（EnDisfluencyTest 用 en_disfluency_expected.json 核对）。
 */
object EnDisfluency {
    /** 正好说了两遍时去掉一遍的虚词（that、had、is 这类两遍可能是正常句子的不在内） */
    val STUTTER: Set<String> = ("i i'm i've i'll it it's the a an to and we you they he she so but in of on for with my this if or " +
        "there's we're they're you're").split(" ").toSet()
    private val FILLER = Regex("(?i)(^|[\\s,.;!?])(?:uh+|um+|uhm+|erm+|hmm+|mm+)(?![\\s-]*(?:huh|hmm|hm)\\b)(?=[\\s,.;!?]|$)[,.]?")
    private val AGREE = Regex("(?i)\\b(?:uh|mm)[\\s-]*(?:huh|hmm|hm)\\b")
    private val PHRASE = Regex("(?i)\\b([a-z']+(?: [a-z']+){1,2}) \\1\\b")
    private val WORD = Regex("(?i)\\b([a-z']+) \\1\\b")
    private val SPACES = Regex(" {2,}")
    private val SPACE_PUNCT = Regex("\\s+([,.?!;])")
    private val COMMAS = Regex("([,;])(?:\\s*[,;])+")
    private val LEAD = Regex("^[\\s,;.]+")

    fun clean(text: String): String {
        var t = text
        if (!AGREE.containsMatchIn(t)) t = FILLER.replace(t, "$1")
        t = SPACES.replace(t, " ")
        repeat(3) {
            var n = PHRASE.replace(t, "$1")
            n = WORD.replace(n) { m -> if (m.groupValues[1].lowercase() in STUTTER) m.groupValues[1] else m.value }
            if (n == t) return@repeat
            t = n
        }
        t = SPACES.replace(t, " ")
        t = SPACE_PUNCT.replace(t, "$1")
        t = COMMAS.replace(t, "$1")
        t = LEAD.replace(t, "")
        return t.trim().ifEmpty { text.trim() }
    }
}
