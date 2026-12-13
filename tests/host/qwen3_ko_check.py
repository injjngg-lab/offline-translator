"""确认 App 用的 sherpa-onnx 1.13.7 能加载 Qwen3-ASR（高质量档韩语识别），并和 SenseVoice 对比韩语错误率/耗时。
1.13.7 的 Qwen3-ASR 配置没有语言参数（模型自动判断语种）。
用法：python3 qwen3_ko_check.py 模型目录 [报告.md]
"""
import re
import sys
import time
import unicodedata
from pathlib import Path

import numpy as np
import sherpa_onnx

ROOT = Path(sys.argv[1])
REPORT = Path(sys.argv[2]) if len(sys.argv) > 2 else None
THREADS = 2


def find(pattern):
    hits = sorted(ROOT.rglob(pattern), key=lambda p: len(str(p)))
    if not hits:
        raise FileNotFoundError(pattern)
    return hits[0]


def find_onnx(dir_glob, prefix):
    d = next(p for p in ROOT.rglob(dir_glob) if p.is_dir())
    int8 = sorted(d.rglob(f"{prefix}*.int8.onnx"))
    plain = sorted(d.rglob(f"{prefix}*.onnx"))
    return str((int8 or plain)[0])


def resample(x, sr, target=16000):
    if sr == target:
        return x.astype(np.float32)
    n = int(len(x) * target / sr)
    return np.interp(np.linspace(0, len(x) - 1, n), np.arange(len(x)), x).astype(np.float32)


def norm(s):
    s = unicodedata.normalize("NFKC", s).lower()
    return "".join(ch for ch in s if unicodedata.category(ch)[0] in "LN")


def cer(ref, hyp):
    r, h = norm(ref), norm(hyp)
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)] / max(1, len(r))


sense = sherpa_onnx.OfflineRecognizer.from_sense_voice(
    model=find_onnx("sherpa-onnx-sense-voice*", "model"), tokens=str(find("sherpa-onnx-sense-voice*/tokens.txt")),
    language="auto", use_itn=True, num_threads=THREADS)
qdir = next(p for p in ROOT.rglob("sherpa-onnx-qwen3-asr*") if p.is_dir())
print("Qwen3-ASR 目录文件：", sorted(str(p.relative_to(qdir)) for p in qdir.rglob("*") if p.is_file())[:40])
t = time.time()
qwen = sherpa_onnx.OfflineRecognizer.from_qwen3_asr(
    conv_frontend=str(find("sherpa-onnx-qwen3-asr*/conv_frontend.onnx")),
    encoder=find_onnx("sherpa-onnx-qwen3-asr*", "encoder"),
    decoder=find_onnx("sherpa-onnx-qwen3-asr*", "decoder"),
    tokenizer=str(find("sherpa-onnx-qwen3-asr*/tokenizer")),
    num_threads=THREADS)
qload = time.time() - t
sdir = "sherpa-onnx-supertonic-3*"
tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(
    model=sherpa_onnx.OfflineTtsModelConfig(
        supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
            duration_predictor=find_onnx(sdir, "duration_predictor"), text_encoder=find_onnx(sdir, "text_encoder"),
            vector_estimator=find_onnx(sdir, "vector_estimator"), vocoder=find_onnx(sdir, "vocoder"),
            tts_json=str(find(sdir + "/tts.json")), unicode_indexer=str(find(sdir + "/unicode_indexer.bin")),
            voice_style=str(find(sdir + "/voice.bin"))),
        num_threads=THREADS)))


def rec(r, x):
    t = time.time()
    s = r.create_stream()
    s.accept_waveform(16000, x)
    r.decode_stream(s)
    return re.sub(r"<\|[^|]*\|>", "", s.result.text).strip(), time.time() - t


SENTS = ["실례합니다, 가장 가까운 지하철역이 어디예요?", "이거 얼마예요? 좀 깎아 주실 수 있어요?", "내일 아침에 공항에 가야 해요.",
         "오늘 저녁에 같이 밥 먹을래요?", "이 근처에 좀 더 싼 호텔이 있나요?"]
rows = []
for text in SENTS:
    cfg = sherpa_onnx.GenerationConfig()
    cfg.extra["lang"] = "ko"
    cfg.extra["seed"] = "20260101"
    a = tts.generate(text, cfg)
    x = resample(np.array(a.samples, dtype=np.float32), a.sample_rate)
    for name, r in (("SenseVoice", sense), ("Qwen3-ASR", qwen)):
        hyp, dt = rec(r, x)
        rows.append((name, text, hyp, cer(text, hyp), dt))
md = [f"## Qwen3-ASR 韩语检查（sherpa-onnx {getattr(sherpa_onnx, '__version__', '?')}，加载 {qload:.1f}s）", "",
      "| 模型 | 原文 | 识别 | 错误率 | 秒 |", "|---|---|---|---|---|"]
md += [f"| {n} | {t} | {h} | {c:.3f} | {d:.2f} |" for n, t, h, c, d in rows]
for n in ("SenseVoice", "Qwen3-ASR"):
    rs = [r for r in rows if r[0] == n]
    md.append(f"\n**{n}** 平均错误率 {sum(r[3] for r in rs) / len(rs):.3f}，平均每句 {sum(r[4] for r in rs) / len(rs):.2f} 秒")
out = "\n".join(md)
print(out)
if REPORT:
    REPORT.write_text(out, encoding="utf-8")
