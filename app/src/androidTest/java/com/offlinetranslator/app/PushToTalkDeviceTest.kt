package com.offlinetranslator.app

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 默认按住说话 + 连续对话模式（R54，D-001H）。在 OnDeviceTest 之后跑（模型已搬好，测试录音在 files/ci/testdata）。
 * 模拟器麦克风没有人声，说话的段用 submitAudio 直接送进对话流程（和收音切出的段走同一条路）。
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PushToTalkDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private val wav get() = File(File(app.filesDir, "ci"), "testdata/en.wav")

    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "PTT $msg")

    private fun waitUntil(ms: Long, what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) {
            if (System.currentTimeMillis() > end) throw AssertionError("等了 $ms ms 仍未满足：$what")
            Thread.sleep(50)
        }
    }

    private fun setUpLangs() {
        val s = app.settings
        s.myLang = Lang.ZH
        s.partnerLang = Lang.EN
        s.manualStop = false
        s.backgroundListen = true
    }

    /** 冷启动默认就是两个按钮按住说话（连续对话关着） */
    @Test
    fun a_defaultIsHoldToTalk() {
        // TranslatorApp.onCreate 冷启动时把连续对话复位；这里进程已经起来了，模拟同样的复位后看界面状态
        app.settings.autoDetect = false
        setUpLangs()
        assertFalse("默认不该是连续对话模式", app.controller.autoMode)
        assertFalse("设置默认值应为关", run {
            val p = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
            p.edit().remove("autoDetect").commit()
            app.settings.autoDetect
        })
        // 用户 12-22：默认不朗读、默认快速档
        assertFalse("朗读默认应关", run {
            val p = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
            val had = p.contains("speakEnabled"); val v = p.getBoolean("speakEnabled", false)
            p.edit().remove("speakEnabled").commit()
            app.settings.speakEnabled.also { if (had) p.edit().putBoolean("speakEnabled", v).commit() }
        })
        assertFalse("界面默认应是“自己用”单屏，不是面对面双屏", run {
            val p = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
            val had = p.contains("flipPartner"); val v = p.getBoolean("flipPartner", false)
            p.edit().remove("flipPartner").commit()
            app.settings.flipPartner.also { if (had) p.edit().putBoolean("flipPartner", v).commit() }
        })
        assertEquals("松手后多录默认 0.2 秒", 0.2f, run {
            val p = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
            val had = p.contains("pttTailSeconds"); val v = p.getFloat("pttTailSeconds", 0.2f)
            p.edit().remove("pttTailSeconds").commit()
            app.settings.pttTailSeconds.also { if (had) p.edit().putFloat("pttTailSeconds", v).commit() }
        }, 0.001f)
        assertEquals("默认档位应是快速档", com.offlinetranslator.app.core.QualityTier.STANDARD,
            com.offlinetranslator.app.core.recommendedTier(app))
    }

    /**
     * 按住说话：按着时中间停顿切出的段照样先识别翻译（长段边说边译，D-015），但不念、并进同一个气泡；
     * 松开后结束收音，译文才念。
     */
    @Test
    fun b_holdKeepsEarlyTranslationAndSpeaksAfterRelease() {
        assumeTrue("没有测试录音", wav.exists())
        setUpLangs()
        app.settings.autoDetect = false
        app.settings.speakEnabled = true
        app.settings.pttTailSeconds = 0.2f
        val c = app.controller
        c.clear()
        val audio = OnDeviceTest.readWav16k(wav)
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(1500)
            var started = false
            sc.onActivity { started = c.pressStart(Side.PARTNER) }
            assertTrue(started)
            waitUntil(5000, "按下后开始听对方") { c.state.value.activeSide == Side.PARTNER && c.state.value.holding }

            val spokeWhileHolding = AtomicBoolean(false)
            val watching = AtomicBoolean(true)
            val watcher = Thread {
                while (watching.get()) {
                    if (c.state.value.speaking) spokeWhileHolding.set(true)
                    Thread.sleep(20)
                }
            }.also { it.start() }

            val before = c.state.value.messages.size
            // 第一段：按着说了一句、停顿了
            c.submitAudio(Side.PARTNER, audio)
            waitUntil(120_000, "第一段按着时就先译出来（不等松手）") {
                c.state.value.messages.drop(before).any { it.status == MsgStatus.DONE && it.translation.isNotBlank() }
            }
            val first = c.state.value.messages.drop(before).first { it.status == MsgStatus.DONE }
            log("按着时第一段已译出：'${first.source}' → '${first.translation}'")
            Thread.sleep(800)
            // 第二段：还按着，接着说
            c.submitAudio(Side.PARTNER, audio)
            waitUntil(120_000, "第二段并好") {
                val ms = c.state.value.messages.drop(before)
                !c.state.value.busy && ms.all { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED || it.status == MsgStatus.UNCLEAR }
            }
            Thread.sleep(1500)
            watching.set(false)
            watcher.join()
            val added = c.state.value.messages.drop(before)
            log("按着时两段 → ${added.size} 个气泡：${added.map { it.source }}；按着时念过=${spokeWhileHolding.get()}")
            assertFalse("手指还按着就开始朗读了", spokeWhileHolding.get())
            assertEquals("按着时停顿前后的话应并进同一个气泡（带前文一起识别翻译）", 1, added.size)
            assertTrue("并好后原文应比单段长", added[0].source.length > first.source.length)

            // 松开：按设置多录一小会儿（默认 0.2 秒）就结束收音（不等停顿判断），压着的译文念出来
            val t = System.currentTimeMillis()
            sc.onActivity { c.pressEnd(Side.PARTNER, 3000) }
            assertFalse(c.state.value.holding)
            // D-004H（用户 12-22“默认0.2秒，设置里可调”）：松手后按设置多录就结束收音，不做停顿判断
            waitUntil(2000, "松开后结束收音") { c.state.value.activeSide == null }
            val stopMs = System.currentTimeMillis() - t
            log("松开到收音结束 $stopMs ms")
            val tail = c.pttTailMs()
            assertTrue("松手后应只多录约 $tail ms（得到 $stopMs ms）", stopMs in tail - 50..tail + 400)
            var spoke = false
            val end = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < end && !spoke) {
                spoke = c.state.value.speaking
                Thread.sleep(20)
            }
            log("松开后 ${System.currentTimeMillis() - t} ms 开始朗读=$spoke")
            assertTrue("松开后没有朗读", spoke)
            c.stopSpeaking()
        }
    }

    /**
     * RW14（用户 12-22 真机 2e8e691：“上一段显示出来，下一段很长一段话它要等说完才显示”“说了尽量做到同声传译”）：
     * 长段话每一段都要边说边出，前一段还在识别翻译时也一样。模拟：第一段边说边出 → 切出去、后面还压着几段在处理 →
     * 这时第二段的草稿必须已经上屏；第三段同样。最后不留没人换的草稿。
     */
    @Test
    fun b2_everySegmentDraftsWhileEarlierOnesAreStillProcessing() {
        assumeTrue("没有测试录音", wav.exists())
        setUpLangs()
        app.settings.autoDetect = false
        app.settings.speakEnabled = false
        app.settings.earlyPreview = true
        val c = app.controller
        c.clear()
        val audio = OnDeviceTest.readWav16k(wav)
        fun draftText(): String {
            val st = c.state.value
            return st.preview?.source?.takeIf { it.isNotBlank() } ?: st.messages.firstOrNull { it.tailSource.isNotBlank() }?.tailSource.orEmpty()
        }
        /** 模拟“还在说”：每 0.3 秒把目前为止的录音送一次，直到草稿上屏；返回上屏那一刻前面是不是还在忙 */
        fun speakUntilDraft(what: String): Boolean {
            val end = System.currentTimeMillis() + 90_000
            var k = 2
            while (System.currentTimeMillis() < end) {
                c.submitDraftAudio(Side.PARTNER, audio.copyOf(minOf(audio.size, 16000 * k)))
                k++
                repeat(6) {
                    Thread.sleep(50)
                    if (draftText().isNotBlank()) return c.state.value.busy
                }
            }
            throw AssertionError("$what：说了 90 秒草稿还没上屏")
        }
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(1500)
            var started = false
            sc.onActivity { started = c.pressStart(Side.PARTNER) }
            assertTrue(started)
            waitUntil(5000, "按下后开始听对方") { c.state.value.activeSide == Side.PARTNER && c.state.value.holding }
            speakUntilDraft("第一段")
            log("第一段草稿：'${draftText()}'")
            for (n in 2..3) {
                // 这一段切出去，后面再压几段，保证草稿来的时候前面一直在忙
                c.submitSpokenAudio(Side.PARTNER, audio)
                repeat(5) { c.submitAudio(Side.PARTNER, audio) }
                waitUntil(5000, "第 ${n - 1} 段切出去后旧草稿收走或并进正文") { c.state.value.preview == null }
                val busy = speakUntilDraft("第 $n 段")
                log("第 $n 段草稿：'${draftText()}'，上屏时前面还在处理=$busy")
                assertTrue("第 $n 段的草稿要等前面处理完才出（应当边说边出）", busy)
            }
            c.submitSpokenAudio(Side.PARTNER, audio)
            sc.onActivity { c.pressEnd(Side.PARTNER, 3000) }
            waitUntil(240_000, "全部处理完") {
                val st = c.state.value
                !st.busy && st.preview == null && st.messages.all { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED || it.status == MsgStatus.UNCLEAR }
            }
            Thread.sleep(3000)
            val left = c.state.value.messages.filter { it.tailSource.isNotBlank() || it.tailTranslation.isNotBlank() }
            assertTrue("说完以后还留着没换掉的草稿：${left.map { it.tailSource }}", left.isEmpty())
            assertTrue(c.state.value.messages.any { it.status == MsgStatus.DONE && it.translation.isNotBlank() })
        }
    }

    /**
     * 草稿和准确版并行（用户 12-22：“这样多线程并行，要调好，避免顺序有问题或者出bug”）：两路同时乱序地送
     * “切出一段”和“还在说的草稿”，中途直接停止收音，停了以后还有晚到的草稿。最后屏幕上不能留草稿、灰字气泡，
     * 每个气泡都有结果，正文里同一段话不重复。
     */
    @Test
    fun b3_draftsAndAccurateVersionsRacingEndClean() {
        assumeTrue("没有测试录音", wav.exists())
        setUpLangs()
        app.settings.autoDetect = false
        app.settings.speakEnabled = false
        app.settings.earlyPreview = true
        val c = app.controller
        c.clear()
        val audio = OnDeviceTest.readWav16k(wav)
        // 先单独识别一遍，知道一段话的原文大约多长
        c.submitAudio(Side.PARTNER, audio)
        waitUntil(120_000, "单段译出") { c.state.value.messages.any { it.status == MsgStatus.DONE } }
        val single = c.state.value.messages.first { it.status == MsgStatus.DONE }.source.length
        Thread.sleep(3000)
        c.clear()
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(1500)
            var started = false
            sc.onActivity { started = c.pressStart(Side.PARTNER) }
            assertTrue(started)
            waitUntil(5000, "按下后开始听对方") { c.state.value.activeSide == Side.PARTNER && c.state.value.holding }
            val rnd = java.util.Random(7)
            val running = AtomicBoolean(true)
            val drafts = Thread {
                var k = 1
                while (running.get()) {
                    c.submitDraftAudio(Side.PARTNER, audio.copyOf(minOf(audio.size, 8000 * (1 + k++ % 8))))
                    Thread.sleep(20L + rnd.nextInt(200))
                }
            }.also { it.start() }
            val segments = 6
            repeat(segments) {
                Thread.sleep(100L + rnd.nextInt(1500))
                c.submitSpokenAudio(Side.PARTNER, audio)
            }
            // 中途停：松手，随后还有晚到的草稿
            sc.onActivity { c.pressEnd(Side.PARTNER, 3000) }
            Thread.sleep(600)
            running.set(false)
            drafts.join()
            c.submitDraftAudio(Side.PARTNER, audio)
            waitUntil(300_000, "全部处理完") {
                val st = c.state.value
                !st.busy && st.messages.isNotEmpty() &&
                    st.messages.all { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED || it.status == MsgStatus.UNCLEAR }
            }
            Thread.sleep(4000)
            val st = c.state.value
            log("并行乱序后：${st.messages.size} 个气泡，原文长度 ${st.messages.map { it.source.length }}")
            assertNull("停了以后还留着灰字气泡", st.preview)
            assertTrue("还留着没换掉的草稿", st.messages.none { it.tailSource.isNotBlank() || it.tailTranslation.isNotBlank() })
            assertTrue("有气泡没有结果", st.messages.all { it.attachedTo == null })
            val done = st.messages.filter { it.status == MsgStatus.DONE }
            assertTrue("没有一段译出来", done.isNotEmpty() && done.all { it.translation.isNotBlank() })
            // 同一段录音送了 6 次：正文总长不该超过 6 段各识别一次的长度（草稿被并进正文又没换掉就会超）
            val total = done.sumOf { it.source.length }
            log("正文总长 $total，单段约 $single")
            assertTrue("正文里有重复的话（总长 $total，6 段最多约 ${single * (segments + 1)}）", total <= single * (segments + 1) + 40)
        }
    }

    /** 短按（点一下）：照旧边听边按停顿断句，再按一下结束；朗读中按下立即打断开始听 */
    @Test
    fun c_shortTapKeepsListeningAndPressInterruptsSpeech() {
        setUpLangs()
        app.settings.autoDetect = false
        val c = app.controller
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(1500)
            sc.onActivity { c.pressStart(Side.ME) }
            waitUntil(3000, "开始听") { c.state.value.activeSide == Side.ME }
            sc.onActivity { c.pressEnd(Side.ME, 120) }
            Thread.sleep(750)
            assertEquals("短按后应继续听（点一下的方式）", Side.ME, c.state.value.activeSide)
            assertFalse(c.state.value.holding)
            var again = true
            sc.onActivity { again = c.pressStart(Side.ME) }
            assertFalse("再按一下应是结束", again)
            waitUntil(3000, "再按一下结束") { c.state.value.activeSide == null }

            // 朗读中按下：立即打断、开始听
            app.settings.speakEnabled = true
            sc.onActivity { c.replayText("Hello, nice to meet you. How are you today?", Lang.EN, Side.ME) }
            val speakingSeen = runCatching { waitUntil(8000, "开始朗读") { c.state.value.speaking } }.isSuccess
            if (speakingSeen) {
                sc.onActivity { c.pressStart(Side.PARTNER) }
                waitUntil(2000, "按下后朗读停止") { !c.state.value.speaking }
                assertEquals(Side.PARTNER, c.state.value.activeSide)
                sc.onActivity { c.pressEnd(Side.PARTNER, 2000) }
                waitUntil(3000, "松开后结束") { c.state.value.activeSide == null }
            } else {
                log("模拟器没念出声，跳过打断检查")
            }
        }
    }

    /** 连续对话：点开即开始听、两种语言自动判断；朗读开关关掉立即停念；关掉连续对话回到按住说话 */
    @Test
    fun d_continuousModeAndSpeakSwitch() {
        setUpLangs()
        val c = app.controller
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(1500)
            var on = false
            sc.onActivity { on = c.setContinuous(true) }
            assertTrue("中文+英语应能开连续对话", on)
            waitUntil(5000, "打开就开始听") { c.state.value.autoListening }
            assertNull(c.state.value.activeSide)
            assertTrue(c.autoMode)

            sc.onActivity { c.setSpeakEnabled(false) }
            assertFalse(app.settings.speakEnabled)
            sc.onActivity { c.setSpeakEnabled(true) }
            assertTrue(app.settings.speakEnabled)

            if (wav.exists()) {
                val before = c.state.value.messages.size
                c.submitAudio(null, OnDeviceTest.readWav16k(wav))
                waitUntil(120_000, "连续对话里自动判断语种并翻译") {
                    c.state.value.messages.drop(before).any { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED }
                }
                val m = c.state.value.messages.drop(before).last()
                log("连续对话：side=${m.side} '${m.source}' → '${m.translation}'")
                assertEquals("英语录音应判成对方说的", Side.PARTNER, m.side)
                c.stopSpeaking()
            }

            sc.onActivity { c.setContinuous(false) }
            waitUntil(3000, "关掉后停止收音") { !c.state.value.autoListening }
            assertFalse(c.autoMode)
        }
    }
}
