package com.offlinetranslator.app.core

import com.offlinetranslator.app.mt.SpeechSegmenter

/**
 * 同一个人连着说的一轮话（屏幕上一个气泡）：前面“已定稿”的部分 + 后面“未定稿”的部分（纯逻辑，单元测试覆盖）。
 *
 * D-015（用户 12-19：“说话时间长的时候能通过先翻译显示一部分译文和原文很好，但很容易失去前文的内容导致显示的识别和翻译不准确”）：
 * 原来一句话被停顿切成几段时，每段录音**单独**识别，只在文字上接起来；并起来超过 160 字就另起气泡、前文不再带。现在：
 * - 未定稿那几段的录音留着，新的一段来了**连同前面几段一起重新识别**（识别模型听得到前文，句中被停顿切开的词、半句能连起来）；
 * - 未定稿的录音拼起来超过 [MAX_OPEN_SECONDS] 秒，就把它“定稿”：原文、译文不再变，后面只重识别、重译新来的部分，
 *   定稿部分的原文结尾作为“上文”带给翻译（[contextLine]），译文也不会因为越并越长而越来越慢；
 * - 屏幕上始终是：定稿原文 + 未定稿原文 / 定稿译文 + 未定稿译文，同一个气泡。
 * 实测（tests/speech_e2e/longform_bench.py，App 同款切段，真人长段对话 + 长播报）见 docs/acceptance/delivery-log.md D-015。
 */
class TurnWindow(val from: Lang, val to: Lang, private val maxOpenSamples: Int = DEFAULT_MAX_OPEN_SAMPLES) {
    companion object {
        /** 未定稿部分最多多少秒录音（再长就把前面定稿）。实测 10/20/30 秒：英语真人对话 10 秒起就有同样的收益，日语 20 秒比 10 秒好 */
        const val MAX_OPEN_SECONDS = 20
        const val SAMPLE_RATE = 16000
        const val DEFAULT_MAX_OPEN_SAMPLES = MAX_OPEN_SECONDS * SAMPLE_RATE
        /** 一起重新识别时，段与段之间垫多少静音（采样）：0.2 秒 */
        const val GAP_SAMPLES = SAMPLE_RATE / 5
        /** 定稿部分带给翻译的“上文”最多多少个字（英文等按 3 个字母算 1），只留结尾 */
        const val CONTEXT_UNITS = 60

        /** 两段译文接起来：中日泰文直接接，其他语言空一格 */
        fun joinTranslation(a: String, b: String, to: Lang): String {
            val x = a.trim()
            val y = b.trim()
            if (x.isEmpty()) return y
            if (y.isEmpty()) return x
            return if (to == Lang.ZH || to == Lang.JA || to == Lang.TH) x + y else "$x $y"
        }

        /** 只留结尾 [units] 个字（中日泰按字，其他按词） */
        fun tail(s: String, lang: Lang, units: Int = CONTEXT_UNITS): String {
            val t = s.trim()
            if (SpeechSegmenter.units(t, lang.code) <= units) return t
            return if (lang == Lang.ZH || lang == Lang.JA || lang == Lang.TH) t.takeLast(units)
            else t.split(Regex("\\s+")).takeLast(units).joinToString(" ")
        }
    }

    private val open = ArrayList<FloatArray>()

    var committedSource = ""
        private set
    var committedTranslation = ""
        private set
    /** 未定稿部分最近一次的识别结果、译文 */
    var openSource = ""
    var openTranslation = ""

    /** 未定稿的录音有几段（提前识别用它核对“前面几段”有没有变） */
    val openCount: Int get() = open.size

    /** 未定稿的录音（不含段间静音）一共多少采样 */
    val openSamples: Int get() = open.sumOf { it.size }

    /** 再来一段 [n] 个采样的录音时，要不要先把未定稿部分定稿 */
    fun wouldCommit(n: Int): Boolean =
        open.isNotEmpty() && openSamples + GAP_SAMPLES * open.size + n > maxOpenSamples

    /**
     * 新的一段录音并进这一轮。需要时先把未定稿部分定稿（返回 true）。之后由调用方用 [windowAudio] 重新识别、写 [openSource]。
     */
    fun admit(samples: FloatArray): Boolean {
        val c = wouldCommit(samples.size)
        if (c) commit()
        open.add(samples)
        return c
    }

    /** 把未定稿部分定稿：原文、译文接到定稿部分后面，录音丢掉 */
    fun commit() {
        committedSource = SpeechHold.join(committedSource, openSource, from)
        committedTranslation = joinTranslation(committedTranslation, openTranslation, to)
        open.clear()
        openSource = ""
        openTranslation = ""
    }

    /** 未定稿的几段录音拼成一段（段间垫 0.2 秒静音），整体重新识别用 */
    fun windowAudio(): FloatArray = concat(open)

    /**
     * 提前识别用：如果现在再来 [samples] 这一段，要一起识别的录音是哪些（不改动本对象）。
     * 会触发定稿时只有这一段本身。
     */
    fun peekWindow(samples: FloatArray): FloatArray =
        if (open.isEmpty() || wouldCommit(samples.size)) samples else concat(open + listOf(samples))

    /** 整句原文：定稿 + 未定稿 */
    fun source(open: String = openSource): String = SpeechHold.join(committedSource, open, from)

    /** 整句译文：定稿 + 未定稿（[open] 是未定稿部分当前的译文，翻译中途是半截） */
    fun translation(open: String = openTranslation): String = joinTranslation(committedTranslation, open, to)

    /** 带给翻译的上文：定稿原文的结尾；还没有定稿部分时为 null */
    fun contextLine(): String? = committedSource.takeIf { it.isNotBlank() }?.let { tail(it, from) }

    private fun concat(parts: List<FloatArray>): FloatArray {
        if (parts.size == 1) return parts[0]
        val out = FloatArray(parts.sumOf { it.size } + GAP_SAMPLES * (parts.size - 1))
        var o = 0
        parts.forEachIndexed { i, p ->
            if (i > 0) o += GAP_SAMPLES
            p.copyInto(out, o)
            o += p.size
        }
        return out
    }
}
