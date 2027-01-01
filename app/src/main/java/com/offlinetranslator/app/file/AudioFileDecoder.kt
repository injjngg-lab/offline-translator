package com.offlinetranslator.app.file

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.nio.ByteOrder

/**
 * F6：把录音、视频（mp3/m4a/aac/wav/ogg/opus/flac/amr、mp4/mkv/webm 里的音轨）解码成 16 kHz 单声道浮点，给识别用。
 * 用系统自带的 MediaExtractor + MediaCodec（不另带解码库）；微信语音条是 silk 格式，系统解不了，会提示。
 */
object AudioFileDecoder {
    const val TARGET_RATE = 16_000

    /** 整段解码到内存（[decode]）最长多少秒：60 分钟 ≈ 230 MB 浮点。文件翻译走 [stream]，用 [STREAM_MAX_SECONDS] */
    const val MAX_SECONDS = 60 * 60

    /** 边解码边切句（[stream]）最长多少秒：整段声音不落在内存里，R60 的 1–2 小时录音都能翻，留到 3 小时 */
    const val STREAM_MAX_SECONDS = 3 * 60 * 60

    class Decoded(val samples: FloatArray, val truncated: Boolean, val sourceSeconds: Double)

    /** [stream] 的结果：解了多少秒、是不是超长被截掉、文件本身多长 */
    class Streamed(val decodedSeconds: Double, val truncated: Boolean, val sourceSeconds: Double)

    fun decode(context: Context, uri: Uri, onProgress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }): Decoded {
        val all = Resampler(TARGET_RATE)
        val r = stream(context, uri, MAX_SECONDS, onProgress, cancelled) { all.push(it, TARGET_RATE) }
        val samples = all.take(MAX_SECONDS * TARGET_RATE)
        return Decoded(samples, r.truncated, r.sourceSeconds)
    }

    /**
     * 边解码边交出 16 kHz 单声道样本（每块就是解码器吐的一块，几十毫秒），整段声音不落在内存里（审查遗留 C8：
     * 以前 1–2 小时的录音要先整段解完，占几百 MB、要等解完才开始切句）。[onPcm] 在调用线程里同步调用，
     * 它慢下来（比如后面识别排队满了）解码也跟着慢下来。
     */
    fun stream(
        context: Context, uri: Uri, maxSeconds: Int = STREAM_MAX_SECONDS,
        onProgress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }, onPcm: (FloatArray) -> Unit,
    ): Streamed {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException(tr("这个文件里没有声音（或是系统不支持的格式，比如微信语音条）"))
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            val codec = runCatching { MediaCodec.createDecoderByType(mime) }
                .getOrElse { throw IOException(tr("手机解不了这种声音格式（{0}）", mime)) }
            try {
                codec.configure(fmt, null, null, 0)
                codec.start()
                var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var floatPcm = false
                val out = Resampler(TARGET_RATE)
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                val maxOut = maxSeconds.toLong() * TARGET_RATE
                var given = 0L
                var truncated = false
                while (!outputDone) {
                    if (cancelled()) throw java.util.concurrent.CancellationException()
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            val n = ex.readSampleData(buf, 0)
                            if (n < 0) {
                                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                                if (durationUs > 0) onProgress((ex.sampleTime.toDouble() / durationUs).toFloat().coerceIn(0f, 1f))
                                ex.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = codec.outputFormat
                            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                        }
                        o >= 0 -> {
                            val buf = codec.getOutputBuffer(o)!!
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            val mono = if (floatPcm) {
                                val fb = buf.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                                val a = FloatArray(fb.remaining()); fb.get(a); Pcm.downmix(a, channels)
                            } else {
                                val sb = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val a = ShortArray(sb.remaining()); sb.get(a); Pcm.downmix(Pcm.toFloat(a), channels)
                            }
                            out.push(mono, rate)
                            codec.releaseOutputBuffer(o, false)
                            var chunk = out.drain()
                            if (given + chunk.size >= maxOut) {
                                chunk = chunk.copyOf((maxOut - given).toInt().coerceAtLeast(0))
                                truncated = true; outputDone = true
                            }
                            if (chunk.isNotEmpty()) { given += chunk.size; onPcm(chunk) }
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
                val secs = given / TARGET_RATE.toDouble()
                return Streamed(secs, truncated, if (durationUs > 0) durationUs / 1e6 else secs)
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
        } finally {
            ex.release()
        }
    }
}
