package com.offlinetranslator.app.model

import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.i18n.trKey
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier

/** 一个要下载的文件；archive=true 表示 .tar.bz2，下载后自动解压 */
data class RemoteFile(val url: String, val archive: Boolean, val fileName: String)

/** 一个“模型包”：一个功能需要的全部文件 */
data class ModelPack(
    val id: String,
    /** 中文名（查界面语言译文的键，R57）；显示用 [title] */
    val titleZh: String,
    val approxMb: Int,
    val files: List<RemoteFile>,
    val noteZh: String = "",
) {
    /** 按界面语言显示的名字 */
    val title: String get() = tr(titleZh)
    val note: String get() = if (noteZh.isEmpty()) "" else tr(noteZh)
}

object ModelCatalog {
    private const val GH = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

    private fun gh(tag: String, name: String, archive: Boolean) =
        RemoteFile("$GH/$tag/$name", archive, name)

    val VAD = ModelPack(
        "vad", trKey("说话检测（Silero VAD）"), 2,
        listOf(gh("asr-models", "silero_vad.onnx", false)),
    )

    val ASR_SENSEVOICE = ModelPack(
        "asr-sensevoice", trKey("语音识别：多语言（SenseVoice）"), 230,
        listOf(gh("asr-models", "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2", true)),
    )

