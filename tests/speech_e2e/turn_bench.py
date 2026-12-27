#!/usr/bin/env python3
"""“这句说完了吗”小模型（Smart Turn v3 系）离线实测：停顿到 0.5 秒时能不能提前切句（D-010 第 1 项，先量再定）。

App 现在：Silero 说话检测（阈值 0.5、窗口 512、最短 0.25 秒）连续安静满 1.0 秒才切出一句，为了不随意中断（★R13）。
想法：停顿到 0.5 秒时把“当前这段话”喂给 Smart Turn，它很确定说完了（P > 阈值）就提前切，拿不准照旧等 1.0 秒。

口径（每条录音单独成一条测试流：0.5 秒底噪 + 录音 + 1.5 秒底噪，底噪是 1e-4 的高斯噪声，和 early_asr_bench 一样）：
  - 两路说话检测都按 App 参数跑（sherpa-onnx VoiceActivityDetector，逐窗喂、每窗取已切好的段）：
    “正式”一路 min_silence=1.0，“提前”一路 min_silence=0.5。提前那路每切出一段 = 一个“停顿到 0.5 秒”的时刻。
  - 正例（真说完）：录音最后一段话后面的停顿（这条录音是一整句/一整轮）。对话语料（manifest 带 dlg/t0/speaker）里，
    下一条是同一说话人、间隔 < 1 秒接着说的，录音末尾不算“说完”，不进正例。
    命中 = P > 阈值；命中时省下的等待 = 正式那路切出时刻 − 提前那路切出时刻（约 0.5 秒）。
  - 反例①自然停顿：录音中间、提前那路切了但正式那路没切的停顿（停顿在 0.5～1.0 秒之间，后面同一人接着说）。
    App 现在不会在这里切，Smart Turn 说“说完了”就是新增的误切。录音中间停顿 ≥1.0 秒的地方 App 本来就切，不计。
  - 反例②人为构造“说到一半想词”：在录音里一句话中段（离开头、结尾都 ≥0.8 秒）找 Silero 概率的短低谷（<0.5 持续 64～480 ms，
    即词/短语之间的气口），从低谷处截断，后面接 0.5 秒底噪；找不到低谷就取中段 30%～70% 里能量最低的 20 ms 处（另记数）。
  - 喂给模型的音频 = 当前这段话：从正式那路上次切句以来提前那路第一段的起点，往前补最多 1 秒（App 的 PreRoll，不补到上一句里），
    到这段话的终点再加 --tail 秒（默认 0.2，Pipecat 官方用法是说话检测停 0.2 秒后跑），只取最后 8 秒。
  - 特征按官方 inference.py（WhisperFeatureExtractor(chunk_length=8)）：16 kHz，不足 8 秒前面补零（话放在最后），
    先对补好的整 8 秒做零均值单位方差（do_normalize），再算 Whisper 对数梅尔（n_fft 400、hop 160、80 维 slaney，
    log10、截到最大值−8、(x+4)/4，去掉最后一帧 → 80×800）。输出已是 sigmoid 概率。本文件里是纯 numpy 实现，
    已和 transformers 4.46 的 WhisperFeatureExtractor 逐元素对过（见报告）。

用法：
  python3 -I tests/speech_e2e/turn_bench.py --model <smart-turn-v3.2-cpu.onnx> --silero <silero_vad.onnx> \\
      --set zh:/tmp/st_data/conv-zh/zh:conv:350 --set zh:/tmp/ea_data/zh:oral:250 --set zh:/tmp/ea_data/zh:read:120 \\
      [--tail 0.2] [--thresholds 0.5,0.7,0.8,0.9,0.95,0.98] [--out 结果.json] [--threads 1]
  --set 语言:目录(内有 manifest.jsonl 和 wav/):类别:最多几条；类别 conv=整个目录都是对话，oral=只取 style 为
        conversational/spontaneous/phone/noisy/accented 的，read=只取 style=read 的。同一语言可以给多个 --set。
  --speed 只测每次推理耗时（单线程/2 线程，含特征提取），不跑数据。
  --out 存每个停顿点的明细（语言、类别、来源、P），报告的表由 --report 从一个或多个结果文件汇总出来：
  python3 -I tests/speech_e2e/turn_bench.py --report a.json b.json ...
需要 onnxruntime、sherpa-onnx、numpy。模型在 release model-mirror：smart-turn-v3.2-cpu.onnx（int8，8.7 MB）等，
由 .github/workflows/mirror-smart-turn.yml 从 HF pipecat-ai/smart-turn-v3（BSD-2）镜像。
"""
import argparse
import json
import random
import time
import wave
from pathlib import Path

