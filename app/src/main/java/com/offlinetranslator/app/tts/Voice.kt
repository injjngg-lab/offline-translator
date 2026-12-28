package com.offlinetranslator.app.tts

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.offlinetranslator.app.ocr.OrtModel
import org.json.JSONObject
import java.io.File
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

/**
 * 泰语男声 Vachana（Piper 式 VITS，63 MB，22.05 kHz）：输入 input [1, n]（符号编号，中间垫 0）、input_lengths [1]、
 * scales [3]（音色随机度、时长倍数、时长随机度），输出波形。读音转换和 MakHam 共用 [ThaiG2p]，只是换一种写法。
 */
internal class VachanaVoice(modelPath: String, threads: Int, private val g2p: ThaiG2p) : Voice {
    private val model = OrtModel(modelPath, threads)

    init {
        if (!model.ok) {
            model.close()
            throw IOException("Vachana 泰语朗读模型加载失败")
        }
    }

    override fun sampleRate(): Int = 22050

    override fun generate(text: String, config: GenerationConfig, onChunk: AudioChunkCallback?): Int {
        var total = 0
        for (part in MakhamVoice.pieces(text)) {
            val ids = g2p.vachanaIds(part)
            if (ids.size <= 3) continue
            val wav = model.runNamed(
                listOf(
                    Triple("input", ids, longArrayOf(1, ids.size.toLong())),
                    Triple("input_lengths", longArrayOf(ids.size.toLong()), longArrayOf(1)),
                    Triple("scales", floatArrayOf(0.667f, 1f / config.speed.coerceIn(0.5f, 2.0f), 0.8f), longArrayOf(3)),
                ),
            )?.first ?: throw IOException("Vachana 泰语朗读合成失败")
            // 原版每段按最大音量拉满；这个模型出来的音量忽大忽小，照做
            var peak = 0f
            for (v in wav) { val a = if (v < 0) -v else v; if (a > peak) peak = a }
            if (peak > 1e-8f) for (i in wav.indices) wav[i] = wav[i] / peak * 0.95f
            total += wav.size
            if (onChunk != null && onChunk(wav) == 0) break
        }
        return total
    }

    override fun release() = model.close()
}

/**
 * 英语 nano-edge（Kokoro 蒸馏的 330 万参数小模型，24 kHz，Apache-2.0）：三个小模型接力——
 * text_encoder（读音符号 + 词性 + 音色 → 每个音多长）→ text_frames（展开成一帧帧的音高、响度）→ decoder（出波形）。
 * 气声用的随机数和气泡音的慢起伏不在模型里，照原仓库 onnx_tts.py 在外面算好喂进去。
 * [dir] 里是模型、音色表 voices.safetensors、config.json 和读音转换的数据；[voice] 每次合成时问一次（男声/女声）。
 */
internal class NanoEdgeVoice(dir: File, cache: File, threads: Int, private val voice: () -> String) : Voice {
    private val g2p = EnG2p(dir, cache)
    private val voices = SafeTensors(File(dir, "voices.safetensors"))
    private val vocab = HashMap<Char, Long>()
    private val tagset = HashMap<String, Long>()
    private val models = ArrayList<OrtModel>()
    private val encoder: OrtModel
    private val frames: OrtModel
    private val decoder: OrtModel

    init {
        val cfg = JSONObject(File(dir, "config.json").readText(Charsets.UTF_8))
        cfg.getJSONObject("vocab").let { o -> for (k in o.keys()) if (k.length == 1) vocab[k[0]] = o.getLong(k) }
        cfg.getJSONObject("tags").let { o -> for (k in o.keys()) tagset[k] = o.getLong(k) }
        fun open(name: String): OrtModel {
            val m = OrtModel(File(dir, name).path, threads)
            models += m
            if (!m.ok) {
                release()
                throw IOException("nano-edge 英语朗读模型加载失败：$name")
            }
            return m
        }
        encoder = open("text_encoder.onnx")
        frames = open("text_frames.onnx")
        decoder = open("decoder.onnx")
    }

