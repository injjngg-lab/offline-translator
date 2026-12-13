package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang

/**
 * 成人语境：一句话本身有明确的成人说法，或最近几句（双方都算）出现过，就认为对话处在亲密/成人场景。
 * 这时翻译会：
 * - 启用词表里只在成人语境才可靠的说法（爸爸→daddy、套→condom、好深、张嘴……，见 TermGlossary）；
 * - 在提示词前加语气引导，让模型按母语者床上的真实口语翻，不逐字直译、不委婉化。
 * 普通对话不受影响。设置里可改成“始终按亲密对话翻译”。
 */
object AdultContext {
    /** 最近多少句里出现过就算 */
    const val WINDOW_TURNS = 6
    /** 多久没再出现成人说法就退出 */
    const val WINDOW_MS = 20 * 60 * 1000L

    @Volatile var always: Boolean = false

    private val recent = ArrayDeque<Pair<Long, Boolean>>()
    private var lastKey: String? = null

    /** 记录这句话并返回翻译它时是否处在成人语境。同一句重复调用（重试、流式）只记一次。 */
    @Synchronized
    fun observe(text: String, from: Lang, now: Long = System.currentTimeMillis()): Boolean {
        val own = TermGlossary.current?.isAdult(text, from) ?: false
        val key = from.code + "\u0000" + text
        if (key != lastKey) {
            lastKey = key
            recent.addLast(now to own)
            while (recent.size > WINDOW_TURNS) recent.removeFirst()
        }
        return always || own || recent.any { (t, adult) -> adult && now - t <= WINDOW_MS }
    }

    /** 不登记，只看：如果现在说出这句话，是否处在成人语境（识别结果纠错用，这时还没到翻译那一步） */
    @Synchronized
    fun peek(text: String, from: Lang, now: Long = System.currentTimeMillis()): Boolean =
        always || (TermGlossary.current?.isAdult(text, from) ?: false) || recent.any { (t, adult) -> adult && now - t <= WINDOW_MS }

    @Synchronized
    fun reset() {
        recent.clear()
        lastKey = null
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
