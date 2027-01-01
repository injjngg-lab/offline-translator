package com.offlinetranslator.app.audio

/**
 * 给说话检测切出来的每一段话，往前补一小段录音。
 *
 * 为什么要补：声音偏小、离得远、是外放出来的时候，说话检测要晚大约 1 秒才认定“有人在说”，
 * 切出来的这段话就少了开头一两个词（实测 “Alright, here we go” 只剩 “Here we go”）。
 * 识别模型不怕开头多一点安静的录音，所以把检测到的起点之前最多 [pre] 个采样补回去。
 *
 * 用法（都在收音线程里）：每喂给说话检测一块录音就 [feed]；检测到“开始说话”时 [onSpeechStart]；
 * 拿到一段话时 [extend]；说话检测 reset 时 [reset]。
 * 不会补重：只取上一段话结束之后的录音（一口气说太长被切成两段时，第二段不补）。
 */
class PreRoll(private val pre: Int, keep: Int = pre * 2) {
    private val ring = FloatArray(maxOf(keep, pre))

    /**
     * 按住说话（用户 12-22“点击按钮开头存在漏录”，开头丢字第 2 次）：按下就是开始说了，这一轮第一段话从录音开头
     * 补起（最多 [ring] 那么长），不只补 [pre]，也不管这段多短——说话检测晚认定、或刚按下就说的头一个字都不丢，
     * 短短一句“好的”“Yes”补上前面录音后也不会被当成杂音丢掉。只管 reset 后的第一段，后面的段照旧。
     */
    var fromStart = false

    private fun firstHold() = fromStart && prevEnd == 0L
    /** 已经喂给说话检测的采样数（和说话检测给出的起点是同一个计数，reset 后一起归零） */
    private var fed = 0L
    private var snap: FloatArray? = null
    /** snap 最后一个采样之后的位置 */
    private var snapEnd = 0L
    /** 上一段话结束的位置 */
    private var prevEnd = 0L

    fun feed(x: FloatArray, n: Int = x.size) {
        for (i in 0 until n) {
            ring[((fed + i) % ring.size).toInt()] = x[i]
        }
        fed += n
    }

    /** 把最开头的一截换成 [x]（开头放大到和后面一样响，[AutoGain.head]），留着备用的那份一起换 */
    fun rewriteHead(x: FloatArray) {
        for (i in maxOf(0L, fed - ring.size) until minOf(x.size.toLong(), fed)) ring[(i % ring.size).toInt()] = x[i.toInt()]
        val s = snap ?: return
        val from = snapEnd - s.size
        for (i in from until minOf(x.size.toLong(), snapEnd)) s[(i - from).toInt()] = x[i.toInt()]
    }

    /** 说话检测刚认定“有人在说”：把最近的录音留一份，等这段话切出来时用 */
    fun onSpeechStart() {
        val len = minOf(fed, ring.size.toLong()).toInt()
        val s = FloatArray(len)
        val from = fed - len
        for (i in 0 until len) s[i] = ring[((from + i) % ring.size).toInt()]
        snap = s
        snapEnd = fed
    }

    /**
     * @param start 说话检测给出的这段话的起点（从上次 reset 起算的采样位置）
     * @param minLen 这段话本身短于它就不补（太短的多半是咳嗽、碰撞声，上层按长度丢弃，补了反而丢不掉）
     */
    fun extend(start: Long, seg: FloatArray, minLen: Int = 0): FloatArray {
        val s = start
        val lastEnd = prevEnd
        prevEnd = s + seg.size
        val sn = snap ?: return seg
        val snapStart = snapEnd - sn.size
        val first = fromStart && lastEnd == 0L
        val from = maxOf(lastEnd, s - (if (first) ring.size else pre), snapStart)
        if ((!first && seg.size < minLen) || s > snapEnd || from >= s) return seg
        val len = (s - from).toInt()
        val out = FloatArray(len + seg.size)
        System.arraycopy(sn, (from - snapStart).toInt(), out, 0, len)
        System.arraycopy(seg, 0, out, len, seg.size)
        return out
    }

    /**
     * 不改状态地算出：如果现在用 [extend] 交出起点为 [start]、长 [segLen] 的这段话，补录从哪个采样位置开始
     * （不补时返回 [start]）。“停顿时提前识别”用它从 [SampleHistory] 里截出和正式那段一模一样的音频。
     */
    fun fromFor(start: Long, segLen: Int, minLen: Int = 0): Long {
        val sn = snap ?: return start
        val snapStart = snapEnd - sn.size
        val first = firstHold()
        val from = maxOf(prevEnd, start - (if (first) ring.size else pre), snapStart)
        if ((!first && segLen < minLen) || start > snapEnd || from >= start) return start
        return from
    }

    /**
     * 别的路（长段先切、12 秒必切、正式那路只交了后半段）已经把录音交出到 [end]：之后往前补不再越过这里。
     * 没有它，那几路交出一段后紧接着的下一句往前补 1 秒，会把上一段的结尾再交一遍（回放测试查出，D-032L）。
     */
    fun deliveredTo(end: Long) {
        if (end > prevEnd) prevEnd = end
    }

    fun reset() {
        fed = 0
        snap = null
        snapEnd = 0
        prevEnd = 0
    }
}
