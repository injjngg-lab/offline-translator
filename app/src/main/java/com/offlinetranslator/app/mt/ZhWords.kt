package com.offlinetranslator.app.mt

import com.offlinetranslator.app.asr.JiebaLite

/**
 * 中文词边界判断（D-009W，用户 12-25“词表不能影响这个要求”：整句意思没错最重要）。
 * 中文没有空格，各词表原来按子串认：三明治→“Sanming治”、会安排→“Hoi An排”、合同里→“合Tongli”、仓库里→“仓Stephen Curry”。
 * 现在词表命中的一段要和整句分词（同音纠错同一个分词器 [JiebaLite]、同一份词典，不另加文件）对得上才换，拿不准宁可不用词表：
 * - [ok]：专名用，要是完整的词，也不能是音译名里的一截；
 * - [accident]：新词、亲密词表用。新词多半不在分词词典里（小红书、拼单），被切开很正常，只拦“常见长词里的一截”和“两个词中间凑出来的两个字”。
 * 对照实现 tests/bench/zh_words.py，逐句结果必须与 app/src/test/resources/zh_words_expected.json 一致（ZhWordsTest）。
 */
object ZhWords {
    /** 分词词典（[com.offlinetranslator.app.asr.ChineseHomophoneFixer.load] 读进来时顺手装上）；没有时专名一律不换 */
    @Volatile internal var dict: JiebaLite? = null

    private const val PLACE_TAIL = "市省州县区镇村岛山河江湖湾城路"
    private const val LOC_TAIL = "上里下中内外"
    /** 被切开的那个词要常见才算数（新词“剧透”词典里没有，“剧|透下”的“透下”很少见，不算） */
    private const val CUT_FREQ = 20

    private class Cut(val text: String, val from: IntArray, val to: IntArray)
    @Volatile private var last: Cut? = null

    /** 每个字属于哪个词（起、止）；同一句连着查几张词表时只分一次词 */
    private fun cut(d: JiebaLite, text: String): Cut {
        last?.let { if (it.text == text) return it }
        val from = IntArray(text.length) { it }
        val to = IntArray(text.length) { it + 1 }
        var i = 0
        while (i < text.length) {
            if (!han(text[i])) { i++; continue }
            var e = i
            while (e < text.length && han(text[e])) e++
            var p = i
            for (w in d.cutHan(text.substring(i, e))) {
                for (k in p until p + w.length) { from[k] = p; to[k] = p + w.length }
                p += w.length
            }
            i = e
        }
        return Cut(text, from, to).also { last = it }
    }

    private fun han(c: Char) = c in '\u4e00'..'\u9fd5'

    /** 词表命中的 text[a,b) 是不是一个（或几个）完整的词。与 zh_words.fits 一致 */
    internal fun fits(text: String, a: Int, b: Int): Boolean {
        val d = dict ?: return false
        val c = cut(d, text)
        val s1 = c.from[a]; val e1 = c.to[a]
        val s2 = c.from[b - 1]; val e2 = c.to[b - 1]
        if (s1 == a && e2 == b) return true
        if (s1 <= a && e1 >= b) {   // 长词里的一截：多出来的部分自己也是词（美国|政府、上海|浦东）或只是 市/省/河 才算
            return (s1 == a || a - s1 > 1 && d.freq(text, s1, a) > 0) &&
                (e1 == b || e1 - b == 1 && text[b] in PLACE_TAIL || e1 - b > 1 && d.freq(text, b, e1) > 0)
        }
        if (b - a >= 3) return true   // 三个字以上又不在一个长词里，不会是凑巧（旧金山|市、小红|书上）
        if (s1 == a && e2 - b == 1 && text[b] in LOC_TAIL) return true   // 快|手上：后面只是方位字
        if (d.freq(text, a, b) == 0) return false   // 词典里都没有的两字写法被切开：多半是凑巧（能|代订 里的“能代”）
        return !(s1 < a && d.freq(text, s1, e1) >= CUT_FREQ || e2 > b && d.freq(text, s2, e2) >= CUT_FREQ)
    }

    /** 只是常见长词里的一截（拜【金主】义、【干】净），或两个常见词中间凑出来的两个字（诵【经期】间）。与 zh_words.accident 一致 */
    fun accident(text: String, a: Int, b: Int): Boolean {
        val d = dict ?: return false
        val c = cut(d, text)
        val s1 = c.from[a]; val e1 = c.to[a]
        val s2 = c.from[b - 1]; val e2 = c.to[b - 1]
        if (s1 <= a && e1 >= b) return e1 - s1 > b - a && d.freq(text, s1, e1) >= CUT_FREQ
        return b - a == 2 && s1 < a && e2 > b && d.freq(text, s1, e1) >= CUT_FREQ && d.freq(text, s2, e2) >= CUT_FREQ
    }

    // 音译名里的片段（加西亚里的“西亚”、阿曼达里的“阿曼”、索尼娅里的“索尼”）不算：
    // 写法的头/尾是音译常用字，且紧挨着的字也是音译常用字（去掉单独成词很常见的字），就跳过。与 zh_words._ZH_TRANS/_ZH_NEAR 一致
    private const val TRANS = "阿埃艾安奥巴贝比波布查达德迪蒂杜多厄恩法菲费弗福伽盖戈格哈汉赫亨胡霍基吉加贾卡凯坎科克库奎拉莱兰朗劳勒雷里利莉丽列林琳隆卢鲁路伦罗洛马麦曼梅门米敏莫默姆穆纳奈南内尼妮娜诺欧帕佩彭皮普奇齐乔切丘萨塞桑瑟森沙莎尚舍什斯索苏塔泰坦汤特提图托瓦万威韦维温沃乌伍西希锡夏谢辛休雅亚扬耶伊因尤约泽扎詹兹佐娅"
    private const val COMMON = "达多南西万塔巴比法安马米林路沙特门因约休谢夏汤提图托普内利列隆默恩杜查布温雅扬朗福汉胡基吉科库乌伍"
    private val trans = TRANS.toHashSet()
    private val near = TRANS.filter { it !in COMMON }.toHashSet()
    /** 音译字规则漏掉的人名 */
    private val LONGER = listOf("阿曼达", "安东尼")

    private fun insideName(text: String, a: Int, b: Int) =
        (a > 0 && text[a] in trans && text[a - 1] in near) || (b < text.length && text[b - 1] in trans && text[b] in near)

    /** 专名命中的 text[a,b) 能不能用：是完整的词，也不是音译名里的一截。与 zh_words.ok 一致 */
    fun ok(text: String, a: Int, b: Int): Boolean {
        for (w in LONGER) {
            val i = text.indexOf(w, maxOf(0, a - w.length + 1))
            if (i in 0..a && i + w.length > b) return false
        }
        return !insideName(text, a, b) && fits(text, a, b)
    }
}
