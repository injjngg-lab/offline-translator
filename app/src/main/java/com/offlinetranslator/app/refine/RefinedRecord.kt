package com.offlinetranslator.app.refine

import com.offlinetranslator.app.core.Lang
import org.json.JSONArray
import org.json.JSONObject

/** 精确记录里的一个人。[role]：ME 我 / OTHER 对方（只有一个别人时）/ NUMBERED 说话人 [number]；[name] 是用户改过的名字 */
data class RefinedSpeaker(val id: Int, val role: Role, val number: Int = 0, val name: String? = null) {
    enum class Role { ME, OTHER, NUMBERED }
}

/** 精确记录的一行：同一个人连着说的一段（起止是钟表时间，毫秒） */
data class RefinedLine(
    val start: Long,
    val end: Long,
    val speaker: Int,
    val lang: Lang,
    val source: String,
    val translation: String = "",
    val failed: Boolean = false,
)

/** 一段对话的精确记录（对话后用整段录音重新识别、分人、带上下文重翻的结果） */
data class RefinedRecord(
    val sessionId: String,
    val createdAt: Long,
    /** 录音总时长（毫秒） */
    val audioMs: Long,
    /** 整理用了多久（毫秒） */
    val tookMs: Long,
    val langA: Lang,
    val langB: Lang,
    /** 有没有按声音分人（声纹模型没下载时只按语言分我/对方） */
    val byVoice: Boolean,
    val speakers: List<RefinedSpeaker>,
    val lines: List<RefinedLine>,
) {
    fun speaker(id: Int): RefinedSpeaker? = speakers.firstOrNull { it.id == id }
}

internal object RefinedJson {
    private const val VERSION = 1

    fun encode(r: RefinedRecord): String {
        val o = JSONObject()
        o.put("v", VERSION).put("session", r.sessionId).put("createdAt", r.createdAt).put("audioMs", r.audioMs)
            .put("tookMs", r.tookMs).put("langA", r.langA.code).put("langB", r.langB.code).put("byVoice", r.byVoice)
        o.put("speakers", JSONArray().apply {
            r.speakers.forEach { s ->
                put(JSONObject().put("id", s.id).put("role", s.role.name).put("n", s.number).apply { s.name?.let { put("name", it) } })
            }
        })
        o.put("lines", JSONArray().apply {
            r.lines.forEach { l ->
                put(JSONObject().put("s", l.start).put("e", l.end).put("spk", l.speaker).put("lang", l.lang.code)
                    .put("src", l.source).put("dst", l.translation).put("fail", l.failed))
            }
        })
        return o.toString()
    }

    fun decode(text: String): RefinedRecord? = runCatching {
        val o = JSONObject(text)
        val sp = o.getJSONArray("speakers")
        val speakers = (0 until sp.length()).map { i ->
            val s = sp.getJSONObject(i)
            RefinedSpeaker(
                s.getInt("id"), RefinedSpeaker.Role.valueOf(s.getString("role")), s.optInt("n", 0),
                if (s.has("name") && !s.isNull("name")) s.getString("name") else null,
            )
        }
        val ln = o.getJSONArray("lines")
        val lines = (0 until ln.length()).mapNotNull { i ->
            val l = ln.getJSONObject(i)
            val lang = Lang.fromCode(l.getString("lang")) ?: return@mapNotNull null
            RefinedLine(l.getLong("s"), l.getLong("e"), l.getInt("spk"), lang, l.optString("src", ""), l.optString("dst", ""), l.optBoolean("fail", false))
        }
        RefinedRecord(
            sessionId = o.getString("session"), createdAt = o.getLong("createdAt"), audioMs = o.optLong("audioMs", 0),
            tookMs = o.optLong("tookMs", 0),
            langA = Lang.fromCode(o.getString("langA")) ?: return null, langB = Lang.fromCode(o.getString("langB")) ?: return null,
            byVoice = o.optBoolean("byVoice", false), speakers = speakers, lines = lines,
        )
    }.getOrNull()
}
