"""离线朗读模型按语言对比（D-001R，用户 12-27：“有没有更小更省资源，更自然的”）。

每个候选单独一个进程：念同一批日常句子（每语言约 200 句，台词来自 tests/speech_e2e/scripts），记
  体积（模型文件合计）、加载耗时、内存峰值、每句合成耗时 / 实时率（固定线程数）、首句延迟；
再用和朗读模型无关的识别模型把声音听回来，算字 / 词错误率（听不听得清）。自然度另做盲听和预测分。

用法（模型目录的摆法见 ENGINES 里的相对路径）：
  python3 tts_compare.py pick                               # 重新抽句子（结果已提交，一般不用跑）
  python3 tts_compare.py synth  <模型目录> <输出目录> --engine matcha-zh-en --lang zh [--n 30] [--threads 2]
  python3 tts_compare.py listen <模型目录> <输出目录> --engine matcha-zh-en --lang zh [--asr whisper]
  python3 tts_compare.py report <输出目录> <报告.md>
"""
import argparse
import json
import os
import random
import re
import resource
import sys
import time
import unicodedata
from pathlib import Path

HERE = Path(__file__).resolve().parent
SENT = HERE / "tts_compare" / "sent"
LANGS = ["zh", "en", "ja", "ko", "vi", "th", "lo"]
CHAR_LANGS = {"zh", "ja", "ko", "th", "lo"}          # 按字算错误率；英、越按词
EVERYDAY = {"daily", "travel", "date", "real", "fast"}

# ---------------------------------------------------------------- 句子 ----------------------------------------------------------------


def _usable(lang, t):
    if re.search(r"\d", t):
        return False                                   # 数字读法另有专门测试（number_tts），这里不混进来
    if lang != "en" and lang != "vi" and re.search(r"[A-Za-z]", t):
        return False
    n = len(t.split()) if lang in ("en", "vi") else len(re.sub(r"\s", "", t))
    return (3 <= n <= 30) if lang in ("en", "vi") else (4 <= n <= 60)


def pick(per_lang=200, everyday=150):
    """每语言：日常（闲聊、出行、约会、真实对话）最多 150 句，其余用亲密台词补到 200；固定随机种子"""
    SENT.mkdir(parents=True, exist_ok=True)
    for lang in LANGS:
        rows, seen = [], set()
        for line in open(HERE.parent / "speech_e2e" / "scripts" / f"{lang}.jsonl", encoding="utf-8"):
            r = json.loads(line) if line.strip() else None
            if not r or r["text"] in seen or not _usable(lang, r["text"]):
                continue
            seen.add(r["text"])
            rows.append({"id": r["id"], "cat": r.get("cat", ""), "text": r["text"]})
        rnd = random.Random(20261227)
        ev = [r for r in rows if r["cat"] in EVERYDAY]
        ad = [r for r in rows if r["cat"] not in EVERYDAY]
        rnd.shuffle(ev)
        rnd.shuffle(ad)
        ev = ev[:everyday]
        out = ev + ad[:per_lang - len(ev)]
        with open(SENT / f"{lang}.jsonl", "w", encoding="utf-8") as f:
            for r in out:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")
        print(lang, "日常", len(ev), "亲密", len(out) - len(ev))


def sentences(lang, n=0):
    rows = [json.loads(x) for x in open(SENT / f"{lang}.jsonl", encoding="utf-8") if x.strip()]
    return rows[:n] if n else rows


# ---------------------------------------------------------------- 朗读引擎 ----------------------------------------------------------------
# kind=sherpa 的直接走 sherpa-onnx（App 现成能用）；其余要另接运行库，接进 App 的工作量在报告里单列。

