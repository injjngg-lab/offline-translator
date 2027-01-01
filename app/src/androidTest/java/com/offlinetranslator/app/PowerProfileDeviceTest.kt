package com.offlinetranslator.app

import android.system.Os
import android.system.OsConstants
import android.view.FrameMetrics
import android.view.Window
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.QualityTier
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * 快速档耗电量尺（用户 12-27：“也该考虑耗电和发热问题，要不停地优化…以快速档为主”，D-005S）。
 * 模拟器量不了真实电量，量的是耗电的主要来源——处理器用了多少时间（按线程分组，看是哪一环在花），
 * 以及屏幕重画了多少帧。三段，每段都换算成“每分钟用掉多少处理器秒”：
 *  1. 打开对话页不说话（按住说话模式，麦克风关着）——屏幕本身的开销；
 *  2. 连续对话开着、一直没人说话——实际使用中最长的时间段，应接近 0；
 *  3. 连续对话、两人一来一回说（中文、英语各一句，中间停 2.5 秒）——真正干活时；
 *  3b. 同样说话但关掉诊断录屏和原始录音（正式版应默认关，量它们各占多少）；
 *  3c. 同 3b，但识别线程按改前做法空转等活（OrtTuning.noSpin=false），对比省电和快慢；
 *  3d. 同 3b，但当成手机快热了（ThermalGuard.forced=2）：12-28 起动作改成英语吵时草稿只用小模型、刷新不放慢（D-010S）。
 * 资源使用（用户 12-27 追加“优化资源使用”）：每段末尾记内存 PSS 和线程数。
 * 结果写到 files/ci/perf-power.json（CI 取回到 perf-power.json），每轮对比；只记录不卡门槛。
 */
