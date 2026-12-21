#!/usr/bin/env python3
"""按住说话松手后补录多久（D-003H，roadmap 三之〇〇H 第 3 项，R29 提速 + 不截尾字）。

现在：松手后固定再录 0.25 秒（PTT_TAIL_MS）才停止收音。问题两头：
- 用户说完停了一会儿才松手（常见），这 0.25 秒白等；
- 用户最后一个字还没说完就松手（拖长音、松得早），0.25 秒可能不够，尾字被截。
候选：松手后看麦克风音量，连续安静够 QUIET 毫秒就停，最多等 MAX 毫秒（release_tail_ms 函数，App 镜像 core/ReleaseTail.kt）。
安静门限 = 底噪 × K；底噪用“跟着最低音量走、慢慢往上回”的估计（不用说话检测的概率，App 的 sherpa 接口拿不到逐窗概率）。

量法：真人录音（release speech-e2e real-zh / real-en，2–9 秒、一整句），前后补底噪；用正式说话检测（停顿 1 秒）
切出的终点当“说完的时刻”E，模拟松手时刻 E+d（d<0 = 没说完就松手），各方案截到“停止收音时刻”，整句识别，
和不截（整条录音）的识别结果、人工参考比：一字不差率、字/词错误率、松手到停止收音的平均等待。
条件：clean（录音原样）、babble10（同语种 4–6 人说话声叠 10 dB，模拟嘈杂处）。

用法：python3 tests/speech_e2e/ptt_tail_bench.py --data <real 目录> --models <模型目录> [--langs zh,en] [--n 80] [--out 逐条.jsonl]
"""
import argparse
import json
import random
import re
import sys
import time
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
from early_asr_bench import SR, WIN, read_wav, segments, vad  # noqa: E402

import sherpa_onnx  # noqa: E402

RELEASE_OFFSETS = (-0.4, -0.25, -0.1, 0.0, 0.2, 0.5)

# ---- 和 App core/ReleaseTail.kt 一致（改这里要同步改那边）----
FRAME_MS = WIN * 1000 // SR          # 32 ms 一窗
APP_PARAMS = (0.35, 96, 350)          # App 现用：概率门限、连续安静毫秒、最多等（D-003H 定）
FLOOR_MIN = 1e-4                      # 音量对照用（数字静音）


def release_tail_ms(probs_after, p_quiet, quiet_ms, max_ms):
    """松手后逐窗“是说话”的概率（说话检测模型逐窗算，松手那一刻起），返回该在松手后多少毫秒停止收音。
    连续 quiet_ms 概率都低于 p_quiet 就停；一直像在说话最多等 max_ms。"""
    run = 0
    for i, p in enumerate(probs_after):
        t = (i + 1) * FRAME_MS
        run = run + FRAME_MS if p < p_quiet else 0
        if run >= quiet_ms or t >= max_ms:
            return t
    return max_ms


def energy_tail_ms(levels_after, th, quiet_ms, max_ms):
    """对照：同样规则，但看音量是否低于门限 th"""
    run = 0
    for i, lv in enumerate(levels_after):
        t = (i + 1) * FRAME_MS
        run = run + FRAME_MS if lv < th else 0
        if run >= quiet_ms or t >= max_ms:
            return t
    return max_ms
# ---- 镜像结束 ----


def frame_rms(x):
    n = len(x) // WIN
    f = x[:n * WIN].reshape(n, WIN)
    return np.sqrt((f ** 2).mean(axis=1))


def norm_text(s, lang):
    s = s.lower()
    s = re.sub(r"[^\w\s']", " ", s)
    return list(s.replace(" ", "")) if lang in ("zh", "ja") else s.split()


def ed(a, b):
    d = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        p, d[0] = d[0], i
        for j in range(1, len(b) + 1):
            p, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, p + (a[i - 1] != b[j - 1]))
    return d[len(b)]


def babble_noise(n, pool, rng):
    out = np.zeros(n, np.float32)
    for _ in range(int(rng.integers(4, 7))):
        w = pool[int(rng.integers(len(pool)))]
        ww = np.tile(w, int(np.ceil(n / len(w))) + 1)
        st = int(rng.integers(0, len(w)))
        seg = ww[st:st + n]
        out += seg / (np.sqrt(np.mean(seg ** 2)) + 1e-9)
    # 远处的人：简单低通
    k = np.ones(4, np.float32) / 4
    return np.convolve(out, k, mode="same").astype(np.float32)


