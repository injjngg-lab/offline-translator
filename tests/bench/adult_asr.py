"""成人/性话题识别测试：把 adult_cases 的句子用离线朗读模型合成语音（每种语言 1–2 个声音），
再用各识别模型识别，看敏感词是否被听错、替换或省掉。也存 wav 供人耳复核。

注意：合成语音比真人干净，但朗读模型本身可能读错俚语，所以结果偏乐观且需人工看逐句。
第二轮：加第二套留出句子、热词偏置（成人词表）对比，并用 FLEURS 真人普通句子检查热词会不会让平常的话变差。
用法：python3 adult_asr.py 模型目录 输出目录 报告.md [FLEURS数据目录]
"""
import re
import sys
import time
import traceback
import unicodedata
from pathlib import Path

import io
import os

import numpy as np
import pyarrow.parquet as pq
import sherpa_onnx
import soundfile as sf

sys.path.insert(0, str(Path(__file__).resolve().parent))
from adult_cases import CASES, CASES2, CASES3, LANG_CODES, hits  # noqa: E402
from adult_lexicon import hotwords  # noqa: E402
from adult_lexicon_v1 import hotwords as hotwords_v1  # noqa: E402

ALL = CASES + CASES2 + CASES3  # 第一套 / 留出集 / 新场景
N1 = len(CASES)
N2 = N1 + len(CASES2)

MODELS, OUT, REPORT = map(Path, sys.argv[1:4])
DATA = Path(sys.argv[4]) if len(sys.argv) > 4 else None
NF = int(os.environ.get("NF", "15"))
WORK = Path("hw"); WORK.mkdir(exist_ok=True)
OUT.mkdir(parents=True, exist_ok=True)
T = 2
CER = {"zh", "ja", "th", "ko"}


def pkg(glob):
    hits_ = sorted((p for p in MODELS.glob(glob) if p.is_dir()), key=lambda p: len(p.name))
    if not hits_:
        raise FileNotFoundError(glob)
    return hits_[0]


def f(d, pattern):
    h = sorted(Path(d).rglob(pattern), key=lambda p: (".int8." not in p.name, len(str(p))))
    if not h:
        raise FileNotFoundError(f"{d}/{pattern}")
    return str(h[0])


def opt(d, pattern):
    try:
        return f(d, pattern)
    except FileNotFoundError:
        return ""


def tokdir(d):
    return str(Path(f(d, "vocab.json")).parent) if list(d.rglob("vocab.json")) else str(Path(f(d, "tokenizer.json")).parent)


def fsts(d):
    return ",".join(str(x) for x in sorted(d.glob("*.fst")) if x.stem in ("phone-zh", "date-zh", "number-zh", "phone", "date", "number"))


# ---------- 朗读 ----------
def tts_supertonic():
    d = pkg("sherpa-onnx-supertonic-3*")
    return sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
            duration_predictor=f(d, "duration_predictor*.onnx"), text_encoder=f(d, "text_encoder*.onnx"),
            vector_estimator=f(d, "vector_estimator*.onnx"), vocoder=f(d, "vocoder*.onnx"),
            tts_json=f(d, "tts.json"), unicode_indexer=f(d, "unicode_indexer.bin"), voice_style=f(d, "voice.bin")),
        num_threads=T)))


def tts_matcha():
    d = pkg("matcha-icefall-zh-en*")
    return sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        matcha=sherpa_onnx.OfflineTtsMatchaModelConfig(
            acoustic_model=opt(d, "model-steps-3.onnx") or f(d, "model*.onnx"), vocoder=f(MODELS, "vocos-16khz-univ.onnx"),
            lexicon=opt(d, "lexicon.txt"), tokens=f(d, "tokens.txt"),
            data_dir=str(Path(opt(d, "phontab")).parent) if opt(d, "phontab") else "",
            dict_dir=str(d / "dict") if (d / "dict").exists() else ""), num_threads=T), rule_fsts=fsts(d)))


def tts_kokoro():
    d = pkg("kokoro-int8-multi-lang-v1_1*")
    lex = ",".join(x for x in (opt(d, "lexicon-us-en.txt"), opt(d, "lexicon-zh.txt")) if x)
    return sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        kokoro=sherpa_onnx.OfflineTtsKokoroModelConfig(
            model=f(d, "model*.onnx"), voices=f(d, "voices.bin"), tokens=f(d, "tokens.txt"), lexicon=lex,
            data_dir=str(Path(opt(d, "phontab")).parent) if opt(d, "phontab") else "",
            dict_dir=str(d / "dict") if (d / "dict").exists() else ""), num_threads=T), rule_fsts=fsts(d)))


def tts_mms(glob="vits-mms-tha*"):
    d = pkg(glob)
    return sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=f(d, "*.onnx"), tokens=f(d, "tokens.txt")), num_threads=T)))


