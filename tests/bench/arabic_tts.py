"""阿拉伯语朗读实测（D-001A）：Supertonic 3（原生 ar）、Meta MMS 阿拉伯语 VITS（ara）、Piper ar_JO kareem。
回听错误率：合成语音再用 Whisper turbo（指定 ar）识别回来比原文（统一写法同 arabic_asr.norm），只作相对比较。
wav 存到输出目录供试听。用法：python3 arabic_tts.py 模型目录 输出目录 报告.md
"""
import re
import sys
import time
import os
import unicodedata
from pathlib import Path

import numpy as np
import sherpa_onnx
import soundfile as sf

MODELS, OUT, REPORT = map(Path, sys.argv[1:4])
OUT.mkdir(parents=True, exist_ok=True)
T = os.cpu_count() or 4
CHARS = set()
SENT = {
    "ar": ["عفواً، أين أقرب محطة مترو؟", "بكم هذا؟ ممكن تنزل السعر شوي؟",
           "لازم أروح المطار بكرة الصبح الساعة سبعة.", "آسف، ما فهمت. ممكن تتكلم أبطأ شوي؟",
           "رحلتي رقم EK 307 إلى دبي، البوابة B12.", "الغرفة حلوة كثير، بس المكيف ما يشتغل.",
           "تعالي نامي جنبي الليلة، اشتقت لك كثير.", "يرجى من جميع المسافرين التوجه إلى بوابة الصعود فوراً."],
}


def pkgdir(glob):
    hits = sorted((p for p in MODELS.glob(glob) if p.is_dir()), key=lambda p: len(p.name))
    return hits[0] if hits else None


def anyfile(d, pattern):
    hits = sorted(d.rglob(pattern), key=lambda p: (".int8." not in p.name, len(str(p))))
    return str(hits[0]) if hits else ""


# ---------- 回听 ----------
def _tokdir(d):
    return str(Path(anyfile(d, "tokenizer.json") or anyfile(d, "vocab.json")).parent)


_rec = {}


def rec(lang):
    if "w" not in _rec:
        d = pkgdir("sherpa-onnx-whisper-turbo")
        _rec["w"] = sherpa_onnx.OfflineRecognizer.from_whisper(
            encoder=anyfile(d, "*encoder*.onnx"), decoder=anyfile(d, "*decoder*.onnx"), tokens=anyfile(d, "*tokens.txt"),
            language="ar", task="transcribe", num_threads=T)
    return _rec["w"]


def to16k(x, sr):
    if sr == 16000:
        return x.astype(np.float32)
    n = int(len(x) * 16000 / sr)
    return np.interp(np.linspace(0, len(x) - 1, n), np.arange(len(x)), x).astype(np.float32)


def listen(lang, wav, sr):
    r = rec(lang)
    s = r.create_stream()
    s.accept_waveform(16000, to16k(wav, sr))
    r.decode_stream(s)
    t = re.sub(r"<\|[^|]*\|>|<asr_text>", "", s.result.text)
    return re.sub(r"^\s*language\s+[A-Za-z]+\s*", "", t).strip()


DIAC = re.compile(r"[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")


def norm(s, chars):
    s = unicodedata.normalize("NFKC", s).lower()
    s = DIAC.sub("", s)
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


# ---------- 朗读系统 ----------
def supertonic(code_of):
    box = {}

    def say(lang, text):
        if lang not in code_of:
            return None
        if "tts" not in box:
            d = pkgdir("sherpa-onnx-supertonic-3*")
            box["tts"] = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(
                model=sherpa_onnx.OfflineTtsModelConfig(
                    supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
                        duration_predictor=anyfile(d, "duration_predictor*.onnx"), text_encoder=anyfile(d, "text_encoder*.onnx"),
                        vector_estimator=anyfile(d, "vector_estimator*.onnx"), vocoder=anyfile(d, "vocoder*.onnx"),
                        tts_json=anyfile(d, "tts.json"), unicode_indexer=anyfile(d, "unicode_indexer.bin"),
                        voice_style=anyfile(d, "voice.bin")),
                    num_threads=T)))
        cfg = sherpa_onnx.GenerationConfig()
        cfg.extra["lang"] = code_of[lang]
        cfg.extra["seed"] = "20260101"
        t = time.time()
        a = box["tts"].generate(text, cfg)
        return np.array(a.samples, dtype=np.float32), a.sample_rate, time.time() - t
    return say


