#!/usr/bin/env python3
"""收音切段回放测试（R78 不漏听；D-032L 起）。

把一段干净的长录音按“手机放在一边听外放”的条件重新造一遍（变速、混响、压小音量、加底噪、加短响），
按 App 的收音链路（app_chain.vad_segments = AudioCapture 的对照实现）切段，然后查三件事：

1. 每个采样最多交出一次（同一段声音不许交给识别两遍；12-23 真机 4e3b1e7 一场重复交了 10 次 125 秒）。
   例外只有标明的切口重叠（D-033L：12 秒必切后的下一段开头多带切口前 2 秒，文字上再去重）。
2. 有人说话的采样被交出去的比例（漏听；12-23 真机后半场 17 处共 122 秒没录到）。
3. 人声里连着 2.5 秒以上没交出去的空白有几处。

条件：原速 / 1.25 倍速 × 音量标称 / 小 3 dB / 小 6 dB / 每 2 秒一声短响 × 停顿 0.44 / 0.8 / 1.0 秒。
通道和底噪是通用的近似（带通 + 混响 + 带低频杂音的起伏底噪），不含任何真机数据。

用法：
  python3 tests/speech_e2e/capture_replay.py --wav-dir <长段录音目录> --vad <silero_vad.onnx> [--seconds 280] [--json 结果.json]
门槛不过时退出码 1。
"""
import argparse
import glob
import json
import os
import sys

import numpy as np
import soundfile as sf
from scipy import signal

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import app_chain as ac  # noqa: E402

SR = 16000
VOICE_DB = -55.0    # 人声（较响的那四分之一帧）放大前的电平，dBFS；12-23 两次真机都在 −55 上下
NOISE_DB = -63.0    # 底噪电平，dBFS
GAP_SECONDS = 2.5

# 门槛：分析线 12-23 定的验收（音量小一档 98% 以上、小两档 90% 以上），标称同小一档
MIN_COVER = {"标称": 0.98, "小3dB": 0.98, "小6dB": 0.90, "短响": 0.97}


def load_clean(wav_dir, seconds):
    """把目录里的录音按文件名顺序接起来，接够 seconds 秒（每条归一到同样响度）"""
    out, n = [], 0
    for f in sorted(glob.glob(os.path.join(wav_dir, "**", "*.wav"), recursive=True)):
        x, sr = sf.read(f, dtype="float32")
        if x.ndim > 1:
            x = x.mean(1)
        if sr != SR:
            x = signal.resample_poly(x, SR, sr).astype(np.float32)
        r = float(np.sqrt((x ** 2).mean()))
        if r <= 0:
            continue
        out.append(x * (0.05 / r))
        n += len(x)
        if n >= seconds * SR:
            break
    if not out:
        raise SystemExit(f"{wav_dir} 里没有 wav")
    return np.concatenate(out)[: int(seconds * SR)].astype(np.float32)


def speed(x, factor):
    """变速（连音高一起变，和视频倍速外放再被手机录到的效果接近）"""
    if factor == 1.0:
        return x
    return signal.resample_poly(x, 100, int(round(100 * factor))).astype(np.float32)


def room(x, rng, rt60=0.4, drr_db=6.0):
    """外放 + 房间：带通（小喇叭和手机话筒都没多少低频高频）加一段混响尾巴"""
    n = int(rt60 * SR)
    t = np.arange(n) / SR
    h = rng.standard_normal(n) * np.exp(-6.9 * t / rt60)
    h[:80] = 0
    h *= 10 ** (-drr_db / 20) / np.sqrt((h ** 2).sum())
    h[0] = 1.0
    y = signal.fftconvolve(x, h)[: len(x)]
    b, a = signal.butter(2, [250 / 8000, 5000 / 8000], "band")
    return signal.lfilter(b, a, y).astype(np.float32)


