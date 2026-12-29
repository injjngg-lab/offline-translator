package com.offlinetranslator.app.tts

import com.offlinetranslator.app.core.Lang

/**
 * 边译边读的切句器：不断喂入“到目前为止的译文”（只会变长），吐出已经说完整的分句，交给朗读队列。
 *
 * 规则：
 * - 句末标点（。！？… 以及 . ! ?、换行）：片段里有至少 [minSentenceChars] 个字（字母/数字）就切出；
 * - 句中停顿（，、；： 以及 , ; :，泰语的空格）：片段至少 [minChars] 个字才切出，过短的与后文合并，避免念得一顿一顿；
 * - 全角标点立即生效；半角标点后面必须跟着空白才算（避开 3.5、1,000、e.g. 这类），
 *   所以半角标点恰好在末尾时先等下一个字；常见英文缩写（Mr. Dr. U.S. 等）不切；
 * - 标点后紧跟的右引号/右括号归入前一句；
 * - 泰语句子之间通常用空格分隔：泰文字符后的空格视为句中停顿。
 *
 * 最后调用 [flush] 取出剩余部分。纯 Kotlin，不依赖安卓，不是线程安全的。
 */
class SentenceChunker(
    val lang: Lang? = null,
    /** 句中停顿处切分所需的最少字数，过短的片段与后文合并 */
    val minChars: Int = defaultMinChars(lang),
    /** 句末处切分所需的最少字数 */
    val minSentenceChars: Int = 1,
) {
    private var text = ""
    /** 已经吐出的部分的结束位置 */
    private var consumed = 0
    /** 下次从这里继续扫描标点 */
    private var scanPos = 0

    /** 喂入当前完整译文，返回新完成的分句（已去掉首尾空白，可能为空列表） */
    fun push(textSoFar: String): List<String> {
        text = textSoFar
        if (consumed > text.length) consumed = text.length
        if (scanPos > text.length) scanPos = text.length
        val out = ArrayList<String>()
        var i = maxOf(scanPos, consumed)
        while (i < text.length) {
            val end = boundaryEnd(i)
            if (end == WAIT) break
            if (end > 0) {
                val strong = isStrong(text[i])
                val piece = text.substring(consumed, end)
                if (contentLength(piece) >= (if (strong) minSentenceChars else minChars)) {
                    out += piece.trim()
                    consumed = end
                }
                i = end
                continue
            }
            i++
        }
        scanPos = i
        return out
    }

    /** 译文结束：先按 finalText（若给出）切分，再把剩余部分作为最后一句吐出 */
    fun flush(finalText: String? = null): List<String> {
        val out = ArrayList<String>()
        if (finalText != null) out += push(finalText)
        if (consumed < text.length) {
            val rest = text.substring(consumed)
            if (contentLength(rest) > 0) out += rest.trim()
        }
        consumed = text.length
        scanPos = text.length
        return out
    }

    /** 清空状态，开始新的一句译文（例如联网失败改用离线重新翻译时） */
    fun reset() {
        text = ""
        consumed = 0
        scanPos = 0
    }

    /**
     * 判断 i 处是否是切分点：返回切分后片段的结束位置（不含），不是切分点返回 [NO]，
     * 需要看到下一个字才能决定时返回 [WAIT]。
     */
    private fun boundaryEnd(i: Int): Int {
        val c = text[i]
        if (c == '\n') return i + 1
        if (c in FULL_STRONG || c in FULL_WEAK) return skipClosers(i + 1)
        if (c in HALF_STRONG || c in HALF_WEAK) {
            val j = skipClosers(i + 1)
            if (j >= text.length) return WAIT
            if (!text[j].isWhitespace()) return NO
            if (c == '.' && isAbbreviation(i)) return NO
            return j
        }
        if (c == ' ' && isThaiContext(i)) return i + 1
        return NO
    }

    private fun skipClosers(from: Int): Int {
        var j = from
        while (j < text.length && text[j] in CLOSERS) j++
        return j
    }

    private fun isThaiContext(i: Int): Boolean =
        i > 0 && (lang == Lang.TH || lang == Lang.LO || lang == null) && (isThai(text[i - 1]) || isLao(text[i - 1]))

    /** '.' 前面是常见缩写或单个字母（姓名首字母、U.S.）时不算句末 */
    private fun isAbbreviation(dot: Int): Boolean {
        var s = dot
        while (s > 0 && text[s - 1].isLetter()) s--
        val word = text.substring(s, dot)
        if (word.isEmpty()) return false
        if (word.length == 1 && word[0].isUpperCase()) return true
        if (s > 0 && text[s - 1] == '.') return true  // e.g. / U.S. 中间的部分
        return word.lowercase() in ABBREVIATIONS
    }

    private fun isStrong(c: Char) = c == '\n' || c in FULL_STRONG || c in HALF_STRONG

    companion object {
        private const val NO = -1
        private const val WAIT = -2

        private const val FULL_STRONG = "。！？…｡‼⁇⁈⁉।॥؟۔"
        private const val FULL_WEAK = "，、；：､،؛"
        private const val HALF_STRONG = ".!?"
        private const val HALF_WEAK = ",;:"
        private const val CLOSERS = "\"')]}”’」』）】》〉"

        private val ABBREVIATIONS = setOf(
            "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc", "eg", "ie", "approx", "dept", "inc", "ltd",
        )

        fun isThai(c: Char) = c in '฀'..'๿'

        /** 老挝文和泰文一样词间不空格、用空格断句 */
        fun isLao(c: Char) = c in '\u0E80'..'\u0EFF'

        /** 片段里的有效字数（字母和数字），标点和空白不算 */
        fun contentLength(s: String): Int = s.count { it.isLetterOrDigit() }

        /** 各语言默认的句中最少字数：汉字信息密度最高，日语假名多、稍长，拼音文字按字母数 */
        fun defaultMinChars(lang: Lang?): Int = when (lang) {
            Lang.ZH -> 5
            Lang.JA -> 7
            Lang.TH, Lang.LO -> 10
            Lang.KO -> 8
            Lang.EN, Lang.VI, Lang.MS, Lang.HI, Lang.AR, Lang.RU, Lang.ES, Lang.PT, Lang.FR, Lang.DE, Lang.ID, Lang.TL -> 12
            null -> 6
        }
    }
}
