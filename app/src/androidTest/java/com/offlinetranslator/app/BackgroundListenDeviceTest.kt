package com.offlinetranslator.app

import android.media.AudioManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.bg.ListenService
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * 切到其他应用时继续听和翻译（R48，D-001B）：真按 Home 键回到桌面，看收音、前台服务、麦克风没被静音、后台能识别翻译。
 * 在 OnDeviceTest 之后跑（模型已由它搬进 App 模型目录；测试录音在 files/ci/testdata）。
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class BackgroundListenDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private val wav get() = File(File(app.filesDir, "ci"), "testdata/en.wav")

    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "BG $msg")

    private fun shell(cmd: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    private fun waitUntil(ms: Long, what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) {
            if (System.currentTimeMillis() > end) throw AssertionError("等了 $ms ms 仍未满足：$what")
            Thread.sleep(100)
        }
    }

    /**
     * 送一段录音进对话流程，等译文出来，返回耗时（毫秒）。
     * 模拟器麦克风偶尔有杂音被当成“还有人在说”，这时送进去的录音按设计会并进上一个气泡，没有新的一条：
     * 上一个气泡的原文、译文都变长了也算翻出来了（要的是后台识别、翻译都还在跑）。[hearing] 记下什么时候以为有人在说，查杂音用。
     */
    private fun translateOnce(tag: String): Long = runBlocking {
        val c = app.controller
        val before = c.state.value.messages.size
        val last = c.state.value.messages.lastOrNull()
        val hearing = ArrayList<String>()
        var heard = c.state.value.hearingSpeech
        if (heard) hearing.add("0 开始前就是")
        val t = System.currentTimeMillis()
        c.submitAudio(Side.PARTNER, OnDeviceTest.readWav16k(wav))
        try {
            withTimeout(180_000) {
                while (true) {
                    val st = c.state.value
                    if (st.hearingSpeech != heard) {
                        heard = st.hearingSpeech
                        hearing.add("${System.currentTimeMillis() - t} ${if (heard) "以为有人说" else "安静"}")
                    }
                    val m = st.messages.drop(before).lastOrNull()
                    if (m != null && (m.status == MsgStatus.DONE || m.status == MsgStatus.FAILED)) break
                    val joined = st.messages.lastOrNull()?.takeIf { last != null && it.id == last.id && it.status == MsgStatus.DONE }
                    if (joined != null && joined.source.length > last!!.source.length * 3 / 2 && joined.translation.length > last.translation.length * 3 / 2) {
                        log("$tag 并进了上一个气泡（麦克风杂音：$hearing）")
                        break
                    }
                    delay(50)
                }
            }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("$tag 等了 180 秒没有译文；送录音前 $before 条，以为有人在说：$hearing，现在：" +
                c.state.value.messages.joinToString(" | ") { "#${it.id} ${it.status} ${it.source}→${it.translation}" }, e)
        }
        val ms = System.currentTimeMillis() - t
        val m = c.state.value.messages.last()
        log("$tag 整句 $ms ms heard='${m.source}' translated='${m.translation}' error=${m.error}")
        assertEquals(m.error, MsgStatus.DONE, m.status)
        assertTrue("$tag 没译成中文：${m.translation}", m.translation.any { it in '一'..'鿿' })
        ms
    }

    /** 一条没过时收音还开着，前台服务会留到下一条测试，把下一条也带倒 */
    @After
    fun stopAfterEach() {
        app.controller.stopListening()
        val end = System.currentTimeMillis() + 15_000
        while (ListenService.running && System.currentTimeMillis() < end) Thread.sleep(100)
    }

    private fun silencedNow(): Boolean? {
        if (Build.VERSION.SDK_INT < 29) return null
        val cfgs = app.getSystemService(AudioManager::class.java).activeRecordingConfigurations
        log("录音会话 ${cfgs.size} 个，静音=${cfgs.map { it.isClientSilenced }}")
        return if (cfgs.isEmpty()) null else cfgs.any { it.isClientSilenced }
    }

    @Test
    fun a_keepsListeningAndTranslatingAfterHome() {
        val s = app.settings
        s.speakEnabled = false
        s.autoDetect = false
        s.manualStop = false
        s.backgroundListen = true
        val c = app.controller
        c.clear()
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(2000)
            sc.onActivity { c.startListening(Side.PARTNER) }
            waitUntil(5000, "前台服务启动") { ListenService.running }
            waitUntil(5000, "开始收音") { c.state.value.activeSide == Side.PARTNER }
            val fg = if (wav.exists()) translateOnce("前台") else -1L

            shell("input keyevent KEYCODE_HOME")
            waitUntil(8000, "按 Home 后对话页进入后台（onStop）") { sc.state == Lifecycle.State.CREATED }
            Thread.sleep(5000)
            val st = c.state.value
            log("后台 5 秒：activeSide=${st.activeSide} notice=${st.notice} 服务在跑=${ListenService.running}")
            assertEquals("按 Home 后收音被停了", Side.PARTNER, st.activeSide)
            assertTrue("按 Home 后前台服务没了", ListenService.running)
            val dump = shell("dumpsys activity services ${app.packageName}")
            log("dumpsys: " + dump.lines().filter { "isForeground" in it || "oregroundServiceType" in it || "types=" in it }.joinToString(" | ") { it.trim() })
            assertTrue("服务不是前台服务：\n$dump", dump.contains("isForeground=true"))
            assertTrue("前台服务类型没有 microphone（0x80）：\n$dump", dump.contains("00000080"))
            silencedNow()?.let { assertFalse("后台录音被系统静音了（没有前台服务时就是这样）", it) }

            if (wav.exists()) {
                val bg = translateOnce("后台")
                log("耗时对比：前台 $fg ms，后台 $bg ms")
            }
            // 通知栏“停止”等价：停止收音后服务几秒内自动结束
            c.stopListening()
            waitUntil(15_000, "停止后前台服务结束") { !ListenService.running }
        }
    }

    @Test
    fun b_settingOffStopsOnHome() {
        val s = app.settings
        s.backgroundListen = false
        val c = app.controller
        try {
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                Thread.sleep(1500)
                sc.onActivity { c.startListening(Side.PARTNER) }
                waitUntil(5000, "开始收音") { c.state.value.activeSide == Side.PARTNER }
                Thread.sleep(1000)
                assertFalse("设置关了也启动了前台服务", ListenService.running)
                shell("input keyevent KEYCODE_HOME")
                waitUntil(8000, "对话页进入后台") { sc.state == Lifecycle.State.CREATED }
                waitUntil(3000, "设置关掉时按 Home 应停止收音") { c.state.value.activeSide == null }
                assertNull(c.state.value.activeSide)
            }
        } finally {
            s.backgroundListen = true
        }
    }
}
