package com.offlinetranslator.app

import com.offlinetranslator.app.audio.AutoGain
import com.offlinetranslator.app.audio.ClipGain
import com.offlinetranslator.app.audio.SampleHistory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 录音太小声时自动放大（D-026L；D-028L 一声响不打断；D-029L 只在人声频段量音量；D-031L 连着短响也不掉倍数）。
 * 例子和数字同 tests/speech_e2e/app_chain.py 的 AutoGain（Python 算出来的）
 */
class AutoGainTest {
    /** 一窗正弦波（默认 1000 Hz，在人声频段里），均方根 = a；每窗 32 个整周期，窗和窗接得上 */
    private fun win(a: Float, hz: Double = 1000.0) =
        FloatArray(512) { (a * Math.sqrt(2.0) * Math.sin(2 * Math.PI * hz * it / 16000)).toFloat() }

    private fun rms(x: FloatArray): Float {
        var s = 0.0
        for (v in x) s += v.toDouble() * v
        return Math.sqrt(s / x.size).toFloat()
    }

    @Test
    fun normalLevelIsLeftUntouched() {
        val g = AutoGain()
        repeat(100) {
            val x = win(0.1f)
            val before = x.copyOf()
            assertEquals(1f, g.push(x), 0f)
            assertTrue(before.contentEquals(x))
        }
    }

    @Test
    fun nearSilenceIsZeroedAndTheNextWordIsNotLost() {
        val g = AutoGain()
        repeat(60) { assertEquals(0f, win(0.00002f).also { g.push(it) }.maxOf { v -> Math.abs(v) }, 0f) }
        // 一开口就照常放大
        assertTrue(rms(win(0.001f).also { g.push(it) }) >= 0.001f)
        // 说话中间的短停顿（不到 0.3 秒）不动
        repeat(8) { assertTrue(rms(win(0.00002f).also { g.push(it) }) > 0f) }
        // 听到过声音以后门槛放宽：特别小声的话（约 −88 dBFS）一直说也不清掉，再小的才清
        repeat(60) { assertTrue(rms(win(0.00004f).also { g.push(it) }) > 0f) }
        repeat(20) { g.push(win(0.00002f)) }
        assertEquals(0f, rms(win(0.00002f).also { g.push(it) }), 0f)
    }

    @Test
    fun quietSpeechIsRaisedPausesAreNotAndLoudSoundIsLimited() {
        val g = AutoGain()
        val seq = List(35) { 0.003f } + List(10) { 0.0003f } + List(3) { 0.003f } + List(2) { 0.2f }
        val gains = ArrayList<Float>()
        val level = ArrayList<Float>()
        for (a in seq) {
            val x = win(a)
            gains += g.push(x)
            level += rms(x)
        }
        // 前 1 秒不动，之后每窗涨 6%
        assertEquals(1f, gains[29], 1e-6f)
        assertEquals(1.06f, gains[30], 1e-3f)
        assertEquals(1.33823f, gains[34], 2e-3f)
        assertEquals(0.003902f, level[34], 2e-5f)
        // 停顿：先留几窗（词尾），之后不放大
        assertEquals(1.41852f, gains[35], 2e-3f)
        assertEquals(1f, gains[41], 0f)
        assertEquals(0.0003f, level[42], 2e-6f)
        // 又开口：倍数一直记着（停顿里接着涨），马上用回，不用重新爬
        assertEquals(2.54035f, gains[45], 4e-3f)
        assertEquals(2.85434f, gains[47], 4e-3f)
        // 突然很响（本来就超过单窗上限 0.10）：这一窗不放大，整窗原样，不会前半截还按旧倍数放大
        assertEquals(1f, gains[48], 0f)
        assertEquals(0.2f, level[48], 1e-3f)
        assertEquals(0.2f, level[49], 1e-3f)
    }

