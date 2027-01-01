"""识别模型大对比（sherpa-onnx 2.x 可直接用的离线模型）：FLEURS 真人录音，中英日越泰各 N 句。

每个模型只测它支持的语言。比较错误率、每句耗时/实时率、不指定语种时的语种判断准确率。
用法：python3 asr_bench2.py 数据目录 模型目录 报告.md
"""
import io
import os
import re
import sys
import time
import traceback
import unicodedata
from pathlib import Path

import numpy as np
import pyarrow.parquet as pq
import sherpa_onnx
import soundfile as sf

DATA, MODELS, REPORT = map(Path, sys.argv[1:4])
N = int(os.environ.get("N", "30"))
T = int(os.environ.get("THREADS", str(os.cpu_count() or 4)))
CFG = {"zh": "cmn_hans_cn", "en": "en_us", "ja": "ja_jp", "vi": "vi_vn", "th": "th_th"}
CER = {"zh", "ja", "th"}
NAME = {"zh": "Chinese", "en": "English", "ja": "Japanese", "vi": "Vietnamese", "th": "Thai"}
ALIAS = {"zh": {"zh", "chinese", "mandarin", "yue", "cantonese", "cmn"}, "en": {"en", "english"},
         "ja": {"ja", "japanese"}, "vi": {"vi", "vietnamese"}, "th": {"th", "thai"}}


def load(lang):
    t = pq.read_table(DATA / f"{CFG[lang]}.parquet", columns=["id", "audio", "raw_transcription"]).slice(0, N * 3).to_pylist()
    out, seen = [], set()
    for r in t:
        if r["id"] in seen:
            continue
        seen.add(r["id"])
        w, sr = sf.read(io.BytesIO(r["audio"]["bytes"]), dtype="float32")
        w = w.mean(axis=1) if w.ndim > 1 else w
        if sr != 16000:
            w = np.interp(np.linspace(0, len(w) - 1, int(len(w) * 16000 / sr)), np.arange(len(w)), w).astype(np.float32)
        out.append((r["raw_transcription"], w))
        if len(out) >= N:
            break
    return out


def norm(s, lang):
    s = re.sub(r"<\|[^|]*\|>|<asr_text>|^\s*language\s+\w+", "", s)
    s = unicodedata.normalize("NFKC", s).lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    s = re.sub(r"\s+", " ", s).strip()
    return list(s.replace(" ", "")) if lang in CER else s.split()


def edit(r, h):
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)]


# ---------- 找文件 ----------
def pkg(glob):
    hits = sorted((p for p in MODELS.glob(glob) if p.is_dir()), key=lambda p: len(p.name))
    if not hits:
        raise FileNotFoundError(glob)
    return hits[0]


def f(d, pattern):
    hits = sorted(d.rglob(pattern), key=lambda p: (".int8." not in p.name, len(str(p))))
    if not hits:
        raise FileNotFoundError(f"{d.name}/{pattern}")
    return str(hits[0])


def tokdir(d):
    return str(Path(f(d, "vocab.json")).parent) if list(d.rglob("vocab.json")) else str(Path(f(d, "tokenizer.json")).parent)


# ---------- 各系统：返回 {语言: 识别器}，以及识别时要设的选项 ----------
def sense(d):
    return sherpa_onnx.OfflineRecognizer.from_sense_voice(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"),
                                                          language="auto", use_itn=True, num_threads=T)


def transducer(d):
    return sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"), joiner=f(d, "joiner*.onnx"),
        tokens=f(d, "tokens.txt"), num_threads=T, model_type="transducer")


def qwen3(d):
    return sherpa_onnx.OfflineRecognizer.from_qwen3_asr(
        conv_frontend=f(d, "conv_frontend*.onnx"), encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"),
        tokenizer=tokdir(d), num_threads=T, max_new_tokens=256)


