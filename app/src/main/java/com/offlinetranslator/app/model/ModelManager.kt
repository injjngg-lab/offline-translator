package com.offlinetranslator.app.model

import android.content.Context
import android.net.Uri
import com.offlinetranslator.app.core.Settings
import kotlinx.coroutines.Dispatchers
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

    val root: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "models").apply { mkdirs() }

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun dirOf(pack: ModelPack) = File(root, pack.id)
    fun isInstalled(pack: ModelPack) = File(dirOf(pack), ".done").exists()

    fun installedSizeMb(pack: ModelPack): Long =
        dirOf(pack).walkTopDown().filter { it.isFile }.sumOf { it.length() } / (1024 * 1024)

    fun delete(pack: ModelPack) {
        dirOf(pack).deleteRecursively()
    }

    /** 删除已下线的模型包（如旧版下载的中文 Matcha 朗读模型），请在后台线程调用 */
    fun removeObsoletePacks() {
        ModelCatalog.OBSOLETE_PACK_IDS.forEach { id ->
            val dir = File(root, id)
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    private fun resolveUrl(url: String): String {
        val mirror = settings.githubMirror
        return if (mirror.isNotBlank() && url.startsWith("https://github.com/")) {
            mirror.trimEnd('/') + "/" + url
        } else url
    }

    /** 下载并安装一个模型包。progress 参数为 0..1；支持断点续传 */
    suspend fun install(pack: ModelPack, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val dir = dirOf(pack).apply { mkdirs() }
        File(dir, ".done").delete()
        pack.files.forEachIndexed { index, f ->
            val part = File(dir, f.fileName + ".part")
            download(resolveUrl(f.url), part) { p -> progress((index + p) / pack.files.size) }
            if (f.archive) {
                extractTarBz2(part, dir)
                part.delete()
            } else {
                val target = File(dir, f.fileName)
                target.delete()
                if (!part.renameTo(target)) throw IOException("无法保存 ${f.fileName}")
            }
        }
        cleanup(pack, dir)
        File(dir, ".done").writeText(System.currentTimeMillis().toString())
        progress(1f)
    }

    /** 从手机本地导入离线翻译模型（GGUF） */
    suspend fun importMtModel(uri: Uri, mtPack: ModelPack, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val dir = dirOf(mtPack).apply { mkdirs() }
        File(dir, ".done").delete()
        // 按档位存成不同文件名（标准档 hy-mt2-1.8b.gguf，高质量档 hy-mt2-7b.gguf），切换档位不用删另一个
        val target = File(dir, mtPack.files.firstOrNull()?.fileName ?: "translator.gguf")
        val total = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        context.contentResolver.openInputStream(uri)!!.use { input ->
            FileOutputStream(target).use { out ->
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
        }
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
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("下载失败（HTTP ${resp.code}）：$url")
            val append = resp.code == 206
            if (!append) part.delete()
            val body = resp.body ?: throw IOException("下载内容为空：$url")
            val start = if (append) existing else 0L
            val total = body.contentLength().let { if (it > 0) it + start else -1L }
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
                }
            }
        }
    }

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
        if (ModelCatalog.isMtPack(pack)) {
            pack.files.firstOrNull()?.let { removeOtherGguf(dir, it.fileName) }
        }
        if (pack.id == ModelCatalog.TTS_KOKORO_ZH.id) {
            // jieba 词典：sherpa-onnx 1.12.15 起中文分词不再需要 dict/；英式英语词典也用不到
            dir.walkTopDown().filter { it.isDirectory && it.name == "dict" }.toList().forEach { it.deleteRecursively() }
            dir.walkTopDown().filter { it.isFile && it.name == "lexicon-gb-en.txt" }.toList().forEach { it.delete() }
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
