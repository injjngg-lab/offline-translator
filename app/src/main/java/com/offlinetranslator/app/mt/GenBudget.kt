package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs

/**
 * 每一小段译文最多生成多少个词元。
 *
 * 一般按“原文字数 × 3”给就够（译文词元数和原文字数差不多）。例外：中/日/韩（一个字一个意思、字数少）译成老挝语、印地语——
 * 这两种文字在混元词表里按字节切，一个字母 2–3 个词元，同样意思的译文词元数是中文字数的 5–7 倍（见 translator_core.h 的说明）。
 * 以前也按 × 3 给，15 个字以上的中文句子译成老挝语会说到一半被截断，而且照常显示、朗读，用户看不出来（全面审查 12-24 查出）。
 * 上限仍是 400：再大提示词 + 生成量会超过模型的 1024 上下文。
 */
object GenBudget {
    private val DENSE_SOURCES = setOf(Lang.ZH, Lang.JA, Lang.KO)
    private val BYTE_SPLIT_TARGETS = setOf(Lang.LO, Lang.HI)
    /** 老挝、印地，加上语言模块自己声明切得碎的（孟加拉、乌尔都，LangModule.hyFragmentedScript） */
    private fun fragmented(to: Lang) = to in BYTE_SPLIT_TARGETS || Langs.of(to).hyFragmentedScript

    /** 中/日/韩译成老挝文、印地文时每块最多这么多字：× 8 正好不超过 400 */
    private const val BYTE_SPLIT_CHUNK = 50
    /** 韩语在 [SpeechSegmenter] 里按 3 个字母算 1：传 50 实际是 150 个字母、照样顶到上限（12-25 复查）。16 → 最多 48 个字母 */
    private const val BYTE_SPLIT_CHUNK_KO = 16

    /**
     * 长段切成要分别翻译的几块。一般照 [SpeechSegmenter.chunks]（100 字以内整段翻）；中/日/韩译成老挝文、印地文又由混元翻时
     * （高质量档 7B，或老挝语专用模型没下载），50 多个字就会顶到 400 的上限、后半句丢掉（R96）→ 切到 50 字以内。
     * 老挝语专用模型（[viaMilmmt]）按词切老挝文，词元少得多，不用切短。
     */
    fun pieces(text: String, from: Lang, to: Lang, viaMilmmt: Boolean): List<String> =
        if (!viaMilmmt && from in DENSE_SOURCES && fragmented(to))
            (if (from == Lang.KO) BYTE_SPLIT_CHUNK_KO else BYTE_SPLIT_CHUNK).let { SpeechSegmenter.chunks(text, from.code, longMax = it, chunkMax = it) }
        else SpeechSegmenter.chunks(text, from.code)

    fun maxTokens(piece: String, from: Lang, to: Lang): Int =
        if (from in DENSE_SOURCES && fragmented(to)) (piece.length * 8).coerceIn(96, 400)
        else (piece.length * 3).coerceIn(64, 400)
}
