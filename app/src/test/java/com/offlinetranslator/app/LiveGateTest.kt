package com.offlinetranslator.app

import com.offlinetranslator.app.ocr.LiveGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 实时取景翻译（E10）认字时机：晃动不认、停稳才认、同一画面不重复认、平移时译文跟着挪、换画面藏译文、发热拉长间隔 */
class LiveGateTest {
    private val W = LiveGate.W
    private val H = LiveGate.H

    /** 一张大“纹理”上开 64×48 的窗：(ox, oy) 是窗的位置，平移窗就是相机平移 */
    private val big = Random(7).let { r -> IntArray(200 * 200) { 40 + r.nextInt(180) } }
    private fun view(ox: Int, oy: Int, noise: Int = 0, seed: Int = 0): IntArray {
        val r = Random(seed)
        return IntArray(W * H) { k ->
            val x = k % W + ox
            val y = k / W + oy
            (big[y * 200 + x] + if (noise > 0) r.nextInt(-noise, noise + 1) else 0).coerceIn(0, 255)
        }
    }
    private fun other(seed: Int) = Random(seed).let { r -> IntArray(W * H) { 40 + r.nextInt(180) } }

    @Test fun alignFindsShift() {
        val (dx, dy, d) = LiveGate.align(view(50, 50), view(53, 48), 8)
        // 窗往右下挪 (3,-2)，画面内容就往左上挪：b[x] = a[x+3] → dx = -3
        assertEquals(-3, dx); assertEquals(2, dy); assertTrue(d < 0.5f)
    }

    /** 小数位平移（12-31）：画面挪了 2.5 个小图像素（两张错半格的插值图），算出来应在 2.5 附近，不是 2 或 3 */
    @Test fun refineFindsSubPixelShift() {
        // 平滑的纹理（字的笔画被小图平均后也是平滑的），b 是 a 往左挪 2.5 格
        fun smooth(x: Float, y: Float) = (128 + 60 * Math.sin(x / 5.0) + 50 * Math.cos(y / 4.0) + 20 * Math.sin((x + y) / 7.0)).toInt()
        val a = IntArray(W * H) { smooth((it % W).toFloat(), (it / W).toFloat()) }
        val b = IntArray(W * H) { smooth(it % W + 2.5f, (it / W).toFloat()) }
        val (dx, dy, _) = LiveGate.align(a, b, 8)
        val (fx, fy) = LiveGate.refine(a, b, dx, dy)
        assertTrue("fx=$fx", kotlin.math.abs(fx - (-2.5f)) < 0.3f)
        assertTrue("fy=$fy", kotlin.math.abs(fy) < 0.3f)
    }

    /** 偶尔一帧对不上（反光、手指晃过）不马上藏译文；连着两次才藏 */
    @Test fun oneOddFrameDoesNotHideOverlay() {
        val g = LiveGate(intervalMs = 100000, settleMs = 0, maxRepeat = 0)
        val base = view(50, 50)
        assertEquals(LiveGate.Action.PROCESS, g.decide(base, 0, false).action)
        // 一帧有一半变亮（反光），差得不多不少
        val glare = base.copyOf().also { for (k in it.indices) if (k % W < W / 2) it[k] = (it[k] + 60).coerceAtMost(255) }
        val (_, _, d) = LiveGate.align(base, glare, LiveGate.MAX_SHIFT)
        assertTrue("反光帧差 $d 应在 (STALE, 2×STALE] 之间", d > LiveGate.STALE_DIFF && d <= 2 * LiveGate.STALE_DIFF)
        assertTrue(g.decide(glare, 100, false).overlay)
        assertFalse(g.decide(glare, 200, false).overlay)
        assertTrue(g.decide(base, 300, false).overlay)
    }

    @Test fun waitsUntilSettledThenProcessesOnce() {
        val g = LiveGate(intervalMs = 1000, settleMs = 300, maxRepeat = 1)
        var t = 0L
        assertEquals(LiveGate.Action.SKIP, g.decide(view(50, 50), t, false).action)   // 刚开始还没停稳
        t += 100; assertEquals(LiveGate.Action.SKIP, g.decide(view(50, 50, 2, 1), t, false).action)
        t += 250; val d = g.decide(view(50, 50, 2, 2), t, false)
        assertEquals(LiveGate.Action.PROCESS, d.action)
        // 同一画面：间隔到了补认 1 次，之后一直不认（对着同一张菜单不耗电）
        var processed = 0
        repeat(60) { t += 100; if (g.decide(view(50, 50, 2, 10 + it), t, false).action == LiveGate.Action.PROCESS) processed++ }
        assertEquals(1, processed)
    }

    @Test fun movingNeverProcesses() {
        val g = LiveGate(intervalMs = 200, settleMs = 300)
        var t = 0L
        var ox = 20
        repeat(30) {
            t += 33; ox += 3   // 每帧挪 3 个小图像素：在晃
            assertTrue(g.decide(view(ox, 50), t, false).action != LiveGate.Action.PROCESS)
        }
    }

