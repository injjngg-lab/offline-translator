"""新语言朗读实测：印地语 / 马来语 / 老挝语。

候选：Supertonic 3（印地语原生；马来语借印尼语 id 念）、Piper 印地语（pratham / rohan）、Piper 印尼语念马来语、
Meta MMS VITS（hin / zlm / lao / ind，sherpa-onnx 格式）。
指标：回听错误率（用识别模型把合成语音识别回来：印地/马来用 Qwen3-ASR，老挝用 Omnilingual 1B）、每句耗时、实时率。
wav 存到输出目录供试听。用法：python3 newlang_tts.py 模型目录 输出目录 报告.md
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
CHARS = {"lo"}
SENT = {
    "hi": ["माफ़ कीजिए, सबसे नज़दीकी मेट्रो स्टेशन कहाँ है?", "यह कितने का है? क्या थोड़ा सस्ता कर सकते हैं?",
           "मुझे कल सुबह हवाई अड्डे जाना है।", "माफ़ कीजिए, मैं समझ नहीं पाया। कृपया थोड़ा धीरे बोलिए।",
           "आज रात मेरे साथ रुकोगी? मुझे तुम्हारी बहुत याद आ रही है।",
           "होटल का कमरा बहुत अच्छा है, लेकिन एयर कंडीशनर काम नहीं कर रहा।"],
    "ms": ["Maaf, di manakah stesen kereta api bawah tanah yang paling dekat?", "Berapa harga ini? Boleh kurang sedikit?",
           "Saya perlu ke lapangan terbang esok pagi.", "Maaf, saya tidak faham. Boleh cakap perlahan sikit?",
           "Malam ni awak nak tidur dengan saya tak? Saya rindu sangat.",
           "Bilik hotel ini sangat selesa, tetapi penghawa dingin tidak berfungsi."],
    "lo": ["ຂໍໂທດ, ສະຖານີລົດໄຟທີ່ໃກ້ທີ່ສຸດຢູ່ໃສ?", "ອັນນີ້ລາຄາເທົ່າໃດ? ຫຼຸດໄດ້ບໍ່?",
           "ມື້ອື່ນເຊົ້າຂ້ອຍຕ້ອງໄປສະໜາມບິນ.", "ຂໍໂທດ, ຂ້ອຍບໍ່ເຂົ້າໃຈ. ກະລຸນາເວົ້າຊ້າໆແດ່.",
           "ຄືນນີ້ນອນນຳກັນບໍ່? ຂ້ອຍຄິດຮອດເຈົ້າຫຼາຍ.", "ຫ້ອງໂຮງແຮມນີ້ດີຫຼາຍ ແຕ່ແອບໍ່ເຢັນ."],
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
    if lang in _rec:
        return _rec[lang]
    if lang == "lo":
        d = pkgdir("sherpa-onnx-omnilingual-asr-1600-languages-1B-ctc-v2-int8*")
        r = sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(model=anyfile(d, "model*.onnx"), tokens=anyfile(d, "tokens.txt"), num_threads=T)
    else:
        d = pkgdir("sherpa-onnx-qwen3-asr-0.6B-int8*")
        r = _rec.get("q") or sherpa_onnx.OfflineRecognizer.from_qwen3_asr(
            conv_frontend=anyfile(d, "conv_frontend*.onnx"), encoder=anyfile(d, "encoder*.onnx"),
            decoder=anyfile(d, "decoder*.onnx"), tokenizer=_tokdir(d), num_threads=T, max_new_tokens=256)
        _rec["q"] = r
    _rec[lang] = r
    return r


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


def norm(s, chars):
    s = unicodedata.normalize("NFKC", s).lower()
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


SYSTEMS = {
    "Supertonic 3（印地 hi；马来借印尼 id）": supertonic({"hi": "hi", "ms": "id"}),
    "Supertonic 3（马来按未知语言 na）": supertonic({"ms": "na", "lo": "na"}),
    "Piper 印地 pratham": vits("vits-piper-hi_IN-pratham-medium-int8*", {"hi"}),
    "Piper 印地 rohan": vits("vits-piper-hi_IN-rohan-medium-int8*", {"hi"}),
    "Piper 印尼语念马来语": vits("vits-piper-id_ID-news_tts-medium-int8*", {"ms"}),
    "MMS 印地 hin": vits("mms-hin*", {"hi"}),
    "MMS 马来 zlm": vits("mms-zlm*", {"ms"}),
    "MMS 印尼 ind 念马来语": vits("mms-ind*", {"ms"}),
    "MMS 老挝 lao": vits("mms-lao*", {"lo"}),
}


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
    L = [f"# 新语言朗读实测（CI 电脑 CPU {T} 线程）", "",
         "回听错误率：合成语音再识别回来与原文比较（印地/马来按词，老挝按字），越低越清楚；印地/马来回听用 Qwen3-ASR，老挝用 Omnilingual 1B（本身识别就有误差，只作相对比较）。实时率 < 1 才能边合成边播。", "",
         "| 语言 | 模型 | 回听错误率 | 每句耗时 | 实时率 |", "|---|---|---|---|---|"]
    L += [f"| {l} | {n} | {e*100:.1f}% | {s:.2f}s | {r:.2f} |" for l, n, e, s, r in rows]
    L += ["", "## 回听结果", ""] + [f"- {l} {n}：{t} → {h}" for l, n, t, h in ex]
    REPORT.write_text("\n".join(L), encoding="utf-8")
    print("\n".join(L))


main()