import numpy as np

SR = 16000
WIN = 512
PRE = SR  # PRE_ROLL_SAMPLES（1 秒）
MAXLEN = 8 * SR
ORAL = {"conversational", "spontaneous", "phone", "noisy", "accented"}
THS = (0.5, 0.7, 0.8, 0.9, 0.95, 0.98)


# ---------------- Whisper 特征（和 transformers WhisperFeatureExtractor 一致） ----------------
def _hz_to_mel(f):
    f = np.asarray(f, dtype=np.float64)
    mel = f / (200.0 / 3)
    logstep = np.log(6.4) / 27.0
    return np.where(f >= 1000.0, 15.0 + np.log(np.maximum(f, 1e-10) / 1000.0) / logstep, mel)


def _mel_to_hz(m):
    m = np.asarray(m, dtype=np.float64)
    f = m * (200.0 / 3)
    logstep = np.log(6.4) / 27.0
    return np.where(m >= 15.0, 1000.0 * np.exp(logstep * (m - 15.0)), f)


def mel_filters(n_freq=201, n_mels=80, sr=SR):
    mel_pts = np.linspace(_hz_to_mel(0.0), _hz_to_mel(sr / 2), n_mels + 2)
    filt_f = _mel_to_hz(mel_pts)
    fft_f = np.linspace(0, sr // 2, n_freq)
    diff = np.diff(filt_f)
    slopes = filt_f[None, :] - fft_f[:, None]
    down = -slopes[:, :-2] / diff[:-1]
    up = slopes[:, 2:] / diff[1:]
    fb = np.maximum(0.0, np.minimum(down, up))
    fb *= 2.0 / (filt_f[2:n_mels + 2] - filt_f[:n_mels])  # slaney 归一
    return fb  # (201, 80)


_FB = mel_filters()
_WIN = 0.5 - 0.5 * np.cos(2 * np.pi * np.arange(400) / 400)  # 周期 hann


def whisper_features(audio):
    """audio: float32 16k。返回 (1, 80, 800) float32。"""
    x = np.asarray(audio, dtype=np.float32)
    if len(x) > MAXLEN:
        x = x[-MAXLEN:]
    elif len(x) < MAXLEN:
        x = np.pad(x, (MAXLEN - len(x), 0))
    x = x.astype(np.float64)
    x = (x - x.mean()) / np.sqrt(x.var() + 1e-7)
    xp = np.pad(x, (200, 200), mode="reflect")
    n_frames = 1 + (len(xp) - 400) // 160
    idx = np.arange(400)[None, :] + 160 * np.arange(n_frames)[:, None]
    spec = np.abs(np.fft.rfft(xp[idx] * _WIN, n=400, axis=1)) ** 2  # (801, 201)
    mel = spec @ _FB  # (801, 80)
    logm = np.log10(np.maximum(mel, 1e-10)).T[:, :-1]
    logm = np.maximum(logm, logm.max() - 8.0)
    logm = (logm + 4.0) / 4.0
    return logm[None].astype(np.float32)


class Turn:
    def __init__(self, model, threads=1):
        import onnxruntime as ort
        so = ort.SessionOptions()
        so.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
        so.inter_op_num_threads = 1
        so.intra_op_num_threads = threads
        so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        self.s = ort.InferenceSession(str(model), sess_options=so, providers=["CPUExecutionProvider"])

    def prob(self, audio):
        return float(self.s.run(None, {"input_features": whisper_features(audio)})[0][0, 0])


# ---------------- 说话检测（和 early_asr_bench 一样的 App 参数） ----------------
def vad(silero, silence):
    import sherpa_onnx
    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = str(silero)
    cfg.silero_vad.threshold = 0.5
    cfg.silero_vad.min_silence_duration = silence
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.max_speech_duration = 25
    cfg.silero_vad.window_size = WIN
    cfg.sample_rate = SR
    cfg.num_threads = 1
    return sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=120)


