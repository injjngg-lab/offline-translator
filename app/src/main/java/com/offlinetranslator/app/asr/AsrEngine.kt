package com.offlinetranslator.app.asr

import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult
import com.offlinetranslator.app.audio.AudioCapture
import org.json.JSONArray

/** 一个加载好的识别模型：大多数走 sherpa-onnx，韩语、老挝语走 TinyASR（D-001Y）。SpeechRecognizer 只认这个接口 */
interface AsrEngine {
    /** 识别一段 16 kHz 单声道录音；[hotwords]（/ 分隔）sherpa 的转写器模型当热词，TinyASR 当上下文偏向，其他忽略 */
    fun decode(samples: FloatArray, hotwords: String?): OfflineRecognizerResult
    fun release()
}

/** [split] = 太长的录音先在安静处切开分别认（见 [AsrSplit]）；[edgePad] = 每次识别前前后各补多少个静音采样（见 [EdgePad]） */
class SherpaEngine(private val rec: OfflineRecognizer, private val split: Boolean = false, private val edgePad: Int = 0) : AsrEngine {
    override fun decode(samples: FloatArray, hotwords: String?): OfflineRecognizerResult {
        if (samples.size < AsrSplit.MIN_LEN) return OfflineRecognizerResult("", emptyArray(), FloatArray(0), "", "", "", FloatArray(0))
        val cuts = if (split) AsrSplit.pieces(samples) else emptyList()
        if (cuts.size < 2) return once(samples, hotwords)
        val parts = cuts.map { (a, b) -> once(samples.copyOfRange(a, b), hotwords) }
        return OfflineRecognizerResult(
            parts.map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString(" "),
            parts.flatMap { it.tokens.asList() }.toTypedArray(),
            parts.zip(cuts).flatMap { (r, c) -> r.timestamps.map { it + c.first.toFloat() / AudioCapture.SAMPLE_RATE } }.toFloatArray(),
            parts.first().lang, "", "", parts.flatMap { it.durations.asList() }.toFloatArray(),
        )
    }

    private fun once(samples: FloatArray, hotwords: String?): OfflineRecognizerResult {
        val stream = if (hotwords != null) rec.createStream(hotwords) else rec.createStream()
        try {
            stream.acceptWaveform(EdgePad.padded(samples, edgePad), AudioCapture.SAMPLE_RATE)
            rec.decode(stream)
            val r = rec.getResult(stream)
            if (edgePad <= 0) return r
            return OfflineRecognizerResult(r.text, r.tokens, EdgePad.unshift(r.timestamps, edgePad, samples.size), r.lang, r.emotion, r.event, r.durations)
        } finally {
            stream.release()
        }
    }

    override fun release() = rec.release()
}

class TinyEngine private constructor(private var handle: Long, private val lang: String) : AsrEngine {
    override fun decode(samples: FloatArray, hotwords: String?): OfflineRecognizerResult {
        // B4（12-27）：我的词表当上下文偏向（TinyASR 自己最多取 32 个）；韩语 1811 句普通录音错字 5.95→5.97%，用户加了的词纠回 59/150
        val ctx = hotwords?.split('/')?.map { it.trim() }?.filter { it.isNotEmpty() }?.joinToString(", ")?.ifEmpty { null }
        val raw = if (handle == 0L) null else TinyBridge.nativeDecode(handle, TinyText.louder(samples), lang, ctx)
        val text = raw?.let { TinyText.join(pieces(it.decodeToString())) }.orEmpty()
        return OfflineRecognizerResult(text, emptyArray(), FloatArray(0), lang, "", "", FloatArray(0))
    }

    override fun release() {
        endStream()
        if (handle != 0L) TinyBridge.nativeFree(handle)
        handle = 0L
    }

