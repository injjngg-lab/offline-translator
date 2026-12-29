package com.offlinetranslator.app.asr

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.LiveCaption

/**
 * 边说边出时，刚说出口的字（离录音结尾不到 [seconds]）先不上屏，下一拍再看（D-013D）。
 *
 * 屏幕上的字边说边改，大头是最后一两个字：声音只录到一半，识别先猜一个（“看过”→“看周星驰”），半秒后听全了又改。
 * 真人录音每半秒重认一遍回放：离结尾越近越容易被改（0.1～0.2 秒内两成，0.5 秒外不到 2%）。
 * 说话停下来时结尾是静音，离得远了，最后一个字照常显示。数字见交付记录 D-013D。
 */
object FreshTail {
    /**
     * 离结尾多近算太新，按语言定：都只让每个字平均晚出约 0.2 秒。英、日的模型说到一半就抢着出字，0.2 秒就够；
     * 普通话、越南语出字本来就晚一点，0.2 秒挡不住几个，用 0.3 秒。没量过的语言先用 0.2 秒。
     */
    fun seconds(lang: Lang): Float = if (lang == Lang.ZH || lang == Lang.VI) 0.3f else 0.2f

    /** 末尾有几个字（按字算的语言）/词还太新。[end] = 送去识别的录音多长（秒）；没有时刻的模型返回 0（照旧全显示） */
    fun count(tokens: Array<String>, times: FloatArray, end: Float, lang: Lang): Int {
        if (tokens.isEmpty() || times.size != tokens.size) return 0
        var keep = tokens.indices.firstOrNull { times[it] >= end - seconds(lang) } ?: return 0
        // 按词算的语言：词的后半截还太新，整个词都先不显示
        if (lang.code !in LiveCaption.CHAR_LANGS) while (keep > 0 && tokens[keep].firstOrNull() !in WORD_START) keep--
        return units(tokens.asList(), lang) - units(tokens.asList().subList(0, keep), lang)
    }

    /**
     * 连同前面一截声音一起听的（D-014D）：只留 [from] 秒以后的字。切口上的词按它从哪开始算，开头在前面的归上一段，后半截也不留；
     * 切口落在静音正中，时刻一格 0.04 秒，放宽一格。
     */
    fun after(tokens: Array<String>, times: FloatArray, from: Float, lang: Lang): String {
        if (times.size != tokens.size) return ""
        var i = tokens.indices.firstOrNull { times[it] >= from - 0.04f } ?: return ""
        if (lang.code !in LiveCaption.CHAR_LANGS) while (i > 0 && i < tokens.size && tokens[i].firstOrNull() !in WORD_START) i++
        return tokens.asList().subList(i, tokens.size).joinToString("").replace('▁', ' ').trim()
    }

    private fun units(tokens: List<String>, lang: Lang): Int =
        LiveCaption.tokens(tokens.joinToString("").replace('▁', ' ').trim(), lang.code).count { LiveCaption.key(it).isNotEmpty() }

    private val WORD_START = setOf(' ', '▁')
}
