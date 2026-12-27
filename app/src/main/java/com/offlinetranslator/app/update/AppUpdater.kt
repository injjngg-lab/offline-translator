package com.offlinetranslator.app.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.model.DownloadErrors
import com.offlinetranslator.app.model.ModelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** 更新流程的状态（界面直接读） */
sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data object UpToDate : UpdateState()
    /** mismatch = 新包签名和手机上的不同，只能卸载再装 */
    data class Available(val info: UpdateInfo, val mismatch: Boolean) : UpdateState()
    data class Downloading(val info: UpdateInfo, val progress: Float, val status: String?) : UpdateState()
    /** 已下好、校验过，等系统安装页 */
    data class Ready(val info: UpdateInfo, val file: File) : UpdateState()
    /** 等用户在系统设置里允许“安装未知应用”，回来自动接着装 */
    data class NeedPermission(val info: UpdateInfo, val file: File) : UpdateState()
    data class Failed(val message: String) : UpdateState()
}

/**
 * App 内更新（R63，D-001U）：查 release apk-latest 上的 update.json → 有新版弹窗 → App 里下载（断点续传、SHA-256 校验）
 * → 调起系统安装页（用户点“安装”）。已下载的模型、设置都在应用数据里，覆盖安装不受影响。
 *
 * 用系统安装页（ACTION_VIEW + FileProvider）而不是 PackageInstaller 会话：小米等国产系统的会话安装常出“会话被放弃/预批准失效”，
 * 系统安装页各家都能用。
 */
object AppUpdater {
    const val RELEASE_BASE = "https://github.com/injjngg-lab/offline-translator/releases/download/apk-latest/"
    private const val PREFS = "app-update"

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    /** 是否弹出更新窗口（自动检查发现新版、或用户点了“检查更新”） */
    var dialogVisible by mutableStateOf(false)
        private set

    /** 对话正在进行（在听、在翻、在念）：下载好了也先不自己跳去系统安装页，等用户空下来在弹窗里点安装 */
    @Volatile var isBusy: () -> Boolean = { false }

