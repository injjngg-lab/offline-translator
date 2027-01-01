"""arm64 上量识别耗时（和手机同类指令集）：同一批录音切好段，逐个模型、1/2/4 线程整段识别，只打印每段耗时统计，不打印文字。
用法：TINYASR_LIB=... python3 tests/ci/tiny_arm.py <语言> <录音目录(manifest.jsonl 所在)> <模型目录> 模型名,模型名 [每语料几句]"""
import collections
import json
import random
import sys
import time
from pathlib import Path

import numpy as np
import soundfile as sf

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "speech_e2e"))
import app_chain as ac  # noqa: E402
import hims_asr as h  # noqa: E402

lang, data, models, keys = sys.argv[1], Path(sys.argv[2]), Path(sys.argv[3]), sys.argv[4].split(",")
per = int(sys.argv[5]) if len(sys.argv) > 5 else 6
by = collections.defaultdict(list)
for line in open(data / "manifest.jsonl", encoding="utf-8"):
    r = json.loads(line)
    by[r["corpus"]].append(r)
rows = [x for v in by.values() for x in random.Random(1).sample(v, min(per, len(v)))]
segs, refs = [], []
for r in rows:
    x, _ = sf.read(data / r["wav"], dtype="float32")
    s = ac.vad_segments(x, str(next(models.rglob("silero_vad.onnx"))))
    segs.append(s)
    refs.append(h.norm_text(r["text"], lang).replace(" ", ""))
sec = sum(len(s) for ss in segs for s in ss) / 16000
print(f"## {lang}：{len(rows)} 句，{sec:.0f} 秒\n\n| 模型 | 线程 | 加载秒 | 实时率 | 每段耗时中位/最长（秒） | 字错误率 |\n|---|---|---|---|---|---|")
from rapidfuzz.distance import Levenshtein  # noqa: E402
for k in keys:
    c = h.C[k]
    for th in (1, 2, 4):
        t = time.time()
        rec = h.Rec(c, models / c["opts"].get("dir", k), lang, th)
        rec.decode(np.zeros(16000, np.float32))
        load, ts, err = time.time() - t, [], 0
        for ss, ref in zip(segs, refs):
            hyp = ""
            for s in ss:
                t = time.time()
                hyp += rec.decode(s)
                ts.append(time.time() - t)
            err += Levenshtein.distance(ref, h.norm_text(hyp, lang).replace(" ", ""))
        print(f"| {k} | {th} | {load:.1f} | {sum(ts) / sec:.3f} | {np.median(ts):.2f} / {max(ts):.2f} | {100 * err / sum(map(len, refs)):.1f} |", flush=True)
        del rec
