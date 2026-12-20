"""阿拉伯语（ar）识别与语种判断实测（D-001A，12-20 用户“再加个阿拉伯语”）。

测试集（都是真人录音，分开报，日常口语方言为主栏）：
- fleurs：FLEURS ar_eg 朗读（标准阿拉伯语，埃及口音）
- casa-<国家>：Casablanca（UBC-NLP，电视剧/节目里的方言对白，Egypt/Jordan/Palestine/UAE/Morocco）
- sada：SADA22 测试集（沙特电视节目对白，多种海湾/汉志/纳季德等方言，附带方言标签）
算分前统一写法（同 Open Universal Arabic ASR Leaderboard）：去元音符号和拉长线、أ إ آ ٱ→ا、ى→ي、ة→ه、阿拉伯数字统一成 0-9、去标点。
报：按词错误率（主）、按字错误率、每句耗时、实时率。
语种判断：Whisper tiny/base/small 对阿拉伯语给什么标签、会不会把中/英/印地/马来/老挝等判成阿拉伯语；SenseVoice 听阿拉伯语给什么标签。

用法：python3 arabic_asr.py 数据目录 模型目录 报告.md [逐条.jsonl]
环境变量：N（每个测试集句数，默认 60）、NL（语种判断每种语言句数，默认 20）、ONLY（只测名字含这些词的模型，逗号分隔）
"""
import collections
import gc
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
import pyarrow.parquet as pq
import sherpa_onnx
import soundfile as sf

DATA, MODELS, REPORT = map(Path, sys.argv[1:4])
ITEMS = Path(sys.argv[4]) if len(sys.argv) > 4 else None
N = int(os.environ.get("N", "60"))
NL = int(os.environ.get("NL", "20"))
T = int(os.environ.get("THREADS", str(os.cpu_count() or 4)))
ONLY = [x for x in os.environ.get("ONLY", "").split(",") if x]

# 测试集：名字 → (parquet 文件名, 文字列, 是否日常口语)
SETS = {
    "fleurs": ("fleurs_ar_eg.parquet", "raw_transcription", False),
    "casa-Egypt": ("casa_Egypt.parquet", "transcription", True),
    "casa-Jordan": ("casa_Jordan.parquet", "transcription", True),
    "casa-Palestine": ("casa_Palestine.parquet", "transcription", True),
    "casa-UAE": ("casa_UAE.parquet", "transcription", True),
    "casa-Morocco": ("casa_Morocco.parquet", "transcription", True),
    "sada": ("sada_test.parquet", "cleaned_text", True),
}
# 语种判断用的别的语言（FLEURS）
LID_OTHER = {"zh": "cmn_hans_cn", "en": "en_us", "hi": "hi_in", "ms": "ms_my", "lo": "lo_la", "th": "th_th", "vi": "vi_vn",
             "ja": "ja_jp", "ko": "ko_kr"}


def to16k(b):
    w, sr = sf.read(io.BytesIO(b), dtype="float32")
    w = w.mean(axis=1) if w.ndim > 1 else w
    if sr != 16000:
        w = np.interp(np.linspace(0, len(w) - 1, int(len(w) * 16000 / sr)), np.arange(len(w)), w).astype(np.float32)
    return w


def load_set(name, n):
    fn, col, _ = SETS[name]
    p = DATA / fn
    if not p.exists():
        return []
    t = pq.read_table(p)
    cols = t.column_names
    rows = t.to_pylist()
    # SADA 按方言均匀取（每种方言轮流取一句），免得全是最多的那一种
    if name == "sada":
        rows = [r for r in rows if (r.get(col) or r.get("text") or "").strip() and 1.0 <= float(r.get("duration") or 2) <= 20]
        by = collections.defaultdict(list)
        for r in rows:
            by[r.get("speaker_dialect") or "?"].append(r)
        rows, i = [], 0
        while len(rows) < n * 2 and any(len(v) > i for v in by.values()):
            for v in by.values():
                if len(v) > i:
                    rows.append(v[i])
            i += 1
    out, seen = [], set()
    for r in rows:
        key = r.get("id") or r.get("seg_id") or id(r)
        if key in seen:
            continue
        seen.add(key)
        ref = (r.get(col) or r.get("text") or "").strip()
        if not ref or not r.get("audio") or not r["audio"].get("bytes"):
            continue
        w = to16k(r["audio"]["bytes"])
        if not (0.8 <= len(w) / 16000 <= 25):
            continue
        out.append(dict(ref=ref, wav=w, dialect=r.get("speaker_dialect") or name, key=str(key)))
        if len(out) >= n:
            break
    print(f"{name}: {len(out)} 句（列 {cols}）", flush=True)
    return out