    /**
     * 普通话标准档（D-035L，12-25）：小米 Zipformer 特大 CTC（pkufool/zipformer-xlarge，Apache-2.0）。自己从未压缩版按通道压成 int8，
     * 并把“不出字”减 1（吵的时候少漏字，tests/speech_e2e/ctc_pack.py）；同包带中文标点模型，见 [com.offlinetranslator.app.asr.ZhPunct]。
     * 整链路同批对比锁中文的 SenseVoice（字错误率 干净/外放/嘈杂）：真人 1000 句 9.7/29.0/40.1 → 7.5/27.1/39.6，
     * 带口音 70 句 10.4/27.1/31.4 → 6.3/21.6/30.1，合成 1399 句 5.1/20.2/28.5 → 3.2/18.9/27.7；译文没有变差的，实时率 0.055 → 0.037。
     * 已知两处不如它：几个人抢着喊时漏字更多，安静时偶尔多出一个字。
     * 边说边出草稿仍用 SenseVoice（[draftAsrPackFor]）；没下载时也由它顶上，所以不进必需清单（[asrExtrasFor]）。
     */
    val ASR_ZH_XM = ModelPack(
        "asr-zh-xiaomi", trKey("语音识别：普通话（小米 Zipformer）"), 382,
        listOf("ctc.int8.onnx", "tokens.txt", "punct.int8.onnx", "punct-vocab.txt")
            .map { RemoteFile("https://github.com/injjngg-lab/offline-translator/releases/download/asr-zh-xiaomi-b1/$it", false, it) },
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /**
     * 越南语（两档相同）：Zipformer 30M（2026-02-09）。FLEURS 越南语真人录音实测 WER 8.8%，
     * 优于 2025-04-20 旧版（10.9%）。包内 decoder 只有 decoder.onnx（非 int8），findOnnx 会回退。
     */
    val ASR_VI = ModelPack(
        "asr-vi-30m", trKey("语音识别：越南语（Zipformer 30M）"), 32,
        listOf(gh("asr-models", "sherpa-onnx-zipformer-vi-30M-int8-2026-02-09.tar.bz2", true)),
        noteZh = trKey("模型许可 CC-BY-NC-ND（禁止商用），仅供个人非商业使用"),
    )

    /**
     * 越南语补标点、补大写（D-001VN，12-28）：[ASR_VI] 出的字没有标点、全小写，翻译分不清问句和陈述句（日常对话 300 句逐句盲评：
     * 补上以后 49 句由错变对、6 句由对变错）。CunCAPU v1.3.0（约 10 MB，权重 CC BY-SA 4.0），见 [com.offlinetranslator.app.asr.ViPunct]。
     * 缺了不挡对话（只是没有标点），所以放在 [asrExtrasFor]，不进必需清单。
     */
    val PUNCT_VI = ModelPack(
        "punct-vi", trKey("标点：越南语（CunCAPU）"), 11,
        listOf(
            RemoteFile("https://huggingface.co/cun-research/CunCAPU/resolve/d3fec560170e45cfe664f763dff2c54002f9f80b/cun-capu.onnx", false, "cun-capu.onnx"),
            RemoteFile("https://huggingface.co/cun-research/CunCAPU/resolve/d3fec560170e45cfe664f763dff2c54002f9f80b/vocab.json", false, "vocab.json"),
        ),
    )

    /** 本仓库 release speech-e2e 里打包好的识别模型（tests/speech_e2e/hims_asr.py pack，CI 上传） */
    private fun e2e(name: String) =
        RemoteFile("https://github.com/injjngg-lab/offline-translator/releases/download/speech-e2e/$name", true, name)

    /**
     * 泰语（两档，2026-12-15 D-006L）：Chao Phraya ASR th-edge（FastConformer 110M CTC，int8）。同一批真人录音对比现用 Zipformer：
     * 识别结果翻成中文 COMET（FLEURS，干净/外放/嘈杂）83.4/80.1/70.8 vs 83.1/76.0/68.7；口语录音（LOTUSDIS 远场对话）
     * 字错误率 34.8/59.6/63.6 vs 37.4/63.1/67.4；实时率 0.016 vs 0.033（快一倍）。
     */
    val ASR_TH = ModelPack(
        "asr-th-chaophraya", trKey("语音识别：泰语（Chao Phraya）"), 148,
        listOf(e2e("asr-chaophraya-th.tar.bz2")),
        noteZh = trKey("模型许可 CC BY-NC-SA 4.0（禁止商用），仅供个人非商业使用"),
    )

    /**
     * 印地语（两档，2026-12-15 D-006L）：AI4Bharat IndicConformer 印地语 CTC（int8，只留印地语输出层）。
     * 识别结果翻成中文 COMET（FLEURS，干净/外放/嘈杂）79.3/73.2/58.7，现用 Omnilingual 300M 69.6/57.3/47.9、1B 74.8/65.3/54.6；
     * 真人 800 句词错误率 21.0%（Omni 300M 39%），实时率 0.061（Omni 300M 0.124），不再混出乌尔都文。
     */
    val ASR_HI = ModelPack(
        "asr-hi-indicconf", trKey("语音识别：印地语（IndicConformer）"), 102,
        listOf(e2e("asr-indicconf-hi.tar.bz2")),
        noteZh = trKey("模型许可 MIT"),
    )

    /**
     * 马来语（两档，D-001HM 12-29）：Scicom Tiny Malaysian STT（Zipformer 转写器 42M，int8，Apache-2.0；马来西亚口语、电话音、夹英语都训过，
     * 自带大小写和标点）。固定在上游的一个提交、转存成一个包（.github/workflows/mirror-ms-asr.yml）。
     * 实测数字见 test-records/hi-ms-d001hm/；原来两档用的 Omnilingual 300M / 1B 日常对话错得多（见同一份记录）。
     */
    val ASR_MS = ModelPack(
        "asr-ms-scicom", trKey("语音识别：马来语（Scicom Tiny）"), 48,
        listOf(e2e("asr-ms-scicom.tar.bz2")),
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /** 兼容旧引用：越南语 30M 现在就是 [ASR_VI] */
    val ASR_VI_30M = ASR_VI

    /**
     * 老挝语（两档）：泰语 Zipformer 直接识别老挝语（输出泰文）。2026-12-15 起泰语本身改用 [ASR_TH]（Chao Phraya）；
     * 包 id 沿用 "asr-th"，已下载的用户不用重下。
     */
    val ASR_TH_ZIP = ModelPack(
        "asr-th", trKey("语音识别：老挝语（泰语 Zipformer）"), 160,
        listOf(gh("asr-models", "sherpa-onnx-zipformer-thai-2024-06-20.tar.bz2", true)),
        noteZh = trKey("下载包较大（含未压缩版本），解压后会自动删掉用不到的文件"),
    )

    // ---------- 高质量档 / 按语种专用的识别模型 ----------
    // 以下压缩包里只有 int8 模型（外加 tokens.txt、README、test_wavs），解压后 ModelManager 会删掉 test_wavs。
    // FLEURS 真人录音实测：Parakeet 110M 英语、FireRedASR2-CTC 中文都不如 SenseVoice，已不再使用。

    /** 英语高质量档：NeMo Parakeet TDT 0.6B v2（transducer：encoder / decoder / joiner） */
    val ASR_EN_PARAKEET_06B = ModelPack(
        "asr-en-parakeet-0.6b", trKey("语音识别：英语 · 高质量（NVIDIA Parakeet TDT 0.6B v2）"), 631,
        listOf(gh("asr-models", "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2", true)),
        noteZh = trKey("模型许可 CC-BY-4.0"),
    )

    /**
     * 英语标准档（2026-12-18 D-010L）：VoxNexus-ASR-en-24M（Zipformer 转写器 int8，约 22 MB，HF 门控，已转存到 model-mirror）。
     * 整链路同一批录音对比 SenseVoice（speech-e2e d010l-vnx-en vs d008l-gate）：真人 干净/外放/嘈杂 错误率 16.6/31.0/42.1 →
     * 15.3/31.4/43.2%，合成台词 12.9/27.8/39.6 → 10.5/22.7/36.0%；识别后翻中文 COMET +0.1/+1.1/+0.1，关键信息 +1.6/+8.7/+4.0 点；
     * 扣掉云端机器差异约快 2.5 倍（实时率 0.018 vs 0.045）。中文和自动判断语种照旧用 SenseVoice（反正要下载），它也是没下好时的兜底。
     */
    val ASR_EN_VNX = ModelPack(
        "asr-en-voxnexus", trKey("语音识别：英语（VoxNexus 24M）"), 22,
        listOf(RemoteFile(RELEASE_MIRROR_BASE + "voxnexus-asr-en-24m.tar.bz2", true, "voxnexus-asr-en-24m.tar.bz2")),
        noteZh = trKey("模型许可见 VoxNexus 的 HF 模型卡（门控下载，已同意条款），仅记录"),
    )

    /**
     * 英语抗噪模型（D-002E，12-21）：NVIDIA Parakeet Unified 英语 0.6B（int8，非流式用法；transducer：encoder / decoder / joiner）。
     * 标准档自动模式很吵时（信噪比 < [EN_FAST_MIN_SNR_DB]）用它代替 SenseVoice，高质量档英语也用它代替 Parakeet TDT 0.6B v2：
     * 真人 1000 句 安静/外放/嘈杂 16.1/27.8/41.2%（SenseVoice 20.3/35.7/46.8，VoxNexus 束宽 4 17.5/33.3/44.8，v2 17.0/30.9/44.0），
     * 云端实时率 0.055（SenseVoice 0.036）。体积和 v2 一样（631 MB），两档共用一份。原仓库 HF csukuangfj2，转存到 model-mirror。
     */
    val ASR_EN_UNIFIED = ModelPack(
        "asr-en-parakeet-unified", trKey("语音识别：英语 · 抗噪（NVIDIA Parakeet Unified 0.6B）"), 632,
        listOf(RemoteFile(RELEASE_MIRROR_BASE + "sherpa-onnx-nemo-parakeet-unified-en-0.6b-int8.tar.bz2", true,
            "sherpa-onnx-nemo-parakeet-unified-en-0.6b-int8.tar.bz2")),
        noteZh = trKey("模型许可 CC-BY-4.0"),
    )

    /**
     * 日语（两档）：NeMo HAAS 日语 v1.0（transducer：encoder / decoder / joiner，int8）。
     * 2026-12-14 日语专项实测（字错误率）：连续对话整段 5.3%（Parakeet 日语 16.0%，整句漏掉；SenseVoice 7.3%），
     * ReazonSpeech 真人 6.5%（Parakeet 11.6%，SenseVoice 27.0%），动画对白 16.8–24.8%（另两个 32–36%），
     * CI 实时率约 0.11。需要 sherpa-onnx 2.x（1.13.7 加载报 vocab_size 不符）。
     * 替换了之前高质量档的 Parakeet TDT-CTC 0.6B 日语（"asr-ja-parakeet"，已进清理名单）。
     */
    val ASR_JA_HAAS = ModelPack(
        "asr-ja-haas", trKey("语音识别：日语（NeMo HAAS 日语）"), 541,
        listOf(gh("asr-models", "sherpa-onnx-nemo-haas-ja-v1.0-int8.tar.bz2", true)),
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /**
     * 旁听“区分说话人”（D-016S）：3D-Speaker CAM++ 中英 advanced 声纹模型（28 MB，Apache-2.0）。
     * 1945 句真人对话逐句分人（上限 3 人）分错 6.3%，每句约 29 ms；ERes2NetV2（71 MB）准约 1–2 点但慢 6 倍。
     * 不进必需清单（[packsFor]，缺它照样能对话）；旁听和耳机同传默认开着“区分说话人”，所以跟着默认模型一起下（[defaultExtrasFor]，R97）。
     */
    val SPEAKER = ModelPack(
        "speaker-campplus", trKey("区分说话人（3D-Speaker CAM++ 声纹）"), 28,
        listOf(gh("speaker-recongition-models", "3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx", false)),
        noteZh = trKey("旁听模式“区分说话人”用；模型许可 Apache-2.0"),
    )

    /**
     * 中文停顿处“说完没有”（D-001D 12-27，[com.offlinetranslator.app.cut.TurnSense]）：TurnSense 1.0 int8（brgroup/TurnSense）。
     * 只让断句更快更准，缺了照旧看文字判断，所以不进必需清单，说中文的跟着默认模型一起下（[defaultExtrasFor]）。
     * 许可：模型页写 Apache-2.0“另有限制”，但没有给出限制全文，只记录。
     */
    val TURN_ZH = ModelPack(
        "turn-zh", trKey("中文断句（TurnSense，听语气判断说完没有）"), 50,
        listOf(RemoteFile("https://github.com/injjngg-lab/offline-translator/releases/download/turn-zh-1/turnsense-v1.int8.onnx", false, "turnsense-v1.int8.onnx")),
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /**
     * 日语（两档，D-013L 12-21）：HAAS 日语 v1.5（third-intelligence/Haas-ja-v1.5，629M，FastConformer + TDT；
     * 第三方 sakurasui 转成 sherpa int8，转存 model-mirror）。真人日常口语同集（hims run 50854088788）比 v1.0：
     * 日常 21.4→20.2%、安静 19.4→18.3%、外放 31.8→25.5%、嘈杂 43.9→37.1%，实时率 0.084→0.040（快一倍）。
     * 特征是 128 维梅尔（[NEMO_FEAT128]），加载时要设 featureDim。
     */
    val ASR_JA_HAAS15 = ModelPack(
        "asr-ja-haas15", trKey("语音识别：日语（HAAS 日语 v1.5）"), 870,
        listOf(RemoteFile(RELEASE_MIRROR_BASE + "sherpa-onnx-nemo-haas-ja-v1.5-int8.tar.bz2", true,
            "sherpa-onnx-nemo-haas-ja-v1.5-int8.tar.bz2")),
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /** 用 128 维梅尔特征的识别包（sherpa 默认 80） */
    val NEMO_FEAT128 = setOf("asr-ja-haas15")

    /**
     * D-001R 俄语快速档：Sber GigaAM v4 CTC 带标点（MIT，2026-11，约 250 MB）。onnx-asr 版由 tests/bench/gigaam4_to_sherpa.py
     * 改成 sherpa 格式（只留带标点那路输出、补 is_giga_am 元数据），放在 release speech-e2e。
     * 真人 500 句（FLEURS、Common Voice、Golos 众包/远讲、电话）安静/外放/嘈杂 7.2/21.6/34.6%，实时率 0.026（13 个候选里最快、
     * 也最准的快模型；Vosk 10.6/31.2/49.9%，T-one 12.6/53.4/70.2%）。纯噪声爱出单个字母，见 SpeechRecognizer.ruNoiseOnly。
     */
    val ASR_RU = ModelPack(
        "asr-ru-gigaam4", trKey("语音识别：俄语（GigaAM v4）"), 250,
        listOf(e2e("asr-ru-gigaam4.tar.bz2")),
        noteZh = trKey("模型许可 MIT"),
    )

    /**
     * D-001R 俄语高质量档：GigaAM 多语 v2 RNN-T（MIT，约 800 MB），固定俄语（编码器的语言向量写成常量），解码器包一层成 sherpa 格式。
     * 真人 500 句 6.2/18.6/32.1%，实时率 0.137（比快速档慢约 5 倍）；特征 64 维（[NEMO_FEAT64]）。
     */
    val ASR_RU_HQ = ModelPack(
        "asr-ru-gigaml2", trKey("语音识别：俄语 · 高质量档（GigaAM 多语 v2）"), 800,
        listOf(e2e("asr-ru-gigaml2.tar.bz2")),
        noteZh = trKey("模型许可 MIT"),
    )

    /** 用 64 维梅尔特征的 NeMo 转写器包（GigaAM；CTC 版原生库按 is_giga_am 元数据自己设） */
    val NEMO_FEAT64 = setOf("asr-ru-gigaml2")

    /**
     * 西班牙语、葡萄牙语、法语、德语共用（12-29 四种语言先走通）：NVIDIA Parakeet TDT 0.6B v3（欧洲 25 种语言，int8，
     * transducer：encoder / decoder / joiner，自带标点和大小写，自己判断是哪种语言，不用传语种）。sherpa-onnx 官方现成包。
     * 官方 FLEURS 词错：西 3.45、葡 4.76、法 5.15、德 5.04。哪种语言有明显更好的专用模型，就在 [asrPackFor] 里单独换。
     */
    val ASR_PARAKEET_V3 = ModelPack(
        "asr-parakeet-v3", trKey("语音识别：多语言（NVIDIA Parakeet TDT 0.6B v3）"), 640,
        listOf(gh("asr-models", "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2", true)),
        noteZh = trKey("模型许可 CC-BY-4.0"),
    )

    /**
     * 西班牙语边说边出草稿、按意思切段用的快模型（D-001SP）：NVIDIA FastConformer 西语 transducer（115M，int8，sherpa 官方包，
     * 不带标点）。真人录音日常口语 14.6%（Parakeet v3 18.7%、Cohere 2.0 Nano 9.9%），本机实时率 0.035，比 Parakeet v3 快约 5 倍，
     * 能给每个词的时刻。正式识别用 Nano（见 lang/es/EsModule）。
     */
    val ASR_ES_FASTCONF = ModelPack(
        "asr-es-fastconf", trKey("语音识别：西班牙语 · 快速草稿（NVIDIA FastConformer）"), 136,
        listOf(gh("asr-models", "sherpa-onnx-nemo-fast-conformer-transducer-es-1424-int8.tar.bz2", true)),
        noteZh = trKey("模型许可 CC-BY-4.0"),
    )

    /**
     * 菲律宾语（两档相同，D-001IT 12-29）：NCSpeech FastConformer 混合大号（115M，转写器支：encoder / decoder / joiner，
     * 第三方转成 sherpa-onnx；本仓库 mirror-idtl-models.yml 只把编码器量化成 int8 后转存，三份都量化会坏）。
     * 输出全小写、不带标点。选型数字见 tests/lang/tl/README.md。
     */
    val ASR_TL_FC = ModelPack(
        "asr-tl-fastconf", trKey("语音识别：菲律宾语（FastConformer 菲律宾语）"), 185,
        listOf(mirror("asr-fastconf-tl.tar.bz2")),
        noteZh = trKey("模型许可 CC-BY-4.0"),
    )

    /**
     * 12-30 第一拨扩充语言的专用识别模型（各自只给一种语言用；意大利语用共用的 [ASR_PARAKEET_V3]，不另起）。
     * 云端快测（每语料 40 句，干净）和来源见 tests/lang/wave1/README.md；转存工作流 .github/workflows/mirror-wave1-models.yml。
     * - 土耳其语：ufakzeka-kulak TDT（31.6M，int8，作者给的 sherpa 包），总词错 10.2%、实时率 0.03（Omnilingual 300M 28.7%）。
     */
    val ASR_TR_KULAK = ModelPack(
        "asr-tr-kulak", trKey("语音识别：土耳其语（ufakzeka-kulak）"), 34,
        listOf(mirror("asr-tr-kulak.tar.bz2")),
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /** 波斯语：Shenava-Koochik v1.5（114M FastConformer 的 CTC 支，NeMo 导出 int8），26.4%、实时率 0.025（Omnilingual 300M 33.2%） */
    val ASR_FA_KOOCHIK = ModelPack(
        "asr-fa-koochik", trKey("语音识别：波斯语（Shenava-Koochik）"), 94,
        listOf(mirror("asr-fa-koochik.tar.bz2")),
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /** 孟加拉语：AI4Bharat IndicConformer 单语 large CTC（约 120M，int8），23.7%（Omnilingual 300M 42.4%） */
    val ASR_BN_IC = ModelPack(
        "asr-bn-indicconf", trKey("语音识别：孟加拉语（IndicConformer）"), 94,
        listOf(mirror("asr-bn-ic120.tar.bz2")),
        noteZh = trKey("模型许可 MIT"),
    )

    /** 乌尔都语：同上乌尔都语单语版，21.6%（Omnilingual 300M 38.2%）。和印地语 [ASR_HI] 是两份不同的模型 */
    val ASR_UR_IC = ModelPack(
        "asr-ur-indicconf", trKey("语音识别：乌尔都语（IndicConformer）"), 94,
        listOf(mirror("asr-ur-ic120.tar.bz2")),
        noteZh = trKey("模型许可 MIT"),
    )

    /**
     * 嘈杂开关打开时孟加拉语、乌尔都语识别前的轻度降噪（D-001DN，12-31）：sherpa-onnx 自带的 DPDFNet-2 16 kHz（约 10 MB），
     * 只在语言模块声明了 noisyDenoise 的语言、开关打开时下载和使用（见 asr/NoisyDenoise）。模型出自 Ceva DPDFNet（许可只记录）。
     */
    val DENOISE_DPDF = ModelPack(
        "denoise-dpdfnet2", trKey("降噪模型（DPDFNet）"), 10,
        listOf(gh("speech-enhancement-models", "dpdfnet2.onnx", false)),
    )

    /** 识别模型的加载方式（对应 sherpa-onnx OfflineModelConfig 里不同的子配置） */
    /**
     * Qwen3-ASR 0.6B（int8）。原先给韩语高质量档（12-15 改回 SenseVoice），D-011L 起给普通话高质量档：
     * 整链路 d011l-zh-noisy（真人日常录音，干净/外放/嘈杂）按字错误率 8.3/22.8/36.3%（SenseVoice 9.8/24.8/38.0%），
     * 每种条件都更准但慢约 6.5 倍 → 录音安静（≥ [ZH_HIGH_QUIET_SNR_DB]）时换快模型：小米 [ASR_ZH_XM]，没下载用 SenseVoice，见 SpeechRecognizer.routed。
     * id 沿用旧名，已下载的不用重下。不加热词（加了普通句子错误率暴涨）。
     */
    val ASR_KO_QWEN3 = ModelPack(
        "asr-ko-qwen3", trKey("语音识别：普通话 · 高质量（Qwen3-ASR 0.6B）"), 950,
        listOf(gh("asr-models", "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25.tar.bz2", true)),
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /**
     * 已下线（2026-12-15）：韩语改用 SenseVoice，见 [asrPackFor]。留着定义只为认出旧版下载的包并清理。
     * 原说明：Moonshine v2 tiny 韩语（量化版，encoder_model.ort + decoder_model_merged.ort，约 49 MB）。
     * 日韩泰越专项实测（tests/asian4，按 App 方式切段）：整段快节奏对话字错误率 6.9%（SenseVoice 21.8%——一口气说 25 秒时
     * 会整句漏掉，Qwen3-ASR 8.6%，Whisper turbo 4.7% 但慢 10 倍），FLEURS 真人 7.8%、Zeroth 真人 6.4%；
     * 实时率 0.024（CI 4 核，比 SenseVoice 还快）。sherpa-onnx 1.13.7 的 moonshine（mergedDecoder）可加载。
     * SenseVoice 仍负责自动模式判断是不是韩语。
     */
    val ASR_KO_MOONSHINE = ModelPack(
        "asr-ko-moonshine", trKey("语音识别：韩语（Moonshine tiny 韩语）"), 49,
        listOf(gh("asr-models", "sherpa-onnx-moonshine-tiny-ko-quantized-2026-02-27.tar.bz2", true)),
        noteZh = trKey("模型许可 Moonshine Community License（非英语模型，商用需另行授权）"),
    )

    // ---------- 老挝语 / 印地语 / 马来语（2026-12-13 新增，FLEURS 真人录音各 30 句实测，见 tests/bench/newlang_asr.py） ----------

    /**
     * 阿拉伯语标准档在用（印地语 D-006L、马来语 D-001HM 起换成各自的专用模型）：Meta Omnilingual ASR 300M（CTC，int8）。印地语词错误率 29.8%（按字 12.7%）、
     * 马来语 29.6%（按字 7.1%），实时率 0.12（CI 4 线程）。输出全小写、不带标点。
     */
    val ASR_OMNI_300M = ModelPack(
        "asr-omni-300m", trKey("语音识别：多语言（Meta Omnilingual 300M）"), 292,
        listOf(gh("asr-models", "sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05.tar.bz2", true)),
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /**
     * 阿拉伯语高质量档在用（印地语、马来语已换专用模型）：Omnilingual ASR 1B（int8）。印地语 18.0%（按字 7.8%）、马来语 17.6%（按字 4.0%），
     * 实时率 0.32。比 Qwen3-ASR（印地 23.3%、马来 29.9%，慢一倍）和 Whisper turbo（印地 65%）都好。
     */
    val ASR_OMNI_1B = ModelPack(
        "asr-omni-1b", trKey("语音识别：多语言 · 高质量（Meta Omnilingual 1B）"), 787,
        listOf(gh("asr-models", "sherpa-onnx-omnilingual-asr-1600-languages-1B-ctc-v2-int8-2026-02-05.tar.bz2", true)),
        noteZh = trKey("模型许可 Apache-2.0"),
    )

    /**
     * 阿拉伯语（两档相同，D-001A 12-20）：Cohere Transcribe 2.0（2B，Apache-2.0），社区转成 sherpa-onnx 2.0.4 能跑的
     * Cohere v1 接口 int8（sakurasui/cohere-transcribe-2.0-sherpa-onnx-int8，权重在外置 .onnx.data 里，文件名必须原样）。
     * sherpa 解码每秒最多出 6 个词元会截掉阿拉伯语后半句，App 用 [com.offlinetranslator.app.asr.CohereCap] 补底噪重解。
     * 真人录音实测（arabic-bench，每集 60 句，CI 4 线程，都加截断重解）：方言对白（Casablanca 埃及/约旦/巴勒斯坦/阿联酋/摩洛哥
     * + SADA 沙特）按词错误率 **39.4%**、标准语朗读 FLEURS **4.4%**、实时率 0.43；对照 Cohere Transcribe Arabic（原先用的）
     * 41.0% / 5.9% / 0.65、Sirocco-ASR-v1 自己转的 int8 42.0% / 6.7% / 1.03、Cohere 2.0 Nano 44.4% / 6.3% / 0.28。
     * 没加重解时各家都被截（Cohere Arabic 51.1%），第一批选型数字作废。换了包 id（asr-ar-cohere2），免得和旧包的
     * encoder.int8.onnx 混在一个目录（findOnnx 先找 .int8.onnx）。
     */
    private const val HF_COHERE2 = "https://huggingface.co/sakurasui/cohere-transcribe-2.0-sherpa-onnx-int8/resolve/main/"
    val ASR_AR_COHERE = ModelPack(
        "asr-ar-cohere2", trKey("语音识别：多语言 · 吵时和高质量档（Cohere Transcribe 2.0）"), 2150,
        listOf("encoder.onnx", "encoder.onnx.data", "decoder.onnx", "decoder.onnx.data", "tokens.txt")
            .map { RemoteFile(HF_COHERE2 + it, false, it) },
        noteZh = trKey("模型许可 Apache-2.0（CohereLabs/cohere-transcribe-2.0，sherpa 格式由 sakurasui 转换）"),
    )

    /**
     * D-003E 英语：同一份 Cohere Transcribe 2.0（不重复下载，识别时按语言传 language="en"）。
     * 整链路 d002e-cohere（11313 句，每段 VoxNexus 和 Cohere 都识别）真人 干净/外放/嘈杂：
     * 全用 Cohere 10.6/17.1/27.1%，30 dB 以上用 VoxNexus 其余 Cohere 13.6/17.7/27.3%（原 Unified 14.3/23.9/36.9%），
     * 整句漏 外放 6.0→0.5%、嘈杂 12.7→2.3%。hims 1000 句实时率 0.219 vs Unified 0.168（慢约 3 成）。
     * 标准档吵时、高质量档都用它；没下载时退回 Unified / SenseVoice（[noisyEnPack]）。
     */
    val ASR_EN_COHERE: ModelPack get() = ASR_AR_COHERE

    /**
     * D-014L 韩语 / 越南语：同一份 Cohere 2.0（language 按语言传）。hims 真人同子集（run 50931485330 / 50857303134）干净/外放/嘈杂：
     * 韩语 SenseVoice 8.9/21.3/34.3% → Cohere 5.5/10.8/23.4%（实时率 0.034 → 0.23）；
     * 越南语 Zipformer 10.3/21.4/34.8% → Cohere 10.8/13.1/26.0%。但 2B 包在手机上会崩（见下），没接。
     */
    // 12-22 英语线 arm64 复现：sakurasui 2B 包一加载就崩（ORT 1.28.2 MatMulNBits 4 位预打包），Nano 包不崩
    // → 韩语只用 Nano，越南语暂不换（Nano 越南语外放/嘈杂只好 1–3 点）。
    /**
     * D-016L 韩语高质量档：大号 Cohere 2.0（和英语 / 阿拉伯语同一份文件，language="ko"）。识别库换 onnxruntime 1.32 后
     * arm64 用韩语录音加载 + 识别通过（工作流 cohere-arm-kovi.yml）。整链路 d014l-kovi 同批（高质量档 2B 对 Nano）：
     * 真人 干净/外放/嘈杂 6.2/11.7/22.8%（Nano 7.0/15.7/29.9%），亲密台词从录音进入 28/20/20（Nano 21/19/12，共 29），普通句进成人 0；
     * 实时率 0.18（Nano 0.06）。用户 12-23 问清“慢三倍是多慢”后定：**吵的时候才用大号**，平时用 Nano（[noisyAsrPackFor]，门槛 [KO_FAST_MIN_SNR_DB]）。
     * 2B 没下载或在这台手机加载崩过（[cohere2bBroken]）时一直用 Nano。标准档不变。
     */
    val ASR_KO_COHERE: ModelPack get() = ASR_AR_COHERE

    /**
     * D-014L 韩语标准档吵时：Cohere Transcribe 2.0 Nano（450M int8，Sporer 转的 sherpa v1 接口包，文件名同大模型）。
     * hims 真人韩语 6.7/16.3/30.4%（SenseVoice 8.9/21.3/34.3%），实时率 0.06（SenseVoice 0.034）；安静时仍用 SenseVoice（[KO_FAST_MIN_SNR_DB]）。
     */
    private const val HF_COHERE2_NANO = "https://huggingface.co/Sporer/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/"
    val ASR_KO_COHERE_NANO = ModelPack(
        "asr-cohere2-nano", trKey("语音识别：多语言 · 抗噪（Cohere Transcribe 2.0 Nano）"), 520,
        listOf("encoder.onnx", "encoder.onnx.data", "decoder.onnx", "decoder.onnx.data", "tokens.txt")
            .map { RemoteFile(HF_COHERE2_NANO + it, false, it) },
        noteZh = trKey("模型许可 Apache-2.0（CohereLabs/cohere-transcribe-2.0-nano，sherpa 格式由 Sporer 转换）"),
    )

    /** D-014L：韩语标准档估出信噪比不低于它用 SenseVoice（快），更吵或估不出用 [ASR_KO_COHERE_NANO]；和 app_chain.KO_FAST_MIN_SNR_DB 一致 */
    // 用户 12-23“吵的判定条件高一点”（只有明显吵才算，一般背景声不算）：30 → 25。同批真人录音离线扫（错误率 安静/外放/嘈杂，括号 = 换到慢模型的句子比例）：
    // 韩语标准档 30 dB 8.3/16.8/29.6（13/97/97%）→ 25 dB 8.6/17.1/29.7（5/91/91%）；高质量档 7.2/11.8/22.9 → 7.4/12.2/23.1；
    // 越南语高质量档安静时换到大号的句子 43% → 31%，外放 11.6 → 12.1。再严到 20 dB 外放要多错 2 个点以上，没取。
    const val KO_FAST_MIN_SNR_DB = 25.0


    /**
     * D-014L：这种语言这一档在吵时改用的识别模型（主模型 [primary] 是快模型时），没有就 null。
     * 韩语标准档 SenseVoice → Nano。英语另有 [noisyEnPack]。
     */
    fun noisyAsrPackFor(lang: Lang, tier: QualityTier, primary: ModelPack): ModelPack? = when {
        lang == Lang.KO && tier == QualityTier.STANDARD && primary.id == ASR_SENSEVOICE.id -> ASR_KO_COHERE_NANO
        // D-016L：韩语高质量档平时 Nano，吵时大号 Cohere（大号在这台手机加载崩过就不换）
        lang == Lang.KO && tier == QualityTier.HIGH && (primary.id == ASR_KO_COHERE_NANO.id || primary.id == ASR_KO_TINY.id) && en2b() -> ASR_KO_COHERE
        // D-016L：越南语高质量档安静时 Zipformer（安静时它更准），吵时大号 Cohere（language="vi"）。整链路 d016l-vi-2b（门槛 30 dB 时的数；用户要求判定更严后取 25）：
        // 真人 干净/外放/嘈杂 10.1/21.2/34.7% → 9.1/13.3/26.6%；COMET 79.3/70.6/63.3 → 80.2/76.8/69.1。标准档不换（快速档不许慢三倍）
        lang == Lang.VI && tier == QualityTier.HIGH && primary.id == ASR_VI.id && en2b() -> ASR_KO_COHERE
        // D-016L：老挝语不够安静的那一路（安静时先走 [quietAsrPackFor]）从泰语 Zipformer 换成老挝 FastConformer，门槛见 [fastMinSnrDb]
        lang == Lang.LO && primary.id == ASR_LO.id -> ASR_LO_FC
        else -> null
    }

    /** [noisyAsrPackFor] 的门槛（dB）。老挝语是正无穷：安静的段已经先交给 [ASR_LO_QUIET]，剩下的都用 [ASR_LO_FC] */
    fun fastMinSnrDb(lang: Lang): Double = if (lang == Lang.LO) Double.POSITIVE_INFINITY else KO_FAST_MIN_SNR_DB

    /**
     * D-004E 英语吵时 / 高质量档的兜底：和韩语同一份 Nano（[ASR_KO_COHERE_NANO]，language 按语言传，不重复下载）。
     * 英语平时用 2B（[ASR_EN_COHERE]）；2B 在这台手机加载崩过（[cohere2bBroken]）或没下载时用它。
     * hims 真人 1000 句 安静/外放/嘈杂 14.9/25.6/38.3%（Unified 15.8/27.5/41.2%）；整链路 d004e-nano ≥30 dB 切 14.7/25.6/36.3。
     */
    val ASR_EN_COHERE_NANO: ModelPack get() = ASR_KO_COHERE_NANO

    /**
     * 老挝语（两档相同）：直接用泰语 Zipformer（[ASR_TH_ZIP]），输出泰文。按“识别后翻译出来对不对”实测（FLEURS 老挝语 20 句，
     * Hy-MT3-1.8B 翻成中/英 COMET）：泰语 Zipformer 66.1/71.3，远好于 Dolphin small 60.5/60.5、Omnilingual 1B 59.0/60.1、
     * Whisper small 47.7/49.4（正确原文上限 80.8/83.2）。泰文换写成老挝文反而变差（51.5/57.6），所以保留泰文。
     * 老挝文和泰文相近，老挝人一般能读泰文。
     */
    val ASR_LO = ASR_TH_ZIP

    /**
     * 老挝语安静时用的识别模型（两档，D-007L）：Omni 300M 老挝微调（Phonepadith/omniASR_CTC_300M_v2_Laos，int8，输出老挝文）。
     * 干净录音准很多（真人 CER 8.8% vs 泰语 Zipformer 28.9%，能从录音进入成人语境），但怕噪声、慢约 4 倍，
     * 所以只在估出这段录音安静（[QUIET_SNR_DB] 以上，见 AudioSnr）时用，嘈杂/外放仍用 [ASR_LO]（D-012L 门槛 30→22 dB）。
     * 实测（FLEURS 老挝 100 句，识别后翻中文 COMET 干净/外放/嘈杂）：71.3/62.5/54.6 → 75.6/62.4/54.1。没下载时只用 [ASR_LO]。
     */
    val ASR_LO_QUIET = ModelPack(
        "asr-lo-omni300", trKey("语音识别：老挝语安静时用（Omni 300M 老挝微调）"), 292,
        listOf(e2e("asr-omni300-laoft.tar.bz2")),
        noteZh = trKey("模型许可 AIDCTECH（作者自定），仅记录"),
    )

    /**
     * 老挝语吵时 / 外放时用的识别模型（两档，D-016L）：FastConformer 老挝语（LuoYiSULIXAY/fastconformer-streaming-lao，114M，
     * 转写器支，NeMo 导出 int8，输出老挝文），代替原来这一路的泰语 Zipformer（[ASR_LO]）。
     * 用户 12-23：“安静的时候还是保留现在的模型，嘈杂的时候可以换成新的，但是也要测试一下”。
     * 整链路 d016l-lo-fc 对 d012l-lo-22db（同批 1542 句，真人 880 句 安静/外放/嘈杂 字错误率）：13.9/36.8/48.3% → 8.8/22.5/39.7%；
     * 识别后翻中文 COMET（945/945/662 句）68.3/56.4/48.0 → 68.3/58.5/50.3；从录音进入成人语境 169/17/12 → 161/51/33（共 221 段），
     * 普通句进成人 0、外溢 0。安静（≥ [QUIET_SNR_DB]）仍用 [ASR_LO_QUIET]。同机实时率 0.03（泰语 Zipformer 同量级）。
     * arm64 加载识别已验（三份 onnx 都没有 MatMulNBits）。没下载时照旧用 [ASR_LO]。
     */
    val ASR_LO_FC = ModelPack(
        "asr-lo-fastconf", trKey("语音识别：老挝语吵时用（FastConformer 老挝语）"), 102,
        listOf(e2e("asr-fastconf-lao.tar.bz2")),
        noteZh = trKey("模型许可见作者页面（LuoYiSULIXAY/fastconformer-streaming-lao），仅记录"),
    )

    /** 本仓库 release model-mirror 里转存的识别模型 */
    private fun mirror(name: String) = RemoteFile(RELEASE_MIRROR_BASE + name, true, name)

    /**
     * D-001Y 韩语识别：TinyASR（github.com/dkaraush/tinyasr，不走 onnxruntime，见 asr/TinyBridge）。快速档一直用它；
     * 高质量档平时用它、吵时大号 Cohere（[noisyAsrPackFor]）。数字见 docs/acceptance/delivery-log.md D-001Y。
     * 没下载或用不了（[tinyBroken]）时退回 [beforeTiny]。
     */
    val ASR_KO_TINY = ModelPack(
        "asr-ko-tiny", trKey("语音识别：韩语（TinyASR）"), 40,
        listOf(mirror("asr-tiny-ko.tar.bz2")),
        noteZh = trKey("许可 GPL-3.0（dkaraush/tinyasr）"),
    )

    /** D-001Y 老挝语识别（两档、安静吵闹都用）：TinyASR 泰语/老挝语模型，输出老挝文。代替原来按噪声切换的三个模型 */
    val ASR_LO_TINY = ModelPack(
        "asr-lo-tiny", trKey("语音识别：老挝语（TinyASR）"), 39,
        listOf(mirror("asr-tiny-thlo.tar.bz2")),
        noteZh = trKey("许可 GPL-3.0（dkaraush/tinyasr）"),
    )

    /**
     * D-001T 老挝语“没出字时再听一遍”用的识别模型（用户 12-27 选“加上，默认开”）：Phonepadith 老挝语 FastConformer 转写器
     * （stt_laos_fastconformer_transducer_large，114M，NeMo 导出 int8，和 [ASR_LO_FC] 同一种结构）。只在 [ASR_LO_TINY]
     * 整段不出字时用（见 asr/TinyText.loNeedsRescue），平时不跑。默认在后台补下（[asrExtrasFor]），没下载就和原来一样。
     */
    val ASR_LO_RESCUE = ModelPack(
        "asr-lo-phon", trKey("语音识别：老挝语没听出字时再听一遍用"), 110,
        listOf(e2e("asr-phon-fc-lao.tar.bz2")),
        noteZh = trKey("模型许可见作者页面（Phonepadith/stt_laos_fastconformer_transducer_large），仅记录"),
    )

    /** TinyASR 在这台手机上用不了（库加载不了、模型读不出来，或上次加载时崩过）：韩语、老挝语退回原来的模型 */
    @Volatile var tinyBroken = false

    /** 换成 TinyASR 之前这种语言用的主模型：TinyASR 还没下载时接着用；没换过的语言返回 null */
    fun beforeTiny(lang: Lang, tier: QualityTier): ModelPack? = when (lang) {
        Lang.KO -> if (tier == QualityTier.HIGH) ASR_KO_COHERE_NANO else ASR_SENSEVOICE
        Lang.LO -> ASR_LO
        else -> null
    }

    /**
     * 这种语言现在真能用的主模型：TinyASR 没下载就用原来的（[beforeTiny]）；老挝语退回时，下载过老挝 FastConformer 就用它，
     * 不用出泰文的泰语 Zipformer（草稿、文件翻译都从这里选，不会先蹦一串泰文）。都没下载时返回该下载的那个。
     */
    fun usableAsrPackFor(lang: Lang, tier: QualityTier, installed: (ModelPack) -> Boolean): ModelPack {
        val now = asrPackFor(lang, tier)
        if (now.id == ASR_KO_TINY.id || now.id == ASR_LO_TINY.id) {
            if (installed(now)) return now
        } else if (lang != Lang.LO) return now
        if (lang == Lang.LO && installed(ASR_LO_FC)) return ASR_LO_FC
        return beforeTiny(lang, tier)?.takeIf(installed) ?: now
    }

    /**
     * 估出信噪比不低于这个值（dB）才算安静，换用 [quietAsrPackFor] 的模型。
     * D-012L 30 → 22：贴着手机小声说的录音信噪比只有 22–30 dB，以前走了泰语 Zipformer（从录音进成人 74→10%）。
     * 每段两模型对照（d012l-lo-close）老挝文模型每种条件都更准，但外放/嘈杂时关键词近音错（ລົດ→ຫຼຸດ）让关键信息掉，
     * 22 dB 是折中：贴近小声全拿到老挝文模型（错误率 37.4→26.8%、COMET +1.2、进成人 19→91/263），真人干净 COMET +3.0，
     * 外放/嘈杂大多仍走泰语模型（关键信息基本不掉）；门槛 0 时外放/耳语 COMET 反降 1.2–1.4、关键信息掉一半。
     */
    // D-017L 重扫（收音前处理改过之后）：22 → 25，并且放大前的信噪比也要够，见 [quietEnough]
    const val QUIET_SNR_DB = 25.0

    /**
     * 韩语、越南语、老挝语“这段算不算安静”（D-017L）。只看放大后整段估的信噪比会上当：真机小声的录音放大后停顿处没放大，
     * 估出来虚高二三十 dB，吵的段被当成安静（和英语 D-009E 同一个毛病）。所以两样都要够：
     * 1. 整段估的信噪比 ≥ [minSnr]；
     * 2. 放大前人声频段的信噪比 ≥ [QUIET_RAW_MIN_DB]，而且放大不到 [EnFastRoute.GAIN_NOISY] 倍；
     *    放大前 ≥ [EnFastRoute.DIGITAL_SILENCE_DB]（段间是数字静音）放大多少都算安静；还量不出时只看第 1 条。
     * 重扫数字（云端运行 51597813523、51614215357，真人 干净/外放/嘈杂、贴近小声；旧门槛 → 现在）：老挝 8.65/24.81/37.85、26.44
     * → 8.88/23.04/37.20、22.91；韩语标准档 9.35/21.77/30.94、13.02 → 9.28/21.43/30.72、11.15，高质量档 7.97/17.00/23.95、10.12
     * → 7.96/16.49/23.77、7.98；越南语高质量档 9.77/16.90/27.28、9.91 → 9.45/16.70/27.04、10.28。
     * 韩语安静录音仍有 95% 不换（用户 12-23“吵的判定条件高一点”）。和 app_chain.quiet_enough 一致（AsrPostMirrorTest.quietEnough）。
     */
    fun quietEnough(raw: Double?, gain: Double, snr: Double?, minSnr: Double): Boolean = when {
        snr == null || snr < minSnr -> false
        raw == null || raw >= EnFastRoute.DIGITAL_SILENCE_DB -> true
        else -> raw >= QUIET_RAW_MIN_DB && gain < EnFastRoute.GAIN_NOISY
    }

    /** [quietEnough] 里放大前信噪比的门槛（dB） */
    const val QUIET_RAW_MIN_DB = 32.0

    /**
     * 普通话高质量档：这段录音估出信噪比不低于它就用 SenseVoice（快），更吵或估不出用 Qwen3-ASR（D-011L）。
     * 门槛 25 dB：干净录音信噪比中位约 42、外放 21、嘈杂 14；真人 9.47/23.27/36.61%（全 Qwen3 8.27/22.83/36.28、全 SenseVoice 9.76/24.83/37.96）。
     * 和 tests/speech_e2e/app_chain.QUIET_TIER（("zh", "high")）一致。
     * D-014L 试过关掉安静切换（一直用 Qwen3）：整链路 d014l-zh-high 真人干净识别 10.2→8.7%、外放/嘈杂 COMET +2.2/+1.5，
     * 但干净录音关键信息 85→81%、COMET 持平：Qwen3 把成人词听成同音普通词（阴蒂→阴地、肛交→刚胶、射→事）、数字写汉字（六点半）。
     * 成人语境是项目重点 → 保留 25 dB 切换，等 Qwen3 的成人同音纠错和数字写法统一做好再试。
     * D-035L 收尾（12-26，整链路 d035l-zh-high-quiet，7797 句）：安静时用的模型从 SenseVoice 换成小米 Zipformer，门槛仍 25 dB。
     * 真人 干净/外放/嘈杂 按字错误率：全用 Qwen3 8.78/27.72/39.99 → 25 dB 换小米 8.08/27.54/39.60（干净录音除 fleurs +0.3 外各语料都降）；
     * 合成 6.05/16.14/30.89 → 4.75/17.04/30.40（合成外放 +0.9）。门槛往下放到 8～15 dB 合成外放会坏 2～3 点，不放。
     * 12-27（C6）起和韩/越/老挝一样走 [quietEnough]（放大前 ≥32 dB 且放大 <8 倍）：同一批 7797 句
     * 真人 8.08/27.54/39.60 → 8.10/27.69/39.63、合成外放 17.04 → 16.74，基本持平；为的是真机外放被自动放大后不误判安静。
     */
    const val ZH_HIGH_QUIET_SNR_DB = 25.0

    /**
     * 英语标准档识别的选法（用户 12-18：“做成可选的，或者自动切换”，设置里也要手动开关）：
     * AUTO（默认）= 这段录音估出信噪比不低于 [EN_FAST_MIN_SNR_DB] 用 VoxNexus（安静/外放更准更快），更吵或估不出用抗噪模型；
     * FAST = 一律 VoxNexus；SENSEVOICE = 一律抗噪模型（枚举名沿用，设置里存的就是它）。
     * 抗噪模型 = [ASR_EN_COHERE]（D-002E），没下载时退回 Unified / SenseVoice（[noisyEnPack]）。高质量档英语不受影响。
     * 和 tests/speech_e2e/app_chain.QUIET_TIER（("en", "standard")）一致。
     */
    enum class EnAsrMode { AUTO, FAST, SENSEVOICE }

    /**
     * 自动模式下英语标准档用 VoxNexus 的最低信噪比（dB）。
     * D-010L 时抗噪模型是 SenseVoice，门槛 12 dB。D-002E 换成 Parakeet Unified 后重扫（整链路 d002e-unified，11313 句每段两模型都识别）：
     * 全用 Unified 真人 干净/外放/嘈杂 12.8/23.6/36.9%、合成 8.5/18.8/33.6；全用 VoxNexus 14.8/30.4/42.3、9.9/21.6/35.0；
     * 30 dB 时 14.3/23.9/36.9、9.9/19.0/33.6（只有很安静的录音才走 VoxNexus，外放/嘈杂几乎全走 Unified）。
     * 录音信噪比中位数：干净 42、外放 21、嘈杂 14 dB。按用户 12-21 的取舍（快速档尽量快且准，差距大才牺牲速度）：
     * 外放/嘈杂差 6–7 点归 Unified；安静只差 1.5 点仍用快 4 倍的 VoxNexus。想一律用 Unified 的在设置里选“抗噪模型”。
     */
    // 抗噪模型再换 Cohere 2.0 后重扫（d002e-cohere）：25/30/35 dB 真人 14.3/18.7/27.9、13.6/17.7/27.3、13.2/17.2/27.3，
    // 30 dB 起差别都在 1 点内，仍取 30（安静时 VoxNexus 快得多）。
    // D-005E（用户 12-23 “吵的判定条件高一点”：明显吵才算吵，大多数时候保持快速）→ 30→25 dB。同一批 11313 句重扫：
    // 真人 干净/外放/嘈杂 30 dB 13.6/17.7/27.3 → 25 dB 14.3/18.7/27.9（各 +0.7/+1.0/+0.6）；走 2B 的录音时长 干净 17%→8%、
    // 外放 95%→87%、嘈杂 97%→91%。再降到 20 dB 外放要坏到 25.1（+7 点，外放 SNR 中位 21 dB），不取。
    const val EN_FAST_MIN_SNR_DB = 25.0

    /** D-001E：VoxNexus 英语束搜索的束宽（tests/speech_e2e/app_chain.py EN_VNX_BEAM 同值） */
    const val EN_VNX_BEAM = 4

    /** 英语标准档这段录音用不用 VoxNexus（false = 用 SenseVoice） */
    /**
     * 英语标准档自动模式每段选快模型还是抗噪模型（D-009E，取代 D-007E 的“放大 >4 倍 + 连续 3 段安静才换回”）。
     * 真机 4e3b1e7：放大后的录音停顿处没放大，拿它估信噪比虚高 20 dB，11 段吵的被送给快模型。现在：
     * 1. 看放大前、人声频段的信噪比（AudioCapture.segmentSnrRaw）：≥ [RAW_MIN_SNR_DB] 才用快模型；
     * 2. 放大 ≥ [GAIN_NOISY] 倍（录音整体很小声）一律用抗噪模型；
     * 3. 放大前信噪比 ≥ [DIGITAL_SILENCE_DB]（段间是数字静音，真麦克风不会这么干净）不算吵；
     * 4. 放大前信噪比还量不出（刚开麦不到 1 秒）时退回按整段录音估的信噪比（EN_FAST_MIN_SNR_DB）。
     * 不再有迟滞（挡不住连着几段假高，诊断线查过）。和 app_chain.EnFastRoute 一致（AsrPostMirrorTest.enFastRoute 核对）。
     */
    class EnFastRoute {
        @Volatile private var fast = true

        /** 上一次判断的结果（草稿识别跟着正式识别走：正式在用抗噪模型时草稿也换） */
        val lastFast: Boolean get() = fast

        fun reset() { fast = true }

        fun useFast(raw: Double?, gain: Double, snr: Double?): Boolean = decide(raw, gain, snr).also { fast = it }

        companion object {
            /**
             * 放大前信噪比门槛（D-009E 整链路 d009e-raw 12 片 18855 条扫出来：37 dB 是真人五种条件识别错误率都不比旧规则差里
             * 走抗噪模型最少的，干净/嘈杂/外放/远讲/近讲 15.06/31.72/24.52/22.42/18.29 → 14.98/30.81/24.39/21.79/16.62；
             * 走抗噪模型的录音时长 干净 7% / 外放 80% / 嘈杂 87%，旧规则 8/87/91%；36 dB 时外放比旧规则差 0.13）
             */
            const val RAW_MIN_SNR_DB = 37.0
            /** 放大到这么多倍说明录音整体很小声，一律抗噪模型（诊断线定法） */
            const val GAIN_NOISY = 8.0
            /** 段间几乎没有底噪（数字静音，如测试录音），放大再多也不算吵：真机干净录音放大前 90% 在 49 dB 以下 */
            const val DIGITAL_SILENCE_DB = 60.0

            fun decide(raw: Double?, gain: Double, snr: Double?, th: Double = EN_FAST_MIN_SNR_DB): Boolean = when {
                raw != null && raw >= DIGITAL_SILENCE_DB -> true
                gain >= GAIN_NOISY -> false
                raw != null -> raw >= RAW_MIN_SNR_DB
                else -> snr != null && snr >= th
            }
        }
    }

    fun useEnFast(mode: EnAsrMode, snr: Double?): Boolean = when (mode) {
        EnAsrMode.FAST -> true
        EnAsrMode.SENSEVOICE -> false
        EnAsrMode.AUTO -> snr != null && snr >= EN_FAST_MIN_SNR_DB
    }

    /** 英语标准档很吵时用的模型：Cohere 2.0 装好了就用它（D-002E），其次旧版下载过的 Parakeet Unified，否则 SenseVoice 兜底 */
    // 12-22 紧急回退：0.1.0-8078e25 真机（骁龙 arm64）原生崩溃（libonnxruntime SIGSEGV），Cohere 2.0 在 App 里从没在任何真机/模拟器跑过
    // （2.2 GB 不进 CI），英语先退回已在真机用过的 Parakeet Unified；Cohere 在 arm64 上验证过再换回（见 [EN_USE_COHERE]）
    // D-010E（用户 12-24 确认）：设置“吵的时候英语识别”选“更快”时 preferNano=true，吵时用 Nano（快约 2.6 倍，外放/嘈杂错得多约 5.5 点）
    fun noisyEnPack(preferNano: Boolean = false, installed: (ModelPack) -> Boolean): ModelPack = when {
        preferNano && installed(ASR_EN_COHERE_NANO) -> ASR_EN_COHERE_NANO
        en2b() && installed(ASR_EN_COHERE) -> ASR_EN_COHERE
        installed(ASR_EN_COHERE_NANO) -> ASR_EN_COHERE_NANO   // D-004E
        installed(ASR_EN_UNIFIED) -> ASR_EN_UNIFIED
        else -> ASR_SENSEVOICE
    }

    /**
     * 英语是否用 Cohere 2.0 2B（抗噪 / 高质量档）。12-22 真机闪退后先关；D-004E 查清是 onnxruntime 1.28.2 在 arm64 上预打包
     * 4 位权重崩，识别库改配 onnxruntime 1.32.0（scripts/fetch-deps.sh），GitHub arm64 机器上 2B 英语/阿拉伯语加载识别正常 → 重新打开。
     * 用户 12-22：“以后大号 Cohere 跑得起来就换大号”。Nano 一起下载，作兜底。
     */
    const val EN_USE_COHERE = true

    /**
     * D-004E 保险：SpeechRecognizer 加载 2B 前留标记、加载完删掉；下次启动标记还在 = 上次崩（或被杀）在加载里。
     * 连着两次才停用，英语吵时/高质量档退回 Nano（不让用户反复闪退）；换 App 版本再试一次，再断就这一版不用（TinyGuard，D-017E）。
     * 只是报错没崩的，只在这次打开 App 期间不用。
     */
    @Volatile var cohere2bBroken = false

    /** 英语这台手机实际用不用 2B */
    fun en2b(): Boolean = EN_USE_COHERE && !cohere2bBroken

    /**
     * 阿拉伯语是否用 Cohere 2.0。12-22 英语线在 GitHub arm64 机器上复现：sherpa-onnx 2.0.4 aarch64 一建 Cohere 识别器就
     * Segmentation fault（x86 正常）→ 手机上阿拉伯语同样会闪退，先退回 Omnilingual（标准档 300M、高质量档 1B；
     * arabic-bench 方言对白按字 30.8% / 28.3%，Cohere 约 31%，FLEURS 按词 24.5% / 14.8%）。
     * 第三轮排查 G8（12-27）：崩溃原因已解除——识别库换 onnxruntime 1.32.0 后，同一份 Cohere 2B 英语、韩语高质量档已重新打开。
     * D-001AR（12-29）复测后打开高质量档：同题 600 句真人录音（各语料 50 句）Cohere 2B 词错 34.2%、日常口语 12.0，
     * Omnilingual 1B 51.6 / 25.3，2B 还更快（实时率 0.24 对 0.32）。2B 加载崩过/报错（[cohere2bBroken]）时退回 Nano（和标准档同一份）。
     */
    const val AR_USE_COHERE = true

    /**
     * 对话页“嘈杂环境”开关（R125，用户 12-30“加个吵杂选项如何”→确认复述“是的”；“做好，别逻辑，调用错了”）。
     * 由 ConversationController 按 Settings.noisyMode 设；这里只管下载清单（[defaultExtrasFor]）和换语言时内存里留哪些（[keepPacksFor]），
     * 识别时实际选哪个模型看 SpeechRecognizer.noisyMode（同一个设置）。只管对话收音，实时字幕、文件翻译不受影响。
     */
    @Volatile var noisyMode = false

    /**
     * 开关关着时，英语吵的时候定稿用 Nano（快、凉）而不是大号（准）：用户 12-30“改成吵的时候 nano 1.2秒核对一次，然后打开嘈杂开关用大号”
     * （取代 12-24 卡片“继续用大号”）。开关打开时每句都用大号，并把韩语、越南语也换成大号；安静时照旧小模型。
     */
    const val NOISY_OFF_EN_NANO = true

    /**
     * 嘈杂开关打开时这种语言正式识别用的模型：语言模块自己声明（[com.offlinetranslator.app.lang.LangModule.noisyAsrPacks]），
     * 取声明里第一个已下载、这台手机用得了的（大号崩过就跳过）；都不行时 null = 照常自动选。
     */
    fun noisyModePackFor(lang: Lang, tier: QualityTier, installed: (ModelPack) -> Boolean): ModelPack? =
        com.offlinetranslator.app.lang.Langs.of(lang).noisyAsrPacks(tier).firstOrNull { (it.id != ASR_EN_COHERE.id || en2b()) && installed(it) }

    /** 嘈杂开关打开时要下载的（不管装没装；大号用不了的手机不下大号），给下载清单和内存保留用 */
    private fun noisyModeWanted(langs: Collection<Lang>, tier: QualityTier): List<ModelPack> =
        if (!noisyMode) emptyList()
        else langs.flatMap { com.offlinetranslator.app.lang.Langs.of(it).noisyAsrPacks(tier) }.filter { it.id != ASR_EN_COHERE.id || en2b() } +
            (if (langs.any { com.offlinetranslator.app.lang.Langs.of(it).noisyDenoise(tier) != null }) listOf(DENOISE_DPDF) else emptyList())

    /** 主模型是 [primary] 时，这种语言安静时改用的识别模型；没有就 null（老挝语用 TinyASR 时不用切换） */
    fun quietAsrPackFor(lang: Lang, primary: ModelPack = asrPackFor(lang, QualityTier.STANDARD)): ModelPack? =
        if (lang == Lang.LO && primary.id != ASR_LO_TINY.id) ASR_LO_QUIET else null

    /**
     * 自动模式的语种判断（只在语言对里有老挝/印地/马来语时用）：Whisper base 的语种识别。
     * SenseVoice 不认识这三种语言，听到印地语、马来语一律标成英语，所以“英语↔印地/马来”分不出来；
     * Whisper base 实测（每种 20 句）：印地 100%、马来 100%（标成 ms 或 id）、老挝 100%（标成 th）、中英泰越 100%，每句约 0.5 秒。
     */
    val LID_WHISPER = ModelPack(
        "asr-lid-whisper-base", trKey("语种判断：自动模式用（Whisper base）"), 208,
        listOf(gh("asr-models", "sherpa-onnx-whisper-base.tar.bz2", true)),
        noteZh = trKey("模型许可 MIT；下载包含未压缩版本，解压后会自动删掉用不到的文件"),
    )

    /** 老挝/印地/马来/阿拉伯语：SenseVoice 不认识，自动模式要靠 [LID_WHISPER] 判断语种 */
    val WHISPER_LID_LANGS: Set<Lang> by lazy {
        // 12-30 起新接的语言：语言模块填了 whisperCodes 的都算（不在这里再加 Lang.XX）
        setOf(Lang.LO, Lang.HI, Lang.MS, Lang.AR, Lang.RU, Lang.ES, Lang.PT, Lang.FR, Lang.DE, Lang.ID, Lang.TL) +
            Lang.entries.filter { com.offlinetranslator.app.lang.Langs.of(it).whisperCodes != null }
    }

    /**
     * 越南语、泰语：SenseVoice 也不认识，而且常把它们标成粤语/中文（真人录音实测越南语 76%、泰语 60% 被当成中文）。
     * 和中/英/日/韩配对的自动模式里，SenseVoice 说是中/英/日/韩时用 [LID_WHISPER] 复核（SpeechRecognizer.pickLangAssisted）。
     */
    val WHISPER_ASSIST_LANGS = setOf(Lang.VI, Lang.TH)

    /** 这一组语言的自动模式要不要 Whisper 复核：有越南语/泰语，且有 SenseVoice 能判断的语言 */
    fun needsWhisperAssist(langs: Collection<Lang>): Boolean =
        langs.any { it in WHISPER_ASSIST_LANGS } && langs.any { it in SENSEVOICE_LANGS }

    enum class AsrKind { SENSE_VOICE, NEMO_CTC, NEMO_TRANSDUCER, ZIPFORMER_TRANSDUCER, QWEN3_ASR, OMNILINGUAL_CTC, MOONSHINE_V2, COHERE_TRANSCRIBE, ZIPFORMER_CTC, TINY }

    fun asrKind(pack: ModelPack): AsrKind = when (pack.id) {
        ASR_SENSEVOICE.id -> AsrKind.SENSE_VOICE
        ASR_ZH_XM.id -> AsrKind.ZIPFORMER_CTC
        ASR_EN_PARAKEET_06B.id, ASR_EN_UNIFIED.id, ASR_JA_HAAS.id, ASR_JA_HAAS15.id, ASR_LO_FC.id, ASR_LO_RESCUE.id, ASR_RU_HQ.id, ASR_PARAKEET_V3.id, ASR_ES_FASTCONF.id, ASR_TL_FC.id, ASR_TR_KULAK.id -> AsrKind.NEMO_TRANSDUCER
        ASR_VI.id, ASR_TH_ZIP.id, ASR_EN_VNX.id, ASR_MS.id -> AsrKind.ZIPFORMER_TRANSDUCER
        ASR_TH.id, ASR_HI.id, ASR_RU.id, ASR_FA_KOOCHIK.id, ASR_BN_IC.id, ASR_UR_IC.id -> AsrKind.NEMO_CTC
        ASR_KO_QWEN3.id -> AsrKind.QWEN3_ASR
        ASR_KO_MOONSHINE.id -> AsrKind.MOONSHINE_V2
        ASR_OMNI_300M.id, ASR_OMNI_1B.id, ASR_LO_QUIET.id -> AsrKind.OMNILINGUAL_CTC
        ASR_AR_COHERE.id, ASR_KO_COHERE_NANO.id -> AsrKind.COHERE_TRANSCRIBE
        ASR_KO_TINY.id, ASR_LO_TINY.id -> AsrKind.TINY
        else -> throw IllegalArgumentException("不是识别模型：${pack.id}")  // i18n:skip 内部错误
    }

    /** SenseVoice 能识别并能判断语种的语言（自动模式靠它判断是谁在说） */
    val SENSEVOICE_LANGS = setOf(Lang.ZH, Lang.EN, Lang.JA, Lang.KO)

    val TTS_SUPERTONIC = ModelPack(
        "tts-supertonic", trKey("朗读：多语言（Supertonic 3）"), 100,
        listOf(gh("tts-models", "sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2", true)),
    )

    /**
     * 中文朗读（两档相同）：Piper 小雅（vits-piper-zh_CN-xiao_ya-medium-int8，22 kHz，sherpa-onnx 直接能跑）。
     * D-001R（用户 12-27 听过盲听样本后选的）：同一批 200 句回听字错 3.6%（原 Matcha 4.5%），模型 21 MB（原 149 MB），
     * 2 线程实时率 0.18（原 0.04，仍远快于实时）。
     * ★发音表只有拼音：译文里的英文词、拉丁字母（iPhone、CA123 的 CA）不念，屏幕照常显示——用户在卡片上知情后选“只用小雅”。
     * 包内：zh_CN-xiao_ya-medium.onnx、lexicon.txt、tokens.txt、phone.fst、date.fst、number.fst。
     * 包 id 换成新的，旧的 Matcha 目录 "tts-zh" 进 [OBSOLETE_PACK_IDS]，启动时清掉（省约 150 MB）。
     */
    val TTS_ZH = ModelPack(
        "tts-zh-xiaoya", trKey("朗读：中文（小雅）"), 14,
        listOf(gh("tts-models", "vits-piper-zh_CN-xiao_ya-medium-int8.tar.bz2", true)),
        noteZh = trKey("训练数据许可为非商业使用，仅供个人非商业使用"),
    )

    /**
     * 泰语朗读（D-002R，2026-12-27 用户听过盲听样本后选定）：PyThaiNLP 的 MakHam（Kokoro 蒸馏的单音色小模型，女声，int8 约 8 MB，
     * Apache-2.0）。同批 200 句回听字错 11.6%（MMS 29.4%），合成快 13 倍，自带读音转换能念数字、钟点、字母编号。
     * sherpa-onnx 不认它：读音转换在 tts/ThaiG2p（读音表在安装包里），模型直接用 onnxruntime 跑（tts/MakhamVoice）。
     * 没下载或加载失败时照旧退回系统朗读 / 可选的 MMS。
     */
    val TTS_TH = ModelPack(
        "tts-th-makham", trKey("朗读：泰语（MakHam）"), 9,
        listOf(RemoteFile("https://huggingface.co/pythainlp/MakHamTTS/resolve/cd812941e8848bffe0dcc9182720ba7cc8ddd13e/paradee_thai/paradee_thai_int8.onnx", false, "paradee_thai_int8.onnx")),
    )

    /**
     * 泰语男声（D-002R，可选）：VachanaTTS 的 th_m_1（Piper 式 VITS，63 MB，22 kHz，模型卡 MIT）。MakHam 只有女声；
     * 设置里“我的性别”选男、又下载了本包时，念给对方听的泰语用它。同批 200 句回听字错 13.0%（MakHam 11.6%，MMS 29.4%）。
     * 读音转换和 MakHam 共用 tts/ThaiG2p，只是换一种音标写法（tts/VachanaVoice）。
     */
    val TTS_TH_M = ModelPack(
        "tts-th-vachana", trKey("朗读：泰语男声 · 可选（Vachana）"), 61,
        listOf(RemoteFile("https://huggingface.co/VIZINTZOR/VachanaTTS/resolve/6fa5f03a26f8ec0c0e0582e9e6812efa84d38688/voices/th_m_1.onnx", false, "th_m_1.onnx")),
        noteZh = trKey("设置里“我的性别”选男时，念给对方听的泰语用这个男声；不下载就用女声"),
    )

    /**
     * 英语朗读（D-002R）：nano-edge-tts-standalone（Kokoro-82M 蒸馏的 330 万参数小模型，Apache-2.0，24 kHz）。
     * 同批 200 句回听词错 2.5%（原来的 Supertonic 3 是 3.2%），电脑上合成快约 10 倍，省电省发热；自带男女多个音色。
     * sherpa-onnx 不认它：读音转换在 tts/EnG2p（数据文件随本包下载），三个小模型直接用 onnxruntime 跑（tts/NanoEdgeVoice）。
     * 没下载或加载失败时英语照旧用 Supertonic（见 Speaker.offlinePackFor）。
     */
    val TTS_EN = ModelPack(
        "tts-en-nano", trKey("朗读：英语（nano-edge）"), 57,
        listOf(
            "onnx/text_encoder.onnx", "onnx/text_encoder.onnx.data", "onnx/text_frames.onnx", "onnx/text_frames.onnx.data",
            "onnx/decoder.onnx", "onnx/decoder.onnx.data", "voices.safetensors", "config.json",
            "frontend/tokenizer.json", "frontend/tagger.json", "frontend/tagger.safetensors", "frontend/g2p.safetensors",
            "frontend/lexicon-us.tsv.gz", "frontend/espeak-us.tsv.gz",
        ).map {
            RemoteFile("https://huggingface.co/drmhse/nano-edge-tts-standalone/resolve/4a13cf6c24be11412108a1f31d63da86137ca815/$it", false, it.substringAfterLast('/'))
        },
    )

    /**
     * 越南语朗读（D-002R）：VietTiny-TTS（Apache-2.0，24 kHz，共约 8 MB）。同批 200 句回听字错 8.6%（原来的 Supertonic 3 是 9.3%），
     * 电脑上合成快约 5 倍，体积小二十倍；第一段只合成两个音就出声。数字、日期、钟点、电话、单位、英文词它自带的读音转换都能念。
     * sherpa-onnx 不认它：读音转换在 tts/ViG2p（词典随本包下载），模型直接用 onnxruntime 跑（tts/VietTinyVoice）。
     * 音色只带两个：男声 hai_dang（默认）、女声 ngoc_huyen。没下载或加载失败时越南语照旧用 Supertonic（见 Speaker.offlinePackFor）。
     */
    val TTS_VI = ModelPack(
        "tts-vi-viettiny", trKey("朗读：越南语（VietTiny）"), 8,
        listOf(
            "models/viettiny/viettiny_int8.onnx", "models/viettiny/viettiny_rhythm.onnx", "models/viettiny/vocab.json",
            "models/viettiny/voices/hai_dang.bin", "models/viettiny/voices/ngoc_huyen.bin", "web/lexicon.txt.gz", "web/letters.onnx",
        ).map {
            RemoteFile("https://raw.githubusercontent.com/quzanh1130/VietTiny-TTS/340e922c440261f7d7b1432ec64a4a1e8974b5f9/$it", false, it.substringAfterLast('/'))
        },
    )

    /**
     * 泰语离线朗读（可选）：Meta MMS 泰语 VITS（sherpa-onnx 转换版 vits-mms-tha，包内 model.onnx、tokens.txt）。
     * 泰语默认用手机系统朗读；只有手机没有泰语语音、且用户下载了本包时才用它（回听实测错误率 9.2%、实时率 0.66）。
     * 不在任何必需下载清单里，只在“全部模型”里作为可选项出现。
     */
    val TTS_TH_MMS = ModelPack(
        "tts-th-mms", trKey("朗读：泰语 · 可选（Meta MMS，手机没有泰语语音时使用）"), 103,
        listOf(gh("tts-models", "vits-mms-tha.tar.bz2", true)),
        noteZh = trKey("模型许可 CC-BY-NC 4.0（禁止商用），仅供个人非商业使用；手机已有泰语语音时无需下载"),
    )

    /**
     * 老挝语朗读（两档相同）：Meta MMS 老挝语 VITS（按字符建模，model.onnx + tokens.txt），
     * 由本仓库 mirror-newlang-models.yml 从 willwade/mms-tts-multilingual-models-onnx 打包到 model-mirror。
     * 实测（CI 4 线程）：实时率 0.33；Supertonic 3 不支持老挝语（念出来完全听不懂），手机一般也没有老挝语系统语音。
     */
    val TTS_LO_MMS = ModelPack(
        "tts-lo-mms", trKey("朗读：老挝语（Meta MMS）"), 100,
        listOf(RemoteFile("https://github.com/injjngg-lab/offline-translator/releases/download/model-mirror/vits-mms-lao.tar.bz2", true, "vits-mms-lao.tar.bz2")),
        noteZh = trKey("模型许可 CC-BY-NC 4.0（禁止商用），仅供个人非商业使用"),
    )

    /**
     * 菲律宾语朗读（两档相同，D-001IT）：Meta MMS 他加禄语 VITS（model.onnx + tokens.txt），mirror-idtl-models.yml 打包到 model-mirror。
     * Supertonic 3 没有菲律宾语。遇到阿拉伯数字不念，所以先由语言模块写成读法（lang/tl/TlSpoken）。
     */
    val TTS_TL_MMS = ModelPack(
        "tts-tl-mms", trKey("朗读：菲律宾语（Meta MMS）"), 105,
        listOf(mirror("vits-mms-tgl.tar.bz2")),
        noteZh = trKey("模型许可 CC-BY-NC 4.0（禁止商用），仅供个人非商业使用"),
    )

    /**
     * 12-30 波斯语、孟加拉语、乌尔都语朗读：Meta MMS VITS（按字母念，只要 model.onnx + tokens.txt，和老挝/菲律宾语同一种加载方式）。
     * Supertonic 3 没有这三种；Piper 在 App 用的 sherpa-onnx 2.x 里念出来是空的（去掉了内置 eSpeak）。
     * 回听（30 句，用识别模型听回来）：孟加拉 31.5%、乌尔都 23.6%（波斯语回听模型弱，待重听）。数字先由语言模块写成读法（MMS 遇到数字不念）。
     */
    val TTS_FA_MMS = ModelPack(
        "tts-fa-mms", trKey("朗读：波斯语（Meta MMS）"), 102,
        listOf(mirror("vits-mms-fas.tar.bz2")),
        noteZh = trKey("模型许可 CC-BY-NC 4.0（禁止商用），仅供个人非商业使用"),
    )
    val TTS_BN_MMS = ModelPack(
        "tts-bn-mms", trKey("朗读：孟加拉语（Meta MMS）"), 102,
        listOf(mirror("vits-mms-ben.tar.bz2")),
        noteZh = trKey("模型许可 CC-BY-NC 4.0（禁止商用），仅供个人非商业使用"),
    )
    val TTS_UR_MMS = ModelPack(
        "tts-ur-mms", trKey("朗读：乌尔都语（Meta MMS）"), 102,
        listOf(mirror("vits-mms-urd.tar.bz2")),
        noteZh = trKey("模型许可 CC-BY-NC 4.0（禁止商用），仅供个人非商业使用"),
    )

    /**
     * 成人语境判断用的“看上下文”打分小模型（D-009）：微调过的 multilingual-e5-small（GGUF q8_0，约 130 MB），
     * 把这句话和前面一两句一起看，补字面打分认不出的暗示句。推理用 llama.cpp（IntimacyBridge），
     * 加载见 mt/ContextScorerLoader。所有语言组合都下载这一份，但只在 assets/intimacy/ft-meta.json 列出的语言起作用。
     * 文件放在仓库 Release 的模型镜像里（单个 .gguf，不解压）。
     */
    val INTIMACY_FT = ModelPack(
        "intimacy-ft", trKey("成人语境判断：看上下文的小模型"), 130,
        listOf(RemoteFile(RELEASE_MIRROR_BASE + "intimacy-ft-q8_0.gguf", false, "intimacy-ft-q8_0.gguf")),
        noteZh = trKey("基础模型 multilingual-e5-small，许可 MIT"),
    )

    /**
     * 老挝语专用翻译模型（D-009L）：小米 MiLMMT-46-4B（Gemma3 底座，46 语含老挝），mradermacher 的 Q4_K_M 量化（约 2.5 GB）。
     * 第 2 批实测（口语对话 120 句/方向 + 亲密台词，COMET，裸跑）：老挝→中 87.2（1.8B 77.0、7B 82.9），中→老挝 83.4（1.8B 69.5、7B 84.4），
     * 每句约 2.1 秒（1.8B 翻老挝 4–5 秒）。老挝→中一律用它；中→老挝在本来由 1.8B 翻时用它，7B 照旧。没有去审查版，实测不拒译。
     * 选了老挝语才下载；没下载时一切照旧。见 OfflineTranslator.pick。取代 12-17 的中译老挝微调 1.8B（s2lo2，65.1 分）。
     * D-011L 起中→印地也用它（[MILMMT_ZH_TARGETS]），选了印地语同样下载。
     */
    val MT_LO = ModelPack(
        "mt-lo", trKey("离线翻译：老挝、印地、波斯、乌尔都语专用（小米 MiLMMT-46-4B）"), 2490,
        listOf(RemoteFile("https://huggingface.co/mradermacher/MiLMMT-46-4B-v1.0-GGUF/resolve/main/MiLMMT-46-4B-v1.0.Q4_K_M.gguf", false, "mt-lo-milmmt46-4b-q4km.gguf")),
        noteZh = trKey("小米 MiLMMT-46-4B（Gemma 3 许可），量化 mradermacher"),
    )

    /**
     * 中→这些语言在本来由 1.8B 翻时改用 [MT_LO]（MiLMMT-46-4B）。老挝见上；印地（D-011L，mt-fleurs hi-ext run 50532305416，
     * 口语对话+亲密台词各 120 句，COMET，裸跑）：中→印地 MiLMMT-4B 73.3/72.2 vs 1.8B 71.2/71.6（7B 74.7/74.3），每句 2.5 vs 3.3 秒（云端）；
     * 印地→中 82.6/81.2 vs 82.0/81.4 分不开（R40 待复测），照旧用混元。
     */
    val MILMMT_ZH_TARGETS = setOf(Lang.LO, Lang.HI)

    /**
     * 日→中快速档专用翻译小模型（D-002JP，12-28）：Preferred Networks PLaMo 3 Translate 0.8B（官方 GGUF Q4_K_M，573 MB，
     * 和混元同一套 llama.cpp 推理，提示词是模型卡的 PFML3 格式，认术语表、能带前几句的原文和译文）。
     * 大样本（记录 test-records/ja-chain-d001jp/d001jp-report.md 第五、六节）：日常对话 231 句必含词通过 73.2%（VoxNexus 原版 59.3%、混元 1.8B 69.7%），
     * 两边判分不同的 54 句打乱盲评它好 31、VoxNexus 好 5；100 段对话里对“VoxNexus 带前 2 句”仍是 14 对 6；每句慢 1.5～2.3 倍（在 3 倍线内）。
     * 中→日放回对话里分不出高低（10 对 16）→ 不换；韩、越量过都不如现用 → 只用在 [PLAMO_DIRECTIONS]。亲密语境没量过，照旧。
     * 没有去审查版（查过）。许可 PLaMo Community License（只记录）。选了日语才下载；没下载、加载失败时照旧用 VoxNexus。见 OfflineTranslator.plamoTranslate。
     */
    val MT_PLAMO = ModelPack(
        "mt-plamo", trKey("离线翻译：日语专用小模型（PLaMo 3 Translate 0.8B）"), 573,
        listOf(RemoteFile("https://huggingface.co/pfnet/plamo-3-translate-0.8b-GGUF/resolve/main/plamo-3-translate-0.8b-Q4_K_M.gguf", false, "mt-plamo3-0.8b-q4km.gguf")),
        noteZh = trKey("Preferred Networks PLaMo 3 Translate 0.8B（PLaMo Community License）"),
    )

    /** 快速档普通句改由 [MT_PLAMO] 翻的方向（本来交 VoxNexus 小模型的那些句子；见上） */
    val PLAMO_DIRECTIONS = setOf("ja-zh")

    /** 已不用的老挝语专用模型目录（12-17 的中译老挝微调 1.8B），启动时删掉 */
    const val OBSOLETE_MT_ZH2LO_ID = "mt-zh2lo"

    /**
     * 标准档提速用的翻译小模型（D-010L）：VoxNexus-MT-0.6B（T5Gemma 2 编解码，Q4_0 量化感知训练，346 MiB，33 种语言，不含老挝）。
     * 第 1 批实测（口语对话 120 句/方向，COMET，对照现用 1.8B 带上文）：英→中 82.5/82.1、中→英 79.8/79.9、中→泰 86.6/84.9、
     * 越→中 86.7/86.9；每句 0.13–0.24 秒（1.8B 1.0–2.0 秒）。日、韩低 1–2 分不用。只翻普通对话（成人语境要术语表，仍用混元），
     * D-021 起换成人口语微调版、成人语境的部分方向也用（[VNX_ADULT_DIRECTIONS]），见 OfflineTranslator.vnxEligible。运行库 voxnexus-mt.cpp 静态编进 libvnx_jni.so（见 VnxBridge）。
     * 原模型在 Hugging Face 要登录同意条款才能下（VoxNexus MT 社区许可 + Gemma 条款，只记录），App 从本仓库 model-mirror 转存下载；
     * 转存要用户同意，[VNX_PUBLISHED] 为 false 时不下载、不用，一切照旧。
     */
    val MT_VNX = ModelPack(
        "mt-vnx", trKey("离线翻译：快速小模型（VoxNexus-MT-0.6B 成人口语微调版）"), 346,
        listOf(RemoteFile(RELEASE_MIRROR_BASE + "VoxNexus-MT-0.6B-adult-r1-Q4_0.gguf", false, "mt-vnx-0.6b-adult-r1-q4_0.gguf")),
        noteZh = trKey("VoxNexus-MT-0.6B 成人/日常口语微调（D-021，VoxNexus MT 社区许可 1.0 + Gemma 条款）"),
    )

    /**
     * 12-22（字幕线量日语时发现、协调者转来）：成人口语微调版在**普通句**里会把普通说法翻成性话——
     * 日→中“イチャつかれても困る”→“被这么操/被舔了”，“撃つ”（开枪）→“射”，“たたけ”→“打屁股”。
     * 大规模翻译测试集日→中普通 5000 句：微调版冒出原版没有的性词 25 句（0.5%），原版 0–2 句；其余 9 个方向各 250 句也各有 0–2 句；
     * 普通句 chrF 原版 / 微调版 日→中 13.5/12.8、英→中 22.2/21.5、越→中 19.6/21.0、中→日 16.3/17.0，其余 ±0.5（分不开，R40）。
     * 用户写死“非亲密模式下普通句子不能进成人向”（R52★）→ 普通句一律交原版（本包），微调版 [MT_VNX] 只翻成人句（见 [vnxPackFor]）。
     * 报告 test-records/mt-big/vnx-normal-spill.md。
     */
    val MT_VNX_BASE = ModelPack(
        "mt-vnx-base", trKey("离线翻译：快速小模型（VoxNexus-MT-0.6B 原版，普通句）"), 346,
        listOf(RemoteFile(RELEASE_MIRROR_BASE + "VoxNexus-MT-0.6B-Q4_0.gguf", false, "mt-vnx-0.6b-q4_0.gguf")),
        noteZh = trKey("VoxNexus-MT-0.6B 原版，普通句用（不会把普通话翻成性话；VoxNexus MT 社区许可 1.0 + Gemma 条款）"),
    )

    /**
     * 这一段交给哪个快模型：成人句（亲密模式开，或这句自己有明确成人词）用成人口语微调版 [MT_VNX]，
     * 其余普通句用原版 [MT_VNX_BASE]（微调版普通句会冒性话，见上）。
     */
    fun vnxPackFor(adult: Boolean): ModelPack = if (adult) MT_VNX else MT_VNX_BASE

    /**
     * D-021（用户 12-21 卡片选“发布并让 App 换用”）：[MT_VNX] 换成 Kaggle 上 Q4_0 格点感知微调的成人口语版（vnxadult-r1）。
     * 本机 voxnexus-mt-cli 按 App 分段（tests/adult_dialogue/reports/d021-vnx）：成人盲测 must 两套合计 英→中 64 vs 1.8B 带术语表 60、
     * 越→中 18/18、中→泰 17/17、中→英 58 vs 62；safety 36/36；普通对话/播报各方向去标点 chrF 比原版高 1–11 点，阿拉伯语 ±0.5。
     * 所以成人语境里也交给它的方向（不带术语表），中→英成人句仍走混元。
     * D-022 试过中→英成人句也交给它（全量关键词 69.6% vs 1.8B 66.9%），但用户 12-22 真机截图那句它把“你的淫水”翻成 your cum、
     * “看你的骚逼都流出水”翻成 I'm dripping（谁对谁做错了，R37）→ 不接，中→英整个方向退回混元（见 [VNX_DIRECTIONS]）。
     */
    val VNX_ADULT_DIRECTIONS = setOf("en-zh", "vi-zh", "zh-th")

    /** 已转存到 model-mirror（用户 12-18 卡片同意“转存并启用”，run 50254817868） */
    const val VNX_PUBLISHED = true

    /**
     * VoxNexus 翻译小模型用于哪些方向（“源-目标”）：和现用 1.8B 带上文比不低于 0.5 分的（见 [MT_VNX]）。
     * 日/韩↔中（D-007H，用户 12-22 快速档日语长段“太慢了”）：大规模翻译测试集固定子集（tests/mt_big，每方向普通 250 句，
     * 同机 4 线程，报告 test-records/mt-big/rep-vnx-jako.md）普通句 chrF 小模型成人微调版 / 1.8B：日→中 13.3/13.6、韩→中 17.3/15.6、
     * 中→日 17.2/17.1、中→韩 17.4/17.4，每句 66–76 ms 对 585–903 ms（快 8–13 倍）→ 普通句交给它；
     * 成人句它明显差（日→中 must 合格 63.8% 对 71.1%、中→日 54.0% 对 64.4%），不进 [VNX_ADULT_DIRECTIONS]，照旧混元。
     * 中→越、泰→中（D-008H，用户 12-22“还能不能再优化速度”，同上固定子集普通 250 句，报告 test-records/mt-big/rep-vnx-vith.md）：
     * 普通句 chrF 小模型 / 1.8B：中→越 37.8/37.1、泰→中 17.2/16.0，每句约 0.1–0.2 秒对 0.7–1.0 秒 → 普通句交给它；
     * 成人句合格率低（中→越 56.6% 对 61.4%、泰→中 60.5% 对 65.5%），不进 [VNX_ADULT_DIRECTIONS]。
     * 阿拉伯语（D-001A，mt-fleurs ar1，口语对话 95 句 COMET，裸跑同机）：中→阿 81.38 vs 1.8B 带上文 80.38、每句 0.17 vs 1.66 秒；
     * 阿→中 84.03 vs 83.77、0.14 vs 1.53 秒 → 两个方向都给它（成人语境照旧混元，它在亲密台词阿→中低 1.8 分）。
     * 俄语（D-001R，mt-fleurs ru1，每方向约 465 句，用户 12-26 卡片选“按推荐接入”）：口语对话 COMET 俄→中 83.5 vs 1.8B 84.5、
     * 中→俄 85.9 vs 86.4，字幕集反而高 1–2 分，每句约 0.15 秒对 0.8–1.2 秒 → 两个方向都给它；亲密台词俄→中低 1.6 分，成人语境照旧混元。
     * 印尼语、菲律宾语（D-001IT，mt-fleurs idtl1，对话 77 句 + FLEURS 120 + 字幕 120 + 亲密 20 每方向）：小模型每句 0.07–0.5 秒对 1.8B 0.5–2.7 秒；
     * COMET 口语 外→中 83.14 vs 83.41、中→外 81.49 vs 81.02，FLEURS 两向都高；对话句逐句看意思（菲→中前 40 句）小模型错约 7 句、1.8B 约 12 句 → 四个方向都给它；成人语境照旧混元。
     * 西班牙语、葡萄牙语（D-001SP，mt-fleurs sp1f，口语台词 72 + 字幕普通/成人各 200 + FLEURS 200 句/方向，用户 12-29“先把快速档做好”）：
     * 口语平均 COMET 外→中 83.7 vs 1.8B 带上文 82.6、中→外 80.9 vs 80.3，FLEURS 也都高 0.3–1.1，每句约 0.05–0.4 秒对 0.7–3 秒，拒译 0
     * → 四个方向都给它；亲密台词中→葡低 1.1 分，成人语境照旧混元（不进 [VNX_ADULT_DIRECTIONS]）。
     * 马来语（D-001HM，地道尺子 tests/natural/ctx_dialogues/ms.jsonl 600 句日常对话同卷双评，报告 test-records/hi-ms-d001hm/）：
     * 整句意思对 小模型 / 1.8B：马→中 77.5/75.8、中→马 79.2/81.2（配对差区间都含 0，分不开），又对又地道 1.8B 高约 20 点，
     * 每句 0.56 秒对 2.9 秒（电脑）→ 快速档普通句给小模型（和韩语一样以快为先，高质量档照旧混元）；成人语境照旧混元。
     */
    // D-022（用户 12-22 真机截图 + “修真机翻译慢”线复现）：成人微调版把中国名胜翻坏（故宫→Forb City、天坛→the Tianjin、
    // 拙政园→My Home Garden；英→中 Temple of Heaven→天宫、Summer Palace→颯城），中→英又是用户最看重的方向（“中英之间是重中之重”）
    // → 中→英整个方向退回混元 1.8B（69 个名胜句混元几乎全对）；英→中句子里有专有名词时也交给混元（见 OfflineTranslator.hasEnName）。
    // D-006E（用户 12-23“英中互译快速档普通句子默认小模型”，同意“做个专有名词词表，结合小模型”）：普通句交原版快模型（不是成人微调版），
    // 专名先按词表换标准译法（[com.offlinetranslator.app.mt.ProperNames]）→ 中→英回到小模型（成人句照旧混元，见 [VNX_ADULT_DIRECTIONS]）。
    val VNX_DIRECTIONS = setOf("en-zh", "zh-en", "zh-th", "th-zh", "vi-zh", "zh-vi", "zh-ar", "ar-zh", "ja-zh", "zh-ja", "ko-zh", "zh-ko", "ru-zh", "zh-ru", "ms-zh", "zh-ms",
        // D-001FD 法/德（mt-fleurs fd1/fd1v，口语对话每方向 78 句 + FLEURS 200 句）：中→法 83.5 vs 1.8B 81.9、中→德 84.3 vs 83.9，FLEURS 也高 0.7–1.1，
        // 每句约 0.1–0.2 秒对 1.2–1.8 秒 → 中→法/德交小模型；法/德→中口语低 1.6–2.0 分、整句意思错得多（青霉素过敏→反对青霉素、U2 线→U2 乐队），
        // 正式译文仍交混元 1.8B，只给边说边出的草稿用（见 [VNX_DRAFT_DIRECTIONS]）
        "zh-fr", "zh-de",
        "id-zh", "zh-id", "tl-zh", "zh-tl",
        // D-001SP 西/葡↔中四个方向都交小模型（见上面注释）
        "es-zh", "zh-es", "pt-zh", "zh-pt",
        // 12-30 第一拨扩充语言（mt-fleurs nl1/nl1v，口语对话 150 句 + FLEURS 150 句/方向，COMET，裸跑）：小模型十个方向口语都高于混元 1.8B
        // （外→中 土 79.3/78.6、意 75.7/74.4、波 74.8/70.4、孟 79.1/78.7、乌 75.0/69.7；中→外 土 79.7/78.2、意 73.5/72.6、波 75.4/74.1、孟 81.1/79.0、乌 70.6/69.7），
        // FLEURS 持平或更高，每句约 0.03–0.4 秒对 0.5–1.5 秒 → 十个方向都交小模型；成人语境和高质量档不用它（波斯、乌尔都交 MiLMMT，见 LangModule.milmmtWithZh）
        "tr-zh", "zh-tr", "it-zh", "zh-it", "fa-zh", "zh-fa", "bn-zh", "zh-bn", "ur-zh", "zh-ur")

    /**
     * 用户 12-22（“快模型可以在选项里自己选”）：设置“翻译优先速度（快模型）”打开后，这些方向也交给 VoxNexus 小模型（普通句和成人句都给），
     * 英→中句子里有专有名词也不再改交混元。默认关（按上面准的路由）。中→英每句快约 0.7 秒，但可能译错地名人名、成人句弄错谁对谁。
     */
    val VNX_OPT_IN_DIRECTIONS = setOf("zh-en")

    /**
     * 只给“边说边出”的译文草稿用小模型的方向（D-022L，用户 12-22“保证准确情况下继续提速”）：中→英正式译文由混元翻（见上，地名、成人句小模型会错），
     * 所以以前中文说话时草稿只出原文、译文要等停顿（一分钟连续说话整链路测：开口后 6.4 秒才出第一句译文，最长 8.1 秒不动）。
     * 草稿是淡色的、停顿处一定会被混元带前文的准确版换掉，先用小模型给个大概不影响最终准确率。亲密模式开着时不用（照旧只出原文）。
     */
    val VNX_DRAFT_DIRECTIONS = setOf("zh-en", "fr-zh", "de-zh")

    /** 这组语言额外要下载的专用翻译模型：有老挝语/印地语时加 MiLMMT；有日语和中文时加 PLaMo；有 VoxNexus 能翻的方向时加它 */
    fun mtExtraPacksFor(langs: Collection<Lang>): List<ModelPack> = buildList {
        if (langs.any { it in MILMMT_ZH_TARGETS || com.offlinetranslator.app.lang.Langs.of(it).milmmtWithZh }) add(MT_LO)
        if (langs.any { a -> langs.any { b -> "${a.code}-${b.code}" in PLAMO_DIRECTIONS } }) add(MT_PLAMO)
        if (VNX_PUBLISHED && langs.any { a -> langs.any { b -> "${a.code}-${b.code}" in VNX_DIRECTIONS } }) add(MT_VNX_BASE)
        // 成人口语微调版只翻成人句：只有含成人句交给它的方向（或用户可打开的中→英快模型）时才下载
        if (VNX_PUBLISHED && langs.any { a -> langs.any { b -> "${a.code}-${b.code}".let { it in VNX_ADULT_DIRECTIONS || it in VNX_OPT_IN_DIRECTIONS } } }) add(MT_VNX)
    }

    /**
     * 越南语专用的“看上下文”打分小模型（D-010）：微调过的 multilingual-e5-base（GGUF q8_0，约 300 MB，768 维），
     * 只训日越；越南语盲测暗示句进入 70→85%、直白不变，普通误判 0，字幕误触发 0（日语没过线不接）。
     * 只在语言组合含越南语时下载；用哪个模型、校准和 veto 写在 assets/intimacy/ft-meta.json（models.javi、langs.vi）。
     * 没下载时越南语照旧只用字面打分。文件由 mirror-intimacy-ft.yml 放进模型镜像。
     */
    val INTIMACY_FT_JAVI = ModelPack(
        "intimacy-ft-javi", trKey("成人语境判断：越南语专用小模型"), 300,
        listOf(RemoteFile(RELEASE_MIRROR_BASE + "intimacy-ft-javi-q8_0.gguf", false, "intimacy-ft-javi-q8_0.gguf")),
        noteZh = trKey("基础模型 multilingual-e5-base，许可 MIT"),
    )

    /**
     * 中文、泰语用的“看上下文”打分小模型（D-013 第 6 项，me5s-asr1）：和默认那份同底模同设置，多训了“识别听错”的样子
     * （老台词录音的识别结果 + 识别混淆表改语料）。没进训练的台词上，中文从录音进入 干净/外放/嘈杂 86/66/65→94/75/70、
     * 泰语 31/15/16→32/20/18，普通误判 0、字幕误触发 0；英语、老挝语没变好，还用默认那份。
     * 只在语言组合含中文、泰语或老挝语时下载（老挝语 D-021 起也用它：贴近小声听乱的老挝文不再被打高分）；没下载时这几种语言入口照旧只用字面打分（和越南语那份一样）。用哪个模型写在 ft-meta.json（models.asr1、langs.zh/th/lo）。
     */
    val INTIMACY_FT_ASR = ModelPack(
        "intimacy-ft-asr1", trKey("成人语境判断：中文/泰语/老挝语听错容错小模型"), 130,
        listOf(RemoteFile(RELEASE_MIRROR_BASE + "intimacy-ft-asr1-q8_0.gguf", false, "intimacy-ft-asr1-q8_0.gguf")),
        noteZh = trKey("基础模型 multilingual-e5-small，许可 MIT"),
    )

    /** 全部打分模型包（ContextScorerLoader 按 GGUF 文件名找包；DownloadCenter 下载完后触发加载） */
    val INTIMACY_PACKS get() = listOf(INTIMACY_FT, INTIMACY_FT_JAVI, INTIMACY_FT_ASR)

    // 打分模型包不跟语言组合自动下载：自动进入成人语境的“自动档”（热度 + 打分小模型）已由亲密模式开关取代
    // （R52★ 用户 12-21：“非亲密模式下，日常对话，广播等，普通句子不要进入成人向”；关 = 只认本句明确成人话，开 = 从第一句起成人语境），
    // 原来的 AUTO_INTIMACY_TIER 开关一直关着，第三轮排查 G8 删掉。包仍留在“全部模型”里可手动下载，下载了照样加载（DownloadCenter → ContextScorerLoader）。

    // ---------------- 拍照翻译（D-001P）：文字检测 + 各文字的识别模型 ----------------
    // 由 .github/workflows/mirror-ocr-models.yml 从 Hugging Face 取原模型、转成 model.onnx + keys.txt + meta.json 打包放进模型镜像。
    // 实测（tests/ocr/ocr_bench.py，九语菜单/文档/合同模拟拍照）见 docs/acceptance/roadmap.md 第六节“拍照翻译”。

    private fun ocr(id: String, title: String, mb: Int, note: String) =
        ModelPack(id, title, mb, listOf(RemoteFile(RELEASE_MIRROR_BASE + "$id.tar.bz2", true, "$id.tar.bz2")), noteZh = note)

    /** 文字检测：PP-OCRv6 small（各种文字通用） */
    val OCR_DET = ocr("ocr-det-v6s", trKey("拍照翻译：找文字（PP-OCRv6）"), 9, trKey("百度飞桨 PP-OCRv6，许可 Apache-2.0"))
    /** 中文、日文、英文、马来文：PP-OCRv6 small 多语一体识别 */
    val OCR_REC_V6 = ocr("ocr-rec-v6", trKey("拍照翻译：认字·中日英马来（PP-OCRv6）"), 20, trKey("百度飞桨 PP-OCRv6，许可 Apache-2.0"))
    val OCR_REC_TH = ocr("ocr-rec-th", trKey("拍照翻译：认字·泰文（PP-OCRv5）"), 7, trKey("百度飞桨 PP-OCRv5 泰文，许可 Apache-2.0"))
    val OCR_REC_KO = ocr("ocr-rec-ko", trKey("拍照翻译：认字·韩文（PP-OCRv5）"), 12, trKey("百度飞桨 PP-OCRv5 韩文，许可 Apache-2.0"))
    val OCR_REC_HI = ocr("ocr-rec-hi", trKey("拍照翻译：认字·印地文（PP-OCRv5）"), 7, trKey("百度飞桨 PP-OCRv5 天城文，许可 Apache-2.0"))
    val OCR_REC_LO = ocr("ocr-rec-lo", trKey("拍照翻译：认字·老挝文（champaai）"), 9, trKey("champaai-lao-ocr，许可 Apache-2.0"))
    /** 泰文第二个识别模型（D-003P）：iApp OpenThai（PP-OCRv6 tiny 泰英专用），和 PP-OCRv5 泰文每行取把握大的，泰文字错 9.2%→5.9% */
    val OCR_REC_TH2 = ocr("ocr-rec-th2", trKey("拍照翻译：认字·泰文增强（OpenThai）"), 3, trKey("iApp OpenThai OCR，许可 Apache-2.0"))
    /** 韩文第二个识别模型（D-003P）：Qota-OCR（PP-OCRv6 small 加韩文），和 PP-OCRv5 韩文配对，韩文字错 5.3%→4.2% */
    val OCR_REC_KO2 = ocr("ocr-rec-ko2", trKey("拍照翻译：认字·韩文增强（Qota）"), 25, trKey("Qota-OCR，许可 Apache-2.0"))
    /** 越南文第二个识别模型（D-003P）：VieSVTR v7（胡志明市大学 UIT 实验室），和 AsterNet 配对，越南文难拍 15%→9% */
    val OCR_REC_VI2 = ocr("ocr-rec-vi2", trKey("拍照翻译：认字·越南文增强（VieSVTR）"), 29, trKey("VieSVTR v7，许可 CC BY-NC 4.0（非商用）"))
    /** 越南文：AsterNet（PP-OCRv6 字表缺一半带声调的越南字母，越南文字错率 13%→不到 1%） */
    val OCR_REC_VI = ocr("ocr-rec-vi", trKey("拍照翻译：认字·越南文（AsterNet）"), 40, trKey("AsterNet 越南文识别，许可 MIT"))

    /** D-010P：俄文（PP-OCRv6 西里尔文小号，metrika-labs 微调）、阿拉伯文（PP-OCRv5 阿拉伯文）；多语一体版没有这两种字母 */
    val OCR_REC_RU = ocr("ocr-rec-ru", trKey("拍照翻译：认字·俄文（PP-OCRv6 西里尔文）"), 12, trKey("metrika-labs PP-OCRv6 西里尔文，许可 Apache-2.0"))
    val OCR_REC_AR = ocr("ocr-rec-ar", trKey("拍照翻译：认字·阿拉伯文（PP-OCRv5）"), 8, trKey("百度飞桨 PP-OCRv5 阿拉伯文，许可 Apache-2.0"))
    val OCR_REC_PACKS get() = listOf(OCR_REC_V6, OCR_REC_VI, OCR_REC_TH, OCR_REC_KO, OCR_REC_HI, OCR_REC_LO, OCR_REC_TH2, OCR_REC_KO2, OCR_REC_VI2, OCR_REC_RU, OCR_REC_AR)

    /** 拍某种语言的文字要哪些包（找文字 + 认这种字 [+ 第二个识别模型：泰、韩、越，见 OcrEngine.altPackFor]） */
    /** 这对语言拍照翻译要用的全部认字模型（两边语言的都装，菜单/告示可能是任一边的文字）；用户 12-22“默认安好”，对话模型装好后自动下载 */
    fun photoPacksFor(langs: Collection<Lang>): List<ModelPack> = langs.flatMap { ocrPacksFor(it) }.distinctBy { it.id }

    fun ocrPacksFor(lang: Lang): List<ModelPack> =
        listOf(OCR_DET, OCR_REC_PACKS.first { it.id == com.offlinetranslator.app.ocr.OcrEngine.recPackFor(lang) }) +
            listOfNotNull(com.offlinetranslator.app.ocr.OcrEngine.altPackFor(lang)?.let { id -> OCR_REC_PACKS.first { it.id == id } })

    /** 两个档位的翻译模型包 id：放在不同目录、不同文件名，切换档位不用删另一个 */
    const val MT_ID = "mt"
    const val MT_HIGH_ID = "mt-7b"

    /** 是否离线翻译模型包（任一档位） */
    fun isMtPack(pack: ModelPack) = pack.id == MT_ID || pack.id == MT_HIGH_ID

    /**
     * 指定档位的离线翻译模型包，url 来自设置（Settings.mtModelUrlFor(tier)：用户自定义优先，否则该档位默认地址）。
     * - STANDARD：Hy-MT3-1.8B Q4_K_M（约 1.35 GB）；
     * - HIGH：Hy-MT3-7B 去审查版 heresy Q4_K_M（约 4.4 GB，12-18 起；之前是官方版 4.8 GB），加载前会检查可用内存，不足时退回标准档。
     * 目录里任意 .gguf 都可用（兼容旧版下载的 translator.gguf 和“从手机导入”的文件）。
     */
    fun mtPackFor(tier: QualityTier, url: String): ModelPack = when (tier) {
        QualityTier.STANDARD -> ModelPack(
            MT_ID, trKey("离线翻译（腾讯混元 Hy-MT3-1.8B）"), 1350,
            listOf(RemoteFile(url, false, "hy-mt3-1.8b.gguf")),
            noteZh = trKey("也可以在电脑上下载 GGUF 文件后，用“从手机导入”放进来"),
        )
        QualityTier.HIGH -> ModelPack(
            MT_HIGH_ID, trKey("离线翻译·高质量（腾讯混元 Hy-MT3-7B 去审查版）"), 4410,
            listOf(RemoteFile(url, false, "hy-mt3-7b.gguf")),
            noteZh = trKey("需要较大内存（建议 12GB 及以上的手机），内存不足时自动改用标准档翻译模型。也可以在电脑上下载 GGUF 文件后，用“从手机导入”放进来"),
        )
    }

    /** 官方版 Hy-MT3-7B Q4_K_M 的确切字节数：高质量档换成去审查版后，按它认出旧下载并删掉重下（用户自己导入的其他文件不动） */
    const val OFFICIAL_7B_BYTES = 5_145_531_232L

    /** 标准档离线翻译模型（保留旧接口，供未区分档位的调用方使用） */
    fun mtPack(url: String) = mtPackFor(QualityTier.STANDARD, url)

    fun asrPackFor(lang: Lang): ModelPack = asrPackFor(lang, QualityTier.STANDARD)

    /**
     * 边说边出草稿用的快模型：标准档那个。韩语、老挝语的 TinyASR 没下载或用不了时走 [usableAsrPackFor] 的退路——
     * 老挝语先老挝 FastConformer，最后才是出泰文的泰语 Zipformer（免得草稿先出一串泰文、定稿才换成老挝文，R94 同类问题）。
     * 普通话草稿原来用 SenseVoice（自带标点、内存小），A3（12-27）起和定稿一样用 [ASR_ZH_XM]：真人中文对话 442 句回放，
     * 停顿后换上准确版时改掉的字 386→185，草稿错字率 6.18%→5.02%，每次识别还快约三成；切段线盲评切坏分不出差别。
     * 小米不出标点，屏幕草稿照定稿一样过 ZhPunct（切段那条路不加标点）。高质量档没下小米时仍用 SenseVoice。
     * R96：中英日韩的专用快模型没下载（比如只用高质量档）→ SenseVoice 顶上，不至于整段没有草稿。
     */
    fun draftAsrPackFor(lang: Lang, installed: (ModelPack) -> Boolean): ModelPack =
        (com.offlinetranslator.app.lang.Langs.of(lang).draftAsrPack() ?: usableAsrPackFor(lang, QualityTier.STANDARD, installed))
            .let { if (!installed(it) && lang in SENSEVOICE_LANGS && installed(ASR_SENSEVOICE)) ASR_SENSEVOICE else it }

    /**
     * 换语言时内存里留哪些识别模型：这一对这一档该用的，加上 TinyASR 没下载时实际顶上的那几个（[usableAsrPackFor]），
     * 不然还没下 TinyASR 的人每换一次语言都要重新加载旧模型。
     */
    fun keepPacksFor(langs: Collection<Lang>, tier: QualityTier, installed: (ModelPack) -> Boolean): List<ModelPack> =
        (asrPacksFor(langs, tier) + asrExtrasFor(langs, tier) + langs.flatMap { l ->
            val p = usableAsrPackFor(l, tier, installed)
            listOfNotNull(p, quietAsrPackFor(l, p), noisyAsrPackFor(l, tier, p), draftAsrPackFor(l, installed))
        } + noisyModeWanted(langs, tier)).distinctBy { it.id }

    /**
     * 按档位选识别模型（按 FLEURS 真人录音实测结果）：
     * - STANDARD：中 = 小米 Zipformer（D-035L），韩 = SenseVoice，英 = VoxNexus 24M（D-010L），日 = HAAS 日语，越南语 = Zipformer 30M，泰语 = Zipformer 泰语；
     * - D-014L：韩语标准档吵时 Cohere 2.0 Nano（[noisyAsrPackFor]），高质量档一直用 Nano。
     * - HIGH：中 = Qwen3-ASR（D-014L 起安静时也用），韩 = Cohere 2.0 Nano，英 = Cohere Transcribe 2.0（D-002E，标准档吵时也用它；原 Parakeet Unified），日、越南语、泰语同标准档。
     * - D-001Y：韩语、老挝语两档主模型都是 TinyASR（韩语高质量档吵时仍换大号 Cohere）。
     * - 阿拉伯语标准档 = Cohere 2.0 Nano（D-001AR，和韩语、英语共用同一份包）；同题 2226 句真人录音词错约为 Omnilingual 300M 的一半、还更快。
     * - 西班牙语、葡萄牙语、法语、德语（12-29）两档先都用 [ASR_PARAKEET_V3]；语言模块的 asrPack 另选了的以模块为准
     *   （D-001SP：西、葡两档换 Cohere 2.0 Nano，见 lang/es/EsModule、lang/pt/PtModule）。
     * - 印尼语（12-29）和马来语共用 Omnilingual 两档；菲律宾语两档都用 [ASR_TL_FC]。
     * - 12-30 起新接的语言（土耳其、意大利、波斯、孟加拉、乌尔都）由各自语言模块的 asrPack 选，这张表不再加行。
     * 韩语 2026-12-15 从 Moonshine tiny 改成 SenseVoice（整链路测试真人录音：干净 8.8% vs 9.2%，手机外放 19.9% vs 60.5%，
     * 真实噪声 31.3% vs 68.0%；连说 4 句的长段 9.5% vs 11.3%，没有整句漏。Moonshine 一有底噪就大量乱出字）。
     * SenseVoice 本来就要下载（中文和自动判断语种都用它），韩语不用再多下 49 MB。
     */
    fun asrPackFor(lang: Lang, tier: QualityTier): ModelPack = com.offlinetranslator.app.lang.Langs.of(lang).asrPack(tier) ?: when (tier) {
        QualityTier.STANDARD -> when (lang) {
            Lang.ZH -> ASR_ZH_XM
            Lang.EN -> ASR_EN_VNX
            Lang.JA -> ASR_JA_HAAS15
            Lang.KO -> if (tinyBroken) ASR_SENSEVOICE else ASR_KO_TINY
            Lang.VI -> ASR_VI
            Lang.TH -> ASR_TH
            Lang.HI -> ASR_HI
            Lang.MS -> ASR_MS
            Lang.LO -> if (tinyBroken) ASR_LO else ASR_LO_TINY
            Lang.AR -> ASR_KO_COHERE_NANO   // D-001AR：和韩语、英语同一份 Nano（共用，不重复下载），language="ar"
            Lang.RU -> ASR_RU
            Lang.ES, Lang.PT, Lang.FR, Lang.DE -> ASR_PARAKEET_V3
            Lang.ID -> ASR_OMNI_300M
            Lang.TL -> ASR_TL_FC
            // 语言模块没另选、这里也没写的语言（新接入的）：Omnilingual（1600 多种语言）兜底
            else -> ASR_OMNI_300M
        }
        QualityTier.HIGH -> when (lang) {
            // 用户 12-28 同意：高质量档普通话也全程用小米。吵时 Qwen3-ASR 慢 12～16 倍，同一批 7797 句却不更准
            // （25 dB 切换 8.1/27.5/39.6 vs 全用小米 8.0/28.1/38.7，云端运行 51983133472）
            Lang.ZH -> ASR_ZH_XM
            Lang.EN -> if (en2b()) ASR_EN_COHERE else ASR_EN_COHERE_NANO
            Lang.JA -> ASR_JA_HAAS15
            Lang.KO -> if (tinyBroken) ASR_KO_COHERE_NANO else ASR_KO_TINY   // 吵时换大号，见 noisyAsrPackFor（用户 12-23：“吵的时候才用大号”）
            Lang.VI -> ASR_VI
            Lang.TH -> ASR_TH
            Lang.HI -> ASR_HI
            Lang.MS -> ASR_MS
            Lang.LO -> if (tinyBroken) ASR_LO else ASR_LO_TINY
            Lang.AR -> if (AR_USE_COHERE && !cohere2bBroken) ASR_AR_COHERE else ASR_KO_COHERE_NANO
            Lang.RU -> ASR_RU_HQ
            Lang.ES, Lang.PT, Lang.FR, Lang.DE -> ASR_PARAKEET_V3
            Lang.ID -> ASR_OMNI_1B
            Lang.TL -> ASR_TL_FC
            else -> ASR_OMNI_1B
        }
    }

    /**
     * 默认一起下、缺了有 SenseVoice 顶上的识别模型：高质量档英语正式识别用大号，草稿要快的 [ASR_EN_VNX]（22 MB，R96）；
     * 普通话的 [ASR_ZH_XM]（D-035L：标准档正式识别；高质量档录音安静时用它）。
     * 不放进 [packsFor]：那是必需清单，多一个包，老用户更新后一打开就变成“还差 1 个”、被带去模型页。
     */
    fun asrExtrasFor(langs: Collection<Lang>, tier: QualityTier): List<ModelPack> = buildList {
        if (Lang.EN in langs && tier == QualityTier.HIGH) add(ASR_EN_VNX)
        // D-035L：两档普通话都用小米（12-28 起高质量档也全程用它），两档都默认一起下
        if (Lang.ZH in langs) add(ASR_ZH_XM)
        if (Lang.LO in langs && !tinyBroken) add(ASR_LO_RESCUE)   // D-001T：老挝语没出字时再听用，两档都下
        langs.forEach { l -> com.offlinetranslator.app.lang.Langs.of(l).draftAsrPack()?.let { add(it) } }   // 语言模块自己定的草稿模型
        // D-004R：边说边出草稿一律用快速档那个模型（[draftAsrPackFor]）。高质量档主模型不同的语言（俄语、马来语、阿拉伯语等），
        // 以前高质量档不下快速档模型 → 草稿没模型、整段不出边说边出的字。按语言通用处理，不写语言名。
        // SenseVoice、别的语言高质量档主模型本来就在必需清单里，不放进来（放进来会被 [asrPacksFor] 从必需清单里剔掉）。
        if (tier == QualityTier.HIGH) {
            val mains = langs.map { asrPackFor(it, QualityTier.HIGH).id }.toSet()
            langs.forEach { l ->
                val d = asrPackFor(l, QualityTier.STANDARD)
                if (d.id !in mains && d.id != ASR_SENSEVOICE.id && none { it.id == d.id }) add(d)
            }
        }
        if (Lang.VI in langs) add(PUNCT_VI)   // D-001VN：越南语识别结果补标点，两档都下
    }

    /**
     * 换语言后这份识别器还留不留：模型包还要用，而且不是给已经换掉的那种语言建的（同一个包按语种各建一份，键是“包@语言”）。
     * R96：原来只看包名，英语换韩语时英语那份大号 Cohere（约 2 GB）还占着，再给韩语加载一份。
     */
    fun keepRecognizer(key: String, packs: Set<String>, langs: Collection<Lang>): Boolean =
        key.substringBefore('@') in packs && ('@' !in key || langs.any { it.code == key.substringAfter('@') })

    /**
     * 这组语言要下载的识别模型：每种语言的专用模型；只要含中/英/日之一，还要 SenseVoice
     * （自动模式用它判断语种，专用模型没装好时也用它兜底）。
     * 含老挝/印地/马来语，或越南语/泰语和中英日韩配对时，还要 Whisper 语种判断模型。
     */
    fun asrPacksFor(langs: Collection<Lang>, tier: QualityTier): List<ModelPack> {
        val list = linkedSetOf<ModelPack>()
        langs.forEach { list += asrPackFor(it, tier); quietAsrPackFor(it, asrPackFor(it, tier))?.let { q -> list += q } }
        if (Lang.EN in langs) {   // 标准档吵时 / 高质量档都用它（D-002E，原 Parakeet Unified）
            list += ASR_EN_COHERE_NANO   // D-004E：Nano 一直下载，2B 用不了时兜底
            if (en2b()) list += ASR_EN_COHERE
        }
        langs.forEach { l -> noisyAsrPackFor(l, tier, asrPackFor(l, tier))?.let { list += it } }   // D-014L 韩语吵时用的
        if (langs.any { it in SENSEVOICE_LANGS }) list += ASR_SENSEVOICE
        if (langs.any { it in WHISPER_LID_LANGS } || needsWhisperAssist(langs)) list += LID_WHISPER
        return list.filterNot { it in asrExtrasFor(langs, tier) }
    }

    /** 某档位用到的全部识别模型 */
    fun allAsrPacks(tier: QualityTier): List<ModelPack> = asrPacksFor(Lang.entries, tier)

    /**
     * 各语言的离线朗读模型（标准、高质量两档相同）；返回 null 表示使用手机系统朗读：
     * - 中文：Piper 小雅（未下载或加载失败时退回系统朗读）；
     * - 英语：nano-edge（D-002R）；没下载或加载失败时仍用 Supertonic（见 Speaker）；
     * - 泰语：MakHam（D-002R）；没下载或加载失败时退回系统朗读，手机没有泰语语音、又下载了可选的 [TTS_TH_MMS] 则用它（见 Speaker）。
     */
    fun ttsPackFor(lang: Lang): ModelPack? = com.offlinetranslator.app.lang.Langs.of(lang).ttsPack() ?: when (lang) {
        // 马来语：Supertonic 没有马来语，按印尼语（id）念，回听错误率 7.5%（MMS 马来语 24.5%）
        Lang.EN -> TTS_EN
        Lang.VI -> TTS_VI
        Lang.JA, Lang.KO, Lang.HI, Lang.MS, Lang.AR, Lang.RU, Lang.ES, Lang.PT, Lang.FR, Lang.DE, Lang.ID -> TTS_SUPERTONIC
        Lang.ZH -> TTS_ZH
        Lang.TH -> TTS_TH
        Lang.LO -> TTS_LO_MMS
        Lang.TL -> TTS_TL_MMS
        else -> null   // 12-30 起新接的语言由语言模块的 ttsPack 选
    }

    /**
     * 已下线的模型包目录（旧版本下载过），启动时清理掉以释放空间：
     * "tts-kokoro-zh" 是上一版中文 Kokoro 多语 v1.1 朗读模型（约 194 MB，实测太慢，已改回 Matcha "tts-zh"）；
     * "asr-vi" 是 2025-04-20 版越南语识别（已换成 30M 版 "asr-vi-30m"）；
     * "asr-en-parakeet-110m"、"asr-zh-firered" 实测不如 SenseVoice，已不再使用；
     * "asr-ja-parakeet"（Parakeet 0.6B 日语）连续对话里整句漏掉，2026-12-14 换成 HAAS 日语；
     * "asr-ko-moonshine"（Moonshine tiny 韩语）外放/底噪下错误率 60–70%，2026-12-15 韩语改用 SenseVoice。
     */
    /** 仓库 Release 里的模型镜像（.github/workflows/mirror-mt-model.yml 上传）。主下载源连续失败时自动改用 */
    const val RELEASE_MIRROR_BASE = "https://github.com/injjngg-lab/offline-translator/releases/download/model-mirror/"
    /** 已镜像的文件名（GitHub Release 单文件上限 2GB，7B 模型放不下） */
    val RELEASE_MIRRORED_FILES = setOf("Hy-MT3-1.8B-Q4_K_M.gguf", "Hy-MT2-1.8B-Q4_K_M.gguf", "Hy-MT2-1.8B-Q6_K.gguf")

    /** 上一版 App 下载的翻译模型文件名（Hy-MT2）。目录里有它们说明是旧模型，启动时删掉整个目录让用户下载 Hy-MT3 */
    val OBSOLETE_MT_FILES = setOf("hy-mt2-1.8b.gguf", "hy-mt2-7b.gguf")

    val OBSOLETE_PACK_IDS = listOf("tts-kokoro-zh", "asr-vi", "asr-en-parakeet-110m", "asr-zh-firered", "asr-ja-parakeet", "asr-ko-moonshine",
        "asr-en-parakeet-0.6b",   // D-002E：高质量档英语 Parakeet TDT 0.6B v2 换成 Parakeet Unified 0.6B
        "asr-ja-haas",            // D-013L：日语 HAAS v1.0 换成 v1.5
        "asr-ko-qwen3",           // 12-28：普通话高质量档 Qwen3-ASR 换成小米，没有语言再用它（省约 950 MB）
        "tts-zh")                 // D-001R：中文朗读 Matcha zh-en 换成 Piper 小雅（tts-zh-xiaoya）

    fun packsFor(langs: Collection<Lang>, mtUrl: String): List<ModelPack> =
        packsFor(langs, mtUrl, QualityTier.STANDARD)

    fun packsFor(langs: Collection<Lang>, mtUrl: String, tier: QualityTier): List<ModelPack> {
        val list = linkedSetOf(VAD)
        list += asrPacksFor(langs, tier)
        list += mtPackFor(tier, mtUrl)
        list += mtExtraPacksFor(langs)
        langs.forEach { l -> ttsPackFor(l)?.let { list += it } }
        return list.toList()
    }

    /**
     * 默认一起下载、但缺了不挡对话的包（R97，用户 12-25“同声传译模型默认下载好”）。
     * 耳机同传要的说话检测、识别、翻译、朗读都在 [packsFor] 里，只有“区分说话人”的声纹模型不在。
     * 不能加进 [packsFor]：老用户更新后会变成“还差 1 个模型”，一打开就被带去模型页。
     * 有 SenseVoice 顶上的识别模型（[asrExtrasFor]）同样处理。
     */
    fun defaultExtrasFor(diarize: Boolean, langs: Collection<Lang>, tier: QualityTier, installed: (ModelPack) -> Boolean): List<ModelPack> =
        ((if (diarize) listOf(SPEAKER) else emptyList()) + (if (Lang.ZH in langs) listOf(TURN_ZH) else emptyList()) + asrExtrasFor(langs, tier) + upgradesFor(langs, tier, installed) + laterPacksFor(langs, tier) + noisyModeWanted(langs, tier)).distinctBy { it.id }

    /**
     * 快速档里缺了照样能对话、先用起来再在后台补下的大件（清单第二轮 E9：先下最小的一套就能用）。
     * 中英快速档原来第一次要下约 5 GB 才能开始，挪出这些后约 2 GB：
     * - 英语/韩语吵时换的抗噪识别（Cohere Nano 约 0.5 GB、大号约 2.1 GB）：没下载时吵时也用快模型（[SpeechRecognizer] routed 已判断装没装）；
     * - 成人口语微调版翻译小模型：没下载时那些句子照旧交给混元；
     * - 日→中专用翻译小模型（D-002JP，两档都算）：没下载时日→中照旧用原来的小模型；
     * - 离线朗读：朗读默认关，没下载时用系统朗读。
     * 某种语言的主识别模型本身就是它们（阿拉伯语主模型是大号 Cohere）时不挪。只管快速档，高质量档照旧。
     */
    fun laterPacksFor(langs: Collection<Lang>, tier: QualityTier): List<ModelPack> {
        // D-002JP：日→中专用小模型缺了照旧用原来的小模型翻，两档都不挡对话（老用户更新后不会被带去模型页），后台补下
        if (tier != QualityTier.STANDARD) return mtExtraPacksFor(langs).filter { it.id == MT_PLAMO.id }
        val primary = langs.map { asrPackFor(it, tier).id }.toSet()
        val asr = asrPacksFor(langs, tier).filter { (it.id == ASR_EN_COHERE_NANO.id || it.id == ASR_EN_COHERE.id) && it.id !in primary }
        val mt = mtExtraPacksFor(langs).filter { it.id == MT_VNX.id || it.id == MT_PLAMO.id }
        val tts = langs.mapNotNull { ttsPackFor(it) }
        return (asr + mt + tts).distinctBy { it.id }
    }

    /**
     * 必需清单里还没装、但手机上有旧模型顶着的包（D-001Y）：韩语、老挝语换成 TinyASR 后，老用户更新完先用旧模型照常说话，
     * 新模型在后台自动补下（[defaultExtrasFor]），不挡对话、不带去模型页。一个旧模型都没有的新用户照样算必需。
     */
    fun upgradesFor(langs: Collection<Lang>, tier: QualityTier, installed: (ModelPack) -> Boolean): List<ModelPack> =
        langs.distinct().mapNotNull { l ->
            asrPackFor(l, tier).takeIf { asrKind(it) == AsrKind.TINY && !installed(it) && installed(usableAsrPackFor(l, tier, installed)) }
        }

    /** 缺了就没法对话的包：[packsFor] 里没装的，去掉有旧模型顶着的（[upgradesFor]） */
    fun missingFor(langs: Collection<Lang>, mtUrl: String, tier: QualityTier, installed: (ModelPack) -> Boolean): List<ModelPack> {
        val later = (upgradesFor(langs, tier, installed) + laterPacksFor(langs, tier)).map { it.id }.toSet()
        return packsFor(langs, mtUrl, tier).filterNot { installed(it) || it.id in later }
    }

    /**
     * 换语言后用不到的模型（清单第十节 M9，一键清理）：[candidates] 里已经下载、但当前这对语言两个档位都用不上的。
     * 留下的：两档的必需包和默认一起下的包（含旁听分人）、TinyASR 等用不了时顶上的旧模型、草稿模型、拍照认字包；
     * SenseVoice 和说话检测什么语言都要用（语种判断、韩语补听、中文漏字复核），一律不删。
     */
    fun unusedInstalled(candidates: List<ModelPack>, langs: Collection<Lang>, mtUrlFor: (QualityTier) -> String,
                        installed: (ModelPack) -> Boolean): List<ModelPack> {
        val keep = HashSet<String>()
        keep += VAD.id; keep += ASR_SENSEVOICE.id
        for (t in QualityTier.entries) {
            packsFor(langs, mtUrlFor(t), t).forEach { keep += it.id }
            defaultExtrasFor(true, langs, t, installed).forEach { keep += it.id }
            langs.forEach { l -> keep += usableAsrPackFor(l, t, installed).id }
        }
        langs.forEach { l -> keep += draftAsrPackFor(l, installed).id }
        photoPacksFor(langs).forEach { keep += it.id }
        return candidates.distinctBy { it.id }.filter { it.id !in keep && installed(it) }
    }

    /** 已被 TinyASR 代替、平时不再下载的老挝语旧模型：手机里还有就列在模型页，用户能自己删（不自动删：TinyASR 用不了时还要靠它们） */
    val REPLACED_PACKS: List<ModelPack> get() = listOf(ASR_LO, ASR_LO_QUIET, ASR_LO_FC)

    /** 后台自动补下时该下哪些：装好的、用户自己删掉的、这次点了暂停的都不碰 */
    fun autoPicks(packs: List<ModelPack>, installed: (ModelPack) -> Boolean, removed: Set<String>, paused: Set<String>): List<ModelPack> =
        packs.distinctBy { it.id }.filterNot { it.id in removed || it.id in paused || installed(it) }

    fun allPacks(mtUrl: String) = allPacks(mtUrl, QualityTier.STANDARD)

    /** 某档位的全部模型包（不同档位的识别、翻译模型不同）；末尾的 [TTS_TH_MMS]、[TTS_TH_M] 是可选下载；[MT_LO] 约 2.5 GB、[MT_PLAMO] 约 0.6 GB、[MT_VNX] 门控转存，都不进 CI 模型清单 */
    fun allPacks(mtUrl: String, tier: QualityTier): List<ModelPack> =
        listOf(VAD) + (allAsrPacks(tier) + asrExtrasFor(Lang.entries, tier)).distinctBy { it.id } + listOf(mtPackFor(tier, mtUrl), MT_LO, MT_PLAMO, MT_VNX, MT_VNX_BASE, INTIMACY_FT, INTIMACY_FT_JAVI, INTIMACY_FT_ASR, TTS_SUPERTONIC, TTS_EN, TTS_VI, TTS_ZH, TTS_TH, TTS_LO_MMS, TTS_TL_MMS, TTS_FA_MMS, TTS_BN_MMS, TTS_UR_MMS, TTS_TH_MMS, TTS_TH_M, SPEAKER, TURN_ZH, DENOISE_DPDF)
}
