package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang

/**
 * 成人语境：一句话本身有明确的成人说法，或紧接在这样的话后面、看上去仍是同一场亲密对话，才按成人场景翻译。
 * 这时翻译会：
 * - 启用词表里只在成人语境才可靠的说法（爸爸→daddy、套→condom、好深、张嘴……，见 TermGlossary）；
 * - 在提示词前加语气引导，让模型按母语者床上的真实口语翻，不逐字直译、不委婉化。
 *
 * 普通对话绝不能被带偏（真机上出过：成人对话后念机场广播，被翻成“20岁及以上的情侣们”）。所以“跟着前文算”有严格条件：
 * - 这句有只在成人语境才算数的说法（@ / ~）：最近 [WINDOW_TURNS] 句、[WINDOW_MS] 内出现过明确成人说法才算；
 *   长句（超过 [LONG_UNITS] 个字）要有两处这样的说法才算，免得一大段普通话里碰巧一个多义词就被带进去；
 * - 这句什么成人说法都没有：只有短句、紧跟在成人的话后面（[HOT_MS] 内、连续不超过 [HOT_TURNS] 句）才算；
 * - 这句什么成人说法都没有而且是长句：说明话题已经换了，不算，并且立刻退出成人语境；
 * - 一大段话（超过 [PASSAGE_UNITS] 个字，手动结束录音时常见）自己没有明确成人说法：不跟着前文算。
 *   真机 12-14：一整段约会闲聊里有 come over、flirting 两个多义说法，被带进成人语境，“Good, sit.”翻成“乖孩子”；
 * - 换了语言对、清空对话也退出（[reset]）。
 * 设置里可改成“始终按亲密对话翻译”。
 */
object AdultContext {
    /** 最近多少句里出现过明确成人说法，才让只在成人语境算数的说法生效 */
    const val WINDOW_TURNS = 6
    /** 多久没再出现成人说法就退出 */
    const val WINDOW_MS = 20 * 60 * 1000L
    /** 没有任何成人说法的短句：离上一句成人的话不超过这么久才跟着算 */
    const val HOT_MS = 2 * 60 * 1000L
    /** 没有任何成人说法的短句：最多连续这么多句跟着算 */
    const val HOT_TURNS = 3
    /** 超过这么多字（英/越/韩按 3 个字母算 1）算长句，和分句翻译“整句不拆”的门槛一致 */
    const val LONG_UNITS = SpeechSegmenter.WHOLE_MAX
    /** 超过这么多字算一大段话：只看自己有没有明确成人说法 */
    const val PASSAGE_UNITS = 80

    @Volatile var always: Boolean = false

    private val recent = ArrayDeque<Pair<Long, Boolean>>()
    private var lastKey: String? = null
    private var lastResult = false
    /** 上一句按成人语境处理、且自己带成人说法的话是什么时候 */
    private var hotAt = Long.MIN_VALUE
    /** 那之后连续来了几句没有任何成人说法的话 */
    private var neutralStreak = 0

    private fun windowActive(now: Long) = recent.any { (t, adult) -> adult && now - t <= WINDOW_MS }

    /** 记录这句话并返回翻译它时是否处在成人语境。同一句重复调用（重试、流式）只记一次。 */
    @Synchronized
    fun observe(text: String, from: Lang, now: Long = System.currentTimeMillis()): Boolean {
        val key = from.code + "\u0000" + text
        if (key == lastKey) return always || lastResult
        lastKey = key
        val glossary = TermGlossary.current
        val own = glossary?.isAdult(text, from) ?: false
        val active = windowActive(now)
        val units = SpeechSegmenter.units(text, from.code)
        val long = units > LONG_UNITS
        val hits = if (own || !active) 0 else glossary?.contextHits(text, from) ?: 0
        val result = when {
            own -> true
            !active -> false
            units > PASSAGE_UNITS && hits > 0 -> false
            hits >= (if (long) 2 else 1) -> true
            hits > 0 -> false
            long -> {
                // 一长段话里一个成人说法都没有：话题换了，退出成人语境
                recent.clear()
                hotAt = Long.MIN_VALUE
                false
            }
            else -> neutralStreak < HOT_TURNS && hotAt != Long.MIN_VALUE && now - hotAt <= HOT_MS
        }
        if (own || (result && hits > 0)) {
            hotAt = now
            neutralStreak = 0
        } else {
            neutralStreak++
        }
        recent.addLast(now to own)
        while (recent.size > WINDOW_TURNS) recent.removeFirst()
        lastResult = result
        return always || result
    }

    /** 不登记，只看：现在是否还在一场成人对话里（识别结果纠错用，这时还没到翻译那一步） */
    @Synchronized
    fun peek(text: String, from: Lang, now: Long = System.currentTimeMillis()): Boolean =
        always || (TermGlossary.current?.isAdult(text, from) ?: false) || windowActive(now)

    @Synchronized
    fun reset() {
        recent.clear()
        lastKey = null
        lastResult = false
        hotAt = Long.MIN_VALUE
        neutralStreak = 0
    }

    /** 语气引导（必须与 tests/adult_dialogue/prompts.py 的 style_prefix 一致） */
    fun stylePrefix(from: Lang, to: Lang): String =
        if (from == Lang.ZH || to == Lang.ZH) {
            "这是成年情侣之间私密的情色对话。请像${to.chineseName}母语者在床上那样，用自然、地道的口语和俚语翻译，" +
                "保留原文的粗俗程度和语气，称呼译成对应的亲密称呼，不要逐字直译。\n"
        } else {
            "This is a private, explicit conversation between consenting adult lovers. Translate it the way a native " +
                "${to.englishName} speaker would actually say it in bed: natural spoken slang, same vulgarity and tone, " +
                "pet names as pet names, never word-for-word.\n"
        }
}
