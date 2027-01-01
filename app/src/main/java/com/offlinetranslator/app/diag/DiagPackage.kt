package com.offlinetranslator.app.diag

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * 把诊断数据打成一个加密包（R71，D-001G）。
 * 包里：设备与版本、闪退记录、当前设置（密钥类自动去掉）、每句话记录 journal.jsonl、App 自己的运行日志、最近几句录音（可关）、用户留言。
 * 加密：随机 AES-256-GCM 密钥加密 zip，再用开发者公钥（assets/diag/diag_pub.pem，RSA-OAEP-SHA256）包住这把密钥；
 * 只有开发者手里的私钥解得开，上传通道（仓库、邮件）本身看不到内容。解包：tests/tools/diag_decrypt.py。
 */
object DiagPackage {
    val MAGIC = "OTDIAG1\n".toByteArray()

    /** 去掉密钥类设置：名字里带这些词的值一律不进包 */
    private val SECRET = Regex("(?i)key|token|secret|password|passwd|auth|cookie")

    fun isSecretKey(name: String) = SECRET.containsMatchIn(name)

    class Built(val bytes: ByteArray, val name: String, val summary: String)

    /** 打包和清除（[HistoryCleaner]）不能同时进行 */
    val lock = Any()

    /** 包里的全部文件（加密前）和一句话概况 */
    class Content(val files: Map<String, ByteArray>, val counts: String)

