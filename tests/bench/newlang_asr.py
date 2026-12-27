"""新语言（印地语 hi / 马来语 ms / 老挝语 lo）识别与语种判断实测：FLEURS 真人朗读。

1. 识别：每种语言 N 句，比较错误率（印地/马来按词，老挝按字，另给全部按字的错误率）、每句耗时、实时率。
2. 语种判断（自动模式要用）：
   - SenseVoice（现有自动模式判断语种的模型）听到这三种语言时给出什么标签；
   - Whisper tiny/base/small 的语种识别（sherpa-onnx SpokenLanguageIdentification）；
   - Qwen3-ASR 不指定语种时输出的 "language X"。
   另外用中/英/泰/越录音核对是否会把它们误判成新语言。
用法：python3 newlang_asr.py 数据目录 模型目录 报告.md
"""
import collections
import gc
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
NL = int(os.environ.get("NL", "20"))  # 语种判断每种语言的句数
T = int(os.environ.get("THREADS", str(os.cpu_count() or 4)))
CFG = {"hi": "hi_in", "ms": "ms_my", "lo": "lo_la", "en": "en_us", "zh": "cmn_hans_cn", "th": "th_th", "vi": "vi_vn",
       "id": "id_id"}
NEW = ["hi", "ms", "lo"]
WER = {"hi", "ms"}
NAME = {"hi": "Hindi", "ms": "Malay", "lo": "Lao"}
ONLY = [x for x in os.environ.get("ONLY", "").split(",") if x]


def load(lang, n):
    p = DATA / f"{CFG[lang]}.parquet"
    if not p.exists():
        return []
    t = pq.read_table(p, columns=["id", "audio", "raw_transcription"]).slice(0, n * 3).to_pylist()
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
        if len(out) >= n:
            break
    return out


def clean(s):
    s = re.sub(r"<\|[^|]*\|>|<asr_text>", "", s)
    return re.sub(r"^\s*language\s+[A-Za-z]+\s*", "", s)


def norm(s, chars):
    s = unicodedata.normalize("NFKC", clean(s)).lower()
    # 只去标点/符号（P、S 类）；印地语的元音符号是 M 类，要保留
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    s = re.sub(r"\s+", " ", s).strip()
    return list(s.replace(" ", "")) if chars else s.split()


def edit(r, h):
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)]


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


def sense(d, lang=None):
    return sherpa_onnx.OfflineRecognizer.from_sense_voice(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"),
                                                          language="auto", use_itn=True, num_threads=T)


def qwen3(d, lang=None):
    return sherpa_onnx.OfflineRecognizer.from_qwen3_asr(
        conv_frontend=f(d, "conv_frontend*.onnx"), encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"),
        tokenizer=tokdir(d), num_threads=T, max_new_tokens=256)


def omni(d, lang=None):
    return sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"), num_threads=T)