    // ---- 草稿用流式会话（D-005S 清单 D1）----
    // 原来草稿每 0.5 秒把“从这段开头到现在”整段重认一遍，段越长越慢（20 秒的段每秒录音要 1.7 秒处理器）。
    // 流式会话每次只推新来的那截，已定的词不再重算。真人录音对比（tests/speech_e2e/tiny_stream_bench.py）：
    // 韩语单句（约 7 秒）处理器一样、草稿字错率 8.3%→8.6%；三句连说（约 21 秒）处理器 1.70→0.77 秒/每秒录音、字错率 19.3%→11.6%。
    private var session = 0L
    private var pushed = 0
    private var head: FloatArray? = null
    private var peak = 0f
    private val committed = ArrayList<TinyText.Piece>()
    private var partial: List<TinyText.Piece> = emptyList()

    /**
     * 草稿识别：[samples] 是这段从开头到现在的录音（每次比上次长）。和上次同一段（开头一样、只变长）就只推新来的；
     * 换了一段就重开会话。只给草稿用，正式识别照旧走 [decode]（整段、束搜索，最准）。
     */
    fun draft(samples: FloatArray): OfflineRecognizerResult {
        if (handle == 0L) return decode(samples, null)
        val n = minOf(HEAD, samples.size)
        val h = head
        val same = session != 0L && h != null && samples.size >= pushed && n >= minOf(HEAD, h.size) &&
            (0 until minOf(n, h.size)).all { samples[it] == h[it] }
        if (!same) {
            endStream()
            session = TinyBridge.nativeSessionNew(handle, lang)
            if (session == 0L) return decode(samples, null)
            head = samples.copyOf(n)
        } else if (h!!.size < HEAD && n > h.size) head = samples.copyOf(n)
        if (samples.size > pushed) {
            val chunk = samples.copyOfRange(pushed, samples.size)
            // 和整段识别一样补小声（[TinyText.louder]）：按这段到目前为止的最大峰值算倍数
            for (v in chunk) { val a = kotlin.math.abs(v); if (a > peak) peak = a }
            val gain = TinyText.loudGain(peak)
            if (gain != 1f) for (i in chunk.indices) chunk[i] = (chunk[i] * gain).coerceIn(-1f, 1f)
            TinyBridge.nativeSessionPush(session, chunk)?.let { events(it.decodeToString()) }
            pushed = samples.size
        }
        val text = TinyText.join(committed + partial)
        return OfflineRecognizerResult(text, emptyArray(), FloatArray(0), lang, "", "", FloatArray(0))
    }

    private fun events(json: String) = runCatching {
        val a = JSONArray(json)
        for (i in 0 until a.length()) {
            val e = a.getJSONObject(i)
            when (e.optString("type")) {
                "commit" -> { committed += words(e.optJSONArray("words")); partial = emptyList() }
                "partial" -> partial = words(e.optJSONArray("open")) + words(e.optJSONArray("tail"))
                "replace" -> { committed.clear(); committed += words(e.optJSONArray("words")); partial = emptyList() }
            }
        }
    }

    private fun words(a: JSONArray?): List<TinyText.Piece> =
        if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) }.map { TinyText.Piece(it.getString("text"), it.optBoolean("join")) }

    private fun endStream() {
        if (session != 0L) TinyBridge.nativeSessionFree(session)
        session = 0L; pushed = 0; head = null; peak = 0f
        committed.clear(); partial = emptyList()
    }

    private fun pieces(lines: String): List<TinyText.Piece> = lines.lineSequence().filter { it.isNotBlank() }.flatMap { line ->
        val a = JSONArray(line)
        (0 until a.length()).asSequence().map { a.getJSONObject(it) }.map { TinyText.Piece(it.getString("text"), it.optBoolean("join")) }
    }.toList()

    companion object {
        /** 认“同一段”看开头多少个采样（0.1 秒） */
        private const val HEAD = AudioCapture.SAMPLE_RATE / 10
        /** 加载不了（库不在、模型坏了）返回 null */
        fun load(model: String, vad: String, lang: String, threads: Int): TinyEngine? {
            if (!TinyBridge.available) return null
            val h = TinyBridge.nativeLoad(model, vad, threads)
            return if (h == 0L) null else TinyEngine(h, lang)
        }
    }
}

