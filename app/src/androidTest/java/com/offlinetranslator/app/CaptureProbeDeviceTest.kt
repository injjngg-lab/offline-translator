package com.offlinetranslator.app

import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.core.CaptureProbe
import com.offlinetranslator.app.media.CaptureService
import com.offlinetranslator.app.media.ProjectionRequestActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 内录其他软件的声音（R55 实时字幕 V0）：弹系统同意框 → 内录服务 → 放测试音，核对
 * ① 用途 MEDIA 的声音抓得到、频率对得上，记下“放出到抓到”的延迟；
 * ② 用途 VOICE_COMMUNICATION（像通话/听筒语音）抓不到；
 * ③ 放音方设“只许系统录”（模拟禁止被录的软件）抓不到，检测判为“有播放但静音”；
 * ④ 停止后服务结束。
 * 同意框：先用 appops 允许（CI 不用点），不行再用 uiautomator 点“整个屏幕/开始”。
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class CaptureProbeDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "CAP $msg")

    private fun shell(cmd: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    private fun waitUntil(ms: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (!cond()) {
            if (System.currentTimeMillis() > end) return false
            Thread.sleep(100)
        }
        return true
    }

    /** 同意框没被 appops 自动放行时，按界面文字点 */
    private fun tapConsent() {
        val labels = listOf("Entire screen", "整个屏幕", "Start now", "Start", "立即开始", "开始", "Next")
        repeat(6) {
            shell("uiautomator dump /data/local/tmp/ui.xml")
            val xml = shell("cat /data/local/tmp/ui.xml")
            val nodes = Regex("""text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)]\[(\d+),(\d+)]"""").findAll(xml).toList()
            log("同意框界面文字：" + nodes.map { it.groupValues[1] }.filter { it.isNotBlank() }.take(12))
            val hit = labels.firstNotNullOfOrNull { l -> nodes.firstOrNull { it.groupValues[1] == l } } ?: run {
                nodes.firstOrNull { it.groupValues[1] == "A single app" || it.groupValues[1] == "单个应用" }
            }
            if (hit == null) { Thread.sleep(700); return@repeat }
            val (x1, y1, x2, y2) = hit.groupValues.drop(2).map { it.toInt() }
            shell("input tap ${(x1 + x2) / 2} ${(y1 + y2) / 2}")
            Thread.sleep(900)
            if (CaptureService.state.value.active) return
        }
    }

    private fun startCapture() {
        if (CaptureService.state.value.active) return
        shell("appops set ${app.packageName} PROJECT_MEDIA allow")
        app.startActivity(
            Intent(app, ProjectionRequestActivity::class.java)
                .putExtra(CaptureService.EXTRA_EXCLUDE_SELF, false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        if (!waitUntil(6000) { CaptureService.state.value.active }) {
            log("appops 没有自动放行，试着点同意框")
            tapConsent()
        }
        val ok = waitUntil(8000) { CaptureService.state.value.active }
        log("内录服务启动=$ok 采样率=${CaptureService.state.value.sourceRate} 错误=${CaptureService.state.value.error}")
        assertTrue("内录服务没启动：${CaptureService.state.value.error}", ok)
    }

    /** 放 ms 毫秒的正弦音，返回开始写入的时刻 */
    private fun playTone(usage: Int, ms: Int, hz: Double, policy: Int? = null): Long {
        val rate = 48000
        val attrs = AudioAttributes.Builder().setUsage(usage)
            .setContentType(if (usage == AudioAttributes.USAGE_VOICE_COMMUNICATION) AudioAttributes.CONTENT_TYPE_SPEECH else AudioAttributes.CONTENT_TYPE_MUSIC)
            .apply { if (policy != null && Build.VERSION.SDK_INT >= 29) setAllowedCapturePolicy(policy) }
            .build()
        val n = rate * ms / 1000
        val pcm = ShortArray(n) { (12000 * sin(2 * PI * hz * it / rate)).toInt().toShort() }
        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(rate / 10 * 2)
            .build()
        val t0 = System.currentTimeMillis()
        track.play()
        var off = 0
        while (off < n) {
            val w = track.write(pcm, off, minOf(rate / 50, n - off))
            if (w <= 0) { log("AudioTrack.write 返回 $w"); break }
            off += w
        }
        Thread.sleep(200)
        track.stop(); track.release()
        return t0
    }

    /** 抓到的声音里 hz 这个频率占的能量比例（Goertzel） */
    private fun toneShare(pcm: ShortArray, hz: Double): Double {
        if (pcm.isEmpty()) return 0.0
        val w = 2 * PI * hz / 16000
        val c = 2 * cos(w)
        var s1 = 0.0; var s2 = 0.0; var total = 0.0
        for (v in pcm) {
            val x = v / 32768.0
            val s0 = x + c * s1 - s2
            s2 = s1; s1 = s0
            total += x * x
        }
        val p = s1 * s1 + s2 * s2 - c * s1 * s2
        return if (total <= 0) 0.0 else (2 * p / pcm.size) / total
    }

    /** App 私有目录里除模型和测试数据以外的总字节数（检查内录不落盘、不堆缓存） */
    private fun appBytes(): Long {
        fun size(f: java.io.File): Long = if (f.isFile) f.length() else (f.listFiles()?.sumOf { size(it) } ?: 0L)
        val skip = setOf("models", "ci")
        return (app.filesDir.listFiles()?.filter { it.name !in skip }?.sumOf { size(it) } ?: 0L) + size(app.cacheDir)
    }

    private fun probe(name: String, play: () -> Long): Pair<CaptureProbe.Verdict, Int> {
        CaptureService.beginProbe(app, name)
        val t0 = play()
        Thread.sleep(400)
        val st = CaptureService.state.value
        val firstMs = st.firstHeardAtMs
        CaptureService.finishProbe()
        val r = CaptureService.results(app).first { it.app == name }
        log("$name → ${r.verdict} 峰值 ${"%.1f".format(r.peakDb)} dB 听到 ${st.heardMs} ms 系统显示播放 ${st.playingMs} ms 首次听到 $firstMs ms（放音开始于检测后 ${t0 % 100000}）")
        return r.verdict to firstMs
    }

    @Test
    fun a_capturesMediaButNotCallsOrBlocked() {
        assumeTrue("安卓 10 以下没有内录", Build.VERSION.SDK_INT >= 29)
        CaptureService.clearResults(app)
        val bytes0 = appBytes()
        startCapture()
        Thread.sleep(500)
        // ① 媒体声音：抓得到、频率对得上
        val before = CaptureService.Ring.total()
        val (v1, first) = probe("测试·媒体") { playTone(AudioAttributes.USAGE_MEDIA, 3000, 440.0) }
        val got = CaptureService.Ring.total() - before
        val tail = CaptureService.Ring.recent(2000)
        val share = toneShare(tail, 440.0)
        log("媒体：抓到 $got 个采样，最后 2 秒 440Hz 能量占比 ${"%.2f".format(share)}，放出到抓到约 $first ms")
        assertEquals("用途 MEDIA 的声音应该能录到", CaptureProbe.Verdict.HEARD, v1)
        assertTrue("抓到的不是放的 440Hz（占比 $share）", share > 0.3)
        // ② 通话用途：系统不给录
        val (v2, _) = probe("测试·通话") { playTone(AudioAttributes.USAGE_VOICE_COMMUNICATION, 3500, 660.0) }
        assertNotEquals("通话用途的声音不该被录到", CaptureProbe.Verdict.HEARD, v2)
        // ③ 放音方禁止被录（模拟 Spotify、Netflix 之类）
        val (v3, _) = probe("测试·禁录") { playTone(AudioAttributes.USAGE_MEDIA, 3500, 550.0, AudioAttributes.ALLOW_CAPTURE_BY_SYSTEM) }
        assertNotEquals("禁止被录的声音不该被录到", CaptureProbe.Verdict.HEARD, v3)
        log("结论：媒体=$v1 通话=$v2 禁录=$v3")
        log(CaptureProbe.report(CaptureService.results(app), "模拟器"))
        // 声音只在内存里过：内录 10 多秒后 App 目录增长应只有检测结果那几行文字
        val grown = appBytes() - bytes0
        log("内录期间 App 目录增长 $grown 字节")
        assertTrue("内录期间 App 目录增长了 $grown 字节（声音不该落盘）", grown < 64 * 1024)
        // ④ 停止
        CaptureService.stop(app)
        assertTrue("停止后内录服务没结束", waitUntil(5000) { !CaptureService.state.value.active })
    }
}