def vits(glob, langs):
    box = {}

    def say(lang, text):
        if lang not in langs:
            return None
        if "tts" not in box:
            d = pkgdir(glob)
            if d is None:
                raise FileNotFoundError(glob)
            box["tts"] = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(
                model=sherpa_onnx.OfflineTtsModelConfig(vits=sherpa_onnx.OfflineTtsVitsModelConfig(
                    model=anyfile(d, "*.onnx"), tokens=anyfile(d, "tokens.txt"), lexicon=anyfile(d, "lexicon.txt"),
                    data_dir=str(Path(anyfile(d, "phontab")).parent) if anyfile(d, "phontab") else ""), num_threads=T)))
        cfg = sherpa_onnx.GenerationConfig()
        t = time.time()
        a = box["tts"].generate(text, cfg)
        return np.array(a.samples, dtype=np.float32), a.sample_rate, time.time() - t
    return say


def fastpitch(model_id, vocoder_id, vowelizer):
    """nipponjo tts_arabic（FastPitch 4630 万 / MixerTTS 290 万参数 + HiFiGAN/Vocos，ONNX）：不带元音符号的文字先用 CATT 自动加符号再念。
    D-001A 第二批（12-20 用户“阿拉伯语搜索资料选取最合适的模型”）"""
    state = {}

    def say(lang, text):
        if lang != "ar":
            return None
        from tts_arabic import tts
        if not state:   # 第一次调用会下载模型，先空跑一次不计时
            tts("مرحبا", play=False, vowelizer=vowelizer, model_id=model_id, vocoder_id=vocoder_id, save_to=None)
            state["warm"] = True
        t0 = time.time()
        w = tts(text, speaker=1, play=False, vowelizer=vowelizer, model_id=model_id, vocoder_id=vocoder_id, save_to=None)
        w = np.asarray(getattr(w, "numpy", lambda: w)(), dtype=np.float32).ravel()
        return w, 44100 if vocoder_id == "vocos44" else 22050, time.time() - t0
    return say


SYSTEMS = {
    "Supertonic 3（ar，App 已有同一个包）": supertonic({"ar": "ar"}),
    "MMS 阿拉伯语 ara": vits("mms-ara*", {"ar"}),
    "Piper ar_JO kareem medium": vits("vits-piper-ar_JO-kareem-medium*", {"ar"}),
    "Piper ar_JO kareem low": vits("vits-piper-ar_JO-kareem-low*", {"ar"}),
    "FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic）": fastpitch("fastpitch", "hifigan", "catt_eo"),
    "MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数）": fastpitch("mixer128", "vocos", "catt_eo"),
}
_ONLY = [x for x in os.environ.get("ONLY", "").split(",") if x]
if _ONLY:
    SYSTEMS = {k: v for k, v in SYSTEMS.items() if any(o in k for o in _ONLY)}


def main():
    rows, ex = [], []
    for lang, texts in SENT.items():
        for name, fn in SYSTEMS.items():
            errs = tot = 0
            synth = audio = 0.0
            ok = False
            for i, text in enumerate(texts):
                try:
                    r = fn(lang, text)
                except Exception as e:  # noqa: BLE001
                    ex.append((lang, name, text, f"（失败：{type(e).__name__} {str(e)[:150]}）"))
                    print(name, lang, e, flush=True)
                    break
                if r is None:
                    break
                wav, sr, dt = r
                if sr <= 0 or len(wav) < sr // 10:
                    ex.append((lang, name, text, "（没有合成出声音）"))
                    break
                sf.write(OUT / f"{lang}-{i+1}-{re.sub(r'[^A-Za-z0-9]+', '', name)[:24]}.wav", wav, int(sr))
                hyp = listen(lang, wav, sr)
                rn, hn = norm(text, lang in CHARS), norm(hyp, lang in CHARS)
                errs += edit(rn, hn)
                tot += len(rn)
                synth += dt
                audio += len(wav) / sr
                ok = True
                ex.append((lang, name, text, hyp))
            if ok and tot:
                rows.append((lang, name, errs / tot, synth / len(texts), synth / max(audio, 1e-6)))
                print(rows[-1], flush=True)
    L = [f"# 阿拉伯语朗读实测（CI 电脑 CPU {T} 线程）", "",
         "回听错误率：合成语音再识别回来与原文比较（按词，统一写法），越低越清楚；回听用 Whisper turbo（本身识别就有误差，只作相对比较）。实时率 < 1 才能边合成边播。", "",
         "| 语言 | 模型 | 回听错误率 | 每句耗时 | 实时率 |", "|---|---|---|---|---|"]
    L += [f"| {l} | {n} | {e*100:.1f}% | {s:.2f}s | {r:.2f} |" for l, n, e, s, r in rows]
    L += ["", "## 回听结果", ""] + [f"- {l} {n}：{t} → {h}" for l, n, t, h in ex]
    REPORT.write_text("\n".join(L), encoding="utf-8")
    print("\n".join(L))


main()
