package com.offlinetranslator.app

import com.offlinetranslator.app.cut.CutPace
import com.offlinetranslator.app.cut.CutRule
import com.offlinetranslator.app.cut.Heard
import com.offlinetranslator.app.cut.PauseScorer
import com.offlinetranslator.app.cut.Quiet
import com.offlinetranslator.app.cut.SentenceEnd
import com.offlinetranslator.app.cut.SmartCut
import com.offlinetranslator.app.cut.TenVad
import com.offlinetranslator.app.cut.TurnSense
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 按意思切段（D-001D）：app/.../cut/ 和 Python 对照 tests/speech_e2e/smart_cut.py 一致
 * （smart_cut_expected.json 由 gen_smart_cut_expected.py 生成，台词自编、声音按公式合成），外加几条看得懂的行为。
 */
class SmartCutMirrorTest {
    private val root by lazy { JSONObject(javaClass.classLoader!!.getResource("smart_cut_expected.json")!!.readText()) }
    private val rules = HashMap<String, CutRule>()
    private fun asset(name: String) = listOf("src/main/assets/cut/$name", "app/src/main/assets/cut/$name").map { File(it) }.first { it.exists() }
    private fun rule(lang: String) = rules.getOrPut(lang) { CutRule.of(lang, SentenceEnd.read(asset("end-$lang.bin").readBytes()))!! }
    private fun scorer(lang: String) = PauseScorer(rule(lang), if (lang == "en") PauseScorer.Trees.read(asset("pause-en.txt").readText()) else null)
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray.strings() = (0 until length()).map { getString(it) }
    private fun JSONArray.floats() = FloatArray(length()) { getDouble(it).toFloat() }

    /** 和 gen_smart_cut_expected.py 的 tone 同一条公式 */
    private fun tone(n: Int, seed: Int) = FloatArray(n) { i ->
        val t = i / 16000.0
        val ph = 2 * PI * (140 * t + 6 * sin(2 * PI * (0.3 + 0.05 * seed) * t))
        val env = max(0.0, sin(2 * PI * 0.45 * t + seed)).pow(0.5)
        (0.08 * env * (1..8).sumOf { sin(it * ph) / it } + 0.004 * ((i.toLong() * i % 1009) / 1009.0 - 0.5)).toFloat()
    }

    private fun heard(c: JSONObject, from: Int, to: Int): Heard {
        val times = c.getJSONArray("times")
        val tokens = c.getJSONArray("tokens").strings()
        val k = tokens.indices.filter { times.getDouble(it) * 16000 >= from && times.getDouble(it) * 16000 < to }
        return Heard.of(k.joinToString("") { tokens[it] }.replace("▁", " ").trim(), k.map { tokens[it] }.toTypedArray(),
            FloatArray(k.size) { (times.getDouble(k[it]) - from / 16000.0).toFloat() }, from / 16000.0, c.getString("lang") == "zh")
    }

    /** “说完没有”的声音特征和 Python 对照一致（后者和训练用的 kaldi 算法核对过，差 0.0007 以内） */
    @Test
    fun turnFeaturesMatchPython() {
        val front = TurnSense.Front.read(asset("turn-mvn.bin").readBytes())
        for (c in root.getJSONArray("turn").objects()) {
            val f = front.features(tone(c.getInt("samples"), c.getInt("seed")))!!
            assertEquals(c.getInt("frames") * TurnSense.DIM, f.size)
            val v = c.getJSONArray("v")
            for (i in 0 until v.length()) assertEquals("第 $i 个", v.getDouble(i), f[i * c.getInt("every")].toDouble(), 0.01)
        }
        assertEquals("太短", null, front.features(FloatArray(300)))
    }

