"""亚洲口音英语训练语料：先看能不能公开下、有多少、长什么样，各取一小份样本（D-014E，12-25）。

只在云端跑（本机连不上 HF）：conv-fetch.yml 手动触发，mode=accent-probe。产物：stats.json、samples/<语料>/*.wav + manifest.jsonl。
样本拿回本机用 App 的识别模型核对“文字对不对得上”，够好的才进训练料。
"""
import io
import json
import random
import sys
import time
from collections import Counter
from pathlib import Path

import pyarrow.parquet as pq
import soundfile as sf
from huggingface_hub import HfApi, HfFileSystem

OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "accent-probe")
random.seed(20261225)
api, fs = HfApi(), HfFileSystem()
stats = {}


def info(repo):
    try:
        i = api.dataset_info(repo, files_metadata=False)
        return dict(gated=i.gated, license=(i.card_data or {}).get("license"), n_files=len(i.siblings))
    except Exception as e:  # noqa
        return dict(error=f"{type(e).__name__}: {str(e)[:200]}")


def shards(repo, sub):
    fl = [f for f in api.list_repo_files(repo, repo_type="dataset") if f.startswith(sub) and f.endswith(".parquet")]
    if not fl:   # 不是 parquet 原件的，用 HF 自动转的
        fl = []
    return sorted(fl)


def audio_bytes(v):
    return v.get("bytes") if isinstance(v, dict) else None


def sample(name, repo, sub, text_key, audio_key, meta=(), n_shards=6, per=12):
    d = OUT / "samples" / name
    d.mkdir(parents=True, exist_ok=True)
    fl = shards(repo, sub)
    st = dict(repo=repo, sub=sub, shards=len(fl))
    if not fl:
        st["error"] = "没有 parquet"
        return st
    pick = sorted(random.sample(fl, min(n_shards, len(fl))))
    durs, k, rows = [], 0, 0
    with open(d / "manifest.jsonl", "w", encoding="utf-8") as mf:
        for f in pick:
            p = pq.ParquetFile(fs.open(f"datasets/{repo}/{f}", block_size=8 << 20))
            rows += p.metadata.num_rows
            st["columns"] = p.schema_arrow.names
            g = random.randrange(p.num_row_groups)
            t = p.read_row_group(g)
            idx = random.sample(range(t.num_rows), min(per, t.num_rows))
            for i in idx:
                r = {c: t.column(c)[i].as_py() for c in t.column_names}
                b = audio_bytes(r[audio_key])
                tx = r[text_key]
                tx = tx if isinstance(tx, str) else json.dumps(tx, ensure_ascii=False)
                try:
                    x, sr = sf.read(io.BytesIO(b), dtype="float32")
                except Exception as e:  # noqa
                    st["bad_audio"] = st.get("bad_audio", 0) + 1
                    continue
                w = f"{name}_{k:03d}.wav"
                sf.write(d / w, x, sr)
                durs.append(len(x) / sr)
                mf.write(json.dumps(dict(id=w[:-4], wav=w, dur=round(len(x) / sr, 2), text=tx, src=f,
                                         **{m: r.get(m) for m in meta}), ensure_ascii=False, default=str) + "\n")
                k += 1
    st.update(rows_est=int(rows / len(pick) * len(fl)), mean_dur=round(sum(durs) / max(1, len(durs)), 2),
              max_dur=round(max(durs or [0]), 1), samples=k)
    st["hours_est"] = round(st["rows_est"] * st["mean_dur"] / 3600, 1)
    return st


def run(name, fn):
    t = time.time()
    try:
        stats[name] = fn()
    except Exception as e:  # noqa
        stats[name] = dict(error=f"{type(e).__name__}: {str(e)[:400]}")
    stats[name]["secs"] = round(time.time() - t)
    print(name, json.dumps(stats[name], ensure_ascii=False, default=str), flush=True)
    OUT.mkdir(exist_ok=True)
    (OUT / "stats.json").write_text(json.dumps(stats, ensure_ascii=False, indent=1, default=str), encoding="utf-8")


def cv_accents():
    """Common Voice 英语训练集各口音多少句（只读 accent 一列，不下声音）"""
    fl = shards("fixie-ai/common_voice_17_0", "en/train")
    c, n = Counter(), 0
    from concurrent.futures import ThreadPoolExecutor

    def one(f):
        t = pq.read_table(fs.open(f"datasets/fixie-ai/common_voice_17_0/{f}", block_size=1 << 20), columns=["accent"])
        return t.column("accent").to_pylist()
    with ThreadPoolExecutor(8) as ex:
        for v in ex.map(one, fl):
            c.update(v)
            n += len(v)
    return dict(shards=len(fl), rows=n, accents=dict(c.most_common(80)))


for r in ("MERaLiON/Multitask-National-Speech-Corpus-v1", "mesolitica/IMDA-STT", "fixie-ai/common_voice_17_0",
          "jml2026/multilingual-accent-speech-v2", "KoelLabs/L2Arctic", "KoelLabs/L2ArcticSpontaneousSplit"):
    run("info:" + r, lambda: info(r))
M = "MERaLiON/Multitask-National-Speech-Corpus-v1"
for p in (3, 4, 5, 6):
    run(f"nsc{p}", lambda: sample(f"nsc{p}", M, f"ASR-PART{p}-Train/", "answer", "context"))
run("silencio_cn", lambda: sample("silencio_cn", "jml2026/multilingual-accent-speech-v2", "english_china/", "transcript", "audio",
                                  ("speaker_id", "mother_tongue", "type_of_script")))
run("cv_accents", cv_accents)
