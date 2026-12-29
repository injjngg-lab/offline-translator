package com.offlinetranslator.app.diag

/**
 * 识别器原样出的字和每个字的时刻（R115，用户 12-27“加上”）：以前诊断包里只有处理完的文字，
 * 切口上丢的字（cb24401 真机包 30 段里 7 段）只能在电脑上拿录音重跑才看得出。这里把正式识别每次解码的结果记一行 `asr`，
 * 按时刻只留本段的那一步再记一行 `asr_piece`（留了哪些、段首段尾各裁掉哪些、切口上拿前一段的字对过没有）。
 * 只记录，不改识别结果；出错只丢记录。草稿那路每拍的文字在 `draft` 行里，不在这里重复记。
 */
object AsrTrace {
    /** 一行里最多记多少个词元（20 秒中文约 100 个；更长的只留头尾） */
    const val MAX_TOKENS = 400

    @Volatile private var seq = 0L

    /** “字@秒”用空格接起来：`你@0.32 好@0.48`；没有时刻的模型只有字 */
    fun toks(tokens: Array<String>, times: FloatArray): String {
        val n = tokens.size
        val sb = StringBuilder()
        for (i in 0 until n) {
            if (n > MAX_TOKENS && i == MAX_TOKENS / 2) { sb.append("…省").append(n - MAX_TOKENS).append("个… "); continue }
            if (n > MAX_TOKENS && i > MAX_TOKENS / 2 && i < n - MAX_TOKENS / 2) continue
            sb.append(tokens[i].replace(' ', '▁'))
            if (i < times.size) sb.append('@').append(r2(times[i].toDouble()))
            if (i < n - 1) sb.append(' ')
        }
        return sb.toString()
    }

    /** 这一次解码的记录内容（纯计算，单元测试用） */
    fun decoded(id: Long, model: String, lang: String?, samples: Int, text: String, tokens: Array<String>, times: FloatArray, ms: Long): Map<String, Any?> =
        linkedMapOf("id" to id, "model" to model, "lang" to lang, "sec" to r2(samples / 16000.0), "ms" to ms,
            "text" to text, "n" to tokens.size, "toks" to toks(tokens, times))

    /**
     * 按时刻只留本段这一步的记录内容（纯计算）：[lo]、[hi] = 本段在这截录音里的起止（秒；开头没带前文 lo<0，末尾没带后文 hi 极大）；
     * head/tail = 时刻落在本段之外、按时刻该裁掉的字；kept = 最后留下的文字（已经拿 [prev] 在切口上对过，所以可能比按时刻多一两个或少一两个）。
     */
    fun piece(of: Long, tokens: Array<String>, times: FloatArray, lo: Double, hi: Double, beforeSec: Double, coreSec: Double, afterSec: Double,
              kept: String, prev: String): Map<String, Any?> {
        val head = StringBuilder(); val mid = StringBuilder(); val tail = StringBuilder()
        for (i in 0 until minOf(tokens.size, times.size)) {
            val t = times[i].toDouble()
            (if (t < lo) head else if (t >= hi) tail else mid).append(tokens[i].replace('▁', ' '))
        }
        val byTime = mid.toString().trim()
        return linkedMapOf("of" to of, "beforeSec" to r2(beforeSec), "coreSec" to r2(coreSec), "afterSec" to r2(afterSec),
            "lo" to if (lo < 0) null else r2(lo), "hi" to if (hi > 1e6) null else r2(hi),
            "head" to head.toString().trim().takeLast(120), "tail" to tail.toString().trim().take(120),
            "byTime" to byTime.take(600), "kept" to kept.take(600),
            // 切口对字改过结果（多留或多剪了字）时为 true：这种地方最容易丢字或重复
            "seamChanged" to (byTime.replace(" ", "") != kept.replace(" ", "")),
            "prevTail" to prev.takeLast(40))
    }

    /** 正式识别解了一次：记 `asr` 行，返回这次的编号（给 [pieceCut] 对上） */
    fun onDecoded(model: String, lang: String?, samples: Int, text: String, tokens: Array<String>, times: FloatArray, t0: Long): Long {
        val id = ++seq
        runCatching { DiagJournal.record("asr", decoded(id, model, lang, samples, text, tokens, times, (System.nanoTime() - t0) / 1_000_000)) }
        return id
    }

    /** 按时刻只留本段：记 `asr_piece` 行（对上最近那次解码） */
    fun pieceCut(tokens: Array<String>, times: FloatArray, lo: Double, hi: Double, before: Int, core: Int, after: Int, kept: String, prev: String) {
        runCatching { DiagJournal.record("asr_piece", piece(seq, tokens, times, lo, hi, before / 16000.0, core / 16000.0, after / 16000.0, kept, prev)) }
    }

    private fun r2(v: Double) = Math.round(v * 100) / 100.0
}
