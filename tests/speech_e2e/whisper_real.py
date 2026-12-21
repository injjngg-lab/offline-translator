"""D-012L W1：真耳语量尺。用公开的真人耳语录音（同一人同一句也有正常说话版）量 App 识别模型在耳语上的错误率，
并和“正常说话版做成伪耳语”（acoustics.whisperize，成人线整链路 whisper 条件同一个算法）比，回答两件事：
  ① 现在整链路的合成耳语条件能不能代表真耳语（错误率差多少）；
  ② 各识别模型谁最抗耳语（W4），只放大音量（响度归一，W2）有没有用。

来源（fetch 子命令；下不到的写日志跳过，不报错）：
  ears      英语  Meta EARS（github release p001…p107.zip，48 kHz，含 whisper 和 regular 等风格，transcripts.json）CC BY-NC 4.0
  expresso  英语  Meta Expresso（HF ylacombe/expresso，read 部分 style=whisper/default）CC BY-NC 4.0
  aishell6  普通话 AISHELL6-Whisper（HF SMIIP-lab/AISHELL6-Whisper，申请制；仓库 secret HF_TOKEN 有权限才下得到）

  python3 whisper_real.py fetch --src ears --n 20 --out data
  python3 whisper_real.py run --data data --models models --lang en --out wr-en.jsonl
  python3 whisper_real.py report wr-*.jsonl > whisper-real.md
"""
import argparse
import collections
import io
import json
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
SR = 16000
MAX_S = 25.0   # Qwen3-ASR 包 max_total_len=512，单段 >约 40 秒会截；长段（EARS 彩虹段落、即兴）跳过


def to16k(x, sr):
    from scipy.signal import resample_poly
    from math import gcd
    x = np.asarray(x, dtype=np.float32)
    if x.ndim > 1:
        x = x.mean(axis=1)
    if sr != SR:
        g = gcd(int(sr), SR)
        x = resample_poly(x, SR // g, int(sr) // g).astype(np.float32)
    return x


def save(path, x):
    import soundfile as sf
    path.parent.mkdir(parents=True, exist_ok=True)
    sf.write(str(path), x, SR, subtype="PCM_16")


# ---------------------------------------------------------------- 下载
def fetch_ears(out: Path, n):
    import soundfile as sf
    tr = json.loads(subprocess.run(["curl", "-fsSL", "--retry", "3",
                                    "https://raw.githubusercontent.com/facebookresearch/ears_dataset/main/transcripts.json"],
                                   capture_output=True, check=True).stdout)
    print(f"EARS transcripts.json {len(tr)} 条，例：{list(tr.items())[:3]}", flush=True)
    rows = []
    for k in range(1, n + 1):
        spk = f"p{k:03d}"
        z = out / f"{spk}.zip"
        r = subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", str(z),
                            f"https://github.com/facebookresearch/ears_dataset/releases/download/dataset/{spk}.zip"])
        if r.returncode:
            print(f"  {spk} 下载失败", flush=True)
            continue
        with zipfile.ZipFile(z) as zf:
            names = [m for m in zf.namelist() if m.endswith(".wav")]
            if k == 1:
                print("  文件名例：", names[:60], flush=True)
            for m in names:
                base = Path(m).stem
                low = base.lower()
                if "whisper" in low:
                    style = "whisper"
                elif re.search(r"(regular|default|normal)", low):
                    style = "normal"
                else:
                    continue
                key = re.sub(r"_?(whisper|regular|default|normal)", "", base, flags=re.I)
                text = tr.get(key) or tr.get(base)
                if not text:
                    continue
                x, sr = sf.read(io.BytesIO(zf.read(m)), dtype="float32")
                x = to16k(x, sr)
                if len(x) / SR > MAX_S:
                    continue
                p = out / "ears" / spk / f"{base}.wav"
                save(p, x)
                rows.append({"id": f"ears-{spk}-{base}", "lang": "en", "src": "ears", "spk": spk, "style": style,
                             "pair": f"{spk}-{key}", "text": text, "wav": str(p.relative_to(out))})
        z.unlink()
        print(f"  {spk}: 累计 {len(rows)} 条", flush=True)
    return rows