    /** 停顿处只听声音：没有文字也能定等多久，说完了马上切、没说完多等 */
    @Test
    fun turnScoreDecidesTheWait() {
        fun waited(z: Float): Double {
            var at = 0.0
            var now = 0.0
            lateinit var c: SmartCut
            c = SmartCut(rule("zh"), { a -> if (a.kind == SmartCut.Kind.PAUSE) c.reply(a, Heard.byTurn(z)) }, { _, _, _, _ -> at = now },
                { lo, hi, _ -> (lo + hi) / 2 }, { _, _, _ -> error("有声音打分就不该再看文字") })
            for (i in 0 until 140) { now = (i + 1) * SmartCut.FRAME; if (at == 0.0) c.window(if (i < 60) 0.9f else 0.1f) }
            return at - 60 * SmartCut.FRAME
        }
        assertEquals(SmartCut.WAIT_FAST, waited(0.8f), 0.05)
        assertEquals(SmartCut.WAIT_MID, waited(0f), 0.05)
        assertEquals(SmartCut.WAIT_SLOW, waited(-0.5f), 0.05)
    }

    /** 声音说没说完时再看文字：文字像说完了就按中等停顿切；停得太短、文字也没说完就不切；文字回来晚了补切 */
    @Test
    fun textHasASayWhenTheSoundSaysOpen() {
        fun cutAt(gap: Double, chance: Double, delay: Double): Pair<Double, String>? {
            var got: Pair<Double, String>? = null
            var now = 0.0
            var said = 0
            val texts = ArrayList<Pair<Double, SmartCut.Ask>>()
            lateinit var c: SmartCut
            c = SmartCut(rule("zh"), { a ->
                if (a.kind == SmartCut.Kind.PAUSE) c.reply(a, Heard.byTurn(-0.5f))
                if (a.kind == SmartCut.Kind.TEXT) { said++; texts.add(now + delay to a) }
            }, { _, to, _, w -> if (got == null) got = to to w }, { lo, hi, _ -> (lo + hi) / 2 }, { _, _, _ -> chance })
            for (i in 0 until 100) {
                now = (i + 1) * SmartCut.FRAME
                texts.filter { it.first <= now }.forEach { texts.remove(it); if (!c.stale(it.second)) c.reply(it.second, Heard("好了。", emptyList(), null)) }
                c.window(if (now < 2 || now > 2 + gap) 0.9f else 0.1f)
            }
            assertEquals("停得够久才认一次", 1, said)
            return got
        }
        assertEquals("pause-mid", cutAt(0.8, 0.5, 0.1)?.second)
        assertEquals("pause-back", cutAt(0.7, 0.5, 0.6)?.second)
        assertEquals(2.1, cutAt(0.7, 0.5, 0.6)!!.first, 0.05)
        assertEquals("文字也没说完", null, cutAt(0.8, 0.2, 0.1))
        assertEquals("停得太短", null, cutAt(0.45, 0.5, 0.6))
    }

    /** 中文回头切：单独听左半句，句尾的字和草稿对不上（漏字、听错）就先不切 */
    @Test
    fun zhSentenceCutNeedsTheSameEnding() {
        fun sentences(garble: Boolean): Int {
            var n = 0
            for (c in root.getJSONArray("cuts").objects().filter { it.getString("lang") == "zh" }) {
                val probs = c.getJSONArray("probs").floats()
                val todo = ArrayDeque<SmartCut.Ask>()
                val s = SmartCut(rule("zh"), { todo.addLast(it) }, { _, _, _, w -> if (w == "sentence") n++ }, { lo, hi, _ -> (lo + hi) / 2 }, { _, _, _ -> 0.5 })
                for (p in probs) {
                    s.window(p)
                    while (todo.isNotEmpty()) todo.removeFirst().let {
                        val h = heard(c, (it.from * 16000).toInt(), (it.to * 16000).toInt())
                        s.reply(it, if (garble && it.kind == SmartCut.Kind.CHECK) Heard(h.text + "好", h.words, h.lastSound) else h)
                    }
                }
            }
            return n
        }
        assertTrue("对得上照切", sentences(false) > 0)
        assertEquals("对不上不切", 0, sentences(true))
    }