    override fun sampleRate(): Int = 24000

    override fun generate(text: String, config: GenerationConfig, onChunk: AudioChunkCallback?): Int {
        val pack = voice().let { if (it in voices.names()) it else DEFAULT_VOICE }
        val rows = voices.shape(pack)[0]
        val speed = floatArrayOf(config.speed.coerceIn(0.5f, 2.0f))
        var total = 0
        for (part in pieces(text)) {
            for (chunk in g2p.chunks(part)) {
                val (ids, tags) = g2p.modelInput(chunk, vocab, tagset) ?: continue
                if (ids.size < 3) continue
                // 音色向量按这段有多少个音来挑（Kokoro 的做法）
                val style = voices.row(pack, minOf(ids.size - 3, rows - 1))
                val wav = synth(ids, tags, style, speed) ?: throw IOException("nano-edge 英语朗读合成失败")
                total += wav.size
                if (onChunk != null && onChunk(wav) == 0) return total
            }
        }
        return total
    }

    /** 测试用：这句话交给模型的读音符号和各词词性，写法和电脑对照版 tests/bench/en_g2p.py 输出的前两栏相同 */
    internal fun describe(text: String): String =
        g2p.chunks(text).joinToString(" || ") { c -> c.phonemes + " ## " + c.tokens.joinToString(" ") { it.tag } }

    private fun synth(ids: LongArray, tags: LongArray, style: FloatArray, speed: FloatArray): FloatArray? {
        val n = ids.size.toLong()
        val styleShape = longArrayOf(1, style.size.toLong())
        val e = encoder.runMulti(
            listOf(
                Triple("ids", ids, longArrayOf(1, n)), Triple("tags", tags, longArrayOf(1, n)),
                Triple("style", style, styleShape), Triple("speed", speed, longArrayOf(1)),
            ),
            listOf("hidden", "feat", "dur"),
        ) ?: return null
        val dur = LongArray(e[2].first.size) { e[2].first[it].toLong() }
        val nFrames = dur.sum().toInt()
        if (nFrames <= 0) return FloatArray(0)
        val f = frames.runMulti(
            listOf(
                Triple("hidden", e[0].first, e[0].second.copyOf(3)), Triple("feat", e[1].first, e[1].second.copyOf(3)),
                Triple("dur", dur, longArrayOf(1, dur.size.toLong())), Triple("style", style, styleShape),
                Triple("frames", FloatArray(nFrames), longArrayOf(nFrames.toLong())),
            ),
            listOf("asr", "f0", "energy"),
        ) ?: return null
        val len = f[1].second[1].toInt() * 300
        val rnd = java.util.Random(0)
        val noise = FloatArray(len) { rnd.nextGaussian().toFloat() }
        return decoder.runMulti(
            listOf(
                Triple("asr", f[0].first, f[0].second.copyOf(3)), Triple("f0", f[1].first, f[1].second.copyOf(2)),
                Triple("energy", f[2].first, f[2].second.copyOf(2)), Triple("style", style, styleShape),
                Triple("noise", noise, longArrayOf(1, len.toLong())), Triple("jitter", creakJitter(len), longArrayOf(1, len.toLong())),
            ),
            listOf("audio"),
        )?.get(0)?.first
    }

    override fun release() {
        models.forEach { it.close() }
    }