# (声音名, 构造, {语言: (sid, extra lang)})
VOICES = [
    ("Supertonic", tts_supertonic, {"en": (0, "en"), "ja": (0, "ja"), "vi": (0, "vi"), "ko": (0, "ko")}),
    ("Matcha", tts_matcha, {"zh": (0, None)}),
    ("Kokoro", tts_kokoro, {"zh": (3, None), "en": (0, None)}),
    ("MMS", tts_mms, {"th": (0, None)}),
    ("MMS-ko", lambda: tts_mms("vits-mms-kor*"), {"ko": (0, None)}),
]


def to16k(x, sr):
    if sr == 16000:
        return x.astype(np.float32)
    return np.interp(np.linspace(0, len(x) - 1, int(len(x) * 16000 / sr)), np.arange(len(x)), x).astype(np.float32)


def synth_all():
    audio = {}  # (语言, 句号, 声音) -> wav16k
    for vname, make, langs in VOICES:
        try:
            tts = make()
        except Exception:  # noqa: BLE001
            traceback.print_exc()
            continue
        for lang, (sid, xl) in langs.items():
            if lang not in os.environ.get("ASR_LANGS", ",".join(LANG_CODES)).split(","):
                continue
            for i, c in enumerate(ALL):
                cfg = sherpa_onnx.GenerationConfig()
                cfg.sid = sid
                if xl:
                    cfg.extra["lang"] = xl
                    cfg.extra["seed"] = "20260101"
                try:
                    a = tts.generate(c[lang][0], cfg)
                    if not a.samples or a.sample_rate <= 0:
                        continue
                    w = np.array(a.samples, dtype=np.float32)
                    sf.write(OUT / f"{lang}-{i+1:02d}-{vname}.wav", w, a.sample_rate)
                    pad = np.zeros(6400, dtype=np.float32)  # 前后各 0.4 秒静音，接近 VAD 切出来的片段
                    audio[(lang, i, vname)] = np.concatenate([pad, to16k(w, a.sample_rate), pad])
                except Exception:  # noqa: BLE001
                    traceback.print_exc()
        del tts
    return audio


# ---------- 识别 ----------
def sense(d, hw=None):
    return sherpa_onnx.OfflineRecognizer.from_sense_voice(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"),
                                                          language="auto", use_itn=True, num_threads=T)


def bpe_vocab(d):
    """sherpa 热词需要 bpe.vocab；包里只有 bpe.model 时用 sentencepiece 导出，没有 bpe.model 时用 tokens.txt 近似。"""
    out = WORK / f"{Path(d).name}.vocab"
    if not out.exists():
        m = opt(d, "bpe.model")
        if m:
            import sentencepiece as spm
            sp = spm.SentencePieceProcessor(model_file=m)
            out.write_text("".join(f"{sp.id_to_piece(i)}\t{sp.get_score(i)}\n" for i in range(sp.get_piece_size())), encoding="utf-8")
        else:
            toks = [l.rsplit(" ", 1)[0] for l in Path(f(d, "tokens.txt")).read_text(encoding="utf-8").splitlines() if l.strip()]
            out.write_text("".join(f"{t}\t0\n" for t in toks), encoding="utf-8")
    return str(out)


def hw_words(hw):
    """hw = (语言, 模式)：v1 第一版小词表 / core 每个意思前两个说法 / full 全部可触发说法。"""
    lang, mode = hw
    return hotwords_v1(lang) if mode == "v1" else hotwords(lang, core=(mode == "core"))


def hw_file(hw, upper=False):
    lang, mode = hw
    p = WORK / f"hotwords-{lang}-{mode}{'-up' if upper else ''}.txt"
    words = [w.upper() if upper else w for w in hw_words(hw)]
    p.write_text("\n".join(words) + "\n", encoding="utf-8")
    return str(p)


def transducer(d, hw=None, model_type="transducer", upper=False):
    kw = {}
    if hw:
        kw = dict(decoding_method="modified_beam_search", max_active_paths=4, hotwords_file=hw_file(hw, upper),
                  hotwords_score=float(os.environ.get("HW_SCORE", "2.0")), modeling_unit="bpe", bpe_vocab=bpe_vocab(d))
    return sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"), joiner=f(d, "joiner*.onnx"),
        tokens=f(d, "tokens.txt"), num_threads=T, model_type=model_type, **kw)


