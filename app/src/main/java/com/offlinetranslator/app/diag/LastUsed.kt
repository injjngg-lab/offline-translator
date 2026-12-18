package com.offlinetranslator.app.diag

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 记住上一次实际用了哪个翻译模型、哪个识别模型（写进手机存储，App 被系统关掉、重新打开后也还在）。
 * “模型管理”页在这次打开后还没翻译/识别过时，显示上一次的，用户不用先说一句话才看得到。
 */
object LastUsed {
    const val MT = "mt"
    const val ASR = "asr"

    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("last_used_models", Context.MODE_PRIVATE)
    }

    fun save(key: String, text: String) {
        prefs?.edit()?.putString(key, text)?.putLong("$key.at", System.currentTimeMillis())?.apply()
    }

    /** 上一次记下的说明和时间（如 “12-14 09:30”）；没有时为 null */
    fun get(key: String): Pair<String, String>? {
        val p = prefs ?: return null
        val text = p.getString(key, null) ?: return null
        val at = p.getLong("$key.at", 0L)
        val time = if (at > 0) SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at)) else ""
        return text to time
    }
}
