package com.offlinetranslator.app

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.view.ViewTreeObserver
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.mt.LlamaBridge
import com.offlinetranslator.app.mt.OfflineTranslator
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 性能基准：用真实模型多次测量取中位数，结果写成 JSON（files/ci/perf/perf-results.json），
 * 每项指标同时打到 logcat（标签 PERF）。CI 取回后由 tests/ci/perf_report.py 对照 tests/perf/budgets.json 出报告。
 *
 * 测的是 App 自己的类（SpeechRecognizer / OfflineTranslator / sherpa-onnx 朗读引擎），不改 App 主代码。
 * 模型准备方式与 OnDeviceTest 相同：CI 先放进 files/ci/models，这里搬进 App 的模型目录（已搬过则跳过）。
 *
 * 指标名与 budgets.json 的键一一对应，改名要两边一起改。
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PerfBenchmarkTest {
    companion object {
        private const val TAG = "PERF"
        /** 一般项目重复次数 */
        private const val REPEATS = 5
        /** 翻译模型加载、翻译各轮比较慢，少测几次 */
        private const val MT_REPEATS = 3
        /** App 启动次数 */
        private const val LAUNCH_REPEATS = 5

        private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
        private val ci get() = File(app.filesDir, "ci")
        private val testdata get() = File(ci, "testdata")
        private val resultFile get() = File(ci, "perf/perf-results.json")

        /** 识别线程数上限与 App 里一致（ConversationController；小转写器内部仍最多 2 线程） */
        private val asrThreads get() = SpeechRecognizer.threadCap(app.settings.threads)
        /** 朗读线程数与 App 里一致（ConversationController 给 Speaker 的是 2） */
        private const val TTS_THREADS = 2

        private val metrics = LinkedHashMap<String, JSONObject>()
        private val notes = ArrayList<String>()
        private var pss: PssSampler? = null

        private fun log(msg: String) = android.util.Log.i(TAG, msg)

        /** 逐个文件搬（复制后删源文件），与 OnDeviceTest 相同 */
        private fun moveTree(from: File, to: File) {
            if (from.isDirectory) {
                to.mkdirs()
                from.listFiles()?.forEach { moveTree(it, File(to, it.name)) }
                from.delete()
            } else if (!from.renameTo(to)) {
                from.copyTo(to, overwrite = true); from.delete()
            }
        }

        @BeforeClass @JvmStatic
        fun setUp() {
            val s = app.settings
            s.myLang = Lang.ZH
            s.partnerLang = Lang.EN
            s.speakEnabled = false
            s.onlineEnabled = false
            s.threads = 4
            // CI 只准备标准档模型（高质量档的大模型不进 CI）
            s.qualityTier = QualityTier.STANDARD
            // 单独运行本类时模型还在 files/ci/models；先跑过 OnDeviceTest 的话已经搬好了
            File(ci, "models").listFiles()?.forEach { moveTree(it, File(app.models.root, it.name)) }
            listOf(ModelCatalog.VAD, ModelCatalog.ASR_SENSEVOICE,
                ModelCatalog.TTS_SUPERTONIC, ModelCatalog.mtPack(s.mtModelUrl)).forEach {
                assertTrue("CI 没有放好模型：${it.id}", app.models.isInstalled(it))
            }
            resultFile.parentFile?.mkdirs()
            resultFile.delete()
            pss = PssSampler(300).also { it.start() }
            log("开始性能基准：threads=${s.threads} asrThreads=$asrThreads cpus=${Runtime.getRuntime().availableProcessors()}")
        }

        @AfterClass @JvmStatic
        fun tearDown() {
            pss?.let { p ->
                p.stop()
                record("pss_peak_mb", "MB", listOf(p.peakKb / 1024.0), "整个基准过程中本进程 PSS 峰值（含测试代码本身）")
                p.phasePeaksKb.forEach { (phase, kb) -> metricExtra("pss_peak_mb", "phase_$phase", round1(kb / 1024.0)) }
            }
            writeResults()
            log("性能基准结束，结果：${resultFile.path}")
        }

        // ---------- 计时与记录 ----------

        private fun <T> timed(block: () -> T): Pair<T, Double> {
            val t = System.nanoTime()
            val r = block()
            return r to (System.nanoTime() - t) / 1e6
        }

        private fun round1(x: Double) = Math.round(x * 10.0) / 10.0
        private fun round3(x: Double) = Math.round(x * 1000.0) / 1000.0

        fun median(xs: List<Double>): Double {
            require(xs.isNotEmpty())
            val s = xs.sorted()
            val m = s.size / 2
            return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
        }

        /** 记一项指标：value 为中位数，同时保留每次的原始值和第一次的值（第一次通常最慢，反映首次使用体验） */
        private fun record(name: String, unit: String, samples: List<Double>, note: String = "") {
            val r: (Double) -> Double = if (unit == "x") { x -> round3(x) } else { x -> round1(x) }
            val o = JSONObject()
                .put("value", r(median(samples)))
                .put("unit", unit)
                .put("samples", JSONArray(samples.map(r)))
                .put("first", r(samples.first()))
            if (note.isNotEmpty()) o.put("note", note)
            synchronized(metrics) { metrics[name] = o }
            log("metric $name=${o.get("value")}$unit samples=${o.get("samples")}")
        }

        private fun metricExtra(name: String, key: String, value: Any) {
            synchronized(metrics) { metrics[name]?.put(key, value) }
        }

        private fun note(msg: String) {
            synchronized(notes) { notes += msg }
            log("note $msg")
        }

        private fun isEmulator(): Boolean =
            Build.FINGERPRINT.startsWith("generic") || Build.FINGERPRINT.contains("emulator") ||
                Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish") ||
                Build.PRODUCT.contains("sdk") || Build.MODEL.contains("Emulator") || Build.MODEL.contains("SDK built for")

        private fun deviceInfo(): JSONObject {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            return JSONObject()
                .put("model", Build.MODEL)
                .put("manufacturer", Build.MANUFACTURER)
                .put("sdk", Build.VERSION.SDK_INT)
                .put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "")
                .put("cpus", Runtime.getRuntime().availableProcessors())
                .put("total_ram_mb", mi.totalMem / (1024 * 1024))
                .put("is_emulator", isEmulator())
                .put("mt_threads", app.settings.threads)
                .put("asr_threads", asrThreads)
                .put("llama_backend", LlamaBridge.backendInfo)
        }

        /** 每个测试结束都写一次，中途崩溃也能拿到已测的部分 */
        @Synchronized
        private fun writeResults() {
            val m = JSONObject()
            synchronized(metrics) { metrics.forEach { (k, v) -> m.put(k, v) } }
            val json = JSONObject()
                .put("schema", 1)
                .put("source", "PerfBenchmarkTest")
                .put("timestamp_ms", System.currentTimeMillis())
                .put("device", deviceInfo())
                .put("metrics", m)
                .put("notes", JSONArray(synchronized(notes) { notes.toList() }))
            val text = json.toString()
            resultFile.parentFile?.mkdirs()
            resultFile.writeText(text)
            // logcat 单条有长度上限，分段输出；CI 取不到文件时可以从日志拼回来
            val chunks = text.chunked(3000)
            chunks.forEachIndexed { i, c -> log("json ${i + 1}/${chunks.size} $c") }
        }

        // ---------- 模型构建（与 App 里的配置一致） ----------

        private fun buildVad(): Vad {
            val f = app.models.findFile(ModelCatalog.VAD) { it.name.endsWith(".onnx") }
                ?: throw IOException("缺少 VAD 模型文件")
            val cfg = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(model = f.path, threshold = 0.5f,
                    minSilenceDuration = 0.7f, minSpeechDuration = 0.25f, windowSize = 512, maxSpeechDuration = 25f),
                sampleRate = 16000,
                numThreads = 1,
            )
            return Vad(assetManager = null, config = cfg)
        }

        /** 英/日/越朗读引擎（Supertonic），配置照抄 Speaker；Speaker.engineFor 是私有的，这里自己建 */
        private fun buildSupertonic(): OfflineTts {
            val pack = ModelCatalog.TTS_SUPERTONIC
            fun f(name: String) = app.models.findFile(pack) { it.name == name }?.path ?: throw IOException("朗读模型缺少 $name")
            fun onnx(prefix: String) = app.models.findOnnx(pack, prefix)?.path ?: throw IOException("朗读模型缺少 $prefix")
            val cfg = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    supertonic = OfflineTtsSupertonicModelConfig(
                        durationPredictor = onnx("duration_predictor"),
                        textEncoder = onnx("text_encoder"),
                        vectorEstimator = onnx("vector_estimator"),
                        vocoder = onnx("vocoder"),
                        ttsJson = f("tts.json"),
                        unicodeIndexer = f("unicode_indexer.bin"),
                        voiceStyle = f("voice.bin"),
                    ),
                    numThreads = TTS_THREADS,
                ),
            )
            return OfflineTts(assetManager = null, config = cfg)
        }

        /** 读测试录音为 16kHz 单声道浮点（复用 OnDeviceTest 的实现） */
        private fun wav(name: String): FloatArray? =
            File(testdata, name).takeIf { it.exists() }?.let { OnDeviceTest.readWav16k(it) }
    }

    /** 后台定时采样本进程 PSS，记录总峰值和各阶段峰值 */
    private class PssSampler(private val intervalMs: Long) {
        @Volatile var peakKb = 0L
            private set
        @Volatile var phase = "setup"
        val phasePeaksKb = ConcurrentHashMap<String, Long>()
        @Volatile private var running = true
        private val thread = Thread({
            while (running) {
                sample()
                try { Thread.sleep(intervalMs) } catch (e: InterruptedException) { break }
            }
        }, "perf-pss").apply { isDaemon = true }

        fun start() = thread.start()

        @Synchronized
        fun sample(): Long {
            val kb = Debug.getPss()
            if (kb > peakKb) peakKb = kb
            val p = phase
            if (kb > (phasePeaksKb[p] ?: 0L)) phasePeaksKb[p] = kb
            return kb
        }

        fun stop() {
            running = false
            thread.interrupt()
            thread.join(3000)
            sample()
        }
    }

    private fun phase(name: String) {
        pss?.let { it.sample(); it.phase = name; it.sample() }
    }

    // ---------- 测试 ----------

    /** 各模型加载时间：每次新建再释放，取中位数 */
    /** 固定用标准档（CI 只有标准档模型） */
    private fun newRecognizer() = SpeechRecognizer(app.models, { QualityTier.STANDARD }) { asrThreads }

    @Test
    fun a_modelLoadTimes() {
        phase("load")
        // VAD
        val vad = (1..REPEATS).map {
            val (v, ms) = timed { buildVad() }
            v.release(); ms
        }
        record("load_vad_ms", "ms", vad, "Silero VAD 新建耗时")

        // 识别：普通话标准档（正式识别的小米 Zipformer + 草稿用的 SenseVoice，按下说话前都要加载）
        val zh = (1..REPEATS).map { i ->
            val rec = newRecognizer()
            val (_, ms) = timed { rec.preload(Lang.ZH) }
            pss?.sample()
            // preload 会吞掉异常，最后一次用 1 秒静音确认确实加载成功（失败会抛异常）
            if (i == REPEATS) rec.recognize(Lang.ZH, FloatArray(16000))
            rec.release(); ms
        }
        record("load_asr_zh_ms", "ms", zh, "普通话识别模型加载耗时（小米 Zipformer + 草稿用的 SenseVoice）")

        // 只加载 SenseVoice（草稿、判断语种都用它）：拿一秒静音出一次草稿
        val sv = (1..REPEATS).map {
            val rec = newRecognizer()
            val (_, ms) = timed { rec.recognizeDraft(Lang.ZH, FloatArray(16000)) }
            rec.release(); ms
        }
        record("load_asr_sensevoice_ms", "ms", sv, "SenseVoice 识别模型加载耗时")

        // 识别：越南语（CI 有就测）
        if (app.models.isInstalled(ModelCatalog.ASR_VI)) {
            val vi = (1..REPEATS).map { i ->
                val rec = newRecognizer()
                val (_, ms) = timed { rec.preload(Lang.VI) }
                if (i == REPEATS) rec.recognize(Lang.VI, FloatArray(16000))
                rec.release(); ms
            }
            record("load_asr_vi_ms", "ms", vi, "越南语识别模型加载耗时")
        } else note("没有越南语识别模型，跳过 load_asr_vi_ms")

        // 朗读：Supertonic（英日越）
        val tts = (1..REPEATS).map {
            val (t, ms) = timed { buildSupertonic() }
            pss?.sample()
            t.release(); ms
        }
        record("load_tts_en_ms", "ms", tts, "Supertonic 朗读模型加载耗时（英语等）")

        // 翻译：llama.cpp 加载 Hy-MT2 gguf。计算库初始化只发生一次，单独记
        val (_, initMs) = timed { LlamaBridge.ensureInit() }
        log("llama 计算库初始化 ${round1(initMs)} ms：${LlamaBridge.backendInfo}")
        val mt = OfflineTranslator(app.models, app.settings)
        val mtLoad = (1..MT_REPEATS).map {
            val (_, ms) = timed { mt.ensureLoaded() }
            pss?.sample()
            mt.release(); ms
        }
        record("load_mt_ms", "ms", mtLoad, "翻译模型加载耗时（第二次起文件已在系统缓存里，first 字段更接近开机后首次）")
        writeResults()
    }

    /** 识别一段测试录音的耗时与实时率（耗时 ÷ 录音时长，越小越好） */
    @Test
    fun b_recognition() {
        phase("asr")
        val rec = newRecognizer()
        rec.preload(Lang.EN)
        rec.preload(Lang.ZH)
        try {
            var any = false
            for ((name, lang) in listOf("en.wav" to Lang.EN, "zh.wav" to Lang.ZH, "ja.wav" to Lang.JA)) {
                val samples = wav(name) ?: continue
                any = true
                val audioMs = samples.size / 16.0
                val first = rec.recognize(lang, samples)  // 预热一次，不计入
                assertTrue("识别结果为空：$name", first.isNotBlank())
                val times = (1..REPEATS).map { timed { rec.recognize(lang, samples) }.second }
                val tag = name.removeSuffix(".wav")
                if (lang == Lang.EN) {
                    record("asr_decode_ms", "ms", times, "识别 en.wav（${round1(audioMs)} ms 录音）耗时，即说完到出字")
                    metricExtra("asr_decode_ms", "audio_ms", round1(audioMs))
                    record("asr_rtf", "x", times.map { it / audioMs }, "识别实时率 = 耗时 ÷ 录音时长（en.wav）")
                } else {
                    record("asr_decode_${tag}_ms", "ms", times, "识别 $name（${round1(audioMs)} ms 录音）耗时")
                }
                log("ASR $name -> $first")
            }
            assertTrue("没有找到测试录音", any)
        } finally {
            rec.release()
        }
        enNoisyFirstSentence()
        writeResults()
    }

    /**
     * D-001E 提速：英语标准档只预加载 VoxNexus 时，第一句吵的英语（信噪比 < 12 dB 走 SenseVoice）要现场加载 SenseVoice。
     * 六语线 D-012L（PR #48）让 preload 把备用模型一起加载并预热。这里量“新建识别器 → preload(EN) → 第一句加噪英语”的识别耗时；
     * 改前这一句还要再加上 load_asr_sensevoice_ms。
     */
    private fun enNoisyFirstSentence() {
        val clean = wav("en.wav") ?: return
        // D-002E：吵时的模型是 Cohere 2.0（2.2 GB，模拟器放不下，不进 CI），模拟器上走兜底的 Parakeet Unified 0.6B，量的是它；Cohere 的速度看真机
        if (!app.models.isInstalled(ModelCatalog.ASR_EN_VNX) || !app.models.isInstalled(ModelCatalog.ASR_EN_COHERE_NANO)) {
            note("没有 VoxNexus 或 Cohere Nano，跳过 asr_en_noisy_first_ms"); return
        }
        val rnd = java.util.Random(20261220)
        var p = 0.0
        for (v in clean) p += v * v
        val amp = Math.sqrt(p / clean.size / Math.pow(10.0, 0.5))   // 约 5 dB 白噪声
        val noisy = FloatArray(clean.size + 16000) { i ->
            val s = if (i >= 16000) clean[i - 16000] else 0f       // 前面 1 秒只有底噪（App 也往前补 1 秒）
            (s + amp * rnd.nextGaussian()).toFloat()
        }
        val snr = com.offlinetranslator.app.asr.AudioSnr.estimate(noisy)
        val times = (1..REPEATS).map {
            val rec = newRecognizer()
            rec.preload(Lang.EN)
            val ms = timed { rec.recognize(Lang.EN, noisy) }.second
            rec.release(); ms
        }
        record("asr_en_noisy_first_ms", "ms", times,
            "新建识别器并 preload(EN) 后第一句加噪英语（估计信噪比 $snr dB，走 Cohere Nano，D-004E）的识别耗时；preload 不带它时这句还要再加一次加载")
    }

    /** 翻译：短句、中等句各 3 句，每轮记总耗时；同时用逐字回调记首字时间 */
    @Test
    fun c_translation() = runBlocking {
        phase("mt")
        val short = listOf(
            Triple("Where is the restroom?", Lang.EN, Lang.ZH),
            Triple("这个多少钱？", Lang.ZH, Lang.EN),
            Triple("Thank you very much.", Lang.EN, Lang.ZH),
        )
        val medium = listOf(
            Triple("Excuse me, could you tell me how to get to the train station from here?", Lang.EN, Lang.ZH),
            Triple("我想订一间今晚的双人房，最好能看到海景，含早餐。", Lang.ZH, Lang.EN),
            Triple("The restaurant is closed on Mondays, but you can come back tomorrow after six.", Lang.EN, Lang.ZH),
        )
        val mt = OfflineTranslator(app.models, app.settings)
        mt.ensureLoaded()
        try {
            // 一句话的耗时与首字时间（首字 = 第一次收到非空的部分译文）
            suspend fun one(text: String, from: Lang, to: Lang): Pair<Double, Double?> {
                val t0 = System.nanoTime()
                val firstAt = AtomicLong(0L)
                // TODO: translateStreaming 合并后改用它的首字回调测首字时间，这里暂用 translate 的逐字回调
                val out = mt.translate(text, from, to) { if (it.isNotBlank()) firstAt.compareAndSet(0L, System.nanoTime()) }
                val total = (System.nanoTime() - t0) / 1e6
                assertTrue("译文为空：$from->$to $text", out.isNotBlank())
                log("MT $from->$to ${round1(total)} ms: $text => $out")
                val f = firstAt.get().takeIf { it != 0L }?.let { (it - t0) / 1e6 }
                return total to f
            }

            // 模型刚加载完的第一句（含首次计算的额外开销），单独记录，不计入中位数
            val (warm, warmFirst) = one("Good morning.", Lang.EN, Lang.ZH)
            record("mt_first_call_ms", "ms", listOf(warm), "模型加载后第一句（短句）翻译耗时，含首次计算开销")
            warmFirst?.let { metricExtra("mt_first_call_ms", "first_token_ms", round1(it)) }

            val shortTotals = ArrayList<Double>()
            val mediumTotals = ArrayList<Double>()
            val shortFirst = ArrayList<Double>()
            val mediumFirst = ArrayList<Double>()
            repeat(MT_REPEATS) {
                var sum = 0.0
                for ((text, from, to) in short) {
                    val (t, f) = one(text, from, to); sum += t; f?.let { shortFirst += it }
                }
                shortTotals += sum
                sum = 0.0
                for ((text, from, to) in medium) {
                    val (t, f) = one(text, from, to); sum += t; f?.let { mediumFirst += it }
                }
                mediumTotals += sum
                pss?.sample()
            }
            record("mt_short_total_ms", "ms", shortTotals, "3 个短句翻译总耗时（每轮一个样本）")
            record("mt_medium_total_ms", "ms", mediumTotals, "3 个中等长度句子翻译总耗时（每轮一个样本）")
            if (shortFirst.isNotEmpty()) {
                record("mt_first_token_ms", "ms", shortFirst, "短句译文首字时间（逐字回调第一次出字）")
            } else note("翻译没有触发逐字回调，未测到首字时间")
            if (mediumFirst.isNotEmpty()) {
                record("mt_first_token_medium_ms", "ms", mediumFirst, "中等句子译文首字时间")
            }
        } finally {
            mt.release()
        }
        writeResults()
    }

    /**
     * D-014 提速：看上下文的打分小模型和翻译第一段并行（OfflineTranslator.SPECULATE_PLAN）开/关各跑一遍同样 8 句英语普通对话，
     * 记流式译文首字时间和整句时间。两遍之间清掉成人语境状态，保证每句的打分输入一样。打分小模型没装上就只记一条说明。
     */
    @Test
    fun c2_scorerOverlap() = runBlocking {
        phase("mt-spec")
        com.offlinetranslator.app.mt.ContextScorerLoader.loadIfInstalled(app, app.models)
        if (com.offlinetranslator.app.mt.ContextScorer.current?.enabled("en") != true) {
            note("打分小模型没装上，不测并行提速")
            writeResults()
            return@runBlocking
        }
        val lines = listOf(
            "Hey, sorry I'm late, the traffic on the bridge was insane.",
            "No worries, I just got here myself. Want to grab a table outside?",
            "Sure, it's such a nice evening. Did you end up taking that job?",
            "I did, I start next Monday. I'm kind of nervous, honestly.",
            "You'll be great. Let's order some wine to celebrate.",
            "Good idea. Do they have anything from Portugal?",
            "I think so. Oh, and the grilled fish here is amazing.",
            "Perfect, I'm starving. Let's get two of those.",
        )
        val mt = OfflineTranslator(app.models, app.settings)
        mt.ensureLoaded()
        val saved = OfflineTranslator.SPECULATE_PLAN
        try {
            mt.translateStreaming("Good morning.", Lang.EN, Lang.ZH) {}
            val res = HashMap<Boolean, Pair<ArrayList<Double>, ArrayList<Double>>>()
            repeat(2) {
                for (on in listOf(false, true)) {
                    OfflineTranslator.SPECULATE_PLAN = on
                    com.offlinetranslator.app.mt.AdultContext.reset()
                    val (firsts, totals) = res.getOrPut(on) { ArrayList<Double>() to ArrayList() }
                    for (line in lines) {
                        val t0 = System.nanoTime()
                        val firstAt = AtomicLong(0L)
                        val out = mt.translateStreaming(line, Lang.EN, Lang.ZH) { if (it.isNotBlank()) firstAt.compareAndSet(0L, System.nanoTime()) }
                        totals += (System.nanoTime() - t0) / 1e6
                        firstAt.get().takeIf { it != 0L }?.let { firsts += (it - t0) / 1e6 }
                        assertTrue("译文为空：$line", out.isNotBlank())
                    }
                }
            }
            for (on in listOf(false, true)) {
                val (firsts, totals) = res.getValue(on)
                val tag = if (on) "on" else "off"
                if (firsts.isNotEmpty()) record("mt_spec_${tag}_first_token_ms", "ms", firsts, "打分与翻译并行${if (on) "开" else "关"}：8 句英语普通对话流式首字")
                record("mt_spec_${tag}_total_ms", "ms", totals, "打分与翻译并行${if (on) "开" else "关"}：8 句英语普通对话整句")
            }
        } finally {
            OfflineTranslator.SPECULATE_PLAN = saved
            com.offlinetranslator.app.mt.AdultContext.reset()
            mt.release()
        }
        writeResults()
    }

    /** 朗读：英语（Supertonic）生成第一段音频的耗时、整句耗时与实时率（中文 Matcha 的回听错误率与实时率由主机端 speech_test 覆盖） */
    /**
     * D-018：每句成人判断耗时（AdultContext.observe：词表 + 字面打分 + 看上下文的打分小模型），翻译要等它出结果才开始。
     * 冷 = 缓存清空、正式那句自己打分；提前打过分 = 停顿时 AdultContext.prescore 先算好（不计入），正式那句直接拿结果。
     * 两种情况逐句结论必须一样。
     */
    @Test
    fun c3_adultJudge() {
        phase("adult-judge")
        com.offlinetranslator.app.mt.ContextScorerLoader.loadIfInstalled(app, app.models)
        if (com.offlinetranslator.app.mt.TermGlossary.current == null) com.offlinetranslator.app.mt.TermGlossary.load(app)
        if (com.offlinetranslator.app.mt.IntimacyScorer.current == null) com.offlinetranslator.app.mt.IntimacyScorer.load(app)
        val scorer = com.offlinetranslator.app.mt.ContextScorer.current
        if (scorer?.enabled("en") != true) {
            note("打分小模型没装上，不测成人判断耗时")
            writeResults()
            return
        }
        val lines = listOf(
            "Hey, sorry I'm late, the traffic on the bridge was insane.",
            "No worries, I just got here myself. Want to grab a table outside?",
            "You look amazing tonight, that dress is something else.",
            "Thanks, I wore it for you. Want to get out of here?",
            "My place is close. I've been thinking about you all day.",
            "Come here, closer. I want to feel you.",
            "Slow down, take it off slowly.",
            "Right there, don't stop.",
            "That was incredible. Do you want some water?",
            "Where did you park the car?",
        )
        val AC = com.offlinetranslator.app.mt.AdultContext
        // R52：App 默认亲密模式关（启动时写进 AdultContext）。下面量的是自动判断那套规则的耗时，先切到“开、不始终”，最后量关着的
        val savedMode = AC.mode
        val savedAlways = AC.always
        AC.mode = true
        AC.always = false
        val cold = ArrayList<Double>()
        val pre = ArrayList<Double>()
        val preCost = ArrayList<Double>()
        var coldRes: List<Boolean>? = null
        try {
            repeat(3) {
                for (mode in listOf(false, true)) {
                    AC.reset()
                    scorer.clearMemo()
                    var now = 1_000_000L
                    val res = lines.map { line ->
                        now += 5_000
                        if (mode) {
                            val t0 = System.nanoTime()
                            AC.prescore(line, Lang.EN, now)
                            preCost.add((System.nanoTime() - t0) / 1e6)
                        }
                        val t0 = System.nanoTime()
                        val r = AC.observe(line, Lang.EN, now)
                        (if (mode) pre else cold).add((System.nanoTime() - t0) / 1e6)
                        r
                    }
                    if (coldRes == null) coldRes = res
                    assertTrue("提前打分改变了成人判断：$coldRes vs $res", res == coldRes)
                }
            }
            record("adult_judge_cold_ms", "ms", cold, "每句成人判断耗时（英语 10 句约会到亲密对话，打分小模型现算）")
            record("adult_judge_prescored_ms", "ms", pre, "每句成人判断耗时（停顿时已提前打分，正式那句直接用）")
            record("adult_prescore_ms", "ms", preCost, "停顿时提前打分本身的耗时（在说话停顿里跑，不计入出译文）")
            // D-020：并句（压着的上一句接着说）时正式那路按段逐段判断；以前停顿时这条路一次分也没提前打（单独那段常是空的），
            // 现在整轮未定稿各段按先后一起提前打（AdultContext.prescoreAll）。记每次并句各段判断耗时之和
            val head = lines.take(4)
            val open = listOf(lines[4], lines[5], lines[6])
            val mCold = ArrayList<Double>()
            val mPre = ArrayList<Double>()
            var mRes: List<Boolean>? = null
            repeat(3) {
                for (mode in listOf(false, true)) {
                    AC.reset()
                    scorer.clearMemo()
                    var now = 1_000_000L
                    head.forEach { now += 5_000; AC.observe(it, Lang.EN, now) }
                    now += 2_000
                    if (mode) AC.prescoreAll(open, Lang.EN, now)
                    val t0 = System.nanoTime()
                    val res = open.map { AC.observe(it, Lang.EN, now) }
                    (if (mode) mPre else mCold).add((System.nanoTime() - t0) / 1e6)
                    if (mRes == null) mRes = res
                    assertTrue("并句提前打分改变了成人判断：$mRes vs $res", res == mRes)
                }
            }
            record("adult_judge_merge_cold_ms", "ms", mCold, "并句时整轮未定稿 3 段逐段成人判断耗时之和（没提前打分，D-019 及以前）")
            record("adult_judge_merge_prescored_ms", "ms", mPre, "并句时整轮未定稿 3 段逐段成人判断耗时之和（停顿时已按段提前打分，D-020）")
            // D-021（R52）：亲密模式关（App 默认）时每句成人判断耗时：只查这句自己的词表和字面分，不跑打分小模型
            AC.mode = false
            val off = ArrayList<Double>()
            repeat(3) {
                AC.reset()
                scorer.clearMemo()
                var now = 1_000_000L
                val res = lines.map { line ->
                    now += 5_000
                    val t0 = System.nanoTime()
                    val r = AC.observe(line, Lang.EN, now)
                    off.add((System.nanoTime() - t0) / 1e6)
                    r
                }
                assertTrue("亲密模式关：普通约会句不该进成人语境：$res", res.take(5).none { it })
            }
            record("adult_judge_off_ms", "ms", off, "每句成人判断耗时（亲密模式关 = App 默认：不跑打分小模型）")
        } finally {
            AC.mode = savedMode
            AC.always = savedAlways
            AC.reset()
        }
        writeResults()
    }

    /**
     * D-019：成人语境里分成几段翻的长句（真机反馈过的中文原句），各段共用一份术语（提示词开头一样、接着用 KV 缓存）开/关比较。
     * 开和关的区别只在术语怎么放，翻译模型、分段都一样。
     */
    @Test
    fun c4_adultPieces() = runBlocking {
        phase("mt-adult-pieces")
        if (com.offlinetranslator.app.mt.TermGlossary.current == null) com.offlinetranslator.app.mt.TermGlossary.load(app)
        val lines = listOf(
            "是不是爸爸的小母狗，你个小骚货啊，爽不爽，爸爸操了你这骚逼操的爽不爽嗯，想不想要想不想要爸爸的大鸡巴，爸爸的鸡巴爽不爽啊。",
            "30分钟的套餐包含什么服务，能不能操你的逼有口交吗？是裸口还是带套口能口爆吗？",
            "滴蜡能不能用鞭子抽，能不能无套内射，能不能射到逼里能不能不带套射？",
        )
        val mt = OfflineTranslator(app.models, app.settings)
        mt.ensureLoaded()
        val AC = com.offlinetranslator.app.mt.AdultContext
        val saved = OfflineTranslator.SHARED_TERMS
        val savedAlways = AC.always
        try {
            AC.always = true
            mt.translateStreaming("你好。", Lang.ZH, Lang.EN) {}
            val res = HashMap<Boolean, Pair<ArrayList<Double>, ArrayList<Double>>>()
            repeat(2) {
                for (on in listOf(false, true)) {
                    OfflineTranslator.SHARED_TERMS = on
                    val (firsts, totals) = res.getOrPut(on) { ArrayList<Double>() to ArrayList() }
                    for (line in lines) {
                        val t0 = System.nanoTime()
                        val firstAt = AtomicLong(0L)
                        val out = mt.translateStreaming(line, Lang.ZH, Lang.EN) { if (it.isNotBlank()) firstAt.compareAndSet(0L, System.nanoTime()) }
                        totals.add((System.nanoTime() - t0) / 1e6)
                        firstAt.get().takeIf { it != 0L }?.let { firsts.add((it - t0) / 1e6) }
                        assertTrue("译文为空：$line", out.isNotBlank())
                    }
                }
            }
            for (on in listOf(false, true)) {
                val (firsts, totals) = res.getValue(on)
                val tag = if (on) "on" else "off"
                if (firsts.isNotEmpty()) record("mt_adult_pieces_${tag}_first_token_ms", "ms", firsts, "成人长句分段翻译、各段共用术语${if (on) "开" else "关"}：首字")
                record("mt_adult_pieces_${tag}_total_ms", "ms", totals, "成人长句分段翻译、各段共用术语${if (on) "开" else "关"}：整句（3 句真机反馈原句）")
            }
        } finally {
            OfflineTranslator.SHARED_TERMS = saved
            AC.always = savedAlways
            AC.reset()
            mt.release()
        }
        writeResults()
    }

    @Test
    fun d_speechSynthesis() {
        phase("tts")
        val text = "Go straight and turn left at the second corner. It's about five minutes on foot."
        val tts = buildSupertonic()
        try {
            val gen = GenerationConfig(sid = 0, speed = 1f, extra = mapOf("lang" to Lang.EN.code))
            val warm = timed { tts.generateWithConfig("Hello, welcome.", gen) }
            assertTrue("朗读没有生成声音", warm.first.samples.size > 8000)
            record("tts_first_call_ms", "ms", listOf(warm.second), "朗读引擎加载后第一次合成（短句）耗时")

            val firstAudio = ArrayList<Double>()
            val full = ArrayList<Double>()
            val rtf = ArrayList<Double>()
            var callbackSeen = false
            repeat(REPEATS) {
                val t0 = System.nanoTime()
                val firstAt = AtomicLong(0L)
                val audio = tts.generateWithConfigAndCallback(text, gen) { samples ->
                    if (samples.isNotEmpty()) firstAt.compareAndSet(0L, System.nanoTime())
                    1  // 继续生成
                }
                val total = (System.nanoTime() - t0) / 1e6
                assertTrue("朗读没有生成声音", audio.samples.size > 8000)
                val f = firstAt.get()
                if (f != 0L) callbackSeen = true
                firstAudio += if (f != 0L) (f - t0) / 1e6 else total
                full += total
                rtf += total / (audio.samples.size * 1000.0 / audio.sampleRate)
            }
            record("tts_first_audio_ms", "ms", firstAudio, "英语朗读从开始合成到拿到第一段音频的耗时（即开始出声的等待）")
            record("tts_full_ms", "ms", full, "英语整句（两小句）合成总耗时")
            record("tts_rtf", "x", rtf, "朗读实时率 = 合成耗时 ÷ 音频时长")
            if (!callbackSeen) note("朗读回调没有触发，tts_first_audio_ms 按整句耗时计")
        } finally {
            tts.release()
        }
        // D-002R：英语现在用 nano-edge（Supertonic 仍给日韩越等用，上面的数字留着对比）
        val nanoPack = ModelCatalog.TTS_EN
        val nanoDir = app.models.findFile(nanoPack) { it.name == "text_encoder.onnx" }?.parentFile
        if (app.models.isInstalled(nanoPack) && nanoDir != null) {
            val (nano, loadMs) = timed { com.offlinetranslator.app.tts.NanoEdgeVoice(nanoDir, nanoDir, TTS_THREADS) { "af_heart" } }
            try {
                record("tts_en_nano_load_ms", "ms", listOf(loadMs), "英语 nano-edge 朗读模型加载耗时（含读音转换的数据）")
                val gen = GenerationConfig(sid = 0, speed = 1f)
                val warm = timed { nano.generate("Hello, welcome.", gen, null) }
                assertTrue("nano-edge 没有生成声音", warm.first > 8000)
                record("tts_en_nano_first_call_ms", "ms", listOf(warm.second), "nano-edge 加载后第一次合成（短句）耗时")
                val firstAudio = ArrayList<Double>()
                val full = ArrayList<Double>()
                val rtf = ArrayList<Double>()
                repeat(REPEATS) {
                    val t0 = System.nanoTime()
                    val firstAt = AtomicLong(0L)
                    val n = nano.generate(text, gen, com.offlinetranslator.app.tts.AudioChunkCallback { samples ->
                        if (samples.isNotEmpty()) firstAt.compareAndSet(0L, System.nanoTime())
                        true
                    })
                    val total = (System.nanoTime() - t0) / 1e6
                    assertTrue("nano-edge 没有生成声音", n > 8000)
                    firstAudio += if (firstAt.get() != 0L) (firstAt.get() - t0) / 1e6 else total
                    full += total
                    rtf += total / (n * 1000.0 / nano.sampleRate())
                }
                record("tts_en_nano_first_audio_ms", "ms", firstAudio, "英语 nano-edge：从开始合成到拿到第一段音频的耗时")
                record("tts_en_nano_full_ms", "ms", full, "英语 nano-edge：整句（两小句）合成总耗时")
                record("tts_en_nano_rtf", "x", rtf, "英语 nano-edge 实时率 = 合成耗时 ÷ 音频时长")
            } finally {
                nano.release()
            }
        } else note("没有英语 nano-edge 朗读模型，跳过 tts_en_nano_*")
        // D-002R：越南语现在用 VietTiny（一小段一小段出声，第一段只有两个音）
        val viPack = ModelCatalog.TTS_VI
        val viDir = app.models.findFile(viPack) { it.name == "viettiny_int8.onnx" }?.parentFile
        if (app.models.isInstalled(viPack) && viDir != null) {
            val (vt, loadMs) = timed { com.offlinetranslator.app.tts.VietTinyVoice(viDir, TTS_THREADS) { "hai_dang" } }
            try {
                record("tts_vi_viettiny_load_ms", "ms", listOf(loadMs), "越南语 VietTiny 朗读模型加载耗时（含读音词典）")
                val gen = GenerationConfig(sid = 0, speed = 1f)
                val viText = "Xin chào, rất vui được gặp bạn. Chuyến bay của chúng tôi cất cánh lúc hai giờ rưỡi chiều."
                assertTrue("VietTiny 没有生成声音", vt.generate("Xin chào.", gen, null) > 8000)
                val firstAudio = ArrayList<Double>()
                val full = ArrayList<Double>()
                val rtf = ArrayList<Double>()
                repeat(REPEATS) {
                    val t0 = System.nanoTime()
                    val firstAt = AtomicLong(0L)
                    val n = vt.generate(viText, gen, com.offlinetranslator.app.tts.AudioChunkCallback { samples ->
                        if (samples.isNotEmpty()) firstAt.compareAndSet(0L, System.nanoTime())
                        true
                    })
                    val total = (System.nanoTime() - t0) / 1e6
                    assertTrue("VietTiny 没有生成声音", n > 48000)
                    firstAudio += if (firstAt.get() != 0L) (firstAt.get() - t0) / 1e6 else total
                    full += total
                    rtf += total / (n * 1000.0 / vt.sampleRate())
                }
                record("tts_vi_viettiny_first_audio_ms", "ms", firstAudio, "越南语 VietTiny：从开始合成到拿到第一段音频的耗时")
                record("tts_vi_viettiny_full_ms", "ms", full, "越南语 VietTiny：整段（两句）合成总耗时")
                record("tts_vi_viettiny_rtf", "x", rtf, "越南语 VietTiny 实时率 = 合成耗时 ÷ 音频时长")
            } finally {
                vt.release()
            }
        } else note("没有越南语 VietTiny 朗读模型，跳过 tts_vi_viettiny_*")
        // 估算整条链路（不含 VAD 判定句末的静音等待）：句末→译文首字、句末→开始朗读
        val asr = metrics["asr_decode_ms"]?.optDouble("value")
        val mtFirst = metrics["mt_first_token_ms"]?.optDouble("value")
        val mtShort = metrics["mt_short_total_ms"]?.optDouble("value")
        // 英语实际在用的是 nano-edge，有它的数字就用它估
        val ttsFirst = (metrics["tts_en_nano_first_audio_ms"] ?: metrics["tts_first_audio_ms"])?.optDouble("value")
        if (asr != null && mtFirst != null) {
            record("e2e_first_translation_est_ms", "ms", listOf(asr + mtFirst), "估算：句末到译文首字 = 识别耗时 + 翻译首字")
        }
        if (asr != null && mtShort != null && ttsFirst != null) {
            record("e2e_speak_start_est_ms", "ms", listOf(asr + mtShort / 3 + ttsFirst),
                "估算：句末到开始朗读 = 识别耗时 + 一个短句翻译耗时 + 朗读首段音频")
        }
        writeResults()
    }

    /**
     * App 启动到首帧：ActivityScenario 启动 MainActivity，从调用 launch 计到界面第一次绘制（OnPreDraw）。
     * 进程已在运行（测试进程即 App 进程），所以不是严格的冷启动；第一次（first 字段）最接近冷启动。
     * 严格冷启动由 CI 脚本用 am start -W 另测（cold_start_ms）。
     * 放在最后：打开对话页会触发 App 预加载模型，影响其他项目的测量。
     */
    @Test
    fun e_appLaunch() {
        phase("launch")
        val firstFrame = ArrayList<Double>()
        val resumed = ArrayList<Double>()
        repeat(LAUNCH_REPEATS) {
            val drawn = CountDownLatch(1)
            val drawAt = AtomicLong(0L)
            val cb = object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    if (activity !is MainActivity) return
                    val decor = activity.window.decorView
                    decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                        override fun onPreDraw(): Boolean {
                            if (drawAt.compareAndSet(0L, System.nanoTime())) drawn.countDown()
                            val vto = decor.viewTreeObserver
                            if (vto.isAlive) vto.removeOnPreDrawListener(this)
                            return true
                        }
                    })
                }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            }
            app.registerActivityLifecycleCallbacks(cb)
            try {
                val t0 = System.nanoTime()
                ActivityScenario.launch(MainActivity::class.java).use { sc ->
                    resumed += (System.nanoTime() - t0) / 1e6
                    assertTrue("15 秒内界面没有绘制", drawn.await(15, TimeUnit.SECONDS))
                    firstFrame += (drawAt.get() - t0) / 1e6
                    sc.onActivity { assertTrue(!it.isFinishing) }
                    Thread.sleep(1500)  // 让界面稳定下来再关
                }
            } finally {
                app.unregisterActivityLifecycleCallbacks(cb)
            }
            Thread.sleep(1000)
        }
        record("app_launch_first_frame_ms", "ms", firstFrame, "ActivityScenario 启动 MainActivity 到首帧（进程已在，first 为本进程首次）")
        record("app_launch_resumed_ms", "ms", resumed, "ActivityScenario 启动 MainActivity 到 RESUMED")
        // 打开对话页会在后台预加载识别和翻译模型，等一会儿让内存峰值体现 App 正常使用时的占用
        Thread.sleep(8000)
        pss?.sample()
        writeResults()
    }

    /**
     * D-011L J10：连续使用 N 分钟（instrumentation 参数 long_session_min，run_perf_tests.sh 从 tests/perf/long_session.txt 读；0 = 不跑）。
     * 模拟两人轮流说：每轮识别一段录音 + 带上文翻译一句（上文按 App 一样累积），每分钟记识别/翻译耗时中位数和 PSS，
     * 看越用越慢（上文、缓存、内存碎片）。模拟器没有发热降频，发热要真机。
     */
    @Test
    fun f_longSession() = runBlocking {
        val minutes = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("long_session_min")?.toIntOrNull() ?: 0
        if (minutes <= 0) { note("连续使用测试没开（long_session_min=0）"); return@runBlocking }
        phase("long")
        val lines = listOf(
            "Hi, sorry I'm late, the traffic was terrible." to Lang.EN, "没事，我也刚到。你想喝点什么？" to Lang.ZH,
            "Just a coffee, thanks. How was your weekend?" to Lang.EN, "挺好的，周六去爬山了，周日在家睡了一天。" to Lang.ZH,
            "That sounds nice. Which mountain did you go to?" to Lang.EN, "就在城北那座，开车四十分钟，风景很不错。" to Lang.ZH,
            "Maybe we can go together next time." to Lang.EN, "好啊，下个月天气凉快一点我们约一下。" to Lang.ZH,
        )
        val rec = newRecognizer()
        val mt = OfflineTranslator(app.models, app.settings)
        val audio = listOfNotNull(wav("en.wav")?.let { it to Lang.EN }, wav("zh.wav")?.let { it to Lang.ZH })
        try {
            mt.ensureLoaded()
            audio.forEach { (a, l) -> rec.recognize(l, a) }
            val history = ArrayList<com.offlinetranslator.app.mt.Turn>()
            val perMinAsr = ArrayList<Double>(); val perMinMt = ArrayList<Double>(); val perMinPss = ArrayList<Double>()
            val t0 = System.nanoTime()
            var i = 0
            for (m in 0 until minutes) {
                val asr = ArrayList<Double>(); val mtt = ArrayList<Double>()
                val end = t0 + (m + 1) * 60_000_000_000L
                while (System.nanoTime() < end) {
                    if (audio.isNotEmpty()) { val (a, l) = audio[i % audio.size]; asr += timed { rec.recognize(l, a) }.second }
                    val (text, from) = lines[i % lines.size]
                    val to = if (from == Lang.EN) Lang.ZH else Lang.EN
                    val tm = System.nanoTime()
                    val out = mt.translate(text, from, to, history.toList()) { }
                    mtt += (System.nanoTime() - tm) / 1e6
                    history += com.offlinetranslator.app.mt.Turn(from, text, out)
                    i++
                }
                perMinAsr += median(asr.ifEmpty { listOf(0.0) }); perMinMt += median(mtt); perMinPss += (pss?.sample() ?: 0L) / 1024.0
                log("long minute ${m + 1}: asr ${round1(perMinAsr.last())} ms, mt ${round1(perMinMt.last())} ms, pss ${round1(perMinPss.last())} MB, turns $i")
            }
            record("long_asr_ms_by_minute", "ms", perMinAsr, "连续使用每分钟识别耗时中位数（$minutes 分钟，共 $i 轮）")
            record("long_mt_ms_by_minute", "ms", perMinMt, "连续使用每分钟翻译耗时中位数（带累积上文）")
            record("long_pss_mb_by_minute", "MB", perMinPss, "连续使用每分钟 PSS")
            val k = maxOf(1, minutes / 4)
            fun ratio(x: List<Double>) = x.takeLast(k).average() / x.take(k).average().coerceAtLeast(1e-6)
            record("long_mt_slowdown", "x", listOf(ratio(perMinMt)), "最后 1/4 时间 ÷ 最前 1/4 时间的翻译耗时（>1 = 越用越慢）")
            record("long_asr_slowdown", "x", listOf(ratio(perMinAsr)), "同上，识别")
        } finally {
            rec.release(); mt.release()
        }
        writeResults()
    }
}