def segments(v, stream):
    """逐窗喂录音，返回 [(起点采样, 终点采样, 切出时刻采样)]"""
    v.reset()
    out = []
    for i in range(0, len(stream) - WIN + 1, WIN):
        v.accept_waveform(stream[i:i + WIN])
        while not v.empty():
            f = v.front
            out.append((int(f.start), int(f.start) + len(f.samples), i + WIN))
            v.pop()
    return out


class SileroProb:
    """逐窗 Silero 概率（找词间气口用），v4 接口 x/h/c。"""

    def __init__(self, path):
        import onnxruntime as ort
        so = ort.SessionOptions()
        so.intra_op_num_threads = 1
        self.s = ort.InferenceSession(str(path), sess_options=so, providers=["CPUExecutionProvider"])
        self.names = [i.name for i in self.s.get_inputs()]

    def probs(self, x):
        h = np.zeros((2, 1, 64), np.float32)
        c = np.zeros((2, 1, 64), np.float32)
        out = []
        for i in range(0, len(x) - WIN + 1, WIN):
            feed = {"x": x[None, i:i + WIN].astype(np.float32), "h": h, "c": c}
            p, h, c = self.s.run(None, feed)
            out.append(float(p.reshape(-1)[0]))
        return np.array(out)


def read_wav(p):
    with wave.open(str(p)) as w:
        assert w.getframerate() == SR and w.getnchannels() == 1, p
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768
    return x


def load_set(spec):
    lang, d, kind, n = spec.split(":")
    d = Path(d)
    man = [json.loads(l) for l in open(d / "manifest.jsonl", encoding="utf-8")]
    # 对话语料：同一 dlg 里下一条是同一人、间隔 < 1 秒接着说的，末尾不算说完
    cont = set()
    if any("dlg" in m and "t0" in m for m in man):
        by = {}
        for m in man:
            if "dlg" in m and "t0" in m:
                by.setdefault(m["dlg"], []).append(m)
        for ms in by.values():
            ms.sort(key=lambda m: float(m["t0"]))
            for a, b in zip(ms, ms[1:]):
                if a.get("speaker") == b.get("speaker") and float(b["t0"]) - (float(a["t0"]) + a["dur"]) < 1.0:
                    cont.add(a["id"])
    man = [m for m in man if m.get("corpus") != "synth" and 1.0 <= m.get("dur", 0) <= 40 and (d / m["wav"]).exists()]
    if kind == "oral":
        man = [m for m in man if m.get("style") in ORAL]
    elif kind == "read":
        man = [m for m in man if m.get("style") == "read"]
    rng = random.Random(16)
    rng.shuffle(man)
    man = man[:int(n)]
    return lang, kind, [(d / m["wav"], m["id"], m.get("corpus", ""), m["id"] in cont) for m in man]


