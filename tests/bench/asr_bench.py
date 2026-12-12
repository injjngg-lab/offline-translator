"""识别模型对比：现有方案（SenseVoice + Zipformer 越/泰）vs Rumble-2-Flash vs Qwen3-ASR-0.6B。

用真人录音（Google FLEURS 测试集，CC-BY 4.0），每种语言取前 N 句，比较错误率、耗时，以及自动判断语种的准确率。
用法：python3 asr_bench.py 数据目录 现有模型目录 报告.md  （Qwen 系列通过环境变量 SERVERS="名称=http://127.0.0.1:端口,..." 指定已启动的 llama-server）
"""
import io
import json
import os
import re
import sys
import time
import unicodedata
import urllib.request
from pathlib import Path

import numpy as np
import soundfile as sf

DATA, MODELS, REPORT = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
N = int(os.environ.get("N", "30"))
THREADS = int(os.environ.get("THREADS", str(os.cpu_count() or 4)))
LANGS = {"zh": "cmn_hans_cn", "en": "en_us", "ja": "ja_jp", "vi": "vi_vn", "th": "th_th"}
CER_LANGS = {"zh", "ja", "th"}
NAMES = {"zh": "Chinese", "en": "English", "ja": "Japanese", "vi": "Vietnamese", "th": "Thai"}


# ---------- 数据 ----------
def load_samples(lang):
    import pyarrow.parquet as pq
    f = DATA / f"{LANGS[lang]}.parquet"
    t = pq.read_table(f, columns=["id", "audio", "raw_transcription"]).slice(0, N * 3).to_pylist()
    out, seen = [], set()
    for row in t:
        if row["id"] in seen:
            continue
        seen.add(row["id"])
        wav, sr = sf.read(io.BytesIO(row["audio"]["bytes"]), dtype="float32")
        if wav.ndim > 1:
            wav = wav.mean(axis=1)
        if sr != 16000:
            n = int(len(wav) * 16000 / sr)
            wav = np.interp(np.linspace(0, len(wav) - 1, n), np.arange(len(wav)), wav).astype(np.float32)
        out.append((row["raw_transcription"], wav))
        if len(out) >= N:
            break
    return out


# ---------- 规范化与错误率（所有模型同一套处理） ----------
def norm(s, lang):
    s = unicodedata.normalize("NFKC", s).lower()
    s = re.sub(r"<\|[^|]*\|>", "", s)
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    s = re.sub(r"\s+", " ", s).strip()
    if lang in CER_LANGS:
        return list(s.replace(" ", ""))
    return s.split()


def edit(r, h):
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)]


# ---------- 现有方案 ----------
def find_onnx(dir_glob, prefix):
    d = next(p for p in MODELS.rglob(dir_glob) if p.is_dir())
    return str((sorted(d.rglob(f"{prefix}*.int8.onnx")) or sorted(d.rglob(f"{prefix}*.onnx")))[0])


def tokens(dir_glob):
    return str(next(p for p in MODELS.rglob(dir_glob) if p.is_dir()) / "tokens.txt")


def make_current():
    import sherpa_onnx
    sense = sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=find_onnx("sherpa-onnx-sense-voice*", "model"), tokens=tokens("sherpa-onnx-sense-voice*"),
        language="auto", use_itn=True, num_threads=THREADS)
    tr = {}
    for lang, g in (("vi", "sherpa-onnx-zipformer-vi*"), ("th", "sherpa-onnx-zipformer-thai*")):
        tr[lang] = sherpa_onnx.OfflineRecognizer.from_transducer(
            encoder=find_onnx(g, "encoder"), decoder=find_onnx(g, "decoder"), joiner=find_onnx(g, "joiner"),
            tokens=tokens(g), num_threads=THREADS, model_type="transducer")

    def run(rec, wav):
        s = rec.create_stream()
        s.accept_waveform(16000, wav)
        rec.decode_stream(s)
        return s.result

    def forced(lang, wav):
        r = run(tr.get(lang, sense), wav)
        return r.text

    def auto(wav):
        # 现有方案只有 SenseVoice 能判断语种（中英日韩粤），越南语/泰语判断不了
        r = run(sense, wav)
        lang = re.sub(r"[<|>]", "", getattr(r, "lang", "") or "")
        return r.text, lang
    return forced, auto