def fetch_expresso(out: Path, n):
    from datasets import load_dataset
    ds = load_dataset("ylacombe/expresso", split="train", streaming=True)
    rows, seen = [], collections.Counter()
    for i, it in enumerate(ds):
        if i >= 30000 or (len(seen) >= 8 and min(seen.values()) >= n):
            break
        if i == 0:
            print("  Expresso 字段：", {k: (v if k != "audio" else "…") for k, v in it.items()}, flush=True)
        st = str(it.get("style", ""))
        style = "whisper" if "whisper" in st else ("normal" if st in ("default", "read", "normal") else None)
        if not style or not it.get("text"):
            continue
        spk = str(it.get("speaker_id", "x"))
        if seen[(spk, style)] >= n:
            continue
        a = it["audio"]
        x = to16k(a["array"], a["sampling_rate"])
        if len(x) / SR > MAX_S:
            continue
        seen[(spk, style)] += 1
        base = f"{spk}-{style}-{seen[(spk, style)]:04d}"
        p = out / "expresso" / f"{base}.wav"
        save(p, x)
        rows.append({"id": f"expresso-{base}", "lang": "en", "src": "expresso", "spk": spk, "style": style,
                     "pair": f"{spk}-{it['text'].strip().lower()}", "text": it["text"], "wav": str(p.relative_to(out))})
    print(f"  Expresso {len(rows)} 条 {dict(seen)}", flush=True)
    return rows


def fetch_aishell6(out: Path, n):
    """AISHELL6-Whisper（申请制）：仓库里 text_sentence（转写）、w2n.txt（耳语↔正常对照？）、test.tar.gz（音频，可能带视频）。
    第一次探路已知文件名；这里先打印小文件开头和压缩包成员名，再按通用规则解析：
    文件名/路径带 whisper|_w_ 等算耳语，normal|_n_ 等算正常；w2n.txt 每行两列时左列当耳语、右列当正常。"""
    import tarfile
    from huggingface_hub import HfApi, hf_hub_download
    repo = "SMIIP-lab/AISHELL6-Whisper"
    try:
        info = HfApi().dataset_info(repo, files_metadata=True)
    except Exception as e:   # 申请制：没批准就 401/403
        print(f"  AISHELL6-Whisper 拿不到（多半没申请/没批准）：{type(e).__name__} {str(e)[:200]}", flush=True)
        return []
    sizes = {f.rfilename: f.size for f in info.siblings}
    print("  文件大小：", {k: f"{(v or 0) / 1e6:.0f} MB" for k, v in sizes.items()}, flush=True)
    small = {}
    for fn in ("text_sentence", "w2n.txt", "AISHELL6-Whisper_info.csv"):
        try:
            pth = hf_hub_download(repo, fn, repo_type="dataset")
            lines = Path(pth).read_text(encoding="utf-8", errors="replace").splitlines()
            small[fn] = lines
            print(f"  {fn} {len(lines)} 行，开头：{lines[:8]}", flush=True)
        except Exception as e:
            print(f"  {fn} 下载失败：{type(e).__name__} {str(e)[:200]}", flush=True)
            if fn == "text_sentence":
                return []
    text = {}
    for l in small.get("text_sentence", []):
        k, _, t = l.strip().partition(" ")
        if not t:
            k, _, t = l.strip().partition("\t")
        if t:
            text[k.strip()] = t.strip()
    wset, nset = set(), set()
    for l in small.get("w2n.txt", []):
        c = l.split()
        if len(c) == 2:
            wset.add(c[0]); nset.add(c[1])
    if (sizes.get("test.tar.gz") or 0) > 30e9:
        print("  test.tar.gz 太大，跳过", flush=True)
        return []
    pth = hf_hub_download(repo, "test.tar.gz", repo_type="dataset")
    import soundfile as sf
    rows, shown = [], 0
    cnt = collections.Counter()
    with tarfile.open(pth, "r|gz") as tf:
        for m in tf:
            if shown < 60:
                print("   成员：", m.name, m.size, flush=True)
                shown += 1
            if not m.isfile() or not m.name.lower().endswith((".wav", ".flac")):
                continue
            stem = Path(m.name).stem
            low = m.name.lower()
            if stem in wset or re.search(r"whisper|[/_-]w[/_-]|_w$", low):
                style = "whisper"
            elif stem in nset or re.search(r"normal|[/_-]n[/_-]|_n$", low):
                style = "normal"
            else:
                style = "unknown"
            t = text.get(stem)
            if t is None:   # 去掉末尾的风格/通道标记再找
                for cand in (re.sub(r"[_-][a-z]+$", "", stem, flags=re.I), re.sub(r"^[a-z]+[_-]", "", stem, flags=re.I)):
                    if cand in text:
                        t = text[cand]
                        break
            if t is None or cnt[style] >= n * 40:
                continue
            x, sr = sf.read(io.BytesIO(tf.extractfile(m).read()), dtype="float32")
            x = to16k(x, sr)
            if len(x) / SR > MAX_S:
                continue
            cnt[style] += 1
            p = out / "aishell6" / f"{stem}.wav"
            save(p, x)
            spk = re.split(r"[_-]", stem)[0]
            rows.append({"id": f"aishell6-{stem}", "lang": "zh", "src": "aishell6", "spk": spk, "style": style,
                         "pair": t, "text": t, "wav": str(p.relative_to(out))})
    print(f"  AISHELL6 解析：{dict(cnt)}", flush=True)
    return [r for r in rows if r["style"] != "unknown"]


