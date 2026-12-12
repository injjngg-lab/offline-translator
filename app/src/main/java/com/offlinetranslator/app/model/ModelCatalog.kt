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

    fun asrPackFor(lang: Lang): ModelPack = when (lang) {
        Lang.ZH, Lang.EN, Lang.JA -> ASR_SENSEVOICE
        Lang.VI -> ASR_VI
        Lang.TH -> ASR_TH
    }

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

    fun packsFor(langs: Collection<Lang>, mtUrl: String): List<ModelPack> {
        val list = linkedSetOf(VAD)
        langs.forEach { list += asrPackFor(it) }
        list += mtPack(mtUrl)
        langs.forEach { l -> ttsPackFor(l)?.let { list += it } }
        return list.toList()
    }

    fun allPacks(mtUrl: String) =
        listOf(VAD, ASR_SENSEVOICE, ASR_VI, ASR_TH, mtPack(mtUrl), TTS_SUPERTONIC, TTS_KOKORO_ZH)
}
