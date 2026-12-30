"""法、德（西、葡同样能用）朗读回听：Supertonic 3 原样念 对 数字先写成词再念。

指标：回听错误率（合成后用 Parakeet TDT 0.6B v3 识别回来，两边数字都写成词、去标点小写后算词错误率）、每句耗时、实时率。
句子：tests/speech_e2e/scripts/<语言>.jsonl 的旅行/日常/播报隔一句取一句、亲密隔两句取一句，外加几句带数字、钟点、价格、编号的。
“数字先写成词”这里用 num2words 近似 App 里 lang/<语言>/XxSpoken.kt 的规则（App 的规则另有单元测试）。
用法：python3 tests/lang/shared/latin_tts.py <语言> <Supertonic目录> <Parakeet目录> <输出目录> <报告.md> [线程数]
"""
import json
import re
import sys
import time
from pathlib import Path

import numpy as np
import sherpa_onnx
import soundfile as sf
from scipy.signal import resample_poly

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "tests/speech_e2e"))
from hims_asr import norm_text, ops  # noqa: E402

LANG = sys.argv[1]
TTS_DIR, ASR_DIR, OUT, REPORT = map(Path, sys.argv[2:6])
T = int(sys.argv[6]) if len(sys.argv) > 6 else 2
OUT.mkdir(parents=True, exist_ok=True)
NAMES = {"fr": "法语", "de": "德语", "es": "西班牙语", "pt": "葡萄牙语"}
DIGITS = {
    "fr": ["Le vol AF128 pour Shanghai part à 7:40 du terminal 2E.", "Ça fait 12,50 €, vous payez par carte ?",
           "Rendez-vous le 15 mars à 18h30 devant la sortie 3.", "J'ai 38,5 de fièvre depuis 2 jours.",
           "La chambre 407 coûte 120 euros la nuit.", "Il y a 1 250 personnes et 80 % sont déjà arrivées."],
    "de": ["Der Flug LH728 nach Shanghai startet um 7:40 Uhr von Terminal 2.", "Das macht 12,50 €, zahlen Sie mit Karte?",
           "Wir treffen uns am 15. März um 18:30 Uhr am Ausgang 3.", "Ich habe seit 2 Tagen 38,5 Fieber.",
           "Zimmer 407 kostet 120 Euro pro Nacht.", "Es sind 1.250 Leute da und 80 % sind schon angekommen."],
    "es": ["El vuelo IB328 a Shanghái sale a las 7:40 de la terminal 4.", "Son 12,50 €, ¿paga con tarjeta?",
           "Nos vemos el 15 de marzo a las 18:30 en la salida 3.", "La habitación 407 cuesta 120 euros la noche."],
    "pt": ["O voo LA812 para Xangai sai às 7:40 do terminal 3.", "São 12,50 reais, vai pagar no cartão?",
           "A gente se encontra dia 15 de março às 18:30 na saída 3.", "O quarto 407 custa 120 reais por noite."],
}[LANG]
rows = [json.loads(l) for l in (ROOT / f"tests/speech_e2e/scripts/{LANG}.jsonl").read_text("utf-8").splitlines() if l.strip()]
PLAIN = [r["text"] for r in rows if r["cat"] != "intimate"][::2]
INTIM = [r["text"] for r in rows if r["cat"] == "intimate"][::3]
SENT = PLAIN + INTIM + DIGITS


def spoken(text):
    from num2words import num2words as w
    n = lambda s: w(int(s), lang=LANG)  # noqa: E731
    hour = {"fr": " heures ", "de": " Uhr ", "es": " ", "pt": " "}[LANG]
    comma = {"fr": " virgule ", "de": " Komma ", "es": " coma ", "pt": " vírgula "}[LANG]
    pct = {"fr": " pour cent", "de": " Prozent", "es": " por ciento", "pt": " por cento"}[LANG]
    text = re.sub(r"(?<!\d)(\d{1,3})[. \u00a0\u202f](\d{3})(?!\d)", r"\1\2", text)
    text = re.sub(r"\b(\d{1,2})[:h](\d{2})\b( Uhr)?", lambda m: n(m.group(1)) + hour + ("" if m.group(2) == "00" else n(m.group(2))), text)
    text = re.sub(r"(\d+),(\d{2}) ?€", lambda m: f"{n(m.group(1))} Euro {n(m.group(2))}" if LANG == "de" else f"{n(m.group(1))} euros {n(m.group(2))}", text)
    text = re.sub(r"(\d+),(\d+)", lambda m: n(m.group(1)) + comma + n(m.group(2)), text)
    text = re.sub(r"(\d+) ?%", lambda m: n(m.group(1)) + pct, text)
    text = re.sub(r"(?<=[A-Za-z])(?=\d)", " ", text)
    return re.sub(r"\d+", lambda m: n(m.group()), text)


