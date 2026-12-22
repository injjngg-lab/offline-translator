package com.offlinetranslator.app.mt

import android.content.Context
import com.offlinetranslator.app.core.Lang
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 我的词表（R70，用户 12-22：“远远不够，最好还能自动更新，也可以手动添加”）：用户在设置里自己加的词。
 * 每条 = 一个说法（原文语言 [Word.src]）+ 翻成某种语言的译法 + 可选的“常被听成”写法 + 可选“只在亲密模式用”。
 * 和新词表一样用：翻译时按混元术语干预格式给“X 翻译成 Y”（含这个词的句子不交给不认术语表的快模型），
 * 识别结果里的“常被听成”写法换回来，中文词也进按读音（连声调）纠错。和新词表撞同一个说法时用户的优先。
 * 只存在本机 files/lexicon/user_words.json，不上传。
 */
object UserWords {
    data class Word(
        val form: String, val src: Lang, val to: Lang, val tr: String,
        val asr: List<String> = emptyList(), val adult: Boolean = false,
    )

    const val MAX_WORDS = 2000
    const val MAX_LEN = 60

    @Volatile private var words: List<Word> = emptyList()
    val all: List<Word> get() = words

    fun file(context: Context) = File(context.filesDir, "lexicon/user_words.json")

    /** 去掉首尾空白和全角/半角标点，空的返回 null */
    fun clean(s: String): String? = s.trim().trim { it.isWhitespace() || it in "，,。.！!？?；;：:、\"'“”‘’" }.take(MAX_LEN).ifEmpty { null }

    /** 逗号/顿号/换行分开的“常被听成”写法 */
    fun splitAsr(s: String): List<String> = s.split(',', '，', '、', '\n', ';', '；').mapNotNull { clean(it) }.distinct()

    fun toJson(list: List<Word>): String = JSONObject().put("format", 1).put("entries", JSONArray().also { a ->
        for (w in list) a.put(JSONObject().put("form", w.form).put("src", w.src.code).put("to", w.to.code).put("tr", w.tr)
            .put("asr", JSONArray(w.asr)).put("adult", w.adult))
    }).toString()

    fun parse(json: String): List<Word> {
        val arr = JSONObject(json).optJSONArray("entries") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val src = Lang.fromCode(o.optString("src")) ?: return@mapNotNull null
            val to = Lang.fromCode(o.optString("to")) ?: return@mapNotNull null
            val form = clean(o.optString("form")) ?: return@mapNotNull null
            val tr = clean(o.optString("tr")) ?: return@mapNotNull null
            val asr = o.optJSONArray("asr")?.let { a -> (0 until a.length()).mapNotNull { clean(a.getString(it)) } }.orEmpty()
            Word(form, src, to, tr, asr, o.optBoolean("adult", false))
        }
    }

    /** 变成新词表的词条（同一说法、同一原文语言的几条译法并成一条） */
    fun entries(list: List<Word> = words): List<NewWords.Entry> =
        list.groupBy { it.src.code to it.form.lowercase() }.entries.mapIndexed { i, (k, ws) ->
            NewWords.Entry(
                id = "user-$i", src = k.first, forms = listOf(k.second), tr = ws.associate { it.to.code to it.tr },
                plain = "", asr = ws.flatMap { it.asr }.distinct().filter { it.lowercase() != k.second },
                context = null, exclude = null, nofix = false, adult = ws.all { it.adult },
            )
        }

    /** 启动时（后台线程）读出来并装进新词表 */
    fun load(context: Context) {
        words = file(context).takeIf { it.isFile }?.let { f -> runCatching { parse(f.readText()) }.getOrNull() }.orEmpty()
        NewWords.setUser(entries())
    }

    /** 改完存盘并马上生效 */
    @Synchronized
    fun save(context: Context, list: List<Word>) {
        val keep = list.take(MAX_WORDS)
        val f = file(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(toJson(keep))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        words = keep
        NewWords.setUser(entries())
    }

    fun add(context: Context, w: Word) {
        // 同一说法、同一方向再加一次 = 改译法
        save(context, words.filterNot { it.src == w.src && it.to == w.to && it.form.equals(w.form, ignoreCase = true) } + w)
    }

    fun remove(context: Context, w: Word) = save(context, words - w)
}