def nemo(d, hw=None):
    if list(Path(d).rglob("encoder*.onnx")):
        return transducer(d, hw, model_type="nemo_transducer")
    return sherpa_onnx.OfflineRecognizer.from_nemo_ctc(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"), num_threads=T)


def qwen3(d, hw=None):
    return sherpa_onnx.OfflineRecognizer.from_qwen3_asr(
        conv_frontend=f(d, "conv_frontend*.onnx"), encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"),
        tokenizer=tokdir(d), num_threads=T, max_new_tokens=256, hotwords=",".join(hw_words(hw)) if hw else "")


def funasr_nano(d, hw=None):
    return sherpa_onnx.OfflineRecognizer.from_funasr_nano(
        encoder_adaptor=f(d, "encoder_adaptor*.onnx"), llm=f(d, "llm*.onnx"), embedding=f(d, "embedding*.onnx"),
        tokenizer=tokdir(d), num_threads=T, hotwords=",".join(hw_words(hw)) if hw else "")


SV = "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024*"
QW = "sherpa-onnx-qwen3-asr-0.6B-int8*"
FN = "sherpa-onnx-funasr-nano-int8*"
PEN = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8*"
VI = "sherpa-onnx-zipformer-vi-30M-int8*"
TH = "sherpa-onnx-zipformer-thai*"
# (显示名, {语言: (包, 构造, 是否加热词)}, 指定语种方式)；热词版每种语言各建一个识别器
KO = "sherpa-onnx-zipformer-korean*"
MS_KO = "sherpa-onnx-moonshine-base-ko*"


def moonshine(d, hw=None):
    return sherpa_onnx.OfflineRecognizer.from_moonshine_v2(
        encoder=f(d, "encoder_model*.ort"), decoder=f(d, "decoder_model_merged*.ort"), tokens=f(d, "tokens.txt"), num_threads=T)


def tz(mode, upper=False):
    """Zipformer + 热词（mode=None 不加）。"""
    return lambda d, lang: transducer(d, (lang, mode) if mode else None, upper=upper)


# (显示名, {语言: (包, 构造)}, 指定语种方式)；构造函数收 (包目录, 语言)
SYSTEMS = [
    ("SenseVoice（现有 中英日韩）", {l: (SV, lambda d, lang: sense(d)) for l in ("zh", "en", "ja", "ko")}, None),
    ("SenseVoice + 中文同音纠错", {"zh": (SV, lambda d, lang: sense(d))}, None),
    ("Fun-ASR-Nano", {l: (FN, lambda d, lang: funasr_nano(d)) for l in ("zh", "en", "ja")}, None),
    ("Qwen3-ASR-0.6B", {l: (QW, lambda d, lang: qwen3(d)) for l in LANG_CODES}, "name"),
    ("Parakeet 0.6B v2 英", {"en": (PEN, lambda d, lang: nemo(d))}, None),
    ("Parakeet 日", {"ja": ("sherpa-onnx-nemo-parakeet-tdt_ctc-0.6b-ja-35000-int8*", lambda d, lang: nemo(d))}, None),
    ("Zipformer 越 30M", {"vi": (VI, tz(None))}, None),
    ("Zipformer 越 30M + 热词 v1(80)", {"vi": (VI, tz("v1", True))}, None),
    ("Zipformer 越 30M + 热词 核心", {"vi": (VI, tz("core", True))}, None),
    ("Zipformer 越 30M + 热词 全量", {"vi": (VI, tz("full", True))}, None),
    ("Zipformer 泰（现有）", {"th": (TH, tz(None))}, None),
    ("Zipformer 泰 + 热词 核心", {"th": (TH, tz("core"))}, None),
    ("Zipformer 泰 + 热词 全量", {"th": (TH, tz("full"))}, None),
    ("Zipformer 韩", {"ko": (KO, tz(None))}, None),
    ("Zipformer 韩 + 热词 核心", {"ko": (KO, tz("core"))}, None),
    ("Zipformer 韩 + 热词 全量", {"ko": (KO, tz("full"))}, None),
    ("Moonshine base 韩", {"ko": (MS_KO, lambda d, lang: moonshine(d))}, None),
]
NAME = {"zh": "Chinese", "en": "English", "ja": "Japanese", "vi": "Vietnamese", "th": "Thai", "ko": "Korean"}
CFG = {"zh": "cmn_hans_cn", "en": "en_us", "ja": "ja_jp", "vi": "vi_vn", "th": "th_th", "ko": "ko_kr"}


def fleurs(lang):
    if not DATA:
        return []
    t = pq.read_table(DATA / f"{CFG[lang]}.parquet", columns=["id", "audio", "raw_transcription"]).slice(0, NF * 3).to_pylist()
    out, seen = [], set()
    for r in t:
        if r["id"] in seen:
            continue
        seen.add(r["id"])
        w, sr = sf.read(io.BytesIO(r["audio"]["bytes"]), dtype="float32")
        w = w.mean(axis=1) if w.ndim > 1 else w
        out.append((r["raw_transcription"], to16k(w, sr)))
        if len(out) >= NF:
            break
    return out


def decode(rec, wav, lang_opt):
    s = rec.create_stream()
    if lang_opt:
        s.set_option("language", lang_opt)
    s.accept_waveform(16000, wav)
    rec.decode_stream(s)
    text = re.sub(r"<\|[^|]*\|>|<asr_text>", "", s.result.text)
    text = re.sub(r"^\s*language\s+\w+", "", text)
    return text.strip()


def norm(s, lang):
    s = unicodedata.normalize("NFKC", s).lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    s = re.sub(r"\s+", " ", s).strip()
    return list(s.replace(" ", "")) if lang in CER else s.split()


def edit(r, h):
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)]


