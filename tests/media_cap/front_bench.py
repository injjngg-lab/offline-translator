#!/usr/bin/env python3
"""实时字幕、文件翻译的收音前端量尺（H3，D-002D）：说话检测（Silero / TEN）× 要不要自动放大 × 不同音量，比漏句、错字、等待。

和 App 同一套规则：speech_gate ↔ cut/SpeechGate.kt；level ↔ audio/AutoGain.kt 的 ClipGain；
caption_segments ↔ media/CaptionEngine.onWindow（双门槛 + 满 6 秒硬切）；file_segments ↔ file/FileSegmenter。

  run    用 caption_bench.py build 拼好的流（对白、配乐两种）：
         python3 tests/media_cap/front_bench.py run --mc mc --models models --lang zh --out r-zh.jsonl [--levels 0,-20,-35] [--ways S,TG]
  noise  没人说话的声音（音乐、室内、餐厅、街头、交通）会不会被当成说话、出多少字：
         python3 tests/media_cap/front_bench.py noise --bank noise-bank --models models --lang zh
  report 汇总：python3 tests/media_cap/front_bench.py report r-*.jsonl

做法名（--ways）：S = 改之前（Silero 0.5/0.2，不放大）；SG = Silero + 放大；T = TEN 不放大；TG = 现在的 App（TEN + 放大）。
识别耗时不算在“等待”里（只比前端）：等待 = 这句说完到它所在那段交出去。
"""
import argparse
import collections
import glob
import json
import os
import sys
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
sys.path[:0] = [str(HERE), str(HERE.parent / "speech_e2e"), str(HERE.parent / "bench")]
import app_chain as ac  # noqa: E402
import caption_bench as cb  # noqa: E402
import live_caption as lc  # noqa: E402
import smart_cut as sc  # noqa: E402
import vad_bench as vb  # noqa: E402

SR, W = 16000, 512
CAPTION = {"S": (0.5, 0.2), "T": (0.5, 0.4)}   # 高/低门槛；T ↔ CaptionCut.VAD_HIGH / VAD_LOW
FILE = {"S": 0.5, "T": 0.4}                    # T ↔ FileSegmenter.THRESHOLD


