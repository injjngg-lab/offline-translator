package com.offlinetranslator.app.mt

import kotlin.math.ln
import kotlin.math.max

/**
 * 译文自检：译成了别的语言、长度明显不对（C4，K1）。查出来调用方换另一个模型重翻，和粗话外溢 [OutputSpill] 同一条路，所有语言方向都用。
 *
 * - 译错语言（off-target，HalloMTBench arXiv 2510.24073）：不另加语言识别模型，按文字种类数——目标语言该用的文字占不到七成、
 *   日文一个假名都没有、中文里冒出假名、越南语一个声调符号都没有、英文里冒出越南语字母。非拉丁目标语言里夹的拉丁字母专名不算。
 * - 长度不对（漏译 / 编多，HalOmi arXiv 2305.11746）：按方向比 log(译文单位/原文单位)，门槛 = 大规模翻译集两份人工参考的
 *   0.5% 分位再短 0.3、99.5% 分位再长 1.0；原文不到 6 个单位不看。
 * 大规模翻译集 9.4 万条各模型译文：标出 0.06%，人工看九成是真错（原文照抄、老挝语出成泰文/高棉文、漏半句、卡带）。
 * 和 tests/bench/output_check.py 逐字一致（OutputCheckTest 用 app/src/test/resources/output_check_expected.json 核对）。
 */
object OutputCheck {
    val EXPECT: Map<String, Set<String>> = mapOf(
        "zh" to setOf("han"), "ja" to setOf("han", "kana"), "ko" to setOf("hangul"), "th" to setOf("thai"), "lo" to setOf("lao"),
        "hi" to setOf("deva"), "en" to setOf("latin"), "vi" to setOf("latin"), "ms" to setOf("latin"), "ar" to setOf("arabic"),
        "ru" to setOf("cyr"),
        "es" to setOf("latin"), "pt" to setOf("latin"), "fr" to setOf("latin"), "de" to setOf("latin"),
        "id" to setOf("latin"), "tl" to setOf("latin"),
        "tr" to setOf("latin"), "it" to setOf("latin"), "fa" to setOf("arabic"), "ur" to setOf("arabic"), "bn" to setOf("beng"),
    )
    private val LATIN_TARGETS = setOf("en", "vi", "ms", "es", "pt", "fr", "de", "id", "tl", "tr", "it")
    private const val VI_MARKS = "ăâđêôơưàảãáạằẳẵắặầẩẫấậèẻẽéẹềểễếệìỉĩíịòỏõóọồổỗốộờởỡớợùủũúụừửữứựỳỷỹýỵ"

    /** 按方向的长度门槛（log(译文单位/原文单位)）：太短, 太长 */
    val LEN_LIMITS: Map<String, Pair<Double, Double>> = mapOf(
        "en-zh" to (-0.71 to 1.99), "zh-en" to (-1.40 to 1.41),
        "ja-zh" to (-1.30 to 1.41), "zh-ja" to (-0.77 to 1.97),
        "ko-zh" to (-1.17 to 1.47), "zh-ko" to (-0.81 to 1.83),
        "th-zh" to (-0.94 to 1.63), "zh-th" to (-0.99 to 1.60),
        "vi-zh" to (-0.81 to 1.74), "zh-vi" to (-1.10 to 1.46),
        "lo-zh" to (-0.80 to 1.54), "zh-lo" to (-1.16 to 1.41),
        "hi-zh" to (-0.95 to 1.69), "zh-hi" to (-1.04 to 1.61),
    )
    const val MIN_UNITS = 6
    // 同 Python 的 [^\W\d_]：字母和非十进制数字
    private val WORD = Regex("[\\p{L}\\p{Nl}\\p{No}]+")
    private val ASCII_WORD = Regex("[A-Za-z]+")

    fun script(ch: Char): String? {
        val o = ch.code
        return when {
            o in 0x4E00..0x9FFF || o in 0x3400..0x4DBF -> "han"
            o in 0x3040..0x30FF && o != 0x30FB -> "kana"   // 不算中点「・」：中文译名也用
            o in 0xAC00..0xD7AF || o in 0x1100..0x11FF || o in 0x3130..0x318F -> "hangul"
            o in 0x0E00..0x0E7F -> "thai"
            o in 0x0E80..0x0EFF -> "lao"
            o in 0x0900..0x097F -> "deva"
            o in 0x0980..0x09FF -> "beng"
            o in 0x1780..0x17FF -> "khmer"
            o in 0x0400..0x04FF -> "cyr"
            o in 0x0600..0x06FF -> "arabic"
            (o < 0x250 && ch.isLetter()) || o in 0x1E00..0x1EFF -> "latin"
            else -> null
        }
    }

