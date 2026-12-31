package com.offlinetranslator.app.diag

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import java.io.File

/**
 * 收音环境和手机状态（R115，用户 12-27“加上”）：
 * - `env` 行：开麦时这次收音实际走的哪个麦克风（只记类型：手机自带/有线/蓝牙…，不记设备名字）、系统有没有给这路录音加降噪/自动音量/回声消除、
 *   蓝牙耳机连没连、系统音频模式；收音途中变了（比如中途连上蓝牙）再记一行；
 * - `sys` 行：收音期间每 [PERIOD_MS] 记一次发热、电量和电流、内存、处理器有没有被系统降速、本 App 用了多少处理器。
 * 只读系统状态，不改任何设置；不读任何个人信息（设备名、账号、位置都不碰）；出错只丢记录。
 */
object DiagSys {
    const val PERIOD_MS = 30_000L

    @Volatile private var app: Context? = null
    @Volatile private var rec: AudioRecord? = null
    @Volatile private var thread: Thread? = null
    @Volatile private var lastEnv: Map<String, Any?>? = null
    private var lastCpuMs = 0L
    private var lastWallMs = 0L

    fun init(ctx: Context) { app = ctx.applicationContext }

    /** 开麦：记一行收音环境，之后每半分钟记一行手机状态，直到 [end] */
    fun begin(record: AudioRecord?, micWall: Long) {
        end()
        rec = record
        lastEnv = null
        lastCpuMs = android.os.Process.getElapsedCpuTime(); lastWallMs = System.currentTimeMillis()
        thread = Thread({
            val me = Thread.currentThread()
            runCatching {
                // 麦克风刚开时系统可能还没定好走哪一路，等一小会儿再读
                Thread.sleep(300)
                var n = 0
                while (thread === me) {
                    envRow(micWall)
                    sysRow(micWall, n++)
                    Thread.sleep(PERIOD_MS)
                }
            }
        }, "diag-sys").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    fun end() {
        val t = thread
        thread = null
        rec = null
        t?.interrupt()
    }

    private fun envRow(micWall: Long) = runCatching {
        val m = env(rec, app) + mapOf("micWall" to micWall)
        val cmp = m - "micWall"
        if (cmp == lastEnv) return@runCatching
        lastEnv = cmp
        DiagJournal.record("env", m)
    }

    private fun sysRow(micWall: Long, n: Int) = runCatching {
        val ctx = app ?: return@runCatching
        DiagJournal.record("sys", sys(ctx) + mapOf("micWall" to micWall, "n" to n))
    }

    fun deviceType(t: Int): String = when (t) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "builtin_mic"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired_headset"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "usb"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bluetooth_sco"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "bluetooth_a2dp"
        26 -> "ble_headset"   // TYPE_BLE_HEADSET（安卓 12 起才有这个常量）
        AudioDeviceInfo.TYPE_TELEPHONY -> "telephony"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "builtin_speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "earpiece"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired_headphones"
        else -> "type$t"
    }

