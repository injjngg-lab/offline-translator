package com.offlinetranslator.app.asr

import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 识别前在一段录音前后各补一小段静音（D-002HM，12-29）。
 *
 * 起因：印地语整链路比 12-16 差约 3 点、删字多（11 秒的印英混说只出两三个字）。查下来是印地语识别模型
 * IndicConformer 遇到“开头没有一点静音、一上来就是说话”的录音会整段吐空白（同一句音量减半就一个字不出，
 * 前面垫 0.3 秒静音就全认出来）。12-17 之后的切段改动（长句提前切、旁人音量切除、TEN 说话检测）让切口贴着说话，
 * 踩中就整段没字。真人 200 句（含删字最多的 80 句）删字 23.9%→4.7%，12-16 的代码是 11.9%。只补开头就够大半，只补结尾没用。
 *
 * 只给量过确实受影响的模型补（按模型、不按语言，模型共用时一起生效）：泰语 Chao Phraya、俄语 GigaAM、越南语 Zipformer、
 * 马来语 Scicom 同样 150 句贴边切和补静音没差别，不补（补了每段多算 0.6 秒录音）。镜像：tests/speech_e2e/app_chain.py EDGE_PAD_PACKS。
 */
object EdgePad {
    const val SECONDS = 0.3f
    private val PACKS = setOf(ModelCatalog.ASR_HI.id)

    /** 这个模型包识别前每头补多少个采样（0 = 不补） */
    fun samplesFor(packId: String): Int = if (packId in PACKS) (SECONDS * AudioCapture.SAMPLE_RATE).toInt() else 0

    /** 前后各补 [n] 个 0；n ≤ 0 原样返回 */
    fun padded(x: FloatArray, n: Int): FloatArray {
        if (n <= 0) return x
        val out = FloatArray(x.size + 2 * n)
        System.arraycopy(x, 0, out, n, x.size)
        return out
    }

    /** 补过静音后识别结果里的时间戳（秒）挪回原录音的时间（不早于 0、不晚于原长） */
    fun unshift(ts: FloatArray, n: Int, len: Int): FloatArray {
        if (n <= 0) return ts
        val d = n.toFloat() / AudioCapture.SAMPLE_RATE
        val end = len.toFloat() / AudioCapture.SAMPLE_RATE
        return FloatArray(ts.size) { (ts[it] - d).coerceIn(0f, end) }
    }
}
