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

    /**
     * 越南语（两档相同）：Zipformer 30M（2026-02-09）。FLEURS 越南语真人录音实测 WER 8.8%，
     * 优于 2025-04-20 旧版（10.9%）。包内 decoder 只有 decoder.onnx（非 int8），findOnnx 会回退。
     */
    val ASR_VI = ModelPack(
        "asr-vi-30m", "语音识别：越南语（Zipformer 30M）", 32,
        listOf(gh("asr-models", "sherpa-onnx-zipformer-vi-30M-int8-2026-02-09.tar.bz2", true)),
        note = "模型许可 CC-BY-NC-ND（禁止商用），仅供个人非商业使用",
    )

    /** 兼容旧引用：越南语 30M 现在就是 [ASR_VI] */
    val ASR_VI_30M = ASR_VI

    val ASR_TH = ModelPack(
        "asr-th", "语音识别：泰语（Zipformer）", 160,
        listOf(gh("asr-models", "sherpa-onnx-zipformer-thai-2024-06-20.tar.bz2", true)),
        note = "下载包较大（含未压缩版本），解压后会自动删掉用不到的文件",
    )

    // ---------- 高质量档 / 按语种专用的识别模型 ----------
    // 以下压缩包里只有 int8 模型（外加 tokens.txt、README、test_wavs），解压后 ModelManager 会删掉 test_wavs。
    // FLEURS 真人录音实测：Parakeet 110M 英语、FireRedASR2-CTC 中文都不如 SenseVoice，已不再使用。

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


    /** 识别模型的加载方式（对应 sherpa-onnx OfflineModelConfig 里不同的子配置） */
    /**
     * 韩语高质量档：Qwen3-ASR 0.6B（int8）。FLEURS 韩语真人句按字错误率 5.1%（SenseVoice 10.0%），
     * 每句约 1.2 秒（CI 2 核）。不加热词（加了普通句子错误率暴涨）。sherpa-onnx 1.13.7 已验证能加载。
     */
    val ASR_KO_QWEN3 = ModelPack(
        "asr-ko-qwen3", "语音识别：韩语 · 高质量（Qwen3-ASR 0.6B）", 950,
        listOf(gh("asr-models", "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25.tar.bz2", true)),
        note = "模型许可 Apache-2.0",
    )

    enum class AsrKind { SENSE_VOICE, NEMO_CTC, NEMO_TRANSDUCER, ZIPFORMER_TRANSDUCER, QWEN3_ASR }

    fun asrKind(pack: ModelPack): AsrKind = when (pack.id) {
        ASR_SENSEVOICE.id -> AsrKind.SENSE_VOICE
        ASR_JA_PARAKEET.id -> AsrKind.NEMO_CTC
        ASR_EN_PARAKEET_06B.id -> AsrKind.NEMO_TRANSDUCER
        ASR_VI.id, ASR_TH.id -> AsrKind.ZIPFORMER_TRANSDUCER
        ASR_KO_QWEN3.id -> AsrKind.QWEN3_ASR
        else -> throw IllegalArgumentException("不是识别模型：${pack.id}")
    }

    /** SenseVoice 能识别并能判断语种的语言（自动模式靠它判断是谁在说） */
    val SENSEVOICE_LANGS = setOf(Lang.ZH, Lang.EN, Lang.JA, Lang.KO)

    val TTS_SUPERTONIC = ModelPack(
        "tts-supertonic", "朗读：英语 / 日语 / 越南语 / 韩语（Supertonic 3）", 100,
        listOf(gh("tts-models", "sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2", true)),
    )

    /**
     * 中文朗读（两档相同）：Matcha zh-en（中英混读，16 kHz）+ 声码器 vocos-16khz-univ。
     * 朗读回听实测（CI 2 线程）：错误率 0%、实时率 0.12，比 Kokoro v1.1（实时率约 2，每句要等 7 秒左右）快得多。
     * 包内：model-steps-3.onnx、lexicon.txt、tokens.txt、phone-zh.fst、date-zh.fst、number-zh.fst、espeak-ng-data/；
     * 声码器是单独的 .onnx 文件，下载到同一目录。包 id 沿用旧版的 "tts-zh"，旧版用户已下载的目录可直接复用。
     */
    val TTS_ZH = ModelPack(
        "tts-zh", "朗读：中文（Matcha）", 130,
        listOf(
            gh("tts-models", "matcha-icefall-zh-en.tar.bz2", true),
            gh("vocoder-models", "vocos-16khz-univ.onnx", false),
        ),
    )

    /**
     * 泰语离线朗读（可选）：Meta MMS 泰语 VITS（sherpa-onnx 转换版 vits-mms-tha，包内 model.onnx、tokens.txt）。
     * 泰语默认用手机系统朗读；只有手机没有泰语语音、且用户下载了本包时才用它（回听实测错误率 9.2%、实时率 0.66）。
     * 不在任何必需下载清单里，只在“全部模型”里作为可选项出现。
     */
    val TTS_TH_MMS = ModelPack(
        "tts-th-mms", "朗读：泰语 · 可选（Meta MMS，手机没有泰语语音时使用）", 103,
        listOf(gh("tts-models", "vits-mms-tha.tar.bz2", true)),
        note = "模型许可 CC-BY-NC 4.0（禁止商用），仅供个人非商业使用；手机已有泰语语音时无需下载",
    )

    /** 两个档位的翻译模型包 id：放在不同目录、不同文件名，切换档位不用删另一个 */
    const val MT_ID = "mt"
    const val MT_HIGH_ID = "mt-7b"

    /** 是否离线翻译模型包（任一档位） */
    fun isMtPack(pack: ModelPack) = pack.id == MT_ID || pack.id == MT_HIGH_ID

    private const val MT_NOTE = "也可以在电脑上下载 GGUF 文件后，用“从手机导入”放进来"

    /**
     * 指定档位的离线翻译模型包，url 来自设置（Settings.mtModelUrlFor(tier)：用户自定义优先，否则该档位默认地址）。
     * - STANDARD：Hy-MT3-1.8B Q4_K_M（约 1.35 GB）；
     * - HIGH：Hy-MT3-7B Q4_K_M（约 4.6 GB），加载前会检查可用内存，不足时退回标准档。
     * 目录里任意 .gguf 都可用（兼容旧版下载的 translator.gguf 和“从手机导入”的文件）。
     */
    fun mtPackFor(tier: QualityTier, url: String): ModelPack = when (tier) {
        QualityTier.STANDARD -> ModelPack(
            MT_ID, "离线翻译（腾讯混元 Hy-MT3-1.8B）", 1350,
            listOf(RemoteFile(url, false, "hy-mt3-1.8b.gguf")),
            note = MT_NOTE,
        )
        QualityTier.HIGH -> ModelPack(
            MT_HIGH_ID, "离线翻译·高质量（腾讯混元 Hy-MT3-7B）", 4620,
            listOf(RemoteFile(url, false, "hy-mt3-7b.gguf")),
            note = "需要较大内存（建议 12GB 及以上的手机），内存不足时自动改用标准档翻译模型。$MT_NOTE",
        )
    }

    /** 标准档离线翻译模型（保留旧接口，供未区分档位的调用方使用） */
    fun mtPack(url: String) = mtPackFor(QualityTier.STANDARD, url)

    fun asrPackFor(lang: Lang): ModelPack = asrPackFor(lang, QualityTier.STANDARD)

    /**
     * 按档位选识别模型（按 FLEURS 真人录音实测结果）：
     * - STANDARD：中/英/日 = SenseVoice，越南语 = Zipformer 30M，泰语 = Zipformer 泰语；
     * - HIGH：中 = SenseVoice，英 = Parakeet TDT 0.6B v2，日 = Parakeet 0.6B 日语，越南语、泰语同标准档。
     */
    fun asrPackFor(lang: Lang, tier: QualityTier): ModelPack = when (tier) {
        QualityTier.STANDARD -> when (lang) {
            Lang.ZH, Lang.EN, Lang.JA, Lang.KO -> ASR_SENSEVOICE
            Lang.VI -> ASR_VI
            Lang.TH -> ASR_TH
        }
        QualityTier.HIGH -> when (lang) {
            Lang.ZH -> ASR_SENSEVOICE
            Lang.EN -> ASR_EN_PARAKEET_06B
            Lang.JA -> ASR_JA_PARAKEET
            Lang.KO -> ASR_KO_QWEN3
            Lang.VI -> ASR_VI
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
     * - 中文：Matcha zh-en（未下载或加载失败时退回系统朗读）；
     * - 泰语：默认系统朗读；手机没有泰语语音时，若已下载可选的 [TTS_TH_MMS] 则用它（见 Speaker）。
     */
    fun ttsPackFor(lang: Lang): ModelPack? = when (lang) {
        Lang.EN, Lang.JA, Lang.VI, Lang.KO -> TTS_SUPERTONIC
        Lang.ZH -> TTS_ZH
        Lang.TH -> null
    }

    /**
     * 已下线的模型包目录（旧版本下载过），启动时清理掉以释放空间：
     * "tts-kokoro-zh" 是上一版中文 Kokoro 多语 v1.1 朗读模型（约 194 MB，实测太慢，已改回 Matcha "tts-zh"）；
     * "asr-vi" 是 2025-04-20 版越南语识别（已换成 30M 版 "asr-vi-30m"）；
     * "asr-en-parakeet-110m"、"asr-zh-firered" 实测不如 SenseVoice，已不再使用。
     */
    /** 仓库 Release 里的模型镜像（.github/workflows/mirror-mt-model.yml 上传）。主下载源连续失败时自动改用 */
    const val RELEASE_MIRROR_BASE = "https://github.com/injjngg-lab/offline-translator/releases/download/model-mirror/"
    /** 已镜像的文件名（GitHub Release 单文件上限 2GB，7B 模型放不下） */
    val RELEASE_MIRRORED_FILES = setOf("Hy-MT3-1.8B-Q4_K_M.gguf", "Hy-MT2-1.8B-Q4_K_M.gguf", "Hy-MT2-1.8B-Q6_K.gguf")

    /** 上一版 App 下载的翻译模型文件名（Hy-MT2）。目录里有它们说明是旧模型，启动时删掉整个目录让用户下载 Hy-MT3 */
    val OBSOLETE_MT_FILES = setOf("hy-mt2-1.8b.gguf", "hy-mt2-7b.gguf")

    val OBSOLETE_PACK_IDS = listOf("tts-kokoro-zh", "asr-vi", "asr-en-parakeet-110m", "asr-zh-firered")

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

    /** 某档位的全部模型包（不同档位的识别、翻译模型不同）；末尾的 [TTS_TH_MMS] 是可选下载 */
    fun allPacks(mtUrl: String, tier: QualityTier): List<ModelPack> =
        listOf(VAD) + allAsrPacks(tier) + listOf(mtPackFor(tier, mtUrl), TTS_SUPERTONIC, TTS_ZH, TTS_TH_MMS)
}