def cmd_fetch(a):
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    f = {"ears": fetch_ears, "expresso": fetch_expresso, "aishell6": fetch_aishell6}[a.src]
    try:
        rows = f(out, a.n)
    except Exception as e:
        print(f"{a.src} 失败：{type(e).__name__} {e}", flush=True)
        rows = []
    with open(out / f"manifest-{a.src}.jsonl", "w", encoding="utf-8") as fo:
        for r in rows:
            fo.write(json.dumps(r, ensure_ascii=False) + "\n")
    print(f"{a.src}: {len(rows)} 条，耳语 {sum(r['style'] == 'whisper' for r in rows)}", flush=True)


# ---------------------------------------------------------------- 识别
MODELS = {   # 语言 → App 里这种语言会用到的识别模型（标准档/高质量档/安静时/候选）
    "en": ["sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17", "voxnexus-en",
           "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8", "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25"],
    "zh": ["sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17", "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25",
           "sv-zh-w5"],   # sv-zh-w5：W5 Kaggle 微调的 SenseVoice（run-whisper.txt 写 ft=<产物名> 时才下，目录不在就跳过）
}


def loudnorm(x, target_db=-23.0):
    """W2：只放大不降噪——把说话部分（帧能量前 30%）的均方根拉到 target_db dBFS，限幅防削波"""
    n = len(x) // 400
    if n < 5:
        return x
    e = np.sort((x[:n * 400].reshape(n, 400) ** 2).mean(axis=1))
    rms = np.sqrt(e[int(n * 0.7):].mean() + 1e-12)
    g = 10 ** (target_db / 20) / rms
    y = x * g
    pk = np.abs(y).max()
    return (y / pk * 0.99).astype(np.float32) if pk > 0.99 else y.astype(np.float32)


