package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang

/**
 * 快速小模型（VoxNexus）带前文（D-002N，用户 12-25“整句意思没错是最重要的”“符合语境”）。
 *
 * 这个模型没有“参考上文”的提示词，所以把前两句和本句用 ◆ 隔开当一篇给它看（[source] + 本句），
 * 前两句的译文早就有了，直接当译文开头喂给解码器（[target]），它只接着译本句：不用重译前文，也不用再从一整篇里切回本句。
 * 盲评 316 句：整句意思对 +10.6 点；前文不相干时会带偏（−6 点），所以只带刚说过的（[Turn.fresh]）。
 * 与 tests/mt_big/run_eval.py 的 vnx_context 一致。
 */
class VnxContext(val source: String, val target: String, val pairs: List<Pair<String, String>> = emptyList()) {
    companion object {
        const val MARK = "◆"
        /** 带着前文翻了几句（诊断包看） */
        @Volatile var used = 0
        /** 默认带几句（设置 → 翻译时参考前文，[com.offlinetranslator.app.core.Settings.contextTurns]） */
        const val TURNS = 2
        /** 前文一句超过这么多字就不带（英文等按 3 个字母算 1）：只截一半的话原文和译文对不上 */
        const val MAX_UNITS = 40

        /** [history] 里最近 [turns] 句能当前文的，从近往远数，碰到不能带的就停；一句都没有返回 null */
        fun of(history: List<Turn>, from: Lang, turns: Int = TURNS, isAdult: (Turn) -> Boolean = ::adult): VnxContext? {
            if (turns <= 0) return null
            val pairs = history.takeLast(turns).asReversed().takeWhile { t ->
                t.fresh && t.source.isNotBlank() && t.translation.isNotBlank() && !t.translation.startsWith("（") &&
                    MARK !in t.source && MARK !in t.translation &&
                    SpeechSegmenter.units(t.source, t.from.code) <= MAX_UNITS && !isAdult(t)
            }.asReversed().map { t ->
                // 对方说的那句：用它的译文当“原文”、他说的原话当“译文”
                val (s, o) = if (t.from == from) t.source to t.translation else t.translation to t.source
                line(s) to line(o)
            }
            if (pairs.isEmpty()) return null
            return VnxContext(pairs.joinToString("") { it.first + " $MARK " }, pairs.joinToString(" ") { it.second + " $MARK" }, pairs)
        }

        /** 只留本句：模型译完本句又接着写分隔符的，后面的不要 */
        fun own(out: String): String = out.substringBefore(MARK).trim()

        private fun line(s: String) = s.trim().replace(Regex("\\s+"), " ")

        /** 普通句不带成人说法的前文（同 [OfflineTranslator.contextLines]） */
        private fun adult(t: Turn): Boolean = TermGlossary.current?.isAdult(t.source, t.from) == true
    }
}