    /** 最近一次查到的服务器上最新版（“已是最新版”里显示，方便核对） */
    var lastRemote: UpdateInfo? = null
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    /** 用户点了“现在更新”：下完直接调起安装页 */
    @Volatile private var installWhenReady = false
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).followRedirects(true).build()
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun autoCheckEnabled(c: Context) = prefs(c).getBoolean("auto", true)
    fun setAutoCheck(c: Context, on: Boolean) = prefs(c).edit().putBoolean("auto", on).apply()

    fun installedCode(c: Context): Long = runCatching {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    }.getOrDefault(0L)

    fun installedName(c: Context): String =
        runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull().orEmpty()

    /** 手机上这个 App 的签名证书 SHA-256（小写十六进制） */
    fun installedCerts(c: Context): List<String> = runCatching {
        val pm = c.packageManager
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        sigs.orEmpty().map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }
    }.getOrDefault(emptyList())

    /** 打开 App 时调用：开着自动检查、离上次检查够久、有网，才后台查一次；有新版才弹窗 */
    fun autoCheck(c: Context, models: ModelManager) {
        val ctx = c.applicationContext
        restorePending(ctx)
        // 正在下载、已下好等安装时不重查，免得把进度冲掉
        if (state is UpdateState.Downloading || state is UpdateState.Ready || state is UpdateState.NeedPermission) return
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (!UpdateRules.autoCheckAllowed(installedCode(ctx), p.getLong("lastCheck", 0L), now, autoCheckEnabled(ctx))) return
        if (!DownloadErrors.networkAvailable(ctx)) return
        check(ctx, models, manual = false)
    }

    /** manual = 用户在设置里点“检查更新”：查不到也告诉用户结果 */
    fun check(c: Context, models: ModelManager, manual: Boolean) {
        val ctx = c.applicationContext
        if (job?.isActive == true) { if (manual) dialogVisible = state !is UpdateState.Checking; return }
        if (manual) state = UpdateState.Checking
        job = scope.launch {
            try {
                val info = fetchInfo(models)
                prefs(ctx).edit().putLong("lastCheck", System.currentTimeMillis()).apply()
                // 联网翻译默认模型名随更新说明下来（不管有没有新版都存）
                runCatching { com.offlinetranslator.app.core.Settings(ctx).setRemoteModels(info.llmModels) }
                val newer = UpdateRules.isNewer(info, installedCode(ctx), UpdateRules.shaOf(installedName(ctx)))
                lastRemote = info
                if (!newer) {
                    state = if (manual) UpdateState.UpToDate else UpdateState.Idle
                    return@launch
                }
                val skipped = prefs(ctx).getLong("skipped", 0L)
                state = UpdateState.Available(info, UpdateRules.signatureMismatch(info, installedCerts(ctx)))
                dialogVisible = manual || skipped != info.versionCode
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = if (manual) UpdateState.Failed(tr("检查更新失败：{0}", DownloadErrors.friendly(e))) else UpdateState.Idle
            }
        }
    }

    private fun fetchInfo(models: ModelManager): UpdateInfo {
        var last: Exception? = null
        // 版本说明很小：先直连 GitHub（加速镜像可能缓存旧文件，导致明明有新版却说已是最新），失败再走加速前缀；
        // 带时间戳参数，绕开沿途缓存
        val direct = RELEASE_BASE + "update.json"
        val urls = (listOf(direct) + models.candidateUrls(direct)).distinct()
        for (base in urls) {
            val url = base + "?t=" + System.currentTimeMillis()
            try {
                http.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use { r ->
                    if (!r.isSuccessful) throw com.offlinetranslator.app.model.HttpStatusException(r.code)
                    return UpdateInfo.parse(r.body?.string() ?: throw IOException(tr("下载内容为空")))
                }
            } catch (e: Exception) { last = e }
        }
        throw last ?: IOException(tr("下载失败"))
    }

    /** “现在更新”：下载（已下好就直接装） */
    fun startUpdate(c: Context, models: ModelManager) {
        val ctx = c.applicationContext
        // 签名不同要卸载重装的标记：取消下载回到“有新版本”时要带回来（全方位再审查 12-27：以前丢了，弹窗不再提示要卸载）
        val mismatch = (state as? UpdateState.Available)?.mismatch ?: false
        val info = when (val s = state) {
            is UpdateState.Available -> s.info
            is UpdateState.Ready -> { install(ctx, s.info, s.file); return }
            is UpdateState.NeedPermission -> { install(ctx, s.info, s.file); return }
            else -> return
        }
        installWhenReady = true
        job?.cancel()
        job = scope.launch {
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, "offline-translator-${info.versionCode}.apk")
            // 旧版本留下的安装包删掉
            dir.listFiles()?.filter { !it.name.startsWith("offline-translator-${info.versionCode}.") }?.forEach { it.delete() }
            try {
                if (!(target.exists() && verify(target, info))) {
                    target.delete()
                    val part = File(dir, target.name + ".part")
                    state = UpdateState.Downloading(info, 0f, null)
                    models.downloadWithRetry(
                        models.candidateUrls(RELEASE_BASE + info.apkName), part,
                        onStatus = { st -> (state as? UpdateState.Downloading)?.let { state = it.copy(status = st) } },
                    ) { p -> (state as? UpdateState.Downloading)?.let { state = it.copy(progress = p) } }
                    if (!verify(part, info)) {
                        part.delete()
                        throw IOException(tr("安装包校验没通过（可能服务器上刚换了新包），请再点一次更新"))
                    }
                    if (!part.renameTo(target)) throw IOException(tr("无法保存 {0}", target.name))
                }
                state = UpdateState.Ready(info, target)
                dialogVisible = true
                if (installWhenReady && !isBusy()) install(ctx, info, target)
            } catch (e: CancellationException) {
                state = UpdateState.Available(info, mismatch)
            } catch (e: Exception) {
                state = UpdateState.Failed(e.message?.takeIf { com.offlinetranslator.app.i18n.L10n.looksFriendly(it) } ?: DownloadErrors.friendly(e))
            }
        }
    }

    private fun verify(f: File, info: UpdateInfo): Boolean {
        if (info.size > 0 && f.length() != info.size) return false
        if (info.sha256.isBlank()) return true
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return hex(md.digest()) == info.sha256
    }

    /** 调起系统安装页；还没允许“安装未知应用”就先带去系统设置，回来（onResume）自动接着装 */
    fun install(c: Context, info: UpdateInfo, file: File) {
        if (!c.packageManager.canRequestPackageInstalls()) {
            state = UpdateState.NeedPermission(info, file)
            // 打开“允许安装未知应用”时系统常会把 App 整个重启：记下来，回来还能接着装
            prefs(c).edit().putString("pending", info.toJson()).putLong("pendingAt", System.currentTimeMillis()).apply()
            runCatching {
                c.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return
        }
        state = UpdateState.Ready(info, file)
        installWhenReady = false
        clearPending(c)
        runCatching {
            val uri = FileProvider.getUriForFile(c, c.packageName + ".photos", file)
            c.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { state = UpdateState.Failed(tr("打不开系统安装页，请到下载页手动安装")) }
    }

    /** 回到 App 时：刚从“安装未知应用”设置回来、已经允许了，就接着装 */
    fun onResume(c: Context, models: ModelManager? = null) {
        // 每次回到 App 都看一下（有节流）：安卓常常不重新创建页面，只在冷启动时查会漏掉新版
        if (models != null) autoCheck(c, models)
        val s = state
        if (s is UpdateState.NeedPermission && c.packageManager.canRequestPackageInstalls()) {
            dialogVisible = true
            install(c.applicationContext, s.info, s.file)
        }
    }

    private fun clearPending(c: Context) = prefs(c).edit().remove("pending").remove("pendingAt").apply()

    /** 从“安装未知应用”设置回来时进程已经被重启过（状态没了）：按记下的包接着装，不用再等下次检查更新 */
    private fun restorePending(ctx: Context) {
        if (state !is UpdateState.Idle || job?.isActive == true) return
        val p = prefs(ctx)
        val saved = p.getString("pending", null) ?: return
        if (!UpdateRules.pendingValid(p.getLong("pendingAt", 0L), System.currentTimeMillis())) { clearPending(ctx); return }
        job = scope.launch {
            val info = runCatching { UpdateInfo.parse(saved) }.getOrNull()
            val file = info?.let { File(File(ctx.cacheDir, "updates"), "offline-translator-${it.versionCode}.apk") }
            if (info == null || file == null || info.versionCode <= installedCode(ctx) || !file.exists() || !verify(file, info)) {
                clearPending(ctx)
                return@launch
            }
            dialogVisible = true
            if (ctx.packageManager.canRequestPackageInstalls()) {
                state = UpdateState.Ready(info, file)
                if (!isBusy()) install(ctx, info, file)
            } else {
                state = UpdateState.NeedPermission(info, file)
            }
        }
    }

    fun showDialog() { dialogVisible = true }

    /** “以后再说”：这一版不再自动弹（设置里点“检查更新”仍能装）；下载中的继续在后台下 */
    fun dismiss(c: Context) {
        dialogVisible = false
        clearPending(c)
        (state as? UpdateState.Available)?.let { prefs(c).edit().putLong("skipped", it.info.versionCode).apply() }
        if (state is UpdateState.UpToDate || state is UpdateState.Failed) state = UpdateState.Idle
        installWhenReady = false
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