    /** 切口补字：带着前一段一起听漏了开头几个字，单独再听一遍补回来（12-27 真机中文包） */
    @Test
    fun refillMatchesPython() {
        for (c in root.getJSONArray("refill").objects())
            assertEquals(c.toString(), c.getString("out"), Heard.refill(c.getString("kept"), c.getString("alone"), c.getString("prev")))
        for (c in root.getJSONArray("suspect").objects())
            assertEquals(c.toString(), c.getBoolean("out"),
                Heard.suspect(c.getJSONArray("tokens").strings().toTypedArray(), c.getJSONArray("times").floats(), c.getDouble("lo"), c.getDouble("hi")))
        assertEquals("快走别动", Heard.refill("", "快走别动", "他来了"))
        assertEquals("到底干什么呀", Heard.refill("底干什么呀", "到你干什么呀", "你别管我"))
        assertEquals("后成绩又不好", Heard.refill("后成绩又不好", "然后成绩又不好", "才能坐前面嘛然"))   // 切口上的“然”前一段有了，不重复
        assertEquals("肚子打了你的吃了干什么", Heard.refill("你的吃了干什么", "肚子打了你的吃了干什么", "快一好是什么呀"))
    }

    @Test
    fun cutsMatchPython() = cutsMatch("cuts", CutPace())

    /** 实时字幕切得快一些（D-006D） */
    @Test
    fun captionCutsMatchPython() = cutsMatch("caption", CutPace.CAPTION)

    private fun cutsMatch(key: String, pace: CutPace) {
        for (c in root.getJSONArray("cuts").objects()) {
            val probs = c.getJSONArray("probs").floats()
            val x = tone(probs.size * SmartCut.WINDOW, c.getInt("seed"))
            val scorer = scorer(c.getString("lang"))
            val todo = ArrayDeque<SmartCut.Ask>()
            val got = ArrayList<Triple<Double, Double, String>>()
            val s = SmartCut(rule(c.getString("lang")), { todo.addLast(it) }, { f, t, _, w -> got.add(Triple(f, t, w)) }, { lo, hi, w -> Quiet.at(x, lo, hi, w) },
                { h, o, e -> scorer.score(h, o, e) { x.copyOfRange(max(0, ((e - 4) * 16000).toInt()), min(x.size, (e * 16000).toInt())) } }, pace = pace)
            for (p in probs) {
                s.window(p)
                while (todo.isNotEmpty()) todo.removeFirst().let {
                    // 和手机上一样：识别线程先算好费时的，收音线程再用
                    val h = heard(c, (it.from * 16000).toInt(), (it.to * 16000).toInt())
                    s.prepare(it, h)
                    if (it.kind == SmartCut.Kind.PAUSE) scorer.prepare(h) { x.copyOfRange((maxOf(it.from, it.end - 4) * 16000).toInt(), (it.end * 16000).toInt()) }
                    if (it.kind == SmartCut.Kind.PAUSE && c.getString("lang") == "en" && h.text.isNotBlank()) assertTrue(h.prosody != null)
                    s.reply(it, h)
                }
            }
            s.finish()
            val want = c.getJSONArray(key).objects()
            assertEquals("${c.getString("lang")} ${c.getInt("seed")}：$got", want.map { it.getString("why") }, got.map { it.third })
            want.forEachIndexed { i, w ->
                assertEquals(w.getDouble("from"), got[i].first, 0.002)
                assertEquals(w.getDouble("to"), got[i].second, 0.002)
            }
        }
    }

