"""D-011L J4：贴着手机小声/耳语时说话检测会不会漏掉整句。比 App 现用的 Silero（门槛 0.5）、Silero 降门槛、TEN VAD。

成人线 12-19 首测（英语合成 1950 句，acoustics 的 whisper 条件）：耳语时约 7% 整句没识别出，多半是说话检测没触发。
这里同一批录音 × 干净 / 贴近小声（close）/ 贴近耳语（whisper），每种说话检测按 App 的切段方式（app_chain.vad_segments 同款：
短于 0.25 秒丢掉、往前补 1 秒、停 1 秒算说完）切出段，SenseVoice 识别后拼起来和参考比：
  整句漏 %（一段都没切出来）、识别错误率 %（按词/字）、每句段数、说话检测耗时（毫秒/每秒录音）。

  python3 vad_whisper.py run --lang en --data data --models models --n 300 --out vad-en.jsonl
  python3 vad_whisper.py report vad-*.jsonl > vad-whisper.md
"""
import argparse
import collections
import json
import os
import random
import sys
import time
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))

VARIANTS = {   # 名字 → (模型, 门槛)
    "silero0.5": ("silero", 0.5),   # App 现在（Settings 默认）
    "silero0.35": ("silero", 0.35),
    "silero0.2": ("silero", 0.2),
    "ten0.5": ("ten", 0.5),
    "ten0.35": ("ten", 0.35),
}


def segments(x, kind, thr, models, silence=1.0):
    import sherpa_onnx as so
    import app_chain as ac
    cfg = so.VadModelConfig()
    if kind == "silero":
        c = cfg.silero_vad
        c.model = str(next(Path(models).rglob("silero_vad.onnx")))
        c.window_size = 512
    else:
        c = cfg.ten_vad
        c.model = str(next(Path(models).rglob("ten-vad.onnx")))
        c.window_size = 256
    c.threshold = thr
    c.min_silence_duration = silence
    c.min_speech_duration = 0.25
    c.max_speech_duration = 25
    cfg.sample_rate = ac.SR
    cfg.num_threads = 1
    vad = so.VoiceActivityDetector(cfg, buffer_size_in_seconds=180)
    win = c.window_size
    segs, prev_end = [], 0

    def take(min_len):
        nonlocal prev_end
        while not vad.empty():
            st, sm = vad.front.start, np.asarray(vad.front.samples, dtype=np.float32)
            vad.pop()
            last, prev_end = prev_end, st + len(sm)
            fr = max(last, st - ac.PRE_ROLL, 0)
            full = sm if (len(sm) < ac.PRE_ROLL_MIN or fr >= st) else np.concatenate([x[fr:st], sm])
            if len(sm) > min_len:
                segs.append(full)

    for i in range(0, len(x) - win + 1, win):
        vad.accept_waveform(x[i:i + win])
        take(ac.SR // 4)
    vad.flush()
    take(ac.SR // 2)
    return segs


def cmd_run(a):
    import acoustics
    import app_chain as ac
    from e2e_bench import edit_ops, load_items, norm_tokens, read_wav, ref_of
    items = load_items(Path(a.data), a.lang, 0)
    items = [x for x in items if x["source"] == "synth" or x.get("style") != "read"]
    rng = random.Random(20261219)
    real = [x for x in items if x["source"] == "real"]
    synth = [x for x in items if x["source"] == "synth"]
    pick = rng.sample(real, min(a.n // 2, len(real))) + rng.sample(synth, min(a.n - min(a.n // 2, len(real)), len(synth)))
    sv = ac.build_recognizer(Path(a.models) / ac.M_SENSEVOICE, a.lang, a.threads)
    pool = [read_wav(x["wav_path"]) for x in pick[:40]]
    fo = open(a.out, "w", encoding="utf-8")
    t0 = time.time()
    for i, it in enumerate(pick):
        wav = read_wav(it["wav_path"])
        ref = norm_tokens(it.get("text") or "", a.lang)
        if not ref:
            continue
        for cond in a.conds.split(","):
            x, _ = acoustics.apply_meta(wav, cond, it["id"], pool)
            dur = len(x) / ac.SR
            for name, (kind, thr) in VARIANTS.items():
                t1 = time.time()
                segs = segments(x, kind, thr, a.models)
                vms = (time.time() - t1) * 1000 / dur
                hyp = " ".join(ac.decode(sv, s)[0] for s in segs)
                h = norm_tokens(ac.cleanup(hyp, a.lang), a.lang)
                de, ins, sub = edit_ops(ref, h)
                fo.write(json.dumps(dict(id=it["id"], lang=a.lang, source=it["source"], cond=cond, vad=name, nseg=len(segs),
                                         n=len(ref), de=de, ins=ins, sub=sub, vad_ms_per_s=round(vms, 2), hyp=hyp[:300]),
                                    ensure_ascii=False) + "\n")
        fo.flush()
        if (i + 1) % 50 == 0:
            print(f"  {a.lang} {i + 1}/{len(pick)} {time.time() - t0:.0f}s", flush=True)
    fo.close()


def cmd_report(a):
    rows = [json.loads(l) for p in a.inputs for l in open(p, encoding="utf-8")]
    L = ["# 小声/耳语时说话检测漏句（Silero 各门槛 vs TEN VAD，App 切段方式 + SenseVoice）", "",
         "每格 = 整句漏 %（一段都没切出来）· 识别错误率 %（漏掉的词全算删除）· 平均段数 · 说话检测毫秒/每秒录音。silero0.5 = App 现在。", ""]
    out = {}
    for lang in sorted({r["lang"] for r in rows}):
        conds = [c for c in ("clean", "close", "whisper", "phone", "noisy") if any(r["cond"] == c and r["lang"] == lang for r in rows)]
        L += [f"## {lang}", "", "| 说话检测 | " + " | ".join(conds) + " |", "|---|" + "---|" * len(conds)]
        for v in VARIANTS:
            cells = []
            for c in conds:
                x = [r for r in rows if r["lang"] == lang and r["cond"] == c and r["vad"] == v]
                if not x:
                    cells.append("—")
                    continue
                miss = 100 * sum(r["nseg"] == 0 for r in x) / len(x)
                er = 100 * sum(r["de"] + r["ins"] + r["sub"] for r in x) / sum(r["n"] for r in x)
                cells.append(f"{miss:.1f} · {er:.1f} · {sum(r['nseg'] for r in x) / len(x):.1f} · {sum(r['vad_ms_per_s'] for r in x) / len(x):.1f}")
                out.setdefault(lang, {}).setdefault(v, {})[c] = dict(miss=round(miss, 1), err=round(er, 1), n=len(x))
            L.append(f"| {v} | " + " | ".join(cells) + " |")
        L.append("")
    print("\n".join(L))
    if a.json:
        json.dump(out, open(a.json, "w"), ensure_ascii=False, indent=1)


def main():
    p = argparse.ArgumentParser()
    sp = p.add_subparsers(dest="cmd", required=True)
    r = sp.add_parser("run")
    r.add_argument("--lang", required=True)
    r.add_argument("--data", required=True)
    r.add_argument("--models", required=True)
    r.add_argument("--n", type=int, default=300)
    r.add_argument("--conds", default="clean,close,whisper")
    r.add_argument("--threads", type=int, default=os.cpu_count() or 4)
    r.add_argument("--out", required=True)
    s = sp.add_parser("report")
    s.add_argument("--json")
    s.add_argument("inputs", nargs="+")
    a = p.parse_args()
    {"run": cmd_run, "report": cmd_report}[a.cmd](a)


if __name__ == "__main__":
    main()