@RunWith(AndroidJUnit4::class)
class PowerProfileDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun wav(name: String) = File(File(app.filesDir, "ci"), "testdata/$name.wav")
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "POWER $msg")
    private val tick = Os.sysconf(OsConstants._SC_CLK_TCK).toDouble().coerceAtLeast(1.0)

    /** 进程总处理器时间（秒，含已经结束的线程） */
    private fun processCpu(): Double = statTimes(File("/proc/self/stat").readText())?.second ?: 0.0

    /** /proc/.../stat 一行 → (线程名, 用户态+内核态秒数) */
    private fun statTimes(line: String): Pair<String, Double>? {
        val l = line.indexOf('('); val r = line.lastIndexOf(')')
        if (l < 0 || r < l) return null
        val f = line.substring(r + 2).trim().split(' ')
        if (f.size < 13) return null
        return line.substring(l + 1, r) to (f[11].toLong() + f[12].toLong()) / tick
    }

    /** 每个活着的线程：tid → (名字, 秒) */
    private fun threads(): Map<String, Pair<String, Double>> {
        val out = HashMap<String, Pair<String, Double>>()
        File("/proc/self/task").listFiles()?.forEach { t ->
            runCatching { statTimes(File(t, "stat").readText()) }.getOrNull()?.let { out[t.name] = it }
        }
        return out
    }

    /** 线程名去掉编号归成一组（DefaultDispatcher-worker-3 → DefaultDispatcher-worker-#） */
    private fun group(name: String) = name.replace(Regex("\\d+"), "#")

    private class Phase(val name: String, val seconds: Double, val cpu: Double, val frames: Int, val groups: List<Pair<String, Double>>, val exited: Double, val pssMb: Long, val threads: Int, val stages: Map<String, LongArray>)

    private fun measure(name: String, sc: ActivityScenario<MainActivity>, seconds: Int, during: () -> Unit = {}): Phase {
        val frames = AtomicInteger()
        val listener = Window.OnFrameMetricsAvailableListener { _, _, _ -> frames.incrementAndGet() }
        // 屏幕要亮着才会画帧（模拟器默认一会儿就灭屏，上一轮三段都记成 0 帧）
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        sc.onActivity {
            it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            it.window.addOnFrameMetricsAvailableListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        }
        com.offlinetranslator.app.core.PowerStats.reset()
        val t0 = threads(); val p0 = processCpu(); val w0 = System.nanoTime()
        val worker = Thread({ runCatching { during() } }, "test-feed").apply { start() }
        Thread.sleep(seconds * 1000L)
        worker.join(5_000)
        val t1 = threads(); val p1 = processCpu(); val wall = (System.nanoTime() - w0) / 1e9
        sc.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
        val byGroup = HashMap<String, Double>()
        var live = 0.0
        for ((tid, v) in t1) {
            if (v.first == "test-feed" || v.first.startsWith("Instr")) continue
            val d = v.second - (t0[tid]?.second ?: 0.0)
            if (d <= 0) continue
            live += d
            byGroup.merge(group(v.first), d, Double::plus)
        }
        // 测试自己的线程不算：从进程总数里扣掉
        val testOwn = t1.filter { it.value.first == "test-feed" || it.value.first.startsWith("Instr") }
            .entries.sumOf { (tid, v) -> v.second - (t0[tid]?.second ?: 0.0) }
        val cpu = (p1 - p0 - testOwn).coerceAtLeast(0.0)
        val ph = Phase(name, wall, cpu, frames.get(), byGroup.entries.sortedByDescending { it.value }.map { it.key to it.value }, (cpu - live).coerceAtLeast(0.0),
            android.os.Debug.getPss() / 1024, t1.size, com.offlinetranslator.app.core.PowerStats.snapshot())
        log("%s：%.0f 秒，处理器 %.1f 秒（每分钟 %.1f 秒），画了 %d 帧（每秒 %.1f），已结束线程 %.1f 秒，内存 PSS %d MB，线程 %d 个".format(
            name, wall, cpu, cpu / wall * 60, ph.frames, ph.frames / wall, ph.exited, ph.pssMb, ph.threads))
        for ((g, s) in ph.groups.take(15)) log("%s   %-32s %.2f 秒（每分钟 %.2f）".format(name, g, s, s / wall * 60))
        for ((k, v) in ph.stages.entries.sortedByDescending { it.value[1] }) {
            log("%s   环节 %s：%d 次，经过 %.1f 秒，本线程处理器 %.1f 秒，录音 %.1f 秒".format(name, k, v[0], v[1] / 1000.0, v[2] / 1000.0, v[3] / 1000.0))
        }
        return ph
    }

    private fun pcm(f: FloatArray) = ShortArray(f.size) { (f[it] * 32767f).toInt().coerceIn(-32768, 32767).toShort() }

    /** 按真实速度从“麦克风”放一段录音 */
    private fun feedOf(pcm: ShortArray): (ShortArray, Int) -> Int {
        var pos = 0; var t0 = 0L
        return { buf, n ->
            if (t0 == 0L) t0 = System.nanoTime()
            for (i in 0 until n) buf[i] = if (pos + i < pcm.size) pcm[pos + i] else 0
            pos += n
            val wait = t0 + pos * 1_000_000_000L / 16000 - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            n
        }
    }

    @Test
    fun fastTierPowerProfile() {
        assumeTrue("没有测试录音", wav("zh").exists() && wav("en").exists())
        val s = app.settings
        s.myLang = Lang.ZH
        s.partnerLang = Lang.EN
        s.qualityTier = QualityTier.STANDARD
        s.speakEnabled = false
        val c = app.controller
        c.onLanguagesChanged()
        c.clear()
        val zh = OnDeviceTest.readWav16k(wav("zh"))
        val en = OnDeviceTest.readWav16k(wav("en"))
        // 一来一回：中文一句、停 2.5 秒、英语一句、停 2.5 秒……约 180 秒；前面留 1 秒安静
        val talk = ArrayList<Short>(16000 * 200)
        repeat(16000) { talk.add(0) }
        var k = 0
        while (talk.size < 16000 * 180) {
            for (v in pcm(if (k % 2 == 0) zh else en)) talk.add(v)
            repeat(40000) { talk.add(0) }
            k++
        }
        val talkPcm = talk.toShortArray()
        // 安静但不是绝对 0：加一点点底噪（像安静房间），说话检测照常在算
        val rnd = java.util.Random(7)
        val quiet = ShortArray(16000 * 200) { (rnd.nextGaussian() * 30).toInt().toShort() }
        val phases = ArrayList<Phase>()
        var switchPss: Pair<Long, Long>? = null
        var switchModels = ""
        try {
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                Thread.sleep(2000)
                // 热身：识别、翻译模型先各跑一遍（刚打开时的加载另有冷启动测试量）
                c.submitAudio(null, en)
                val warm = System.currentTimeMillis() + 180_000
                while (System.currentTimeMillis() < warm && c.state.value.messages.none { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED }) Thread.sleep(200)
                Thread.sleep(3000)
                c.clear()
                Thread.sleep(2000)

                phases += measure("1 对话页开着不说话（麦克风关）", sc, 60)

                AudioCapture.testFeed = feedOf(quiet)
                var on = false
                sc.onActivity { on = c.setContinuous(true) }
                assumeTrue("中文+英语应能开连续对话", on)
                Thread.sleep(3000)
                phases += measure("2 连续对话开着、没人说话", sc, 120)
                sc.onActivity { c.setContinuous(false) }
                Thread.sleep(2000)

                AudioCapture.testFeed = feedOf(talkPcm)
                sc.onActivity { c.setContinuous(true) }
                phases += measure("3 连续对话、一来一回说话", sc, 180)
                val done = c.state.value.messages.count { it.status == MsgStatus.DONE }
                log("3 段里译完 $done 句（应约 ${k} 句）")
                sc.onActivity { c.setContinuous(false) }
                Thread.sleep(2000)

                // 3b 同样说话，但关掉诊断录屏和原始录音（正式版要默认关，量这两样各占多少）
                val oldScreen = s.diagScreenRecord; val oldRaw = s.diagKeepAudio
                try {
                    s.diagScreenRecord = false
                    com.offlinetranslator.app.diag.ScreenRecorder.stop()
                    s.diagKeepAudio = false   // 开麦时据此关原始录音和每句录音片段
                    c.clear()
                    AudioCapture.testFeed = feedOf(talkPcm)
                    sc.onActivity { c.setContinuous(true) }
                    phases += measure("3b 同样说话、关诊断录屏和录音", sc, 120)
                    sc.onActivity { c.setContinuous(false) }
                    Thread.sleep(2000)

                    // 3c 和 3b 一样，只把识别的“空转等活”打开（改前的老做法），对比省了多少、慢了多少
                    com.offlinetranslator.app.asr.OrtTuning.noSpin = false
                    try {
                        c.reloadRecognizers()
                        c.clear()
                        c.submitAudio(null, en)
                        val w3 = System.currentTimeMillis() + 180_000
                        while (System.currentTimeMillis() < w3 && c.state.value.messages.none { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED }) Thread.sleep(200)
                        Thread.sleep(2000)
                        c.clear()
                        AudioCapture.testFeed = feedOf(talkPcm)
                        sc.onActivity { c.setContinuous(true) }
                        phases += measure("3c 同 3b、识别线程空转（改前做法）", sc, 120)
                        sc.onActivity { c.setContinuous(false) }
                    } finally {
                        com.offlinetranslator.app.asr.OrtTuning.noSpin = true
                        c.reloadRecognizers()
                    }
                    Thread.sleep(2000)
                    // 3d 和 3b 一样，但当成手机快热了：英语吵时草稿只用小模型（D-010S 提前防热），看省多少
                    com.offlinetranslator.app.core.ThermalGuard.forced = 2
                    try {
                        c.clear()
                        AudioCapture.testFeed = feedOf(talkPcm)
                        sc.onActivity { c.setContinuous(true) }
                        phases += measure("3d 同 3b、当成手机发热（草稿只用小模型）", sc, 120)
                        sc.onActivity { c.setContinuous(false) }
                    } finally {
                        com.offlinetranslator.app.core.ThermalGuard.forced = null
                    }
                } finally {
                    s.diagScreenRecord = oldScreen
                    s.diagKeepAudio = oldRaw
                }
                // 资源：换一对语言（中-日）译一句后，中-英那套模型应放掉，内存不该比只开中-英时高很多
                val pssEn = android.os.Debug.getPss() / 1024
                log("4 换语言前内存里的模型：${c.loadedModels()}")
                if (wav("ja").exists()) {
                    s.partnerLang = Lang.JA
                    c.onLanguagesChanged()
                    c.clear()
                    c.submitAudio(null, OnDeviceTest.readWav16k(wav("ja")))
                    val w = System.currentTimeMillis() + 180_000
                    while (System.currentTimeMillis() < w && c.state.value.messages.none { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED }) Thread.sleep(200)
                    Thread.sleep(3000)
                    Runtime.getRuntime().gc()
                    Thread.sleep(1000)
                    val pssJa = android.os.Debug.getPss() / 1024
                    log("4 换语言：中-英用完 PSS $pssEn MB → 换中-日译一句后 $pssJa MB")
                    log("4 换语言后内存里的模型：${c.loadedModels()}")
                    switchModels = c.loadedModels()
                    switchPss = pssEn to pssJa
                    s.partnerLang = Lang.EN
                    c.onLanguagesChanged()
                }
            }
        } finally {
            AudioCapture.testFeed = null
            runCatching { c.setContinuous(false) }
        }
        val out = JSONObject()
        out.put("schema", 2)
        out.put("note", "模拟器 x86_64（软件画图），处理器秒/分钟是耗电的主要来源；按线程名分组，同组编号去掉。只记录，每轮对比；真机看系统设置→电池→本应用")
        out.put("cores", Runtime.getRuntime().availableProcessors())
        val arr = JSONArray()
        for (p in phases) {
            arr.put(JSONObject().apply {
                put("phase", p.name)
                put("seconds", "%.1f".format(p.seconds).toDouble())
                put("cpu_s", "%.2f".format(p.cpu).toDouble())
                put("cpu_s_per_min", "%.2f".format(p.cpu / p.seconds * 60).toDouble())
                put("frames_per_s", "%.1f".format(p.frames / p.seconds).toDouble())
                put("exited_threads_cpu_s", "%.2f".format(p.exited).toDouble())
                put("pss_mb", p.pssMb)
                put("threads", p.threads)
                put("groups", JSONObject().apply { for ((g, v) in p.groups.take(20)) put(g, "%.2f".format(v).toDouble()) })
                put("stages", JSONObject().apply {
                    for ((k, v) in p.stages) put(k, JSONObject().put("calls", v[0]).put("wall_ms", v[1]).put("cpu_ms", v[2]).put("audio_s", v[3] / 1000.0))
                })
            })
        }
        out.put("phases", arr)
        switchPss?.let { out.put("lang_switch_pss_mb", JSONObject().put("zh_en", it.first).put("after_zh_ja", it.second).put("models_after", switchModels)) }
        val dir = File(app.filesDir, "ci").apply { mkdirs() }
        File(dir, "perf-power.json").writeText(out.toString(1))
        log("结果 " + out.toString())
    }
}