    @Test
    fun openingWordsAreAsLoudAsTheRest() {
        // 开麦就小声说：倍数要约 3 秒才到位，送识别的那份从第一个字起就一样响（12-27 真机“八月初八”没出）
        val g = AutoGain(keepHead = true)
        g.reset()
        val h = SampleHistory(16000 * 28)
        val live = ArrayList<Float>()
        repeat(100) { val x = win(if (it < 3) 0.0003f else 0.003f); g.push(x); h.feed(x); live += rms(x) }
        assertTrue(live[5] < 0.004f && live[95] > 0.048f)
        h.rewriteHead(g.head()!!)
        for (k in 3 until 100) assertEquals(0.05f, rms(h.slice(k * 512L, k * 512L + 512)!!), 1e-3f)
        // 满 5 秒后只能再取一次
        repeat(100) { g.push(win(0.003f)) }
        assertEquals(160 * 512, g.head()!!.size)
        assertEquals(null, g.head())
        // 正常音量、暂停过收音：不用补
        g.reset()
        repeat(60) { g.push(win(0.1f)) }
        assertEquals(null, g.head())
        g.reset()
        repeat(60) { g.push(win(if (it < 3) 0.0003f else 0.003f)) }
        g.dropHead()
        assertEquals(null, g.head())
    }

    @Test
    fun repeatedShortBangsDoNotLowerTheBoost() {
        // D-031L：现场每隔两秒一声 0.2 秒的短响（比人声响 6 倍多）。原来只去掉最响的 5%，8 秒里来三声倍数就按响声降下来，
        // 话整句整句认不出（真机后半场漏听）；现在去掉最响的八分之一，倍数不掉，短响只压到 0.10
        val g = AutoGain()
        val gains = ArrayList<Float>()
        val level = ArrayList<Float>()
        var lowest = Float.MAX_VALUE
        for (i in 0 until 500) {
            val x = win(if (i % 60 < 6) 0.02f else if (i % 20 < 16) 0.003f else 0.0004f)
            gains += g.push(x)
            level += rms(x)
            if (i >= 300) lowest = minOf(lowest, g.boost)
        }
        assertEquals(15.5871f, lowest, 0.04f)
        assertEquals(5f, gains[360], 0.01f)
        assertEquals(0.1f, level[360], 1e-3f)
        assertEquals(0.1f, level[361], 1e-3f)
        assertEquals(15.5871f, gains[367], 0.04f)
        assertEquals(0.04676f, level[367], 3e-4f)
    }

    @Test
    fun veryQuietSpeechGetsAboutTenTimes() {
        // 真机那种：人声约 −50 dBFS（最响的窗 0.006），底噪 −65 dBFS（0.00056）：放大约 8 倍，底噪放大后不超过 −45 dBFS
        val g = AutoGain()
        var gain = 1f
        repeat(400) { i -> gain = g.push(win(if (i % 20 < 14) 0.006f else 0.00056f)) }
        val speech = win(0.006f)
        gain = g.push(speech)
        assertEquals(8.3824f, gain, 0.02f)
        // 放大前人声频段信噪比：0.006 对 0.00056 ≈ 20.6 dB（D-032L）
        assertEquals(20.6f, g.snrDb, 0.2f)
        assertEquals(0.0503f, rms(speech), 3e-4f)
    }

    @Test
    fun oneLoudClickDoesNotMuteTheNextEightSeconds() {
        // D-028L：真机上一声 32 毫秒的响让放大停了 8 秒，那 8 秒的话整段漏掉
        val g = AutoGain()
        val gains = ArrayList<Float>()
        val level = ArrayList<Float>()
        for (i in 0 until 300) {
            val x = win(if (i == 200 || i == 201) 0.5f else if (i % 20 < 16) 0.004f else 0.0005f)
            gains += g.push(x)
            level += rms(x)
        }
        assertEquals(12.5736f, gains[199], 0.03f)
        assertEquals(1f, gains[200], 0f)
        assertEquals(0.5f, level[201], 1e-3f)
        // 响声一过马上回到原来的倍数
        assertEquals(12.5736f, gains[202], 0.03f)
        assertEquals(0.05029f, level[203], 3e-4f)
        assertEquals(12.5736f, gains[220], 0.03f)
    }