    private fun counts(text: String): Map<String, Int> {
        val c = HashMap<String, Int>()
        for (ch in text) script(ch)?.let { c[it] = (c[it] ?: 0) + 1 }
        return c
    }

    /** 译文 [out] 不像目标语言 [to] 时返回原因，像就返回 null */
    fun wrongLang(out: String, to: String): String? {
        val exp = EXPECT[to] ?: return null
        val c = counts(out)
        val n = c.values.sum()
        if (n == 0) return null
        val good = exp.sumOf { c[it] ?: 0 }
        if (to in LATIN_TARGETS) {
            val other = n - good
            if (other >= 2 && other > good * 0.3) return "other-script"
            val low = out.lowercase()
            if (to == "vi" && WORD.findAll(low).count() >= 6 && low.none { it in VI_MARKS }) return "vi-no-marks"
            if (to == "en" && low.count { it in VI_MARKS } >= 3) return "en-has-vi"
            // 12-31：中→英小模型偶尔把一个汉字原样留在英文里（“What time is there空 space?”），上面要两个外文字才拦，一个漏过直接上屏。
            // 拉丁字母目标语言里汉字、假名、谚文出现一个就拦（大规模翻译集 5.4 万条拉丁目标译文标出 36 条，看过都是没翻的）
            if ((c["han"] ?: 0) + (c["kana"] ?: 0) + (c["hangul"] ?: 0) >= 1) return "cjk-leak"
            return null
        }
        val lat = c["latin"] ?: 0
        val nonlat = n - lat
        if (nonlat == 0) return if (lat >= 8) "all-latin" else null
        if (good < nonlat * 0.7) return "other-script"
        if (to == "ja" && (c["kana"] ?: 0) == 0 && (c["han"] ?: 0) >= 10) return "ja-no-kana"
        if (to == "zh" && (c["kana"] ?: 0) >= 2) return "zh-has-kana"
        // D-001LO：中文译老挝语偶尔整词没翻、汉字原样留在译文里（大规模翻译集 5000 句里 30 句）
        if (to == "lo" && (c["han"] ?: 0) >= 2) return "lo-has-han"
        return null
    }

    /** 长度单位：拼音文字按词，汉字/假名/谚文按字，泰/老挝/天城文/孟加拉文按 3 个字母算 1；夹着的英文词各算 1 */
    fun units(text: String, lang: String): Double {
        if (lang in LATIN_TARGETS) return WORD.findAll(text).count().toDouble()
        val c = counts(text)
        val extra = ASCII_WORD.findAll(text).count().toDouble()
        if (lang == "th" || lang == "lo" || lang == "hi" || lang == "bn")
            return ((c["thai"] ?: 0) + (c["lao"] ?: 0) + (c["deva"] ?: 0) + (c["beng"] ?: 0)) / 3.0 + extra
        return ((c["han"] ?: 0) + (c["kana"] ?: 0) + (c["hangul"] ?: 0)).toDouble() + extra
    }

    /** 太短返回 "short"、太长返回 "long"，正常或这个方向没定门槛返回 null */
    fun badLength(out: String, src: String, from: String, to: String): String? {
        val lim = LEN_LIMITS["$from-$to"] ?: return null
        val us = units(src, from)
        if (us < MIN_UNITS) return null
        val r = ln(max(units(out, to), 0.5) / us)
        return when {
            r < lim.first -> "short"
            r > lim.second -> "long"
            else -> null
        }
    }

    /** 因自检没过而换模型重翻的段数、最近一次的原因（诊断包看） */
    @Volatile var retries = 0
        private set
    @Volatile var last: String? = null
        private set

    fun note(why: String) { retries++; last = why }

    /** 有问题返回原因（换模型重翻），没问题返回 null */
    fun check(out: String, src: String, from: String, to: String): String? = wrongLang(out, to) ?: badLength(out, src, from, to)
}
