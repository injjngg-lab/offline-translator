package com.offlinetranslator.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.model.LanguagePacks
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.VnxBridge
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * 一种语言 ↔ 中文在 App 里整条链路走一遍（R116，D-004R 先用在俄语；别的语言传 `-e lang <代码>` 就能复用）：
 * 语言管理下载 → 识别（正式 + 草稿 + 静音）→ 翻译（两个方向，走 App 自己的路由）→ 朗读 →
 * 整条对话流程（对方说外语、自动判断谁在说）→ 语言管理删除。
 *
 * 由 .github/workflows/lang-chain-device.yml 单独跑（改 tests/ci/run-lang-chain.txt 触发）。
 * 录音和参考文字在 files/ci/testdata/<代码>-<序号>.wav、<代码>.tsv（“文件名<TAB>参考文字”），中文录音 zh.wav。
 * 没传 lang 或没有录音时跳过，所以放进别的整机测试里一起跑也不会红。
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class LangChainDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun log(msg: String) = android.util.Log.i("LangChainDeviceTest", msg)
    private val ci get() = File(app.filesDir, "ci")
    private val lang: Lang? get() = InstrumentationRegistry.getArguments().getString("lang")?.let { Lang.fromCode(it) }

    private fun moveTree(from: File, to: File) {
        if (from.isDirectory) {
            to.mkdirs(); from.listFiles()?.forEach { moveTree(it, File(to, it.name)) }; from.delete()
        } else if (!from.renameTo(to)) { from.copyTo(to, overwrite = true); from.delete() }
    }

    /** 这种语言自己的文字有几个（拉丁字母语言数字母） */
    private fun own(l: Lang, s: String): Int = when (l) {
        Lang.ZH -> s.count { it in '\u4e00'..'\u9fff' }
        Lang.JA -> s.count { it in '\u3040'..'\u30ff' || it in '\u4e00'..'\u9fff' }
        Lang.KO -> s.count { it in '\uac00'..'\ud7a3' }
        Lang.TH -> s.count { it in '\u0e00'..'\u0e7f' }
        Lang.LO -> s.count { it in '\u0e80'..'\u0eff' }
        Lang.HI -> s.count { it in '\u0900'..'\u097f' }
        Lang.AR -> s.count { it in '\u0600'..'\u06ff' }
        Lang.RU -> s.count { it in '\u0400'..'\u04ff' }
        else -> s.count { it in 'a'..'z' || it in 'A'..'Z' }
    }

    private fun words(s: String): List<String> =
        s.lowercase().replace('ё', 'е')
            // 阿拉伯文：参考带元音符号、识别结果不带，أ إ آ / ى / ة 写法也不统一，先抹平再比（只动阿拉伯文字符，别的语言不受影响）
            .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "").replace(Regex("[أإآٱ]"), "ا").replace('ى', 'ي').replace('ة', 'ه')
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private fun clips(l: Lang): List<Pair<File, String>> {
        val tsv = File(ci, "testdata/${l.code}.tsv")
        if (!tsv.exists()) return emptyList()
        return tsv.readLines().mapNotNull { line ->
            val p = line.split('\t', limit = 2)
            if (p.size == 2) File(ci, "testdata/${p[0]}").takeIf { it.exists() }?.let { it to p[1] } else null
        }
    }

    private fun prepare(): Lang? {
        val l = lang ?: run { log("没传 lang，跳过"); return null }
        File(ci, "models").listFiles()?.forEach { moveTree(it, File(app.models.root, it.name)) }
        if (clips(l).isEmpty()) { log("没有 ${l.code} 的录音，跳过"); return null }
        val s = app.settings
        s.myLang = Lang.ZH; s.partnerLang = l; s.commonLangs = setOf(Lang.ZH, l)
        s.speakEnabled = false; s.onlineEnabled = false; s.threads = 4; s.onboarded = true
        s.qualityTier = QualityTier.STANDARD
        return l
    }

    private val url get() = app.settings.mtModelUrlFor(QualityTier.STANDARD)
    private val installed = { p: com.offlinetranslator.app.model.ModelPack -> app.models.isInstalled(p) }

    /** 语言管理：这种语言的识别模型不预装，用 App 自己的下载器真下一遍（地址、解压、清理都走到），下完这对语言就该齐了 */
    @Test
    fun a_languageManagerDownloads() = runBlocking {
        val l = prepare() ?: return@runBlocking
        val asr = ModelCatalog.asrPackFor(l, QualityTier.STANDARD)
        val need = LanguagePacks.toDownload(l, Lang.ZH, setOf(Lang.ZH, l), QualityTier.STANDARD, url, false, installed)
        log("语言管理：${l.code} 还要下 ${need.map { it.id }}")
        if (!app.models.isInstalled(asr)) {
            assertTrue("语言管理的下载清单里该有 ${asr.id}", need.any { it.id == asr.id })
            val t = System.currentTimeMillis()
            withTimeout(900_000L) { app.models.install(asr, onStatus = { st -> if (st != null) log("下载状态：$st") }) { } }
            log("下载并解压 ${asr.id}：${System.currentTimeMillis() - t} ms，占 ${app.models.installedSizeMb(asr)} MB")
        }
        assertTrue(app.models.isInstalled(asr))
        val missing = LanguagePacks.missingForLang(l, Lang.ZH, QualityTier.STANDARD, url, false, installed)
        assertTrue("中文 ↔ ${l.code} 还缺模型：${missing.map { it.id }}", missing.isEmpty())
    }

    /** 识别：App 自己的 SpeechRecognizer 加载这种语言的模型，真人录音大半个词要对上；草稿出字；静音不出字；释放后再加载结果一样 */
    @Test
    fun b_recognize() {
        val l = prepare() ?: return
        val rec = SpeechRecognizer(app.models, { QualityTier.STANDARD }) { 4 }
        val first = ArrayList<String>()
        repeat(2) { round ->
            var t = System.currentTimeMillis()
            rec.preload(l)
            log("${l.code} 第 ${round + 1} 轮加载 ${System.currentTimeMillis() - t} ms")
            var hit = 0; var total = 0
            clips(l).forEachIndexed { i, (f, ref) ->
                val x = OnDeviceTest.readWav16k(f)
                t = System.currentTimeMillis()
                val text = rec.recognize(l, x)
                val ms = System.currentTimeMillis() - t
                val r = words(ref); val h = words(text).toSet()
                val ok = r.count { it in h }
                hit += ok; total += r.size
                log("${l.code} ${f.name}（${"%.1f".format(x.size / 16000.0)} 秒，$ms ms）对上 $ok/${r.size}：$text ｜参考：$ref")
                assertTrue("该出 ${l.code} 文字：$text", own(l, text) >= 3)
                if (round == 0) {
                    first += text
                    val d = rec.recognizeDraft(l, x)
                    log("${l.code} 草稿：$d")
                    assertTrue("草稿也该出字", d.isNotBlank())
                } else assertEquals("释放再加载后结果该一样", first[i], text)
            }
            log("${l.code} 第 ${round + 1} 轮：参考里的词对上 $hit/$total")
            assertTrue("真人录音参考里的词至少对上六成：$hit/$total", hit * 10 >= total * 6)
            assertEquals("静音不该出字", "", rec.recognize(l, FloatArray(16000 * 2)))
            rec.release()
        }
    }

    /** 翻译两个方向走 App 自己的路由；该交给快速小模型的方向确实是它翻的；朗读能出声（带数字的句子） */
    @Test
    fun c_translateAndSpeak() = runBlocking {
        val l = prepare() ?: return@runBlocking
        val mt = OfflineTranslator(app.models, app.settings)
        mt.ensureLoaded()
        fun isVnx(m: String?) = m != null && (m.contains("vnx", true) || m.contains("voxnexus", true))
        val toZh = clips(l).map { it.second }.take(3)
        for (text in toZh) {
            val t = System.currentTimeMillis()
            val out = mt.translate(text, l, Lang.ZH) { }
            log("MT ${l.code}->zh（${System.currentTimeMillis() - t} ms，${mt.lastModel}）：$text → $out")
            assertTrue("译文该是中文：$out", own(Lang.ZH, out) >= 2)
            if (VnxBridge.available && "${l.code}-zh" in ModelCatalog.VNX_DIRECTIONS) assertTrue("${l.code}→中普通句该由快速小模型翻：${mt.lastModel}", isVnx(mt.lastModel))
        }
        var spoken = ""
        for (text in listOf("请问最近的地铁站在哪里？", "这个多少钱？可以便宜一点吗？", "我明天上午十点的航班，现在去机场来得及吗？")) {
            val t = System.currentTimeMillis()
            val out = mt.translate(text, Lang.ZH, l) { }
            log("MT zh->${l.code}（${System.currentTimeMillis() - t} ms，${mt.lastModel}）：$text → $out")
            assertTrue("译文该是 ${l.code} 文字：$out", own(l, out) >= 5)
            assertTrue("译文里不该剩一串汉字：$out", l == Lang.JA || own(Lang.ZH, out) < 2)
            if (VnxBridge.available && "zh-${l.code}" in ModelCatalog.VNX_DIRECTIONS) assertTrue("中→${l.code}普通句该由快速小模型翻：${mt.lastModel}", isVnx(mt.lastModel))
            spoken = out
        }
        mt.release()
        if (ModelCatalog.ttsPackFor(l)?.let { app.models.isInstalled(it) } == true) {
            for (text in listOf(spoken, clips(l).first().second, "10:30, 25, 3.5")) {
                val t = System.currentTimeMillis()
                val n = app.controller.speaker.synthesize(text, l)
                log("TTS ${l.code} samples=$n（${System.currentTimeMillis() - t} ms）：$text")
                assertTrue("朗读没出声：$text", n > 4000)
            }
        } else log("没装 ${l.code} 的离线朗读模型，朗读不测")
    }

    /** 整条对话流程：对方说外语 → 识别 → 翻成中文；自动判断谁在说（外语一句、中文一句）；我说中文 → 翻成外语 */
    @Test
    fun d_conversation() = runBlocking {
        val l = prepare() ?: return@runBlocking
        val c = app.controller
        c.onLanguagesChanged()
        suspend fun say(side: Side?, f: File, tag: String): com.offlinetranslator.app.core.Message {
            c.clear()
            val t = System.currentTimeMillis()
            c.submitAudio(side, OnDeviceTest.readWav16k(f))
            withTimeout(240_000) {
                while (c.state.value.messages.lastOrNull()?.status.let { it != MsgStatus.DONE && it != MsgStatus.FAILED && it != MsgStatus.UNCLEAR }) delay(100)
            }
            val m = c.state.value.messages.last()
            log("$tag ${f.name}（${System.currentTimeMillis() - t} ms）side=${m.side} ${m.fromLang} 听到='${m.source}' 译文='${m.translation}' error=${m.error}")
            assertEquals("$tag：${m.error}", MsgStatus.DONE, m.status)
            return m
        }
        val cl = clips(l)
        for ((f, _) in cl.take(2)) {
            val m = say(Side.PARTNER, f, "对方说")
            assertEquals(l, m.fromLang)
            assertTrue("译文该是中文：${m.translation}", own(Lang.ZH, m.translation) >= 2)
        }
        var right = 0
        for ((f, _) in cl) {
            val m = say(null, f, "自动")
            if (m.side == Side.PARTNER) right++ else log("自动模式把 ${f.name} 当成了中文")
        }
        log("自动模式：${l.code} 录音 $right/${cl.size} 判对")
        assertTrue("自动模式 ${l.code} 录音至少判对八成：$right/${cl.size}", right * 5 >= cl.size * 4)
        val zh = File(ci, "testdata/zh.wav")
        if (zh.exists()) {
            val m = say(null, zh, "自动")
            assertEquals("自动模式把中文当成了 ${l.code}", Side.ME, m.side)
            assertTrue("中文该翻成 ${l.code}：${m.translation}", own(l, m.translation) >= 5)
            val m2 = say(Side.ME, zh, "我说")
            assertTrue("中文该翻成 ${l.code}：${m2.translation}", own(l, m2.translation) >= 5)
        }
    }

    /** 语言管理删除：只删这种语言多出来的模型，说话检测、SenseVoice、翻译大模型、中文的模型都得留着 */
    @Test
    fun e_languageManagerDeletes() {
        val l = prepare() ?: return
        val urlFor = { t: QualityTier -> app.settings.mtModelUrlFor(t) }
        val rm = LanguagePacks.removablePacks(l, setOf(Lang.ZH, l), urlFor, false, installed)
        log("语言管理：删 ${l.code} 会删 ${rm.map { it.id }}")
        val asr = ModelCatalog.asrPackFor(l, QualityTier.STANDARD)
        assertTrue("删 ${l.code} 该删掉它的识别模型 ${asr.id}", rm.any { it.id == asr.id })
        val keep = listOf(ModelCatalog.VAD, ModelCatalog.ASR_SENSEVOICE, ModelCatalog.mtPackFor(QualityTier.STANDARD, url),
            ModelCatalog.asrPackFor(Lang.ZH, QualityTier.STANDARD))
        for (k in keep) assertFalse("删 ${l.code} 不该动 ${k.id}", rm.any { it.id == k.id })
        rm.filter { app.models.isInstalled(it) }.forEach { app.models.delete(it) }
        assertFalse(app.models.isInstalled(asr))
        for (k in keep) assertTrue("${k.id} 该还在", app.models.isInstalled(k))
        app.settings.commonLangs = setOf(Lang.ZH, Lang.EN); app.settings.partnerLang = Lang.EN
        app.controller.onLanguagesChanged()
    }
}