def load_fleurs(cfg, n):
    p = DATA / f"{cfg}.parquet"
    if not p.exists():
        return []
    t = pq.read_table(p, columns=["id", "audio"]).slice(0, n * 3).to_pylist()
    out, seen = [], set()
    for r in t:
        if r["id"] in seen:
            continue
        seen.add(r["id"])
        out.append(to16k(r["audio"]["bytes"]))
        if len(out) >= n:
            break
    return out


DIAC = re.compile(r"[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")
AR_DIGITS = str.maketrans("٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹", "01234567890123456789")


def clean(s):
    s = re.sub(r"<\|[^|]*\|>|<asr_text>", "", s)
    s = re.sub(r"^\s*language\s+[A-Za-z]+\s*", "", s)
    return re.sub(r"\[[^\]]*\]|\([^)]*\)", " ", s)   # [ضحك] 之类的标注


def norm(s, chars=False):
    s = unicodedata.normalize("NFKC", clean(s)).lower()
    s = DIAC.sub("", s).translate(AR_DIGITS)
    s = re.sub("[أإآٱ]", "ا", s).replace("ى", "ي").replace("ة", "ه")
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    s = re.sub(r"\s+", " ", s).strip()
    return list(s.replace(" ", "")) if chars else s.split()


def edit(r, h):
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)]


def pkg(glob):
    hits = sorted((p for p in MODELS.glob(glob) if p.is_dir()), key=lambda p: len(p.name))
    if not hits:
        raise FileNotFoundError(glob)
    return hits[0]


def f(d, pattern):
    hits = sorted(d.rglob(pattern), key=lambda p: (".int8." not in p.name, len(str(p))))
    hits = [h for h in hits if not h.name.endswith(".data")]
    if not hits:
        raise FileNotFoundError(f"{d.name}/{pattern}")
    return str(hits[0])


def tokdir(d):
    return str(Path(f(d, "vocab.json")).parent) if list(d.rglob("vocab.json")) else str(Path(f(d, "tokenizer.json")).parent)


def qwen3(d):
    return sherpa_onnx.OfflineRecognizer.from_qwen3_asr(
        conv_frontend=f(d, "conv_frontend*.onnx"), encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"),
        tokenizer=tokdir(d), num_threads=T, max_new_tokens=256)


def omni(d):
    return sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"), num_threads=T)


def whisper(d):
    return sherpa_onnx.OfflineRecognizer.from_whisper(
        encoder=f(d, "*encoder*.onnx"), decoder=f(d, "*decoder*.onnx"), tokens=f(d, "*tokens.txt"),
        language="ar", task="transcribe", num_threads=T)


def cohere(d):
    return sherpa_onnx.OfflineRecognizer.from_cohere_transcribe(
        encoder=f(d, "*encoder*.onnx"), decoder=f(d, "*decoder*.onnx"), tokens=f(d, "tokens.txt"),
        language="ar", num_threads=T)


class _CoherePad:
    """sherpa-onnx Cohere v1 解码最多出“每秒音频 6 个词元”（offline-cohere-transcribe-greedy-search-decoder.cc，
    v2 才放到 12），阿拉伯语方言说得密，近一半句子后半截被截掉。sherpa 没开关，App 用的 2.0.4 也一样。
    办法：估计出满上限（=被截）就在音频后面补一段极轻的底噪重解，补到上限翻倍（再截再翻倍，最多 4 倍长），
    没被截的句子不多花时间。result.tokens 拿不到（阿拉伯字被拆成半个字节的词元，Python/JNI 转字符串会出错），
    所以按 tokens.txt 对识别文字做最长匹配数词元。App 的 asr/CohereCap.kt 用同一规则。"""

    def __init__(self, d):
        self.r = cohere(d)
        self.vocab = set()
        for line in open(f(d, "tokens.txt"), encoding="utf-8"):
            parts = line.rstrip("\n").rsplit(" ", 1)
            if len(parts) == 2 and parts[0]:
                self.vocab.add(parts[0])
        self.maxlen = max(len(v) for v in self.vocab)
        self.retries = 0
        self.n = 0

    def count(self, text):
        t = "\u2581" + "\u2581".join(text.split())
        i = n = 0
        while i < len(t):
            for L in range(min(self.maxlen, len(t) - i), 0, -1):
                if t[i:i + L] in self.vocab:
                    i += L
                    n += 1
                    break
            else:
                n += len(t[i].encode("utf-8"))
                i += 1
        return n

    @staticmethod
    def truncated(tokens, samples):
        return tokens >= int(samples / 160 / 100.0 * 6) * 0.85 - 1

    def _run(self, wav):
        s = self.r.create_stream()
        s.accept_waveform(16000, wav)
        self.r.decode_stream(s)
        return s.result.text

    def transcribe_wav(self, wav):
        self.n += 1
        text = self._run(wav)
        k = 1
        while self.truncated(self.count(text), len(wav) * k) and k < 4:
            k *= 2
            pad = (np.random.RandomState(0).randn(len(wav) * (k - 1)) * 1e-4).astype(np.float32)
            text = self._run(np.concatenate([wav, pad]))
            self.retries += 1
        return text


