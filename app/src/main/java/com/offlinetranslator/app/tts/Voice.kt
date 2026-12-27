package com.offlinetranslator.app.tts

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.offlinetranslator.app.ocr.OrtModel
import java.io.IOException

/**
 * 一个离线朗读模型（D-002R）。原来只有 sherpa-onnx 一种；泰语 MakHam 等新模型 sherpa 不认，
 * 自己把文字转成读音符号、直接用 onnxruntime 跑，所以 [Speaker] 改成只认这个接口。
 */
internal interface Voice {
    fun sampleRate(): Int

    /** 合成一段话，分批交给 [onChunk]（返回 0 表示不要了）；返回总采样点数。[onChunk] 为空时只合成不交出去 */
    fun generate(text: String, config: GenerationConfig, onChunk: AudioChunkCallback?): Int

    fun release()
}

/** sherpa-onnx 自带支持的模型（Supertonic、Piper 小雅、MMS） */
internal class SherpaVoice(private val tts: OfflineTts) : Voice {
    override fun sampleRate(): Int = tts.sampleRate()

    override fun generate(text: String, config: GenerationConfig, onChunk: AudioChunkCallback?): Int =
        if (onChunk == null) tts.generateWithConfig(text, config).samples.size
        else tts.generateWithConfigAndCallback(text, config, onChunk).samples.size

    override fun release() = tts.release()
}

/**
 * 泰语 MakHam（Kokoro 蒸馏的单音色小模型，8 MB，24 kHz）：输入读音符号编号 input_ids [1, n] 和语速 speed [1]，输出波形。
 * 一次最多 510 个符号，长文字按句读切开一段段合成，前一段出来就能先播。
 */
internal class MakhamVoice(modelPath: String, threads: Int, private val g2p: ThaiG2p) : Voice {
    private val model = OrtModel(modelPath, threads)

    init {
        if (!model.ok) {
            model.close()
            throw IOException("MakHam 泰语朗读模型加载失败")
        }
    }

    override fun sampleRate(): Int = 24000

    override fun generate(text: String, config: GenerationConfig, onChunk: AudioChunkCallback?): Int {
        var total = 0
        for (part in pieces(text)) {
            val ids = g2p.ids(part)
            if (ids.size <= 2) continue
            val wav = model.runNamed(
                listOf(
                    Triple("input_ids", ids, longArrayOf(1, ids.size.toLong())),
                    Triple("speed", floatArrayOf(config.speed.coerceIn(0.5f, 2.0f)), longArrayOf(1)),
                ),
            )?.first ?: throw IOException("MakHam 泰语朗读合成失败")
            total += wav.size
            if (onChunk != null && onChunk(wav) == 0) break
        }
        return total
    }

    override fun release() = model.close()

    companion object {
        private const val MAX_CHARS = 120

        /** 按句读切；还太长的在空格处（泰文用空格分小句）再切，保证每段都远小于模型上限 */
        internal fun pieces(text: String): List<String> {
            val out = ArrayList<String>()
            val sb = StringBuilder()
            fun flush() {
                val s = sb.toString().trim()
                if (s.isNotEmpty()) out += s
                sb.setLength(0)
            }
            for (c in text) {
                sb.append(c)
                if (c in ".!?…。！？\n" || (c == ' ' && sb.length >= MAX_CHARS)) flush()
            }
            flush()
            // 小数点、缩写里的点会把一句切碎：太短的并回前一段
            val merged = ArrayList<String>()
            for (s in out) {
                if (merged.isNotEmpty() && (merged.last().length < 12 || s.length < 4) && merged.last().length + s.length < MAX_CHARS) {
                    merged[merged.size - 1] = merged.last() + (if (merged.last().last() in ".…") "" else " ") + s
                } else {
                    merged += s
                }
            }
            return merged
        }
    }
}
