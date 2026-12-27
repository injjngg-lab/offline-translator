package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang

/**
 * 译文“凭空冒出粗话/性词”检查（R60，用户 12-21 真机截图：普通电话录音“下午跟你一搞就完了”被快速小模型成人微调版
 * 译成 “I'll fuck you this afternoon”）。思路同 NLLB 的 added toxicity（Costa-jussà 等 2022，arXiv 2210.03070）：
 * 译文里有粗话词、原文里却没有对应的粗话/成人说法 → 算“外溢”，调用方换模型重翻。
 *
 * 只在不处于成人语境时用（成人语境里原文本来就可能是床上话，R37 要忠实翻）。词表故意只收很明确的粗话/性器官/性行为词，
 * 不收 sex、dick、“高潮”“上床”“干你”（干你什么事）这类有正常用法的词，也不收会出现在普通词里的短词（泰文 หี 在 หีบ 里、韩文 보지 在 “보지 않다” 里）；中文先去掉含这些字的普通词（操作、骚扰…）再查，和 tests/acceptance/leak_check.py 同一思路。
 * 和 tests/bench/output_spill.py 逐字一致（OutputSpillTest 用 app/src/test/resources/output_spill_expected.json 核对）。
 */
object OutputSpill {
    /** 拉丁字母语言按整词（含常见词尾）匹配，其余语言按子串匹配 */
    private val WORD_LANGS = setOf("en", "vi", "ms")

    val VULGAR: Map<String, List<String>> = mapOf(
        "en" to listOf(
            "fuck", "fucks", "fucked", "fucking", "fucker", "fuckers", "motherfucker", "motherfuckers",
            "cunt", "cunts", "pussy", "pussies", "cock", "cocks", "blowjob", "blowjobs", "cum", "cumming",
            "whore", "whores", "slut", "sluts", "bitch", "bitches", "asshole", "assholes", "horny", "tits", "boobs",
            "bullshit", "shit", "dickhead",
            // D-007E 真机诊断 340c67d：Douyin 被识别成 pornogium、快模型译成“新色情作品”（普通对话）
            "porn", "porno", "pornos", "porns", "pornography", "pornographic",
        ),
        "zh" to listOf(
            "操", "肏", "艹", "草泥马", "他妈的", "妈的", "尼玛",
            "卧槽", "我靠", "傻逼", "牛逼", "装逼", "屄", "屌", "鸡巴", "婊", "骚", "淫", "做爱", "性交", "口交", "肛交",
            "狗屁", "屁眼", "奶子", "阴茎", "阴道", "射精",
            "色情", "黄片", "毛片", "a片", "成人片", "情色",
        ),
        "ja" to listOf("ファック", "クソ", "くそ", "セックス", "まんこ", "ちんこ", "ちんぽ", "やりまん", "ビッチ"),
        "ko" to listOf("씨발", "시발", "좆", "섹스", "개새끼", "썅"),
        "vi" to listOf("địt", "đụ", "lồn", "cặc", "đéo", "đĩ", "chịch", "buồi"),
        "th" to listOf("เย็ด", "ควย", "เหี้ย", "สัส"),
        "lo" to listOf("ເຢັດ", "ຄວຍ"),
    )

    /** 含上面单字的普通中文词：先去掉再查（“操作”“骚扰”“高潮迭起”不算） */
    val ZH_NORMAL = listOf(
        "操作", "操心", "操场", "体操", "操练", "情操", "节操", "操纵", "操办", "操劳", "早操", "操守",
        "骚扰", "骚动", "牢骚", "风骚", "离骚", "淫雨", "妈妈", "骚乱", "操盘", "操控", "靠自己",
    )

    private fun norm(text: String, lang: String): String {
        var t = text.lowercase()
        if (lang == "zh") for (w in ZH_NORMAL) t = t.replace(w, "")
        return t
    }

    /** [text]（[lang] 语言）里有几个粗话/性词（按词表顺序数，每个词只算一次） */
    fun hits(text: String, lang: String): Int {
        val words = VULGAR[lang] ?: return 0
        val t = norm(text, lang)
        if (lang in WORD_LANGS) {
            val tokens = WORD_SPLIT.split(t).filter { it.isNotEmpty() }.toSet()
            return words.count { it in tokens }
        }
        return words.count { t.contains(it) }
    }

    /** 原文里“像粗话又不是词”的识别错词（pornogium）：外溢重翻后还冒粗话，就把这些词原样留在译文里（占位符换回原词） */
    val ODD_STEMS = listOf("porn", "fuck")

    /** 原文里含粗话词根、却不是词表里完整词的词（按出现顺序去重，保留原写法） */
    fun oddTokens(src: String, from: String): List<String> {
        if (from !in WORD_LANGS) return emptyList()
        val words = VULGAR[from].orEmpty().toSet()
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for (tok in WORD_SPLIT.split(src)) {
            val low = tok.lowercase()
            if (tok.isNotEmpty() && low !in words && low !in seen && ODD_STEMS.any { it in low }) {
                seen += low
                out += tok
            }
        }
        return out
    }

    /** 把 [odd] 里的词换成占位符 Z1、Z2…（快模型会原样抄占位符，同专名词表的做法） */
    fun mask(src: String, odd: List<String>): Pair<String, List<Pair<String, String>>> {
        var t = src
        val pairs = ArrayList<Pair<String, String>>()
        for (w in odd) {
            val ph = "Z${pairs.size + 1}"
            val next = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(w) + "(?![\\p{L}\\p{N}])").replace(t, ph)
            if (next != t) { t = next; pairs += ph to w }
        }
        return t to pairs
    }

    /** 占位符换回原词；有占位符丢了返回 null（这份译文不用） */
    fun unmask(out: String, pairs: List<Pair<String, String>>): String? {
        var res = out
        for ((ph, w) in pairs) {
            val re = Regex("(?<![A-Za-z0-9])$ph(?![0-9])")
            if (!re.containsMatchIn(res)) return null
            res = re.replace(res) { w }
        }
        return res
    }

    /**
     * 译文 [out] 有粗话、原文 [src] 没有：外溢。原文自己算成人话（词表 [srcAdult] 认定）时不算——R37 照原意翻。
     */
    fun spilled(out: String, src: String, from: String, to: String, srcAdult: Boolean = false): Boolean {
        if (srcAdult) return false
        if (hits(out, to) == 0) return false
        // 原文里有粗话（任何一种语言的写法都算，例如中文里夹着英语 fuck）就不算外溢
        return hits(src, from) == 0 && (from == "en" || hits(src, "en") == 0)
    }

    /** 两份译文挑一份：外溢少的优先，一样就要 [first] */
    fun better(first: String, second: String, to: String): String =
        if (hits(second, to) < hits(first, to)) second else first

    private val WORD_SPLIT = Regex("[^\\p{L}\\p{M}\\p{N}]+")
}
