"""J1 朗读期间不丢话：模拟“App 正在外放朗读译文时，有人开口说话”，比几种做法能不能把这句话听对。

场景（每次固定随机种子，可重复）：
  手机外放朗读（参考：合成播报录音当 App 朗读声，经手机小喇叭失真 + 机身/房间回声路径 + 播放延迟 80–220 ms 进麦克风），
  朗读开始后 0.8–3 秒，对方（真人录音，房间混响）开口说一句；回声比人声大 0 / +6 / +12 dB（手机放桌上、人在 0.5–1 米外）；
  “热”=这次朗读前已经念过一句（App 里回声消除器整个对话一直用，第二句起已经学好）；“冷”=对话里第一次朗读。
另有“只有朗读、没人说话”的条件，看会不会把朗读声当成有人说话（误识别出字）。

做法：
  pause ：现状，朗读期间丢掉麦克风数据（这句话丢光，错误率按 100% 计；朗读停后才开口的部分不在本测试范围）；
  raw   ：朗读期间照常收音，不做回声消除；
  aec   ：用朗读声当参考消回声（echo_cancel.py，App 对照 EchoCanceller.kt）；
  aec+f ：再加文字过滤：识别结果和正在朗读的那句太像（字重合 ≥ 60%）就当回声扔掉。
指标：说话那句的字/词错误率（App 同款说话检测切段→识别→拼接）；只有朗读时误识别出的字数。
"""
import argparse
import json
import random
import sys
import time
import zlib
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy import signal

sys.path.insert(0, str(Path(__file__).parent))
import acoustics as A        # noqa: E402
import app_chain as ac       # noqa: E402
import echo_cancel as EC     # noqa: E402
from longform_bench import err_rate, norm_chars  # noqa: E402

SR = 16000
PACKS = {"zh": "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17", "en": "voxnexus-en"}


def load(p):
    x, sr = sf.read(str(p), dtype="float32")
    if x.ndim > 1:
        x = x.mean(1)
    if sr != SR:
        x = signal.resample_poly(x, SR, sr).astype(np.float32)
    return x


def rms(x):
    return float(np.sqrt(np.mean(x ** 2) + 1e-12))


def near_items(data, lang, n, rng):
    d = data / f"conv-{lang}" / lang
    rows = [json.loads(l) for l in open(d / "manifest.jsonl")]
    rows = [r for r in rows if 3.0 <= r["dur"] <= 8.0 and len(norm_chars(r["text"], lang)) >= (8 if lang == "zh" else 6)]
    rng.shuffle(rows)
    return [(load(d / r["wav"]), r["text"]) for r in rows[:n]]


def tts_items(data, lang):
    d = data / f"synth-ann-{lang}" / lang
    rows = [json.loads(l) for l in open(d / "manifest.jsonl")]
    rows = [r for r in rows if 4.0 <= r.get("dur", 0) <= 12.0 and "-ann-" in r["id"]]
    return [(d / r["wav"], r["text"]) for r in rows]


