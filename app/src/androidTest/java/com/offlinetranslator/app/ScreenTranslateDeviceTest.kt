package com.offlinetranslator.app

import android.content.Intent
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.screen.Box
import com.offlinetranslator.app.screen.ScreenTranslate
import com.offlinetranslator.app.screen.ScreenTranslateService
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * 屏幕翻译整机量尺（R121，D-002ST）：在模拟器里打开本服务，开一个“别的 App”的可滚动英文菜单页（ScreenTestActivity），
 * 打开屏幕翻译后量：
 * 1. 读到字→第一块译文盖上、整屏盖满的毫秒；译文位置和原文对齐（上下差 ≤ 6 像素）；
 * 2. 滚动 600 像素后：滚动后马上（按系统报的滚动距离挪）和重新读屏后都对得上，记对准用了多久；
 * 3. 点穿：对着被译文盖住的“Add”按钮点一下（系统 input tap，和手指一样走触摸分发），按钮要收到点击；
 * 4. 静止 5 秒本 App 用了多少处理器时间（画面不动应该几乎不算）；
 * 5. 关掉后译文层和小按钮都撤掉。
 * 翻译用假的（固定前缀 + 原文，30 毫秒），只量屏幕翻译这条链路本身；真模型另一条用例（有模型才跑）。
 */
