"""印地语(hi)/马来语(ms)离线识别候选模型实测：sherpa-onnx 2.0.4、按 App 方式切段，和现用 Omnilingual 300M/1B 对照。

数据：release speech-e2e 的 real-{hi,ms}.tar.gz（解开是 {lang}/manifest.jsonl + wav/），每个语料最多 --limit 句（固定种子，
与 e2e_bench.load_items 相同的抽样），干净录音（不加外放/底噪），app_chain.vad_segments 切段后逐段识别、cleanup、join_recognized。

子命令（CI 工作流 .github/workflows/speech-e2e-hims-asr.yml 依次调用）：
  plan   ：按候选列表算出要跑哪些作业组（matrix）
  fetch  ：下载 / 转换候选模型到 models/<候选名>/（k2-fsa 官方包、Hugging Face 第三方 sherpa 包、HF Whisper 微调转换、Omnilingual 加文字偏置）
  bench  ：逐个候选识别，写明细 jsonl（每句一行 + 每个候选一行 meta：大小、加载耗时、加载失败原因）
  report ：合并明细 → hims-asr-report.md / hims-asr-summary.json
  pack   ：把候选模型目录打包成 asr-<候选名>.tar.bz2（以后 App 下载用）

打分：词错误率（WER）+ 字错误率（CER，去空格按字符）。印地语打分前两边都做规范化：NFKC、去 nukta(U+093C)、ँ→ं、去 ZWJ/ZWNJ。
"""
import argparse
import collections
import json
import os
import re
import shutil
import subprocess
import sys
import time
import unicodedata
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import app_chain as ac  # noqa: E402

SR = 16000
K2 = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"
LANG_ZH = {"hi": "印地语", "ms": "马来语", "lo": "老挝语", "zh": "中文", "en": "英语", "ja": "日语", "ko": "韩语",
           "vi": "越南语", "th": "泰语", "ru": "俄语", "es": "西班牙语", "pt": "葡萄牙语", "fr": "法语", "de": "德语",
           "ar": "阿拉伯语", "id": "印尼语", "tl": "菲律宾语",
           "tr": "土耳其语", "it": "意大利语", "fa": "波斯语", "bn": "孟加拉语", "ur": "乌尔都语"}
CHAR_LANGS = ("zh", "ja", "ko", "th", "lo")   # 按字算错误率（同 e2e_bench）
DENOISE_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models"
# 降噪前端（sherpa-onnx OfflineSpeechDenoiser，16k）：名字 → 模型文件
DENOISERS = {"gtcrn": "gtcrn_simple.onnx", "dpdf": "dpdfnet2.onnx", "dpdfb": "dpdfnet_baseline.onnx", "voxlock": "voxlock_chunk_int8.onnx"}
# VoxLock（Apache-2.0，27M）：目标说话人提取，只留主说话人、去掉旁边人说话（作者测 Krisp 集 WER 23.2%→5.0%）；sherpa 2.0.1 起内置
# 要用 sherpa 转好的包（带 model_type 元数据；HF 上作者原始 onnx 没有，sherpa 会报错）
VOXLOCK_URL = f"{DENOISE_URL}/sherpa-onnx-voxlock-int8.tar.bz2"

# ---------------------------------------------------------------- 候选模型
# kind：omni / nemo_ctc / nemo_tdt / zip_tdt / zip_ctc / whisper / moonshine / moonshine_v2 / moonshine_voice / online_tdt / chanpaai / openthai_ort / poopey_ort
# src：k2:<官方包名> | hf:<repo>[/<子目录>] | whisper-hf:<repo>（转换）| w2v-hf:<repo>（转换）| nemo-hf:<repo>（NeMo 导出）
# group：CI 作业组（同组在一个作业里依次跑）
C = {}


def cand(key, langs, kind, src, group, note, ctrl=False, **opts):
    C[key] = dict(key=key, langs=langs, kind=kind, src=src, group=group, note=note, ctrl=ctrl, opts=opts)


# 对照：App 现用
cand("omni300", ["hi", "ms", "lo", "id", "tl"], "omni", "k2:" + ac.M_OMNI_300M, {"hi": "hi1", "ms": "ms", "lo": "lo", "id": "id", "tl": "tl"},
     "App 现用标准档：Meta Omnilingual ASR 300M CTC v2 int8（1600 语）", ctrl=True)
cand("omni1b", ["hi", "ms", "lo", "id", "tl"], "omni", "k2:" + ac.M_OMNI_1B, {"hi": "hi1", "ms": "ms", "lo": "lo", "id": "id", "tl": "tl"},
     "App 现用高质量档：Omnilingual 1B CTC v2 int8", ctrl=True)
cand("omni300-deva", ["hi"], "omni", "k2:" + ac.M_OMNI_300M, {"hi": "hi1"},
     "Omnilingual 300M + 输出层加偏置：只许天城文/拉丁字母/标点（压掉乌尔都文、古吉拉特文等）", bias="deva")
cand("omni1b-deva", ["hi"], "omni", "k2:" + ac.M_OMNI_1B, {"hi": "hi1"},
     "Omnilingual 1B + 同样的天城文偏置", bias="deva")
# 印地语
cand("indicconf-hi", ["hi"], "nemo_ctc", "hf:daxpatel235/sherpa-onnx-indicconformer-hi-ctc-int8", {"hi": "hi1"},
     "AI4Bharat IndicConformer 印地语 CTC（第三方 sherpa 转换，只留印地语输出层，int8），MIT",
     inc=[r"int8\.onnx$", r"tokens\.txt$"])
cand("shruti-hi", ["hi"], "moonshine", "hf:udgamlabs/Shruti-ONNX/hi/sherpa-onnx", {"hi": "hi1"},
     "UDGAM Shruti 印地语（Moonshine 结构 55M，印英夹杂，4-bit 权重），Apache-2.0", inc=[r"\.onnx$", r"tokens\.txt$"])
