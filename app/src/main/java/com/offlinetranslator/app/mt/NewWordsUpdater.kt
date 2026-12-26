package com.offlinetranslator.app.mt

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 新词表在线更新（R70，用户 12-22“能实时更新就更好了”）：新词天天有，不等发新版 App。
 * 默认关，设置→对话里打开；开着时启动后有网就查 release new-words 上的 new_words.json（最多每 [INTERVAL_MS] 查一次），版本比手机上的新、能正常解析才换上，
 * 存 files/lexicon/new_words.json；没网、下载失败、文件坏了都照常用手机上已有的。
 * 只下载、不上传任何东西（隐私：不带用户的话、设备信息，就是一个普通 GET）。
 * 词表由 .github/workflows/new-words-publish.yml 在主开发分支改了 assets/lexicon/new_words.json 时发布。
 */
object NewWordsUpdater {
    const val URL = "https://github.com/injjngg-lab/offline-translator/releases/download/new-words/new_words.json"
    // 用户 12-23 01:50：“每一周检查一次”
    const val INTERVAL_MS = 7L * 24 * 3600 * 1000
    private const val MAX_BYTES = 4L * 1024 * 1024
    private const val PREFS = "new-words"

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).followRedirects(true).build()
    }

    /** 自动更新开关：默认关（用户 12-23 01:51“默认自动更新关闭，设置里可开启”）；关着时一次网都不连，只用 App 自带的词表 */
    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("auto", false)

    /** 设置里打开/关上；打开时马上在后台查一次（离上次满一周才真去下载） */
    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("auto", on).apply()
        if (on) Thread({ checkInBackground(context.applicationContext) }, "new-words-update").start()
    }

    /** 开着且到时间了就在当前（后台）线程查一次；任何失败都静默 */
    fun checkInBackground(context: Context) {
        if (!enabled(context)) return
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - p.getLong("last", 0L) < INTERVAL_MS) return
        runCatching {
            val body = http.newCall(Request.Builder().url(URL).build()).execute().use { r ->
                if (!r.isSuccessful) return
                val b = r.body ?: return
                if (b.contentLength() > MAX_BYTES) return
                b.string()
            }
            p.edit().putLong("last", now).apply()
            accept(context, body)
        }.onFailure { android.util.Log.i("NewWords", "新词表更新没成功（照常用已有的）：${it.message}") }
    }

    /**
     * 能不能用（D-009W，用户 12-25“不影响的词才加进来”）：带发布检查过的标记 checked（tests/bench/lexicon_guard.py 通过才写）、
     * 能完整解析、版本比手机上的新、条数没有莫名少一大半。有一样不对就返回 null，继续用手机上的旧词表。
     */
    internal fun usable(json: String, haveVersion: Int, haveSize: Int): NewWords? = runCatching {
        if (!org.json.JSONObject(json).optBoolean("checked", false)) return null
        NewWords.parse(json).takeIf { it.size > 0 && it.version > haveVersion && it.size >= haveSize / 2 }
    }.getOrNull()

    /** 下载到的词表：检查过、版本更新才存下、换上；返回是否换了。换上后和自带词表走同一套规则（词边界、条件、只在亲密模式用） */
    fun accept(context: Context, json: String): Boolean {
        val got = usable(json, NewWords.current?.version ?: 0, NewWords.current?.size ?: 0) ?: return false
        val f = NewWords.downloaded(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(f)) { tmp.delete(); return false }
        NewWords.install(got)   // 装上时会去重、去掉用户停用的词（NewWords.parse / rebuild）
        return true
    }
}
