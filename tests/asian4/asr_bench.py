"""日/韩/泰/越识别专项评测。

测试项（每个候选模型都跑）：
  utt   ：每句台词单独识别（正常语速），按类别（日常/快语速/方言/旅行/亲密）给错误率；
  fast  ：同一批台词快 25% 语速；
  stream：整段对话连着放（句间只停 0.35 秒、加底噪），按 App 的收音方式切段（Silero 门槛 0.5、停顿 1.0 秒、
          最长 25 秒硬切、每段往前补 1 秒），各段识别后拼起来与整段原文比 —— 对应真机“对方一口气说一大段”；
  real  ：真人录音（FLEURS，若有再加 ReazonSpeech 等），每个数据集取 N 句。
指标：日/韩/泰按字错误率（去标点空格），越南语按词；日语另给“读音错误率”（都转成平假名再比，排除汉字/假名写法差异）。
另记每句平均耗时和实时率（CPU 线程数见报告末尾）。

用法：python3 asr_bench.py 语言 脚本目录 合成录音目录 真人数据目录 模型目录 报告.md 明细.jsonl
"""
import io
import json
import os
import re
import sys
import time
import traceback
import unicodedata
from pathlib import Path

import numpy as np
import sherpa_onnx
import soundfile as sf

LANG = sys.argv[1]
SCRIPTS, AUDIO, REAL, MODELS = map(Path, sys.argv[2:6])
REPORT, DETAIL = Path(sys.argv[6]), Path(sys.argv[7])
T = int(os.environ.get("THREADS", str(os.cpu_count() or 4)))
N_REAL = int(os.environ.get("N_REAL", "40"))
ONLY = [x for x in os.environ.get("ONLY", "").split(",") if x]
TESTS = os.environ.get("TESTS", "utt,fast,stream,real").split(",")
SR = 16000
WHISPER_CODE = {"ja": "ja", "ko": "ko", "th": "th", "vi": "vi"}

try:
    import pykakasi
    _kks = pykakasi.kakasi()
except Exception:  # 没装就不算读音错误率
    _kks = None


# ---------------- 文本规范化与错误率 ----------------

def clean(s):
    s = re.sub(r"<\|[^|]*\|>|<asr_text>", "", s)
    return re.sub(r"^\s*language\s+[A-Za-z]+\s*", "", s)


def norm_tokens(s, lang):
    s = unicodedata.normalize("NFKC", clean(s)).lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    s = re.sub(r"\s+", " ", s).strip()
    if lang == "vi":
        return s.split()
    return list(s.replace(" ", ""))


def kana(s):
    if _kks is None:
        return None
    s = unicodedata.normalize("NFKC", clean(s))
    s = "".join(c for c in s if not unicodedata.category(c).startswith(("P", "S", "Z")))
    return list("".join(x["hira"] for x in _kks.convert(s)))


def edit(r, h):
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)]


def ops(r, h):
    """返回 (删除, 插入, 替换) 次数，看是“丢字”还是“听错”"""
    n, m = len(r), len(h)
    D = np.zeros((n + 1, m + 1), dtype=np.int32)
    D[:, 0] = np.arange(n + 1)
    D[0, :] = np.arange(m + 1)
    for i in range(1, n + 1):
        for j in range(1, m + 1):
            D[i, j] = min(D[i - 1, j] + 1, D[i, j - 1] + 1, D[i - 1, j - 1] + (r[i - 1] != h[j - 1]))
    i, j, de, ins, sub = n, m, 0, 0, 0
    while i > 0 or j > 0:
        if i > 0 and j > 0 and D[i, j] == D[i - 1, j - 1] + (r[i - 1] != h[j - 1]):
            sub += r[i - 1] != h[j - 1]
            i, j = i - 1, j - 1
        elif i > 0 and D[i, j] == D[i - 1, j] + 1:
            de += 1
            i -= 1
        else:
            ins += 1
            j -= 1
    return de, ins, sub


# ---------------- 候选模型 ----------------

def f(d, pattern, required=True):
    hits = sorted(d.rglob(pattern), key=lambda p: (".int8." not in p.name, len(str(p))))
    if not hits:
        if required:
            raise FileNotFoundError(f"{d.name}/{pattern}")
        return None
    return str(hits[0])


