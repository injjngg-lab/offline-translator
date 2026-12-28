package com.offlinetranslator.app.core


/**
 * 半句送翻译（D-027E，12-28 真机 b70b46e）：按意思切段时最后一片停在半句上，识别结果末尾却带着句号，
 * 小模型见到句号就把话补完，编出原文没有的内容（“If you want to make money in these rooms, you have to.”→“……你就必须这么做。”；
 * “所以我觉得最重要的是。”→“So I think that's the most important thing.”）。末尾换成省略号再翻，译文也停在半句上
 * （“你就必须……”“So I think the most important thing is…”），本机 14 句对照都不再补话；译文末尾的省略号再去掉，
 * 下一段来了会整句重翻替换（[TurnWindow] 留半句）。
 */
object OpenTail {
    /** 只去掉这些句末标点；问号、感叹号是说话人的语气，留着不动（这种不当半句处理） */
    private val STOP = Regex("[.。,，、;；:：\\s]+$")
    private val ELLIPSIS = Regex("(?:\\s*(?:\\.{2,}|…+|。{2,}))+\\s*$")

    /** 送翻译的原文：末尾句号换成省略号；以问号、感叹号结尾或本来就是省略号的原样 */
    fun mark(text: String, from: Lang): String {
        val t = text.trimEnd()
        if (t.isEmpty() || t.last() in "?？!！" || ELLIPSIS.containsMatchIn(t)) return text
        val bare = STOP.replace(t, "")
        if (bare.isEmpty()) return text
        return bare + if (from == Lang.ZH || from == Lang.JA) "……" else "..."
    }

    /** 译文：去掉末尾的省略号（和跟着的空白） */
    fun unmark(text: String): String = ELLIPSIS.replace(text, "").ifBlank { text }
}
