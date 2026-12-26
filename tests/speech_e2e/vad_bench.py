#!/usr/bin/env python3
"""说话检测正式测评（D-001D，用户 12-26 要求扩大样本）：几种说话检测在同一批真人连续说话录音上比。

比的检测（每 32 毫秒一个“有人在说话”的概率）：
  silero      App 旧切法用的 Silero（同一个 onnx）
  ten-app     App 按意思切段用的 TEN（smart_cut.TenVad，和 Kotlin 版同一套算法）
  ten-off     官方 ten-vad 库（装了 ten_vad 才比）
  fire        FireRedVAD 流式 onnx（给了 --fire 才比，慢）
  mix         字幕项目那种两个一起听：任一个判有人就开口，这句 Silero 听到过人声按 Silero 收，否则按 TEN 收

录音怎么来：每条 = 同一段真人对话里连着的几句，按原来的时间间隔接起来（间隔夹在 0.15～2 秒），
再按手机录音的样子过通道、加底噪、压到给定的人声电平（--chan 给真机估出的通道和底噪；不给就用 capture_replay 的通用近似），
再过 App 的自动放大（AutoGain），最后交给各检测——和手机上同一个顺序。

“哪里真有人在说话”不用任何检测来定（不然偏向那个检测）：句子范围里、干净录音这一窗比这句最响的那几窗低不到 30 dB（VAD_TRUTH_DB） 的算说话，
句与句之间的间隔都算停顿。

每个检测、每个门槛量：
  漏话%      真在说话的时间里被当成没人说话、交不出去的比例（按 App 的规则开段：往前补 0.3 秒、停 0.3 秒才算收）
  停顿认出%  句间 ≥0.4 秒的停顿里，检测给出 ≥0.2 秒“没人说话”的比例（认不出就切不了段，只能等兜底硬切）
  收句秒     句间停顿 ≥0.6 秒时，从说完到检测连着 0.2 秒说没人的中位/九成
  句中误停   每分钟有几次在真有人说话时给出 ≥0.25 秒“没人”（按意思切段在这里会去打分、可能下刀）
  耗时       每秒录音算多少毫秒（本机，单线程）

用法：python3 tests/speech_e2e/vad_bench.py --list 清单.jsonl --silero silero_vad.onnx [--chan chan.npz] [--fire fire_red_vad.onnx]
      [--levels=-55,-61,-64,-67] [--json 结果.json]
清单每行：{"id", "lang", "clips": [{"wav": 路径, "t0": 开始秒, "dur": 秒}]}（同一段对话按 t0 排好；没有 t0 的句间垫 0.6 秒），
或 {"id", "lang", "wav": 整条录音, "segs": [[开始秒, 结束秒], ...]}；清单由 vad_bench_list.py 生成。
只打印统计数字，不打印任何录音文字。
"""
import argparse, json, os, sys, time
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
SR, W = 16000, 512
FR = W / SR
TRUTH_DB = float(os.environ.get("VAD_TRUTH_DB", "30"))   # 比这句最响处低多少 dB 以内算在说话


def read(path):
    import soundfile as sf
    x, sr = sf.read(path, dtype="float32", always_2d=True)
    x = x.mean(1)
    if sr != SR:
        from scipy.signal import resample_poly
        x = resample_poly(x, SR, sr).astype(np.float32)
    return x


def stitch(item):
    """按原时间间隔接起来；返回 (干净录音, 每句的 [开始, 结束) 采样)。整条录音带句子时间（"wav" + "segs"）的直接用"""
    if item.get("wav"):
        x = read(item["wav"])
        if item.get("start") is not None:
            x = x[int(item["start"] * SR):int((item["start"] + item["seconds"]) * SR)]
        segs = item.get("segs") or [[0, len(x) / SR]]
        return x, [(int(b * SR), min(int(e * SR), len(x))) for b, e in segs if e * SR > 0 and b * SR < len(x)]
    clips = item["clips"]
    parts, spans, pos, prev_end = [], [], 0, None
    for c in clips:
        x = read(c["wav"])
        if prev_end is not None:
            gap = min(max(float(c["t0"]) - prev_end, 0.15), 2.0) if c.get("t0") not in (None, "") else 0.6
            g = int(gap * SR)
            parts.append(np.zeros(g, np.float32)); pos += g
        parts.append(x); spans.append((pos, pos + len(x))); pos += len(x)
        prev_end = (float(c["t0"]) if c.get("t0") not in (None, "") else 0.0) + float(c.get("dur") or len(x) / SR)
    return np.concatenate(parts), spans