class _Sirocco:
    """AI71 Sirocco-ASR-v1（Cohere Transcribe Arabic 再训方言，自带 CTC 头的混合解码，要 trust_remote_code）：
    只用来比准确率（transformers fp32 CPU，速度不代表手机 int8）"""
    greedy = False

    def __init__(self, d):
        import torch
        from transformers import pipeline
        torch.set_num_threads(T)
        self.p = pipeline("automatic-speech-recognition", model=str(d), trust_remote_code=True, device="cpu")
        if self.greedy:   # 只用注意力解码器、贪心、不用 CTC 重打分 = 转成 sherpa（Cohere v1 接口）后能做到的样子
            self.p.model.config.hybrid_decode = dict(self.p.model.config.hybrid_decode, beams=1)

    def transcribe_wav(self, wav):
        if self.greedy:
            return str(self.p.model.transcribe(wav, rescore=False, processor=self.p.processor))
        out = self.p({"array": wav, "sampling_rate": 16000})
        return out["text"] if isinstance(out, dict) else str(out)


class _SiroccoGreedy(_Sirocco):
    greedy = True


class _Nemo:
    """NeMo .nemo 模型（Lemura Arabic ASR Lite，FastConformer CTC 1.15 亿参数）：只用来比准确率，过关再导出成 sherpa int8"""
    def __init__(self, d):
        import torch
        import nemo.collections.asr as nemo_asr
        torch.set_num_threads(T)
        self.m = nemo_asr.models.ASRModel.restore_from(f(d, "*.nemo"), map_location="cpu")
        self.m.eval()

    def transcribe_wav(self, wav):
        out = self.m.transcribe([wav], batch_size=1, verbose=False)
        out = out[0] if isinstance(out, tuple) else out
        h = out[0]
        return getattr(h, "text", h) if not isinstance(h, str) else h


# (显示名, 包目录通配, 构造函数, 去审查版说明)
SYSTEMS = [
    ("Omnilingual 300M v2 CTC（int8，App 已有）", "sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8*", omni),
    ("Omnilingual 1B v2 CTC（int8，App 已有）", "sherpa-onnx-omnilingual-asr-1600-languages-1B-ctc-v2-int8*", omni),
    ("Qwen3-ASR 0.6B（int8，不指定语种）", "sherpa-onnx-qwen3-asr-0.6B-int8*", qwen3),
    ("Whisper turbo（指定 ar）", "sherpa-onnx-whisper-turbo", whisper),
    ("Whisper turbo 阿拉伯方言微调（oddadmix v2，int8）", "whisper-turbo-ar-dialectal", whisper),
    ("Cohere Transcribe 14 语（2B int8）", "sherpa-onnx-cohere-transcribe-14-lang-int8*", cohere),
    ("Cohere Transcribe Arabic 07-2026（2B int8）", "cohere-ar", cohere),
    ("Cohere Transcribe 2.0 Nano（int8）", "cohere-nano", cohere),
    # D-001A 第二批（12-20 用户“阿拉伯语搜索资料选取最合适的模型”）：Open Universal Arabic ASR Leaderboard 前列、手机能跑的
    ("Cohere Transcribe 2.0 Nano（450M int8，sherpa 主线）", "cohere2-nano", cohere),
    ("Cohere Transcribe 2.0（2B int8，sherpa 主线）", "cohere2-full", cohere),
    ("Audar-ASR V1 Flash（0.78B int8，阿拉伯本土）", "audar-flash", qwen3),
    ("Cohere Transcribe 2.0 Nano（Sporer 包成 v1 接口，int8，sherpa 2.0.4 可用）", "sporer-nano-int8", cohere),
    ("Cohere Transcribe 2.0 Nano（Sporer 包成 v1 接口，int4）", "sporer-nano-int4", cohere),
    ("Cohere Transcribe 2.0（2B，sakurasui 包成 v1 接口，sherpa 2.0.4）", "cohere2-full", cohere),
    ("Sirocco-ASR-v1（AI71，2.1B，transformers fp32 只比准确率）", "sirocco", _Sirocco),
    ("Sirocco-ASR-v1 只用注意力解码器贪心（转 sherpa 后的样子，fp32）", "sirocco", _SiroccoGreedy),
    ("Lemura Arabic ASR Lite（115M CTC，NeMo 只比准确率）", "lemura-lite", _Nemo),
    # Sirocco 自己导出成 sherpa Cohere v1 接口（tests/bench/sirocco_export.py），App 现有 sherpa 2.0.4 直接能跑
    ("Sirocco-ASR-v1 转 sherpa（fp32）", "sirocco-onnx-fp32", cohere),
    ("Sirocco-ASR-v1 转 sherpa（int8，手机格式）", "sirocco-onnx-int8", cohere),
    # 同上几个 Cohere v1 接口包，被“每秒 6 词元”截断的句子补底噪重解（_CoherePad）
    ("Cohere Transcribe Arabic（int8）+ 截断重解", "cohere-ar", _CoherePad),
    ("Sirocco-ASR-v1 转 sherpa（int8）+ 截断重解", "sirocco-onnx-int8", _CoherePad),
    ("Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解", "cohere2-full", _CoherePad),
    ("Cohere 2.0 Nano（Sporer v1 接口 int8）+ 截断重解", "sporer-nano-int8", _CoherePad),
]


