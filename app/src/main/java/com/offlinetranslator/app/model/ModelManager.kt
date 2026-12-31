package com.offlinetranslator.app.model

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import android.net.Uri
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.core.QualityTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** 负责模型的下载、解压、导入、删除，以及在目录里按文件名规则查找模型文件 */
class ModelManager(private val context: Context, private val settings: Settings) {

    /** App 私有文件目录（放小配置文件用） */
    fun filesDir(): java.io.File = context.filesDir

    companion object {
        /** 连续失败（期间没有任何进展）多少次后放弃 */
        const val MAX_RETRIES = 8
        private val RETRY_DELAYS_S = intArrayOf(2, 4, 8, 15, 30, 30, 60, 60)
    }

    val root: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "models").apply { mkdirs() }

    /** App 版本（带提交号） */
    val appVersion: String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .build()

    fun dirOf(pack: ModelPack) = File(root, pack.id)

    private val copiedAssets = HashSet<String>()

    /** 把 assets 里的小文件（识别热词等）复制到内部目录，返回文件路径（原生库只认文件路径）。每次启动复制一次，保证与 App 版本一致 */
    @Synchronized
    fun assetFile(name: String): File {
        val out = File(context.filesDir, "assets-copy/$name")
        if (name in copiedAssets && out.isFile) return out
        out.parentFile?.mkdirs()
        val tmp = File(out.path + ".tmp")
        context.assets.open(name).use { input -> tmp.outputStream().use { input.copyTo(it) } }
        if (!tmp.renameTo(out)) { out.delete(); if (!tmp.renameTo(out)) throw IOException(tr("无法保存 {0}", name)) }
        copiedAssets += name
        return out
    }
    fun isInstalled(pack: ModelPack) = File(dirOf(pack), ".done").exists()

    fun installedSizeMb(pack: ModelPack): Long =
        dirOf(pack).walkTopDown().filter { it.isFile }.sumOf { it.length() } / (1024 * 1024)

    fun delete(pack: ModelPack) {
        dirOf(pack).deleteRecursively()
    }

    /** 删除已下线的模型包（如上一版下载的中文 Kokoro 朗读模型），请在后台线程调用 */
    fun removeObsoletePacks() {
        ModelCatalog.OBSOLETE_PACK_IDS.forEach { id ->
            val dir = File(root, id)
            if (dir.exists()) dir.deleteRecursively()
        }
        // 翻译模型升级到 Hy-MT3：旧版下载的 Hy-MT2 文件整目录删掉（连同 .done），模型页会提示重新下载
        for (id in listOf(ModelCatalog.MT_ID, ModelCatalog.MT_HIGH_ID)) {
            val dir = File(root, id)
            if (dir.listFiles()?.any { it.name in ModelCatalog.OBSOLETE_MT_FILES } == true) dir.deleteRecursively()
        }
        // 高质量档 12-18 换成 7B 去审查版：没自定义地址、目录里是官方版原文件（按确切字节数认）的，删掉让模型页提示重新下载
        if (settings.customMtModelUrl(QualityTier.HIGH) == null) {
            File(root, ModelCatalog.MT_HIGH_ID).let { dir ->
                if (dir.listFiles()?.any { it.name.endsWith(".gguf") && it.length() == ModelCatalog.OFFICIAL_7B_BYTES } == true) dir.deleteRecursively()
            }
        }
        // 标准档 12-31 换成 Q4_0（用户选，手机上更快）：没自定义地址、目录里是官方 Q4_K_M 原文件（按确切字节数认）的，删掉让模型页提示重新下载
        if (settings.customMtModelUrl(QualityTier.STANDARD) == null) {
            File(root, ModelCatalog.MT_ID).let { dir ->
                if (dir.listFiles()?.any { it.name.endsWith(".gguf") && it.length() == ModelCatalog.OFFICIAL_18B_Q4KM_BYTES } == true) dir.deleteRecursively()
            }
        }
        // 老挝语专用翻译模型：12-17 的中译老挝微调 1.8B 已换成 MiLMMT-4B，旧目录整个删掉；以后换版本（文件名带版本号）同样删旧的
        File(root, ModelCatalog.OBSOLETE_MT_ZH2LO_ID).let { if (it.exists()) it.deleteRecursively() }
        File(root, ModelCatalog.MT_LO.id).let { dir ->
            val want = ModelCatalog.MT_LO.files.first().fileName
            val ggufs = dir.listFiles()?.filter { it.name.endsWith(".gguf") }.orEmpty()
            if (ggufs.isNotEmpty() && ggufs.none { it.name == want }) dir.deleteRecursively()
        }
        // D-021：VoxNexus 快速小模型换成成人口语微调版（文件名带版本），旧版文件整目录删掉，模型页提示重新下载
        File(root, ModelCatalog.MT_VNX.id).let { dir ->
            val want = ModelCatalog.MT_VNX.files.first().fileName
            val ggufs = dir.listFiles()?.filter { it.name.endsWith(".gguf") }.orEmpty()
            if (ggufs.isNotEmpty() && ggufs.none { it.name == want }) dir.deleteRecursively()
        }
    }

    private fun resolveUrl(url: String): String {
        val mirror = settings.githubMirror
        return if (mirror.isNotBlank() && url.startsWith("https://github.com/")) {
            mirror.trimEnd('/') + "/" + url
        } else url
    }

    /** 某个下载地址的全部候选：主地址（GitHub 地址按用户设置加加速前缀）+ 仓库 Release 镜像 */
    fun candidateUrls(url: String): List<String> {
        val list = mutableListOf(resolveUrl(url))
        val name = url.substringAfterLast('/')
        if (name in ModelCatalog.RELEASE_MIRRORED_FILES) list += ModelCatalog.RELEASE_MIRROR_BASE + name
        return list.distinct()
    }

    /**
     * 下载并安装一个模型包。progress 参数为 0..1。
     * 网络出错会自动重试（断点续传，主地址失败时轮换到镜像），没网时等网络恢复再继续；
     * onStatus 报告“网络中断，5 秒后重试”之类的状态（null 表示正常下载中）。
     * allowMetered 返回 false = 这是没经用户点的自动补下，不许用移动数据：断了 Wi‑Fi 就停（抛 [MeteredNetworkException]）。
     */
    suspend fun install(
        pack: ModelPack,
        onStatus: (String?) -> Unit = {},
        allowMetered: () -> Boolean = { true },
        progress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val dir = dirOf(pack).apply { mkdirs() }
        File(dir, ".done").delete()
        pack.files.forEachIndexed { index, f ->
            val part = File(dir, f.fileName + ".part")
            val done = File(dir, f.fileName + ".got")
            if (!done.exists()) {
                downloadWithRetry(candidateUrls(f.url), part, onStatus, allowMetered) { p -> progress((index + p) / pack.files.size) }
                if (f.archive) {
                    onStatus(tr("正在解压…"))
                    try {
                        extractTarBz2(part, dir)
                    } catch (e: Exception) {
                        if (!DownloadErrors.badArchive(e)) throw e
                        part.delete(); File(part.path + ".len").delete()
                        throw IOException(tr("下载的模型文件损坏，请重新下载"), e)
                    }
                    part.delete()
                } else {
                    val target = File(dir, f.fileName)
                    // 审查 U5：整个 GGUF 文件（不是分片）装上前看一眼文件头，坏的删掉让用户重下，免得加载时原生闪退
                    if (f.fileName.endsWith(".gguf", ignoreCase = true) && !looksLikeGguf(part)) {
                        part.delete()
                        throw IOException(tr("下载的模型文件损坏，请重新下载"))
                    }
                    target.delete()
                    if (!part.renameTo(target)) throw IOException(tr("无法保存 {0}", f.fileName))
                }
                // 多文件的包：记下已完成的文件，重试时不再重下
                if (pack.files.size > 1) done.writeText("1")
                onStatus(null)
            }
        }
        if (pack.files.any { PartJoiner.isPart(it.fileName) }) {
            onStatus(tr("正在合并文件…"))
            PartJoiner.joinParts(dir)
            onStatus(null)
        }
        cleanup(pack, dir)
        dir.listFiles()?.filter { it.name.endsWith(".got") }?.forEach { it.delete() }
        File(dir, ".done").writeText(System.currentTimeMillis().toString())
        progress(1f)
    }

    internal suspend fun downloadWithRetry(
        urls: List<String>,
        part: File,
        onStatus: (String?) -> Unit,
        allowMetered: () -> Boolean = { true },
        progress: (Float) -> Unit,
    ) {
        var failures = 0
        var urlIndex = 0
        while (true) {
            coroutineContext.ensureActive()
            // 没网时先等网络恢复（不计入失败次数）
            if (!DownloadErrors.networkAvailable(context)) {
                onStatus(tr("等待网络连接…"))
                while (!DownloadErrors.networkAvailable(context)) { coroutineContext.ensureActive(); delay(2000) }
                onStatus(null)
            }
            // 每次（重）连前都看一眼：Wi‑Fi 断了系统会切到移动数据，自动补下的几百 MB 不能接着走流量
            if (!allowMetered() && DownloadErrors.isMetered(context)) throw MeteredNetworkException()
            val before = if (part.exists()) part.length() else 0L
            try {
                download(urls[urlIndex], part, progress)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!DownloadErrors.retryable(e)) {
                    // 地址失效等：还有镜像就换镜像，否则直接报错
                    if (urlIndex < urls.size - 1) { urlIndex++; continue }
                    throw IOException(DownloadErrors.friendly(e), e)
                }
                // 这次有进展就重新计数：长时间下载中偶尔断一下不算失败
                val progressed = part.exists() && part.length() > before + 256 * 1024
                failures = if (progressed) 1 else failures + 1
                if (failures > MAX_RETRIES) {
                    throw IOException(
                        DownloadErrors.friendly(e) + tr("。已自动重试 {0} 次仍未成功，已下载的部分会保留，点“重试”从断点继续。", MAX_RETRIES), e,
                    )
                }
                // 连续失败两次就轮换下载源
                if (failures % 2 == 0 && urls.size > 1) urlIndex = (urlIndex + 1) % urls.size
                val wait = RETRY_DELAYS_S[(failures - 1).coerceAtMost(RETRY_DELAYS_S.size - 1)]
                for (left in wait downTo 1) {
                    onStatus(tr("{0}，{1} 秒后自动重试（第 {2} 次）", DownloadErrors.friendly(e), left, failures))
                    delay(1000)
                }
                onStatus(tr("正在重新连接…"))
            }
        }
    }

    /** 从手机本地导入离线翻译模型（GGUF） */
    suspend fun importMtModel(uri: Uri, mtPack: ModelPack, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val dir = dirOf(mtPack).apply { mkdirs() }
        // 按档位存成不同文件名（标准档 hy-mt3-1.8b.gguf，高质量档 hy-mt3-7b.gguf），切换档位不用删另一个
        val target = File(dir, mtPack.files.firstOrNull()?.fileName ?: "translator.gguf")
        // 审查 U5：先写临时文件、写完再改名——导入中途离开或失败时，原来能用的模型还在（原来是原地覆盖正在用的文件）
        val tmp = File(dir, target.name + ".import")
        val total = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        try { context.contentResolver.openInputStream(uri)!!.use { input ->
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(1 shl 20)
                var done = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) progress(done.toFloat() / total)
                }
            }
        } } catch (e: Throwable) { tmp.delete(); throw e }
        File(dir, ".done").delete()
        if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) { tmp.delete(); throw IOException(tr("无法保存 {0}", target.name)) } }
        removeOtherGguf(dir, target.name)
        File(dir, ".done").writeText(System.currentTimeMillis().toString())
        progress(1f)
    }

    /** 同一档位目录里只留一个翻译模型，删掉旧版的 translator.gguf 或之前导入的文件，避免占双份空间 */
    private fun removeOtherGguf(dir: File, keep: String) {
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".gguf") && it.name != keep }?.forEach { it.delete() }
    }

    private suspend fun download(url: String, part: File, progress: (Float) -> Unit) {
        val existing = if (part.exists()) part.length() else 0L
        val req = Request.Builder().url(url).apply {
            if (existing > 0) header("Range", "bytes=$existing-")
        }.build()
        val call = http.newCall(req)
        // 点暂停（协程被取消）时马上断开连接：原来要等下一块数据到来或 60 秒读超时才停，网络卡住时暂停像没反应
        val onCancel = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
        try { call.execute().use { resp ->
            if (resp.code == 416 && existing > 0) {
                // 上次其实下完了（解压到一半被杀掉）：服务器报的总长等于手里的长度，直接用，不从头重下几百 MB
                if (DownloadErrors.completeLength(resp.header("Content-Range")) == existing) { File(part.path + ".len").delete(); progress(1f); return }
                // 服务器不认这个断点：重新开始
                part.delete()
                throw HttpStatusException(416)
            }
            if (!resp.isSuccessful) throw HttpStatusException(resp.code)
            // 审查 U5：加速代理/登录页返回的网页不能当模型存下来
            if (resp.header("Content-Type").orEmpty().startsWith("text/html", ignoreCase = true)) throw HttpStatusException(502)
            var append = resp.code == 206
            // 审查 U5：续传前核对还是不是同一个文件——服务器说的起点要等于已下的长度、总长度要和上次记下的一样
            // （主地址和镜像轮换、上游换了新文件时，接着写会拼出一个坏文件并被当成“已安装”）；对不上就从头下
            val lenFile = File(part.path + ".len")
            val range = resp.header("Content-Range")?.let { Regex("bytes (\\d+)-\\d+/(\\d+)").find(it) }
            val rangeTotal = range?.groupValues?.get(2)?.toLongOrNull()
            if (append) {
                val known = runCatching { lenFile.readText().trim().toLong() }.getOrNull()
                val startOk = range == null || range.groupValues[1].toLongOrNull() == existing
                if (!startOk || (known != null && rangeTotal != null && known != rangeTotal)) {
                    part.delete(); lenFile.delete()
                    throw HttpStatusException(416)
                }
            }
            if (!append) part.delete()
            val body = resp.body ?: throw IOException(tr("下载内容为空"))
            val start = if (append) existing else 0L
            val total = rangeTotal ?: body.contentLength().let { if (it > 0) it + start else -1L }
            if (total > 0) runCatching { lenFile.writeText(total.toString()) }
            body.byteStream().use { input ->
                FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = start
                    var lastReport = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0 && done - lastReport > 512 * 1024) {
                            lastReport = done
                            progress(done.toFloat() / total)
                        }
                    }
                    // 连接被提前关闭但没有报错：文件不完整，当作网络中断重试
                    if (total > 0 && done < total) throw java.io.EOFException(tr("连接提前关闭（{0}/{1}）", done, total))
                }
            }
            lenFile.delete()
        } } catch (e: IOException) {
            // 连接是被暂停打断的：按“已取消”收尾，不当成网络错误去重试
            coroutineContext.ensureActive()
            throw e
        } finally { onCancel?.dispose() }
    }

    /** 没装好的包在手机里占了多少（下了一半、解压到一半的文件）；装好了返回 0 */
    fun unfinishedMb(pack: ModelPack): Long = if (isInstalled(pack)) 0L else installedSizeMb(pack)

    /** 不压缩的翻译模型（GGUF）开头四个字节固定是 GGUF；不是就说明下到的不是模型（错误页、被截断后拼错的文件） */
    internal fun looksLikeGguf(f: File): Boolean = runCatching {
        f.inputStream().use { s -> val b = ByteArray(4); s.read(b) == 4 && String(b, Charsets.US_ASCII) == "GGUF" }
    }.getOrDefault(false)

    private suspend fun extractTarBz2(archive: File, destDir: File) {
        val canonicalDest = destDir.canonicalPath + File.separator
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(archive.inputStream(), 1 shl 16))).use { tar ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = tar.nextEntry ?: break
                val out = File(destDir, entry.name)
                // 防止压缩包里的路径跳出模型目录
                if (!out.canonicalPath.startsWith(canonicalDest)) continue
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { tar.copyTo(it, 1 shl 16) }
                }
            }
        }
    }

    /** 删掉测试音频和已有压缩版本时的未压缩大文件，节省空间 */
    private fun cleanup(pack: ModelPack, dir: File) {
        dir.walkTopDown().filter { it.isDirectory && it.name == "test_wavs" }.toList().forEach { it.deleteRecursively() }
        // 翻译模型换版本时文件名不同（如老挝语专用的 mt-lo-<版本>.gguf），装好新的就删掉旧的
        if (ModelCatalog.isMtPack(pack) || pack.id == ModelCatalog.MT_LO.id || pack.id == ModelCatalog.MT_PLAMO.id || pack.id == ModelCatalog.MT_VNX.id || pack.id == ModelCatalog.MT_VNX_BASE.id) {
            pack.files.firstOrNull()?.let { removeOtherGguf(dir, it.fileName) }
        }
        if (pack.id.startsWith("asr-")) {
            val files = dir.walkTopDown().filter { it.isFile && it.name.endsWith(".onnx") }.toList()
            for (f in files) {
                if (f.name.contains(".int8.")) continue
                val int8 = File(f.parentFile, f.name.removeSuffix(".onnx") + ".int8.onnx")
                if (int8.exists() && !f.name.startsWith("decoder")) f.delete()
            }
        }
    }

    // ---------- 按规则查找文件 ----------

    fun findFile(pack: ModelPack, predicate: (File) -> Boolean): File? =
        dirOf(pack).walkTopDown().filter { it.isFile && predicate(it) }.sortedBy { it.path.length }.firstOrNull()

    fun findDir(pack: ModelPack, name: String): File? =
        dirOf(pack).walkTopDown().firstOrNull { it.isDirectory && it.name == name }

    /** 优先找压缩版（int8），没有就用普通版 */
    fun findOnnx(pack: ModelPack, prefix: String): File? =
        findFile(pack) { it.name.startsWith(prefix) && it.name.endsWith(".int8.onnx") }
            ?: findFile(pack) { it.name.startsWith(prefix) && it.name.endsWith(".onnx") }
}