def noise(n, rng, flutter_db=2.0):
    """底噪：粉红噪声 + 200 Hz 以下的低频杂音（比别处高十几 dB）+ 音量起伏"""
    w = rng.standard_normal(n + 2048)
    f = np.fft.rfftfreq(len(w), 1 / SR)
    shape = 1 / np.sqrt(np.maximum(f, 20.0))
    shape *= np.where(f < 200, 10 ** (14 / 20), 1.0)
    z = np.fft.irfft(np.fft.rfft(w) * shape, len(w))[:n]
    z /= np.sqrt((z ** 2).mean())
    k = n // 256 + 2
    fast = signal.lfilter([0.3], [1, -0.7], rng.standard_normal(k))
    slow = signal.lfilter([0.02], [1, -0.98], rng.standard_normal(k))
    mod = fast / fast.std() * 0.8 + slow / slow.std() * 0.6
    mod = np.interp(np.arange(n), np.arange(k) * 256, mod) * flutter_db
    return (z * 10 ** (mod / 20)).astype(np.float32)


def bang(rng, level_db=-30.0, dur=0.18):
    """一声短响（敲桌子、放杯子）：很快衰减的宽带噪声加一点 2 kHz 附近的响"""
    n = int(dur * SR)
    t = np.arange(n) / SR
    c = rng.standard_normal(n) * np.exp(-t / 0.05) + 0.7 * np.sin(2 * np.pi * 1900 * t) * np.exp(-t / 0.08)
    return (c / np.sqrt((c ** 2).mean()) * 10 ** (level_db / 20)).astype(np.float32)


