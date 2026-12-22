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
}
