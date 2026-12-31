package com.offlinetranslator.app.screen

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import com.offlinetranslator.app.TranslatorApp
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.TextLang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 屏幕翻译（R121，D-002ST 原型）：在别的 App 里，外文上直接盖一层译文，翻到哪跟到哪，不挡点击和滑动，离线。
 *
 * 做法（调研 D-001ST 的推荐）：无障碍服务 [ScreenTranslateService] 读屏幕上的字和位置（不认字，任何语言都行），
 * 这里排队翻译（先翻屏幕中间的，同一句只翻一次），译文交给叠加层 [ScreenOverlay] 按原文位置盖上去；
 * 滚动时先按系统报的滚动距离把译文挪过去，再重新读一次屏对准。
 *
 * 开关：无障碍服务开着不代表在翻——[active] 才是用户点的“屏幕翻译”开关；关着时服务不收任何事件（不耗电）。
 */
object ScreenTranslate {
    data class State(
        /** 无障碍服务连上了（系统设置里开了） */
        val connected: Boolean = false,
        /** 用户打开了屏幕翻译 */
        val active: Boolean = false,
        /** 开着但暂停了（悬浮按钮或通知栏点的）：不读屏、不翻、不盖译文 */
        val paused: Boolean = false,
        /** 屏幕上一阵子没有外文，读屏放慢省电（一有滚动、换页或外文马上恢复） */
        val resting: Boolean = false,
        /** 当前屏幕读到的块数、已经有译文盖上的块数 */
        val items: Int = 0,
        val shown: Int = 0,
        /** 这一屏从读到字到第一块译文盖上的毫秒（诊断/量尺用） */
        val firstMs: Long = -1,
        /** 最近一次读屏耗时（毫秒） */
        val readMs: Long = 0,
        /** 正在翻的前台 App 包名（不翻本 App 自己） */
        val pkg: String? = null,
        val note: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private const val PREFS = "screen_translate"
    private const val KEY_PENDING = "pending_start"
    private const val CACHE_MAX = 3000

    /** 测试用：换成假翻译（不依赖模型），也允许翻本 App 自己的测试页面 */
    @Volatile var translatorOverride: (suspend (String, Lang, Lang) -> String)? = null
    @Volatile var allowSelf = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > CACHE_MAX
    }
    private var worker: Job? = null
    /** 清缓存、关掉、暂停时加一：之前还卡在模型里没回来的那句，回来后不再写进缓存（不然旧结果会顶掉新的、那句永远不重翻） */
    @Volatile private var gen = 0
    @Volatile private var wanted: List<ScreenItem> = emptyList()
    @Volatile private var screenBox = Box(0, 0, 1, 1)
    private var readAt = 0L
    @Volatile private var firstPending = true
    internal var onTranslated: (() -> Unit)? = null

    fun serviceComponent(ctx: Context) = ComponentName(ctx, ScreenTranslateService::class.java)