def _sherpa(M, spec, threads):
    import sherpa_onnx as so
    d = M / spec["dir"]
    k, kw = spec["family"], {}
    fsts = ",".join(str(d / f) for f in spec.get("fsts", []) if (d / f).exists())
    if k == "matcha":
        kw["matcha"] = so.OfflineTtsMatchaModelConfig(
            acoustic_model=str(d / spec["am"]), vocoder=str(M / spec["vocoder"]), lexicon=str(d / "lexicon.txt"), tokens=str(d / "tokens.txt"),
            data_dir=str(d / "espeak-ng-data") if (d / "espeak-ng-data").exists() else "", dict_dir=str(d / "dict") if (d / "dict").exists() else "")
    elif k == "vits":
        kw["vits"] = so.OfflineTtsVitsModelConfig(
            model=str(d / spec["model"]), tokens=str(d / "tokens.txt"), lexicon=str(d / "lexicon.txt") if (d / "lexicon.txt").exists() else "",
            data_dir=str(d / "espeak-ng-data") if (d / "espeak-ng-data").exists() else "", dict_dir=str(d / "dict") if (d / "dict").exists() else "")
    elif k == "kokoro":
        kw["kokoro"] = so.OfflineTtsKokoroModelConfig(
            model=str(d / spec["model"]), voices=str(d / "voices.bin"), tokens=str(d / "tokens.txt"), data_dir=str(d / "espeak-ng-data"),
            lexicon=",".join(str(d / f) for f in ("lexicon-us-en.txt", "lexicon-zh.txt") if (d / f).exists()),
            dict_dir=str(d / "dict") if (d / "dict").exists() else "")
    elif k == "kitten":
        kw["kitten"] = so.OfflineTtsKittenModelConfig(
            model=str(d / spec["model"]), voices=str(d / "voices.bin"), tokens=str(d / "tokens.txt"), data_dir=str(d / "espeak-ng-data"))
    elif k == "supertonic":
        kw["supertonic"] = so.OfflineTtsSupertonicModelConfig(
            duration_predictor=str(d / "duration_predictor.int8.onnx"), text_encoder=str(d / "text_encoder.int8.onnx"),
            vector_estimator=str(d / "vector_estimator.int8.onnx"), vocoder=str(d / "vocoder.int8.onnx"),
            tts_json=str(d / "tts.json"), unicode_indexer=str(d / "unicode_indexer.bin"), voice_style=str(d / "voice.bin"))
    tts = so.OfflineTts(so.OfflineTtsConfig(model=so.OfflineTtsModelConfig(num_threads=threads, **kw), rule_fsts=fsts))
    sid = spec.get("sid", 0)

    def say(text, lang):
        if k == "supertonic":
            g = so.GenerationConfig()
            g.sid, g.speed, g.extra = sid, 1.0, {"lang": lang}
            a = tts.generate(text, g)
        else:
            a = tts.generate(text, sid=sid, speed=1.0)
        return a.samples, a.sample_rate
    return say


