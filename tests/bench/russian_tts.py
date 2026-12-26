"""俄语朗读选型（12-26，D-001R）：Supertonic 3（App 现有，原生支持 ru）、Piper 俄语四个音色、Meta MMS 俄语。

指标：回听错误率（合成后用 GigaAM v4 RNN-T 识别回来，按 hims_asr 的俄语规范化算词错误率）、每句耗时、实时率。
句子：tests/speech_e2e/scripts/ru.jsonl 里的旅行/日常/播报/亲密台词各取一些，外加几句带阿拉伯数字、航班号、钟点的（看会不会念数字）。
用法：python3 tests/bench/russian_tts.py 朗读模型目录 GigaAM-v4目录 输出目录 报告.md [线程数]
"""
import json
import sys
import time
from pathlib import Path

import numpy as np
import sherpa_onnx
import soundfile as sf
from scipy.signal import resample_poly

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/speech_e2e"))
from hims_asr import norm_text, ops  # noqa: E402

MODELS, ASR, OUT, REPORT = map(Path, sys.argv[1:5])
T = int(sys.argv[5]) if len(sys.argv) > 5 else 2
OUT.mkdir(parents=True, exist_ok=True)
rows = [json.loads(l) for l in (ROOT / "tests/speech_e2e/scripts/ru.jsonl").read_text("utf-8").splitlines() if l.strip()]
SENT = [r["text"] for r in rows if r["cat"] != "intimate"][::2] + [r["text"] for r in rows if r["cat"] == "intimate"][::3]
DIGITS = ["Рейс SU204 до Шанхая вылетает в 7:40 из терминала D.", "С вас 1250 рублей, можно картой.",
          "Встречаемся 15 марта в 18:30 у выхода номер 3.", "Температура 38,5, давление 120 на 80."]
SENT += DIGITS


def anyfile(d, pat):
    return str(sorted(d.glob(pat))[0])


def supertonic():
    d = next(MODELS.glob("sherpa-onnx-supertonic-3*"))
    tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
            duration_predictor=anyfile(d, "duration_predictor*.onnx"), text_encoder=anyfile(d, "text_encoder*.onnx"),
            vector_estimator=anyfile(d, "vector_estimator*.onnx"), vocoder=anyfile(d, "vocoder*.onnx"),
            tts_json=anyfile(d, "tts.json"), unicode_indexer=anyfile(d, "unicode_indexer.bin"), voice_style=anyfile(d, "voice.bin")),
        num_threads=T)))

    def say(text):
        cfg = sherpa_onnx.GenerationConfig()
        cfg.extra["lang"] = "ru"
        cfg.extra["seed"] = "20260101"
        return tts.generate(text, cfg)
    return say


def vits(name):
    d = MODELS / name
    model = anyfile(d, "*.onnx")
    data = d / "espeak-ng-data"
    tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=model, tokens=str(d / "tokens.txt"),
                                                   data_dir=str(data) if data.exists() else ""),
        num_threads=T)))
    return lambda text: tts.generate(text, sid=0, speed=1.0)


def spoken(text):
    """数字先写成俄语词再念（同 App 阿拉伯语 ArabicSpoken 的思路）：钟点 7:40 → семь сорок，38,5 → тридцать восемь и пять"""
    import re
    from num2words import num2words as w
    text = re.sub(r"\b(\d{1,2}):(\d{2})\b", lambda m: f"{w(int(m.group(1)), lang='ru')} {w(int(m.group(2)), lang='ru')}"
                  if m.group(2) != "00" else w(int(m.group(1)), lang="ru"), text)
    text = re.sub(r"(\d+),(\d+)", lambda m: f"{w(int(m.group(1)), lang='ru')} и {w(int(m.group(2)), lang='ru')}", text)
    return re.sub(r"\d+", lambda m: w(int(m.group()), lang="ru"), text)


def with_spoken(mk):
    def f():
        say = mk()
        return lambda text: say(spoken(text))
    return f


# Piper 俄语（irina/denis/dmitri/ruslan）：sherpa-onnx 2.x 去掉了内置 eSpeak 前端，App 用的 2.0.4 合成为空（报 phoneme_codepoints is empty），不测
CANDS = {"Supertonic 3（ru，App 现有）": supertonic, "Supertonic 3 + 数字先写成词": with_spoken(supertonic),
         "MMS 俄语": lambda: vits("vits-mms-rus"), "MMS 俄语 + 数字先写成词": with_spoken(lambda: vits("vits-mms-rus"))}

import onnx_asr  # noqa: E402
import onnxruntime as ort  # noqa: E402
so_ = ort.SessionOptions()
so_.intra_op_num_threads = T
asr = onnx_asr.load_model("gigaam-v4-e2e-rnnt", str(ASR), quantization="int8", sess_options=so_, providers=["CPUExecutionProvider"])

res = []
for name, mk in CANDS.items():
    say = mk()
    err = n = 0
    dig_err = dig_n = 0
    secs = dur = 0.0
    samples = []
    for i, text in enumerate(SENT):
        t0 = time.time()
        a = say(text)
        dt = time.time() - t0
        x = np.asarray(a.samples, dtype=np.float32)
        sr = a.sample_rate
        secs += dt
        dur += len(x) / sr
        if i < 6 or text in DIGITS:
            sf.write(OUT / f"{name.split('（')[0].replace(' ', '_')}-{i:02d}.wav", x, sr)
        y = resample_poly(x, 16000, sr).astype(np.float32) if sr != 16000 else x
        hyp = asr.recognize(y, sample_rate=16000)
        r, h = norm_text(text, "ru").split(), norm_text(hyp, "ru").split()
        e = sum(ops(r, h))
        err += e
        n += len(r)
        if text in DIGITS:
            dig_err += e
            dig_n += len(r)
            samples.append((text, hyp))
    res.append(dict(name=name, wer=100 * err / n, dig=100 * dig_err / max(dig_n, 1), per=secs / len(SENT), rtf=secs / dur, samples=samples))
    print(f"{name}: 回听 {100*err/n:.1f}%  数字句 {100*dig_err/max(dig_n,1):.1f}%  每句 {secs/len(SENT):.2f}s  实时率 {secs/dur:.3f}", flush=True)

with open(REPORT, "w", encoding="utf-8") as fo:
    fo.write(f"# 俄语朗读候选（{len(SENT)} 句：日常/旅行/播报 {len(SENT)-len(DIGITS)-len([r for r in rows if r['cat']=='intimate'][::3])}、"
             f"亲密 {len([r for r in rows if r['cat']=='intimate'][::3])}、带数字 {len(DIGITS)}；{T} 线程 CPU）\n\n")
    fo.write("回听错误率 = 合成语音交给 GigaAM v4 识别回来、和原文比的词错误率（越低越清楚）。\n\n")
    fo.write("| 候选 | 回听错误率 | 其中带数字句 | 每句耗时 s | 实时率 |\n|---|---|---|---|---|\n")
    for r in sorted(res, key=lambda r: r["wer"]):
        fo.write(f"| {r['name']} | {r['wer']:.1f}% | {r['dig']:.1f}% | {r['per']:.2f} | {r['rtf']:.3f} |\n")
    fo.write("\n## 带数字的句子识别回来的样子\n\n")
    for r in res:
        fo.write(f"**{r['name']}**\n\n" + "".join(f"- {a} → {b}\n" for a, b in r["samples"]) + "\n")