def funasr_nano(d):
    return sherpa_onnx.OfflineRecognizer.from_funasr_nano(
        encoder_adaptor=f(d, "encoder_adaptor*.onnx"), llm=f(d, "llm*.onnx"), embedding=f(d, "embedding*.onnx"),
        tokenizer=tokdir(d), num_threads=T)


def cohere(d):
    return sherpa_onnx.OfflineRecognizer.from_cohere_transcribe(
        encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"), tokens=f(d, "tokens.txt"), num_threads=T)


def moonshine(d):
    return sherpa_onnx.OfflineRecognizer.from_moonshine_v2(
        encoder=f(d, "encoder_model*.ort"), decoder=f(d, "decoder_model_merged*.ort"), tokens=f(d, "tokens.txt"),
        num_threads=T)


def dolphin(d):
    return sherpa_onnx.OfflineRecognizer.from_dolphin_ctc(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"), num_threads=T)


def nemo(d):
    if list(d.rglob("encoder*.onnx")):
        return sherpa_onnx.OfflineRecognizer.from_transducer(
            encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"), joiner=f(d, "joiner*.onnx"),
            tokens=f(d, "tokens.txt"), num_threads=T, model_type="nemo_transducer")
    return sherpa_onnx.OfflineRecognizer.from_nemo_ctc(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"), num_threads=T)


def firered_ctc(d):
    return sherpa_onnx.OfflineRecognizer.from_fire_red_asr_ctc(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"), num_threads=T)


def omni(d):
    return sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"), num_threads=T)


# (显示名, {语言: (包目录通配, 构造函数)}, 指定语种的方式, 能否自动判断语种)
SYSTEMS = [
    ("现有方案（SenseVoice + Zipformer 越/泰）", {**{l: ("sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024*", sense) for l in ("zh", "en", "ja")},
                                        "vi": ("sherpa-onnx-zipformer-vi-int8-2025*", transducer), "th": ("sherpa-onnx-zipformer-thai*", transducer)}, None),
    ("Rumble-2-Flash（int8）", {l: ("sherpa-onnx-rumble-2-flash-int8*", qwen3) for l in CFG}, "name"),
    ("Qwen3-ASR-0.6B（int8）", {l: ("sherpa-onnx-qwen3-asr-0.6B-int8*", qwen3) for l in CFG}, "name"),
    ("Fun-ASR-Nano（int8）", {l: ("sherpa-onnx-funasr-nano-int8*", funasr_nano) for l in ("zh", "en", "ja")}, None),
    ("SenseVoice-FunASR-Nano（int8）", {l: ("sherpa-onnx-sense-voice-funasr-nano-int8*", sense) for l in ("zh", "en", "ja")}, None),
    ("Cohere Transcribe 2.0 nano（int8）", {l: ("sherpa-onnx-cohere-transcribe-2.0-nano-int8*", cohere) for l in ("zh", "en", "ja", "vi")}, "code"),
    ("Dolphin small（int8）", {l: ("sherpa-onnx-dolphin-small-ctc-multi-lang-int8*", dolphin) for l in ("zh", "ja", "vi", "th")}, None),
    ("Moonshine base（各语言单独模型）", {l: (f"sherpa-onnx-moonshine-base-{l}-quantized*", moonshine) for l in ("zh", "en", "ja", "vi")}, None),
    ("Zipformer vi 30M（int8）", {"vi": ("sherpa-onnx-zipformer-vi-30M-int8*", transducer)}, None),
    ("FireRedASR2-CTC（int8）", {l: ("sherpa-onnx-fire-red-asr2-ctc-zh_en-int8*", firered_ctc) for l in ("zh", "en")}, None),
    ("Parakeet-TDT-CTC-110M 英（int8）", {"en": ("sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8*", nemo)}, None),
    ("Parakeet-TDT-0.6B-v2 英（int8）", {"en": ("sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8*", nemo)}, None),
    ("Parakeet-TDT-CTC-0.6B 日（int8）", {"ja": ("sherpa-onnx-nemo-parakeet-tdt_ctc-0.6b-ja-35000-int8*", nemo)}, None),
    ("Omnilingual 300M v2（int8）", {l: ("sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8*", omni) for l in CFG}, None),
]


def decode(rec, wav, lang_opt):
    s = rec.create_stream()
    if lang_opt:
        s.set_option("language", lang_opt)
    s.accept_waveform(16000, wav)
    rec.decode_stream(s)
    r = s.result
    text = r.text
    lang = re.sub(r"[<|>]", "", getattr(r, "lang", "") or "").lower()
    m = re.match(r"\s*language\s+([A-Za-z]+)\s*(?:<asr_text>)?(.*)", text, re.S)
    if m:
        lang, text = lang or m.group(1).lower(), m.group(2)
    return text.strip(), lang


def main():
    data = {l: load(l) for l in CFG}
    dur = {l: sum(len(w) for _, w in v) / 16000 for l, v in data.items()}
    res, notes, examples = {}, [], {}
    only = [x for x in os.environ.get("ONLY", "").split(",") if x]
    systems = [s for s in SYSTEMS if not only or any(o in s[0] for o in only)]
    for name, langs, how in systems:
        cache = {}
        for lang, (glob, make) in langs.items():
            try:
                d = pkg(glob)
                if d not in cache:
                    t0 = time.time()
                    cache[d] = make(d)
                    notes.append(f"{name} 加载 {d.name}：{time.time()-t0:.1f}s")
                rec = cache[d]
                opt = NAME[lang] if how == "name" else (lang if how == "code" else None)
                decode(rec, data[lang][0][1], opt)  # 预热
                errs = tot = 0
                t0 = time.time()
                for i, (ref, wav) in enumerate(data[lang]):
                    hyp, _ = decode(rec, wav, opt)
                    r, h = norm(ref, lang), norm(hyp, lang)
                    errs += edit(r, h)
                    tot += len(r)
                    if i < 2:
                        examples.setdefault((lang, i), {"参考": ref})[name] = hyp
                dt = time.time() - t0
                lid = None
                if how == "name" or "SenseVoice" in name or "现有" in name:
                    ok = 0
                    for ref, wav in data[lang][:10]:
                        _, got = decode(rec, wav, None)
                        ok += got in ALIAS[lang]
                    lid = ok / 10
                res[(name, lang)] = (errs / max(tot, 1), dt / len(data[lang]), dt / dur[lang], lid)
                print(name, lang, res[(name, lang)], flush=True)
            except Exception as e:  # noqa: BLE001
                traceback.print_exc()
                notes.append(f"{name} {lang} 失败：{type(e).__name__}: {str(e)[:200]}")
        cache.clear()

    L = [f"# 识别模型大对比（FLEURS 真人朗读，每种语言 {N} 句，CI 电脑 {T} 线程 CPU）", "",
         "每格：错误率（中/日/泰按字，英/越按词，越低越好） · 每句耗时 · 实时率（越低越快）。空格 = 该模型不支持这种语言。",
         "语种判断：不告诉模型语种时判断对的比例（前 10 句），只测有这个能力的模型。", "",
         "| 模型 | " + " | ".join(CFG) + " |", "|---" * 6 + "|"]
    for name, _, _ in systems:
        cells = []
        for l in CFG:
            v = res.get((name, l))
            cells.append("" if v is None else f"**{v[0]*100:.1f}%** · {v[1]:.2f}s · {v[2]:.3f}" + (f" · 判语种 {v[3]*100:.0f}%" if v[3] is not None else ""))
        L.append(f"| {name} | " + " | ".join(cells) + " |")
    L += ["", "## 加载与失败记录", ""] + [f"- {n}" for n in notes]
    L += ["", "## 示例（每种语言前 2 句）", ""]
    for (lang, i), ex in examples.items():
        L.append(f"**{lang} #{i+1}**")
        L += [f"- {k}：{v}" for k, v in ex.items()]
        L.append("")
    REPORT.write_text("\n".join(L), encoding="utf-8")
    print("\n".join(L))


main()
