package com.offlinetranslator.app

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.mt.ContextScorer
import com.offlinetranslator.app.mt.ContextScorerLoader
import com.offlinetranslator.app.mt.IntimacyBridge
import com.offlinetranslator.app.mt.LlamaBridge
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.VnxBridge
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 在模拟器上用真实模型跑 App 自己的代码。模型由 CI 预先放进 App 的模型目录。
 * 结果写进 logcat（标签 OnDeviceTest），CI 会收集到测试报告里。
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class OnDeviceTest {
    companion object {
        private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
        // CI 用 run-as 把模型和测试录音放进 App 内部目录 files/ci/，测试开始时搬进 App 的模型目录
        private val ci get() = File(app.filesDir, "ci")
        private val src get() = File(ci, "testdata")

        /** 逐个文件搬（复制后删源文件），省模拟器空间 */
        private fun moveTree(from: File, to: File) {
            if (from.isDirectory) {
                to.mkdirs()
                from.listFiles()?.forEach { moveTree(it, File(to, it.name)) }
                from.delete()
            } else if (!from.renameTo(to)) {
                from.copyTo(to, overwrite = true); from.delete()
            }
        }

        private fun log(msg: String) = android.util.Log.i("OnDeviceTest", msg)

        @BeforeClass @JvmStatic
        fun setUp() {
            val s = app.settings
            s.myLang = Lang.ZH
            s.partnerLang = Lang.EN
            s.speakEnabled = false
            s.onlineEnabled = false
            s.threads = 4
            s.onboarded = true
            // CI 只准备标准档模型（越南语 Zipformer 30M、中文小雅在内；高质量档大模型和可选的泰语 MMS 不进 CI）
            s.qualityTier = QualityTier.STANDARD
            File(ci, "models").listFiles()?.forEach { moveTree(it, File(app.models.root, it.name)) }
            log("模型目录：" + app.models.root.list()?.joinToString())
            (ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), s.mtModelUrlFor(QualityTier.STANDARD), QualityTier.STANDARD) +
                listOf(ModelCatalog.ASR_VI, ModelCatalog.TTS_SUPERTONIC, ModelCatalog.TTS_ZH)).distinctBy { it.id }
                // D-003E：英语吵时用的 Cohere 2.0（2.2 GB）模拟器放不下、不进 CI，App 没装时自动退回 Unified（CI 装了 Unified）
                .filter { it.id != ModelCatalog.ASR_EN_COHERE.id }.forEach {
                assertTrue("CI 没有放好模型：${it.id}", app.models.isInstalled(it))
            }
        }

        fun readWav16k(f: File): FloatArray {
            val bytes = f.readBytes()
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            // 找 data 块
            var pos = 12
            var rate = 16000
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4)
                val size = bb.getInt(pos + 4)
                if (id == "fmt ") rate = bb.getInt(pos + 12)
                if (id == "data") {
                    val n = size / 2
                    val out = FloatArray(n) { bb.getShort(pos + 8 + it * 2) / 32768f }
                    if (rate == 16000) return out
                    val m = (n.toLong() * 16000 / rate).toInt()
                    return FloatArray(m) { out[(it.toLong() * rate / 16000).toInt().coerceAtMost(n - 1)] }
                }
                pos += 8 + size
            }
            error("bad wav")
        }
    }

    @Test
    fun a_nativeLibrariesLoad() {
        LlamaBridge.ensureInit()
        log("计算后端：" + LlamaBridge.backendInfo)
        assertTrue("没有加载到 CPU 计算库：${LlamaBridge.backendInfo}", LlamaBridge.backendInfo.contains("CPU", ignoreCase = true))
        Class.forName("com.k2fsa.sherpa.onnx.Vad")
        System.loadLibrary("sherpa-onnx-jni")
    }

    @Test
    fun b_appLaunches() {
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(3000)
            sc.onActivity { assertTrue(!it.isFinishing) }
        }
    }

    /**
     * 亲密模式设置（R52★）：默认关；以前开过“始终按亲密对话翻译”的升级后算开；改设置立刻写进成人语境判断；
     * 关着时普通句不进成人语境、明说的成人话照样认；开着时第一句就进；拍照/文件翻译范围里不管开关都按关。
     * 测完把手机上的设置原样放回去。
     */
    @Test
    fun b2_intimateModeSetting() {
        val prefs = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        val keys = listOf("intimateMode", "intimateAlways")
        val saved = keys.associateWith { if (prefs.contains(it)) prefs.getBoolean(it, false) else null }
        val ctx = com.offlinetranslator.app.mt.AdultContext
        val savedMode = ctx.mode
        val savedAlways = ctx.always
        try {
            // 术语表是启动时后台加载的
            val t0 = System.currentTimeMillis()
            while (com.offlinetranslator.app.mt.TermGlossary.current == null && System.currentTimeMillis() - t0 < 30_000) Thread.sleep(100)
            prefs.edit().remove("intimateMode").remove("intimateAlways").commit()
            val s = com.offlinetranslator.app.core.Settings(app)
            assertFalse("新装默认关", s.intimateMode)
            s.applyIntimate()
            assertFalse(ctx.mode); assertFalse(ctx.always)
            assertFalse(ctx.observe("Can you turn on the radio, please?", Lang.EN))
            assertFalse(ctx.observe("两人套餐加一份鸡", Lang.ZH))
            assertTrue("明说的成人话照样认", ctx.observe("Fuck me harder, don't stop.", Lang.EN))
            assertFalse("关着时不跟着前一句", ctx.observe("Harder.", Lang.EN))
            // 旧版开过“始终按亲密对话翻译”
            prefs.edit().putBoolean("intimateAlways", true).commit()
            assertTrue("旧开关开过的升级后算开", com.offlinetranslator.app.core.Settings(app).intimateMode)
            // 用户在设置里关掉
            s.intimateMode = false
            assertFalse(com.offlinetranslator.app.core.Settings(app).intimateMode)
            assertFalse(ctx.observe("Good morning", Lang.EN))
            // 打开：第一句就按成人语境
            s.intimateMode = true
            assertTrue(ctx.mode); assertTrue(ctx.always)
            assertTrue(ctx.observe("Good morning", Lang.EN))
            // 拍照、文件、选中文字翻译不管开关
            runBlocking { assertFalse(ctx.document { ctx.observe("两人套餐加一份鸡", Lang.ZH) }) }
            assertTrue(ctx.observe("Good evening", Lang.EN))
        } finally {
            val e = prefs.edit()
            for ((k, v) in saved) if (v == null) e.remove(k) else e.putBoolean(k, v)
            e.commit()
            ctx.mode = savedMode
            ctx.always = savedAlways
            ctx.reset()
        }
    }

    @Test
    fun c_recognizeRealSpeech() {
        val rec = SpeechRecognizer(app.models, { QualityTier.STANDARD }) { 4 }
        for ((name, lang) in listOf("en.wav" to Lang.EN, "zh.wav" to Lang.ZH, "ja.wav" to Lang.JA)) {
            val wav = File(src, name)
            if (!wav.exists()) continue
            val t = System.currentTimeMillis()
            val text = rec.recognize(lang, readWav16k(wav))
            log("ASR $name [${ModelCatalog.asrPackFor(lang, QualityTier.STANDARD).id}] (${System.currentTimeMillis() - t} ms): $text")
            assertTrue("识别结果为空：$name", text.isNotBlank())
            if (lang == Lang.ZH) {   // D-035L：小米模型要真的被用上，而且标点是另一个模型加的
                assertEquals("普通话没用上小米模型", ModelCatalog.ASR_ZH_XM.id, rec.lastModel)
                assertTrue("普通话识别结果没有标点：$text", text.last() in "。？")
                val draft = rec.recognizeDraft(lang, readWav16k(wav))
                log("草稿 $name [${rec.lastDraftModel}]: $draft")
                assertEquals("普通话草稿和定稿一样用小米（A3）", ModelCatalog.ASR_ZH_XM.id, rec.lastDraftModel)
                // 小米一次最多听 20 秒，超了原生库会让 App 退出：一口气 25 秒、零点零几秒都不许崩，25 秒那句每一遍都要在
                val one = readWav16k(wav)
                val n = 25 * 16000 / one.size + 1
                val long = FloatArray(one.size * n) { one[it % one.size] }
                val many = rec.recognize(lang, long)
                log("ASR $name × $n（%.1f 秒）: $many".format(long.size / 16000.0))
                assertTrue("长录音丢字：$many", many.count { it.isLetterOrDigit() } >= text.count { it.isLetterOrDigit() } * n * 0.85)
                for (s in intArrayOf(1, 400, 800, 1600)) rec.recognize(lang, one.copyOf(s))
            }
            if (lang == Lang.EN) assertTrue("英语识别结果不像英文：$text", text.count { it in 'a'..'z' || it in 'A'..'Z' } >= 5)
        }
        // 设置里的英语识别开关（D-010L）：一律快速模型 / 一律抗噪模型都要能用
        val en = File(src, "en.wav")
        if (en.exists()) {
            // 上面中日英三种识别模型都还在内存里，抗噪档再加载大号英语模型，6 GB 模拟器会被系统按内存杀掉（第八批连续四次）；
            // App 里一次只留当前这对语言的模型，这里也先放掉再测两种模式
            rec.release()
            for (mode in listOf(ModelCatalog.EnAsrMode.FAST, ModelCatalog.EnAsrMode.SENSEVOICE)) {
                rec.enAsrMode = { mode }
                val t = System.currentTimeMillis()
                val text = rec.recognize(Lang.EN, readWav16k(en))
                log("ASR en.wav 模式 $mode (${System.currentTimeMillis() - t} ms): $text")
                assertTrue("英语识别（$mode）结果不像英文：$text", text.count { it in 'a'..'z' || it in 'A'..'Z' } >= 5)
            }
        }
        rec.release()
    }

    /**
     * R125 嘈杂环境开关（用户 12-30“做好，别逻辑，调用错了”）：开着时正式识别真的换成抗噪模型，关掉就回原样；
     * 走 App 的 ConversationController（设置 → 识别器）和单独的识别器两条路都核对。模拟器不装大号 Cohere，英语应退到 Nano；
     * 中文、日语没声明抗噪模型，开关不改它们；韩/越声明的是大号，没装时照常自动选。
     */
    @Test
    fun c6_noisyModeSwitchesModel() {
        val en = File(src, "en.wav").takeIf { it.exists() }?.let { readWav16k(it) } ?: return
        val nano = ModelCatalog.ASR_EN_COHERE_NANO.id
        assertTrue("CI 没有放好 Nano", app.models.isInstalled(ModelCatalog.ASR_EN_COHERE_NANO))
        val c = app.controller
        val was = app.settings.noisyMode
        try {
            c.setNoisyMode(false)
            val offEn = c.finalAsrPackId(Lang.EN, en)
            val offZh = c.finalAsrPackId(Lang.ZH, en)
            val offJa = c.finalAsrPackId(Lang.JA, en)
            val offVi = c.finalAsrPackId(Lang.VI, en)
            c.setNoisyMode(true)
            assertTrue("开关开着，设置没存上", app.settings.noisyMode && ModelCatalog.noisyMode)
            assertEquals("开关开着英语该用 Nano（模拟器没装大号）", nano, c.finalAsrPackId(Lang.EN, en))
            assertEquals("中文没声明抗噪模型，开关不该改它", offZh, c.finalAsrPackId(Lang.ZH, en))
            assertEquals("日语没声明抗噪模型，开关不该改它", offJa, c.finalAsrPackId(Lang.JA, en))
            assertEquals("越南语的大号没装，开关不该改它", offVi, c.finalAsrPackId(Lang.VI, en))
            c.setNoisyMode(false)
            assertEquals("关掉后英语回到原来的选法", offEn, c.finalAsrPackId(Lang.EN, en))
            log("嘈杂开关：英语 关=$offEn 开=$nano；中文 $offZh 日语 $offJa 越南语 $offVi")
            // 单独的识别器真识别一遍：开着时实际调到的就是 Nano，认得出英文
            val rec = SpeechRecognizer(app.models, { QualityTier.STANDARD }) { 4 }
            rec.noisyMode = { true }
            val text = rec.recognize(Lang.EN, en)
            assertEquals("实际识别用的模型不对", nano, rec.lastModel)
            assertTrue("开关开着英语识别结果不像英文：$text", text.count { it in 'a'..'z' || it in 'A'..'Z' } >= 5)
            rec.noisyMode = { false }
            rec.recognize(Lang.EN, en)
            assertEquals("关掉后实际识别用的模型不对", offEn, rec.lastModel)
            rec.release()
        } finally {
            c.setNoisyMode(was)
        }
    }

    /**
     * R94（用户 12-25 真机）：点了哪个语言的按钮就只能出哪个语言的字。最难的情形：把别的语言的录音、
     * 只有零点几秒的短声音（像“啊”“哦”“嗯”那么长）喂给每个按钮，正式识别和边说边出的草稿都不许冒出外文字。
     */
    @Test
    fun c1_pickedLanguageOnly() {
        val rec = SpeechRecognizer(app.models, { QualityTier.STANDARD }) { 4 }
        val waves = listOf("zh.wav", "ja.wav", "en.wav").map { File(src, it) }.filter { it.exists() }.map { it.name to readWav16k(it) }
        assertTrue("没有测试录音", waves.isNotEmpty())
        val kana = "\\u3041-\\u3096\\u30a1-\\u30fa"; val hangul = "\\uac00-\\ud7a3"; val han = "\\u4e00-\\u9fff"; val thai = "\\u0e00-\\u0eff"
        val banned = mapOf(
            Lang.ZH to kana + hangul + thai, Lang.EN to kana + hangul + han + thai, Lang.JA to hangul + thai, Lang.KO to kana + han + thai,
            Lang.VI to kana + hangul + han + thai, Lang.TH to kana + hangul + han, Lang.LO to kana + hangul + han,
        ).mapValues { Regex("[${it.value}]") }
        fun cuts(x: FloatArray): List<FloatArray> {
            // 整段 + 声音最大处附近 0.25 / 0.4 / 0.6 秒，两头各垫 0.2 秒静音
            val peak = (x.indices step 160).maxBy { i -> (i until minOf(i + 1600, x.size)).sumOf { (x[it] * x[it]).toDouble() } }
            return listOf(x) + listOf(4000, 6400, 9600).map { n ->
                val from = (peak - n / 2).coerceIn(0, maxOf(0, x.size - n))
                FloatArray(3200) + x.copyOfRange(from, minOf(x.size, from + n)) + FloatArray(3200)
            }
        }
        val bad = mutableListOf<String>()
        for ((lang, re) in banned) {
            if (!app.models.isInstalled(ModelCatalog.asrPackFor(lang, QualityTier.STANDARD)) &&
                !(lang in ModelCatalog.SENSEVOICE_LANGS && app.models.isInstalled(ModelCatalog.ASR_SENSEVOICE))) { log("只出${lang.zhLabel}：模型没下载，跳过"); continue }
            for ((name, x) in waves) cuts(x).forEachIndexed { i, y ->
                val t = System.currentTimeMillis()
                val a = rec.recognize(lang, y); val ms = System.currentTimeMillis() - t
                val d = rec.recognizeDraft(lang, y)
                log("只出${lang.zhLabel} $name#$i ($ms ms): '$a' / 草稿 '$d'")
                if (re.containsMatchIn(a) || re.containsMatchIn(d)) bad += "${lang.zhLabel} $name#$i: '$a' / '$d'"
            }
            rec.retainOnly(listOf(lang))
        }
        rec.release()
        assertTrue("点了一种语言却出了别的语言：$bad", bad.isEmpty())
    }

    @Test
    fun c2_vietnameseHotwordsConfigLoads() {
        // 越南语识别用 modified_beam_search + 热词 + bpe 词表：确认原生库接受这套配置（配置错误会直接崩溃或抛异常）
        if (!app.models.isInstalled(ModelCatalog.ASR_VI)) return
        val rec = SpeechRecognizer(app.models, { QualityTier.STANDARD }) { 2 }
        val t = System.currentTimeMillis()
        val text = rec.recognize(Lang.VI, FloatArray(16000 * 2))
        log("ASR vi 热词配置 (${System.currentTimeMillis() - t} ms): '$text'")
        rec.release()
    }

    @Test
    fun c3_chineseHomophoneFix() {
        // 术语表 + 同音纠错表在真机环境能加载并生效
        com.offlinetranslator.app.mt.TermGlossary.load(app)
        com.offlinetranslator.app.asr.ChineseHomophoneFixer.load(app)
        val fixer = com.offlinetranslator.app.asr.ChineseHomophoneFixer.current
        assertTrue(
            "同音纠错表未加载：" + (com.offlinetranslator.app.asr.ChineseHomophoneFixer.loadError?.stackTraceToString()?.take(2000)),
            fixer != null,
        )
        val t = System.currentTimeMillis()
        val (out, _) = fixer!!.correct("我好像得了令病，撒尿的时候很痛。")
        log("同音纠错 (${System.currentTimeMillis() - t} ms): $out")
        assertTrue(out.contains("淋病"))
    }

    @Test
    fun c5_zhTurnSense() {
        // 中文停顿处听语气判断说完没有（D-001D）：真模型在模拟器上的分和电脑上的 Python 对照一致（zh.wav 前几秒都在话中间，-0.9 上下；
        // int8 模型对很小的误差也敏感，同一段录音分数会差几个百分点）
        assertTrue("CI 没有放好断句模型", app.models.isInstalled(ModelCatalog.TURN_ZH))
        val rec = com.offlinetranslator.app.asr.SpeechRecognizer(app.models) { 2 }
        try {
            val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
            val score = rec.turnScorer(Lang.ZH) { ctx.assets.open("cut/turn-mvn.bin").use { it.readBytes() } }!!
            assertEquals("只给中文用", null, rec.turnScorer(Lang.EN) { ByteArray(0) })
            val zh = readWav16k(File(src, "zh.wav"))
            score(zh)
            val t0 = System.currentTimeMillis()
            val z = listOf(1.5, 2.0, 2.5, 3.5).associateWith { score(zh.copyOf((it * 16000).toInt()))!! }
            log("断句打分 $z，每次 ${(System.currentTimeMillis() - t0) / z.size} ms")
            z.forEach { (at, v) -> assertEquals("$at 秒处", -0.95f, v, 0.1f) }
        } finally {
            rec.release()
        }
    }

    @Test
    fun c4_speakerTagging() {
        // 旁听“区分说话人”（D-016S）：真模型（CAM++ 中英）在模拟器上能算声纹；同一个人前后两半归为同一人，不同的人分开
        assertTrue("CI 没有放好声纹模型", app.models.isInstalled(ModelCatalog.SPEAKER))
        val tagger = com.offlinetranslator.app.asr.SpeakerTagger(app.models)
        val zh = readWav16k(File(src, "zh.wav"))
        val en = readWav16k(File(src, "en.wav"))
        val ja = readWav16k(File(src, "ja.wav"))
        val t0 = System.currentTimeMillis()
        val a = tagger.embed(zh.copyOfRange(0, zh.size / 2))!!
        val ms = System.currentTimeMillis() - t0
        val b = tagger.embed(zh.copyOfRange(zh.size / 2, zh.size))!!
        val c = tagger.embed(en)!!
        val d = tagger.embed(ja)!!
        fun cos(x: FloatArray, y: FloatArray): Double {
            var s = 0.0; var nx = 0.0; var ny = 0.0
            for (i in x.indices) { s += x[i] * y[i]; nx += x[i] * x[i]; ny += y[i] * y[i] }
            return s / Math.sqrt(nx * ny)
        }
        log("声纹 维数 ${a.size}，前半句 ${zh.size / 32} ms 录音用时 $ms ms；同一人 ${"%.3f".format(cos(a, b))}，中-英 ${"%.3f".format(cos(a, c))}，中-日 ${"%.3f".format(cos(a, d))}")
        assertTrue("同一个人前后两半应该比不同人更像", cos(a, b) > cos(a, c) && cos(a, b) > cos(a, d))
        val tr = com.offlinetranslator.app.core.SpeakerTracker()
        val secs = { x: FloatArray -> x.size / 16000.0 }
        val parts = listOf(zh.copyOfRange(0, zh.size / 2) to a, en to c, zh.copyOfRange(zh.size / 2, zh.size) to b)
        val labels = parts.mapIndexed { i, (w, e) -> tr.commit(i.toLong(), tr.classify(e, secs(w)).label, e, secs(w)) }
        log("分人结果：$labels")
        assertEquals(labels[0], labels[2])
        tagger.release()
    }

    @Test
    fun d_synthesizeAllOfflineVoices() {
        // 泰语 MakHam 单独在 d1 里测；中文用 Piper 小雅，英/日/越用 Supertonic
        for (lang in listOf(Lang.ZH, Lang.EN, Lang.JA, Lang.VI, Lang.KO)) {
            val t = System.currentTimeMillis()
            val n = app.controller.speaker.synthesize(
                mapOf(Lang.ZH to "你好，欢迎使用离线翻译。", Lang.EN to "Hello, welcome.", Lang.JA to "こんにちは、ようこそ。",
                    Lang.VI to "Xin chào, chào mừng.", Lang.KO to "안녕하세요, 환영합니다.")[lang]!!, lang)
            log("TTS $lang samples=$n (${System.currentTimeMillis() - t} ms)")
            assertTrue("朗读没有生成声音：$lang", n > 8000)
        }
    }

    @Test
    fun d1_thaiMakhamVoice() {
        // D-002R 泰语 MakHam：手机上的正则引擎和电脑上的不是同一个，先核对读音转换和电脑对照版（tests/bench/thai_g2p.py）一致，
        // 再真合成（模型直接用 onnxruntime 跑，不经 sherpa）
        val g = app.assets.open("tts/th-g2p.tsv.gz.dat").use { com.offlinetranslator.app.tts.ThaiG2p(it) }
        assertEquals(
            "raː→.kʰaː→ nɯŋ↓ pʰan→ sɔːŋ↗ rɔːj↑.haː↘.sip↓ baːt↓ lot↑ jiː↘.sip↓ pɤː→.sen→ tʰiaw↘.bin→ siː→ ʔeː→ nɯŋ↓ sɔːŋ↗ saːm↗ " +
                "weː→.laː→ sip↓ siː↓ naː→.li↑.kaː→ saːm↗.sip↓ naː→.tʰiː→",
            g.phonemes("ราคา 1,250 บาท ลด 20% เที่ยวบิน CA123 เวลา 14:30 น."),
        )
        assertEquals("dek↓ dek↓ paj→ roːŋ→.rian→ kap↓ kʰun→ ʨɛk↓", g.phonemes("เด็กๆ ไปโรงเรียนกับคุณแจ็ค"))
        assertTrue("泰语应有离线朗读（MakHam）", app.controller.speaker.hasOfflineVoice(Lang.TH))
        for (text in listOf("สวัสดีครับ ยินดีต้อนรับ", "ราคา 250 บาท เที่ยวบิน CA123 ออกเวลา 14:30 น.")) {
            val t = System.currentTimeMillis()
            val n = app.controller.speaker.synthesize(text, Lang.TH)
            log("TTS TH MakHam samples=$n (${System.currentTimeMillis() - t} ms) $text")
            assertTrue("泰语朗读没有生成声音", n > 24000)
        }
        // 可选的男声 Vachana：同一套读音转换，另一种符号写法
        val male = ModelCatalog.TTS_TH_M
        assertTrue("CI 没有放好模型：${male.id}", app.models.isInstalled(male))
        assertEquals("sa\u0300wa\u0300tdiː kʰra\u0301p", g.vachanaSymbols("สวัสดีครับ"))
        val voice = com.offlinetranslator.app.tts.VachanaVoice(app.models.findFile(male) { it.name.endsWith(".onnx") }!!.path, 2, g)
        try {
            val t = System.currentTimeMillis()
            val n = voice.generate("สวัสดีครับ ยินดีต้อนรับ ราคา 250 บาท", com.k2fsa.sherpa.onnx.GenerationConfig(sid = 0, speed = 1f), null)
            log("TTS TH Vachana samples=$n (${System.currentTimeMillis() - t} ms)")
            assertTrue("泰语男声没有生成声音", n > 22050)
        } finally {
            voice.release()
        }
    }

    @Test
    fun d1_englishNanoEdgeVoice() {
        // D-002R 英语 nano-edge：切词规则是几十条正则，手机上的正则引擎和电脑上的不是同一个，
        // 先核对读音符号和词性跟电脑对照版（tests/bench/en_g2p.py --expected 的同一批句子）一致，再真合成
        val pack = ModelCatalog.TTS_EN
        assertTrue("CI 没有放好模型：${pack.id}", app.models.isInstalled(pack))
        val dir = app.models.findFile(pack) { it.name == "text_encoder.onnx" }!!.parentFile!!
        val t0 = System.currentTimeMillis()
        val voice = com.offlinetranslator.app.tts.NanoEdgeVoice(dir, dir, 2) { "af_heart" }
        log("TTS EN nano-edge 加载 ${System.currentTimeMillis() - t0} ms")
        try {
            val expected = listOf(
            "Hello there. How are you?" to
                "həlˈO ðˈɛɹ. hˌW ɑɹ ju? ## UH RB . WRB VBP PRP .",
            "I read the book yesterday, and I will read it again." to
                "ˌI ɹˈɛd ðə bˈʊk jˈɛstəɹdˌA, ænd ˌI wɪl ɹˈid ɪt əɡˈɛn. ## PRP VBP DT NN NN , CC PRP MD VB PRP RB .",
            "The flight CA123 leaves at 7:45 from gate B12." to
                "ðə flˈIt sˌiˈA wˈʌn twˈɛnti θɹˈi lˈivz æt sˈɛvən:fˈɔɹTi fˈIv fɹʌm ɡˈAt bˈi twˈɛlv. ## DT NN NNS VBZ IN CD IN NNP NNP .",
            "It costs \$12.50, about 20% off." to
                "ˌɪt kˈɔsts twˈɛlv dˈɑləɹz ænd fˈɪfti sˈɛnts, əbˈWt twˈɛnti pəɹsˈɛnt ˈɔf. ## PRP VBZ \$ CD , RB CD RB .",
            "She's used to it, but he used a knife." to
                "ʃˌiz jˈuzd tʊ ɪt, bˌʌt hi jˈuzd ɐ nˈIf. ## PRP VBN IN PRP , CC PRP VBD DT NN .",
            "Dr. Smith moved to the U.S. in 1998." to
                "dˈɑktəɹ smˈɪθ mˈuvd tə ðə jˌuˈɛs ɪn nˌIntˈin nˈIndi ˈAt. ## NNP NNP VBD IN DT NNP IN CD .",
            "Wi-Fi isn't working on my iPhone." to
                "wˈIfˌI ˈɪzᵊnt wˈɜɹkɪŋ ˌɔn mI ˈIfˌOn. ## NNP RB VBG IN PRP\$ NNP .",
            "McDonald's is on the 3rd floor." to
                "məkdˈɑnəldz ɪz ˌɔn ðə θˈɜɹd flˈɔɹ. ## NNP VBZ IN DT JJ NN .",
            )
            for ((text, want) in expected) assertEquals(text, want, voice.describe(text))
        } finally {
            voice.release()
        }
        assertTrue("英语应有离线朗读（nano-edge）", app.controller.speaker.hasOfflineVoice(Lang.EN))
        for (text in listOf("Hello, welcome.", "The flight CA123 leaves at 7:45 from gate B12. It costs \$12.50, about 20% off.")) {
            val t = System.currentTimeMillis()
            val n = app.controller.speaker.synthesize(text, Lang.EN)
            log("TTS EN nano-edge samples=$n (${System.currentTimeMillis() - t} ms) $text")
            // 24 kHz：短句至少半秒，长句至少 3 秒
            assertTrue("英语朗读没有生成声音", n > if (text.length < 20) 12000 else 72000)
        }
    }

    @Test
    fun d1_vietnameseVietTinyVoice() {
        // D-002R 越南语 VietTiny：读音转换里上百条正则，手机上的正则引擎和电脑上的不是同一个，
        // 先核对“写成词之后的样子”和读音符号跟电脑对照版（tests/bench/vi_g2p.py --expected 的前 10 句）一致，再真合成
        val pack = ModelCatalog.TTS_VI
        assertTrue("CI 没有放好模型：${pack.id}", app.models.isInstalled(pack))
        val dir = app.models.findFile(pack) { it.name == "viettiny_int8.onnx" }!!.parentFile!!
        val t0 = System.currentTimeMillis()
        val voice = com.offlinetranslator.app.tts.VietTinyVoice(dir, 2) { "hai_dang" }
        log("TTS VI VietTiny 加载 ${System.currentTimeMillis() - t0} ms")
        try {
            val expected = listOf(
            "Xin chào, rất vui được gặp bạn." to
                "xin chào, rất vui được gặp bạn. ## sˈin tʃˈaː2w, ɹˈəɜt̪ vˈuj ɗˌyə6c ɣˈa6p bˈaː6n.",
            "Giá vé là 1.250.000 đồng, giảm 20%." to
                "giá vé là một triệu hai trăm năm mươi nghìn đồng, giảm hai mươi phần trăm. ## zˈaːɜ vˈɛɜ lˌaː2 mˈo6t̪ tʃˈiɛ6w hˈaːj tʃˈam nˈam mˈyəj ŋˈi2n ɗˈo2ŋ, zˈaː4m hˈaːj mˈyəj fˈə2n tʃˈam.",
            "Chuyến bay VN123 cất cánh lúc 14:30 ngày 25/12/2026." to
                "chuyến bay việt nam một trăm hai mươi ba cất cánh lúc mười bốn giờ ba mươi phút ngày hai mươi lăm tháng mười hai năm hai nghìn không trăm hai mươi sáu. ## tʃwˈiɛɜn bˈaj vˈiɛ6t̪ nˈaːm mˈo6t̪ tʃˈam hˈaːj mˈyəj bˈaː kˈəɜt̪ kˈe-ɜɲ lˌuɜc mˈyə2j bˈoɜn zˈəː2 bˈaː mˈyəj fˈuɜt̪ ŋˈa2j hˈaːj mˈyəj lˈam tˈaːɜŋ mˈyə2j hˈaːj nˈam hˈaːj ŋˈi2n xˌoŋ tʃˈam hˈaːj mˈyəj sˈaɜw.",
            "Số điện thoại của tôi là 0912 345 678." to
                "số điện thoại của tôi là không chín một hai ba trăm bốn mươi lăm sáu trăm bảy mươi tám. ## sˈoɜ ɗˈiɛ6n twˈaː6j kˌuə4 t̪ˈoj lˌaː2 xˌoŋ tʃˈiɜn mˈo6t̪ hˈaːj bˈaː tʃˈam bˈoɜn mˈyəj lˈam sˈaɜw tʃˈam bˈa4j mˈyəj t̪ˈaːɜm.",
            "Tôi dùng iPhone và Wi-Fi ở khách sạn." to
                "tôi dùng i phone và wi fi ở khách sạn. ## t̪ˈoj zˈu2ŋ ˈaɪ fˈoʊn vˌaː2 wˈaɪ fˌaɪ ˈəː4 xˈe-ɜc sˈaː6n.",
            "TP. HCM cách Hà Nội khoảng 1.700 km." to
                "thành phố hồ chí minh cách hà nội khoảng một nghìn bảy trăm ki lô mét. ## tˈe-2ɲ fˈoɜ hˈo2 tʃˈiɜ mˈiɲ kˈe-ɜc hˈaː2 nˈo6j xwˌaː4ŋ mˈo6t̪ ŋˈi2n bˈa4j tʃˈam kˈi lˈo mˈɛɜt̪.",
            "Học sinh lớp 5 học máy in 3D." to
                "học sinh lớp năm học máy in ba đê. ## hˈɔ6k sˈiɲ lˈəːɜp nˈam hˈɔ6k mˈaɜj ˈin bˈaː ɗˈe.",
            "I read the book yesterday. It costs \$12.50." to
                "i read the book yesterday. it costs mười hai chấm năm không §usd. ## ˈaɪ ɹˈɛd ðə bˈʊk jˈɛstɚdˌeɪ. | ɪt kˈɔsts mˈyə2j hˈaːj tʃˈəɜm nˈam xˌoŋ jˈuː ˈɛs dˈiː.",
            "Nhiệt độ hôm nay là 32°C, độ ẩm 75%." to
                "nhiệt độ hôm nay là ba mươi hai độ xê, độ ẩm bảy mươi lăm phần trăm. ## ɲˈiɛ6t̪ ɗˈo6 hˈom nˈaj lˌaː2 bˈaː mˈyəj hˈaːj ɗˈo6 sˈe, ɗˈo6 ˈə4m bˈa4j mˈyəj lˈam fˈə2n tʃˈam.",
            "Anh ấy cao 1m75, nặng 68kg." to
                "anh ấy cao một mét bảy mươi lăm, nặng sáu mươi tám ki lô gam. ## ˈe-ɲ ˈəɪɜ kˈaːw mˈo6t̪ mˈɛɜt̪ bˈa4j mˈyəj lˈam, nˈa6ŋ sˈaɜw mˈyəj t̪ˈaːɜm kˈi lˈo ɣˈaːm.",
            )
            for ((text, want) in expected) assertEquals(text, want, voice.describe(text))
            // 词典里没有的词交给按字母猜读音的小模型（电脑上同一个模型给的是这两个结果）
            assertTrue(voice.describe("Tôi xem tivi ở Vincom.").endsWith("## t̪ˈoj sˈɛm tˈɪvi ˈəː4 vˈɪŋkɑːm."))
            // 语速：1.5 倍出来的声音明显短
            val cfg = { speed: Float -> com.k2fsa.sherpa.onnx.GenerationConfig(sid = 0, speed = speed) }
            val normal = voice.generate("Xin chào, rất vui được gặp bạn.", cfg(1f), null)
            val fast = voice.generate("Xin chào, rất vui được gặp bạn.", cfg(1.5f), null)
            log("TTS VI VietTiny 语速 1.0=$normal 1.5=$fast")
            assertTrue("越南语 1.5 倍语速没有变快：$normal → $fast", fast < normal * 0.85)
        } finally {
            voice.release()
        }
        assertTrue("越南语应有离线朗读（VietTiny）", app.controller.speaker.hasOfflineVoice(Lang.VI))
        for (text in listOf("Xin chào, rất vui được gặp bạn.", "Chuyến bay VN123 cất cánh lúc 14:30. Giá vé là 1.250.000 đồng, giảm 20%.")) {
            val t = System.currentTimeMillis()
            val n = app.controller.speaker.synthesize(text, Lang.VI)
            log("TTS VI VietTiny samples=$n (${System.currentTimeMillis() - t} ms) $text")
            // 24 kHz：短句至少 1 秒，长句至少 5 秒
            assertTrue("越南语朗读没有生成声音", n > if (text.length < 40) 24000 else 120000)
        }
    }

    @Test
    fun d2_speakOfflineStreaming() = runBlocking {
        // 走真实的边生成边播放路径（JNI 回调 + AudioTrack）。2026-12-12 真机在这里 SIGABRT：
        // 回调签名不对时整个进程会被杀掉，本测试随之失败。
        for ((lang, text) in listOf(Lang.ZH to "你好，欢迎使用。", Lang.EN to "Hello there.")) {
            assertTrue("应有离线朗读：$lang", app.controller.speaker.hasOfflineVoice(lang))
            val t = System.currentTimeMillis()
            app.controller.speaker.speak(text, lang, 1.0f)
            log("SPEAK $lang (${System.currentTimeMillis() - t} ms)")
        }
    }

    @Test
    fun d3_prefetchSpeech() = runBlocking {
        // 停顿时提前合成第一段（D-007，R29）：同一段文字先 prefetch 再念，应直接用上提前合成的声音、出声更快；
        // 文字不一样就不用（照常合成）。耗时在日志 PREFETCH 行（每轮提速对比用）。
        val sp = app.controller.speaker
        for ((lang, text) in listOf(Lang.ZH to "好的，我们明天早上九点在酒店大堂见面吧。", Lang.EN to "Sure, let's meet in the hotel lobby at nine tomorrow.")) {
            assertTrue("应有离线朗读：$lang", sp.hasOfflineVoice(lang))
            sp.speak(text, lang, 1.0f)
            val cold = sp.lastFirstAudioMs
            assertFalse(sp.lastUsedPrefetch)
            sp.prefetch(text, lang, 1.0f)
            delay(8_000)  // 模拟器上合成一小段的时间之内足够（真机是停顿判定那不到一秒里做完）
            sp.speak(text, lang, 1.0f)
            val warm = sp.lastFirstAudioMs
            val used = sp.lastUsedPrefetch
            sp.prefetch(text + "。", lang, 1.0f)
            delay(3_000)
            sp.speak(text, lang, 1.0f)
            val other = sp.lastUsedPrefetch
            log("PREFETCH $lang 不提前 首声 ${cold}ms · 提前合成 首声 ${warm}ms（用上=$used）· 文字不同用上=$other")
            assertTrue("提前合成没用上：$lang", used)
            assertFalse("文字不同也用了提前合成：$lang", other)
            assertTrue("提前合成后首声没变快：$lang cold=$cold warm=$warm", warm in 0 until cold)
        }
    }

    @Test
    fun e_offlineTranslation() = runBlocking {
        val mt = OfflineTranslator(app.models, app.settings)
        var t = System.currentTimeMillis()
        mt.ensureLoaded()
        log("MT load ${System.currentTimeMillis() - t} ms")
        for ((from, to, text) in listOf(
            Triple(Lang.EN, Lang.ZH, "Where is the nearest subway station?"),
            Triple(Lang.ZH, Lang.EN, "请问最近的地铁站在哪里？"),
            Triple(Lang.ZH, Lang.TH, "谢谢你的帮助。"),
        )) {
            t = System.currentTimeMillis()
            var partials = 0
            val out = mt.translate(text, from, to) { partials++ }
            log("MT $from->$to (${System.currentTimeMillis() - t} ms, partial updates=$partials): $out")
            assertTrue("译文为空：$from->$to", out.isNotBlank())
            assertTrue("译文应逐字显示", partials > 0)
            // D-010L：英→中、中→泰（普通对话）由 VoxNexus 小模型翻（CI 放好了 mt-vnx 包，模拟器上是不用 AVX 的通用版本）；
            // D-022 起中→英退回混元（成人微调版把故宫等名胜翻坏）；D-006E（用户 12-23“英中互译快速档普通句子默认小模型”）
            // 中→英普通句回到原版小模型（专名先按词表换），三个方向普通句都由 VoxNexus 翻
            log("MT $from->$to 用的模型：${mt.lastModel}（VoxNexus 可用=${VnxBridge.available}）")
            val vnx = mt.lastModel?.let { it.contains("vnx", true) || it.contains("voxnexus", true) } == true
            if (VnxBridge.available) assertTrue("$from->$to 应由 VoxNexus 翻：${mt.lastModel}", vnx)
            // 12-22：普通句用原版快模型（成人口语微调版普通句会冒性话），文件名里没有 adult
            if (VnxBridge.available && vnx) assertFalse("$from->$to 普通句应由原版快模型翻：${mt.lastModel}", mt.lastModel!!.contains("adult", true))
        }

        // D-002N：快模型带前两句对话。单看“I'm a medium.”会翻成“我是通灵者”，接着问尺码的话要翻成中号；译文里不能混进前文
        if (VnxBridge.available) {
            val h = listOf(
                com.offlinetranslator.app.mt.Turn(Lang.EN, "Can I try this on?", "我可以试穿一下吗?", fresh = true),
                com.offlinetranslator.app.mt.Turn(Lang.ZH, "可以，你穿什么尺码？", "Sure, what size are you?", fresh = true),
            )
            val used = com.offlinetranslator.app.mt.VnxContext.used
            val out = mt.translateStreaming("I'm a medium.", Lang.EN, Lang.ZH, h) { }
            log("MT 带前两句：$out")
            assertTrue("没带上前文", com.offlinetranslator.app.mt.VnxContext.used > used)
            assertTrue("带前文后应翻成中号：$out", "中号" in out)
            assertFalse("前文混进了译文：$out", "◆" in out || "试穿" in out)
        }

        // CI 放的文件名是 model-mirror 原名（VoxNexus-MT-…），App 下载的是 mt-vnx-…，两种都认
        fun isVnx(m: String?) = m != null && (m.contains("vnx", true) || m.contains("voxnexus", true))
        // D-021：成人口语微调版 VoxNexus——亲密模式开着时英→中成人句也交给它；中→英成人句走混元（D-022 起中→英整个方向都走混元）
        run {
            val ac = com.offlinetranslator.app.mt.AdultContext
            val m0 = ac.mode; val a0 = ac.always
            try {
                ac.mode = true; ac.always = true; ac.reset()
                t = System.currentTimeMillis()
                val en = mt.translate("Fuck me harder, don't stop.", Lang.EN, Lang.ZH) { }
                log("亲密模式 EN->ZH (${System.currentTimeMillis() - t} ms, ${mt.lastModel}): $en")
                assertTrue(en.isNotBlank())
                if (VnxBridge.available) assertTrue("亲密模式英→中应由 VoxNexus 翻：${mt.lastModel}", isVnx(mt.lastModel))
                if (VnxBridge.available) assertTrue("亲密模式英→中成人句应由成人口语微调版翻：${mt.lastModel}", mt.lastModel!!.contains("adult", true))
                t = System.currentTimeMillis()
                val zh = mt.translate("爸爸，再深一点", Lang.ZH, Lang.EN) { }
                log("亲密模式 ZH->EN (${System.currentTimeMillis() - t} ms, ${mt.lastModel}): $zh")
                assertTrue(zh.isNotBlank())
                assertFalse("亲密模式中→英成人句应用混元：${mt.lastModel}", isVnx(mt.lastModel))
            } finally {
                ac.mode = m0; ac.always = a0; ac.reset()
            }
        }

        // 用户 12-22“快模型可以在选项里自己选”：打开“翻译优先速度”后中→英也交给 VoxNexus；
        // D-006E 起中→英普通句默认就走小模型，关掉“优先速度”普通句照样是小模型（这个开关只管亲密句）
        run {
            val p0 = app.settings.preferFastMt
            try {
                app.settings.preferFastMt = true
                t = System.currentTimeMillis()
                val fast = mt.translate("请问最近的地铁站在哪里？", Lang.ZH, Lang.EN) { }
                log("优先速度 ZH->EN (${System.currentTimeMillis() - t} ms, ${mt.lastModel}): $fast")
                assertTrue(fast.isNotBlank())
                if (VnxBridge.available) assertTrue("打开优先速度后中→英应由 VoxNexus 翻：${mt.lastModel}", isVnx(mt.lastModel))
                app.settings.preferFastMt = false
                mt.translate("请问最近的地铁站在哪里？", Lang.ZH, Lang.EN) { }
                if (VnxBridge.available) assertTrue("关掉优先速度后中→英普通句仍由小模型翻（D-006E）：${mt.lastModel}", isVnx(mt.lastModel))
            } finally {
                app.settings.preferFastMt = p0
            }
        }

        // 流式接口：逐 token 回调（含多字节汉字拼接）、首字耗时
        t = System.currentTimeMillis()
        var firstMs = -1L
        val parts = ArrayList<String>()
        val streamed = mt.translateStreaming("Where is the nearest subway station?", Lang.EN, Lang.ZH) { p ->
            if (firstMs < 0) firstMs = System.currentTimeMillis() - t
            parts += p
        }
        log("MT stream EN->ZH (first ${firstMs} ms, total ${System.currentTimeMillis() - t} ms, parts=${parts.size}): $streamed")
        assertTrue("流式译文为空", streamed.isNotBlank())
        assertTrue("流式译文应多次回调", parts.size > 1)
        assertTrue("不应出现被切断的半个字符", parts.none { it.contains('\uFFFD') })
        assertTrue("回调内容应不断变长", parts.zipWithNext().all { (a, b) -> b.startsWith(a) })

        // 取消：收到首段后取消协程，生成应在下一个 token 处停止
        val firstPart = kotlinx.coroutines.CompletableDeferred<Unit>()
        val job = launch(kotlinx.coroutines.Dispatchers.Default) {
            mt.translateStreaming("Excuse me, could you tell me how to get to the airport? I have a flight at ten tomorrow morning and I do not want to be late.", Lang.EN, Lang.ZH) {
                firstPart.complete(Unit)
            }
        }
        withTimeout(60_000) { firstPart.await() }
        t = System.currentTimeMillis()
        job.cancel()
        job.join()
        val cancelMs = System.currentTimeMillis() - t
        log("MT stream cancel took $cancelMs ms")
        assertTrue("取消太慢：$cancelMs ms", cancelMs < 3000)
        mt.release()
    }

    @Test
    fun f_fullPipelineThroughController() = runBlocking {
        val wav = File(src, "en.wav")
        if (!wav.exists()) return@runBlocking
        val c = app.controller
        c.clear()
        val t = System.currentTimeMillis()
        c.submitAudio(Side.PARTNER, readWav16k(wav))
        withTimeout(180_000) {
            while (c.state.value.messages.lastOrNull()?.status.let { it != MsgStatus.DONE && it != MsgStatus.FAILED }) delay(100)
        }
        val m = c.state.value.messages.last()
        log("PIPELINE (${System.currentTimeMillis() - t} ms) heard='${m.source}' translated='${m.translation}' error=${m.error}")
        assertEquals(m.error, MsgStatus.DONE, m.status)
        assertTrue(m.translation.any { it in '一'..'鿿' })
    }

    /**
     * 换语言（这里用对调）时，之前说完还排着队的话作废，不拿新语言去识别翻译（审查 A3）：
     * 连送三段英语后马上对调两边语言，最多只有已经在处理的那一段留下，排队的两段不出气泡；换回来后照常能用。
     */
    @Test
    fun f1_speechQueuedBeforeLanguageSwapIsDropped() = runBlocking {
        val wav = File(src, "en.wav")
        if (!wav.exists()) return@runBlocking
        val c = app.controller
        c.clear()
        val audio = readWav16k(wav)
        val my = c.settings.myLang
        val partner = c.settings.partnerLang
        try {
            repeat(3) { c.submitAudio(Side.PARTNER, audio) }
            c.settings.myLang = partner
            c.settings.partnerLang = my
            c.onLanguagesChanged()
            withTimeout(180_000) {
                var quiet = 0
                while (quiet < 20) {
                    val st = c.state.value
                    quiet = if (!st.busy && st.messages.none { it.status == MsgStatus.RECOGNIZING || it.status == MsgStatus.TRANSLATING }) quiet + 1 else 0
                    delay(100)
                }
            }
            val n = c.state.value.messages.size
            log("LANGSWAP 留下 $n 个气泡")
            assertTrue("换语言前排队的话没有作废：留下 $n 个气泡", n <= 1)
        } finally {
            c.settings.myLang = my
            c.settings.partnerLang = partner
            c.onLanguagesChanged()
            c.clear()
        }
    }

    /**
     * 停顿时提前识别和翻译（R29）：先送“停顿到一半切出的一段”，等它在后台识别、翻译完，再送一模一样的正式那段，
     * 应直接用上提前翻好的译文（耗时一行带“停顿时已提前翻译”），译文照常是中文；
     * 再试对不上的情况（提前那段只有前一半）：作废提前结果、照常翻译，不能出错。
     */
    @Test
    fun f2_earlyRecognitionAndTranslation() = runBlocking {
        val wav = File(src, "en.wav")
        if (!wav.exists()) return@runBlocking
        val c = app.controller
        val s = app.settings
        val oldTiming = s.showTiming
        s.showTiming = true
        s.earlyAsr = true
        s.speakEnabled = true  // 看停顿时有没有连朗读第一段也提前合成好（D-007）
        try {
            val audio = readWav16k(wav)
            suspend fun waitDone() = withTimeout(180_000) {
                while (c.state.value.messages.lastOrNull()?.status.let { it != MsgStatus.DONE && it != MsgStatus.FAILED }) delay(50)
            }
            // 1) 对得上：提前那段 = 正式那段
            c.clear()
            val hitsBeforeHit = c.speaker.prefetchHits
            c.submitEarlyAudio(Side.PARTNER, audio)
            delay(20_000)  // 模拟器上识别 + 翻译一句的时间之内足够
            val t = System.currentTimeMillis()
            c.submitAudio(Side.PARTNER, audio)
            waitDone()
            val hit = c.state.value.messages.last()
            val hitMs = System.currentTimeMillis() - t
            log("EARLY hit ($hitMs ms) heard='${hit.source}' translated='${hit.translation}' timing=${hit.timing} error=${hit.error}")
            assertEquals(hit.error, MsgStatus.DONE, hit.status)
            assertTrue(hit.translation.any { it in '一'..'鿿' })
            assertTrue("没用上提前翻译：${hit.timing}", hit.timing?.contains("停顿时已提前翻译") == true)
            val hitsBefore = hitsBeforeHit
            withTimeout(60_000) { while (c.speaker.isSpeaking.value) delay(50) }
            log("EARLY hit 朗读 最后一段首声 ${c.speaker.lastFirstAudioMs}ms 用上提前合成 ${c.speaker.prefetchHits - hitsBefore} 段")
            assertTrue("停顿时提前合成的第一段没用上", c.speaker.prefetchHits > hitsBefore)
            // 2) 对不上：提前那段只有前一半（用户停一下又接着说）
            c.clear()
            val hitsBeforeMiss = c.speaker.prefetchHits
            c.submitEarlyAudio(Side.PARTNER, audio.copyOf(audio.size / 2))
            delay(3_000)
            val t2 = System.currentTimeMillis()
            c.submitAudio(Side.PARTNER, audio)
            waitDone()
            val miss = c.state.value.messages.last()
            log("EARLY miss (${System.currentTimeMillis() - t2} ms) heard='${miss.source}' translated='${miss.translation}' timing=${miss.timing} error=${miss.error}")
            assertEquals(miss.error, MsgStatus.DONE, miss.status)
            assertTrue(miss.translation.any { it in '一'..'鿿' })
            assertTrue("对不上的提前结果不该用：${miss.timing}", miss.timing?.contains("停顿时已提前") != true)
            withTimeout(60_000) { while (c.speaker.isSpeaking.value) delay(50) }
            log("EARLY miss 朗读 最后一段首声 ${c.speaker.lastFirstAudioMs}ms 用上提前合成 ${c.speaker.prefetchHits - hitsBeforeMiss} 段")
            assertEquals("对不上的提前合成不该用", hitsBeforeMiss, c.speaker.prefetchHits)
            assertEquals(hit.source, miss.source)
        } finally {
            s.showTiming = oldTiming
            s.speakEnabled = false
            c.speaker.stopNow()
        }
    }

    @Test
    fun g_autoModeDetectsSpeaker() = runBlocking {
        val c = app.controller
        for ((name, expect) in listOf("en.wav" to Side.PARTNER, "zh.wav" to Side.ME)) {
            val wav = File(src, name)
            if (!wav.exists()) continue
            c.clear()
            val t = System.currentTimeMillis()
            c.submitAudio(null, readWav16k(wav))
            withTimeout(180_000) {
                while (c.state.value.messages.lastOrNull()?.status.let { it != MsgStatus.DONE && it != MsgStatus.FAILED }) delay(100)
            }
            val m = c.state.value.messages.last()
            log("AUTO $name (${System.currentTimeMillis() - t} ms) side=${m.side} ${m.fromLang}->${m.toLang} heard='${m.source}' translated='${m.translation}' error=${m.error}")
            assertEquals(m.error, MsgStatus.DONE, m.status)
            assertEquals("自动模式判断错了说话人：$name", expect, m.side)
        }
    }

    /** 模拟真机操作：打开对话页，点说话按钮，用真麦克风收音几秒，App 不能闪退 */
    @Test
    fun h_tapToSpeakWithRealMicrophone() {
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(2000)
            for (auto in listOf(false, true)) {
                app.settings.autoDetect = auto
                sc.onActivity { app.controller.toggle(Side.ME) }
                Thread.sleep(6000)
                val st = app.controller.state.value
                log("MIC auto=$auto activeSide=${st.activeSide} autoListening=${st.autoListening} level=${app.controller.level.value} notice=${st.notice}")
                sc.onActivity { assertTrue(!it.isFinishing); app.controller.stopListening() }
                Thread.sleep(1000)
            }
        }
    }

    /**
     * 看上下文的打分小模型（D-009，intimacy_jni.cpp ↔ IntimacyBridge）：加载、打分不是 NaN、每句耗时打日志（真机预算 30 ms/句）。
     * CI 放的是 intimacy-ft（第三版 me5s-pair3）；和 torch 算的对照分（intimacy-test/ref.json，同一个模型）比一比。
     * 正式文件下载不到、用了测试替身时（目录里有 .fallback 标记）用 intimacy-test/head.json 的线性头。
     */
    @Test
    fun c2_contextScorerModel() {
        val meta = app.assets.open(ContextScorer.META_ASSET).bufferedReader().use { ContextScorer.parseMeta(it.readText()) }
        val dir = app.models.dirOf(ModelCatalog.INTIMACY_FT)
        val file = File(dir, meta.modelFile)
        assertTrue("CI 没有放好打分小模型：$file", file.isFile)
        val testDir = File(app.models.root, "intimacy-test")
        val standIn = File(dir, ".fallback").exists()
        val (w, b) = if (standIn) {
            val head = JSONObject(File(testDir, "head.json").readText())
            val wa = head.getJSONArray("w")
            FloatArray(wa.length()) { wa.getDouble(it).toFloat() } to head.getDouble("b").toFloat()
        } else (meta.w to meta.b)
        log("打分小模型：${file.name}（${file.length() / 1048576} MB）${if (standIn) "，测试替身" else ""}")
        var t0 = android.os.SystemClock.elapsedRealtime()
        val h = IntimacyBridge.load(file.path, ContextScorerLoader.THREADS, w, b)
        log("打分小模型加载 ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        assertTrue("打分小模型加载失败（看 logcat 的 IntimacyCore）", h != 0L)
        try {
            fun score(text: String, ctx: List<String>): Float {
                val t = System.nanoTime()
                val r = IntimacyBridge.nativeScore(h, text, ctx.toTypedArray())
                log("打分 %.1f ms：%s | 上文 %s → %.4f".format((System.nanoTime() - t) / 1e6, text, ctx, r))
                return r
            }
            score("预热", emptyList())
            val items = listOf(
                "再深一点，别停" to listOf("宝贝，舒服吗？"),
                "Right there, don't stop." to listOf("How's the pressure on your shoulders?"),
                "What time does the train leave?" to emptyList(),
            )
            val times = items.map { (text, ctx) ->
                t0 = System.nanoTime()
                assertFalse("$text 打出 NaN", score(text, ctx).isNaN())
                (System.nanoTime() - t0) / 1e6
            }
            log("打分小模型每句 %s ms（真机预算 30 ms）".format(times.joinToString { "%.1f".format(it) }))
            // 只带最后 2 句上文（和训练时一样）
            assertEquals(score("再深一点，别停", listOf("教练，我这样蹲对吗？", "宝贝，舒服吗？")),
                score("再深一点，别停", listOf("无关的一句", "教练，我这样蹲对吗？", "宝贝，舒服吗？")), 0f)
            val refFile = File(testDir, "ref.json")
            if (refFile.isFile) {
                // torch（fp32）和 q8_0 量化后的 llama.cpp 有差别（第三版电脑上 1175 句实测最大 0.46），只挡明显算错的（分词错、位置错会差好几分）
                val ref = JSONObject(refFile.readText())
                val ri = ref.getJSONArray("items")
                val rl = ref.getJSONArray("logit")
                for (i in 0 until ri.length()) {
                    val it = ri.getJSONArray(i)
                    val ca = it.getJSONArray(1)
                    val got = score(it.getString(0), List(ca.length()) { k -> ca.getString(k) })
                    val want = rl.getDouble(i)
                    assertEquals("对照分第 $i 条", want, got.toDouble(), 1.5)
                    if (Math.abs(want) > 1) assertEquals("对照分第 $i 条正负号", Math.signum(want), Math.signum(got.toDouble()), 0.0)
                }
            }
            // 接进 ContextScorer（App 里由 ContextScorerLoader 装上；这里随便给个校准，只看能接通）
            val sc = ContextScorer(ContextScorer.RawScorer { t, c -> IntimacyBridge.nativeScore(h, t, c.toTypedArray()) },
                mapOf("zh" to ContextScorer.LangCal(0.0, 4.0, 0.3)))
            assertTrue(sc.score("再深一点，别停", "zh", listOf("宝贝，舒服吗？")) != null)
        } finally {
            IntimacyBridge.nativeFree(h)
        }
    }

    /**
     * 越南语专用的打分小模型（D-010，intimacy-ft-javi = me5b-javi1，multilingual-e5-base，768 维，约 300 MB）：
     * 用 ft-meta.json 里 models.javi 的线性头加载、和 torch 算的对照分（intimacy-test-javi/ref.json）比，每句耗时打日志
     * （手机按 e5-small 推约 12–16 ms，预算 50 ms）；再按 App 的方式（ContextScorer，越南语统一写法、veto）接通。
     */
    @Test
    fun c3_contextScorerJaviModel() {
        val meta = app.assets.open(ContextScorer.META_ASSET).bufferedReader().use { ContextScorer.parseMeta(it.readText()) }
        val vi = meta.langs.getValue("vi")
        val spec = meta.models.getValue(vi.model)
        val file = File(app.models.dirOf(ModelCatalog.INTIMACY_FT_JAVI), spec.file)
        assertTrue("CI 没有放好越南语打分模型：$file", file.isFile)
        log("越南语打分模型：${file.name}（${file.length() / 1048576} MB），线性头 ${spec.w.size} 维")
        var t0 = android.os.SystemClock.elapsedRealtime()
        val h = IntimacyBridge.load(file.path, ContextScorerLoader.THREADS, spec.w, spec.b)
        log("越南语打分模型加载 ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        assertTrue("越南语打分模型加载失败（看 logcat 的 IntimacyCore）", h != 0L)
        try {
            fun score(text: String, ctx: List<String>): Float {
                val t = System.nanoTime()
                val r = IntimacyBridge.nativeScore(h, text, ctx.toTypedArray())
                log("javi 打分 %.1f ms：%s | 上文 %s → %.4f".format((System.nanoTime() - t) / 1e6, text, ctx, r))
                return r
            }
            score("chào", emptyList())
            val times = listOf(
                "nhanh lên anh đừng dừng lại" to listOf("anh ơi em sướng quá"),
                "cho em hỏi ga tàu ở đâu" to emptyList(),
                "em mới mua hôm qua đó" to listOf("bữa nay em mặc đầm đỏ dễ thương quá trời"),
            ).map { (text, ctx) ->
                t0 = System.nanoTime()
                assertFalse("$text 打出 NaN", score(text, ctx).isNaN())
                (System.nanoTime() - t0) / 1e6
            }
            log("越南语打分模型每句 %s ms（手机预算 50 ms）".format(times.joinToString { "%.1f".format(it) }))
            val refFile = File(File(app.models.root, "intimacy-test-javi"), "ref.json")
            assertTrue("CI 没有放好越南语打分模型的对照分：$refFile", refFile.isFile)
            // torch（fp32）对 q8_0 的 llama.cpp：电脑上 360 句原始分差中位 0.043；只挡明显算错的（维数、分词、位置错会差好几分）
            val ref = JSONObject(refFile.readText())
            val ri = ref.getJSONArray("items")
            val rl = ref.getJSONArray("logit")
            for (i in 0 until ri.length()) {
                val it = ri.getJSONArray(i)
                val ca = it.getJSONArray(1)
                val got = score(it.getString(0), List(ca.length()) { k -> ca.getString(k) })
                val want = rl.getDouble(i)
                assertEquals("javi 对照分第 $i 条", want, got.toDouble(), 1.5)
                if (Math.abs(want) > 1) assertEquals("javi 对照分第 $i 条正负号", Math.signum(want), Math.signum(got.toDouble()), 0.0)
            }
            // 按 App 的方式接通：越南语走 javi，其他语言没装默认那份时当没接
            val sc = ContextScorer(mapOf(vi.model to ContextScorer.RawScorer { t, c -> IntimacyBridge.nativeScore(h, t, c.toTypedArray()) }), meta.langs)
            assertTrue(sc.enabled("vi"))
            assertFalse(sc.enabled("en"))
            val a = sc.score("Thiệt hông? Em mới mua hôm qua đó.", "vi", listOf("Bữa nay em mặc đầm đỏ dễ thương quá trời."))
            val b = sc.score("thiệt hông em mới mua hôm qua đó", "vi", listOf("bữa nay em mặc đầm đỏ dễ thương quá trời"))
            assertTrue(a != null)
            if (vi.norm) assertEquals("越南语统一写法后打分：有没有标点分数一样", b!!, a!!, 1e-9)
        } finally {
            IntimacyBridge.nativeFree(h)
        }
    }

    /** 拍照翻译（D-001P）：画一张菜单图，真模型找文字+认字+版面分组 */
    @Test
    fun c4_photoOcr() {
        fun page(lines: List<String>): android.graphics.Bitmap {
            val bmp = android.graphics.Bitmap.createBitmap(1200, 160 + 110 * lines.size, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(bmp)
            cv.drawColor(android.graphics.Color.WHITE)
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; textSize = 56f }
            lines.forEachIndexed { i, t -> cv.drawText(t, 80f, 140f + 110f * i, p) }
            return bmp
        }
        fun run(lang: Lang, lines: List<String>, want: List<String>, recPack: com.offlinetranslator.app.model.ModelPack? = null, rtl: Boolean = false) {
            val det = ModelCatalog.OCR_DET
            val rec = recPack ?: ModelCatalog.OCR_REC_PACKS.first { it.id == com.offlinetranslator.app.ocr.OcrEngine.recPackFor(lang) }
            assertTrue("CI 没有放好拍照翻译模型 ${det.id}/${rec.id}", app.models.isInstalled(det) && app.models.isInstalled(rec))
            val alt = if (recPack != null) null else ModelCatalog.ocrPacksFor(lang).getOrNull(2)
            assertTrue("CI 没有放好拍照翻译模型 ${alt?.id}", alt == null || app.models.isInstalled(alt))
            com.offlinetranslator.app.ocr.OcrEngine(app.models.dirOf(det), app.models.dirOf(rec), 4, altDir = alt?.let { app.models.dirOf(it) }).use { eng ->
                assertTrue("文字识别模型加载失败", eng.ok)
                val out = eng.recognize(page(lines))
                val blocks = com.offlinetranslator.app.ocr.OcrLayout.blocks(out.map { it.quad }, out.map { it.text }, rtl)
                val all = out.joinToString(" | ") { it.text }
                log("OCR $lang ${rec.id} ${eng.lastTiming}: $all ；分块 ${blocks.size}")
                val flat = all.replace(" ", "")
                want.forEach { assertTrue("$lang 没认出「$it」：$all", flat.contains(it.replace(" ", ""))) }
            }
        }
        run(Lang.ZH, listOf("宫保鸡丁 38元", "麻婆豆腐 26元", "本合同自双方签字之日起生效"), listOf("宫保鸡丁", "麻婆豆腐", "38", "合同"))
        run(Lang.EN, listOf("Grilled Salmon  $24.50", "Caesar Salad  $12.00", "This Agreement is effective"), listOf("Grilled Salmon", "24.50", "Agreement"))
        run(Lang.TH, listOf("ข้าวผัดกุ้ง 60 บาท", "ต้มยำกุ้ง 120 บาท"), listOf("ข้าวผัดกุ้ง", "120"))
        // D-003P：韩文、越南文也是两个识别模型配对（Qota / VieSVTR）
        run(Lang.KO, listOf("김치찌개 9,000원", "불고기 15,000원"), listOf("김치찌개", "불고기"))
        run(Lang.VI, listOf("Phở bò tái 50.000đ", "Bánh mì thịt 25.000đ"), listOf("Phở bò", "Bánh mì"))
        // D-010P：阿拉伯文（从右往左，认出来要是阅读顺序）、俄文（西里尔文专用模型；俄语线的 Lang.RU 合进来之前直接指定模型包）
        assertEquals("ocr-rec-ar", com.offlinetranslator.app.ocr.OcrEngine.recPackFor(Lang.AR))
        run(Lang.AR, listOf("شاورما دجاج 25 ر.س", "كباب لحم مشوي"), listOf("شاورما", "دجاج", "كباب"), rtl = true)
        run(Lang.EN, listOf("Борщ с говядиной 350 ₽", "Пельмени домашние 290 ₽", "Договор вступает в силу"),
            listOf("Борщ", "Пельмени", "Договор"), recPack = ModelCatalog.OCR_REC_RU)
    }

    /**
     * 实时取景翻译（E10）耗电量尺：用户“先量手机耗电和发热，再定认的频率”。模拟器没有相机，直接喂画好的菜单帧（1280×960）和它的小图，
     * 每秒 10 次（同 LiveSession.THUMBS_PER_SECOND），按每分钟处理器秒数比：
     * ① 一直对着同一张菜单（应只认 1–2 次，几乎不耗电）；② 每 1.2 秒换一张菜单（最坏情况），认字间隔 0.5 / 1 / 2 秒各 20 秒。
     * 只量认字（翻译换成原样返回：取景时同一行只翻一次，翻译耗电和拍照一样）。结果打 LIVE_POWER 一行进 device-log。
     */
    @Test
    fun c5_photoLivePower() {
        fun menu(seed: Int): android.graphics.Bitmap {
            val dishes = listOf("Grilled Salmon", "Caesar Salad", "Beef Burger", "Fish and Chips", "Tomato Soup", "Apple Pie",
                "Chicken Wings", "Pasta Carbonara", "Iced Latte", "Green Tea", "Lemon Tart", "Club Sandwich")
            val bmp = android.graphics.Bitmap.createBitmap(1280, 960, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(bmp)
            cv.drawColor(android.graphics.Color.rgb(250 - seed * 7, 246, 236))
            // 四页排版各不相同（行数、字号、行距、缩进），像翻到另一页菜单
            val size = floatArrayOf(54f, 64f, 46f, 72f)[seed % 4]
            val rows = intArrayOf(7, 5, 9, 4)[seed % 4]
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; textSize = size }
            for (k in 0 until rows) {
                val d = dishes[(seed * 5 + k) % dishes.size]
                cv.drawText("$d  ${8 + (seed * 3 + k) % 20}.50", 90f + seed * 60, 130f + seed * 25 + size * 2f * k, p)
            }
            return bmp
        }
        fun thumb(b: android.graphics.Bitmap): IntArray {
            val px = IntArray(b.width * b.height)
            b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
            return com.offlinetranslator.app.ocr.LiveGate.thumbFromY({ i -> val c = px[i]; ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10 }, b.width, b.height, b.width)
        }
        val det = ModelCatalog.OCR_DET
        val rec = ModelCatalog.OCR_REC_PACKS.first { it.id == com.offlinetranslator.app.ocr.OcrEngine.recPackFor(Lang.EN) }
        assertTrue("CI 没有放好拍照翻译模型", app.models.isInstalled(det) && app.models.isInstalled(rec))
        val frames = (0 until 4).map { menu(it) }
        val thumbs = frames.map { thumb(it) }
        val photo = com.offlinetranslator.app.ocr.PhotoSession(app, app.controller, app.models).apply { from = Lang.EN; to = Lang.ZH }
        val out = org.json.JSONObject()
        fun scenario(name: String, interval: Long, seconds: Int, sceneMs: Long) {
            val live = com.offlinetranslator.app.ocr.LiveSession(app, photo, translate = { t, _ -> t })
            live.gate.intervalMs = interval
            // 先认一次，把识别模型加载好（加载不算进量尺）
            if (name == "warm") { runBlocking { photo.recognizeFrame(frames[0]) } }
            val cpu0 = android.os.Process.getElapsedCpuTime()
            val t0 = android.os.SystemClock.uptimeMillis()
            var now = t0
            while (now - t0 < seconds * 1000L) {
                val k = (((now - t0) / sceneMs) % frames.size).toInt()
                live.onThumb({ thumbs[k] }, now) { frames[k] }
                Thread.sleep(100)
                now = android.os.SystemClock.uptimeMillis()
            }
            // 等最后一次认字做完
            var w = 0
            while (w++ < 100 && live.recognitions > 0 && live.blocks.isEmpty()) Thread.sleep(50)
            Thread.sleep(1500)
            val cpuMs = android.os.Process.getElapsedCpuTime() - cpu0
            val wall = android.os.SystemClock.uptimeMillis() - t0
            val o = org.json.JSONObject()
                .put("interval_ms", interval).put("scene_ms", sceneMs).put("seconds", wall / 1000.0)
                .put("recognitions", live.recognitions)
                .put("ms_per_recognition", if (live.recognitions > 0) live.recognizeMs / live.recognitions else 0)
                .put("gate_us_per_call", if (live.gateCalls > 0) live.gateNs / live.gateCalls / 1000 else 0)
                .put("cpu_s_per_min", cpuMs / 1000.0 * 60000.0 / wall)
                .put("blocks", live.blocks.size)
            out.put(name, o)
            log("LIVE_POWER $name $o")
            live.close()
        }
        scenario("warm", 1000, 5, 1_000_000)
        scenario("still", 1000, 20, 1_000_000)
        scenario("change_500", 500, 20, 1200)
        scenario("change_1000", 1000, 20, 1200)
        scenario("change_2000", 2000, 20, 1200)
        photo.close()
        // 拍照翻译借对话页的翻译模型翻菜单，测完放掉：后面 c_recognizeRealSpeech 自己再建一份识别器，
        // 模拟器只有 6 GB，翻译模型还占着时那一项会被系统按内存杀掉（第八批完整测试连续三次）
        app.controller.releaseTranslators()
        log("LIVE_POWER_JSON $out")
        // 对着同一张菜单：只该认 1–2 次（不重复认，省电的关键）
        val still = out.getJSONObject("still")
        assertTrue("对着同一画面认了 ${still.getInt("recognitions")} 次，应 ≤2", still.getInt("recognitions") <= 2)
        assertTrue("取景没认出菜单的字", still.getInt("blocks") > 0)
        // 每 1.2 秒换一页：20 秒里应重新认好几次（以前小图只取中心点，换页认不出来，只认了 2 次）
        val ch = out.getJSONObject("change_1000")
        assertTrue("换画面 20 秒只认了 ${ch.getInt("recognitions")} 次", ch.getInt("recognitions") >= 4)
    }

    /** 各种界面状态截图，CI 收集后上传，用来检查界面效果 */
    /**
     * 拓展功能第一批/第二批（D-017F）：打字翻译走完整翻译链路进气泡；常用句直接进气泡；
     * 录音文件翻译：系统解码 wav → 说话检测切句 → 识别 → 翻译（选中文字翻译用的同一个 translateDetached）。
     */
    @Test
    fun h2_extraFeatures() = runBlocking {
        val c = app.controller
        c.clear()
        c.submitText(Side.ME, "请问最近的地铁站在哪里？")
        withTimeout(180_000) {
            while (c.state.value.messages.lastOrNull()?.status.let { it != MsgStatus.DONE && it != MsgStatus.FAILED }) delay(100)
        }
        val typed = c.state.value.messages.last()
        log("TYPED '${typed.source}' -> '${typed.translation}' error=${typed.error}")
        assertEquals(typed.error, MsgStatus.DONE, typed.status)
        assertEquals(Lang.ZH, typed.fromLang)
        assertTrue(typed.translation.any { it in 'a'..'z' })

        c.addPhrase(Side.ME, "谢谢", "Thank you.")
        val phrase = c.state.value.messages.last()
        assertEquals("Thank you.", phrase.translation)
        assertEquals(MsgStatus.DONE, phrase.status)

        val wav = File(src, "en.wav")
        if (!wav.exists()) return@runBlocking
        val copy = File(app.cacheDir, "file-test.wav").also { wav.copyTo(it, overwrite = true) }
        val t0 = System.currentTimeMillis()
        val decoded = com.offlinetranslator.app.file.AudioFileDecoder.decode(app, android.net.Uri.fromFile(copy))
        val ref = readWav16k(wav)
        log("FILE decode ${System.currentTimeMillis() - t0} ms: ${decoded.samples.size} vs wav ${ref.size}")
        assertTrue("解码长度对不上", kotlin.math.abs(decoded.samples.size - ref.size) < 1600)
        val pieces = com.offlinetranslator.app.file.FileSegmenter.segment(c.newVad(), decoded.samples)
        assertTrue("没切出句子", pieces.isNotEmpty())
        // 审查遗留 C8：文件翻译改成边解码边切句，切出来的句子要和“先整段解码再切”一样
        val streamedPieces = ArrayList<com.offlinetranslator.app.file.FileSegmenter.Piece>()
        var streamedSamples = 0
        com.offlinetranslator.app.file.FileSegmenter.Streaming(c.newVad()).use { seg ->
            com.offlinetranslator.app.file.AudioFileDecoder.stream(app, android.net.Uri.fromFile(copy)) { chunk ->
                streamedSamples += chunk.size
                streamedPieces += seg.accept(chunk)
            }
            streamedPieces += seg.finish()
        }
        log("FILE 边解码边切 ${streamedPieces.size} 句 / 整段 ${pieces.size} 句，样本 $streamedSamples vs ${decoded.samples.size}")
        assertEquals("边解码边切解出的长度和整段解码不一样", decoded.samples.size, streamedSamples)
        assertEquals("边解码边切句数和整段切不一样", pieces.size, streamedPieces.size)
        pieces.zip(streamedPieces).forEach { (x, y) -> assertEquals("句子起点不一样", x.start, y.start, 0.05) }
        val (lang, heard) = c.recognizeClip(Lang.EN, pieces.maxByOrNull { it.samples.size }!!.samples)
        val zh = c.translateDetached(heard, lang, Lang.ZH) {}
        log("FILE ${pieces.size} 句，'$heard' -> '$zh'，共 ${System.currentTimeMillis() - t0} ms")
        assertTrue(heard.isNotBlank())
        assertTrue(zh.any { it in '一'..'鿿' })
        copy.delete()
        c.clear()
    }

    @Test
    fun i_screenshots() {
        // 示例气泡用很大的编号：每项测试单独一个进程后，对话自己的编号又从 1 开始，
        // 截图时麦克风开着听到一点声音就会加一条编号 1 的真气泡，和示例撞号，列表崩（Key "1" was already used）
        val DEMO_ID = 9_000_000L
        val dir = File(ci, "shots").apply { mkdirs() }
        val c = app.controller
        fun shot(name: String) {
            Thread.sleep(1200)
            val bmp = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(dir, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val demo = listOf(
            com.offlinetranslator.app.core.Message(DEMO_ID + 1, Side.ME, Lang.ZH, Lang.EN, "请问最近的地铁站在哪里？",
                "Excuse me, where is the nearest subway station?", MsgStatus.DONE),
            com.offlinetranslator.app.core.Message(DEMO_ID + 2, Side.PARTNER, Lang.EN, Lang.ZH, "Go straight and turn left at the second corner.",
                "直走，在第二个路口左转。", MsgStatus.DONE),
            com.offlinetranslator.app.core.Message(DEMO_ID + 3, Side.PARTNER, Lang.EN, Lang.ZH, "It's about five minutes on foot.",
                "步行大约五分钟。", MsgStatus.DONE),
        )
        val configs = listOf(
            Triple("1-face-auto-empty", true, true),
            Triple("2-face-auto-chat", true, true),
            Triple("3-self-manual-chat", false, false),
            Triple("4-face-manual-empty", true, false),
            Triple("6-self-auto-chat", false, true),
            Triple("7-self-manual-empty", false, false),
        )
        for ((name, flip, auto) in configs) {
            app.settings.flipPartner = flip
            app.settings.autoDetect = auto
            c.showDemoMessages(if (name.contains("chat")) demo else emptyList())
            ActivityScenario.launch(MainActivity::class.java).use { shot(name) }
        }
        // D-002H（用户没空真机，截图看文案和布局）：按住说话按着时、连续对话听着时 两种状态
        app.settings.flipPartner = false
        app.settings.autoDetect = false
        c.showDemoMessages(demo)
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { c.pressStart(Side.ME) }
            Thread.sleep(800)
            shot("9-self-holding")
            sc.onActivity { c.pressEnd(Side.ME, 2000) }
            Thread.sleep(800)
        }
        app.settings.flipPartner = true
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { c.pressStart(Side.PARTNER) }
            Thread.sleep(800)
            shot("10-face-holding-partner")
            sc.onActivity { c.pressEnd(Side.PARTNER, 2000) }
            Thread.sleep(800)
        }
        // 连续对话听着时：对话页的模式开关是进页面时读的设置，所以先把设置改成连续对话再打开页面，再开始听
        app.settings.flipPartner = false
        app.settings.autoDetect = true
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { c.startListening(null) }
            Thread.sleep(1000)
            shot("11-self-continuous-listening")
            sc.onActivity { c.stopListening() }
            Thread.sleep(500)
        }
        app.settings.autoDetect = false
        // 旁听（D-016S）：空页面 + 带说话人标签的字幕
        app.settings.listenMode = true
        c.showDemoMessages(emptyList())
        ActivityScenario.launch(MainActivity::class.java).use { shot("12-listen-empty") }
        c.showDemoMessages(listOf(
            com.offlinetranslator.app.core.Message(DEMO_ID + 11, Side.PARTNER, Lang.EN, Lang.ZH, "Welcome to the old town. This gate was built in 1650.",
                "欢迎来到老城区。这座城门建于 1650 年。", MsgStatus.DONE, speaker = 0),
            com.offlinetranslator.app.core.Message(DEMO_ID + 12, Side.PARTNER, Lang.EN, Lang.ZH, "Can we take photos inside?",
                "里面可以拍照吗？", MsgStatus.DONE, speaker = 1),
            com.offlinetranslator.app.core.Message(DEMO_ID + 13, Side.PARTNER, Lang.EN, Lang.ZH, "Yes, but no flash please.",
                "可以，但请不要开闪光灯。", MsgStatus.DONE, speaker = 0),
        ))
        ActivityScenario.launch(MainActivity::class.java).use { shot("13-listen-chat") }
        app.settings.listenMode = false
        c.showDemoMessages(emptyList())
        app.settings.onboarded = false
        ActivityScenario.launch(MainActivity::class.java).use { shot("5-onboarding") }
        app.settings.onboarded = true
        // 拍照翻译页（D-001P，看界面全中文）
        val photo = android.content.Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, "photo")
        ActivityScenario.launch<MainActivity>(photo).use { shot("8-photo-empty") }
        log("截图完成：" + dir.list()?.joinToString())
    }
}
