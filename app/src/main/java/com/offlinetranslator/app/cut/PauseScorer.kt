package com.offlinetranslator.app.cut

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * 说话停下来时“这句说完了”的把握（0～1，D-001D）。
 * 英语：文字（句末小模型、识别给的标点、结尾是不是虚词）+ 音调和音量走势，合在 60 棵小决策树里（真人对话训练，没见过的录音上区分力 0.81；
 * 只看停顿长短是 0.56）。中文：只看文字，停在“的话、比如说、呃”这类上就多等。
 */
class PauseScorer(private val rule: CutRule, private val trees: Trees?) {
    /** [sound] = [openFrom 前后, speechEnd] 之前最多 4 秒的录音（英语看音调用） */
    fun score(heard: Heard, openFrom: Double, speechEnd: Double, sound: () -> FloatArray): Double {
        if (rule.lang == "zh") {
            val w = rule.units(heard.text)
            if (w.isEmpty()) return 0.0
            if (!rule.finished(heard.text)) return 0.25
            val q = rule.model.probs(w, emptyList())
            return q[2] + 0.7 * q[1]
        }
        val t = heard.text.trim()
        val w = rule.units(t)
        val p = rule.model.probs(w, emptyList())
        val p2 = rule.model.probs(w.dropLast(1), emptyList())
        val tail = t.last()
        // 自上一个句号以来说了几个词
        val since = t.split(SPACE).dropLast(1).reversed().takeWhile { it.last() !in ".?!" }.size
        val gap = heard.lastSound?.let { speechEnd - it } ?: 2.0
        val f = floatArrayOf(
            p[2], p[1], p[0], p2[2], bit(tail == '.' || tail == '!'), bit(tail == '?'), bit(tail == ','), bit(w.lastOrNull() in FUNCTION_WORDS),
            w.size.toFloat(), since.toFloat(), min(gap, 3.0).toFloat(), min(speechEnd - openFrom, 20.0).toFloat(),
        ) + (heard.prosody ?: prosody(sound()))
        return trees?.probability(f) ?: (q(p))
    }

    /** 费时的先在识别线程算好（云端 4 秒录音的音调要 0.14 秒，手机更久），收音线程打分时不用再等 */
    fun prepare(heard: Heard, sound: () -> FloatArray) {
        if (heard.text.isBlank()) return
        val w = rule.units(heard.text)
        rule.model.probs(w, emptyList())
        if (rule.lang == "zh") return
        rule.model.probs(w.dropLast(1), emptyList())
        if (trees != null) heard.prosody = prosody(sound())
    }

    private fun q(p: FloatArray) = p[2] + 0.5 * p[1]
    private fun bit(b: Boolean) = if (b) 1f else 0f

    /** 决策树（assets/cut/pause-en.txt）：第一行是起始值，其余每行一棵树，节点之间空格分开：叶子“=值”，分叉“特征:门槛:左:右” */
    class Trees private constructor(private val base: Double, private val trees: List<Array<Node>>) {
        private class Node(val leaf: Boolean, val value: Double, val feature: Int, val left: Int, val right: Int)

        fun probability(f: FloatArray): Double {
            var s = base
            for (t in trees) {
                var n = t[0]
                while (!n.leaf) n = t[if (f[n.feature].toDouble() <= n.value) n.left else n.right]
                s += n.value
            }
            return 1 / (1 + exp(-s))
        }

        companion object {
            fun read(text: String): Trees {
                val lines = text.trim().lines()
                return Trees(lines[0].toDouble(), lines.drop(1).map { l ->
                    l.split(' ').map { n ->
                        if (n[0] == '=') Node(true, n.substring(1).toDouble(), 0, 0, 0)
                        else n.split(':').let { (a, b, c, d) -> Node(false, b.toDouble(), a.toInt(), c.toInt(), d.toInt()) }
                    }.toTypedArray()
                })
            }
        }
    }

    companion object {
        private val SPACE = Regex("\\s+")
        private const val RATE = 16000
        private const val HOP = 160
        private const val WIN = 640
        val FUNCTION_WORDS = ("a an the to of in on at for with from by and but or so because that which who if when while as than is are was were be been am do does did have has had will would can could " +
            "should may might must i you he she we they it my your his her our their this these those not no very just like um uh well").split(" ").toSet()

        /** 说话停下之前（最多 4 秒）的音调、音量走势，10 个数 */
        fun prosody(x: FloatArray): FloatArray {
            val n = max(0, 1 + Math.floorDiv(x.size - WIN, HOP))
            if (n < 20) return FloatArray(10)
            val f0 = DoubleArray(n)
            val en = DoubleArray(n)
            val s = DoubleArray(WIN)
            for (i in 0 until n) {
                var mean = 0.0
                for (j in 0 until WIN) mean += x[i * HOP + j]
                mean /= WIN
                var e = 0.0
                for (j in 0 until WIN) { s[j] = x[i * HOP + j] - mean; e += s[j] * s[j] }
                en[i] = e
                if (e < 1e-4) continue
                var best = -Double.MAX_VALUE
                var lag = 0
                for (k in RATE / 400 until RATE / 70) {
                    var a = 0.0
                    for (j in 0 until WIN - k) a += s[j] * s[j + k]
                    if (a > best) { best = a; lag = k }
                }
                if (best / (e + 1e-9) > 0.45) f0[i] = RATE / lag.toDouble()
            }
            val voiced = f0.count { it > 0 }
            val ref = if (voiced > 5) median(f0.filter { it > 0 }.map { ln(it) }) else 0.0
            fun tail(k: Int) = f0.takeLast(k).filter { it > 0 }.map { ln(it) }
            val l20 = tail(20)
            val l50 = tail(50)
            var k = n - 1
            while (k >= 0 && f0[k] <= 0) k--
            val quiet = n - 1 - k
            var j = k
            while (j >= 0 && f0[j] > 0) j--
            val loud = en.map { ln(it + 1e-6) }
            val e80 = percentile(loud, 0.8)
            return floatArrayOf(
                (if (l20.isNotEmpty()) l20.average() - ref else 0.0).toFloat(),
                (if (l50.size > 8) slope(l50) * 100 else 0.0).toFloat(),
                (if (l50.isNotEmpty()) l50.min() - ref else 0.0).toFloat(),
                (k - j) / 100f, quiet / 100f,
                (loud.takeLast(20).average() - e80).toFloat(),
                (if (n >= 50) slope(loud.takeLast(50)) * 100 else 0.0).toFloat(),
                f0.takeLast(100).let { l -> l.count { it > 0 } / l.size.toFloat() },
                ref.toFloat(), voiced / n.toFloat(),
            )
        }

        private fun median(v: List<Double>) = percentile(v, 0.5)

        private fun percentile(v: List<Double>, q: Double): Double {
            val s = v.sorted()
            val at = q * (s.size - 1)
            val i = at.toInt()
            return if (i + 1 < s.size) s[i] + (s[i + 1] - s[i]) * (at - i) else s[i]
        }

        /** 直线拟合的斜率（横轴 0、1、2…） */
        private fun slope(y: List<Double>): Double {
            val mx = (y.size - 1) / 2.0
            val my = y.average()
            var a = 0.0
            var b = 0.0
            for (i in y.indices) { a += (i - mx) * (y[i] - my); b += (i - mx) * (i - mx) }
            return a / b
        }
    }
}