def build(d: Path):
    """按模型包目录里的文件自动判断加载方式"""
    name = d.name.lower()
    tok = f(d, "tokens.txt", required=False)
    if "sense-voice" in name and "funasr" not in name:
        return sherpa_onnx.OfflineRecognizer.from_sense_voice(model=f(d, "model*.onnx"), tokens=tok, language="auto",
                                                              use_itn=True, num_threads=T), None
    if f(d, "conv_frontend*.onnx", required=False):
        tdir = Path(f(d, "tokenizer.json") if list(d.rglob("tokenizer.json")) else f(d, "vocab.json")).parent
        return sherpa_onnx.OfflineRecognizer.from_qwen3_asr(
            conv_frontend=f(d, "conv_frontend*.onnx"), encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"),
            tokenizer=str(tdir), num_threads=T, max_new_tokens=256), None
    if f(d, "*encoder_adaptor*.onnx", required=False):
        tdir = Path(f(d, "tokenizer.json")).parent
        return sherpa_onnx.OfflineRecognizer.from_funasr_nano(
            encoder_adaptor=f(d, "*encoder_adaptor*.onnx"), llm=f(d, "*llm*.onnx"), embedding=f(d, "*embedding*.onnx"),
            tokenizer=str(tdir), num_threads=T, language=""), None
    if "cohere" in name:
        return sherpa_onnx.OfflineRecognizer.from_cohere_transcribe(
            encoder=f(d, "*encoder*.onnx"), decoder=f(d, "*decoder*.onnx"), tokens=tok, num_threads=T), ("language", LANG)
    if "moonshine" in name:
        return sherpa_onnx.OfflineRecognizer.from_moonshine_v2(
            encoder=f(d, "*encoder*.o*"), decoder=f(d, "*decoder*.o*"), tokens=tok, num_threads=T), None
    if "whisper" in name:
        return sherpa_onnx.OfflineRecognizer.from_whisper(
            encoder=f(d, "*encoder*.onnx"), decoder=f(d, "*decoder*.onnx"), tokens=f(d, "*tokens.txt"),
            language=WHISPER_CODE[LANG], task="transcribe", num_threads=T), None
    if "omnilingual" in name:
        return sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(model=f(d, "model*.onnx"), tokens=tok, num_threads=T), None
    if "dolphin" in name:
        return sherpa_onnx.OfflineRecognizer.from_dolphin_ctc(model=f(d, "model*.onnx"), tokens=tok, num_threads=T), None
    if f(d, "*joiner*.onnx", required=False):
        mt = "nemo_transducer" if "nemo" in name else "transducer"
        return sherpa_onnx.OfflineRecognizer.from_transducer(
            encoder=f(d, "*encoder*.onnx"), decoder=f(d, "*decoder*.onnx"), joiner=f(d, "*joiner*.onnx"), tokens=tok,
            num_threads=T, model_type=mt, modeling_unit="cjkchar" if LANG in ("ja",) else "bpe"), None
    if "nemo" in name:
        return sherpa_onnx.OfflineRecognizer.from_nemo_ctc(model=f(d, "model*.onnx"), tokens=tok, num_threads=T), None
    raise RuntimeError(f"认不出加载方式：{d.name}")


SPLIT_MAX = float(os.environ.get("SPLIT_MAX", "0"))


def split_long(x, max_s=SPLIT_MAX, look_s=4.0):
    """太长的一段按最安静处切开：在 [max_s-look_s, max_s] 秒范围内找 30 ms 能量最低的位置（与 App 的 LongSegmentSplitter 一致）"""
    if max_s <= 0 or len(x) <= max_s * SR:
        return [x]
    out, start = [], 0
    fr = int(0.03 * SR)
    while len(x) - start > max_s * SR:
        lo, hi = start + int((max_s - look_s) * SR), start + int(max_s * SR)
        seg = x[lo:hi]
        n = len(seg) // fr
        e = (seg[:n * fr].reshape(n, fr) ** 2).mean(axis=1)
        # 平滑一下，避免切在两个音节之间的极短空隙
        k = np.convolve(e, np.ones(5) / 5, mode="same")
        cut = lo + int(np.argmin(k)) * fr + fr // 2
        out.append(x[start:cut])
        start = cut
    out.append(x[start:])
    return out


PAUSE_SIL = float(os.environ.get("PAUSE_SIL", "0"))
_VAD_PATH = None


