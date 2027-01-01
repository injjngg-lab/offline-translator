"""App 识别链路的 Python 对照实现（整链路测试用）：收音切段、各语种/档位用哪个识别模型、识别后处理、自动模式判断语种。

逐条对应 App 的 Kotlin 代码（改了一边必须改另一边，check_gates.py 的 G-mirror 会查；
app/src/test/resources/asr_post_expected.json 由 gen_asr_post_expected.py 生成，AsrPostMirrorTest 核对）：
  - vad_segments          ← audio/AudioCapture.kt（Silero 门槛 0.5、停顿 1.0 秒、最短 0.25 秒、最长 25 秒）+ audio/PreRoll.kt（往前补 1 秒）
  - gate_bounds / loudness_gate ← asr/AudioGate.kt（识别前切段首段尾的旁人说话；SpeechRecognizer 识别和语种判断都用切过的，信噪比用原段）
  - ASR_PACKS / pack_for  ← model/ModelCatalog.kt asrPackFor（标准档 / 高质量档）
  - cleanup               ← asr/SpeechRecognizer.kt cleanup
  - english_fix           ← asr/EnglishAsrFixer.kt
  - pick_lang / pick_lang_whisper / is_unclear / has_arabic_script ← asr/SpeechRecognizer.kt
  - join_recognized       ← core/SpeechHold.kt joinRecognized / join
中文同音纠错用 tests/bench/zh_correct.py（与 ChineseHomophoneFixer 已有镜像核对）。
"""
import os
import re
import sys
import unicodedata
from pathlib import Path

import numpy as np

SR = 16000
HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "bench"))
import zh_numbers  # noqa: E402  （中文数字统一成阿拉伯数字，和 App 的 asr/ZhNumbers.kt 同一套）

# ---------------------------------------------------------------- 识别模型（ModelCatalog.asrPackFor）
# 目录名 = k2-fsa/sherpa-onnx releases asr-models 下的压缩包名（去掉 .tar.bz2）
M_SENSEVOICE = "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17"
M_PARAKEET_EN = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8"
M_HAAS_JA = "sherpa-onnx-nemo-haas-ja-v1.0-int8"
M_MOONSHINE_KO = "sherpa-onnx-moonshine-tiny-ko-quantized-2026-02-27"
M_XASR_ZH = "sherpa-onnx-x-asr-zipformer-transducer-zh-en-punct-int8-2026-06-03"   # D-035L 候选：普通话快速档（X-ASR 中英离线版）
M_XM_ZH = "xm-zip-xlarge-b1"   # 普通话标准档（D-035L，App: ModelCatalog.ASR_ZH_XM）：小米 Zipformer 特大 CTC，按通道 int8 + “不出字”减 1（ctc_pack.py），标点另用 zh_punct.py
PUNCT_ZH = "sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2024-04-12-int8"
K2_PUNCT = "https://github.com/k2-fsa/sherpa-onnx/releases/download/punctuation-models"
M_ZIP_VI = "sherpa-onnx-zipformer-vi-30M-int8-2026-02-09"
M_ZIP_TH = "sherpa-onnx-zipformer-thai-2024-06-20"
M_OMNI_300M = "sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05"
M_OMNI_1B = "sherpa-onnx-omnilingual-asr-1600-languages-1B-ctc-v2-int8-2026-02-05"
M_WHISPER_LID = "sherpa-onnx-whisper-base"
M_QWEN3_ASR = "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25"   # App: ModelCatalog.ASR_KO_QWEN3（D-011L 起普通话高质量档用）
# 本仓库 release speech-e2e 里打包的（hims_asr.py pack）：解开的目录名 = 下面的名字（D-006L，12-15）
M_CHAOPHRAYA_TH = "chaophraya-th"
M_INDIC_HI = "indicconf-hi"
M_FASTCONF_ES = "sherpa-onnx-nemo-fast-conformer-transducer-es-1424-int8"   # D-001SP 西语草稿/切段（App: ModelCatalog.ASR_ES_FASTCONF）
# 12-30 第一拨扩充语言（App: ModelCatalog.ASR_TR_KULAK / ASR_FA_KOOCHIK / ASR_BN_IC / ASR_UR_IC，model-mirror 的 asr-<名字>.tar.bz2，
# 工作流 mirror-wave1-models.yml 转存）：土耳其 NeMo 转写器，波斯/孟加拉/乌尔都 NeMo CTC
M_TR_KULAK, M_FA_KOOCHIK, M_BN_IC, M_UR_IC = "tr-kulak", "fa-koochik", "bn-ic120", "ur-ic120"
WAVE1_MIRROR = {M_TR_KULAK, M_FA_KOOCHIK, M_BN_IC, M_UR_IC}
M_PARAKEET_V3 = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8"   # 12-29 西葡法德共用（App: ModelCatalog.ASR_PARAKEET_V3，sherpa 官方 int8 包）
M_MS = "ms-scicom"   # D-001HM 马来语两档（App: ModelCatalog.ASR_MS，release speech-e2e 的 asr-ms-scicom.tar.bz2，Zipformer 转写器）
M_RU, M_RU_HQ = "ru-gigaam4", "ru-gigaml2"   # D-001R 俄语两档（App: ModelCatalog.ASR_RU / ASR_RU_HQ，release speech-e2e 的 asr-<名字>.tar.bz2）
E2E_RELEASE = "https://github.com/injjngg-lab/offline-translator/releases/download/speech-e2e"
K2_ASR = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"


def model_url(name):
    """模型包下载地址（与 ModelCatalog 一致：k2 官方包 / 本仓库 speech-e2e release 的 asr-<名字>.tar.bz2）；
    HF 候选返回 hf:<仓库/子目录>（工作流用 hims_asr.fetch_hf 带 HF_TOKEN 下载）"""
    if name in HF_CANDS:
        return "hf:" + HF_CANDS[name]
    if name == M_TL_FC or name in WAVE1_MIRROR:
        return f"{E2E_RELEASE.rsplit('/', 1)[0]}/model-mirror/asr-{name}.tar.bz2"
    if name in (M_TINY_KO, M_TINY_LO):
        return f"{E2E_RELEASE.rsplit('/', 1)[0]}/model-mirror/{name}.tar.bz2"
    if name.startswith("sv-"):   # D-012L W5：Kaggle 微调的 SenseVoice（kaggle-train-zh.yml 传到 release kaggle-ft，文件名 <产物名>-<包名>）
        return f"{E2E_RELEASE.rsplit('/', 1)[0]}/kaggle-ft/{os.environ.get('E2E_FT_TAG', 'svzh-ft1')}-{name}.tar.bz2"
    if name in (M_CHAOPHRAYA_TH, M_INDIC_HI, M_RU, M_RU_HQ, M_MS) or name in OMNI_CANDS or name in REL_NEMO_CANDS:
        return f"{E2E_RELEASE}/asr-{name}.tar.bz2"
    return f"{K2_ASR}/{name}.tar.bz2"


# 英语标准档 D-010L：默认“自动”= 够安静用 VoxNexus-en（App: ModelCatalog.ASR_EN_VNX，model-mirror 转存；这里从 HF 带 HF_TOKEN 下，
# 同一份文件），很吵用抗噪模型（见下面 QUIET_TIER 的 ("en", "standard")，App: ModelCatalog.useEnFast / EN_FAST_MIN_SNR_DB）。
# D-002E：抗噪模型从 SenseVoice 换成 Parakeet Unified 0.6B（App: ModelCatalog.ASR_EN_UNIFIED / noisyEnPack），高质量档英语也用它（原 v2）。
M_PK_UNIFIED_EN = "pk-unified-en"
# D-002E 再换：抗噪 / 高质量档英语都用 Cohere Transcribe 2.0（App: ModelCatalog.ASR_EN_COHERE = 阿拉伯语同一份文件，language="en"；
# 没下载时 App 退回 Unified）。注意这里没做 App 的 CohereCap 截断重解，量出来的 Cohere 只会比 App 差不会更好。
# 12-22 真机闪退：2B 包的 4 位权重（MatMulNBits）在 arm64 上 ORT 1.28.2 预打包时崩（cohere-arm.yml 复现），
# App 已用 EN_USE_COHERE=false 退回 Unified → 这里两档英语跟着退回 Unified。Nano 包（cohere2nano-en）arm64 不崩，是下一个候选。
M_COHERE2_EN = "cohere2-en"
M_COHERE2NANO_EN = "cohere2nano-en"   # D-004E：2B 加载崩过时的兜底（App: ModelCatalog.ASR_EN_COHERE_NANO）
# D-004E：App 识别库改配 onnxruntime 1.32 后 2B 在 arm64 不崩，两档英语抗噪 / 高质量档回到 2B（App: ModelCatalog.ASR_EN_COHERE，EN_USE_COHERE=true）
M_HAAS15_JA = "haas15-ja"   # D-013L 日语换 HAAS v1.5（App: ModelCatalog.ASR_JA_HAAS15，model-mirror 转存）
# D-001Y：韩语、老挝语换 TinyASR（App: ModelCatalog.ASR_KO_TINY / ASR_LO_TINY，release model-mirror 的 <名字>.tar.bz2；
# 要环境变量 TINYASR_LIB 指向 libtinyasr.so，见 hims_asr_tiny.py）。换回原来的模型做对照：E2E_ASR_TINY=0
M_TINY_KO, M_TINY_LO = "asr-tiny-ko", "asr-tiny-thlo"
TINY_ON = os.environ.get("E2E_ASR_TINY", "1") != "0"
ASR_PACKS = {
    "standard": {"zh": M_XM_ZH, "en": M_COHERE2_EN, "ja": M_HAAS15_JA, "ko": "cohere2nano-ko", "vi": M_ZIP_VI,
                 "th": M_CHAOPHRAYA_TH, "hi": M_INDIC_HI, "ms": M_MS, "lo": "fastconf-lao", "ru": M_RU,
                 "es": "cohere2nano-es", "pt": "cohere2nano-pt", "fr": "cohere2nano-fr", "de": "cohere2nano-de",
                 "id": M_OMNI_300M, "tl": "fastconf-tl",
                 # 12-30 第一拨扩充语言（App: lang/<代码>/XxModule.asrPack，两档相同）
                 "tr": M_TR_KULAK, "it": M_PARAKEET_V3, "fa": M_FA_KOOCHIK, "bn": M_BN_IC, "ur": M_UR_IC},
    "high": {"zh": M_XM_ZH, "en": M_COHERE2_EN, "ja": M_HAAS15_JA, "ko": "cohere2-ko", "vi": "cohere2-vi",
             "th": M_CHAOPHRAYA_TH, "hi": M_INDIC_HI, "ms": M_MS, "lo": "fastconf-lao", "ru": M_RU_HQ,
             "es": "cohere2nano-es", "pt": "cohere2nano-pt", "fr": "cohere2nano-fr", "de": "cohere2nano-de",
             "id": M_OMNI_1B, "tl": "fastconf-tl",
             "tr": M_TR_KULAK, "it": M_PARAKEET_V3, "fa": M_FA_KOOCHIK, "bn": M_BN_IC, "ur": M_UR_IC},
}   # D-001SP：西、葡两档 Cohere 2.0 Nano（App: lang/es/EsModule.asrPack、lang/pt/PtModule.asrPack）
if TINY_ON:   # 韩语高质量档主模型仍写大号 Cohere（吵时用），安静时 TinyASR 在下面 QUIET_TIER
    ASR_PACKS["standard"].update(ko=M_TINY_KO, lo=M_TINY_LO)
    ASR_PACKS["high"].update(lo=M_TINY_LO)
# 实验用：E2E_ASR_OVERRIDE="lo:omni300-laoft,…" 临时把某语言两档识别换成 speech-e2e release 里的候选包
# （只给整链路测试比较候选用，App 不读；候选包是 hims_asr.py pack 打的 Omnilingual CTC 格式）。
OMNI_CANDS = {"omni300-laoft", "omni300-laoft-qc", "chanpaai-sherpa"}
# D-016L：老挝 FastConformer（hims_asr.py pack 打的 NeMo 转写器包，release speech-e2e 的 asr-fastconf-lao.tar.bz2）。
# 用户 12-23：安静保留现用（Omni 老挝微调），吵时可换它，先测 → d016l-lo-fc 过关，已是老挝语不够安静那一路的默认
# （App: ModelCatalog.ASR_LO_FC / noisyAsrPackFor；安静那路由 QUIET_PACKS 管）。回到旧的泰语 Zipformer：E2E_ASR_OVERRIDE="lo:sherpa-onnx-zipformer-thai-2024-06-20"。
M_LO_RESCUE = "phon-fc-lao"   # App: ModelCatalog.ASR_LO_RESCUE（D-001T 老挝语没出字时再听用）
M_TL_FC = "fastconf-tl"   # D-001IT 菲律宾语（App: ModelCatalog.ASR_TL_FC，model-mirror 的 asr-fastconf-tl.tar.bz2，只有编码器是 int8）
REL_NEMO_CANDS = {"fastconf-lao", M_LO_RESCUE, M_TL_FC}
# D-010L：HF 上的 Zipformer 转写器候选（VoxNexus，门控，CI 用 HF_TOKEN），按普通 transducer 加载。
# hims_asr 同 1000 句英语：VoxNexus-en 日常 22.0 / RTF 0.017 vs 标准档 SenseVoice 24.4 / 0.036 → 进整链路比。
EN_VNX_BEAM = 4   # D-001E：VoxNexus 英语束宽（ModelCatalog.EN_VNX_BEAM 同值）
HF_CANDS = {"voxnexus-en": "voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8",
            "voxnexus-zh": "voxnexusai/VoxNexus-ASR-zh-28M-v1/offline-int8",
            # D-002E 候选：吵时换 NVIDIA Parakeet Unified 英语 0.6B（hims 真人 嘈杂 41.2 vs VoxNexus 束宽4 44.8，RTF 0.055）
            "pk-unified-en": "csukuangfj2/sherpa-onnx-nemo-parakeet-unified-en-0.6b-int8-non-streaming",
            # D-013L：日语 HAAS v1.5（hims run 50854088788 日常 21.4→20.2、外放 31.8→25.5、嘈杂 43.9→37.1，实时率 0.084→0.040）
            "haas15-ja": "sakurasui/Haas-ja-v1.5-sherpa-onnx-int8"}
# D-002E 热词实验：同一份 Unified 加英语成人词热词（束宽 4，hotwords_score 1.0；包里没 bpe.vocab，按 tokens.txt 造）
HF_CANDS[M_XASR_ZH] = "csukuangfj2/" + M_XASR_ZH   # D-035L
HF_CANDS[M_XM_ZH] = "pkufool/zipformer-xlarge"
HF_CANDS["pk-unified-hw-en"] = HF_CANDS["pk-unified-en"]
NEMO_HF_CANDS = {"pk-unified-en", "pk-unified-hw-en", "haas15-ja"}   # HF 候选里按 NeMo transducer（TDT）加载的
NEMO_FEAT128 = {"haas15-ja"}   # 128 维梅尔特征（App: ModelCatalog.ASR_JA_HAAS15 的 featureDim）
# D-002E 候选：Cohere Transcribe 2.0（2B，App 阿拉伯语同一份 sherpa int8）。hims 真人 1000 句 13.9/20.6/32.9 vs Unified 15.8/27.9/41.3
HF_CANDS["cohere2-en"] = "sakurasui/cohere-transcribe-2.0-sherpa-onnx-int8"
# D-004E：Cohere 2.0 Nano 英语（同一份 Sporer 包；App 里是 2B 用不了时的兜底，hims 14.9/25.6/38.3 vs Unified 15.8/27.5/41.2）
HF_CANDS["cohere2nano-en"] = "Sporer/sherpa-onnx-cohere-transcribe-2.0-nano-int8"
# D-014L：韩语 / 越南语也用 Cohere 2.0（同一份文件，language 按名字末尾的语言传）；韩语标准档用 Nano（450M，Sporer 转的同格式包）。
# hims 真人（run 50931485330 / 50857303134，干净/外放/嘈杂）：韩 SenseVoice 8.9/21.3/34.3 → Cohere 5.5/10.8/23.4、Nano 6.7/16.3/30.4；
# 越 Zipformer 10.3/21.4/34.8 → Cohere 10.8/13.1/26.0（安静时不如 Zipformer，所以只在吵时用）
HF_CANDS["cohere2-ko"] = HF_CANDS["cohere2-vi"] = HF_CANDS["cohere2-en"]
HF_CANDS["cohere2nano-ko"] = "Sporer/sherpa-onnx-cohere-transcribe-2.0-nano-int8"
HF_CANDS["cohere2nano-es"] = HF_CANDS["cohere2nano-pt"] = HF_CANDS["cohere2nano-ko"]   # D-001SP 西、葡
HF_CANDS["cohere2nano-fr"] = HF_CANDS["cohere2nano-de"] = HF_CANDS["cohere2nano-ko"]   # D-001FD 法、德
COHERE_HF_CANDS = {"cohere2-en", "cohere2-ko", "cohere2-vi", "cohere2nano-ko", "cohere2nano-en", "cohere2nano-es", "cohere2nano-pt", "cohere2nano-fr", "cohere2nano-de"}
HF_INC_COHERE = [r"^encoder\.onnx(\.data)?$", r"^decoder\.onnx(\.data)?$", r"tokens\.txt$"]
HF_INC = [r"^encoder.*\.onnx$", r"^decoder.*\.onnx$", r"^joiner.*\.onnx$", r"tokens\.txt$"]


