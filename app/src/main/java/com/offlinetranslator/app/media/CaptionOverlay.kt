package com.offlinetranslator.app.media

import com.offlinetranslator.app.i18n.tr

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.offlinetranslator.app.core.LiveCaption

/**
 * 悬浮字幕窗（R55 V1）：浮在别的软件上面，两行译文 + 一行原文（灰字两次一致的部分正常、新尾巴淡色）。
 *
 * - 只占字幕那一条，其他地方照常点（窗口不抢焦点、不拦外面的触摸）；
 * - 上下拖动换位置（记住位置）；右上角 × 关掉字幕；
 * - 字号、只看译文等个性化选项放设置里（用户 12-21：个性化但简单）。
 */
class CaptionOverlay(private val ctx: Context, private val onClose: () -> Unit) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var root: FrameLayout? = null
    private var langView: TextView? = null

    /** 语言选择变了（悬浮窗标签跟着改） */
    fun refreshLang() { langView?.text = CaptionLang.tagLabel(ctx) + " ▾" }
    private lateinit var trView: TextView
    private lateinit var srcView: TextView
    private lateinit var params: WindowManager.LayoutParams
    /** 显示什么：只译文（默认）/ 只原文 / 两个一起（用户 12-22） */
    private var mode = MODE_TR

    /** 字幕开着时改了显示方式 */
    fun refreshMode() { mode = modeOf(ctx); pending?.let { render(it) } ?: lastView?.let { render(it) } }
    private var lastView: CaptionEngine.View? = null

    val shown: Boolean get() = root != null

    @SuppressLint("ClickableViewAccessibility")
    fun show(): Boolean {
        if (root != null) return true
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(ctx)) return false
        val dp = { v: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics) }
        val size = prefs.getFloat(KEY_SIZE, 18f)
        mode = modeOf(ctx)
        trView = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            maxLines = 2
            setShadowLayer(dp(2f), 0f, 0f, Color.BLACK)
            contentDescription = tr("字幕译文")
        }
        srcView = TextView(ctx).apply {
            setTextColor(0xFFD0D0D0.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size * 0.75f)
            maxLines = 2
            contentDescription = tr("字幕原文")
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            // 下边多留一点给右下角的语言标签
            setPadding(dp(14f).toInt(), dp(8f).toInt(), dp(30f).toInt(), dp(22f).toInt())
            addView(trView)
            addView(srcView)
        }
        val close = TextView(ctx).apply {
            text = "×"
            setTextColor(0xFFBBBBBB.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(dp(10f).toInt(), 0, dp(10f).toInt(), dp(4f).toInt())
            contentDescription = tr("关闭字幕")
            setOnClickListener { onClose() }
        }
        // 右下角小标签：现在按哪种语言听（自动 / 英语…），点一下就能换
        val lang = TextView(ctx).apply {
            text = CaptionLang.tagLabel(ctx) + " ▾"
            setTextColor(0xFFBBBBBB.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(10f).toInt(), dp(2f).toInt(), dp(12f).toInt(), dp(6f).toInt())
            contentDescription = tr("视频里说的语言")
            setOnClickListener { CaptionLangActivity.start(ctx) }
        }
        langView = lang
        val r = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(14f)
                setColor(Color.argb((255 * prefs.getFloat(KEY_BG, 0.6f)).toInt(), 0, 0, 0))
            }
            addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(close, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
            addView(lang, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        }
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            horizontalMargin = 0.03f
            y = yFor(prefs.getInt(KEY_Y, dp(110f).toInt()))
            title = tr("实时字幕")
        }
        // 上下拖动
        var downY = 0f
        var startY = 0
        r.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; startY = params.y; true }
                MotionEvent.ACTION_MOVE -> {
                    params.y = clampY(startY - (e.rawY - downY).toInt(), r)
                    runCatching { wm.updateViewLayout(r, params) }; true
                }
                // 记成占屏幕高度的比例：横屏、竖屏换来换去都还在屏幕里同样的位置
                MotionEvent.ACTION_UP -> { prefs.edit().putFloat(KEY_Y_FRAC, params.y.toFloat() / screenH()).apply(); true }
                else -> false
            }
        }
        val ok = runCatching { wm.addView(r, params) }.isSuccess
        if (ok) {
            root = r; render(CaptionEngine.View(status = tr("正在听…")))
            ctx.registerComponentCallbacks(rotation)
        }
        return ok
    }

    /** 屏幕高度（横屏时变矮） */
    private fun screenH(): Int =
        if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.height() else ctx.resources.displayMetrics.heightPixels

    /** 离底边的距离：按存的比例算，并保证整个字幕框在屏幕里（用户 12-22：横屏看视频找不到字幕，竖屏拖到上面后横屏就跑出屏幕了） */
    private fun yFor(default: Int): Int {
        val h = screenH()
        val frac = prefs.getFloat(KEY_Y_FRAC, -1f)
        val y = if (frac >= 0f) (frac * h).toInt() else default
        return clampY(y, root)
    }

    private fun clampY(y: Int, v: View?): Int {
        val boxH = v?.height?.takeIf { it > 0 } ?: (screenH() / 6)
        return y.coerceIn(0, maxOf(0, screenH() - boxH - screenH() / 20))
    }

    /** 转屏：按比例重新放好位置 */
    private val rotation = object : android.content.ComponentCallbacks {
        override fun onConfigurationChanged(c: android.content.res.Configuration) {
            val r = root ?: return
            // 等新的屏幕尺寸生效再算
            main.postDelayed({
                if (root === r) {
                    params.y = yFor(params.y)
                    runCatching { wm.updateViewLayout(r, params) }
                }
            }, 300)
        }
        override fun onLowMemory() {}
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var shownTr = ""
    private var shownSeg = -1
    private var shownAt = 0L
    private var pending: CaptionEngine.View? = null
    private val flush = Runnable { pending?.let { pending = null; render(it) } }

    /** 主线程调用 */
    fun render(v: CaptionEngine.View) {
        val r = root ?: return
        lastView = v
        if (mode == MODE_SRC) { renderSourceOnly(v); return }
        val last = v.lines.lastOrNull()
        // 译文：最近一句（还在翻就显示已出来的部分，没出来就先显示上一句的译文）
        val tr = when {
            v.grayTranslation.isNotBlank() -> v.grayTranslation      // 正在说的这段先翻出来的
            last == null -> v.status
            last.translation.isNotBlank() -> last.translation
            else -> v.lines.getOrNull(v.lines.size - 2)?.translation.orEmpty()
        }
        // 最短显示时长：上一句译文刚出来就要被另一句换掉时，先让它停够读完的时间（同一句越翻越长不算换）
        val now = android.os.SystemClock.uptimeMillis()
        // 是哪一段话的译文：同一段话边说边变（淡色尾巴在改、草稿换成定稿）不算“换了一句”，不用等
        val gray = v.grayTranslation.isNotBlank()
        val seg = when {
            gray -> v.seg
            last == null -> -1
            last.translation.isNotBlank() -> last.seg
            else -> v.lines.getOrNull(v.lines.size - 2)?.seg ?: -1
        }
        if (tr != shownTr && shownTr.isNotBlank() && seg != shownSeg && !tr.startsWith(shownTr) && tr.isNotBlank()) {
            val wait = LiveCaption.minShowMs(shownTr) - (now - shownAt)
            if (wait > 0) {
                pending = v
                main.removeCallbacks(flush)
                main.postDelayed(flush, wait)
                return
            }
        }
        main.removeCallbacks(flush); pending = null
        if (tr != shownTr) {
            // 同一句在变长：计时不重置；换了一句：从现在算
            if (seg != shownSeg || shownTr.isBlank()) shownAt = now
            shownTr = tr
            shownSeg = seg
        }
        // 边说边出的译文：末尾还会变的那截淡色（固定的部分正常显示、不再改）
        val faint = if (gray) v.grayFaint.coerceIn(0, tr.length) else 0
        trView.text = if (faint == 0) tr else SpannableStringBuilder(tr).apply {
            setSpan(ForegroundColorSpan(0x99FFFFFF.toInt()), tr.length - faint, tr.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        // 原文：正在说的灰字；没有就显示最近定稿的原文
        val sb = SpannableStringBuilder()
        if (v.grayStable.isNotEmpty() || v.grayTail.isNotEmpty()) {
            sb.append(v.grayStable)
            if (v.grayTail.isNotEmpty()) {
                if (sb.isNotEmpty() && needsSpace(v.grayStable, v.grayTail)) sb.append(' ')
                val s = sb.length
                sb.append(v.grayTail)
                sb.setSpan(ForegroundColorSpan(0x80D0D0D0.toInt()), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else if (last != null) {
            sb.append(last.original)
        }
        srcView.text = sb
        srcView.visibility = if (sb.isEmpty() || mode != MODE_BOTH) View.GONE else View.VISIBLE
        r.visibility = View.VISIBLE
    }

    /** 只出原文：原文放大字那行（正在说的灰字，尾巴淡色；没有就显示最近定稿的原文） */
    private fun renderSourceOnly(v: CaptionEngine.View) {
        val last = v.lines.lastOrNull()
        val sb = SpannableStringBuilder()
        if (v.grayStable.isNotEmpty() || v.grayTail.isNotEmpty()) {
            sb.append(v.grayStable)
            if (v.grayTail.isNotEmpty()) {
                if (sb.isNotEmpty() && needsSpace(v.grayStable, v.grayTail)) sb.append(' ')
                val s = sb.length
                sb.append(v.grayTail)
                sb.setSpan(ForegroundColorSpan(0x99FFFFFF.toInt()), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else if (last != null) {
            // 本来就是我的语言时原文放在 translation 里
            sb.append(last.original.ifEmpty { last.translation })
        } else {
            sb.append(v.status)
        }
        trView.text = sb
        srcView.visibility = View.GONE
        root?.visibility = View.VISIBLE
    }

    private fun needsSpace(a: String, b: String): Boolean {
        val x = a.lastOrNull() ?: return false
        val y = b.firstOrNull() ?: return false
        val cjk = { c: Char -> LiveCaption.charWidth(c.code) == 2 }
        return !cjk(x) && !cjk(y) && !x.isWhitespace() && !y.isWhitespace()
    }

    fun hide() {
        main.removeCallbacks(flush); pending = null
        val r = root ?: return
        root = null
        runCatching { ctx.unregisterComponentCallbacks(rotation) }
        runCatching { wm.removeView(r) }
    }

    companion object {
        const val PREFS = "caption-overlay"
        const val KEY_Y = "y"
        /** 离底边的距离占屏幕高度的比例（替代按像素存的 KEY_Y，转屏不跑出屏幕） */
        const val KEY_Y_FRAC = "yFrac"
        const val KEY_SIZE = "textSize"
        const val KEY_BG = "bgAlpha"
        /** 显示方式：tr 只译文（默认）/ src 只原文 / both 两个一起 */
        const val KEY_MODE = "showMode"
        /** 译文出字方式：稳定（默认，半句说完才固定、尾巴等两次一致）/ 紧跟（不等确认就翻，淡色部分会跳） */
        const val KEY_PACE = "pace"
        const val PACE_STEADY = "steady"
        const val PACE_EAGER = "eager"
        fun eagerOf(ctx: Context): Boolean =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PACE, PACE_STEADY) == PACE_EAGER
        const val MODE_TR = "tr"
        const val MODE_SRC = "src"
        const val MODE_BOTH = "both"
        fun modeOf(ctx: Context): String =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, MODE_TR)
                ?.takeIf { it == MODE_SRC || it == MODE_BOTH } ?: MODE_TR
        /** 视频里说的语言：空 = 自动（见 CaptionLang） */
        const val KEY_SRC_LANG = "srcLang"
        /** 字幕翻成哪种语言：空 = 我的语言（见 CaptionLang） */
        const val KEY_DST_LANG = "dstLang"
    }
}