    /** 系统设置里本 App 的无障碍开关开着没有 */
    fun serviceEnabled(ctx: Context): Boolean {
        val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = serviceComponent(ctx)
        return list.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    enum class StartResult { STARTED, NEED_SERVICE }

    /** 一键打开：服务开着就直接开始；没开就记下“想开”，用户在系统设置里打开后自动开始（傻瓜式，不用再回来点） */
    fun start(ctx: Context): StartResult {
        if (!serviceEnabled(ctx) || !_state.value.connected) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PENDING, true).apply()
            return StartResult.NEED_SERVICE
        }
        setActive(true)
        return StartResult.STARTED
    }

    fun stop() = setActive(false)

    fun toggle(ctx: Context) = if (_state.value.active) { stop(); StartResult.STARTED } else start(ctx)

    internal fun setActive(on: Boolean) {
        if (_state.value.active == on) return
        _state.value = _state.value.copy(active = on, paused = false, resting = false, items = 0, shown = 0, firstMs = -1, note = null)
        if (!on) { wanted = emptyList(); worker?.cancel(); worker = null; gen++ }
        ScreenTranslateService.instance?.onActiveChanged(on)
        stateListeners.forEach { it() }
    }

    /** 暂停 / 继续（悬浮按钮、通知栏）。没打开时不做事 */
    fun setPaused(on: Boolean) {
        val st = _state.value
        if (!st.active || st.paused == on) return
        _state.value = st.copy(paused = on, resting = false)
        if (on) { wanted = emptyList(); worker?.cancel(); worker = null; gen++ }
        ScreenTranslateService.instance?.onPausedChanged(on)
        stateListeners.forEach { it() }
    }

    fun togglePause() = setPaused(!_state.value.paused)

    internal fun setResting(on: Boolean) { if (_state.value.resting != on) _state.value = _state.value.copy(resting = on) }

    /** 开关、暂停变了要通知的（下拉快捷开关刷新状态） */
    internal val stateListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    internal fun onConnected(ctx: Context) {
        _state.value = _state.value.copy(connected = true)
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getBoolean(KEY_PENDING, false)) {
            p.edit().putBoolean(KEY_PENDING, false).apply()
            setActive(true)
        }
    }

    internal fun onDisconnected() {
        _state.value = State()
        wanted = emptyList(); worker?.cancel(); worker = null; gen++
    }

    internal fun setPkg(pkg: String?) { if (_state.value.pkg != pkg) _state.value = _state.value.copy(pkg = pkg) }

    /** 打开系统无障碍设置页（找到本 App 那一项打开） */
    fun openServiceSettings(ctx: Context) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** 安卓 13 起从浏览器装的 App 要先在“应用信息”右上角点“允许受限设置”，无障碍开关才能打开 */
    fun openAppInfo(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun langs(ctx: Context): Pair<Lang, Lang> {
        val s = (ctx.applicationContext as TranslatorApp).settings
        return s.partnerLang to s.myLang
    }

    private fun key(text: String, from: Lang, to: Lang) = "${from.code}>${to.code}:$text"

    /** 这一块现在能显示的译文（翻过才有） */
    fun translationOf(ctx: Context, text: String): String? {
        val (partner, mine) = langs(ctx)
        val from = TextLang.guess(text, listOf(partner)) ?: partner
        return synchronized(cache) { cache[key(text, from, mine)] }
    }

    /** 新读到一屏：记下来，交给翻译排队（按离屏幕中间远近），已经翻过的不再翻 */
    internal fun submit(ctx: Context, items: List<ScreenItem>, screen: Box, readMs: Long, newScreen: Boolean): Int {
        screenBox = screen
        if (newScreen) { readAt = SystemClock.elapsedRealtime(); firstPending = true }
        val (partner, mine) = langs(ctx)
        val todo = items.filter { ScreenItems.needsTranslation(it.text) { t -> TextLang.guess(t, listOf(partner, mine)) == mine } }
        wanted = ScreenItems.order(todo, screen)
        val shown = todo.count { translationOf(ctx, it.text) != null }
        _state.value = _state.value.copy(items = todo.size, shown = shown, readMs = readMs)
        if (todo.isNotEmpty() && !_state.value.paused && worker?.isActive != true) worker = scope.launch { drain(ctx.applicationContext) }
        return todo.size
    }

    private suspend fun drain(ctx: Context) {
        val app = ctx as TranslatorApp
        while (_state.value.active && !_state.value.paused) {
            val (partner, mine) = langs(ctx)
            val next = wanted.firstOrNull { translationOf(ctx, it.text) == null && it.text !in failed } ?: return
            val g = gen
            val from = TextLang.guess(next.text, listOf(partner)) ?: partner
            if (from == mine) { failed.add(next.text); continue }
            val out = runCatching {
                translatorOverride?.invoke(next.text, from, mine) ?: app.controller.translateScreen(next.text, from, mine)
            }.getOrNull()?.trim().orEmpty()
            // 模型调用不响应取消（runCatching 还会吞掉取消）：回来时已经被关掉/暂停/清缓存，就丢掉这句
            if (g != gen || !currentCoroutineContext().isActive) return
            if (out.isEmpty() || out == next.text) { failed.add(next.text); continue }
            synchronized(cache) { cache[key(next.text, from, mine)] = out }
            if (firstPending) {
                firstPending = false
                val ms = SystemClock.elapsedRealtime() - readAt
                _state.value = _state.value.copy(firstMs = ms)
                com.offlinetranslator.app.diag.DiagJournal.record("screen_first", mapOf("ms" to ms, "items" to wanted.size, "pkg" to _state.value.pkg))
            }
            _state.value = _state.value.copy(shown = wanted.count { translationOf(ctx, it.text) != null })
            withContext(Dispatchers.Main) { onTranslated?.invoke() }
        }
    }

    /** 翻不出来的（模型没下、出错、和原文一样）这次开着期间不再试 */
    private val failed = java.util.Collections.synchronizedSet(HashSet<String>())

    internal fun clearFailed() = failed.clear()

    /** 清掉翻过的缓存（测试用；换语言不用清，缓存按方向分开存） */
    fun clearCache() { gen++; synchronized(cache) { cache.clear() }; failed.clear() }
}
