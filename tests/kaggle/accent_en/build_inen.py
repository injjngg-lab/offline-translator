"""印度口音英语微调料（R115，D-027E，12-29）：equal-ai/conversational_english 训练集（印度人两人电话情景对话，约 4.8 万句、43 小时，人工转写）。

测试只用它的验证集（release speech-e2e accent-en.tar.gz 的 inen_call），这里按 episode_id 再排一遍验证集的对话，保证不重叠。
Svarah、Common Voice 印度口音都只当测试，不进训练。
用法：python3 tests/kaggle/accent_en/build_inen.py 输出目录 [份数上限，快测用 1] → 输出目录/part{0,1}/（manifest.jsonl + wav/），按分片分两份，单个包不超 2 GB
"""
import io
import json
import re
import sys
from collections import Counter
from pathlib import Path

import numpy as np
import pyarrow.parquet as pq
import soundfile as sf
from huggingface_hub import HfApi, HfFileSystem
from scipy import signal

OUT = Path(sys.argv[1])
LIMIT = int(sys.argv[2]) if len(sys.argv) > 2 else 99
R = "equal-ai/conversational_english"
fs, api = HfFileSystem(), HfApi()
fl = sorted(f for f in api.list_repo_files(R, repo_type="dataset") if f.endswith(".parquet"))
val = [f for f in fl if "/validation" in f]
train = [f for f in fl if "/train" in f][:LIMIT]


def pf(f):
    return pq.ParquetFile(fs.open(f"datasets/{R}/{f}", block_size=8 << 20))


val_eps = set()
for f in val:
    val_eps |= set(pf(f).read(columns=["episode_id"]).column(0).to_pylist())
print("验证集对话数", len(val_eps), flush=True)
tot, drop = Counter(), Counter()
for k, f in enumerate(train):
    part = OUT / f"part{k * 2 // max(1, len(train))}"
    (part / "wav").mkdir(parents=True, exist_ok=True)
    mf = open(part / "manifest.jsonl", "a", encoding="utf-8")
    p = pf(f)
    for g in range(p.num_row_groups):
        for r in p.read_row_group(g).to_pylist():
            t = " ".join((r["sentence"] or "").split())
            if r["episode_id"] in val_eps:
                drop["和验证集同一段对话"] += 1
                continue
            if not re.search(r"[A-Za-z]", t) or re.search(r"[^\x00-\x7f]|[\[\]<>{}]", t):
                drop["没字或带标记"] += 1
                continue
            x, sr = sf.read(io.BytesIO(r["audio"]["bytes"]), dtype="float32")
            x = x.mean(axis=1) if x.ndim > 1 else x
            if sr != 16000:
                x = signal.resample_poly(x, 16000, sr).astype(np.float32)
            d = len(x) / 16000
            if not 0.6 <= d <= 20:
                drop["太短或太长"] += 1
                continue
            sid = f"inen_{r['episode_id']}_{r['segment_id']}"
            w = f"wav/{sid}.flac"
            sf.write(part / w, np.clip(x, -1, 1), 16000, subtype="PCM_16")
            mf.write(json.dumps(dict(id=sid, wav=w, dur=round(d, 2), text=t, spk=r["episode_id"], src="inen_train",
                                     gender=(r.get("gender") or "").lower(), l1=r.get("language"), exact=True), ensure_ascii=False) + "\n")
            tot[part.name] += d / 3600
            tot["句数"] += 1
    mf.close()
    print(f, {k_: round(v, 2) for k_, v in tot.items()}, dict(drop), flush=True)
json.dump(dict(hours={k_: round(v, 2) for k_, v in tot.items()}, drop=drop), open(OUT / "stats.json", "w"), ensure_ascii=False)
