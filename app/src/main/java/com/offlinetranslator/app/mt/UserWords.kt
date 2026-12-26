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
 * 停用的自带词（[blocked]，用户 12-23“以前删掉的词也不会再被收回来”）：自带词表里不想要的词，或删掉的我的词（自带词表也有同一写法时），
 * 记下来，以后词表怎么更新都不再用，可在我的词表里恢复。
 */
object UserWords {
    data class Word(
        val form: String, val src: Lang, val to: Lang, val tr: String,
        val asr: List<String> = emptyList(), val adult: Boolean = false,
    )

    const val MAX_WORDS = 2000
    const val MAX_LEN = 60

    /** 停用的自带词：原文语言 + 写法 */
    data class Blocked(val src: Lang, val form: String)

    @Volatile private var words: List<Word> = emptyList()
    val all: List<Word> get() = words
    @Volatile private var blockedList: List<Blocked> = emptyList()
    val blocked: List<Blocked> get() = blockedList

    fun blockedKeys(list: List<Blocked> = blockedList): Set<String> = list.mapTo(HashSet()) { NewWords.key(it.src.code, it.form) }

    fun file(context: Context) = File(context.filesDir, "lexicon/user_words.json")

    /**
     * 这个说法平时也很常用、或短得容易撞上别的词（D-009W，用户 12-25“不影响的词才加进来”）：添加时提醒一句，照样能存。
     * 中文看分词词典的词频，英语看词频表，其他语言只看长短。
     */
    fun risky(form: String, src: Lang): Boolean {
        val f = form.trim().lowercase()
        return when (src) {
            Lang.ZH -> f.length == 1 || f.all { it in '一'..'鿿' } && (ZhWords.dict?.freq(f) ?: 0) >= 300
            Lang.EN -> ' ' !in f && EnSound.zipf(f) >= 4.0
            Lang.VI -> ' ' !in f && f.length <= 4
            Lang.JA -> f.length <= 2 && f.none { it in '一'..'鿿' }
            else -> f.length <= 2
        }
    }

    /** 去掉首尾空白和全角/半角标点，空的返回 null */
    fun clean(s: String): String? = s.trim().trim { it.isWhitespace() || it in "，,。.！!？?；;：:、\"'“”‘’" }.take(MAX_LEN).ifEmpty { null }

    /** 逗号/顿号/换行分开的“常被听成”写法 */
    fun splitAsr(s: String): List<String> = s.split(',', '，', '、', '\n', ';', '；').mapNotNull { clean(it) }.distinct()

    fun toJson(list: List<Word>, blocked: List<Blocked> = emptyList()): String = JSONObject().put("format", 1).put("entries", JSONArray().also { a ->
        for (w in list) a.put(JSONObject().put("form", w.form).put("src", w.src.code).put("to", w.to.code).put("tr", w.tr)
            .put("asr", JSONArray(w.asr)).put("adult", w.adult))
    }).put("blocked", JSONArray().also { a ->
        for (b in blocked) a.put(JSONObject().put("src", b.src.code).put("form", b.form))
    }).toString()

    fun parseBlocked(json: String): List<Blocked> {
        val arr = JSONObject(json).optJSONArray("blocked") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val src = Lang.fromCode(o.optString("src")) ?: return@mapNotNull null
            val form = clean(o.optString("form")) ?: return@mapNotNull null
            Blocked(src, form)
        }.distinctBy { NewWords.key(it.src.code, it.form) }
    }

    fun parse(json: String): List<Word> {
        val arr = JSONObject(json).optJSONArray("entries") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null   // 坏一条不连累其余
            val src = Lang.fromCode(o.optString("src")) ?: return@mapNotNull null
            val to = Lang.fromCode(o.optString("to")) ?: return@mapNotNull null
            val form = clean(o.optString("form")) ?: return@mapNotNull null
            val tr = clean(o.optString("tr")) ?: return@mapNotNull null
            val asr = o.optJSONArray("asr")?.let { a -> (0 until a.length()).mapNotNull { clean(a.optString(it)) } }.orEmpty()
            Word(form, src, to, tr, asr, o.optBoolean("adult", false))
        }
    }

    /** 变成新词表的词条（同一说法、同一原文语言的几条译法并成一条） */
    fun entries(list: List<Word> = words): List<NewWords.Entry> =
        list.groupBy { it.src.code to it.form.lowercase() }.entries.mapIndexed { i, (k, ws) ->
            NewWords.Entry(
                id = "user-$i", src = k.first, forms = listOf(k.second), tr = ws.associate { it.to.code to it.tr },
                plain = "", asr = ws.flatMap { it.asr }.distinct().filter { it.lowercase() != k.second },
                context = null, exclude = null, nofix = false, adult = ws.any { it.adult },   // 有一条标了“只在亲密模式用”就整条只在亲密模式用（宁严勿松，R52）
            )
        }

    /** 启动时（后台线程）读出来并装进新词表 */
    fun load(context: Context) {
        val text = file(context).takeIf { it.isFile }?.let { f -> runCatching { f.readText() }.getOrNull() }
        val parsed = text?.let { runCatching { parse(it) } }
        // 整个文件读不懂：留一份底，免得下次保存把原来的词全覆盖掉
        if (parsed?.isFailure == true) runCatching { file(context).copyTo(File(file(context).parentFile, file(context).name + ".bad"), overwrite = true) }
        words = parsed?.getOrNull().orEmpty()
        blockedList = text?.let { runCatching { parseBlocked(it) }.getOrNull() }.orEmpty()
        NewWords.setUser(entries(), blockedKeys())
    }

    /** 改完存盘并马上生效 */
    @Synchronized
    fun save(context: Context, list: List<Word>, blocked: List<Blocked> = blockedList) {
        val keep = list.takeLast(MAX_WORDS)   // 满了丢最早加的，不能悄悄丢掉刚加的
        val bl = blocked.distinctBy { NewWords.key(it.src.code, it.form) }.take(MAX_WORDS)
        val f = file(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(toJson(keep, bl))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        words = keep
        blockedList = bl
        NewWords.setUser(entries(), blockedKeys(bl))
    }

    fun add(context: Context, w: Word) {
        // 同一说法、同一方向再加一次 = 改译法
        save(context, words.filterNot { it.src == w.src && it.to == w.to && it.form.equals(w.form, ignoreCase = true) } + w)
    }

    /** 删掉自己加的词；自带词表里也有同一写法的话一起停用，免得删了又被词表“收回来” */
    fun remove(context: Context, w: Word) {
        val rest = words - w
        val stillMine = rest.any { it.src == w.src && it.form.equals(w.form, ignoreCase = true) }
        val bl = if (!stillMine && NewWords.builtin(w.src.code, w.form) != null) blockedList + Blocked(w.src, w.form) else blockedList
        save(context, rest, bl)
    }

    /** 停用自带词表里的一个写法 */
    fun block(context: Context, src: Lang, form: String) {
        val f = clean(form) ?: return
        save(context, words, blockedList + Blocked(src, f))
    }

    /** 恢复停用的词 */
    fun unblock(context: Context, b: Blocked) = save(context, words, blockedList - b)
}
