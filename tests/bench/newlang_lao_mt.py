"""老挝语识别按"翻译出来对不对"比较：识别老挝语 FLEURS 录音 → Hy-MT3 翻成中文/英文 → COMET（参考译文是 FLEURS 同一句的中/英文）。

老挝语识别模型普遍把一部分字写成泰文、或出 <unk>，单看字错误率不公平：翻译模型能读懂泰文，写成泰文未必影响翻译。
每个识别模型比较三种送去翻译的文字：原样、去掉 <unk>、泰文换写成老挝文（th2lo.py）。另有"参考原文"作为上限。
用法：python3 newlang_lao_mt.py 数据目录 模型目录 mt_cli 模型.gguf 报告.md
"""
import io
import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path

import numpy as np
import pyarrow.parquet as pq
import sherpa_onnx
import soundfile as sf

sys.path.insert(0, str(Path(__file__).resolve().parent))
from th2lo import th2lo  # noqa: E402

DATA, MODELS = Path(sys.argv[1]), Path(sys.argv[2])
CLI, GGUF, REPORT = sys.argv[3], sys.argv[4], Path(sys.argv[5])
N = int(os.environ.get("N", "20"))
T = os.cpu_count() or 4


def rows(cfg, audio):
    cols = ["id", "raw_transcription"] + (["audio"] if audio else [])
    out = {}
    for r in pq.read_table(DATA / f"{cfg}.parquet", columns=cols).to_pylist():
        out.setdefault(r["id"], r)
    return out


lo, zh, en = rows("lo_la", True), rows("cmn_hans_cn", False), rows("en_us", False)
ids = [i for i in lo if i in zh and i in en][:N]
print("句数", len(ids), flush=True)


def wav(r):
    w, sr = sf.read(io.BytesIO(r["audio"]["bytes"]), dtype="float32")
    w = w.mean(axis=1) if w.ndim > 1 else w
    if sr != 16000:
        w = np.interp(np.linspace(0, len(w) - 1, int(len(w) * 16000 / sr)), np.arange(len(w)), w).astype(np.float32)
    return w


def pkg(glob):
    return sorted((p for p in MODELS.glob(glob) if p.is_dir()), key=lambda p: len(p.name))[0]


def f(d, pattern):
    return str(sorted(d.rglob(pattern), key=lambda p: (".int8." not in p.name, len(str(p))))[0])


SYSTEMS = {
    "Dolphin small": lambda: sherpa_onnx.OfflineRecognizer.from_dolphin_ctc(
        model=f(pkg("sherpa-onnx-dolphin-small*"), "model*.onnx"), tokens=f(pkg("sherpa-onnx-dolphin-small*"), "tokens.txt"), num_threads=T),
    "Dolphin base": lambda: sherpa_onnx.OfflineRecognizer.from_dolphin_ctc(
        model=f(pkg("sherpa-onnx-dolphin-base*"), "model*.onnx"), tokens=f(pkg("sherpa-onnx-dolphin-base*"), "tokens.txt"), num_threads=T),
    "Omnilingual 1B": lambda: sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(
        model=f(pkg("sherpa-onnx-omnilingual-asr-1600-languages-1B*"), "model*.onnx"),
        tokens=f(pkg("sherpa-onnx-omnilingual-asr-1600-languages-1B*"), "tokens.txt"), num_threads=T),
    "Omnilingual 300M": lambda: sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(
        model=f(pkg("sherpa-onnx-omnilingual-asr-1600-languages-300M*"), "model*.onnx"),
        tokens=f(pkg("sherpa-onnx-omnilingual-asr-1600-languages-300M*"), "tokens.txt"), num_threads=T),
    "泰语 Zipformer（现有泰语模型）": lambda: sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=f(pkg("sherpa-onnx-zipformer-thai*"), "encoder*.onnx"), decoder=f(pkg("sherpa-onnx-zipformer-thai*"), "decoder*.onnx"),
        joiner=f(pkg("sherpa-onnx-zipformer-thai*"), "joiner*.onnx"), tokens=f(pkg("sherpa-onnx-zipformer-thai*"), "tokens.txt"),
        num_threads=T, model_type="transducer"),
    "Whisper small（lo）": lambda: sherpa_onnx.OfflineRecognizer.from_whisper(
        encoder=f(pkg("sherpa-onnx-whisper-small"), "*encoder*.onnx"), decoder=f(pkg("sherpa-onnx-whisper-small"), "*decoder*.onnx"),
        tokens=f(pkg("sherpa-onnx-whisper-small"), "*tokens.txt"), language="lo", task="transcribe", num_threads=T),
}


