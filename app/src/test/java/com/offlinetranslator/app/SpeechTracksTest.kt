package com.offlinetranslator.app

import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.audio.AutoGain
import com.offlinetranslator.app.audio.SpeechTracks
import com.offlinetranslator.app.cut.TenVad
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 对话按停顿切段的说话检测（D-003D）：和 Python 对照 app_chain.ten_tracks + SpeechGate 切在同样的地方（合成的“人声”，数字由它算出） */
class SpeechTracksTest {
    private val weights = listOf("src/main/assets/cut/ten-vad.bin", "app/src/main/assets/cut/ten-vad.bin").map(::File).first { it.exists() }.readBytes()

    /** 出声、停、出声……（秒，正 = 出声，负 = 停） */
    private fun voice(vararg parts: Double): FloatArray {
        val formants = listOf(600.0 to 150.0, 1200.0 to 200.0, 2500.0 to 300.0)
        val gains = (1..24).map { h -> formants.sumOf { (c, w) -> exp(-((130.0 * h - c) / w).let { it * it }) } + 0.05 }
        val out = ArrayList<Float>()
        for (sec in parts) {
            var phase = 0.0
            for (i in 0 until (abs(sec) * 16000).toInt()) {
                val t = i / 16000.0
                phase += 2 * PI * (130 + 20 * sin(2 * PI * 1.5 * t)) / 16000
                val y = if (sec < 0) 0.0 else gains.withIndex().sumOf { (k, g) -> g * sin((k + 1) * phase) } * (0.6 + 0.4 * sin(2 * PI * 4 * t)) * 0.05
                out += y.toFloat()
            }
        }
        return out.toFloatArray()
    }

    private val speech = voice(-0.6, 1.2, -0.55, 1.0, -1.0, 0.8, -0.3, 0.9, -0.2)

    /** 每次喂 [step] 个采样，返回两路切出来的 (起点, 终点) */
    private fun run(t: SpeechTracks, x: FloatArray, quiet: Boolean, step: Int): Pair<List<SpeechTracks.Cut>, List<SpeechTracks.Cut>> {
        val a = ArrayList<SpeechTracks.Cut>(); val b = ArrayList<SpeechTracks.Cut>()
        for (i in x.indices step step) {
            val n = minOf(step, x.size - i)
            t.push(x.copyOfRange(i, i + n), n, quiet)
            while (true) a += t.main.next() ?: break
            while (true) b += t.early!!.next() ?: break
        }
        t.finish()
        while (true) a += t.main.next() ?: break
        return a to b
    }

    private fun same(expected: List<Pair<Int, Int>>, got: List<SpeechTracks.Cut>) {
        assertEquals(expected.size, got.size)
        for ((e, g) in expected.zip(got)) {
            // 浮点误差最多差一窗
            assertEquals(e.first.toDouble(), g.start.toDouble(), 512.0)
            assertEquals(e.second.toDouble(), (g.start + g.samples.size).toDouble(), 512.0)
        }
    }

    @Test
    fun cutsWhereThePythonMirrorDoes() {
        val t = SpeechTracks(TenVad.read(weights), 0.6f, 0.4f)
        val (main, early) = run(t, speech, quiet = false, step = 512)
        same(listOf(8800 to 58240, 69216 to 104448), main)
        same(listOf(8800 to 33664, 39520 to 58240), early)
        // 停顿时提前切的和正式切的收在同一个采样上，提前识别的结果才用得上
        assertEquals(main[0].start + main[0].samples.size, early[1].start + early[1].samples.size)
        // 交出的就是原来的录音
        val c = main[0]
        for (i in c.samples.indices step 997) assertEquals(speech[c.start.toInt() + i], c.samples[i], 0f)
        // 很小声（正在放大）那档；换一轮从头数，一次给的采样不是整窗也一样
        t.reset()
        same(listOf(8800 to 58240, 68704 to 104448), run(t, speech, quiet = true, step = 300).first)
    }

    @Test
    fun sideTalkIsNotTheSpeaker() {
        // 说完以后旁边有人低 14 dB 含糊地接话：不当成对方在说（没有这道要求时会多切出 89184～103040）；一样响就照常切
        val said = voice(-0.6, 1.2, -0.55, 1.0, -1.0)
        val next = voice(0.8, -0.3, 0.9, -1.0)
        fun cuts(gain: Float) = run(SpeechTracks(TenVad.read(weights), 0.6f, 0.4f), said + FloatArray(next.size) { next[it] * gain }, quiet = false, step = 512).first
        same(listOf(8800 to 58240), cuts(0.1995f))
        assertEquals(2, cuts(1f).size)
    }