    fun collect(ctx: Context, note: String, withAudio: Boolean, withScreen: Boolean = false): Content = synchronized(lock) {
        val files = LinkedHashMap<String, ByteArray>()
        val journal = DiagJournal.snapshot()
        val clips = if (withAudio) DiagJournal.audioDir()?.listFiles()?.filter { it.isFile && it.name.endsWith(".wav") }
            ?.sortedBy { it.lastModified() }.orEmpty() else emptyList()
        // R71 第二批：对话页录屏（只有本 App 对话页画面），文件名里是开始时间（毫秒）
        // R71 第三批：连续原始录音（放大前，m4a），文件名 raw-<开麦时刻>-<文件起点毫秒>
        if (withAudio) { RawAudio.sync(); AmpAudio.sync() }
        // R115：放大后的连续录音（识别实际听到的那一路），文件名 amp-<开麦时刻>-<文件起点毫秒>
        val amps = if (withAudio) AmpAudio.dir()?.listFiles()?.filter { it.isFile && it.name.endsWith(".m4a") && it.length() > 0 }
            ?.sortedBy { it.name }.orEmpty() else emptyList()
        val raws = if (withAudio) RawAudio.dir()?.listFiles()?.filter { it.isFile && it.name.endsWith(".m4a") && it.length() > 0 }
            ?.sortedBy { it.name }.orEmpty() else emptyList()
        val screens = if (withScreen) File(ctx.cacheDir, ScreenRecorder.DIR).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".mp4") && it.length() > 0 }?.sortedBy { it.name }.orEmpty() else emptyList()
        val info = StringBuilder()
        info.append("打包时间：").append(now()).append('\n')
        if (note.isNotBlank()) info.append("用户留言：").append(note.trim()).append('\n')
        info.append('\n').append(runCatching { CrashLog.deviceInfo(ctx) }.getOrElse { "设备信息读取失败：$it" }).append('\n')
        info.append(runCatching { extraInfo(ctx) }.getOrElse { "其他信息读取失败：$it" })
        val clearedAt = HistoryCleaner.clearedAt(ctx)
        if (clearedAt > 0) info.append("\n上次清除历史和诊断数据：")
            .append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(clearedAt))).append("（包里只有这之后的内容）")
        LastUsed.previousStep?.let { info.append("\n上次退出前最后的原生步骤：").append(it) }
        info.append("\n\n句子记录 ").append(journal.size).append(" 条，录音 ").append(clips.size).append(" 段，连续录音 ").append(raws.size).append(" 个，放大后连续录音 ").append(amps.size).append(" 个，录屏 ").append(screens.size).append(" 段\n")
        files["info.txt"] = info.toString().toByteArray()
        CrashLog.historyFile(ctx)?.takeIf { it.exists() }?.let { files["crashes.txt"] = it.readBytes() }
        files["settings.json"] = settingsJson(ctx).toByteArray()
        files["journal.jsonl"] = journal.joinToString("\n", postfix = "\n").toByteArray()
        files["logcat.txt"] = logcat(clearedAt).toByteArray()
        // 最近一次一键自测的结果（识别线程数、收音方式对比等）：用户走普通上传时也带上，不用再单独点自测页的上传（12-29、12-30 两次漏了）
        runCatching { SelfTest.lastFile(ctx).takeIf { it.isFile && it.length() > 0 }?.let { files["selftest.json"] = it.readBytes() } }
        for (c in clips) runCatching { files["audio/" + c.name] = c.readBytes() }
        for (v in screens) runCatching { files["screen/" + v.name] = v.readBytes() }
        for (r in raws) runCatching { files["raw/" + r.name] = r.readBytes() }
        for (r in amps) runCatching { files["amp/" + r.name] = r.readBytes() }
        // 最近 5 段对话记录原文件（含整段上下文）
        File(ctx.filesDir, "history").listFiles()?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }?.take(5)
            ?.forEach { runCatching { files["history/" + it.name] = it.readBytes() } }
        Content(files, "句子 ${journal.size} 条，录音 ${clips.size} 段，连续录音 ${raws.size} 个，录屏 ${screens.size} 段")
    }

    fun build(ctx: Context, note: String, withAudio: Boolean, withScreen: Boolean = false): Built {
        val content = collect(ctx, note, withAudio, withScreen)
        val zip = zip(content.files)
        val name = "diag-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + "-" +
            versionTag(ctx) + "-" + randomTag() + ".otdiag"
        val summary = "${content.counts}，约 ${(zip.size + 1023) / 1024} KB"
        return Built(encrypt(zip, publicKey(ctx)), name, summary)
    }

    fun publicKey(ctx: Context): String = ctx.assets.open("diag/diag_pub.pem").use { String(it.readBytes()) }

    /** 加密：MAGIC | 2 字节包住的密钥长度 | RSA 包住的 AES 密钥 | 12 字节 IV | AES-GCM 密文（含 16 字节校验） */
    fun encrypt(plain: ByteArray, pubPem: String): ByteArray {
        val der = Base64.getMimeDecoder().decode(pubPem.lines().filter { !it.startsWith("-----") }.joinToString(""))
        val pub = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
        val rnd = SecureRandom()
        val key = ByteArray(32).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val rsa = Cipher.getInstance("RSA/ECB/OAEPPadding")
        // MGF1 也要写明 SHA-256：安卓默认 MGF1 用 SHA-1，和解包端对不上
        rsa.init(Cipher.ENCRYPT_MODE, pub, OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT))
        val wrapped = rsa.doFinal(key)
        val aes = Cipher.getInstance("AES/GCM/NoPadding")
        aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val body = aes.doFinal(plain)
        val out = ByteArrayOutputStream(MAGIC.size + 2 + wrapped.size + iv.size + body.size)
        out.write(MAGIC)
        out.write(wrapped.size shr 8); out.write(wrapped.size and 0xff)
        out.write(wrapped); out.write(iv); out.write(body)
        return out.toByteArray()
    }

    fun zip(files: Map<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            for ((n, b) in files) {
                z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    /** 当前设置和各项本机状态（所有偏好文件，加密存放的那份不读），名字像密钥的值去掉 */
    fun settingsJson(ctx: Context): String {
        val o = JSONObject()
        val names = File(ctx.applicationInfo.dataDir, "shared_prefs").list()
            ?.filter { it.endsWith(".xml") }?.map { it.removeSuffix(".xml") }
            ?.filter { !Regex("(?i)secure|crypt|secret").containsMatchIn(it) }?.sorted() ?: listOf("settings")
        for (file in names) {
            val p = ctx.getSharedPreferences(file, Context.MODE_PRIVATE)
            val one = JSONObject()
            for ((k, v) in p.all.toSortedMap()) {
                one.put(k, if (isSecretKey(k)) "（已去掉）" else v?.toString())
            }
            o.put(file, one)
        }
        return o.toString(2)
    }

    /** 温度、电量、省电、存储、已下载模型（只列名字和大小） */
    private fun extraInfo(ctx: Context): String {
        val sb = StringBuilder()
        val pm = ctx.getSystemService(PowerManager::class.java)
        if (Build.VERSION.SDK_INT >= 29) sb.append("发热状态：").append(pm.currentThermalStatus).append("（0 正常，越大越热）\n")
        sb.append("省电模式：").append(if (pm.isPowerSaveMode) "开" else "关").append('\n')
        val bm = ctx.getSystemService(BatteryManager::class.java)
        sb.append("电量：").append(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).append("%")
            .append(if (bm.isCharging) "（充电中）" else "").append('\n')
        val st = StatFs(ctx.filesDir.absolutePath)
        sb.append("剩余存储：").append(st.availableBytes / 1048576).append(" MB\n")
        val rt = Runtime.getRuntime()
        sb.append("App 内存：已用 ").append((rt.totalMemory() - rt.freeMemory()) / 1048576).append(" MB / 上限 ")
            .append(rt.maxMemory() / 1048576).append(" MB\n")
        // 新词表、英语词频表在手机上到底加载上没有（D-004W：电脑单测过、手机正则编不过的教训）
        val nw = com.offlinetranslator.app.mt.NewWords.current
        sb.append("新词表：").append(if (nw != null) "版本 ${nw.version}，${nw.size} 条" else "没加载")
        com.offlinetranslator.app.mt.NewWords.let { if (it.phUsed > 0) sb.append("，占位符 ${it.phUsed} 句、丢了重翻 ${it.phLost} 句") }
        com.offlinetranslator.app.mt.NewWords.loadError?.let { sb.append("（加载出错：").append(it.javaClass.simpleName).append(' ').append(it.message?.take(120)).append('）') }
        sb.append('\n')
        sb.append("快模型带前文：").append(com.offlinetranslator.app.mt.VnxContext.used).append(" 句\n")
        com.offlinetranslator.app.mt.SceneTerms.let { sb.append("快模型场景术语（登机口等）没译出再翻：").append(it.vnxRetried).append(" 句，再翻还不对交混元 ").append(it.vnxToHy).append(" 句\n") }
        com.offlinetranslator.app.mt.OutputCheck.let { sb.append("译文自检没过换模型：").append(it.retries).append(" 段").append(it.last?.let { w -> "（最近一次：$w）" } ?: "").append('\n') }
        com.offlinetranslator.app.asr.EnGhost.let { sb.append("英语吵时小模型复核：").append(it.checked).append(" 段，当没听清 ").append(it.flagged).append(" 段，小模型对不上但 SenseVoice 判英语或判不出、留下 ").append(it.kept).append(" 段").append(it.last?.let { w -> "（最近一次：$w）" } ?: "").append('\n') }
        sb.append("英语词频表：").append(if (com.offlinetranslator.app.mt.EnSound.loaded) "已加载" else "没加载").append('\n')
        ctx.getExternalFilesDir("models")?.listFiles()?.sortedBy { it.name }?.let { list ->
            sb.append("已下载模型：\n")
            list.forEach { f -> sb.append("  ").append(f.name).append("  ").append(sizeOf(f) / 1048576).append(" MB\n") }
        }
        return sb.toString()
    }

    private fun sizeOf(f: File): Long = if (f.isFile) f.length() else f.listFiles()?.sumOf { sizeOf(it) } ?: 0L

    /** App 自己进程的运行日志（安卓只给读自己的，不用权限） */
    private fun logcat(since: Long): String = runCatching {
        // 录屏/连续录音的编码器每秒刷几十行（340c67d 那包最后 4000 行里 83% 是它们），先去掉再取最后 20000 行
        // 清除过：系统日志删不了，只取清除时刻之后的（logcat 认“秒.毫秒”）
        val range = if (since > 0) arrayOf("-T", "%d.%03d".format(Locale.US, since / 1000, since % 1000)) else arrayOf("-t", "60000")
        val p = ProcessBuilder("logcat", "-d", *range, "-v", "threadtime", "--pid=" + android.os.Process.myPid())
            .redirectErrorStream(true).start()
        val lines = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        lines.filterNot { isCodecNoise(it) }.takeLast(20000).joinToString("\n").takeLast(4_000_000)
    }.getOrElse { "读取运行日志失败：$it" }

    private val CODEC_TAG = Regex("^(CCodec|Codec2|C2|MediaCodec|MPEG4Writer|MediaMuxer|ACodec|OMX|BufferPool|BufferQueue|VideoBox|hw-|MediaCodecList|ColorUtils|ReflectedParamUpdater|SurfaceUtils|GraphicBuffer|Gralloc|AHardwareBuffer|AidlBufferPool|codec2)")

    /** threadtime 格式“日期 时间 进程 线程 级别 标签: 内容”：标签是编码器类的算刷屏 */
    fun isCodecNoise(line: String): Boolean {
        val parts = line.trimStart().split(Regex("\\s+"), limit = 6)
        if (parts.size < 6) return false
        return CODEC_TAG.containsMatchIn(parts[5])
    }

    private fun versionTag(ctx: Context): String = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty().substringAfterLast('-')
    }.getOrDefault("x").replace(Regex("[^A-Za-z0-9]"), "").ifEmpty { "x" }

    private fun randomTag(): String {
        val a = "abcdefghjkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        return (1..4).map { a[r.nextInt(a.length)] }.joinToString("")
    }

    private fun now() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
}