def device(clean, rng, level_db=0.0, bangs=0.0):
    """手机实际录到的声音。level_db：人声比标称再调多少；bangs：平均每隔几秒一声短响（0 = 不加）"""
    r = room(clean, rng)
    fr = r[: len(r) // 1600 * 1600].reshape(-1, 1600)
    loud = np.percentile(20 * np.log10(np.sqrt((fr ** 2).mean(1)) + 1e-9), 75)
    x = r * 10 ** ((VOICE_DB + level_db - loud) / 20)
    x = x + noise(len(x), rng) * 10 ** (NOISE_DB / 20)
    if bangs:
        t = bangs * rng.uniform(0.3, 1.0)
        while t * SR < len(x) - 4000:
            c = bang(rng)
            i = int(t * SR)
            x[i:i + len(c)] += c
            t += bangs * rng.uniform(0.6, 1.4)
    return (np.round(np.clip(x, -1, 1) * 32767) / 32768).astype(np.float32)


def speech_mask(clean, vad_model):
    """哪些采样有人在说话：对干净录音跑一遍说话检测（停顿 0.2 秒）"""
    v = ac._make_vad(vad_model, 0.2)
    m = np.zeros(len(clean), bool)

    def drain():
        while not v.empty():
            s, n = v.front.start, len(v.front.samples)
            v.pop()
            m[s:s + n] = True

    for i in range(0, len(clean) - 511, 512):
        v.accept_waveform(clean[i:i + 512])
        drain()
    v.flush()
    drain()
    return m


def replay(x, truth, vad_model, pause, lang="en", smart=None):
    """按 App 的链路切段，返回覆盖情况。smart = 草稿识别器：走按意思切段那条路（D-001D，不看 pause）"""
    spans, overlaps = [], []
    if smart is not None:
        ps = ac.smart_segments(x, lang, smart)
        segs, spans, overlaps = [p["core"] for p in ps], [(p["from"], p["e"]) for p in ps], [0] * len(ps)
    else:
        segs = ac.vad_segments(x, vad_model, silence=pause, lang=lang, spans=spans, overlaps=overlaps)
    assert len(segs) == len(spans) == len(overlaps)
    count = np.zeros(len(x), np.int16)
    for (a, b), s, ov in zip(spans, segs, overlaps):
        # 切口重叠（D-033L）：必切后的下一段开头多带的那截是有意重复的，不算在“只交一次”里，但必须正好是切口前的录音
        assert b - a == len(s) - ov, "段的起止和交出的采样数对不上"
        assert 0 <= ov <= ac.SEAM_OVERLAP_SECONDS * SR
        count[a:b] += 1
    got = count > 0
    miss = truth & ~got
    # 人声里连着没交出去的空白
    gaps, run = [], 0
    for v in miss:
        if v:
            run += 1
        else:
            if run >= GAP_SECONDS * SR:
                gaps.append(round(run / SR, 1))
            run = 0
    if run >= GAP_SECONDS * SR:
        gaps.append(round(run / SR, 1))
    d = np.array([b - a for a, b in spans]) / SR if spans else np.zeros(1)
    return {
        "segments": len(spans),
        "delivered_s": round(float(got.sum()) / SR, 1),
        "twice_s": round(float((count > 1).sum()) / SR, 2),
        "overlap_segments": int(sum(1 for o in overlaps if o > 0)),
        "overlap_s": round(sum(overlaps) / SR, 1),
        "cover": round(float((truth & got).sum()) / max(int(truth.sum()), 1), 4),
        "gaps": gaps,
        "seg_median_s": round(float(np.median(d)), 1),
        "seg_max_s": round(float(d.max()), 1),
    }


CONDITIONS = [("标称", 0.0, 0.0), ("小3dB", -3.0, 0.0), ("小6dB", -6.0, 0.0), ("短响", 0.0, 2.0)]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--wav-dir", required=True)
    ap.add_argument("--vad", required=True)
    ap.add_argument("--seconds", type=float, default=280.0)
    ap.add_argument("--speeds", default="1.0,1.25")
    ap.add_argument("--pauses", default="0.44,0.8,1.0")
    ap.add_argument("--smart", help="草稿识别模型目录（voxnexus-en 等）：再按“按意思切段”那条路跑一遍，门槛一样（D-001D）")
    ap.add_argument("--json")
    ap.add_argument("--no-gate", action="store_true", help="只量不卡（扫参数用）")
    a = ap.parse_args()
    from pathlib import Path
    smart = ac.build_recognizer(Path(a.smart), "en", 4) if a.smart else None
    rows, bad = [], []
    for sp in [float(v) for v in a.speeds.split(",")]:
        clean = speed(load_clean(a.wav_dir, a.seconds * sp), sp)
        truth = speech_mask(clean, a.vad)
        for name, level, bangs in CONDITIONS:
            x = device(clean, np.random.default_rng(7), level, bangs)
            for pause in [float(v) for v in a.pauses.split(",") if v] + (["按意思"] if smart else []):
                r = replay(x, truth[: len(x)], a.vad, pause, smart=smart if pause == "按意思" else None)
                r.update(speed=sp, condition=name, pause=pause, speech_s=round(float(truth.sum()) / SR, 1))
                rows.append(r)
                ok = r["twice_s"] == 0 and r["cover"] >= MIN_COVER[name]
                if not ok:
                    bad.append(r)
                print("%s 倍速 %.2f %-5s 停顿 %s：盖住人声 %5.1f%%（门槛 %.0f%%） 重复交出 %.2f 秒 空白 %s 段数 %d（带切口重叠 %d 段）段长中位 %.1f 最长 %.1f"
                      % ("通过" if ok else "不过", sp, name, pause, 100 * r["cover"], 100 * MIN_COVER[name], r["twice_s"],
                         r["gaps"], r["segments"], r["overlap_segments"], r["seg_median_s"], r["seg_max_s"]), flush=True)
    if a.json:
        json.dump({"rows": rows, "min_cover": MIN_COVER}, open(a.json, "w"), ensure_ascii=False, indent=1)
    if bad and not a.no_gate:
        print(f"{len(bad)} 项不过")
        sys.exit(1)


if __name__ == "__main__":
    main()