def mix(x, nz, snr_db):
    sp = np.sqrt(np.mean(x[np.abs(x) > 0.02 * np.abs(x).max()] ** 2))
    return (x + nz / (np.sqrt(np.mean(nz ** 2)) + 1e-9) * sp / (10 ** (snr_db / 20))).astype(np.float32)


class SileroProb:
    """逐窗说话概率（和 sherpa Vad.compute 同一个模型、同样每窗 512 采样带状态）"""
    def __init__(self, path):
        import onnxruntime as ort
        o = ort.SessionOptions()
        o.intra_op_num_threads = 1
        self.s = ort.InferenceSession(str(path), o)

    def probs(self, x):
        h = np.zeros((2, 1, 64), np.float32)
        c = np.zeros((2, 1, 64), np.float32)
        out = []
        for i in range(0, len(x) - WIN + 1, WIN):
            p, h, c = self.s.run(None, dict(x=x[i:i + WIN][None, :].astype(np.float32), h=h, c=c))
            out.append(float(p[0][0]))
        return np.array(out)


def policies():
    out = [("固定 0", None), ("固定 0.25 秒（现状）", None), ("固定 0.5 秒", None)]
    for q, mx in ((64, 500), (96, 500), (96, 350)):
        out.append((f"说话概率<0.35 连续{q}ms 最多{mx}", ("p", 0.35, q, mx)))
    out.append(("音量 底噪×(说话/底噪)^0.5 连续96ms 最多500", ("e", 0.5, 96, 500)))
    return out


