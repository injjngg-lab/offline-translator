package com.offlinetranslator.app.diag

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.Surface
import android.view.ViewTreeObserver
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 对话页录屏（R71 第二批，D-002G）：开发测试阶段，诊断包里带上最近几分钟的对话页画面，看出字动画、闪烁、切换这些截图看不出的问题。
 *
 * 做法（参考 Sentry 移动端 Session Replay：截本 App 窗口 + 没变化不截 + H.264 小码率分段）：
 * - 只用 PixelCopy 截本 App 自己的窗口（不用系统录屏 MediaProjection）：录不到别的软件、状态栏、通知、输入法、系统弹窗，也不用每次弹授权；
 * - 只在对话页录（离开对话页、切到后台就停），设置页（会填密钥的地方）不录；
 * - 画面缩到宽 [WIDTH] 像素直接由 PixelCopy 缩放；在说话/处理时每秒 [FPS_ACTIVE] 帧，闲着每秒 [FPS_IDLE] 帧，界面没重画就跳过这一帧；
 * - 每 [SEGMENT_SEC] 秒一个 mp4，只留最近 [KEEP_SEGMENTS] 段（约 10 分钟，覆盖一次会话全程），在缓存目录，不会越用越大。
 * 文件名带开始时间（毫秒），和诊断记录 journal.jsonl 的时间对得上。
 */
object ScreenRecorder {
    const val DIR = "diag-screen"
    const val WIDTH = 540
    const val FPS_ACTIVE = 12
    const val FPS_IDLE = 1
    const val SEGMENT_SEC = 30
    const val KEEP_SEGMENTS = 20
    const val BITRATE = 400_000   // 留 10 分钟后控制最坏体积（一直大面积变化时 10 分钟约 30 MB，平时文字页没变化不截，约几 MB）

    @Volatile private var session: Session? = null

    fun dir(activity: Activity): File = File(activity.cacheDir, DIR)

    /** 对话页显示时调用；[active] 返回 true 表示正在听/处理/朗读（用高帧率） */
    fun start(activity: Activity, active: () -> Boolean) {
        if (session != null) return
        if (com.offlinetranslator.app.core.IntimatePrivacy.diagOff) return   // M6：亲密模式下不录屏
        runCatching { session = Session(activity, active).also { it.begin() } }
            .onFailure { DiagJournal.record("screen_fail", mapOf("error" to it.toString().take(200))) }
    }

    fun stop() {
        session?.let { runCatching { it.end() }; closing = it.thread }
        session = null
    }

    /** 最近停掉的那次录屏的后台线程（可能还在写最后一段） */
    @Volatile private var closing: Thread? = null

    /** 等停掉的录屏把最后一段写完（清除前调用，免得删完又写出一段旧的） */
    fun awaitClosed() { runCatching { closing?.join(5_000) }; closing = null }

    /** 只留最新的 [keep] 段（按文件名里的开始时间） */
    fun prune(dir: File, keep: Int): Int {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".mp4") }?.sortedByDescending { it.name } ?: return 0
        var n = 0
        files.drop(keep).forEach { if (it.delete()) n++ }
        return n
    }

    /** 缩放后的尺寸：宽 [WIDTH]（不比原来大），高按比例，都取偶数（编码器要求） */
    fun scaledSize(w: Int, h: Int): Pair<Int, Int> {
        val tw = minOf(WIDTH, w).let { it - it % 2 }
        val th = (h.toLong() * tw / w).toInt().let { it - it % 2 }
        return tw to th
    }

    private class Session(val activity: Activity, val active: () -> Boolean) {
        val thread = HandlerThread("diag-screen").apply { start() }
        private val handler = Handler(thread.looper)
        private val running = AtomicBoolean(false)
        @Volatile private var dirty = true
        private val drawListener = ViewTreeObserver.OnDrawListener { dirty = true }
        private var codec: MediaCodec? = null
        private var input: Surface? = null
        private var muxer: MediaMuxer? = null
        private var track = -1
        private var muxing = false
        private var segStart = 0L
        private var frames = 0
        private var lastCapture = 0L
        private var bitmap: Bitmap? = null
        private val info = MediaCodec.BufferInfo()

        fun begin() {
            val decor = activity.window.decorView
            val w = decor.width.takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels
            val h = decor.height.takeIf { it > 0 } ?: activity.resources.displayMetrics.heightPixels
            val (tw, th) = scaledSize(w, h)
            bitmap = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
            decor.viewTreeObserver.addOnDrawListener(drawListener)
            running.set(true)
            handler.post { openSegment() }
            handler.post(tick)
        }

        fun end() {
            running.set(false)
            runCatching { activity.window.decorView.viewTreeObserver.removeOnDrawListener(drawListener) }
            handler.post {
                closeSegment()
                bitmap?.recycle(); bitmap = null
                thread.quitSafely()
            }
        }

        private val tick = object : Runnable {
            override fun run() {
                if (!running.get()) return
                // M6：录着录着打开了亲密模式：这段起不再截
                if (com.offlinetranslator.app.core.IntimatePrivacy.diagOff) { handler.postDelayed(this, 1000L); return }
                val fps = if (runCatching(active).getOrDefault(false)) FPS_ACTIVE else FPS_IDLE
                if (System.currentTimeMillis() - segStart >= SEGMENT_SEC * 1000L && frames > 0) { closeSegment(); openSegment() }
                // 没重画就不截；但至少每 5 秒补一帧，录像时间轴才和诊断记录对得上
                if (dirty || frames == 0 || System.currentTimeMillis() - lastCapture >= 5000) capture()
                handler.postDelayed(this, 1000L / fps)
            }
        }

        private fun capture() {
            val bmp = bitmap ?: return
            val surface = input ?: return
            dirty = false
            lastCapture = System.currentTimeMillis()
            runCatching {
                PixelCopy.request(activity.window, bmp, { result ->
                    if (result != PixelCopy.SUCCESS || !running.get()) return@request
                    runCatching {
                        val c = surface.lockHardwareCanvas()
                        c.drawBitmap(bmp, null, Rect(0, 0, bmp.width, bmp.height), null)
                        surface.unlockCanvasAndPost(c)
                        frames++
                        drain(false)
                    }
                }, handler)
            }
        }

        private fun openSegment() {
            val bmp = bitmap ?: return
            runCatching {
                val dir = File(activity.cacheDir, DIR).apply { mkdirs() }
                segStart = System.currentTimeMillis()
                frames = 0
                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, bmp.width, bmp.height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
                    setInteger(MediaFormat.KEY_FRAME_RATE, FPS_ACTIVE)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 5)
                }
                val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                input = c.createInputSurface()
                c.start()
                codec = c
                muxer = MediaMuxer(File(dir, "screen-$segStart.mp4").absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                track = -1; muxing = false
                dirty = true
                prune(dir, KEEP_SEGMENTS)
            }.onFailure {
                DiagJournal.record("screen_fail", mapOf("error" to it.toString().take(200)))
                running.set(false)
            }
        }

        private fun closeSegment() {
            val c = codec ?: return
            runCatching { c.signalEndOfInputStream(); drain(true) }
            runCatching { c.stop() }; runCatching { c.release() }
            runCatching { input?.release() }
            runCatching { if (muxing) muxer?.stop() }
            runCatching { muxer?.release() }
            val empty = !muxing
            codec = null; input = null; muxer = null; muxing = false
            if (empty) File(File(activity.cacheDir, DIR), "screen-$segStart.mp4").delete()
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
}
