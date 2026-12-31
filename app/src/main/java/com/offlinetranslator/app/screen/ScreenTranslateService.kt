package com.offlinetranslator.app.screen

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 屏幕翻译的无障碍服务（R121）。只在用户打开“屏幕翻译”时收事件（关着时把要收的事件类型设成 0，不耗电）。
 *
 * - 读屏：当前前台 App 窗口里看得见的每个带字控件（文字 + 屏幕位置），密码框和输入框跳过，本 App 自己不翻；
 * - 滚动：系统报滚动距离（安卓 9 起）就先把那个滚动区域里的译文直接挪过去，再隔约 0.1 秒重新读屏对准；
 * - 内容变化（网页加载、列表刷新）：0.25 秒后读一次；连续读到一样的就慢慢放宽到 1.5 秒一次，省电；
 * - 换 App、锁屏、回到本 App：先收起旧译文。
 */
class ScreenTranslateService : AccessibilityService() {
    companion object {
        @Volatile var instance: ScreenTranslateService? = null
            private set
        private const val SCROLL_READ_MS = 110L
        private const val CHANGE_READ_MS = 250L
        private const val CHANGE_READ_MAX_MS = 1500L
        /** 这么久读不到外文就歇着：只有内容变化时读屏放慢到 [REST_READ_MS] 一次；滚动、换页照常马上读 */
        private const val REST_AFTER_MS = 20_000L
        private const val REST_READ_MS = 4000L
        private const val MAX_NODES = 4000
        /** 一次读屏最多用多久（毫秒） */
        private const val READ_BUDGET_MS = 900L
        private val SKIP_PKGS = setOf("com.android.systemui")
    }

