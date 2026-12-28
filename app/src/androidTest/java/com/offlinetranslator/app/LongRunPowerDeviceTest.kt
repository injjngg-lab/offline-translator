package com.offlinetranslator.app

import android.system.Os
import android.system.OsConstants
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.PowerStats
import com.offlinetranslator.app.core.QualityTier
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 连续使用 30 分钟（清单第二轮 E6，R103，D-005S）：快速档连续对话，按真实速度从“麦克风”不停放真人录音
 * （中文、英语一来一回，中间停 2.5 秒），每分钟记一次：这一分钟用掉的处理器秒数、内存 PSS、线程数、
 * 译完几句、识别每次解码和快速档翻译每次平均多久（越用越慢、内存越用越涨、线程越开越多都能看出来）。
 * 结果 files/ci/perf-longrun.json（CI 取回 perf-longrun.json）。只记录不卡门槛。
 * 时长由 tests/ci/long-run-minutes.txt 定（run_device_tests.sh 传 -e minutes N；0 或没有就跳过）。
 */
@RunWith(AndroidJUnit4::class)
class LongRunPowerDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun wav(name: String) = File(File(app.filesDir, "ci"), "testdata/$name.wav")
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "LONGRUN $msg")
    private val tick = Os.sysconf(OsConstants._SC_CLK_TCK).toDouble().coerceAtLeast(1.0)

    private fun processCpu(): Double {
        val line = File("/proc/self/stat").readText()
        val f = line.substring(line.lastIndexOf(')') + 2).trim().split(' ')
        return (f[11].toLong() + f[12].toLong()) / tick
    }

    private fun pcm(f: FloatArray) = ShortArray(f.size) { (f[it] * 32767f).toInt().coerceIn(-32768, 32767).toShort() }

    @Test
    fun continuousUseMinuteByMinute() {
        val minutes = InstrumentationRegistry.getArguments().getString("minutes")?.toIntOrNull() ?: 0
        assumeTrue("没要求跑长时间测试", minutes > 0)
        assumeTrue("没有测试录音", wav("zh").exists() && wav("en").exists())
        val s = app.settings
        s.myLang = Lang.ZH
        s.partnerLang = Lang.EN
        s.qualityTier = QualityTier.STANDARD
        s.speakEnabled = false
        val c = app.controller
        c.onLanguagesChanged()
        c.clear()
        val zh = pcm(OnDeviceTest.readWav16k(wav("zh")))
        val en = pcm(OnDeviceTest.readWav16k(wav("en")))
        val gap = 40000
        // 一直循环放：中文、停 2.5 秒、英语、停 2.5 秒……
        var pos = 0L; var t0 = 0L
        val cycle = zh.size + gap + en.size + gap
        AudioCapture.testFeed = { buf, n ->
            if (t0 == 0L) t0 = System.nanoTime()
            for (i in 0 until n) {
                val p = ((pos + i) % cycle).toInt()
                buf[i] = when {
                    p < zh.size -> zh[p]
                    p < zh.size + gap -> 0
                    p < zh.size + gap + en.size -> en[p - zh.size - gap]
                    else -> 0
                }
            }
            pos += n
            val wait = t0 + pos * 1_000_000_000L / 16000 - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            n
        }
        val rows = JSONArray()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
                sc.onActivity { it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                Thread.sleep(2000)
                var on = false
                sc.onActivity { on = c.setContinuous(true) }
                assumeTrue("中文+英语应能开连续对话", on)
                var lastCpu = processCpu(); var lastDone = 0
                PowerStats.reset()
                for (m in 1..minutes) {
                    Thread.sleep(60_000)
                    val cpu = processCpu()
                    val done = c.state.value.messages.count { it.status == MsgStatus.DONE }
                    val failed = c.state.value.messages.count { it.status == MsgStatus.FAILED }
                    val st = PowerStats.snapshot(); PowerStats.reset()
                    fun avg(k: String) = st[k]?.let { if (it[0] > 0) it[1].toDouble() / it[0] else 0.0 } ?: 0.0
                    val row = JSONObject()
                        .put("minute", m)
                        .put("cpu_s", "%.1f".format(cpu - lastCpu).toDouble())
                        .put("pss_mb", android.os.Debug.getPss() / 1024)
                        .put("threads", File("/proc/self/task").list()?.size ?: 0)
                        .put("done_this_min", done - lastDone)
                        .put("failed_total", failed)
                        .put("messages", c.state.value.messages.size)
                        .put("decode_avg_ms", avg("识别（每次解码）").toInt())
                        .put("decode_calls", st["识别（每次解码）"]?.get(0) ?: 0)
                        .put("mt_fast_avg_ms", avg("翻译（快速档小模型）").toInt())
                        .put("mt_llm_avg_ms", avg("翻译（混元等大模型）").toInt())
                    rows.put(row)
                    log("第 $m 分钟 $row")
                    lastCpu = cpu; lastDone = done
                }
                sc.onActivity { c.setContinuous(false) }
            }
        } finally {
            AudioCapture.testFeed = null
            runCatching { c.setContinuous(false) }
        }
        val out = JSONObject()
            .put("schema", 1)
            .put("note", "模拟器 x86_64；快速档中-英连续对话不停说，每分钟一行。只记录；看越用越慢/内存涨/线程涨")
            .put("cores", Runtime.getRuntime().availableProcessors())
            .put("minutes", rows)
        File(File(app.filesDir, "ci").apply { mkdirs() }, "perf-longrun.json").writeText(out.toString(1))
    }
}
