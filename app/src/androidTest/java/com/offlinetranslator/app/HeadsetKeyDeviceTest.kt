package com.offlinetranslator.app

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.audio.HeadsetButton
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * 耳机按键开始/停止说话（E8，R104）：模拟器里没有真耳机，用两种方式送按键——
 * `input keyevent`（和有线耳机中间键一样先到前台页面）、`cmd media_session dispatch`（和蓝牙耳机/锁屏时一样走系统媒体会话）。
 * 看按一下开始听、再按一下停止；切到后台继续听时按键也能停；设置关掉后按键不管收音。
 * 真耳机（尤其蓝牙通话模式）只能真机确认。
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class HeadsetKeyDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "HEADSET $msg")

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

    private val listening get() = app.controller.state.value.let { it.activeSide != null || it.autoListening }

    /** 收尾：停收音、设置用 commit 立刻写盘（下一个测试类是新进程） */
    private fun restore() {
        app.controller.stopListening()
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putBoolean("headsetKey", true).putBoolean("backgroundListen", true).commit()
    }

    private fun prepare() {
        val s = app.settings
        s.speakEnabled = false
        s.autoDetect = false
        s.manualStop = false
        s.headsetKey = true
        HeadsetButton.onSettingChanged()
        app.controller.stopListening()
    }

    @Test
    fun a_pageKeyStartsAndStops() {
        prepare()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                Thread.sleep(2000)
                waitUntil(3000, "对话页在前台时媒体会话开着") { HeadsetButton.active }
                assertFalse(listening)
                val t0 = System.currentTimeMillis()
                shell("input keyevent KEYCODE_HEADSETHOOK")
                waitUntil(5000, "按一下耳机中间键开始听") { listening }
                log("页面按键 → 开始听 ${System.currentTimeMillis() - t0} ms，走的 ${HeadsetButton.lastHandled}")
                Thread.sleep(1200)
                shell("input keyevent KEYCODE_MEDIA_PLAY_PAUSE")
                waitUntil(5000, "再按一下停止") { !listening }
                log("页面按键 → 停止，走的 ${HeadsetButton.lastHandled}")
            }
        } finally { restore() }
    }

    @Test
    fun b_sessionKeyStartsAndStops() {
        prepare()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                Thread.sleep(2000)
                waitUntil(3000, "媒体会话开着") { HeadsetButton.active }
                Thread.sleep(800)   // 等开会话时那 0.3 秒静音放完，系统才把本应用算作最近出声的
                log("媒体会话：" + shell("dumpsys media_session").lines().filter { "offline-translator-headset" in it || "Media button session" in it }.joinToString(" | ") { it.trim() })
                shell("cmd media_session dispatch headsethook")
                waitUntil(5000, "系统媒体会话送来的耳机键开始听") { listening }
                // 走的哪条路要等开麦那一步整个做完才记下，机器慢时比 listening 晚一点：立刻看会看到上一条测试留下的 page
                waitUntil(3000, "记下走的是媒体会话这条路") { HeadsetButton.lastHandled == (true to "session") }
                log("会话按键 → 开始听")
                Thread.sleep(1200)
                shell("cmd media_session dispatch play-pause")
                waitUntil(5000, "系统媒体会话送来的播放键停止") { !listening }
                log("会话按键 → 停止")
            }
        } finally { restore() }
    }

    @Test
    fun c_backgroundKeyStops() {
        prepare()
        app.settings.backgroundListen = true
        try {
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                Thread.sleep(2000)
                shell("input keyevent KEYCODE_HEADSETHOOK")
                waitUntil(5000, "开始听") { listening }
                shell("input keyevent KEYCODE_HOME")
                waitUntil(8000, "对话页进了后台") { sc.state == Lifecycle.State.CREATED }
                Thread.sleep(1500)
                assertTrue("后台继续听", listening)
                assertTrue("后台在听时媒体会话还开着", HeadsetButton.active)
                shell("cmd media_session dispatch play-pause")
                waitUntil(5000, "后台按耳机键停止") { !listening }
                // 离开了对话页又没在听：会话释放，按键还给音乐等应用
                waitUntil(3000, "停了以后释放媒体会话") { !HeadsetButton.active }
                log("后台按键 → 停止，会话已释放")
            }
        } finally { restore() }
    }

    @Test
    fun d_settingOffIgnoresKey() {
        prepare()
        app.settings.headsetKey = false
        HeadsetButton.onSettingChanged()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                Thread.sleep(2000)
                assertFalse("关掉后不开媒体会话", HeadsetButton.active)
                shell("input keyevent KEYCODE_HEADSETHOOK")
                Thread.sleep(1500)
                assertFalse("关掉后按键不开始听", listening)
                assertNull(app.controller.state.value.activeSide)
            }
        } finally { restore() }
    }
}