def truth_mask(clean, spans):
    """每窗是不是真在说话：句子范围里，比这句最响的那几窗（九五分位）低不到 30 dB（VAD_TRUTH_DB） 的窗"""
    n = len(clean) // W
    e = 10 * np.log10((clean[:n * W].reshape(n, W) ** 2).mean(1) + 1e-12)
    m = np.zeros(n, bool)
    for b, t in spans:
        i, j = b // W, min(t // W, n)
        if j <= i:
            continue
        top = np.percentile(e[i:j], 95)
        m[i:j] = e[i:j] > top - TRUTH_DB
    # 补上句中短于 0.1 秒的空洞（字和字之间）
    run = 0
    for k in range(n):
        if m[k]:
            if 0 < run <= 3 and k - run - 1 >= 0 and m[k - run - 1]:
                m[k - run:k] = True
            run = 0
        else:
            run += 1
    return m


# ---------- 通道 ----------
class Chan:
    def __init__(self, path):
        self.c = np.load(path) if path else None

    def __call__(self, clean, rng, voice_db):
        if self.c is None:
            import capture_replay as cr
            return cr.device(clean, rng, voice_db + 55.0)   # 通用近似：0 dB 档约等于真机实测 −55
        from scipy.signal import firwin2, fftconvolve, lfilter
        fq = self.c["fq"]
        edges = [0, 40, 60, 90, 120, 160, 200, 250, 300, 400, 500, 650, 800, 1000, 1200, 1600, 2000, 2500, 3000, 3500, 4000, 5000, 6000, 7000, 8001]

        def smooth(p):
            out = np.zeros_like(p)
            for a, b in zip(edges[:-1], edges[1:]):
                k = (fq >= a) & (fq < b); out[k] = p[k].mean()
            out[fq >= edges[-1]] = out[fq < edges[-1]][-1]
            return out
        x = fftconvolve(clean, firwin2(1023, fq / 8000, np.sqrt(smooth(self.c["H2"]))), mode="same").astype(np.float32)
        n = len(x)
        fir = firwin2(1023, fq / 8000, np.sqrt(smooth(self.c["pn"]) * 1.3461 * (len(fq) - 1)))
        z = fftconvolve(rng.standard_normal(n + 1022), fir, mode="valid")
        k = n // 256 + 2
        fast = lfilter([0.3], [1, -0.7], rng.standard_normal(k)); slow = lfilter([0.02], [1, -0.98], rng.standard_normal(k))
        mod = np.interp(np.arange(n), np.arange(k) * 256, fast / fast.std() * 0.8 + slow / slow.std() * 0.6) * 2.0
        fr = x[: n // 1600 * 1600].reshape(-1, 1600)
        loud = np.percentile(20 * np.log10(np.sqrt((fr ** 2).mean(1)) + 1e-9), 75)
        x = x * 10 ** ((voice_db - loud) / 20) + (z * 10 ** (mod / 20)).astype(np.float32)
        return (np.round(np.clip(x, -1, 1) * 32767) / 32768).astype(np.float32)


def add_noise(clean, truth, kind, snr, bank, rng):
    """在进通道前叠场景噪声（和手机一样，噪声也是从麦克风进来的）：按说话那几窗的音量算信噪比"""
    import json as _j
    rows = [_j.loads(l) for l in open(os.path.join(bank, "manifest.jsonl"))]
    files = [os.path.join(bank, r["file"]) for r in rows if r["cat"] == kind]
    parts, tot = [], 0
    while tot < len(clean):
        z = read(files[int(rng.integers(len(files)))]); parts.append(z); tot += len(z)
    z = np.concatenate(parts)[:len(clean)]
    m = np.repeat(truth, W)[:len(clean)]
    sp = float(np.sqrt((clean[:len(m)][m] ** 2).mean())) if m.any() else float(np.sqrt((clean ** 2).mean()))
    nz = float(np.sqrt((z ** 2).mean())) + 1e-9
    return (clean + z * sp / nz / 10 ** (snr / 20)).astype(np.float32)


def auto_gain(x):
    import app_chain as ac
    g = ac.AutoGain(); out, boosts = [], []
    for i in range(0, len(x) - W + 1, W):
        out.append(g.push(x[i:i + W])); boosts.append(g.gain)
    return np.concatenate(out).astype(np.float32), np.array(boosts)


# ---------- 检测 ----------
def _so():
    import onnxruntime as ort
    s = ort.SessionOptions(); s.intra_op_num_threads = 1; s.inter_op_num_threads = 1
    return s


def det_silero(path):
    import onnxruntime as ort
    s = ort.InferenceSession(path, _so())
    names = [i.name for i in s.get_inputs()]

    def run(x):
        o = np.zeros(len(x) // W, np.float32)
        if "state" in names:
            st = np.zeros((2, 1, 128), np.float32); sr = np.array(SR, np.int64)
            ctx = np.zeros(64, np.float32)
            for i in range(len(o)):
                a = np.concatenate([ctx, x[i * W:(i + 1) * W]])[None]
                p, st = s.run(None, {"input": a, "state": st, "sr": sr}); o[i] = p[0, 0]; ctx = a[0, -64:]
        else:
            h = np.zeros((2, 1, 64), np.float32); c = np.zeros((2, 1, 64), np.float32)
            for i in range(len(o)):
                p, h, c = s.run(None, {"x": x[None, i * W:(i + 1) * W], "h": h, "c": c}); o[i] = p[0, 0]
        return o
    return run


def det_ten_app():
    import smart_cut as sc
    v = sc.TenVad()
    return lambda x: v.windows(x, 0.5)


def det_ten_off():
    from ten_vad import TenVad

    def run(x):
        v = TenVad(256, 0.5); y = (np.clip(x, -1, 1) * 32767).astype(np.int16); n = len(y) // 256
        p = np.array([v.process(y[i * 256:(i + 1) * 256])[0] for i in range(n)], np.float32)
        return p[:n // 2 * 2].reshape(-1, 2).max(1)
    return run


def det_fire(path):
    import onnxruntime as ort, kaldi_native_fbank as knf
    s = ort.InferenceSession(path, _so()); md = s.get_modelmeta().custom_metadata_map
    mu = np.array(md["neg_mean"].split(","), np.float32); iv = np.array(md["inv_stddev"].split(","), np.float32)

    def run(x):
        o = knf.FbankOptions(); o.frame_opts.dither = 0; o.frame_opts.samp_freq = SR; o.mel_opts.num_bins = 80; o.frame_opts.snip_edges = True
        fb = knf.OnlineFbank(o); fb.accept_waveform(SR, (x * 32768).tolist())
        F = ((np.stack([fb.get_frame(i) for i in range(fb.num_frames_ready)]) + mu) * iv).astype(np.float32)
        ch = np.zeros((8, 1, 128, 19), np.float32); p = np.zeros(len(F), np.float32)
        for i in range(len(F)):
            a, ch = s.run(None, {"feat": F[None, i:i + 1], "caches_in": ch}); p[i] = a[0, 0, 0]
        n = len(x) // W; t = (np.arange(n) * W + W - 400) / 160
        return np.array([p[max(0, int(k) - 2):max(1, int(k) + 1)].mean() if k >= 0 else 0 for k in np.minimum(t, len(p) - 1)], np.float32)
    return run


def mix(s, t, ts, tt, hold=19):
    """两个一起听：s/t = Silero/TEN 概率，ts/tt 各自门槛；返回“有人”布尔"""
    n = min(len(s), len(t)); on = np.zeros(n, bool); live = seen = False; q = 0
    for i in range(n):
        si, ti = s[i] >= ts[i], t[i] >= tt[i]
        if si:
            seen = True
        if not live and (si or ti):
            live = True
        if live:
            if (si if seen else ti):
                q = 0
            else:
                q += 1
                if q >= hold:
                    live = seen = False
        on[i] = live and q == 0
    return on


# ---------- 量 ----------
def runs(b):
    """布尔序列里 False 的段：[(开始, 结束)]"""
    out, i, n = [], 0, len(b)
    while i < n:
        if not b[i]:
            j = i
            while j < n and not b[j]:
                j += 1
            out.append((i, j)); i = j
        else:
            i += 1
    return out


def measure(on, truth):
    n = min(len(on), len(truth)); on, truth = on[:n], truth[:n]
    # 按 App 规则开段：开口往前补 0.3 秒、连着 0.3 秒没人才算收
    seg = np.zeros(n, bool); live, q, pre, hang = False, 0, int(0.3 / FR), int(0.3 / FR)
    for i in range(n):
        if on[i]:
            if not live:
                seg[max(0, i - pre):i] = True
            live, q = True, 0
        elif live:
            q += 1
            if q > hang:
                live = False
        seg[i] = live
    sp = truth.sum()
    miss = float((truth & ~seg).sum() / max(sp, 1))
    gaps = [(a, b) for a, b in runs(truth) if (b - a) * FR >= 0.4 and a > 0 and b < n]
    quiet = runs(on)
    found, lat, never = 0, [], 0
    for a, b in gaps:
        if any(min(b, y) - max(a, x) >= int(0.2 / FR) for x, y in quiet):
            found += 1
        if (b - a) * FR >= 0.6:
            k, cnt, hit = a, 0, None
            while k < b:
                cnt = cnt + 1 if not on[k] else 0
                if cnt >= int(0.2 / FR) + 1:
                    hit = k - cnt + 1; break
                k += 1
            if hit is None:
                never += 1
            else:
                lat.append((hit - a) * FR)
    mid = sum(1 for x, y in quiet if (y - x) * FR >= 0.25 and truth[x:y].mean() >= 0.8)
    return dict(miss=miss, pause=found / max(len(gaps), 1), n_gap=len(gaps), lat=lat, never=never, mid=mid, minutes=n * FR / 60)


SWEEP = (0.05, 0.1, 0.15, 0.2, 0.25, 0.3, 0.35, 0.42, 0.5, 0.6, 0.7, 0.8)


def at_pause(rows, target):
    """同一语言、电平、检测扫出来的几档里，插值出“停顿认出 = target%”时的漏话%、收句中位、句中误停"""
    pts = sorted((r["pause"], r["miss"], r["lat50"], r["mid_per_min"]) for r in rows)
    for (p0, *v0), (p1, *v1) in zip(pts, pts[1:]):
        if p0 <= target <= p1 and p1 > p0:
            w = (target - p0) / (p1 - p0)
            return [round(a + (b - a) * w, 2) for a, b in zip(v0, v1)]
    return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--list", required=True); ap.add_argument("--silero", required=True)
    ap.add_argument("--chan"); ap.add_argument("--fire"); ap.add_argument("--no-ten-off", action="store_true")
    ap.add_argument("--levels", default="-55,-61,-64,-67"); ap.add_argument("--langs", default="")
    ap.add_argument("--limit", type=int, default=0, help="每种语言最多几条（快测用）")
    ap.add_argument("--noisy", default="", help="吵的场景，人声电平固定 --noisy-level：如 restaurant:5,transport:5,street:0（类别:信噪比 dB）")
    ap.add_argument("--noisy-level", type=float, default=-55.0); ap.add_argument("--bank", default="", help="noise-bank 解开后的目录（有 manifest.jsonl）")
    ap.add_argument("--sweep", action="store_true", help="每个检测再扫一串固定门槛，好在“停顿认出一样多”时比漏话")
    ap.add_argument("--json")
    a = ap.parse_args()
    items = [json.loads(l) for l in open(a.list) if l.strip()]
    if a.langs:
        items = [i for i in items if i["lang"] in a.langs.split(",")]
    if a.limit:
        per = {}
        items = [i for i in items if per.setdefault(i["lang"], []).append(i) or len(per[i["lang"]]) <= a.limit]
    dets = {"silero": det_silero(a.silero), "ten-app": det_ten_app()}
    if not a.no_ten_off:
        try:
            det_ten_off()(np.zeros(SR, np.float32)); dets["ten-off"] = det_ten_off()
        except Exception as e:
            print("没有官方 ten_vad 库，跳过：", e, file=sys.stderr)
    if a.fire:
        dets["fire"] = det_fire(a.fire)
    chan = Chan(a.chan)
    # 门槛：App 现用的 + 放低的；quiet = 自动放大 ≥4 倍（App 的 QUIET_GAIN）
    TH = {"silero": [("App 0.5/小声0.15", 0.5, 0.15), ("0.3", 0.3, 0.3)],
          "ten-app": [("App 0.5/小声0.42", 0.5, 0.42), ("小声0.3", 0.5, 0.3), ("0.3", 0.3, 0.3)],
          "ten-off": [("0.5/小声0.42", 0.5, 0.42), ("小声0.3", 0.5, 0.3)],
          "fire": [("0.5", 0.5, 0.5), ("0.3", 0.3, 0.3)]}
    acc, cost = {}, {}
    for it in items:
        clean, spans = stitch(it)
        truth = truth_mask(clean, spans)
        conds = [(float(v), "") for v in a.levels.split(",") if v] + [(a.noisy_level, c) for c in a.noisy.split(",") if c]
        for lv, noisy in conds:
            src = clean
            if noisy:
                kind, snr = noisy.split(":")
                src = add_noise(clean, truth, kind, float(snr), a.bank, np.random.default_rng(11))
            x = chan(src, np.random.default_rng(7), lv)
            lv = f"{lv:.0f}" + (f"+{noisy}" if noisy else "")
            g, boosts = auto_gain(x)
            quiet = boosts >= 4.0
            probs = {}
            for name, f in dets.items():
                t0 = time.perf_counter(); probs[name] = np.asarray(f(g)); dt = time.perf_counter() - t0
                c = cost.setdefault(name, [0.0, 0.0]); c[0] += dt; c[1] += len(g) / SR
            n = min(len(quiet), *[len(p) for p in probs.values()])
            q = quiet[:n]
            rows = []
            for name in probs:
                for label, th, thq in TH.get(name, []):
                    thr = np.where(q, thq, th)
                    rows.append((name, label, probs[name][:n] >= thr))
            if a.sweep:
                for name in probs:
                    for th in SWEEP:
                        rows.append((name, "扫 %.2f" % th, probs[name][:n] >= th))
            ts = np.where(q, 0.15, 0.5); tt = np.where(q, 0.42, 0.5)
            rows.append(("mix", "Silero+TEN App 门槛", mix(probs["silero"][:n], probs["ten-app"][:n], ts, tt)))
            rows.append(("mix", "Silero+TEN 小声0.3", mix(probs["silero"][:n], probs["ten-app"][:n], ts, np.where(q, 0.3, 0.5))))
            for name, label, on in rows:
                m = measure(on, truth)
                k = (it["lang"], lv, name, label)
                r = acc.setdefault(k, dict(miss=0.0, sp=0, pause=0, n_gap=0, lat=[], never=0, mid=0, minutes=0.0, items=0))
                sp = int(truth[:n].sum())
                r["miss"] += m["miss"] * sp; r["sp"] += sp; r["pause"] += m["pause"] * m["n_gap"]; r["n_gap"] += m["n_gap"]
                r["lat"] += m["lat"]; r["never"] += m["never"]; r["mid"] += m["mid"]; r["minutes"] += m["minutes"]; r["items"] += 1
        print("完成", it["id"], flush=True, file=sys.stderr)
    out = []
    for (lang, lv, name, label), r in sorted(acc.items()):
        lat = np.array(r["lat"]) if r["lat"] else np.array([np.nan])
        row = dict(lang=lang, level=lv, det=name, th=label, items=r["items"], minutes=round(r["minutes"], 1),
                   miss=round(100 * r["miss"] / max(r["sp"], 1), 1), pause=round(100 * r["pause"] / max(r["n_gap"], 1), 1),
                   lat50=round(float(np.nanmedian(lat)), 2), lat90=round(float(np.nanpercentile(lat, 90)), 2),
                   never=r["never"], mid_per_min=round(r["mid"] / max(r["minutes"], 1e-6), 1))
        out.append(row)
        print("%s %s dB %-8s %-18s 漏话 %5.1f%% 停顿认出 %5.1f%% 收句 %.2f/%.2f 秒 没收 %d 句中误停 %.1f/分" % (
            lang, lv, name, label, row["miss"], row["pause"], row["lat50"], row["lat90"], row["never"], row["mid_per_min"]))
    if a.sweep:
        from collections import defaultdict
        g = defaultdict(list)
        for r in out:
            if r["th"].startswith("扫"):
                g[(r["lang"], r["level"], r["det"])].append(r)
        for target in (85.0, 90.0):
            print("== 停顿认出 %d%% 时（插值）：漏话%% / 收句中位秒 / 句中误停每分钟" % target)
            for (lang, lv, det), rs in sorted(g.items()):
                v = at_pause(rs, target)
                print("%s %s dB %-8s %s" % (lang, lv, det, "够不着" if v is None else "漏话 %5.1f%% 收句 %.2f 误停 %.1f" % (v[0], v[1], v[2])))
        print()
    for name, (dt, sec) in cost.items():
        print("耗时 %-8s 每秒录音 %.1f 毫秒" % (name, 1000 * dt / max(sec, 1e-9)))
    if a.json:
        json.dump(dict(rows=out, cost={k: round(1000 * v[0] / max(v[1], 1e-9), 1) for k, v in cost.items()}), open(a.json, "w"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