    private lateinit var overlay: ScreenOverlay
    private val main = Handler(Looper.getMainLooper())
    private lateinit var readThread: HandlerThread
    private lateinit var reader: Handler
    /** 现在屏幕上的块（主线程用，滚动时直接挪） */
    @Volatile private var items: List<ScreenItem> = emptyList()
    @Volatile private var readPosted = false
    @Volatile private var newScreenPending = false
    private var lastPkg: String? = null
    private var lastSig = 0
    private var changeDelay = CHANGE_READ_MS
    @Volatile private var emptySince = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        readThread = HandlerThread("screen-read").apply { start() }
        reader = Handler(readThread.looper)
        overlay = ScreenOverlay(this, onClose = { ScreenTranslate.stop() }, onTogglePause = { ScreenTranslate.togglePause() })
        ScreenTranslate.onTranslated = { render() }
        applyEvents(false)
        ScreenTranslate.onConnected(this)
    }

    /** [ScreenTranslate.setActive] 调过来 */
    internal fun onActiveChanged(on: Boolean) = main.post {
        applyEvents(on)
        if (on) {
            ScreenTranslate.clearFailed()
            overlay.show()
            overlay.setPaused(false)
            lastPkg = null
            emptySince = 0L
            scheduleRead(0, newScreen = true)
            ScreenNotice.show(this, paused = false)
        } else {
            overlay.hide()
            items = emptyList()
            ScreenNotice.cancel(this)
        }
    }

    /** [ScreenTranslate.setPaused] 调过来：暂停时收起译文、不再读屏；继续时马上重读一屏 */
    internal fun onPausedChanged(paused: Boolean) = main.post {
        if (!::overlay.isInitialized) return@post
        overlay.setPaused(paused)
        if (paused) { items = emptyList(); overlay.clear() } else { lastPkg = null; emptySince = 0L; scheduleRead(0, newScreen = true) }
        ScreenNotice.show(this, paused)
    }

    private fun applyEvents(on: Boolean) {
        val info = serviceInfo ?: return
        info.eventTypes = if (on) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED
        } else 0
        serviceInfo = info
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        val st = ScreenTranslate.state.value
        if (e == null || !st.active || st.paused) return
        when (e.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                wake()
                changeDelay = CHANGE_READ_MS
                val dx = if (Build.VERSION.SDK_INT >= 28) e.scrollDeltaX else 0
                val dy = if (Build.VERSION.SDK_INT >= 28) e.scrollDeltaY else 0
                val src = e.source
                if (src != null && (dx != 0 || dy != 0) && dx != -1 && dy != -1) {
                    val r = Rect(); src.getBoundsInScreen(r)
                    items = ScreenItems.shift(items, Box(r.left, r.top, r.right, r.bottom), dx, dy)
                    render()
                }
                scheduleRead(SCROLL_READ_MS)
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> { wake(); changeDelay = CHANGE_READ_MS; scheduleRead(60, newScreen = true) }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> scheduleRead(150)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> scheduleRead(if (st.resting) REST_READ_MS else changeDelay)
        }
    }

    /** 滚动、换页：从歇着里醒过来（下一次读到外文前先按正常节奏读） */
    private fun wake() {
        if (ScreenTranslate.state.value.resting) { emptySince = 0L; ScreenTranslate.setResting(false) }
    }

    private fun scheduleRead(delay: Long, newScreen: Boolean = false) {
        if (newScreen) newScreenPending = true
        if (readPosted) return
        readPosted = true
        reader.postDelayed({ readPosted = false; read() }, delay)
    }

    private fun screenBox(): Box {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Box(b.left, b.top, b.right, b.bottom)
        } else {
            val m = resources.displayMetrics
            Box(0, 0, m.widthPixels, m.heightPixels)
        }
    }

    /** 读屏线程上跑 */
    private fun read() {
        if (!ScreenTranslate.state.value.active || ScreenTranslate.state.value.paused) return
        val t0 = SystemClock.elapsedRealtime()
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val root = if (locked) null else runCatching { rootInActiveWindow }.getOrNull()
        val pkg = root?.packageName?.toString()
        ScreenTranslate.setPkg(pkg)
        if (root == null || pkg == null || pkg in SKIP_PKGS || (pkg == packageName && !ScreenTranslate.allowSelf)) {
            lastPkg = pkg
            main.post { items = emptyList(); overlay.clear() }
            return
        }
        val newScreen = newScreenPending || pkg != lastPkg
        newScreenPending = false
        lastPkg = pkg
        val raw = ArrayList<ScreenItem>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var seen = 0
        val r = Rect()
        // 大网页（WebView）每个节点都要跨进程问一次，节点多时读一遍会很慢：限时，超时先用已读到的（屏幕上方优先，栈是从上往下）
        val deadline = t0 + READ_BUDGET_MS
        var truncated = false
        while (stack.isNotEmpty() && seen < MAX_NODES) {
            if (SystemClock.elapsedRealtime() > deadline) {
                android.util.Log.i("ScreenRead", "读屏超时 ${READ_BUDGET_MS}ms：已看 $seen 个节点，读到 ${raw.size} 块，$pkg")
                truncated = true
                break
            }
            val n = stack.removeLast()
            seen++
            if (!n.isVisibleToUser) continue
            if (n.isPassword) continue
            val t = n.text
            if (!t.isNullOrBlank() && !n.isEditable) {
                n.getBoundsInScreen(r)
                raw.add(ScreenItem(t.toString(), Box(r.left, r.top, r.right, r.bottom)))
            }
            for (i in n.childCount - 1 downTo 0) n.getChild(i)?.let { stack.add(it) }
        }
        val screen = screenBox()
        val fresh = ScreenItems.clean(raw, screen)
        // 没读完：没读到的旧块先留着，稍后再读一遍补齐
        val cleaned = if (truncated) ScreenItems.mergeTruncated(fresh, items, newScreen) else fresh
        if (truncated) scheduleRead(CHANGE_READ_MS)
        val sig = cleaned.hashCode()
        // 内容没变就慢慢放宽读屏间隔（网页上有轮播、倒计时时一直报“内容变了”）
        changeDelay = if (sig == lastSig && !newScreen) (changeDelay * 2).coerceAtMost(CHANGE_READ_MAX_MS) else CHANGE_READ_MS
        lastSig = sig
        val ms = SystemClock.elapsedRealtime() - t0
        main.post { items = cleaned; render() }
        val foreign = ScreenTranslate.submit(this, cleaned, screen, ms, newScreen)
        // 一阵子没外文就歇着省电，一读到外文马上恢复
        val now = SystemClock.elapsedRealtime()
        if (foreign > 0) { emptySince = 0L; ScreenTranslate.setResting(false) }
        else { if (emptySince == 0L) emptySince = now; if (now - emptySince >= REST_AFTER_MS) ScreenTranslate.setResting(true) }
    }

    /** 主线程：把有译文的块画上去 */
    private fun render() {
        if (!::overlay.isInitialized) return
        overlay.render(items.mapNotNull { i -> ScreenTranslate.translationOf(this, i.text)?.let { i.box to it } })
    }

    /** 测试/诊断：现在盖着的块、译文层还在不在 */
    fun drawnForTest(): List<Pair<Box, String>> = if (::overlay.isInitialized) overlay.drawn else emptyList()
    fun overlayShownForTest() = ::overlay.isInitialized && overlay.shown

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        if (::overlay.isInitialized) overlay.hide()
        ScreenNotice.cancel(this)
        ScreenTranslate.onTranslated = null
        ScreenTranslate.onDisconnected()
        if (::readThread.isInitialized) readThread.quitSafely()
        super.onDestroy()
    }
}
