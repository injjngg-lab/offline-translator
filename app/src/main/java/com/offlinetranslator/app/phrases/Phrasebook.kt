package com.offlinetranslator.app.phrases

import android.content.Context
import com.offlinetranslator.app.core.Lang
import org.json.JSONArray
import org.json.JSONObject

/**
 * 常用句（F3，12-20）：问路、点菜、酒店、购物、看病、求助、约会、亲密等场景的现成句子，九种语言都已写好
 * （assets/phrases/phrases.json，中文原句 + 八种外语的口语说法，Claude 撰写并逐句复核）。
 * 不经过识别和翻译模型，一点就出、一定对、离线可用；收藏的句子记在本机。
 * 12-22 用户“常用句子太少”“一定要地道”：扩到 20 个场景 555 句（逐语言母语口吻审校），
 * 并可以自己添加常用句（“我的”页，存本机，翻好的说法也存下来，下次一点就念）。
 */
data class Phrase(val id: String, val texts: Map<String, String>) {
    fun text(lang: Lang): String = texts[lang.code] ?: texts["zh"] ?: texts.values.firstOrNull().orEmpty()
    fun has(lang: Lang): Boolean = !texts[lang.code].isNullOrBlank()
}

data class PhraseCategory(val id: String, val name: String, val items: List<Phrase>)

object Phrasebook {
    @Volatile private var cached: List<PhraseCategory>? = null

    fun categories(context: Context): List<PhraseCategory> = cached ?: synchronized(this) {
        cached ?: parse(context.assets.open("phrases/phrases.json").bufferedReader().use { it.readText() }).also { cached = it }
    }

    /** 解析常用句 JSON（单元测试直接用） */
    fun parse(json: String): List<PhraseCategory> {
        val root = JSONObject(json)
        val cats = root.getJSONArray("categories")
        return (0 until cats.length()).map { i ->
            val c = cats.getJSONObject(i)
            val id = c.getString("id")
            val arr = c.getJSONArray("items")
            PhraseCategory(id, c.getString("name"), (0 until arr.length()).map { j ->
                val o = arr.getJSONObject(j)
                Phrase("$id-$j", o.keys().asSequence().associateWith { o.getString(it) })
            })
        }
    }

    /** 按任一语言的文字搜（大小写不敏感） */
    fun search(cats: List<PhraseCategory>, query: String): List<Phrase> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return cats.flatMap { it.items }.filter { p -> p.texts.values.any { it.lowercase().contains(q) } }
    }

    // ---- 收藏（本机，SharedPreferences） ----
    private const val PREFS = "phrases"
    private const val FAV_KEY = "favorites"

    fun favorites(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(FAV_KEY, emptySet()).orEmpty().toSet()

    fun toggleFavorite(context: Context, id: String): Boolean {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = favorites(context).toMutableSet()
        val on = if (id in now) { now.remove(id); false } else { now.add(id); true }
        p.edit().putStringSet(FAV_KEY, now).apply()
        return on
    }

    // ---- 自己加的常用句（本机，SharedPreferences，JSON 数组 [{id, texts:{语言码:文字}}]） ----
    private const val CUSTOM_KEY = "custom"
    const val CUSTOM_PREFIX = "my-"

    fun customs(context: Context): List<Phrase> =
        decodeCustom(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CUSTOM_KEY, null))

    private fun saveCustoms(context: Context, list: List<Phrase>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CUSTOM_KEY, encodeCustom(list)).apply()
    }

    /** 新加一句（放最前面）；同一句话（任一语言文字相同）不重复加，返回已有的那句 */
    fun addCustom(context: Context, texts: Map<String, String>): Phrase = synchronized(this) {
        val list = customs(context)
        list.firstOrNull { p -> texts.any { (k, v) -> v.isNotBlank() && p.texts[k]?.trim() == v.trim() } }?.let { return it }
        val p = Phrase(CUSTOM_PREFIX + System.currentTimeMillis().toString(36), texts.filterValues { it.isNotBlank() })
        saveCustoms(context, listOf(p) + list)
        p
    }

    /** 给自己加的句子补一种语言的说法（换了对方语言时自动翻好存下） */
    fun putCustomText(context: Context, id: String, lang: String, text: String) = synchronized(this) {
        if (text.isBlank()) return
        saveCustoms(context, customs(context).map { if (it.id == id) it.copy(texts = it.texts + (lang to text)) else it })
    }

    fun removeCustom(context: Context, id: String) = synchronized(this) {
        saveCustoms(context, customs(context).filterNot { it.id == id })
    }

    /** 读自己加的句子（坏数据当没有，不让常用句打不开） */
    fun decodeCustom(json: String?): List<Phrase> = runCatching {
        if (json.isNullOrBlank()) return emptyList()
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val t = o.optJSONObject("texts") ?: return@mapNotNull null
            val texts = t.keys().asSequence().associateWith { t.optString(it) }.filterValues { it.isNotBlank() }
            if (texts.isEmpty()) null else Phrase(o.optString("id").ifBlank { CUSTOM_PREFIX + i }, texts)
        }
    }.getOrDefault(emptyList())

    fun encodeCustom(list: List<Phrase>): String = JSONArray().apply {
        list.forEach { p -> put(JSONObject().put("id", p.id).put("texts", JSONObject(p.texts))) }
    }.toString()
}
