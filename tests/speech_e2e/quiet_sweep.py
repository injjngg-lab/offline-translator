#!/usr/bin/env python3
"""扫“安静时换模型”的信噪比门槛（D-010L，英语标准档自动切换 VoxNexus/SenseVoice 定门槛用）。

整链路跑时设 quiet_sweep=1（E2E_QUIET_SWEEP=1），识别结果每行带 quiet_sweep = {snr, base, quiet}：每段的信噪比、
基础模型和安静时模型各自的识别结果。本脚本离线按门槛重拼整句、算错误率（真人/合成 × 条件）。

用法：python3 tests/speech_e2e/quiet_sweep.py <asr 产物目录（下面一层子目录里是 *.jsonl）> [--lang en] [--tier standard]
"""
import argparse
import collections
import glob
import json
import statistics
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import app_chain as ac  # noqa: E402
import e2e_bench as eb  # noqa: E402


def main():
    p = argparse.ArgumentParser()
    p.add_argument("dir")
    p.add_argument("--lang", default="en")
    p.add_argument("--tier", default="standard")
    p.add_argument("--th", default="0,5,8,10,12,15,18,20,25,30")
    a = p.parse_args()
    rows = [json.loads(l) for f in glob.glob(a.dir + "/**/*.jsonl", recursive=True) for l in open(f, encoding="utf-8")]
    rows = [r for r in rows if r["tier"] == a.tier and r["lang"] == a.lang and r.get("quiet_sweep")]
    print(f"{len(rows)} 句")

    def wer(pick):
        g = collections.defaultdict(lambda: [0, 0])
        for r in rows:
            sw = r["quiet_sweep"]
            texts = [q if pick(s) else b for s, b, q in zip(sw["snr"], sw["base"], sw["quiet"])]
            hyp = ac.join_recognized(texts, a.lang) if texts else ""
            rt, ht = eb.norm_tokens(r["text"], a.lang), eb.norm_tokens(hyp, a.lang)
            d, i, s = eb.edit_ops(rt, ht)
            k = (r["source"], r["cond"])
            g[k][0] += d + i + s
            g[k][1] += len(rt)
        return {f"{k[0]}/{k[1]}": round(100 * e / n, 2) for k, (e, n) in sorted(g.items())}

    print("全用基础模型", wer(lambda s: False))
    print("全用安静模型", wer(lambda s: True))
    for th in map(float, a.th.split(",")):
        print(f"≥{th:g} dB", wer(lambda s, th=th: s is not None and s >= th))
    for c in ("clean", "phone", "noisy"):
        sn = sorted(x for r in rows if r["cond"] == c for x in r["quiet_sweep"]["snr"] if x is not None)
        if sn:
            print(f"{c} 信噪比 中位 {statistics.median(sn):.1f}，10% {sn[len(sn) // 10]:.1f}，90% {sn[len(sn) * 9 // 10]:.1f}")


if __name__ == "__main__":
    main()
