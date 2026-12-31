package com.offlinetranslator.app.screen

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.offlinetranslator.app.i18n.tr

/**
 * 屏幕翻译的两个浮层（都用无障碍叠加层 TYPE_ACCESSIBILITY_OVERLAY，系统当作可信窗口）：
 * 1. 译文层：铺满屏幕、完全不接触摸（点击和滑动都穿过去落到下面的 App），在每块原文的位置上画一块不透明的译文；
 *    普通悬浮窗安卓 12 起透明度要 ≤0.8 才能点穿，无障碍叠加层不受这个限制，所以译文可以完全不透明、看得清。
 * 2. 小胶囊：屏幕右边一个小按钮，“译”点一下暂停/继续（暂停时不读屏不翻、译文收起，想看原文或省电时用），“×”关掉屏幕翻译；
 *    按住“译”可以上下左右拖到不碍事的地方。
 */
class ScreenOverlay(private val ctx: Context, private val onClose: () -> Unit, private val onTogglePause: () -> Unit) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var layer: Layer? = null
    private var pill: View? = null
    private val dp = { v: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics) }
    /** 暂停中（胶囊变灰） */
    var paused = false
        private set
    private var pillBg: GradientDrawable? = null
    private var pillToggle: TextView? = null

    /** 现在盖在屏幕上的块（测试和诊断读） */
    @Volatile var drawn: List<Pair<Box, String>> = emptyList()
        private set

    val shown get() = layer != null

    private fun type() = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY

    fun show() {
        if (layer != null) return
        val l = Layer(ctx)
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "screen-translate-layer"
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        runCatching { wm.addView(l, p) }.onFailure { return }
        layer = l
        showPill()
    }

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun showPill() {
        val toggle = TextView(ctx).apply {
            text = tr("译")
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setPadding(dp(12f).toInt(), dp(8f).toInt(), dp(8f).toInt(), dp(8f).toInt())
            contentDescription = tr("暂停或继续屏幕翻译")
        }
        val close = TextView(ctx).apply {
            text = "×"
            setTextColor(0xFFDDDDDD.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            gravity = Gravity.CENTER
            setPadding(dp(8f).toInt(), dp(6f).toInt(), dp(12f).toInt(), dp(8f).toInt())
            contentDescription = tr("关闭屏幕翻译")
            setOnClickListener { onClose() }
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply { cornerRadius = dp(20f); setColor(0xCC1A73E8.toInt()) }.also { pillBg = it }
            addView(toggle); addView(close)
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.END or Gravity.TOP
            x = dp(6f).toInt()
            y = (ctx.resources.displayMetrics.heightPixels * 0.42f).toInt()
            title = "screen-translate-pill"
        }
        pillToggle = toggle
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        toggle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = p.x; startY = p.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt()
                    val dy = (e.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) > dp(6f) || kotlin.math.abs(dy) > dp(6f)) moved = true
                    if (moved) {
                        // 靠右摆放（gravity END）：x 是离右边的距离，往右拖要减
                        val dm = ctx.resources.displayMetrics
                        p.x = (startX - dx).coerceIn(0, (dm.widthPixels - row.width).coerceAtLeast(0))
                        p.y = (startY + dy).coerceIn(0, (dm.heightPixels - row.height).coerceAtLeast(0))
                        runCatching { wm.updateViewLayout(row, p) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onTogglePause()
                    true
                }
                else -> false
            }
        }
        runCatching { wm.addView(row, p) }.onSuccess { pill = row }
    }

    /** 暂停 / 继续时胶囊换样子：暂停变灰 */
    fun setPaused(on: Boolean) {
        paused = on
        pillBg?.setColor(if (on) 0xCC5F6368.toInt() else 0xCC1A73E8.toInt())
        pillToggle?.alpha = if (on) 0.7f else 1f
        layer?.invalidate()
    }

    fun hide() {
        layer?.let { runCatching { wm.removeView(it) } }
        pill?.let { runCatching { wm.removeView(it) } }
        layer = null; pill = null; drawn = emptyList(); pillBg = null; pillToggle = null; paused = false
    }

    /** 收起译文（切到本 App、锁屏、换到不用翻的界面）但胶囊留着 */
    fun clear() = render(emptyList())

    /** 按屏幕坐标画这些块（原文位置, 译文） */
    fun render(blocks: List<Pair<Box, String>>) {
        val l = layer ?: return
        l.blocks = blocks
        drawn = blocks
        l.invalidate()
    }

    private inner class Layer(c: Context) : View(c) {
        var blocks: List<Pair<Box, String>> = emptyList()
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF7FFFFFF.toInt() }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A73E8.toInt() }
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF202124.toInt() }
        private val loc = IntArray(2)
        private val minPx = dp(9f)
        private val maxPx = dp(22f)
        private val tinyPx = dp(7f)

        override fun onDraw(canvas: Canvas) {
            if (paused) return
            // 原文位置是屏幕坐标；本层若没从屏幕左上角开始（个别机型状态栏），减掉自己的偏移
            getLocationOnScreen(loc)
            val r = dp(4f)
            // 译文互不覆盖：每块最多撑到下面 / 右边那块原文的边上，放不下就缩字、再放不下就少行加省略号
            val room = ScreenItems.room(blocks.map { it.first }, Box(loc[0], loc[1], loc[0] + width, loc[1] + height))
            for ((idx, pair) in blocks.withIndex()) {
                val (box, s) = pair
                val (maxR, maxB) = room[idx]
                val w = box.w.coerceAtLeast(dp(24f).toInt()).coerceAtMost((maxR - box.l).coerceAtLeast(box.w))
                val hMax = (maxB - box.t).coerceAtLeast(box.h).toFloat()
                var size = ScreenItems.fitSize(box, maxPx, minPx, 1.15f) { px -> text.textSize = px; layoutFor(s, w).lineCount }
                text.textSize = size
                var lay = layoutFor(s, w)
                // 撑高会碰到下面的块：再缩到 7dp 试试
                while (lay.height > hMax && size > tinyPx) { size -= 1f; text.textSize = size; lay = layoutFor(s, w) }
                if (lay.height > hMax) {
                    val lineH = lay.height.toFloat() / lay.lineCount.coerceAtLeast(1)
                    lay = layoutFor(s, w, (hMax / lineH).toInt().coerceAtLeast(1))
                }
                val h = minOf(maxOf(box.h.toFloat(), lay.height.toFloat()), hMax)
                val left = (box.l - loc[0]).toFloat()
                val top = (box.t - loc[1]).toFloat()
                canvas.drawRoundRect(RectF(left, top, left + w, top + h), r, r, bg)
                canvas.drawRect(left, top, left + dp(2f), top + h, edge)
                canvas.save()
                canvas.clipRect(left, top, left + w, top + h)
                canvas.translate(left + dp(3f), top + (h - lay.height) / 2f)
                lay.draw(canvas)
                canvas.restore()
            }
        }

        private fun layoutFor(s: String, w: Int, maxLines: Int = 6): StaticLayout {
            val width = (w - dp(4f).toInt()).coerceAtLeast(8)
            return StaticLayout.Builder.obtain(s, 0, s.length, text, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.0f)
                .setIncludePad(false)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        }
    }
}
