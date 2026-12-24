#!/usr/bin/env python3
"""几个识别候选并排比（吃 hims_asr.py bench 的 --out 逐条结果）：只算所有候选都有的句子，按编辑距离统计，
给删/插/替、和对照模型之差的 95% 区间（按句重抽样）、分语料的错误率。
用法：python3 tests/speech_e2e/asr_side_by_side.py --base sv2024-zh 结果1.jsonl 结果2.jsonl [--lang zh] [--drop kespeech]
中文先把数字写法统一（zh_numbers）再比；--drop 列出的语料（如方言）不进“合计”，但分语料一栏照列。"""
import argparse
import collections
import json
import random
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE), str(HERE.parents[0] / "bench")]
import e2e_bench as eb  # noqa: E402
import zh_numbers as zn  # noqa: E402

CONDS = ("clean", "phone", "noisy", "close", "whisper")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("files", nargs="+")
    ap.add_argument("--base", default="", help="对照候选；不写就用第一个文件里的")
    ap.add_argument("--lang", default="zh")
    ap.add_argument("--drop", default="", help="不进合计的语料，逗号分隔")
    ap.add_argument("--boot", type=int, default=400)
    a = ap.parse_args()
    drop = set(filter(None, a.drop.split(",")))
    hyp, meta, cost = collections.defaultdict(dict), {}, collections.defaultdict(lambda: [0.0, 0.0])
    for f in a.files:
        for line in open(f, encoding="utf-8"):
            r = json.loads(line) if line.strip() else {}
            if r.get("type") != "row":
                continue
            k = (r["id"], r["cond"])
            hyp[r["cand"]][k] = r["hyp"]
            meta[k] = (r["corpus"], r["text"])
            cost[r["cand"]][0] += r["asr_s"]
            cost[r["cand"]][1] += r["audio_s"]
    base = a.base or next(iter(hyp))
    keys = sorted(set.intersection(*[set(v) for v in hyp.values()]))
    print(f"对照 {base}；共同 {len(keys)} 条")

    def toks(t):
        return eb.norm_tokens(zn.normalize(t) if a.lang == "zh" else t, a.lang)

    err = {c: {k: (eb.edit_ops(toks(meta[k][1]), toks(hyp[c][k])), len(toks(meta[k][1]))) for k in keys} for c in hyp}

    def rate(c, sel):
        n = max(1, sum(err[c][k][1] for k in sel))
        ops = [sum(err[c][k][0][i] for k in sel) for i in range(3)]
        return 100 * sum(ops) / n, [round(100 * x / n, 1) for x in ops]

    for cond in CONDS:
        sel = [k for k in keys if k[1] == cond and meta[k][0] not in drop]
        if not sel:
            continue
        corpora = sorted({meta[k][0] for k in keys if k[1] == cond})
        print(f"\n== {cond}：{len(sel)} 句   分语料 {corpora}")
        for c in sorted(hyp):
            rng, diff = random.Random(1), []
            if c != base:
                for _ in range(a.boot):
                    s = [rng.choice(sel) for _ in sel]
                    diff.append(rate(c, s)[0] - rate(base, s)[0])
                diff.sort()
            tot, ops = rate(c, sel)
            ci = f"差 {diff[int(.025 * a.boot)]:+.1f}～{diff[int(.975 * a.boot) - 1]:+.1f}" if diff else "对照"
            per = " ".join(f"{rate(c, [k for k in keys if k[1] == cond and meta[k][0] == x])[0]:.1f}" for x in corpora)
            print(f"  {c:16s} {tot:5.1f}  删/插/替 {ops}  {ci}  | {per}")
    print("\n实时率（几个模型同时跑时只看相对）：", {c: round(v[0] / max(v[1], 1e-9), 3) for c, v in cost.items()})


if __name__ == "__main__":
    main()