def find_cut(clip, sp):
    """在一句话中段找词间气口，返回 (截断采样, 来源)。sp = Silero 逐窗概率。"""
    sp_on = np.where(sp >= 0.5)[0]
    if len(sp_on) < 10:
        return None
    a, b = sp_on[0], sp_on[-1]
    lo, hi = a + int(0.8 * SR / WIN), b - int(0.8 * SR / WIN)
    if hi <= lo:
        return None
    dips = []
    i = lo
    while i < hi:
        if sp[i] < 0.5:
            j = i
            while j < len(sp) and sp[j] < 0.5:
                j += 1
            if 2 <= j - i <= 15 and j < b:
                dips.append(i)
            i = j
        else:
            i += 1
    if dips:
        k = dips[len(dips) // 2]
        return (k + 1) * WIN, "气口"
    s0, s1 = int((a + 0.3 * (b - a)) * WIN), int((a + 0.7 * (b - a)) * WIN)
    if s1 - s0 < 640:
        return None
    e = np.convolve(clip[s0:s1] ** 2, np.ones(320) / 320, mode="valid")
    return s0 + int(np.argmin(e)) + 160, "能量最低处"


def run(a):
    turn = Turn(a.model, a.threads)
    sil = SileroProb(a.silero)
    vmain, vearly = vad(a.silero, 1.0), vad(a.silero, 0.5)
    tail = int(a.tail * SR)
    rows = []
    for spec in a.set:
        lang, kind, items = load_set(spec)
        t_start = time.time()
        for k, (wav, cid, corpus, cont) in enumerate(items):
            clip = read_wav(wav)
            noise = (np.random.default_rng(k).standard_normal(len(clip) + 3 * SR) * 1e-4).astype(np.float32)
            lead = SR // 2
            stream = np.concatenate([noise[:lead], clip, noise[lead:lead + int(1.5 * SR)]])
            main = segments(vmain, stream)
            early = segments(vearly, stream)
            if not early:
                continue
            for i, (es, ee, eat) in enumerate(early):
                last = i == len(early) - 1
                # 这一处正式那路有没有切：有一段正式段的终点和它几乎一样（±0.1 秒），并且切出时刻更晚
                mcut = [at for st, en, at in main if abs(en - ee) <= SR // 10 and at >= eat]
                if last:
                    if cont:
                        continue
                    typ = "pos"
                elif mcut:
                    continue  # 句中停顿 ≥1.0 秒，App 现在本来就切
                else:
                    typ = "nat"
                last_cut = max([at for st, en, at in main if at <= eat] or [-1])
                prev_end = max([en for st, en, at in main if at <= eat] or [0])
                cs = min([s2 for s2, e2, a2 in early[:i + 1] if a2 > last_cut and s2 >= prev_end] or [es])
                frm = max(prev_end, cs - PRE, 0)
                audio = stream[frm:ee + tail]
                p = turn.prob(audio)
                saved = (min(mcut) - eat) / SR if (typ == "pos" and mcut) else (0.5 if typ == "pos" else 0.0)
                rows.append(dict(lang=lang, kind=kind, corpus=corpus, id=cid, typ=typ, p=round(p, 5),
                                 dur=round(len(audio) / SR, 2), saved=round(saved, 3)))
            # 反例②：构造“说到一半想词”
            sp = sil.probs(clip)
            cut = find_cut(clip, sp)
            if cut:
                c, src = cut
                on = int(np.argmax(sp >= 0.5)) * WIN
                frm = max(0, on - PRE)
                audio = np.concatenate([clip[frm:c], noise[:tail]])
                p = turn.prob(audio)
                rows.append(dict(lang=lang, kind=kind, corpus=corpus, id=cid, typ="cut", src=src, p=round(p, 5),
                                 dur=round(len(audio) / SR, 2), saved=0.0))
            if (k + 1) % 50 == 0:
                print(f"  {spec}: {k + 1}/{len(items)}  {time.time() - t_start:.0f}s", flush=True)
    return rows


def speed(a):
    rng = np.random.default_rng(0)
    out = {}
    for n in (1, 2):
        t = Turn(a.model, n)
        x = (rng.standard_normal(5 * SR) * 0.05).astype(np.float32)
        for _ in range(3):
            t.prob(x)
        fe, inf = [], []
        for _ in range(30):
            t0 = time.perf_counter()
            f = whisper_features(x)
            t1 = time.perf_counter()
            t.s.run(None, {"input_features": f})
            t2 = time.perf_counter()
            fe.append(t1 - t0)
            inf.append(t2 - t1)
        out[n] = (np.median(fe) * 1000, np.median(inf) * 1000)
        print(f"{n} 线程：特征 {out[n][0]:.1f} ms + 推理 {out[n][1]:.1f} ms = {sum(out[n]):.1f} ms（中位，30 次）")
    return out


def report(files, ths=THS, max_fp=0.005):
    rows = []
    for f in files:
        rows += json.load(open(f))["rows"]
    langs = sorted({r["lang"] for r in rows})
    lines = []
    best = {}
    for lang in langs:
        R = [r for r in rows if r["lang"] == lang]
        pos = [r for r in R if r["typ"] == "pos"]
        nat = [r for r in R if r["typ"] == "nat"]
        cut = [r for r in R if r["typ"] == "cut"]
        kinds = sorted({r["kind"] for r in R})
        lines.append(f"\n### {lang}（{'/'.join(kinds)}；正例 {len(pos)}、自然停顿反例 {len(nat)}、构造反例 {len(cut)}"
                     f"（其中气口 {sum(1 for r in cut if r.get('src') == '气口')}））\n")
        lines.append("| 阈值 | 误切·自然停顿 | 误切·构造 | 命中率（真说完） | 每句平均省 |")
        lines.append("| --- | --- | --- | --- | --- |")
        cand = []
        for th in ths:
            fn = sum(r["p"] > th for r in nat)
            fc = sum(r["p"] > th for r in cut)
            hit = [r for r in pos if r["p"] > th]
            sv = sum(r["saved"] for r in hit) / max(1, len(pos)) * 1000
            rn, rc, rh = fn / max(1, len(nat)), fc / max(1, len(cut)), len(hit) / max(1, len(pos))
            lines.append(f"| {th} | {fn}/{len(nat)}（{rn:.1%}） | {fc}/{len(cut)}（{rc:.1%}） | {len(hit)}/{len(pos)}（{rh:.0%}） | {sv:.0f} ms |")
            if rn <= max_fp and rc <= max_fp and nat and cut:
                cand.append((rh, th, rn, rc, sv))
        # 按语料分（对话/口语/朗读）看最严那档
        for kind in kinds:
            P = [r for r in pos if r["kind"] == kind]
            N = [r for r in nat if r["kind"] == kind]
            C = [r for r in cut if r["kind"] == kind]
            seg = "；".join(f"{th}: 误切 {sum(r['p'] > th for r in N)}/{len(N)}·{sum(r['p'] > th for r in C)}/{len(C)}、命中 {sum(r['p'] > th for r in P) / max(1, len(P)):.0%}"
                            for th in (0.9, 0.95, 0.98))
            lines.append(f"\n- {kind}（正 {len(P)}）：{seg}")
        best[lang] = max(cand) if cand else None
        lines.append(f"\n结论：{'阈值 %s，误切 %.1f%%/%.1f%%，命中 %.0f%%，每句平均省 %.0f ms' % (best[lang][1], best[lang][2] * 100, best[lang][3] * 100, best[lang][0] * 100, best[lang][4]) if best[lang] else '没有一档阈值能让两类误切都 ≤0.5%，不开'}")
        # 反例里 P 最高的几条，方便人工核对
        top = sorted(nat + cut, key=lambda r: -r["p"])[:5]
        lines.append("\n误切风险最大的 5 条：" + "；".join(f"{r['id']}（{r['typ']}，P={r['p']:.3f}）" for r in top))
    return "\n".join(lines), best


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model")
    ap.add_argument("--silero")
    ap.add_argument("--set", action="append", default=[])
    ap.add_argument("--tail", type=float, default=0.2)
    ap.add_argument("--threads", type=int, default=1)
    ap.add_argument("--out")
    ap.add_argument("--speed", action="store_true")
    ap.add_argument("--report", nargs="+")
    ap.add_argument("--thresholds", default=",".join(map(str, THS)))
    a = ap.parse_args()
    ths = tuple(float(x) for x in a.thresholds.split(","))
    if a.report:
        txt, _ = report(a.report, ths)
        print(txt)
        return
    if a.speed:
        speed(a)
        return
    rows = run(a)
    if a.out:
        json.dump(dict(model=str(Path(a.model).name), tail=a.tail, sets=a.set, rows=rows), open(a.out, "w"), ensure_ascii=False)
    print(f"{len(rows)} 个停顿点")


if __name__ == "__main__":
    main()
