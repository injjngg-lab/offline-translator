package com.offlinetranslator.app.history

import android.content.Context
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.mt.UserWords
import org.json.JSONArray
import org.json.JSONObject

/**
 * 备份和恢复（12-31 功能盘点第 4 条，用户“都做”）：把设置、我的词表、收藏的常用句和自己加的常用句、对话记录
 * 存成一个文件，换手机或卸载重装后导回来。只在本机读写用户自己选的文件，不上传。
 * 不带：联网密钥（系统加密只在本机）、模型（太大，按语言重新下）、诊断数据。
 * 恢复是“合并”：已有的不删，同一次对话、同一个词不重复。
 */
object AppBackup {
    const val MAGIC = "offline-translator-backup"
    const val VERSION = 1
    private const val PHRASE_PREFS = "phrases"

    data class Counts(val settings: Int, val words: Int, val phrases: Int, val sessions: Int)

    /** 设置值转成带类型的 JSON（SharedPreferences 要按原类型写回） */
    fun encodePrefs(values: Map<String, Any?>): JSONObject = JSONObject().also { o ->
        for ((k, v) in values) {
            val e = when (v) {
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                is String -> JSONObject().put("t", "s").put("v", v)
                is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(v.filterIsInstance<String>()))
                else -> null
            }
            if (e != null) o.put(k, e)
        }
    }

    fun decodePrefs(o: JSONObject?): Map<String, Any?> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, Any?>()
        for (k in o.keys()) {
            val e = o.optJSONObject(k) ?: continue
            out[k] = when (e.optString("t")) {
                "b" -> e.optBoolean("v")
                "i" -> e.optInt("v")
                "l" -> e.optLong("v")
                "f" -> e.optDouble("v").toFloat()
                "s" -> e.optString("v")
                "ss" -> e.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: continue
                else -> continue
            }
        }
        return out
    }

    /** 生成备份文件内容 */
    suspend fun export(context: Context, settings: Settings, store: HistoryStore, withHistory: Boolean): String {
        val root = JSONObject().put("app", MAGIC).put("version", VERSION).put("createdAt", System.currentTimeMillis())
        root.put("settings", encodePrefs(settings.exportPrefs()))
        root.put("words", JSONObject(UserWords.toJson(UserWords.all, UserWords.blocked)))
        val p = context.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE)
        root.put("phrases", JSONObject()
            .put("favorites", JSONArray(p.getStringSet("favorites", emptySet()).orEmpty().toList()))
            .put("custom", p.getString("custom", null) ?: "[]"))
        if (withHistory) {
            val arr = JSONArray()
            for (sum in store.listSessions()) {
                val s = store.getSession(sum.id) ?: continue
                arr.put(JSONObject(HistoryJson.encode(s)))
            }
            root.put("history", arr)
        }
        return root.toString()
    }

    /** 读进备份并合并；不是本 App 的备份文件抛出 IllegalArgumentException */
    suspend fun import(context: Context, settings: Settings, store: HistoryStore, text: String): Counts {
        val root = JSONObject(text)
        require(root.optString("app") == MAGIC) { "not a backup" }
        // 设置
        val prefs = decodePrefs(root.optJSONObject("settings"))
        settings.importPrefs(prefs)
        // 我的词表：合并，同一种语言同一写法不重复
        var words = 0
        root.optJSONObject("words")?.toString()?.let { wj ->
            val incoming = runCatching { UserWords.parse(wj) }.getOrDefault(emptyList())
            val blocked = runCatching { UserWords.parseBlocked(wj) }.getOrDefault(emptyList())
            val mine = UserWords.all
            val merged = (mine + incoming).distinctBy { it.src.code + "\u0000" + it.form }
            words = merged.size - mine.size
            UserWords.save(context, merged, (UserWords.blocked + blocked).distinct())
        }
        // 常用句：收藏并起来；自己加的句子逐句加（同一句不重复）
        var phrases = 0
        root.optJSONObject("phrases")?.let { ph ->
            val p = context.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE)
            val favIn = ph.optJSONArray("favorites")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            val fav = p.getStringSet("favorites", emptySet()).orEmpty()
            p.edit().putStringSet("favorites", fav + favIn).apply()
            val custom = runCatching { JSONArray(ph.optString("custom", "[]")) }.getOrDefault(JSONArray())
            val before = com.offlinetranslator.app.phrases.Phrasebook.customs(context).size
            for (i in 0 until custom.length()) {
                val t = custom.optJSONObject(i)?.optJSONObject("texts") ?: continue
                val texts = t.keys().asSequence().associateWith { t.optString(it) }.filterValues { it.isNotBlank() }
                if (texts.isNotEmpty()) com.offlinetranslator.app.phrases.Phrasebook.addCustom(context, texts)
            }
            phrases = com.offlinetranslator.app.phrases.Phrasebook.customs(context).size - before
        }
        // 对话记录：同一次对话（同一编号）以备份里的为准，没有的加进来
        var sessions = 0
        root.optJSONArray("history")?.let { arr ->
            val have = store.listSessions().map { it.id }.toSet()
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i)?.let { HistoryJson.decode(it.toString()) } ?: continue
                if (s.utterances.isEmpty()) continue
                if (s.id !in have) sessions++
                store.restore(s)
            }
        }
        return Counts(prefs.size, words.coerceAtLeast(0), phrases.coerceAtLeast(0), sessions)
    }
}