def cmd_run(a):
    import soundfile as sf
    import app_chain as ac
    import acoustics
    import e2e_bench as eb
    data = Path(a.data)
    rows = [json.loads(l) for f in sorted(data.glob("manifest-*.jsonl")) for l in open(f, encoding="utf-8")]
    rows = [r for r in rows if r["lang"] == a.lang]
    if a.limit:   # 每个来源×风格最多 limit 条（成对的优先）
        g = collections.defaultdict(list)
        for r in rows:
            g[(r["src"], r["style"])].append(r)
        rows = [r for v in g.values() for r in v[:a.limit]]
    names = [m for m in MODELS[a.lang] if (Path(a.models) / m).exists()]
    print(f"{len(rows)} 条，模型 {names}", flush=True)
    recs = {m: ac.build_recognizer(Path(a.models) / m, a.lang) for m in names}
    rng = np.random.default_rng(12)
    # 第二轮（W2/W7）：真机耳语难在“轻声 + 话筒底噪”。WR_NOISE="15,10" 给每句叠话筒底噪（整链路 whisper 条件同款 mic_noise）
    # 到这些信噪比，再比降噪：GTCRN 全量 / 只混 30%（调研：降噪强度约 25–30% 才不伤识别）
    snrs = [float(v) for v in os.environ.get("WR_NOISE", "").split(",") if v]
    loud = os.environ.get("WR_LOUD", "1") != "0"
    dn = None
    if snrs and (Path(a.models) / "_denoise" / "gtcrn_simple.onnx").exists():
        import hims_asr
        dn = hims_asr.build_denoiser(Path(a.models), "gtcrn")
    with open(a.out, "w", encoding="utf-8") as fo:
        for i, r in enumerate(rows):
            x, _ = sf.read(str(data / r["wav"]), dtype="float32")
            variants = {"orig": x}
            if loud:
                variants["loudnorm"] = loudnorm(x)
            if r["style"] == "normal":   # 正常说话版 → 伪耳语（整链路 whisper 条件同算法，不加底噪，和安静录音棚的真耳语对齐）
                w = acoustics.whisperize(x / (np.abs(x).max() + 1e-9) * 0.5, rng).astype(np.float32)
                variants["pseudo"] = w
                if loud:
                    variants["pseudo_loudnorm"] = loudnorm(w)
            for db in snrs:
                y = acoustics._mix(x, acoustics.mic_noise(len(x), rng), db).astype(np.float32)
                tag = f"n{int(db)}"
                variants[tag] = y
                if dn is not None:
                    import hims_asr
                    z = hims_asr.denoise(dn, y)[:len(y)]
                    z = np.pad(z, (0, len(y) - len(z)))
                    variants[tag + "_g30"] = (0.3 * z + 0.7 * y).astype(np.float32)
                    if r["style"] == "whisper":
                        variants[tag + "_g100"] = z
            lv = ac.estimate_levels(x)
            out = {k: r[k] for k in ("id", "src", "spk", "style", "pair", "text")}
            out.update(lang=a.lang, dur=round(len(x) / SR, 2), snr=ac.estimate_snr(x), lv=lv, res={})
            rt = eb.norm_tokens(r["text"], a.lang)
            for m, rec in recs.items():
                for v, y in variants.items():
                    hyp = ac.post(ac.decode(rec, y)[0], a.lang, m)
                    ht = eb.norm_tokens(hyp, a.lang)
                    d, ins, s = eb.edit_ops(rt, ht)
                    out["res"][f"{m}|{v}"] = {"hyp": hyp, "err": d + ins + s, "n": len(rt), "empty": not ht}
            fo.write(json.dumps(out, ensure_ascii=False) + "\n")
            if i % 50 == 0:
                print(f"  {i}/{len(rows)}", flush=True)


FEATS = {"vr": {}, "vr_lp400": {"lp": 400}, "vr_lp600": {"lp": 600}, "band300": {"lp": 300, "band": True}}


def feats(ac, y):
    return {k: ac.voiced_ratio(y, **kw) for k, kw in FEATS.items()}


