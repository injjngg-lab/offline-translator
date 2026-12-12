package com.offlinetranslator.app.model

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier

/** 一个要下载的文件；archive=true 表示 .tar.bz2，下载后自动解压 */
data class RemoteFile(val url: String, val archive: Boolean, val fileName: String)

/** 一个“模型包”：一个功能需要的全部文件 */
data class ModelPack(
    val id: String,
    val title: String,
    val approxMb: Int,
    val files: List<RemoteFile>,
    val note: String = "",
)

object ModelCatalog {
    private const val GH = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

    private fun gh(tag: String, name: String, archive: Boolean) =
        RemoteFile("$GH/$tag/$name", archive, name)

    val VAD = ModelPack(
        "vad", "说话检测（Silero VAD）", 2,
        listOf(gh("asr-models", "silero_vad.onnx", false)),
    )

    val ASR_SENSEVOICE = ModelPack(
        "asr-sensevoice", "语音识别：中文 / 英语 / 日语（SenseVoice）", 230,
        listOf(gh("asr-models", "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2", true)),
    )

    val ASR_VI = ModelPack(
        "asr-vi", "语音识别：越南语（Zipformer）", 80,
        listOf(gh("asr-models", "sherpa-onnx-zipformer-vi-int8-2025-04-20.tar.bz2", true)),
    )

    val ASR_TH = ModelPack(
        "asr-th", "语音识别：泰语（Zipformer）", 160,
        listOf(gh("asr-models", "sherpa-onnx-zipformer-thai-2024-06-20.tar.bz2", true)),
        note = "下载包较大（含未压缩版本），解压后会自动删掉用不到的文件",
    )

    // ---------- 高质量档 / 按语种专用的识别模型 ----------
    // 以下压缩包里只有 int8 模型（外加 tokens.txt、README、test_wavs），解压后 ModelManager 会删掉 test_wavs。

    /** 英语标准档：NeMo Parakeet TDT-CTC 110M，按官方示例以 NeMo CTC 方式加载（包内只有 model.int8.onnx） */
    val ASR_EN_PARAKEET_110M = ModelPack(
        "asr-en-parakeet-110m", "语音识别：英语（NVIDIA Parakeet 110M）", 126,
        listOf(gh("asr-models", "sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2", true)),
        note = "带标点和大小写，英语比 SenseVoice 更准；模型许可 CC-BY-4.0",
    )

    /** 英语高质量档：NeMo Parakeet TDT 0.6B v2（transducer：encoder / decoder / joiner） */
    val ASR_EN_PARAKEET_06B = ModelPack(
        "asr-en-parakeet-0.6b", "语音识别：英语 · 高质量（NVIDIA Parakeet TDT 0.6B v2）", 631,
        listOf(gh("asr-models", "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2", true)),
        note = "模型许可 CC-BY-4.0",
    )

    /** 日语高质量档：NeMo Parakeet TDT-CTC 0.6B 日语，按官方示例以 NeMo CTC 方式加载 */
    val ASR_JA_PARAKEET = ModelPack(
        "asr-ja-parakeet", "语音识别：日语 · 高质量（NVIDIA Parakeet 0.6B 日语）", 625,
        listOf(gh("asr-models", "sherpa-onnx-nemo-parakeet-tdt_ctc-0.6b-ja-35000-int8.tar.bz2", true)),
        note = "模型许可 CC-BY-4.0",
    )

    /** 中文高质量档：FireRedASR2 CTC（中英混说），包内只有 model.int8.onnx */
    val ASR_ZH_FIRERED = ModelPack(
        "asr-zh-firered", "语音识别：中文 · 高质量（FireRedASR2）", 740,
        listOf(gh("asr-models", "sherpa-onnx-fire-red-asr2-ctc-zh_en-int8-2026-02-25.tar.bz2", true)),
        note = "支持中英混说和多种方言；模型许可 Apache-2.0",
    )

