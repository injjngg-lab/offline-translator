package com.offlinetranslator.app

import android.media.AudioRecord
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random

/**
 * 排查清单第十节（用户 12-27 同意）：
 * - M2：麦克风断了（来电、别的软件抢走，读录音报错）不停下，提示“暂时听不到”，重开后自动接着听，接着说的话照样翻；
 *   系统把我们的录音静音时界面要明说“暂时听不到”，放开后自动恢复；
 * - M8：连续对话很久没人说话自动暂停，提示条点一下继续；设置关掉就一直听。
 * - M3：App 被系统回收后重新打开，最近一段对话放回对话页、翻译照样拿它当上文、新句子续写在同一段记录；清空过的那段不放回。
 * 录音从 [AudioCapture.testFeed] 按真实速度进来；静音由 [AudioCapture.testSilenced] 模拟。在 OnDeviceTest 之后跑（模型已搬好）。
 */
@RunWith(AndroidJUnit4::class)
class MicInterruptDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "MICINT $msg")

    private fun waitFor(what: String, ms: Long, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { assertTrue("等太久：$what", System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    private fun setup() {
        val s = app.settings
        s.myLang = Lang.ZH
        s.partnerLang = Lang.EN
        s.manualStop = false
        s.speakEnabled = false
        s.listenMode = false
        app.controller.stopListening()
        app.controller.clear()
    }

    @After
    fun tearDown() {
        AudioCapture.testFeed = null
        AudioCapture.testSilenced = null
        ConversationController.idlePauseMs = ConversationController.IDLE_PAUSE_MS
        ConversationController.idleCheckMs = ConversationController.IDLE_CHECK_MS
        app.settings.idlePause = true
        app.controller.stopListening()
    }

    @Test
    fun deadMicReopensAndSilencedIsShown() {
        val f = File(File(app.filesDir, "ci"), "testdata/en.wav")
        assumeTrue("没有测试录音", f.exists())
        setup()
        val c = app.controller
        val rnd = Random(11)
        val speech = OnDeviceTest.readWav16k(f).map { (it * 32767f).toInt().coerceIn(-32768, 32767).toShort() }.toShortArray()
        var talk = false
        var pos = 0L
        var killed = false
        var t0 = 0L
        var sp = 0
        AudioCapture.testFeed = { buf, n ->
            if (t0 == 0L) t0 = System.nanoTime()
            if (!killed && pos >= 2 * 16000) {
                killed = true
                AudioRecord.ERROR_DEAD_OBJECT
            } else {
                for (i in 0 until n) buf[i] = if (talk && sp < speech.size) speech[sp++] else (rnd.nextGaussian() * 30).toInt().toShort()
                pos += n
                val wait = t0 + pos * 1_000_000_000L / 16000 - System.nanoTime()
                if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
                n
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(1000)
            sc.onActivity { c.startListening(null) }
            waitFor("开始连续对话", 5000) { c.state.value.autoListening }
            // 第 2 秒麦克风断了：显示暂时听不到，但没停
            waitFor("麦克风断了要显示暂时听不到", 8000) { c.state.value.micInterrupted }
            assertTrue("麦克风断了不该停掉连续对话", c.state.value.autoListening)
            log("断开：已提示暂时听不到，仍在听")
            waitFor("重开后自动接着听", 8000) { !c.state.value.micInterrupted }
            assertTrue("重开后应该还在听", c.state.value.autoListening)
            log("重开：自动接着听")
            // 系统静音了我们的录音
            AudioCapture.testSilenced = true
            waitFor("被静音要显示暂时听不到", 3000) { c.state.value.micInterrupted }
            assertTrue("被静音不该停掉连续对话", c.state.value.autoListening)
            AudioCapture.testSilenced = null
            waitFor("放开后自动恢复", 3000) { !c.state.value.micInterrupted }
            log("静音：提示后自动恢复")
            // 恢复后说一句，照样识别翻译
            talk = true
            waitFor("恢复后说的话要照样翻出来", 180_000) {
                c.state.value.messages.any { it.source.isNotBlank() && it.translation.any { ch -> ch in '一'..'鿿' } }
            }
            log("恢复后翻出：" + c.state.value.messages.last().let { "${it.source} -> ${it.translation}" })
        }
    }

    @Test
    fun idleContinuousPausesAndResumes() {
        setup()
        val c = app.controller
        ConversationController.idlePauseMs = 3000
        ConversationController.idleCheckMs = 300
        val rnd = Random(5)
        var t0 = 0L
        var pos = 0L
        AudioCapture.testFeed = { buf, n ->
            if (t0 == 0L) t0 = System.nanoTime()
            for (i in 0 until n) buf[i] = (rnd.nextGaussian() * 30).toInt().toShort()
            pos += n
            val wait = t0 + pos * 1_000_000_000L / 16000 - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            n
        }
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(1000)
            sc.onActivity { c.startListening(null) }
            waitFor("开始连续对话", 5000) { c.state.value.autoListening }
            waitFor("没人说话要自动暂停", 15_000) { c.state.value.idlePaused }
            assertFalse("暂停后不该还在听", c.state.value.autoListening)
            log("没人说话：已自动暂停")
            sc.onActivity { c.resumeAfterIdle() }
            waitFor("点继续后接着听", 5000) { c.state.value.autoListening && !c.state.value.idlePaused }
            log("点继续：接着听")
            // 设置关掉：一直听
            sc.onActivity { c.stopListening() }
            app.settings.idlePause = false
            sc.onActivity { c.startListening(null) }
            waitFor("开始连续对话", 5000) { c.state.value.autoListening }
            Thread.sleep(6000)
            assertTrue("关了自动暂停就该一直听", c.state.value.autoListening && !c.state.value.idlePaused)
            log("关掉设置：一直听")
            // 旁听不自动暂停（开会时很久不说话是正常的）
            sc.onActivity { c.stopListening() }
        }
    }

    @Test
    fun restoreRecentAfterProcessDeath() = kotlinx.coroutines.runBlocking {
        setup()
        val c = app.controller
        val store = c.historyStore
        // setup 里 clear() 另起一段是排队异步做的：等它做完再写，不然新的一段会插在这三句中间（第八批完整测试遇到过）
        c.awaitHistory()
        // 前面两个测试留下的记录比这三句“更新”（记录按最后一句的时间排），不清掉的话最近一段是它们，不是这三句
        store.clearAll()
        // 清空后另起一段；模拟“被回收前”刚说过三句（同一对语言，1 分钟前）
        val now = System.currentTimeMillis()
        val texts = listOf("我们明天几点出发？" to "What time do we leave tomorrow?", "九点在酒店门口见。" to "Meet at the hotel entrance at nine.", "好的，别迟到。" to "Okay, don't be late.")
        texts.forEachIndexed { i, (zh, en) ->
            store.append(com.offlinetranslator.app.core.Side.ME, Lang.ZH, Lang.EN, zh, en, timestamp = now - 60_000L + i * 1000L)
        }
        val sid = store.listSessions().first().id
        // 清空记号早于这几句 = 用户没在之后清空；对话页现在是空的 = 刚重新打开
        app.settings.convClearedAt = now - 120_000L
        assertTrue(c.state.value.messages.isEmpty())
        c.restoreRecent()
        waitFor("最近一段放回对话页", 5000) { c.state.value.messages.size == 3 }
        val ms = c.state.value.messages
        assertTrue("放回的句子不对：${ms.map { it.source }}", ms.map { it.source } == texts.map { it.first })
        assertTrue("放回的要是已完成的句子", ms.all { it.status == com.offlinetranslator.app.core.MsgStatus.DONE && it.translation.isNotBlank() })
        log("放回 ${ms.size} 句")
        // 新句子续写在同一段记录里
        c.submitText(com.offlinetranslator.app.core.Side.ME, "那我先去订车。")
        waitFor("新句子译完", 120_000) { c.state.value.messages.size == 4 && c.state.value.messages.last().status == com.offlinetranslator.app.core.MsgStatus.DONE }
        waitFor("新句子写进同一段记录", 5000) { kotlinx.coroutines.runBlocking { store.getSession(sid)?.utterances?.size == 4 } }
        log("新句子续写到同一段：${c.state.value.messages.last().translation}")

        // 用户清空过：同一段不再放回
        c.clear()
        Thread.sleep(300)
        c.restoreRecent()
        Thread.sleep(1500)
        assertTrue("清空过的那段又被放回来了", c.state.value.messages.isEmpty())
    }
}
