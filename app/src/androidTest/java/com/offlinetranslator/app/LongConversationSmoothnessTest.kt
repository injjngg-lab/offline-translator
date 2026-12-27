package com.offlinetranslator.app

import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Message
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.ui.AppTheme
import com.offlinetranslator.app.ui.ConversationScreen
import com.offlinetranslator.app.ui.HistoryScreen
import com.offlinetranslator.app.ui.SettingsScreen
import com.offlinetranslator.app.ui.RecomposeProbe
import com.offlinetranslator.app.ui.TAG_LIST
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 长对话流畅度（R66，D-004S）：对话记录有 300 条时
 * - 最新一条逐字更新，只重组那一个气泡，不把屏幕上别的气泡一起重画；
 * - 上下滑动的逐帧耗时记下来（模拟器软件画图，只看趋势，不卡门槛），每轮对比。
 */
@RunWith(AndroidJUnit4::class)
class LongConversationSmoothnessTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = rule.activity.applicationContext as TranslatorApp

    private fun history(n: Int): List<Message> = (0 until n).map { i ->
        val partner = i % 2 == 0
        Message(
            id = 8_000_000L + i,
            side = if (partner) Side.PARTNER else Side.ME,
            fromLang = if (partner) Lang.EN else Lang.ZH,
            toLang = if (partner) Lang.ZH else Lang.EN,
            source = if (partner) "Sentence number $i, could you tell me where the station is?" else "第 $i 句，请问车站在哪里？",
            translation = if (partner) "第 $i 句，请问车站在哪里？" else "Sentence number $i, could you tell me where the station is?",
            status = MsgStatus.DONE,
        )
    }

    private fun clear() {
        rule.runOnIdle { app.controller.updateStateForTest { st -> st.copy(messages = st.messages.filter { it.id < 8_000_000L || it.id > 8_100_000L }) } }
    }

    @Test
    fun streamingInLongConversationOnlyRecomposesThatBubble() {
        val c = app.controller
        val id = 8_099_999L
        val full = "好的，我们明天早上九点在酒店门口见面，然后一起去机场。"
        val base = Message(id, Side.PARTNER, Lang.EN, Lang.ZH, source = "OK, see you tomorrow at nine", status = MsgStatus.TRANSLATING)
        rule.setContent { AppTheme { ConversationScreen(c, onOpenModels = {}, onOpenSettings = {}) } }
        try {
            rule.runOnIdle { c.updateStateForTest { it.copy(messages = it.messages + history(300) + base) } }
            rule.mainClock.advanceTimeBy(1500)
            rule.waitForIdle()
            val before = RecomposeProbe.bubbles
            for (n in 1..full.length) {
                rule.runOnIdle {
                    c.updateStateForTest { st -> st.copy(messages = st.messages.map { if (it.id == id) it.copy(translation = full.take(n)) else it }) }
                }
                rule.mainClock.advanceTimeBy(50)
            }
            rule.waitForIdle()
            val n = RecomposeProbe.bubbles - before
            android.util.Log.i("OnDeviceTest", "SMOOTH 300 条对话里逐字 ${full.length} 次，气泡重组 $n 次")
            rule.onNodeWithText(full, substring = true, useUnmergedTree = true).assertExists()
            // 每次更新只该重组变了的那一个气泡（留点余量给入场动画收尾）
            assertTrue("300 条对话里逐字 ${full.length} 次让气泡重组了 $n 次（应 ≤ ${full.length * 2}）：别的气泡跟着重画了", n <= full.length * 2)
        } finally {
            clear()
        }
    }

    /** 上下滑 8 次，返回逐帧耗时（毫秒，已排序） */
    private fun flingFrames(): List<Double> {
        val frames = CopyOnWriteArrayList<Long>()
        val listener = Window.OnFrameMetricsAvailableListener { _, m, _ -> frames.add(m.getMetric(FrameMetrics.TOTAL_DURATION)) }
        rule.runOnUiThread { rule.activity.window.addOnFrameMetricsAvailableListener(listener, android.os.Handler(android.os.Looper.getMainLooper())) }
        repeat(4) {
            rule.onNodeWithTag(TAG_LIST).performTouchInput { swipeDown(durationMillis = 200) }   // 倒序列表：往下拉 = 往旧的翻
            rule.waitForIdle()
        }
        repeat(4) {
            rule.onNodeWithTag(TAG_LIST).performTouchInput { swipeUp(durationMillis = 200) }
            rule.waitForIdle()
        }
        Thread.sleep(500)
        rule.runOnUiThread { rule.activity.window.removeOnFrameMetricsAvailableListener(listener) }
        return frames.map { it / 1_000_000.0 }.sorted()
    }

    private fun describe(ms: List<Double>): String {
        val p = { q: Double -> if (ms.isEmpty()) 0.0 else ms[((ms.size - 1) * q).toInt()] }
        return "${ms.size} 帧，超 16.7ms ${ms.count { it > 16.7 }} 帧，超 33ms ${ms.count { it > 33.4 }} 帧，" +
            "中位 ${"%.1f".format(p(0.5))}ms，90 分位 ${"%.1f".format(p(0.9))}ms，99 分位 ${"%.1f".format(p(0.99))}ms"
    }

    /**
     * 同一次运行里先 20 条、再 300 条各滑 8 次：两者差不多 = 长度不拖慢滚动；300 条明显慢 = 气泡太重或没复用。
     * 只记录不卡门槛：测试框架里帧由测试时钟驱动，绝对数字和真实使用不一样，看两者的比。
     */
    @Test
    fun flingLongConversationFrames() {
        val c = app.controller
        rule.setContent { AppTheme { ConversationScreen(c, onOpenModels = {}, onOpenSettings = {}) } }
        try {
            val all = history(300)
            rule.runOnIdle { c.updateStateForTest { it.copy(messages = it.messages + all.takeLast(20)) } }
            rule.waitForIdle()
            val short = flingFrames()
            rule.runOnIdle { c.updateStateForTest { st -> st.copy(messages = st.messages.filter { it.id < 8_000_000L || it.id > 8_100_000L } + all) } }
            rule.waitForIdle()
            val long = flingFrames()
            android.util.Log.i("OnDeviceTest", "SMOOTH 20 条对话上下滑 8 次：${describe(short)}")
            android.util.Log.i("OnDeviceTest", "SMOOTH 300 条对话上下滑 8 次：${describe(long)}")
        } finally {
            clear()
        }
    }

    /** 设置页、记录页第一次打开：从开始组合到画好、安静下来要多久（只记录，每轮对比；超过 1 秒说明第一次打开会顿一下） */
    @Test
    fun settingsPageFirstOpenTime() {
        val t0 = System.nanoTime()
        rule.setContent { AppTheme { SettingsScreen(app.controller, onBack = {}) } }
        rule.waitForIdle()
        val ms = (System.nanoTime() - t0) / 1_000_000
        android.util.Log.i("OnDeviceTest", "SMOOTH 设置页第一次打开 $ms ms")
    }

    @Test
    fun historyPageFirstOpenTime() {
        val t0 = System.nanoTime()
        rule.setContent { AppTheme { HistoryScreen(app.controller.historyStore, onBack = {}, onReplay = {}) } }
        rule.waitForIdle()
        val ms = (System.nanoTime() - t0) / 1_000_000
        android.util.Log.i("OnDeviceTest", "SMOOTH 记录页第一次打开 $ms ms")
    }
}
