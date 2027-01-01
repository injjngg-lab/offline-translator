"""西班牙语、葡萄牙语朗读核对（D-001SP）：Supertonic 3（App 现有，原生支持 es / pt）直接念 对 数字先写成词再念。

指标：回听错误率（合成后用 Parakeet TDT 0.6B v3 识别回来，按 hims_asr 的统一写法算词错误率）、带数字句单列、每句耗时、实时率。
句子：tests/speech_e2e/scripts/{es,pt}.jsonl 全部台词 + 带阿拉伯数字、钟点、价格、航班号的句子。
用法：python3 tests/lang/shared/es_pt_tts.py <es|pt> <Supertonic 目录> <Parakeet v3 目录> <输出目录> <报告.md> [线程数]
"""
import json
import sys
import time
from pathlib import Path

import numpy as np
import sherpa_onnx
import soundfile as sf
from scipy.signal import resample_poly

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "tests/speech_e2e"))
sys.path.insert(0, str(ROOT / "tests/lang/shared"))
from hims_asr import norm_text, ops  # noqa: E402
import es_pt_spoken  # noqa: E402

LANG = sys.argv[1]
TTS, ASR, OUT, REPORT = map(Path, sys.argv[2:6])
T = int(sys.argv[6]) if len(sys.argv) > 6 else 2
OUT.mkdir(parents=True, exist_ok=True)
rows = [json.loads(l) for l in (ROOT / f"tests/speech_e2e/scripts/{LANG}.jsonl").read_text("utf-8").splitlines() if l.strip()]
SENT = [r["text"] for r in rows]
DIGITS = {"es": ["El vuelo AM583 a Shanghái sale a las 7:40 de la terminal 2.", "Son 1.250 pesos, puede pagar con tarjeta.",
                 "Nos vemos el 15 de marzo a las 18:30 en la salida 3.", "Tiene 38,5 de fiebre y la presión en 120 sobre 80.",
                 "La habitación 407 cuesta 95 euros por noche, un 20% menos.", "Llame al 911 si hay una emergencia.",
                 "El tren de las 9:05 sale del andén 12.", "En 2026 vivían aquí 21000 personas."],
          "pt": ["O voo LA3582 para Xangai sai às 7:40 do terminal 2.", "Deu R$ 1.250,50, pode pagar no cartão.",
                 "A gente se encontra dia 15 de março às 18:30 na saída 3.", "Ele está com 38,5 de febre e a pressão 12 por 8.",
                 "O quarto 407 custa 280 reais a diária, 20% a menos.", "Ligue para o 192 se for uma emergência.",
                 "O ônibus 112 passa às 9:05 no ponto 4.", "Em 2026 moravam aqui 21000 pessoas."]}[LANG]
SENT += DIGITS


def anyfile(d, pat):
    return str(sorted(d.glob(pat))[0])


d = TTS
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
    encoder=anyfile(ASR, "encoder*.onnx"), decoder=anyfile(ASR, "decoder*.onnx"), joiner=anyfile(ASR, "joiner*.onnx"),
    tokens=anyfile(ASR, "tokens.txt"), num_threads=T, model_type="nemo_transducer")


def hear(x):
    s = asr.create_stream()
    s.accept_waveform(16000, x)
    asr.decode_stream(s)
    return s.result.text


res = []
for name, pre in (("Supertonic 3 直接念", lambda t: t), ("Supertonic 3 + 数字先写成词", lambda t: es_pt_spoken.verbalize(t, LANG))):
    err = n = dig_err = dig_n = dig_ok = 0
    secs = dur = 0.0
    samples = []
    for i, text in enumerate(SENT):
        t0 = time.time()
        a = say(pre(text))
        secs += time.time() - t0
        x = np.asarray(a.samples, dtype=np.float32)
        dur += len(x) / a.sample_rate
        if text in DIGITS:
            sf.write(OUT / f"{LANG}-{'w' if 'Supertonic 3 +' in name else 'd'}-{i:03d}.wav", x, a.sample_rate)
        y = resample_poly(x, 16000, a.sample_rate).astype(np.float32) if a.sample_rate != 16000 else x
        hyp = hear(y)
        r, h = norm_text(text, LANG).split(), norm_text(hyp, LANG).split()
        e = sum(ops(r, h))
        err += e
        n += len(r)
        if text in DIGITS:
            dig_err += e
            dig_n += len(r)
            dig_ok += e == 0
            samples.append((text, hyp))
    res.append(dict(name=name, wer=100 * err / n, dig=100 * dig_err / dig_n, ok=dig_ok, per=secs / len(SENT), rtf=secs / dur, samples=samples))
    print(f"{name}: 回听 {100*err/n:.1f}%  数字句 {100*dig_err/dig_n:.1f}%（全对 {dig_ok}/{len(DIGITS)}）  每句 {secs/len(SENT):.2f}s  实时率 {secs/dur:.3f}", flush=True)

zh = {"es": "西班牙语", "pt": "葡萄牙语"}[LANG]
with open(REPORT, "w", encoding="utf-8") as fo:
    fo.write(f"# {zh}朗读核对（{len(SENT)} 句：台词 {len(SENT) - len(DIGITS)}、带数字 {len(DIGITS)}；{T} 线程 CPU）\n\n")
    fo.write("回听错误率 = 合成语音交给 Parakeet TDT 0.6B v3 识别回来、和原文比的词错误率（越低越清楚）。\n\n")
    fo.write("| 做法 | 回听错误率 | 其中带数字句 | 数字句全对 | 每句耗时 s | 实时率 |\n|---|---|---|---|---|---|\n")
    for r in res:
        fo.write(f"| {r['name']} | {r['wer']:.1f}% | {r['dig']:.1f}% | {r['ok']}/{len(DIGITS)} | {r['per']:.2f} | {r['rtf']:.3f} |\n")
    fo.write("\n## 带数字的句子识别回来的样子\n\n")
    for r in res:
        fo.write(f"**{r['name']}**\n\n" + "".join(f"- {a} → {b}\n" for a, b in r["samples"]) + "\n")
