#!/usr/bin/env python3
"""对话后精修的整段分人评测：真人对话（release speech-e2e 的 conv-*，同 D-016S）上比
在线分人（旁听模式现用，speaker_tracker.py，最多 3 人）和整段分人（offline_cluster.py，各阈值）。
两种条件：原始录音（每人各自手机，偏容易）、模拟一台手机放中间（同屋混响 RT60 0.5 s + 底噪 15 dB，同 spk_a3）。
数据和模型用 tests/speaker/fetch.sh 的位置（/tmp/spk）。声纹缓存到 /tmp/spk/emb_<条件>.npz。
用法：python3 tests/refine/eval_cluster.py [--out tests/refine/results/eval.json]
"""
import sys, os, json, time, collections
import numpy as np
H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(H, "..", "speaker")); sys.path.insert(0, os.path.join(H, "..", "speech_e2e")); sys.path.insert(0, H)
from spk_a import sessions, read, err
import offline_cluster as OC
import speaker_tracker as ST
import sherpa_onnx as so

M = "/tmp/spk/models/3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx"
S = sessions(); keys = sorted(S)


def room(k, v):
    """同 tests/speaker/spk_a3.py：同一段对话每人一条不同位置的房间混响（RT60 0.5 s）+ 同一份底噪 15 dB"""
    import zlib
    import acoustics as A
    from scipy import signal
    rng = np.random.default_rng(zlib.crc32("|".join(k).encode()))
    hs = {s: A.rir(0.5, rng, direct=rng.uniform(0.6, 1.0)) for s in set(r["spk"] for r in v)}
    out = {}
    for r in v:
        x = read(r["wav"]); y = signal.fftconvolve(x, hs[r["spk"]])[:len(x)].astype(np.float32)
        nz = A.pink(len(y), rng); y = y + nz * np.sqrt(np.mean(y ** 2) / np.mean(nz ** 2)) / 10 ** (15 / 20)
        out[r["wav"]] = y / max(1e-3, np.abs(y).max()) * 0.5
    return out


def embeds(cond):
    cache = f"/tmp/spk/emb_{cond}.npz"
    if os.path.exists(cache):
        z = np.load(cache, allow_pickle=True); return z["E"].item()
    ex = so.SpeakerEmbeddingExtractor(so.SpeakerEmbeddingExtractorConfig(model=M, num_threads=2))
    E = {}
    for k in keys:
        ys = room(k, S[k]) if cond == "room" else {r["wav"]: read(r["wav"]) for r in S[k]}
        for w, y in ys.items():
            s = ex.create_stream(); s.accept_waveform(16000, y); s.input_finished()
            E[w] = np.array(ex.compute(s), dtype=np.float32)
    np.savez(cache, E=np.array(E, dtype=object)); return E


def run(E, fn):
    n = e = 0; by = collections.defaultdict(lambda: [0, 0]); spk_err = 0; t = 0.0
    for k in keys:
        v = S[k]; truth = [r["spk"] for r in v]
        t0 = time.perf_counter(); lab = fn([E[r["wav"]] for r in v], [r["dur"] for r in v]); t += time.perf_counter() - t0
        er = err(truth, lab); e += er * len(v); n += len(v); by[k[0]][0] += er * len(v); by[k[0]][1] += len(v)
        spk_err += abs(len(set(lab)) - len(set(truth)))
    return dict(err=round(100 * e / n, 1), by={l: round(100 * a / b, 1) for l, (a, b) in sorted(by.items())},
                speaker_count_off=spk_err, dialogs=len(keys), segs=n, sec=round(t, 1))


def online(embs, durs):
    tr = ST.SpeakerTracker(3) if hasattr(ST, "SpeakerTracker") else None
    lab = []
    for i, (e, d) in enumerate(zip(embs, durs)):
        dec = tr.classify(list(map(float, e)), d); tr.commit(i, dec[0] if isinstance(dec, tuple) else dec.label, list(map(float, e)), d)
        lab.append(dec[0] if isinstance(dec, tuple) else dec.label)
    return lab


if __name__ == "__main__":
    out = {}
    for cond in ("base", "room"):
        E = embeds(cond)
        res = {"online_max3": run(E, online)}
        res["refine"] = run(E, lambda a, b: OC.cluster([list(map(float, x)) for x in a], list(map(float, b))))
        out[cond] = res
        print(cond, json.dumps({k: (v["err"], v["by"], v["speaker_count_off"]) for k, v in res.items()}, ensure_ascii=False), flush=True)
    p = sys.argv[sys.argv.index("--out") + 1] if "--out" in sys.argv else os.path.join(H, "results", "eval_cluster.json")
    os.makedirs(os.path.dirname(p), exist_ok=True); json.dump(out, open(p, "w"), ensure_ascii=False, indent=1)
