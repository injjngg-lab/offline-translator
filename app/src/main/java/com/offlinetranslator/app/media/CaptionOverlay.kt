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
    fun refreshMode() { mode = modeOf(ctx); maxRows = rowsOf(ctx); pending?.let { render(it) } ?: lastView?.let { render(it) } }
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
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            maxLines = maxRows
            setLineSpacing(dp(2f), 1f)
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
        // 左下角小把手：拖它改字幕框的宽窄和行数（用户 12-22：“字幕太长了，能不能做成拖动可调长宽的”）
        val grip = TextView(ctx).apply {
            text = "⤡"
            setTextColor(0xFFBBBBBB.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(10f).toInt(), dp(2f).toInt(), dp(14f).toInt(), dp(4f).toInt())
            contentDescription = tr("拖动调整字幕框大小")
        }
        val r = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(14f)
                setColor(Color.argb((255 * prefs.getFloat(KEY_BG, 0.6f)).toInt().coerceIn(0, 204), 0, 0, 0))
            }
            addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(close, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
            addView(lang, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
            addView(grip, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
        }
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(
            widthFor(), WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                // M6：字幕跟着亲密模式开关（12-24），亲密模式开着时悬浮字幕也不让截屏/录屏
                (if (com.offlinetranslator.app.core.IntimatePrivacy.on.value) WindowManager.LayoutParams.FLAG_SECURE else 0),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            x = xFor(width)
            y = yFor(prefs.getInt(KEY_Y, dp(110f).toInt()))
            title = tr("实时字幕")
        }
        // 拖字幕框本身：上下左右挪位置
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        r.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; true }
                MotionEvent.ACTION_MOVE -> {
                    params.y = clampY(startY - (e.rawY - downY).toInt(), r)
                    params.x = clampX(startX + (e.rawX - downX).toInt(), params.width)
                    runCatching { wm.updateViewLayout(r, params) }; true
                }
                // 记成占屏幕的比例：横屏、竖屏换来换去都还在屏幕里同样的位置
                MotionEvent.ACTION_UP -> {
                    prefs.edit().putFloat(KEY_Y_FRAC, params.y.toFloat() / screenH()).putFloat(KEY_X_FRAC, params.x.toFloat() / screenW()).apply(); true
                }
                else -> false
            }
        }
        // 拖左下角把手：左右改宽窄（两边一起变），上下改行数（往下拖多几行）
        var startW = 0
        var startRows = 0
        grip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startW = params.width; startRows = maxRows; startY = params.y
                    trView.minLines = maxRows   // 拖的时候按满行数显示，看得出框有多大
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val sw = screenW()
                    params.width = (startW - 2 * (e.rawX - downX).toInt()).coerceIn((sw * MIN_W_FRAC).toInt(), sw)
                    params.x = clampX(params.x, params.width)
                    val lineH = trView.lineHeight.coerceAtLeast(1)
                    val rows = (startRows + Math.round((e.rawY - downY) / lineH)).coerceIn(2, 8)
                    if (rows != maxRows) {
                        // 框的上边不动，往下长
                        params.y = clampY(startY - (rows - startRows) * lineH, r)
                        maxRows = rows
                        trView.minLines = rows
                        lastView?.let { render(it) }
                    }
                    runCatching { wm.updateViewLayout(r, params) }; true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    trView.minLines = 1
                    prefs.edit().putInt(KEY_ROWS, maxRows).putFloat(KEY_W_FRAC, params.width.toFloat() / screenW())
                        .putFloat(KEY_Y_FRAC, params.y.toFloat() / screenH()).putFloat(KEY_X_FRAC, params.x.toFloat() / screenW()).apply()
                    lastView?.let { render(it) }
                    true
                }
                else -> false
            }
        }
        // 宽度量出来或变了（转屏）：按新宽度重排，只留最后几行
        col.addOnLayoutChangeListener { _, l, _, rr, _, ol, _, or2, _ -> if (rr - l != or2 - ol) lastView?.let { v -> main.post { if (root != null) render(v) } } }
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

    private fun screenW(): Int =
        if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.width() else ctx.resources.displayMetrics.widthPixels

    /** 字幕框宽度：占屏幕宽度的比例（默认 94%，拖左下角把手可调） */
    private fun widthFor(): Int = (screenW() * prefs.getFloat(KEY_W_FRAC, 0.94f).coerceIn(MIN_W_FRAC, 1f)).toInt()

    /** 离屏幕正中的左右偏移：按存的比例算，保证整个框在屏幕里 */
    private fun xFor(width: Int): Int = clampX((prefs.getFloat(KEY_X_FRAC, 0f) * screenW()).toInt(), width)

    private fun clampX(x: Int, width: Int): Int {
        val room = maxOf(0, (screenW() - width) / 2)
        return x.coerceIn(-room, room)
    }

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
                    params.width = widthFor()
                    params.x = xFor(params.width)
                    params.y = yFor(params.y)
                    runCatching { wm.updateViewLayout(r, params) }
                }
            }, 300)
        }
        override fun onLowMemory() {}
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var pending: CaptionEngine.View? = null

    /** 字的颜色（设置里点色块选，默认白） */
    private var textColor = colorOf(ctx)
    /** 同一种颜色、透明度 [alpha]（0–255）：旧句子稍暗、会变的尾巴更淡 */
    private fun tint(alpha: Int): Int = (textColor and 0x00FFFFFF) or (alpha shl 24)

    /** 字幕开着时改了字号、颜色、背景：马上生效 */
    fun refreshLook() {
        val r = root ?: return
        textColor = colorOf(ctx)
        val size = prefs.getFloat(KEY_SIZE, 18f)
        trView.setTextColor(textColor)
        trView.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        srcView.setTextSize(TypedValue.COMPLEX_UNIT_SP, size * 0.75f)
        (r.background as? GradientDrawable)?.setColor(Color.argb((255 * prefs.getFloat(KEY_BG, 0.6f)).toInt().coerceIn(0, 204), 0, 0, 0))
        lastView?.let { render(it) }
    }

    // 一阵子没有新字幕（没人说话）就变淡，不挡画面；一有新内容马上恢复。不完全消失：还得找得到、拖得动
    private var lastShown: CharSequence = ""
    private val dim = Runnable { root?.animate()?.alpha(IDLE_ALPHA)?.setDuration(600)?.start() }
    private fun wake(text: CharSequence) {
        val r = root ?: return
        if (text.toString() == lastShown.toString()) return
        lastShown = text.toString()
        main.removeCallbacks(dim)
        if (r.alpha < 1f) r.animate().alpha(1f).setDuration(120).start()
        main.postDelayed(dim, IDLE_MS)
    }

    /** 字幕框最多几行（设置“字幕行数”，默认 2）：前面几句留在上面，新的在下面，修正过的句子看得到 */
    private var maxRows = rowsOf(ctx)

    /** 装不下时只留最后 [maxRows] 行（新的在下面）；还没量出宽度时先整段放进去，量好后会再排一次 */
    private fun fit(tv: TextView, text: CharSequence) {
        tv.maxLines = maxRows
        val w = tv.width - tv.paddingLeft - tv.paddingRight
        var out = text
        if (w > 0 && text.isNotEmpty()) {
            val l = android.text.StaticLayout.Builder.obtain(text, 0, text.length, tv.paint, w).build()
            if (l.lineCount > maxRows) out = text.subSequence(l.getLineStart(l.lineCount - maxRows), text.length)
        }
        tv.text = out
        if (tv === trView) wake(out)
    }

    /** 正在说的这段原文：两次一致的部分正常，新尾巴淡色 */
    private fun appendGray(sb: SpannableStringBuilder, v: CaptionEngine.View, faintColor: Int) {
        sb.append(v.grayStable)
        if (v.grayTail.isNotEmpty()) {
            if (v.grayStable.isNotEmpty() && needsSpace(v.grayStable, v.grayTail)) sb.append(' ')
            val s = sb.length
            sb.append(v.grayTail)
            sb.setSpan(ForegroundColorSpan(faintColor), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** 主线程调用 */
    fun render(v: CaptionEngine.View) {
        val r = root ?: return
        lastView = v
        if (mode == MODE_SRC) { renderSourceOnly(v); return }
        // 译文：前面几句（定稿、修正好的）留在上面，一句一行，旧的稍暗；正在说的这段接在最下面
        // （用户 12-22：“不是非要窄窄的一行，可以宽点，快速模式先出然后快速修正，这么窄修复也看不到修复好的”）
        val sb = SpannableStringBuilder()
        val done = v.lines.filter { it.translation.isNotBlank() }
        val gray = v.grayTranslation.isNotBlank()
        done.forEachIndexed { k, l ->
            if (sb.isNotEmpty()) sb.append('\n')
            val s = sb.length
            sb.append(l.translation)
            val newest = k == done.size - 1 && !gray
            if (!newest) sb.setSpan(ForegroundColorSpan(tint(0xC8)), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (gray) {
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(v.grayTranslation)
            // 边说边出的译文：末尾还会变的那截淡色（固定的部分正常显示、不再改）
            val faint = v.grayFaint.coerceIn(0, v.grayTranslation.length)
            if (faint > 0) sb.setSpan(ForegroundColorSpan(tint(0x99)), sb.length - faint, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (sb.isEmpty() && v.notice.isEmpty()) sb.append(v.status)
        appendNotice(sb, v)
        fit(trView, sb)
        // 原文：正在说的灰字；没有就显示最近定稿的原文
        val src = SpannableStringBuilder()
        if (v.grayStable.isNotEmpty() || v.grayTail.isNotEmpty()) appendGray(src, v, 0x80D0D0D0.toInt())
        else v.lines.lastOrNull()?.let { src.append(it.original) }
        srcView.text = src
        srcView.visibility = if (src.isEmpty() || mode != MODE_BOTH) View.GONE else View.VISIBLE
        r.visibility = View.VISIBLE
    }

    /** 只出原文：原文放大字那几行（前面几句在上，正在说的灰字在下、尾巴淡色） */
    private fun renderSourceOnly(v: CaptionEngine.View) {
        val sb = SpannableStringBuilder()
        // 本来就是我的语言时原文放在 translation 里
        for (l in v.lines) {
            val t = l.original.ifEmpty { l.translation }
            if (t.isBlank()) continue
            if (sb.isNotEmpty()) sb.append('\n')
            val s = sb.length
            sb.append(t)
            sb.setSpan(ForegroundColorSpan(tint(0xC8)), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (v.grayStable.isNotEmpty() || v.grayTail.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append('\n')
            appendGray(sb, v, tint(0x99))
        }
        if (sb.isEmpty() && v.notice.isEmpty()) sb.append(v.status)
        appendNotice(sb, v)
        fit(trView, sb)
        srcView.visibility = View.GONE
        root?.visibility = View.VISIBLE
    }

    /** 提示行（如禁录）：接在最下面，用醒目的黄色，不管选的是哪种文字颜色 */
    private fun appendNotice(sb: SpannableStringBuilder, v: CaptionEngine.View) {
        if (v.notice.isEmpty()) return
        if (sb.isNotEmpty()) sb.append('\n')
        val s = sb.length
        sb.append(v.notice)
        sb.setSpan(ForegroundColorSpan(0xFFFFD54F.toInt()), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun needsSpace(a: String, b: String): Boolean {
        val x = a.lastOrNull() ?: return false
        val y = b.firstOrNull() ?: return false
        val cjk = { c: Char -> LiveCaption.charWidth(c.code) == 2 }
        return !cjk(x) && !cjk(y) && !x.isWhitespace() && !y.isWhitespace()
    }

    fun hide() {
        pending = null
        main.removeCallbacks(dim)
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
        /** 字的颜色（ARGB） */
        const val KEY_COLOR = "textColor"
        /** 设置里给的现成色块：白、黄、青、绿、粉 */
        val COLORS = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFE066.toInt(), 0xFF7FE7FF.toInt(), 0xFF9BF59B.toInt(), 0xFFFFB3D1.toInt())
        fun colorOf(ctx: Context): Int =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_COLOR, COLORS[0]).let { c -> if (COLORS.contains(c)) c else COLORS[0] }
        /** 多久没有新字幕就变淡、淡到多少 */
        private const val IDLE_MS = 8000L
        private const val IDLE_ALPHA = 0.35f
        /** 字幕框最多几行 */
        /** 字幕框宽度占屏幕宽度的比例、左右偏移占屏幕宽度的比例 */
        const val KEY_W_FRAC = "wFrac"
        const val KEY_X_FRAC = "xFrac"
        const val MIN_W_FRAC = 0.4f
        const val KEY_ROWS = "rows"
        const val ROWS_DEFAULT = 2   // 用户 12-22：“默认两行，手机尺寸有限”
        fun rowsOf(ctx: Context): Int =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_ROWS, ROWS_DEFAULT).coerceIn(2, 8)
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
