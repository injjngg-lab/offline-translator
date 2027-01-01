package com.offlinetranslator.app

import com.offlinetranslator.app.asr.AudioGate
import com.offlinetranslator.app.asr.AudioSnr
import com.offlinetranslator.app.asr.EnglishAsrFixer
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.asr.ZhPunct
import com.offlinetranslator.app.asr.ZhRescue
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.SpeechHold
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 整链路测试（tests/speech_e2e）用 Python 对照实现 app_chain.py 模拟 App 的识别后处理、自动模式语种判断和分段拼接。
 * 这里用 App 的实现逐条核对 asr_post_expected.json（gen_asr_post_expected.py 生成），保证测出来的就是 App 的行为。
 */
class AsrPostMirrorTest {
    private val root by lazy { JSONObject(javaClass.classLoader!!.getResource("asr_post_expected.json")!!.readText()) }
    private fun lang(s: String) = Lang.fromCode(s)!!
    private fun langOrNull(o: JSONObject, k: String) = if (o.isNull(k)) null else Lang.fromCode(o.getString(k))

    private fun check(name: String, block: (JSONObject) -> Pair<Any?, Any?>) {
        val arr = root.getJSONArray(name)
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val (want, got) = block(c)
            if (want != got) bad += "$c\n  实际 $got"
        }
        assertTrue("$name 与 app_chain.py 不一致（${bad.size}/${arr.length()} 处）：\n" + bad.take(15).joinToString("\n"), bad.isEmpty())
        assertTrue(arr.length() > 0)
    }

    @Test fun englishFix() = check("english_fix") { it.getString("out") to EnglishAsrFixer.fix(it.getString("text")) }

    @Test fun cleanup() = check("cleanup") { it.getString("out") to SpeechRecognizer.cleanup(it.getString("text"), lang(it.getString("lang"))) }

    @Test fun pickLang() = check("pick_lang") {
        it.getString("out") to SpeechRecognizer.pickLang(
            it.getString("code"), it.getString("text"), lang(it.getString("a")), lang(it.getString("b")), langOrNull(it, "last"),
        ).code
    }

    @Test fun pickLangWhisper() = check("pick_lang_whisper") {
        it.getString("out") to SpeechRecognizer.pickLangWhisper(
            it.getString("code"), lang(it.getString("a")), lang(it.getString("b")), langOrNull(it, "last"),
        ).code
    }

    @Test fun pickLangWhisperChecked() = check("pick_lang_whisper_checked") {
        val a = lang(it.getString("a"))
        val b = lang(it.getString("b"))
        assertEquals(it.toString(), it.getBoolean("need"), SpeechRecognizer.needsSenseVoiceCheck(it.getString("code"), a, b))
        it.getString("out") to SpeechRecognizer.pickLangWhisperChecked(
            it.getString("code"), it.getString("sv"), a, b, langOrNull(it, "last"),
        ).code
    }

    @Test fun pickLangAssisted() = check("pick_lang_assisted") {
        it.getString("out") to SpeechRecognizer.pickLangAssisted(
            it.getString("code"), it.getString("text"), it.getString("whisper"), lang(it.getString("a")), lang(it.getString("b")), langOrNull(it, "last"),
        ).code
    }

    @Test fun isUnclear() = check("is_unclear") { it.getBoolean("out") to SpeechRecognizer.isUnclear(it.getString("text")) }

    @Test fun join() = check("join") { it.getString("out") to SpeechHold.join(it.getString("a"), it.getString("b"), lang(it.getString("lang"))) }

    /** 和 gen_asr_post_expected.snr_sample 同一公式造的确定性信号（float32） */
    private fun snrSample(i: Int, seed: Int, amps: List<Int>, frame: Int = 400): Float {
        val v = ((i.toLong() * 7919 + seed.toLong() * 104729) % 2001 - 1000).toDouble()
        return (v * amps[(i / frame) % amps.size] / 1000.0 / 32768.0).toFloat()
    }

    @Test fun snr() {
        val arr = root.getJSONArray("snr")
        assertTrue(arr.length() > 0)
        for (k in 0 until arr.length()) {
            val o = arr.getJSONObject(k)
            val amps = o.getJSONArray("amps").let { a -> List(a.length()) { a.getInt(it) } }
            val x = FloatArray(o.getInt("n")) { snrSample(it, o.getInt("seed"), amps) }
            val got = AudioSnr.estimate(x)
            if (o.isNull("out")) assertEquals("第 $k 条", null, got)
            else assertEquals("第 $k 条", o.getDouble("out"), got!!, 0.011)
        }
    }

    @Test fun gate() {
        val arr = root.getJSONArray("gate")
        assertTrue(arr.length() > 0)
        for (k in 0 until arr.length()) {
            val o = arr.getJSONObject(k)
            val amps = o.getJSONArray("amps").let { a -> List(a.length()) { a.getInt(it) } }
            val x = FloatArray(o.getInt("n")) { snrSample(it, o.getInt("seed"), amps) }
            val got = AudioGate.bounds(x)
            if (o.isNull("out")) assertEquals("第 $k 条", null, got)
            else {
                val e = o.getJSONArray("out")
                assertEquals("第 $k 条", listOf(e.getInt(0), e.getInt(1)), got!!.toList())
            }
        }
    }

    @Test fun enFastRoute() {
        val arr = root.getJSONArray("en_fast_route")
        assertTrue(arr.length() > 0)
        for (k in 0 until arr.length()) {
            val o = arr.getJSONObject(k)
            val seq = o.getJSONArray("seq"); val want = o.getJSONArray("out")
            val r = com.offlinetranslator.app.model.ModelCatalog.EnFastRoute()
            for (i in 0 until seq.length()) {
                val p = seq.getJSONArray(i)
                val raw = if (p.isNull(0)) null else p.getDouble(0)
                val snr = if (p.isNull(2)) null else p.getDouble(2)
                assertEquals("第 $k 串第 $i 段", want.getBoolean(i), r.useFast(raw, p.getDouble(1), snr))
            }
        }
    }

    /** 小米普通话模型的结果加标点（D-035L）：用存下来的模型概率核对切词和断句规则 */
    @Test fun zhPunct() = check("zh_punct") { c ->
        val p = c.getJSONArray("probs")
        val probs = List(p.length()) { i -> p.getJSONArray(i).let { r -> FloatArray(r.length()) { r.getDouble(it).toFloat() } } }
        val want = c.getJSONArray("tokens").let { t -> List(t.length()) { t.getString(it) } }
        c.getString("out") to ZhPunct.segment(c.getString("text")) { got -> assertEquals(c.getString("text"), want, got); probs }
    }

    /** 小米普通话模型：小声段的放大倍数、只听出一两个字时要不要复核（D-035L） */
    @Test fun zhRescue() {
        val o = root.getJSONObject("zh_rescue")
        val g = o.getJSONArray("gain")
        for (k in 0 until g.length()) {
            val c = g.getJSONObject(k)
            val x = FloatArray(c.getInt("n")) { snrSample(it, c.getInt("seed"), listOf(c.getInt("amp"))) }
            assertEquals("第 $k 条", c.getDouble("out"), ZhRescue.gain(x).toDouble(), 0.001)
            val y = ZhRescue.boost(x)
            if (c.getDouble("out") == 1.0) assertTrue("不用放大时原样返回", y === x)
            else assertEquals(x[5] * c.getDouble("out"), y[5].toDouble(), 1e-4)
        }
        val p = o.getJSONArray("pieces")
        for (k in 0 until p.length()) {
            val c = p.getJSONObject(k)
            val amps = c.getJSONArray("amps").let { a -> List(a.length()) { a.getInt(it) } }
            val got = ZhRescue.pieces(FloatArray(c.getInt("n")) { snrSample(it, c.getInt("seed"), amps, c.getInt("frame")) })
            val want = c.getJSONArray("out").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { listOf(it.getInt(0), it.getInt(1)) } } }
            assertEquals("切开 第 $k 条", want, got.map { it.toList() })
            assertTrue("每块不能超过 19 秒", got.all { it[1] - it[0] <= ZhRescue.MAX_LEN })
        }
        val j = o.getJSONArray("join")
        for (k in 0 until j.length()) j.getJSONObject(k).let { c ->
            val a = c.getJSONArray("parts")
            assertEquals(c.getString("out"), ZhRescue.join(List(a.length()) { a.getString(it) }))
        }
        val d = o.getJSONArray("doubtful")
        for (k in 0 until d.length()) d.getJSONObject(k).let { assertEquals(it.getString("text"), it.getBoolean("out"), ZhRescue.doubtful(it.getString("text"))) }
    }

    @Test fun zhCase() = check("zh_case") { it.getString("out") to ZhPunct.fixCase(it.getString("text")) }

    @Test fun quietEnough() {
        val arr = root.getJSONArray("quiet_enough")
        assertTrue(arr.length() > 0)
        for (k in 0 until arr.length()) {
            val o = arr.getJSONObject(k)
            val raw = if (o.isNull("raw")) null else o.getDouble("raw")
            val snr = if (o.isNull("snr")) null else o.getDouble("snr")
            assertEquals("第 $k 条", o.getBoolean("out"),
                com.offlinetranslator.app.model.ModelCatalog.quietEnough(raw, o.getDouble("gain"), snr, o.getDouble("min")))
        }
    }

    @Test fun arabicScript() = check("arabic") { it.getBoolean("out") to SpeechRecognizer.hasArabicScript(it.getString("text")) }

    @Test
    fun trimmedSideTalkKeepsASoftEdge() {
        // 前面 1 秒旁人小声说话、再安静一会、主说话人 1 秒：旁人的切掉，挨着的 0.3 秒压低留着（D-018D）
        fun part(sec: Double, a: Float) = FloatArray((sec * 16000).toInt()) { if (it % 2 == 0) a else -a }
        val x = part(0.4, 0.00005f) + part(1.0, 0.004f) + part(1.0, 0.1f)
        val g = AudioGate.bounds(x)!!
        assertTrue(g[0] > 16000)
        assertEquals(g[1] - g[0], AudioGate.trim(x).size)
        val y = AudioGate.trim(x, soft = true)
        assertEquals(x.size - g[0] + AudioGate.EDGE, y.size)
        assertEquals(0.0004f, Math.abs(y[0]), 1e-6f)
        assertEquals(x[g[0]], y[AudioGate.EDGE], 0f)
        val quiet = part(0.5, 0.00005f) + part(1.0, 0.1f)
        assertTrue(AudioGate.trim(quiet, soft = true) === quiet)
    }
}