def nounk(s):
    return re.sub(r"\s+", " ", s.replace("<unk>", "")).strip()


def variants(h):
    return {"原样": h.strip(), "去<unk>": nounk(h), "去<unk>+泰文换写": th2lo(nounk(h))}


hyps = {("参考原文", "原样"): [lo[i]["raw_transcription"] for i in ids]}
asr_time = {}
waves = [wav(lo[i]) for i in ids]
for name, make in SYSTEMS.items():
    try:
        rec = make()
    except Exception as e:  # noqa: BLE001
        print(name, "加载失败", e, flush=True)
        continue
    outs = []
    t0 = time.time()
    for w in waves:
        s = rec.create_stream()
        s.accept_waveform(16000, w)
        rec.decode_stream(s)
        outs.append(re.sub(r"<\|[^|]*\|>", "", s.result.text))
    asr_time[name] = (time.time() - t0) / len(waves)
    for vname in ("原样", "去<unk>", "去<unk>+泰文换写"):
        vs = [variants(h)[vname] for h in outs]
        if vname != "原样" and vs == hyps.get((name, "原样")):
            continue
        hyps[(name, vname)] = vs
    del rec
    print(name, "完成", flush=True)


def prompt(text, tgt):
    if tgt == "zh":
        return f"将以下文本翻译为中文，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    return f"Translate the following segment into English, without additional explanation.\n\n{text}"


keys = list(hyps)
jobs = [(k, tgt, j) for k in keys for tgt in ("zh", "en") for j in range(len(ids))]
lines = [prompt(hyps[k][j], tgt).replace("\n", "\\n") for k, tgt, j in jobs]
proc = subprocess.run([CLI, GGUF, str(T)], input="\n".join(lines) + "\n", capture_output=True, text=True,
                      encoding="utf-8", errors="replace", timeout=5 * 3600)
outs = [json.loads(l) for l in proc.stdout.splitlines() if l.startswith("{")][1:]
mt = [o["out"].strip() for o in outs]

from comet import download_model, load_from_checkpoint  # noqa: E402
cm = load_from_checkpoint(download_model("Unbabel/wmt22-comet-da"))
refs = {"zh": [zh[i]["raw_transcription"] for i in ids], "en": [en[i]["raw_transcription"] for i in ids]}
src = [lo[i]["raw_transcription"] for i in ids]
d = [{"src": src[j], "mt": m, "ref": refs[tgt][j]} for (k, tgt, j), m in zip(jobs, mt)]
sc = cm.predict(d, batch_size=32, gpus=0, progress_bar=False).scores
agg = {}
for (k, tgt, j), s in zip(jobs, sc):
    agg.setdefault((k, tgt), []).append(s)

L = [f"# 老挝语识别 → 翻译 COMET（FLEURS 老挝语 {len(ids)} 句，Hy-MT3-1.8B，CI {T} 线程）", "",
     "COMET 越高越好；“参考原文”= 把正确的老挝语原文送去翻译（上限）。识别耗时为每句平均。", "",
     "| 识别模型 | 送去翻译的文字 | 老→中 COMET | 老→英 COMET | 识别每句耗时 |", "|---|---|---|---|---|"]
for k in keys:
    zc = sum(agg[(k, "zh")]) / len(agg[(k, "zh")]) * 100
    ec = sum(agg[(k, "en")]) / len(agg[(k, "en")]) * 100
    L.append(f"| {k[0]} | {k[1]} | {zc:.1f} | {ec:.1f} | {asr_time.get(k[0], 0):.2f}s |")
L += ["", "## 示例（前 3 句）", ""]
for j in range(min(3, len(ids))):
    L.append(f"**#{j+1}** 参考中文：{refs['zh'][j]}")
    for (k, tgt, jj), m in zip(jobs, mt):
        if jj == j and tgt == "zh":
            L.append(f"- {k[0]}/{k[1]}：{hyps[k][j][:120]} → {m}")
    L.append("")
REPORT.write_text("\n".join(L), encoding="utf-8")
print("\n".join(L))