def speech_gate(p, threshold, silence, min_speech=0.25, max_speech=25.0):
    """每窗的说话概率 → (每窗算不算有人在说, [(起, 止)] 采样点)。规则同 sherpa 的说话检测，和 SpeechGate.kt 一致"""
    on, segs = np.zeros(len(p), bool), []
    speaking, rise, fall, start = False, 0, 0, -1
    min_n, max_n, sil_n = int(min_speech * SR), int(max_speech * SR), int(silence * SR)
    for i, v in enumerate(p):
        fed = (i + 1) * W
        long = start >= 0 and fed - start > max_n
        th, wait = (0.9, SR // 10) if long else (threshold, sil_n)
        before = speaking
        if v > th:
            fall = 0
            if rise == 0:
                rise = fed
            elif not speaking and fed - rise >= min_n:
                speaking = True
        elif not speaking:
            rise = 0
        elif v <= th - 0.15:
            if fall == 0:
                fall = fed
            if fed - fall >= wait:
                rise, fall, speaking = 0, 0, False
        if speaking and not before:
            start = max(fed - 2 * W - min_n, 0)
        if not speaking and start >= 0:
            segs.append((start, fed - wait))
            start = -1
        on[i] = speaking
    if start >= 0:
        segs.append((start, len(p) * W))
    return on, segs


def level(x):
    """ClipGain：一段话送去识别前整段乘同一个倍数"""
    from scipy.signal import lfilter
    n = len(x) // W
    if n < 4:
        return x
    y = lfilter(*ac.AutoGain.LP, lfilter(*ac.AutoGain.HP, x))[:n * W].reshape(n, W)
    r = np.sort(np.sqrt((y ** 2).mean(1)))
    k = min(ac.AutoGain.TARGET / max(r[n - 1 - n // ac.AutoGain.SKIP], 1e-6), ac.AutoGain.MAX, 0.7 / max(float(np.abs(x).max()), 1e-6))
    return x if k <= 1 else (x * k).astype(np.float32)


def caption_segments(x, high, low):
    """[(起, 止, 交出时刻)]，采样点"""
    out, start, seen, tail, speaking = [], 0, False, False, False
    for i in range(len(high)):
        a, b = i * W, (i + 1) * W
        hi, lo = high[i], low[i] or high[i]
        if speaking and seen and not hi:
            if a - start > SR // 10:
                out.append((start, a, b))
            start, seen, tail = a, False, True
        if hi:
            seen, tail = True, False
        if lo and not speaking:
            seen, tail, start = bool(hi), False, max(0, a - SR // 2)
        if speaking and not lo:
            if b - start > (SR if tail else SR // 10 if seen else SR // 4):
                out.append((start, b, b))
            seen = tail = False
        speaking = bool(lo)
        if speaking and b - start >= cb.CUT_SEC * SR:
            c = cb.quiet_cut(x, b - int(cb.CUT_SEARCH * SR), b)
            out.append((start, c, b))
            start = c
    if speaking:
        out.append((start, len(high) * W, len(x)))
    return out


def file_segments(p, threshold):
    return [(a, b, b) for a, b in speech_gate(p, threshold, 0.6, max_speech=12.0)[1]]


class Front:
    def __init__(self, models, lang):
        self.lang, pack = lang, ac.pack_for(lang, "standard")
        self.rec = ac.build_recognizer(Path(models) / pack, lang, threads=1, assets=ROOT / "app/src/main/assets")
        ten = sc.TenVad()

        def probs(x):
            p = ten.steps(x)
            return p[:len(p) // 2 * 2].reshape(-1, 2).max(1)
        self.vad = {"S": vb.det_silero(str(Path(models) / "silero_vad.onnx")), "T": probs}

    def asr(self, x):
        if len(x) < SR // 5:
            return ""
        g = ac.gate_bounds(x) if ac.GATE_ON else None
        return ac.cleanup(ac.decode(self.rec, x if g is None else x[g[0]:g[1]])[0], self.lang)

    def segments(self, x, way, rig, th=None):
        d, gain = way[0], "G" in way
        p = self.vad[d](ac.auto_gain(x) if gain else x)
        if rig == "file":
            return file_segments(p, th or FILE[d])
        hi, lo = th or CAPTION[d]
        return caption_segments(x, speech_gate(p, hi, 0.5)[0], speech_gate(p, lo, 0.5)[0])

    def texts(self, x, segs, way, rig):
        out = [self.asr(level(x[a:b]) if "G" in way else x[a:b]) for a, b, _ in segs]
        return ["" if lc.is_noise(t, self.lang) else t for t in out] if rig == "caption" else out


def at_level(x, db):
    """按 [db] 调小，再过一遍 16 位（很小声时的量化损失）"""
    return (np.round(x * 10 ** (db / 20) * 32768) / 32768).astype(np.float32)


def cmd_run(a):
    f = Front(a.models, a.lang)
    rows = [json.loads(q) for q in open(Path(a.mc) / "manifest.jsonl", encoding="utf-8")]
    rows = [r for r in rows if r["lang"] == a.lang and r["scene"] in a.scenes.split(",")]
    k, n = map(int, a.shard.split("/"))
    with open(a.out, "w", encoding="utf-8") as fo:
        for r in rows[k - 1::n]:
            x0, ref = cb.read_wav(Path(a.mc) / r["wav"]), cb.units(" ".join(u[2] for u in r["utts"]), a.lang)
            for db in map(float, a.levels.split(",")):
                x = at_level(x0, db)
                for way in a.ways.split(","):
                    for rig in ("caption", "file"):
                        if rig == "file" and r["scene"] != "dialog":
                            continue
                        segs = f.segments(x, way, rig)
                        tx = f.texts(x, segs, way, rig)
                        hyp = cb.units(" ".join(tx), a.lang)
                        cov = np.zeros(len(x) // 160 + 2, bool)
                        for s, e, _ in segs:
                            cov[s // 160:e // 160] = True
                        lost = sum(bool(cov[int(u[0] * 100):int(u[1] * 100)].mean() < 0.5) for u in r["utts"])
                        wait = [min((t / SR - u[1] for s, e, t in segs if s / SR < u[1] - 0.1 <= e / SR + 0.35), default=None) for u in r["utts"]]
                        fo.write(json.dumps(dict(id=r["id"], lang=a.lang, scene=r["scene"], level=db, way=way, rig=rig, err=cb.edit_distance(hyp, ref),
                                                 n=len(ref), lost=lost, utts=len(ref) and len(r["utts"]), wait=[round(w, 3) for w in wait if w is not None],
                                                 segs=len(segs), sent=round(sum(e - s for s, e, _ in segs) / SR, 2), dur=r["dur"], hyp=" ".join(tx)),
                                            ensure_ascii=False) + "\n")
                        fo.flush()


def cmd_noise(a):
    f = Front(a.models, a.lang)
    m = Path(next(iter(glob.glob(f"{a.bank}/**/manifest.jsonl", recursive=True))))
    by = collections.defaultdict(list)
    for r in map(json.loads, open(m, encoding="utf-8")):
        by[r["cat"]].append(m.parent / r["file"])
    for cat, files in sorted(by.items()):
        x0 = np.concatenate([cb.decode_any(p)[:30 * SR] for p in files[:20]])
        for db in map(float, a.levels.split(",")):
            x, out = at_level(x0, db), []
            for way in a.ways.split(","):
                segs = f.segments(x, way, "caption")
                n = len(cb.units(" ".join(f.texts(x, segs, way, "caption")), a.lang))
                out.append(f"{way} 当成说话 {100 * sum(e - s for s, e, _ in segs) / len(x):.0f}% 每分钟出 {n / (len(x) / SR / 60):.0f} 字")
            print(f"{cat} {db:+.0f} dB（{len(x) / SR / 60:.0f} 分钟）: " + "；".join(out), flush=True)


def cmd_report(a):
    g = collections.defaultdict(list)
    for p in a.files:
        for q in open(p, encoding="utf-8"):
            r = json.loads(q)
            g[(r["lang"], r["rig"], r["scene"], -r["level"], r["way"])].append(r)
    print("| 语言 | 用在 | 场景 | 音量 | 做法 | 流数 | 错误率% | 漏句% | 等待 平均/慢10% 秒 | 送识别占比 |\n|---|---|---|---|---|---|---|---|---|---|")
    for (lang, rig, scene, db, way), v in sorted(g.items()):
        s = lambda k: sum(r[k] for r in v)  # noqa: E731
        w = [y for r in v for y in r["wait"]] or [0]
        print(f"| {lang} | {rig} | {scene} | {-db:+.0f} | {way} | {len(v)} | {100 * s('err') / s('n'):.1f} | {100 * s('lost') / s('utts'):.1f} | "
              f"{np.mean(w):.2f}/{np.percentile(w, 90):.2f} | {s('sent') / s('dur'):.2f} |")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sp = ap.add_subparsers(dest="cmd", required=True)
    for name in ("run", "noise"):
        p = sp.add_parser(name)
        p.add_argument("--models", required=True)
        p.add_argument("--lang", required=True)
        p.add_argument("--levels", default="0,-20,-35" if name == "run" else "0,-35")
        p.add_argument("--ways", default="S,TG")
        if name == "run":
            p.add_argument("--mc", required=True)
            p.add_argument("--out", required=True)
            p.add_argument("--scenes", default="dialog,music")
            p.add_argument("--shard", default="1/1")
        else:
            p.add_argument("--bank", required=True)
    p = sp.add_parser("report")
    p.add_argument("files", nargs="+")
    a = ap.parse_args()
    {"run": cmd_run, "noise": cmd_noise, "report": cmd_report}[a.cmd](a)


if __name__ == "__main__":
    main()
