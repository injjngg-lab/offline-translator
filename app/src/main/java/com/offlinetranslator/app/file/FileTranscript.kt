package com.offlinetranslator.app.file

import com.offlinetranslator.app.core.Lang

/** F6 文件翻译的一段：起止时间（秒）、说的语言、原文、译文 */
data class FileLine(
    val start: Double,
    val end: Double,
    val lang: Lang,
    val source: String,
    val translation: String = "",
    val failed: Boolean = false,
)

/**
 * R60 文件翻译带上下文（纯计算，单元测试直接测）。用户 12-21：这功能更注重准确、上下文理解；“做成两个选项好了”——
 * 准确（高质量识别 + 混元带上文）/ 快速（当前档位的快模型）。两种都把前面已翻好的几句当上文传给翻译。
 */
object FilePlan {
    /** 翻一句时带前面几句当上文（和对话的 CONTEXT_TURNS 一样多；J7 实测 4 句不比 2 句好） */
    const val CONTEXT_LINES = 2

    /** 前面已翻好的句子里最近 [CONTEXT_LINES] 句，当上文 */
    fun history(before: List<FileLine>): List<com.offlinetranslator.app.mt.Turn> =
        before.filter { it.source.isNotBlank() && !it.failed }.takeLast(CONTEXT_LINES)
            .map { com.offlinetranslator.app.mt.Turn(it.lang, it.source, it.translation) }

    /** 秒数写成 分:秒 或 时:分:秒 */
    fun clock(sec: Long): String = FileExport.clock(sec.toDouble(), false)
}

/** 导出：双语文字、SRT 字幕（纯计算，单元测试直接测） */
object FileExport {
    fun clock(sec: Double, srt: Boolean): String {
        val ms = (sec * 1000).toLong().coerceAtLeast(0)
        val h = ms / 3_600_000; val m = ms / 60_000 % 60; val s = ms / 1000 % 60; val f = ms % 1000
        return if (srt) "%02d:%02d:%02d,%03d".format(java.util.Locale.ROOT, h, m, s, f)
        else if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, s) else "%02d:%02d".format(java.util.Locale.ROOT, m, s)
    }

    /** 双语文字：每段 [时间] 原文 / 译文 */
    fun text(title: String, lines: List<FileLine>): String = buildString {
        append(title).append("\n\n")
        lines.filter { it.source.isNotBlank() }.forEach {
            append('[').append(clock(it.start, false)).append("] ").append(it.source).append('\n')
            if (it.translation.isNotBlank()) append("    ").append(it.translation).append('\n')
            append('\n')
        }
    }.trimEnd() + "\n"

    /** SRT 字幕：[bilingual] 为 true 时译文在上、原文在下 */
    fun srt(lines: List<FileLine>, bilingual: Boolean): String = buildString {
        var n = 0
        lines.filter { it.source.isNotBlank() }.forEach {
            n++
            append(n).append('\n')
            append(clock(it.start, true)).append(" --> ").append(clock(maxOf(it.end, it.start + 0.5), true)).append('\n')
            val tr = it.translation.ifBlank { it.source }
            append(tr).append('\n')
            if (bilingual && it.translation.isNotBlank()) append(it.source).append('\n')
            append('\n')
        }
    }
}