def scene(near, tts_wavs, enr_db, warm, seed):
    """返回 (mic, ref, near_start, near_len, tts_texts, tts_start)。tts_start=被插话那句朗读的开头（热=第二句）。ref = App 送去播放的朗读声（没延迟、没失真）。"""
    rng = np.random.default_rng(seed)
    parts, texts = [], []
    for p, t in tts_wavs[: (2 if warm else 1)]:
        parts.append(load(p))
        texts.append(t)
    gap = np.zeros(int(SR * 0.6), np.float32)
    ref = np.concatenate([parts[0], gap, parts[1]]) if warm else parts[0]
    tts_start = len(parts[0]) + len(gap) if warm else 0       # 被插话的那句朗读从哪开始
    tail = SR * 3
    n = len(ref) + tail
    ref = np.concatenate([ref, np.zeros(tail, np.float32)])
    # 回声：小喇叭失真 → 机身+房间回声路径 → 播放延迟
    spk = A.small_speaker(ref * 0.5, rng)
    path = A.rir(rng.uniform(0.15, 0.35), rng)
    delay = int(SR * rng.uniform(0.08, 0.22))
    echo = np.zeros(n, np.float32)
    e = signal.fftconvolve(spk, path)[: n - delay]
    echo[delay: delay + len(e)] = e
    echo *= 0.1 / (rms(echo[echo != 0]) + 1e-9)
    mic = echo.copy()
    ns = nl = 0
    if near is not None:
        ns = tts_start + int(SR * rng.uniform(0.8, 3.0))
        v = signal.fftconvolve(near, A.rir(rng.uniform(0.25, 0.5), rng))[: len(near) + SR // 4].astype(np.float32)
        v *= 0.1 / (10 ** (enr_db / 20)) / (rms(near) + 1e-9) * (rms(near) / (rms(v) + 1e-9))
        if ns + len(v) > n:
            pad = ns + len(v) - n
            mic = np.concatenate([mic, np.zeros(pad, np.float32)])
            ref = np.concatenate([ref, np.zeros(pad, np.float32)])
            n = len(mic)
        mic[ns: ns + len(v)] += v
        nl = len(v)
    mic += A.pink(n, rng) * 0.002
    return mic.astype(np.float32), ref.astype(np.float32), ns, nl, texts, tts_start


def run_aec(mic, ref):
    p = EC.EchoPipeline()
    out = []
    m = len(mic) // EC.BLOCK * EC.BLOCK
    for i in range(0, m, EC.BLOCK):
        out.append(p.push(mic[i:i + EC.BLOCK], ref[i:i + EC.BLOCK]))
    y = np.concatenate(out)
    return np.concatenate([y[EC.BLOCK:], np.zeros(len(mic) - len(y) + EC.BLOCK, np.float32)])  # 去掉一块处理延迟


def overlap(a, b, lang):
    """a 里有多少字/词在 b 里出现（按多重集）"""
    ca, cb = norm_chars(a, lang), norm_chars(b, lang)
    if not ca:
        return 0.0
    from collections import Counter
    c = Counter(cb)
    hit = 0
    for x in ca:
        if c[x] > 0:
            hit += 1
            c[x] -= 1
    return hit / len(ca)


def recognize(x, rec, lang, pack, vad_model, tts_text=None, tts_lang=None):
    segs = ac.vad_segments(x, vad_model)
    texts = []
    for s in segs:
        t = ac.post(ac.decode(rec, s)[0], lang, pack)
        if not t.strip():
            continue
        if tts_text is not None and overlap(t, tts_text, tts_lang) >= 0.6:
            continue
        texts.append(t)
    return ac.join_recognized(texts, lang) if texts else ""


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", type=Path, required=True)
    ap.add_argument("--models", type=Path, required=True)
    ap.add_argument("--pairs", default="en:en,zh:en,zh:zh", help="说话语言:朗读语言")
    ap.add_argument("--n", type=int, default=12)
    ap.add_argument("--enr", default="0,6,12")
    ap.add_argument("--out", type=Path)
    a = ap.parse_args()
    vad_model = str(a.models / "silero_vad.onnx")
    recs = {}
    results = []
    for pair in a.pairs.split(","):
        nl_, tl = pair.split(":")
        if nl_ not in recs:
            recs[nl_] = ac.build_recognizer(a.models / PACKS[nl_], nl_, threads=4)
        rec, pack = recs[nl_], PACKS[nl_]
        rng = random.Random(f"echo-{pair}")
        nears = near_items(a.data, nl_, a.n, rng)
        tts = tts_items(a.data, tl)
        for i, (near, text) in enumerate(nears):
            two = rng.sample(tts, 2)
            base = recognize(near, rec, nl_, pack, vad_model)
            for warm in (False, True):
                for enr in [float(x) for x in a.enr.split(",")]:
                    seed = zlib.crc32(repr((pair, i, warm, enr)).encode())
                    mic, ref, ns, nlen, texts, ts = scene(near, two, enr, warm, seed)
                    t0 = time.perf_counter()
                    clean = run_aec(mic, ref)
                    # 热：第一句朗读只用来让回声消除先学好，识别只从被插话那句朗读开始（App 里前一句早已处理完）
                    cut = max(0, ts - SR // 5)
                    mic, clean = mic[cut:], clean[cut:]
                    aec_ms = (time.perf_counter() - t0) * 1000 / (len(mic) / SR)
                    row = {"pair": pair, "i": i, "warm": warm, "enr": enr, "ref": text, "aec_ms_per_s": aec_ms}
                    tts_text = texts[-1]
                    hyp = {"near": base, "raw": recognize(mic, rec, nl_, pack, vad_model),
                           "aec": recognize(clean, rec, nl_, pack, vad_model)}
                    hyp["aec+f"] = recognize(clean, rec, nl_, pack, vad_model, tts_text, tl)
                    for k, h in hyp.items():
                        e, n = err_rate(h, text, nl_)
                        row[k] = {"hyp": h, "err": e, "n": n}
                    row["pause"] = {"hyp": "", "err": len(norm_chars(text, nl_)), "n": len(norm_chars(text, nl_))}
                    results.append(row)
                    print(json.dumps({k: (v["err"] / max(v["n"], 1) if isinstance(v, dict) else v) for k, v in row.items() if k != "ref"}, ensure_ascii=False), flush=True)
            # 只有朗读、没人说话
            for warm in (False, True):
                seed = zlib.crc32(repr((pair, i, warm, "echo-only")).encode())
                mic, ref, _, _, texts, ts = scene(None, two, 0, warm, seed)
                clean = run_aec(mic, ref)
                cut = max(0, ts - SR // 5)
                mic, clean = mic[cut:], clean[cut:]
                row = {"pair": pair, "i": i, "warm": warm, "enr": None, "echo_only": True}
                for k, x, f in (("raw", mic, None), ("aec", clean, None), ("aec+f", clean, texts[-1])):
                    h = recognize(x, rec, nl_, pack, vad_model, f, tl if f else None)
                    row[k] = {"hyp": h, "chars": len(norm_chars(h, nl_))}
                results.append(row)
    if a.out:
        a.out.write_text(json.dumps(results, ensure_ascii=False, indent=1))
    summarize(results)


def summarize(results):
    from collections import defaultdict
    agg = defaultdict(lambda: [0, 0])
    eo = defaultdict(lambda: [0, 0])
    for r in results:
        if r.get("echo_only"):
            for k in ("raw", "aec", "aec+f"):
                eo[(r["pair"], r["warm"], k)][0] += r[k]["chars"]
                eo[(r["pair"], r["warm"], k)][1] += 1 if r[k]["chars"] > 0 else 0
            continue
        for k in ("near", "pause", "raw", "aec", "aec+f"):
            g = agg[(r["pair"], r["warm"], r["enr"], k)]
            g[0] += r[k]["err"]
            g[1] += r[k]["n"]
    keys = sorted({k[:3] for k in agg})
    print("说话:朗读  热  回声比  | 无朗读  现状丢弃  不消回声  消回声  消回声+文字过滤")
    for p, w, e in keys:
        vals = [agg[(p, w, e, k)] for k in ("near", "pause", "raw", "aec", "aec+f")]
        print(f"{p:7s} {'热' if w else '冷'} {e:+5.0f}dB | " + "  ".join(f"{100 * x[0] / max(x[1], 1):6.1f}%" for x in vals))
    print("只有朗读时误识别出字（总字数/出字的条数）：")
    for (p, w, k), v in sorted(eo.items()):
        print(f"  {p} {'热' if w else '冷'} {k:6s} {v[0]} / {v[1]}")


if __name__ == "__main__":
    main()
