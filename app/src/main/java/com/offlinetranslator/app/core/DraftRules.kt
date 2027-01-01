package com.offlinetranslator.app.core

/**
 * 边说边出草稿什么时候做、接在哪（R68，纯逻辑，单测 DraftRulesTest）。
 *
 * ★返工（用户 12-22 真机 2e8e691：“上一段显示出来，下一段很长一段话它要等说完才显示”“说了尽量做到同声传译”）：
 * 草稿**不看前面有没有话在排队、在处理**。原来一忙就让路，长段话里前一段几乎总在处理，第二段起就没有草稿了。
 */
object DraftRules {
    /** 这一拍做不做：只看上一拍做完没有。[queued]、[processing] 故意不参与判断（见上） */
    @Suppress("UNUSED_PARAMETER")
    fun mayStart(drafting: Boolean, queued: Int, processing: Boolean): Boolean = !drafting

    /** 做到一半的草稿还算不算数：这段话还没切出去（[epoch] 没变）、停顿时的提前识别也没接手（[halt] 没变） */
    fun alive(epoch: Int, currentEpoch: Int, halt: Int, currentHalt: Int): Boolean = epoch == currentEpoch && halt == currentHalt

    /**
     * 上一段正在处理时草稿接在哪个气泡后面：它要并进的那个气泡（[attachedTo]）；已经在翻译的就是它自己；
     * 还在“识别中”的独立气泡只显示三个点，接上去看不见 → null（用灰字气泡）。
     */
    fun hostOf(id: Long, attachedTo: Long?, recognizing: Boolean): Long? = attachedTo ?: if (recognizing) null else id

    /**
     * 并行时谁能动谁（草稿和准确版同时在算，用户 12-22：“这样多线程并行，要调好，避免顺序有问题或者出bug”）：
     * - 草稿只写气泡后面那截（tail）和灰字气泡，从不碰正文；准确版只写正文。
     * - 每截草稿记着是第几段话的。准确版处理第 [segEpoch] 段时，只把这一段和更早的草稿并进正文再换掉（[folds]），
     *   后面正在说的那段的草稿原样留着——所以准确版晚回来也不会把新草稿当成自己的，草稿先回来也不会被重复显示。
     * - 一轮话放行（说完了）时，比当前编号旧的草稿没人会来换了，收掉（[staleOnRelease]）；
     *   但因为下一段要另起气泡才放行时，那一段（takenBy）的草稿留着，等它识别完整个搬进新气泡，不然屏幕上先没了再出来。
     */
    fun folds(tailEpoch: Int, segEpoch: Int): Boolean = tailEpoch <= segEpoch

    fun staleOnRelease(tailEpoch: Int, currentEpoch: Int, takenBy: Int? = null): Boolean =
        tailEpoch < currentEpoch && (takenBy == null || !folds(tailEpoch, takenBy))

    /**
     * 回头切（D-001D）：下刀时人已经说到下一句了，这段的草稿 [paras] 里带着下一句的开头，不裁的话下一段的草稿又出一遍——
     * 屏幕上短暂重复，耳机同传念两遍（12-25 模拟器整机测试：念出的字是译文的 1.51 倍）。
     * [said] = 切口左边单独认出来的字，草稿只留到这么长：跨在切口上的小段，没翻的按字裁，翻过的看大半在哪边。
     */
    fun keepSaid(paras: List<Para>, said: String): List<Para> {
        val n = EarFollow.proj(said).length
        if (n == 0) return paras
        val slack = if (said.any { it.code >= 0x2E80 }) SAID_SLACK_HAN else SAID_SLACK
        val out = ArrayList<Para>()
        var at = 0
        for (p in paras) {
            val len = EarFollow.proj(p.source).length
            if (at + len <= n + slack) { out += p; at += len; continue }
            val inside = n - at
            if (inside <= 0) break
            if (p.translation.isNotBlank()) { if (inside * 2 >= len) out += p }
            else {
                val rest = EarFollow.rawFrom(p.source, inside)
                p.source.removeSuffix(rest).trim().takeIf { s -> s.any { it.isLetterOrDigit() } }?.let { out += Para(it, "") }
            }
            break
        }
        return out
    }

    /**
     * 上一段最后的半句留给这一段接着翻时（[TurnWindow.carryOut]），它原来的译文不用再念：整句翻好会连它一起念，不去掉就念两遍。
     * [chunks] = 上一段压着没念的分句；半句和前一句凑在同一个分句里时只去掉后半截。对不上（译文后来换过）就原样。
     */
    fun dropCarried(chunks: List<String>, carryOut: String): List<String> {
        val half = EarFollow.proj(carryOut)
        val all = chunks.joinToString("") { EarFollow.proj(it) }
        if (half.isEmpty() || !all.endsWith(half)) return chunks
        var keep = all.length - half.length
        val out = ArrayList<String>()
        for (c in chunks) {
            val n = EarFollow.proj(c).length
            if (keep <= 0) break
            if (n <= keep) { out += c; keep -= n; continue }
            c.trimEnd().removeSuffix(EarFollow.rawFrom(c, keep)).trim().takeIf { s -> s.any { it.isLetterOrDigit() } }?.let { out += it }
            break
        }
        return out
    }

    /** 两次识别差这么几个字母（汉字：一个字）不算多出来 */
    private const val SAID_SLACK = 3
    private const val SAID_SLACK_HAN = 1

    /** 说话检测要听满这么久才确认有人开口（和收音里的 minSpeechDuration 0.25 秒一致）；算真正开口时刻要往前减掉 */
    const val SPEECH_CONFIRM_MS = 250L

    /** 开口时刻可以比这段录音的起点早多少还算“这段里开的口”（毫秒） */
    const val SPEECH_START_SLACK_MS = 500L

    /**
     * 诊断记录“开口到出字”（毫秒）：[now] 草稿第一次上屏，[segStart] 这段录音起点，[speechStart] 最近一次开口（0 = 没有）。
     * 一直没停顿、被 12 秒必切等切开的后面几段，开口在好几段以前，减出来是几十秒的假数（b62bc61 真机包到过 47 秒）→ 返回 null，
     * 这种段只看从段起点（切点）算的 draftFirstMs。
     */
    fun firstFromSpeech(now: Long, segStart: Long, speechStart: Long): Long? =
        if (speechStart <= 0 || speechStart < segStart - SPEECH_START_SLACK_MS) null else now - speechStart
}
