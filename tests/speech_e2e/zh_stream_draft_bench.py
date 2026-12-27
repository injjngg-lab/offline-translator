#!/usr/bin/env python3
"""普通话草稿改流式识别（D-005S 清单 D1 / G9）离线对比。

现状（App 快速档普通话）：正式识别 = 小米 Zipformer CTC（离线，约 660 MB 内存）；草稿 = SenseVoice（约 415 MB），
说话中每 0.5 秒把这段从头到现在整段重认一遍。候选：
  xl_stream    小米同一批的流式特大模型（sherpa-onnx-streaming-zipformer-ctc-zh-xlarge-int8-2025-06-30），只推新来的 0.5 秒；
               它要是正式识别也够准，可以一个模型同时管草稿和定稿（省一套内存）
  xm_redo      草稿也用小米离线模型整段重认（和现状一样每 0.5 秒，从段首）：去掉 SenseVoice 这一套
  small_stream 流式小模型（sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01，26 MB）只管草稿
量：处理器秒数（单线程）/每秒录音、每拍最慢、第一次出字、说完那刻草稿字错率；定稿字错率（小米离线、流式特大说完时）。
数字统一：参考和输出里的阿拉伯数字逐位换成汉字（小米、流式模型出汉字数字），去标点、空格。

用法：python3 zh_stream_draft_bench.py --data <real-zh 解开的目录> --sv <SenseVoice 目录> --xm <小米 ctc.int8.onnx 所在目录> \
        --xl <流式特大目录> --small <流式小模型目录> [--n 120] [--concat 1] [--out 结果.json]
"""
import argparse
import json
import random
import re
import sys
import time
from pathlib import Path

import numpy as np
import sherpa_onnx as so

sys.path.insert(0, str(Path(__file__).resolve().parent))
from tiny_stream_bench import cer, load_wav  # noqa: E402

SR = 16000
STEP = SR // 2
DIG = dict(zip("0123456789", "零一二三四五六七八九"))


def norm(s):
    s = "".join(DIG.get(c, c) for c in s.lower())
    return re.sub(r"[\s\W_]+", "", s)


