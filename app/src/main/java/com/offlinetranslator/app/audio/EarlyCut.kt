package com.offlinetranslator.app.audio

import kotlin.math.log10

/**
 * 最近一段时间收到的全部录音（环形，按“从上次 reset 起第几个采样”取）。和 [PreRoll] 用同一个计数。
 * “停顿时提前识别”从这里截出候选音频。
 */
class SampleHistory(capacity: Int) {
    private val ring = FloatArray(capacity)
    var fed = 0L
        private set

    fun feed(x: FloatArray, n: Int = x.size) {
        for (i in 0 until n) ring[((fed + i) % ring.size).toInt()] = x[i]
        fed += n
    }

    /** 取 [from, to) 这一段；已经被覆盖掉或还没收到时返回 null */
    fun slice(from: Long, to: Long): FloatArray? {
        if (from < 0 || to <= from || to > fed || from < fed - ring.size) return null
        val out = FloatArray((to - from).toInt())
        for (i in out.indices) out[i] = ring[((from + i) % ring.size).toInt()]
        return out
    }

    /** 把最开头的一截换成 [x]（开头放大到和后面一样响，[AutoGain.head]）；已经被覆盖掉的不管 */
    fun rewriteHead(x: FloatArray) {
        for (i in maxOf(0L, fed - ring.size).toInt() until minOf(x.size.toLong(), fed).toInt()) ring[i % ring.size] = x[i]
    }

    fun reset() {
        fed = 0
    }
}

/**
 * 停顿时提前识别（R29 提速）：同一路录音另喂一个停顿判断短一些的说话检测（比如 0.5 秒），它先切出一段时，
 * 按“正式那路”的补录规则从 [SampleHistory] 截出候选音频，交给上层先在后台识别。正式那段切出来时，
 * 上层只在两段音频**逐个采样完全一样**时才用提前识别的结果——识别结果因此必然和原来一样，准确率不变。
 *
 * 正式那路切出的段，终点总比提前那路晚几个采样（和提前那路的停顿判断有关：0.4/0.5/0.6 秒时 128/192/256 个），这里不写死：
 * 每当两段起点相同、终点只差一点点，就记下这个差（[shift]），之后的候选按它截。
 * 实测（tests/speech_e2e/early_asr_bench.py，FLEURS 真人录音两句一组、句中停顿 0.3～1.5 秒轮流，各 100 组）：
 * 停顿判断 1.0 秒、提前那路 0.6 秒（即提前 0.4 秒开始识别）时，中文 86%、泰语 92%、越南语 75% 的句子能直接用，
 * 和正式识别一字不差（100%）；提前切了但用户接着说、白算的 中 22%、泰 13%、越 41%。提前那路取 0.5 秒（提前 0.5 秒）命中率
 * 低一些（81/89/68%）、白算多一些（30/17/50%）。D-005 只提前识别时取 0.6 秒；D-006 连翻译也提前做，提前量能用满，改取 0.5 秒
 * （见 ConversationController.earlySilenceFor）。
 *
 * D-009：句中停顿在“提前那路的停顿 ~ 正式停顿”之间（比如 0.6～0.9 秒）时，提前那路会把一句切成两段，正式那路却是一整段。
 * 原来候选只截最后一段，永远对不上，整句白算。现在候选从“正式那路上次切句以来第一段提前段”的起点截起（[from]），
 * 正式那段从同一处开始（两路是同一个模型、同样的开始判断），就能对上。实测（同上，real-zh/real-en 各 200 组，提前 0.5 秒）：
 * 能用提前结果的句子 中 83→96%、英 71→94%，仍 100% 一字不差；白算 中 29→17%、英 45→27%；
 * 连翻译一起提前时平均每句少等 中 424→493 ms、英 364→484 ms（中句翻译 0.7 秒）。
 */
class EarlyCut(private val sampleRate: Int) {
    /** 正式段终点 − 提前段终点（采样），自校准 */
    var shift = 0
        private set
    private var lastStart = -1L
    private var lastLen = 0
    /** 正式那路上次切句以来，第一段提前段的起点（没有就是 -1） */
    private var chainStart = -1L

    /** 提前那路切出一段 [start, start+len)：记下来，返回候选音频的终点（不含）；候选的起点用 [from] */
    fun onEarly(start: Long, len: Int): Long {
        if (chainStart < 0 || start < chainStart) chainStart = start
        lastStart = start
        lastLen = len
        return start + len + shift
    }

    /** 最近一次 [onEarly] 之后，候选音频（补录之前）的起点：本句第一段提前段的起点 */
    fun from(): Long = if (chainStart >= 0) chainStart else lastStart

    /**
     * 正式那路切出一段：起点和本句第一段提前段相同、终点只比最近一段提前段晚一点点（≤0.1 秒）时，校准 [shift]。
     * 之后重新开始记下一句。
     */
    fun onFinal(start: Long, len: Int) {
        if (lastStart >= 0 && start == from()) {
            val d = (start + len) - (lastStart + lastLen)
            if (d >= 0 && d <= sampleRate / 10) shift = d.toInt()
        }
        lastStart = -1L
        chainStart = -1L
    }

    fun reset() {
        lastStart = -1L
        chainStart = -1L
    }
}

/**
 * 长段先切（D-007H，见 AudioCapture.LONG_TURN_CUT_SECONDS）：正式那路切出的一段 [start, start+seg.size)
 * 去掉已经先切出去的部分（到 [cutUntil] 为止）。没有重叠返回 seg 本身（同一个对象）；全被切过返回 null；否则返回剩下的部分。
 */