/**
 * 越南语 Zipformer 一次听太长（18 秒起）时，偶尔整段前半句不出字（真人录音拼的 18～25 秒，个别组漏掉约 70 个词）；
 * 12～16 秒一片切开再认就没有。切口选 10～16 秒之间最安静的 0.1 秒的正中。韩语、老挝语、泰语、日语模型不用切。
 * 和 tests/speech_e2e/app_chain.split_pieces 一致。
 */
object AsrSplit {
    private const val STEP = AudioCapture.SAMPLE_RATE / 10
    /** 一片最长 */
    const val MAX_LEN = 16 * AudioCapture.SAMPLE_RATE
    private const val MIN_CUT = 10 * AudioCapture.SAMPLE_RATE
    /** 不到 0.1 秒的录音不可能有字，越南语 Zipformer 收到它还会报错（原生库报错会让 App 退出）：不送进模型 */
    const val MIN_LEN = STEP
    /** 切完剩下的最后一片至少这么长（D-001DN 12-31：17.0x 秒的段原来会切出零点几秒的尾巴，越南语 Zipformer 照样报错）；
     *  切口只在“后面还剩 ≥1 秒”的范围里挑 */
    const val MIN_TAIL = AudioCapture.SAMPLE_RATE

    /** 切成的 [起, 止) */
    fun pieces(x: FloatArray): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var a = 0
        while (x.size - a > MAX_LEN) {
            var best = Double.MAX_VALUE
            var cut = a + MAX_LEN
            val last = minOf(a + MAX_LEN - STEP, x.size - MIN_TAIL - STEP)
            for (f in a + MIN_CUT..last step STEP) {
                var e = 0.0
                for (i in f until f + STEP) e += x[i].toDouble() * x[i]
                if (e < best) { best = e; cut = f + STEP / 2 }
            }
            out.add(a to cut)
            a = cut
        }
        out.add(a to x.size)
        return out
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

    /** 老挝语再听一遍的结果至少要有这么多个老挝文字符才用（只有噪声时另一个模型冒出来的多是几个字的短句） */
    const val LO_RESCUE_MIN_CHARS = 16

    private fun laoChars(s: String) = s.count { it in '\u0e80'..'\u0eff' }

    /**
     * D-001T 老挝语再听一遍（用户 12-27 选“加上，默认开”）：TinyASR 在吵的即兴说话里两到四成整段不出字，这时换老挝语
     * FastConformer（[com.offlinetranslator.app.model.ModelCatalog.ASR_LO_RESCUE]）再听。每份语料 400 句（安静/外放/嘈杂）：
     * 视频即兴说话 31.5/51.2/62.8% → 30.2/45.3/56.5%，电话口语 12.4/27.7/38.5 → 12.4/26.6/37.1，朗读不变差；
     * 只有噪声的 60 段里出字的段 7 → 10。按估出的信噪比设门槛分不开，所以只看字数。
     * 和 tests/speech_e2e/app_chain.py 的 lo_needs_rescue / lo_rescue_better 一致。
     */
    fun loNeedsRescue(text: String): Boolean = laoChars(text) == 0

    fun loRescueBetter(alt: String): Boolean = laoChars(alt) >= LO_RESCUE_MIN_CHARS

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

    /** 峰值 [peak] 时 [louder] 乘的倍数（流式草稿按到目前为止的最大峰值算，只会越来越小） */
    fun loudGain(peak: Float): Float = if (peak <= 1e-4f || peak >= LOUD_PEAK) 1f else minOf(LOUD_MAX, LOUD_PEAK / peak)

    /** [join] = 和前一片连着写（不看它韩语会变成逐字空格） */
    data class Piece(val text: String, val join: Boolean)

    fun join(pieces: List<Piece>): String =
        pieces.joinToString("") { (if (it.join) "" else " ") + it.text }.trim()
}