def main():
    audio = synth_all()
    print("合成", len(audio), "段", flush=True)
    neutral = {l: fleurs(l) for l in LANG_CODES if l in os.environ.get("ASR_LANGS", ",".join(LANG_CODES)).split(",")}
    res, rows, notes = {}, {}, []
    only = [x for x in os.environ.get("ONLY", "").split(",") if x]
    use_langs = os.environ.get("ASR_LANGS", ",".join(LANG_CODES)).split(",")
    for name, langs, how in SYSTEMS:
        if only and not any(o in name for o in only):
            continue
        for lang, (glob, make) in langs.items():
            if lang not in use_langs:
                continue
            try:
                d = pkg(glob)
                rec = make(d, lang)
                if "纠错" in name:
                    from zh_correct import correct
                    post = lambda t: correct(t)[0]  # noqa: E731
                else:
                    post = lambda t: t  # noqa: E731
                o = NAME[lang] if how == "name" else None
                acc = {"s1": [0, 0], "s2": [0, 0], "s3": [0, 0]}
                e = tot = n = 0
                t0 = time.time()
                for (al, i, vname), wav in audio.items():
                    if al != lang:
                        continue
                    ref, groups = ALL[i][lang]
                    hyp = post(decode(rec, wav, o))
                    r, h = norm(ref, lang), norm(hyp, lang)
                    e += edit(r, h)
                    tot += len(r)
                    a, b = hits(hyp, groups)
                    k = "s1" if i < N1 else ("s2" if i < N2 else "s3")
                    acc[k][0] += a
                    acc[k][1] += b
                    n += 1
                    rows.setdefault((lang, i, vname), []).append((name, hyp, a, b))
                per = (time.time() - t0) / max(n, 1)
                fe = ft = 0
                for ref, wav in neutral[lang]:
                    r, h = norm(ref, lang), norm(post(decode(rec, wav, o)), lang)
                    fe += edit(r, h)
                    ft += len(r)
                res[(name, lang)] = (e / max(tot, 1), acc["s1"][0] / max(acc["s1"][1], 1), acc["s2"][0] / max(acc["s2"][1], 1),
                                     fe / ft if ft else None, per, acc["s3"][0] / max(acc["s3"][1], 1))
                print(name, lang, res[(name, lang)], flush=True)
                del rec
            except Exception as ex:  # noqa: BLE001
                traceback.print_exc()
                notes.append(f"{name} {lang} 失败：{type(ex).__name__}: {str(ex)[:200]}")

    L = [f"# 成人/性话题识别测试 第三轮（第一套 {N1} 句 + 留出集 {len(CASES2)} 句 + 新场景 {len(CASES3)} 句，朗读模型合成语音；普通句子 = FLEURS 真人 {NF} 句）", "",
         "每格：敏感词听对率 第一套 / 留出集 / 新场景 · 成人句错误率 · 普通句子错误率（看热词有没有副作用）· 每句耗时。", "",
         "| 模型 | " + " | ".join(LANG_CODES) + " |", "|---" * (len(LANG_CODES) + 1) + "|"]
    for name, _, _ in SYSTEMS:
        cells = []
        for l in LANG_CODES:
            v = res.get((name, l))
            cells.append("" if v is None else f"**{v[1]*100:.0f}% / {v[2]*100:.0f}% / {v[5]*100:.0f}%** · {v[0]*100:.1f}% · 普通 {'' if v[3] is None else f'{v[3]*100:.1f}%'} · {v[4]:.2f}s")
        L.append(f"| {name} | " + " | ".join(cells) + " |")
    L += ["", "## 失败记录", ""] + [f"- {x}" for x in notes]
    L += ["", "## 逐句（只列有模型漏掉敏感词的）", ""]
    for (lang, i, vname), rs in sorted(rows.items()):
        if all(a == b for _, _, a, b in rs):
            continue
        L.append(f"**{lang} {'' if i < N1 else ('留出' if i < N2 else '新场景')}#{i+1}（{vname} 声音）** {ALL[i][lang][0]}")
        L += [f"- {n}{'' if a == b else '【漏 ' + str(b - a) + '】'}：{h}" for n, h, a, b in rs]
        L.append("")
    REPORT.write_text("\n".join(L), encoding="utf-8")
    print("\n".join(L))


main()
