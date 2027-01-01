package com.offlinetranslator.app.diag

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.offlinetranslator.app.audio.AudioCapture
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 一键自测：比几种收音源收到的音量（12-29 真机中文包：说话处放大前只有 −64～−70 dBFS，放大全程顶 32 倍，约 6 秒的话没开段；
 * App 一直用 VOICE_RECOGNITION）。
 *
 * 安卓同一时刻只让一个收音源录（普通 App 不能并发），所以轮流录：每种收音源先静 [QUIET_MS] 量底噪，
 * 再用扬声器放同一段内置录音、同一音量，边放边录，比人声段多响、比底噪高多少。扬声器→麦克风这条路每次一样，几种收音源之间可比。
 * 结果只记进自测报告，App 用哪个收音源由真机数字定，这里不改。
 */
object MicSourceProbe {
    const val QUIET_MS = 600
    /** 放的录音最多几秒（一种收音源一次） */
    const val PLAY_MAX_SEC = 4

    /** 候选：名字 → 收音源编号。UNPROCESSED 只在手机声明支持时才测 */
    fun candidates(unprocessed: Boolean): List<Pair<String, Int>> = listOfNotNull(
        "VOICE_RECOGNITION" to MediaRecorder.AudioSource.VOICE_RECOGNITION,
        "MIC" to MediaRecorder.AudioSource.MIC,
        if (unprocessed) "UNPROCESSED" to MediaRecorder.AudioSource.UNPROCESSED else null,
        "CAMCORDER" to MediaRecorder.AudioSource.CAMCORDER,
        "VOICE_COMMUNICATION" to MediaRecorder.AudioSource.VOICE_COMMUNICATION,
    )

    /** 一种收音源的结果（dBFS，越接近 0 越响） */
    data class Level(val noiseDb: Double, val speechDb: Double, val peakDb: Double) {
        val snrDb get() = speechDb - noiseDb
    }

    /** 保留一位小数（不用 format：越南语等区域小数点是逗号） */
    private fun r1(v: Double) = Math.round(v * 10) / 10.0

    private fun db(rms: Double) = if (rms <= 1e-9) -120.0 else 20 * log10(rms)

    /**
     * 纯计算（单测用）：[x] 前 [quiet] 个采样是底噪，后面是放录音时录到的。底噪取 20 毫秒一窗的均方根中位数；
     * 人声取放录音那段里最响的一半窗的均方根（放的录音有停顿，全段平均会被停顿拉低）。
     */
    fun measure(x: FloatArray, quiet: Int): Level {
        val win = AudioCapture.SAMPLE_RATE / 50
        fun rmsWins(from: Int, to: Int): List<Double> {
            val out = ArrayList<Double>()
            var i = from
            while (i + win <= to) {
                var s = 0.0
                for (k in i until i + win) s += x[k].toDouble() * x[k]
                out.add(sqrt(s / win)); i += win
            }
            return out
        }
        val q = rmsWins(0, quiet.coerceAtMost(x.size)).sorted()
        val noise = if (q.isEmpty()) 0.0 else q[q.size / 2]
        val sp = rmsWins(quiet.coerceAtMost(x.size), x.size).sortedDescending()
        val top = sp.take(maxOf(1, sp.size / 2))
        val speech = if (sp.isEmpty()) 0.0 else sqrt(top.sumOf { it * it } / top.size)
        var peak = 0f
        for (k in quiet.coerceAtMost(x.size) until x.size) if (kotlin.math.abs(x[k]) > peak) peak = kotlin.math.abs(x[k])
        return Level(db(noise), db(speech), db(peak.toDouble()))
    }

    /**
     * 真机轮流测（阻塞，约每种收音源 [QUIET_MS] + 录音时长）。[clip] 是 16 kHz 单声道内置录音。
     * 没有录音权限或手机不让开某个收音源时那一行记 error，不中断别的。
     */
    @SuppressLint("MissingPermission")
    fun run(ctx: Context, clip: ShortArray): List<Map<String, Any?>> {
        if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return listOf(mapOf("error" to "no_permission"))
        }
        val am = ctx.getSystemService(AudioManager::class.java)
        val unprocessed = am?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val vol = am?.getStreamVolume(AudioManager.STREAM_MUSIC)
        val volMax = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val sr = AudioCapture.SAMPLE_RATE
        val play = clip.copyOf(minOf(clip.size, sr * PLAY_MAX_SEC))
        val quiet = sr * QUIET_MS / 1000
        val total = quiet + play.size + sr / 5
        val out = ArrayList<Map<String, Any?>>()
        for ((name, src) in candidates(unprocessed)) {
            val row = linkedMapOf<String, Any?>("source" to name, "music_volume" to vol, "music_volume_max" to volMax)
            runCatching {
                val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val rec = AudioRecord(src, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, sr * 2))
                check(rec.state == AudioRecord.STATE_INITIALIZED) { "init" }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(sr).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(play.size * 2).build()
                try {
                    track.write(play, 0, play.size)
                    val buf = ShortArray(total)
                    rec.startRecording()
                    var got = 0
                    var started = false
                    while (got < total) {
                        val n = rec.read(buf, got, minOf(sr / 10, total - got))
                        if (n <= 0) error("read $n")
                        got += n
                        if (!started && got >= quiet) { track.play(); started = true }
                    }
                    rec.stop()
                    val x = FloatArray(got) { buf[it] / 32768f }
                    val lv = measure(x, quiet)
                    row["noise_db"] = r1(lv.noiseDb)
                    row["speech_db"] = r1(lv.speechDb)
                    row["peak_db"] = r1(lv.peakDb)
                    row["snr_db"] = r1(lv.snrDb)
                    row["device"] = runCatching { rec.routedDevice?.let { DiagSys.deviceType(it.type) } }.getOrNull()
                } finally {
                    runCatching { track.stop() }; track.release()
                    rec.release()
                }
            }.onFailure { row["error"] = it.message ?: it.javaClass.simpleName }
            out.add(row)
            Thread.sleep(300)
        }
        return out
    }
}
