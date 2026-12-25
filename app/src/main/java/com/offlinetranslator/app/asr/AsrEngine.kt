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
        val raw = if (handle == 0L) null else TinyBridge.nativeDecode(handle, TinyText.louder(samples), lang)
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
    /** 每秒出不到这么多个字算“漏了大半”；低于 [KO_RESCUE_MIN_SNR_DB] 的多半是纯噪声，不补 */
    const val KO_RESCUE_CHARS_PER_S = 2.0
    const val KO_RESCUE_MIN_SNR_DB = 10.0

    /**
     * D-001Y 韩语补听：TinyASR 听耳语时约两成整段不出字，SenseVoice 听得出来。出得太少、这段又不像纯噪声时换 SenseVoice 再听一遍。
     * 大测 750 句按句号对半分（一半定门槛一半核对）：耳语 43.3/43.5% → 34.6/36.3%（一直用 SenseVoice 是 36.6/38.4%），其他条件不变差。
     * 和 tests/speech_e2e/app_chain.py 的 ko_needs_rescue / ko_rescue_better 一致。
     */
    fun koNeedsRescue(text: String, seconds: Double, snrDb: Double?): Boolean =
        text.count { it.isLetterOrDigit() } / maxOf(seconds, 0.3) < KO_RESCUE_CHARS_PER_S && snrDb != null && snrDb >= KO_RESCUE_MIN_SNR_DB

    /** SenseVoice 补听的结果要不要：比原来的字多、至少两个字、一半以上是韩文（纯噪声时它常只出一个“그”，或写成别的语言） */
    fun koRescueBetter(tiny: String, sense: String): Boolean {
        val n = sense.count { it.isLetterOrDigit() }
        return n >= 2 && n > tiny.count { it.isLetterOrDigit() } && sense.count { it in '\uac00'..'\ud7a3' } * 2 >= n
    }

    /** 偏小声的段放大到的峰值（平常录音的中位水平）、最多放大几倍 */
    const val LOUD_PEAK = 0.5f
    const val LOUD_MAX = 8f

    /**
     * 太小声的段先补到峰值 [LOUD_PEAK] 再识别，够响的原样返回。TinyASR 自带的说话检测对音量敏感：隔空录音经自动放大后
     * 峰值仍常只有 0.2 左右，外放条件下韩语 221 句漏字多 1.3 点、老挝语 48 句多 3.9 点，多出来的几乎都是整句不出字；
     * 补回来就好了，纯噪声出字没变多。越南语、泰语、日语模型同样试过，不受影响，不用补。
     * 和 tests/speech_e2e/hims_asr_tiny.louder 一致。
     */
    fun louder(x: FloatArray): FloatArray {
        var peak = 0f
        for (v in x) peak = maxOf(peak, kotlin.math.abs(v))
        if (peak <= 1e-4f || peak >= LOUD_PEAK) return x
        val g = minOf(LOUD_MAX, LOUD_PEAK / peak)
        return FloatArray(x.size) { x[it] * g }
    }

    /** [join] = 和前一片连着写（不看它韩语会变成逐字空格） */
    data class Piece(val text: String, val join: Boolean)

    fun join(pieces: List<Piece>): String =
        pieces.joinToString("") { (if (it.join) "" else " ") + it.text }.trim()
}