    @Test
    fun lowRumbleDoesNotStopTheBoostAndZerosAreIgnored() {
        // D-029L：低频杂音比人声响 5 倍，人声照样放大（音量只在人声频段量）
        val g = AutoGain()
        var gain = 1f
        repeat(300) { i ->
            val x = win(0.02f, 62.5)
            val v = win(if (i % 20 < 16) 0.004f else 0.0004f)
            for (k in x.indices) x[k] += v[k]
            gain = g.push(x)
        }
        // 记着的倍数 11.55（D-032L 底噪上限放宽后）；这一窗连低频杂音一起放大后会超过单窗上限 0.10（D-031L），实际用 5.0
        assertEquals(5.0f, gain, 0.05f)
        assertEquals(11.55f, g.boost, 0.08f)
        // 全是 0 的窗不算数：算进去“底噪”就成了 0，底噪上限不起作用，倍数会一路涨上去（这里应停在 3.70）
        val z = AutoGain()
        assertEquals(1f, z.push(FloatArray(512)), 0f)
        repeat(60) { z.push(win(0.003f)) }
        assertEquals(3.699f, z.boost, 0.02f)
    }

    @Test
    fun extremelyQuietSpeechGoesUpToThirtyTwoTimes() {
        // D-032L：比真机那次再小 6 dB 以上（最响的窗 0.0012，约 −58 dBFS；底噪 0.0003）：放大到上限 32 倍（原来 16 倍，说话检测认不出）
        val g = AutoGain()
        repeat(400) { i -> g.push(win(if (i % 20 < 14) 0.0012f else 0.0003f)) }
        val speech = win(0.0012f)
        assertEquals(32f, g.push(speech), 0.05f)
        assertEquals(0.0384f, rms(speech), 3e-4f)
    }

    @Test
    fun firstSecondIsHeardAgainAtFullGain() {
        // 满 1 秒那一刻倍数一步到位，头 1 秒一样大地放大后交回来（D-017D）；只有这一次
        val g = AutoGain(keepHead = true).also { it.reset() }
        repeat(8) { g.push(win(0.0005f)); assertEquals(null, g.settle()) }
        repeat(22) { g.push(win(0.005f)); assertEquals(null, g.settle()) }
        g.push(win(0.005f))
        assertTrue(g.boost < 1.1f)
        val head = g.settle()!!
        assertEquals(31 * 512, head.size)
        assertEquals(10f, g.boost, 0.3f)
        assertEquals(0.05f, rms(head.copyOfRange(20 * 512, 21 * 512)), 0.002f)
        assertEquals(0.005f, rms(head.copyOfRange(0, 512)), 0.0005f)
        // 接着的一窗不用再爬
        assertEquals(0.05f, rms(win(0.005f).also { g.push(it) }), 0.002f)
        assertEquals(null, g.settle())
        assertEquals(null, g.settle(last = true))
        // 开麦先静了一会、接着正常音量说话：不用放大了，开头换回原声
        repeat(40) { g.push(win(0.1f)) }
        assertEquals(1f, g.boost, 0f)
        assertEquals(0.005f, rms(g.head()!!.copyOfRange(20 * 512, 21 * 512)), 0.0001f)
        // 不到 1 秒就停：停的时候补；太短量不出、正常音量不用
        g.reset()
        repeat(7) { g.push(win(0.005f)) }
        assertEquals(null, g.settle(last = true))
        g.push(win(0.005f))
        assertEquals(8 * 512, g.settle(last = true)!!.size)
        g.reset()
        repeat(31) { g.push(win(0.1f)) }
        assertEquals(null, g.settle())
        assertEquals(1f, g.boost, 0f)
    }

    @Test
    fun aLoudPieceGoesBackToTheRawSound() {
        // 静了几秒倍数爬高后正常音量开口：送识别的换回原声；本来就小声的照旧用放大过的（D-018D）
        fun cat(n: Int, a: Float) = FloatArray(n * 512).also { x -> repeat(n) { k -> win(a).copyInto(x, k * 512) } }
        val loud = cat(20, 0.0005f) + cat(40, 0.06f)
        assertEquals(1f, ClipGain.loud(loud)!!, 0f)
        assertEquals(50f / 35f, ClipGain.loud(cat(40, 0.035f))!!, 0.02f)
        assertEquals(null, ClipGain.loud(cat(40, 0.01f)))
        assertTrue(loud === ClipGain.scaled(loud, 1f))
        assertEquals(0.05f, rms(ClipGain.scaled(cat(4, 0.035f), 50f / 35f)), 0.001f)
    }
}