ZH_FST = ["phone-zh.fst", "date-zh.fst", "number-zh.fst", "phone.fst", "date.fst", "number.fst"]
ENGINES = {
    # ---- 现用 ----
    "matcha-zh-en": dict(kind="sherpa", family="matcha", langs=["zh"], now=["zh"], dir="matcha-icefall-zh-en", am="model-steps-3.onnx",
                         vocoder="vocos-16khz-univ.onnx", fsts=ZH_FST, files=["matcha-icefall-zh-en", "vocos-16khz-univ.onnx"]),
    "supertonic3": dict(kind="sherpa", family="supertonic", langs=["en", "ja", "ko", "vi"], now=["en", "ja", "ko", "vi"],
                        dir="sherpa-onnx-supertonic-3-tts-int8-2026-05-11", files=["sherpa-onnx-supertonic-3-tts-int8-2026-05-11"]),
    "mms-th": dict(kind="sherpa", family="vits", langs=["th"], now=["th"], dir="vits-mms-tha", model="model.onnx", files=["vits-mms-tha"]),
    "mms-lo": dict(kind="sherpa", family="vits", langs=["lo"], now=["lo"], dir="x-vits-mms-lao/vits-mms-lao", model="model.onnx",
                   files=["x-vits-mms-lao"]),
    # ---- 候选：sherpa-onnx 直接能跑 ----
    "matcha-zh-baker": dict(kind="sherpa", family="matcha", langs=["zh"], dir="matcha-icefall-zh-baker", am="model-steps-3.onnx",
                            vocoder="vocos-22khz-univ.onnx", fsts=ZH_FST, files=["matcha-icefall-zh-baker", "vocos-22khz-univ.onnx"]),
    "piper-zh-chaowen": dict(kind="sherpa", family="vits", langs=["zh"], dir="vits-piper-zh_CN-chaowen-medium-int8",
                             model="zh_CN-chaowen-medium.onnx", fsts=ZH_FST, files=["vits-piper-zh_CN-chaowen-medium-int8"]),
    "piper-zh-xiaoya": dict(kind="sherpa", family="vits", langs=["zh"], dir="vits-piper-zh_CN-xiao_ya-medium-int8",
                            model="zh_CN-xiao_ya-medium.onnx", fsts=ZH_FST, files=["vits-piper-zh_CN-xiao_ya-medium-int8"]),
    "melo-zh": dict(kind="sherpa", family="vits", langs=["zh"], dir="vits-melo-tts-zh_en", model="model.int8.onnx", fsts=ZH_FST,
                    files=["vits-melo-tts-zh_en"], skip_size=["model.onnx"]),
    "kokoro-zh": dict(kind="sherpa", family="kokoro", langs=["zh"], dir="kokoro-int8-multi-lang-v1_1", model="model.int8.onnx", sid=3,
                      fsts=ZH_FST, files=["kokoro-int8-multi-lang-v1_1"]),
    "kitten-nano": dict(kind="sherpa", family="kitten", langs=["en"], dir="kitten-nano-en-v0_8-int8", model="model.int8.onnx",
                        files=["kitten-nano-en-v0_8-int8"]),
    "kitten-micro": dict(kind="sherpa", family="kitten", langs=["en"], dir="kitten-micro-en-v0_8", model="model.onnx", files=["kitten-micro-en-v0_8"]),
    "kitten-mini": dict(kind="sherpa", family="kitten", langs=["en"], dir="kitten-mini-en-v0_8", model="model.onnx", files=["kitten-mini-en-v0_8"]),
    "piper-vi-vais": dict(kind="sherpa", family="vits", langs=["vi"], dir="vits-piper-vi_VN-vais1000-medium", model="vi_VN-vais1000-medium.onnx",
                          files=["vits-piper-vi_VN-vais1000-medium"]),
    # ---- 候选：要另接运行库（泰语 VachanaTTS 由耳机线测过，结果见 tts-numbers，不在这里重测）----
    "viettiny": dict(kind="viettiny", langs=["vi", "en"], files=["../src/VietTiny-TTS/models/viettiny", "../src/VietTiny-TTS/web/lexicon.txt.gz"]),
    # 同一个模型的女声（“我的性别”选女时用，D-002R）
    "viettiny-huyen": dict(kind="viettiny", langs=["vi", "en"], files=["../src/VietTiny-TTS/models/viettiny", "../src/VietTiny-TTS/web/lexicon.txt.gz"], voice="ngoc_huyen"),
    "tinyzh": dict(kind="tinyzh", langs=["zh"], files=["../src/tiny-zh-tts/models/encoder_int8.onnx", "../src/tiny-zh-tts/models/decoder_int8.onnx",
                                                        "../src/tiny-zh-tts/models/zh_lexicon.json"]),
    "rangsiman": dict(kind="rangsiman", langs=["th"], files=["rangsiman-tts/onnx"]),
    "phonon31m": dict(kind="ptts", langs=["en"], model="hf://gradium/phonon-31m-en", files=["phonon-31m-en/model.q8.gguf"]),
    "nanoedge": dict(kind="nanoedge", langs=["en"], files=["../src/nano-edge/onnx", "../src/nano-edge/frontend"]),
    # 同一个模型的男声（“我的性别”选男时用哪个，D-002R）
    "nanoedge-michael": dict(kind="nanoedge", langs=["en"], voice="am_michael", files=["../src/nano-edge/onnx", "../src/nano-edge/frontend"]),
    "nanoedge-fenrir": dict(kind="nanoedge", langs=["en"], voice="am_fenrir", files=["../src/nano-edge/onnx", "../src/nano-edge/frontend"]),
    "nanoedge-puck": dict(kind="nanoedge", langs=["en"], voice="am_puck", files=["../src/nano-edge/onnx", "../src/nano-edge/frontend"]),
    "makham": dict(kind="makham", langs=["th"], files=["makham/paradee_thai/paradee_thai_int8.onnx"]),
    # 同一个模型，读音转换换成 App 里那套（tests/bench/thai_g2p.py ↔ tts/ThaiG2p.kt）；-p 是标点不带平调符号的写法
    "makham-app": dict(kind="makham", own=1, langs=["th"], files=["makham/paradee_thai/paradee_thai_int8.onnx"]),
    "makham-app-p": dict(kind="makham", own=2, langs=["th"], files=["makham/paradee_thai/paradee_thai_int8.onnx"]),
    "piperplus-ja": dict(kind="piperplus", langs=["ja"], dir="piper-plus-ja", files=["piper-plus-ja/css10-ja-6lang-fp16.onnx"]),
    "vachana-m": dict(kind="vachana", langs=["th"], voice="th_m_1", files=["vachana/voices"]),
    "vachana-m-app": dict(kind="vachana", own=1, langs=["th"], voice="th_m_1", files=["vachana/voices"]),
    "vachana-f": dict(kind="vachana", langs=["th"], voice="th_f_1", files=["vachana/voices"]),
}


