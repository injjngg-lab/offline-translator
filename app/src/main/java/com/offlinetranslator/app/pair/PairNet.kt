package com.offlinetranslator.app.pair

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 双机对话的连接方式（R105）：
 * - 这台手机连着 Wi-Fi：对方连同一个 Wi-Fi，扫一个码就进；
 * - 没连 Wi-Fi：自动开一个“只给本机用”的临时热点（LocalOnlyHotspot，不共享流量、不用上网），
 *   对方先扫热点码连上，再扫页面码。热点名和密码每次随机，结束就关。
 */
object PairNet {
    /** 对方要扫的热点（只有开了临时热点才有） */
    data class Hotspot(val ssid: String, val pass: String, val sae: Boolean) {
        /** 安卓相机、iPhone 相机都认的 Wi-Fi 二维码格式 */
        val qr: String get() = wifiQr(ssid, pass, sae)
    }

    fun onWifi(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        return cm.allNetworks.any { n -> cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    }

    /**
     * 本机在局域网/热点上的地址。热点开着时优先热点那块网卡（对方连的是它），
     * 否则用 Wi-Fi 网卡；都没有就用任何一个内网地址。
     */
    fun localAddress(preferHotspot: Boolean): String? {
        val all = try { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() } catch (e: Exception) { emptyList() }
        val cands = all.filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }.flatMap { nif ->
            nif.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { nif.name to it.hostAddress!! }
        }
        return pickAddress(cands, preferHotspot)
    }

    /** 从（网卡名, 地址）里挑一个；单独拿出来好测 */
    fun pickAddress(cands: List<Pair<String, String>>, preferHotspot: Boolean): String? {
        fun isAp(n: String) = n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") ||
            (n.startsWith("wlan") && n != "wlan0")
        fun isWifi(n: String) = n == "wlan0"
        val order = if (preferHotspot) listOf(::isAp, ::isWifi) else listOf(::isWifi, ::isAp)
        for (f in order) cands.firstOrNull { f(it.first) }?.let { return it.second }
        // 移动数据网卡（rmnet/ccmni）的内网地址对方连不上，别选
        return cands.firstOrNull { !it.first.startsWith("rmnet") && !it.first.startsWith("ccmni") }?.second
    }

    fun wifiQr(ssid: String, pass: String, sae: Boolean): String {
        fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
        return "WIFI:T:${if (sae) "SAE" else "WPA"};S:${esc(ssid)};P:${esc(pass)};;"
    }

    /** 正开着的临时热点；[stopHotspot] 关掉 */
    @Volatile private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    /**
     * 开临时热点。要先有权限：安卓 13+ 附近的 Wi-Fi 设备，12 及以下精确位置（系统规定，不读位置）。
     * 结果在主线程回调：成功给热点名密码，失败给 null（例如系统不让同时开、已经开着别的热点）。
     */
    @SuppressLint("MissingPermission")
    fun startHotspot(ctx: Context, done: (Hotspot?) -> Unit) {
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java) ?: return done(null)
        reservation?.let { r -> return done(fromReservation(r)) }
        try {
            wm.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(r: WifiManager.LocalOnlyHotspotReservation) {
                    reservation = r
                    done(fromReservation(r))
                }
                override fun onStopped() { reservation = null }
                override fun onFailed(reason: Int) { reservation = null; done(null) }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            // 没权限、系统不支持
            done(null)
        }
    }

    fun stopHotspot() {
        try { reservation?.close() } catch (_: Exception) {}
        reservation = null
    }

    val hotspotOn: Boolean get() = reservation != null

    @Suppress("DEPRECATION")
    private fun fromReservation(r: WifiManager.LocalOnlyHotspotReservation): Hotspot? = try {
        if (Build.VERSION.SDK_INT >= 30) {
            val c = r.softApConfiguration
            val ssid: String? = if (Build.VERSION.SDK_INT >= 33) c.wifiSsid?.toString()?.trim('"') else c.ssid
            val sae = c.securityType == SoftApConfiguration.SECURITY_TYPE_WPA3_SAE
            if (ssid.isNullOrEmpty()) null else Hotspot(ssid, c.passphrase ?: "", sae)
        } else {
            val c = r.wifiConfiguration
            if (c == null) null else Hotspot(c.SSID.trim('"'), c.preSharedKey?.trim('"') ?: "", false)
        }
    } catch (e: Exception) { null }

    /** 开热点要的运行时权限 */
    fun hotspotPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(android.Manifest.permission.NEARBY_WIFI_DEVICES)
    else arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
}
