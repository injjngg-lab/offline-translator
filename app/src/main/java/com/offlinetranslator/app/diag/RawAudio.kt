package com.offlinetranslator.app.diag

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.util.concurrent.Executors

/**
 * 连续原始录音（R71 第三批，D-003G）：麦克风收到的声音（放大前）压成 16 kHz 单声道 AAC（约 24 kbps，每分钟约 180 KB），
 * 每次开麦一个新文件、连着录满 [FILE_SEC] 秒再换一个；只留最近 [KEEP_SEC] 秒（约 30 分钟，约 5 MB；4e3b1e7 那次会话 20 多分钟，要覆盖整次会话）。漏听时能直接听到那几秒到底有没有人说话。
 * 文件名 raw-<开麦时刻毫秒>-<这个文件从开麦后第几毫秒开始>.m4a，和诊断记录 vad/cut 行的 micWall/micMs 对得上。
 * 只录本 App 收音时的麦克风；压缩在单独的后台线程，收音线程只拷一份采样。
 */
object RawAudio : AacTrack("raw") {
    const val DIR = "diag-raw"
    const val SR = AacTrack.SR
    const val BITRATE = AacTrack.BITRATE
    const val FILE_SEC = AacTrack.FILE_SEC
    const val KEEP_SEC = AacTrack.KEEP_SEC
}

/**
 * 放大后的连续录音（R115，用户 12-27 确认“加上”）：说话检测和识别实际听到的那一路（自动放大、去低频之后），整场都留。
 * 以前只留最后 [DiagJournal.MAX_CLIPS] 句的录音，更早的句子没法在电脑上重放核对（cb24401 那包第一句开头丢的四个字就查不了）。
 * 文件名 amp-<开麦时刻毫秒>-<文件起点毫秒>.m4a，和 raw-* 同一个收音时钟；朗读暂停中的那几窗照原样写进去，时钟不断。
 */
object AmpAudio : AacTrack("amp") {
    const val DIR = "diag-amp"
}

/** 一路连续录音压成 m4a 的通用部分：[prefix] 是文件名开头（raw / amp） */
open class AacTrack(private val prefix: String) {
    companion object {
        const val SR = 16000
        const val BITRATE = 24_000
        const val FILE_SEC = 60
        const val KEEP_SEC = 1800

        fun key(name: String, prefix: String): Pair<Long, Long> {
            val p = name.removePrefix("$prefix-").removeSuffix(".m4a").split('-')
            return (p.getOrNull(0)?.toLongOrNull() ?: 0L) to (p.getOrNull(1)?.toLongOrNull() ?: 0L)
        }
    }

