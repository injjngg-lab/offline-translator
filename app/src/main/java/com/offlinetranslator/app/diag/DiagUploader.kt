package com.offlinetranslator.app.diag

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.offlinetranslator.app.BuildConfig
import com.offlinetranslator.app.i18n.tr
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * 把诊断包交给开发者（R71，D-001G）。
 * - 一键上传：包里带了上传凭据时（CI 从仓库密钥注入，只能往一个私有“收件箱”仓库写文件），直接传到那个仓库的 inbox/；
 * - 分享：没有凭据或上传失败时，用系统分享发到任何地方（邮件、网盘、聊天软件）兜底。
 * 包是加密的（[DiagPackage]），通道本身看不到内容。
 */
object DiagUploader {
    const val OUT_DIR = "diag-out"

    sealed class Result {
        data class Uploaded(val name: String) : Result()
        data class Failed(val reason: String) : Result()
        object NoChannel : Result()
    }

    /** CI 注入的上传凭据（异或混淆过，免得安装包里出现明文），没有时为空 */
    fun token(): String = unmask(BuildConfig.DIAG_UP)
    fun repo(): String = BuildConfig.DIAG_REPO
    fun canUpload(): Boolean = token().isNotEmpty() && repo().contains('/')

    fun upload(built: DiagPackage.Built): Result {
        if (!canUpload()) return Result.NoChannel
        return runCatching {
            val url = URL("https://api.github.com/repos/${repo()}/contents/inbox/${built.name}")
            val c = url.openConnection() as HttpURLConnection
            c.requestMethod = "PUT"
            c.connectTimeout = 20_000
            c.readTimeout = 120_000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer " + token())
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.bufferedWriter().use { w ->
                w.write("{\"message\":\"diag ${built.name}\",\"content\":\"")
                w.write(Base64.getEncoder().encodeToString(built.bytes))
                w.write("\"}")
            }
            val code = c.responseCode
            if (code == 200 || code == 201) Result.Uploaded(built.name)
            else Result.Failed(when (code) {
                401, 403 -> tr("上传凭据失效了（%d），请用“分享诊断包”发过来").format(code)
                413, 422 -> tr("诊断包太大，上传被拒（%d），可关掉“附带录音”再试").format(code)
                else -> tr("上传失败（%d），请稍后再试").format(code)
            })
        }.getOrElse { Result.Failed(tr("网络连不上，请检查网络后再试")) }
    }

    /** 写到缓存目录，调系统分享（文件名里有时间和版本，开发者好认） */
    fun shareIntent(ctx: Context, built: DiagPackage.Built): Intent {
        val dir = File(ctx.cacheDir, OUT_DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }   // 只留最新一个，不占空间
        val f = File(dir, built.name).apply { writeBytes(built.bytes) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".photos", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, tr("离线翻译诊断数据") + " " + built.name)
            putExtra(Intent.EXTRA_TEXT, tr("诊断数据已加密，只有开发者能打开。") + " " + built.summary)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, tr("分享诊断包")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private const val MASK = "ot-diag-mask-v1"

    fun mask(plain: String): String =
        plain.toByteArray().mapIndexed { i, b -> "%02x".format((b.toInt() xor MASK[i % MASK.length].code) and 0xff) }.joinToString("")

    fun unmask(hex: String): String {
        if (hex.isEmpty() || hex.length % 2 != 0) return ""
        return runCatching {
            String(ByteArray(hex.length / 2) { i ->
                ((hex.substring(i * 2, i * 2 + 2).toInt(16)) xor MASK[i % MASK.length].code).toByte()
            })
        }.getOrDefault("")
    }
}