    /** 这次收音的环境。[record] 为空（测试里喂的声音）时只有系统那部分 */
    fun env(record: AudioRecord?, ctx: Context?): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>()
        if (record != null) {
            runCatching { record.routedDevice }.getOrNull()?.let { d ->
                m["mic"] = deviceType(d.type)
                // 麦克风在机身上的位置/朝向只有部分手机给；地址常是 bottom/back 这类位置词，蓝牙设备的地址是硬件编号，不记
                if (d.type == AudioDeviceInfo.TYPE_BUILTIN_MIC) m["micAddress"] = d.address.take(24).ifBlank { null }
                m["micRates"] = d.sampleRates.takeIf { it.isNotEmpty() }?.joinToString(",")
                m["micChannels"] = d.channelCounts.takeIf { it.isNotEmpty() }?.joinToString(",")
            }
            m["preferred"] = runCatching { record.preferredDevice }.getOrNull()?.let { deviceType(it.type) }
            m["source"] = runCatching { record.audioSource }.getOrNull()
            m["rate"] = runCatching { record.sampleRate }.getOrNull()
            m["bufFrames"] = runCatching { record.bufferSizeInFrames }.getOrNull()
            val sid = runCatching { record.audioSessionId }.getOrNull()
            m["nsAvailable"] = runCatching { NoiseSuppressor.isAvailable() }.getOrNull()
            m["agcAvailable"] = runCatching { AutomaticGainControl.isAvailable() }.getOrNull()
            m["aecAvailable"] = runCatching { AcousticEchoCanceler.isAvailable() }.getOrNull()
            if (Build.VERSION.SDK_INT >= 29) runCatching { record.activeRecordingConfiguration }.getOrNull()?.let { c ->
                // 系统实际加在这路录音上的处理（厂商可能自己加降噪/自动音量，App 没要也会有）
                m["effects"] = c.effects.joinToString(",") { effectName(it.type) }.ifBlank { "none" }
                m["clientEffects"] = c.clientEffects.joinToString(",") { effectName(it.type) }.ifBlank { "none" }
                m["silenced"] = c.isClientSilenced
                m["actualSource"] = c.audioSource
                m["actualRate"] = c.format?.sampleRate
                m["actualChannels"] = c.format?.channelCount
                m["sessionMatches"] = sid?.let { it == c.clientAudioSessionId }
            }
        }
        val am = ctx?.getSystemService(AudioManager::class.java)
        if (am != null) {
            m["mode"] = runCatching { am.mode }.getOrNull()
            m["micMute"] = runCatching { am.isMicrophoneMute }.getOrNull()
            m["scoOn"] = runCatching { @Suppress("DEPRECATION") am.isBluetoothScoOn }.getOrNull()
            m["musicActive"] = runCatching { am.isMusicActive }.getOrNull()
            runCatching {
                // 连着哪些输入/输出设备：只记类型，名字不记
                m["inputs"] = am.getDevices(AudioManager.GET_DEVICES_INPUTS).map { deviceType(it.type) }.distinct().joinToString(",")
                m["outputs"] = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { deviceType(it.type) }.distinct().joinToString(",")
            }
            if (Build.VERSION.SDK_INT >= 29) m["otherRecorders"] = runCatching { am.activeRecordingConfigurations.size - 1 }.getOrNull()?.coerceAtLeast(0)
        }
        return m
    }

    private fun effectName(type: java.util.UUID): String = when (type) {
        android.media.audiofx.AudioEffect.EFFECT_TYPE_NS -> "ns"
        android.media.audiofx.AudioEffect.EFFECT_TYPE_AGC -> "agc"
        android.media.audiofx.AudioEffect.EFFECT_TYPE_AEC -> "aec"
        else -> type.toString().take(8)
    }

    /** 这一刻的手机状态 */
    fun sys(ctx: Context): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>()
        val pm = ctx.getSystemService(PowerManager::class.java)
        if (pm != null) {
            if (Build.VERSION.SDK_INT >= 29) m["thermal"] = runCatching { pm.currentThermalStatus }.getOrNull()
            // 离“系统开始严重限速”还有多远（1.0 = 到了），部分手机不给
            if (Build.VERSION.SDK_INT >= 30) m["headroom"] = runCatching { pm.getThermalHeadroom(10) }.getOrNull()?.takeIf { !it.isNaN() }?.let { r2(it.toDouble()) }
            m["powerSave"] = runCatching { pm.isPowerSaveMode }.getOrNull()
            m["screenOn"] = runCatching { pm.isInteractive }.getOrNull()
        }
        val bm = ctx.getSystemService(BatteryManager::class.java)
        if (bm != null) {
            m["battery"] = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrNull()
            // 电流：各家手机单位和正负不统一（多数是微安，放电为负），原样记
            m["currentNow"] = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }.getOrNull()
        }
        runCatching { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()?.let { i ->
            m["batteryTempC"] = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 }
            m["charging"] = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            m["voltageMv"] = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1).takeIf { it > 0 }
        }
        runCatching {
            val am = ctx.getSystemService(ActivityManager::class.java)
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            m["availMb"] = mi.availMem / 1048576
            m["lowMem"] = mi.lowMemory
        }
        m["rssMb"] = runCatching { rssKb(File("/proc/self/status").readText()) }.getOrNull()?.let { it / 1024 }
        m["javaMb"] = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1048576 }
        m["nativeMb"] = android.os.Debug.getNativeHeapAllocatedSize() / 1048576
        // 本 App 这段时间用了多少处理器（100 = 一个核跑满）
        val cpu = android.os.Process.getElapsedCpuTime(); val wall = System.currentTimeMillis()
        if (wall > lastWallMs + 500) m["cpuPct"] = (cpu - lastCpuMs) * 100 / (wall - lastWallMs)
        lastCpuMs = cpu; lastWallMs = wall
        m["cpu"] = runCatching { cpuPolicies(File("/sys/devices/system/cpu/cpufreq")) }.getOrNull()?.ifBlank { null }
        m["threads"] = Thread.activeCount()
        return m
    }

    /** /proc/self/status 里的 VmRSS（KB） */
    fun rssKb(status: String): Long? =
        Regex("VmRSS:\\s+(\\d+)").find(status)?.groupValues?.get(1)?.toLongOrNull()

    /**
     * 每组处理器核一段：`现在频率/系统允许的上限/硬件上限`（MHz），用空格隔开；系统允许的上限低于硬件上限就是被降速了。
     * 读不到（部分手机不让读）就是空。
     */
    fun cpuPolicies(root: File): String {
        val dirs = root.listFiles { f -> f.isDirectory && f.name.startsWith("policy") }?.sortedBy { it.name.removePrefix("policy").toIntOrNull() ?: 0 } ?: return ""
        fun mhz(d: File, name: String) = runCatching { File(d, name).readText().trim().toLong() / 1000 }.getOrNull()
        return dirs.mapNotNull { d ->
            val max = mhz(d, "cpuinfo_max_freq") ?: return@mapNotNull null
            "${mhz(d, "scaling_cur_freq") ?: "?"}/${mhz(d, "scaling_max_freq") ?: "?"}/$max"
        }.joinToString(" ")
    }

    /** [cpuPolicies] 的一段里，系统允许的上限是不是低于硬件上限（报告工具同样的判断） */
    fun throttled(policies: String): Boolean = policies.split(' ').any { p ->
        val x = p.split('/')
        x.size == 3 && (x[1].toLongOrNull() ?: return@any false) < (x[2].toLongOrNull() ?: return@any false)
    }

    private fun r2(v: Double) = Math.round(v * 100) / 100.0
}