@RunWith(AndroidJUnit4::class)
class ScreenTranslateDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "SCREEN $msg")
    private var prevServices: String = ""
    private val metrics = JSONObject()

    private fun shell(cmd: String): String {
        // 一定要带 FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES：默认的 UiAutomation 一连上就把系统里别的无障碍服务全部停掉，
        // 本服务永远连不上（12-30 第一次云端跑就是这样红的）
        val pfd = inst.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }.trim()
    }

    /** 现在系统焦点在哪个窗口（排查测试页拿不到焦点用） */
    private fun focusInfo(): String = shell("dumpsys window displays").lines()
        .filter { "mCurrentFocus" in it || "mFocusedApp" in it }.joinToString(" | ") { it.trim() }

    /** 点亮屏幕、解锁、关掉系统弹窗（模拟器刚开机常有“某某没有响应”） */
    private fun clearSystemDialogs() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
        Thread.sleep(500)
    }

    private fun waitUntil(ms: Long, cond: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (!cond()) {
            if (SystemClock.elapsedRealtime() > end) return false
            Thread.sleep(20)
        }
        return true
    }

    private fun drawn(): List<Pair<Box, String>> = ScreenTranslateService.instance?.drawnForTest() ?: emptyList()

    @Before
    fun setUp() {
        prevServices = shell("settings get secure enabled_accessibility_services").let { if (it == "null") "" else it }
        val me = "${app.packageName}/${ScreenTranslateService::class.java.name}"
        shell("settings put secure enabled_accessibility_services $me")
        shell("settings put secure accessibility_enabled 1")
        clearSystemDialogs()
        assertTrue("无障碍服务没连上", waitUntil(15000) { ScreenTranslate.state.value.connected })
        // 测试页放在调试包里，包名和本 App 一样，要放开“本 App 不翻”这条
        ScreenTranslate.allowSelf = true
        app.controller.settings.myLang = Lang.ZH
        app.controller.settings.partnerLang = Lang.EN
    }

    @After
    fun tearDown() {
        ScreenTranslate.stop()
        ScreenTranslate.translatorOverride = null
        ScreenTranslate.allowSelf = false
        ScreenTestActivity.current?.finish()
        shell("settings put secure enabled_accessibility_services ${prevServices.ifEmpty { "\"\"" }}")
        File(app.filesDir, "ci").mkdirs()
        // 两条用例各自一个实例：合并进已有文件，不互相覆盖
        runCatching {
            val f = File(app.filesDir, "ci/screen-translate.json")
            val all = runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
            metrics.keys().forEach { all.put(it, metrics.get(it)) }
            f.writeText(all.toString(1))
        }
    }

    private fun openMenu(): ScreenTestActivity {
        // 用测试框架的 startActivitySync：App 自己在后台时用 context.startActivity 会被安卓“后台不许开页面”拦掉
        inst.startActivitySync(Intent(app, ScreenTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        var focused = waitUntil(10000) { ScreenTestActivity.current?.hasWindowFocus() == true }
        if (!focused) {
            // 拿不到焦点多半是系统弹窗（某某没有响应）或锁屏挡着：记下当前焦点窗口，关掉系统弹窗再等一会儿
            log("测试页没拿到焦点：页面=${ScreenTestActivity.current != null}，${focusInfo()}")
            clearSystemDialogs()
            focused = waitUntil(8000) { ScreenTestActivity.current?.hasWindowFocus() == true }
        }
        assertTrue("测试菜单页没打开（页面=${ScreenTestActivity.current != null}，${focusInfo()}）", focused)
        Thread.sleep(300)
        return ScreenTestActivity.current!!
    }

    /** 控件在屏幕上的位置；没完整露出来（被滚出去一部分）的返回空 Rect */
    private fun screenRect(v: android.view.View): Rect {
        val r = Rect()
        inst.runOnMainSync {
            val vis = Rect()
            if (v.getGlobalVisibleRect(vis) && vis.height() == v.height) {
                val loc = IntArray(2); v.getLocationOnScreen(loc)
                r.set(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
            }
        }
        return r
    }

    /** 屏幕上完整看得见的菜名，各自和对应译文块的上下差（像素）；没盖上的记 Int.MAX_VALUE */
    private fun alignment(act: ScreenTestActivity, prefix: String): List<Int> {
        val blocks = drawn()
        val out = ArrayList<Int>()
        val screenH = app.resources.displayMetrics.heightPixels
        for (tv in act.names) {
            val r = screenRect(tv)
            if (r.isEmpty || r.bottom > screenH - 10) continue
            val b = blocks.firstOrNull { it.second == prefix + tv.text }
            out.add(if (b == null) Int.MAX_VALUE else abs(b.first.t - r.top))
        }
        return out
    }

    @Test
    fun overlaysFollowsScrollAndPassesTaps() {
        val prefix = "【译】"
        ScreenTranslate.clearCache()
        ScreenTranslate.translatorOverride = { t, _, _ -> delay(30); prefix + t }
        val act = openMenu()
        val t0 = SystemClock.elapsedRealtime()
        assertEquals(ScreenTranslate.StartResult.STARTED, ScreenTranslate.start(app))

        // 1. 第一块、整屏
        assertTrue("一直没盖上译文：${ScreenTranslate.state.value}", waitUntil(8000) { drawn().isNotEmpty() })
        val firstMs = SystemClock.elapsedRealtime() - t0
        val full = waitUntil(10000) { alignment(act, prefix).let { a -> a.isNotEmpty() && a.all { it <= 6 } } }
        val fullMs = SystemClock.elapsedRealtime() - t0
        val a1 = alignment(act, prefix)
        log("首块 ${firstMs}ms 整屏 ${fullMs}ms 可见菜名 ${a1.size} 对齐误差 $a1 读屏 ${ScreenTranslate.state.value.readMs}ms")
        metrics.put("firstMs", firstMs).put("fullMs", fullMs).put("visible", a1.size).put("readMs", ScreenTranslate.state.value.readMs)
        assertTrue("整屏没在 10 秒内对齐盖满：$a1", full)

        // 2. 滚动
        inst.runOnMainSync { act.scroll.scrollBy(0, 600) }
        val ts = SystemClock.elapsedRealtime()
        Thread.sleep(60)
        val quick = alignment(act, prefix)
        val quickOk = quick.count { it <= 6 }
        val aligned = waitUntil(3000) { alignment(act, prefix).let { a -> a.isNotEmpty() && a.all { it <= 6 } } }
        val alignMs = SystemClock.elapsedRealtime() - ts
        log("滚动 600px：60ms 时对上 $quickOk/${quick.size}，全部对准用 ${alignMs}ms（$aligned）")
        metrics.put("scrollQuickAligned", quickOk).put("scrollQuickTotal", quick.size).put("scrollAlignMs", alignMs)
        assertTrue("滚动后 3 秒内没对准：${alignment(act, prefix)}", aligned)

        // 3. 点穿：找一个被译文盖住的 Add 按钮
        val blocks = drawn()
        val target = act.buttons.firstOrNull { b ->
            val r = screenRect(b)
            !r.isEmpty && blocks.any { (box, _) -> box.contains(Box(r.centerX(), r.centerY(), r.centerX(), r.centerY())) }
        }
        assertTrue("没有被译文盖住的按钮（按钮文字也该被翻）", target != null)
        val r = screenRect(target!!)
        val before = act.clicks.get()
        shell("input tap ${r.centerX()} ${r.centerY()}")
        val tapped = waitUntil(2000) { act.clicks.get() > before }
        log("点穿：按钮收到点击=$tapped")
        metrics.put("tapThrough", tapped)
        assertTrue("点被译文盖住的按钮，按钮没收到点击（译文层挡了触摸）", tapped)

        // 3b. 暂停 / 继续（悬浮按钮、通知栏用的同一个开关）：暂停后译文收起，继续后几秒内重新盖满
        ScreenTranslate.setPaused(true)
        val pausedClear = waitUntil(2000) { drawn().isEmpty() }
        ScreenTranslate.setPaused(false)
        val resumed = waitUntil(8000) { alignment(act, prefix).let { a -> a.isNotEmpty() && a.all { it <= 6 } } }
        log("暂停后收起=$pausedClear，继续后重新盖满=$resumed")
        metrics.put("pauseClears", pausedClear).put("resumeCovers", resumed)
        assertTrue("暂停后译文没收起", pausedClear)
        assertTrue("继续后 8 秒内没重新盖满：${alignment(act, prefix)}", resumed)

        // 4. 静止耗电
        Thread.sleep(1500)
        val cpu0 = android.os.Process.getElapsedCpuTime()
        val w0 = SystemClock.elapsedRealtime()
        Thread.sleep(5000)
        val cpuPerMin = (android.os.Process.getElapsedCpuTime() - cpu0) * 60000.0 / (SystemClock.elapsedRealtime() - w0) / 1000.0
        log("静止时每分钟处理器 %.2f 秒".format(cpuPerMin))
        metrics.put("idleCpuSecPerMin", cpuPerMin)

        // 5. 关掉
        ScreenTranslate.stop()
        assertTrue("关掉后译文还在", waitUntil(2000) { drawn().isEmpty() && ScreenTranslateService.instance?.overlayShownForTest() == false })
    }

    /** 真翻译模型（有离线翻译模型才跑）：从打开到第一块中文译文盖上、整屏盖满的时间 */
    @Test
    fun realModelFirstTranslation() {
        assumeTrue("没有离线翻译模型", app.controller.canTranslateOffline())
        ScreenTranslate.clearCache()
        app.controller.warmUp()
        Thread.sleep(2000)
        val act = openMenu()
        val t0 = SystemClock.elapsedRealtime()
        ScreenTranslate.start(app)
        val got = waitUntil(30000) { drawn().any { (_, s) -> s.any { it.code in 0x4E00..0x9FFF } } }
        val firstMs = SystemClock.elapsedRealtime() - t0
        val visible = act.names.count { screenRect(it).let { r -> !r.isEmpty && r.bottom < app.resources.displayMetrics.heightPixels - 10 } }
        waitUntil(60000) { drawn().size >= visible }
        val fullMs = SystemClock.elapsedRealtime() - t0
        log("真模型：首块 ${firstMs}ms，整屏（$visible 行菜名 + 按钮 ${drawn().size} 块）${fullMs}ms，例：${drawn().take(3).map { it.second }}")
        metrics.put("realFirstMs", firstMs).put("realFullMs", fullMs).put("realBlocks", drawn().size)
        assertTrue("真模型 30 秒内没出中文译文", got)
    }
}