    @Volatile private var root: File? = null
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "diag-$prefix").apply { isDaemon = true } }

    // 收音线程上攒的采样（每 0.5 秒交给后台一次）
    private var pend = ShortArray(SR / 2)
    private var pendN = 0

    // 后台线程上的编码状态
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var muxing = false
    private var micWall = 0L
    private var micSamples = 0L
    private var fileStart = 0L
    private var fileName: String? = null
    private val info = MediaCodec.BufferInfo()

    fun init(dir: File) { root = dir }
    fun dir(): File? = root

    fun begin(wall: Long) {
        pendN = 0
        runCatching { worker.execute { closeFile(); micWall = wall; micSamples = 0; fileStart = 0 } }
    }

    fun feed(x: FloatArray, n: Int) {
        var i = 0
        while (i < n) {
            val m = minOf(n - i, pend.size - pendN)
            for (j in 0 until m) pend[pendN + j] = (x[i + j].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            pendN += m; i += m
            if (pendN == pend.size) flushPend()
        }
    }

    fun end() {
        flushPend()
        runCatching { worker.execute { closeFile() } }
    }

    /** 等后台写完（打包前调用） */
    fun sync() { runCatching { worker.submit {}.get(3, java.util.concurrent.TimeUnit.SECONDS) } }

    /** 收掉正在写的文件，再全部删掉（在写盘线程里做，之前排队的先写完） */
    fun clear() {
        runCatching {
            worker.submit { closeFile(); root?.listFiles()?.forEach { it.delete() } }.get(10, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    private fun flushPend() {
        if (pendN == 0) return
        val chunk = pend.copyOf(pendN)
        pendN = 0
        runCatching { worker.execute { encode(chunk) } }
    }

    private fun encode(pcm: ShortArray) = runCatching {
        if (codec == null || micSamples - fileStart >= FILE_SEC.toLong() * SR) { closeFile(); openFile() }
        val c = codec ?: return@runCatching
        var off = 0
        while (off < pcm.size) {
            val idx = c.dequeueInputBuffer(10_000)
            if (idx < 0) { drain(false); continue }
            val buf = c.getInputBuffer(idx)!!
            buf.clear()
            val n = minOf(pcm.size - off, buf.remaining() / 2)
            for (j in 0 until n) buf.putShort(pcm[off + j])
            val pts = (micSamples - fileStart) * 1_000_000L / SR
            c.queueInputBuffer(idx, 0, n * 2, pts, 0)
            off += n; micSamples += n
            drain(false)
        }
    }.onFailure { DiagJournal.record("raw_fail", mapOf("track" to prefix, "error" to it.toString().take(200))); closeFile() }

    private fun openFile() {
        val dir = root ?: return
        dir.mkdirs()
        fileStart = micSamples
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SR, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, SR)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        c.start()
        codec = c
        val name = "$prefix-$micWall-${fileStart * 1000 / SR}.m4a"
        fileName = name
        muxer = MediaMuxer(File(dir, name).absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        track = -1; muxing = false
    }

    private fun closeFile() {
        val c = codec ?: return
        runCatching {
            val idx = c.dequeueInputBuffer(10_000)
            if (idx >= 0) c.queueInputBuffer(idx, 0, 0, (micSamples - fileStart) * 1_000_000L / SR, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
        }
        runCatching { c.stop() }; runCatching { c.release() }
        runCatching { if (muxing) muxer?.stop() }
        runCatching { muxer?.release() }
        val empty = !muxing
        codec = null; muxer = null; muxing = false
        root?.let { d ->
            if (empty) fileName?.let { File(d, it).delete() }
            prune(d, KEEP_SEC)
        }
        fileName = null
    }

    private fun drain(eos: Boolean) {
        val c = codec ?: return
        val m = muxer ?: return
        val deadline = System.currentTimeMillis() + if (eos) 2000 else 0
        while (true) {
            val idx = c.dequeueOutputBuffer(info, if (eos) 10_000 else 0)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> { if (!eos || System.currentTimeMillis() > deadline) return }
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = m.addTrack(c.outputFormat); m.start(); muxing = true }
                idx >= 0 -> {
                    val buf = c.getOutputBuffer(idx)
                    if (buf != null && muxing && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        m.writeSampleData(track, buf, info)
                    }
                    c.releaseOutputBuffer(idx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
            }
        }
    }

    /**
     * 只留最近约 [keepSec] 秒：按文件名里的开麦时刻、文件起点排新到旧，每个文件的时长按大小和码率估，
     * 累计超过就删更旧的。返回删了几个。
     */
    fun prune(dir: File, keepSec: Int): Int {
        val files = dir.listFiles()?.filter { it.isFile && it.name.startsWith("$prefix-") && it.name.endsWith(".m4a") }
            ?.sortedWith(compareByDescending<File> { key(it.name).first }.thenByDescending { key(it.name).second }) ?: return 0
        var sum = 0
        var n = 0
        for (f in files) {
            if (sum >= keepSec) { if (f.delete()) n++ } else sum += maxOf(1L, f.length() * 8 / BITRATE).toInt()
        }
        return n
    }

    fun key(name: String): Pair<Long, Long> = key(name, prefix)
}