    @Test
    fun earlyTrackHearsQuietSpeechToo() {
        // 底噪跟着人声一起放大、说话检测拿不太准：以前提前那路要过 0.5，三句一句都没切出来，提前识别白等（D-020D）
        val v = voice(-0.6, 1.2, -1.0, 0.9, -1.0, 1.1, -1.0)
        for (k in listOf(0.03, 0.04, 0.06)) {
            val r = java.util.Random(5)
            val x = FloatArray(v.size) { v[it] + (r.nextGaussian() * k).toFloat() }
            val early = run(SpeechTracks(TenVad.read(weights), 0.6f, 0.4f), x, quiet = true, step = 512).second
            assertEquals(3, early.size)
            // 三句各在说完后不久收住（说完在 28800、59200、92800）
            for ((end, c) in listOf(28800, 59200, 92800).zip(early)) assertTrue((c.start + c.samples.size - end) in 0..14400)
        }
    }

    @Test
    fun quietRoomNoiseIsNotSpeech() {
        val r = java.util.Random(1)
        val x = FloatArray(16000 * 60) { (r.nextGaussian() * 0.02 * minOf(1.0, it / 80000.0)).toFloat() }   // 自动放大是慢慢升上去的
        val (main, early) = run(SpeechTracks(TenVad.read(weights), 0.6f, 0.4f), x, quiet = true, step = 512)
        assertTrue(main.isEmpty() && early.isEmpty())
    }

    @Test
    fun openingIsLevelledOnceForBothTracks() {
        // 交出一段前先把开头换成补响的那份；提前那路刚交过同一段时正式那路不再换，两份录音才逐个采样一样
        var asked = 0
        val t = SpeechTracks(TenVad.read(weights), 0.6f, 0.4f, { asked++; FloatArray(16000) { 0.01f * asked } })
        val (main, early) = run(t, speech, quiet = false, step = 512)
        assertEquals(early.size + 1, asked)   // 提前那路两段各一次，正式那路第一段沿用，最后没停够的那段一次
        assertEquals(0.02f, main[0].samples[0], 0f)
        val at = (early[1].start - main[0].start).toInt()
        for (i in early[1].samples.indices step 97) assertEquals(early[1].samples[i], main[0].samples[at + i], 0f)
        assertEquals(speech[main[0].start.toInt() + 20000], main[0].samples[20000], 0f)
    }

    /** 刚开麦、录音极小（话筒底噪约 −66 dBFS）时像收音循环那样喂；[settle] = 满 1 秒放大一步到位、从头补听 */
    private fun open(x: FloatArray, settle: Boolean): List<SpeechTracks.Cut> {
        val g = AutoGain(keepHead = true).also { it.reset() }
        val t = SpeechTracks(TenVad.read(weights), 0.6f, 0.4f, g::head)
        fun quiet() = g.boost >= AudioCapture.QUIET_GAIN
        val out = ArrayList<SpeechTracks.Cut>()
        for (i in 0..x.size - 512 step 512) {
            val w = x.copyOfRange(i, i + 512).also { g.push(it) }
            val again = if (settle) g.settle() else null
            if (again != null) t.restart(again, quiet(), g.capped) else t.push(w, 512, quiet(), g.capped)
            while (true) out += t.main.next() ?: break
        }
        if (settle) g.settle(last = true)?.let { t.restart(it, quiet(), g.capped) }
        t.finish()
        while (true) out += t.main.next() ?: break
        return out
    }

    private fun faint(vararg parts: Double, gain: Float = 0.03f): FloatArray {
        val r = java.util.Random(3)
        return voice(*parts).let { v -> FloatArray(v.size) { v[it] * gain + (r.nextGaussian() * 0.0005).toFloat() } }
    }

    @Test
    fun aShortFaintSentenceRightAfterOpeningIsHeard() {
        val got = open(faint(-0.3, 1.1, -0.9), settle = true)
        assertEquals(1, got.size)
        assertTrue(got[0].start < 9600 && got[0].start + got[0].samples.size > 16000)
        // 按一下说半秒就松手
        assertEquals(1, open(faint(-0.2, 0.6), settle = true).size)
    }

    @Test
    fun amplifiedNoiseRightAfterOpeningIsNotSpeech() {
        for (sec in listOf(0.5, 0.9, 3.0, 8.0)) for (k in listOf(0f, 0.0001f)) assertEquals(0, open(faint(-sec, gain = k), settle = true).size)
    }
}