def cmd_feat(a):
    """W3：只算“有音高帧占比”（app_chain.voiced_ratio），不识别——真耳语/正常（含叠底噪）+ 整链路录音各声学条件，
    看能不能把耳语和正常说话（尤其外放/嘈杂）分开。"""
    import random
    import soundfile as sf
    import app_chain as ac
    import acoustics
    from e2e_bench import load_items, read_wav
    rng = np.random.default_rng(7)
    out = open(a.out, "w", encoding="utf-8")
    data = Path(a.data)
    rows = [json.loads(l) for f in sorted(data.glob("manifest-*.jsonl")) for l in open(f, encoding="utf-8")]
    g = collections.defaultdict(list)
    for r in rows:
        g[(r["src"], r["style"])].append(r)
    for (src, st), lst in g.items():
        for r in lst[:a.limit or None]:
            x, _ = sf.read(str(data / r["wav"]), dtype="float32")
            vs = {"orig": x, "n15": acoustics._mix(x, acoustics.mic_noise(len(x), rng), 15),
                  "n10": acoustics._mix(x, acoustics.mic_noise(len(x), rng), 10)}
            if st == "normal":
                vs["pseudo"] = acoustics.whisperize(x / (np.abs(x).max() + 1e-9) * 0.5, rng)
            for v, y in vs.items():
                out.write(json.dumps({"set": f"{src}:{st}", "var": v, "lang": r["lang"], **feats(ac, y)}) + "\n")
    if a.e2e and Path(a.e2e).exists():
        for lang in a.e2e_langs.split(","):
            items = load_items(Path(a.e2e), lang, 0)
            random.Random(3).shuffle(items)
            items = items[:a.e2e_n]
            pool = [read_wav(x["wav_path"]) for x in items[:40]]
            for it in items:
                wav = read_wav(it["wav_path"])
                for cond in ("clean", "phone", "noisy", "close", "muffled", "whisper"):
                    if cond in ("close", "muffled", "whisper") and it["source"] != "synth":
                        continue
                    x, _ = acoustics.apply_meta(wav, cond, it["id"], pool)
                    out.write(json.dumps({"set": f"e2e-{lang}:{it['source']}", "var": cond, "lang": lang, **feats(ac, x)}) + "\n")
            print(f"  e2e {lang} {len(items)} 句", flush=True)
    out.close()


def cmd_feat_report(a):
    rows = [json.loads(l) for f in a.files for l in open(f, encoding="utf-8")]
    L = ["# 有音高帧占比：耳语判断（D-012L W3）", "", "每组：句数、特征中位数/10%/90% 分位、低于各门槛（=判成耳语）的比例 %。"]
    for fk in [k for k in FEATS if any(k in r for r in rows)]:
        g = collections.defaultdict(list)
        for r in rows:
            if r.get(fk) is not None:
                g[(r["set"], r["var"])].append(r[fk])
        allv = np.array([v for xs in g.values() for v in xs])
        ths = [round(float(t), 4) for t in np.unique(np.percentile(allv, [5, 10, 15, 20, 25, 30, 40]))]
        L += ["", f"## {fk}", "", "| 组 | 条件 | 句数 | 中位 | 10% | 90% | " + " | ".join(f"<{t}" for t in ths) + " |",
              "|---|---|---|---|---|---|" + "---|" * len(ths)]
        for (st, v), xs in sorted(g.items()):
            xs = np.array(xs)
            L.append(f"| {st} | {v} | {len(xs)} | {np.median(xs):.3f} | {np.percentile(xs, 10):.3f} | {np.percentile(xs, 90):.3f} | "
                     + " | ".join(f"{100 * (xs < t).mean():.1f}" for t in ths) + " |")
    print("\n".join(L))


# ---------------------------------------------------------------- 报告
SHORT = {"sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17": "SenseVoice", "voxnexus-en": "VoxNexus-en",
         "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8": "Parakeet", "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25": "Qwen3-ASR"}


