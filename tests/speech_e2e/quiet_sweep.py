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
    # D-009E：按放大前信噪比（segmentSnrRaw）+ 放大倍数选模型：raw ≥ 门槛且放大 < --gain 才用基础模型（快模型）
    p.add_argument("--raw-th", default="5,8,10,12,15,18,20,22,25,28,30")
    p.add_argument("--gain", default="4,8,16,1e9")
    # D-017L 重扫：放大前信噪比和整段信噪比都要够才算安静（真机放大后整段信噪比虚高，模拟录音里整段信噪比又更会分）
    p.add_argument("--both", default="", help="两样都要够：放大前:整段，逗号分隔，如 22:25,28:25（放大 <8 倍；60 dB 以上算数字静音，放大多少都行）")
    p.add_argument("--by-corpus", action="store_true", help="按语料分开报（默认按真人/合成）")
    a = p.parse_args()
    rows = [json.loads(l) for f in glob.glob(a.dir + "/**/*.jsonl", recursive=True) for l in open(f, encoding="utf-8")]
    rows = [r for r in rows if r["tier"] == a.tier and r["lang"] == a.lang and r.get("quiet_sweep")]
    print(f"{len(rows)} 句")
    memo = {}  # 同一句、同一组段落取舍只算一次（门槛多时省九成时间）

    def wer(pick, key="snr"):
        g = collections.defaultdict(lambda: [0, 0])
        for ri, r in enumerate(rows):
            sw = r["quiet_sweep"]
            if key != "snr" and not sw.get("raw"):
                continue
            ks = sw["snr"] if key == "snr" else list(zip(sw["raw"], sw["boost"])) if key == "raw" else \
                list(zip(sw["raw"], sw["boost"], sw["snr"]))
            texts = tuple(q if pick(s) else b for s, b, q in zip(ks, sw["base"], sw["quiet"]))
            if (ri, texts) not in memo:
                hyp = ac.join_recognized(list(texts), a.lang) if texts else ""
                rt, ht = eb.norm_tokens(r["text"], a.lang), eb.norm_tokens(hyp, a.lang)
                memo[ri, texts] = (sum(eb.edit_ops(rt, ht)), len(rt))
            e, n = memo[ri, texts]
            k = (r["corpus"], r["cond"]) if a.by_corpus else (r["source"], r["cond"])
            g[k][0] += e
            g[k][1] += n
        return {f"{k[0]}/{k[1]}": round(100 * e / n, 2) for k, (e, n) in sorted(g.items())}

    def quiet_both(k, rt_, st_):
        raw, boost, snr = k
        if snr is None or snr < st_:
            return False
        return raw is None or raw >= 60 or (raw >= rt_ and boost < 8)

    if a.both:
        print("— 放大前、整段两个信噪比都要够 —")
        for pair in a.both.split(","):
            rt_, st_ = map(float, pair.split(":"))
            keep = []
            for c in ("clean", "phone", "noisy", "close", "whisper"):
                sn = [k for r in rows if r["cond"] == c and r["quiet_sweep"].get("raw")
                      for k in zip(r["quiet_sweep"]["raw"], r["quiet_sweep"]["boost"], r["quiet_sweep"]["snr"])]
                if sn:
                    keep.append(f"{c} {100 * sum(quiet_both(k, rt_, st_) for k in sn) / len(sn):.0f}%")
            print(f"放大前≥{rt_:g} 且整段≥{st_:g}（用安静模型 {'/'.join(keep)}）", wer(lambda k: quiet_both(k, rt_, st_), "both"))
        return
    print("全用基础模型", wer(lambda s: False))
    print("全用安静模型", wer(lambda s: True))
    for th in map(float, a.th.split(",")):
        # “安静模型占比”= 干净/外放/嘈杂条件下仍用安静模型的段数比例（R83：安静时九成以上不换）
        keep = []
        for c in ("clean", "phone", "noisy"):
            sn = [x for r in rows if r["cond"] == c and r["source"] == "real" for x in r["quiet_sweep"]["snr"]]
            keep.append(f"{100 * sum(x is not None and x >= th for x in sn) / len(sn):.0f}%" if sn else "-")
        print(f"≥{th:g} dB（真人安静模型占比 {'/'.join(keep)}）", wer(lambda s, th=th: s is not None and s >= th))
    if any(r["quiet_sweep"].get("raw") for r in rows):
        # 注意 pick 返回 True = 用 quiet 那个模型（本工具里 quiet 是“安静时换的模型”，英语标准档 QUIET_TIER 配的是快模型）
        print("— 放大前信噪比 raw + 放大倍数 boost（D-009E）：raw ≥ 门槛且 boost < 倍数 → 用 quiet 那个模型 —")
        for gx in map(float, a.gain.split(",")):
            for th in map(float, a.raw_th.split(",")):
                keep = []
                for c in ("clean", "phone", "noisy"):
                    sn = [x for r in rows if r["cond"] == c and r["source"] == "real" and r["quiet_sweep"].get("raw")
                          for x in zip(r["quiet_sweep"]["raw"], r["quiet_sweep"]["boost"])]
                    keep.append(f"{100 * sum(x[0] is not None and x[0] >= th and x[1] < gx for x in sn) / len(sn):.0f}%" if sn else "-")
                print(f"raw≥{th:g} dB 且放大<{gx:g}（真人占比 {'/'.join(keep)}）", wer(lambda k, th=th, gx=gx: k[0] is not None and k[0] >= th and k[1] < gx, "raw"))
        for c in ("clean", "phone", "noisy"):
            sn = sorted(x for r in rows if r["cond"] == c for x in (r["quiet_sweep"].get("raw") or []) if x is not None)
            bo = sorted(x for r in rows if r["cond"] == c for x in (r["quiet_sweep"].get("boost") or []))
            if sn:
                for th in map(float, a.raw_th.split(",")):
                    tot = big = 0.0
                    for r in rows:
                        if r["cond"] != c or not r["quiet_sweep"].get("raw"):
                            continue
                        for x_, d_ in zip(r["quiet_sweep"]["raw"], r.get("seg_s") or []):
                            tot += d_
                            big += d_ if (x_ is None or x_ < th) else 0
                    if tot:
                        print(f"  {c} raw≥{th:g} dB：{100 * big / tot:.0f}% 录音时长走抗噪模型")
                print(f"{c} raw 中位 {statistics.median(sn):.1f}，10% {sn[len(sn) // 10]:.1f}，90% {sn[len(sn) * 9 // 10]:.1f}；"
                      f"放大 中位 {statistics.median(bo):.1f}，90% {bo[len(bo) * 9 // 10]:.1f}")
    for c in ("clean", "phone", "noisy"):
        sn = sorted(x for r in rows if r["cond"] == c for x in r["quiet_sweep"]["snr"] if x is not None)
        if sn:
            print(f"{c} 信噪比 中位 {statistics.median(sn):.1f}，10% {sn[len(sn) // 10]:.1f}，90% {sn[len(sn) * 9 // 10]:.1f}")


if __name__ == "__main__":
    main()
