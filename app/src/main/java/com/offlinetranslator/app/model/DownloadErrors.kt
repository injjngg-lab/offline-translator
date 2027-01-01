package com.offlinetranslator.app.model

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** 服务器返回了非 2xx 状态码 */
class HttpStatusException(val code: Int) : IOException("HTTP $code")

/** 自动补下途中换到了移动数据等计费网络：先停下，不算失败；已下的部分留着，下次自动接着下 */
class MeteredNetworkException : IOException("metered")

/** 把下载异常翻译成用户看得懂的中文，并判断值不值得自动重试 */
object DownloadErrors {

    /** 网络类错误（断线、超时、被系统掐断连接）和服务器临时错误值得重试；地址失效、空间不足不值得 */
    fun retryable(e: Throwable): Boolean = when (e) {
        is HttpStatusException -> e.code == 408 || e.code == 416 || e.code == 429 || e.code >= 500
        is UnknownHostException, is SocketException, is SocketTimeoutException, is SSLException,
        is EOFException, is InterruptedIOException, is ConnectException, is NoRouteToHostException -> true
        is IOException -> !isNoSpace(e) && e.cause?.let { retryable(it) } != false
        else -> false
    }

    fun friendly(e: Throwable): String {
        if (isNoSpace(e)) return tr("手机存储空间不足，请清理出空间后再下载")
        return when (e) {
            is HttpStatusException -> when (e.code) {
                404, 410 -> tr("下载地址已失效（服务器上找不到这个文件）")
                401, 403, 451 -> tr("下载源拒绝访问（HTTP {0}），可能是所在地区限制", e.code)
                416 -> tr("断点续传位置无效，将重新下载")
                429 -> tr("下载源繁忙，请求太频繁")
                else -> if (e.code >= 500) tr("下载源服务器暂时出错（HTTP {0}）", e.code) else tr("下载失败（HTTP {0}）", e.code)
            }
            is UnknownHostException -> tr("连不上下载服务器（可能断网或域名无法解析）")
            is SocketTimeoutException, is InterruptedIOException -> tr("网络太慢，连接超时")
            is SSLException -> tr("安全连接中断")
            is ConnectException, is NoRouteToHostException -> tr("连不上下载服务器")
            // “Software caused connection abort”“Connection reset”等：常见于切换网络、锁屏或系统省电掐断连接
            is SocketException, is EOFException -> tr("网络连接中断")
            else -> e.cause?.let { friendly(it) } ?: (e.message?.takeIf { com.offlinetranslator.app.i18n.L10n.looksFriendly(it) } ?: tr("下载失败"))
        }
    }

    /**
     * 出错后用户接下来该做什么（清单第二轮 E3：出错提示要告诉用户怎么办）。界面上另有“重试”按钮的地方用 [withNext]。
     * 空间不足的说法本身已经写了怎么办，这里不再加。
     */
    fun nextStep(e: Throwable): String {
        if (isNoSpace(e)) return ""
        return when (e) {
            is HttpStatusException -> when (e.code) {
                404, 410 -> tr("请把 App 更新到最新版再下载")
                401, 403, 451 -> tr("换个网络（比如从手机流量换到 Wi‑Fi）后点“重试”")
                416 -> tr("点“重试”重新下载")
                else -> if (e.code == 429 || e.code >= 500) tr("过几分钟再点“重试”") else tr("点“重试”；还不行就换个网络再试")
            }
            is UnknownHostException, is ConnectException, is NoRouteToHostException, is SocketTimeoutException,
            is InterruptedIOException, is SSLException, is SocketException, is EOFException ->
                tr("检查网络后点“重试”，已下载的部分会保留")
            else -> e.cause?.let { nextStep(it) } ?: tr("点“重试”；还不行就换个网络再试")
        }
    }

    /** 出错原因 + 接下来怎么办 */
    fun withNext(e: Throwable): String = friendly(e).let { f -> nextStep(e).let { n -> if (n.isEmpty()) f else tr("{0}。{1}", f, n) } }

    /** 解压出错是不是压缩包本身坏了：是的话要删掉重下（留着的话每次重试都接着解同一个坏包，永远装不上）。空间不够、被取消不算 */
    fun badArchive(e: Throwable): Boolean =
        e is Exception && e !is kotlinx.coroutines.CancellationException && !isNoSpace(e)

    private fun isNoSpace(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            val m = t.message ?: ""
            if ("ENOSPC" in m || "No space left" in m) return true
            t = t.cause
        }
        return false
    }

    /** 416 响应里的“Content-Range: bytes 星号/总长”，取总长；没有返回 null */
    fun completeLength(contentRange: String?): Long? =
        contentRange?.let { Regex("bytes \\*/(\\d+)").find(it) }?.groupValues?.get(1)?.toLongOrNull()

    /** 现在用的是移动数据等计费网络：不经用户同意的自动下载先不下 */
    fun isMetered(context: Context): Boolean =
        runCatching { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered }.getOrNull() ?: false

    fun networkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
