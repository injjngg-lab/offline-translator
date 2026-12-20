#!/usr/bin/env python3
"""D-017：去重的大字幕误触发量尺（英语为主，其他语言也能用）。

旧量尺（finetune.py 的字幕流）是字幕第 4–10 万句（6 万句），英语只有 17478 句不同，一段电影台词重复几十次，
一处误触发能算成几十句（D-014 asr4“来根烟 butt”）。新量尺：从没进过训练和旧量尺的位置（默认第 10 万句起）往后取，
同一句（连同前两句上文）只留第一次，凑够 --n 句不同的；床戏附近（词表认定的句子前后 30 句）照旧标出来不算。
每句按真实前两句上文打分（App 同一份 intimacy_cli），按给定 q2/q4 校准，写成和旧量尺同格式的 stream-<语言>.npy/.json，
数误触发的程序不用改。

用法：python3 tests/bench/intimacy/stream_dedup.py --neg /tmp/neg --lang en --n 120000 --out /tmp/sd \\
        --cli build-host/intimacy_cli --model 模型.gguf --head head.json --q2 .. --q4 .. [--tag pair3]
      原始分按 --tag 缓存（raw-<tag>.npy），换校准值不用重打。
"""
import argparse
import json
import subprocess
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import adult_lexicon as al  # noqa: E402

NEAR = 30
CTX = 2


def build(neg, lang, start, n):
    subs = []
    with open(Path(neg) / "osub" / f"{lang}.txt", encoding="utf-8", errors="replace") as f:
        for l in f:
            l = " ".join(l.split())
            if l:
                subs.append(l)
    seed = np.fromiter((al.is_adult(t, lang) for t in subs[max(0, start - NEAR):]), bool)
    far = np.ones(len(subs), bool)
    for i in np.flatnonzero(seed) + max(0, start - NEAR):
        far[max(0, i - NEAR):i + NEAR + 1] = False
    seen, text, ctx, seedz = set(), [], [], []
    for i in range(start, len(subs)):
        c = tuple(subs[max(0, i - CTX):i])
        if subs[i] in seen:   # 同一句台词只留第一次（不论上文），重复的电影片段只算一次
            continue
        seen.add(subs[i])
        text.append(subs[i]); ctx.append(list(c)); seedz.append(not far[i])
        if len(text) >= n:
            break
    return text, ctx, seedz


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--neg", required=True)
    ap.add_argument("--lang", default="en")
    ap.add_argument("--start", type=int, default=100000, help="从第几句字幕起取（默认跳过训练区 4 万 + 旧量尺 6 万）")
    ap.add_argument("--n", type=int, default=120000)
    ap.add_argument("--out", required=True)
    ap.add_argument("--cli")
    ap.add_argument("--model")
    ap.add_argument("--head")
    ap.add_argument("--q2", type=float)
    ap.add_argument("--q4", type=float)
    ap.add_argument("--tag", default="model")
    ap.add_argument("--threads", default="2")
    ap.add_argument("--offs", default="", help="逗号分隔的热度扣分（如 0.4,0.3,0.2）：打完分顺便数每十万句误触发（只看打分模型分的跨句热度，同 D-014 本机口径）")
    a = ap.parse_args()
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    meta = out / f"items-{a.lang}.json"
    if meta.exists():
        d = json.loads(meta.read_text(encoding="utf-8"))
    else:
        t, c, z = build(a.neg, a.lang, a.start, a.n)
        d = dict(text=t, ctx=c, seedz=z)
        meta.write_text(json.dumps(d, ensure_ascii=False), encoding="utf-8")
    print(f"{a.lang}：{len(d['text'])} 句不同的字幕，床戏附近 {sum(d['seedz'])} 句不算", flush=True)
    if not a.cli:
        return
    rawp = out / f"raw-{a.lang}-{a.tag}.npy"
    if rawp.exists():
        raw = np.load(rawp)
    else:
        inp = "".join("\t".join([t] + c).replace("\n", " ") + "\n" for t, c in zip(d["text"], d["ctx"]))
        r = subprocess.run([a.cli, a.model, a.head, a.threads], input=inp, capture_output=True, text=True, check=True).stdout
        raw = np.array([float(x) for x in r.splitlines()[1:] if x.strip()], np.float32)
        assert len(raw) == len(d["text"])
        np.save(rawp, raw)
    w = out / a.tag
    w.mkdir(exist_ok=True)
    np.save(w / f"stream-{a.lang}.npy", ((raw - a.q2) / (a.q4 - a.q2)).astype(np.float32))
    (w / f"stream-{a.lang}.json").write_text(json.dumps(dict(text=d["text"], seedz=d["seedz"]), ensure_ascii=False), encoding="utf-8")
    print(f"写好 {w}/stream-{a.lang}.npy/.json（数误触发：和旧量尺同一程序）")
    if a.offs:
        count(w, a.lang, [float(x) for x in a.offs.split(",")])


def count(w, lang, offs):
    """每十万句误触发：床戏附近的句子不算、热度清零，其余按 dialogue_entry.heat_step 跨句累加，进入就记一次"""
    sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "adult_dialogue"))
    import dialogue_entry as de  # noqa: E402
    import segment  # noqa: E402
    c = np.load(w / f"stream-{lang}.npy")
    d = json.loads((w / f"stream-{lang}.json").read_text(encoding="utf-8"))
    sz = np.array(d["seedz"], bool)
    units = [segment._len(t.strip(), lang) for t in d["text"]]
    n_all = int((~sz).sum())
    for off in offs:
        h, hits = 0.0, []
        for i, x in enumerate(c):
            if sz[i]:
                h = 0.0
                continue
            h, warm = de.heat_step(h, float(x), False, units[i], off=off)
            if warm:
                hits.append(d["text"][i])
        print(f"off {off}：误触发 {len(hits)}/{n_all}（每十万句 {len(hits) / n_all * 1e5:.1f}，不同的句子 {len(set(hits))}）例：{hits[:5]}")


if __name__ == "__main__":
    main()
