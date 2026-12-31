package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelPack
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

    /**
     * 第一拨扩充语言（土耳其/意大利/波斯/孟加拉/乌尔都）的专用识别、朗读包先不进 CI 模型清单：
     * 低优先，不占主力语言模拟器测试的下载和缓存（约 0.6 GB）；这几种语言另走自己的整链路测试。
     */
    private val WAVE1_PACKS = setOf("asr-tr-kulak", "asr-fa-koochik", "asr-bn-indicconf", "asr-ur-indicconf", "tts-fa-mms", "tts-bn-mms", "tts-ur-mms")

    @Test
    fun catalogUrlsMatchTestedList() {
        val tested = urlList()
        // 可选的泰语 MMS 朗读包不进 CI（约 100 MB，默认不下载），不在清单里；中译老挝专用翻译模型（1.1 GB）同翻译模型一样不进清单；
        // 阿拉伯语识别 Cohere 2.0（2.2 GB）也不进（模拟器存储放不下，已在 arabic-bench 实测）
        val packs = ModelCatalog.allPacks("https://example.com/m.gguf")
            .filter { !ModelCatalog.isMtPack(it) && it.id != ModelCatalog.TTS_TH_MMS.id && it.id != ModelCatalog.MT_LO.id && it.id != ModelCatalog.MT_PLAMO.id && it.id != ModelCatalog.ASR_AR_COHERE.id && it.id !in WAVE1_PACKS } +   // D-004E：英语/韩语抗噪 Cohere Nano 进 CI（模拟器测英语吵时第一句；盘已加到 16G）
            // 拍照翻译的文字识别包（D-001P）不在对话用的 allPacks 里，但也进 CI 清单；
            // 英语 Parakeet Unified（D-002E 换 Cohere 后只作没下载 Cohere 时的兜底，模拟器测速仍用它）也留在清单
            // D-001Y：老挝语原来的三个模型现在只作 TinyASR 用不了时的兜底，也留在清单
            listOf(ModelCatalog.ASR_LO, ModelCatalog.ASR_LO_QUIET, ModelCatalog.ASR_LO_FC) +
            listOf(ModelCatalog.OCR_DET, ModelCatalog.ASR_EN_UNIFIED) + ModelCatalog.OCR_REC_PACKS
        assertEquals(tested.keys, packs.map { it.id }.toSet())
        for (p in packs) {
            assertEquals("模型包 ${p.id} 的地址与自动化测试使用的不一致", tested[p.id], p.files.map { it.url })
        }
    }

    @Test
    fun everyLanguageHasRecognizer() {
        // 单参数版本 = 标准档：中文用小米 Zipformer（D-035L），英语用 VoxNexus 24M（D-010L 整链路更准更快），日语用 HAAS（日语专项实测最准）
        assertEquals(ModelCatalog.ASR_ZH_XM, ModelCatalog.asrPackFor(Lang.ZH))
        assertEquals(ModelCatalog.AsrKind.ZIPFORMER_CTC, ModelCatalog.asrKind(ModelCatalog.ASR_ZH_XM))
        assertEquals(ModelCatalog.ASR_EN_VNX, ModelCatalog.asrPackFor(Lang.EN))
        assertEquals(ModelCatalog.ASR_JA_HAAS15, ModelCatalog.asrPackFor(Lang.JA))
        assertEquals(ModelCatalog.ASR_VI, ModelCatalog.asrPackFor(Lang.VI))
        assertEquals(ModelCatalog.ASR_TH, ModelCatalog.asrPackFor(Lang.TH))
        Lang.entries.forEach { assertEquals(ModelCatalog.asrPackFor(it), ModelCatalog.asrPackFor(it, QualityTier.STANDARD)) }
        // 阿拉伯语两档都用 Cohere Transcribe 2.0（加截断重解后方言对白、标准语朗读都最准，D-001A）
        // 12-22：Cohere 在 arm64 一加载就崩，阿拉伯语先退回 Omnilingual；onnxruntime 1.32 后不崩，D-001AR 复测后高质量档打开
        assertTrue(ModelCatalog.AR_USE_COHERE)
        // D-001AR（12-29）：标准档换 Cohere 2.0 Nano（和韩语、英语共用同一份包；同题 2226 句真人录音词错约为 Omnilingual 300M 的一半、还更快）
        assertEquals(ModelCatalog.ASR_KO_COHERE_NANO, ModelCatalog.asrPackFor(Lang.AR, QualityTier.STANDARD))
        assertEquals("共用的包只定义一次", "asr-cohere2-nano", ModelCatalog.asrPackFor(Lang.AR, QualityTier.STANDARD).id)
        // D-001AR：高质量档 Cohere 2B（和英语、韩语同一份）；2B 在这台手机崩过就退回 Nano
        assertEquals(ModelCatalog.ASR_AR_COHERE, ModelCatalog.asrPackFor(Lang.AR, QualityTier.HIGH))
        try {
            ModelCatalog.cohere2bBroken = true
            assertEquals(ModelCatalog.ASR_KO_COHERE_NANO, ModelCatalog.asrPackFor(Lang.AR, QualityTier.HIGH))
        } finally { ModelCatalog.cohere2bBroken = false }
        assertEquals(ModelCatalog.AsrKind.COHERE_TRANSCRIBE, ModelCatalog.asrKind(ModelCatalog.ASR_AR_COHERE))
        assertEquals(listOf("encoder.onnx", "encoder.onnx.data", "decoder.onnx", "decoder.onnx.data", "tokens.txt"),
            ModelCatalog.ASR_AR_COHERE.files.map { it.fileName })
        // 俄语（D-001R，用户卡片选“按推荐接入”）：快速档 GigaAM v4 CTC，高质量档 GigaAM 多语 v2 RNN-T（64 维特征）
        assertEquals(ModelCatalog.ASR_RU, ModelCatalog.asrPackFor(Lang.RU, QualityTier.STANDARD))
        assertEquals(ModelCatalog.ASR_RU_HQ, ModelCatalog.asrPackFor(Lang.RU, QualityTier.HIGH))
        assertEquals(ModelCatalog.AsrKind.NEMO_CTC, ModelCatalog.asrKind(ModelCatalog.ASR_RU))
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_RU_HQ))
        assertTrue(ModelCatalog.ASR_RU_HQ.id in ModelCatalog.NEMO_FEAT64)
        assertTrue(ModelCatalog.ASR_RU.id.startsWith("asr-") && ModelCatalog.ASR_RU_HQ.id.startsWith("asr-"))
        assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(Lang.RU))
        // D-001SP / D-001FD：西葡法德两档都换 Cohere 2.0 Nano（和英、韩共用一份）；法德草稿用 Parakeet v3
        for (l in listOf(Lang.ES, Lang.PT, Lang.FR, Lang.DE)) for (t in QualityTier.entries)
            assertEquals(ModelCatalog.ASR_KO_COHERE_NANO, ModelCatalog.asrPackFor(l, t))
        assertTrue("asr-cohere2-nano" in ModelCatalog.packsFor(listOf(Lang.ZH, Lang.ES), "u").map { it.id })
        assertEquals(ModelCatalog.ASR_ES_FASTCONF, ModelCatalog.draftAsrPackFor(Lang.ES) { true })
        assertEquals(ModelCatalog.ASR_PARAKEET_V3, ModelCatalog.draftAsrPackFor(Lang.PT) { true })
        assertTrue(ModelCatalog.asrExtrasFor(listOf(Lang.ES), QualityTier.STANDARD).contains(ModelCatalog.ASR_ES_FASTCONF))
        for (l in listOf(Lang.ES, Lang.PT, Lang.FR, Lang.DE)) {
            if (l == Lang.FR || l == Lang.DE) assertEquals(ModelCatalog.ASR_PARAKEET_V3, ModelCatalog.draftAsrPackFor(l) { true })
            assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(l))
            assertTrue(l in ModelCatalog.WHISPER_LID_LANGS)
        }
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_PARAKEET_V3))
        // 法德正式识别是 Nano（在必下清单里），草稿用的 Parakeet v3 是一起下、缺了不挡对话的
        assertTrue(ModelCatalog.ASR_KO_COHERE_NANO.id in ModelCatalog.packsFor(listOf(Lang.ZH, Lang.FR), "u").map { it.id })
        assertTrue(ModelCatalog.ASR_PARAKEET_V3 in ModelCatalog.asrExtrasFor(listOf(Lang.ZH, Lang.DE), QualityTier.STANDARD))
        // 12-29 印尼语、菲律宾语（D-001IT）：印尼语用 Omnilingual（和阿拉伯语草稿等共用那份包）、Supertonic；菲律宾语专用识别 + MMS 朗读
        // （马来语 D-001HM 起换成自己的 Zipformer [ModelCatalog.ASR_MS]，不再和印尼语共用）
        assertEquals(ModelCatalog.ASR_OMNI_300M, ModelCatalog.asrPackFor(Lang.ID, QualityTier.STANDARD))
        assertEquals(ModelCatalog.ASR_OMNI_1B, ModelCatalog.asrPackFor(Lang.ID, QualityTier.HIGH))
        assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(Lang.ID))
        assertEquals(ModelCatalog.ASR_TL_FC, ModelCatalog.asrPackFor(Lang.TL, QualityTier.STANDARD))
        assertEquals(ModelCatalog.ASR_TL_FC, ModelCatalog.asrPackFor(Lang.TL, QualityTier.HIGH))
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_TL_FC))
        assertEquals(ModelCatalog.TTS_TL_MMS, ModelCatalog.ttsPackFor(Lang.TL))
        assertTrue(Lang.ID in ModelCatalog.WHISPER_LID_LANGS && Lang.TL in ModelCatalog.WHISPER_LID_LANGS)
        val zhTl = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.TL), "u").map { it.id }
        assertTrue("中文+菲律宾语：识别、Whisper 判语种、朗读都要下", zhTl.containsAll(listOf("asr-tl-fastconf", "asr-lid-whisper-base", "tts-tl-mms")))
        val zhId = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.ID), "u").map { it.id }
        assertTrue("中文+印尼语：识别、Whisper 判语种、朗读都要下", zhId.containsAll(listOf("asr-omni-300m", "asr-lid-whisper-base", "tts-supertonic")))
        // 12-30 第一拨扩充语言：土耳其/波斯/孟加拉/乌尔都专用识别，意大利共用 Parakeet v3；土耳其/意大利共用 Supertonic，波斯/孟加拉/乌尔都 MMS
        for (t in QualityTier.entries) {
            assertEquals(ModelCatalog.ASR_TR_KULAK, ModelCatalog.asrPackFor(Lang.TR, t))
            assertEquals(ModelCatalog.ASR_PARAKEET_V3, ModelCatalog.asrPackFor(Lang.IT, t))
            assertEquals(ModelCatalog.ASR_FA_KOOCHIK, ModelCatalog.asrPackFor(Lang.FA, t))
            assertEquals(ModelCatalog.ASR_BN_IC, ModelCatalog.asrPackFor(Lang.BN, t))
            assertEquals(ModelCatalog.ASR_UR_IC, ModelCatalog.asrPackFor(Lang.UR, t))
        }
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_TR_KULAK))
        listOf(ModelCatalog.ASR_FA_KOOCHIK, ModelCatalog.ASR_BN_IC, ModelCatalog.ASR_UR_IC).forEach {
            assertEquals(ModelCatalog.AsrKind.NEMO_CTC, ModelCatalog.asrKind(it))
        }
        assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(Lang.TR))
        assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(Lang.IT))
        assertEquals(ModelCatalog.TTS_FA_MMS, ModelCatalog.ttsPackFor(Lang.FA))
        assertEquals(ModelCatalog.TTS_BN_MMS, ModelCatalog.ttsPackFor(Lang.BN))
        assertEquals(ModelCatalog.TTS_UR_MMS, ModelCatalog.ttsPackFor(Lang.UR))
        listOf(Lang.TR, Lang.IT, Lang.FA, Lang.BN, Lang.UR).forEach { assertTrue("$it 要靠 Whisper 判语种", it in ModelCatalog.WHISPER_LID_LANGS) }
        // 原有语言的 Whisper 判语种名单不变
        assertEquals(setOf(Lang.LO, Lang.HI, Lang.MS, Lang.AR, Lang.RU, Lang.ES, Lang.PT, Lang.FR, Lang.DE, Lang.ID, Lang.TL),
            ModelCatalog.WHISPER_LID_LANGS.filter { it.ordinal <= Lang.TL.ordinal }.toSet())
        val zhUr = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.UR), "u").map { it.id }
        assertTrue("中文+乌尔都语：乌尔都语识别（不是印地语那份）、Whisper 判语种、朗读都要下",
            zhUr.containsAll(listOf("asr-ur-indicconf", "asr-lid-whisper-base", "tts-ur-mms")) && "asr-hi-indicconf" !in zhUr)
        val zhIt = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.IT), "u").map { it.id }
        assertTrue("中文+意大利语：共用的 Parakeet v3、Supertonic", zhIt.containsAll(listOf("asr-parakeet-v3", "asr-lid-whisper-base", "tts-supertonic")))
        val zhRu = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.RU), "u").map { it.id }
        assertTrue("中文+俄语：俄语识别、Whisper 判语种、VoxNexus 翻译、Supertonic 朗读都要下",
            zhRu.containsAll(listOf("asr-ru-gigaam4", "asr-lid-whisper-base", "mt-vnx-base", "tts-supertonic")))
    }

    @Test
    fun highTierRecognizers() {
        val h = QualityTier.HIGH
        // D-011L：普通话高质量档 Qwen3-ASR（吵时用，安静时 SpeechRecognizer 换小米 Zipformer、没下载用 SenseVoice，门槛 25 dB，D-035L 收尾）
        assertEquals(ModelCatalog.ASR_ZH_XM, ModelCatalog.asrPackFor(Lang.ZH, h))   // 12-28 高质量档普通话也用小米
        assertEquals(25.0, ModelCatalog.ZH_HIGH_QUIET_SNR_DB, 0.0)
        assertEquals(25.0, ModelCatalog.QUIET_SNR_DB, 0.0)   // D-017L 老挝安静门槛，和 app_chain.QUIET_SNR_DB 一致
        // D-004E：识别库改配 onnxruntime 1.32 后 2B 在 arm64 不崩 → 英语高质量档/吵时重新用 2B；加载时崩过（cohere2bBroken）退回 Nano
        assertTrue(ModelCatalog.EN_USE_COHERE)
        assertEquals("D-004E：英语高质量档 Cohere 2B", ModelCatalog.ASR_EN_COHERE, ModelCatalog.asrPackFor(Lang.EN, h))
        assertEquals(ModelCatalog.AsrKind.COHERE_TRANSCRIBE, ModelCatalog.asrKind(ModelCatalog.ASR_EN_COHERE_NANO))
        assertEquals(ModelCatalog.ASR_AR_COHERE.id, ModelCatalog.ASR_EN_COHERE.id)
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_EN_UNIFIED))
        assertEquals(ModelCatalog.RELEASE_MIRROR_BASE + "sherpa-onnx-nemo-parakeet-unified-en-0.6b-int8.tar.bz2",
            ModelCatalog.ASR_EN_UNIFIED.files.single().url)
        assertTrue(ModelCatalog.ASR_EN_UNIFIED.files.single().archive)
        assertTrue("标准档英语也要下载抗噪模型（D-004E Nano）", ModelCatalog.asrPacksFor(listOf(Lang.EN), QualityTier.STANDARD).contains(ModelCatalog.ASR_EN_COHERE_NANO))
        assertFalse("Unified 不再默认下载", ModelCatalog.asrPacksFor(listOf(Lang.EN), QualityTier.STANDARD).contains(ModelCatalog.ASR_EN_UNIFIED))
        assertTrue("英语要下载 2B", ModelCatalog.asrPacksFor(listOf(Lang.EN), QualityTier.STANDARD).contains(ModelCatalog.ASR_EN_COHERE))
        assertEquals("装了 2B 就用 2B", ModelCatalog.ASR_EN_COHERE, ModelCatalog.noisyEnPack { true })
        assertEquals("2B 没下载用 Nano", ModelCatalog.ASR_EN_COHERE_NANO, ModelCatalog.noisyEnPack { it != ModelCatalog.ASR_EN_COHERE })
        assertEquals("Nano 也没下载时退 Unified", ModelCatalog.ASR_EN_UNIFIED, ModelCatalog.noisyEnPack { it != ModelCatalog.ASR_EN_COHERE_NANO && it != ModelCatalog.ASR_EN_COHERE })
        assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.noisyEnPack { it == ModelCatalog.ASR_SENSEVOICE })
        // D-010E：设置“吵的时候英语识别”选“更快”→ 装了 Nano 就用 Nano；Nano 没装照旧
        assertEquals("选更快用 Nano", ModelCatalog.ASR_EN_COHERE_NANO, ModelCatalog.noisyEnPack(preferNano = true) { true })
        assertEquals("选更快但 Nano 没装 → 大号", ModelCatalog.ASR_EN_COHERE, ModelCatalog.noisyEnPack(preferNano = true) { it != ModelCatalog.ASR_EN_COHERE_NANO })
        try {
            ModelCatalog.cohere2bBroken = true
            assertEquals("2B 加载时崩过 → 退回 Nano", ModelCatalog.ASR_EN_COHERE_NANO, ModelCatalog.noisyEnPack { true })
            assertEquals(ModelCatalog.ASR_EN_COHERE_NANO, ModelCatalog.asrPackFor(Lang.EN, h))
            assertFalse("崩过就不再下载 2B", ModelCatalog.asrPacksFor(listOf(Lang.EN), h).contains(ModelCatalog.ASR_EN_COHERE))
        } finally { ModelCatalog.cohere2bBroken = false }
        assertTrue("旧的 v2 包要进清理名单", ModelCatalog.OBSOLETE_PACK_IDS.contains(ModelCatalog.ASR_EN_PARAKEET_06B.id))
        assertEquals("日语两档都用 HAAS v1.5", ModelCatalog.ASR_JA_HAAS15, ModelCatalog.asrPackFor(Lang.JA, h))
        // D-013L：HAAS v1.5 从 model-mirror 下载、128 维特征、旧 v1.0 进清理名单
        assertEquals(ModelCatalog.RELEASE_MIRROR_BASE + "sherpa-onnx-nemo-haas-ja-v1.5-int8.tar.bz2", ModelCatalog.ASR_JA_HAAS15.files.single().url)
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_JA_HAAS15))
        assertTrue(ModelCatalog.ASR_JA_HAAS15.id in ModelCatalog.NEMO_FEAT128)
        assertTrue(ModelCatalog.OBSOLETE_PACK_IDS.contains(ModelCatalog.ASR_JA_HAAS.id))
        assertEquals("越南语两档都用 Zipformer 30M", ModelCatalog.ASR_VI, ModelCatalog.asrPackFor(Lang.VI, h))
        assertEquals("泰语两档都用 Chao Phraya", ModelCatalog.ASR_TH, ModelCatalog.asrPackFor(Lang.TH, h))
        assertTrue("越南语 30M 是 CC-BY-NC-ND，要在说明里注明", ModelCatalog.ASR_VI.note.contains("CC-BY-NC-ND"))
        assertEquals("asr-vi-30m", ModelCatalog.ASR_VI.id)
        assertEquals(ModelCatalog.ASR_VI, ModelCatalog.ASR_VI_30M)
    }

    @Test
    fun asrPackFilesAndKinds() {
        val expect = mapOf(
            ModelCatalog.ASR_EN_PARAKEET_06B to "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2",
            ModelCatalog.ASR_JA_HAAS to "sherpa-onnx-nemo-haas-ja-v1.0-int8.tar.bz2",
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
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_JA_HAAS))
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_EN_PARAKEET_06B))
        assertEquals(ModelCatalog.AsrKind.ZIPFORMER_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_VI))
        assertEquals(ModelCatalog.AsrKind.NEMO_CTC, ModelCatalog.asrKind(ModelCatalog.ASR_TH))
        assertEquals(ModelCatalog.AsrKind.NEMO_CTC, ModelCatalog.asrKind(ModelCatalog.ASR_HI))
        assertEquals(ModelCatalog.AsrKind.ZIPFORMER_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_TH_ZIP))
        assertEquals(ModelCatalog.AsrKind.ZIPFORMER_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_EN_VNX))
        assertEquals(ModelCatalog.RELEASE_MIRROR_BASE + "voxnexus-asr-en-24m.tar.bz2", ModelCatalog.ASR_EN_VNX.files.single().url)
        assertTrue(ModelCatalog.ASR_EN_VNX.files.single().archive)
        // 两档用到的每个识别模型都有对应的加载方式
        // （Whisper 语种判断包不是识别模型，单独加载）
        QualityTier.entries.forEach { t -> ModelCatalog.allAsrPacks(t).filter { it != ModelCatalog.LID_WHISPER }.forEach { ModelCatalog.asrKind(it) } }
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
        assertTrue(high.containsAll(listOf("vad", "asr-sensevoice", "asr-cohere2-nano", "asr-ar-cohere2", "mt-7b", "tts-en-nano")))
        assertEquals(high.size, high.toSet().size)
        val highJaVi = ModelCatalog.packsFor(listOf(Lang.JA, Lang.VI), "u", QualityTier.HIGH).map { it.id }
        // 日语+越南语的自动模式：SenseVoice 判断语种，说是日语时再用 Whisper 复核（越南语常被它标成别的语言）
        // D-016L：高质量档越南语吵时用的大号 Cohere 也要下载
        assertEquals(listOf("vad", "asr-ja-haas15", "asr-vi-30m", "asr-ar-cohere2", "asr-sensevoice", "asr-lid-whisper-base"),
            highJaVi.filter { it.startsWith("vad") || it.startsWith("asr") })
        // 旧签名 = 标准档
        assertEquals(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u"), ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", QualityTier.STANDARD))
        assertEquals(ModelCatalog.allPacks("u"), ModelCatalog.allPacks("u", QualityTier.STANDARD))
    }

    @Test
    fun allPacksPerTier() {
        val std = ModelCatalog.allPacks("u", QualityTier.STANDARD).map { it.id }
        assertTrue("标准档不含高质量大模型", std.none { it in setOf("asr-en-parakeet-0.6b", "asr-ko-qwen3") })
        // D-001Y：韩语、老挝语用 TinyASR；老挝语原来的三个包（asr-th、asr-lo-omni300、asr-lo-fastconf）只作兜底，不再默认下载；D-001T：asr-lo-phon = 老挝语没出字时再听用
        assertEquals(listOf("asr-zh-xiaomi", "asr-sensevoice", "asr-en-voxnexus", "asr-cohere2-nano", "asr-ar-cohere2", "asr-ja-haas15", "asr-vi-30m", "asr-th-chaophraya", "asr-hi-indicconf", "asr-ms-scicom", "asr-omni-300m", "asr-ko-tiny", "asr-lo-tiny", "asr-lo-phon", "asr-lid-whisper-base", "asr-ru-gigaam4", "asr-parakeet-v3", "asr-es-fastconf", "asr-tl-fastconf",
            // 第一拨扩充语言：土耳其、波斯、孟加拉、乌尔都各一个专用识别包（意大利和西葡法德共用 Parakeet v3）
            "asr-tr-kulak", "asr-fa-koochik", "asr-bn-indicconf", "asr-ur-indicconf").toSet(),
            std.filter { it.startsWith("asr-") }.toSet())
        val high = ModelCatalog.allPacks("u", QualityTier.HIGH).map { it.id }
        // asr-en-voxnexus：高质量档英语只拿它出草稿（R96），列出来才能下、能删
        // asr-zh-xiaomi：高质量档普通话录音安静时用它（D-035L 收尾）
        // asr-omni-300m、asr-ru-gigaam4：阿拉伯语、俄语高质量档边说边出草稿用快速档模型（D-004R），列出来才能下、能删
        assertEquals(listOf("asr-zh-xiaomi", "asr-sensevoice", "asr-en-voxnexus", "asr-cohere2-nano", "asr-ar-cohere2", "asr-ja-haas15", "asr-vi-30m", "asr-th-chaophraya",
            "asr-hi-indicconf", "asr-ms-scicom", "asr-omni-1b", "asr-ko-tiny", "asr-lo-tiny", "asr-lo-phon", "asr-lid-whisper-base", "asr-ru-gigaml2", "asr-parakeet-v3", "asr-es-fastconf", "asr-tl-fastconf",
            "asr-omni-300m", "asr-ru-gigaam4", "asr-tr-kulak", "asr-fa-koochik", "asr-bn-indicconf", "asr-ur-indicconf").toSet(),
            high.filter { it.startsWith("asr-") }.toSet())
        // 实测不如 SenseVoice 的模型已彻底下线，且在启动清理名单里
        for (old in listOf("asr-en-parakeet-110m", "asr-zh-firered", "asr-vi", "tts-kokoro-zh", "asr-ja-parakeet", "asr-ko-qwen3")) {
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
        assertEquals("中文用 Piper 小雅", ModelCatalog.TTS_ZH, ModelCatalog.ttsPackFor(Lang.ZH))
        assertEquals("英语用 nano-edge（D-002R）", ModelCatalog.TTS_EN, ModelCatalog.ttsPackFor(Lang.EN))
        assertEquals(14, ModelCatalog.TTS_EN.files.size)
        assertEquals("文件都平铺在一个目录里，名字不能撞", 14, ModelCatalog.TTS_EN.files.map { it.fileName }.toSet().size)
        assertTrue(ModelCatalog.TTS_EN.files.none { it.archive })
        listOf(Lang.JA, Lang.KO).forEach { assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(it)) }
        // D-002R：越南语换成 VietTiny（7 个小文件，直接从原仓库按固定版本下载）
        assertEquals(ModelCatalog.TTS_VI, ModelCatalog.ttsPackFor(Lang.VI))
        assertEquals(7, ModelCatalog.TTS_VI.files.size)
        assertEquals(7, ModelCatalog.TTS_VI.files.map { it.fileName }.toSet().size)
        assertTrue(ModelCatalog.TTS_VI.files.none { it.archive })
        assertTrue(ModelCatalog.TTS_VI.files.all { "/340e922c440261f7d7b1432ec64a4a1e8974b5f9/" in it.url })
        assertFalse("泰语男声是可选包，不进必需清单", ModelCatalog.packsFor(listOf(Lang.ZH, Lang.TH), "u").any { it.id == ModelCatalog.TTS_TH_M.id })
        assertEquals("泰语用 MakHam（D-002R）", ModelCatalog.TTS_TH, ModelCatalog.ttsPackFor(Lang.TH))
        assertEquals("tts-th-makham", ModelCatalog.TTS_TH.id)
        assertTrue(ModelCatalog.TTS_TH.files.single().url.endsWith("paradee_thai/paradee_thai_int8.onnx"))
        assertFalse("单个模型文件，不是压缩包", ModelCatalog.TTS_TH.files.single().archive)
    }

    @Test
    fun chineseXiaoyaPack() {
        val p = ModelCatalog.TTS_ZH
        // D-001R：换成 Piper 小雅后用新包 id；旧的 Matcha 目录 "tts-zh" 启动时清掉
        assertEquals("tts-zh-xiaoya", p.id)
        assertTrue("tts-zh" in ModelCatalog.OBSOLETE_PACK_IDS)
        assertTrue(p.id !in ModelCatalog.OBSOLETE_PACK_IDS)
        assertEquals(
            listOf("https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-zh_CN-xiao_ya-medium-int8.tar.bz2"),
            p.files.map { it.url },
        )
        assertEquals(listOf(true), p.files.map { it.archive })
        assertEquals("两档相同", listOf("tts-zh-xiaoya"),
            QualityTier.entries.flatMap { t -> ModelCatalog.packsFor(listOf(Lang.ZH), "u", t) }.filter { it.id.startsWith("tts") }.map { it.id }.distinct())
    }

    @Test
    fun noKokoroDownload() {
        // Kokoro v1.1 实测太慢（实时率约 2），已下线：任何档位都不再下载，旧目录启动时清理
        QualityTier.entries.forEach { t ->
            assertTrue(ModelCatalog.allPacks("u", t).flatMap { it.files }.none { it.url.contains("kokoro", ignoreCase = true) })
        }
        assertTrue("tts-kokoro-zh" in ModelCatalog.OBSOLETE_PACK_IDS)
    }

    @Test
    fun thaiMmsIsOptional() {
        val p = ModelCatalog.TTS_TH_MMS
        assertEquals("https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-mms-tha.tar.bz2", p.files.single().url)
        assertTrue(p.files.single().archive)
        assertTrue("MMS 是 CC-BY-NC 4.0，要在说明里注明", p.note.contains("CC-BY-NC"))
        assertTrue(p.id !in ModelCatalog.OBSOLETE_PACK_IDS)
        for (t in QualityTier.entries) {
            // 只作为可选包出现在“全部模型”里，任何语言组合都不要求下载
            assertTrue(ModelCatalog.allPacks("u", t).any { it.id == p.id })
            for (a in Lang.entries) for (b in Lang.entries) {
                assertFalse(ModelCatalog.packsFor(listOf(a, b), "u", t).any { it.id == p.id })
            }
        }
    }

    @Test
    fun packsForPairIncludeEverythingNeeded() {
        val ids = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.TH), "u").map { it.id }
        assertEquals("泰语朗读 MakHam、中文小雅；中文+泰语的自动模式要 Whisper 复核语种；中→泰普通对话用 VoxNexus（D-010L）",
            listOf("vad", "asr-th-chaophraya", "asr-sensevoice", "asr-lid-whisper-base", "mt", "mt-vnx-base", "mt-vnx", "tts-zh-xiaoya", "tts-th-makham"), ids)   // D-022：打分小模型默认不下载
        val zhEn = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u").map { it.id }
        assertTrue(zhEn.containsAll(listOf("vad", "asr-sensevoice", "mt", "tts-en-nano")))
        assertFalse("中英不再需要 145 MB 的 Supertonic", "tts-supertonic" in zhEn)
        assertEquals("标准档中文先有 SenseVoice 顶上（也管草稿、自动判断语种，小米模型另外补下）+ 英语 VoxNexus（安静）和 Cohere 2B（吵，D-004E，Nano 兜底）", listOf("asr-ar-cohere2", "asr-cohere2-nano", "asr-en-voxnexus", "asr-sensevoice"),
            zhEn.filter { it.startsWith("asr-") }.sorted())
        assertEquals("模型包不应重复", zhEn.size, zhEn.toSet().size)
        val zhJa = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.JA), "u").map { it.id }
        assertEquals("标准档日语用 HAAS，中文和语种判断用 SenseVoice", listOf("asr-ja-haas15", "asr-sensevoice"),
            zhJa.filter { it.startsWith("asr-") }.sorted())
    }

    @Test
    fun contextScorerPackForEveryPair() {
        // 看上下文的打分小模型（D-009）：一份文件，所有语言组合、两个档位都要下载；放在识别/翻译之后、朗读之前
        val p = ModelCatalog.INTIMACY_FT
        assertEquals("intimacy-ft", p.id)
        val f = p.files.single()
        assertEquals(ModelCatalog.RELEASE_MIRROR_BASE + "intimacy-ft-q8_0.gguf", f.url)
        assertFalse("单个 .gguf，不解压", f.archive)
        assertEquals("intimacy-ft-q8_0.gguf", f.fileName)
        assertTrue(p.id !in ModelCatalog.OBSOLETE_PACK_IDS)
        assertFalse("不能被当成翻译模型（翻译模型目录会删掉别的 .gguf）", ModelCatalog.isMtPack(p))
        for (t in QualityTier.entries) {
            assertEquals(1, ModelCatalog.allPacks("u", t).count { it.id == p.id })
            for (a in Lang.entries) for (b in Lang.entries) {
                if (a == b) continue
                val ids = ModelCatalog.packsFor(listOf(a, b), "u", t).map { it.id }
                // D-022：自动档（打分小模型）已由亲密模式开关取代（G8 删了 AUTO_INTIMACY_TIER），任何组合都不自动下载
                assertTrue("$a-$b $t 不该再下载 ${p.id}", p.id !in ids)
            }
        }
    }

    @Test
    fun vietnameseContextScorerOnlyWithVietnamese() {
        // 越南语专用打分模型（D-010，e5-base 约 300 MB）：只在语言组合含越南语时下载，排在默认那份后面、朗读之前
        val p = ModelCatalog.INTIMACY_FT_JAVI
        assertEquals("intimacy-ft-javi", p.id)
        val f = p.files.single()
        assertEquals(ModelCatalog.RELEASE_MIRROR_BASE + "intimacy-ft-javi-q8_0.gguf", f.url)
        assertFalse("单个 .gguf，不解压", f.archive)
        assertFalse(ModelCatalog.isMtPack(p))
        assertTrue(p.id !in ModelCatalog.OBSOLETE_PACK_IDS)
        assertEquals(listOf("intimacy-ft", "intimacy-ft-javi", "intimacy-ft-asr1"), ModelCatalog.INTIMACY_PACKS.map { it.id })
        for (t in QualityTier.entries) {
            assertEquals(1, ModelCatalog.allPacks("u", t).count { it.id == p.id })
            for (a in Lang.entries) for (b in Lang.entries) {
                if (a == b) continue
                val ids = ModelCatalog.packsFor(listOf(a, b), "u", t).map { it.id }
                assertFalse("$a-$b $t 不该自动下载 ${p.id}", p.id in ids)
            }
        }
        // ft-meta.json 里越南语用的模型文件名要和这个包的文件名一致（不然下载了也加载不上）
        val metaFile = listOf(java.io.File("src/main/assets/intimacy/ft-meta.json"), java.io.File("app/src/main/assets/intimacy/ft-meta.json"))
            .first { it.exists() }
        val meta = com.offlinetranslator.app.mt.ContextScorer.parseMeta(metaFile.readText())
        for (name in meta.usedModels) {
            val file = meta.models.getValue(name).file
            assertTrue("ft-meta.json 的模型 $file 不在任何打分模型包里", ModelCatalog.INTIMACY_PACKS.any { pk -> pk.files.any { it.fileName == file } })
        }
        assertEquals("intimacy-ft-javi-q8_0.gguf", meta.models.getValue(meta.langs.getValue("vi").model).file)
    }

    @Test
    fun asrRobustContextScorerOnlyWithChineseThaiOrLao() {
        // D-013 第 6 项：中文/泰语用的“识别听错容错”打分模型（me5s-asr1，约 130 MB），只在语言组合含中文或泰语时下载，排在朗读之前；D-021 老挝语也用它
        val p = ModelCatalog.INTIMACY_FT_ASR
        assertEquals("intimacy-ft-asr1", p.id)
        val f = p.files.single()
        assertEquals(ModelCatalog.RELEASE_MIRROR_BASE + "intimacy-ft-asr1-q8_0.gguf", f.url)
        assertFalse("单个 .gguf，不解压", f.archive)
        assertFalse(ModelCatalog.isMtPack(p))
        for (t in QualityTier.entries) {
            assertEquals(1, ModelCatalog.allPacks("u", t).count { it.id == p.id })
            for (a in Lang.entries) for (b in Lang.entries) {
                if (a == b) continue
                val ids = ModelCatalog.packsFor(listOf(a, b), "u", t).map { it.id }
                assertFalse("$a-$b $t 不该自动下载 ${p.id}", p.id in ids)
            }
        }
        val metaFile = listOf(java.io.File("src/main/assets/intimacy/ft-meta.json"), java.io.File("app/src/main/assets/intimacy/ft-meta.json"))
            .first { it.exists() }
        val meta = com.offlinetranslator.app.mt.ContextScorer.parseMeta(metaFile.readText())
        for (l in listOf("zh", "th", "lo")) assertEquals("intimacy-ft-asr1-q8_0.gguf", meta.models.getValue(meta.langs.getValue(l).model).file)
        assertEquals("intimacy-ft-q8_0.gguf", meta.models.getValue(meta.langs.getValue("en").model).file)
    }

    @Test
    fun mtPacksPerTier() {
        val std = ModelCatalog.mtPackFor(QualityTier.STANDARD, Settings.DEFAULT_MT_URL)
        val high = ModelCatalog.mtPackFor(QualityTier.HIGH, Settings.DEFAULT_MT_URL_HIGH)
        assertEquals("mt", std.id)
        assertTrue("两档放在不同目录", std.id != high.id)
        assertTrue("两档用不同文件名", std.files.single().fileName != high.files.single().fileName)
        assertTrue(ModelCatalog.isMtPack(std) && ModelCatalog.isMtPack(high))
        // 12-31 用户选换 Q4_0（本仓库镜像，官方没有）；旧的官方 Q4_K_M 地址按“未自定义”处理，旧文件按确切字节数认出来重下
        assertTrue(Settings.DEFAULT_MT_URL.endsWith("/Hy-MT3-1.8B-Q4_0.gguf"))
        assertTrue(Settings.DEFAULT_MT_URL.startsWith(ModelCatalog.RELEASE_MIRROR_BASE))
        assertTrue(Settings.OFFICIAL_MT_URL_Q4KM in Settings.BUILTIN_MT_URLS)
        // 12-18 起高质量档用 7B 去审查版（同分，按“同等条件用无审查”）；官方版地址仍按“未自定义”处理
        assertTrue(Settings.DEFAULT_MT_URL_HIGH.endsWith("/Hy-MT3-7B-heresy-ara-Q4_K_M.gguf"))
        assertTrue(Settings.OFFICIAL_MT_URL_HIGH in Settings.BUILTIN_MT_URLS)
        assertEquals(Settings.DEFAULT_MT_URL_HIGH, high.files.single().url)
        // 旧接口仍是标准档
        assertEquals(std, ModelCatalog.mtPack(Settings.DEFAULT_MT_URL))
        assertEquals(Settings.DEFAULT_MT_URL, Settings.defaultMtUrl(QualityTier.STANDARD))
        assertTrue(Settings.LEGACY_DEFAULT_MT_URL in Settings.BUILTIN_MT_URLS)
    }

    @Test
    fun multilingualSenseVoiceModelIsUsed() {
        // 2025-09-09 版是粤语专用模型，日语/英语识别会出错（自动化测试已证实），必须用 2024-07-17 多语言版
        assertTrue(ModelCatalog.ASR_SENSEVOICE.files.single().url.contains("2024-07-17"))
    }

    @Test
    fun koreanAsrAndTts() {
        // D-001Y：韩语两档主模型 TinyASR，标准档不再按噪声换，高质量档吵时仍换大号 Cohere
        val S = com.offlinetranslator.app.core.QualityTier.STANDARD
        val H = com.offlinetranslator.app.core.QualityTier.HIGH
        assertEquals(ModelCatalog.ASR_KO_TINY, ModelCatalog.asrPackFor(Lang.KO, S))
        assertEquals(ModelCatalog.AsrKind.TINY, ModelCatalog.asrKind(ModelCatalog.ASR_KO_TINY))
        assertNull(ModelCatalog.noisyAsrPackFor(Lang.KO, S, ModelCatalog.ASR_KO_TINY))
        // D-016L（用户 12-23“吵的时候才用大号”）：高质量档吵时大号 Cohere；大号加载崩过就不换
        assertEquals(ModelCatalog.ASR_KO_TINY, ModelCatalog.asrPackFor(Lang.KO, H))
        assertEquals(ModelCatalog.ASR_KO_COHERE, ModelCatalog.noisyAsrPackFor(Lang.KO, H, ModelCatalog.ASR_KO_TINY))
        assertEquals("asr-ar-cohere2", ModelCatalog.ASR_KO_COHERE.id)
        assertTrue(ModelCatalog.asrPacksFor(listOf(Lang.ZH, Lang.KO), H).containsAll(listOf(ModelCatalog.ASR_KO_COHERE, ModelCatalog.ASR_KO_TINY)))
        try {
            ModelCatalog.cohere2bBroken = true
            assertNull(ModelCatalog.noisyAsrPackFor(Lang.KO, H, ModelCatalog.ASR_KO_TINY))
        } finally { ModelCatalog.cohere2bBroken = false }
        // TinyASR 用不了时退回原来的：标准档 SenseVoice / Nano，高质量档 Nano / 大号
        try {
            ModelCatalog.tinyBroken = true
            assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.asrPackFor(Lang.KO, S))
            assertEquals(ModelCatalog.ASR_KO_COHERE_NANO, ModelCatalog.asrPackFor(Lang.KO, H))
            assertEquals(ModelCatalog.ASR_KO_COHERE, ModelCatalog.noisyAsrPackFor(Lang.KO, H, ModelCatalog.ASR_KO_COHERE_NANO))
            assertTrue(ModelCatalog.ASR_KO_COHERE_NANO in ModelCatalog.asrPacksFor(listOf(Lang.ZH, Lang.KO), S))
        } finally { ModelCatalog.tinyBroken = false }
        assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.beforeTiny(Lang.KO, S))
        assertEquals(ModelCatalog.ASR_KO_COHERE_NANO, ModelCatalog.beforeTiny(Lang.KO, H))
        assertNull(ModelCatalog.beforeTiny(Lang.JA, S))
        assertEquals(ModelCatalog.ASR_KO_COHERE_NANO, ModelCatalog.noisyAsrPackFor(Lang.KO, S, ModelCatalog.ASR_SENSEVOICE))
        assertEquals(ModelCatalog.AsrKind.COHERE_TRANSCRIBE, ModelCatalog.asrKind(ModelCatalog.ASR_KO_COHERE_NANO))
        assertFalse("韩语不用再下 Nano（520 MB）", ModelCatalog.ASR_KO_COHERE_NANO in ModelCatalog.asrPacksFor(listOf(Lang.ZH, Lang.KO), S))
        // 越南语：标准档不换；高质量档吵时大号 Cohere（D-016L），大号崩过就不换
        assertNull(ModelCatalog.noisyAsrPackFor(Lang.VI, S, ModelCatalog.ASR_VI))
        assertEquals(ModelCatalog.ASR_KO_COHERE, ModelCatalog.noisyAsrPackFor(Lang.VI, H, ModelCatalog.ASR_VI))
        assertTrue(ModelCatalog.ASR_KO_COHERE in ModelCatalog.asrPacksFor(listOf(Lang.ZH, Lang.VI), H))
        assertFalse(ModelCatalog.ASR_KO_COHERE in ModelCatalog.asrPacksFor(listOf(Lang.ZH, Lang.VI), S))
        assertTrue("asr-ko-moonshine" in ModelCatalog.OBSOLETE_PACK_IDS)
        assertEquals(ModelCatalog.AsrKind.QWEN3_ASR, ModelCatalog.asrKind(ModelCatalog.ASR_KO_QWEN3))
        // 自动模式判断语种仍靠 SenseVoice
        assertTrue(ModelCatalog.ASR_SENSEVOICE in ModelCatalog.asrPacksFor(listOf(Lang.ZH, Lang.KO), com.offlinetranslator.app.core.QualityTier.STANDARD))
        assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(Lang.KO))
    }

    @Test
    fun newLanguagesLaoHindiMalay() {
        val s = QualityTier.STANDARD
        val h = QualityTier.HIGH
        assertEquals("印地语两档都用 IndicConformer（D-006L）", ModelCatalog.ASR_HI, ModelCatalog.asrPackFor(Lang.HI, s))
        assertEquals("马来语两档都用 Scicom Tiny（D-001HM）", ModelCatalog.ASR_MS, ModelCatalog.asrPackFor(Lang.MS, s))
        assertEquals(ModelCatalog.ASR_HI, ModelCatalog.asrPackFor(Lang.HI, h))
        assertEquals(ModelCatalog.ASR_MS, ModelCatalog.asrPackFor(Lang.MS, h))
        assertEquals(ModelCatalog.AsrKind.ZIPFORMER_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_MS))
        // D-001Y：老挝语两档、安静吵闹都用 TinyASR
        listOf(s, h).forEach { t ->
            assertEquals(ModelCatalog.ASR_LO_TINY, ModelCatalog.asrPackFor(Lang.LO, t))
            assertNull(ModelCatalog.noisyAsrPackFor(Lang.LO, t, ModelCatalog.ASR_LO_TINY))
        }
        assertNull(ModelCatalog.quietAsrPackFor(Lang.LO))
        assertEquals(ModelCatalog.AsrKind.OMNILINGUAL_CTC, ModelCatalog.asrKind(ModelCatalog.ASR_OMNI_300M))
        assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(Lang.HI))
        assertEquals(ModelCatalog.TTS_SUPERTONIC, ModelCatalog.ttsPackFor(Lang.MS))
        assertEquals(ModelCatalog.TTS_LO_MMS, ModelCatalog.ttsPackFor(Lang.LO))
        // 有新语言的语言对要下载 Whisper 语种判断模型，没有的不下载
        val zhMs = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.MS), "u", s).map { it.id }
        assertTrue(zhMs.containsAll(listOf("asr-sensevoice", "asr-ms-scicom", "asr-lid-whisper-base", "mt-vnx-base", "tts-supertonic")))
        assertFalse(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", s).any { it.id == "asr-lid-whisper-base" })
        // 越南语/泰语和中英日韩配对：自动模式要 Whisper 复核（SenseVoice 常把它们标成中文）；越南语↔泰语没有自动模式，不下载
        for (pair in listOf(listOf(Lang.ZH, Lang.VI), listOf(Lang.EN, Lang.TH), listOf(Lang.VI, Lang.JA))) {
            assertTrue("$pair", ModelCatalog.packsFor(pair, "u", s).any { it.id == "asr-lid-whisper-base" })
        }
        assertFalse(ModelCatalog.packsFor(listOf(Lang.VI, Lang.TH), "u", s).any { it.id == "asr-lid-whisper-base" })
        assertFalse(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.JA), "u", h).any { it.id == "asr-lid-whisper-base" })
        val zhLo = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.LO), "u", h).map { it.id }
        assertTrue(zhLo.containsAll(listOf("asr-lo-tiny", "asr-lid-whisper-base", "tts-lo-mms")))
        assertFalse("老挝语不用再下原来的三个识别模型", zhLo.any { it in listOf("asr-lo-omni300", "asr-lo-fastconf", ModelCatalog.ASR_TH_ZIP.id) })
        // TinyASR 用不了时退回原来的三个（D-007L 安静时老挝文 Omni、D-016L 其余老挝 FastConformer、都没有时泰语 Zipformer）
        try {
            ModelCatalog.tinyBroken = true
            listOf(s, h).forEach { t ->
                assertEquals(ModelCatalog.ASR_LO, ModelCatalog.asrPackFor(Lang.LO, t))
                assertEquals(ModelCatalog.ASR_LO_FC, ModelCatalog.noisyAsrPackFor(Lang.LO, t, ModelCatalog.ASR_LO))
            }
            assertEquals(ModelCatalog.ASR_LO_QUIET, ModelCatalog.quietAsrPackFor(Lang.LO))
            val old = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.LO), "u", h).map { it.id }
            assertTrue(old.containsAll(listOf(ModelCatalog.ASR_TH_ZIP.id, "asr-lo-omni300", "asr-lo-fastconf")))
        } finally { ModelCatalog.tinyBroken = false }
        // 更新 App 后 TinyASR 还没下载、或用不了：有老挝 FastConformer 就用它，不退到出泰文的泰语 Zipformer；安静时照样换
        fun usable(vararg have: ModelPack) = ModelCatalog.usableAsrPackFor(Lang.LO, s) { p -> have.any { it.id == p.id } }
        assertEquals(ModelCatalog.ASR_LO_TINY, usable(ModelCatalog.ASR_LO_TINY, ModelCatalog.ASR_LO_FC, ModelCatalog.ASR_LO))
        assertEquals(ModelCatalog.ASR_LO_FC, usable(ModelCatalog.ASR_LO_FC, ModelCatalog.ASR_LO))
        assertEquals(ModelCatalog.ASR_LO, usable(ModelCatalog.ASR_LO))
        assertEquals("都没有时返回该下载的", ModelCatalog.ASR_LO_TINY, usable())
        try {
            ModelCatalog.tinyBroken = true
            assertEquals(ModelCatalog.ASR_LO_FC, usable(ModelCatalog.ASR_LO_TINY, ModelCatalog.ASR_LO_FC, ModelCatalog.ASR_LO))
        } finally { ModelCatalog.tinyBroken = false }
        assertEquals(ModelCatalog.ASR_LO_QUIET, ModelCatalog.quietAsrPackFor(Lang.LO, ModelCatalog.ASR_LO_FC))
        assertEquals(ModelCatalog.ASR_SENSEVOICE, ModelCatalog.usableAsrPackFor(Lang.KO, s) { it.id == ModelCatalog.ASR_SENSEVOICE.id })
        assertEquals(ModelCatalog.ASR_JA_HAAS15, ModelCatalog.usableAsrPackFor(Lang.JA, s) { false })
        assertEquals(ModelCatalog.ASR_LO_QUIET, ModelCatalog.quietAsrPackFor(Lang.LO, ModelCatalog.ASR_LO))
        Lang.entries.filter { it != Lang.LO }.forEach { assertEquals(null, ModelCatalog.quietAsrPackFor(it)) }
        assertEquals(ModelCatalog.AsrKind.OMNILINGUAL_CTC, ModelCatalog.asrKind(ModelCatalog.ASR_LO_QUIET))
        assertNull(ModelCatalog.noisyAsrPackFor(Lang.TH, s, ModelCatalog.asrPackFor(Lang.TH, s)))
        assertEquals(Double.POSITIVE_INFINITY, ModelCatalog.fastMinSnrDb(Lang.LO), 0.0)
        assertEquals(ModelCatalog.KO_FAST_MIN_SNR_DB, ModelCatalog.fastMinSnrDb(Lang.KO), 0.0)
        assertEquals(ModelCatalog.AsrKind.NEMO_TRANSDUCER, ModelCatalog.asrKind(ModelCatalog.ASR_LO_FC))
        assertFalse(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.TH), "u", s).any { it.id == "asr-lo-fastconf" })
        assertFalse(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", s).any { it.id == "asr-lo-omni300" })
        listOf(ModelCatalog.ASR_OMNI_300M, ModelCatalog.ASR_OMNI_1B, ModelCatalog.LID_WHISPER, ModelCatalog.ASR_TH, ModelCatalog.ASR_HI, ModelCatalog.ASR_LO_QUIET).forEach {
            assertTrue("识别模型包 id 必须以 asr- 开头（解压后清理依赖它）", it.id.startsWith("asr-"))
        }
    }

    @Test
    fun englishStandardAsrModes() {
        // 用户 12-18：英语识别做成可选 + 自动切换（默认自动：够安静用 VoxNexus，很吵或估不出用 SenseVoice）
        val th = ModelCatalog.EN_FAST_MIN_SNR_DB
        assertTrue(ModelCatalog.useEnFast(ModelCatalog.EnAsrMode.AUTO, th))
        assertTrue(ModelCatalog.useEnFast(ModelCatalog.EnAsrMode.AUTO, th + 20))
        assertFalse(ModelCatalog.useEnFast(ModelCatalog.EnAsrMode.AUTO, th - 0.1))
        assertFalse(ModelCatalog.useEnFast(ModelCatalog.EnAsrMode.AUTO, null))
        assertTrue(ModelCatalog.useEnFast(ModelCatalog.EnAsrMode.FAST, null))
        assertTrue(ModelCatalog.useEnFast(ModelCatalog.EnAsrMode.FAST, 0.0))
        assertFalse(ModelCatalog.useEnFast(ModelCatalog.EnAsrMode.SENSEVOICE, 60.0))
        // 两个模型都要下载：VoxNexus 是英语标准档的专用模型，SenseVoice 中文/判语种本来就要
        val ids = ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", QualityTier.STANDARD).map { it.id }
        assertTrue(ids.containsAll(listOf("asr-en-voxnexus", "asr-sensevoice")))
    }

    /** R97：耳机同传要用的模型默认都会下好（中文↔每种语言，两档都查），而且声纹模型缺了不挡对话 */
    @Test
    fun earInterpretationModelsDownloadByDefault() {
        for (tier in QualityTier.entries) for (l in Lang.entries.filter { it != Lang.ZH }) for (my in listOf(Lang.ZH, l)) {
            val other = if (my == Lang.ZH) l else Lang.ZH
            val required = ModelCatalog.packsFor(listOf(my, other), "u", tier)
            val ids = (required + ModelCatalog.defaultExtrasFor(diarize = true, listOf(my, other), tier) { true }).map { it.id }.toSet()
            val use = listOf(ModelCatalog.VAD, ModelCatalog.SPEAKER, ModelCatalog.mtPackFor(tier, "u")) +
                ModelCatalog.asrPacksFor(listOf(other), tier) + listOfNotNull(ModelCatalog.ttsPackFor(my))
            use.forEach { assertTrue("$my 听 $other（$tier）缺 ${it.id}", it.id in ids) }
            if (my != Lang.TH) assertTrue("$my 没有离线朗读模型", ModelCatalog.ttsPackFor(my) != null)
            assertFalse("声纹模型不能进必需清单（老用户会被带去模型页）", required.any { it.id == ModelCatalog.SPEAKER.id })
        }
        assertFalse("关了区分说话人就不用下", ModelCatalog.SPEAKER in ModelCatalog.defaultExtrasFor(diarize = false, listOf(Lang.ZH, Lang.EN), QualityTier.STANDARD) { true })
    }

    /** 清单第二轮 E9：快速档先下最小的一套就能对话，抗噪识别、成人微调翻译、朗读放后台补下 */
    @Test
    fun fastTierStartsWithSmallestSet() {
        val pair = listOf(Lang.ZH, Lang.EN)
        val tier = QualityTier.STANDARD
        val first = ModelCatalog.missingFor(pair, "u", tier) { false }
        val later = ModelCatalog.laterPacksFor(pair, tier)
        val all = ModelCatalog.packsFor(pair, "u", tier)
        val ids = first.map { it.id }.toSet()
        assertTrue("大号英语抗噪识别不挡对话", ModelCatalog.ASR_EN_COHERE.id !in ids && ModelCatalog.ASR_EN_COHERE_NANO.id !in ids)
        assertTrue("朗读不挡对话", ModelCatalog.TTS_ZH.id !in ids && ModelCatalog.TTS_SUPERTONIC.id !in ids)
        assertTrue("识别、翻译、说话检测还在", ModelCatalog.VAD.id in ids && ModelCatalog.ASR_EN_VNX.id in ids && ModelCatalog.mtPackFor(tier, "u").id in ids)
        assertEquals("先下的 + 后下的 = 原来的全部", all.map { it.id }.toSet(), (first + later).map { it.id }.toSet())
        assertTrue("后下的都会自动补下", later.all { p -> ModelCatalog.defaultExtrasFor(false, pair, tier) { false }.any { it.id == p.id } })
        assertTrue("中英先下的不到 2.5 GB（原来约 5 GB）：${first.sumOf { it.approxMb }} MB", first.sumOf { it.approxMb } < 2500)
        // 阿拉伯语主识别就是大号 Cohere，不能挪走
        assertTrue(ModelCatalog.asrPackFor(Lang.AR, tier).id in ModelCatalog.missingFor(listOf(Lang.ZH, Lang.AR), "u", tier) { false }.map { it.id })
        assertTrue("高质量档照旧", ModelCatalog.laterPacksFor(pair, QualityTier.HIGH).isEmpty())
    }

    /** M9 一键清理：从中-日换成中-英后，日语模型算用不到；中英两档要用的、SenseVoice、说话检测都不删 */
    @Test
    fun cleanupListsOnlyModelsThisPairNeverUses() {
        val zhJa = listOf(Lang.ZH, Lang.JA)
        val zhEn = listOf(Lang.ZH, Lang.EN)
        val everything = QualityTier.entries.flatMap { ModelCatalog.allPacks("u", it) + ModelCatalog.packsFor(zhJa, "u", it) }.distinctBy { it.id }
        val unused = ModelCatalog.unusedInstalled(everything, zhEn, { "u" }) { true }.map { it.id }.toSet()
        val jaOnly = QualityTier.entries.flatMap { ModelCatalog.asrPacksFor(listOf(Lang.JA), it) }.map { it.id }.toSet() -
            QualityTier.entries.flatMap { ModelCatalog.packsFor(zhEn, "u", it) + ModelCatalog.defaultExtrasFor(true, zhEn, it) { true } }.map { it.id }.toSet()
        assertTrue("日语专用识别模型算用不到：$jaOnly vs $unused", jaOnly.isNotEmpty() && jaOnly.all { it in unused })
        for (t in QualityTier.entries) ModelCatalog.packsFor(zhEn, "u", t).forEach { assertTrue("中英 ${t} 要用的 ${it.id} 不删", it.id !in unused) }
        assertTrue(ModelCatalog.ASR_SENSEVOICE.id !in unused && ModelCatalog.VAD.id !in unused)
        assertTrue("没下载的不列", ModelCatalog.unusedInstalled(everything, zhEn, { "u" }) { false }.isEmpty())
    }

    /** 高质量档英语边说边出的小模型（22 MB）也默认补下，但不进必需清单；模型页列得出来，“全部下载”才会带上它 */
    @Test
    fun highTierEnglishDraftModelDownloadsByDefault() {
        val pair = listOf(Lang.ZH, Lang.EN)
        val vnx = "asr-en-voxnexus"
        assertTrue(vnx in ModelCatalog.defaultExtrasFor(false, pair, QualityTier.HIGH) { true }.map { it.id })
        assertFalse(vnx in ModelCatalog.packsFor(pair, "u", QualityTier.HIGH).map { it.id })
        assertEquals("没选英语不下（只剩普通话安静时用的小米，D-035L 收尾；中文断句小模型 D-001D；越南语补标点 D-001VN）", listOf("turn-zh", "asr-zh-xiaomi", "punct-vi"),
            ModelCatalog.defaultExtrasFor(false, listOf(Lang.ZH, Lang.VI), QualityTier.HIGH) { true }.map { it.id })
        // 中文断句的小模型只给说中文的下，缺了不挡对话（D-001D）
        assertFalse("turn-zh" in ModelCatalog.defaultExtrasFor(false, listOf(Lang.EN, Lang.VI), QualityTier.HIGH) { true }.map { it.id })
        for (tier in QualityTier.entries) assertFalse("turn-zh" in ModelCatalog.packsFor(pair, "u", tier).map { it.id })
        for (tier in QualityTier.entries) {
            val all = ModelCatalog.allPacks("u", tier).map { it.id }.toSet()
            ModelCatalog.defaultExtrasFor(true, pair, tier) { true }.forEach { assertTrue("模型页（$tier）缺 ${it.id}", it.id in all) }
        }
    }

    @Test
    fun autoDownloadRespectsUserChoice() {
        val packs = ModelCatalog.defaultExtrasFor(true, listOf(Lang.ZH, Lang.EN), QualityTier.HIGH) { true } + ModelCatalog.photoPacksFor(listOf(Lang.ZH, Lang.EN))
        val spk = ModelCatalog.SPEAKER.id
        fun picks(installed: Set<String> = emptySet(), removed: Set<String> = emptySet(), paused: Set<String> = emptySet()) =
            ModelCatalog.autoPicks(packs, { it.id in installed }, removed, paused).map { it.id }
        assertTrue(spk in picks())
        assertFalse("装好的不重下", spk in picks(installed = setOf(spk)))
        assertFalse("用户删掉的不自动下回来", spk in picks(removed = setOf(spk)))
        assertFalse("用户暂停的不自动续", spk in picks(paused = setOf(spk)))
    }

    /** R94 同类问题：说老挝语时草稿也要出老挝文，泰语模型只在老挝文模型没下载时顶上；其他语言草稿照旧用标准档模型 */
    @Test fun laoDraftUsesLaoModel() {
        assertEquals(ModelCatalog.ASR_LO_TINY, ModelCatalog.draftAsrPackFor(Lang.LO) { true })
        val noTiny = { p: ModelPack -> p.id != ModelCatalog.ASR_LO_TINY.id }
        assertEquals("TinyASR 没下载", ModelCatalog.ASR_LO_FC, ModelCatalog.draftAsrPackFor(Lang.LO, noTiny))
        assertEquals(ModelCatalog.ASR_LO, ModelCatalog.draftAsrPackFor(Lang.LO) { noTiny(it) && it.id != ModelCatalog.ASR_LO_FC.id })
        assertEquals("普通话草稿和定稿一样用小米（A3）", ModelCatalog.ASR_ZH_XM, ModelCatalog.draftAsrPackFor(Lang.ZH) { true })
        assertEquals("小米没下（高质量档）：SenseVoice 顶上", ModelCatalog.ASR_SENSEVOICE, ModelCatalog.draftAsrPackFor(Lang.ZH) { it.id != ModelCatalog.ASR_ZH_XM.id })
        // 语言模块自己定了草稿模型的（西葡法德：正式识别 Nano 给不出词的时刻）不在此列，见 everyLanguageHasRecognizer
        Lang.entries.filter { it != Lang.LO && it != Lang.ZH && com.offlinetranslator.app.lang.Langs.of(it).draftAsrPack() == null }.forEach { l ->
            assertEquals(ModelCatalog.asrPackFor(l, QualityTier.STANDARD), ModelCatalog.draftAsrPackFor(l) { true })
        }
    }

    /** D-001Y：老用户更新后韩语、老挝语先用旧模型照常说话，新模型后台补下；一个旧模型都没有的才算缺 */
    @Test
    fun tinyUpgradeDoesNotBlock() {
        val tier = QualityTier.STANDARD
        for ((lang, tiny, old) in listOf(
            Triple(Lang.KO, ModelCatalog.ASR_KO_TINY, listOf(ModelCatalog.ASR_SENSEVOICE)),
            Triple(Lang.LO, ModelCatalog.ASR_LO_TINY, listOf(ModelCatalog.ASR_LO_FC, ModelCatalog.ASR_LO_QUIET)),
            Triple(Lang.LO, ModelCatalog.ASR_LO_TINY, listOf(ModelCatalog.ASR_LO)),
        )) {
            val pair = listOf(Lang.ZH, lang)
            val had = (ModelCatalog.packsFor(pair, "u", tier).filter { it.id != tiny.id } + old).map { it.id }.toSet()
            assertEquals("$lang 不挡对话", emptyList<ModelPack>(), ModelCatalog.missingFor(pair, "u", tier) { it.id in had })
            assertTrue("$lang 后台补下", tiny in ModelCatalog.defaultExtrasFor(false, pair, tier) { it.id in had })
            assertFalse("$lang 装好就不再列", tiny in ModelCatalog.defaultExtrasFor(false, pair, tier) { true })
            assertTrue("新用户算必需", tiny in ModelCatalog.missingFor(pair, "u", tier) { false })
            assertFalse(tiny in ModelCatalog.defaultExtrasFor(false, pair, tier) { false })
        }
        // 别的必需包缺了照样算缺
        assertTrue(ModelCatalog.VAD in ModelCatalog.missingFor(listOf(Lang.ZH, Lang.KO), "u", tier) { it.id != ModelCatalog.VAD.id && it.id != ModelCatalog.ASR_KO_TINY.id })
    }
}
