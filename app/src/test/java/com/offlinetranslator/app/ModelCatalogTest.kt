package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.tts.KokoroVoices
import com.offlinetranslator.app.model.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelCatalogTest {
    private fun urlList(): Map<String, List<String>> {
        // 单元测试的工作目录是 app/，清单在仓库根目录 tests/ 下
        val f = listOf(File("../tests/model_urls.txt"), File("tests/model_urls.txt")).first { it.exists() }
        return f.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split("\t") }.groupBy({ it[0] }, { it[1] })
    }

    @Test
    fun catalogUrlsMatchTestedList() {
        val tested = urlList()
        val packs = ModelCatalog.allPacks("https://example.com/m.gguf").filter { !ModelCatalog.isMtPack(it) }
        assertEquals(tested.keys, packs.map { it.id }.toSet())
        for (p in packs) {
            assertEquals("模型包 ${p.id} 的地址与自动化测试使用的不一致", tested[p.id], p.files.map { it.url })
        }
    }

    @Test
    fun everyLanguageHasRecognizer() {
        assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.asrPackFor(Lang.ZH))
        assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.asrPackFor(Lang.EN))
        assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.asrPackFor(Lang.JA))
        assertEquals(ModelCatalog.ASR_VI, ModelCatalog.asrPackFor(Lang.VI))
        assertEquals(ModelCatalog.ASR_TH, ModelCatalog.asrPackFor(Lang.TH))
    }

    @Test
    fun ttsMapping() {
        assertEquals("中文用 Kokoro 多语 v1.1", ModelCatalog.TTS_KOKORO_ZH, ModelCatalog.ttsPackFor(Lang.ZH))
        assertTrue(ModelCatalog.TTS_KOKORO_ZH.files.single().url.endsWith("/tts-models/kokoro-int8-multi-lang-v1_1.tar.bz2"))
        listOf(Lang.EN, Lang.JA, Lang.VI).forEach { assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(it)) }
        assertNull("泰语用系统朗读", ModelCatalog.ttsPackFor(Lang.TH))
    }

    @Test
    fun packsForPairIncludeEverythingNeeded() {
        val ids = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.TH), "u").map { it.id }
        assertEquals("泰语用系统朗读，中文需要 Kokoro", listOf("vad", "asr-sensevoice", "asr-th", "mt", "tts-kokoro-zh"), ids)
        val zhEn = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u").map { it.id }
        assertTrue(zhEn.containsAll(listOf("vad", "asr-sensevoice", "mt", "tts-supertonic")))
        assertEquals("中英共用一个识别模型，不应重复", zhEn.size, zhEn.toSet().size)
    }

    @Test
    fun noChineseMatchaDownload() {
        // 中文朗读不得再要求下载任何不可商用的 Matcha 模型
        val all = ModelCatalog.allPacks("u")
        assertTrue(all.none { it.id == "tts-zh" })
        assertTrue(all.flatMap { it.files }.none { it.url.contains("matcha", ignoreCase = true) || it.url.contains("vocos") })
        assertTrue("tts-zh" in ModelCatalog.OBSOLETE_PACK_IDS)
        // 新的中文朗读包不能和旧 Matcha 目录同名，否则启动清理会把它删掉
        assertTrue(ModelCatalog.TTS_KOKORO_ZH.id !in ModelCatalog.OBSOLETE_PACK_IDS)
        assertEquals(listOf("tts-kokoro-zh"), ModelCatalog.packsFor(listOf(Lang.ZH), "u").filter { it.id.startsWith("tts") }.map { it.id })
    }

    @Test
    fun mtPacksPerTier() {
        val std = ModelCatalog.mtPackFor(QualityTier.STANDARD, Settings.DEFAULT_MT_URL)
        val high = ModelCatalog.mtPackFor(QualityTier.HIGH, Settings.DEFAULT_MT_URL_HIGH)
        assertEquals("mt", std.id)
        assertTrue("两档放在不同目录", std.id != high.id)
        assertTrue("两档用不同文件名", std.files.single().fileName != high.files.single().fileName)
        assertTrue(ModelCatalog.isMtPack(std) && ModelCatalog.isMtPack(high))
        assertTrue(Settings.DEFAULT_MT_URL.endsWith("/Hy-MT2-1.8B-Q6_K.gguf"))
        assertTrue(Settings.DEFAULT_MT_URL_HIGH.endsWith("/Hy-MT2-7B-Q4_K_M.gguf"))
        assertEquals(Settings.DEFAULT_MT_URL_HIGH, high.files.single().url)
        // 旧接口仍是标准档
        assertEquals(std, ModelCatalog.mtPack(Settings.DEFAULT_MT_URL))
        assertEquals(Settings.DEFAULT_MT_URL, Settings.defaultMtUrl(QualityTier.STANDARD))
        assertTrue(Settings.LEGACY_DEFAULT_MT_URL in Settings.BUILTIN_MT_URLS)
    }

    @Test
    fun kokoroVoices() {
        assertEquals(103, KokoroVoices.NAMES.size)
        assertEquals("zf_001", KokoroVoices.nameOf(KokoroVoices.ZH_DEFAULT_SID))
        assertTrue(KokoroVoices.ZH_FEMALE.all { KokoroVoices.NAMES[it].startsWith("zf_") })
        assertTrue(KokoroVoices.ZH_MALE.all { KokoroVoices.NAMES[it].startsWith("zm_") })
        assertTrue(!KokoroVoices.isZhVoice(0) && !KokoroVoices.isZhVoice(103))
    }

    @Test
    fun multilingualSenseVoiceModelIsUsed() {
        // 2025-09-09 版是粤语专用模型，日语/英语识别会出错（自动化测试已证实），必须用 2024-07-17 多语言版
        assertTrue(ModelCatalog.ASR_SENSEVOICE.files.single().url.contains("2024-07-17"))
    }
}