def decode(rec, wav):
    if hasattr(rec, "transcribe_wav"):
        return rec.transcribe_wav(wav).strip(), ""
    s = rec.create_stream()
    s.accept_waveform(16000, wav)
    rec.decode_stream(s)
    r = s.result
    text = r.text
    lang = re.sub(r"[<|>]", "", getattr(r, "lang", "") or "").lower()
    m = re.match(r"\s*language\s+([A-Za-z]+)\s*(?:<asr_text>)?(.*)", text, re.S)
    if m:
        lang, text = lang or m.group(1).lower(), m.group(2)
    return text.strip(), lang


def main():
    data = {k: load_set(k, N) for k in SETS}
    dur = {k: sum(len(x["wav"]) for x in v) / 16000 for k, v in data.items() if v}
    sets = [k for k in SETS if data[k]]
    res, notes, items = {}, [], []
    systems = [s for s in SYSTEMS if not ONLY or any(o in s[0] for o in ONLY)]
    for name, glob, make in systems:
        try:
            d = pkg(glob)
            t0 = time.time()
            rec = make(d)
            notes.append(f"{name} 加载 {time.time()-t0:.1f}s（{d.name}）")
            decode(rec, data[sets[0]][0]["wav"])
        except Exception as e:  # noqa: BLE001
            traceback.print_exc()
            notes.append(f"{name}：加载失败 {type(e).__name__}: {str(e)[:200]}")
            continue
        for k in sets:
            try:
                ew = tw = ec = tc = 0
                t0 = time.time()
                for x in data[k]:
                    hyp, _ = decode(rec, x["wav"])
                    r, h = norm(x["ref"]), norm(hyp)
                    e1 = edit(r, h)
                    ew += e1
                    tw += len(r)
                    rc, hc = norm(x["ref"], True), norm(hyp, True)
                    e2 = edit(rc, hc)
                    ec += e2
                    tc += len(rc)
                    items.append(dict(sys=name, set=k, key=x["key"], dialect=x["dialect"], ref=x["ref"], hyp=hyp,
                                      wer=e1 / max(len(r), 1), cer=e2 / max(len(rc), 1)))
                dt = time.time() - t0
                res[(name, k)] = (ew / max(tw, 1), ec / max(tc, 1), dt / len(data[k]), dt / dur[k])
                print(name, k, res[(name, k)], flush=True)
            except Exception as e:  # noqa: BLE001
                traceback.print_exc()
                notes.append(f"{name} {k} 失败：{type(e).__name__}: {str(e)[:200]}")
        if getattr(rec, "n", 0):
            notes.append(f"{name}：被截断重解 {rec.retries} 次 / {rec.n} 句")
        del rec
        gc.collect()

    # ---------- 语种判断 ----------
    lid = {"ar": [x["wav"] for k in sets for x in data[k][:max(4, NL // len(sets) + 1)]]}
    for l, cfg in ([] if os.environ.get("NO_LID") else LID_OTHER.items()):
        w = load_fleurs(cfg, NL)
        if w:
            lid[l] = w
    lid_rows = []

    def dist(fn):
        out = {}
        for l, ws in lid.items():
            c = collections.Counter()
            for w in ws:
                try:
                    c[fn(w) or "?"] += 1
                except Exception as e:  # noqa: BLE001
                    c[f"出错:{type(e).__name__}"] += 1
            out[l] = c
        return out

    def fmt(c):
        n = sum(c.values()) or 1
        return "、".join(f"{k} {v*100/n:.0f}%" for k, v in c.most_common(3))

    if os.environ.get("NO_LID"):
        lid = {}
    try:
        if not lid:
            raise RuntimeError("本作业不测语种判断（NO_LID）")
        sv = sherpa_onnx.OfflineRecognizer.from_sense_voice(model=f(pkg("sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024*"), "model*.onnx"),
                                                            tokens=f(pkg("sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024*"), "tokens.txt"),
                                                            language="auto", use_itn=True, num_threads=T)
        lid_rows.append(("SenseVoice 标签（现有自动模式）", dist(lambda w: decode(sv, w)[1])))
        del sv
    except Exception as e:  # noqa: BLE001
        notes.append(f"SenseVoice 语种判断失败：{e}")
    for size in (() if not lid else ("tiny", "base", "small")):
        try:
            d = pkg(f"sherpa-onnx-whisper-{size}")
            cfg = sherpa_onnx.SpokenLanguageIdentificationConfig(
                whisper=sherpa_onnx.SpokenLanguageIdentificationWhisperConfig(
                    encoder=f(d, f"{size}-encoder*.onnx"), decoder=f(d, f"{size}-decoder*.onnx")),
                num_threads=T)
            slid = sherpa_onnx.SpokenLanguageIdentification(cfg)

            def run(w, slid=slid):
                s = slid.create_stream()
                s.accept_waveform(16000, w)
                return slid.compute(s)
            t0 = time.time()
            dd = dist(run)
            per = (time.time() - t0) / sum(sum(c.values()) for c in dd.values())
            lid_rows.append((f"Whisper {size} 语种识别（每句 {per:.2f}s）", dd))
            del slid
        except Exception as e:  # noqa: BLE001
            traceback.print_exc()
            notes.append(f"Whisper {size} 语种识别失败：{type(e).__name__}: {str(e)[:200]}")

    daily = [k for k in sets if SETS[k][2]]
    L = [f"# 阿拉伯语识别实测（真人录音，每个测试集最多 {N} 句，CI 电脑 {T} 线程 CPU）", "",
         "每格：**按词错误率** · 按字错误率 · 每句耗时 · 实时率。“日常口语”= Casablanca + SADA 方言对白（选型主栏，按句数加权）。", "",
         "| 模型 | 日常口语（加权） | " + " | ".join(sets) + " |", "|---" * (len(sets) + 2) + "|"]
    for name, *_ in systems:
        cells = []
        for k in sets:
            v = res.get((name, k))
            cells.append("" if v is None else f"**{v[0]*100:.1f}%** · 字 {v[1]*100:.1f}% · {v[2]:.2f}s · {v[3]:.3f}")
        dl = [(res[(name, k)], len(data[k])) for k in daily if (name, k) in res]
        if dl:
            n = sum(c for _, c in dl)
            avg = (sum(v[0] * c for v, c in dl) / n, sum(v[1] * c for v, c in dl) / n, sum(v[3] * c for v, c in dl) / n)
            head = f"**{avg[0]*100:.1f}%** · 字 {avg[1]*100:.1f}% · 实时率 {avg[2]:.3f}"
        else:
            head = ""
        L.append(f"| {name} | {head} | " + " | ".join(cells) + " |")
    if lid:
        L += ["", f"## 语种判断（阿拉伯语取各测试集共 {len(lid['ar'])} 句，其余语言 FLEURS 各 {NL} 句）", "",
              "| 方法 | " + " | ".join(lid) + " |", "|---" * (len(lid) + 1) + "|"]
    for name, dd in lid_rows:
        L.append(f"| {name} | " + " | ".join(fmt(dd.get(l, collections.Counter())) for l in lid) + " |")
    L += ["", "## 加载与失败记录", ""] + [f"- {n}" for n in notes]
    L += ["", "## 示例（每个测试集第 1 句）", ""]
    for k in sets:
        ex = [it for it in items if it["set"] == k and it["key"] == data[k][0]["key"]]
        if ex:
            L.append(f"**{k}** 参考：{ex[0]['ref']}")
            L += [f"- {it['sys']}：{it['hyp']}" for it in ex]
            L.append("")
    REPORT.write_text("\n".join(L), encoding="utf-8")
    if ITEMS:
        with open(ITEMS, "w", encoding="utf-8") as fo:
            for it in items:
                fo.write(json.dumps(it, ensure_ascii=False) + "\n")
    print("\n".join(L))


main()