def dolphin(d, lang=None):
    return sherpa_onnx.OfflineRecognizer.from_dolphin_ctc(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"), num_threads=T)


def whisper(d, lang=None):
    return sherpa_onnx.OfflineRecognizer.from_whisper(
        encoder=f(d, "*encoder*.onnx"), decoder=f(d, "*decoder*.onnx"), tokens=f(d, "*tokens.txt"),
        language=lang or "", task="transcribe", num_threads=T)


# (显示名, 包目录通配, 构造函数, 是否按语言分别构造)
SYSTEMS = [
    ("Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包）", "sherpa-onnx-qwen3-asr-0.6B-int8*", qwen3, False, {"hi", "ms"}),
    ("Omnilingual 300M v2（int8）", "sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8*", omni, False, set(NEW)),
    ("Omnilingual 1B v2（int8）", "sherpa-onnx-omnilingual-asr-1600-languages-1B-ctc-v2-int8*", omni, False, set(NEW)),
    ("Dolphin base（int8）", "sherpa-onnx-dolphin-base-ctc-multi-lang-int8*", dolphin, False, set(NEW)),
    ("Dolphin small（int8）", "sherpa-onnx-dolphin-small-ctc-multi-lang-int8*", dolphin, False, set(NEW)),
    ("Whisper small（指定语种）", "sherpa-onnx-whisper-small", whisper, True, set(NEW)),
    ("Whisper turbo（指定语种）", "sherpa-onnx-whisper-turbo", whisper, True, set(NEW)),
]


def decode(rec, wav):
    s = rec.create_stream()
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
    data = {l: load(l, N if l in NEW else NL) for l in CFG}
    for l, v in data.items():
        print(l, len(v), "句", flush=True)
    dur = {l: sum(len(w) for _, w in v) / 16000 for l, v in data.items() if v}
    res, notes, examples = {}, [], {}
    systems = [s for s in SYSTEMS if not ONLY or any(o in s[0] for o in ONLY)]
    for name, glob, make, per_lang, langs in systems:
        try:
            d = pkg(glob)
        except Exception as e:  # noqa: BLE001
            notes.append(f"{name}：没找到模型 {e}")
            continue
        shared = None
        for lang in NEW:
            if lang not in langs or not data[lang]:
                continue
            try:
                t0 = time.time()
                if per_lang:
                    rec = make(d, lang)
                else:
                    shared = shared or make(d)
                    rec = shared
                notes.append(f"{name} {lang} 加载 {time.time()-t0:.1f}s")
                decode(rec, data[lang][0][1])  # 预热
                ew = tw = ec = tc = 0
                t0 = time.time()
                for i, (ref, wav) in enumerate(data[lang]):
                    hyp, _ = decode(rec, wav)
                    r, h = norm(ref, lang not in WER), norm(hyp, lang not in WER)
                    ew += edit(r, h)
                    tw += len(r)
                    rc, hc = norm(ref, True), norm(hyp, True)
                    ec += edit(rc, hc)
                    tc += len(rc)
                    if i < 3:
                        examples.setdefault((lang, i), {"参考": ref})[name] = hyp
                dt = time.time() - t0
                res[(name, lang)] = (ew / max(tw, 1), ec / max(tc, 1), dt / len(data[lang]), dt / dur[lang])
                print(name, lang, res[(name, lang)], flush=True)
                if per_lang:
                    del rec
                    gc.collect()
            except Exception as e:  # noqa: BLE001
                traceback.print_exc()
                notes.append(f"{name} {lang} 失败：{type(e).__name__}: {str(e)[:200]}")
        shared = None
        gc.collect()

    # ---------- 语种判断 ----------
    lid_rows = []
    test_langs = [l for l in CFG if data[l]]

    def dist(fn, langs):
        out = {}
        for l in langs:
            c = collections.Counter()
            for _, wav in data[l][:NL]:
                try:
                    c[fn(wav) or "?"] += 1
                except Exception as e:  # noqa: BLE001
                    c[f"出错:{type(e).__name__}"] += 1
            out[l] = c
        return out

    def fmt(c):
        n = sum(c.values()) or 1
        return "、".join(f"{k} {v*100/n:.0f}%" for k, v in c.most_common(4))

    try:
        sv = sense(pkg("sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024*"))
        lid_rows.append(("SenseVoice 标签（现有自动模式）", dist(lambda w: decode(sv, w)[1], test_langs)))
        del sv
    except Exception as e:  # noqa: BLE001
        notes.append(f"SenseVoice 语种判断失败：{e}")
    for size in ("tiny", "base", "small"):
        try:
            d = pkg(f"sherpa-onnx-whisper-{size}")
            cfg = sherpa_onnx.SpokenLanguageIdentificationConfig(
                whisper=sherpa_onnx.SpokenLanguageIdentificationWhisperConfig(
                    encoder=f(d, f"{size}-encoder*.onnx"), decoder=f(d, f"{size}-decoder*.onnx")),
                num_threads=T)
            slid = sherpa_onnx.SpokenLanguageIdentification(cfg)

            def run(w, slid=slid):
                s = slid.create_stream()
                s.accept_waveform(16000, w)
                return slid.compute(s)
            t0 = time.time()
            dd = dist(run, test_langs)
            per = (time.time() - t0) / sum(sum(c.values()) for c in dd.values())
            lid_rows.append((f"Whisper {size} 语种识别（每句 {per:.2f}s）", dd))
            del slid
        except Exception as e:  # noqa: BLE001
            traceback.print_exc()
            notes.append(f"Whisper {size} 语种识别失败：{type(e).__name__}: {str(e)[:200]}")
    try:
        q = qwen3(pkg("sherpa-onnx-qwen3-asr-0.6B-int8*"))
        lid_rows.append(("Qwen3-ASR 输出的 language", dist(lambda w: decode(q, w)[1], [l for l in test_langs if l != "zh"])))
        del q
    except Exception as e:  # noqa: BLE001
        notes.append(f"Qwen3 语种判断失败：{e}")

    L = [f"# 新语言识别实测（FLEURS 真人朗读，印地/马来/老挝各 {N} 句，CI 电脑 {T} 线程 CPU）", "",
         "每格：错误率（印地/马来按词，老挝按字） · 按字错误率 · 每句耗时 · 实时率。", "",
         "| 模型 | " + " | ".join(NEW) + " |", "|---" * (len(NEW) + 1) + "|"]
    for name, *_ in systems:
        cells = []
        for l in NEW:
            v = res.get((name, l))
            cells.append("" if v is None else f"**{v[0]*100:.1f}%** · 字 {v[1]*100:.1f}% · {v[2]:.2f}s · {v[3]:.3f}")
        L.append(f"| {name} | " + " | ".join(cells) + " |")
    L += ["", f"## 语种判断（每种语言 {NL} 句，给出的标签分布）", "", "| 方法 | " + " | ".join(test_langs) + " |",
          "|---" * (len(test_langs) + 1) + "|"]
    for name, dd in lid_rows:
        L.append(f"| {name} | " + " | ".join(fmt(dd.get(l, collections.Counter())) for l in test_langs) + " |")
    L += ["", "## 加载与失败记录", ""] + [f"- {n}" for n in notes]
    L += ["", "## 示例（每种语言前 3 句）", ""]
    for (lang, i), ex in sorted(examples.items()):
        L.append(f"**{lang} #{i+1}**")
        L += [f"- {k}：{v}" for k, v in ex.items()]
        L.append("")
    REPORT.write_text("\n".join(L), encoding="utf-8")
    print("\n".join(L))


main()