FIXED = {"固定 0": 0, "固定 0.25 秒（现状）": 250, "固定 0.5 秒": 500}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True)
    ap.add_argument("--models", required=True)
    ap.add_argument("--langs", default="zh,en")
    ap.add_argument("--n", type=int, default=80)
    ap.add_argument("--conds", default="clean,babble10")
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--out", default="")
    a = ap.parse_args()

    sv = next(Path(a.models).glob("sherpa-onnx-sense-voice-*"))
    rec = sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(sv / "model.int8.onnx"), tokens=str(sv / "tokens.txt"), num_threads=a.threads, use_itn=True)

    def asr(x):
        s = rec.create_stream()
        s.accept_waveform(SR, x)
        rec.decode_stream(s)
        return re.sub(r"<\|[^|]*\|>", "", s.result.text).strip()

    fo = open(a.out, "w", encoding="utf-8") if a.out else None
    pol = policies()
    vmain = vad(a.models, 1.0)
    sil = SileroProb(Path(a.models) / "silero_vad.onnx")
    for lang in a.langs.split(","):
        d = Path(a.data) / lang
        man = [json.loads(l) for l in open(d / "manifest.jsonl", encoding="utf-8")]
        man = [m for m in man if m.get("corpus") != "synth" and 2.0 <= m.get("dur", 0) <= 9.0 and (d / m["wav"]).exists()]
        random.Random(13).shuffle(man)
        pool = [read_wav(d / m["wav"]) for m in man[a.n:a.n + 30]]
        man = man[:a.n]
        for cond in a.conds.split(","):
            st = {(p, off): dict(n=0, same=0, err=0, ref=0, wait=[], cut=0) for p, _ in pol for off in RELEASE_OFFSETS}
            full_err = full_ref = 0
            used = 0
            t0 = time.time()
            for k, m in enumerate(man):
                rng = np.random.default_rng(k)
                x = read_wav(d / m["wav"])
                lead, trail = int(0.5 * SR), int(2.0 * SR)
                # 前后补录音自己的底噪（最安静的 0.32 秒反复接），不然补的安静比录音里的底噪还静，音量门限会被带偏
                fr = frame_rms(x)
                q = int(np.argmin(np.convolve(fr, np.ones(10), mode="valid")))
                quiet = x[q * WIN:(q + 10) * WIN]
                def pad(n):
                    reps = [quiet if i % 2 == 0 else quiet[::-1] for i in range(n // len(quiet) + 1)]
                    return np.concatenate(reps)[:n]
                bg = 0
                clean = np.concatenate([pad(lead), x, pad(trail)]).astype(np.float32)
                stream = clean
                if cond.startswith("babble"):
                    snr = float(cond[len("babble"):])
                    nz = babble_noise(len(stream), pool, rng)
                    # 按说话部分定信噪比
                    stream = stream + nz / (np.sqrt(np.mean(nz ** 2)) + 1e-9) * (
                        np.sqrt(np.mean(x[np.abs(x) > 0.02 * np.abs(x).max()] ** 2)) / 10 ** (snr / 20))
                    stream = stream.astype(np.float32)
                # “说完的时刻”：在干净版本上用正式说话检测（停顿 1 秒）的终点
                segs = segments(vmain, clean)
                if len(segs) != 1:
                    continue
                s0, seg, _ = segs[0]
                end = s0 + len(seg)
                used += 1
                ref = norm_text(m["text"], lang)
                text_full = asr(stream)
                full_err += ed(norm_text(text_full, lang), ref)
                full_ref += len(ref)
                lv = frame_rms(stream)
                pr = sil.probs(stream)
                # 音量对照：底噪 = 3 窗平均音量的最低值，说话音量 = 说话概率>0.5 的窗的音量中位数（只用松手前的）
                cache = {}
                for off in RELEASE_OFFSETS:
                    rel = end + int(off * SR)
                    rf = rel // WIN  # 松手那一窗
                    for name, prm in pol:
                        if prm is None:
                            wait = FIXED[name]
                        elif prm[0] == "p":
                            wait = release_tail_ms(pr[rf:], *prm[1:])
                        else:
                            before = lv[:rf]
                            fl = max(float(np.convolve(before, np.ones(3) / 3, mode="valid").min()), FLOOR_MIN)
                            sp = before[pr[:rf] > 0.5]
                            spl = float(np.median(sp)) if len(sp) else fl * 10
                            wait = energy_tail_ms(lv[rf:], fl * max(spl / fl, 1.0) ** prm[1], *prm[2:])
                        stop = min(rel + wait * SR // 1000, len(stream))
                        if stop not in cache:
                            cache[stop] = asr(stream[:stop])
                        hyp = cache[stop]
                        s = st[(name, off)]
                        s["n"] += 1
                        s["same"] += hyp == text_full
                        s["err"] += ed(norm_text(hyp, lang), ref)
                        s["ref"] += len(ref)
                        s["wait"].append(wait)
                        if fo:
                            fo.write(json.dumps(dict(lang=lang, cond=cond, id=m["id"], off=off, policy=name, wait_ms=wait,
                                                     same=hyp == text_full, hyp=hyp, full=text_full), ensure_ascii=False) + "\n")
                if (k + 1) % 20 == 0:
                    print(f"  {lang}/{cond} {k + 1}/{len(man)} {time.time() - t0:.0f}s", flush=True)
            unit = "字" if lang in ("zh", "ja") else "词"
            print(f"\n## {lang} · {cond}：{used} 句（整条不截的{unit}错误率 {full_err / max(full_ref, 1):.1%}）")
            print(f"每格：和整条识别一字不差率 / {unit}错误率 / 松手到停止收音平均等待。d = 松手时刻 − 说完时刻（负 = 没说完就松手）\n")
            print("| 方案 | " + " | ".join(f"d={o:+.2f}s" for o in RELEASE_OFFSETS) + " | 平均等待 |")
            print("| --- |" + " --- |" * (len(RELEASE_OFFSETS) + 1))
            for name, _ in pol:
                cells = []
                waits = []
                for off in RELEASE_OFFSETS:
                    s = st[(name, off)]
                    waits += s["wait"]
                    cells.append(f"{s['same'] / max(s['n'], 1):.0%} / {s['err'] / max(s['ref'], 1):.1%} / {np.mean(s['wait']):.0f}")
                print(f"| {name} | " + " | ".join(cells) + f" | {np.mean(waits):.0f} ms |")
    if fo:
        fo.close()


if __name__ == "__main__":
    main()