    companion object {
        const val DEFAULT_VOICE = "af_heart"
        const val MALE_VOICE = "am_michael"
        private const val MIN_PIECE = 30
        private val ABBR = setOf("mr", "mrs", "ms", "dr", "st", "vs", "etc", "no", "prof", "sr", "jr", "mt", "e.g", "i.e", "a.m", "p.m", "u.s")

        /**
         * 白噪声低通到 25 Hz 的慢曲线（原版用 FFT 做）：等价于 25 Hz 以下各频率的正弦波配上随机幅度相加。
         * 曲线很慢，每 80 个采样点算一个值，中间连直线。
         */
        internal fun creakJitter(len: Int, sr: Int = 24000, bw: Double = 25.0): FloatArray {
            val out = FloatArray(len)
            if (len == 0) return out
            val rnd = java.util.Random(1)
            val k = (bw * len / sr).toInt()
            val dc = rnd.nextGaussian() / kotlin.math.sqrt(len.toDouble())
            val amp = kotlin.math.sqrt(2.0 / len)
            val a = DoubleArray(k) { rnd.nextGaussian() * amp }
            val b = DoubleArray(k) { rnd.nextGaussian() * amp }
            val step = 80
            val pts = (len + step - 1) / step + 1
            val v = DoubleArray(pts)
            for (p in 0 until pts) {
                val t = 2.0 * Math.PI * (p * step) / len
                var s = dc
                for (j in 0 until k) s += a[j] * kotlin.math.cos(t * (j + 1)) - b[j] * kotlin.math.sin(t * (j + 1))
                v[p] = s
            }
            for (i in 0 until len) {
                val p = i / step
                val w = (i % step) / step.toDouble()
                out[i] = (v[p] * (1 - w) + v[p + 1] * w).toFloat()
            }
            return out
        }

        /** 按句子切开，前一句合成完就能先播；缩写（Dr. U.S. 3.14）后面的点不算句子结束，太短的不单独成段 */
        internal fun pieces(text: String): List<String> {
            val out = ArrayList<String>()
            var start = 0
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\n' || ((c == '.' || c == '!' || c == '?' || c == '…') && i + 1 < text.length && text[i + 1] == ' ')) {
                    var j = i + 1
                    while (j < text.length && text[j] == ' ') j++
                    val word = text.substring(start, i).substringAfterLast(' ').trimStart('"', '“', '(', '\'').lowercase()
                    val next = if (j < text.length) text[j] else ' '
                    val ok = c != '.' || (word !in ABBR && !(word.length == 1 && word[0].isLetter()) && (next.isUpperCase() || next.isDigit() || next in "\"“'‘("))
                    if (c == '\n' || (ok && i + 1 - start >= MIN_PIECE)) {
                        val piece = text.substring(start, i + 1).trim()
                        if (piece.isNotEmpty()) out += piece
                        start = i + 1
                    }
                }
                i++
            }
            val tail = text.substring(start).trim()
            if (tail.isNotEmpty()) {
                if (tail.length < 8 && out.isNotEmpty()) out[out.size - 1] = out.last() + " " + tail else out += tail
            }
            return out
        }
    }
}

/**
 * 越南语 VietTiny（Chotu-TTS v0.3 改的 600 多万参数小模型，Apache-2.0，24 kHz，男女多个音色）：
 * 先让节奏模型把整段读一遍（每个音多长、哪里停顿），再由主模型一小段一小段往外出声音——第一段只有两个音，
 * 所以开口很快；段与段之间的记忆（十一个状态）每次带出来、下次喂回去。读音转换在 [ViG2p]。
 * [dir] 里是两个模型、vocab.json、读音词典 lexicon.txt.gz、猜生词读音的 letters.onnx 和各音色的 .bin。
 */
internal class VietTinyVoice(dir: File, threads: Int, private val voice: () -> String) : Voice {
    private val vocab = HashMap<Char, Long>()
    private val voices = HashMap<String, FloatArray>()
    private val models = ArrayList<OrtModel>()
    private val model: OrtModel
    private val rhythm: OrtModel
    private val letters: OrtModel?
    private val g2p: ViG2p

