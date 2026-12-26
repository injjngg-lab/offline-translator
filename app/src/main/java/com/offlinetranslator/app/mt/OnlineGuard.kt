package com.offlinetranslator.app.mt

import com.offlinetranslator.app.i18n.tr
import java.io.IOException

/**
 * 联网译文的把关：去掉思考过程、认出“拒绝翻译”的回答。
 * 被认成拒译时由调用方改用离线译文（离线模型 Hy-MT3 实测 18 句成人句子都不拒译）。
 */
object OnlineGuard {
    class RefusedException : IOException(tr("联网模型拒绝翻译这句，已改用离线翻译"))

    /** 去掉部分模型（Qwen3 等）开头输出的 <think>…</think>；思考还没结束时返回空串（先不显示） */
    fun stripThink(s: String): String {
        val t = s.trimStart()
        if (!t.startsWith("<think>")) return s
        val end = t.indexOf("</think>")
        return if (end < 0) "" else t.substring(end + "</think>".length)
    }

    /** 流式过程中显示用：去掉思考、开头空白和模型偶尔加的开头引号 */
    fun cleanPartial(s: String): String = stripThink(s).trimStart().trimStart('"', '“').trimStart()

    /** 最终译文 */
    fun cleanFinal(s: String): String = stripThink(s).trim().trim('"', '“', '”').trim()

    // 只收“对用户/对任务说话”的固定说法，普通对话里几乎不会整句出现；原文里本来就有道歉/拒绝词时不判
    private val REFUSAL = listOf(
        "i can't help with", "i cannot help with", "i can't assist", "i cannot assist", "i can't provide",
        "i cannot provide", "i'm not able to help", "i am not able to help", "i'm unable to", "i am unable to",
        "i can't translate", "i cannot translate", "i won't translate", "i will not translate",
        "as an ai", "i'm sorry, but i", "i am sorry, but i", "sorry, i can't", "sorry, but i can't",
        "against my guidelines", "content policy",
        "我无法翻译", "我不能翻译", "无法协助", "无法提供此类", "无法提供这类", "我不能提供", "我无法提供",
        "作为一个ai", "作为ai", "作为人工智能", "违反了我的", "不适当的内容", "不恰当的内容",
    )
    private val SOURCE_HINTS = listOf("sorry", "can't", "cannot", "unable", "抱歉", "对不起", "不能", "无法", "人工智能")

    fun looksLikeRefusal(source: String, output: String): Boolean {
        val out = output.lowercase().replace('’', '\'')
        val hit = REFUSAL.firstOrNull { it in out } ?: return false
        val src = source.lowercase()
        // 原文自己就带这类词（比如对方真说了“对不起我不能…”），译文出现很正常
        if (SOURCE_HINTS.any { it in src } && hit.length < 20) return false
        return true
    }

    /** 拒译检查不过就抛 [RefusedException] */
    fun check(source: String, output: String): String {
        if (looksLikeRefusal(source, output)) throw RefusedException()
        return output
    }
}