def hf_inc(name):
    """HF 候选要下的文件（Cohere 是 encoder/decoder.onnx + 外置权重 .data，没有 joiner）"""
    if name == M_XM_ZH:   # 12-29：HF 上游包现在解出来整句只剩“because”，改从 App 同一份 release 取（见 finish_pack），这里只拿说明文件
        return [r"^README\.md$"]
    return HF_INC_COHERE if name in COHERE_HF_CANDS else HF_INC


def finish_pack(name, d):
    """下完以后还要加工的包（工作流和本地都调）：小米特大直接取 App 用的同一份（release asr-zh-xiaomi-b1：按通道 int8 +
    “不出字”减 1 + 标点模型）。12-29 起 HF 上游 pkufool/zipformer-xlarge 自己现压的包整句只出“because”（云端运行 52493383461），
    不再从 HF 现压，测的也正好是手机上那一份。"""
    d = Path(d)
    if name != M_XM_ZH:
        return
    import urllib.request
    d.mkdir(parents=True, exist_ok=True)
    (d / "ctc.onnx").unlink(missing_ok=True)
    base = f"{E2E_RELEASE.rsplit('/', 1)[0]}/asr-zh-xiaomi-b1"
    for f in ("ctc.int8.onnx", "tokens.txt", "punct.int8.onnx", "punct-vocab.txt"):
        if not (d / f).exists():
            with urllib.request.urlopen(f"{base}/{f}", timeout=900) as r, open(d / f, "wb") as o:
                while chunk := r.read(1 << 20):
                    o.write(chunk)


# 写法：lo:omni300-laoft（两档都换）或 en:standard=voxnexus-en（只换一档）
for _kv in filter(None, os.environ.get("E2E_ASR_OVERRIDE", "").split(",")):
    _l, _m = _kv.split(":", 1)
    if "=" in _m:
        _t, _m = _m.split("=", 1)
        ASR_PACKS[_t][_l] = _m
    else:
        ASR_PACKS["standard"][_l] = ASR_PACKS["high"][_l] = _m
# D-007L：老挝语安静时改用老挝文识别新模型（Omni 300M 老挝微调，输出老挝文），估出信噪比低于门槛仍用泰语 Zipformer。
# 实测（run 49774363862，FLEURS 老挝 100 句 × 三条件，识别后翻中文 COMET）：71.3/62.5/54.6 → 75.6/62.4/54.1（门槛 30 dB）。
# App 同款：ModelCatalog.ASR_LO_QUIET + SpeechRecognizer.recognize（AudioSnr.estimate）。E2E_LO_QUIET=0 关掉（对照用）。
M_OMNI_LO = "omni300-laoft"
QUIET_PACKS = {"lo": M_OMNI_LO} if os.environ.get("E2E_LO_QUIET", "1") != "0" and not TINY_ON else {}
QUIET_SNR_DB = 25.0   # D-017L 重扫 22→25，且放大前信噪比也要够（quiet_enough）；App: ModelCatalog.QUIET_SNR_DB
QUIET_RAW_MIN_DB = 32.0   # App: ModelCatalog.QUIET_RAW_MIN_DB
# D-010L：安静时换模型按档位、按语言给门槛。QUIET_TIER[(语言, 档位)] = (安静时用的包, 门槛 dB)；
# 老挝语两档都按上面的 QUIET_PACKS（30 dB）；实验用 E2E_QUIET="en:standard=voxnexus-en@25"（只换这一档，录音安静时才用）。
QUIET_TIER = {(l, t): (p, QUIET_SNR_DB) for l, p in QUIET_PACKS.items() for t in ("standard", "high")}
EN_FAST_MIN_SNR_DB = 25.0   # App: ModelCatalog.EN_FAST_MIN_SNR_DB（D-005E 用户 12-23“吵的判定条件高一点”：30→25，明显吵才换 2B）
if os.environ.get("E2E_EN_FAST", "auto") == "auto":
    QUIET_TIER[("en", "standard")] = ("voxnexus-en", EN_FAST_MIN_SNR_DB)
# D-011L：普通话高质量档 Qwen3-ASR（每种条件都比 SenseVoice 准，慢 6.5 倍），录音安静（≥25 dB）时用 SenseVoice 省时间
# （d011l-zh-noisy 扫门槛：真人 9.47/23.27/36.61 vs 全 Qwen3 8.27/22.83/36.28、全 SenseVoice 9.76/24.83/37.96）。App: ModelCatalog.ZH_HIGH_QUIET_SNR_DB
# D-014L 试过 float("inf")（一直 Qwen3，d014l-zh-high）：真人干净 10.2→8.7，但合成干净关键信息 85→81%（成人词同音错、数字写汉字）→ 保留 25
ZH_HIGH_QUIET_SNR_DB = 25.0
# D-035L 收尾（d035l-zh-high-quiet，7797 句）：安静时用的模型 SenseVoice → 小米 Zipformer，门槛仍 25 dB。
# 真人 干净/外放/嘈杂：全 Qwen3 8.78/27.72/39.99 → 25 dB 换小米 8.08/27.54/39.60；合成 6.05/16.14/30.89 → 4.75/17.04/30.40。App: SpeechRecognizer.routed
# 12-28：普通话高质量档也全程用小米（App: ModelCatalog.asrPackFor），不再按噪声切 Qwen3-ASR
# D-014L：韩语标准档安静时用 SenseVoice（快）、吵时 Cohere Nano；越南语两档安静时用 Zipformer（安静时它更准也更快）、吵时 Cohere。
# App: ModelCatalog.KO_FAST_MIN_SNR_DB / VI_FAST_MIN_SNR_DB（门槛按 quiet_sweep 定）
# 用户 12-23“吵的判定条件高一点”：30 → 25（数字见 ModelCatalog.KO_FAST_MIN_SNR_DB 注释）
KO_FAST_MIN_SNR_DB = 25.0
VI_FAST_MIN_SNR_DB = 25.0
if not TINY_ON:   # D-001Y：韩语标准档一直用 TinyASR，不用按噪声换
    QUIET_TIER[("ko", "standard")] = (M_SENSEVOICE, KO_FAST_MIN_SNR_DB)
# D-016L（用户 12-23“吵的时候才用大号”）：韩语高质量档安静时 Nano，吵时大号 Cohere（App: ModelCatalog.noisyAsrPackFor）
QUIET_TIER[("ko", "high")] = (M_TINY_KO if TINY_ON else "cohere2nano-ko", KO_FAST_MIN_SNR_DB)
# D-016L：越南语高质量档安静时 Zipformer、吵时大号 Cohere（d016l-vi-2b 扫门槛定 30 dB）
QUIET_TIER[("vi", "high")] = (M_ZIP_VI, VI_FAST_MIN_SNR_DB)
# 12-22：Cohere 2B 包在 arm64（手机）一加载就崩（英语线复现，ORT 1.28.2 MatMulNBits），Nano 不崩 → 韩语两档只用 Nano，越南语不换
# D-016L：识别库换 ORT 1.32 后 2B 在 arm64 用韩/越录音验过 → 韩语高质量档用 2B（App: ModelCatalog.ASR_KO_COHERE，没下载退 Nano）；标准档不变
for _kv in filter(None, os.environ.get("E2E_QUIET", "").split(",")):
    _l, _m = _kv.split(":", 1)
    _t, _m = _m.split("=", 1)
    _p, _db = (_m.split("@", 1) + [str(QUIET_SNR_DB)])[:2]
    QUIET_TIER[(_l, _t)] = (_p, float(_db))
# D-016L：很吵时“几个快模型互相裁判”（用户 12-23：快速档不许慢三倍；推不动先查资料）。
# ENSEMBLE[(语言, 档位)] = (第二个模型, 裁判模型, 门槛 dB)：这一段估出的信噪比低于门槛（或估不出）时，主模型和第二个模型各识别一遍，
# 谁的文字离裁判模型的结果近用谁，一样近用主模型。识别候选实测每条件 2000 句（去方言）：SenseVoice 13.4/33.0/47.3 →
# VoxNexus 中文 + SenseVoice 2025 裁判 13.1/29.9/44.6、Paraformer 裁判 12.9/30.4/44.7（Qwen3 11.3/27.6/43.0）。
# 实验开关 E2E_ENSEMBLE="zh:standard=voxnexus-zh|<裁判包>@25"；App 还没接（整链路过关后再接）。
M_SV2025 = "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09"
M_PARAFORMER_ZH = "sherpa-onnx-paraformer-zh-int8-2025-10-07"
ENSEMBLE = {}
for _kv in filter(None, os.environ.get("E2E_ENSEMBLE", "").split(",")):
    _l, _m = _kv.split(":", 1)
    _t, _m = _m.split("=", 1)
    _m, _db = (_m.split("@", 1) + ["25"])[:2]
    _alt, _judge = _m.split("|", 1)
    ENSEMBLE[(_l, _t)] = (_alt, _judge, float(_db))


def ens_norm(text):
    """互相裁判比较用：只留字母、数字（去标点空格、全角转半角、转小写）"""
    import unicodedata
    return "".join(c for c in unicodedata.normalize("NFKC", text or "").lower() if unicodedata.category(c)[0] in "LN")


def _edit(a, b):
    prev = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i]
        for j, y in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[-1] + 1, prev[j - 1] + (x != y)))
        prev = cur
    return prev[-1]


def ensemble_pick(main, alt, judge):
    """主模型 / 第二个模型的文字里选一个：返回 0（主）或 1（第二个）。空的不选。
    D-016L 整链路（d016l-zh-ens 逐段结果离线比）定的规则：三份文字里先找“最居中”的（到另外两份的编辑距离之和最小，
    一样时主模型优先）；居中的是主模型或第二个模型就用它；居中的是裁判（它不带标点，不直接用）时，用主/第二个里离裁判近的，
    一样近用主模型。比“只看谁离裁判近”稳：贴着手机小声说时第二个模型常出错，旧规则 11.1→14.5%，新规则 10.9%。"""
    m, a, j = ens_norm(main), ens_norm(alt), ens_norm(judge)
    if not a:
        return 0
    if not m:
        return 1 if j else 0   # 主模型没出字、裁判出了字才信第二个
    ma, mj, aj = _edit(m, a), _edit(m, j), _edit(a, j)
    dm, da, dj = ma + mj, ma + aj, mj + aj
    if dm <= da and dm <= dj:
        return 0
    if da <= dj:
        return 1
    return 1 if aj < mj else 0


def ensemble_for(lang, x, tier="standard"):
    """这一段该不该走互相裁判：有配置且估出的信噪比低于门槛（或估不出）时返回 (第二个模型, 裁判模型)，否则 None"""
    e = ENSEMBLE.get((lang, tier))
    if e is None:
        return None
    snr = estimate_snr(x)
    return (e[0], e[1]) if snr is None or snr < e[2] else None


SENSEVOICE_LANGS = {"zh", "en", "ja", "ko"}
# 12-30 第一拨扩充语言：各自语言模块的 whisperCodes（lang/<代码>/XxModule.kt），填了就算要靠 Whisper 判语种
MODULE_WHISPER_CODES = {"tr": {"tr", "az", "tk"}, "it": {"it", "la"}, "fa": {"fa", "ps", "tg"}, "bn": {"bn", "as"},
                        "ur": {"ur", "hi", "pa", "sd"}}
WHISPER_LID_LANGS = {"lo", "hi", "ms", "ar", "ru", "es", "pt", "fr", "de", "id", "tl"} | set(MODULE_WHISPER_CODES)
WHISPER_ASSIST_LANGS = {"vi", "th"}   # SenseVoice 不认识、常被它标成粤语/中文的语言：说是中文时用 Whisper 复核


def pack_for(lang, tier="standard"):
    return ASR_PACKS[tier][lang]


def models_needed(lang, tiers=("standard", "high"), auto=True):
    """这个语种整链路测试要下载的模型（含自动模式判断语种用的 SenseVoice / Whisper base）"""
    s = {pack_for(lang, t) for t in tiers}
    for (l, t), (p, _) in QUIET_TIER.items():
        if l == lang and t in tiers:
            s.add(p)
    for (l, t), (alt, judge, _) in ENSEMBLE.items():
        if l == lang and t in tiers:
            s.update((alt, judge))
    if M_XM_ZH in s:
        s.add(M_SENSEVOICE)   # 只听出一两个字时复核用（ZhRescue）
    if M_TINY_LO in s and lang == "lo":
        s.add(M_LO_RESCUE)   # 没出字时再听用（TinyText.loNeedsRescue）
    if auto:
        partner = "en" if lang == "zh" else "zh"
        if lang in WHISPER_LID_LANGS:
            s.add(M_WHISPER_LID)
        else:
            s.add(M_SENSEVOICE)
            if lang in WHISPER_ASSIST_LANGS:
                s.add(M_WHISPER_LID)
        s.add(pack_for(partner, "standard"))
    return sorted(s)


# ---------------------------------------------------------------- 识别器
def _f(d: Path, pattern, required=True):
    hits = sorted(d.rglob(pattern), key=lambda p: (".int8." not in p.name, len(str(p))))
    if not hits:
        if required:
            raise FileNotFoundError(f"{d.name}/{pattern}")
        return None
    return str(hits[0])


def sensevoice_lang(lang):
    """SpeechRecognizer.senseVoiceLang：已知说中/日/韩就固定语种（R94），英语和不知道时让它自己判断"""
    return lang if lang in ("zh", "ja", "ko") else "auto"


def build_recognizer(d: Path, lang, threads=4, assets: Path = None, lid=False):
    rec = _build_recognizer(d, lang, threads, assets, lid)
    if d.name == M_ZIP_VI:
        _split.add(id(rec))
        _vn_check.add(id(rec))
        _load_vi_punct(d)
    if d.name == M_CHAOPHRAYA_TH and TH_SPACE_ON:
        _th_space.add(id(rec))
    if EDGE_PAD > 0 and (EDGE_PAD_ALL or d.name in EDGE_PAD_PACKS):
        _edge_pad.add(id(rec))
    return rec


# D-002HM 识别前在一段录音前后各补 EDGE_PAD 秒静音（App: asr/EdgePad.kt）：印地语 IndicConformer 遇到开头没有静音的录音会整段吐空。
# 只给量过受影响的模型补；E2E_EDGE_PAD=0 关掉做对照，E2E_EDGE_PAD_ALL=1 对所有 sherpa 模型补（查别的模型受不受影响），
# E2E_EDGE_PAD_SIDE=head/tail 只补一头（实验）
EDGE_PAD = float(os.environ.get("E2E_EDGE_PAD") or "0.3")
EDGE_PAD_ALL = os.environ.get("E2E_EDGE_PAD_ALL") == "1" and bool(os.environ.get("E2E_EDGE_PAD"))
EDGE_PAD_PACKS = {M_INDIC_HI}
_edge_pad = set()


# 越南语补标点（D-001VN，App: asr/ViPunct + ModelCatalog.PUNCT_VI）：CunCAPU，和识别模型放同一目录；没有就现下，下不到就不补（和 App 没下载时一样）
VI_PUNCT_URL = "https://huggingface.co/cun-research/CunCAPU/resolve/d3fec560170e45cfe664f763dff2c54002f9f80b"
VI_PUNCT_ON = os.environ.get("E2E_VI_PUNCT", "1") != "0"   # 设 0 可以量“不补标点”的对照
_vi_punct = None


