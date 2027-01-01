package com.offlinetranslator.app.core

import com.offlinetranslator.app.lang.LangModule
import com.offlinetranslator.app.lang.Langs

/**
 * 打字/粘贴/选中文字时猜是哪种语言（F1、F2，12-20）。只看文字用的字母表，不跑模型，瞬间出结果：
 * - 泰文、老挝文、天城文（印地）、孟加拉文、韩文、西里尔、阿拉伯文各有自己的字母，一看就知道；阿拉伯字母再按特有字母分阿拉伯、波斯、乌尔都语
 *   （lang/shared/ArabicScript）；
 * - 有假名的是日语；只有汉字的是中文（日语纯汉字短句会当成中文，界面上可以一点改方向）；
 * - 拉丁字母：带越南语特有声调字母的是越南语；其余（英、马来、西、葡、法、德、印尼、菲律宾、土耳其、意大利）看各语言的特有字母和常用小词，
 *   分不出时按 [prefer] 里排在前面的那个（通常是当前对方语言）。
 * 猜不出（全是数字、符号）返回 null。
 *
 * 各语言的字母范围、常用小词、特有字母都写在各自的语言模块里（LangModule 的 scriptRanges/guess* 钩子，第三批解耦 12-31），
 * 这里只有通用算法：加一种语言不用改这个文件。
 */
object TextLang {
    private val WORD_SPLIT = Regex("[^\\p{L}']+")

    /** 有自己字母的语言，按字母范围分组（阿拉伯、波斯、乌尔都共用一组，组里登记在前的那个模块来细分） */
    private val scriptGroups: List<Pair<LangModule, List<IntRange>>> by lazy {
        Langs.all().filter { it.scriptRanges.isNotEmpty() }.groupBy { it.scriptRanges }.map { (r, ms) -> ms.first() to r }
    }

    /** 拉丁字母、靠小词和特有字母分的语言（登记先后 = 打平时谁优先） */
    private val latinMods: List<LangModule> by lazy {
        Langs.all().filter { it.guessWords.isNotEmpty() || it.guessSureMarks != null }
    }
    private val wordMods: List<LangModule> by lazy { latinMods.filter { it.guessWords.isNotEmpty() } }
    /** 所有字母都认不出、也没对上小词时的默认（原来就是英语） */
    private val latinDefault: Lang by lazy { wordMods.first().lang }

    fun guess(text: String, prefer: List<Lang> = emptyList()): Lang? {
        var han = 0; var kana = 0; var latin = 0
        val groups = scriptGroups
        val counts = IntArray(groups.size)
        for (ch in text) {
            val c = ch.code
            if (c in 0x3040..0x30FF || c in 0x31F0..0x31FF) { kana++; continue }
            if (c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF) { han++; continue }
            var hit = false
            for (i in groups.indices) if (groups[i].second.any { c in it }) { counts[i]++; hit = true; break }
            if (!hit && ch.isLetter() && c < 0x2000) latin++
        }
        var bestI = -1
        for (i in counts.indices) if (bestI < 0 || counts[i] > counts[bestI]) bestI = i
        val bestN = if (bestI < 0) 0 else counts[bestI]
        val nonLatin = counts.sum() + han + kana
        if (nonLatin == 0 && latin == 0) return null
        // 一个汉字/假名/泰文字母大致抵一个拉丁单词：日语里夹 WeChat、中文里夹 Hilton 时按非拉丁那种算
        val latinWords = if (latin == 0) 0 else Regex("[\\p{L}&&[^\\u0E00-\\u0EFF\\u0900-\\u09FF\\u0400-\\u04FF\\u0600-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF\\u3040-\\u30FF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]]+")
            .findAll(text).count()
        if (nonLatin > 0 && nonLatin >= latinWords) {
            if (kana > 0 && kana * 10 >= (han + kana)) return Lang.JA
            if (bestI >= 0 && bestN > han) return groups[bestI].first.resolveScript(text, prefer)
            if (han > 0) return Lang.ZH
            return if (bestI >= 0) groups[bestI].first.resolveScript(text, prefer) else null
        }
        latinMods.firstOrNull { it.guessSureMarks?.containsMatchIn(text) == true }?.let { return it.lang }
        val words = text.lowercase().replace('’', '\'').split(WORD_SPLIT).filter { it.isNotEmpty() }
        val score = HashMap<Lang, Int>()
        for (m in wordMods) {
            var n = words.count { it in m.guessWords }
            if (m.guessMarks?.containsMatchIn(text) == true) n += 2
            m.guessWordPattern?.let { re -> n += words.count { re.containsMatchIn(it) } }
            score[m.lang] = n
        }
        // 几种语言共用的字母（â ê ô）：有小词表的那几种都没对上 → 判给没有小词表的那种（越南语）；否则它们各 +1
        val shared = latinMods.filter { it.guessSharedMarks?.containsMatchIn(text) == true }
        if (shared.isNotEmpty()) {
            val scored = shared.filter { it.guessWords.isNotEmpty() }
            val bare = shared.firstOrNull { it.guessWords.isEmpty() }
            if (bare != null && scored.all { (score[it.lang] ?: 0) == 0 }) return bare.lang
            for (m in scored) score[m.lang] = (score[m.lang] ?: 0) + 1
        }
        val top = score.values.maxOrNull() ?: 0
        // 这次对话的两种语言优先：别的语言要明显更像（多两处以上迹象）才改判，免得英语对话里打一句“no problem”被当成西班牙语
        val pref = prefer.filter { p -> latinMods.any { it.lang == p } }.maxByOrNull { score[it] ?: 0 }
        if (pref != null && top - (score[pref] ?: 0) < 2) return pref
        if (top == 0) return latinDefault
        return wordMods.first { score[it.lang] == top }.lang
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
