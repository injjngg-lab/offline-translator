package com.offlinetranslator.app.phrases

import android.content.Context
import com.offlinetranslator.app.core.Lang
import org.json.JSONObject

/**
 * 常用句（F3，12-20）：问路、点菜、酒店、购物、看病、求助、约会、亲密等场景的现成句子，九种语言都已写好
 * （assets/phrases/phrases.json，中文原句 + 八种外语的口语说法，Claude 撰写并逐句复核）。
 * 不经过识别和翻译模型，一点就出、一定对、离线可用；收藏的句子记在本机。
 */
data class Phrase(val id: String, val texts: Map<String, String>) {
    fun text(lang: Lang): String = texts[lang.code] ?: texts["zh"].orEmpty()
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
}
