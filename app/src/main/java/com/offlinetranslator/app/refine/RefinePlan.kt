package com.offlinetranslator.app.refine

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.history.HistoryExport
import com.offlinetranslator.app.history.Session
import kotlin.math.sqrt

/** 对话后精修的纯计算部分（R110，D-001R；单元测试直接测） */
object RefinePlan {
    /** 整理前把太小声的录音放大：说话那么响（较响的 10% 窗）放到约 −22 dBFS，最多放大 [MAX_GAIN] 倍，从不调小 */
    const val TARGET_RMS = 0.08f
    const val MAX_GAIN = 16f
    private const val WIN = 512

    /** 同一个人连着说、中间停顿不超过这么久的几段并成一行一起翻（上下文完整、读着也顺） */
    const val MERGE_GAP_MS = 1500L
    const val MERGE_MAX_MS = 30_000L
    const val MERGE_MAX_CHARS = 400

    /** 一个人分到的说话时长占比不到这么多时，不按语言另分（防止个别句语种判错就多出一个人） */
    const val LANG_SPLIT_SHARE = 0.10

    /** 识别、分人完的一段（还没翻译） */
    data class Piece(val start: Long, val end: Long, val lang: Lang, val text: String, val speaker: Int = 0)

    fun gainFor(x: FloatArray): Float {
        if (x.size < WIN) return 1f
        val rms = ArrayList<Float>(x.size / WIN)
        var i = 0
        while (i + WIN <= x.size) {
            var s = 0.0
            for (k in i until i + WIN) s += x[k] * x[k]
            rms += sqrt(s / WIN).toFloat()
            i += WIN
        }
        rms.sort()
        val loud = rms[(rms.size * 0.9).toInt().coerceAtMost(rms.size - 1)]
        if (loud <= 1e-5f) return 1f
        return (TARGET_RMS / loud).coerceIn(1f, MAX_GAIN)
    }

    fun applyGain(x: FloatArray, g: Float) {
        if (g == 1f) return
        for (i in x.indices) x[i] = (x[i] * g).coerceIn(-1f, 1f)
    }

    /**
     * 一个录音文件的最后一段说话一直说到文件末尾（离末尾不到 0.3 秒），多半是被换文件切断的：
     * 返回它在这块声音里的起点（秒），这段不在这里识别，从这里起的声音接到下一个文件前面一起切；否则 null。
     */
    fun carryFrom(lastPieceStart: Double?, lastPieceEnd: Double?, bufferSec: Double, hasNext: Boolean): Double? =
        if (!hasNext || lastPieceStart == null || lastPieceEnd == null) null
        else if (bufferSec - lastPieceEnd < 0.3) lastPieceStart else null

    /** 这段对话里“我”说的语言：记录里我说的句子的原文语言，没有就看对方句子的译文语言，再没有用 [fallback] */
    fun myLang(s: Session, fallback: Lang): Lang =
        s.utterances.firstOrNull { it.side == Side.ME }?.srcLang
            ?: s.utterances.firstOrNull { it.side == Side.PARTNER }?.dstLang
            ?: (if (fallback == s.langA || fallback == s.langB) fallback else s.langA)

    /** 不能自动判断语种时：这段说话之后最近的记录里那句话的原文语言（记录时间是翻译完成时刻，比说话晚） */
    fun langHint(s: Session, pieceStart: Long, pieceEnd: Long): Lang? {
        val after = s.utterances.filter { it.timestamp >= pieceEnd - 500 }.minByOrNull { it.timestamp }
        val near = after ?: s.utterances.minByOrNull { kotlin.math.abs(it.timestamp - pieceStart) }
        return near?.srcLang
    }

    /**
     * 声音分出的人 + 语言 → 最终的人编号。声音只分出一个人、但两种语言都占到 [LANG_SPLIT_SHARE] 以上时（多半是一台手机离得远、
     * 声纹分不开），改成按语言分；没有声纹（[voice] 为 null）时也按语言分。返回每段的人编号（按第一次出现先后从 0 编）。
     */
    fun speakers(voice: List<Int>?, langs: List<Lang>, durs: List<Double>): List<Int> {
        val byLang: List<Int> by lazy {
            val order = LinkedHashMap<Lang, Int>()
            langs.map { order.getOrPut(it) { order.size } }
        }
        if (voice == null) return byLang
        if (voice.toSet().size == 1) {
            val total = durs.sum().coerceAtLeast(1e-9)
            val share = langs.indices.groupBy { langs[it] }.mapValues { (_, ix) -> ix.sumOf { durs[it] } / total }
            if (share.size >= 2 && share.values.count { it >= LANG_SPLIT_SHARE } >= 2) return byLang
        }
        return voice
    }

