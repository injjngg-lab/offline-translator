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
}