def split_pauses(x, sil=PAUSE_SIL):
    """在一段话内部按短停顿（≥ sil 秒）再切成一句一句（第二个说话检测，门槛 0.5），每句前后各留 0.2 秒"""
    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = _VAD_PATH
    cfg.silero_vad.threshold = 0.5
    cfg.silero_vad.min_silence_duration = sil
    cfg.silero_vad.min_speech_duration = 0.1
    cfg.silero_vad.window_size = 512
    cfg.silero_vad.max_speech_duration = float(os.environ.get("PAUSE_MAX", "20"))
    cfg.sample_rate = SR
    vad = sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=120)
    spans = []
    pad = np.zeros(int(0.5 * SR), np.float32)
    y = np.concatenate([x, pad])
    for i in range(0, len(y) - 511, 512):
        vad.accept_waveform(y[i:i + 512])
        while not vad.empty():
            spans.append((vad.front.start, vad.front.start + len(vad.front.samples)))
            vad.pop()
    vad.flush()
    while not vad.empty():
        spans.append((vad.front.start, vad.front.start + len(vad.front.samples)))
        vad.pop()
    if len(spans) <= 1:
        return [x]
    out = []
    for k, (a, b) in enumerate(spans):
        a2 = max(0, a - int(0.2 * SR)) if k == 0 else max((spans[k - 1][1] + a) // 2, a - int(0.2 * SR))
        b2 = min(len(x), b + int(0.2 * SR)) if k == len(spans) - 1 else min((b + spans[k + 1][0]) // 2, b + int(0.2 * SR))
        out.append(x[a2:b2])
    return out


def decode(rec, opt, wav):
    if PAUSE_SIL > 0:
        parts = [decode_one(rec, opt, p) for p in split_pauses(wav)]
        return ("" if LANG in ("ja", "th") else " ").join(p for p in parts if p)
    if SPLIT_MAX > 0 and len(wav) > SPLIT_MAX * SR:
        parts = [decode_one(rec, opt, p) for p in split_long(wav)]
        return ("" if LANG in ("ja", "th") else " ").join(p for p in parts if p)
    return decode_one(rec, opt, wav)


def decode_one(rec, opt, wav):
    s = rec.create_stream()
    if opt:
        s.set_option(*opt)
    s.accept_waveform(SR, wav)
    rec.decode_stream(s)
    return clean(s.result.text).strip()


# ---------------- 数据 ----------------

def read_wav(p):
    w, sr = sf.read(str(p), dtype="float32")
    w = w.mean(axis=1) if w.ndim > 1 else w
    if sr != SR:
        w = np.interp(np.linspace(0, len(w) - 1, int(len(w) * SR / sr)), np.arange(len(w)), w).astype(np.float32)
    return w


def trim(x, thr=0.008):
    idx = np.where(np.abs(x) > thr)[0]
    return x[idx[0]:idx[-1] + 1] if len(idx) else x


rows = [json.loads(l) for l in (SCRIPTS / f"{LANG}.jsonl").read_text("utf-8").splitlines() if l.strip()]
utt = {k: [] for k in ("n", "f")}
for r in rows:
    for k in utt:
        p = AUDIO / LANG / f"{r['id']}@{k}.wav"
        if p.exists():
            utt[k].append((r, read_wav(p)))


def pink(n, rng):
    w = rng.standard_normal(n).astype(np.float32)
    b = np.fft.rfft(w)
    b /= np.maximum(np.sqrt(np.arange(len(b))), 1)
    return np.fft.irfft(b, n).astype(np.float32)


def build_streams():
    """每段对话连成一条录音：句间停 0.35 秒（快节奏轮流说话），加 SNR 约 20 dB 的粉红噪声，整体音量调到 0.3"""
    rng = np.random.default_rng(7)
    by = {}
    for r, w in utt["n"]:
        by.setdefault(r["dlg"], []).append((r, trim(w)))
    out = []
    for dlg, items in by.items():
        gap = np.zeros(int(0.35 * SR), np.float32)
        parts, text = [np.zeros(int(0.6 * SR), np.float32)], []
        for r, w in items:
            parts += [w, gap]
            text.append(r["text"])
        x = np.concatenate(parts + [np.zeros(int(1.5 * SR), np.float32)])
        x = x / (np.abs(x).max() + 1e-9) * float(os.environ.get("GAIN", "0.3"))
        sp = np.sqrt(np.mean(x[np.abs(x) > 0.01] ** 2))
        nz = pink(len(x), rng)
        nz = nz / np.sqrt(np.mean(nz ** 2)) * sp / (10 ** (float(os.environ.get("SNR", "20")) / 20))  # 默认 20 dB
        out.append((dlg, " ".join(text), (x + nz).astype(np.float32)))
    return out


def vad_segments(x, vad_model):
    """模拟 App：Silero 门槛 0.5、停顿 1.0 秒、最短 0.25 秒、最长 25 秒；每段往前补最多 1 秒（不早于上一段结束）"""
    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = vad_model
    cfg.silero_vad.threshold = float(os.environ.get("VAD_THR", "0.5"))
    cfg.silero_vad.min_silence_duration = float(os.environ.get("VAD_SIL", "1.0"))
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.window_size = 512
    cfg.silero_vad.max_speech_duration = float(os.environ.get("VAD_MAX", "25"))
    cfg.sample_rate = SR
    vad = sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=120)
    segs, prev_end = [], 0

    def take():
        nonlocal prev_end
        while not vad.empty():
            st, sm = vad.front.start, np.array(vad.front.samples, dtype=np.float32)
            vad.pop()
            if len(sm) < SR // 4:
                continue
            fr = max(prev_end, st - SR)
            segs.append(np.concatenate([x[fr:st], sm]) if fr < st else sm)
            prev_end = st + len(sm)

    for i in range(0, len(x), 512):
        c = x[i:i + 512]
        if len(c) < 512:
            c = np.pad(c, (0, 512 - len(c)))
        vad.accept_waveform(c)
        take()
    vad.flush()
    take()
    return segs


def load_real():
    import pyarrow.parquet as pq
    sets = []
    for p in sorted(REAL.glob(f"{LANG}__*.parquet")):
        name = p.stem.split("__", 1)[1]
        t = pq.read_table(p)
        cols = t.column_names
        tcol = next((c for c in ("raw_transcription", "transcription", "sentence", "text", "transcript") if c in cols), None)
        acol = next((c for c in ("audio",) if c in cols), None)
        if not tcol or not acol:
            print(f"  {p.name} 列不认识：{cols}")
            continue
        items, seen = [], set()
        for r in t.slice(0, N_REAL * 3).to_pylist():
            if r[tcol] in seen or not r[tcol]:
                continue
            seen.add(r[tcol])
            a = r[acol]
            b = a.get("bytes") if isinstance(a, dict) else None
            if not b:
                continue
            w, sr = sf.read(io.BytesIO(b), dtype="float32")
            w = w.mean(axis=1) if w.ndim > 1 else w
            if sr != SR:
                w = np.interp(np.linspace(0, len(w) - 1, int(len(w) * SR / sr)), np.arange(len(w)), w).astype(np.float32)
            items.append((r[tcol], w))
            if len(items) >= N_REAL:
                break
        sets.append((name, items))
    return sets


# ---------------- 评测 ----------------

def score(pairs):
    """pairs: [(ref, hyp)] → 错误率%、删除占比、读音错误率%"""
    e = n = de = ke = kn = 0
    for ref, hyp in pairs:
        r, h = norm_tokens(ref, LANG), norm_tokens(hyp, LANG)
        e += edit(r, h)
        n += len(r)
        if LANG == "ja" and _kks is not None:
            kr, kh = kana(ref), kana(hyp)
            ke += edit(kr, kh)
            kn += len(kr)
    return 100 * e / max(n, 1), (100 * ke / max(kn, 1) if kn else None)


def main():
    global _VAD_PATH
    vad_model = _VAD_PATH = str(next(MODELS.rglob("silero_vad.onnx")))
    streams = build_streams() if "stream" in TESTS else []
    real = load_real() if "real" in TESTS else []
    dets = DETAIL.open("a", encoding="utf-8")
    res = []
    dirs = sorted(p for p in MODELS.iterdir() if p.is_dir())
    for d in dirs:
        if ONLY and not any(o in d.name for o in ONLY):
            continue
        print(f"=== {d.name}", flush=True)
        try:
            t0 = time.time()
            rec, opt = build(d)
            load_s = time.time() - t0
            decode(rec, opt, np.zeros(SR, np.float32))
        except Exception as e:
            traceback.print_exc()
            files = [str(p.relative_to(d)) for p in d.rglob("*") if p.is_file()][:15]
            res.append({"model": d.name, "error": f"{type(e).__name__}: {e}"[:300], "files": files})
            continue
        row = {"model": d.name, "load_s": round(load_s, 1)}
        secs = dur = 0.0
        for k in ("n", "f"):
            tk = "utt" if k == "n" else "fast"
            if tk not in TESTS or not utt[k]:
                continue
            pairs, bycat = [], {}
            for r, w in utt[k]:
                t1 = time.time()
                hyp = decode(rec, opt, w)
                secs += time.time() - t1
                dur += len(w) / SR
                pairs.append((r["text"], hyp))
                bycat.setdefault(r["cat"], []).append((r["text"], hyp))
                dets.write(json.dumps({"lang": LANG, "model": d.name, "test": tk, "id": r["id"], "ref": r["text"], "hyp": hyp},
                                      ensure_ascii=False) + "\n")
            row[tk] = score(pairs)
            if k == "n":
                row["cat"] = {c: score(v)[0] for c, v in bycat.items()}
        if streams:
            pairs = []
            dl = di = ds = nn = 0
            for dlg, ref, x in streams:
                segs = vad_segments(x, vad_model)
                t1 = time.time()
                hyps = [decode(rec, opt, s) for s in segs]
                secs += time.time() - t1
                dur += sum(len(s) for s in segs) / SR
                hyp = ("" if LANG in ("ja", "th") else " ").join(hyps)
                pairs.append((ref, hyp))
                a, b, c = ops(norm_tokens(ref, LANG), norm_tokens(hyp, LANG))
                dl, di, ds, nn = dl + a, di + b, ds + c, nn + len(norm_tokens(ref, LANG))
                dets.write(json.dumps({"lang": LANG, "model": d.name, "test": "stream", "id": dlg, "nseg": len(segs),
                                       "seg_s": [round(len(s) / SR, 1) for s in segs], "ref": ref, "hyp": hyp},
                                      ensure_ascii=False) + "\n")
            row["stream"] = score(pairs)
            row["stream_ops"] = (round(100 * dl / max(nn, 1), 1), round(100 * di / max(nn, 1), 1), round(100 * ds / max(nn, 1), 1))
        for name, items in real:
            pairs = []
            for ref, w in items:
                t1 = time.time()
                hyp = decode(rec, opt, w)
                secs += time.time() - t1
                dur += len(w) / SR
                pairs.append((ref, hyp))
                dets.write(json.dumps({"lang": LANG, "model": d.name, "test": "real:" + name, "ref": ref, "hyp": hyp},
                                      ensure_ascii=False) + "\n")
            row["real:" + name] = score(pairs)
        row["rtf"] = round(secs / max(dur, 1e-9), 3)
        res.append(row)
        print(json.dumps(row, ensure_ascii=False), flush=True)
        del rec
        dets.flush()
    write_report(res, real)


def fmt(v):
    if v is None:
        return "—"
    if isinstance(v, (list, tuple)):
        a = f"{v[0]:.1f}"
        return a + (f"（读音 {v[1]:.1f}）" if v[1] is not None else "")
    return f"{v:.1f}"


def write_report(res, real):
    unit = "词错误率 WER" if LANG == "vi" else "字错误率 CER"
    cats = ["daily", "fast", "dialect", "travel", "intimate"]
    cname = {"daily": "日常", "fast": "快语速口语", "dialect": "方言", "travel": "旅行", "intimate": "亲密"}
    rn = [n for n, _ in real]
    L = [f"# {LANG} 识别专项（{unit}，%，越低越好）", "",
         f"合成台词 {len(utt['n'])} 句（edge-tts 两个说话人）；stream = 整段对话按 App 方式切段后拼接；real = 真人录音各 {N_REAL} 句。", "",
         "| 模型 | 单句 | 快25% | 整段对话（删/插/替） | " + " | ".join(f"真人 {n}" for n in rn) + " | 实时率 |",
         "|---|---|---|---|" + "---|" * len(rn) + "---|"]
    for r in res:
        if "error" in r:
            L.append(f"| {r['model']} | 加载失败：{r['error']} 文件：{r['files']} |")
            continue
        so = r.get("stream_ops")
        L.append(f"| {r['model']} | {fmt(r.get('utt'))} | {fmt(r.get('fast'))} | {fmt(r.get('stream'))}"
                 + (f"（{so[0]}/{so[1]}/{so[2]}）" if so else "") + " | "
                 + " | ".join(fmt(r.get("real:" + n)) for n in rn) + f" | {r['rtf']} |")
    L += ["", "## 单句按类别", "", "| 模型 | " + " | ".join(cname[c] for c in cats) + " |", "|---|" + "---|" * len(cats)]
    for r in res:
        if "cat" in r:
            L.append(f"| {r['model']} | " + " | ".join(fmt(r["cat"].get(c)) for c in cats) + " |")
    REPORT.write_text("\n".join(L) + "\n", "utf-8")


main()