def load_engine(M, name, threads):
    spec = ENGINES[name]
    if spec["kind"] == "sherpa":
        return _sherpa(M, spec, threads)
    sys.path.insert(0, str(HERE))
    import tts_compare_ext as ext                     # 不走 sherpa-onnx 的候选（各自的运行库）
    return ext.load(M, name, spec, threads)


def model_mb(M, spec):
    tot = 0
    for f in spec["files"]:
        p = M / f
        for q in ([p] if p.is_file() else p.rglob("*")):
            if q.is_file() and ".cache" not in q.parts and q.name not in spec.get("skip_size", []) and not q.name.endswith((".md", ".wav", ".mp3", ".mp4", ".png")):
                tot += q.stat().st_size
    return round(tot / 1e6, 1)


def synth(a):
    import numpy as np
    import soundfile as sf
    M, out = Path(a.models), Path(a.out) / a.engine / a.lang
    out.mkdir(parents=True, exist_ok=True)
    spec = ENGINES[a.engine]
    rss0 = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024
    t0 = time.perf_counter()
    say = load_engine(M, a.engine, a.threads)
    load_s = time.perf_counter() - t0
    rows = sentences(a.lang, a.n)
    if a.lang in ("th", "lo"):                          # MMS 字表没有合写的 ำ、ໜ 等，App 念之前也先拆开；各候选同样处理
        rows = [dict(r, text=unicodedata.normalize("NFKC", r["text"])) for r in rows]
    t0 = time.perf_counter()
    say(rows[0]["text"], a.lang)                        # 第一句含各种一次性准备，单独记
    first_s = time.perf_counter() - t0
    per = []
    for r in rows:
        t0 = time.perf_counter()
        x, sr = say(r["text"], a.lang)
        dt = time.perf_counter() - t0
        x = np.asarray(x, dtype=np.float32).reshape(-1)
        sf.write(out / f"{r['id']}.wav", x, sr, subtype="PCM_16")
        per.append({"id": r["id"], "sec": round(dt, 4), "dur": round(len(x) / sr, 3), "peak": round(float(np.abs(x).max()) if len(x) else 0, 3)})
    rss = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024
    tot_s, tot_d = sum(p["sec"] for p in per), sum(p["dur"] for p in per)
    chars = sum(len(re.sub(r"\s", "", r["text"])) if a.lang in CHAR_LANGS else len(r["text"].split()) for r in rows)
    meta = {"engine": a.engine, "lang": a.lang, "n": len(rows), "threads": a.threads, "kind": spec["kind"], "mb": model_mb(M, spec),
            "load_s": round(load_s, 2), "first_s": round(first_s, 3), "rss_mb": round(rss), "rss_before_mb": round(rss0), "sr": sr,
            "rtf": round(tot_s / max(tot_d, 1e-6), 4), "sec_per_sent": round(tot_s / len(rows), 3), "audio_s": round(tot_d, 1),
            "units_per_s": round(chars / max(tot_d, 1e-6), 2), "per": per}
    json.dump(meta, open(out / "synth.json", "w"), ensure_ascii=False)
    print({k: v for k, v in meta.items() if k != "per"})


# ---------------------------------------------------------------- 回听 ----------------------------------------------------------------

