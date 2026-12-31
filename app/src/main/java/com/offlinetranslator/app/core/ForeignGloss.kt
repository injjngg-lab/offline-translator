package com.offlinetranslator.app.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * 译文里原样留下的外语词后面加（译文）（D-006H，用户 12-22：“有些词没翻译，这样固然好但我希望在后面加个（翻译）”）。
 * 例：日→中译文里留着“すみません”→ 显示成“すみません（对不起）”。
 *
 * 只改显示：气泡里的译文原样存（朗读、并句、对话记录都用原样的），界面显示时按已查好的词义插进括号。
 * 词义由 [ConversationController] 在一句译完后单独翻一遍这个词查来（不进对话上文、不改亲密语境），查到就记在这里，
 * [version] 变一下让界面重画。同一个词以后再出现直接用记住的。
 */
object ForeignGloss {
    /** 一句里最多给几个词加注（再多就乱了） */
    const val MAX_PER_TEXT = 4
    /** 词义太长（翻成了一整句）就不加 */
    const val MAX_GLOSS_CHARS = 16

    private val cache = ConcurrentHashMap<String, String>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    private fun key(span: String, from: Lang, to: Lang) = "${from.code}>${to.code}:$span"

    private val KANA = Regex("[\\u3040-\\u30ff\\u31f0-\\u31ffー]+")
    private val HANGUL = Regex("[\\uac00-\\ud7a3\\u1100-\\u11ff\\u3130-\\u318f]+(?:\\s+[\\uac00-\\ud7a3]+)*")
    private val THAI = Regex("[\\u0e00-\\u0e7f]+")
    private val LAO = Regex("[\\u0e80-\\u0eff]+")
    private val HAN = Regex("[\\u4e00-\\u9fff]+")
    private val DEVANAGARI = Regex("[\\u0900-\\u097f]+(?:\\s+[\\u0900-\\u097f]+)*")
    private val ARABIC = Regex("[\\u0600-\\u06ff]+(?:\\s+[\\u0600-\\u06ff]+)*")
    private val CYRILLIC = Regex("[\\u0400-\\u04ff]+(?:\\s+[\\u0400-\\u04ff]+)*")
    private val BENGALI = Regex("[\\u0980-\\u09ff]+(?:\\s+[\\u0980-\\u09ff]+)*")
    private val LATIN = Regex("[A-Za-zÀ-ỹ]+(?:['’-][A-Za-zÀ-ỹ]+)*(?:\\s+[A-Za-zÀ-ỹ]+(?:['’-][A-Za-zÀ-ỹ]+)*)*")

    /** 用拉丁字母写的语言（按代码，加语言不用改公共分支） */
    private val LATIN_CODES = setOf("en", "vi", "ms", "es", "pt", "fr", "de", "id", "tl", "tr", "it")
    /** 用阿拉伯字母写的语言（阿拉伯、波斯、乌尔都：互相之间同一套字母，看不出没翻的词） */
    private val ARABIC_CODES = setOf("ar", "fa", "ur")
    private fun latin(l: Lang) = l.code in LATIN_CODES

    /** 原文这种语言的文字，在译文里出现就是“没翻的词”；两种语言同一套文字时不查（看不出来） */
    private fun scriptOf(from: Lang, to: Lang): Regex? = when {
        from == to -> null
        from == Lang.JA -> KANA                                                // 中文也写汉字，只认假名
        from == Lang.ZH -> if (to == Lang.JA) null else HAN                    // 日文本来就写汉字
        from == Lang.KO -> HANGUL
        from == Lang.TH -> THAI
        from == Lang.LO -> LAO
        from == Lang.HI -> DEVANAGARI
        from.code in ARABIC_CODES -> if (to.code in ARABIC_CODES) null else ARABIC
        from.code == "bn" -> BENGALI
        from == Lang.RU -> CYRILLIC
        latin(from) -> if (latin(to)) null else LATIN
        else -> null
    }

    /** 译文里原样留着的外语词（按出现顺序、去重，最多 [MAX_PER_TEXT] 个） */
    fun spans(translation: String, from: Lang, to: Lang): List<String> {
        val re = scriptOf(from, to) ?: return emptyList()
        return re.findAll(translation).map { it.value.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_PER_TEXT).toList()
    }

    /** 还没查过词义的词 */
    fun missing(translation: String, from: Lang, to: Lang): List<String> =
        spans(translation, from, to).filter { !cache.containsKey(key(it, from, to)) }

    /** 记下查到的词义（查不到或和原词一样也记，记成空，免得反复查） */
    fun remember(span: String, from: Lang, to: Lang, translated: String) {
        val g = clean(translated)
        val ok = g.isNotEmpty() && g.length <= MAX_GLOSS_CHARS && !g.equals(span, ignoreCase = true) &&
            scriptOf(from, to)?.containsMatchIn(g) != true   // 词义里还是原文文字 = 没翻出来
        cache[key(span, from, to)] = if (ok) g else ""
        if (ok) _version.value = _version.value + 1
    }

    /** 词义收尾：去掉句末标点、引号、前后空白 */
    fun clean(s: String): String = s.trim().trim('。', '.', '！', '!', '？', '?', '，', ',', '、', '“', '”', '"', '「', '」', '『', '』', '（', '）', '(', ')', ' ').trim()

    /** 显示用：已查到词义的外语词后面插（词义）；后面本来就有括号的不再加 */
    fun apply(translation: String, from: Lang, to: Lang): String {
        if (cache.isEmpty()) return translation
        val re = scriptOf(from, to) ?: return translation
        val open = if (to == Lang.ZH || to == Lang.JA) "（" else " ("
        val close = if (to == Lang.ZH || to == Lang.JA) "）" else ")"
        val out = StringBuilder()
        var last = 0
        var added = 0
        for (m in re.findAll(translation)) {
            val span = m.value.trim()
            val g = cache[key(span, from, to)]
            var end = m.range.last + 1
            // 引号包着的词（“すみません”）把括号放到引号外面
            if (end < translation.length && translation[end] in CLOSE_QUOTES) end++
            out.append(translation, last, end)
            last = end
            val next = translation.substring(end).trimStart()
            if (!g.isNullOrEmpty() && added < MAX_PER_TEXT && !next.startsWith("（") && !next.startsWith("(")) {
                out.append(open).append(g).append(close)
                added++
            }
        }
        out.append(translation, last, translation.length)
        return out.toString()
    }

    private val CLOSE_QUOTES = setOf('”', '"', '」', '』', '’', '\'')

    /** 测试用 */
    internal fun clear() { cache.clear(); _version.value = 0 }
}