    /**
     * 给每个人起名：主要说“我”的语言、说得最多的那个人是“我”；其余只有一个人时叫“对方”，多个人时叫“说话人 1、2…”（按出场先后）。
     * 没有人主要说我的语言（比如旁听时自己没说话）：只有一个人叫“对方”，多个人都按编号。
     */
    fun name(labels: List<Int>, langs: List<Lang>, durs: List<Double>, myLang: Lang): List<RefinedSpeaker> {
        val ids = labels.distinct()
        val main = ids.associateWith { id ->
            labels.indices.filter { labels[it] == id }.groupBy { langs[it] }
                .maxByOrNull { (_, ix) -> ix.sumOf { durs[it] } }!!.key
        }
        val talk = ids.associateWith { id -> labels.indices.filter { labels[it] == id }.sumOf { durs[it] } }
        val me = ids.filter { main[it] == myLang }.maxByOrNull { talk[it]!! }
        val others = ids.filter { it != me }
        return ids.map { id ->
            when {
                id == me -> RefinedSpeaker(id, RefinedSpeaker.Role.ME)
                others.size == 1 -> RefinedSpeaker(id, RefinedSpeaker.Role.OTHER)
                else -> RefinedSpeaker(id, RefinedSpeaker.Role.NUMBERED, others.indexOf(id) + 1)
            }
        }
    }

    /** 同一个人、同一种语言、停顿不超过 [MERGE_GAP_MS] 的相邻几段并成一行（并完不超过 30 秒、400 字） */
    fun merge(pieces: List<Piece>): List<Piece> {
        val out = ArrayList<Piece>()
        for (p in pieces.filter { it.text.isNotBlank() }) {
            val last = out.lastOrNull()
            if (last != null && last.speaker == p.speaker && last.lang == p.lang && p.start - last.end <= MERGE_GAP_MS &&
                p.end - last.start <= MERGE_MAX_MS && last.text.length + p.text.length <= MERGE_MAX_CHARS
            ) {
                out[out.size - 1] = last.copy(end = p.end, text = join(last.text, p.text, p.lang))
            } else {
                out += p.copy(text = p.text.trim())
            }
        }
        return out
    }

    /** 两段原文接起来：中日泰老挝不加空格，其他加空格 */
    fun join(a: String, b: String, lang: Lang): String {
        val x = a.trim(); val y = b.trim()
        if (x.isEmpty()) return y
        if (y.isEmpty()) return x
        return if (lang == Lang.ZH || lang == Lang.JA || lang == Lang.TH || lang == Lang.LO) x + y else "$x $y"
    }

    /** 一行翻成哪种语言：两种语言里的另一种 */
    fun target(lang: Lang, a: Lang, b: Lang): Lang = if (lang == a) b else a

    /** 秒数写成 分:秒 或 时:分:秒 */
    fun clock(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        val h = t / 3600; val m = t / 60 % 60; val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, s) else "%02d:%02d".format(java.util.Locale.ROOT, m, s)
    }

    /** 导出成文字：[name] 给出每个人显示的名字（界面语言由调用方决定） */
    fun export(title: String, head: String, r: RefinedRecord, name: (RefinedSpeaker) -> String, failed: String): String = buildString {
        append(title).append('\n')
        if (head.isNotBlank()) append(head).append('\n')
        append('\n')
        val t0 = r.lines.firstOrNull()?.start ?: 0L
        for (l in r.lines) {
            val who = r.speaker(l.speaker)?.let(name).orEmpty()
            append('[').append(clock(l.start - t0)).append("] ").append(who).append("：").append(l.source).append('\n')
            val tr = if (l.failed) failed else l.translation
            if (tr.isNotBlank()) append("    ").append(tr).append('\n')
            append('\n')
        }
    }.trimEnd() + "\n"

    /** 表格（CSV，Excel 可打开）：开始、结束（从录音开头算）、说话人、语言、原文、译文；带 BOM 让 Excel 认出 UTF-8 */
    fun toCsv(r: RefinedRecord, name: (RefinedSpeaker) -> String, header: List<String>, failed: String): String = buildString {
        append('\uFEFF')
        append(header.joinToString(",") { HistoryExport.csv(it) }).append("\r\n")
        val t0 = r.lines.firstOrNull()?.start ?: 0L
        for (l in r.lines) {
            val who = r.speaker(l.speaker)?.let(name).orEmpty()
            append(listOf(clock(l.start - t0), clock(l.end - t0), who, l.lang.label, l.source, if (l.failed) failed else l.translation)
                .joinToString(",") { HistoryExport.csv(it) }).append("\r\n")
        }
    }

    /** 字幕（SRT）：用每行真实的起止时间（从录音开头算），译文在上、原文在下，配对话录音用 */
    fun toSrt(r: RefinedRecord): String = buildString {
        val t0 = r.lines.firstOrNull()?.start ?: 0L
        var n = 0
        for (l in r.lines) {
            val a = (l.start - t0).coerceAtLeast(0)
            val b = (l.end - t0).coerceAtLeast(a + 800)
            append(++n).append('\n').append(HistoryExport.srtTime(a)).append(" --> ").append(HistoryExport.srtTime(b)).append('\n')
            if (!l.failed && l.translation.isNotBlank()) append(l.translation.trim()).append('\n')
            append(l.source.trim()).append("\n\n")
        }
    }
}
