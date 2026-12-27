package com.offlinetranslator.app.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** 有没有能上网的连接：没网时直接走离线，不去白等联网超时 */
object Network {
    fun isOnline(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)
}
