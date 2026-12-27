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

    /** 多行文字逐行加引用符号 */
    private fun quote(s: String): String = s.lines().joinToString("\n") { "> $it" }

    private const val MD_SPECIAL = "\\`*_[]#<>|"
}
