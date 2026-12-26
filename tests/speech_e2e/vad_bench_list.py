#!/usr/bin/env python3
"""给 vad_bench.py 做清单：从 speech-e2e 的 conv-<语言> 包（解开后的目录）和整理好的长段（manifest.jsonl，带句子时间）里挑连续说话的录音。

  python3 tests/speech_e2e/vad_bench_list.py --conv 解开的目录（下面是 <语言>/<语言>/manifest.jsonl）--lf 长段 manifest.jsonl --per 6 --out 清单.jsonl
同一段对话（dlg + t0）的句子按原间隔接成约 --seconds 秒一条；没有对话编号的语料，同一语料的长句接起来（句间垫 0.6 秒，句子里的停顿是原样）。
抽样种子固定。
"""
import argparse, json, os, random
from collections import defaultdict


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--conv", default=""); ap.add_argument("--lf", default="")
    ap.add_argument("--per", type=int, default=6); ap.add_argument("--seconds", type=float, default=75)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    rnd = random.Random(20261226)
    out = []
    if a.conv:
        for lang in sorted(os.listdir(a.conv)):
            man = None
            for root, _, files in os.walk(os.path.join(a.conv, lang)):
                if "manifest.jsonl" in files:
                    man = os.path.join(root, "manifest.jsonl")
            if not man:
                continue
            base = os.path.dirname(man)
            rows = [json.loads(l) for l in open(man)]
            groups = defaultdict(list)
            for r in rows:
                if r.get("dlg") and r.get("t0") not in (None, ""):
                    groups[(r["corpus"], r["dlg"])].append(r)
                elif float(r.get("dur") or 0) >= 4:
                    groups[(r["corpus"], "_")].append(r)
            cands = []
            for (corpus, dlg), rs in groups.items():
                if dlg != "_":
                    rs.sort(key=lambda r: float(r["t0"]))
                else:
                    rnd.shuffle(rs)
                cur, tot = [], 0.0
                for r in rs:
                    cur.append(r); tot += float(r["dur"])
                    if tot >= a.seconds:
                        cands.append((corpus, cur)); cur, tot = [], 0.0
            # 各语料轮着挑，免得全是一个语料
            by = defaultdict(list)
            for corpus, cur in cands:
                by[corpus].append(cur)
            for v in by.values():
                rnd.shuffle(v)
            picked, keys = [], sorted(by)
            while len(picked) < a.per and any(by[k] for k in keys):
                for k in keys:
                    if by[k] and len(picked) < a.per:
                        picked.append((k, by[k].pop()))
            for i, (corpus, cur) in enumerate(picked):
                out.append(dict(id=f"{lang}-{corpus}-{i}", lang=lang, corpus=corpus,
                                clips=[dict(wav=os.path.join(base, r["wav"]), t0=r.get("t0"), dur=r["dur"]) for r in cur]))
    if a.lf:
        base = os.path.dirname(os.path.dirname(a.lf))
        rows = [json.loads(l) for l in open(a.lf)]
        by = defaultdict(list)
        for r in rows:
            if r.get("segs") and r["lang"] in ("en", "zh") and not r.get("private_only") and r["id"].startswith("lf-") and "conv" in r["id"]:
                by[r["lang"]].append(r)
        for lang, rs in by.items():
            rnd.shuffle(rs)
            for r in rs[:a.per]:
                out.append(dict(id=r["id"], lang=lang, corpus=r.get("corpus", ""), wav=os.path.join(base, r["path"]),
                                segs=[[s["b"], s["e"]] for s in r["segs"]]))
    with open(a.out, "w") as f:
        for o in out:
            f.write(json.dumps(o, ensure_ascii=False) + "\n")
    print("清单", len(out), "条")


if __name__ == "__main__":
    main()
