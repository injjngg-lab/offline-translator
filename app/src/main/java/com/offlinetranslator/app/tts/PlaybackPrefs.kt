package com.offlinetranslator.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack

/**
 * 朗读音量和“用听筒念”（12-31 功能盘点第 12 条，用户“都做”）：所有朗读（离线模型、联网音色、系统朗读）共用。
 * [volume]：朗读自己的音量（占手机媒体音量的比例，1 = 和以前一样）；只调朗读，不动音乐等别的声音。
 * [earpiece]：用打电话的听筒小声念（手机贴耳朵听，旁边人听不到）；戴着耳机时照旧走耳机。
 * 默认 1 和关，和以前完全一样。启动时和设置改了时由设置页写进来。
 */
object PlaybackPrefs {
    @Volatile var volume: Float = 1f
    @Volatile var earpiece: Boolean = false

    fun load(volume: Float, earpiece: Boolean) {
        this.volume = volume.coerceIn(MIN_VOLUME, 1f)
        this.earpiece = earpiece
    }

    const val MIN_VOLUME = 0.2f

    /** 播放用的声音类型：用听筒时按“通话”放（系统才肯走听筒），否则和以前一样按媒体放 */
    fun usage(): Int = if (earpiece) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA

    fun attributes(): AudioAttributes =
        AudioAttributes.Builder().setUsage(usage()).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    /** 没戴耳机（有线、蓝牙、USB）才用听筒；戴着耳机时听筒没意义，照旧走耳机 */
    fun headphonesConnected(context: Context): Boolean = runCatching {
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONE_TYPES }
    }.getOrDefault(false)

    /** 建好的播放器：设朗读音量；要用听筒且没戴耳机时指定从听筒出声 */
    fun apply(track: AudioTrack, context: Context) {
        runCatching { track.setVolume(volume) }
        if (earpiece && !headphonesConnected(context)) runCatching {
            val am = context.getSystemService(AudioManager::class.java)
            am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                ?.let { track.setPreferredDevice(it) }
        }
    }

    private val HEADPHONE_TYPES = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET,
    )
}
