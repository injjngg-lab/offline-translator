#!/usr/bin/env python3
"""从公开语料的 parquet 里抽一小份带口音的真人录音，做成 hims_asr.py bench --data 能吃的目录（R98：口音单列一栏，方言不算）。
每个说话人最多 --per-spk 句，1–20 秒，固定随机种子；繁体转简体。D-035L 用过的来源（Hugging Face，都不用登录）：
  CAiRE/ASCEND（香港等地的普通话对话，language=zh / mixed）、Common Voice zh-TW（台湾口音朗读）。
用法：
  python3 tests/speech_e2e/accent_sample.py --out 目录 --lang zh --corpus ascend_zh --n 100 --text transcription \\
      --spk original_speaker_id --where language=zh a.parquet b.parquet
同一个 --out 可以多次追加不同语料。"""
import argparse
import collections
import io
import json
import random
import re
from pathlib import Path


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("files", nargs="+")
    ap.add_argument("--out", required=True)
    ap.add_argument("--lang", required=True)
    ap.add_argument("--corpus", required=True)
    ap.add_argument("--n", type=int, default=100)
    ap.add_argument("--text", required=True, help="文字那一列")
    ap.add_argument("--spk", default="", help="说话人那一列")
    ap.add_argument("--per-spk", type=int, default=8)
    ap.add_argument("--where", default="", help="列=值，只要这些行")
    ap.add_argument("--style", default="conversational")
    ap.add_argument("--min-chars", type=int, default=4)
    a = ap.parse_args()
    import numpy as np
    import pyarrow.parquet as pq
    import soundfile as sf
    from scipy.signal import resample_poly
    cc = None
    if a.lang == "zh":
        from opencc import OpenCC
        cc = OpenCC("t2s")
    root = Path(a.out) / "real" / a.lang
    (root / "wav").mkdir(parents=True, exist_ok=True)
    rows = [r for f in a.files for r in pq.read_table(f).to_pylist()]
    random.Random(3).shuffle(rows)
    col, _, val = a.where.partition("=")
    per, out = collections.Counter(), []
    for r in rows:
        if len(out) >= a.n:
            break
        s = (cc.convert(r[a.text]) if cc else r[a.text]).strip()
        size = len(re.findall("[\u4e00-\u9fff]", s)) if a.lang == "zh" else len(s)
        if size < a.min_chars or "[" in s or (col and str(r[col]) != val):
            continue
        spk = r.get(a.spk) if a.spk else None
        if spk is not None and per[spk] >= a.per_spk:
            continue
        x, sr = sf.read(io.BytesIO(r["audio"]["bytes"]), dtype="float32")
        if x.ndim > 1:
            x = x.mean(1)
        if sr != 16000:
            g = int(np.gcd(sr, 16000))
            x = resample_poly(x, 16000 // g, sr // g)
        if not 1 < len(x) / 16000 < 20:
            continue
        per[spk] += 1
        i = f"{a.lang}-{a.corpus}-{len(out):04d}"
        sf.write(root / f"wav/{i}.wav", x, 16000, subtype="PCM_16")
        out.append(dict(id=i, lang=a.lang, corpus=a.corpus, style=a.style, text=s, zh="", en="",
                        dur=round(len(x) / 16000, 2), wav=f"wav/{i}.wav", refs={}, gender=""))
    with open(root / "manifest.jsonl", "a", encoding="utf-8") as fo:
        fo.writelines(json.dumps(x, ensure_ascii=False) + "\n" for x in out)
    print(f"{a.corpus}：{len(out)} 句，{len(per)} 位说话人")


if __name__ == "__main__":
    main()
