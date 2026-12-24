package com.offlinetranslator.app.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 闪退记录：
 * - Kotlin/Java 层崩溃：写入 files/crash.txt；
 * - 原生库崩溃、被系统杀掉（内存不足等）：Android 11+ 下次启动时从系统的“退出原因”里读出来。
 * 下次打开 App 时弹窗显示，用户可一键复制发给开发者。
 */
object CrashLog {
    private const val PREFS = "crashlog"
    private lateinit var file: File

    fun install(ctx: Context) {
        file = File(ctx.filesDir, "crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                file.writeText("时间：${now()}\n线程：${t.name}\n${deviceInfo(ctx)}\n\n$sw")
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** 上次异常退出的报告；没有新的异常退出时返回 null。读过一次后不再返回同一条。 */
    fun pendingReport(ctx: Context): String? {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val parts = mutableListOf<String>()
        if (::file.isInitialized && file.exists()) {
            parts += "【程序错误】\n" + file.readText().take(6000)
            file.delete()
        }
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                val am = ctx.getSystemService(ActivityManager::class.java)
                // 最近几次退出里，挑出还没看过的异常退出（升级前旧版本的闪退也能看到）
                val seen = prefs.getLong("seenExit", 0L)
                val recent = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 8).filter { it.timestamp > seen }
                recent.maxOfOrNull { it.timestamp }?.let { prefs.edit().putLong("seenExit", it).apply() }
                recent.filter { it.reason in BAD_REASONS || memoryLimited(it) }.take(2).forEach { parts += "【系统记录】\n" + describe(it) }
            }
        }
        if (parts.isEmpty()) return null
        if (parts.none { it.contains("设备：") }) parts += deviceInfo(ctx)
        LastUsed.previousStep?.let { parts += "上次退出前最后的原生步骤：$it" }
        val report = parts.joinToString("\n\n")
        // R71：闪退记录也留一份历史（最近约 60 KB），“上传诊断数据”时一起带上，用户关了弹窗也不丢
        runCatching {
            historyFile(ctx)?.let { h ->
                val old = if (h.exists()) h.readText() else ""
                h.parentFile?.mkdirs()
                h.writeText((old + "\n==================== " + now() + " ====================\n" + report + "\n").takeLast(60_000))
            }
        }
        return report
    }

    /** 清掉闪退记录；系统里这之前的退出原因也不再读 */
    fun clear(ctx: Context) {
        runCatching { if (::file.isInitialized) file.delete() }
        runCatching { historyFile(ctx)?.delete() }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("seenExit", System.currentTimeMillis()).apply()
    }

    /** 闪退历史（R71 诊断包用） */
    fun historyFile(ctx: Context): File? = File(File(ctx.filesDir, DiagJournal.DIR), "crashes.txt")

    /** 当前设备与内存信息，也用于设置页“复制诊断信息” */
    fun deviceInfo(ctx: Context): String {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val ver = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
        return "设备：${Build.MANUFACTURER} ${Build.MODEL}（Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}）\n" +
            "芯片架构：${Build.SUPPORTED_ABIS.joinToString()}  硬件：${Build.HARDWARE}\n" +
            "内存：总 ${mi.totalMem / 1048576} MB，可用 ${mi.availMem / 1048576} MB\n" +
            "App 版本：$ver\n" +
            "翻译计算库：${runCatching { com.offlinetranslator.app.mt.LlamaBridge.backendInfo.ifEmpty { "未加载" } }.getOrDefault("不可用")}\n" +
            "翻译模型：${com.offlinetranslator.app.mt.MtStatus.describe()}\n" +
            "识别模型（最近一次）：${com.offlinetranslator.app.asr.AsrStatus.describe()}" +
            com.offlinetranslator.app.media.CaptionEngine.lastDiag.let { if (it.isEmpty()) "" else "\n实时字幕翻译（最近一句）：$it" }
    }

    /** 审查 P2：安卓 17 按整机内存给每个 App 设上限，超了被杀记成“其他”+ 说明里带 MemoryLimiter */
    @androidx.annotation.RequiresApi(30)
    private fun memoryLimited(info: ApplicationExitInfo): Boolean =
        info.reason == ApplicationExitInfo.REASON_OTHER && info.description?.contains("MemoryLimiter", ignoreCase = true) == true

    private val BAD_REASONS = setOf(
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_SIGNALED,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
    )

    @androidx.annotation.RequiresApi(30)
    private fun describe(info: ApplicationExitInfo): String {
        val reason = when (info.reason) {
            ApplicationExitInfo.REASON_CRASH -> "程序崩溃"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "原生库崩溃"
            ApplicationExitInfo.REASON_ANR -> "无响应被关闭"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "内存不足被系统关闭"
            ApplicationExitInfo.REASON_SIGNALED -> "被系统信号终止"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "资源占用过多被关闭"
            ApplicationExitInfo.REASON_OTHER -> "内存超过系统上限被关闭"
            else -> "原因代码 ${info.reason}"
        }
        val sb = StringBuilder()
        sb.append("时间：").append(fmt(info.timestamp)).append('\n')
        sb.append("原因：").append(reason).append("（信号/状态 ${info.status}）\n")
        info.description?.let { sb.append("说明：").append(it).append('\n') }
        sb.append("占用内存：PSS ${info.pss / 1024} MB，RSS ${info.rss / 1024} MB\n")
        // 原生崩溃时系统附带墓碑文件（二进制），从里面摘出可读的调用栈片段
        runCatching {
            info.traceInputStream?.use { s ->
                val bytes = s.readBytes()
                val text = if (info.reason == ApplicationExitInfo.REASON_ANR) String(bytes).take(4000)
                else printable(bytes).filter { l ->
                    l.contains(".so") || l.contains("signal", true) || l.contains("Abort", true) ||
                        l.contains("SIG") || l.contains("fault", true) || l.contains("java", true)
                }.distinct().take(60).joinToString("\n")
                if (text.isNotBlank()) sb.append("调用栈片段：\n").append(text)
            }
        }
        return sb.toString()
    }

    private fun printable(bytes: ByteArray): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xff
            if (c in 0x20..0x7e) cur.append(c.toChar()) else {
                if (cur.length >= 6) out += cur.toString()
                cur.setLength(0)
            }
        }
        if (cur.length >= 6) out += cur.toString()
        return out
    }

    private fun now() = fmt(System.currentTimeMillis())
    private fun fmt(t: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(t))
}