def norm(lang, t):
    t = unicodedata.normalize("NFKC", t).lower()
    if lang == "zh":
        import zhconv
        t = zhconv.convert(t, "zh-cn")                 # Whisper 有时出繁体
    if lang in CHAR_LANGS:
        return [c for c in t if unicodedata.category(c)[0] in "LMN"]           # 只留字母、音标、数字，去空格标点
    t = re.sub(r"[^\w\s']", " ", t.replace("’", "'"))
    return [w.strip("'") for w in t.split() if w.strip("'")]


def edit(a, b):
    prev = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i]
        for j, y in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[-1] + 1, prev[j - 1] + (x != y)))
        prev = cur
    return prev[-1]


def load_asr(M, lang, which, threads):
    import numpy as np
    import sherpa_onnx as so
    if which == "tiny":
        sys.path.insert(0, str(HERE.parent / "speech_e2e"))
        os.environ.setdefault("TINYASR_LIB", str(M / "x-tinyasr-linux/tinyasr-linux-x64/libtinyasr.so"))
        from hims_asr_tiny import Tiny
        t = Tiny(M / "x-asr-tiny-thlo/asr-tiny-thlo", lang, threads)
        return lambda x: t.decode(x)
    if which == "sense":
        d = M / "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17"
        rec = so.OfflineRecognizer.from_sense_voice(model=str(d / "model.int8.onnx"), tokens=str(d / "tokens.txt"), language=lang, use_itn=False, num_threads=threads)
    else:
        d = M / "sherpa-onnx-whisper-turbo"
        rec = so.OfflineRecognizer.from_whisper(encoder=str(d / "turbo-encoder.int8.onnx"), decoder=str(d / "turbo-decoder.int8.onnx"),
                                                tokens=str(d / "turbo-tokens.txt"), language=lang, task="transcribe", num_threads=threads)

    def dec(x):
        s = rec.create_stream()
        if which == "whisper":
            s.set_option("max_tokens_per_second", "40")   # 默认每秒 6 个词元，说得快的模型结尾会被截掉，白白多算错
        s.accept_waveform(16000, np.asarray(x, dtype=np.float32))
        rec.decode_stream(s)
        return s.result.text
    return dec


def resample16k(x, sr):
    import numpy as np
    if sr == 16000:
        return x
    try:
        import soxr
        return soxr.resample(x, sr, 16000)
    except ImportError:
        n = int(len(x) * 16000 / sr)
        return np.interp(np.linspace(0, len(x), n, endpoint=False), np.arange(len(x)), x).astype(np.float32)


def default_asr(lang):
    return "tiny" if lang == "lo" else "whisper"


def listen(a):
    import soundfile as sf
    M, out = Path(a.models), Path(a.out) / a.engine / a.lang
    which = a.asr or default_asr(a.lang)
    dec = load_asr(M, a.lang, which, a.threads)
    rows, res, err, tot, ok = sentences(a.lang, a.n), [], 0, 0, 0
    for r in rows:
        p = out / f"{r['id']}.wav"
        if not p.exists():
            continue
        x, sr = sf.read(p, dtype="float32")
        hyp = dec(resample16k(x, sr))
        ref, h = norm(a.lang, r["text"]), norm(a.lang, hyp)
        e = min(edit(ref, h), len(ref))                 # 每句最多算 100%，个别整句重复不至于把总数拉爆
        err, tot, ok = err + e, tot + len(ref), ok + (e == 0)
        res.append({"id": r["id"], "cat": r["cat"], "ref": r["text"], "hyp": hyp, "err": e, "len": len(ref)})
    ev = [x for x in res if x["cat"] in EVERYDAY]
    summ = {"engine": a.engine, "lang": a.lang, "asr": which, "n": len(res), "err_pct": round(100 * err / max(tot, 1), 2),
            "exact_pct": round(100 * ok / max(len(res), 1), 1),
            "everyday_err_pct": round(100 * sum(x["err"] for x in ev) / max(sum(x["len"] for x in ev), 1), 2), "rows": res}
    json.dump(summ, open(out / f"listen-{which}.json", "w"), ensure_ascii=False)
    print({k: v for k, v in summ.items() if k != "rows"})


# ---------------------------------------------------------------- 自然度预测分 ----------------------------------------------------------------

