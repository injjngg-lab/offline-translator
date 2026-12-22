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

    /** 最长解码多少秒（再长的文件只取前面这些，免得内存爆掉：60 分钟 ≈ 230 MB 浮点） */
    const val MAX_SECONDS = 60 * 60

    class Decoded(val samples: FloatArray, val truncated: Boolean, val sourceSeconds: Double)

    fun decode(context: Context, uri: Uri, onProgress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }): Decoded {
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
                val maxOut = MAX_SECONDS.toLong() * TARGET_RATE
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
                            if (out.size >= maxOut) { truncated = true; outputDone = true }
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
                val samples = out.take(maxOut.toInt())
                return Decoded(samples, truncated, if (durationUs > 0) durationUs / 1e6 else samples.size / TARGET_RATE.toDouble())
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
        } finally {
            ex.release()
        }
    }
}
