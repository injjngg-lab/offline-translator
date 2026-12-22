#!/usr/bin/env python3
"""各语言母语者说话时的停顿有多长（D-019L，用户 12-22：“默认选择对应语言调成母语者通常停顿时间，不要默认一秒”）。

停顿判断（Settings.silenceSeconds）= 连续安静多久算这句说完。太短：一句话中间想词、换气被当成说完（“没说完就念”）；
太长：每句说完都要白等。这里用各语言真人对话录音量“同一个人一句话里/接着说时的停顿”有多长，按 App 的说话检测算法量：

  ① 句内停顿：每条录音用 App 同款 Silero（sherpa-onnx，阈值 0.5、窗口 512、最短说话 0.25 秒、安静 0.1 秒就分段）切开，
     相邻两段之间不到 2 秒的安静 = 一次句内停顿（录音首尾的安静不算；连续几句的录音里也含句与句之间的停顿，所以偏保守）。
  ② 接着说的停顿：对话语料（manifest 带 dlg/speaker/t0/dur）里，同一个人前后两条之间没有别人插话、间隔 < 3 秒的，
     间隔 = 一次“同一个人接着说”的停顿（语料标注时间，粗一些）。
  ③ 换人间隔（参考）：前后两条换了人，间隔 = 轮到对方开口前的安静（-1～3 秒，负数是抢话）。

对每个候选停顿判断 S（0.4～1.2 秒）报：①②里 ≥S 的比例（这些停顿会被当成说完 = 误切），每分钟说话误切几次，
以及每条录音里至少误切一次的比例。

用法：python3 tests/speech_e2e/pause_bench.py <silero_vad.onnx> zh=/data/conv-zh/zh ko=/data/conv-ko/ko ... [--n 400] [--out 结果.json]
"""
import argparse
import json
import random
import sys
from collections import defaultdict
from pathlib import Path

import numpy as np
import soundfile as sf

SR = 16000
CANDS = [0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0, 1.2]


def make_vad(model):
    import sherpa_onnx
    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = model
    cfg.silero_vad.threshold = 0.5
    cfg.silero_vad.min_silence_duration = 0.1
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.window_size = 512
    cfg.sample_rate = SR
    cfg.num_threads = 1
    return lambda: sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=120)


def spans(vad_factory, a):
    vad = vad_factory()
    out = []
    for i in range(0, len(a) - 511, 512):
        vad.accept_waveform(a[i:i + 512])
        while not vad.empty():
            out.append((vad.front.start, vad.front.start + len(vad.front.samples)))
            vad.pop()
    vad.flush()
    while not vad.empty():
        out.append((vad.front.start, vad.front.start + len(vad.front.samples)))
        vad.pop()
    return out


def load(p):
    a, sr = sf.read(p, dtype="float32")
    if a.ndim > 1:
        a = a.mean(1)
    if sr != SR:
        from scipy.signal import resample_poly
        a = resample_poly(a, SR, sr).astype(np.float32)
    return a


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("vad")
    ap.add_argument("sets", nargs="+")
    ap.add_argument("--n", type=int, default=400, help="每种语言最多量几条录音（句内停顿）")
    ap.add_argument("--styles", default="conversational,spontaneous,phone,accented,noisy", help="只取这些 style（逗号分隔；空为全部）")
    ap.add_argument("--min-dur", type=float, default=0, help="只取这么长以上的录音（秒）。短录音是标注时在停顿处剪开的，长停顿都被剪掉了，会低估")
    ap.add_argument("--out")
    a = ap.parse_args()
    vf = make_vad(a.vad)
    styles = set(x for x in a.styles.split(",") if x)
    res = {}
    for item in a.sets:
        lang, d = item.split("=", 1)
        d = Path(d)
        rows = [json.loads(x) for x in open(d / "manifest.jsonl")]
        rows = [r for r in rows if (not styles or r.get("style", "conversational") in styles) and float(r.get("dur") or 0) >= a.min_dur]
        # ② ③ 标注时间
        by = defaultdict(list)
        for r in rows:
            if r.get("dlg") and r.get("t0") not in (None, ""):
                by[r["dlg"]].append(r)
        cont, switch = [], []
        for lst in by.values():
            lst.sort(key=lambda r: float(r["t0"]))
            for x, y in zip(lst, lst[1:]):
                gap = float(y["t0"]) - (float(x["t0"]) + float(x["dur"]))
                if x.get("speaker") == y.get("speaker"):
                    if 0 <= gap < 3:
                        cont.append(gap)
                elif -1 <= gap < 3:
                    switch.append(gap)
        # ① 句内停顿
        random.Random(7).shuffle(rows)
        inner, speech_s, clip_max = [], 0.0, []
        for r in rows[: a.n]:
            try:
                x = load(d / r["wav"])
            except Exception:  # noqa
                continue
            sp = spans(vf, x)
            if not sp:
                continue
            speech_s += sum(e - s for s, e in sp) / SR
            # 2 秒以上多半是话说完了、或对方在说，不算句内停顿
            gaps = [g for g in ((s2 - e1) / SR for (_, e1), (s2, _) in zip(sp, sp[1:])) if g < 2.0]
            inner += gaps
            clip_max.append(max(gaps) if gaps else 0.0)
        mins = speech_s / 60
        rep = {"clips": len(clip_max), "speech_min": round(mins, 1), "inner_n": len(inner), "cont_n": len(cont), "switch_n": len(switch),
               "inner_p": {q: round(float(np.percentile(inner, q)), 2) for q in (50, 90, 95, 99)} if inner else {},
               "cont_p": {q: round(float(np.percentile(cont, q)), 2) for q in (50, 90, 95, 99)} if cont else {},
               "switch_p": {q: round(float(np.percentile(switch, q)), 2) for q in (25, 50, 75)} if switch else {},
               "by_s": {}}
        for s in CANDS:
            ni = sum(g >= s for g in inner)
            nc = sum(g >= s for g in cont)
            rep["by_s"][str(s)] = {
                "inner_ge": round(ni / max(1, len(inner)), 4),
                "per_min": round(ni / max(1e-9, mins), 3),
                "clip_any": round(sum(m >= s for m in clip_max) / max(1, len(clip_max)), 4),
                "cont_ge": round(nc / max(1, len(cont)), 4) if cont else None,
            }
        res[lang] = rep
        print(lang, json.dumps(rep, ensure_ascii=False), flush=True)
    if a.out:
        Path(a.out).write_text(json.dumps(res, ensure_ascii=False, indent=1))
    # 表
    print("\n| 语言 | 录音/说话分钟 | 句内停顿 中位/90%/95%/99% | 接着说 中位/90%/95% | 换人 中位 | " +
          " | ".join(f"S={s} 误切/分钟（录音里≥1 次）" for s in CANDS) + " |")
    print("|---" * (5 + len(CANDS)) + "|")
    for lang, r in res.items():
        ip, cp, sp_ = r["inner_p"], r["cont_p"], r["switch_p"]
        cells = [f"{r['by_s'][str(s)]['per_min']:.2f}（{r['by_s'][str(s)]['clip_any'] * 100:.0f}%）" for s in CANDS]
        print(f"| {lang} | {r['clips']}/{r['speech_min']} | " + ("/".join(str(ip.get(q, '-')) for q in (50, 90, 95, 99))) +
              " | " + ("/".join(str(cp.get(q, '-')) for q in (50, 90, 95)) if cp else "-") +
              f" | {sp_.get(50, '-') if sp_ else '-'} | " + " | ".join(cells) + " |")


if __name__ == "__main__":
    sys.exit(main())