    /** 越南语高质量档：Zipformer 30M（2026-02-09），越南本地测试集上比 2025-04-20 版更准 */
    val ASR_VI_30M = ModelPack(
        "asr-vi-30m", "语音识别：越南语 · 高质量（Zipformer 30M）", 32,
        listOf(gh("asr-models", "sherpa-onnx-zipformer-vi-30M-int8-2026-02-09.tar.bz2", true)),
        note = "模型许可 CC-BY-NC-ND（禁止商用），仅供个人非商业使用",
    )

    /** 识别模型的加载方式（对应 sherpa-onnx OfflineModelConfig 里不同的子配置） */
    enum class AsrKind { SENSE_VOICE, NEMO_CTC, NEMO_TRANSDUCER, FIRE_RED_CTC, ZIPFORMER_TRANSDUCER }

    fun asrKind(pack: ModelPack): AsrKind = when (pack.id) {
        ASR_SENSEVOICE.id -> AsrKind.SENSE_VOICE
        ASR_EN_PARAKEET_110M.id, ASR_JA_PARAKEET.id -> AsrKind.NEMO_CTC
        ASR_EN_PARAKEET_06B.id -> AsrKind.NEMO_TRANSDUCER
        ASR_ZH_FIRERED.id -> AsrKind.FIRE_RED_CTC
        ASR_VI.id, ASR_VI_30M.id, ASR_TH.id -> AsrKind.ZIPFORMER_TRANSDUCER
        else -> throw IllegalArgumentException("不是识别模型：${pack.id}")
    }

    /** SenseVoice 能识别并能判断语种的语言（自动模式靠它判断是谁在说） */
    val SENSEVOICE_LANGS = setOf(Lang.ZH, Lang.EN, Lang.JA)

    val TTS_SUPERTONIC = ModelPack(
        "tts-supertonic", "朗读：英语 / 日语 / 越南语（Supertonic 3）", 100,
        listOf(gh("tts-models", "sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2", true)),
    )

    /**
     * 中文朗读：Kokoro 多语 v1.1（int8，中英混读，103 个音色），基于 hexgrad/Kokoro-82M-v1.1-zh，Apache-2.0；
     * 中文训练数据由专业数据公司 LongMaoData 授权提供（见模型卡），替代原先训练数据疑似不可商用的 Matcha。
     * 包内：model.int8.onnx、voices.bin、tokens.txt、lexicon-us-en.txt、lexicon-zh.txt、lexicon-gb-en.txt、
     * phone-zh.fst、date-zh.fst、number-zh.fst、espeak-ng-data/、dict/（jieba 词典，sherpa-onnx ≥ 1.12.15 已不用，解压后删掉）。
     * 解压后约 215 MB，删去用不到的文件后约 194 MB。
     */
    val TTS_KOKORO_ZH = ModelPack(
        "tts-kokoro-zh", "朗读：中文（Kokoro 多语 v1.1）", 147,
        listOf(gh("tts-models", "kokoro-int8-multi-lang-v1_1.tar.bz2", true)),
    )

    /** 两个档位的翻译模型包 id：放在不同目录、不同文件名，切换档位不用删另一个 */
    const val MT_ID = "mt"
    const val MT_HIGH_ID = "mt-7b"

    /** 是否离线翻译模型包（任一档位） */
    fun isMtPack(pack: ModelPack) = pack.id == MT_ID || pack.id == MT_HIGH_ID

    private const val MT_NOTE = "也可以在电脑上下载 GGUF 文件后，用“从手机导入”放进来"

    /**
     * 指定档位的离线翻译模型包，url 来自设置（Settings.mtModelUrlFor(tier)：用户自定义优先，否则该档位默认地址）。
     * - STANDARD：Hy-MT2-1.8B Q6_K（约 1.47 GB）；
     * - HIGH：Hy-MT2-7B Q4_K_M（约 4.62 GB），加载前会检查可用内存，不足时退回标准档。
     * 目录里任意 .gguf 都可用（兼容旧版下载的 translator.gguf 和“从手机导入”的文件）。
     */
    fun mtPackFor(tier: QualityTier, url: String): ModelPack = when (tier) {
        QualityTier.STANDARD -> ModelPack(
            MT_ID, "离线翻译（腾讯混元 Hy-MT2-1.8B，6 位量化）", 1470,
            listOf(RemoteFile(url, false, "hy-mt2-1.8b.gguf")),
            note = MT_NOTE,
        )
        QualityTier.HIGH -> ModelPack(
            MT_HIGH_ID, "离线翻译·高质量（腾讯混元 Hy-MT2-7B，4 位量化）", 4620,
            listOf(RemoteFile(url, false, "hy-mt2-7b.gguf")),
            note = "需要较大内存（建议 12GB 及以上的手机），内存不足时自动改用标准档翻译模型。$MT_NOTE",
        )
    }