    @Test fun smallPanMovesOverlayLargeChangeHidesIt() {
        val g = LiveGate(intervalMs = 1000, settleMs = 0, maxRepeat = 0)
        assertEquals(LiveGate.Action.PROCESS, g.decide(view(50, 50), 0, false).action)
        // 慢慢挪 3 个像素：不重认，译文跟着挪 (-3, 0)
        var d = g.decide(view(51, 50), 100, false)
        d = g.decide(view(52, 50), 200, false)
        d = g.decide(view(53, 50), 300, false)
        assertEquals(-3, d.dx); assertTrue(d.overlay)
        // 换成别的东西：藏译文
        val e = g.decide(other(99), 400, true)
        assertFalse(e.overlay)
    }

    @Test fun busyAndIntervalAndHeat() {
        val g = LiveGate(intervalMs = 1000, settleMs = 0, maxRepeat = 0)
        assertEquals(LiveGate.Action.PROCESS, g.decide(other(1), 0, false).action)
        // 换了画面但还在忙：不认
        g.decide(other(2), 50, false)   // 换画面这一帧算晃
        assertEquals(LiveGate.Action.SKIP, g.decide(other(2), 1500, true).action)
        assertEquals(LiveGate.Action.PROCESS, g.decide(other(2), 1600, false).action)
        // 发热 ×4：间隔变 4 秒
        g.thermalFactor = 4
        g.decide(other(3), 1700, false)
        assertEquals(LiveGate.Action.SKIP, g.decide(other(3), 3000, false).action)
        assertEquals(LiveGate.Action.PROCESS, g.decide(other(3), 5700, false).action)
    }

    @Test fun thumbRotation() {
        // 4×2 的相机帧（行跨度 4），转 90 度后左上角应是原图左下角
        val w = 4; val h = 2
        val px = intArrayOf(10, 20, 30, 40, 50, 60, 70, 80)
        val t0 = LiveGate.thumbFromY({ px[it] }, w, h, w, 1, 0)
        assertEquals(10, t0[0])
        val t90 = LiveGate.thumbFromY({ px[it] }, w, h, w, 1, 90)
        assertEquals(50, t90[0])
        val t180 = LiveGate.thumbFromY({ px[it] }, w, h, w, 1, 180)
        assertEquals(80, t180[0])
    }
    /** 两页排版不同的“菜单”（细笔画的字）：换页后不能被当成同一画面（c5 量尺发现的问题） */
    @Test fun differentMenuPagesAreNotSame() {
        val w = 1280; val h = 960
        fun page(lines: List<Pair<Int, Int>>): IntArray {
            val px = IntArray(w * h) { 245 }
            // 每行字：高 40 像素，笔画是每 7 像素一条 2 像素宽的竖线
            for ((y0, len) in lines) for (y in y0 until y0 + 40) for (x in 90 until 90 + len) if (x % 7 < 2) px[y * w + x] = 20
            return LiveGate.thumbFromY({ px[it] }, w, h, w)
        }
        val a = page((0 until 7).map { 150 + 110 * it to 900 })
        val b = page((0 until 5).map { 210 + 140 * it to 600 + 70 * it })
        val (_, _, d) = LiveGate.align(a, b, LiveGate.MAX_SHIFT)
        assertTrue("两页菜单小图差 $d，应明显大于同一画面门槛", d > LiveGate.SAME_DIFF)
        val g = LiveGate(intervalMs = 1000, settleMs = 0, maxRepeat = 0)
        assertEquals(LiveGate.Action.PROCESS, g.decide(a, 0, false).action)
        g.decide(b, 100, false)
        assertEquals(LiveGate.Action.PROCESS, g.decide(b, 1200, false).action)
    }
    /** 翻到排版一样的下一页：中间手挡住/翻页出现过完全不同的画面，停稳后要重认 */
    @Test fun pageTurnWithSameLayoutReRecognizes() {
        val w = 1280; val h = 960
        val px = IntArray(w * h) { 245 }
        for (k in 0 until 7) for (y in 150 + 110 * k until 190 + 110 * k) for (x in 90 until 990) if (x % 7 < 2) px[y * w + x] = 20
        val page = LiveGate.thumbFromY({ px[it] }, w, h, w)
        val hand = IntArray(LiveGate.W * LiveGate.H) { if (it % LiveGate.W < 40) 90 else 200 }
        val g = LiveGate(intervalMs = 1000, settleMs = 300, maxRepeat = 0)
        g.decide(page, 0, false)
        assertEquals(LiveGate.Action.PROCESS, g.decide(page, 400, false).action)
        // 没翻页：一直对着同一页，不再认
        assertEquals(LiveGate.Action.SKIP, g.decide(page, 2000, false).action)
        // 翻页：手挡住一下，再回到（排版一样的）新一页
        g.decide(hand, 2100, false)
        g.decide(hand, 2200, false)
        g.decide(page, 2300, false)
        assertEquals(LiveGate.Action.SKIP, g.decide(page, 2400, false).action)  // 还没停稳
        assertEquals(LiveGate.Action.PROCESS, g.decide(page, 2700, false).action)
        // 认完以后又回到“同一画面不重认”
        assertEquals(LiveGate.Action.SKIP, g.decide(page, 4000, false).action)
    }
}