def offline_text(rec, x):
    st = rec.create_stream()
    st.accept_waveform(SR, x)
    rec.decode_stream(st)
    return st.result.text


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True, type=Path)
    ap.add_argument("--sv", required=True, type=Path)
    ap.add_argument("--xm", required=True, type=Path)
    ap.add_argument("--xl", required=True, type=Path)
    ap.add_argument("--small", required=True, type=Path)
    ap.add_argument("--n", type=int, default=120)
    ap.add_argument("--concat", type=int, default=1)
    ap.add_argument("--seed", type=int, default=7)
    ap.add_argument("--modes", default="sv_redo,xm_redo,xl_stream,small_stream")
    ap.add_argument("--out")
    a = ap.parse_args()

    sv = so.OfflineRecognizer.from_sense_voice(model=str(a.sv / "model.int8.onnx"), tokens=str(a.sv / "tokens.txt"),
                                               num_threads=1, language="zh", use_itn=False)
    xm = so.OfflineRecognizer.from_zipformer_ctc(model=str(a.xm / "ctc.int8.onnx"), tokens=str(a.xm / "tokens.txt"), num_threads=1)
    onl = {
        "xl_stream": so.OnlineRecognizer.from_zipformer2_ctc(tokens=str(a.xl / "tokens.txt"), model=str(a.xl / "model.int8.onnx"), num_threads=1),
        "small_stream": so.OnlineRecognizer.from_zipformer2_ctc(tokens=str(a.small / "tokens.txt"), model=str(a.small / "model.int8.onnx"), num_threads=1),
    }

    rows = [json.loads(l) for l in open(a.data / "manifest.jsonl", encoding="utf-8")]
    random.Random(a.seed).shuffle(rows)
    by = {}
    for r in rows:
        by.setdefault(r["corpus"], []).append(r)
    pick, i = [], 0
    while len(pick) < a.n and any(by.values()):
        k = list(by)[i % len(by)]
        if by[k]:
            pick.append(by[k].pop())
        i += 1
    groups = [pick[i:i + a.concat] for i in range(0, len(pick), a.concat)]
    gap = np.zeros(int(0.3 * SR), dtype=np.float32)

    modes = [m for m in ["sv_redo", "xm_redo", "xl_stream", "small_stream"] if m in a.modes.split(",")]
    agg = {m: {"cpu": 0.0, "worst": [], "first": [], "cer": []} for m in modes}
    fin = {"xm_offline": [], "xl_stream_final": []}
    fin_cpu = {"xm_offline": 0.0}
    audio_s, per = 0.0, []
    for grp in groups:
        x = np.concatenate([v for g in grp for v in (load_wav(a.data / g["wav"]), gap)][:-1]).astype(np.float32)
        if len(x) > 19 * SR:   # 小米一次最多 20 秒
            x = x[:19 * SR]
        ref = norm("".join(g["text"] for g in grp))
        audio_s += len(x) / SR
        t0 = time.process_time()
        f = offline_text(xm, x)
        fin_cpu["xm_offline"] += time.process_time() - t0
        fin["xm_offline"].append(cer(norm(f), ref))
        row = {"id": "+".join(g["id"] for g in grp), "ref": ref, "xm": f}
        for m in modes:
            cpu, worst, first, text = 0.0, 0.0, None, ""
            st = onl[m].create_stream() if m in onl else None
            prev = 0
            for end in range(STEP, len(x) + STEP, STEP):
                end = min(end, len(x))
                t0 = time.process_time()
                if st is None:
                    text = offline_text(sv if m == "sv_redo" else xm, x[:end])
                else:
                    st.accept_waveform(SR, x[prev:end])
                    while onl[m].is_ready(st):
                        onl[m].decode_stream(st)
                    text = onl[m].get_result(st)
                prev = end
                dt = time.process_time() - t0
                cpu += dt
                worst = max(worst, dt)
                if first is None and norm(text):
                    first = end / SR
                if end == len(x):
                    break
            g = agg[m]
            g["cpu"] += cpu
            g["worst"].append(worst)
            g["first"].append(first if first is not None else len(x) / SR)
            g["cer"].append(cer(norm(text), ref))
            row[m] = {"cpu": round(cpu, 3), "first": first, "text": text}
            if m == "xl_stream":   # 说完再补 0.5 秒静音收尾，当定稿
                st.accept_waveform(SR, np.zeros(STEP, dtype=np.float32))
                st.input_finished()
                while onl[m].is_ready(st):
                    onl[m].decode_stream(st)
                ft = onl[m].get_result(st)
                fin["xl_stream_final"].append(cer(norm(ft), ref))
                row["xl_final"] = ft
        per.append(row)
    summary = {"n": len(pick), "concat": a.concat, "audio_s": round(audio_s, 1),
               "final_cer": {k: round(float(np.mean(v)), 4) for k, v in fin.items()},
               "xm_offline_cpu_per_audio_s": round(fin_cpu["xm_offline"] / audio_s, 4), "modes": {}}
    for m in modes:
        g = agg[m]
        summary["modes"][m] = {"cpu_per_audio_s": round(g["cpu"] / audio_s, 4),
                               "worst_tick_p90": round(float(np.percentile(g["worst"], 90)), 3),
                               "first_text_med_s": round(float(np.median(g["first"])), 2),
                               "draft_cer": round(float(np.mean(g["cer"])), 4)}
    print(json.dumps(summary, ensure_ascii=False, indent=1))
    if a.out:
        Path(a.out).write_text(json.dumps({"summary": summary, "rows": per}, ensure_ascii=False, indent=1), encoding="utf-8")


if __name__ == "__main__":
    main()
