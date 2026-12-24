package com.offlinetranslator.app.asr

import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult
import com.offlinetranslator.app.audio.AudioCapture
import org.json.JSONArray

/** 一个加载好的识别模型：大多数走 sherpa-onnx，韩语、老挝语走 TinyASR（D-001Y）。SpeechRecognizer 只认这个接口 */
interface AsrEngine {
    /** 识别一段 16 kHz 单声道录音；[hotwords] 只有 sherpa 的转写器模型认，其他忽略 */
    fun decode(samples: FloatArray, hotwords: String?): OfflineRecognizerResult
    fun release()
}

class SherpaEngine(private val rec: OfflineRecognizer) : AsrEngine {
    override fun decode(samples: FloatArray, hotwords: String?): OfflineRecognizerResult {
        val stream = if (hotwords != null) rec.createStream(hotwords) else rec.createStream()
        try {
            stream.acceptWaveform(samples, AudioCapture.SAMPLE_RATE)
            rec.decode(stream)
            return rec.getResult(stream)
        } finally {
            stream.release()
        }
    }

    override fun release() = rec.release()
}

class TinyEngine private constructor(private var handle: Long, private val lang: String) : AsrEngine {
    override fun decode(samples: FloatArray, hotwords: String?): OfflineRecognizerResult {
        val raw = if (handle == 0L) null else TinyBridge.nativeDecode(handle, samples, lang)
        val text = raw?.let { TinyText.join(pieces(it.decodeToString())) }.orEmpty()
        return OfflineRecognizerResult(text, emptyArray(), FloatArray(0), lang, "", "", FloatArray(0))
    }

    override fun release() {
        if (handle != 0L) TinyBridge.nativeFree(handle)
        handle = 0L
    }

    private fun pieces(lines: String): List<TinyText.Piece> = lines.lineSequence().filter { it.isNotBlank() }.flatMap { line ->
        val a = JSONArray(line)
        (0 until a.length()).asSequence().map { a.getJSONObject(it) }.map { TinyText.Piece(it.getString("text"), it.optBoolean("join")) }
    }.toList()

    companion object {
        /** 加载不了（库不在、模型坏了）返回 null */
        fun load(model: String, vad: String, lang: String, threads: Int): TinyEngine? {
            if (!TinyBridge.available) return null
            val h = TinyBridge.nativeLoad(model, vad, threads)
            return if (h == 0L) null else TinyEngine(h, lang)
        }
    }
}

object TinyText {
    /** [join] = 和前一片连着写（不看它韩语会变成逐字空格） */
    data class Piece(val text: String, val join: Boolean)

    fun join(pieces: List<Piece>): String =
        pieces.joinToString("") { (if (it.join) "" else " ") + it.text }.trim()
}
