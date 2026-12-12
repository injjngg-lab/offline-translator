package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.tts.KokoroVoices
import com.offlinetranslator.app.model.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        // 单参数版本 = 标准档：中/英/日都用 SenseVoice（FLEURS 实测英语优于 Parakeet 110M）
        assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.asrPackFor(Lang.ZH))
        assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.asrPackFor(Lang.EN))
        assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.asrPackFor(Lang.JA))
        assertEquals(ModelCatalog.ASR_VI, ModelCatalog.asrPackFor(Lang.VI))
        assertEquals(ModelCatalog.ASR_TH, ModelCatalog.asrPackFor(Lang.TH))
        Lang.entries.forEach { assertEquals(ModelCatalog.asrPackFor(it), ModelCatalog.asrPackFor(it, QualityTier.STANDARD)) }
    }

    @Test
    fun highTierRecognizers() {
        val h = QualityTier.HIGH
        assertEquals("中文高质量档也用 SenseVoice（FLEURS 实测优于 FireRedASR2）", ModelCatalog.ASR_SENSEVOICE, ModelCatalog.asrPackFor(Lang.ZH, h))
        assertEquals(ModelCatalog.ASR_EN_PARAKEET_06B, ModelCatalog.asrPackFor(Lang.EN, h))
        assertEquals(ModelCatalog.ASR_JA_PARAKEET, ModelCatalog.asrPackFor(Lang.JA, h))
        assertEquals("越南语两档都用 Zipformer 30M", ModelCatalog.ASR_VI, ModelCatalog.asrPackFor(Lang.VI, h))
        assertEquals("泰语两档都用 Zipformer", ModelCatalog.ASR_TH, ModelCatalog.asrPackFor(Lang.TH, h))
        assertTrue("越南语 30M 是 CC-BY-NC-ND，要在说明里注明", ModelCatalog.ASR_VI.note.contains("CC-BY-NC-ND"))
        assertEquals("asr-vi-30m", ModelCatalog.ASR_VI.id)
        assertEquals(ModelCatalog.ASR_VI, ModelCatalog.ASR_VI_30M)
    }

    @Test
    fun asrPackFilesAndKinds() {
        val expect = mapOf(
            ModelCatalog.ASR_EN_PARAKEET_06B to "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2",
            ModelCatalog.ASR_JA_PARAKEET to "sherpa-onnx-nemo-parakeet-tdt_ctc-0.6b-ja-35000-int8.tar.bz2",
            ModelCatalog.ASR_VI to "sherpa-onnx-zipformer-vi-30M-int8-2026-02-09.tar.bz2",
        )
        for ((pack, name) in expect) {
            val f = pack.files.single()
            assertEquals("https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$name", f.url)
            assertTrue(f.archive)
            assertTrue("识别模型包 id 必须以 asr- 开头（解压后清理依赖它）", pack.id.startsWith("asr-"))
        }
        val k = ModelCatalog.AsrKind.entries
        assertEquals(k.size, k.toSet().size)
        assertEquals(ModelCatalog.AsrKind.SENSE_VOICE, ModelCatalog.asrKind(ModelCatalog.ASR_SENSEVOICE))
        assertEquals(ModelCatalog.AsrKind.NEMO_CTC, ModelCatalog.asrKind(ModelCatalog.ASR_JA_PARAKEET))
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_EN_PARAKEET_06B))
        assertEquals(ModelCatalog.AsrKind.ZIPFORMER_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_VI))
        assertEquals(ModelCatalog.AsrKind.ZIPFORMER_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_TH))
        // 两档用到的每个识别模型都有对应的加载方式
        QualityTier.entries.forEach { t -> ModelCatalog.allAsrPacks(t).forEach { ModelCatalog.asrKind(it) } }
    }

    @Test
    fun senseVoiceIncludedForAutoDetect() {
        // 只要含中/英/日之一就要 SenseVoice（自动模式用它判断语种）
        for (t in QualityTier.entries) {
            assertTrue(ModelCatalog.packsFor(listOf(Lang.EN, Lang.VI), "u", t).any { it.id == "asr-sensevoice" })
            assertTrue(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", t).any { it.id == "asr-sensevoice" })
            assertFalse("越南语+泰语用不到 SenseVoice",
                ModelCatalog.packsFor(listOf(Lang.VI, Lang.TH), "u", t).any { it.id == "asr-sensevoice" })
        }
        val high = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", QualityTier.HIGH).map { it.id }
        assertTrue(high.containsAll(listOf("vad", "asr-sensevoice", "asr-en-parakeet-0.6b", "mt-7b", "tts-supertonic")))
        assertEquals(high.size, high.toSet().size)
        val highJaVi = ModelCatalog.packsFor(listOf(Lang.JA, Lang.VI), "u", QualityTier.HIGH).map { it.id }
        assertEquals(listOf("vad", "asr-ja-parakeet", "asr-vi-30m", "asr-sensevoice"), highJaVi.filter { it.startsWith("vad") || it.startsWith("asr") })
        // 旧签名 = 标准档
        assertEquals(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u"), ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", QualityTier.STANDARD))
        assertEquals(ModelCatalog.allPacks("u"), ModelCatalog.allPacks("u", QualityTier.STANDARD))
    }

    @Test
    fun allPacksPerTier() {
        val std = ModelCatalog.allPacks("u", QualityTier.STANDARD).map { it.id }
        assertTrue("标准档不含高质量大模型", std.none { it in setOf("asr-en-parakeet-0.6b", "asr-ja-parakeet") })
        assertEquals(listOf("asr-sensevoice", "asr-vi-30m", "asr-th"), std.filter { it.startsWith("asr-") })
        val high = ModelCatalog.allPacks("u", QualityTier.HIGH).map { it.id }
        assertEquals(listOf("asr-sensevoice", "asr-en-parakeet-0.6b", "asr-ja-parakeet", "asr-vi-30m", "asr-th").toSet(),
            high.filter { it.startsWith("asr-") }.toSet())
        // 实测不如 SenseVoice 的模型已彻底下线，且在启动清理名单里
        for (old in listOf("asr-en-parakeet-110m", "asr-zh-firered", "asr-vi")) {
            assertFalse(old in std || old in high)
            assertTrue(old in ModelCatalog.OBSOLETE_PACK_IDS)
        }
        // 清理名单不能误删在用的模型包
        QualityTier.entries.forEach { t ->
            assertTrue(ModelCatalog.allPacks("u", t).none { it.id in ModelCatalog.OBSOLETE_PACK_IDS })
        }
        assertEquals(high.size, high.toSet().size)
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
        assertEquals("标准档中英共用 SenseVoice", 1, zhEn.count { it.startsWith("asr-") })
        assertEquals("模型包不应重复", zhEn.size, zhEn.toSet().size)
        val zhJa = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.JA), "u").map { it.id }
        assertEquals("标准档中日共用 SenseVoice", 1, zhJa.count { it.startsWith("asr-") })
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
