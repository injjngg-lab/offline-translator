package com.offlinetranslator.app.media

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresApi

/**
 * 抓手机里别的软件正在放的声音（R55 实时字幕）：安卓 10 起的 AudioPlaybackCapture。
 *
 * 规则（安卓文档“录制视频和音频播放”，2026-12-21 查）：
 * - 只能抓用途是 USAGE_MEDIA / USAGE_GAME / USAGE_UNKNOWN 的声音（通话、走听筒的语音不在内）；
 * - 放音软件可以禁止被录，禁了就是静音（我们不绕过）；
 * - 抓的是送去喇叭/耳机之前的声音，和走哪个输出无关（戴耳机也能抓——待真机确认）。
 *
 * 输出 16 kHz 单声道 16 位 PCM（和麦克风一路一样，后面的识别直接用）。设备不支持 16 kHz 时用 48 kHz 抓再 3 取 1。
 * @param excludeSelf 不抓本 App 自己的声音（开朗读时不把自己的译文再识别一遍）；检测页和整机测试要抓自己放的测试音时传 false。
 */
@RequiresApi(29)
class PlaybackCapture(
    private val projection: MediaProjection,
    private val excludeSelf: Boolean,
    private val onPcm: (ShortArray, Int) -> Unit,
    /** 读声音一直出错、重建一次也不行时叫一次（录音线程里）；调用方该停下并告诉用户 */
    private val onDead: () -> Unit = {},
) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null
    /** 实际采样率（16000 或 48000） */
    var sourceRate = 0; private set

    @SuppressLint("MissingPermission") // 调用方已确认有录音权限
    private fun build(rate: Int): AudioRecord? = runCatching {
        val cfg = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .apply { if (excludeSelf) excludeUid(Process.myUid()) }
            .build()
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = AudioRecord.Builder()
            .setAudioFormat(fmt)
            .setBufferSizeInBytes(maxOf(min, rate / 5 * 2)) // 约 200 毫秒
            .setAudioPlaybackCaptureConfig(cfg)
            .build()
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); null } else r
    }.onFailure { Log.w(TAG, "建内录 ${rate}Hz 失败", it) }.getOrNull()

    /** 开始抓；失败返回 false（多半是系统不让或格式不支持） */
    fun start(): Boolean {
        if (running) return true
        // 刚拿到录制授权或刚关掉上一次时，系统音频偶尔一下子建不起来（整机测试见过：没有异常、只是没初始化）：歇 0.3 秒再试一次，只在失败时多等
        fun once() = build(16000)?.also { sourceRate = 16000 } ?: build(48000)?.also { sourceRate = 48000 }
        val r = once() ?: run { Log.w(TAG, "内录第一次没建起来，0.3 秒后再试"); runCatching { Thread.sleep(300) }; once() } ?: return false
        runCatching { r.startRecording() }.onFailure { Log.w(TAG, "开始内录失败", it); r.release(); return false }
        record = r
        running = true
        thread = Thread({ loop(r) }, "playback-capture").apply { priority = Thread.MAX_PRIORITY; start() }
        Log.i(TAG, "内录已开始 ${sourceRate}Hz excludeSelf=$excludeSelf")
        return true
    }

    private fun loop(first: AudioRecord) {
        var r = first
        val step = sourceRate / 50 // 20 毫秒
        val buf = ShortArray(step)
        val out = ShortArray(320)
        var bad = 0
        var rebuilt = false
        while (running) {
            val n = r.read(buf, 0, step)
            if (n <= 0) {
                if (n == 0) continue
                // 读出错（录音对象失效等）：以前在这里空转、字幕不出也不报。现在歇一下再读；连着 1 秒都不行就重建一次，再不行就交给调用方停下
                if (bad++ == 0) Log.w(TAG, "内录读取出错 $n")
                runCatching { Thread.sleep(50) }
                if (bad < 20) continue
                bad = 0
                val again = if (rebuilt) null else build(sourceRate)?.takeIf { nr ->
                    runCatching { nr.startRecording() }.onFailure { nr.release() }.isSuccess
                }
                rebuilt = true
                if (again == null) {
                    Log.w(TAG, "内录恢复不了，停止")
                    running = false
                    runCatching { onDead() }
                    return
                }
                runCatching { r.stop() }; runCatching { r.release() }
                r = again
                record = again
                Log.i(TAG, "内录已自动恢复")
                continue
            }
            bad = 0
            if (sourceRate == 16000) {
                onPcm(buf, n)
            } else {
                // 48k → 16k：三点平均再取一（够用；字幕识别对 8 kHz 以上不敏感）
                var k = 0; var i = 0
                while (i + 2 < n) { out[k++] = ((buf[i] + buf[i + 1] + buf[i + 2]) / 3).toShort(); i += 3 }
                onPcm(out, k)
            }
        }
    }

    fun stop() {
        running = false
        runCatching { thread?.join(500) }
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null; thread = null
    }

    companion object {
        private const val TAG = "PlaybackCapture"
        val supported get() = Build.VERSION.SDK_INT >= 29
    }
}
