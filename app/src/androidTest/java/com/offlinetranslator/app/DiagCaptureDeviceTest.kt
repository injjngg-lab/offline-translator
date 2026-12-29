package com.offlinetranslator.app

import android.media.MediaMetadataRetriever
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.diag.CrashLog
import com.offlinetranslator.app.diag.DiagJournal
import com.offlinetranslator.app.diag.DiagPackage
import com.offlinetranslator.app.diag.HistoryCleaner
import com.offlinetranslator.app.diag.RawAudio
import com.offlinetranslator.app.diag.AmpAudio
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        AmpAudio.dir()?.listFiles()?.forEach { it.delete() }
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
        // R115：放大后的整场录音，和放大前那份同一个时钟、一样长
        AmpAudio.sync()
        val amps = AmpAudio.dir()?.listFiles()?.filter { it.name.startsWith("amp-$wall-") && it.name.endsWith(".m4a") }.orEmpty()
        assertTrue("没有放大后的连续录音：${AmpAudio.dir()?.list()?.toList()}", amps.isNotEmpty())
        var ampDur = 0L
        for (r in amps) {
            val m = MediaMetadataRetriever()
            m.setDataSource(r.absolutePath)
            ampDur += m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            m.release()
        }
        assertTrue("放大后录音时长 $ampDur ms 和放大前 $dur ms 对不上", kotlin.math.abs(ampDur - dur) <= 500)
        // R115：识别器原样出的字和时刻、每拍草稿文字、送进翻译模型的内容、收音环境、手机状态
        val mine = j.filter { it.optLong("t") >= wall }
        fun of(kind: String) = mine.filter { it.optString("kind") == kind }
        for (k in listOf("asr", "mt", "env", "sys")) log("$k ${of(k).size} 行，例：${of(k).firstOrNull()?.toString()?.take(300)}")
        assertTrue("没有识别原样记录", of("asr").any { it.optString("model").isNotEmpty() && it.optString("text").isNotBlank() })
        assertTrue("识别原样记录里有词元的要带出来", of("asr").all { it.optInt("n") == 0 || it.optString("toks").isNotEmpty() })
        assertTrue("没有送进翻译模型的记录", of("mt").any { (it.optString("input").isNotBlank() || it.optString("prompt").isNotBlank() || it.has("promptTail")) && it.has("ms") })
        assertTrue("翻译记录要写模型", of("mt").all { it.optString("engine").isNotEmpty() })
        assertTrue("没有收音环境记录", of("env").any { it.optLong("micWall") == wall })
        assertTrue("没有手机状态记录", of("sys").any { it.optLong("micWall") == wall && it.has("javaMb") })
        val drafts = of("draft")
        if (drafts.isNotEmpty()) assertTrue("草稿记录要带文字栏", drafts.all { it.has("src") && it.has("dst") })
    }

    /**
     * R92（用户 12-25：两次使用的诊断数据“混在一起”“一一对应”，对话历史“一起清掉”）：
     * 用一次 → 正在听、还有话没译完时就清除 → 再用一次 → 打包，包里只有第二次的内容。
     */
    @Test
    fun clearThenPackageHasOnlySecondUse() {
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
        val one = OnDeviceTest.readWav16k(f)
        val data = ShortArray(8000) + ShortArray(one.size) { (one[it] * 32767f).toInt().coerceIn(-32768, 32767).toShort() } + ShortArray(24000)
        var pos = 0
        fun feed() {
            pos = 0
            var t0 = 0L
            AudioCapture.testFeed = { buf, n ->
                if (t0 == 0L) t0 = System.nanoTime()
                for (i in 0 until n) buf[i] = if (pos + i < data.size) data[pos + i] else 0
                pos += n
                val wait = t0 + pos * 1_000_000_000L / 16000 - System.nanoTime()
                if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
                n
            }
        }
        fun waitFor(what: String, ms: Long = 180_000, ok: () -> Boolean) {
            val end = System.currentTimeMillis() + ms
            while (!ok()) { assertTrue("等太久：$what", System.currentTimeMillis() < end); Thread.sleep(100) }
        }
        fun listening() = c.state.value.let { it.activeSide != null || it.autoListening || it.holding }
        fun kinds() = DiagJournal.snapshot().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
        val screenDir = File(app.cacheDir, com.offlinetranslator.app.diag.ScreenRecorder.DIR)
        val crashes = CrashLog.historyFile(app)!!
        var cleared = 0L
        try {
            // 第一次用：说一句（译完）、打一句并收藏；然后又在听、又有一句没译完的时候清除
            feed()
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                Thread.sleep(1500)
                val from = System.currentTimeMillis()
                sc.onActivity { c.submitText(Side.ME, "第一次用，斑马在下雨") }
                sc.onActivity { c.pressStart(Side.PARTNER) }
                waitFor("第一次的话译完") { kinds().any { it.optString("kind") == "turn" && it.optLong("t") >= from } && kinds().any { it.optString("src").contains("斑马") } }
                waitFor("第一次的话存进对话记录", 10_000) { runBlocking { app.controller.historyStore.search("斑马").isNotEmpty() } }
                // 第二轮排查 E4：长按“这句译错了”记进诊断记录，清除时也要一起清掉
                sc.onActivity { c.reportBadTranslation(c.state.value.messages.first { it.source.contains("斑马") }.id) }
                waitFor("第一次的“这句译错了”记进诊断", 10_000) { kinds().any { it.optString("kind") == "bad" && it.optString("src").contains("斑马") } }
                runBlocking {
                    val h = c.historyStore.listSessions().first()
                    c.historyStore.toggleFavorite(h.id, c.historyStore.getSession(h.id)!!.utterances.first().id)
                    assertTrue("收藏没存上", c.historyStore.favorites().isNotEmpty())
                }
                crashes.parentFile?.mkdirs()
                crashes.appendText("第一次用时的闪退：斑马\n")
                android.util.Log.i("OnDeviceTest", "第一次用的运行日志：斑马")
                // 模拟器上这一段不一定录到屏，放一段假的旧录屏；待分享的包、拍照的临时照片也各放一个
                val olds = listOf(File(screenDir, "screen-${System.currentTimeMillis()}.mp4"),
                    File(File(app.cacheDir, com.offlinetranslator.app.diag.DiagUploader.OUT_DIR), "diag-old.otdiag"),
                    File(File(app.cacheDir, com.offlinetranslator.app.diag.StorageJanitor.PHOTO_DIR), "old.jpg"))
                olds.forEach { it.parentFile?.mkdirs(); it.writeText("斑马") }
                assertTrue("第一次没有逐句录音", DiagJournal.audioDir()?.list().orEmpty().isNotEmpty())
                assertTrue("第一次没有连续录音", RawAudio.dir()?.list().orEmpty().isNotEmpty())
                assertTrue("第一次没有放大后的连续录音", AmpAudio.dir()?.list().orEmpty().isNotEmpty())
                // R115：长按标“这句有问题”
                com.offlinetranslator.app.diag.DiagFlag.mark(1L, "mt", "zh", "en", "第一次用，斑马在下雨", "zebra")
                waitFor("标记写进诊断记录", 5_000) { kinds().any { it.optString("kind") == "flag" } }
                sc.onActivity { c.submitText(Side.ME, "第一次用，这只斑马清除的时候还没有译完") }
                assertTrue("清除前应该还在听", listening())
                val t = System.currentTimeMillis()
                assertTrue("没删干净", runBlocking { HistoryCleaner.clear(app, c) })
                cleared = HistoryCleaner.clearedAt(app)
                log("清除用了 ${System.currentTimeMillis() - t} ms")
                assertTrue("旧录屏、待分享的包、临时照片没清：${olds.filter { it.exists() }}", olds.none { it.exists() })
                assertFalse("清除后不该还在听", listening())
                assertTrue("对话页没清空：${c.state.value.messages}", c.state.value.messages.isEmpty())
                // 等几秒，看有没有旧的又写回来
                Thread.sleep(4000)
                assertTrue("旧的话又回到了对话页", c.state.value.messages.isEmpty())
                assertTrue("旧的又写回对话记录", runBlocking { c.historyStore.listSessions().isEmpty() && c.historyStore.favorites().isEmpty() })
                val late = kinds()
                assertTrue("清除后没记“清除过”：$late", late.any { it.optString("kind") == "cleared" })
                assertTrue("清除后又写回了旧的诊断记录：$late", late.none { it.optString("kind") in setOf("turn", "text", "bad", "fail", "drop", "unclear", "draft", "cut", "vad", "mic", "asr", "asr_piece", "mt", "env", "sys", "flag") })
                assertTrue("旧录音又写回来了", DiagJournal.audioDir()?.list().isNullOrEmpty() && RawAudio.dir()?.list().isNullOrEmpty() && AmpAudio.dir()?.list().isNullOrEmpty())
            }
            assertEquals("设置不该动", Lang.EN, s.partnerLang)
            // 第二次用
            feed()
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                Thread.sleep(1500)
                sc.onActivity { c.submitText(Side.ME, "第二次用，企鹅在唱歌") }
                sc.onActivity { c.pressStart(Side.PARTNER) }
                waitFor("第二次的话说完", 60_000) { pos >= data.size }
                sc.onActivity { c.pressEnd(Side.PARTNER, 200) }
                waitFor("第二次的话译完") { kinds().any { it.optString("kind") == "turn" } && kinds().any { it.optString("src").contains("企鹅") } }
                waitFor("第二次的话存进对话记录", 10_000) { runBlocking { c.historyStore.search("企鹅").isNotEmpty() } }
                sc.onActivity { c.reportBadTranslation(c.state.value.messages.first { it.source.contains("企鹅") }.id) }
                waitFor("第二次的“这句译错了”记进诊断", 10_000) { kinds().any { it.optString("kind") == "bad" && it.optString("src").contains("企鹅") } }
            }
        } finally {
            AudioCapture.testFeed = null
            c.stopListening()
        }
        val files = DiagPackage.collect(app, "", withAudio = true, withScreen = true).files
        log("第二次的包：" + files.map { "${it.key} ${it.value.size}" })
        for ((n, b) in files) if (!n.startsWith("audio/") && !n.startsWith("raw/") && !n.startsWith("amp/") && !n.startsWith("screen/"))
            assertFalse("$n 里还有第一次的内容", String(b).contains("斑马"))
        fun text(n: String) = String(files[n] ?: ByteArray(0))
        val rows = text("journal.jsonl").lines().filter { it.isNotBlank() }.map { JSONObject(it) }
        assertTrue("诊断记录里有清除前的行", rows.isNotEmpty() && rows.all { it.optLong("t") >= cleared })
        assertTrue("诊断记录里没有第二次的话", rows.any { it.optString("src").contains("企鹅") } && rows.any { it.optString("kind") == "turn" })
        val bad = rows.firstOrNull { it.optString("kind") == "bad" }
        assertTrue("包里没有“这句译错了”：$bad", bad != null && bad.optString("src").contains("企鹅") && bad.optString("dst").isNotBlank()
            && bad.optString("mtModel").isNotBlank() && bad.optString("tier").isNotBlank() && bad.optString("from") == "zh")
        assertTrue("对话记录里没有第二次的话", files.filterKeys { it.startsWith("history/") }.values.any { String(it).contains("企鹅") })
        assertFalse("闪退记录没清", files.containsKey("crashes.txt"))
        assertTrue("运行日志空了", text("logcat.txt").isNotBlank())
        assertTrue("包里要写清除时刻", text("info.txt").contains("上次清除历史和诊断数据"))
        fun stamp(n: String) = Regex("\\d{13}").find(n)?.value?.toLong() ?: 0L
        val clips = files.keys.filter { it.startsWith("audio/") || it.startsWith("raw/") || it.startsWith("amp/") || it.startsWith("screen/") }
        assertTrue("没有第二次的录音：$clips", clips.any { it.startsWith("audio/") } && clips.any { it.startsWith("raw/") } && clips.any { it.startsWith("amp/") })
        assertTrue("第二次的包里要有新加的几类记录", listOf("asr", "mt", "env", "sys").all { k -> rows.any { it.optString("kind") == k } })
        assertTrue("有清除前的录音录屏：$clips，清除于 $cleared", clips.all { stamp(it) >= cleared })
        log("录屏目录 ${screenDir.list()?.toList()}")
    }
}