    /** 标准档离线翻译模型（保留旧接口，供未区分档位的调用方使用） */
    fun mtPack(url: String) = mtPackFor(QualityTier.STANDARD, url)

    fun asrPackFor(lang: Lang): ModelPack = asrPackFor(lang, QualityTier.STANDARD)

    /** 按档位选识别模型（质量优先） */
    fun asrPackFor(lang: Lang, tier: QualityTier): ModelPack = when (tier) {
        QualityTier.STANDARD -> when (lang) {
            Lang.ZH, Lang.JA -> ASR_SENSEVOICE
            Lang.EN -> ASR_EN_PARAKEET_110M
            Lang.VI -> ASR_VI
            Lang.TH -> ASR_TH
        }
        QualityTier.HIGH -> when (lang) {
            Lang.ZH -> ASR_ZH_FIRERED
            Lang.EN -> ASR_EN_PARAKEET_06B
            Lang.JA -> ASR_JA_PARAKEET
            Lang.VI -> ASR_VI_30M
            Lang.TH -> ASR_TH
        }
    }

    /**
     * 这组语言要下载的识别模型：每种语言的专用模型；只要含中/英/日之一，还要 SenseVoice
     * （自动模式用它判断语种，专用模型没装好时也用它兜底）。
     */
    fun asrPacksFor(langs: Collection<Lang>, tier: QualityTier): List<ModelPack> {
        val list = linkedSetOf<ModelPack>()
        langs.forEach { list += asrPackFor(it, tier) }
        if (langs.any { it in SENSEVOICE_LANGS }) list += ASR_SENSEVOICE
        return list.toList()
    }

    /** 某档位用到的全部识别模型 */
    fun allAsrPacks(tier: QualityTier): List<ModelPack> = asrPacksFor(Lang.entries, tier)

    /**
     * 各语言的离线朗读模型（标准、高质量两档相同）；返回 null 表示使用手机系统朗读：
     * - 中文：Kokoro 多语 v1.1（未下载或加载失败时退回系统朗读）；
     * - 泰语：没有可商用的离线朗读模型。
     */
    fun ttsPackFor(lang: Lang): ModelPack? = when (lang) {
        Lang.EN, Lang.JA, Lang.VI -> TTS_SUPERTONIC
        Lang.ZH -> TTS_KOKORO_ZH
        Lang.TH -> null
    }

    /** 已下线的模型包目录（旧版本下载过），启动时清理掉以释放空间。"tts-zh" 是旧版中文 Matcha 朗读模型 */
    val OBSOLETE_PACK_IDS = listOf("tts-zh")

    fun packsFor(langs: Collection<Lang>, mtUrl: String): List<ModelPack> =
        packsFor(langs, mtUrl, QualityTier.STANDARD)

    fun packsFor(langs: Collection<Lang>, mtUrl: String, tier: QualityTier): List<ModelPack> {
        val list = linkedSetOf(VAD)
        list += asrPacksFor(langs, tier)
        list += mtPackFor(tier, mtUrl)
        langs.forEach { l -> ttsPackFor(l)?.let { list += it } }
        return list.toList()
    }

    fun allPacks(mtUrl: String) = allPacks(mtUrl, QualityTier.STANDARD)

    /** 某档位的全部模型包（不同档位的识别、翻译模型不同） */
    fun allPacks(mtUrl: String, tier: QualityTier): List<ModelPack> =
        listOf(VAD) + allAsrPacks(tier) + listOf(mtPackFor(tier, mtUrl), TTS_SUPERTONIC, TTS_KOKORO_ZH)
}
