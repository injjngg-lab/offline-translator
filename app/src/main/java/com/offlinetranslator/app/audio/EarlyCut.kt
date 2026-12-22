package com.offlinetranslator.app.audio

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