    init {
        JSONObject(File(dir, "vocab.json").readText(Charsets.UTF_8)).let { o -> for (k in o.keys()) if (k.length == 1) vocab[k[0]] = o.getLong(k) }
        dir.listFiles { f -> f.name.endsWith(".bin") }?.forEach { f ->
            val bb = java.nio.ByteBuffer.wrap(f.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            voices[f.name.removeSuffix(".bin")] = FloatArray(bb.remaining() / 4) { bb.getFloat(it * 4) }
        }
        if (voices.isEmpty()) throw IOException("VietTiny 越南语朗读模型缺少音色文件")
        fun open(name: String, n: Int): OrtModel {
            val m = OrtModel(File(dir, name).path, n)
            models += m
            if (!m.ok) {
                release()
                throw IOException("VietTiny 越南语朗读模型加载失败：$name")
            }
            return m
        }
        model = open("viettiny_int8.onnx", threads)
        rhythm = open("viettiny_rhythm.onnx", 1)   // 原版也只给它一个线程：再开一池等着的线程反而拖慢主模型
        // 猜生词读音的小模型是锦上添花：加载不了就用词典碎片拼
        letters = File(dir, "letters.onnx").takeIf { it.exists() }?.let { f -> OrtModel(f.path, 1).also { models += it }.takeIf { it.ok } }
        g2p = File(dir, "lexicon.txt.gz").inputStream().use { ViG2p(it, ::guessSounds) }
    }

    private fun guessSounds(word: String): String? {
        val m = letters ?: return null
        val ids = LongArray(word.length) { ViG2p.LETTERS.indexOf(word[it]).coerceAtLeast(0).toLong() }
        val out = m.runMulti(listOf(Triple("letters", ids, longArrayOf(1, ids.size.toLong()))), listOf("sounds"))?.get(0) ?: return null
        return ViG2p.decodeLetters(out.first, out.second[1].toInt(), out.second[2].toInt(), g2p.sounds)
    }

    override fun sampleRate(): Int = 24000

    /** 测试用：写成词之后的样子 ## 各句读音符号，写法和电脑对照版 tests/bench/vi_g2p.py 的输出相同 */
    internal fun describe(text: String): String = g2p.normalize(text) + " ## " + g2p.phonemes(text).joinToString(" | ")

    override fun generate(text: String, config: GenerationConfig, onChunk: AudioChunkCallback?): Int {
        val vec = voices[voice()] ?: voices[DEFAULT_VOICE] ?: voices.values.first()
        // 模型本身没有语速开关：把节奏模型给的每个音的时长（对数）整体挪一下，实测 1.2 倍出来约 1.15 倍、1.5 倍约 1.43 倍
        val shift = kotlin.math.ln(config.speed.coerceIn(0.5f, 2.0f))
        var total = 0
        var first = true
        for (p in passages(g2p.phonemes(text))) {
            if (!first) {
                val gap = FloatArray((sampleRate() * PAUSE).toInt())
                total += gap.size
                if (onChunk != null && onChunk(gap) == 0) return total
            }
            first = false
            val ids = LongArray(p.length + 2)
            var n = 1
            for (c in p) vocab[c]?.let { ids[n++] = it }
            val (count, go) = synth(ids.copyOf(n + 1), vec, shift, onChunk)
            total += count
            if (!go) return total
        }
        return total
    }

    /** 一段读音编号 → 声音，一小段一小段交给 [onChunk]；返回（采样点数，是否继续） */
    private fun synth(ids: LongArray, vec: FloatArray, shift: Float, onChunk: AudioChunkCallback?): Pair<Int, Boolean> {
        val n = ids.size
        val vecShape = longArrayOf(1, vec.size.toLong())
        val r = rhythm.runMulti(
            listOf(Triple("phonemes", ids, longArrayOf(1, n.toLong())), Triple("voice_vec", vec, vecShape)), listOf("hint", "log_dur"),
        ) ?: throw IOException("VietTiny 越南语朗读合成失败（节奏）")
        val hint = r[0].first
        val d = r[0].second[2].toInt()
        val logDur = r[1].first
        if (shift != 0f) for (i in logDur.indices) logDur[i] -= shift
        val data = arrayOfNulls<Any>(STATES.size)
        val shapes = arrayOfNulls<LongArray>(STATES.size)
        for ((i, st) in STATES.withIndex()) {
            val size = st.shape.fold(1L) { a, b -> a * b }.toInt()
            data[i] = if (st.int) LongArray(size) else FloatArray(size)
            shapes[i] = st.shape
        }
        val outNames = listOf("audio_chunk") + STATES.map { "new_" + it.name }
        var total = 0
        var pos = 0
        var chunk = 2
        while (pos < n) {
            val commit = minOf(chunk, n - pos)
            val w = minOf(n, pos + commit + LOOKAHEAD) - pos
            val inputs = ArrayList<Triple<String, Any, LongArray>>(5 + STATES.size)
            inputs += Triple("phoneme_chunk", ids.copyOfRange(pos, pos + w), longArrayOf(1, w.toLong()))
            inputs += Triple("voice_vec", vec, vecShape)
            inputs += Triple("commit_len", longArrayOf(commit.toLong()), longArrayOf(1))
            inputs += Triple("hint", hint.copyOfRange(pos * d, (pos + w) * d), longArrayOf(1, w.toLong(), d.toLong()))
            inputs += Triple("log_dur", logDur.copyOfRange(pos, pos + w), longArrayOf(1, w.toLong()))
            for ((i, st) in STATES.withIndex()) inputs += Triple(st.name, data[i]!!, shapes[i]!!)
            val out = model.runMulti(inputs, outNames) ?: throw IOException("VietTiny 越南语朗读合成失败")
            for ((i, st) in STATES.withIndex()) {
                val (v, shape) = out[i + 1]
                data[i] = if (st.int) LongArray(v.size) { v[it].toLong() } else v
                shapes[i] = shape.copyOf(st.shape.size)
            }
            pos += commit
            chunk += 8
            val audio = out[0].first
            if (audio.isNotEmpty()) {
                total += audio.size
                if (onChunk != null && onChunk(audio) == 0) return total to false
            }
        }
        return total to true
    }

    override fun release() {
        models.forEach { it.close() }
    }

    private class State(val name: String, val int: Boolean, vararg dims: Long) {
        val shape: LongArray = dims
    }

    companion object {
        /** 男声（盲听时用户听的就是它）和女声：这两个音色额外学过讲故事的节奏，原仓库说它俩最自然 */
        const val DEFAULT_VOICE = "hai_dang"
        const val FEMALE_VOICE = "ngoc_huyen"
        private const val LOOKAHEAD = 160   // 主模型每段往后多看 160 个音，句尾的语调才跟得上
        private const val PASSAGE = 330     // 一口气念的音数上限（训练时的段落长度）
        private const val PAUSE = 0.2f      // 两段之间停多少秒

        /** 主模型段与段之间的记忆：名字、是不是整数、起始形状（全 0）。输出叫 new_<名字>，形状不变 */
        private val STATES = listOf(
            State("enc_kv", false, 4, 2, 1, 4, 60, 24), State("dec_kv", false, 4, 2, 1, 4, 122, 40), State("enc_pos", true, 1),
            State("dec_pos", true, 1), State("feat_buf", false, 1, 1, 88), State("stem_buf", false, 1, 88, 2),
            State("conv_buf", false, 1, 256, 44), State("phase_state", false, 1), State("pulse_buf", false, 1, 450),
            State("noise_buf", false, 1, 2550), State("ola_buf", false, 1, 2, 900),
        )

        /** 相邻的短句并成一段念，语气才连得上 */
        internal fun passages(sentences: List<String>): List<String> {
            val out = ArrayList<String>()
            for (s in sentences) {
                if (out.isNotEmpty() && out.last().length + 1 + s.length <= PASSAGE) out[out.size - 1] = out.last() + " " + s else out += s
            }
            return out
        }
    }
}