cand("lekhan-hi", ["hi"], "online_tdt", "hf:Henil1/indic-lekhan/640ms", {"hi": "hi1"},
     "indic-lekhan 流式 Zipformer 26M（IndicVoices/Kathbath/Shrutilipi 训练，印地语专用 joiner，640ms 块），CC-BY-4.0",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner-hi\.int8\.onnx$", r"^tokens\.txt$"])
cand("indicconf600-hi", ["hi"], "nemo_ctc", "hf:Sporer/sherpa-onnx-indic-conformer-600m-ctc-hi-int8", {"hi": "hi2"},
     "AI4Bharat IndicConformer 600M 多语 CTC 支（第三方 sherpa 转换，印地语词表掩码，int8），MIT",
     inc=[r"int8\.onnx$", r"tokens\.txt$"])
cand("whisper-hi-base", ["hi"], "whisper", "whisper-hf:vasista22/whisper-hindi-base", {"hi": "hi2"},
     "vasista22 Whisper base 印地语微调（Vistaar），本工作流转换 int8，Apache-2.0", base="base")
cand("whisper-hi-small", ["hi"], "whisper", "whisper-hf:vasista22/whisper-hindi-small", {"hi": "hi2"},
     "vasista22 Whisper small 印地语微调（Vistaar：GramVaani/ULCA/Shrutilipi/FLEURS 训练），本工作流转换 int8，Apache-2.0",
     base="small")
cand("whisper-hi-medium", ["hi"], "whisper", "whisper-hf:vasista22/whisper-hindi-medium", {"hi": "hi2"},
     "vasista22 Whisper medium 印地语微调（同上），本工作流转换 int8，Apache-2.0", base="medium")
cand("whisper-hi-small-pad30", ["hi"], "whisper", "whisper-hf:vasista22/whisper-hindi-small", {"hi": "hi2"},
     "同 whisper-hi-small，但每段补静音到 30 秒再识别（和 HF 训练时一致，编码器更慢）", base="small",
     dir="whisper-hi-small", tail=3000)
# 马来语
cand("scicom-tdt", ["ms", "id"], "zip_tdt", "hf:Scicom-intl/Tiny-Malaysian-STT-Transducer", {"ms": "ms", "id": "id"},
     "Scicom Tiny Malaysian STT：Zipformer 转写器 42M（马来/英/华/淡米尔，含马来西亚口语、电话音），Apache-2.0",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner\.int8\.onnx$", r"^tokens\.txt$"])
cand("scicom-ctc", ["ms"], "zip_ctc", "hf:Scicom-intl/Tiny-Malaysian-STT-CTC", {"ms": "ms"},
     "Scicom Tiny Malaysian STT：Zipformer CTC 37M（同上），Apache-2.0", inc=[r"^model\.int8\.onnx$", r"^tokens\.txt$"])
cand("whisper-turbo", ["ms", "hi", "lo", "id", "tl"], "whisper", "k2:sherpa-onnx-whisper-turbo", {"ms": "ms", "hi": "hi1", "lo": "lo", "id": "id", "tl": "tl"},
     "OpenAI Whisper large-v3-turbo（k2 官方 int8；以前 FLEURS 马来语最好；印地语以前被 sherpa 每秒 6 词元上限截断，这次放开）")
for nm, repo, base in [("tiny", "mesolitica/malaysian-whisper-tiny", "tiny"),
                       ("base", "mesolitica/malaysian-whisper-base", "base"),
                       ("small-v3", "mesolitica/malaysian-whisper-small-v3", "small"),
                       ("medium-v2", "mesolitica/malaysian-whisper-medium-v2", "medium"),
                       ("turbo-v3", "mesolitica/Malaysian-whisper-large-v3-turbo-v3", "turbo")]:
    cand(f"mswhisper-{nm}", ["ms"], "whisper", f"whisper-hf:{repo}", {"ms": "ms"},
         f"mesolitica Malaysian Whisper {nm}（马来西亚口语/混语大规模微调），本工作流转换 int8", base=base)
cand("mswhisper-small-v3-pad30", ["ms"], "whisper", "whisper-hf:mesolitica/malaysian-whisper-small-v3", {"ms": "ms"},
     "同 mswhisper-small-v3，但每段补静音到 30 秒再识别", base="small", dir="mswhisper-small-v3", tail=3000)

# D-001IT（12-29）：印尼语、菲律宾语（他加禄语）。资料见 roadmap 第六节 D-001IT
cand("fc-tl", ["tl"], "nemo_tdt", "hf:LukeJacob2023/sherpa-onnx-stt_tl_fastconformer_hybrid_large", {"tl": "tl"},
     "NCSpeech FastConformer 混合大号 115M 菲律宾语（约 520 小时，自报 FLEURS 9.3%；第三方 sherpa 转换，fp32），CC BY 4.0",
     inc=[r"^encoder\.onnx$", r"^decoder\.onnx$", r"^joiner\.onnx$", r"^tokens\.txt$"])
cand("fc-tl-int8", ["tl"], "nemo_tdt", "local:fc-tl-int8", {"tl": "tl"},
     "同 fc-tl，编码器动态量化 int8（本机转）")
cand("dolphin-small", ["id", "tl"], "dolphin_ctc", "k2:sherpa-onnx-dolphin-small-ctc-multi-lang-int8-2025-04-02", {"id": "id", "tl": "tl"},
     "Dolphin small CTC（东方 40 语，含印尼、他加禄；k2 官方 int8）")
cand("qwen3-06", ["id", "tl"], "qwen3", "k2:" + ac.M_QWEN3_ASR, {"id": "id", "tl": "tl"},
     "Qwen3-ASR 0.6B int8（App 普通话高质量档已在用；公开成绩印尼 FLEURS 7.9、口语 17.6，菲律宾 36.1）")

# 老挝语（12-14 用户：老挝语用真人+合成测试优化）。App 现在用泰语 Zipformer 识别老挝语（输出泰文，打分时换写成老挝文）
# D-007L（12-16 用户：体积不限、各语言可用专用模型）：韩语专用 Zipformer（KsponSpeech 韩语自发口语训练，k2 官方 sherpa 包）
cand("zip-ko", ["ko"], "zip_tdt", "k2:sherpa-onnx-zipformer-korean-2024-06-24", {"ko": "ko"},
     "Zipformer 韩语（KsponSpeech 自发口语 965 小时，k2 官方）")
# D-008L（12-17）：日韩日常口语（MagicHub/HTH/CallHome 17–48%）。资料见 roadmap 第六节 D-008L
cand("zipko174", ["ko"], "online_zip", "hf:kangkyu/icefall-asr-ko-streaming-zipformer-174m", {"ko": "ko"},
     "流式 Zipformer 韩语 156M（KsponSpeech + AI-Hub 自由对话 + 会议 约 6500 小时，自报 Kspon 7.5%，chunk-64 int8，Apache-2.0）",
     inc=[r"^encoder-.*chunk-64-.*\.int8\.onnx$", r"^decoder-.*chunk-64-.*\.int8\.onnx$",
          r"^joiner-.*chunk-64-.*\.int8\.onnx$", r"^tokens\.txt$"])
cand("kanaria-ja", ["ja"], "zip_tdt", "hf:Parakeet-Inc/kanaria/onnx/v1_0", {"ja": "ja"},
     "Kanaria v1.0 日语 RNN-T 262M（ReazonSpeech v2 + YODAS 约 4.4 万小时，自报 TEDxJP 7.5%，int8 编码器，Apache-2.0）",
     inc=[r"^encoder\.q8\.onnx$", r"^decoder\.onnx$", r"^joiner\.onnx$", r"^tokens\.txt$", r"^model\.json$"])
cand("zipth", ["lo"], "zip_tdt", "k2:" + ac.M_ZIP_TH, {"lo": "lo"},
     "App 现用：泰语 Zipformer 转写器直接识别老挝语（输出泰文）", ctrl=True)
for nm, base in [("base", "base"), ("medium", "medium")]:
    cand(f"whisper-lo-{nm}", ["lo"], "whisper", f"whisper-hf:alphaedge-ai/whisper-{nm}-lao-16384", {"lo": "lo"},
         f"alphaedge-ai Whisper {nm} 老挝语微调（自定义 16384 词表，本工作流转换 int8，可能转不了）", base=base)


# 12-14 基线 base-v4：韩语 Moonshine tiny 干净 9.6%，外放 58.7%、嘈杂 68.9%（插字/乱字为主），中文 SenseVoice 嘈杂 38%，
# 日语 HAAS 嘈杂 26%。对比：App 现用 + 降噪前端（GTCRN / DPDFNet）、其他离线模型，全部按 clean/phone/noisy 三种条件测。
# kind=app：按 App 方式加载（app_chain.build_recognizer，dir 必须是 App 的模型包名）
for lg, pack, nm in [("ko", ac.M_MOONSHINE_KO, "Moonshine tiny 韩语"), ("zh", ac.M_SENSEVOICE, "SenseVoice 2024"),
                     ("ja", ac.M_HAAS_JA, "HAAS 日语"), ("en", ac.M_PARAKEET_EN, "Parakeet TDT 0.6B v2（英语是高质量档）"),
                     ("vi", ac.M_ZIP_VI, "Zipformer 越南语"), ("th", ac.M_ZIP_TH, "Zipformer 泰语")]:
    cand(f"app-{lg}", [lg], "app", "k2:" + pack, {lg: lg}, f"App 现用标准档：{nm}", ctrl=True, dir=pack)
    for dn, dnm in [("gtcrn", "GTCRN（0.5 MB）"), ("dpdf", "DPDFNet-2")]:
        cand(f"app-{lg}-{dn}", [lg], "app", "k2:" + pack, {lg: lg}, f"App 现用 {nm} + 识别前降噪 {dnm}", dir=pack, denoise=dn)
# D-006L（12-16 用户“分数还是太低”）：纯降噪以前试过更差（D-002/D-004），改试降噪声与原声混合，比例 0.3 / 0.6
for lg, pack, nm in [("zh", ac.M_SENSEVOICE, "SenseVoice 2024"), ("ja", ac.M_HAAS_JA, "HAAS 日语"),
                     ("en", ac.M_SENSEVOICE, "SenseVoice（英语标准档）"), ("th", ac.M_CHAOPHRAYA_TH, "Chao Phraya 泰语")]:
    if f"app-{lg}" not in C or lg in ("en", "th"):
        cand(f"app2-{lg}", [lg], "app", ("k2:" if pack != ac.M_CHAOPHRAYA_TH else "e2e:") + pack, {lg: lg},
             f"App 现用标准档（D-006L）：{nm}", ctrl=True, dir=pack)
    base = f"app2-{lg}" if f"app2-{lg}" in C else f"app-{lg}"
    cand(f"{base}-voxlock", [lg], "app", C[base]["src"], {lg: lg},
         f"{C[base]['note']} + VoxLock 只留主说话人（去旁人说话）", dir=pack, denoise="voxlock")
    for dn in ("gtcrn", "dpdf"):
        for mx in (0.3, 0.6):
            cand(f"{base}-{dn}m{int(mx * 10)}", [lg], "app", C[base]["src"], {lg: lg},
                 f"{C[base]['note']} + 降噪 {dn} 与原声混合（降噪占 {mx}）", dir=pack, denoise=dn, mix=mx)
    # D-008L：旁边有人说话（噪声矩阵 talker 插字多）→ 按音量切掉段首尾和整段的旁人说话
    cand(f"{base}-gate", [lg], "app", C[base]["src"], {lg: lg},
         f"{C[base]['note']} + 按音量切掉每段首尾比主体轻 15 dB 的旁人说话（不丢整段，多人对话照认）", dir=pack, gate=True)
cand("sv2024-ko", ["ko"], "app", "k2:" + ac.M_SENSEVOICE, {"ko": "ko"}, "SenseVoice 2024 int8（App 中文用的那个）认韩语",
     dir=ac.M_SENSEVOICE)
# SenseVoice 以前在 25 秒长段（连说多句）里整句漏（asian4：韩语整段 21.8%）→ 长段先切短再认
for sp, spn in [("long8", "超过 8 秒的段在最安静处切开"), ("pause03", "段内按 ≥0.3 秒的短停顿再切成一句句"),
                ("long12", "超过 12 秒的段在最安静处切开")]:
    cand(f"sv2024-ko-{sp}", ["ko"], "app", "k2:" + ac.M_SENSEVOICE, {"ko": "ko"}, f"SenseVoice 2024 认韩语 + {spn}",
         dir=ac.M_SENSEVOICE, split=sp)
cand("sv2025", ["ko", "zh"], "sense_voice", "k2:sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09", {"ko": "ko", "zh": "zh"},
     "SenseVoice 2025-09-09 int8（新版）")
cand("whisper-turbo-ko", ["ko"], "whisper", "k2:sherpa-onnx-whisper-turbo", {"ko": "ko"},
     "Whisper large-v3-turbo int8（以前整段 4.7%，但慢 10 倍）", dir="whisper-turbo")
cand("qwen3-asr", ["ko", "zh"], "qwen3", "k2:sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25", {"ko": "ko", "zh": "zh"},
     "Qwen3-ASR 0.6B int8（以前韩语整段 8.6%）")
cand("dolphin-base", ["ko", "zh"], "dolphin_ctc", "k2:sherpa-onnx-dolphin-base-ctc-multi-lang-int8-2025-04-02",
     {"ko": "ko", "zh": "zh"}, "Dolphin base CTC int8（东方 40 语 + 中文方言）")
cand("paraformer-zh", ["zh"], "paraformer", "k2:sherpa-onnx-paraformer-zh-int8-2025-10-07", {"zh": "zh"},
     "Paraformer 中文 int8 2025-10-07（FunASR 大规模中文）")
# D-009L（12-17 用户：每种语言挑最好的识别模型，中文一侧同等重要）：FunASR-Nano（通义 Fun-ASR 的 0.8B 端侧版，
# 编码器+适配器 + Qwen3-0.6B 解码，中英日 + 7 种方言 26 种口音，sherpa 自带 Kotlin 接口）
cand("funasr-nano", ["zh", "ja"], "funasr_nano", "k2:sherpa-onnx-funasr-nano-int8-2025-12-30", {"zh": "zh", "ja": "ja"},
     "FunASR-Nano int8 2025-12-30（842 MB，LLM 解码）")
# D-009L（12-17 R35：英语日常口语先攻 1%，用户定语言顺序 英>越>泰>老挝>日>韩>印地）：英语再找更强的离线模型，
# Cohere Transcribe（2B，FastConformer 编码 + Transformer 解码，14 语含中英日韩越，Apache-2.0，sherpa 2.0.4 自带接口）
# 12-21 模型排查线（PR #66）：Cohere Transcribe 2.0（12-07，2B）/2.0 Nano（450M），阿拉伯语测过，中英日韩越没测；
# 用 sherpa 2.0.4 能读的 v1 接口包（阿拉伯语线同款）。慢，只当高质量档/吵时候选；长段可能截断（阿拉伯线 CohereCap）
# 权重在外置 .onnx.data 里，文件名要原样下（run 50857303134 漏了 inc，没下成）
_C2L = ["en", "zh", "ja", "ko", "vi"]
COH_INC = [r"^(encoder|decoder)[^/]*\.onnx(\.data)?$", r"tokens\.txt$"]
cand("cohere2", _C2L, "cohere", "hf:sakurasui/cohere-transcribe-2.0-sherpa-onnx-int8", {l: l for l in _C2L},
     "Cohere Transcribe 2.0（2B int8，sakurasui v1 接口包，Apache-2.0）", inc=COH_INC)
cand("cohere2-nano", _C2L, "cohere", "hf:Sporer/sherpa-onnx-cohere-transcribe-2.0-nano-int8", {l: l for l in _C2L},
     "Cohere Transcribe 2.0 Nano（450M int8，Sporer v1 接口包）", inc=COH_INC)
cand("cohere14", ["en", "zh", "ja", "ko", "vi"], "cohere", "k2:sherpa-onnx-cohere-transcribe-14-lang-int8-2026-04-01",
     {"en": "en", "zh": "zh", "ja": "ja", "ko": "ko", "vi": "vi"}, "Cohere Transcribe 03-2026 int8（2B，14 语，2.6 GB）")
# D-009L（12-17 17:41 用户问“large-v3 适合这个项目的版本有吗”）：完整 large-v3（1.55B、32 层解码）手机上太慢不测；
# 测手机能跑的 turbo / 蒸馏（large-v3 编码器 + 2~4 层解码，int8 约 1 GB，以前量过云端实时率约 0.4，只够高质量档）和各语言本土微调
cand("whisper-turbo-x", ["zh", "ja", "vi", "th"], "whisper", "k2:sherpa-onnx-whisper-turbo", {"zh": "zh", "ja": "ja", "vi": "vi", "th": "th"},
     "Whisper large-v3-turbo int8（原版，对照）", dir="whisper-turbo")
cand("kotoba-ja", ["ja"], "whisper", "whisper-hf:kotoba-tech/kotoba-whisper-v2.0", {"ja": "ja"},
     "kotoba-whisper v2.0（large-v3 蒸馏，2 层解码，日语 ReazonSpeech 训练），本工作流转换 int8", base="turbo")
cand("distil-th", ["th"], "whisper", "whisper-hf:biodatlab/distill-whisper-th-large-v3", {"th": "th"},
     "biodatlab 泰语 distil-large-v3（Thonburian Whisper 蒸馏），本工作流转换 int8", base="turbo")
cand("belle-zh", ["zh"], "whisper", "whisper-hf:BELLE-2/Belle-whisper-large-v3-turbo-zh", {"zh": "zh"},
     "Belle-whisper large-v3-turbo 中文微调，本工作流转换 int8", base="turbo")
cand("turbo-ko-ft", ["ko"], "whisper", "whisper-hf:ghost613/whisper-large-v3-turbo-korean", {"ko": "ko"},
     "ghost613 large-v3-turbo 韩语微调，本工作流转换 int8", base="turbo")
cand("phowhisper-small", ["vi"], "whisper", "whisper-hf:vinai/PhoWhisper-small", {"vi": "vi"},
     "VinAI PhoWhisper small（244M，越南语 844 小时微调），本工作流转换 int8", base="small")
cand("phowhisper-medium", ["vi"], "whisper", "whisper-hf:vinai/PhoWhisper-medium", {"vi": "vi"},
     "VinAI PhoWhisper medium（769M），本工作流转换 int8", base="medium")
# D-009L（12-17，用户“先测快的”）：VoxNexus 小模型（HF 门控，CI 用 HF_TOKEN；Zipformer2 转写器，离线 int8）
# arXiv 2612.14803：中文 28M 口语 CER 11.35%、英语 24M Open ASR 7 集 8.03%，手机 RTF 0.02 级
cand("voxnexus-zh", ["zh"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-zh-28M-v1/offline-int8",
     {"zh": "zh"}, "VoxNexus-ASR-zh-28M v1 离线 int8（极快）", inc=[r"^encoder.*\.onnx$", r"^decoder.*\.onnx$", r"^joiner.*\.onnx$", r"tokens\.txt$"])
cand("voxnexus-en", ["en"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8",
     {"en": "en"}, "VoxNexus-ASR-en-24M v1 离线 int8（极快）", inc=[r"^encoder.*\.onnx$", r"^decoder.*\.onnx$", r"^joiner.*\.onnx$", r"tokens\.txt$"])
cand("qwen3-asr-x", ["en", "vi", "th", "ja", "hi"], "qwen3", "k2:sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25",
     {"en": "en", "vi": "vi", "th": "th", "ja": "ja", "hi": "hi1"}, "Qwen3-ASR 0.6B int8（中文上 8.4% 最好，试其他语言）", dir="qwen3-asr")
cand("whisper-turbo-en", ["en"], "whisper", "k2:sherpa-onnx-whisper-turbo", {"en": "en"},
     "Whisper large-v3-turbo int8（英语）", dir="whisper-turbo")
cand("funasr-nano-en", ["en"], "funasr_nano", "k2:sherpa-onnx-funasr-nano-int8-2025-12-30", {"en": "en"},
     "FunASR-Nano int8（英语）", dir="funasr-nano")
# D-035L（12-25，用户“中文的识别非常重要”）：快速档比 SenseVoice 更准、又不明显变慢的候选
cand("xasr-zh", ["zh"], "zip_tdt", "k2:sherpa-onnx-x-asr-zipformer-transducer-zh-en-punct-int8-2026-06-03", {"zh": "zh"},
     "X-ASR-zh-en 离线 int8（Zipformer 转写器 0.16B，约 100 万小时中英语料，带标点，Apache-2.0）")
cand("sv-funasrnano", ["zh"], "sense_voice", "k2:sherpa-onnx-sense-voice-funasr-nano-int8-2025-12-17", {"zh": "zh"},
     "Fun-ASR-Nano 的编码器 + CTC 头 int8（不跑大模型解码，和 SenseVoice 同结构同速度）")
cand("sv2024-fp32", ["zh"], "sense_voice", "k2:sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17", {"zh": "zh"},
     "SenseVoice 2024 不量化（看 int8 量化丢多少）", model="model.onnx")
cand("sv2024-zh", ["zh"], "sense_voice", "k2:sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17", {"zh": "zh"},
     "SenseVoice 2024 int8 固定只听中文", lang="zh", model="model.int8.onnx")
# 小米新一代 Kaldi 团队 2026-06 放出的中英离线 Zipformer（约 20 万小时公开语料，不带标点；训练集含 WenetSpeech/KeSpeech/MagicData
# 的训练部分）：小 35M / 中 73M / 大 150M 转写器，特大 300M 只有 CTC 头
for _s, _n in (("small", "35M"), ("medium", "73M"), ("large", "150M")):
    _q = "" if _s == "medium" else r"\.int8"   # medium 官方没放 int8
    cand(f"xm-zip-{_s}", ["zh"], "zip_tdt", f"hf:pkufool/zipformer-{_s}", {"zh": "zh"}, f"小米 Zipformer {_s}（{_n}，转写器）",
         inc=[rf"^encoder{_q}\.onnx$", r"^decoder\.onnx$", rf"^joiner{_q}\.onnx$", r"^data/tokens\.txt$"])
cand("xm-zip-xlarge", ["zh"], "zip_ctc", "hf:pkufool/zipformer-xlarge", {"zh": "zh"}, "小米 Zipformer xlarge（300M，CTC）int8",
     inc=[r"^ctc\.int8\.onnx$", r"^data/tokens\.txt$"])
# 自己重新压缩的（ctc_pack.py）：按通道 int8，“不出字”减 1，漏字少
cand("xm-zip-xlarge-b1", ["zh"], "zip_ctc", "hf:pkufool/zipformer-xlarge", {"zh": "zh"}, "小米 Zipformer xlarge（300M，CTC）按通道 int8 + 不出字减 1",
     inc=[r"^ctc\.onnx$", r"^data/tokens\.txt$"], ctc_pack=1.0)
# D-001Y（12-25，用户“每种语言……也都要用带口音的真人录音测，方言不算”）：越/泰/老挝/日/韩重新选型，录音用 asia5_quick.py 的固定子集
_T5 = [r"int8\.onnx$", r"tokens\.txt$"]
cand("vi30", ["vi"], "app", "k2:" + ac.M_ZIP_VI, {"vi": "vi"}, "App 现用越南语：Zipformer 30M int8（束宽 4，同 App）", ctrl=True, dir=ac.M_ZIP_VI)
cand("gip15-vi", ["vi"], "zip_tdt", "hf:g-group-ai-lab/gipformer1.5-68M-rnnt", {"vi": "vi"},
     "GipFormer 1.5（Zipformer 68M 转写器 int8，电话口音三地区自报明显好于 30M），CC BY-NC", inc=_T5)
cand("gip15-vi-beam", ["vi"], "zip_tdt", "hf:g-group-ai-lab/gipformer1.5-68M-rnnt", {"vi": "vi"}, "同上，束宽 4", inc=_T5, beam=4, dir="gip15-vi")
cand("vietasr86", ["vi"], "zip_tdt", "hf:dangvansam/viet-asr/int8", {"vi": "vi"}, "viet-asr（Zipformer 86M int8，自带标点和数字写法）", inc=_T5)
cand("vietnote78", ["vi"], "zip_tdt", "hf:Kaisye/VietNote-Zipformer-78M-Streaming/offline/int8", {"vi": "vi"},
     "VietNote 78M 离线用法 int8（越英夹杂）", inc=_T5)
cand("cp-large-th", ["th"], "nemo_tdt", "hf:Mahasamut-Lab/chaophraya-asr-th-large/rnnt", {"th": "th"},
     "Chao Phraya th-large（0.6B 转写器 int8 约 880 MB，公开榜 15.28 对现用 edge 17.68）", inc=_T5)
# D-001T（12-27，泰语专攻线）：现用 edge 同一个编码器的转写器头（App 现在用的是 CTC 头）；速度同档，看头换一下有没有白捡的提升
cand("cp-edge-tdt", ["th"], "nemo_tdt", "hf:Mahasamut-Lab/chaophraya-asr-th-edge/tdt", {"th": "th"},
     "Chao Phraya th-edge 的转写器头（TDT，int8 约 190 MB；和现用 CTC 头同一个 110M 编码器）", inc=_T5)
cand("cp-edge-novad", ["th"], "nemo_ctc", "hf:Mahasamut-Lab/chaophraya-asr-th-edge/ctc", {"th": "th"},
     "现用泰语模型不经说话检测、整条录音直接识别（量切段损失，不是 App 用法）", inc=[r"model\.int8\.onnx$", r"tokens\.txt$"],
     dir="chaophraya-th", novad=1)
_POOPEY = [r"^model\.int8\.onnx$", r"^stream\.int8\.onnx$", r"^read\.int8\.onnx$", r"^onnx_transcribe\.py$"]
cand("poopey-th", ["th"], "poopey_ort", "hf:paxalabs/paxa-poopeyasr-50m/onnx", {"th": "th"},
     "Paxa PoopeyASR 50.5M（泰英，音节级 CTC，int8 三个图共约 114 MB；公开榜 16.2 对现用 17.7），作者自带 onnxruntime 脚本整段识别，"
     "CC BY-SA 4.0", inc=_POOPEY)
cand("poopey-th-stream", ["th"], "poopey_ort", "hf:paxalabs/paxa-poopeyasr-50m/onnx", {"th": "th"},
     "PoopeyASR 按流式（640 毫秒一块）读同一段录音（公开榜 17.0）", inc=_POOPEY, dir="poopey-th", stream=True)
cand("pk-dialogue-ja", ["ja"], "nemo_tdt", "hf:ktat/sherpa-onnx-nemo-parakeet-tdt_ctc-0.6b-ja-dialogue-int8", {"ja": "ja"},
     "Parakeet 日语 0.6B 对话微调（DeNA）int8", inc=_T5)
cand("pk-far-ja", ["ja"], "nemo_ctc", "hf:SONATSUKI/parakeet-ctc-0.6b-ja-far-field", {"ja": "ja"},
     "Parakeet 日语 0.6B 远讲/噪声微调（CTC int8）", inc=_T5)
cand("sv2024-ko-lock", ["ko"], "sense_voice", "k2:" + ac.M_SENSEVOICE, {"ko": "ko"},
     "App 现用韩语快速档：SenseVoice 2024 int8，固定只听韩语", ctrl=True, lang="ko", model="model.int8.onnx", dir=ac.M_SENSEVOICE)
cand("phon-fc-lao", ["lo"], "nemo_tdt", "nemo-hf:Phonepadith/stt_laos_fastconformer_transducer_large", {"lo": "lo"},
     "Phonepadith 老挝语 FastConformer 114M 转写器（自报字错误率 8.4%），NeMo 导出 int8", head="tdt")
for _l, _m in (("vi", "vi"), ("ja", "ja"), ("ko", "ko"), ("th", "th-lo"), ("lo", "th-lo")):
    cand(f"tiny-{_l}", [_l], "tinyasr", f"hf:TelegramMessenger/TinyASR/models/{_m}.tzf.gz", {_l: _l},
         "TinyASR（约 37 MB，4 位量化，自带 Rust 推理库，不走 onnxruntime；GPL-3.0）", inc=[rf"^{_m}\.tzf\.gz$"], dir="tiny")
cand("firered2-ctc", ["zh"], "fire_red_ctc", "k2:sherpa-onnx-fire-red-asr2-ctc-zh_en-int8-2026-02-25", {"zh": "zh"},
     "FireRedASR2 CTC 中英 int8（520 MB）")

# ---------------- 12-15 D-006L：增强老挝/泰/英/印地 识别（用户：增强老挝语和中文……英语、日语、泰语、印度语的识别和中文互译）
# 老挝语：直接出老挝文的专用模型（以前只有 Omni 原版：丢声调/元音符号、混出泰文，翻成中文反而不如泰语模型）
cand("chanpaai-v2", ["lo"], "chanpaai", "hf:xaphdev/chanpaai-lao-asr-noi-v2", {"lo": "lo"},
     "chanpaai 老挝语 v2（19.4M 参数 CTC，int8 21 MB，作者 FLEURS 字错误率 19.7%）+ 字符级拼写模型（30 MB）束搜索，CC BY 4.0",
     inc=[r"\.py$", r"tiny_asr\.int8\.onnx$", r"vocab\.json$", r"lm_char\.npz$"], lm=True)
cand("chanpaai-v2-nolm", ["lo"], "chanpaai", "hf:xaphdev/chanpaai-lao-asr-noi-v2", {"lo": "lo"},
     "chanpaai 老挝语 v2，不用拼写模型（贪心，最快；作者 FLEURS 23.2%）", dir="chanpaai-v2", lm=False)
cand("chanpaai-sherpa", ["lo"], "omni", "chanpaai-sherpa:xaphdev/chanpaai-lao-asr-noi-v2", {"lo": "lo"},
     "chanpaai v2 转成 sherpa omnilingual 格式（作者的梅尔前端写进 ONNX 图，贪心、不带拼写模型）——App 现有识别引擎能直接加载的版本")
cand("omni300-laoft", ["lo"], "omni", "w2v-hf:Phonepadith/omniASR_CTC_300M_v2_Laos", {"lo": "lo"},
     "Omnilingual 300M v2 老挝语微调（补了原版缺的 8 个老挝声调/元音符号；作者自测字错误率 8.2%），本工作流转 sherpa int8")
cand("omni300-laoft-qc", ["lo"], "omni", "w2v-hf:Phonepadith/omniASR_CTC_300M_v2_Laos", {"lo": "lo"},
     "同上，卷积特征提取层也量化成 int8（提速试验：原版 int8 只量化了矩阵乘）", qops=("MatMul", "Conv"))
cand("whisper-turbo-lao", ["lo"], "whisper", "whisper-hf:AIDC-LAOS/whisper-3-large-turbo-lao-finetuned", {"lo": "lo"},
     "Whisper large-v3-turbo 老挝语微调（AIDC-LAOS，0.8B，慢，只当上限参考），本工作流转换 int8", base="turbo")
# D-016L（12-23）：泰语 / 老挝语新候选小样本筛（用户：一种语言卡住不停其他语言）
cand("typhoon-whisper-turbo", ["th"], "whisper", "whisper-hf:typhoon-ai/typhoon-whisper-turbo", {"th": "th"},
     "Typhoon Whisper turbo（SCB10X 泰语微调 large-v3-turbo，0.8B，慢，高质量档候选），本工作流转换 int8", base="turbo")
LAO_FC = "LuoYiSULIXAY/fastconformer-streaming-lao"
cand("fastconf-lao", ["lo"], "nemo_tdt", "nemo-hf:" + LAO_FC, {"lo": "lo"},
     "FastConformer 老挝语（114M，流式结构，训练含电话口语；转写器支贪心），本工作流 NeMo 导出 int8", head="tdt")
cand("fastconf-lao-ctc", ["lo"], "nemo_ctc", "nemo-hf:" + LAO_FC, {"lo": "lo"},
     "FastConformer 老挝语的 CTC 头（如果是混合模型），本工作流 NeMo 导出 int8", head="ctc")
# 泰语：泰语排行榜（thai-asr-leaderboard.visai.ai，12-15 查）上手机能跑的小模型
cand("chaophraya-th", ["th"], "nemo_ctc", "hf:Mahasamut-Lab/chaophraya-asr-th-edge/ctc", {"th": "th"},
     "Chao Phraya ASR th-edge（FastConformer 110M CTC，int8 176 MB，作者 FLEURS 6.3% / LOTUSDIS 近讲 18.4%），CC BY-NC-SA",
     inc=[r"model\.int8\.onnx$", r"tokens\.txt$"])
# 12-15 再加泰语小模型（手机能跑）。nemo-hf: = 本工作流用 NeMo 把 .nemo 导出成 sherpa int8（hims_asr_nemo_export.py，
# 作业里才装 torch + nemo_toolkit）。转写器候选可加热词：hotwords= 热词来源（见 hotwords_file()），beam= 束宽。
TY_EDGE = "typhoon-ai/typhoon-asr-edge"
cand("typhoon-edge", ["th"], "nemo_tdt", "nemo-hf:" + TY_EDGE, {"th": "th"},
     "Typhoon ASR Edge（SCB10X，FastConformer 33M，TDT+CTC 混合，这里用 TDT 支贪心；本工作流 NeMo 导出 int8），CC BY-SA 4.0",
     head="tdt")
cand("typhoon-edge-ctc", ["th"], "nemo_ctc", "nemo-hf:" + TY_EDGE, {"th": "th"},
     "Typhoon ASR Edge 的辅助 CTC 头（同一个模型，更快更简单），本工作流 NeMo 导出 int8", head="ctc")
cand("typhoon-edge-beam", ["th"], "nemo_tdt", "nemo-hf:" + TY_EDGE, {"th": "th"},
     "Typhoon ASR Edge TDT 束搜索（modified_beam_search 束宽 4，不给热词：和下面给热词的对照）", dir="typhoon-edge", beam=4)
cand("typhoon-edge-hw", ["th"], "nemo_tdt", "nemo-hf:" + TY_EDGE, {"th": "th"},
     "Typhoon ASR Edge TDT 束搜索 + 热词（默认：泰语成人词表每个意思前两个说法，hotwords_score 1.5）",
     dir="typhoon-edge", beam=4, hotwords="adult-core", hw_score=1.5)
cand("typhoon-edge-k42", ["th"], "nemo_ctc", "hf:krut42/voice-typhoon-edge-th-ctc-int8", {"th": "th"},
     "Typhoon ASR Edge CTC 头的第三方 sherpa int8 转换（krut42，50 MB，不用装 NeMo；和 typhoon-edge-ctc 应该差不多），CC BY-SA 4.0",
     inc=[r"model\.int8\.onnx$", r"tokens\.txt$"])
TY_RT = "scb10x/typhoon-asr-realtime"
cand("typhoon-rt", ["th"], "nemo_tdt", "nemo-hf:" + TY_RT, {"th": "th"},
     "Typhoon ASR Realtime（SCB10X，FastConformer-Transducer 114M，RNNT 贪心；本工作流 NeMo 导出 int8），CC BY 4.0",
     head="tdt")
cand("typhoon-rt-beam", ["th"], "nemo_tdt", "nemo-hf:" + TY_RT, {"th": "th"},
     "Typhoon ASR Realtime 束搜索（束宽 4，不给热词）", dir="typhoon-rt", beam=4)
cand("typhoon-rt-hw", ["th"], "nemo_tdt", "nemo-hf:" + TY_RT, {"th": "th"},
     "Typhoon ASR Realtime 束搜索 + 热词（泰语成人词表核心说法，hotwords_score 1.5）",
     dir="typhoon-rt", beam=4, hotwords="adult-core", hw_score=1.5)
OT21 = "iapp/OpenThai2.1-ASR-Edge-20261205"
cand("openthai21", ["th"], "nemo_tdt", "nemo-hf:" + OT21, {"th": "th"},
     "OpenThai2.1 ASR Edge（iApp，FastConformer 33M，TDT+CTC 混合，TDT 支；作者榜单 CER 16.5% vs Typhoon Edge 22.7%；"
     "本工作流 NeMo 导出 int8），OpenThai Community License 1.1（年收入 1000 万美元以下可商用）", head="tdt")
cand("openthai21-ctc", ["th"], "nemo_ctc", "nemo-hf:" + OT21, {"th": "th"},
     "OpenThai2.1 ASR Edge 的 CTC 头（作者说快 1.7 倍、略差），本工作流 NeMo 导出 int8", head="ctc")
cand("openthai21-hw", ["th"], "nemo_tdt", "nemo-hf:" + OT21, {"th": "th"},
     "OpenThai2.1 ASR Edge TDT 束搜索 + 热词（泰语成人词表核心说法）", dir="openthai21", beam=4, hotwords="adult-core",
     hw_score=1.5)
cand("openthai21-sherpa", ["th"], "nemo_tdt", "hf:ohmeet-com/openthai2.1-asr-edge-sherpa-onnx", {"th": "th"},
     "OpenThai2.1 ASR Edge 第三方 sherpa 转换（OhMeet，fp32 未量化 141 MB；不用装 NeMo），OpenThai Community License 1.1",
     inc=[r"^encoder.*\.onnx$", r"^decoder.*\.onnx$", r"^joiner.*\.onnx$", r"^tokens\.txt$"], fix_meta=True)
cand("openthai21-ort", ["th"], "openthai_ort", "hf:" + OT21 + "/onnx", {"th": "th"},
     "OpenThai2.1 ASR Edge 作者自带 onnx（encoder + decoder_joint，fp32 141 MB）+ 作者 edge_onnx.py 前端/TDT 贪心（onnxruntime 包装）",
     inc=[r"^encoder\.onnx$", r"^decoder_joint\.onnx$", r"^edge_onnx\.py$", r"^frontend\.npz$", r"^tokenizer\.model$",
          r"^meta\.json$"], head="tdt")
cand("pathumma-rnnt", ["th"], "nemo_tdt", "nemo-hf:nectec/Pathumma-stt-th-fastconformer-rnnt-large", {"th": "th"},
     "Pathumma STT FastConformer-RNNT large（NECTEC，114M，RNNT 贪心；本工作流 NeMo 导出 int8），CC BY 4.0", head="tdt")
# 英语：标准档现用 SenseVoice（真人 16.6%），高质量档 Parakeet v2（12.6%）
cand("sv2024-en", ["en"], "app", "k2:" + ac.M_SENSEVOICE, {"en": "en"}, "App 现用英语标准档：SenseVoice 2024",
     ctrl=True, dir=ac.M_SENSEVOICE)
cand("canary180m-en", ["en"], "canary", "k2:sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8", {"en": "en"},
     "NVIDIA Canary 180M flash（英/德/西/法，int8）")
cand("parakeet-v3-en", ["en"], "nemo_tdt", "k2:sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8", {"en": "en"},
     "NVIDIA Parakeet TDT 0.6B v3（25 种欧洲语言，int8）")
cand("parakeet110m-en", ["en"], "nemo_tdt", "k2:sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8", {"en": "en"},
     "NVIDIA Parakeet TDT-CTC 110M（int8，小，以前 FLEURS 不如 SenseVoice）")
cand("moonshine-base-en", ["en"], "moonshine", "k2:sherpa-onnx-moonshine-base-en-int8", {"en": "en"},
     "Moonshine base 英语（int8，61M）")
# D-001E（12-20 用户“提升英语，尤其快速档”）：标准档（快速档）英语候选——要和现用 VoxNexus 24M（RTF 0.018）/ SenseVoice（0.046）
# 一样快或稍慢，安静/外放/嘈杂都要比。Parakeet 0.6B 一族（RTF 约 0.1）只作“更吵时换它”的参照。
ZIP_INC = [r"^encoder.*\.onnx$", r"^decoder.*\.onnx$", r"^joiner.*\.onnx$", r"tokens\.txt$"]
cand("vnx-beam-en", ["en"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8", {"en": "en"},
     "VoxNexus-en 24M 改束搜索（modified_beam_search 束宽 4；现用是贪心）", dir="voxnexus-en", inc=ZIP_INC, beam=4)
cand("pk110m-ctc-en", ["en"], "nemo_ctc", "k2:sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8", {"en": "en"},
     "NVIDIA Parakeet TDT-CTC 110M 的 CTC 头（k2 包只有 CTC，int8 约 126 MB）")
cand("pk110m-tdt-en", ["en"], "nemo_tdt", "hf:punitd/sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8", {"en": "en"},
     "NVIDIA Parakeet TDT-CTC 110M 的 TDT 头（第三方 sherpa 转换 int8）", inc=ZIP_INC, fix_meta=True)
cand("zip-giga-en", ["en"], "zip_tdt", "hf:k2-fsa/sherpa-onnx-zipformer-gigaspeech-2023-12-12", {"en": "en"},
     "icefall Zipformer GigaSpeech 1 万小时（播客/YouTube 口语，65M，int8 约 73 MB；icefall 有 PyTorch 权重可微调）",
     inc=[r"^encoder.*\.int8\.onnx$", r"^decoder.*\.int8\.onnx$", r"^joiner.*\.int8\.onnx$", r"tokens\.txt$"])
cand("moon2-base-en", ["en"], "moonshine_v2", "hf:csukuangfj2/sherpa-onnx-moonshine-base-en-quantized-2026-02-27", {"en": "en"},
     "Moonshine v2 base 英语（sherpa 2026-02-27 量化版，约 140 MB）", inc=[r"encoder.*\.ort$", r"decoder.*\.ort$", r"tokens\.txt$"])
cand("moon-small-en", ["en"], "moonshine_voice", "moonshine:small-streaming", {"en": "en"},
     "Moonshine v2 Small Streaming 英语（官方库 moonshine-voice，约 140 MB；Open ASR 7.84%；支持关键词/上下文偏置、LoRA 微调、有安卓库）")
cand("moon-medium-en", ["en"], "moonshine_voice", "moonshine:medium-streaming", {"en": "en"},
     "Moonshine v2 Medium Streaming 英语（官方库，约 270 MB；Open ASR 6.65%）")
cand("vnx-novad-en", ["en"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8", {"en": "en"},
     "VoxNexus-en 不经说话检测、整条录音直接识别（量切段损失，不是 App 用法）", dir="voxnexus-en", inc=ZIP_INC, novad=1)
cand("sv-novad-en", ["en"], "app", "k2:" + ac.M_SENSEVOICE, {"en": "en"},
     "SenseVoice（英语）不经说话检测、整条录音直接识别（量切段损失）", dir=ac.M_SENSEVOICE, novad=1)
cand("vnx-span-en", ["en"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8", {"en": "en"},
     "VoxNexus-en：说话检测只定首尾，首尾之间整块识别（往后补 0.3 秒）", dir="voxnexus-en", inc=ZIP_INC, span=1)
cand("vnx-th35-en", ["en"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8", {"en": "en"},
     "VoxNexus-en：说话检测阈值 0.5→0.35（嘈杂时少丢话）", dir="voxnexus-en", inc=ZIP_INC, vadth=0.35)
cand("sv-span-en", ["en"], "app", "k2:" + ac.M_SENSEVOICE, {"en": "en"},
     "SenseVoice（英语）：说话检测只定首尾，中间整块识别", dir=ac.M_SENSEVOICE, span=1)
cand("vnx-beam2-en", ["en"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8", {"en": "en"},
     "VoxNexus-en 束宽 2", dir="voxnexus-en", inc=ZIP_INC, beam=2)
cand("vnx-beam8-en", ["en"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8", {"en": "en"},
     "VoxNexus-en 束宽 8", dir="voxnexus-en", inc=ZIP_INC, beam=8)
cand("vnx-beam-span-en", ["en"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8", {"en": "en"},
     "VoxNexus-en 束宽 4 + 说话检测只定首尾、中间整块识别", dir="voxnexus-en", inc=ZIP_INC, beam=4, span=1)
for th, t2 in (("0.3", "30"), ("0.35", "35"), ("0.4", "40")):
    cand(f"vnx-beam-th{t2}-en", ["en"], "zip_tdt", "hf:voxnexusai/VoxNexus-ASR-en-24M-v1/offline-int8", {"en": "en"},
         f"VoxNexus-en 束宽 4 + 说话检测阈值 {th}", dir="voxnexus-en", inc=ZIP_INC, beam=4, vadth=float(th))
cand("sv-th35-en", ["en"], "app", "k2:" + ac.M_SENSEVOICE, {"en": "en"},
     "SenseVoice（英语）+ 说话检测阈值 0.35", dir=ac.M_SENSEVOICE, vadth=0.35)
cand("pk-unified-th35-en", ["en"], "nemo_tdt", "hf:csukuangfj2/sherpa-onnx-nemo-parakeet-unified-en-0.6b-int8-non-streaming", {"en": "en"},
     "Parakeet Unified 0.6B + 说话检测阈值 0.35", dir="pk-unified-en", inc=ZIP_INC, vadth=0.35)
# D-001E Kaggle 带噪微调（tests/kaggle/ft_nemo_en.py → release kaggle-ft）：基座和微调后都用同一套 NeMo 导出，公平比
cand("pk110m-nemo-en", ["en"], "nemo_tdt", "nemo-hf:nvidia/parakeet-tdt_ctc-110m", {"en": "en"},
     "Parakeet TDT-CTC 110M 原版（本工作流 NeMo 导出 int8，和微调版同一套导出，作对照）", head="tdt")
for _t in ("smoke6", "r1", "r2"):
    cand(f"pk110m-ft-{_t}-en", ["en"], "nemo_tdt", f"nemo-rel:kaggle-ft/en110-{_t}-en110-{_t}.nemo", {"en": "en"},
         f"Parakeet 110M Kaggle 带噪+口语微调（{_t}）", head="tdt")
# 12-21 用户问“HAAS v1.5 是不是有这个，我们有测试过吗”：third-intelligence/Haas-ja-v1.5（629M，FastConformer + TDT，
# 自报 asr-ja-bench 6.00→5.11%、噪声集 6.07→5.07%，Apache-2.0），第三方 sherpa int8 转换（encoder 839 MB，feature_dim 128，只有逐字模式）
cand("haas15-ja", ["ja"], "nemo_tdt", "hf:sakurasui/Haas-ja-v1.5-sherpa-onnx-int8", {"ja": "ja"},
     "HAAS 日语 v1.5（第三方 sherpa int8 转换，对照 App 现用 v1.0）", inc=ZIP_INC, feat=128)
cand("pk-ultra-en", ["en"], "nemo_tdt", "hf:csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8", {"en": "en"},
     "Parakeet Ultra（moondream 在 v3 上继续训，作者说每个集都比原版好，0.6B int8；参照：比标准档慢）", inc=ZIP_INC)
cand("pk-unified-en", ["en"], "nemo_tdt", "hf:csukuangfj2/sherpa-onnx-nemo-parakeet-unified-en-0.6b-int8-non-streaming", {"en": "en"},
     "NVIDIA Parakeet Unified 英语 0.6B（非流式用法，int8；参照）", inc=ZIP_INC)
# D-002E 参照（模型新版排查 12-22）：Cohere Transcribe 2.0（2B，12-07 发布，自报英语 Open ASR 7 集 4.39%，比 03-2026 版好 1.87），
# App 阿拉伯语已用同一份 sherpa int8；CI 实时率约 0.4，只当高质量档参照
cand("cohere2-en", ["en"], "cohere", "hf:sakurasui/cohere-transcribe-2.0-sherpa-onnx-int8", {"en": "en"},
     "Cohere Transcribe 2.0 int8（2B，高质量档参照）", dir="cohere2",
     inc=[r"^encoder\.onnx(\.data)?$", r"^decoder\.onnx(\.data)?$", r"tokens\.txt$"])
# D-010E：App 现在的样子——Cohere 出满“每秒 6 个词元”就补长重解（CohereCap）。记重解次数和多花的时间，
# 和上面不补长的 cohere2-en 比，就知道把上限放到每秒 12 个（只改 sherpa 解码循环上限）能省多少、准确率是否不变
cand("cohere2-en-cap", ["en"], "cohere", "hf:sakurasui/cohere-transcribe-2.0-sherpa-onnx-int8", {"en": "en"},
     "Cohere Transcribe 2.0 int8 + App 的补长重解", dir="cohere2", cap="app",
     inc=[r"^encoder\.onnx(\.data)?$", r"^decoder\.onnx(\.data)?$", r"tokens\.txt$"])
cand("cohere2nano-en", ["en"], "cohere", "hf:Sporer/sherpa-onnx-cohere-transcribe-2.0-nano-int8", {"en": "en"},
     "Cohere Transcribe 2.0 Nano int8（不补长）", dir="cohere2-nano",
     inc=[r"^encoder\.onnx(\.data)?$", r"^decoder\.onnx(\.data)?$", r"tokens\.txt$"])
cand("cohere2nano-en-cap", ["en"], "cohere", "hf:Sporer/sherpa-onnx-cohere-transcribe-2.0-nano-int8", {"en": "en"},
     "Cohere Transcribe 2.0 Nano int8 + App 的补长重解", dir="cohere2-nano", cap="app",
     inc=[r"^encoder\.onnx(\.data)?$", r"^decoder\.onnx(\.data)?$", r"tokens\.txt$"])
# R115 印度口音英语（12-28）：现成的印度口音英语模型。①流式 Zipformer 66M（NPTEL 讲课 277 小时、Whisper 打的字幕微调，
# 作者报 Svarah 28.0%（int8 贪心），Apache-2.0，sherpa 直接能跑）；②Whisper large-v3-turbo 印度口音微调（Common Voice
# 印度口音，MIT，0.8B，手机上慢，只当“微调能好多少”的参照）。对照：同一批跑 App 现用的 voxnexus-en / cohere2-en-cap / cohere2nano-en-cap
cand("zip-indian-en", ["en"], "online_zip", "hf:Akshatkasera007/STT-streaming-zipformer-indian-en", {"en": "en"},
     "流式 Zipformer 66M 印度口音英语微调（NPTEL，chunk-64 int8）",
     inc=[r"^encoder-.*chunk-64-.*\.int8\.onnx$", r"^decoder-.*chunk-64-.*\.int8\.onnx$",
          r"^joiner-.*chunk-64-.*\.int8\.onnx$", r"^tokens\.txt$"])
cand("whisper-turbo-inen", ["en"], "whisper", "whisper-hf:Tejveer12/Indian-Accent-English-Whisper-Finetuned", {"en": "en"},
     "Whisper large-v3-turbo 印度口音微调（参照，手机慢）")
# D-002E 快项：Unified 加英语成人词热词（束宽 4；包里没 bpe.vocab，用 fake_bpe_vocab 造）。看普通句错误率退多少、成人词听对多少
cand("pk-unified-beam-en", ["en"], "nemo_tdt", "hf:csukuangfj2/sherpa-onnx-nemo-parakeet-unified-en-0.6b-int8-non-streaming", {"en": "en"},
     "Parakeet Unified 0.6B 束宽 4（热词对照）", dir="pk-unified-en", inc=ZIP_INC, beam=4)
for _s in ("1.0", "2.0"):
    cand(f"pk-unified-hw{_s[0]}-en", ["en"], "nemo_tdt", "hf:csukuangfj2/sherpa-onnx-nemo-parakeet-unified-en-0.6b-int8-non-streaming", {"en": "en"},
         f"Parakeet Unified 0.6B 束宽 4 + 英语成人词热词（每个意思前两个说法，hotwords_score {_s}）",
         dir="pk-unified-en", inc=ZIP_INC, beam=4, hotwords="adult-core", hw_score=float(_s))



# ---- 俄语（12-26 新增第十一种语言，选型）。快速档要快：本机 4 线程实时率和 App 现用模型同级才算；高质量档另列 ----
_RU = {"ru": "ru"}
cand("ru-gigaam3-ctc", ["ru"], "nemo_ctc", "hf:csukuangfj/sherpa-onnx-nemo-ctc-punct-giga-am-v3-russian-2025-12-16", {"ru": "ru-gigaam3-ctc"},
     "Sber GigaAM v3 CTC 带标点 int8（220M，sherpa 官方转换），MIT", dir="gigaam3-ctc", inc=[r"model\.int8\.onnx$", r"tokens\.txt$"])
cand("ru-gigaam3-rnnt", ["ru"], "nemo_tdt", "hf:csukuangfj/sherpa-onnx-nemo-transducer-punct-giga-am-v3-russian-2025-12-16", {"ru": "ru-gigaam3-rnnt"},
     "Sber GigaAM v3 RNN-T 带标点 int8（222M，sherpa 官方转换），MIT", dir="gigaam3-rnnt", feat=64, inc=[r"encoder\.int8\.onnx$", r"decoder\.onnx$", r"joiner\.onnx$", r"tokens\.txt$"])
cand("ru-gigaam4-ctc", ["ru"], "onnx_asr", "hf:istupakov/gigaam-v4-onnx", {"ru": "ru-gigaam4-ctc"},
     "Sber GigaAM v4 CTC 带标点 int8（234M，2026-11，onnx-asr 转换），MIT", dir="gigaam4", model="gigaam-v4-e2e-ctc", inc=[r"^v4_ctc\.int8\.onnx$", r"^v4_ctc_e2e_vocab\.txt$", r"^v4_ctc_vocab\.txt$", r"^v4_rnnt_encoder\.int8\.onnx$", r"^v4_rnnt_e2e_decoder\.int8\.onnx$", r"^v4_rnnt_e2e_joint\.int8\.onnx$", r"^v4_rnnt_e2e_vocab\.txt$", r"^config\.json$"])
cand("ru-gigaam4s-ctc", ["ru"], "nemo_ctc", "gigaam-sherpa:ctc:istupakov/gigaam-v4-onnx", {"ru": "ru-gigaam4s-ctc"},
     "GigaAM v4 CTC 带标点，用 tests/bench/gigaam4_to_sherpa.py 改成 sherpa-onnx 格式（App 快速档同款），MIT", dir="ru-gigaam4",
     inc=[r"^v4_ctc\.int8\.onnx$", r"^v4_ctc_e2e_vocab\.txt$", r"^config\.json$"])
cand("ru-gigaml2s-rnnt", ["ru"], "nemo_tdt", "gigaam-sherpa:rnnt:istupakov/gigaam-multilingual-v2-onnx", {"ru": "ru-gigaml2s-rnnt"},
     "GigaAM 多语 v2 RNN-T 固定俄语，改成 sherpa-onnx 格式（App 高质量档同款），MIT", dir="ru-gigaml2", feat=64,
     inc=[r"rnnt_encoder\.int8\.onnx$", r"rnnt_e2e_decoder\.int8\.onnx$", r"rnnt_e2e_joint\.int8\.onnx$", r"rnnt_e2e_vocab\.txt$", r"^config\.json$"])
cand("ru-gigaam4-rnnt", ["ru"], "onnx_asr", "hf:istupakov/gigaam-v4-onnx", {"ru": "ru-gigaam4-rnnt"},
     "Sber GigaAM v4 RNN-T 带标点 int8（238M，2026-11，onnx-asr 转换），MIT", dir="gigaam4", model="gigaam-v4-e2e-rnnt", inc=[r"^v4_ctc\.int8\.onnx$", r"^v4_ctc_e2e_vocab\.txt$", r"^v4_ctc_vocab\.txt$", r"^v4_rnnt_encoder\.int8\.onnx$", r"^v4_rnnt_e2e_decoder\.int8\.onnx$", r"^v4_rnnt_e2e_joint\.int8\.onnx$", r"^v4_rnnt_e2e_vocab\.txt$", r"^config\.json$"])
cand("ru-gigaml-ctc", ["ru"], "nemo_ctc", "hf:fussraider/GigaAM-Multilingual-sherpa-onnx-ctc", {"ru": "ru-gigaml-ctc"},
     "GigaAM 多语 CTC int8（俄英等 20 语，第三方 sherpa 转换），MIT", dir="gigaml-ctc", inc=[r"^model\.int8\.onnx$", r"^tokens\.txt$"])
cand("ru-gigaml2-rnnt", ["ru"], "onnx_asr", "hf:istupakov/gigaam-multilingual-v2-onnx", {"ru": "ru-gigaml2-rnnt"},
     "GigaAM 多语 v2 RNN-T 带标点 int8（776M，2026-11，21 语，高质量档候选），MIT", dir="gigaml2", model="gigaam-multilingual-v2-e2e-rnnt", inc=[r"rnnt_encoder\.int8\.onnx$", r"rnnt_e2e_decoder\.int8\.onnx$", r"rnnt_e2e_joint\.int8\.onnx$", r"rnnt_e2e_vocab\.txt$", r"^config\.json$"])
cand("ru-fastconf", ["ru"], "onnx_asr", "hf:istupakov/stt_ru_fastconformer_hybrid_large_pc_onnx", {"ru": "ru-fastconf"},
     "NVIDIA FastConformer 俄语 RNN-T 带标点（115M），CC-BY-4.0", dir="fastconf-ru", model="nemo-fastconformer-ru-rnnt", inc=[r"\.int8\.onnx$", r"^vocab\.txt$", r"^config\.json$"])
cand("ru-tone", ["ru"], "tone", "hf:csukuangfj/sherpa-onnx-streaming-t-one-russian-2025-09-08", {"ru": "ru-tone"},
     "T-Bank T-one 流式 CTC（70M，电话场景训练，sherpa 官方转换），Apache-2.0", dir="tone", inc=[r"model\.onnx$", r"tokens\.txt$"])
cand("ru-vosk", ["ru"], "zip_tdt", "hf:csukuangfj/sherpa-onnx-zipformer-ru-int8-2025-04-20", {"ru": "ru-vosk"},
     "Vosk 俄语 Zipformer2（0.54，int8 71MB），Apache-2.0", dir="vosk-ru", inc=[r"encoder\.int8\.onnx$", r"decoder\.onnx$", r"joiner\.int8\.onnx$", r"tokens\.txt$"])
cand("ru-vosk-small", ["ru"], "online_zip", "hf:csukuangfj/sherpa-onnx-streaming-zipformer-small-ru-vosk-int8-2025-08-16", {"ru": "ru-vosk-small"},
     "Vosk 俄语小号流式 Zipformer（int8 26MB），Apache-2.0", dir="vosk-small", inc=[r"encoder\.int8\.onnx$", r"decoder\.onnx$", r"joiner\.int8\.onnx$", r"tokens\.txt$"])
cand("ru-parakeet3", ["ru"], "nemo_tdt", "hf:csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8", {"ru": "ru-parakeet3"},
     "NVIDIA Parakeet TDT 0.6B v3（欧洲 25 语含俄语，int8），CC-BY-4.0", dir="parakeet3", inc=[r"\.int8\.onnx$", r"tokens\.txt$"])
cand("ru-canary2", ["ru"], "canary", "hf:fussraider/canary-1b-v2-sherpa-onnx-int8", {"ru": "ru-canary2"},
     "NVIDIA Canary 1B v2（25 语含俄语，int8，高质量档候选），CC-BY-4.0", dir="canary2", inc=[r"\.int8\.onnx$", r"tokens\.txt$"])
cand("ru-wturbo", ["ru"], "whisper", "hf:btolfa/sherpa-onnx-whisper-large-v3-turbo-russian-codeswitch-int8", {"ru": "ru-wturbo"},
     "Whisper large-v3-turbo 俄语（俄英夹杂微调，int8，高质量档候选），Apache-2.0", dir="wturbo-ru", inc=[r"\.tar\.bz2$"])
cand("ru-omni300", ["ru"], "omni", "k2:" + ac.M_OMNI_300M, {"ru": "ru-omni300"},
     "Meta Omnilingual 300M（App 现有通用模型，对照）", dir="omni300")

# ---- 西班牙语、葡萄牙语（12-29 接入，D-001SP）：共用多语模型和各自专用模型放一起比，日常口语栏定选型 ----
for _l, _n in (("es", "西班牙语"), ("pt", "葡萄牙语")):
    cand(f"{_l}-parakeet3", [_l], "nemo_tdt", "hf:csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8", {_l: f"{_l}-a"},
         f"NVIDIA Parakeet TDT 0.6B v3（欧洲 25 语含{_n}，int8，带标点），CC-BY-4.0", dir="parakeet3", inc=[r"\.int8\.onnx$", r"tokens\.txt$"])
    cand(f"{_l}-cohere2nano-cap", [_l], "cohere", "hf:Sporer/sherpa-onnx-cohere-transcribe-2.0-nano-int8", {_l: f"{_l}-b"},
         "Cohere Transcribe 2.0 Nano int8 + App 的补长重解（App 英、韩已在用）", dir="cohere2-nano", cap="app",
         inc=[r"^encoder\.onnx(\.data)?$", r"^decoder\.onnx(\.data)?$", r"^tokens\.txt$"])
    cand(f"{_l}-cohere2-cap", [_l], "cohere", "hf:sakurasui/cohere-transcribe-2.0-sherpa-onnx-int8", {_l: f"{_l}-c"},
         "Cohere Transcribe 2.0 大号 int8 + 补长重解（2B，吵时/高质量档候选）", dir="cohere2", cap="app",
         inc=[r"^encoder.*\.onnx(\.data)?$", r"^decoder.*\.onnx(\.data)?$", r"^tokens\.txt$"])
cand("es-canary180m", ["es"], "canary", "hf:csukuangfj/sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8", {"es": "es-a"},
     "NVIDIA Canary 180M Flash（英西德法，int8），CC-BY-4.0", dir="canary180m", inc=[r"\.int8\.onnx$", r"tokens\.txt$"])
cand("es-fastconf", ["es"], "nemo_tdt", "k2:sherpa-onnx-nemo-fast-conformer-transducer-es-1424-int8", {"es": "es-a"},
     "NVIDIA FastConformer 西语 RNN-T（115M，带标点，sherpa 官方转换），CC-BY-4.0", dir="fastconf-es")
cand("pt-fastconf", ["pt"], "nemo_tdt", "hf:csukuangfj/sherpa-onnx-nemo-transducer-stt_pt_fastconformer_hybrid_large_pc-int8", {"pt": "pt-a"},
     "NVIDIA FastConformer 葡语 RNN-T（115M，带标点，sherpa 官方转换），CC-BY-4.0", dir="fastconf-pt", inc=[r"\.int8\.onnx$", r"tokens\.txt$"])
cand("pt-parakeet3-br", ["pt"], "nemo_tdt", "hf:joaorura/parakeet-tdt-0.6b-v3-ptBR-sherpa-onnx-int8", {"pt": "pt-a"},
     "Parakeet TDT 0.6B v3 巴西葡语微调（TAGARELA 播客口语，第三方 sherpa int8），CC-BY-4.0", dir="parakeet3-ptbr", inc=[r"\.int8\.onnx$", r"tokens\.txt$"])
# 12-29 用户问“没有更好的专有识别模型吗”后补搜到的专用模型（都是 onnx-asr 格式，先比准确率，明显更好再转成 App 能读的格式）
cand("es-parakeet11b-cv", ["es"], "onnx_asr", "hf:OpenVoiceOS-Model-Exports/parakeet-rnnt-1.1b-cv17-es-ep18-1270h-onnx", {"es": "es-a"},
     "projecte-aina Parakeet RNN-T 1.1B 西语（Common Voice 17 训 1270 小时，第三方 onnx int8，1.1 GB），CC-BY-4.0", dir="parakeet11b-es",
     model="nemo-conformer-rnnt", inc=[r"\.int8\.onnx$", r"^vocab\.txt$", r"^config\.json$"])
cand("pt-parakeet3-br30", ["pt"], "onnx_asr", "hf:alefiury/parakeet-tdt-v3-ptBR-30s-onnx", {"pt": "pt-a"},
     "Parakeet TDT 0.6B v3 巴西葡语微调 30 秒版（自报 11 个巴西葡语集平均词错 10.8%、口语 12.9%，onnx int8），CC-BY-4.0", dir="parakeet3-br30",
     model="nemo-conformer-tdt", inc=[r"\.int8\.onnx$", r"^vocab\.txt$", r"^config\.json$"])
cand("pt-parakeet06-yv", ["pt"], "onnx_asr", "hf:OpenVoiceOS-Model-Exports/yuriyvnv-parakeet-tdt-0.6b-pt-onnx", {"pt": "pt-a"},
     "Parakeet TDT 0.6B 葡语微调（yuriyvnv，第三方 onnx int8），CC-BY-4.0", dir="parakeet06-pt-yv",
     model="nemo-conformer-tdt", inc=[r"\.int8\.onnx$", r"^vocab\.txt$", r"^config\.json$"])
for _l in ("es", "pt"):   # 法德线找到的两个新候选，西葡也在它们支持的语言里，一起比
    cand(f"{_l}-psy250", [_l], "nemo_tdt", "hf:rzrmayur/sherpa-onnx-transcribepsy-250m-eu-sub-int8", {_l: f"{_l}-a"},
         "Tether TranscribePsy 250M EU-sub（Parakeet v3 剪枝蒸馏，8 种欧洲语言，第三方 sherpa int8），Apache-2.0", dir="psy250",
         inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner\.int8\.onnx$", r"^tokens\.txt$"])
    cand(f"{_l}-psy2-06b", [_l], "nemo_tdt", "hf:mujoosmanovic/sherpa-onnx-transcribepsy2-0.6b-int8", {_l: f"{_l}-a"},
         "Tether TranscribePsy2 0.6B（2026-12，25 语，第三方 sherpa int8），Apache-2.0", dir="psy2-06b",
         inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner\.int8\.onnx$", r"^tokens\.txt$"])
# ---- 法语、德语（12-29 D-001FD，选型）。快速档为主：先看日常口语栏和实时率 ----
_FD = ["fr", "de"]
_FDG = {"fr": "fr", "de": "de"}
cand("fd-parakeet3", _FD, "nemo_tdt", "k2:sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8", _FDG,
     "NVIDIA Parakeet TDT 0.6B v3（欧洲 25 语，int8；App 骨架先用的这个），CC-BY-4.0", dir="parakeet3")
cand("fd-psy250", _FD, "nemo_tdt", "hf:rzrmayur/sherpa-onnx-transcribepsy-250m-eu-sub-int8", _FDG,
     "Tether TranscribePsy 250M EU-sub（Parakeet v3 剪枝蒸馏，8 种欧洲语言，第三方 sherpa int8 转换），Apache-2.0", dir="psy250",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner\.int8\.onnx$", r"^tokens\.txt$"])
cand("fd-psy2-06b", _FD, "nemo_tdt", "hf:mujoosmanovic/sherpa-onnx-transcribepsy2-0.6b-int8", _FDG,
     "Tether TranscribePsy2 0.6B（2026-12，25 语，第三方 sherpa int8 转换），Apache-2.0", dir="psy2-06b",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner\.int8\.onnx$", r"^tokens\.txt$"])
cand("fd-cohere2nano", _FD, "cohere", "hf:Sporer/sherpa-onnx-cohere-transcribe-2.0-nano-int8", _FDG,
     "Cohere Transcribe 2.0 Nano（14 语含法德；App 英语/韩语吵时已在用同一包），Apache-2.0", dir="cohere2-nano")
cand("de-fastconf", ["de"], "nemo_tdt", "hf:csukuangfj/sherpa-onnx-nemo-transducer-stt_de_fastconformer_hybrid_large_pc-int8", {"de": "de"},
     "NVIDIA FastConformer 德语 RNN-T 带标点（115M，sherpa 官方 int8 转换），CC-BY-4.0", dir="de-fc",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner\.int8\.onnx$", r"^tokens\.txt$"])

# 12-29 用户问“西，葡，法，德没有更好的专有识别模型吗”：法语、德语各自的专用模型同卷比
cand("de-primeline", ["de"], "nemo_tdt", "hf:soulocarina/sherpa-onnx-parakeet-primeline-de-int8", {"de": "de"},
     "primeline Parakeet 德语（Parakeet TDT 0.6B 德语微调，第三方 sherpa int8 转换），CC-BY-4.0", dir="de-primeline")
cand("fr-linto", ["fr"], "nemo_tdt", "nemo-hf:linagora/linto_stt_fr_fastconformer", {"fr": "fr"},
     "LinTO 法语 FastConformer 115M（9500 小时含对话、会议；NeMo 导出 int8），CC-BY-4.0", head="tdt")
cand("fr-nvidia-fc", ["fr"], "nemo_tdt", "nemo-hf:nvidia/stt_fr_fastconformer_hybrid_large_pc", {"fr": "fr"},
     "NVIDIA FastConformer 法语 115M 带标点（LinTO 的底子；NeMo 导出 int8），CC-BY-4.0", head="tdt")
cand("fr-parakeet-tv", ["fr"], "nemo_tdt", "nemo-hf:Archime/parakeet-tdt-0.6b-v3-fr-tv-media", {"fr": "fr"},
     "Parakeet TDT 0.6B v3 法语电视/电台/播客微调（NeMo 导出 int8），CC-BY-4.0", head="tdt")
# D-001AR（12-29 阿拉伯语走通）：App 现用 Omnilingual 300M / 1B 和 Cohere 2.0 Nano / 2B 同一批题对一次
# （arabic-lang 记 Cohere 最准，App 因 12-22 闪退关着 AR_USE_COHERE 用 Omni，两边没同题比过）。Cohere 两个都带 App 的补长重解。
cand("ar-omni300", ["ar"], "omni", "k2:" + ac.M_OMNI_300M, {"ar": "ar1"},
     "App 现用标准档：Meta Omnilingual 300M（不出标点）", ctrl=True, dir="omni300")
cand("ar-omni1b", ["ar"], "omni", "k2:" + ac.M_OMNI_1B, {"ar": "ar2"},
     "App 现用高质量档：Meta Omnilingual 1B（不出标点）", ctrl=True, dir="omni1b")
cand("ar-cohere2nano", ["ar"], "cohere", "hf:Sporer/sherpa-onnx-cohere-transcribe-2.0-nano-int8", {"ar": "ar1"},
     "Cohere Transcribe 2.0 Nano int8 + 补长重解（韩语、英语已在用的同一份包，带标点）", dir="cohere2-nano", cap="app", inc=COH_INC)
cand("ar-cohere2", ["ar"], "cohere", "hf:sakurasui/cohere-transcribe-2.0-sherpa-onnx-int8", {"ar": "ar2"},
     "Cohere Transcribe 2.0（2B int8）+ 补长重解（英语吵时 / 高质量档已在用的同一份包，带标点）", dir="cohere2", cap="app", inc=COH_INC)
# ---- 12-30 第一拨再扩充（土耳其、意大利、波斯、孟加拉、乌尔都）选型。调研见共享目录 newlang-wave1/research/；
#      每语都带 App 现有的 Omnilingual 300M/1B 当对照（不用新下）。快速档候选比现用慢 3 倍以上不考虑（ADD-A-LANGUAGE 第 2 步）
for _l in ("tr", "it", "fa", "bn", "ur"):
    cand(f"{_l}-omni300", [_l], "omni", "k2:" + ac.M_OMNI_300M, {_l: f"{_l}-omni"},
         "Meta Omnilingual 300M（App 现有通用模型，对照）", dir="omni300")
    cand(f"{_l}-omni1b", [_l], "omni", "k2:" + ac.M_OMNI_1B, {_l: f"{_l}-omni"},
         "Meta Omnilingual 1B（App 现有高质量档通用模型，对照）", dir="omni1b")
cand("tr-kulak-ctc", ["tr"], "nemo_ctc", "hf:ufakai/ufakzeka-kulak/sherpa-onnx-ctc", {"tr": "tr-kulak"},
     "ufakzeka-kulak 土耳其语 FastConformer 31.6M CTC（作者给的 sherpa 包，int8），许可见模型卡", dir="tr-kulak-ctc",
     inc=[r"^model\.int8\.onnx$", r"^tokens\.txt$"])
cand("tr-kulak-tdt", ["tr"], "nemo_tdt", "hf:ufakai/ufakzeka-kulak/sherpa-onnx-tdt", {"tr": "tr-kulak"},
     "ufakzeka-kulak 土耳其语 TDT 支（同一模型，作者给的 sherpa 包，int8）", dir="tr-kulak-tdt",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner\.int8\.onnx$", r"^tokens\.txt$"])
cand("tr-seda", ["tr"], "online_zip", "hf:atasoglu/seda-v0.2-tiny/c16", {"tr": "tr-seda"},
     "seda v0.2 tiny 土耳其语流式 Zipformer（约 7 MB，小写无标点；可当边说边出草稿），许可见模型卡", dir="tr-seda",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.onnx$", r"^joiner\.int8\.onnx$", r"^tokens\.txt$"])   # tokens.txt 在仓库根目录
cand("tr-duxx", ["tr"], "online_zip", "hf:duxx/turkish-stt-zipformer", {"tr": "tr-seda"},
     "duxx 土耳其语流式 Zipformer（int8 约 27 MB），许可见模型卡", dir="tr-duxx",
     inc=[r"^encoder.*\.int8\.onnx$", r"^decoder.*\.int8\.onnx$", r"^joiner.*\.int8\.onnx$", r"^tokens\.txt$"])
cand("it-parakeet3", ["it"], "nemo_tdt", "hf:csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8", {"it": "it-parakeet3"},
     "NVIDIA Parakeet TDT 0.6B v3（欧洲 25 语含意大利语，int8；和西葡法德俄共用一份），CC-BY-4.0", dir="parakeet3",
     inc=[r"\.int8\.onnx$", r"tokens\.txt$"])
cand("it-fastconf", ["it"], "nemo_tdt", "nemo-hf:nvidia/stt_it_fastconformer_hybrid_large_pc", {"it": "it-fastconf"},
     "NVIDIA FastConformer 意大利语 RNN-T 带标点（115M，NeMo 导出），CC-BY-4.0")
cand("fa-rizeh", ["fa"], "nemo_ctc", "hf:Reza2kn/Shenava-Rizeh-Pizeh-v1.0-sherpa-onnx", {"fa": "fa-shenava"},
     "Shenava Rizeh-Pizeh 波斯语 32M CTC（作者 sherpa 包），Apache-2.0", dir="fa-rizeh", inc=[r"^model\.onnx$", r"^tokens\.txt$"])
cand("fa-koochik15", ["fa"], "nemo_ctc", "nemo-hf:Reza2kn/Shenava-Koochik-v1.5", {"fa": "fa-shenava"},
     "Shenava-Koochik v1.5 波斯语 114M FastConformer（NeMo 导出），Apache-2.0；口语集 PSRB 公开 22.5%", head="ctc")
cand("fa-nvidia", ["fa"], "nemo_tdt", "nemo-hf:nvidia/stt_fa_fastconformer_hybrid_large", {"fa": "fa-nvidia"},
     "NVIDIA FastConformer 波斯语（115M，NeMo 导出），CC-BY-4.0；对照")
cand("fa-nava", ["fa"], "whisper", "whisper-hf:Nimruz/Nava", {"fa": "fa-nava"},
     "Nava 波斯语（Whisper large-v3-turbo 微调 809M，本工作流转换 int8；高质量档候选，口语集 PSRB 公开 17.2%），MIT", base="turbo")
cand("fa-wturbo", ["fa"], "whisper", "k2:sherpa-onnx-whisper-turbo", {"fa": "fa-nava"},
     "Whisper large-v3-turbo 原版 int8（对照）", dir="whisper-turbo")
for _l in ("bn", "ur", "tr", "it"):
    cand(f"{_l}-wturbo", [_l], "whisper", "k2:sherpa-onnx-whisper-turbo", {_l: f"{_l}-wturbo"},
         "Whisper large-v3-turbo 原版 int8（高质量档对照）", dir="whisper-turbo")
for _l, _nm in (("bn", "孟加拉语"), ("ur", "乌尔都语")):
    cand(f"{_l}-indicconf-ctc", [_l], "nemo_ctc", f"nemo-hf:ai4bharat/indicconformer_stt_{_l}_hybrid_ctc_rnnt_large", {_l: f"{_l}-indicconf"},
         f"AI4Bharat IndicConformer {_nm}单语 large（约 120M，混合模型的 CTC 支，NeMo 导出），MIT", head="ctc")
    cand(f"{_l}-indicconf-rnnt", [_l], "nemo_tdt", f"nemo-hf:ai4bharat/indicconformer_stt_{_l}_hybrid_ctc_rnnt_large", {_l: f"{_l}-indicconf"},
         f"AI4Bharat IndicConformer {_nm}单语 large（转写器支，NeMo 导出），MIT")
for _l, _nm in (("bn", "孟加拉语"), ("ur", "乌尔都语")):   # 官方单语包是门控，用不了；下面两个是公开转存
    cand(f"{_l}-ic120", [_l], "nemo_ctc", f"onnxasr-nemo:OpenVoiceOS-Model-Exports/ai4bharat-indicconformer-{_l}-onnx", {_l: f"{_l}-indicconf"},
         f"AI4Bharat IndicConformer {_nm}单语 large CTC（约 120M，OpenVoiceOS 公开转存 int8，补 sherpa 元数据），MIT")
    cand(f"{_l}-ic600", [_l], "nemo_ctc", "hf:Gowtham-Docglasses-AI/indic-conformer-600m-sherpa-onnx-int8", {_l: f"{_l}-indicconf"},
         f"AI4Bharat IndicConformer 600M 多语 CTC（第三方 sherpa 转换，{_nm}词表掩码，int8 约 660MB），MIT",
         dir=f"{_l}-ic600", inc=[rf"^indicconformer-{_l}\.int8\.onnx$", r"tokens\.txt$"])
cand("bn-shruti", ["bn"], "moonshine", "hf:udgamlabs/Shruti-ONNX/bn/sherpa-onnx", {"bn": "bn-shruti"},
     "UDGAM Shruti 孟加拉语（Moonshine 结构 55M，4-bit 权重），Apache-2.0", inc=[r"\.onnx$", r"tokens\.txt$"])
cand("ur-shruti", ["ur"], "moonshine", "hf:udgamlabs/Shruti-ONNX/ur/sherpa-onnx", {"ur": "ur-shruti"},
     "UDGAM Shruti 乌尔都语（Moonshine 结构 55M，4-bit 权重），Apache-2.0", inc=[r"\.onnx$", r"tokens\.txt$"])
cand("ur-lekhan", ["ur"], "online_tdt", "hf:Henil1/indic-lekhan/640ms", {"ur": "ur-lekhan"},
     "indic-lekhan 流式 Zipformer 26M（乌尔都语专用 joiner，640ms 块；可当草稿），CC-BY-4.0", dir="lekhan",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner-ur\.int8\.onnx$", r"^tokens\.txt$"])

# push 触发时用的参数（workflow_dispatch 可以覆盖）：cands 空 = 全部；pack = 测完后打包上传到 release speech-e2e 的候选
PUSH_DEFAULTS = dict(cands="", pack="", limit=100, budget=60)


def cands_for(lang, keys=None, group=None):
    out = []
    for k, c in C.items():
        if lang not in c["langs"]:
            continue
        if keys and k not in keys:
            continue
        if group and group != k and c["group"][lang] != group:
            continue
        out.append(c)
    return out


# ---------------------------------------------------------------- 文本规范化 / 打分
# 12-27 七种新语言（西葡法德阿印尼菲）统一写法，标准见 NEWLANG-STANDARD.md：
# - 阿拉伯语同 Open Universal Arabic ASR Leaderboard：去元音符号和拉长线、أ إ آ ٱ→ا、ى→ي、ة→ه、阿拉伯-印度数字→0-9
# - 德语 ß→ss（CallHome 等老转写用旧拼写 muß）；各语言撇号统一成 '
# - 数字：两边都把阿拉伯数字写成该语言的词再比（参考有的写数字有的写词；带标点模型常直接出数字）。菲律宾语
#   口语数字西班牙语/他加禄语/英语混用，num2words 也没有，数字原样比，报告里单列“含数字句”
NEW7 = ("es", "pt", "fr", "de", "ar", "id", "tl")
N2W_LANG = {"es": "es", "pt": "pt_BR", "fr": "fr", "de": "de", "ar": "ar", "id": "id",
            "tr": "tr", "it": "it", "fa": "fa", "bn": "bn"}   # num2words 没有乌尔都语：数字原样比，报告里“含数字句”单列
# 12-30 第一拨再扩充（只备测试集）。打分统一写法见 NEWLANG-STANDARD.md 二.1
WAVE1 = ("tr", "it", "fa", "bn", "ur")
# 土耳其语数字词：正字法分开写（bin iki yüz），num2words 出连写（binikiyüz）→ 两边都把相邻数字词连起来再比
TR_NUM = ("bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz", "on", "yirmi", "otuz", "kırk", "elli",
          "altmış", "yetmiş", "seksen", "doksan", "yüz", "bin", "milyon", "milyar")
_TR_NUM_RE = re.compile(r"\b(?:%s)(?:\s+(?:%s))+\b" % ("|".join(TR_NUM), "|".join(TR_NUM)))
AR_DIAC = re.compile(r"[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")
# 口头语（宽松分一栏去掉；主分不去）：参考里有的写“äh/euh/eh”有的不写，识别模型多数不出
NEW7_FILLERS = {"es": {"eh", "em", "ehm", "mm", "mhm", "ah", "uh", "um", "este"},
                "pt": {"é", "hã", "ahn", "eh", "uh", "hum", "hmm", "ah", "né"},
                "fr": {"euh", "heu", "hum", "hmm", "ben", "bah", "ah", "oh", "eh", "hein"},
                "de": {"äh", "ähm", "öh", "hm", "hmm", "mhm", "ah", "eh", "uh", "na"},
                "ar": {"اه", "ااه", "امم", "مم", "يعني"},
                "id": {"eh", "em", "hmm", "ehm", "ah", "nah", "kan", "sih", "deh", "dong"},
                "tl": {"eh", "ah", "uh", "um", "hmm", "ano", "po", "ay"},
                "tr": {"ee", "eee", "ıı", "ııı", "hı", "hım", "mm", "hmm", "ah", "eh", "yani"},
                "it": {"eh", "ehm", "uhm", "mh", "mm", "hmm", "ah", "boh", "beh", "cioè"},
                "fa": {"اِم", "ام", "امم", "اوم", "آ", "اه", "خب"},
                "bn": {"উম", "আ", "এ", "হুম", "মানে"},
                "ur": {"ام", "اں", "ہاں", "آ", "یعنی"}}


def norm_new7(s, lang):
    s = s.replace("’", "'").replace("‘", "'").replace("`", "'")
    if lang == "ar":
        s = s.translate(str.maketrans("٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹", "01234567890123456789"))
    if lang == "de":
        s = s.replace("ß", "ss").replace("ẞ", "SS")
    nl = N2W_LANG.get(lang)
    if nl and re.search(r"\d", s):
        s = re.sub(r"(\d)[.,](?=\d{3}\b)", r"\1", s)   # 1.000 / 1,000 千位分隔
        try:
            from num2words import num2words
            s = re.sub(r"\d+", lambda m: " " + num2words(int(m.group()), lang=nl) + " ", s)
        except (ImportError, NotImplementedError, OverflowError):
            pass
    if lang == "ar":   # 数字转成词之后再统一字母写法（num2words 出的词也带 ة/أ）
        s = AR_DIAC.sub("", s)
        s = re.sub("[أإآٱ]", "ا", s).replace("ى", "ي").replace("ة", "ه")
    return s


def norm_wave1(s, lang):
    """土耳其、意大利、波斯、孟加拉、乌尔都：先统一字母变体和数字，再交给 norm_new7 的数字转词。"""
    s = s.replace("’", "'").replace("‘", "'").replace("`", "'")
    if lang == "tr":   # I→ı、İ→i（Python lower 不认土耳其语规则）；撇号后缀拆开（2023'te / İstanbul'a）
        s = s.replace("I", "ı").replace("İ", "i").replace("'", " ")
    if lang == "it":   # 撇号缩写统一拆开（l'acqua → l acqua，识别有的出 l acqua）；e' / perche' 这类撇号代重音不改
        s = re.sub(r"(?<=\w)'(?=\w)", "' ", s)
    if lang in ("fa", "ur"):
        s = s.translate(str.maketrans("٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹", "01234567890123456789"))
        s = AR_DIAC.sub("", s).replace("ي", "ی").replace("ى", "ی").replace("ك", "ک")
        s = s.replace("\u200c", "").replace("\u200d", "")   # 半空格：می‌خوام / میخوام 同一个词（主分）
        if lang == "fa":
            s = s.replace("ة", "ه").replace("ۀ", "ه").replace("أ", "ا").replace("إ", "ا")
        else:   # 乌尔都语：heh 的几种写法统一成 heh goal；ۂ（带 hamza）同 ہ
            s = s.replace("ۂ", "ہ").replace("ە", "ہ").replace("ه", "ہ").replace("ة", "ہ")
    if lang == "bn":
        s = s.translate(str.maketrans("০১২৩৪৫৬৭৮৯", "0123456789")).replace("\u200c", "").replace("\u200d", "")
        s = s.replace("।", " ")
    if lang == "ur":
        return s
    s = norm_new7(s, lang)
    if lang == "tr":
        s = s.replace("I", "ı").replace("İ", "i")
        s = _TR_NUM_RE.sub(lambda m: m.group().replace(" ", ""), s.lower())
    return s


def relax_new7(words, lang):
    f = NEW7_FILLERS.get(lang, set())
    return [w for w in words if w not in f]


def norm_text(s, lang):
    s = unicodedata.normalize("NFKC", s or "")
    if lang == "lo" and re.search(r"[\u0e00-\u0e7f]", s):   # 泰文输出按字母对应换写成老挝文再比
        sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "bench"))
        from th2lo import th2lo
        s = th2lo(s)
    if lang == "ru":   # 俄语：ё 一律当 е；数字写成俄语词再比（参考有的写数字有的写词，带标点模型出数字）
        s = s.replace("ё", "е").replace("Ё", "Е")
        s = re.sub(r"(\d+)[.,](\d+)", r"\1 \2", s)
        try:
            from num2words import num2words
            s = re.sub(r"\d+", lambda m: " " + num2words(int(m.group()), lang="ru") + " ", s)
        except ImportError:
            pass
    if lang == "hi":
        s = s.replace("़", "").replace("ँ", "ं").replace("‌", "").replace("‍", "")
    if lang in NEW7:
        s = norm_new7(s, lang)
    if lang in WAVE1:
        s = norm_wave1(s, lang)
    s = s.lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    return re.sub(r"\s+", " ", s).strip()


# 马来语宽松打分（辅助指标）：两边都去语气词、把常见口语缩写统一成标准写法（malay_conv 的参考转写多写成标准形式，
# 如口里说 tu/tak，参考写 itu/tidak；口语模型照实写出来会被算错）
MS_FILLERS = {"ah", "aa", "ahh", "eh", "ehh", "em", "emm", "er", "erm", "hmm", "hm", "mm", "uh", "um", "uhm", "oh", "ha", "haa"}
MS_CANON = {"tu": "itu", "ni": "ini", "tak": "tidak", "x": "tidak", "dah": "sudah", "nak": "hendak", "kat": "dekat",
            "je": "sahaja", "jer": "sahaja", "aje": "sahaja", "saja": "sahaja", "ye": "ya", "yer": "ya", "la": "lah",
            "tau": "tahu", "ape": "apa", "sape": "siapa", "engkau": "kau", "gak": "juga", "jugak": "juga",
            "sikit": "sedikit", "tetapi": "tapi", "yg": "yang", "dgn": "dengan", "utk": "untuk", "org": "orang",
            "mcm": "macam", "takde": "tidak ada", "xde": "tidak ada", "tiada": "tidak ada", "camni": "macam ini",
            "camtu": "macam itu", "pastu": "lepas itu", "lepastu": "lepas itu"}


def relax_ms(words):
    out = []
    for w in words:
        if w in MS_FILLERS:
            continue
        out += MS_CANON.get(w, w).split()
    return out


# 英语统一写法（R35，12-17 用户同意“算分前统一口头禅、标点和写法”）：Whisper 的英语规整（口头禅 um/uh/hmm、缩写、
# 数字读法、英美拼写）+ 去掉说半截的词（a- e-）和连字符拆合（photo copy / photocopy）。没装 whisper-normalizer 时退回简单版。
EN_FILLERS = {"um", "uh", "umm", "uhm", "er", "erm", "ah", "hmm", "hm", "mm", "mhm", "uhhuh", "eh", "ahh", "huh"}
_EN_NORM = None


def relax_en(text):
    global _EN_NORM
    t = re.sub(r"\b[A-Za-z]+-(?=\s|$)", " ", unicodedata.normalize("NFKC", text or ""))   # 说半截的词 a- e- expan-
    t = t.replace("(", " ").replace(")", " ")   # Whisper 规整会删掉圆括号里的内容（当成注释），FLEURS 参考里括号是正文
    if _EN_NORM is None:
        try:
            from whisper_normalizer.english import EnglishTextNormalizer
            _EN_NORM = EnglishTextNormalizer()
        except Exception:  # noqa
            _EN_NORM = False
    t = _EN_NORM(t) if _EN_NORM else norm_text(t, "en")
    words = [w for w in t.split() if w not in EN_FILLERS]
    return " ".join(words)


def relax_en_pair(r, h):
    """两边规整后，再把“一边连写、一边分开”的复合词对齐（photocopy ↔ photo copy）：按另一边的词表合并相邻两词。"""
    rw, hw = relax_en(r).split(), relax_en(h).split()
    return merge_compound(rw, hw), merge_compound(hw, rw)


def merge_compound(a, b):
    """把 a 里相邻两词合并成 b 里有的一个词（dragon flies ↔ dragonflies），b 不变。"""
    vocab, out, i = set(b), [], 0
    while i < len(a):
        if i + 1 < len(a) and a[i] + a[i + 1] in vocab and (a[i] not in vocab or a[i + 1] not in vocab):
            out.append(a[i] + a[i + 1])
            i += 2
        else:
            out.append(a[i])
            i += 1
    return out


def ops(r, h):
    """返回 (删, 插, 替)"""
    try:
        from rapidfuzz.distance import Levenshtein
        d = i = s = 0
        for op in Levenshtein.editops(r, h):
            if op.tag == "delete":
                d += 1
            elif op.tag == "insert":
                i += 1
            else:
                s += 1
        return d, i, s
    except ImportError:
        import e2e_bench
        return e2e_bench.edit_ops(r, h)


_SCRIPTS = [("乌尔都/阿拉伯文", r"[؀-ۿݐ-ݿﭐ-﷿ﹰ-﻿]"),
            ("孟加拉文", r"[ঀ-৿]"), ("古木基文", r"[਀-੿]"), ("古吉拉特文", r"[઀-૿]"),
            ("奥里亚文", r"[଀-୿]"), ("泰米尔文", r"[஀-௿]"), ("泰卢固文", r"[ఀ-౿]"),
            ("卡纳达文", r"[ಀ-೿]"), ("马拉雅拉姆文", r"[ഀ-ൿ]"), ("汉字", r"[一-鿿]")]


def wrong_script(text):
    """印地语识别结果里非天城文/拉丁的文字（按字母数占多数的那种算）"""
    letters = [c for c in text if c.isalpha()]
    if not letters:
        return ""
    for name, pat in _SCRIPTS:
        if len(re.findall(pat, text)) > len(letters) * 0.3:
            return name
    return ""


# ---------------------------------------------------------------- 识别器
def _f(d: Path, pattern, required=True):
    hits = sorted(d.rglob(pattern), key=lambda p: (".int8." not in p.name, len(str(p))))
    if not hits:
        if required:
            raise FileNotFoundError(f"{d.name}/{pattern}")
        return None
    return str(hits[0])


def hotwords_file(spec, d: Path, lang):
    """热词文件（sherpa hotwords_file：一行一个词/短语，可在行尾加 “ :2.0” 单独给分）。spec：
      adult-core  —— tests/bench 成人词表（lexicon/adult_lexicon.json）里该语言每个意思的前两个说法（泰语约 540 个）
      adult-all   —— 同上，全部可触发说法（泰语约 1000 个）
      file:<路径> —— 仓库里自己写的热词文件（相对仓库根目录）
    环境变量 HOTWORDS_FILE 设了就一律用它（临时换热词不用改代码）。
    注意：泰语不分词，sherpa 用 bpe.vocab 切热词时会在词首加 ▁，只能匹配到“空格后/句首”的切法，句中连写的词可能加不上分。"""
    env = os.environ.get("HOTWORDS_FILE")
    if env or spec.startswith("file:"):
        src = Path(env) if env else HERE.parents[1] / spec[5:]
        words = [l.strip() for l in src.read_text("utf-8").splitlines() if l.strip() and not l.startswith("#")]
        spec = "file"
    else:
        sys.path.insert(0, str(HERE.parent / "bench"))
        import adult_lexicon
        words = adult_lexicon.hotwords(lang, core=(spec == "adult-core"))
    # sherpa 2.0.4：只要有一个热词切出 <unk>（词表里没有的字，如 ๊），整个热词表都不用 → 先把含词表外字符的词去掉
    chars = set()
    for l in (d / "tokens.txt").read_text("utf-8").splitlines():
        if l.strip():
            chars.update(l.rsplit(" ", 1)[0].replace("▁", ""))
    keep = [w for w in words if all(ch in chars or ch.isspace() for ch in w.split(" :")[0])]
    drop = [w for w in words if w not in keep]
    out = d / f"hotwords-{spec}-{lang}.txt"
    out.write_text("\n".join(keep) + "\n", encoding="utf-8")
    print(f"  热词 {spec}：{len(keep)} 个 → {out.name}，前 10 个 {keep[:10]}；去掉含词表外字符的 {len(drop)} 个 {drop[:10]}",
          flush=True)
    return str(out)


def fake_bpe_vocab(d: Path):
    """sherpa 现成包（如 Parakeet Unified）没带 bpe.vocab，热词切词用不了 → 从 tokens.txt 造一个：每个词元同分 -1，
    切热词时等于“用最少的词元拼出来”，英语这种空格分词的语言和真 BPE 切法基本一致（D-002E 试热词用）。"""
    out = d / "bpe.vocab"
    rows = []
    for l in (d / "tokens.txt").read_text("utf-8").splitlines():
        if not l.strip():
            continue
        piece = l.rsplit(" ", 1)[0]
        if piece in ("<blk>", "<blank>"):
            continue
        rows.append(f"{piece}\t{0.0 if piece in ('<unk>', '<s>', '</s>') else -1.0}")
    out.write_text("\n".join(rows) + "\n", encoding="utf-8")
    print(f"  造 bpe.vocab：{len(rows)} 个词元（同分）", flush=True)
    return str(out)


class Rec:
    """统一接口：decode(wav) -> 文本"""

    def __init__(self, c, d: Path, lang, threads=4):
        self._dir = d
        import sherpa_onnx as so
        self.c, self.lang, self.online = c, lang, False
        self.redo, self.redo_s = 0, 0.0
        k, o = c["kind"], c["opts"]
        tok = _f(d, "*tokens.txt", required=False)
        self.stream_opts = {}
        if k == "app":
            self.r = ac.build_recognizer(d, lang, threads, HERE.parents[1] / "app/src/main/assets")
        elif k == "sense_voice":
            self.r = so.OfflineRecognizer.from_sense_voice(model=_f(d, o.get("model", "model*.onnx")), tokens=tok, language=o.get("lang", "auto"),
                                                           use_itn=True, num_threads=threads)
        elif k == "qwen3":
            tz = _f(d, "*tokenizer*.json", required=False) or _f(d, "*vocab.json")
            self.r = so.OfflineRecognizer.from_qwen3_asr(
                conv_frontend=_f(d, "*conv*frontend*.onnx"), encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"),
                tokenizer=str(Path(tz).parent), num_threads=threads)
        elif k == "funasr_nano":
            tz = _f(d, "*tokenizer.json")
            self.r = so.OfflineRecognizer.from_funasr_nano(
                encoder_adaptor=_f(d, "encoder_adaptor*.onnx"), llm=_f(d, "llm*.onnx"), embedding=_f(d, "embedding*.onnx"),
                tokenizer=str(Path(tz).parent), num_threads=threads)
        elif k == "cohere":
            self.r = so.OfflineRecognizer.from_cohere_transcribe(
                encoder=_f(d, "encoder*.onnx"), decoder=_f(d, "decoder*.onnx"), tokens=tok, language=lang,
                use_punct=True, use_itn=True, num_threads=threads)
        elif k == "dolphin_ctc":
            self.r = so.OfflineRecognizer.from_dolphin_ctc(model=_f(d, "model*.onnx"), tokens=tok, num_threads=threads)
        elif k == "paraformer":
            self.r = so.OfflineRecognizer.from_paraformer(paraformer=_f(d, "model*.onnx"), tokens=tok, num_threads=threads)
        elif k == "fire_red_ctc":
            self.r = so.OfflineRecognizer.from_fire_red_asr_ctc(model=_f(d, "*.onnx"), tokens=tok, num_threads=threads)
        elif k == "omni":
            self.r = so.OfflineRecognizer.from_omnilingual_asr_ctc(model=_f(d, "model*.onnx"), tokens=tok, num_threads=threads)
        elif k == "nemo_ctc":
            self.r = so.OfflineRecognizer.from_nemo_ctc(model=_f(d, "*.onnx"), tokens=tok, num_threads=threads)
        elif k == "zip_ctc":
            self.r = so.OfflineRecognizer.from_zipformer_ctc(model=_f(d, "*.onnx"), tokens=tok, num_threads=threads)
        elif k == "zip_tdt":
            kw = dict(decoding_method="modified_beam_search", max_active_paths=int(o["beam"])) if o.get("beam") else {}
            self.r = so.OfflineRecognizer.from_transducer(encoder=_f(d, "encoder*.onnx"), decoder=_f(d, "decoder*.onnx"),
                                                          joiner=_f(d, "joiner*.onnx"), tokens=tok, num_threads=threads, **kw)
        elif k == "moonshine_v2":
            self.r = so.OfflineRecognizer.from_moonshine_v2(encoder=_f(d, "encoder*.ort"), decoder=_f(d, "decoder*.ort"),
                                                            tokens=tok, num_threads=threads)
        elif k == "moonshine_voice":   # 官方 moonshine-voice 库（不是 sherpa）；d 里放 get_model_for_language 下好的文件
            import moonshine_voice as mv
            arch = mv.string_to_model_arch(c["src"].split(":", 1)[1])
            self.r = mv.Transcriber(str(d), arch)   # 库自己定线程数（没有线程选项）
        elif k == "moonshine":
            self.r = so.OfflineRecognizer.from_moonshine(
                preprocessor=_f(d, "preprocess*.onnx"), encoder=_f(d, "encode*.onnx"),
                uncached_decoder=_f(d, "uncached_decode*.onnx"), cached_decoder=_f(d, "cached_decode*.onnx"),
                tokens=tok, num_threads=threads)
        elif k == "whisper":
            self.r = so.OfflineRecognizer.from_whisper(
                encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"), tokens=tok, language=lang,
                task="transcribe", num_threads=threads, tail_paddings=o.get("tail", -1))
            # sherpa 默认每秒最多 6 个词元、最多 224 个：印地语天城文按字节切词元很费，会被截断（以前 Whisper 印地语只出半句）
            self.stream_opts = {"max_tokens_per_second": "30", "max_context_tokens": "-1"} if lang == "hi" else \
                {"max_tokens_per_second": "15"}
        elif k == "nemo_tdt":
            kw = {}
            if o.get("beam") or o.get("hotwords"):   # 束搜索；给热词时要 bpe.vocab（导出时生成）
                kw = dict(decoding_method="modified_beam_search", max_active_paths=int(o.get("beam") or 4))
                if o.get("hotwords"):
                    kw.update(hotwords_file=hotwords_file(o["hotwords"], d, lang), hotwords_score=float(o.get("hw_score", 1.5)),
                              modeling_unit="bpe", bpe_vocab=_f(d, "bpe.vocab", required=False) or fake_bpe_vocab(d))
            self.r = so.OfflineRecognizer.from_transducer(encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"),
                                                          joiner=_f(d, "*joiner*.onnx"), tokens=tok, num_threads=threads,
                                                          model_type="nemo_transducer", feature_dim=int(o.get("feat", 80)), **kw)
        elif k == "openthai_ort":
            import hims_asr_ort
            self.r = hims_asr_ort.EdgeOrt(d, head=o.get("head", "tdt"), threads=threads)
        elif k == "canary":
            self.r = so.OfflineRecognizer.from_nemo_canary(encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"),
                                                           tokens=tok, src_lang=lang, tgt_lang=lang, num_threads=threads)
        elif k == "poopey_ort":
            import hims_asr_poopey
            self.r = hims_asr_poopey.Poopey(d, threads=threads, stream=bool(o.get("stream")))
        elif k == "tone":   # T-one 流式 CTC
            self.online = True
            self.r = so.OnlineRecognizer.from_t_one_ctc(model=_f(d, "model*.onnx"), tokens=tok, num_threads=threads)
        elif k == "onnx_asr":   # istupakov/onnx-asr 库（GigaAM v4 等 sherpa 还没收的导出）
            import onnx_asr
            import onnxruntime as _ort
            so_ = _ort.SessionOptions()
            so_.intra_op_num_threads = threads   # 线程数和别的候选一致
            self.r = onnx_asr.load_model(o["model"], str(d), quantization=o.get("quant", "int8"),
                                         sess_options=so_, providers=["CPUExecutionProvider"])
        elif k == "tinyasr":
            import hims_asr_tiny
            self.r = hims_asr_tiny.Tiny(d, lang, threads)
        elif k == "chanpaai":
            import hims_asr_lao
            self.r = hims_asr_lao.Chanpaai(d, lm=o.get("lm", False), threads=threads)
        elif k in ("online_tdt", "online_zip"):
            self.online = True
            self.r = so.OnlineRecognizer.from_transducer(
                tokens=tok, encoder=_f(d, "encoder*.onnx"), decoder=_f(d, "decoder*.onnx"),
                joiner=_f(d, f"joiner-{lang}*.onnx" if k == "online_tdt" else "joiner*.onnx"),
                num_threads=threads, decoding_method="greedy_search")
        else:
            raise ValueError(k)

    def decode(self, wav):
        if self.c["kind"] in ("chanpaai", "openthai_ort", "tinyasr", "poopey_ort"):
            return self.r.decode(wav)
        if self.c["kind"] == "onnx_asr":
            self.last_lp = (0.0, 0)
            return self.r.recognize(np.asarray(wav, dtype=np.float32), sample_rate=SR)
        if self.c["kind"] == "moonshine_voice":
            tr = self.r.transcribe_without_streaming(np.asarray(wav, dtype=np.float32).tolist(), SR)
            self.last_lp = (0.0, 0)
            return " ".join(l.text.strip() for l in tr.lines if l.text.strip())
        if self.online:
            s = self.r.create_stream()
            s.accept_waveform(SR, wav)
            s.accept_waveform(SR, np.zeros(int(0.8 * SR), dtype=np.float32))
            s.input_finished()
            while self.r.is_ready(s):
                self.r.decode_stream(s)
            t = self.r.get_result(s)
            return t if isinstance(t, str) else getattr(t, "text", str(t))
        s = self._once(wav)
        if self.c["kind"] == "cohere" and self.c["opts"].get("cap"):
            # D-010E：照 App 的 CohereCap（asr/CohereCap.kt）——出满“每秒 6 个词元”就补极轻底噪把上限翻倍重解，最多 4 倍长。
            # 记重解次数（redo）和重解多花的时间（redo_s），量“补长重解”在英语里有多常见、多费时
            f, n0 = 1, len(wav)
            while self._ntok(s) >= int(n0 * f / 160 / 100 * 6) - 1 and f < 4:
                t0 = time.time()
                f *= 2
                x = np.concatenate([wav, (np.random.default_rng(0).standard_normal(n0 * (f - 1)) * 1e-4).astype(np.float32)])
                s = self._once(x)
                self.redo += 1
                self.redo_s += time.time() - t0
        lp = list(getattr(s.result, "ys_log_probs", None) or [])
        self.last_lp = (sum(lp), len(lp))   # D-009L：每个输出词元的对数概率（换模型挑一个时当置信度）
        return s.result.text


    def _ntok(self, s):
        """这次解码出了几个词元。阿拉伯字会被拆成半个字节的词元，Python 取 result.tokens 转字符串会报错（App 的 JNI 只数个数不受影响），
        这时照 tests/bench/arabic_asr.py 的做法：按 tokens.txt 对识别文字做最长匹配来数"""
        try:
            return len(s.result.tokens)
        except UnicodeDecodeError:
            if getattr(self, "_vocab", None) is None:
                self._vocab = set()
                for tf in sorted(Path(self._dir).rglob("tokens.txt"))[:1]:
                    for line in open(tf, encoding="utf-8"):
                        parts = line.rstrip("\n").rsplit(" ", 1)
                        if len(parts) == 2 and parts[0]:
                            self._vocab.add(parts[0])
                self._maxlen = max((len(v) for v in self._vocab), default=1)
            t = "\u2581" + "\u2581".join(s.result.text.split())
            i = n = 0
            while i < len(t):
                for ln in range(min(self._maxlen, len(t) - i), 0, -1):
                    if t[i:i + ln] in self._vocab:
                        i += ln
                        n += 1
                        break
                else:
                    n += len(t[i].encode("utf-8"))
                    i += 1
            return n

    def _once(self, wav):
        s = self.r.create_stream()
        for kk, v in self.stream_opts.items():
            s.set_option(kk, v)
        s.accept_waveform(SR, wav)
        self.r.decode_stream(s)
        return s


def build_denoiser(models: Path, name, threads=2):
    import sherpa_onnx as so
    f = str(models / "_denoise" / DENOISERS[name])
    mc = so.OfflineSpeechDenoiserModelConfig(num_threads=threads)
    if name == "gtcrn":
        mc.gtcrn = so.OfflineSpeechDenoiserGtcrnModelConfig(model=f)
    elif name == "voxlock":   # 不给声音样本：模型从这段录音开头自己认主说话人
        mc.voxlock = so.OfflineSpeechDenoiserVoxLockModelConfig(enroll_model=str(models / "_denoise" / "voxlock_enroll.onnx"),
                                                                chunk_model=f)
    else:
        mc.dpdfnet = so.OfflineSpeechDenoiserDpdfNetModelConfig(model=f)
    return so.OfflineSpeechDenoiser(so.OfflineSpeechDenoiserConfig(model=mc))


def denoise(dn, wav):
    out = dn(wav, SR)
    y = np.asarray(out.samples, dtype=np.float32)
    if out.sample_rate != SR:
        y = np.interp(np.linspace(0, len(y) - 1, int(len(y) * SR / out.sample_rate)), np.arange(len(y)), y).astype(np.float32)
    return y


def split_long(x, max_s, look_s=4.0):
    """太长的一段按最安静处切开：在 [max_s-look_s, max_s] 秒里找 30 ms 平滑能量最低的位置"""
    if len(x) <= max_s * SR:
        return [x]
    out, start, fr = [], 0, int(0.03 * SR)
    while len(x) - start > max_s * SR:
        lo, hi = start + int((max_s - look_s) * SR), start + int(max_s * SR)
        seg = x[lo:hi]
        n = len(seg) // fr
        e = np.convolve((seg[:n * fr].reshape(n, fr) ** 2).mean(axis=1), np.ones(5) / 5, mode="same")
        cut = lo + int(np.argmin(e)) * fr + fr // 2
        out.append(x[start:cut])
        start = cut
    out.append(x[start:])
    return out


def split_pauses(x, vad_model, sil):
    """段内按短停顿（≥ sil 秒）再切（第二个说话检测，门槛 0.5），每句前后各留 0.2 秒"""
    import sherpa_onnx as so
    cfg = so.VadModelConfig()
    cfg.silero_vad.model = vad_model
    cfg.silero_vad.threshold = 0.5
    cfg.silero_vad.min_silence_duration = sil
    cfg.silero_vad.min_speech_duration = 0.1
    cfg.silero_vad.window_size = 512
    cfg.silero_vad.max_speech_duration = 15
    cfg.sample_rate = SR
    vad = so.VoiceActivityDetector(cfg, buffer_size_in_seconds=120)
    spans = []
    y = np.concatenate([x, np.zeros(int(0.5 * SR), np.float32)])

    def take():
        while not vad.empty():
            spans.append((vad.front.start, vad.front.start + len(vad.front.samples)))
            vad.pop()
    for i in range(0, len(y) - 511, 512):
        vad.accept_waveform(y[i:i + 512])
        take()
    vad.flush()
    take()
    if len(spans) <= 1:
        return [x]
    out = []
    for k, (a, b) in enumerate(spans):
        a2 = max(0, a - int(0.2 * SR)) if k == 0 else max((spans[k - 1][1] + a) // 2, a - int(0.2 * SR))
        b2 = min(len(x), b + int(0.2 * SR)) if k == len(spans) - 1 else min((b + spans[k + 1][0]) // 2, b + int(0.2 * SR))
        out.append(x[a2:b2])
    return out


def vad_spans(x, vad_model, o):
    """D-001E 实验：说话检测阈值 vadth（App 0.5）；span=1 时把第一段开头（往前补 1 秒）到最后一段结尾（往后补 tail 秒）
    连同中间被判成静音的部分整块交给识别（模拟“整轮按原始录音重识别”，中间没被说话检测收进来的话也能认出来）。"""
    import sherpa_onnx as so
    cfg = so.VadModelConfig()
    cfg.silero_vad.model = vad_model
    cfg.silero_vad.threshold = float(o.get("vadth", ac.VAD_THRESHOLD))
    cfg.silero_vad.min_silence_duration = ac.VAD_SILENCE
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.window_size = 512
    cfg.silero_vad.max_speech_duration = 25
    cfg.sample_rate = SR
    cfg.num_threads = 1
    v = so.VoiceActivityDetector(cfg, buffer_size_in_seconds=180)
    spans = []
    for i in range(0, len(x) - 511, 512):
        v.accept_waveform(x[i:i + 512])
        while not v.empty():
            spans.append((v.front.start, v.front.start + len(v.front.samples)))
            v.pop()
    v.flush()
    while not v.empty():
        spans.append((v.front.start, v.front.start + len(v.front.samples)))
        v.pop()
    spans = [(a, b) for a, b in spans if b - a > SR // 4]
    if not spans:
        return []
    if o.get("span"):
        a = max(spans[0][0] - ac.PRE_ROLL, 0)
        b = min(spans[-1][1] + int(float(o.get("tail", 0.3)) * SR), len(x))
        return [x[a:b]]
    out, prev = [], 0
    for a, b in spans:
        fr = max(prev, a - ac.PRE_ROLL, 0) if b - a >= ac.PRE_ROLL_MIN else a
        out.append(x[fr:b])
        prev = b
    return out


def split_seg(x, c, vad_model):
    sp = c["opts"].get("split")
    if not sp:
        return [x]
    if sp.startswith("long"):
        return split_long(x, float(sp[4:]))
    if sp.startswith("pause"):
        return split_pauses(x, vad_model, float("0." + sp[6:]))
    raise ValueError(sp)


def concat_items(items, wavs, n, lang, gap=0.4):
    """同一语料里每 n 句连成一条（句间停 gap 秒，短于 App 的 1 秒停顿 → 切成一个长段），模拟连说多句"""
    out, ow = [], {}
    by = collections.defaultdict(list)
    for it in items:
        by[it["corpus"]].append(it)
    sep = "" if lang in ("zh", "ja", "th", "lo") else " "
    z = np.zeros(int(gap * SR), np.float32)
    for cp, lst in by.items():
        for i in range(0, len(lst) - n + 1, n):
            grp = lst[i:i + n]
            iid = grp[0]["id"] + f"+{n}"
            out.append(dict(id=iid, corpus=cp + f"-连说{n}句", text=sep.join(g["text"] for g in grp), style=None,
                            dur=sum(len(wavs[g["id"]]) for g in grp) / SR))
            ow[iid] = np.concatenate([w for g in grp for w in (wavs[g["id"]], z)][:-1])
    return out, ow


def long_dialogs(items, wavs, n, lang, limit, seed=20261215):
    """长对话（12-15 用户：“日常口语为主，可以加些长对话”）：同一段对话（dlg）里按时间顺序连续 n 句拼成一条，
    句间停顿按真实对话的样子取 0.3–1.5 秒（固定种子；短于 App 的 1 秒停顿时会被切成一个长段，长于时分开），
    整条按 App 的收音方式切段识别 → 看长对话里会不会漏句、串句。每个语料最多 limit 条。"""
    import random
    rng = random.Random(seed)
    by = collections.defaultdict(list)
    for it in items:
        if it.get("dlg") and it["id"] in wavs:
            by[(it["corpus"], it["dlg"])].append(it)
    sep = "" if lang in ("zh", "ja", "th", "lo") else " "
    out, ow, per = [], {}, collections.Counter()
    for (cp, dl) in sorted(by, key=str):
        lst = sorted(by[(cp, dl)], key=lambda r: float(r.get("t0") or 0))
        for i in range(0, len(lst) - n + 1, n):
            if limit and per[cp] >= limit:
                break
            grp = lst[i:i + n]
            iid = f"{grp[0]['id']}+长{n}"
            parts = []
            for g in grp:
                parts += [wavs[g["id"]], np.zeros(int(rng.uniform(0.3, 1.5) * SR), np.float32)]
            ow[iid] = np.concatenate(parts[:-1])
            out.append(dict(id=iid, corpus=f"{cp}-长对话{n}句", text=sep.join(g["text"] for g in grp), style="long",
                            dur=len(ow[iid]) / SR, dlg=dl))
            per[cp] += 1
    return out, ow


def post(text, lang, c=None):
    if c and c["kind"] == "app":
        return ac.post(text, lang, c["opts"]["dir"])
    t = re.sub(r"<(hi|ta|te|ur|en|ms|lo|th)>", " ", text or "")
    t = re.sub(r"\s+", " ", t)
    return ac.cleanup(t, lang)


def model_size(d: Path):
    skip = (".md", ".py", ".png", ".jpg", ".txt.bak", ".json", ".gitattributes")
    return sum(p.stat().st_size for p in d.rglob("*") if p.is_file() and not p.name.endswith(skip) and "test_wavs" not in str(p))


# ---------------------------------------------------------------- fetch
def sh(cmd, **kw):
    print("+", cmd, flush=True)
    return subprocess.run(cmd, shell=True, check=True, **kw)


def fetch_k2(name, dst: Path):
    tmp = dst.parent / f".tmp-{dst.name}"
    shutil.rmtree(tmp, ignore_errors=True)
    tmp.mkdir(parents=True)
    sh(f"curl -fsSL --retry 3 '{K2}/{name}.tar.bz2' | tar xj -C '{tmp}'")
    sub = [p for p in tmp.iterdir() if p.is_dir()]
    src = sub[0] if len(sub) == 1 else tmp
    shutil.rmtree(dst, ignore_errors=True)
    shutil.move(str(src), str(dst))
    shutil.rmtree(tmp, ignore_errors=True)
    for t in dst.rglob("test_wavs"):
        shutil.rmtree(t, ignore_errors=True)


def fetch_hf(repo_sub, inc, dst: Path):
    from huggingface_hub import HfApi, hf_hub_download
    parts = repo_sub.split("/")
    repo, sub = "/".join(parts[:2]), "/".join(parts[2:])
    files = HfApi().list_repo_files(repo)
    print(f"  {repo} 共 {len(files)} 个文件；子目录 '{sub}'：", [f for f in files if os.path.dirname(f) == sub][:40], flush=True)
    want = []
    for pat in inc:
        hit = [f for f in files if os.path.dirname(f) == sub and re.search(pat, os.path.basename(f))]
        if not hit and sub:   # 子目录里没有就到根目录找（如 tokens.txt）
            hit = [f for f in files if "/" not in f and re.search(pat, f)]
        if not hit and "/" in pat:   # 规则里带了子目录（如 ^data/tokens\.txt$）就按整条路径找
            hit = [f for f in files if re.search(pat, f)]
        if not hit:
            raise FileNotFoundError(f"{repo}/{sub} 里没有 {pat}")
        want += hit
    want += [f for f in files if "/" not in f and re.match(r"(README\.md|LICENSE.*|NOTICE.*)$", f)]
    dst.mkdir(parents=True, exist_ok=True)
    tmp = dst.parent / f".hf-{dst.name}"
    for f in dict.fromkeys(want):
        p = hf_hub_download(repo, f, local_dir=str(tmp))
        shutil.move(p, str(dst / os.path.basename(f)))
    shutil.rmtree(tmp, ignore_errors=True)


def add_script_bias(d: Path, script):
    """Omnilingual 输出层后加一个偏置：不允许的字符 -1e4（等于禁止输出）"""
    import onnx
    from onnx import helper, numpy_helper
    mp = Path(_f(d, "model*.onnx"))
    toks = [l.rsplit(" ", 1) for l in (d / "tokens.txt").read_text("utf-8").splitlines() if l.strip()]
    m = onnx.load(str(mp))
    vocab = int({p.key: p.value for p in m.metadata_props}.get("vocab_size", len(toks)))
    bias = np.full(vocab, -1e4, dtype=np.float32)

    def ok(sym):
        if sym.startswith("<") and sym.endswith(">"):
            return True
        for ch in sym:
            o = ord(ch)
            if ch.isspace() or o < 0x80 or 0x2000 <= o <= 0x206f:
                continue
            if script == "deva" and (0x0900 <= o <= 0x097f or 0xa8e0 <= o <= 0xa8ff):
                continue
            if unicodedata.category(ch)[0] in "PSN" and not ch.isalpha():
                continue
            return False
        return True

    n = 0
    for sym, i in toks:
        if int(i) < vocab and ok(sym):
            bias[int(i)] = 0.0
            n += 1
    g = m.graph
    out = g.output[0].name
    for node in g.node:
        for j, o in enumerate(node.output):
            if o == out:
                node.output[j] = out + "_raw"
    g.initializer.append(numpy_helper.from_array(bias, "script_bias"))
    g.node.append(helper.make_node("Add", [out + "_raw", "script_bias"], [out], name="script_bias_add"))
    onnx.save(m, str(mp))
    print(f"  {d.name}：允许 {n}/{vocab} 个字符", flush=True)


def cmd_fetch(a):
    models = Path(a.models)
    models.mkdir(parents=True, exist_ok=True)
    log = []
    keys = a.cands.split(",") if a.cands else None
    seen = set()
    for c in cands_for(a.lang, keys, a.group):
        if c["opts"].get("denoise"):
            dfile = models / "_denoise" / DENOISERS[c["opts"]["denoise"]]
            if not dfile.exists():
                dfile.parent.mkdir(parents=True, exist_ok=True)
                try:
                    if c["opts"]["denoise"] == "voxlock":
                        sh(f"curl -fsSL --retry 3 '{VOXLOCK_URL}' | tar xj -C '{dfile.parent}' && "
                           f"mv '{dfile.parent}/sherpa-onnx-voxlock-int8/enroll.onnx' '{dfile.parent}/voxlock_enroll.onnx' && "
                           f"mv '{dfile.parent}/sherpa-onnx-voxlock-int8/chunk_int8.onnx' '{dfile}'")
                    else:
                        sh(f"curl -fsSL --retry 3 -o '{dfile}' '{DENOISE_URL}/{dfile.name}'")
                except Exception as e:  # noqa
                    log.append(dict(cand=c["key"], ok=False, s=0, error=f"降噪模型下载失败：{e}"[:300]))
        k, src = c["opts"].get("dir", c["key"]), c["src"]
        d = models / k
        if k in seen:
            continue
        seen.add(k)
        t0 = time.time()
        if d.exists() and any(d.iterdir()):
            print(f"== {k} 已存在", flush=True)
            continue
        print(f"== 获取 {k}：{src}", flush=True)
        try:
            if src.startswith("e2e:"):   # App 用的、放在本仓库 release speech-e2e 的包（解开就是 <名字>/）
                sh(f"curl -fsSL --retry 3 '{ac.model_url(src[4:])}' | tar xj -C '{models}'")
            elif src.startswith("k2:"):
                name = src[3:]
                base = models / f"_k2_{name}"
                if not base.exists():
                    fetch_k2(name, base)
                shutil.copytree(base, d)
                if c["opts"].get("bias"):
                    add_script_bias(d, c["opts"]["bias"])
            elif src.startswith("moonshine:"):   # 官方库从 download.moonshine.ai 下载量化模型
                import moonshine_voice as mv
                p, _ = mv.get_model_for_language("en", mv.string_to_model_arch(src.split(":", 1)[1]))
                shutil.copytree(p, d)
            elif src.startswith("hf:"):
                fetch_hf(src[3:], c["opts"]["inc"], d)
                if c["opts"].get("ctc_pack") is not None:
                    import ctc_pack
                    ctc_pack.pack(d / "ctc.onnx", d, c["opts"]["ctc_pack"])
                    (d / "ctc.onnx").unlink()
                if c["opts"].get("fix_meta"):   # 第三方 sherpa NeMo 转写器包：没写 is_tdt 时按 RNNT 解，TDT 模型会全乱
                    import hims_asr_nemo_export
                    print("  元数据：", hims_asr_nemo_export.fix_meta(d), flush=True)
            elif src.startswith("gigaam-sherpa:"):   # onnx-asr 版 GigaAM → sherpa 格式（D-001R 俄语，App 用的包）
                _, how, repo = src.split(":", 2)
                tmp = models / f"_raw_{k}"
                fetch_hf(repo, c["opts"]["inc"], tmp)
                sys.path.insert(0, str(HERE.parent / "bench"))
                import gigaam4_to_sherpa
                getattr(gigaam4_to_sherpa, how)(tmp, d)
                shutil.rmtree(tmp, ignore_errors=True)
            elif src.startswith("nemo-rel:"):   # nemo-rel:<release>/<文件名>：本仓库 release 里的 .nemo（Kaggle 微调产物）
                rel, asset = src[len("nemo-rel:"):].split("/", 1)
                tmp = models / f"_nemo_{k}.nemo"
                subprocess.run(["gh", "release", "download", rel, "-p", asset, "-O", str(tmp), "--clobber"], check=True)
                import hims_asr_nemo_export
                hims_asr_nemo_export.convert(str(tmp), d, c["opts"].get("head", "tdt"))
                tmp.unlink(missing_ok=True)
            elif src.startswith("onnxasr-nemo:"):   # onnx-asr 格式的 NeMo CTC 导出（OpenVoiceOS 转存）：补 sherpa 要的元数据、vocab.txt 当 tokens.txt
                import hims_asr_nemo_export
                fetch_hf(src[len("onnxasr-nemo:"):], [r"^model\.int8\.onnx$", r"^vocab\.txt$", r"^config\.json$"], d)
                cfg = json.loads((d / "config.json").read_text("utf-8"))
                (d / "vocab.txt").rename(d / "tokens.txt")
                nv = sum(1 for l in (d / "tokens.txt").read_text("utf-8").splitlines() if l.strip())
                print("  元数据：", hims_asr_nemo_export.add_meta(d / "model.int8.onnx", dict(
                    vocab_size=nv, subsampling_factor=int(cfg.get("subsampling_factor", 4)), normalize_type="per_feature",
                    model_type="EncDecCTCModelBPE", feat_dim=int(cfg.get("features_size", 80)))), flush=True)
            elif src.startswith("nemo-hf:"):
                import hims_asr_nemo_export
                hims_asr_nemo_export.convert(src[len("nemo-hf:"):], d, c["opts"].get("head", "tdt"))
            elif src.startswith("chanpaai-sherpa:"):   # chanpaai 前端拼进图里 → sherpa omnilingual 格式（App 现有引擎可直接读）
                import hims_asr_lao
                tmp = models / f"_raw_{k}"
                fetch_hf(src[len("chanpaai-sherpa:"):], [r"tiny_asr\.int8\.onnx$", r"vocab\.json$"], tmp)
                hims_asr_lao.to_sherpa(tmp, d)
                shutil.rmtree(tmp, ignore_errors=True)
            elif src.startswith("w2v-hf:"):
                import hims_asr_w2v
                hims_asr_w2v.convert(src[len("w2v-hf:"):], d, ops=c["opts"].get("qops", ("MatMul",)))
            elif src.startswith("whisper-hf:"):
                import hims_asr_whisper
                hims_asr_whisper.convert(src[len("whisper-hf:"):], c["opts"]["base"], d)
            log.append(dict(cand=k, ok=True, s=round(time.time() - t0), files=sorted(p.name for p in d.rglob("*") if p.is_file())))
        except Exception as e:  # noqa
            import traceback
            traceback.print_exc()
            shutil.rmtree(d, ignore_errors=True)
            log.append(dict(cand=k, ok=False, s=round(time.time() - t0), error=f"{type(e).__name__}: {e}"[:500]))
        sys.stdout.flush()
    for b in models.glob("_k2_*"):
        shutil.rmtree(b, ignore_errors=True)
    with open(a.log, "a", encoding="utf-8") as fo:
        for r in log:
            fo.write(json.dumps(dict(r, lang=a.lang), ensure_ascii=False) + "\n")
    print(json.dumps(log, ensure_ascii=False, indent=1))


# ---------------------------------------------------------------- bench
def cmd_bench(a):
    import e2e_bench as eb
    lang = a.lang
    models = Path(a.models)
    vad = a.vad or str(next(models.rglob("silero_vad.onnx")))
    items = [x for x in eb.load_items(Path(a.data), lang, 0 if a.long_dlg else a.limit) if x["source"] == "real"]
    if a.long_dlg:
        items = [x for x in items if x.get("dlg")]
    if a.corpora:
        items = [x for x in items if x["corpus"] in a.corpora.split(",")]
    if a.max_items:
        items = items[:a.max_items]
    import acoustics as _ac
    conds = []
    for c in a.conds.split(","):   # matrix = 噪声矩阵（每类噪声 × 每档信噪比，acoustics.matrix_conds）
        conds += _ac.matrix_conds() if c == "matrix" else [c]
    pool = []
    if conds != ["clean"]:   # 外放/嘈杂：同 e2e_bench asr（真实噪声库 NOISE_BANK，人声嘈杂素材固定挑 40 条真人录音）
        import random
        rng = random.Random(7)
        paths = [x["wav_path"] for x in eb.load_items(Path(a.data), lang) if x["source"] == "real"]
        pool = [eb.read_wav(p_) for p_ in rng.sample(paths, min(40, len(paths)))]
    t0 = time.time()
    wavs = {}
    for it in items:
        try:
            wavs[it["id"]] = eb.read_wav(it["wav_path"])
        except Exception as e:  # noqa
            print(f"  读不了 {it['wav_path']}：{e}", flush=True)
    items = [x for x in items if x["id"] in wavs]
    if a.concat > 1:
        items, wavs = concat_items(items, wavs, a.concat, lang)
    if a.long_dlg:
        items, wavs = long_dialogs(items, wavs, a.long_dlg, lang, a.limit)
    cnt = collections.Counter(x["corpus"] for x in items)
    print(f"== {lang}：{len(items)} 句 {dict(cnt)} × 条件 {conds}，读取用时 {time.time() - t0:.0f}s", flush=True)
    done = collections.defaultdict(set)
    if os.path.exists(a.out):
        for l in open(a.out, encoding="utf-8"):
            r = json.loads(l)
            if r.get("type") == "row":
                done[r["cand"]].add((r["id"], r.get("cond", "clean")))
    fo = open(a.out, "a", encoding="utf-8")
    keys = a.cands.split(",") if a.cands else None
    for c in cands_for(lang, keys, a.group):
        d = models / c["opts"].get("dir", c["key"])
        k = c["key"] + (f"@连说{a.concat}句" if a.concat > 1 else "") + (f"@长对话{a.long_dlg}句" if a.long_dlg else "")   # 连说结果另记一个名字，不顶掉单句结果
        todo = [(x, cd) for x in items for cd in conds if (x["id"], cd) not in done[k]]
        if a.budget_min:   # D-027E：有时间预算时打散语料顺序，超时停下也是各语料各条件按比例都有，不会整份语料没测
            import zlib
            todo.sort(key=lambda t: zlib.crc32(f'{t[0]["id"]}|{t[1]}'.encode()))
        if not todo:
            print(f"== {k} 已测完", flush=True)
            continue
        meta = dict(type="meta", cand=k, lang=lang, kind=c["kind"], src=c["src"], note=c["note"], ctrl=c["ctrl"])
        if not d.exists():
            meta["error"] = "模型没有下载/转换成功（看 fetch 日志）"
            fo.write(json.dumps(meta, ensure_ascii=False) + "\n")
            fo.flush()
            print(f"== {k} 跳过：{meta['error']}", flush=True)
            continue
        meta["size_mb"] = round(model_size(d) / 1e6, 1)
        t1 = time.time()
        try:
            rec = Rec(c, d, lang, a.threads)
            rec.decode(np.zeros(SR, dtype=np.float32))
            dn = build_denoiser(models, c["opts"]["denoise"], a.threads) if c["opts"].get("denoise") else None
        except Exception as e:  # noqa
            meta["error"] = f"sherpa-onnx 2.0.4 加载失败：{type(e).__name__}: {e}"[:600]
            fo.write(json.dumps(meta, ensure_ascii=False) + "\n")
            fo.flush()
            print(f"== {k} {meta['error']}", flush=True)
            continue
        meta["load_s"] = round(time.time() - t1, 2)
        fo.write(json.dumps(meta, ensure_ascii=False) + "\n")
        print(f"== {k}（{meta['size_mb']} MB，加载 {meta['load_s']}s）：{len(todo)} 句", flush=True)
        t_start, asr_s, audio_s, n = time.time(), 0.0, 0.0, 0
        import acoustics
        dn_s = 0.0
        for i, (it, cond) in enumerate(todo):
            if a.budget_min and time.time() - t_start > a.budget_min * 60:
                print(f"  {k} 超过时间预算 {a.budget_min} 分钟，停在 {i}/{len(todo)}", flush=True)
                fo.write(json.dumps(dict(type="meta", cand=k, lang=lang, truncated=i), ensure_ascii=False) + "\n")
                break
            x, nmeta = acoustics.apply_meta(wavs[it["id"]], cond, it["id"], pool)
            snr_est = ac.estimate_snr(x)   # D-007L：按环境噪声选识别模型的实验用（App 能算的粗估）
            if dn is not None:   # 降噪算进识别耗时（App 里也是每段多这一步）
                t2 = time.time()
                y = denoise(dn, x)
                m = c["opts"].get("mix")
                if m is not None:   # 降噪后的声音和原声按比例混合（Conf-OA 思路：只用降噪声会把语音也削掉）
                    n = min(len(y), len(x))
                    y = (m * y[:n] + (1 - m) * x[:n]).astype(np.float32)
                x = y
                dn_s += time.time() - t2
            # D-001E：novad=1 不用说话检测、整条录音直接识别（量 App 切段丢了多少字：差值 = 说话检测/切段造成的损失）
            if c["opts"].get("novad"):
                ss = [x]
            elif c["opts"].get("span") or c["opts"].get("vadth"):
                ss = vad_spans(x, vad, c["opts"])
            else:
                ss = ac.vad_segments(x, vad)
            if c["opts"].get("gate"):   # D-008L：按音量切掉段首尾/整段的旁人说话
                ss = ac.loudness_gate(ss)
            texts, dt, lps, lpn = [], 0.0, 0.0, 0
            redo, redo_s = 0, 0.0
            for s0 in ss:
                t2 = time.time()
                for s in split_seg(s0, c, vad):
                    try:
                        rec.last_lp = (0.0, 0)
                        r0, rs0 = rec.redo, rec.redo_s
                        txt = rec.decode(s)
                        redo += rec.redo - r0
                        redo_s += rec.redo_s - rs0
                        lps += rec.last_lp[0]
                        lpn += rec.last_lp[1]
                    except Exception as e:  # noqa
                        txt = ""
                        print(f"  {it['id']} 识别出错：{e}", flush=True)
                    texts.append(post(txt, lang, c))
                dt += time.time() - t2
            hyp = ac.join_recognized(texts, lang) if texts else ""
            seg_s = sum(len(s) for s in ss) / SR
            asr_s += dt
            audio_s += seg_s
            if dn is not None:
                dt += dn_s
                asr_s += dn_s
                dn_s = 0.0
            n += 1
            fo.write(json.dumps(dict(type="row", cand=k, lang=lang, id=it["id"], corpus=it["corpus"], style=it.get("style"),
                                    env=it.get("env"),
                                     text=it["text"], zh=it.get("zh") or "", en=it.get("en") or "", hyp=hyp, nseg=len(ss), cond=cond, **nmeta, snr_est=snr_est, audio_s=round(seg_s, 3), asr_s=round(dt, 4),
                                     lp=round(lps, 3), lpn=lpn, redo=redo, redo_s=round(redo_s, 4),
                                     dur=it.get("dur"), accent=it.get("accent")), ensure_ascii=False) + "\n")
            if (i + 1) % 100 == 0:
                fo.flush()
                print(f"  [{i + 1}/{len(todo)}] 实时率 {asr_s / max(audio_s, 1e-9):.3f}，用时 {time.time() - t_start:.0f}s", flush=True)
        fo.flush()
        print(f"== {k} 完成 {n} 句，实时率 {asr_s / max(audio_s, 1e-9):.3f}，用时 {time.time() - t_start:.0f}s", flush=True)
        del rec
    fo.close()


# ---------------------------------------------------------------- report
# 12-17 用户：“别忘了软件主要是日常交流（包括成人场景，内容，话题等）所用”→ 选型主看“日常口语”这一栏：
# 两人对聊、自由说话、电话、聚会、成人话题；会议、财报电话会、新闻/朗读、广播类只作补充，不左右选型。
DAILY_STYLES = {"conversational", "spontaneous", "noisy", "phone", "adult"}
NOT_DAILY = {"earnings22", "ami_ihm", "ami_sdm", "wenetspeech_meeting", "peoples_speech"}
DAILY_EXTRA = {"edacc", "edacc_val"}   # 风格标成“口音”但内容是两人日常对聊


def is_daily(r):
    return r.get("corpus") in DAILY_EXTRA or (r.get("style") in DAILY_STYLES and r.get("corpus") not in NOT_DAILY)


# D-001T（12-27）：泰语“日常口语”一栏以前 = 会议录音（含 10 米远麦）+ 一份只有一个说话人、带方言口音的对话的平均，
# 视频日常口语（tvspeech）反而没算进去，数字被量尺拉高。这里按语言给出分栏：main=True 的几栏平均 = “新日常栏”，
# 其余单列（用例一条不减，只是不混进同一个平均）。行里要有 env（麦克风，bench 12-27 起写入）。
_NEAR = {"con123", "jbl", "lav123"}
DAILY_VIEW = {
    "th": [("视频日常口语", True, lambda r: r["corpus"] == "tvspeech"),
           ("会议近麦", True, lambda r: r["corpus"] in ("lotusdis", "lotusdis_val") and r.get("env") in _NEAR),
           ("会议 10 米远麦", False, lambda r: r["corpus"] in ("lotusdis", "lotusdis_val") and r.get("env") == "bt10m"),
           ("单人方言口音对话", False, lambda r: r["corpus"] == "nexdata_th"),
           ("朗读", False, lambda r: r["corpus"] in ("commonvoice", "fleurs", "gowajee"))],
}


def daily_view(rows, lang):
    """{栏名: (错误率%, 句数)}，外加 "_main" = main 栏的平均；没有分栏定义或没有行时返回 {}"""
    out, main = {}, []
    for name, is_main, pred in DAILY_VIEW.get(lang, []):
        rs = [r for r in rows if pred(r)]
        if not rs:
            continue
        b = score_rows(rs, lang)["_all"]
        v = pct(b["w_err"], b["w_ref"])
        out[name] = (round(v, 2), b["n"])
        if is_main:
            main.append(v)
    if main:
        out["_main"] = (round(sum(main) / len(main), 2), 0)
    return out


def score_rows(rows, lang):
    E = collections.Counter()
    by = collections.defaultdict(collections.Counter)
    for r in rows:
        ref, hyp = norm_text(r["text"], lang), norm_text(r["hyp"], lang)
        rw, hw = ref.split(), hyp.split()
        if lang in CHAR_LANGS:   # 中日韩泰老挝：“WER”一栏也按字算（同 e2e_bench）
            rw, hw = list(ref.replace(" ", "")), list(hyp.replace(" ", ""))
        rc, hc = list(ref.replace(" ", "")), list(hyp.replace(" ", ""))
        d, i, s = ops(rw, hw)
        cd, ci, cs = ops(rc, hc)
        ws = wrong_script(r["hyp"]) if lang == "hi" else ""
        if lang in ("ms", "en") or lang in NEW7 or lang in WAVE1:
            rr, hh = ((relax_ms(rw), relax_ms(hw)) if lang == "ms" else relax_en_pair(r["text"], r["hyp"]) if lang == "en"
                      else (relax_new7(rw, lang), relax_new7(hw, lang)))
            xd, xi, xs = ops(rr, hh)
            rx_ref, rx_err = len(rr), xd + xi + xs
        else:
            rx_ref = rx_err = 0
        for key in ("_all", r["corpus"]):
            b = by[key]
            b["n"] += 1
            b["w_ref"] += len(rw)
            b["w_err"] += d + i + s
            b["w_del"] += d
            b["w_ins"] += i
            b["c_ref"] += len(rc)
            b["c_err"] += cd + ci + cs
            b["empty"] += not hyp
            b["x_ref"] += rx_ref
            b["x_err"] += rx_err
            b["audio_s"] += r["audio_s"]
            b["asr_s"] += r["asr_s"]
            if ws:
                b["ws:" + ws] += 1
                b["ws"] += 1
        r["_wer"] = (d + i + s) / max(len(rw), 1)
    return by


def pct(a, b):
    return 100.0 * a / b if b else float("nan")


def cmd_report(a):
    """输入按时间先后排：同一语言+候选只用最后出现它的那个文件里的结果（重跑的候选整组替换）"""
    import text_fix
    recs = []
    for fi, f in enumerate(a.inputs):
        for l in open(f, encoding="utf-8"):
            if l.strip():
                r = json.loads(l)
                if "cand" in r and "lang" in r:
                    if r.get("type") == "row":   # E5：旧结果也按修正表换参考文字重算，修不了的跳过
                        r = text_fix.fix_row(r)
                        if r is None:
                            continue
                    recs.append((fi, r))
    # 只看识别结果（row/meta）决定用哪个文件；下载日志（fetch-*.jsonl）总排在后面，以前把识别结果整组顶掉了（报告全是“没有结果”）
    latest = {}
    for fi, r in recs:
        if r.get("type") in ("row", "meta"):
            latest[(r["lang"], r["cand"])] = fi
    rows, metas, fetch, kept = [], {}, {}, []
    for fi, r in recs:
        if r.get("type") in ("row", "meta") and latest[(r["lang"], r["cand"])] != fi:
            continue
        kept.append(r)
        if r.get("type") == "row":
            rows.append(r)
        elif r.get("type") == "meta":
            metas.setdefault((r["lang"], r["cand"]), {}).update(r)
        elif "ok" in r:
            fetch[(r["lang"], r["cand"])] = r
    if a.merged_out:
        with open(a.merged_out, "w", encoding="utf-8") as fo:
            for r in kept:
                fo.write(json.dumps({k: v for k, v in r.items() if not k.startswith("_")}, ensure_ascii=False) + "\n")
    uniq = {}
    for r in rows:
        uniq[(r["lang"], r["cand"], r["id"], r.get("cond", "clean"))] = r
    all_rows = list(uniq.values())
    rows = [r for r in all_rows if r.get("cond", "clean") == "clean"]   # 主表只看干净录音；三种条件另列一表
    summary = {}
    md = ["# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）", "",
          f"数据：release speech-e2e 的 real-{{lang}} 真人录音，每个语料最多 {a.limit} 句（固定种子），干净录音（另测外放/嘈杂时单列一表），"
          "Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。",
          "指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。"
          "实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。", ""]
    for lang in LANG_ZH:
        lrows = [r for r in rows if r["lang"] == lang]
        cands = [k for (lg, k) in metas if lg == lang] + [k for (lg, k) in fetch if lg == lang]
        cands = list(dict.fromkeys(cands))
        if not cands:
            continue
        corpora = sorted({r["corpus"] for r in lrows}, key=lambda x: (x != "fleurs", x))
        res = {}
        for k in cands:
            rs = [r for r in lrows if r["cand"] == k]
            res[k] = score_rows(rs, lang) if rs else {}
        # 只按所有候选都测完的句子算（被时间预算截断的候选单独标出）
        md += [f"## {LANG_ZH[lang]}（{lang}）", ""]
        head = "| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | " + " | ".join(corpora) + " | 实时率 | 大小 MB | 句数 |"
        md += [head, "|" + "---|" * (head.count("|") - 1)]
        order = sorted(cands, key=lambda k: pct(res[k]["_all"]["w_err"], res[k]["_all"]["w_ref"]) if res[k] else 1e9)
        summary[lang] = {}
        for k in order:
            m = metas.get((lang, k), {})
            c = C.get(k, {})
            name = f"**{k}**" if c.get("ctrl") else k
            if not res[k]:
                err = m.get("error") or fetch.get((lang, k), {}).get("error") or "没有结果"
                md.append(f"| {name} | 失败：{err[:160]} |" + " |" * (len(corpora) + 4))
                summary[lang][k] = dict(error=err)
                continue
            b = res[k]["_all"]
            wer, cer = pct(b["w_err"], b["w_ref"]), pct(b["c_err"], b["c_ref"])
            per = {cp: (pct(res[k][cp]["w_err"], res[k][cp]["w_ref"]), pct(res[k][cp]["c_err"], res[k][cp]["c_ref"]))
                   for cp in corpora if cp in res[k]}
            macro = sum(v[0] for v in per.values()) / max(len(per), 1)
            dcp = sorted({r["corpus"] for r in lrows if r["cand"] == k and is_daily(r)} & set(per))
            rel = lang in ("ms", "en")
            dval = [pct(res[k][cp]["x_err"], res[k][cp]["x_ref"]) if rel else per[cp][0] for cp in dcp]
            daily = sum(dval) / len(dval) if dval else None
            rtf = b["asr_s"] / max(b["audio_s"], 1e-9)
            cells = [f"{per[cp][0]:.1f}（{per[cp][1]:.1f}）" if cp in per else "—" for cp in corpora]
            trunc = f"（截断 {m['truncated']}）" if m.get("truncated") is not None else ""
            md.append(f"| {name} | {'—' if daily is None else f'{daily:.1f}'} | {wer:.1f}（{cer:.1f}） | {macro:.1f} | " + " | ".join(cells) +
                      f" | {rtf:.3f} | {m.get('size_mb', '—')} | {b['n']}{trunc} |")
            summary[lang][k] = dict(daily=None if daily is None else round(daily, 2), daily_corpora=dcp,
                                    wer=round(wer, 2), cer=round(cer, 2), macro_wer=round(macro, 2), rtf=round(rtf, 4),
                                    size_mb=m.get("size_mb"), load_s=m.get("load_s"), n=b["n"],
                                    per_corpus={cp: dict(wer=round(v[0], 2), cer=round(v[1], 2)) for cp, v in per.items()},
                                    relaxed_wer=round(pct(b["x_err"], b["x_ref"]), 2) if lang in ("ms", "en") else None,
                                    relaxed_per_corpus={cp: round(pct(res[k][cp]["x_err"], res[k][cp]["x_ref"]), 2)
                                                        for cp in per} if lang in ("ms", "en") else None,
                                    empty=b["empty"], del_rate=round(pct(b["w_del"], b["w_ref"]), 2),
                                    ins_rate=round(pct(b["w_ins"], b["w_ref"]), 2),
                                    wrong_script=b["ws"], wrong_script_detail={kk[3:]: v for kk, v in b.items() if kk.startswith("ws:")})
        md += ["", "每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。"
               "“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），"
               "**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。", ""]
        crow = [r for r in all_rows if r["lang"] == lang]
        # G7（12-27）：小声两栏 quiet6 / quiet12 跑了就一起列（小米普通话这类对音量敏感的模型选型时要看）
        conds = [cd for cd in ("clean", "phone", "noisy", "quiet6", "quiet12") if any(r.get("cond", "clean") == cd for r in crow)]
        if len(conds) > 1:
            snrs = sorted({r["snr"] for r in crow if r.get("cond") == "noisy" and r.get("snr") is not None}, reverse=True)
            md += ["### 各种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换；"
                   "quiet6 / quiet12 = 人声压低 6 / 12 dB、话筒本底噪声不变，不放大）", "",
                   "| 候选 | " + " | ".join(conds) + " | " + " | ".join(f"noisy {x} dB" for x in snrs) + " | 实时率（含降噪） |",
                   "|" + "---|" * (len(conds) + len(snrs) + 2)]
            summary.setdefault(lang + "_conds", {})
            for k in order:
                rs = [r for r in crow if r["cand"] == k]
                if not rs:
                    continue
                cells, out = [], {}
                for cd in conds:
                    b = score_rows([r for r in rs if r.get("cond", "clean") == cd], lang)["_all"]
                    v = pct(b["w_err"], b["w_ref"])
                    cells.append(f"{v:.1f}（{b['n']}）")
                    out[cd] = round(v, 2)
                for x in snrs:
                    sel = [r for r in rs if r.get("cond") == "noisy" and r.get("snr") == x]
                    b = score_rows(sel, lang)["_all"] if sel else None
                    v = pct(b["w_err"], b["w_ref"]) if b else float("nan")
                    cells.append(f"{v:.1f}")
                    out[f"noisy_{x}"] = round(v, 2)
                ball = score_rows(rs, lang)["_all"]
                rtf = ball["asr_s"] / max(ball["audio_s"], 1e-9)
                name = f"**{k}**" if C.get(k, {}).get("ctrl") else k
                md.append(f"| {name} | " + " | ".join(cells) + f" | {rtf:.3f} |")
                summary[lang + "_conds"][k] = dict(out, rtf=round(rtf, 4))
            md.append("")
        if lang in DAILY_VIEW:
            names = [n for n, _, _ in DAILY_VIEW[lang]]
            mains = "、".join(n for n, m, _ in DAILY_VIEW[lang] if m)
            vc = [cd for cd in ("clean", "phone", "noisy") if any(r.get("cond", "clean") == cd for r in crow)]
            md += [f"### 日常口语分栏（新日常栏 = {mains} 的平均；其余单列，不混进平均）", "",
                   "| 候选 | 条件 | 新日常栏 | " + " | ".join(names) + " |", "|" + "---|" * (len(names) + 3)]
            summary.setdefault(lang + "_daily_view", {})
            for k in order:
                for cd in vc:
                    dv = daily_view([r for r in crow if r["cand"] == k and r.get("cond", "clean") == cd], lang)
                    if not dv:
                        continue
                    name = f"**{k}**" if C.get(k, {}).get("ctrl") else k
                    md.append(f"| {name} | {cd} | " + (f"{dv['_main'][0]:.1f}" if "_main" in dv else "—") + " | " +
                              " | ".join(f"{dv[n][0]:.1f}（{dv[n][1]}）" if n in dv else "—" for n in names) + " |")
                    summary[lang + "_daily_view"].setdefault(k, {})[cd] = {n: v[0] for n, v in dv.items()}
            md += ["", "每格：字错误率 %（句数）。会议 10 米远麦、单人方言口音对话照测照留，只是不再和日常口语算在一个平均里。", ""]
        # 细项
        md += ["| 候选 | 删字率 | 插字率 | 空结果 | " + ("错文字" if lang == "hi" else "宽松 WER（总 / 各语料）") +
               " | 加载 s | 说明 |", "|---|---|---|---|---|---|---|"]
        for k in order:
            s = summary[lang][k]
            if "error" in s:
                continue
            wsd = "、".join(f"{kk} {v}" for kk, v in s["wrong_script_detail"].items()) or "0"
            if lang == "ms":
                wsd = f"{s['relaxed_wer']:.1f}（" + "、".join(f"{cp} {v:.1f}" for cp, v in s["relaxed_per_corpus"].items()) + "）"
            md.append(f"| {k} | {s['del_rate']:.1f}% | {s['ins_rate']:.1f}% | {s['empty']} | {wsd} | "
                      f"{s['load_s']} | {C.get(k, {}).get('note', '')} |")
        if lang == "ms":
            md += ["", "宽松 WER：两边都去语气词（ah/eh/em…）、把口语缩写统一成标准写法（tu→itu、tak→tidak、je→sahaja…）后再算，只作参考。"]
        md.append("")
        # 示例：每个语料 2 句，最好的两个候选 + 对照
        ok = [k for k in order if "error" not in summary[lang][k]]
        show = list(dict.fromkeys(ok[:2] + [k for k in ok if C.get(k, {}).get("ctrl")]))
        md += ["<details><summary>示例（每个语料前 2 句）</summary>", ""]
        by_id = {(r["cand"], r["id"]): r for r in lrows}
        for cp in corpora:
            ids = sorted({r["id"] for r in lrows if r["corpus"] == cp})[:2]
            for i in ids:
                ref = next(r["text"] for r in lrows if r["id"] == i)
                md.append(f"- **{cp}** 参考：{ref}")
                for k in show:
                    r = by_id.get((k, i))
                    if r:
                        md.append(f"  - {k}（{100 * r.get('_wer', 0):.0f}%）：{r['hyp']}")
        md += ["", "</details>", ""]
    Path(a.out_md).write_text("\n".join(md) + "\n", encoding="utf-8")
    Path(a.out_json).write_text(json.dumps(summary, ensure_ascii=False, indent=1), encoding="utf-8")
    print("\n".join(md))


# ---------------------------------------------------------------- plan / pack
def cmd_plan(a):
    """输出 matrix（json）；--defaults 时输出 push 默认参数（shell 变量格式）"""
    if a.defaults:
        for k, v in PUSH_DEFAULTS.items():
            print(f"{k}={v}")
        return
    keys = a.cands.split(",") if a.cands else None
    inc = []
    for lang in a.langs.split():
        # 一个候选一个作业（以前同组候选串行，Whisper 在 CPU 上慢，一个作业跑 4 小时以上像卡死）
        inc += [{"lang": lang, "group": c["key"]} for c in cands_for(lang, keys)]
    print(json.dumps({"include": inc}))


def cmd_pack(a):
    models = Path(a.models)
    for k in [x for x in a.cands.split(",") if x]:
        if k in C:
            k = C[k]["opts"].get("dir", k)
        d = models / k
        if not d.exists():
            print(f"没有 {d}，跳过")
            continue
        out = Path(a.out_dir) / f"asr-{k}.tar.bz2"
        sh(f"tar cjf '{out}' -C '{models}' '{k}'")
        print(f"打包 {out} {out.stat().st_size / 1e6:.0f} MB")


def main():
    p = argparse.ArgumentParser()
    sp = p.add_subparsers(dest="cmd", required=True)
    q = sp.add_parser("plan")
    q.add_argument("--langs", default="hi ms")
    q.add_argument("--cands", default="")
    q.add_argument("--defaults", action="store_true")
    q = sp.add_parser("fetch")
    q.add_argument("--lang", required=True)
    q.add_argument("--group", default="")
    q.add_argument("--cands", default="")
    q.add_argument("--models", default="models")
    q.add_argument("--log", default="fetch-log.jsonl")
    q = sp.add_parser("bench")
    q.add_argument("--lang", required=True)
    q.add_argument("--group", default="")
    q.add_argument("--cands", default="")
    q.add_argument("--data", default="data")
    q.add_argument("--models", default="models")
    q.add_argument("--vad", default="")
    q.add_argument("--limit", type=int, default=100)
    q.add_argument("--corpora", default="")
    q.add_argument("--max-items", type=int, default=0)
    q.add_argument("--threads", type=int, default=4)
    q.add_argument("--budget-min", type=float, default=0)
    q.add_argument("--concat", type=int, default=0, help="每 N 句连成一条（模拟连说多句、长段）")
    q.add_argument("--long-dlg", type=int, default=0, help="长对话：同一段对话按时间顺序连续 N 句拼成一条（需要 manifest 带 dlg/t0）")
    q.add_argument("--conds", default="clean", help="clean,phone,noisy（非 clean 要设 NOISE_BANK）")
    q.add_argument("--out", required=True)
    q = sp.add_parser("report")
    q.add_argument("--out-md", default="hims-asr-report.md")
    q.add_argument("--out-json", default="hims-asr-summary.json")
    q.add_argument("--limit", type=int, default=100)
    q.add_argument("--merged-out", default="")
    q.add_argument("inputs", nargs="+")
    q = sp.add_parser("pack")
    q.add_argument("--models", default="models")
    q.add_argument("--cands", required=True)
    q.add_argument("--out-dir", default=".")
    a = p.parse_args()
    {"plan": cmd_plan, "fetch": cmd_fetch, "bench": cmd_bench, "report": cmd_report, "pack": cmd_pack}[a.cmd](a)


if __name__ == "__main__":
    main()
