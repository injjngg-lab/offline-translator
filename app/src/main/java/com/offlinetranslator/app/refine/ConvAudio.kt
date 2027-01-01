package com.offlinetranslator.app.refine

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 保存对话录音（R110，D-001R；用户 12-27：“有保存录音导入分别说话人生成更准确详细的对话记录吗”，同意默认存最近几次、设置能关能删）。
 *
 * 对话收音时（[com.offlinetranslator.app.audio.CaptureDiag] 接进来，消回声之后、放大之前）把麦克风声音压成 16 kHz 单声道 AAC 32 kbps
 * （约每小时 14 MB），存在 filesDir/conv-audio/，文件规则见 [RecordPlan]。朗读暂停收音的那几段写静音（不把自己念的译文录进去，
 * 时间轴照样对得上）。压缩在单独的后台线程，收音线程只拷一份采样。只在本机，不上传。
 * 和诊断用的 [com.offlinetranslator.app.diag.RawAudio] 互不影响（那个在缓存里只留 30 分钟，随诊断包走）。
 */
object ConvAudio {
    const val DIR = "conv-audio"
    const val SR = 16000
    const val BITRATE = 32_000
    /** 一个文件最长 5 分钟：App 被杀、没收尾的文件读不出来，最多丢最后这几分钟 */
    const val FILE_SEC = 300

    /** 跟着设置里的“保存对话录音” */
    @Volatile var enabled = true

    @Volatile private var root: File? = null
    /** 录完一个文件后清理旧录音用：返回现有对话的时间范围；对话记录还没读完时返回 null（不清，免得把有用的当成没主的删掉） */
    @Volatile var spans: (() -> List<RecordPlan.Span>?)? = null
    /** 清理时顺带删对话已经不在的精确记录 */
    @Volatile var onPruned: ((Set<String>) -> Unit)? = null

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "conv-audio").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    // 收音线程上攒的采样（每 0.5 秒交给后台一次）
    private var pend = ShortArray(SR / 2)
    private var pendN = 0
    @Volatile private var on = false

    // 后台线程上的编码状态
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var muxing = false
    private var micWall = 0L
    private var micSamples = 0L
    private var fileStart = 0L
    private var partFile: File? = null
    private val info = MediaCodec.BufferInfo()

    fun init(dir: File) {
        root = dir
        // 上次没收尾（App 被杀）的半截文件读不出来，删掉
        runCatching { worker.execute { dir.listFiles()?.forEach { if (it.name.endsWith(RecordPlan.PART)) it.delete() } } }
    }

    fun dir(): File? = root

    fun begin(wall: Long) {
        // M6（用户 12-27 同意）：亲密模式开着、又没选“亲密模式下也保存对话记录”时不存对话录音
        on = enabled && !com.offlinetranslator.app.core.IntimatePrivacy.skipHistory
        if (!on) return
        pendN = 0
        runCatching { worker.execute { closeFile(); micWall = wall; micSamples = 0; fileStart = 0 } }
    }

    /** 收音的一窗（[silent] = 朗读暂停中，写静音） */
    fun feed(x: FloatArray, n: Int, silent: Boolean = false) {
        if (!on) return
        var i = 0
        while (i < n) {
            val m = minOf(n - i, pend.size - pendN)
            if (silent) java.util.Arrays.fill(pend, pendN, pendN + m, 0.toShort())
            else for (j in 0 until m) pend[pendN + j] = (x[i + j].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            pendN += m; i += m
            if (pendN == pend.size) flushPend()
        }
    }

    fun end() {
        if (!on) return
        on = false
        flushPend()
        runCatching { worker.execute { closeFile(); prune() } }
    }

    /** 等后台写完（整理前调用，正在写的那个文件此时还没收尾，整理时用不上） */
    fun sync() { runCatching { worker.submit {}.get(5, TimeUnit.SECONDS) } }

    /** 现有的录音文件（不含正在写的） */
    fun chunks(): List<RecordPlan.Chunk> =
        root?.listFiles()?.mapNotNull { f -> RecordPlan.parse(f.name)?.takeIf { f.length() > 0 } }.orEmpty()

    fun file(c: RecordPlan.Chunk): File? = root?.let { File(it, c.name) }

    fun bytes(): Long = root?.listFiles()?.sumOf { it.length() } ?: 0L

    /** 全部删掉（在写盘线程里做，之前排队的先写完；正在写的文件先收尾再删） */
    fun clear() {
        runCatching {
            worker.submit { closeFile(); root?.listFiles()?.forEach { it.delete() } }.get(10, TimeUnit.SECONDS)
        }
    }

    /** 删掉某段对话的录音 */
    fun deleteFor(span: RecordPlan.Span) {
        runCatching { worker.submit { RecordPlan.forSession(chunks(), span).forEach { c -> file(c)?.delete() } }.get(10, TimeUnit.SECONDS) }
    }

    /** 按 [RecordPlan.toDelete] 清理旧录音（对话记录没读完时不清） */
    fun prune(now: Long = System.currentTimeMillis()): Int {
        val list = runCatching { spans?.invoke() }.getOrNull() ?: return 0
        val del = RecordPlan.toDelete(chunks(), list, now)
        var n = 0
        for (c in del) if (file(c)?.delete() == true) n++
        runCatching { onPruned?.invoke(list.map { it.id }.toSet()) }
        return n
    }

    fun pruneAsync() { runCatching { worker.execute { prune() } } }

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
            c.queueInputBuffer(idx, 0, n * 2, (micSamples - fileStart) * 1_000_000L / SR, 0)
            off += n; micSamples += n
            drain(false)
        }
    }.onFailure { closeFile() }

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
        val f = File(dir, "${RecordPlan.PREFIX}$micWall-${fileStart * 1000 / SR}${RecordPlan.EXT}${RecordPlan.PART}")
        partFile = f
        muxer = MediaMuxer(f.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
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
        val ok = runCatching { if (muxing) muxer?.stop() }.isSuccess && muxing
        runCatching { muxer?.release() }
        codec = null; muxer = null; muxing = false
        val part = partFile
        partFile = null
        val durMs = (micSamples - fileStart) * 1000 / SR
        if (part != null) {
            // 太短（不到 1 秒）或没写成的不留
            if (!ok || durMs < 1000) part.delete()
            else if (!part.renameTo(File(part.parentFile, RecordPlan.name(micWall, fileStart * 1000 / SR, durMs)))) part.delete()
        }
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
}
