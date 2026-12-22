package com.offlinetranslator.app.core

/**
 * 边说边出草稿（R68，用户 12-22：“一大段，哪怕没停顿切出来是否也能边听边翻译，停顿处再给出准确这段”
 * “在保证准确，自然，流畅的情况下尽量做到同声传译”）的纯逻辑：一段还没切出来的话，隔一会儿重识别一次，
 * [feed] 进来；两次一致的开头（[LiveCaption.GrayAgreement]）才显示、才拿去翻。
 *
 * 译文怎么不乱跳：整句每次重翻，小模型连开头都会改（改写率 107～220%，tests/speech_e2e/draft_bench.py）。
 * 这里把稳定原文按标点切成小半句（[clauses]）：说完的小半句只翻一次就固定，只有最后没说完的尾巴会重翻，
 * 界面上尾巴更淡。停顿处由正式流程换成整轮重识别、带前文翻的准确版。
 */
class LiveDraft(
    val from: Lang, val to: Lang,
    /** 小半句至少多少字/词才固定；太短的单独翻容易翻错 */
    private val clauseUnits: Int = minUnits(from),
    /** 在哪些标点断；句尾才有动词的语言可以只给句末标点 */
    private val breaks: String = BREAKS,
) {
    private val agree = LiveCaption.GrayAgreement(from.code)
    private val fixedSource = ArrayList<String>()
    private val fixedTranslation = ArrayList<String>()
    private var tailTranslation = ""
    private var tailUnits = 0

    /** 两次一致、可以显示的原文 */
    var source = ""
        private set

    /** 下一步要翻的：[fixed] = 新说完的小半句（翻完用 [putFixed]），[tail] = 没说完的尾巴（用 [putTail]）；没有就空 */
    class Todo(val fixed: List<String>, val tail: String)

    /** 喂一次重识别结果；返回要翻什么。原文没变长、也没有新小半句时尾巴为空（不白翻） */
    fun feed(text: String): Todo {
        source = agree.feed(text).first
        val (done, tail) = clauses(source, from, clauseUnits, breaks)
        // 识别回头改了已经固定的小半句（少见）：固定的不动，停顿处会换准确版
        val fresh = done.drop(fixedSource.size)
        val units = units(tail)
        val grown = fresh.isNotEmpty() || units - tailUnits >= clauseUnits / 2
        val go = grown && units >= clauseUnits / 2
        if (fresh.isNotEmpty() || go) tailUnits = if (go) units else 0
        return Todo(fresh, if (go) tail else "")
    }

    fun putFixed(clause: String, translation: String) {
        fixedSource.add(clause)
        fixedTranslation.add(translation.trim())
        tailTranslation = ""
    }

    fun putTail(translation: String) {
        tailTranslation = translation.trim()
    }

    /**
     * 收尾：定稿原文 [text] 切成同样的小半句，开头和已固定的一样（不计标点）就沿用那句译文，其余译文为 null、由调用方翻。
     * 这样定稿时只补没翻的和识别改了的，前面固定的不再跳一次。
     */
    fun finish(text: String): List<Pair<String, String?>> {
        val (done, tail) = clauses(text, from, clauseUnits, breaks)
        val all = if (tail.isEmpty()) done else done + tail
        var same = true
        return all.mapIndexed { i, c ->
            same = same && i < fixedSource.size && bare(fixedSource[i]) == bare(c)
            c to if (same) fixedTranslation[i].ifEmpty { null } else null
        }
    }

    private fun bare(t: String) = LiveCaption.tokens(t, from.code).map { LiveCaption.key(it) }.filter { it.isNotEmpty() }

    /** 目前的译文：（全文，末尾多少个字符是还会变的尾巴） */
    fun translation(): Pair<String, Int> {
        val head = fixedTranslation.fold("") { a, t -> TurnWindow.joinTranslation(a, t, to) }
        val all = TurnWindow.joinTranslation(head, tailTranslation, to)
        return all to minOf(all.length, tailTranslation.length)
    }

    private fun units(t: String) = LiveCaption.tokens(t, from.code).count { LiveCaption.key(it).isNotEmpty() }

    companion object {
        /** 小半句至少多少字（按字算的语言）/词 */
        fun minUnits(lang: Lang): Int = if (lang.code in LiveCaption.CHAR_LANGS) 8 else 4

        const val BREAKS = "，。？！；、,.?!;:"

        /**
         * 稳定原文切成（说完的小半句…，没说完的尾巴），同 draft_bench.clauses：遇到标点、这截够长、
         * 而且标点后面还有字才断——最后一个标点常常是识别模型给没说完的话硬加的。
         */
        fun clauses(text: String, lang: Lang, min: Int = minUnits(lang), breaks: String = BREAKS): Pair<List<String>, String> {
            val toks = LiveCaption.tokens(text, lang.code)
            val solid = toks.map { LiveCaption.key(it).isNotEmpty() }
            val lastSolid = solid.lastIndexOf(true)
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var n = 0
            for ((i, t) in toks.withIndex()) {
                cur.append(t)
                if (solid[i]) n++
                val end = t.trim().lastOrNull() ?: continue
                if (end in breaks && n >= min && i < lastSolid) {
                    out.add(cur.toString().trim())
                    cur.setLength(0)
                    n = 0
                }
            }
            return out to cur.toString().trim()
        }
    }
}