def _load_vi_punct(d):
    global _vi_punct
    if _vi_punct is not None or not VI_PUNCT_ON:
        return
    try:
        import urllib.request
        for name in ("cun-capu.onnx", "vocab.json"):
            if not (d / name).exists():
                (d / name).write_bytes(urllib.request.urlopen(f"{VI_PUNCT_URL}/{name}", timeout=600).read())
        sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "punct"))
        import cuncapu
        _vi_punct = cuncapu.Capu(d)
    except Exception as e:   # noqa: BLE001
        print(f"越南语标点模型没取到，越南语结果不补标点：{type(e).__name__}", file=sys.stderr)


_vn_check = set()   # 越南语快速档识别器（App: recognizeGated 里 pack == ASR_VI 才查 VnGhost）
VN_FILLERS = {"đây", "đấy", "ờ", "ừm", "à", "em", "ơ"}


_th_space = set()   # 泰语 Chao Phraya（App: recognizeGated 里 pack == ASR_TH 才按停顿补空格）
TH_SPACE_ON = os.environ.get("E2E_TH_SPACE", "1") != "0"   # 对照：E2E_TH_SPACE=0 = 改之前
TH_PAUSE_MS, TH_TOKEN_MIN = 250, 0.08


def th_spaced(tokens, times, wav):
    """ThaiSpacer.spaced（G2，12-27）：两个词元之间录音里停了 ≥250 ms 就补一个空格；对不上时返回 None 用原文"""
    if not len(tokens) or len(tokens) != len(times):
        return None
    n = len(wav) // 160
    if n < 10:
        return None
    x = np.asarray(wav[:n * 160], dtype=np.float64).reshape(n, 160)
    e = 10 * np.log10((x ** 2).mean(axis=1) + 1e-10)
    floor, peak = np.percentile(e, 10), np.percentile(e, 95)
    quiet = e < floor + (peak - floor) * 0.25
    need, out = TH_PAUSE_MS // 10, ""
    for i, t in enumerate(tokens):
        tok = t.replace("\u2581", " ")
        if i > 0 and out and not out.endswith(" ") and not tok.startswith(" "):
            a = min(max(int((times[i - 1] + TH_TOKEN_MIN) / 0.01), 0), n)
            b = min(max(int(times[i] / 0.01), 0), n)
            run = best = 0
            for f in range(a, b):
                run = run + 1 if quiet[f] else 0
                best = max(best, run)
            if best >= need:
                out += " "
        out += tok
    return re.sub(" {2,}", " ", out).strip()


def vn_ghost(text, seconds):
    """VnGhost.isGhost（I3，12-27）：整段只有没意思的语气词（或只有符号），而且每秒不到 1.5 个词 → 当没人说话"""
    if not text.strip():
        return False
    words = re.findall(r"[^\W_]+", unicodedata.normalize("NFC", text).lower())
    if not all(w in VN_FILLERS for w in words):
        return False
    return len(words) / max(seconds, 0.3) < 1.5


def _build_recognizer(d: Path, lang, threads=4, assets: Path = None, lid=False):
    """按 App 的方式加载（SpeechRecognizer.recognizerFor）：越南语带成人词热词（modified_beam_search）。
    lid=True：拿 SenseVoice 判断语种用（自动模式），不固定语种"""
    import sherpa_onnx as so
    name = d.name
    if name in (M_TINY_KO, M_TINY_LO):   # AsrKind.TINY
        from hims_asr_tiny import Tiny
        return Tiny(d, lang, threads)
    tok = _f(d, "tokens.txt", required=False)
    if name == M_PARAFORMER_ZH:
        return so.OfflineRecognizer.from_paraformer(paraformer=_f(d, "model*.onnx"), tokens=tok, num_threads=threads)
    if name in (M_SENSEVOICE, M_SV2025) or name.startswith("sv-"):   # sv-*：自己微调的 SenseVoice（W5），加载方式同原版
        return so.OfflineRecognizer.from_sense_voice(model=_f(d, "model*.onnx"), tokens=tok, language="auto" if lid else sensevoice_lang(lang),
                                                     use_itn=True, num_threads=threads)
    if name == "pk-unified-hw-en":
        import hims_asr as h
        return so.OfflineRecognizer.from_transducer(encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"),
                                                    joiner=_f(d, "*joiner*.onnx"), tokens=tok, num_threads=threads,
                                                    model_type="nemo_transducer", decoding_method="modified_beam_search",
                                                    max_active_paths=4, hotwords_file=h.hotwords_file("adult-core", d, "en"),
                                                    hotwords_score=1.0, modeling_unit="bpe", bpe_vocab=h.fake_bpe_vocab(d))
    if name in (M_PARAKEET_EN, M_PARAKEET_V3, M_FASTCONF_ES, M_HAAS_JA, M_TR_KULAK) or name in NEMO_HF_CANDS or name in REL_NEMO_CANDS:
        return so.OfflineRecognizer.from_transducer(encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"),
                                                    joiner=_f(d, "*joiner*.onnx"), tokens=tok, num_threads=threads,
                                                    model_type="nemo_transducer",
                                                    feature_dim=128 if name in NEMO_FEAT128 else 80)
    if name == M_XM_ZH:
        global _punct
        import zh_punct
        _punct = zh_punct.ZhPunct(_f(d, "punct*.onnx"), 1)
        rec = so.OfflineRecognizer.from_zipformer_ctc(model=_f(d, "ctc*.onnx"), tokens=tok, num_threads=threads)
        sv = d.parent / M_SENSEVOICE   # 只听出一两个字时复核用（ZhRescue），没有就不复核
        _xm_check[id(rec)] = (rec, build_recognizer(sv, "zh", 1) if _f(sv, "tokens.txt", required=False) else None)
        return rec
    if name == M_MOONSHINE_KO:
        return so.OfflineRecognizer.from_moonshine_v2(encoder=_f(d, "encoder_model*"), decoder=_f(d, "decoder_model_merged*"),
                                                      tokens=tok, num_threads=threads)
    if name in (M_CHAOPHRAYA_TH, M_INDIC_HI, M_RU, M_FA_KOOCHIK, M_BN_IC, M_UR_IC):   # NeMo CTC（AsrKind.NEMO_CTC）
        return so.OfflineRecognizer.from_nemo_ctc(model=_f(d, "model*.onnx"), tokens=tok, num_threads=threads)
    if name == M_RU_HQ:   # D-001R 俄语高质量档：GigaAM 多语 v2（NeMo 转写器，64 维特征，App: ModelCatalog.NEMO_FEAT64）
        return so.OfflineRecognizer.from_transducer(encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"),
                                                    joiner=_f(d, "*joiner*.onnx"), tokens=tok, num_threads=threads,
                                                    model_type="nemo_transducer", feature_dim=64)
    if name in (M_OMNI_300M, M_OMNI_1B) or name in OMNI_CANDS:
        return so.OfflineRecognizer.from_omnilingual_asr_ctc(model=_f(d, "model*.onnx"), tokens=tok, num_threads=threads)
    if name == M_ZIP_VI and assets is not None and (assets / "asr/hotwords-vi.txt").exists():
        # D-001O（12-24）：App 只在亲密模式开时才给越南语成人词热词（SpeechRecognizer.intimateHotwords，按每段话传）；
        # 束搜索 + bpe 词表两种模式都一样。整链路默认按普通模式测，E2E_INTIMATE=1 时按亲密模式（结果和每段传热词逐句一致）
        hot = {"hotwords_file": str(assets / "asr/hotwords-vi.txt")} if os.environ.get("E2E_INTIMATE") == "1" else {}
        return so.OfflineRecognizer.from_transducer(
            encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"), joiner=_f(d, "*joiner*.onnx"), tokens=tok,
            num_threads=threads, model_type="transducer", decoding_method="modified_beam_search", max_active_paths=4,
            hotwords_score=2.0, modeling_unit="bpe", bpe_vocab=str(assets / "asr/zipformer-vi-30M.bpe.vocab"), **hot)
    if name.startswith("sherpa-onnx-qwen3-asr"):   # D-010L 候选：普通话高质量档 Qwen3-ASR 0.6B（App 已有同一包 ModelCatalog.ASR_KO_QWEN3）
        tz = _f(d, "*tokenizer*.json", required=False) or _f(d, "*vocab.json")
        return so.OfflineRecognizer.from_qwen3_asr(
            conv_frontend=_f(d, "*conv*frontend*.onnx"), encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"),
            tokenizer=str(Path(tz).parent), num_threads=threads)
    if name == "voxnexus-en":   # D-001E：App 里 VoxNexus 英语用束搜索（SpeechRecognizer ASR_EN_VNX，ModelCatalog.EN_VNX_BEAM）
        return so.OfflineRecognizer.from_transducer(encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"),
                                                    joiner=_f(d, "*joiner*.onnx"), tokens=tok, num_threads=threads,
                                                    model_type="transducer", decoding_method="modified_beam_search",
                                                    max_active_paths=EN_VNX_BEAM)
    if name in COHERE_HF_CANDS:   # App: AsrKind.COHERE_TRANSCRIBE（按语言传 language）
        return so.OfflineRecognizer.from_cohere_transcribe(encoder=_f(d, "encoder*.onnx"), decoder=_f(d, "decoder*.onnx"),
                                                           tokens=tok, language=name.rsplit("-", 1)[1], use_punct=True, use_itn=True,
                                                           num_threads=threads)
    if name in (M_ZIP_VI, M_ZIP_TH, M_MS) or name in HF_CANDS:
        return so.OfflineRecognizer.from_transducer(encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"),
                                                    joiner=_f(d, "*joiner*.onnx"), tokens=tok, num_threads=threads,
                                                    model_type="transducer")
    raise RuntimeError(f"不是 App 用的识别模型：{name}")


def build_lid(d: Path, threads=4):
    import sherpa_onnx as so
    cfg = so.SpokenLanguageIdentificationConfig(
        whisper=so.SpokenLanguageIdentificationWhisperConfig(encoder=_f(d, "base-encoder*.onnx"), decoder=_f(d, "base-decoder*.onnx")),
        num_threads=threads)
    return so.SpokenLanguageIdentification(cfg)


_split = set()   # 太长要切开认的识别器（build_recognizer 里登记，App: SherpaEngine.split）


