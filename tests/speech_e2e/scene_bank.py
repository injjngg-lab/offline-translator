#!/usr/bin/env python3
"""场景噪声库（D-001Q / R57，12-22 用户：“有时候在公交车，火车站，地铁，机场，餐厅，商场等环境”）。

现有 noise-bank（noise_bank.py）有公交（DEMAND TBUS、CHiME-3 BUS）、地铁（DEMAND TMETRO）、车站（DEMAND PSTATION）、
餐厅（DEMAND PRESTO/PCAFETER/SCAFE、CHiME-3 CAF）的实录，**缺机场和商场**。这里补 TUT Urban Acoustic Scenes 2018
开发集（Mesaros 等，DCASE 2018；欧洲 6 城实录，每段 10 秒，双耳录音转单声道）：airport、shopping_mall、metro_station、
bus、metro、tram、street_traffic、public_square、street_pedestrian、park。HF 转存 wetdog/TUT-urban-acoustic-scenes-2018-development
（parquet，许可按原数据集：仅研究用，只进测试/训练，不随 App 发）。

只在 GitHub Actions 里跑（本地容器拦 huggingface.co）。产物 scene/{tut_<场景>}/*.flac + scene/manifest.jsonl（同 noise-bank 格式），
打包 scene-bank.tar.gz 传 release speech-e2e；acoustics.py 用环境变量 SCENE_BANK 读，和 noise-bank 合起来按场景取噪声。
用法：python3 scene_bank.py --out scene
"""
import argparse
import collections
import io
import json
import os
import random

import numpy as np
import soundfile as sf

SR = 16000
REPO = "wetdog/TUT-urban-acoustic-scenes-2018-development"
PER_SCENE_MAX_S = 20 * 60   # 每个场景最多 20 分钟
SEG_CLIPS = 4               # 4 段 10 秒拼一段 40 秒（同一城市同一地点优先，听感连贯）


def to16k(x, sr):
    if x.ndim > 1:
        x = x.mean(axis=1)
    if sr != SR:
        from scipy import signal
        x = signal.resample_poly(x, SR, sr)
    return x.astype(np.float32)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="scene")
    a = ap.parse_args()
    from huggingface_hub import HfApi, hf_hub_download
    import pyarrow.parquet as pq
    api = HfApi()
    files = [f for f in api.list_repo_files(REPO, repo_type="dataset") if f.endswith(".parquet")]
    rev = None
    if not files:   # 只有自动转换的 parquet 分支
        rev = "refs/convert/parquet"
        files = [f for f in api.list_repo_files(REPO, repo_type="dataset", revision=rev) if f.endswith(".parquet")]
    print(f"parquet {len(files)} 个", flush=True)
    random.Random(20261222).shuffle(files)
    by = collections.defaultdict(list)   # 场景 -> [(地点, 音频)]
    secs = collections.Counter()
    for f in files:
        p = hf_hub_download(REPO, f, repo_type="dataset", revision=rev)
        t = pq.read_table(p)
        cols = t.column_names
        lab = next(c for c in cols if "scene" in c)
        loc = next((c for c in cols if c in ("identifier", "location", "id")), None)
        for i in range(t.num_rows):
            sc = str(t[lab][i].as_py())
            if secs[sc] >= PER_SCENE_MAX_S:
                continue
            au = t["audio"][i].as_py()
            b = au.get("bytes") if isinstance(au, dict) else None
            if not b:
                continue
            x, sr = sf.read(io.BytesIO(b), dtype="float32")
            x = to16k(x, sr)
            by[sc].append((str(t[loc][i].as_py()) if loc else "", x))
            secs[sc] += len(x) / SR
        print(f"  {f}：{dict(secs)}", flush=True)
        if all(v >= PER_SCENE_MAX_S for v in secs.values()) and len(secs) >= 10:
            break
    rows = []
    for sc, xs in by.items():
        xs.sort(key=lambda z: z[0])
        cat = f"tut_{sc}"
        os.makedirs(os.path.join(a.out, cat), exist_ok=True)
        for k in range(0, len(xs) - SEG_CLIPS + 1, SEG_CLIPS):
            seg = np.concatenate([z[1] for z in xs[k:k + SEG_CLIPS]])
            if float(np.sqrt(np.mean(seg ** 2))) < 1e-4:
                continue
            seg = (seg / (np.abs(seg).max() + 1e-9) * 0.7).astype(np.float32)
            rel = f"{cat}/tut18_{k // SEG_CLIPS:03d}.flac"
            sf.write(os.path.join(a.out, rel), seg, SR, format="FLAC", subtype="PCM_16")
            rows.append(dict(cat=cat, src="tut18-" + sc, file=rel, dur=round(len(seg) / SR, 2),
                             license="TUT Urban Acoustic Scenes 2018（研究用）", note=f"TUT 2018 dev {sc}"))
    with open(os.path.join(a.out, "manifest.jsonl"), "w", encoding="utf-8") as fo:
        for r in rows:
            fo.write(json.dumps(r, ensure_ascii=False) + "\n")
    st = collections.Counter()
    for r in rows:
        st[r["cat"]] += r["dur"]
    md = ["# 场景噪声库（TUT 2018）", "", "| 场景 | 段数 | 分钟 |", "|---|---|---|"]
    md += [f"| {c} | {sum(1 for r in rows if r['cat'] == c)} | {s / 60:.1f} |" for c, s in sorted(st.items())]
    open(os.path.join(a.out, "stats.md"), "w", encoding="utf-8").write("\n".join(md) + "\n")
    print("\n".join(md))


if __name__ == "__main__":
    main()
