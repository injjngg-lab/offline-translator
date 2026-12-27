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
 * 对话收音时（[com.offlinetranslator.app.audio.CaptureDiag] 接进来，消回声之后、放大之前）先把麦克风声音原样写成 16 kHz 16 位
 * 未压缩文件（每小时约 115 MB，只是暂存），停麦后在低优先级后台线程压成单声道 AAC 32 kbps（约每小时 14 MB），存在
 * filesDir/conv-audio/，文件规则见 [RecordPlan]。收音时不压缩：压缩和识别、翻译抢处理器，模拟器整机测试量出中文边说边出变慢。
 * 朗读暂停收音的那几段写静音（不把自己念的译文录进去，时间轴照样对得上）。App 被杀时未压缩文件照样能用。只在本机，不上传。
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
    /** 正在收音：这时只写未压缩的声音，压缩等停麦（不和识别、翻译抢处理器，模拟器整机测试量出边说边出会变慢） */
    @Volatile private var on = false

    // 后台线程上的状态：正在写的未压缩文件
    private var pcmOut: java.io.OutputStream? = null
    private var pcmPart: File? = null
    private var micWall = 0L
    private var micSamples = 0L
    private var fileStart = 0L
    private val bytes2 = ByteArray(SR) // 0.5 秒 16 位

    // 后台线程上的压缩状态
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var muxing = false
    private val info = MediaCodec.BufferInfo()

    fun init(dir: File) {
        root = dir
        runCatching {
            worker.execute {
                dir.listFiles()?.forEach { f ->
                    when {
                        // 上次压到一半的 m4a 读不出来，删掉（原来的 pcm 还在，重新压）
                        f.name.endsWith(RecordPlan.EXT + RecordPlan.PART) -> f.delete()
                        // 上次没收尾（App 被杀）的未压缩文件照样能用，改成正式名
                        f.name.endsWith(RecordPlan.PCM + RecordPlan.PART) -> {
                            if (pcmDurMs(f.length()) < 1000) f.delete()
                            else if (!f.renameTo(File(dir, f.name.removeSuffix(RecordPlan.PART)))) f.delete()
                        }
                    }
                }
                compressPending()
            }
        }
    }

    fun dir(): File? = root

    fun begin(wall: Long) {
        on = enabled
        if (!on) return
        pendN = 0
        runCatching { worker.execute { closePcm(); micWall = wall; micSamples = 0; fileStart = 0 } }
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
        runCatching { worker.execute { closePcm(); compressPending(); prune() } }
    }

    /** 等后台写完、把停麦后还没压的都压好（整理前调用；正在收音时压不了，那部分直接读未压缩的） */
    fun sync() { runCatching { worker.submit { compressPending() }.get(180, TimeUnit.SECONDS) } }

    /** 现有的录音文件（压好的 m4a 和还没压的 pcm；不含正在写的） */
    fun chunks(): List<RecordPlan.Chunk> =
        root?.listFiles()?.mapNotNull { f ->
            if (f.length() <= 0) null
            else RecordPlan.parse(f.name) ?: RecordPlan.parsePcm(f.name, pcmDurMs(f.length()))
        }.orEmpty()

    fun file(c: RecordPlan.Chunk): File? = root?.let { File(it, c.name) }

    /** 还没压缩的文件直接读成 16 kHz 采样（压好的用 AudioFileDecoder 解） */
    fun isPcm(c: RecordPlan.Chunk) = c.name.endsWith(RecordPlan.PCM)

    fun readPcm(f: File): FloatArray {
        val b = f.readBytes()
        val n = b.size / 2
        return FloatArray(n) { i -> ((b[2 * i].toInt() and 0xff) or (b[2 * i + 1].toInt() shl 8)).toShort() / 32768f }
    }

    fun bytes(): Long = root?.listFiles()?.sumOf { it.length() } ?: 0L

    /** 全部删掉（在写盘线程里做，之前排队的先写完；正在写的文件先收尾再删） */
    fun clear() {
        runCatching {
            worker.submit { closeCodec(); closePcm(); root?.listFiles()?.forEach { it.delete() } }.get(10, TimeUnit.SECONDS)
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

    private fun pcmDurMs(len: Long) = len / 2 * 1000 / SR

    private fun flushPend() {
        if (pendN == 0) return
        val chunk = pend.copyOf(pendN)
        pendN = 0
        runCatching { worker.execute { writePcm(chunk) } }
    }

    private fun writePcm(pcm: ShortArray) = runCatching {
        if (pcmOut == null || micSamples - fileStart >= FILE_SEC.toLong() * SR) { closePcm(); openPcm() }
        val out = pcmOut ?: return@runCatching
        for (j in pcm.indices) { val v = pcm[j].toInt(); bytes2[2 * j] = v.toByte(); bytes2[2 * j + 1] = (v shr 8).toByte() }
        out.write(bytes2, 0, pcm.size * 2)
        micSamples += pcm.size
    }.onFailure { closePcm() }

    private fun openPcm() {
        val dir = root ?: return
        dir.mkdirs()
        fileStart = micSamples
        val f = File(dir, RecordPlan.pcmName(micWall, fileStart * 1000 / SR) + RecordPlan.PART)
        pcmPart = f
        pcmOut = java.io.BufferedOutputStream(java.io.FileOutputStream(f), 64 * 1024)
    }

    private fun closePcm() {
        val out = pcmOut ?: return
        runCatching { out.flush() }; runCatching { out.close() }
        pcmOut = null
        val part = pcmPart ?: return
        pcmPart = null
        // 太短（不到 1 秒）的不留
        if (pcmDurMs(part.length()) < 1000) part.delete()
        else if (!part.renameTo(File(part.parentFile, part.name.removeSuffix(RecordPlan.PART)))) part.delete()
    }

    /** 把停好的未压缩文件压成 m4a（一开麦就停下，下次停麦再接着压） */
    private fun compressPending() {
        val dir = root ?: return
        val list = dir.listFiles()?.filter { it.name.endsWith(RecordPlan.PCM) }?.sortedBy { it.name } ?: return
        for (f in list) {
            if (on) return
            val c = RecordPlan.parsePcm(f.name, pcmDurMs(f.length())) ?: continue
            if (compress(f, c)) f.delete()
        }
    }

    private fun compress(src: File, c: RecordPlan.Chunk): Boolean {
        val dir = src.parentFile ?: return false
        val part = File(dir, RecordPlan.name(c.micWall, c.offsetMs, c.durMs) + RecordPlan.PART)
        val ok = runCatching {
            openCodec(part)
            val cd = codec!!
            var t = 0L
            java.io.BufferedInputStream(java.io.FileInputStream(src), 64 * 1024).use { inp ->
                val b = ByteArray(SR)
                while (true) {
                    if (on) throw InterruptedException("mic on")
                    var got = 0
                    while (got < b.size) { val r = inp.read(b, got, b.size - got); if (r < 0) break; got += r }
                    got -= got % 2
                    if (got == 0) break
                    var off = 0
                    while (off < got) {
                        val idx = cd.dequeueInputBuffer(10_000)
                        if (idx < 0) { drain(false); continue }
                        val buf = cd.getInputBuffer(idx)!!
                        buf.clear()
                        val n = minOf(got - off, buf.remaining() and 1.inv())
                        buf.put(b, off, n)
                        cd.queueInputBuffer(idx, 0, n, t * 1_000_000L / SR, 0)
                        off += n; t += n / 2
                        drain(false)
                    }
                }
            }
            val idx = cd.dequeueInputBuffer(10_000)
            if (idx >= 0) cd.queueInputBuffer(idx, 0, 0, t * 1_000_000L / SR, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
            muxing
        }.getOrDefault(false)
        val done = closeCodec() && ok
        if (!done) { part.delete(); return false }
        return part.renameTo(File(dir, part.name.removeSuffix(RecordPlan.PART))).also { if (!it) part.delete() }
    }

    private fun openCodec(out: File) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SR, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, SR)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec = c
        c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        c.start()
        muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        track = -1; muxing = false
    }

    /** 收尾压缩器；返回 m4a 有没有正常写完 */
    private fun closeCodec(): Boolean {
        val c = codec ?: return false
        runCatching { c.stop() }; runCatching { c.release() }
        val ok = muxing && runCatching { muxer?.stop() }.isSuccess
        runCatching { muxer?.release() }
        codec = null; muxer = null; muxing = false
        return ok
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
