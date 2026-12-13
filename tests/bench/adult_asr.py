"""成人/性话题识别测试：把 adult_cases 的句子用离线朗读模型合成语音（每种语言 1–2 个声音），
再用各识别模型识别，看敏感词是否被听错、替换或省掉。也存 wav 供人耳复核。

注意：合成语音比真人干净，但朗读模型本身可能读错俚语，所以结果偏乐观且需人工看逐句。
用法：python3 adult_asr.py 模型目录 输出目录 报告.md
"""
import re
import sys
import time
import traceback
import unicodedata
from pathlib import Path

import numpy as np
import sherpa_onnx
import soundfile as sf

sys.path.insert(0, str(Path(__file__).resolve().parent))
from adult_cases import CASES, LANG_CODES, hits  # noqa: E402

MODELS, OUT, REPORT = map(Path, sys.argv[1:4])
OUT.mkdir(parents=True, exist_ok=True)
T = 2
CER = {"zh", "ja", "th"}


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


def tts_mms():
    d = pkg("vits-mms-tha*")
    return sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=f(d, "*.onnx"), tokens=f(d, "tokens.txt")), num_threads=T)))


# (声音名, 构造, {语言: (sid, extra lang)})
VOICES = [
    ("Supertonic", tts_supertonic, {"en": (0, "en"), "ja": (0, "ja"), "vi": (0, "vi")}),
    ("Matcha", tts_matcha, {"zh": (0, None)}),
    ("Kokoro", tts_kokoro, {"zh": (3, None), "en": (0, None)}),
    ("MMS", tts_mms, {"th": (0, None)}),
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
            for i, c in enumerate(CASES):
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
                    audio[(lang, i, vname)] = to16k(w, a.sample_rate)
                except Exception:  # noqa: BLE001
                    traceback.print_exc()
        del tts
    return audio


# ---------- 识别 ----------
def sense(d):
    return sherpa_onnx.OfflineRecognizer.from_sense_voice(model=f(d, "model*.onnx"), tokens=f(d, "tokens.txt"),
                                                          language="auto", use_itn=True, num_threads=T)


def transducer(d, **kw):
    return sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"), joiner=f(d, "joiner*.onnx"),
        tokens=f(d, "tokens.txt"), num_threads=T, model_type=kw.pop("model_type", "transducer"), **kw)


def nemo(d):
    return transducer(d, model_type="nemo_transducer")


def qwen3(d):
    return sherpa_onnx.OfflineRecognizer.from_qwen3_asr(
        conv_frontend=f(d, "conv_frontend*.onnx"), encoder=f(d, "encoder*.onnx"), decoder=f(d, "decoder*.onnx"),
        tokenizer=tokdir(d), num_threads=T, max_new_tokens=256)


def funasr_nano(d):
    return sherpa_onnx.OfflineRecognizer.from_funasr_nano(
        encoder_adaptor=f(d, "encoder_adaptor*.onnx"), llm=f(d, "llm*.onnx"), embedding=f(d, "embedding*.onnx"),
        tokenizer=tokdir(d), num_threads=T)


SV = "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024*"
SYSTEMS = [
    ("SenseVoice（现有 中英日）", {l: (SV, sense) for l in ("zh", "en", "ja")}, None),
    ("Fun-ASR-Nano", {l: ("sherpa-onnx-funasr-nano-int8*", funasr_nano) for l in ("zh", "en", "ja")}, None),
    ("Qwen3-ASR-0.6B", {l: ("sherpa-onnx-qwen3-asr-0.6B-int8*", qwen3) for l in LANG_CODES}, "name"),
    ("Parakeet 0.6B v2 英", {"en": ("sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8*", nemo)}, None),
    ("Parakeet 日", {"ja": ("sherpa-onnx-nemo-parakeet-tdt_ctc-0.6b-ja-35000-int8*", nemo)}, None),
    ("Zipformer 越（现有）", {"vi": ("sherpa-onnx-zipformer-vi-int8-2025*", transducer)}, None),
    ("Zipformer 越 30M", {"vi": ("sherpa-onnx-zipformer-vi-30M-int8*", transducer)}, None),
    ("Zipformer 泰（现有）", {"th": ("sherpa-onnx-zipformer-thai*", transducer)}, None),
]
NAME = {"zh": "Chinese", "en": "English", "ja": "Japanese", "vi": "Vietnamese", "th": "Thai"}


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
    res, rows, notes = {}, {}, []
    for name, langs, how in SYSTEMS:
        cache = {}
        for lang, (glob, make) in langs.items():
            try:
                d = pkg(glob)
                if d not in cache:
                    cache[d] = make(d)
                rec = cache[d]
                o = NAME[lang] if how == "name" else None
                e = tot = kh = kg = n = 0
                t0 = time.time()
                for (al, i, vname), wav in audio.items():
                    if al != lang:
                        continue
                    ref, groups = CASES[i][lang]
                    hyp = decode(rec, wav, o)
                    r, h = norm(ref, lang), norm(hyp, lang)
                    e += edit(r, h)
                    tot += len(r)
                    a, b = hits(hyp, groups)
                    kh += a
                    kg += b
                    n += 1
                    rows.setdefault((lang, i, vname), []).append((name, hyp, a, b))
                res[(name, lang)] = (e / max(tot, 1), kh / max(kg, 1), (time.time() - t0) / max(n, 1))
                print(name, lang, res[(name, lang)], flush=True)
            except Exception as ex:  # noqa: BLE001
                traceback.print_exc()
                notes.append(f"{name} {lang} 失败：{type(ex).__name__}: {str(ex)[:200]}")
        cache.clear()

    L = ["# 成人/性话题识别测试（16 句，朗读模型合成语音）", "",
         "每格：错误率（中日泰按字，英越按词）· 敏感词听对率（每句关键意思都识别出来的比例）· 每句耗时。", "",
         "| 模型 | " + " | ".join(LANG_CODES) + " |", "|---" * 6 + "|"]
    for name, _, _ in SYSTEMS:
        cells = []
        for l in LANG_CODES:
            v = res.get((name, l))
            cells.append("" if v is None else f"{v[0]*100:.1f}% · **{v[1]*100:.0f}%** · {v[2]:.2f}s")
        L.append(f"| {name} | " + " | ".join(cells) + " |")
    L += ["", "## 失败记录", ""] + [f"- {x}" for x in notes]
    L += ["", "## 逐句（只列有模型漏掉敏感词的）", ""]
    for (lang, i, vname), rs in sorted(rows.items()):
        if all(a == b for _, _, a, b in rs):
            continue
        L.append(f"**{lang} #{i+1}（{vname} 声音）** {CASES[i][lang][0]}")
        L += [f"- {n}{'' if a == b else '【漏 ' + str(b - a) + '】'}：{h}" for n, h, a, b in rs]
        L.append("")
    REPORT.write_text("\n".join(L), encoding="utf-8")
    print("\n".join(L))


main()