    /** 连续对话（D-004D）：中英轮流说，边听边认语种，两人隔得再近也在换语言处切开，和 Python 对照切在同样的地方 */
    @Test
    fun twoLanguagesMatchPython() {
        for (c in root.getJSONArray("two").objects()) {
            val probs = c.getJSONArray("probs").floats()
            val x = tone(probs.size * SmartCut.WINDOW, c.getInt("seed"))
            val times = c.getJSONArray("times").let { t -> DoubleArray(t.length()) { t.getDouble(it) } }
            val tokens = c.getJSONArray("tokens").strings()
            val langs = c.getJSONArray("langs").strings()
            fun among(from: Int, to: Int) = tokens.indices.filter { times[it] * 16000 >= from && times[it] * 16000 < to }
            fun tell(from: Int, to: Int, last: String?): String? {
                val k = among(from, to).map { langs[it] }
                val en = k.count { it == "en" }
                return if (k.isEmpty()) null else if (en * 2 == k.size) last ?: "en" else if (en * 2 > k.size) "en" else "zh"
            }
            fun hear(lang: String, from: Int, to: Int): Heard {
                val k = among(from, to).filter { langs[it] == lang }
                return Heard.of(k.joinToString("") { tokens[it] }.replace("▁", " ").trim(), k.map { tokens[it] }.toTypedArray(),
                    FloatArray(k.size) { (times[k[it]] - from / 16000.0).toFloat() }, from / 16000.0, lang == "zh")
            }
            val scorers = mapOf("zh" to scorer("zh"), "en" to scorer("en"))
            val todo = ArrayDeque<SmartCut.Ask>()
            val got = ArrayList<List<Any>>()
            lateinit var s: SmartCut
            s = SmartCut(rule("zh"), { todo.addLast(it) }, { f, t, _, w -> got.add(listOf(f, t, w, s.rule.lang)) }, { lo, hi, w -> Quiet.at(x, lo, hi, w) },
                { h, o, e -> scorers.getValue(s.rule.lang).score(h, o, e) { x.copyOfRange(max(0, ((e - 4) * 16000).toInt()), min(x.size, (e * 16000).toInt())) } }, twoWay = true)
            var sure = -1
            for (p in probs) {
                s.window(p)
                while (todo.isNotEmpty()) {
                    val a = todo.removeFirst()
                    val b = (a.from * 16000).toInt()
                    val e = (a.to * 16000).toInt()
                    if (a.kind == SmartCut.Kind.SWITCH) {
                        val left = tell(b, (a.at * 16000).toInt(), null)
                        val right = tell(max((a.end * 16000).toInt() - 1600, 0), e, null)
                        if (left != null && right != null && left != right) s.replySwitch(a, rule(left), rule(right))
                        continue
                    }
                    if (sure != a.epoch) tell(b, e, s.rule.lang)?.let { s.speak(rule(it)); if (e - b >= 48000) sure = a.epoch }
                    s.reply(a, hear(s.rule.lang, b, e))
                }
            }
            s.finish()
            val want = c.getJSONArray("cuts").objects()
            assertEquals("$got", want.map { it.getString("why") to it.getString("lang") }, got.map { it[2] to it[3] })
            want.forEachIndexed { i, w ->
                assertEquals(w.getDouble("from"), got[i][0] as Double, 0.002)
                assertEquals(w.getDouble("to"), got[i][1] as Double, 0.002)
            }
        }
    }

    @Test
    fun pieceTailMatchesPython() {
        for (c in root.getJSONArray("tail").objects()) {
            val got = Heard.within(c.getJSONArray("tokens").strings().toTypedArray(), c.getJSONArray("times").floats(), -1.0, c.getDouble("hi"),
                c.getBoolean("zh"), c.getString("prev"), c.getString("said"), c.getBoolean("sure"))
            assertEquals(c.toString(), c.getString("out"), got)
        }
    }

    @Test
    fun sentenceEndModelMatchesPython() {
        for (c in root.getJSONArray("end").objects()) {
            val p = rule(c.getString("lang")).model.probs(c.getJSONArray("before").strings(), c.getJSONArray("after").strings())
            c.getJSONArray("p").floats().forEachIndexed { i, v -> assertEquals(c.toString(), v, p[i], 1e-3f) }
        }
    }

    @Test
    fun pauseScoreAndProsodyMatchPython() {
        val scenes = root.getJSONArray("cuts")
        for (c in root.getJSONArray("pause").objects()) {
            val x = tone(c.getInt("samples"), c.getInt("seed"))
            val e = c.getDouble("to")
            val h = heard(scenes.getJSONObject(c.getInt("scene")), 0, (e * 16000).toInt())
            val got = scorer(c.getString("lang")).score(h, 0.0, e) { x.copyOfRange(max(0, ((e - 4) * 16000).toInt()), min(x.size, (e * 16000).toInt())) }
            assertEquals(c.toString(), c.getDouble("score"), got, 5e-3)
        }
        val pros = root.getJSONArray("prosody")
        for (k in 0 until pros.length()) {
            val got = PauseScorer.prosody(tone(16000 * 4, k).copyOf(16000 * (k + 1)))
            pros.getJSONArray(k).floats().forEachIndexed { i, v -> assertEquals("第 $k 段第 $i 项", v, got[i], 2e-3f) }
        }
    }

