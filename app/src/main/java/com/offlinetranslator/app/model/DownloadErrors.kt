package com.offlinetranslator.app.model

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
        if (isNoSpace(e)) return "手机存储空间不足，请清理出空间后再下载"
        return when (e) {
            is HttpStatusException -> when (e.code) {
                404, 410 -> "下载地址已失效（服务器上找不到这个文件）"
                401, 403, 451 -> "下载源拒绝访问（HTTP ${e.code}），可能是所在地区限制"
                416 -> "断点续传位置无效，将重新下载"
                429 -> "下载源繁忙，请求太频繁"
                else -> if (e.code >= 500) "下载源服务器暂时出错（HTTP ${e.code}）" else "下载失败（HTTP ${e.code}）"
            }
            is UnknownHostException -> "连不上下载服务器（可能断网或域名无法解析）"
            is SocketTimeoutException, is InterruptedIOException -> "网络太慢，连接超时"
            is SSLException -> "安全连接中断"
            is ConnectException, is NoRouteToHostException -> "连不上下载服务器"
            // “Software caused connection abort”“Connection reset”等：常见于切换网络、锁屏或系统省电掐断连接
            is SocketException, is EOFException -> "网络连接中断"
            else -> e.cause?.let { friendly(it) } ?: (e.message?.takeIf { it.any { c -> c.code > 127 } } ?: "下载失败")
        }
    }

    private fun isNoSpace(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            val m = t.message ?: ""
            if ("ENOSPC" in m || "No space left" in m) return true
            t = t.cause
        }
        return false
    }

    fun networkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
