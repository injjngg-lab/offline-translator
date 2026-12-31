package com.offlinetranslator.app.history

import com.offlinetranslator.app.core.Paragraphs
import com.offlinetranslator.app.i18n.tr
import java.time.ZoneId

/** 把一段会话导出成可分享的文字（纯函数，不依赖安卓）。 */
object HistoryExport {

    /** 会话标题：自定义标题，否则“中文 ⇄ 英语 对话” */
    fun titleOf(session: Session): String =
        session.title ?: tr("{0} ⇄ {1} 对话", session.langA.label, session.langB.label)

    /**
     * 纯文本，适合微信、短信等：
     * ```
     * 中文 ⇄ 英语 对话
     * 2026-12-12 14:30 · 共 2 句
     *
     * [14:30] 我（中文）
     * 你好
     * → Hello
     * ```
     */
    fun toPlainText(session: Session, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        append(titleOf(session)).append('\n')
        append(HistoryFormat.dateTime(session.startedAt, zone)).append(tr(" · 共 ")).append(session.utterances.size).append(tr(" 句\n"))
        session.utterances.forEach { u ->
            append('\n')
            append('[').append(HistoryFormat.time(u.timestamp, zone)).append("] ")
            append(HistoryFormat.sideLabel(u.side)).append('（').append(u.srcLang.label).append("）\n")
            // 长段话一小段原文跟着一小段译文（R69）
            Paragraphs.fromLines(u.srcText, u.dstText).forEachIndexed { i, p ->
                if (i > 0) append('\n')
                append(p.source).append('\n')
                append("→ ").append(p.translation).append('\n')
            }
        }
        append(tr("\n— 来自离线翻译"))
    }

    /**
     * Markdown，适合笔记类应用：
     * ```
     * # 中文 ⇄ 英语 对话
     *
     * 2026-12-12 14:30 · 共 2 句
     *
     * **14:30 · 我**（中文 → 英语）
     *
     * 你好
     *
     * > Hello
     * ```
     */
    fun toMarkdown(session: Session, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        append("# ").append(escapeMd(titleOf(session))).append("\n\n")
        append(HistoryFormat.dateTime(session.startedAt, zone)).append(tr(" · 共 ")).append(session.utterances.size).append(tr(" 句\n"))
        session.utterances.forEach { u ->
            append('\n')
            append("**").append(HistoryFormat.time(u.timestamp, zone)).append(" · ").append(HistoryFormat.sideLabel(u.side))
            if (u.favorite) append(" ★")
            append("**（").append(u.srcLang.label).append(" → ").append(u.dstLang.label).append("）\n\n")
            Paragraphs.fromLines(u.srcText, u.dstText).forEachIndexed { i, p ->
                if (i > 0) append('\n')
                append(escapeMd(p.source)).append("\n\n")
                append(quote(escapeMd(p.translation))).append('\n')
            }
        }
    }

    /** 转义会被误当成 Markdown 语法的字符 */
    internal fun escapeMd(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (c in s) {
            if (c in MD_SPECIAL) sb.append('\\')
            sb.append(c)
        }
        return sb.toString()
    }

    /**
     * 会议记录（12-31 第 14 条，旁听/开会时用）：同一个人连着说的几句并成一段，段首写时间段和说话人；
     * [withSource] = 带原文（默认只要译文，读起来像一篇整理好的记录）。
     * ```
     * 14:30–14:32 对方（英语）
     * 我们下周一开会……
     * ```
     */
    fun toMinutes(session: Session, withSource: Boolean = false, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        append(titleOf(session)).append('\n')
        append(HistoryFormat.dateTime(session.startedAt, zone)).append(tr(" · 共 ")).append(session.utterances.size).append(tr(" 句\n"))
        for (g in speakerRuns(session.utterances)) {
            val first = g.first()
            append('\n').append(HistoryFormat.timeRange(first.timestamp, g.last().timestamp, zone)).append(' ')
            append(HistoryFormat.sideLabel(first.side)).append('（').append(first.srcLang.label).append("）\n")
            if (withSource) append(g.joinToString(" ") { it.srcText.trim() }).append('\n')
            append(g.joinToString(if (first.dstLang.code in NO_SPACE) "" else " ") { it.dstText.trim() }).append('\n')
        }
    }

    /** 同一说话人、相隔不到 [RUN_GAP_MS] 的连续几句归一段 */
    internal fun speakerRuns(us: List<Utterance>): List<List<Utterance>> {
        val out = ArrayList<MutableList<Utterance>>()
        for (u in us) {
            val cur = out.lastOrNull()
            if (cur != null && cur.last().side == u.side && cur.last().srcLang == u.srcLang && u.timestamp - cur.last().timestamp < RUN_GAP_MS) cur.add(u)
            else out.add(mutableListOf(u))
        }
        return out
    }
    private const val RUN_GAP_MS = 2 * 60_000L
    private val NO_SPACE = setOf("zh", "ja", "th", "lo")

    /** 表格（CSV，Excel/WPS 能直接打开）：时间、说话人、原文语言、原文、译文语言、译文。开头带 BOM，Excel 才认得中文 */
    fun toCsv(session: Session, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        append('\uFEFF')
        append(listOf(tr("时间"), tr("说话人"), tr("原文语言"), tr("原文"), tr("译文语言"), tr("译文")).joinToString(",") { csv(it) }).append("\r\n")
        for (u in session.utterances) {
            append(listOf(HistoryFormat.dateTime(u.timestamp, zone), HistoryFormat.sideLabel(u.side), u.srcLang.label, u.srcText,
                u.dstLang.label, u.dstText).joinToString(",") { csv(it) }).append("\r\n")
        }
    }

    internal fun csv(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /**
     * 字幕（SRT）：按每句的时间排，一句显示到下一句开始（最长 [SRT_MAX_MS]，最短 [SRT_MIN_MS]）；两行：译文在上、原文在下。
     * 时间从这段对话开始算，配对话录音或录屏用。
     */
    fun toSrt(session: Session): String = buildString {
        val us = session.utterances
        val t0 = us.firstOrNull()?.timestamp ?: return@buildString
        us.forEachIndexed { i, u ->
            val start = u.timestamp - t0
            val next = us.getOrNull(i + 1)?.timestamp?.minus(t0)
            val end = (next ?: (start + SRT_MAX_MS)).coerceIn(start + SRT_MIN_MS, start + SRT_MAX_MS)
            append(i + 1).append('\n').append(srtTime(start)).append(" --> ").append(srtTime(end)).append('\n')
            append(u.dstText.trim().replace('\n', ' ')).append('\n')
            if (u.srcText.isNotBlank()) append(u.srcText.trim().replace('\n', ' ')).append('\n')
            append('\n')
        }
    }
    private const val SRT_MAX_MS = 7_000L
    private const val SRT_MIN_MS = 1_200L

    internal fun srtTime(ms: Long): String {
        val h = ms / 3_600_000; val m = ms / 60_000 % 60; val s = ms / 1000 % 60; val f = ms % 1000
        return "%02d:%02d:%02d,%03d".format(h, m, s, f)
    }

    /** 多行文字逐行加引用符号 */
    private fun quote(s: String): String = s.lines().joinToString("\n") { "> $it" }

    private const val MD_SPECIAL = "\\`*_[]#<>|"
}
