package com.offlinetranslator.app.asr

import java.text.Normalizer

/**
 * I3（12-27）：越南语快速档（Zipformer 30M）在只有噪声的段里常“听出”一个没意思的语气词（ĐÂY、ĐẤY、EM、Ờ……）或一个符号。
 * 整段只有这类词、而且一个词占了很长一段（每秒不到 1.5 个词）就当没人说话。
 * 实测（本机，同 App 切段）：纯噪声 46 段挡掉 13 段；真人录音里多出来的乱字 219 段挡掉 47 段；
 * 真话 653 段（含 50 段“Dạ… / Ừ… / Ok em.”这类短回答）误挡 3 段，都是长句里单独切出来的“ĐÂY”。
 * 有意思的短回答（Dạ、Ừ、Không、Rồi、Thôi、Vâng）不在表里，不挡。
 * 两模型对照（Whisper base 越南语）试过：真话误挡 8% 以上，不用。和 tests/speech_e2e/app_chain.py 的 vn_ghost 一致。
 */
object VnGhost {
    val FILLERS = setOf("đây", "đấy", "ờ", "ừm", "à", "em", "ơ")
    private val WORD = Regex("[\\p{L}\\p{N}]+")

    fun isGhost(text: String, seconds: Double): Boolean {
        if (text.isBlank()) return false
        val words = WORD.findAll(Normalizer.normalize(text, Normalizer.Form.NFC).lowercase()).map { it.value }.toList()
        if (!words.all { it in FILLERS }) return false
        return words.size / maxOf(seconds, 0.3) < 1.5
    }
}
