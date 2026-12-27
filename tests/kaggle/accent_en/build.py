"""亚洲口音英语：少量补充训练料（D-014E）。用户 12-25“还是以英语母语为主”→ 总量封顶约 4 小时，只占训练料一成以内。

来源（都能公开下、都只取训练分割；和测试集不重叠）：
  nsc   新加坡 National Speech Corpus 第 5、6 部分口语对话（新加坡开放数据许可）  文字有漏词 → 标签用 2B 的，文字只用来核对
  cv    Common Voice 17 英语训练集里菲律宾/香港/新加坡/马来西亚/中日韩越泰口音（CC0）
  so    speechocean762 成人（中国口音，CC BY 4.0）
用法：python3 tests/kaggle/accent_en/build.py 输出目录 [各来源小时数倍数，快测用 0.05]
"""
import io
import json
import random
import re
import subprocess
import sys
import tarfile
from collections import Counter
from pathlib import Path

import numpy as np
import pyarrow.parquet as pq
import soundfile as sf
from huggingface_hub import HfApi, HfFileSystem
from scipy import signal

OUT = Path(sys.argv[1])
K = float(sys.argv[2]) if len(sys.argv) > 2 else 1.0
(OUT / "wav").mkdir(parents=True, exist_ok=True)
random.seed(20261225)
fs, api = HfFileSystem(), HfApi()
mf = open(OUT / "manifest.jsonl", "w", encoding="utf-8")
tot = Counter()


def put(src, i, x, sr, text, spk, **kw):
    x = x.mean(axis=1) if x.ndim > 1 else x
    if sr != 16000:
        x = signal.resample_poly(x, 16000, sr)
    d = len(x) / 16000
    if not 1.5 <= d <= 20 or len(text.split()) < 3:
        return
    w = f"wav/{src}_{i}.flac"
    sf.write(OUT / w, np.clip(x, -1, 1), 16000, subtype="PCM_16")
    mf.write(json.dumps(dict(id=f"{src}_{i}", wav=w, dur=round(d, 2), text=text, spk=str(spk), src=src, **kw), ensure_ascii=False) + "\n")
    tot[src] += d / 3600


def files(repo, sub):
    fl = [f for f in api.list_repo_files(repo, repo_type="dataset") if f.startswith(sub) and f.endswith(".parquet")]
    random.shuffle(fl)
    return fl


def nsc(hours):
    R = "MERaLiON/Multitask-National-Speech-Corpus-v1"
    for part in ("ASR-PART5-Train/", "ASR-PART6-Train/"):
        name, n = "nsc" + part[8], 0
        for f in files(R, part):
            p = pq.ParquetFile(fs.open(f"datasets/{R}/{f}", block_size=8 << 20))
            for g in random.sample(range(p.num_row_groups), min(2, p.num_row_groups)):
                for r in p.read_row_group(g).to_pylist():
                    t = r["answer"]
                    if re.search(r"[^\x00-\x7f]", t):   # 夹中文/泰米尔文的不要
                        continue
                    t = re.sub(r"<Speaker\d+>:|\([^)]*\)|[\[\]!]|\S*~", " ", t)
                    x, sr = sf.read(io.BytesIO(r["context"]["bytes"]), dtype="float32")
                    n += 1
                    put(name, f"{n:05d}", x, sr, " ".join(t.split()), f"{name}-{Path(f).stem[:11]}-{g}", exact=False)   # 没给说话人编号，拿“分片”当说话人分开训练和验证
            if tot[name] >= hours / 2:
                break


ASIA = re.compile(r"filipin|hong kong|singapore|malaysia|chinese|china|japan|korea|vietnam|thai|indonesia|taiwan", re.I)


def cv(hours):
    R = "fixie-ai/common_voice_17_0"
    per, n = Counter(), 0
    for f in files(R, "en/train"):
        p = pq.ParquetFile(fs.open(f"datasets/{R}/{f}", block_size=8 << 20))
        for g in range(p.num_row_groups):
            acc = p.read_row_group(g, columns=["accent"]).column(0).to_pylist()
            hit = [i for i, a in enumerate(acc) if a and ASIA.search(a) and not re.search("United States|England", a)]
            if not hit:
                continue
            t = p.read_row_group(g, columns=["audio", "sentence", "client_id", "accent"]).take(hit).to_pylist()
            for r in t:
                if per[r["client_id"]] >= 40:   # 一个人最多 40 句
                    continue
                per[r["client_id"]] += 1
                x, sr = sf.read(io.BytesIO(r["audio"]["bytes"]), dtype="float32")
                n += 1
                put("cv", f"{n:05d}", x, sr, r["sentence"], r["client_id"][:12], accent=r["accent"], exact=True)
        if tot["cv"] >= hours:
            break


def so(hours):
    for h in ("https://openslr.elda.org", "https://openslr.trmal.net"):
        r = subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", "so.tgz", h + "/resources/101/speechocean762.tar.gz"])
        if r.returncode == 0:
            break
    subprocess.run(["tar", "xzf", "so.tgz"], check=True)
    D = Path("speechocean762")

    def rd(f):
        return dict(l.strip().split(None, 1) for l in open(D / "train" / f, encoding="utf-8"))
    t, w, u, age = rd("text"), rd("wav.scp"), rd("utt2spk"), rd("spk2age")
    ks = [k for k in t if int(age[u[k]]) >= 16]
    random.shuffle(ks)
    for k in ks:
        x, sr = sf.read(D / w[k], dtype="float32")
        put("so", k, x, sr, t[k].lower(), u[k], accent="Chinese", exact=True)
        if tot["so"] >= hours:
            break


for fn, h in ((so, 0.8), (nsc, 1.8), (cv, 1.4)):
    try:
        fn(h * K)
    except Exception as e:  # noqa  一个来源读不了不拖垮其余
        print(fn.__name__, "失败：", type(e).__name__, str(e)[:300], flush=True)
    print({k: round(v, 2) for k, v in tot.items()}, flush=True)
mf.close()
json.dump(tot, open(OUT / "stats.json", "w"))