def cmd_report(a):
    rows = [json.loads(l) for f in a.files for l in open(f, encoding="utf-8")]
    L = ["# 真耳语量尺（D-012L W1）", "",
         "错误率 %（英语按词、普通话按字）；括号里是整句没识别出字的比例 %。",
         "真耳语 = 录音里本人耳语；正常 = 同一批人正常说话；伪耳语 = 正常说话版用整链路 whisper 条件的算法做成耳语（不加底噪）。",
         "+响度归一 = 识别前只把说话音量拉到 −23 dBFS（W2，不降噪）。", ""]
    summ = {}
    for lang in sorted({r["lang"] for r in rows}):
        R = [r for r in rows if r["lang"] == lang]
        models = sorted({k.split("|")[0] for r in R for k in r["res"]}, key=lambda m: list(SHORT).index(m) if m in SHORT else 9)
        for src in sorted({r["src"] for r in R}):
            S = [r for r in R if r["src"] == src]
            NAME = {"orig": "", "loudnorm": "+响度归一", "pseudo": "→伪耳语", "pseudo_loudnorm": "→伪耳语+响度归一"}

            def vname(v):
                if v in NAME:
                    return NAME[v]
                m_ = re.match(r"n(\d+)(?:_g(\d+))?$", v)
                return f"+底噪{m_.group(1)}dB" + (f"+降噪{m_.group(2)}%" if m_.group(2) else "") if m_ else v
            order = lambda v: (0 if v in NAME else 1, list(NAME).index(v) if v in NAME else -int(re.sub(r"\D.*", "", v[1:]) or 0), v)
            cols = []
            for st, lab in (("whisper", "真耳语"), ("normal", "正常")):
                vs = sorted({k.split("|")[1] for r in S if r["style"] == st for k in r["res"]}, key=order)
                cols += [(lab + vname(v), st, v) for v in vs]
            nw, nn = sum(r["style"] == "whisper" for r in S), sum(r["style"] == "normal" for r in S)
            L += [f"## {lang} · {src}（真耳语 {nw} 句、正常 {nn} 句）", "",
                  "| 模型 | " + " | ".join(c[0] for c in cols) + " |", "|---|" + "---|" * len(cols)]
            for m in models:
                cells = []
                for name, st, v in cols:
                    xs = [r["res"].get(f"{m}|{v}") for r in S if r["style"] == st]
                    xs = [x for x in xs if x]
                    if not xs:
                        cells.append("—")
                        continue
                    e = 100 * sum(x["err"] for x in xs) / max(1, sum(x["n"] for x in xs))
                    em = 100 * sum(x["empty"] for x in xs) / len(xs)
                    cells.append(f"{e:.1f}（{em:.1f}）")
                    summ.setdefault(lang, {}).setdefault(src, {}).setdefault(SHORT.get(m, m), {})[name] = round(e, 2)
                L.append(f"| {SHORT.get(m, m)} | " + " | ".join(cells) + " |")
            lv = [r["lv"] for r in S if r.get("lv")]
            for st in ("whisper", "normal"):
                v = [r["lv"] for r in S if r["style"] == st and r.get("lv")]
                s = [r["snr"] for r in S if r["style"] == st and r.get("snr") is not None]
                if v:
                    L.append(f"\n{st}：说话电平中位 {np.median([x[0] for x in v]):.1f} dBFS、底噪中位 {np.median([x[1] for x in v]):.1f} dBFS、"
                             f"信噪比中位 {np.median(s):.1f} dB")
            L.append("")
    print("\n".join(L))
    if a.json:
        Path(a.json).write_text(json.dumps(summ, ensure_ascii=False, indent=1), encoding="utf-8")


def main():
    p = argparse.ArgumentParser()
    sp = p.add_subparsers(dest="cmd", required=True)
    f = sp.add_parser("fetch")
    f.add_argument("--src", required=True)
    f.add_argument("--n", type=int, default=20)
    f.add_argument("--out", default="data")
    r = sp.add_parser("run")
    r.add_argument("--data", default="data")
    r.add_argument("--models", default="models")
    r.add_argument("--lang", default="en")
    r.add_argument("--limit", type=int, default=0)
    r.add_argument("--out", required=True)
    fe = sp.add_parser("feat")
    fe.add_argument("--data", default="data")
    fe.add_argument("--limit", type=int, default=0)
    fe.add_argument("--e2e", default="")
    fe.add_argument("--e2e-langs", default="zh,en")
    fe.add_argument("--e2e-n", type=int, default=300)
    fe.add_argument("--out", required=True)
    fr = sp.add_parser("feat_report")
    fr.add_argument("files", nargs="+")
    rp = sp.add_parser("report")
    rp.add_argument("files", nargs="+")
    rp.add_argument("--json")
    a = p.parse_args()
    {"fetch": cmd_fetch, "run": cmd_run, "report": cmd_report, "feat": cmd_feat, "feat_report": cmd_feat_report}[a.cmd](a)


if __name__ == "__main__":
    main()
