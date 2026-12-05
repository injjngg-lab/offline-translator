package com.offlinetranslator.app.model

import com.offlinetranslator.app.core.Lang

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

    val TTS_ZH = ModelPack(
        "tts-zh", "朗读：中文（Matcha）", 130,
        listOf(
            gh("tts-models", "matcha-icefall-zh-en.tar.bz2", true),
            gh("vocoder-models", "vocos-16khz-univ.onnx", false),
        ),
    )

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

    fun asrPackFor(lang: Lang): ModelPack = when (lang) {
        Lang.ZH, Lang.EN, Lang.JA -> ASR_SENSEVOICE
        Lang.VI -> ASR_VI
        Lang.TH -> ASR_TH
    }

    /** 泰语没有可商用的离线朗读模型，返回 null 表示使用系统朗读 */
    fun ttsPackFor(lang: Lang): ModelPack? = when (lang) {
        Lang.ZH -> TTS_ZH
        Lang.EN, Lang.JA, Lang.VI -> TTS_SUPERTONIC
        Lang.TH -> null
    }

    fun packsFor(langs: Collection<Lang>, mtUrl: String): List<ModelPack> {
        val list = linkedSetOf(VAD)
        langs.forEach { list += asrPackFor(it) }
        list += mtPack(mtUrl)
        langs.forEach { l -> ttsPackFor(l)?.let { list += it } }
        return list.toList()
    }

    fun allPacks(mtUrl: String) =
        listOf(VAD, ASR_SENSEVOICE, ASR_VI, ASR_TH, mtPack(mtUrl), TTS_ZH, TTS_SUPERTONIC)
}