# ---------- Qwen3-ASR 系列（llama-server） ----------
def post(url, body):
    req = urllib.request.Request(url, data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        return json.load(r)


def wav_b64(wav):
    import base64
    b = io.BytesIO()
    sf.write(b, wav, 16000, format="WAV", subtype="PCM_16")
    return base64.b64encode(b.getvalue()).decode()


def make_server(base):
    def ask(wav, lang):
        body = {"messages": [{"role": "user", "content": [
            {"type": "input_audio", "input_audio": {"data": wav_b64(wav), "format": "wav"}}]}],
            "temperature": 0, "max_tokens": 400}
        if lang:
            body["chat_template_kwargs"] = {"language": NAMES[lang]}
        return post(base + "/v1/chat/completions", body)["choices"][0]["message"]["content"]

    def forced(lang, wav):
        return ask(wav, lang)

    def auto(wav):
        out = ask(wav, None)
        m = re.match(r"\s*language\s+([A-Za-z]+)\s*(?:<asr_text>)?(.*)", out, re.S)
        if m:
            return m.group(2).strip(), m.group(1).lower()
        return out, "?"
    return forced, auto


LANG_ALIASES = {"zh": {"zh", "chinese", "yue", "cantonese"}, "en": {"en", "english"}, "ja": {"ja", "japanese"},
                "vi": {"vi", "vietnamese"}, "th": {"th", "thai"}}


def main():
    systems = {"现有方案": make_current}
    for item in filter(None, os.environ.get("SERVERS", "").split(",")):
        name, url = item.split("=", 1)
        systems[name] = (lambda u: (lambda: make_server(u)))(url)
    data = {lang: load_samples(lang) for lang in LANGS}
    dur = {lang: sum(len(w) for _, w in v) / 16000 for lang, v in data.items()}
    res, examples = {}, {}
    for name, factory in systems.items():
        forced, auto = factory()
        forced(list(LANGS)[0], data["zh"][0][1])  # 预热
        for lang, samples in data.items():
            errs = tot = 0
            t = time.time()
            for i, (ref, wav) in enumerate(samples):
                hyp = forced(lang, wav)
                r, h = norm(ref, lang), norm(hyp, lang)
                errs += edit(r, h)
                tot += len(r)
                if i < 3:
                    examples.setdefault((lang, i), {"参考": ref})[name] = hyp
            dt = time.time() - t
            ok = 0
            for ref, wav in samples:
                _, got = auto(wav)
                ok += got.lower() in LANG_ALIASES[lang]
            res[(name, lang)] = dict(err=errs / max(tot, 1), rtf=dt / dur[lang], per=dt / len(samples), lid=ok / len(samples))
            print(name, lang, res[(name, lang)], flush=True)

    lines = [f"# 识别模型对比（FLEURS 真人录音，每种语言 {N} 句，{THREADS} 线程，CI 电脑 CPU）", "",
             "错误率：中/日/泰按字（CER），英/越按词（WER），越低越好。耗时是每句平均（指定语种）。",
             "实时率 = 处理时间 / 音频时长，越低越快。语种判断 = 不告诉模型语种时判断正确的比例。", ""]
    names = list(systems)
    lines.append("| 语言 | " + " | ".join(f"{n} 错误率" for n in names) + " | " + " | ".join(f"{n} 每句耗时 / 实时率" for n in names)
                 + " | " + " | ".join(f"{n} 语种判断" for n in names) + " |")
    lines.append("|---" * (1 + 3 * len(names)) + "|")
    for lang in LANGS:
        row = [lang]
        row += [f"{res[(n, lang)]['err']*100:.1f}%" for n in names]
        row += [f"{res[(n, lang)]['per']:.2f}s / {res[(n, lang)]['rtf']:.3f}" for n in names]
        row += [f"{res[(n, lang)]['lid']*100:.0f}%" for n in names]
        lines.append("| " + " | ".join(row) + " |")
    lines += ["", "## 示例（每种语言前 3 句）", ""]
    for (lang, i), ex in examples.items():
        lines.append(f"**{lang} #{i+1}**")
        for k, v in ex.items():
            lines.append(f"- {k}：{v}")
        lines.append("")
    REPORT.write_text("\n".join(lines), encoding="utf-8")
    print("\n".join(lines))


main()
