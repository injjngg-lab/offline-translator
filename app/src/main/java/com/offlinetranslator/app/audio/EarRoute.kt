package com.offlinetranslator.app.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * 耳机同传（R89，D-001J）的声音路由：
 * - 有没有戴耳机（有线、USB、蓝牙、助听器）：没戴时不边听边念（外放会被麦克风录进去）。
 * - 收音默认用**手机麦克风**（用户 12-24 确认）：连着蓝牙耳机也明确指定手机自带麦克风，不开蓝牙通话模式（SCO 会让收音和放音都变成窄带、发闷）。
 * - 设置里改用耳机麦克风时：有线/USB 耳机直接指定它的麦克风；蓝牙耳机要切到通话模式（setCommunicationDevice，安卓 12 起），停止时切回。
 */
class EarRoute(context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)
    @Volatile private var scoOn = false

    /** 测试用：不为 null 时当作“有没有戴耳机”的答案（模拟器没有耳机） */
    @Volatile var forceHeadphones: Boolean? = null

    fun headphonesOn(): Boolean {
        forceHeadphones?.let { return it }
        val devs = runCatching { am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull() ?: return false
        return devs.any { it.type in HEADPHONE_OUTPUTS }
    }

    /** 连着的是蓝牙耳机（不是有线） */
    fun bluetoothOn(): Boolean {
        val devs = runCatching { am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull() ?: return false
        return devs.any { it.type in BLUETOOTH_OUTPUTS }
    }

    /** 收音该指定哪个麦克风：[useHeadsetMic] 为 false 时手机自带麦克风，否则耳机麦克风（没有就 null = 系统默认） */
    fun micFor(useHeadsetMic: Boolean): AudioDeviceInfo? {
        val ins = runCatching { am?.getDevices(AudioManager.GET_DEVICES_INPUTS) }.getOrNull() ?: return null
        return if (!useHeadsetMic) ins.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        else ins.firstOrNull { it.type in WIRED_INPUTS } ?: ins.firstOrNull { it.type in BLUETOOTH_INPUTS }
    }

    /** 用蓝牙耳机麦克风时把通话设备切过去（安卓 12 起才有这个接口；更老的系统用系统默认）。返回是否切了 */
    fun startHeadsetMic(dev: AudioDeviceInfo?): Boolean {
        if (dev == null || dev.type !in BLUETOOTH_INPUTS || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val m = am ?: return false
        val target = m.availableCommunicationDevices.firstOrNull { it.type == dev.type } ?: return false
        scoOn = runCatching { m.setCommunicationDevice(target) }.getOrDefault(false)
        return scoOn
    }

    fun stopHeadsetMic() {
        if (!scoOn || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        scoOn = false
        runCatching { am?.clearCommunicationDevice() }
    }

    private var callback: AudioDeviceCallback? = null

    /** 耳机插拔、蓝牙连断时回调（主线程） */
    fun watch(onChange: () -> Unit) {
        val m = am ?: return
        unwatch()
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = onChange()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = onChange()
        }
        callback = cb
        runCatching { m.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper())) }
    }

    fun unwatch() {
        callback?.let { cb -> runCatching { am?.unregisterAudioDeviceCallback(cb) } }
        callback = null
    }

    companion object {
        private val BLUETOOTH_OUTPUTS = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            26 /* TYPE_BLE_HEADSET */, 30 /* TYPE_BLE_BROADCAST */,
        )
        val HEADPHONE_OUTPUTS = BLUETOOTH_OUTPUTS + setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, 23 /* TYPE_HEARING_AID */,
        )
        private val WIRED_INPUTS = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)
        private val BLUETOOTH_INPUTS = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 26 /* TYPE_BLE_HEADSET */)
    }
}
