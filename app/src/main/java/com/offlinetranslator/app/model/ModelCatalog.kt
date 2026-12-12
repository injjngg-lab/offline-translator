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

    /** 离线翻译模型，地址来自设置，可替换 */
    fun mtPack(url: String) = ModelPack(
        "mt", "离线翻译（腾讯混元 Hy-MT2-1.8B，4 位压缩）", 1130,
        listOf(RemoteFile(url, false, "translator.gguf")),
        note = "也可以在电脑上下载 GGUF 文件后，用“从手机导入”放进来",
    )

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
     * 返回 null 表示使用手机系统朗读：
     * - 中文：原先的 Matcha zh-en 训练数据疑似标贝数据集，不可商用，改用系统朗读；
     * - 泰语：没有可商用的离线朗读模型。
     */
    fun ttsPackFor(lang: Lang): ModelPack? = when (lang) {
        Lang.EN, Lang.JA, Lang.VI -> TTS_SUPERTONIC
        Lang.ZH, Lang.TH -> null
    }

    /** 已下线的模型包目录（旧版本下载过），启动时清理掉以释放空间 */
    val OBSOLETE_PACK_IDS = listOf("tts-zh")

    fun packsFor(langs: Collection<Lang>, mtUrl: String): List<ModelPack> =
        packsFor(langs, mtUrl, QualityTier.STANDARD)

    fun packsFor(langs: Collection<Lang>, mtUrl: String, tier: QualityTier): List<ModelPack> {
        val list = linkedSetOf(VAD)
        list += asrPacksFor(langs, tier)
        list += mtPack(mtUrl)
        langs.forEach { l -> ttsPackFor(l)?.let { list += it } }
        return list.toList()
    }

    fun allPacks(mtUrl: String) = allPacks(mtUrl, QualityTier.STANDARD)

    /** 某档位的全部模型包（不同档位的识别模型不同） */
    fun allPacks(mtUrl: String, tier: QualityTier): List<ModelPack> =
        listOf(VAD) + allAsrPacks(tier) + listOf(mtPack(mtUrl), TTS_SUPERTONIC)
}