def quality(a):
    """给 <out> 下所有已合成的模型打 UTMOS 自然度预测分（每个模型每种语言取前 --n 句），写 quality.json。
    UTMOS 是拿英语/日语评分数据训的：只能在同一种语言里横着比，不能跨语言比；它偏爱干净平稳的朗读腔，不能代替人耳。"""
    import numpy as np
    import soundfile as sf
    import torch
    torch.set_num_threads(a.threads)
    if a.hub:                                           # 云端拿不到 GitHub 接口时：先把 tarepan/SpeechMOS v1.2.0 克隆到本地再指过来
        utmos = torch.hub.load(a.hub, "utmos22_strong", source="local")
    else:
        utmos = torch.hub.load("tarepan/SpeechMOS:v1.2.0", "utmos22_strong", trust_repo=True)
    out = Path(a.out)
    for d in sorted(p.parent for p in out.glob("*/*/synth.json")):
        if (d / "quality.json").exists() and not a.redo:
            continue
        wavs = sorted(d.glob("*.wav"))[:a.n or None]
        sc = []
        for w in wavs:
            x, sr = sf.read(w, dtype="float32")
            x = resample16k(x, sr)
            if len(x) < 1600:
                continue
            with torch.no_grad():
                sc.append(float(utmos(torch.from_numpy(np.ascontiguousarray(x)).unsqueeze(0), 16000)[0]))
        res = {"n": len(sc), "utmos": round(float(np.mean(sc)), 3), "utmos_p10": round(float(np.percentile(sc, 10)), 3)}
        json.dump(dict(res, rows=[round(v, 3) for v in sc]), open(d / "quality.json", "w"))
        print(d.parent.name, d.name, res, flush=True)


# ---------------------------------------------------------------- 报告 ----------------------------------------------------------------

def report(a):
    out, lines = Path(a.out), ["# 离线朗读模型对比\n"]
    for lang in LANGS:
        tab = []
        for e in sorted(p.name for p in out.iterdir() if (p / lang / "synth.json").exists()):
            s = json.load(open(out / e / lang / "synth.json"))
            ls = {p.stem.split("-", 1)[1]: json.load(open(p)) for p in sorted((out / e / lang).glob("listen-*.json"))}
            q = out / e / lang / "quality.json"
            s["utmos"] = json.load(open(q))["utmos"] if q.exists() else "–"
            tab.append((e, s, ls))
        if not tab:
            continue
        asrs = sorted({k for _, _, ls in tab for k in ls})
        lines += [f"\n## {lang}\n", "| 模型 | 句数 | 体积 MB | 内存峰值 MB | 实时率 | 每句秒 | 加载秒 | 语速 | 自然度预测分 | " + " | ".join(f"回听错 {k} %（全对句 %）" for k in asrs) + " |",
                  "|" + " --- |" * (9 + len(asrs))]
        for e, s, ls in sorted(tab, key=lambda t: (lang not in ENGINES.get(t[0], {}).get("now", []), t[0])):
            now = "（现用）" if lang in ENGINES.get(e, {}).get("now", []) else ""
            cells = [f"{ls[k]['err_pct']}（{ls[k]['exact_pct']}）" if k in ls else "–" for k in asrs]
            lines.append(f"| {e}{now} | {s['n']} | {s['mb']} | {s['rss_mb']} | {s['rtf']} | {s['sec_per_sent']} | {s['load_s']} | {s['units_per_s']} | {s['utmos']} | " + " | ".join(cells) + " |")
    Path(a.report).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("pick")
    for c in ("synth", "listen"):
        p = sub.add_parser(c)
        p.add_argument("models")
        p.add_argument("out")
        p.add_argument("--engine", required=True)
        p.add_argument("--lang", required=True)
        p.add_argument("--n", type=int, default=0)
        p.add_argument("--threads", type=int, default=2)
        p.add_argument("--asr", default="")
    p = sub.add_parser("quality")
    p.add_argument("out")
    p.add_argument("--n", type=int, default=0)
    p.add_argument("--threads", type=int, default=4)
    p.add_argument("--redo", action="store_true")
    p.add_argument("--hub", default="")
    p = sub.add_parser("report")
    p.add_argument("out")
    p.add_argument("report")
    a = ap.parse_args()
    {"pick": lambda a: pick(), "synth": synth, "listen": listen, "quality": quality, "report": report}[a.cmd](a)