fun afterCut(start: Long, seg: FloatArray, cutUntil: Long): FloatArray? {
    if (cutUntil <= start) return seg
    val skip = cutUntil - start
    if (skip >= seg.size) return null
    return seg.copyOfRange(skip.toInt(), seg.size)
}

/**
 * 前半已经先切出去后剩下的那截，是不是只有旁边很轻的人声（D-011D）。
 * 说话的人已经停了，旁人、电视或漏回来的朗读声把“还在说”撑着，正式那路就多带出一小截；单独拿去识别会凭空写出一串字。
 * 比前面交出的声音小声 [GAP] dB 以上、又不是从安静里明显冒出来的才算。冒出来 [RISE] dB 以上的留着：
 * 那是坐得远的人紧接着回了一句（用户 12-17：可能有好几个人在对话，不能整段丢）。
 * Python 对照：tests/speech_e2e/app_chain.py 的 beside_tail（E2E_TAIL=0 关）。
 */
object BesideTail {
    const val GAP = 12.0
    const val RISE = 18.0
    private const val FRAME = 400
    /** 前后任一截不到 0.1 秒就不判 */
    private const val MIN = 1600
    /** 往前看交出那段的最后 0.4 秒，找停下来时有多安静 */
    private const val BACK = 16
    private const val SMOOTH = 4

    /** [seg] = 正式那路切出的整段，后 [rest] 个采样是还没交出去的 */
    fun only(seg: FloatArray, rest: Int): Boolean {
        val gone = seg.size - rest
        if (gone < MIN || rest < MIN) return false
        val a = levels(seg, 0, gone)
        val b = levels(seg, gone, rest)
        val top = loud(b)
        if (top >= loud(a) - GAP) return false
        val on = b.indexOfFirst { it >= top - 8 }
        val near = a.copyOfRange(maxOf(a.size - BACK, 0), a.size) + b.copyOfRange(0, maxOf(on, 1))
        var low = Double.MAX_VALUE
        for (i in 0..near.size - SMOOTH) low = minOf(low, (near[i] + near[i + 1] + near[i + 2] + near[i + 3]) / SMOOTH)
        return top - low < RISE
    }

    private fun levels(x: FloatArray, from: Int, n: Int) = DoubleArray(n / FRAME) { k ->
        var s = 0.0
        for (i in from + k * FRAME until from + (k + 1) * FRAME) s += x[i].toDouble() * x[i]
        10 * log10(s / FRAME + 1e-10)
    }

    /** 从小到大排在九成处的音量（和 numpy 的 percentile 一样取中间值） */
    private fun loud(db: DoubleArray): Double {
        val v = db.sortedArray()
        val at = 0.9 * (v.size - 1)
        val i = at.toInt()
        return if (i + 1 < v.size) v[i] + (v[i + 1] - v[i]) * (at - i) else v[i]
    }
}

/**
 * 一段话连着说太久还没等到停顿时，找个地方先切开（D-027L）。
 *
 * 来由：小声录音自动放大（[AutoGain]）后，回响和底噪会把句间停顿填满，说话检测迟迟不认为“说完了”。按用户 12-23 真机条件回放，
 * 一段中位 18～30 秒、最长 36～66 秒：准确版要等这么久才出，而且超过 28 秒（[SampleHistory] 留的长度）边说边出的草稿也停。
 * 用户问“拖的多长”后定：一段最长 [CAP_SECONDS] 秒，到了就在最近 [LOOK_SECONDS] 秒里声音最轻的地方切，不切在最后几窗（刚说的字还没完）。
 * 切出的各段在上层并进同一个气泡、带前文翻（和长段先切一样）。
 *
 * 和 tests/speech_e2e/app_chain.py 的 ForceCut 同一套规则（ForceCutTest 用同样的例子核对）。
 */
class ForceCut(private val sampleRate: Int, private val window: Int) {
    companion object {
        const val CAP_SECONDS = 12f
        const val LOOK_SECONDS = 4f
        /** 最后这几窗（约 0.2 秒）不当切点 */
        const val GUARD_WINDOWS = 6
        /** 切出来的一段至少这么长（秒），太短不切 */
        const val MIN_SECONDS = 4f
    }

    private val rms = FloatArray(256)
    private var count = 0L

    /** 每收到一整窗录音（已经过自动放大）喂一次 */
    fun feed(x: FloatArray, n: Int = x.size) {
        var sum = 0.0
        for (i in 0 until n) sum += x[i].toDouble() * x[i]
        rms[(count % rms.size).toInt()] = kotlin.math.sqrt(sum / maxOf(n, 1)).toFloat()
        count++
    }

    private fun at(k: Long) = rms[(k % rms.size).toInt()]

    /**
     * 没切出来的这段话从 [openFrom] 开始、现在录到 [fed]（采样点）：该切了就返回切点（采样点），否则 -1。
     * [fed] 必须等于喂过的窗数 × 窗长（中途有不满一窗的读数就不切，等说话检测自己切）。
     */
    fun cutAt(openFrom: Long, fed: Long): Long {
        if (fed != count * window || fed - openFrom < (sampleRate * CAP_SECONDS).toLong()) return -1
        val last = count - 1 - GUARD_WINDOWS
        val first = maxOf(count - (sampleRate * LOOK_SECONDS).toLong() / window, 1L)
        var best = -1L
        var bestV = Float.MAX_VALUE
        var k = last
        while (k >= first) {
            val v = at(k - 1) + at(k) + at(k + 1)
            if (v < bestV) { bestV = v; best = k }
            k--
        }
        if (best < 0) return -1
        val end = best * window + window / 2
        return if (end - openFrom >= (sampleRate * MIN_SECONDS).toLong()) end else -1
    }

    fun reset() {
        count = 0
    }
}

