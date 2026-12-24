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
        // 上次进程最后在做的原生步骤（闪退报告用）：先取出来，免得这次启动的预热把它盖掉
        previousStep = get(STEP)?.let { (t, at) -> "$t（$at）" }
    }

    /**
     * 12-22 原生闪退（SIGSEGV）的系统报告里看不出崩在哪个模型：进原生库加载/识别前记一笔，下次打开的闪退报告里带上。
     * [sync] = 立刻写盘（加载大模型前用；原生崩溃会直接杀进程，异步写可能来不及）。
     */
    fun step(text: String, sync: Boolean = false) {
        DiagJournal.record("step", mapOf("step" to text))
        val e = prefs?.edit()?.putString(STEP, text)?.putLong("$STEP.at", System.currentTimeMillis()) ?: return
        if (sync) e.commit() else e.apply()
    }

    /** 上次进程最后记下的原生步骤；没有时为 null */
    @Volatile var previousStep: String? = null
        private set

    /** 清除诊断数据时用：上次的原生步骤不再带进包里（模型名那两项是当前状态，留着） */
    fun clearStep() {
        previousStep = null
        prefs?.edit()?.remove(STEP)?.remove("$STEP.at")?.apply()
    }

    private const val STEP = "native_step"

    fun save(key: String, text: String) {
        if (get(key)?.first != text) DiagJournal.record("model", mapOf("which" to key, "desc" to text))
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