    @Test
    fun speechDetectorMatchesPython() {
        val vad = TenVad.read(asset("ten-vad.bin").readBytes())
        val all = root.getJSONArray("vad")
        for (k in 0 until all.length()) {
            vad.reset()
            val x = tone(16000 * 4, k)
            all.getJSONArray(k).floats().forEachIndexed { i, v ->
                assertEquals("第 $k 段第 $i 窗", v, TenVad.scaled(vad.window(x.copyOfRange(i * 512, i * 512 + 512)), 0.42f), 2e-3f)
            }
        }
    }

    @Test
    fun knowsWhenASentenceIsNotFinished() {
        val en = rule("en")
        assertTrue(en.finished("We had lunch near the river."))
        assertFalse(en.finished("We had lunch because"))
        assertFalse(en.finished("I was thinking about the..."))
        val zh = rule("zh")
        assertTrue(zh.finished("我昨天去医院了。"))
        assertFalse(zh.finished("我昨天没去，因为"))
        // 没回放验证过的语言不启用
        assertEquals(null, CutRule.of("vi", en.model))
    }

    @Test
    fun lateOrMissingRecognitionNeverBlocksCutting() {
        val cuts = ArrayList<Double>()
        val s = SmartCut(rule("en"), { }, { _, to, _, _ -> cuts.add(to) }, { lo, hi, _ -> (lo + hi) / 2 }, { _, _, _ -> 0.0 })
        repeat((60 / SmartCut.FRAME).toInt()) { s.window(0.9f) }
        assertTrue("识别一直不回来也要切：$cuts", cuts.size >= 3)
        assertTrue(cuts.zipWithNext().all { (a, b) -> b - a <= SmartCut.HARD + SmartCut.LONG_PATIENCE + 4 })
    }

    /** 识别慢、打分回来时人已经又开口了：照样切在那次停顿上（12-25 模拟器整机测试：中文开口 12.6 秒才出译文） */
    @Test
    fun lateScoreStillCutsAtThePause() {
        fun run(delay: Double, gap: Double, score: Double): List<Pair<Double, Double>> {
            val cuts = ArrayList<Pair<Double, Double>>()
            val wait = ArrayDeque<Pair<Double, SmartCut.Ask>>()
            var now = 0.0
            val s = SmartCut(rule("zh"), { if (it.kind == SmartCut.Kind.PAUSE) wait.addLast(now + delay to it) }, { f, t, _, _ -> cuts.add(f to t) },
                { lo, hi, _ -> (lo + hi) / 2 }, { _, _, _ -> score })
            for (k in 0 until (9.0 / SmartCut.FRAME).toInt()) {
                now = k * SmartCut.FRAME
                s.window(if (now < 3.0 || now >= 3.0 + gap && now < 6.0) 0.9f else 0.1f)
                while (wait.isNotEmpty() && wait.first().first <= now) s.reply(wait.removeFirst().second, Heard("说完了。", emptyList(), null))
            }
            return cuts
        }
        val prompt = run(0.0, 0.6, 0.5)
        val late = run(1.0, 0.6, 0.5)
        assertEquals(2, prompt.size)
        assertEquals("晚到的打分要切在同一处", prompt.first().second, late.first().second, 0.04)
        assertEquals("后一段从又开口的地方算起", prompt[1].first, late[1].first, 0.04)
        assertEquals("停得不够长、话没说完的不补切", 1, run(1.0, 0.6, 0.1).size)
    }

    /** 12-27 真机包：切在句中代词后面（“两款车型我。｜觉得”）；带宾语的“谢谢你、告诉我”照样算说完 */
    @Test
    fun zhPronounEnds() {
        for (t in listOf("但具体到单一品牌同级别两款车型我。", "那未来选择先去做大改，那我。", "没有显的优势。我。", "之后呢，我。", "这个时候关键了，这。", "你这个汽车的市场，你。", "我留个借条干什么这。"))
            assertTrue("没说完：$t", CutRule.zhPronounOpen(t))
        for (t in listOf("谢谢你。", "我爱你。", "我明天告诉你。", "开放时间早上9点至下午5点。", "他们之间有什么利益往来吗？"))
            assertFalse("说完了：$t", CutRule.zhPronounOpen(t))
    }
}