def split_pieces(x, step=SR // 10, max_len=16 * SR, min_cut=10 * SR, min_tail=SR):
    """AsrSplit.pieces：越南语一次听 18 秒以上偶尔漏掉前半段 → 切成每片不超过 16 秒，切口选 10～16 秒之间最安静的 0.1 秒正中；
    切口后面至少还剩 1 秒（AsrSplit.MIN_TAIL，D-001DN：原来 17.0x 秒的段会切出零点几秒的尾巴，Zipformer 报错）"""
    import numpy as np
    out, a = [], 0
    while len(x) - a > max_len:
        last = min(a + max_len - step, len(x) - min_tail - step)
        e = [float((np.asarray(x[f:f + step], dtype=np.float64) ** 2).sum()) for f in range(a + min_cut, last + 1, step)]
        cut = a + min_cut + int(np.argmin(e)) * step + step // 2
        out.append((a, cut))
        a = cut
    return out + [(a, len(x))]


XM_PEAK, XM_MAX, XM_SHORT = 0.5, 8.0, 3
_xm_check = {}   # 小米识别器 → (它自己, 复核用的 SenseVoice)


def xm_gain(x):
    """ZhRescue.gain（D-035L）：小米普通话模型对音量敏感，偏小声的段放大到峰值 0.5（平常录音的中位水平）；够响的不动"""
    import numpy as np
    peak = float(np.abs(x).max()) if len(x) else 0.0
    return 1.0 if peak <= 1e-4 or peak >= XM_PEAK else min(XM_MAX, XM_PEAK / peak)


XM_MAX_LEN, XM_MIN_CUT, XM_STEP, XM_MIN_LEN = 19 * 16000, 12 * 16000, 1600, 4800


def xm_pieces(x):
    """ZhRescue.pieces：小米一次最多听 20 秒（超了直接报错），长的在 12～19 秒之间最轻的 0.1 秒正中切开"""
    import numpy as np
    out, a = [], 0
    while len(x) - a > XM_MAX_LEN:
        w = np.asarray(x[a + XM_MIN_CUT:a + XM_MAX_LEN], dtype=np.float64).reshape(-1, XM_STEP)
        cut = a + XM_MIN_CUT + int(np.argmin((w ** 2).sum(axis=1))) * XM_STEP + XM_STEP // 2
        out.append((a, cut))
        a = cut
    return out + [(a, len(x))]


def xm_join(parts):
    """ZhRescue.join：两边都是英文、数字时隔一个空格"""
    out = ""
    for b in (p.strip() for p in parts):
        if b:
            out = f"{out} {b}" if out and ord(out[-1]) < 128 and ord(b[0]) < 128 else out + b
    return out


def xm_decode(rec, wav):
    import numpy as np
    x = np.asarray(wav, dtype=np.float32) * np.float32(xm_gain(wav))
    rs = []
    for a, b in xm_pieces(x):
        p = x[a:b]
        rs.append(_decode(rec, p if len(p) >= XM_MIN_LEN else np.pad(p, (0, XM_MIN_LEN - len(p)))))
    return (rs[0] if len(rs) == 1 else (xm_join([r[0] for r in rs]), rs[0][1]))


def xm_letters(text):
    return sum(c.isalnum() for c in text)


# 12-29 丢真话排查：每次“当没听清/当噪声”把识别出的字丢掉时记一笔 (规则, 被丢的字)，e2e_bench 每句清零、写进 row["drops"]
DROPS = []


def _drop(reason, text):
    if text and any(c.isalnum() for c in text):
        DROPS.append((reason, text[:40]))
    return True


def xm_doubtful(text):
    """ZhRescue.doubtful：只听出一两个字，让 SenseVoice 复核；它也没听到字就当没人说话"""
    return 1 <= xm_letters(text) <= XM_SHORT


def xm_words(rec, wav):
    """SpeechRecognizer.decodeZhXm 带词的时刻：调足音量、超过 19 秒切开分别认，后面几块的时刻加上块的起点"""
    x = np.asarray(wav, dtype=np.float32) * np.float32(xm_gain(wav))
    parts = []
    for a, b in xm_pieces(x):
        p = x[a:b]
        t, toks, ts, tag = _words(rec, p if len(p) >= XM_MIN_LEN else np.pad(p, (0, XM_MIN_LEN - len(p))))
        parts.append((t, toks, [v + a / SR for v in ts], tag))
    return xm_join([q[0] for q in parts]), [t for q in parts for t in q[1]], [v for q in parts for v in q[2]], parts[0][3]


def xm_ghost(rec, text, wav):
    """SpeechRecognizer.ghostZh：小米只听出 1～3 个字时 SenseVoice 复核，它也没听到字就当没人说话"""
    xm = _xm_check.get(id(rec))
    if not xm or xm[1] is None or not xm_doubtful(text):
        return False
    t, c = _decode(xm[1], wav)
    return is_no_speech(c) or xm_letters(cleanup(t, "zh")) == 0


def decode(rec, wav):
    if not hasattr(rec, "create_stream"):   # TinyASR（hims_asr_tiny.Tiny），不是 sherpa
        return rec.decode(wav), ""
    xm = _xm_check.get(id(rec))
    if xm:
        text, code = xm_decode(rec, wav)
        return ("" if xm_ghost(rec, text, wav) and _drop("zh_ghost", text) else text), code
    if len(wav) < SR // 10:   # App: AsrSplit.MIN_LEN（越南语 Zipformer 收到不到 0.1 秒的录音会报错）
        return "", ""
    if id(rec) in _split and len(wav) > 16 * SR:
        rs = [_decode(rec, wav[a:b]) for a, b in split_pieces(wav)]
        return " ".join(t.strip() for t, _ in rs if t.strip()), rs[0][1]
    if id(rec) in _th_space:
        s = rec.create_stream()
        s.accept_waveform(SR, wav)
        rec.decode_stream(s)
        r = s.result
        return (th_spaced(list(r.tokens), list(r.timestamps), wav) or r.text), ""
    text, code = _decode(rec, wav)
    if id(rec) in _vn_check and vn_ghost(text, len(wav) / SR):
        _drop("vn_ghost", text)
        return "", code
    return text, code


def _decode(rec, wav):
    if id(rec) in _edge_pad:
        z = np.zeros(int(EDGE_PAD * SR), np.float32)
        side = os.environ.get("E2E_EDGE_PAD_SIDE", "both")
        wav = np.concatenate([z if side != "tail" else z[:0], np.asarray(wav, np.float32), z if side != "head" else z[:0]])
    s = rec.create_stream()
    s.accept_waveform(SR, wav)
    rec.decode_stream(s)
    r = s.result
    return r.text, getattr(r, "lang", "")


# LangModule.lidHeadSeconds：自动模式 Whisper 判语种只听开头几秒的语言（D-001FD 法德 6 秒）
LID_HEAD_S = {"fr": 6.0, "de": 6.0}


def lid_head(a, b):
    xs = [LID_HEAD_S[l] for l in (a, b) if l in LID_HEAD_S]
    return min(xs) if xs else None


def whisper_lang(lid, wav, head_s=None):
    if head_s and len(wav) > int(head_s * SR):
        wav = wav[:int(head_s * SR)]
    s = lid.create_stream()
    s.accept_waveform(SR, wav)
    return lid.compute(s)


def estimate_snr(x, frame=400):
    """粗估一段录音的信噪比（dB）：25 ms 一帧算能量，说话电平 = 第 90 百分位，底噪 = 第 10 百分位。
    D-007L 实验：安静时用准但怕噪声的识别模型、嘈杂时换抗噪的（老挝语）。手机上也能算（只要帧能量排序）。"""
    import numpy as np
    n = len(x) // frame
    if n < 5:
        return None
    e = (np.asarray(x[:n * frame], dtype=np.float64).reshape(n, frame) ** 2).mean(axis=1) + 1e-10
    lo, hi = np.percentile(e, 10), np.percentile(e, 90)
    return round(float(10 * np.log10(hi / lo)), 2)


def ko_needs_rescue(text, wav):
    """D-001Y 韩语补听（App: TinyText.koNeedsRescue）：TinyASR 每秒出不到 2 个字、又不像纯噪声（≥10 dB）时换 SenseVoice 再听"""
    snr = estimate_snr(wav)
    return sum(c.isalnum() for c in text) / max(len(wav) / SR, 0.3) < 2.0 and snr is not None and snr >= 10.0


def ko_rescue_better(tiny, sense):
    """App: TinyText.koRescueBetter：补听结果比原来字多、至少两个字、一半以上是韩文才用"""
    n = sum(c.isalnum() for c in sense)
    return n >= 2 and n > sum(c.isalnum() for c in tiny) and sum("\uac00" <= c <= "\ud7a3" for c in sense) * 2 >= n


LO_RESCUE_MIN_CHARS = 16


def _lao_chars(s):
    return sum("\u0e80" <= c <= "\u0eff" for c in s)


def lo_needs_rescue(text):
    """D-001T 老挝语再听（App: TinyText.loNeedsRescue）：TinyASR 整段没出老挝文时换老挝语 FastConformer 再听"""
    return _lao_chars(text) == 0


def lo_rescue_better(alt):
    """App: TinyText.loRescueBetter：再听的结果至少 16 个老挝文字符才用（只有噪声时冒出来的多是短句）"""
    return _lao_chars(alt) >= LO_RESCUE_MIN_CHARS


def lo_rescue(text, wav, fc):
    if fc is None or not lo_needs_rescue(text):
        return text
    alt, _ = decode(fc, wav)
    return alt if lo_rescue_better(alt) else text


def ko_rescue(text, wav, sv):
    if sv is None or not ko_needs_rescue(text, wav):
        return text
    alt, tag = decode(sv, wav)
    return alt if "nospeech" not in tag.lower() and ko_rescue_better(text, alt) else text


def estimate_levels(x, frame=400):
    """D-012L（W2/1b）：分开估说话电平和底噪（dBFS，帧能量第 90 / 第 10 百分位）。
    贴着手机小声说时信噪比只有 22–30 dB（话轻），但底噪本身很低，和外放/嘈杂（底噪高）不是一回事；
    扫“按底噪判断安静”的规则用。返回 (说话电平, 底噪)，帧不够返回 None。"""
    import numpy as np
    n = len(x) // frame
    if n < 5:
        return None
    e = (np.asarray(x[:n * frame], dtype=np.float64).reshape(n, frame) ** 2).mean(axis=1) + 1e-10
    lo, hi = np.percentile(e, 10), np.percentile(e, 90)
    return round(float(10 * np.log10(hi)), 2), round(float(10 * np.log10(lo)), 2)


def voiced_ratio(x, frame=512, hop=256, lo_lag=40, hi_lag=200, rel_db=25.0, thr=0.45, lp=None, band=False):
    """D-012L（W3）：说话部分里有音高（声带振动）的帧占比。耳语声带不振动，占比很低；正常说话（含外放/嘈杂）高。
    帧 32 ms、跳 16 ms；说话帧 = 帧能量不低于最响 10% 帧能量减 rel_db；有音高 = 去均值后归一化自相关
    在 80–400 Hz（滞后 40–200 点）的最大值 ≥ thr。说话帧不到 5 个返回 None。"""
    import numpy as np
    x = np.asarray(x, dtype=np.float64)
    xf = x
    if lp:   # 真耳语共振峰窄、自相关在 80–400 Hz 滞后上也会有峰（误当成有音高）→ 先低通到基频带再算
        from scipy import signal
        xf = signal.sosfilt(signal.butter(4, lp, btype="low", fs=SR, output="sos"), x)
    n = 1 + (len(x) - frame) // hop if len(x) >= frame else 0
    if n < 5:
        return None
    idx = np.arange(frame)[None, :] + hop * np.arange(n)[:, None]
    F0 = x[idx]
    F0 = F0 - F0.mean(axis=1, keepdims=True)
    e = (F0 ** 2).mean(axis=1) + 1e-12
    top = np.percentile(e, 90)
    sp = e >= top * 10 ** (-rel_db / 10)   # 说话帧按全频带能量选
    if sp.sum() < 5:
        return None
    F = xf[idx]
    F = F - F.mean(axis=1, keepdims=True)
    if band:   # 只看基频带能量占全频带的比例（耳语没有基频，低频能量少）
        eb = (F[sp] ** 2).mean(axis=1) / e[sp]
        return round(float(np.median(eb)), 4)
    voiced = 0
    for f in F[sp]:
        r0 = float(f @ f) + 1e-12
        best = 0.0
        for L in range(lo_lag, hi_lag + 1):
            a, b = f[:-L], f[L:]
            c = float(a @ b) / (np.sqrt(float(a @ a) * float(b @ b)) + 1e-12)
            if c > best:
                best = c
        voiced += best >= thr
    return round(voiced / int(sp.sum()), 3)


class EnFastRoute:
    """D-009E（取代 D-007E 的放大 >4 倍 + 迟滞）：英语标准档自动模式每段选模型。放大前人声频段信噪比（AudioCapture.segmentSnrRaw，
    这里是 gain_at 的 snr_db）≥ RAW_MIN_SNR_DB 才用快模型；放大 ≥ GAIN_NOISY 倍一律抗噪；放大前信噪比 ≥ DIGITAL_SILENCE_DB
    （数字静音）不算吵；量不出时退回整段估的信噪比 ≥ EN_FAST_MIN_SNR_DB。没有迟滞。
    和 App ModelCatalog.EnFastRoute 一致（AsrPostMirrorTest.enFastRoute 核对）。"""
    RAW_MIN_SNR_DB = 37.0
    GAIN_NOISY = 8.0
    DIGITAL_SILENCE_DB = 60.0

    @classmethod
    def decide(cls, raw, gain, snr, th=None):
        th = EN_FAST_MIN_SNR_DB if th is None else th
        if raw is not None and raw >= cls.DIGITAL_SILENCE_DB:
            return True
        if gain >= cls.GAIN_NOISY:
            return False
        if raw is not None:
            return raw >= cls.RAW_MIN_SNR_DB
        return snr is not None and snr >= th

    def __init__(self):
        self.fast = True

    def use_fast(self, raw, gain, snr):
        self.fast = self.decide(raw, gain, snr)
        return self.fast


def quiet_enough(raw, gain, snr, min_snr):
    """D-017L：韩/越/老挝这段算不算安静——整段估的信噪比、放大前人声频段的信噪比都要够（和 App ModelCatalog.quietEnough 一致，数字见那里）"""
    if snr is None or snr < min_snr:
        return False
    if raw is None or raw >= EnFastRoute.DIGITAL_SILENCE_DB:
        return True
    return raw >= QUIET_RAW_MIN_DB and gain < EnFastRoute.GAIN_NOISY


def quiet_pack(lang, x, tier="standard", raw=None, gain=1.0):
    """这一段录音安静（估出信噪比 ≥ 门槛）且这种语言这一档有“安静时用”的模型时返回它，否则 None（同 App）"""
    q = QUIET_TIER.get((lang, tier))
    if q is None:
        return None
    if lang == "en":   # 英语有自己的 EnFastRoute；普通话高质量档 12-27 起（C6）和韩/越/老挝一样也看放大前
        raw, gain = None, 1.0
    return q[0] if quiet_enough(raw, gain, estimate_snr(x), q[1]) else None


# ---------------------------------------------------------------- 收音切段（AudioCapture + PreRoll）
VAD_THRESHOLD = 0.5
VAD_SILENCE = 1.0          # 原来的统一停顿判断；R67 起 App 按语言定（PAUSE_DEFAULTS），已有基线仍按 1.0 量，要量新默认传 silence=pause_default(lang)
# PauseDefaults.kt
PAUSE_DEFAULTS = {"zh": 0.8, "en": 0.8, "ko": 0.7, "ja": 0.6, "vi": 0.6, "th": 0.6, "lo": 0.6}


def pause_default(lang):
    return PAUSE_DEFAULTS.get(lang, 0.8)


PRE_ROLL = SR              # PRE_ROLL_SAMPLES
PRE_ROLL_MIN = SR * 2 // 5  # PRE_ROLL_MIN_SEGMENT


GATE_DB = 15.0        # 比这段话主体音量（帧能量第 90 百分位）低这么多的算背景
GATE_BG_DB = 10.0     # 切掉的部分里最响的帧要比整段底噪高这么多（=真有旁人声音），否则不切
GATE_HANG = 6         # 前后各留 6 帧（150 ms）不切，保护轻声开头和结尾的辅音
# 整段比本次录音里最响的一段低这么多才丢（None = 不丢整段）。用户 12-17：“也不用这么严格，因为可能存在多人对话的情况”
# → 默认不丢整段：第三个人自己说的一段话音量是他自己的，只切同一段里首尾明显更轻的部分
GATE_DROP_DB = None
# App 默认开（D-008L，SpeechRecognizer 识别前 AudioGate.trim）；E2E_GATE=0 关掉做对照
GATE_ON = os.environ.get("E2E_GATE", "1") != "0"


def gate_bounds(s, frame=400):
    """一段录音按音量切旁人说话后保留的 [起, 止)（采样点）。规则见 loudness_gate；和 App 的 AudioGate.bounds 一致（AsrPostMirrorTest 核对）。
    不到 4 帧返回 None（不切）。百分位按 numpy 默认的线性插值。"""
    n = len(s) // frame
    if n < 4:
        return None
    e = np.asarray(s[:n * frame], dtype=np.float64).reshape(n, frame)
    db = 10 * np.log10((e * e).mean(axis=1) + 1e-10)
    lv = float(np.percentile(db, 90))
    on = np.nonzero(db >= lv - GATE_DB)[0]
    a = max(0, int(on[0]) - GATE_HANG)
    b = min(n, int(on[-1]) + 1 + GATE_HANG)
    # 要切掉的那头里真有声音（比整段底噪高 GATE_BG_DB）才切；安静录音前后是静音，不动（m6gate2：干净中文切静音也会让识别结果变 ±0.7）
    floor = float(np.percentile(db, 10))

    def busy(seg):
        return len(seg) > 0 and float(np.percentile(seg, 90)) >= floor + GATE_BG_DB
    if not busy(db[:a]):
        a = 0
    if not busy(db[b:]):
        b = n
    return a * frame, (b * frame if b < n else len(s)), lv


GATE_EDGE = 4800 if os.environ.get("E2E_GATE_EDGE", "1") != "0" else 0
SOFT_EDGE_LANGS = {"lo", "th"}   # LangModule.softEdge：日韩英旁边有人说话时留了反而差，不留
GATE_SOFT = 0.1


def gate_soft(s, a, b):
    """AudioGate.trim：保留 [a, b)，切掉的那头挨着的 0.3 秒压低到十分之一留着（D-018D：老挝语一上来就是人声会整句不出）"""
    k = np.float32(GATE_SOFT)
    return s[a:b] if a == 0 and b == len(s) else np.concatenate([s[max(0, a - GATE_EDGE):a] * k, s[a:b], s[b:b + GATE_EDGE] * k])


def loudness_gate(segs, frame=400, lang=None):
    """D-008L 旁边有人说话：手机拿在说话人嘴边，旁人的声音通常比主说话人低 10–20 dB。噪声矩阵里 talker 20 dB 时
    插字率 12–19%（往前补的 1 秒、段尾里旁人的话被认出来）。做法（只按音量，不要声纹）：
    1. 每段算 25 ms 帧能量（dB），主体音量 = 第 90 百分位；
    2. 段首、段尾低于主体音量 GATE_DB 的帧切掉（前后留 GATE_HANG 帧），而且只在切掉的那头真有声音时才切；
    3. （默认关）整段主体音量比所有段里最响的低 GATE_DROP_DB 的段丢掉——多人对话时会丢掉第三个人的话，所以不开。
    返回新的段列表。"""
    out, levels = [], []
    for s in segs:
        g = gate_bounds(s, frame)
        if g is None:
            out.append(s)
            levels.append(None)
            continue
        out.append(gate_soft(s, g[0], g[1]) if lang in SOFT_EDGE_LANGS else s[g[0]:g[1]])
        levels.append(g[2])
    top = max([v for v in levels if v is not None], default=None)
    if top is None or GATE_DROP_DB is None:
        return out
    return [s for s, v in zip(out, levels) if v is None or v >= top - GATE_DROP_DB]


def _biquad(coef, x, z):
    """一个二阶滤波器（转置直接 II 型，和 AutoGain.kt 里的写法一样）；有 scipy 用 scipy（快），没有就逐点算"""
    b, a = coef
    try:
        from scipy.signal import lfilter
    except ImportError:
        y = np.empty(len(x))
        z1, z2 = float(z[0]), float(z[1])
        for i, v in enumerate(x.tolist()):
            o = b[0] * v + z1
            z1 = b[1] * v - a[1] * o + z2
            z2 = b[2] * v - a[2] * o
            y[i] = o
        return y, np.array([z1, z2])
    return lfilter(b, a, x, zi=z)


class AutoGain:
    """录音太小声时自动放大再交给说话检测和识别（D-026L；D-028L 改，和 App 的 audio/AutoGain.kt 同一套规则，AutoGainTest 用同样的例子核对）。
    每 512 个采样一窗，音量只在人声频段（300–3400 Hz）量：最近 8 秒里“去掉最响的八分之一之后最响的窗”放大到 TARGET（一两声碰响、按键声不算数——真机上一声短响曾让放大停 8 秒、
    整句漏掉），最多 MAX 倍，底噪（最轻的窗）放大后不超过 NOISE_CEIL，不到 1 倍按 1 倍（正常音量一个采样都不改）；
    这一窗只比底噪响 GATE 倍以内并连着超过 HANG 窗 = 停顿，这几窗不放大，但倍数记着，再开口马上用回（不用再爬 1 秒多）；
    某一窗放大后会超过 LIMIT 就只把这一窗压到 LIMIT；倍数往上每窗最多涨 RISE 倍，往下马上降，窗内线性过渡；
    收音满 1 秒那一刻直接到位，头 1 秒放大后给说话检测补听一遍（settle，D-017D）。"""
    SPAN, MIN_WINDOWS, SETTLE_WINDOWS = 250, 31, 8
    TARGET, MAX, NOISE_CEIL, RISE, GATE, HANG = 0.05, 32.0, 0.011, 1.06, 1.6, 6
    SILENT_START, SILENT, HUSH = 5e-5, 3e-5, 10   # 人声频段连着 HUSH 窗都不到这么响 = 没有声音，交出全 0（D-001D 12-27：模拟器麦克风的零星杂音放大 32 倍后被当成有人说话）；没听到过声音前按 SILENT_START，之后按 SILENT，免得误伤特别小声的话
    SKIP, LIMIT = 8, 0.10   # D-031L：5% → 八分之一、0.25 → 0.10（现场连着短响时倍数不掉、短响放大后不带偏说话检测）
    # 量音量只看人声频段（300–3400 Hz，两个二阶巴特沃斯，D-029L）：手机外放录到的低频杂音不该算成“说话有这么响”
    HP = ([0.9200661584291678, -1.8401323168583357, 0.9200661584291678], [1.0, -1.8337326589246477, 0.8465319747920235])
    LP = ([0.22711796393486466, 0.45423592786972933, 0.22711796393486466], [1.0, -0.2766646145182034, 0.185136470257662])

    def __init__(self):
        self.rms, self.gain, self.quiet, self.base, self.hush, self.heard = [], 1.0, 0, 1.0, self.HUSH, False
        self.z1, self.z2 = np.zeros(2), np.zeros(2)
        # AutoGain.snrDb（D-032L）：放大前、人声频段里最近 8 秒“说话那么响”的窗比最轻的窗高多少 dB；攒不够 1 秒时 None
        self.snr_db = None
        self.want = 1.0   # 现在该有的倍数（AutoGain.head 用）
        self.need = 1.0   # AutoGain.need：说话那么响的窗要放大多少倍（不封顶）
        self.settled = False

    def push(self, x):
        """处理一窗，返回放大后的这一窗（没放大时返回 x 本身）"""
        x = np.asarray(x, dtype=np.float32)
        full = float(np.float32(np.sqrt(np.mean(x.astype(np.float64) ** 2))))
        if full == 0.0:   # 全是 0 的窗（刚开麦）不算数
            self.hush += 1
            return x
        y, self.z1 = _biquad(self.HP, x.astype(np.float64), self.z1)
        y, self.z2 = _biquad(self.LP, y, self.z2)
        r = float(np.float32(np.sqrt(np.mean(y ** 2))))
        self.heard = self.heard or r >= self.SILENT_START
        self.hush = self.hush + 1 if r < (self.SILENT if self.heard else self.SILENT_START) else 0
        self.rms.append(r)
        if len(self.rms) > self.SPAN:
            self.rms.pop(0)
        self.want = 1.0
        if len(self.rms) >= self.MIN_WINDOWS:
            low = self.measure()
            self.quiet = self.quiet + 1 if r < low * self.GATE else 0
        want = self.want
        self.base = min(want, self.base * self.RISE) if want >= self.base else want
        if self.hush > self.HUSH:
            self.gain = 1.0
            return np.zeros_like(x)
        g = 1.0 if self.quiet > self.HANG else self.base
        limited = full * g > self.LIMIT
        if limited:
            g = max(self.LIMIT / full, 1.0)
        prev = self.gain
        self.gain = g
        if g == 1.0 and prev == 1.0:
            return x
        start = g if limited and g < prev else prev   # 被压下来的窗整窗用压低后的倍数（D-031L）
        ramp = start + (g - start) / len(x) * np.arange(len(x), dtype=np.float64)
        return np.clip(x * ramp, -1.0, 1.0).astype(np.float32)

    def measure(self):
        """按听到的这些窗量该放大多少，返回最轻的一窗"""
        ordered = sorted(self.rms)
        top, low = ordered[len(ordered) - 1 - len(ordered) // self.SKIP], ordered[0]
        if top <= 0:
            return 0.0
        self.need = self.TARGET / top
        self.want = max(min(self.need, self.MAX, self.NOISE_CEIL / max(low, 1e-7)), 1.0)
        self.snr_db = float(20 * np.log10(top / low)) if low > 0 else None
        return low

    def settle(self, last=False):
        """AutoGain.settle：满 1 秒那一刻（last = 收音停了，不满也算）倍数直接到位；返回头几窗要不要按 want 放大后从头补听"""
        if self.settled or len(self.rms) < (self.SETTLE_WINDOWS if last else self.MIN_WINDOWS):
            return False
        self.settled = True
        if len(self.rms) < self.MIN_WINDOWS:
            self.measure()
        if self.want <= 1:
            return False
        self.base = self.want
        self.gain = 1.0 if self.quiet > self.HANG else self.want
        return True


class ForceCut:
    """一段话连着说太久还没等到停顿时先切开（D-027L，和 App 的 audio/EarlyCut.kt ForceCut 同一套规则）：没切出来的这段满 CAP_SECONDS 秒，
    就在最近 LOOK_SECONDS 秒里连着三窗最轻的地方切（最后 GUARD_WINDOWS 窗不当切点），切出来至少 MIN_SECONDS 秒。"""
    CAP_SECONDS, LOOK_SECONDS, GUARD_WINDOWS, MIN_SECONDS = 12.0, 4.0, 6, 4.0

    def __init__(self, window=512):
        self.window, self.rms = window, []

    def feed(self, w):
        self.rms.append(float(np.float32(np.sqrt(np.mean(np.asarray(w, dtype=np.float64) ** 2)))))

    def cut_at(self, open_from, fed):
        count = len(self.rms)
        if fed != count * self.window or fed - open_from < int(SR * self.CAP_SECONDS):
            return -1
        last = count - 1 - self.GUARD_WINDOWS
        first = max(count - int(SR * self.LOOK_SECONDS) // self.window, 1)
        best, best_v = -1, float("inf")
        for k in range(last, first - 1, -1):
            v = self.rms[k - 1] + self.rms[k] + self.rms[k + 1]
            if v < best_v:
                best, best_v = k, v
        if best < 0:
            return -1
        end = best * self.window + self.window // 2
        return end if end - open_from >= int(SR * self.MIN_SECONDS) else -1


FORCE_CUT = True              # AudioCapture.FORCE_CUT
EARLY_BACKFILL = True         # AudioCapture.EARLY_BACKFILL
DRAFT_PRE = SR * 3 // 4       # AudioCapture.DRAFT_PRE_SAMPLES：没切出来的这段话从确认开口前 0.75 秒算起


LOW_CUT = True   # AudioCapture.LOW_CUT
_LOW_CUT = ([0.9672272827147773, -1.9344545654295546, 0.9672272827147773], [1.0, -1.9333802258799302, 0.9355289049791784])


def low_cut(x):
    """LowCut（AutoGain.kt）：滤掉 120 Hz 以下再交给说话检测和识别（D-029L），二阶巴特沃斯高通"""
    y, _ = _biquad(_LOW_CUT, np.asarray(x, dtype=np.float64), np.zeros(2))
    return y.astype(np.float32)


HEAD_WINDOWS = 160   # AutoGain.HEAD_WINDOWS
HEAD_ON = os.environ.get("E2E_HEAD", "1") != "0"   # =0 按停顿切的那条路不补开头（对照用）


def level_head(raw, x, wants, now):
    """AutoGain.head + SampleHistory.rewriteHead：切出一段时（[now] 采样），把开头 5 秒按那时该有的倍数一样大地放大，返回换好开头的 x"""
    k = min(now // 512, HEAD_WINDOWS, len(wants))
    want = wants[k - 1] if k else 1.0
    if want <= 1 and not (SETTLE_ON and len(wants) >= AutoGain.MIN_WINDOWS and wants[0] > 1):   # 开头补听过、后来发现够响的换回原声（AutoGain.lifted）
        return x
    x = np.array(x, dtype=np.float32)
    for i in range(0, k * 512, 512):
        w = raw[i:i + 512]
        if not x[i:i + 512].any():   # 当成没有声音、已经清零的窗
            continue
        g = max(min(want, AutoGain.LIMIT / max(float(np.sqrt(np.mean(w.astype(np.float64) ** 2))), 1e-7)), 1.0)
        x[i:i + 512] = np.clip(w * g, -1, 1)
    return x


SETTLE_ON = os.environ.get("E2E_SETTLE", "1") != "0"   # =0 用原来头 3 秒慢慢爬的（对照用）


def auto_gain(x, boosts=None, needs=None, wants=None, warm=None):
    """整段录音按 App 收音的方式逐窗自动放大（AudioCapture 在说话检测前做）；没有一窗需要放大时返回 x 本身。
    boosts 给一个列表时，依次记下每窗结束时“记着的倍数”（AutoGain.boost，小声时换说话检测门槛用）。
    warm 给一个列表时，补听过开头就往里放补听了多少采样（TenVad.steps 的 warm）。"""
    ag, out, raw, heads = AutoGain(), None, x, HEAD_WINDOWS

    def settle(k, last=False):   # k = 已经收了几窗
        nonlocal out
        if not SETTLE_ON or k > heads or not ag.settle(last):
            return
        out = np.array(x, dtype=np.float32) if out is None else out
        out[:] = level_head(raw, out, [ag.want] * k, k * 512)
        for lst, v in ((boosts, ag.base), (needs, ag.need), (wants, ag.want)):
            if lst is not None:
                lst[:] = [v] * k
        if warm is not None:
            warm.append(k * 512)
    for i in range(0, len(x) - 511, 512):
        w = x[i:i + 512]
        y = ag.push(w)
        if boosts is not None:
            boosts.append(ag.base)
            if needs is not None:
                needs.append(ag.need)
        if wants is not None:
            wants.append(ag.want)
        if y is not w:
            if out is None:
                out = np.array(x, dtype=np.float32)
            out[i:i + 512] = y
        settle(i // 512 + 1)
    settle(len(x) // 512, True)
    return x if out is None else out


LOUD_ON = os.environ.get("E2E_LOUD", "1") != "0"   # =0 正常音量的段也送逐窗放大过的（对照用）
LOUD = 2.0   # ClipGain.LOUD


def loud(raw):
    """ClipGain.loud：这段原声本来就够响时返回该乘的倍数，不够响返回 None、照旧用逐窗放大过的（D-018D）"""
    n = len(raw) // 512
    if n < 4:
        return 1.0
    y, _ = _biquad(AutoGain.HP, np.asarray(raw, np.float64), np.zeros(2))
    y, _ = _biquad(AutoGain.LP, y, np.zeros(2))
    r = np.sort(np.sqrt((y[:n * 512].reshape(n, 512) ** 2).mean(1)))
    k = max(1.0, min(AutoGain.TARGET / max(float(r[n - 1 - n // AutoGain.SKIP]), 1e-6), AutoGain.MAX, 0.7 / max(float(np.abs(raw).max()), 1e-6)))
    return k if k < LOUD else None


def gain_at(x, ends):
    """AudioCapture.segmentSnrRaw / inputBoost 在每段交出那一刻的值（D-009E 选模型用）：整段录音按收音方式先滤最低频、
    逐窗过 AutoGain，取 ends（vad_segments 记下的每段交出时刻，采样点）那一窗结束时的 (snr_db, 记着的倍数)。"""
    if LOW_CUT:
        x = low_cut(x)
    ag, snr, boost = AutoGain(), [], []
    for i in range(0, len(x) - 511, 512):
        ag.push(x[i:i + 512])
        snr.append(ag.snr_db)
        boost.append(ag.base)
    out = []
    for e in ends:
        k = min(int(e) // 512, len(snr)) - 1
        out.append((None, 1.0) if k < 0 else (None if snr[k] is None else round(snr[k], 2), round(boost[k], 2)))
    return out


LONG_TURN_CUT = True          # AudioCapture.LONG_TURN_CUT（D-007H 长段先切）
LONG_TURN_CUT_SECONDS = 2.0   # AudioCapture.LONG_TURN_CUT_SECONDS（D-008H 3 → 2）
LONG_TURN_CUT_SECONDS_JA = 3.0  # AudioCapture.LONG_TURN_CUT_SECONDS_JA：日语句中停顿多，仍 3 秒
LONG_TURN_PAUSE = 0.5         # 提前那路的停顿（Settings 默认 1.0 − 0.5），也是 AudioCapture.LONG_TURN_PAUSE_SECONDS
LONG_TURN_PAUSE_EN = 0.6      # 说英语时提前那路等 0.6 秒（用户 12-23：“英语0.6，其他的0.5”；PauseDefaults.EARLY_SECONDS_EN）


def long_turn_cut_seconds(langs):
    """AudioCapture.longTurnCutSeconds：可能说的语言里有日语就 3 秒，否则 2 秒"""
    return LONG_TURN_CUT_SECONDS_JA if "ja" in langs else LONG_TURN_CUT_SECONDS


def after_cut(st, sm, cut_until):
    """EarlyCut.kt afterCut：正式那路切出的段去掉已按长段先切出去的部分；没重叠返回原对象，全被切过返回 None。"""
    if cut_until <= st:
        return sm
    skip = cut_until - st
    if skip >= len(sm):
        return None
    return sm[skip:]


QUIET_VAD = True
QUIET_VAD_THRESHOLD = 0.15   # 只有 E2E_TEN=0 对照用：录音很小声（自动放大 QUIET_GAIN 倍以上）时说话检测的门槛（D-029L）
QUIET_GAIN = 4.0
SEAM_OVERLAP_SECONDS = 2    # AudioCapture.SEAM_OVERLAP_SECONDS（D-033L）


TEN_ON = os.environ.get("E2E_TEN", "1") != "0"   # D-003D 对话按停顿切也用 TEN；=0 用原来的三路 Silero 做对照


class _Seg:
    def __init__(self, start, samples):
        self.start, self.samples = start, samples


class SpeechGate:
    """cut/SpeechGate.kt：逐窗概率 → 有人在说 / 说完了。长成 sherpa 说话检测的样子，vad_segments 两种都能用"""

    def __init__(self, probs, x, silence, threshold=0.5, min_speech=0.25, max_speech=25, hold=None):
        self.p, self.x, self.th = probs, x, threshold
        self.hold = probs if hold is None else hold   # 已经在说时看的那份（SpeechTracks：提前那路小声时开口、合上门槛不同）
        self.level = None
        self.silence, self.min, self.max = int(silence * SR), int(min_speech * SR), int(max_speech * SR)
        self.k = self.fed = self.rise = self.fall = 0
        self.speaking, self.start, self.done = False, -1, []
        self.early = self.main = None   # SpeechTracks：两路对齐（见 _keep）
        self.end, self.cut = -1, False

    def accept_waveform(self, w):
        p = (self.hold if self.speaking else self.p)[self.k]
        self.k += 1
        self.fed += 512
        long = self.start >= 0 and self.fed - self.start > self.max
        th, wait, before = 0.9 if long else self.th, SR // 10 if long else self.silence, self.speaking
        if p > th:
            self.fall = 0
            if self.rise == 0:
                self.rise = self.fed
            elif not self.speaking and self.fed - self.rise >= self.min:
                self.speaking = True
        elif not self.speaking:
            self.rise = 0
        elif p <= th - 0.15:
            if self.fall == 0:
                self.fall = self.fed
            if self.fed - self.fall >= wait:
                self.rise = self.fall = 0
                self.speaking = False
        if self.speaking and not before:
            self.start = max(self.fed - 1024 - self.min, 0)
        if not self.speaking and self.start >= 0:
            end = self.fed - wait
            if self.early and self.early.end >= 0 and abs(self.early.end - end) <= SR * 2 // 5:
                end = self.early.end   # 停在同一处：终点取提前那路的，两段逐个采样一样
            if self.main:
                self.end = end = min(end + SR // 5, self.fed)
                if self.main.speaking and not self.main.cut:
                    self.start = min(self.start, self.main.start)
                self.main.cut = self.main.speaking
            self._keep(end)
        if self.early and not self.speaking:
            self.cut = False
        if self.main and self.speaking:
            self.end = -1

    def _keep(self, end):
        if self.level:
            self.level(self.fed)
        a = max(self.start, self.fed - 30 * SR)
        self.done.append(_Seg(a, self.x[a:end]))
        self.start = -1

    def flush(self):
        if self.start >= 0:
            self._keep(self.fed)
            self.speaking = False

    def is_speech_detected(self):
        return self.speaking

    def empty(self):
        return not self.done

    @property
    def front(self):
        return self.done[0]

    def pop(self):
        self.done.pop(0)


TEN_USUAL, TEN_QUIET, TEN_QUIET_SURE, TEN_SURE, TEN_EARLY, TEN_EARLY_QUIET = 0.4, 0.42, 0.2, 0.45, 0.5, 0.3   # audio/SpeechTracks.kt


EARLY_SHARE = True   # False = D-020D 之前的提前那路，做对照用


def ten_tracks(x, boosts, needs, warm=0):
    """audio/SpeechTracks.kt：一份 TEN 的逐窗概率 → (正式那路, 提前那路开口, 提前那路合上)，都已按各自门槛换算到 0.5"""
    import smart_cut as sc
    if "ten" not in _smart:
        _smart["ten"] = sc.TenVad()
    p = _smart["ten"].steps(x, warm)
    p = p[:len(p) // 2 * 2].reshape(-1, 2).max(1)
    quiet = np.asarray(boosts)[:len(p)] >= QUIET_GAIN
    th = np.where(sc.faint_gate(p, quiet, TEN_SURE), TEN_QUIET_SURE, np.where(quiet, TEN_QUIET, TEN_USUAL))
    if sc.BESIDE:
        th = sc.beside_gate(p, x, th, capped=np.asarray(needs) > AutoGain.MAX)
    loud = np.maximum(th, TEN_EARLY)
    if EARLY_SHARE:   # D-020D：很小声时开口和正式那路同一门槛
        return sc.scaled(p, th), sc.scaled(p, np.where(quiet, th, loud)), sc.scaled(p, np.where(quiet, np.maximum(th, TEN_EARLY_QUIET), loud))
    return sc.scaled(p, th), sc.scaled(p, loud), sc.scaled(p, loud)


def _make_vad(vad_model, silence, threshold=None):
    import sherpa_onnx as so
    cfg = so.VadModelConfig()
    cfg.silero_vad.model = vad_model
    cfg.silero_vad.threshold = VAD_THRESHOLD if threshold is None else threshold
    cfg.silero_vad.min_silence_duration = silence
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.window_size = 512
    cfg.silero_vad.max_speech_duration = 25
    cfg.sample_rate = SR
    cfg.num_threads = 1
    return so.VoiceActivityDetector(cfg, buffer_size_in_seconds=180)


SMART_CUT = os.environ.get("E2E_SMART_CUT", "1") != "0"   # ConversationController.SMART_CUT（D-001D 按意思切段；=0 用原来按停顿切的做对照）
SMART_LANGS = ("en", "zh")          # CutKit.supports
SMART_QUIET_THRESHOLD = 0.42        # CutKit.threshold：小声录音、中文
SMART_FAINT_THRESHOLD = 0.3         # CutKit.FAINT：很小声（AutoGain.need ≥ FAINT_NEED）
FAINT_NEED = 80.0                   # AutoGain.FAINT_NEED
_smart = {}


def draft_pack(lang):
    """ModelCatalog.draftAsrPackFor（切段要的快识别用它）"""
    # 英语标准档这里登记的是吵时用的大号，草稿一直是小的；中文草稿固定用 SenseVoice，不跟着正式识别换（PR 166 要换小米模型）
    # 葡法德正式识别是 Cohere Nano（给不出词的时刻），草稿用 Parakeet v3（PtModule / FrModule / DeModule.draftAsrPack）
    # 西语草稿 FastConformer 西语（EsModule.draftAsrPack）
    return {"en": "voxnexus-en", "zh": M_SENSEVOICE, "es": M_FASTCONF_ES, "pt": M_PARAKEET_V3, "fr": M_PARAKEET_V3, "de": M_PARAKEET_V3}.get(lang) or pack_for(lang, "standard")


def _words(rec, wav):
    s = rec.create_stream()
    s.accept_waveform(SR, wav)
    rec.decode_stream(s)
    r = s.result
    return r.text, list(r.tokens or []), list(r.timestamps or []), getattr(r, "lang", "")


def smart_segments(x, lang, rec, ends=None):
    """按意思切段（SmartLine + SmartCut，D-001D）：返回 [{core, before, after, b, e, from, why}]（core 从 from 开始，b 是切段认定的开口处）；rec = 草稿那份识别器。识别当作马上出结果"""
    import smart_cut as sc
    if lang not in _smart:
        _smart[lang] = (sc.TenVad(), sc.CutRule(lang))
    vad, rule = _smart[lang]
    boosts, needs, wants = [], [], []
    if LOW_CUT:
        x = low_cut(x)
    raw = np.asarray(x, dtype=np.float32)
    warm = []
    x = np.asarray(auto_gain(x, boosts, needs, wants, warm), dtype=np.float32)
    if not boosts:
        return []
    usual = 0.42 if lang == "zh" else 0.5
    probs = vad.windows(x, np.array([SMART_QUIET_THRESHOLD if QUIET_VAD and b >= QUIET_GAIN else usual for b in boosts]),
                        np.array([QUIET_VAD and nd >= FAINT_NEED for nd in needs]), SMART_FAINT_THRESHOLD, sc.BESIDE, np.array(needs) > AutoGain.MAX, sum(warm))

    def hear(b, e):
        if e - b < SR // 10:
            return None
        text, tokens, times, tag = _words(rec, x[b:e])
        return ("", [], []) if "nospeech" in tag and _drop("nospeech", text) else (text, tokens, times)

    out, last, saids = [], -1, []
    none = np.zeros(0, np.float32)
    for n, (f, t, now, why) in enumerate(sc.run(x, probs, lang, hear, rule, saids=saids)):
        a, b, keep = max(int(f * SR), 0), min(int(t * SR), len(x)), why == "sentence" or why.startswith("long")
        if b <= a:
            continue
        near = last >= 0 and a - last < SR // 20
        lead = a if near or lang != "zh" else max(a - SR * 7 // 10, last, 0)   # 中文句子前面多带 0.7 秒（SmartLine.LEAD_TENTHS）
        if a < HEAD_WINDOWS * 512 + 3 * SR:
            x = level_head(raw, x, wants, int(now * SR))
        k = loud(raw[a:b]) if LOUD_ON else None
        y = x if k is None else np.clip(raw * np.float32(k), -1, 1)
        out.append({"core": y[lead:b], "before": y[max(a - 3 * SR, 0):a] if near else none,
                    "after": y[b:min(b + SR * 3 // 2, int(now * SR))] if keep else none, "b": a, "e": b, "from": lead, "why": why, "said": saids[n]})
        last = b
        if ends is not None:
            ends.append(int(now * SR))
    return out


def decode_piece(rec, pack, lang, p, prev=""):
    """SpeechRecognizer.recognizePiece：连同两侧多带的声音一起听，按词的时刻只留这一段的字；返回没后处理的文字"""
    import smart_cut as sc
    before, core, after = p["before"], p["core"], p["after"]
    if not len(before) and not len(after):
        return decode(rec, loudness_gate([core])[0] if GATE_ON else core)[0]
    full = np.concatenate([before, core, after])
    if pack in COHERE_HF_CANDS or pack.startswith("sherpa-onnx-qwen3-asr"):   # 给不出词的时刻
        lead = min(len(before), 2 * SR)
        if lang != "en" or not lead or not prev.strip():
            return decode(rec, loudness_gate([core])[0] if GATE_ON else core)[0]
        import seam_merge
        text, how = seam_merge.trim_head(prev, decode(rec, np.concatenate([before[-lead:], core]))[0].strip(), lead / SR)[:2]
        if how == "plain":   # 对不上：只听这一段再认一次，免得重复一截
            return decode(rec, loudness_gate([core])[0] if GATE_ON else core)[0]
        return text
    text, tokens, times, tag = (xm_words if id(rec) in _xm_check else _words)(rec, full)
    if "nospeech" in tag:
        _drop("nospeech", text)
        return ""
    lag, lo = 0.27 if lang == "en" else 0.0, len(before) / SR
    t = sc.Heard.within(tokens, times, lo + lag if len(before) else -1.0, lo + len(core) / SR + lag if len(after) else 1e9, lang == "zh", prev,
                        p.get("said", ""), p.get("why") == "sentence")
    # 录音差时带着前一段一起听，模型会把这一段开头几个字整个跳过（两边都不算）：看着像漏了就单独再听一遍，补回来
    if lang == "zh" and (sc.Heard.suspect(tokens, times, lo, lo + len(core) / SR) if len(before) else not t):
        t = sc.Heard.refill(t, decode(rec, core)[0], prev if len(before) else "")
    return "" if xm_ghost(rec, t, core) and _drop("zh_ghost", t) else t


TAIL_ON = os.environ.get("E2E_TAIL", "1") != "0"   # 对照用：先切后剩下的轻声尾巴照样交
TAIL_GAP, TAIL_RISE = 12.0, 18.0


def beside_tail(seg, rest):
    """BesideTail.only（D-011D）：前半已经先切出去的一段 seg，后 rest 个采样是不是只有旁边很轻的人声。
    比前面小声 TAIL_GAP 以上、又不是从安静里冒出来 TAIL_RISE 以上的才算（冒出来的是坐得远的人紧接着回了一句，要留着）"""
    n = len(seg) - rest
    if n < 1600 or rest < 1600:
        return False
    db = lambda x: 10 * np.log10((np.asarray(x[:len(x) // 400 * 400], np.float64).reshape(-1, 400) ** 2).mean(1) + 1e-10)
    a, b = db(seg[:n]), db(seg[n:])
    top = float(np.percentile(b, 90))
    if top >= float(np.percentile(a, 90)) - TAIL_GAP:
        return False
    on = int(np.nonzero(b >= top - 8)[0][0])
    low = np.convolve(np.concatenate([a[-16:], b[:max(on, 1)]]), np.ones(4) / 4, "valid").min()
    return bool(top - low < TAIL_RISE)


def vad_segments(x, vad_model, silence=VAD_SILENCE, long_cut=None, cut_pause=None, cut_seconds=None, ends=None, lang=None, spans=None, overlaps=None):
    """返回 App 会交给识别的各段录音。说话检测给出的段短于 0.25 秒的丢掉；每段往前补最多 1 秒（不早于上一段结束；
    本身短于 0.4 秒的不补）。录音结束时还没说完的半句也交出去（长于 0.5 秒）。
    D-007H 长段先切（AudioCapture）：这句已连说满 2 秒（日语 3 秒，D-008H）时，提前那路（停顿 0.5 秒）一切就正式交出一段，
    正式那路之后切出的整段去掉已交出的部分。
    cut_pause / cut_seconds 默认取 LONG_TURN_PAUSE / 按 lang 取 long_turn_cut_seconds（扫参数用）；ends 给一个列表时，
    依次记下每段的交出时刻（采样点，= 那时已送进说话检测的录音长度）；spans 给一个列表时，依次记下每段在整条录音里的
    起止采样点（回放测试用它查“每个采样只交出一次”，capture_replay.py）。
    overlaps 给一个列表时启用切口重叠（AudioCapture.SEAM_OVERLAP，D-033L）：紧接着 12 秒必切点的下一段开头多带切口前
    SEAM_OVERLAP_SECONDS 秒，列表里依次记下每段开头重叠的采样数（spans 记的仍是不含重叠的起止）；不给时各段不带重叠
    （已有的测评按不带重叠量的，接文字去重后再切过去）。"""
    if long_cut is None:
        long_cut = LONG_TURN_CUT
    if cut_pause is None:
        cut_pause = LONG_TURN_PAUSE_EN if lang == "en" else LONG_TURN_PAUSE
    if cut_seconds is None:
        cut_seconds = long_turn_cut_seconds([lang]) if lang else LONG_TURN_CUT_SECONDS
    boosts, needs, wants = [], [], []
    spans = [] if spans is None else spans
    if LOW_CUT:
        x = low_cut(x)
    raw = np.asarray(x, dtype=np.float32)
    warm = []
    x = auto_gain(x, boosts, needs, wants, warm)   # D-026L：太小声的录音先放大（正常音量不变）
    early = long_cut and silence > cut_pause

    def level(upto):
        """AudioCapture.level：交出一段前把开麦头 5 秒补到和后面一样响（满 5 秒后只再补一次）"""
        n = HEAD_WINDOWS * 512
        if not done[0]:
            done[0] = upto >= n
            x[:n] = level_head(raw[:n], x[:n], wants, upto)

    done = [False]
    if TEN_ON:
        x = np.array(x, dtype=np.float32)
        p_main, p_early, p_hold = ten_tracks(x, boosts, needs, sum(warm))
        normal = vad = SpeechGate(p_main, x, silence)
        quiet, ev = None, SpeechGate(p_early, x, cut_pause, hold=p_hold) if early else None
        if early:
            normal.early, ev.main = ev, normal
        if HEAD_ON:
            normal.level = level
            if early:
                ev.level = level
    else:
        normal = vad = _make_vad(vad_model, silence)
        # 小声时用的那一路（门槛更低，D-029L）：两路同时听，现在这一路没在说话时才换
        quiet = _make_vad(vad_model, silence, QUIET_VAD_THRESHOLD) if QUIET_VAD else None
        ev = _make_vad(vad_model, cut_pause) if early else None
    segs, prev_end = [], 0
    cut_until, chain, last_end = -1, -1, -1
    hard_end = [-1]   # 上一刀是 12 秒必切时它切在哪（AudioCapture.hardEnd）

    def seam_from(fr):
        if overlaps is None or fr != hard_end[0]:
            return fr
        return min(max(fr - SR * SEAM_OVERLAP_SECONDS, now[0] - SR * 28, 0), fr)
    force = ForceCut() if FORCE_CUT else None
    open_from, speaking = 0, False   # 没切出来的这段话从哪开始（AudioCapture 的 draftFrom）
    open_back = 0
    now = [0]   # 当前已送进说话检测的采样点数 = 这时交出的段的交出时刻

    def extend(st, sm):
        nonlocal prev_end
        last = prev_end
        prev_end = st + len(sm)
        fr = max(last, st - PRE_ROLL, 0)
        if len(sm) < PRE_ROLL_MIN or fr >= st:
            return sm
        return np.concatenate([x[fr:st], sm])

    def take(min_len, detected=False):
        nonlocal cut_until, chain, open_from, last_end, prev_end
        while not vad.empty():
            st, sm = vad.front.start, np.asarray(vad.front.samples, dtype=np.float32)
            vad.pop()
            chain = -1
            rest = after_cut(st, sm, max(cut_until, last_end))   # 已经交出去的声音不再交第二遍（D-030L）
            if rest is not sm:
                prev_end = max(prev_end, st + len(sm))   # PreRoll.deliveredTo：下一句往前补不越过已交出的地方（D-032L）
                if rest is not None and len(rest) > min_len and not (TAIL_ON and needs[max(now[0] // 512 - 1, 0)] <= AutoGain.MAX and beside_tail(sm, len(rest))):
                    at = st + len(sm) - len(rest)
                    fr1 = seam_from(at)
                    segs.append(np.concatenate([x[fr1:at], rest]) if fr1 < at else rest)
                    if overlaps is not None:
                        overlaps.append(at - fr1)
                    if spans is not None:
                        spans.append((at, st + len(sm)))
                    if ends is not None:
                        ends.append(now[0])
            else:
                full = extend(st, sm)
                if len(sm) > min_len:
                    segs.append(full)
                    if overlaps is not None:
                        overlaps.append(0)
                    if spans is not None:
                        spans.append((st + len(sm) - len(full), st + len(sm)))
                    if ends is not None:
                        ends.append(now[0])
            if not detected:
                cut_until = -1
            open_from = last_end = st + len(sm)
            hard_end[0] = -1

    def take_early(detected):
        nonlocal cut_until, chain, prev_end, open_from, last_end
        while not ev.empty():
            st, n = ev.front.start, len(ev.front.samples)
            ev.pop()
            if not detected or n <= SR // 4:
                continue
            if chain < 0 or st < chain:
                chain = st
            end = st + n
            fr = max(prev_end, chain - PRE_ROLL, 0) if end - chain >= PRE_ROLL_MIN else chain
            # 起点不晚于正式那路认定的这段话的开头（D-032L）：小声时正式那路用低门槛、这一路还是 0.5，它认定的开口更晚，
            # 直接从它的起点交会把两者之间的话跳过去（真机 4e3b1e7 后半场至少 22 处共 35 秒）
            fr = max(min(fr, open_from) if EARLY_BACKFILL else fr, cut_until, last_end)
            if end - fr <= SR // 4:
                continue
            if end - fr >= int(SR * cut_seconds):
                segs.append(np.asarray(x[seam_from(fr):end], dtype=np.float32))
                if overlaps is not None:
                    overlaps.append(fr - seam_from(fr))
                hard_end[0] = -1
                if spans is not None:
                    spans.append((fr, end))
                if ends is not None:
                    ends.append(now[0])
                cut_until, chain, prev_end = end, -1, end
                open_from = last_end = end

    for i in range(0, len(x) - 511, 512):
        w = x[i:i + 512]
        now[0] = i + 512
        normal.accept_waveform(w)
        if quiet is not None:
            quiet.accept_waveform(w)
        if ev is not None:
            ev.accept_waveform(w)
        if force is not None:
            force.feed(w)
        detected = vad.is_speech_detected()
        if detected and not speaking:
            open_from = max(now[0] - DRAFT_PRE, 0)
            open_back = max(now[0] - PRE_ROLL - SR // 4, last_end, 0)   # AudioCapture.openFrom：第一刀是必切时也带开头补录
        speaking = detected
        take(SR // 4, detected)
        if ev is not None:
            take_early(detected)
        if force is not None and detected:
            fr = max(cut_until, min(open_from, open_back), last_end)
            end = force.cut_at(fr, now[0])
            if end > fr:
                if TEN_ON and HEAD_ON:
                    level(now[0])
                segs.append(np.asarray(x[seam_from(fr):end], dtype=np.float32))
                if overlaps is not None:
                    overlaps.append(fr - seam_from(fr))
                hard_end[0] = end
                if spans is not None:
                    spans.append((fr, end))
                if ends is not None:
                    ends.append(now[0])
                cut_until, chain, prev_end, open_from = end, -1, end, end
                last_end = end
        if quiet is not None:
            other = quiet if vad is normal else normal
            while not other.empty():
                other.pop()
            want = quiet if boosts[i // 512] >= QUIET_GAIN else normal
            if want is not vad and not detected:
                vad = want
                if vad.is_speech_detected() and last_end > cut_until:
                    cut_until = last_end
    vad.flush()
    now[0] = len(x)
    take(SR // 2)
    if LOUD_ON:   # AudioCapture.back
        for i, (a, b) in enumerate(spans[-len(segs):] if segs else []):
            a -= overlaps[len(overlaps) - len(segs) + i] if overlaps is not None else 0
            k = loud(raw[a:b])
            if k is not None:
                segs[i] = np.clip(raw[a:b] * np.float32(k), -1, 1)
    return segs


# ---------------------------------------------------------------- 识别后处理（SpeechRecognizer.cleanup）
_TAG = re.compile(r"<\|[^|]*\|>")
_JA_CHARS = "぀-ヿ㐀-䶿一-鿿ｦ-ﾟ々、。？！0-9"
_JA_INNER_SPACE = re.compile(f"(?<=[{_JA_CHARS}])\\s+(?=[{_JA_CHARS}])")
# 12-22 真机：HAAS 把单个英文字母（罩杯、字母代号）出成小写「私のdから」「gは2つ」→ 日语里孤立的单个小写字母改大写
_JA_LONE_LOWER = re.compile(r"(?<![A-Za-z])[a-z](?![A-Za-z])")


# R94：选了哪种语言就只出那种语言的字（SpeechRecognizer.dropForeign）
_KANA = "\u3041-\u3096\u309d\u309e\u30a1-\u30fa\u30fc-\u30fe\uff66-\uff9f"
_HANGUL = "\u1100-\u11ff\u3130-\u318f\uac00-\ud7a3"
_HAN = "\u3400-\u4dbf\u4e00-\u9fff"
_THAI, _LAO = "\u0e00-\u0e7f", "\u0e80-\u0eff"
_FOREIGN = {"zh": _KANA + _HANGUL + _THAI + _LAO, "ja": _HANGUL + _THAI + _LAO, "ko": _KANA + _HAN + _THAI + _LAO,
            "th": _KANA + _HANGUL + _HAN, "lo": _KANA + _HANGUL + _HAN}   # 老挝语没下专用模型时用泰语模型，出泰文，不能去
_FOREIGN = {k: re.compile(f"[{v}]+") for k, v in _FOREIGN.items()}
_FOREIGN_REST = re.compile(f"[{_KANA + _HANGUL + _HAN + _THAI + _LAO}]+")
_PROMPT_ONLY = re.compile(r"^[\W_]*(user|assistant|system)[\W_]*$", re.I)
_PROMPT_HEAD = re.compile(r"^language (none|chinese|cantonese|english|japanese|korean)(?![A-Za-z])\s*", re.I)


def drop_foreign(text, lang):
    rx = _FOREIGN.get(lang, _FOREIGN_REST)
    if not rx.search(text):
        return text
    t = rx.sub("", text).strip()
    return t if any(c.isalnum() for c in t) else ("" if _drop("foreign", text) else "")


def ru_noise_only(text):
    """D-001R（App: SpeechRecognizer.ruNoiseOnly）：俄语只有不到两个字母、或一半以上是拉丁字母 → 当没听清（GigaAM 纯噪声爱出单个字母/背景英语）"""
    letters = [c for c in text if c.isalpha()]
    if len(letters) <= 1:   # D-004R：带阿拉伯数字的（电话号码、钟点、房间号）不算噪声
        return not any("0" <= c <= "9" for c in text) or any(("a" <= c <= "z") or ("A" <= c <= "Z") for c in letters)
    return sum(("a" <= c <= "z") or ("A" <= c <= "Z") for c in letters) * 2 > len(letters)


# 老挝文写法统一成标准的合写（App: core/LaoText.norm）。TinyASR 出的老挝文几乎全是拆开写的：ສໍາຄັນ（ໍ+າ）、ຫນຶ່ງ（ຫ+ນ）、ຫມູ່（ຫ+ມ），
# 词表、数字规则、专名表里写的都是标准写法 ສຳຄັນ、ໜຶ່ງ、ໝູ່，对不上就漏（全量 10187 句识别结果里 6552 句带拆开写的字）。
_LO_AM = re.compile("\u0ecd([\u0ec8-\u0ecb]?)\u0eb2")   # 声调符号可能在 ໍ 前也可能夹在中间：ນ້ໍາ、ນໍ້າ → ນ້ຳ


def lo_norm(text):
    t = _LO_AM.sub("\\1\u0eb3", text)
    return t.replace("\u0eab\u0e99", "\u0edc").replace("\u0eab\u0ea1", "\u0edd").replace("\u0eab\u0ea5", "\u0eab\u0ebc")


def cleanup(text, lang):
    t = _TAG.sub("", text).replace("<unk>", "").strip()
    if lang == "lo":
        t = lo_norm(t)
    if lang in ("zh", "ko"):   # Qwen3-ASR 没听出话时漏出的提示词残片
        t = _PROMPT_HEAD.sub("", t)
        t = "" if _PROMPT_ONLY.match(t) else t
    t = drop_foreign(t, lang)
    if lang == "ru" and ru_noise_only(t):
        _drop("ru_noise", t)
        return ""
    if lang == "ja":
        t = _JA_INNER_SPACE.sub("", t)
        t = _JA_LONE_LOWER.sub(lambda m: m.group(0).upper(), t)
    if lang == "ms" and t and t[0].islower():
        t = t[0].upper() + t[1:]
    letters = [c for c in t if c.isalpha()]
    mostly_upper = len(letters) >= 3 and sum(c.isupper() for c in letters) > len(letters) * 0.8
    if not mostly_upper or lang in ("zh", "ja", "th", "ko", "lo", "hi"):
        return t
    low = t.lower()
    return low[:1].upper() + low[1:]


# ---------------------------------------------------------------- 英语后处理（EnglishAsrFixer）
_I = re.I
_NUM = r"(\d{3,4})"
_AFTER = (r"(?=\s*(?:$|[.,;:!?)]|(?:a\.?m\.?|p\.?m\.?|and|but|or|so|then|if|when|is|was|tomorrow|today|tonight|sharp|"
          r"instead|now|at|on|from|for|this|because)\b))")
_TIME_RULES = [
    re.compile(rf"\b(by|until|till|at|before|after)\s+{_NUM}\b{_AFTER}", _I),
    re.compile(rf"\b(pushed back to|pushed to|moved to|delayed to|delayed until|delayed till|rescheduled to|rescheduled for|"
               rf"brought forward to)\s+{_NUM}\b{_AFTER}", _I),
    re.compile(rf"\b(on the)\s+{_NUM}\b(?=\s*(?:$|[.,;:!?)]|(?:flight|train|bus|ferry|one|and|but|or|so|if)\b))", _I),
]
_TIME_IS_WHEN = re.compile(rf"\b{_NUM}\b(?=\s+is when\b)", _I)
_LABEL_BEFORE = re.compile(r"(?:flight|gate|room|number|no\.|row|seat|platform|track|bus|route|page|code|pin|extension|"
                           r"ext\.|[#$€£¥])\s*$", _I)
_UNIT_AFTER = re.compile(r"^\s*(?:%|percent|dollars?|bucks|euros?|pounds?|yuan|people|persons?|passengers?|miles?|"
                         r"kilometers?|km|meters?|metres?|feet|foot|degrees?|times|years?|months?|weeks?|days?|hours?|"
                         r"minutes?|seconds?|points?|pages?|grams?|kilos?|kg|lbs?|calories|[.:/-]?\d)", _I)
_NAME_RULES = [
    (re.compile(r"\bChicago('s)?,? (?:or|oh|o|a|all|of) ?hare\b", _I), r"Chicago\1 O'Hare"),
    (re.compile(r"\b(?:oh|o) ?hare (airport|international)\b", _I), r"O'Hare \1"),
]
_MISHEARD = [
    (re.compile(r"\b(listen|look|cheers|sorry|oi|g'day|no worries|nah|come on|see ya|alright|all right|right),? Nate\b", _I),
     r"\1, mate"),
    (re.compile(r"\b(buy|buys|buying|bought|purchase|purchases|purchased|purchasing|order|orders|ordered|ordering|sell|sells|"
                r"selling|sold)( it| them| stuff| things)? in both\b(?!\s+(?:of\b|the\b|these\b|those\b|\w+s\b))", _I),
     r"\1\2 in bulk"),
    (re.compile(r"\b(maps?), (apps?)\b", _I), r"\1 \2"),
    (re.compile(r"\bJo,? or not\b", _I), "joke or not"),
    (re.compile(r"\b(gonna|wanna|gotta) to (?=[a-z])", _I), r"\1 "),
    (re.compile(r"\bWhyd\b", _I), "Why'd"),
    # 真机 12-25：否定词后顿一下被打了逗号（he isn't, a famous singer），快模型翻反 → 去掉；只限“a/an + 一两个词”就到句末的
    (re.compile(
        r"(?<!\bif )(?<!\bunless )(?<!\bwhen )(?<!\bwhether )"
        r"(\b(?!or\b|and\b|but\b)[a-z]+ (?:is|are|was|were)(?:n't| not)|\b[a-z]+(?:'s|'re) not), "
        r"(?=an? (?!(?:bit|little|lot|few|couple|pity|shame)\b)[a-z]+(?: (?!(?:said|says|told|thinks|thought|is|was|has|had|will|can|did|does|came|went)\b)[a-z]+)?"
        r"(?: from (?:here|there|home))?(?:[.!?]|$|, (?:he|she|it|they|we|you|i)\b))", _I),
     r"\1 "),
]
_ECHO_SUFFIX = re.compile(r"\b([A-Za-z]{2,}?)(ly|ing|[bcdgklmnpstvz]er)\2\b", _I)
_ECHO_WORD = re.compile(r"\b([A-Za-z]{5,}) ([A-Za-z]{4,})\b")
_ECHO_KEEP = {"where", "here", "there", "ever", "more"}
_ING_WORDS = {"bring", "sting", "swing", "cling", "fling", "sling", "string", "spring", "wring", "thing", "sing", "ring",
              "king", "wing", "ping", "ding", "zing"}


def _drop_echoes(text):
    def suf(m):
        stem, tail = m.group(1), m.group(2)
        word = (stem + tail).lower()
        if tail.lower() == "ing" and any(word.endswith(w) for w in _ING_WORDS):
            return m.group(0)
        return stem + tail

    def wd(m):
        a, b = m.group(1), m.group(2)
        if len(a) > len(b) and a.lower().endswith(b.lower()) and b.lower() not in _ECHO_KEEP:
            return a
        return m.group(0)

    return _ECHO_WORD.sub(wd, _ECHO_SUFFIX.sub(suf, text))


def _as_time(digits):
    try:
        n = int(digits)
    except ValueError:
        return None
    h, m = n // 100, n % 100
    if not (1 <= h <= 12 and 1 <= m <= 59):
        return None
    return f"{h}:{m:02d}"


# G5（12-27）：字母加数字的型号被念成单词（ET five T、MU five seven three five、SU seven Pro）→ ET5T、MU5735、SU7 Pro。
# 只改三种：① 字母 + 一个数字词 + 单个大写字母；② 两到四个大写字母 + 两个以上数字词；③ 两到四个大写字母 + 一个数字词，
# 后面是句末/标点或 Pro/Max/Plus 这类型号后缀。AD、PM、OK、TV、US 这类本身是词或缩写的不算（AD one 不改）。
_MW = {"zero": "0", "oh": "0", "one": "1", "two": "2", "three": "3", "four": "4", "five": "5", "six": "6", "seven": "7",
       "eight": "8", "nine": "9"}
_MW1 = "(?:one|two|three|four|five|six|seven|eight|nine)"
_MWN = "(?:zero|oh|one|two|three|four|five|six|seven|eight|nine)"
_MODEL_STOP_EN = {"AD", "BC", "AM", "PM", "OK", "TV", "US", "UK", "EU", "UN", "ID", "IT", "OR", "IN", "ON", "AT", "NO", "SO",
                  "UP", "IS", "AS", "BY", "OF", "TO", "DO", "GO", "ME", "MY", "WE", "HE", "BE", "HI", "AN", "IF", "OH"}
_MODEL_EN = re.compile(r"\b([A-Z]{1,4})[ -](" + _MW1 + r")[ -]([B-HJ-Z])\b(?!['’]\w)"
                       r"|\b([A-Z]{2,4})[ -](" + _MW1 + r"(?:[ -]" + _MWN + r"){1,15})\b"
                       r"|\b([A-Z]{2,4})[ -](" + _MW1 + r")(?=\s*(?:[.,!?;:]|$)|[ -](?:Pro|Max|Plus|Ultra|Mini|Lite|Turbo)\b)")


def _models_en(t):
    def rep(m):
        g = m.groups()
        if g[0]:
            if g[0] in ("I", "A") or g[0] in _MODEL_STOP_EN:
                return m.group(0)
            return g[0] + _MW[g[1].lower()] + g[2]
        k = 3 if g[3] else 5
        if g[k] in _MODEL_STOP_EN:
            return m.group(0)
        return g[k] + "".join(_MW[w.lower()] for w in re.split(r"[ -]", g[k + 1]))
    return _MODEL_EN.sub(rep, t)


def english_fix(text):
    if not text:
        return text
    t = text
    for rx, rep in _NAME_RULES:
        t = rx.sub(rep, t)
    for rx, rep in _MISHEARD:
        t = rx.sub(rep, t)
    t = _drop_echoes(t)
    t = _models_en(t)
    if not any(c.isdigit() for c in t):
        return t
    times = []
    for rx in _TIME_RULES:
        def rep(m):
            tm = _as_time(m.group(2))
            if tm is None:
                return m.group(0)
            if m.group(2) not in times:
                times.append(m.group(2))
            return m.group(0)[:m.start(2) - m.start()] + tm
        t = rx.sub(rep, t)
    cur = t

    def when(m):
        tm = _as_time(m.group(1))
        if tm is None or _LABEL_BEFORE.search(cur[:m.start()]):
            return m.group(0)
        if m.group(1) not in times:
            times.append(m.group(1))
        return tm
    t = _TIME_IS_WHEN.sub(when, t)
    for d in times:
        tm = _as_time(d)
        if tm is None:
            continue
        cur = t

        def again(m, tm=tm, cur=cur):
            before, after = cur[:m.start()], cur[m.end():]
            if _LABEL_BEFORE.search(before) or _UNIT_AFTER.search(after):
                return m.group(0)
            return tm
        t = re.sub(rf"(?<![\d:.]){d}(?![\d:])", again, t)
    return t


# ---------------------------------------------------------------- 中文同音纠错（ChineseHomophoneFixer，SenseVoice、Qwen3-ASR 的中文结果）
_zh = None


def zh_fix(text, ctx_hot=False):
    """SpeechRecognizer.fixZh：对话不在成人语境、这句自己也没有明确成人说法时（AdultContext.peek 为假）按 cold 规则纠错；
    纠完若在成人语境，再做成人语境专用纠错。ctx_hot = 最近几句里有明确的成人话（AdultContext.windowActive）。"""
    global _zh
    if _zh is None:
        sys.path.insert(0, str(HERE.parent / "bench"))
        try:
            import zh_correct  # noqa
            _zh = zh_correct
        except Exception as e:  # 依赖没装（pypinyin/jieba）：不纠错，报告里注明
            print(f"  !! 中文同音纠错没加载（{e}），中文结果不纠错", flush=True)
            _zh = False
    if not _zh or not text:
        return text
    import adult_lexicon
    lit = adult_lexicon.is_adult(text, "zh")
    hot = ctx_hot or lit
    # D-001O：只因成人语境/亲密模式才不按 cold 规则时，两字整换要声调一样（zh_correct.tone_ok）
    fixed = _zh.correct_common(_zh.correct(text, cold=not hot, tone=hot and not lit)[0])
    return _zh.correct_ctx(fixed) if (ctx_hot or adult_lexicon.is_adult(fixed, "zh")) else fixed


def post(text, lang, pack, ctx_hot=False):
    """SpeechRecognizer.recognize 里的后处理：cleanup → 英语规则 / 中文同音纠错（SenseVoice、Qwen3-ASR）→ 新词纠错（各语言，D-001W）"""
    return new_words_fix(_post(text, lang, pack, ctx_hot), lang)


_nw = None


def new_words_fix(text, lang):
    """NewWords.fixAsrText：写好的错写 + 中文新词按读音（连声调）纠（团拨→团播）；依赖没装时只做写好的错写"""
    global _nw
    if _nw is None:
        sys.path.insert(0, str(HERE.parent / "bench"))
        import new_words  # noqa
        try:
            _nw = (new_words.shared(), new_words.zh_fixer())
        except Exception as e:
            print(f"  !! 新词同音纠错没加载（{e}），只换写好的错写", flush=True)
            _nw = (new_words.shared(), None)
    return _nw[0].fix_asr(text, lang, _nw[1]) if text else text


_punct = None   # 小米特大用的加标点模型（build_recognizer 里加载）


def _post(text, lang, pack, ctx_hot=False):
    if lang == "zh" and pack == M_XM_ZH and text:   # 小米出全大写英文、不带标点
        import zh_punct
        text = zh_punct.fix_case(text)
        text = _punct.segment(text) if _punct else text
    t = cleanup(text, lang)
    if lang == "vi" and pack == M_ZIP_VI and t and _vi_punct is not None:   # App: SpeechRecognizer.fixBase → ViPunct.restore
        return _vi_punct.restore(t.lower())
    if lang == "en":
        return english_fix(t)
    if lang == "zh" and pack == M_XASR_ZH:   # X-ASR 的中文标点后面带空格（“关系， 然后”），中文字和中文标点旁边的空格去掉
        t = re.sub(r"(?<=[\u3400-\u9fff，。？！、；：]) +| +(?=[\u3400-\u9fff，。？！、；：])", "", t)
    if lang == "zh" and pack in (M_SENSEVOICE, M_QWEN3_ASR, M_XASR_ZH, M_XM_ZH) and t:   # D-015L：Qwen3 的中文结果也纠
        t = zh_fix(t, ctx_hot)
    if lang == "zh" and t:
        # R87（用户 12-24）：中文里的数字统一显示成阿拉伯数字，各模型、两档都做（SpeechRecognizer.fixZh 最后一步，asr/ZhNumbers.kt）
        t = zh_numbers.normalize(t)
    if lang == "ja" and t:
        t = zh_numbers.models(t)   # G5：日语识别结果里的字母加汉字数字型号（M十六 → M16），ZhNumbers.out 同步
    return t


# ---------------------------------------------------------------- 自动模式判断语种
def is_no_speech(code):
    return re.sub(r"[<|>]", "", code or "").strip().lower() == "nospeech"


_FILLERS = {"嗯", "呃", "额", "唔", "恩", "啊", "哼", "嗯嗯", "啊啊", "呃呃", "え", "あ", "ん", "う", "えー", "あー", "うー", "んー",
            "ええと", "um", "uh", "hmm", "hm", "mm", "mhm", "erm", "er", "ah",
            "그", "아", "어", "음", "으", "오", "흠", "에", "아아", "어어", "으음", "ừm", "ờm", "อืม", "เอ่อ", "อ่า", "ອືມ", "ເອີ",
            "ээ", "эээ", "эм", "мм", "ммм", "хм", "гм"}


def is_unclear(text):
    t = _TAG.sub("", text or "")
    # 泰文、老挝文、印地文的元音和声调（M 类）也算进长度：ดี（好）、ບໍ່（不）都只有一个辅音字母
    meaningful = [c for c in t if c.isalnum() or unicodedata.category(c)[0] == "M"]
    if not any(c.isalnum() for c in meaningful):
        return True
    if len(meaningful) == 1:
        c = meaningful[0]
        han = "CJK UNIFIED" in unicodedata.name(c, "")
        # 单个韩文字（네）、数字（3）、越南语 ừ 也是完整回答
        if not (han or "가" <= c <= "힣" or c.isdigit() or c.lower() == "ừ") or c in _FILLERS:
            return True
    # Python 的 \w 不含泰文、老挝文的上下元音和声调（属于 M 类），先按字符分类切词，和 Kotlin 的 \p{L}\p{M}\p{N} 一致
    words = "".join(ch if ch == "\u30fc" or unicodedata.category(ch)[0] in "LMN" else " " for ch in t.lower()).split()
    return bool(words) and all(w in _FILLERS for w in words)


def few_han(tag, text, seconds):
    """中英轮流说时，SenseVoice 判成中文但字少得可疑：含糊、很短的英语常这样（SpeechRecognizer.fewHan）"""
    return "ja" in tag or "ko" in tag or len(re.findall("[\u4e00-\u9fff]", text)) <= max(2, 2.5 * seconds)


def latin_only(text):
    """判成中文，出的却全是英文（SpeechRecognizer.latinOnly）"""
    return not re.search("[\u4e00-\u9fff]", text) and len(re.findall("[A-Za-z]{2,}", text)) >= 2


def more_english(tag, text, english):
    """英语的快模型认出的词比汉字多：算英语（SpeechRecognizer.moreEnglish）"""
    han, words = len(re.findall("[\u4e00-\u9fff]", text)), len(re.findall("[a-z']+", english.lower()))
    return words >= 1 and ("ja" in tag or "ko" in tag or han <= 2 or han < words)


def pick_lang(code, text, a, b, last=None):
    c = re.sub(r"[<|>]", "", code or "").strip().lower()
    c = "zh" if c == "yue" else c
    pair = [a, b]
    # D-011L J9：中文 + 英语时，SenseVoice 常把“中文夹英文词”标成英语（CS-Dialogue 干净/外放/嘈杂 7/15/27% 被判成英语、交给英语模型、
    # 中文全丢）；它写出来的文字里有 2 个以上汉字就按中文（夹杂句判对 93/86/74%→98/95/87%，英语母语者真人录音判成中文 ≤0.4%）
    if c == "en" and "zh" in pair and "en" in pair and sum(1 for ch in text if "\u4e00" <= ch <= "\u9fff") >= 2:
        return "zh"
    if c == "en" and "en" in pair:   # 日语、韩语夹英文词同理
        if "ja" in pair and sum(1 for ch in text if "\u3040" <= ch <= "\u30ff") >= 2:
            return "ja"
        if "ko" in pair and sum(1 for ch in text if "가" <= ch <= "힣") >= 2:
            return "ko"
    for l in pair:
        if l in SENSEVOICE_LANGS and l == c:
            return l
    for l in pair:
        if l not in SENSEVOICE_LANGS:
            return l
    if any("぀" <= ch <= "ヿ" for ch in text):
        by = "ja"
    elif any("가" <= ch <= "힣" or "ᄀ" <= ch <= "ᇿ" or "㄰" <= ch <= "㆏" for ch in text):
        by = "ko"
    elif any("CJK UNIFIED" in unicodedata.name(ch, "") for ch in text):
        by = "zh"
    elif any(ch.isascii() and ch.isalpha() for ch in text):
        by = "en"
    else:
        by = None
    if by in pair:
        return by
    if "en" in pair and by is not None and by != "en":   # 英语 + 中/日/韩，写出来的却是第三种亚洲文字 → 不是英语
        return next(l for l in pair if l != "en")
    return b if last == a else a if last == b else b


def pick_lang_whisper(code, a, b, last=None):
    pair = [a, b]
    c = (code or "").strip().lower()
    # 12-30 语言模块给了 Whisper 代码表的先按它认（SpeechRecognizer.pickLangWhisper 同一段）：本语言自己的代码优先；
    # 这一对里有乌尔都语时 hi/ur 都归乌尔都语，没有才按下面的老规则归印地语
    for l in pair:
        if l == c and l in MODULE_WHISPER_CODES:
            return l
    if c not in pair:
        for l in pair:
            if c in MODULE_WHISPER_CODES.get(l, ()):
                return l
    mapped = {"hi": "hi", "ur": "hi", "ms": "ms", "id": "ms", "jw": "ms", "jv": "ms", "su": "ms", "lo": "lo",
              "yue": "zh", "zh": "zh"}.get(c)
    if c == "th":
        mapped = "th" if "th" in pair else "lo"
    # 12-29 印尼语、菲律宾语（SpeechRecognizer.pickLangWhisper 同一段）
    if c == "ms":
        mapped = "ms" if ("ms" in pair or "id" not in pair) else "id"
    elif c in ("id", "jw", "jv", "su"):
        mapped = "id" if "id" in pair else "ms"
    elif c in ("tl", "fil"):
        mapped = "tl"
    # 12-29 西葡法德：近亲语种归回去（SpeechRecognizer.pickLangWhisper 同一段）
    if c == "gl":
        mapped = "pt" if "pt" in pair and "es" not in pair else "es" if "es" in pair and "pt" not in pair else None
    elif c == "ca":
        mapped = "es" if "es" in pair else "fr" if "fr" in pair else None
    elif c in ("oc", "br", "ht"):
        mapped = "fr"
    elif c in ("lb", "nl", "yi", "af"):
        mapped = "de"
    if mapped is None and c in ("en", "ja", "vi", "ko", "ar", "ru", "es", "pt", "fr", "de"):
        mapped = c
    if mapped in pair:
        return mapped
    if c:
        rare = [l for l in pair if l in WHISPER_LID_LANGS]
        if len(rare) == 1:
            return rare[0]
    return b if last == a else a if last == b else b


WHISPER_FAMILY = {"hi": {"hi", "ur"}, "lo": {"lo", "th", "km", "vi"}, "ms": {"ms", "id", "jw", "jv", "su"},
                  "es": {"es", "gl", "ca", "pt", "it"}, "pt": {"pt", "gl", "es", "it"},
                  "fr": {"fr", "oc", "br", "ht", "ca"}, "de": {"de", "lb", "nl", "yi", "af"},
                  "id": {"id", "ms", "jw", "jv", "su"}, "tl": {"tl", "fil", "id", "ms", "jw"}, **MODULE_WHISPER_CODES}


_ASIAN_TAGS = ("zh", "ja", "ko")


def _checked_side(a, b):
    """SpeechRecognizer.checkedSide：这一对里能靠 SenseVoice 复核的那一方（中/日/韩，且另一方要靠 Whisper 判断）"""
    if a in _ASIAN_TAGS and b in WHISPER_LID_LANGS:
        return a
    if b in _ASIAN_TAGS and a in WHISPER_LID_LANGS:
        return b
    return None


def needs_sv_check(whisper_code, a, b):
    """SpeechRecognizer.needsSenseVoiceCheck：中/日/韩 + 老挝/印地/马来，Whisper 说的既不是中日韩那一方也不是对方那一族 → 再问 SenseVoice"""
    own = _checked_side(a, b)
    if own is None:
        return False
    other = b if own == a else a
    c = (whisper_code or "").strip().lower()
    c = "zh" if c == "yue" else c
    return bool(c) and c != own and c not in WHISPER_FAMILY.get(other, {other})


def pick_lang_whisper_checked(whisper_code, sv_code, a, b, last=None):
    """SpeechRecognizer.pickLangWhisperChecked（D-006L）。中文只认 SenseVoice 标“中文”，不认“粤语”：
    老挝语录音 Whisper 判偏时 SenseVoice 大多标成粤语（lid_bench：老挝 外放/嘈杂 91.5/88.3 → 93.1/91.4，中文只差 0–0.4）"""
    if needs_sv_check(whisper_code, a, b):
        sv = re.sub(r"[<|>]", "", sv_code or "").strip().lower()
        if sv == _checked_side(a, b):
            return sv
    return pick_lang_whisper(whisper_code, a, b, last)


def tagged_third_lang(code, a, b):
    """SpeechRecognizer.taggedThirdLang：SenseVoice 标的是这一对以外的中英日韩"""
    c = re.sub(r"[<|>]", "", code or "").strip().lower()
    c = "zh" if c == "yue" else c
    if "th" in (a, b):   # 泰语吵时标英语、Whisper 说中文的很多，不改判；英语 + 泰语没收益
        other = b if a == "th" else a
        if other == "en" or (other == "zh" and c == "en"):
            return False
    return c in SENSEVOICE_LANGS and c not in (a, b)


def needs_whisper_assist(a, b):
    """这一对语言的自动模式要不要用 Whisper 复核：一方是越南语/泰语，另一方是 SenseVoice 能判断的语言"""
    pair = [a, b]
    return any(l in WHISPER_ASSIST_LANGS for l in pair) and any(l in SENSEVOICE_LANGS for l in pair)


def pick_lang_assisted(code, text, whisper_code, a, b, last=None):
    """SpeechRecognizer.pickLangAssisted：先按 SenseVoice 的标签判断（pick_lang）；
    判成越南语/泰语一方就定了；判成中/英/日/韩一方时，Whisper 认出是越南语/泰语（或常和泰语混的老挝/高棉/缅甸语，
    另一方不是越南语时再加越南语）才改判。"""
    base = pick_lang(code, text, a, b, last)
    if not needs_whisper_assist(a, b):
        return base
    pair = [a, b]
    w = (whisper_code or "").strip().lower()
    if base not in SENSEVOICE_LANGS:   # 标成第三种语言：Whisper 说是中/英/日/韩那一方就按那一方
        own = next(l for l in pair if l in SENSEVOICE_LANGS)
        return own if tagged_third_lang(code, a, b) and ("zh" if w == "yue" else w) == own else base
    x = next(l for l in pair if l in WHISPER_ASSIST_LANGS)
    if x == "vi":
        near = {"vi"}
    else:
        near = {"th", "lo", "km", "my"} | (set() if "vi" in pair else {"vi"})
    return x if w in near else base


def has_arabic_script(text):
    return sum("؀" <= c <= "ۿ" or "ݐ" <= c <= "ݿ" for c in text or "") >= 2


# ---------------------------------------------------------------- 一轮说话里几段识别结果拼接（SpeechHold.join）
_KEEP_END = "？！?!，、,;；:：…—-؟،؛"
_FULL_STOPS = "。.．｡।"


def _broken_tail(head, b):
    ml = re.search(r"([A-Za-zÀ-˿']+)$", head)
    mf = re.match(r"([A-Za-zÀ-˿']+)", b)
    if not ml or not mf:
        return 0
    last, first = ml.group(1), mf.group(1)
    if len(first) < 2 or len(first) >= len(last) or len(first) > 12:
        return 0
    return len(first) if last.lower().endswith(first.lower()) else 0


def join_two(a, b, lang):
    a, b = a.strip(), b.strip()
    if not a:
        return b
    if not b:
        return a
    head = a.rstrip(_FULL_STOPS + " \t\n")
    if not head:
        return b
    cut = _broken_tail(head, b)
    if cut > 0:
        b = b[cut:].lstrip(" \t\n,.")
        return a if not b else f"{head} {b}"
    keep = head[-1] in _KEEP_END
    if lang == "zh":
        return head + ("" if keep else "，") + b
    if lang == "ja":
        return head + ("" if keep else "、") + b
    if lang in ("th", "lo"):
        return f"{head} {b}"
    if lang == "ar":   # 阿拉伯语用阿拉伯逗号
        return head + (" " if keep else "، ") + b
    return head + (" " if keep else ", ") + b


def join_recognized(texts, lang):
    good = [t for t in texts if not is_unclear(t)]
    for t in texts:
        if t and is_unclear(t):
            _drop("unclear", t)
    if not good:
        return texts[0] if texts else ""
    out = good[0]
    for t in good[1:]:
        out = join_two(out, t, lang)
    return out
