package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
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
        val packs = ModelCatalog.allPacks("https://example.com/m.gguf").filter { it.id != "mt" }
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
        assertNull("中文用系统朗读（Matcha 训练数据不可商用）", ModelCatalog.ttsPackFor(Lang.ZH))
        listOf(Lang.EN, Lang.JA, Lang.VI).forEach { assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(it)) }
        assertNull("泰语用系统朗读", ModelCatalog.ttsPackFor(Lang.TH))
    }

    @Test
    fun packsForPairIncludeEverythingNeeded() {
        val ids = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.TH), "u").map { it.id }
        assertEquals("中泰都用系统朗读，不需要下载朗读模型", listOf("vad", "asr-sensevoice", "asr-th", "mt"), ids)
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
        assertTrue(ModelCatalog.packsFor(listOf(Lang.ZH), "u").none { it.id.startsWith("tts") })
    }

    @Test
    fun multilingualSenseVoiceModelIsUsed() {
        // 2025-09-09 版是粤语专用模型，日语/英语识别会出错（自动化测试已证实），必须用 2024-07-17 多语言版
        assertTrue(ModelCatalog.ASR_SENSEVOICE.files.single().url.contains("2024-07-17"))
    }
}
