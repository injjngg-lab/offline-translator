package com.offlinetranslator.app

import android.media.MediaMetadataRetriever
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.diag.DiagJournal
import com.offlinetranslator.app.diag.RawAudio
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random

/**
 * R71 第三批（D-003G，用户 12-23 同意的 340c67d 诊断方案）的门槛：一段“说话 → 8 秒空白（底噪）→ 说话”的回放从麦克风进来，
 * 诊断记录里不用倒推就能看出空白期间每一秒的放大前音量、放大倍数和说话检测状态；每段有切段原因和收音时钟起止；
 * 连续原始录音（放大前）存成 m4a、时长对得上。在 OnDeviceTest 之后跑（模型和测试录音已搬好）。
 */
@RunWith(AndroidJUnit4::class)
class DiagCaptureDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "DIAGCAP $msg")

    @Test
    fun gapIsVisibleInTimeline() {
        val f = File(File(app.filesDir, "ci"), "testdata/en.wav")
        assumeTrue("没有测试录音", f.exists())
        val s = app.settings
        s.myLang = Lang.ZH
        s.partnerLang = Lang.EN
        s.manualStop = false
        s.autoDetect = false
        s.speakEnabled = false
        s.diagKeepAudio = true
        val c = app.controller
        c.clear()
        RawAudio.dir()?.listFiles()?.forEach { it.delete() }
        val one = OnDeviceTest.readWav16k(f)
        val rnd = Random(7)
        val pcm = ArrayList<Short>()
        fun silence(sec: Double) = repeat((sec * 16000).toInt()) { pcm.add((rnd.nextGaussian() * 30).toInt().toShort()) }   // 约 −60 dBFS 底噪
        fun speech() = one.forEach { pcm.add((it * 32767f).toInt().coerceIn(-32768, 32767).toShort()) }
        silence(0.5); speech()
        val gapFrom = pcm.size / 16000.0
        silence(8.0)
        val gapTo = pcm.size / 16000.0
        speech(); silence(1.5)
        val data = pcm.toShortArray()
        val total = data.size / 16000.0
        var pos = 0
        var t0 = 0L
        AudioCapture.testFeed = { buf, n ->
            if (t0 == 0L) t0 = System.nanoTime()
            for (i in 0 until n) buf[i] = if (pos + i < data.size) data[pos + i] else 0
            pos += n
            val wait = t0 + pos * 1_000_000_000L / 16000 - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            n
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                Thread.sleep(1500)
                sc.onActivity { c.pressStart(Side.PARTNER) }
                while (pos < data.size) Thread.sleep(100)
                sc.onActivity { c.pressEnd(Side.PARTNER, 200) }
                val end = System.currentTimeMillis() + 180_000
                while (System.currentTimeMillis() < end) {
                    val st = c.state.value
                    if (!st.busy && st.messages.isNotEmpty() && st.messages.all { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED || it.status == MsgStatus.UNCLEAR }) break
                    Thread.sleep(200)
                }
                Thread.sleep(2500)
            }
        } finally {
            AudioCapture.testFeed = null
            c.stopListening()
        }
        // 停止收音不等待（收音循环在后台收尾），等它把关麦那行写完再读
        var j = emptyList<JSONObject>()
        val until = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < until) {
            j = DiagJournal.snapshot().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
            val lastOn = j.indexOfLast { it.optString("kind") == "mic" && it.optBoolean("on") }
            if (lastOn >= 0 && j.drop(lastOn).any { it.optString("kind") == "mic" && !it.optBoolean("on") }) break
            Thread.sleep(200)
        }
        val wall = j.lastOrNull { it.optString("kind") == "mic" && it.optBoolean("on") }?.optLong("micWall") ?: 0L
        assertTrue("没有开麦记录", wall > 0)
        val vads = j.filter { it.optString("kind") == "vad" && it.optLong("micWall") == wall }
        val cuts = j.filter { it.optString("kind") == "cut" && it.optLong("micWall") == wall }
        for (v in vads) log("vad %.0f 秒 放大前 %s dB 倍数 %s–%s 检测 %s 提前 %s".format(v.optLong("micMs") / 1000.0, v.opt("rawDb"), v.opt("gainMin"), v.opt("gainMax"), v.opt("speech"), v.opt("early")))
        for (x in cuts) log("cut ${x.optString("cut")} ${x.optLong("segStartMs")}–${x.optLong("segEndMs")} ms 倍数 ${x.opt("gainMin")}/${x.opt("gainMed")}/${x.opt("gainMax")} 放大前 ${x.opt("rawRmsDb")} dB")
        assertTrue("每秒一行的时间线不够：${vads.size} 行，录音 $total 秒", vads.size >= total.toInt() - 1)
        // 空白中间（两头各让 1.5 秒）每一秒都有记录，而且看得出：很轻、没在说
        val mid = vads.filter { it.optLong("micMs") / 1000.0 in (gapFrom + 1.5)..(gapTo - 2.5) }
        assertTrue("空白期间的时间线行数不够：${mid.size}", mid.size >= 3)
        assertTrue("空白期间放大前音量应很轻：${mid.map { it.opt("rawDb") }}", mid.all { it.optDouble("rawDb") < -45 })
        assertTrue("空白期间不该判为在说：${mid.map { it.opt("speech") }}", mid.all { it.optDouble("speech") < 0.2 })
        assertTrue("空白期间要记放大倍数", mid.all { it.has("gainMin") && it.has("gainMax") })
        val talk = vads.filter { it.optLong("micMs") / 1000.0 in 1.0..(gapFrom - 0.5) }
        assertTrue("说话期间应判为在说：${talk.map { it.opt("speech") }}", talk.any { it.optDouble("speech") > 0.5 })
        // 切段：至少两段，第一段在空白之前结束、最后一段在空白之后开始，每段有原因和放大倍数
        assertTrue("切段记录不够：${cuts.size}", cuts.size >= 2)
        assertTrue("切段要有原因和倍数", cuts.all { it.optString("cut").isNotEmpty() && it.has("gainMed") && it.has("rawRmsDb") })
        assertTrue("第一段应在空白前结束", cuts.first().optLong("segEndMs") / 1000.0 <= gapFrom + 1.5)
        assertTrue("最后一段应在空白后开始", cuts.last().optLong("segStartMs") / 1000.0 >= gapTo - 1.5)
        val turns = j.filter { it.optString("kind") == "turn" && it.optLong("t") >= wall }
        assertTrue("句子记录要带切段信息：${turns.map { it.opt("cuts") }}", turns.isNotEmpty() && turns.all { (it.optJSONArray("cuts")?.length() ?: 0) > 0 })
        assertTrue("句子记录要带识别模型", turns.all { it.optString("asrModel").isNotEmpty() })
        // 连续原始录音
        RawAudio.sync()
        val raws = RawAudio.dir()?.listFiles()?.filter { it.name.startsWith("raw-$wall-") && it.name.endsWith(".m4a") }.orEmpty()
        assertTrue("没有连续原始录音：${RawAudio.dir()?.list()?.toList()}", raws.isNotEmpty())
        var dur = 0L
        for (r in raws) {
            val m = MediaMetadataRetriever()
            m.setDataSource(r.absolutePath)
            dur += m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            m.release()
        }
        // 回放放完后麦克风还开着几秒（读到的是 0）才松手，所以和“开麦到关麦”的收音时长比，不和回放长度比
        val micMs = j.lastOrNull { it.optString("kind") == "mic" && !it.optBoolean("on") && it.optLong("micWall") == wall }?.optLong("micMs") ?: 0L
        log("连续录音 ${raws.size} 个 共 $dur ms，开麦到关麦 $micMs ms，回放 ${(total * 1000).toLong()} ms，${raws.sumOf { it.length() }} 字节")
        assertTrue("收音时长 $micMs ms 应不短于回放 $total 秒", micMs / 1000.0 >= total - 1.0)
        assertTrue("连续录音时长 $dur ms 和收音时长 $micMs ms 对不上", kotlin.math.abs(dur - micMs) <= 1500)
    }
}