def anyfile(d, pat):
    return str(sorted(d.glob(pat))[0])


d = next(TTS_DIR.glob("sherpa-onnx-supertonic-3*")) if not (TTS_DIR / "tts.json").exists() else TTS_DIR
tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
    supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
        duration_predictor=anyfile(d, "duration_predictor*.onnx"), text_encoder=anyfile(d, "text_encoder*.onnx"),
        vector_estimator=anyfile(d, "vector_estimator*.onnx"), vocoder=anyfile(d, "vocoder*.onnx"),
        tts_json=anyfile(d, "tts.json"), unicode_indexer=anyfile(d, "unicode_indexer.bin"), voice_style=anyfile(d, "voice.bin")),
    num_threads=T)))


def say(text):
    cfg = sherpa_onnx.GenerationConfig()
    cfg.extra["lang"] = LANG
    cfg.extra["seed"] = "20260101"
    return tts.generate(text, cfg)


asr = sherpa_onnx.OfflineRecognizer.from_transducer(
    encoder=anyfile(ASR_DIR, "encoder*.onnx"), decoder=anyfile(ASR_DIR, "decoder*.onnx"), joiner=anyfile(ASR_DIR, "joiner*.onnx"),
    tokens=str(ASR_DIR / "tokens.txt"), model_type="nemo_transducer", num_threads=T)


def hear(x):
    st = asr.create_stream()
    st.accept_waveform(16000, x)
    asr.decode_stream(st)
    return st.result.text


def words(s):
    return norm_text(spoken(s), LANG).split()


CANDS = {"Supertonic 3 原样念": lambda t: t, "Supertonic 3 + 数字先写成词": spoken}
res = []
for name, prep in CANDS.items():
    err = n = dig_err = dig_n = it_err = it_n = 0
    secs = dur = 0.0
    samples = []
    for i, text in enumerate(SENT):
        if text not in DIGITS and name != "Supertonic 3 原样念":
            pass  # 不带数字的句子两种念法一样，照样算，保证两行同一批句子
        t0 = time.time()
        a = say(prep(text))
        dt = time.time() - t0
        x = np.asarray(a.samples, dtype=np.float32)
        sr = a.sample_rate
        secs += dt
        dur += len(x) / sr
        if i < 4 or text in DIGITS:
            sf.write(OUT / f"{LANG}-{'raw' if prep(' 1') == ' 1' else 'spoken'}-{i:02d}.wav", x, sr)
        y = resample_poly(x, 16000, sr).astype(np.float32) if sr != 16000 else x
        hyp = hear(y)
        r, h = words(text), words(hyp)
        e = sum(ops(r, h))
        err += e
        n += len(r)
        if text in DIGITS:
            dig_err += e
            dig_n += len(r)
            samples.append((text, hyp))
        elif i >= len(PLAIN):
            it_err += e
            it_n += len(r)
    res.append(dict(name=name, wer=100 * err / n, dig=100 * dig_err / max(dig_n, 1), it=100 * it_err / max(it_n, 1),
                    per=secs / len(SENT), rtf=secs / dur, samples=samples))
    print(f"{name}: 回听 {res[-1]['wer']:.1f}%  数字句 {res[-1]['dig']:.1f}%  亲密句 {res[-1]['it']:.1f}%  每句 {res[-1]['per']:.2f}s  实时率 {res[-1]['rtf']:.3f}", flush=True)

with open(REPORT, "w", encoding="utf-8") as fo:
    fo.write(f"# {NAMES[LANG]}朗读回听（{len(SENT)} 句：日常/旅行/播报 {len(PLAIN)}、亲密 {len(INTIM)}、带数字 {len(DIGITS)}；{T} 线程 CPU）\n\n")
    fo.write("回听错误率 = 合成语音交给 Parakeet TDT 0.6B v3 识别回来、和原文比的词错误率（两边数字都写成词；越低越清楚）。\n\n")
    fo.write("| 念法 | 回听错误率 | 其中带数字句 | 其中亲密句 | 每句耗时 s | 实时率 |\n|---|---|---|---|---|---|\n")
    for r in res:
        fo.write(f"| {r['name']} | {r['wer']:.1f}% | {r['dig']:.1f}% | {r['it']:.1f}% | {r['per']:.2f} | {r['rtf']:.3f} |\n")
    fo.write("\n## 带数字的句子识别回来的样子\n\n")
    for r in res:
        fo.write(f"**{r['name']}**\n\n" + "".join(f"- {a} → {b}\n" for a, b in r["samples"]) + "\n")
