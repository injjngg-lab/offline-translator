package com.offlinetranslator.app.history

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import org.json.JSONArray
import org.json.JSONObject

/** 一句已完成的翻译：谁说的、原文、译文，以及是否收藏。 */
data class Utterance(
    val id: String,
    val timestamp: Long,
    val side: Side,
    val srcLang: Lang,
    val dstLang: Lang,
    val srcText: String,
    val dstText: String,
    val favorite: Boolean = false,
)

/** 一段对话：同一语言对、时间上连续的若干句。utterances 按时间先后排列。 */
data class Session(
    val id: String,
    val startedAt: Long,
    val langA: Lang,
    val langB: Lang,
    val title: String? = null,
    val utterances: List<Utterance> = emptyList(),
) {
    /** 最后一次有内容的时间（没有句子时就是开始时间） */
    val lastActiveAt: Long get() = utterances.maxOfOrNull { it.timestamp } ?: startedAt

    fun toSummary() = SessionSummary(
        id = id,
        startedAt = startedAt,
        lastActiveAt = lastActiveAt,
        langA = langA,
        langB = langB,
        title = title,
        count = utterances.size,
        favoriteCount = utterances.count { it.favorite },
        preview = utterances.firstOrNull()?.let { it.srcText.ifBlank { it.dstText } }.orEmpty(),
    )
}

/** 列表页用的会话摘要，避免把所有句子都推给界面。 */
data class SessionSummary(
    val id: String,
    val startedAt: Long,
    val lastActiveAt: Long,
    val langA: Lang,
    val langB: Lang,
    val title: String?,
    val count: Int,
    val favoriteCount: Int,
    /** 第一句的原文，用作列表里的标题预览 */
    val preview: String,
)

/** 搜索 / 收藏结果：命中的句子及其所在会话。 */
data class SearchHit(val session: SessionSummary, val utterance: Utterance)

/** 自动开新会话的规则（纯函数，便于单元测试）。 */
object SessionRules {
    /** 距上一句超过这么久，就算新的一段对话 */
    const val GAP_MS: Long = 30 * 60 * 1000L

    /**
     * 是否应开始新会话：
     * - 还没有会话；
     * - 距上一句（或会话开始）超过 [gapMs]；
     * - 语言对变了（不分先后：中⇄英 与 英⇄中 视为同一对，交换方向不算新会话）。
     */
    fun shouldStartNew(last: Session?, now: Long, langA: Lang, langB: Lang, gapMs: Long = GAP_MS): Boolean {
        if (last == null) return true
        if (!samePair(last.langA, last.langB, langA, langB)) return true
        return now - last.lastActiveAt > gapMs
    }

    fun samePair(a1: Lang, b1: Lang, a2: Lang, b2: Lang): Boolean =
        (a1 == a2 && b1 == b2) || (a1 == b2 && b1 == a2)

    /** M3：重新打开时最多把最近一段对话的多少句放回对话页 */
    const val RESTORE_MAX = 100

    /**
     * 排查清单第十节 M3：App 被系统回收（或被关掉）后重新打开，要不要把最近一段对话放回对话页、接着当上文：
     * 这段对话还算“同一段”（距最后一句不超过 [gapMs]，和 [shouldStartNew] 同一规则）、语言对没变、
     * 而且之后用户没清空过对话（[clearedAt]）。
     */
    fun shouldRestore(last: SessionSummary?, now: Long, langA: Lang, langB: Lang, clearedAt: Long, gapMs: Long = GAP_MS): Boolean {
        if (last == null || last.count <= 0) return false
        if (!samePair(last.langA, last.langB, langA, langB)) return false
        if (last.lastActiveAt <= clearedAt) return false
        return now - last.lastActiveAt in 0..gapMs
    }
}

/** 会话与 JSON 互转（使用安卓自带的 org.json）。 */
internal object HistoryJson {
    private const val VERSION = 1

    fun encode(s: Session): String {
        val o = JSONObject()
        o.put("v", VERSION)
        o.put("id", s.id)
        o.put("startedAt", s.startedAt)
        o.put("langA", s.langA.code)
        o.put("langB", s.langB.code)
        s.title?.let { o.put("title", it) }
        val arr = JSONArray()
        s.utterances.forEach { u ->
            arr.put(
                JSONObject()
                    .put("id", u.id)
                    .put("ts", u.timestamp)
                    .put("side", u.side.name)
                    .put("src", u.srcLang.code)
                    .put("dst", u.dstLang.code)
                    .put("srcText", u.srcText)
                    .put("dstText", u.dstText)
                    .put("fav", u.favorite)
            )
        }
        o.put("utterances", arr)
        return o.toString()
    }

    /** 解析失败（文件损坏、语言代码未知等）返回 null，由调用方跳过 */
    fun decode(text: String): Session? = runCatching {
        val o = JSONObject(text)
        val arr = o.optJSONArray("utterances") ?: JSONArray()
        val list = ArrayList<Utterance>(arr.length())
        for (i in 0 until arr.length()) {
            val u = arr.getJSONObject(i)
            val src = Lang.fromCode(u.getString("src")) ?: continue
            val dst = Lang.fromCode(u.getString("dst")) ?: continue
            val side = runCatching { Side.valueOf(u.getString("side")) }.getOrNull() ?: continue
            list += Utterance(
                id = u.getString("id"),
                timestamp = u.getLong("ts"),
                side = side,
                srcLang = src,
                dstLang = dst,
                srcText = u.optString("srcText", ""),
                dstText = u.optString("dstText", ""),
                favorite = u.optBoolean("fav", false),
            )
        }
        Session(
            id = o.getString("id"),
            startedAt = o.getLong("startedAt"),
            langA = Lang.fromCode(o.getString("langA")) ?: return null,
            langB = Lang.fromCode(o.getString("langB")) ?: return null,
            title = if (o.has("title") && !o.isNull("title")) o.getString("title") else null,
            utterances = list.sortedBy { it.timestamp },
        )
    }.getOrNull()
}
