"""印尼语、菲律宾语朗读选型（D-001IT，12-29）。照 NEWLANG-STANDARD：每语固定约 200 句（对话台词、FLEURS 书面句、带数字/钟点/英文词的句子），
回听错误率 = 合成后用识别模型听回来和原文比的词错误率（印尼语用 Whisper turbo，菲律宾语用 NCSpeech FastConformer），另报带数字句、每句耗时、实时率。

候选：Supertonic 3（App 现有，支持印尼语，不支持菲律宾语——菲律宾语试借印尼语、西班牙语音色）、Meta MMS 印尼语 / 他加禄语；
每个候选再测“数字先写成读法”（tests/lang/id/id_spoken.py、tests/lang/tl/tl_spoken.py，App: lang/id/IdSpoken、lang/tl/TlSpoken）。
用法：python3 tests/bench/idtl_tts.py <id|tl> 朗读模型目录 识别模型目录 FLEURS清单.jsonl 输出目录 报告.md [线程数]
"""
import json
import os
import sys
import time
from pathlib import Path

import numpy as np
import sherpa_onnx
import soundfile as sf
from scipy.signal import resample_poly

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/speech_e2e"))
sys.path.insert(0, str(ROOT / "tests/bench"))
from hims_asr import norm_text, ops  # noqa: E402
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "lang/id"))
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "lang/tl"))
import id_spoken  # noqa: E402
import tl_spoken  # noqa: E402


def verbalize(text, lang):
    return id_spoken.verbalize(text) if lang == "id" else tl_spoken.verbalize(text) if lang == "tl" else text

LANG = sys.argv[1]
MODELS, ASR, FLEURS, OUT, REPORT = map(Path, sys.argv[2:7])
T = int(sys.argv[7]) if len(sys.argv) > 7 else 2
OUT.mkdir(parents=True, exist_ok=True)
rows = [json.loads(l) for l in (ROOT / f"tests/speech_e2e/scripts/{LANG}.jsonl").read_text("utf-8").splitlines() if l.strip()]
DLG = [r["text"] for r in rows if r["cat"] != "intimate"] + [r["text"] for r in rows if r["cat"] == "intimate"][::2]
fl = [json.loads(l) for l in FLEURS.read_text("utf-8").splitlines() if l.strip()]
READ = [r["text"] for r in fl if r["corpus"] == "fleurs" and not any(c.isdigit() for c in r["text"])][:95]
DIGITS = {
    "id": ["Penerbangan GA812 ke Shanghai berangkat pukul 7:40 dari terminal 3.", "Totalnya Rp 235.000, bisa bayar pakai kartu.",
           "Kita ketemu tanggal 15 Maret jam 18.30 di pintu keluar nomor 3.", "Suhu badannya 38,5 derajat.",
           "Harga tiketnya 1.250.000 rupiah untuk 2 orang.", "Diskonnya 20% sampai hari Minggu.", "Kamar saya nomor 1208 di lantai 12.",
           "Nomor HP saya 081234567890.", "Naik bus nomor 46, turun setelah 5 halte.", "Tahun 2026 saya berumur 35 tahun.",
           "Download aplikasinya dulu, terus login pakai email.", "Meeting-nya dipindah ke jam 10:15 besok pagi."],
    "tl": ["Ang flight PR358 papuntang Shanghai ay aalis ng 7:40 sa Terminal 3.", "Bale 1,250 pesos lahat, puwede pong card.",
           "Magkita tayo sa March 15 ng 6:30 sa exit number 3.", "Ang lagnat niya ay 38.5.",
           "Ang tiket ay 2,500 pesos para sa 2 tao.", "May 20% discount hanggang Linggo.", "Nasa room 1208 ako sa 12th floor.",
           "Ang number ko ay 09171234567.", "Sumakay ka ng bus number 46, bumaba ka pagkatapos ng 5 hinto.", "Sa 2026, 35 taong gulang na ako.",
           "I-download mo muna yung app, tapos mag-login ka gamit ang email.", "Na-move ang meeting sa 10:15 bukas ng umaga."],
}[LANG]
# 快测：IDTL_TTS_N=每类取几句（对话、书面各取这么多，数字句全留）；IDTL_TTS_ONLY=只跑名字里含这些字的候选（逗号分隔）
_N = int(os.environ.get("IDTL_TTS_N", "0"))
if _N:
    DLG, READ = DLG[::max(1, len(DLG) // _N)][:_N], READ[::max(1, len(READ) // _N)][:_N]
SENT = DLG + READ + DIGITS


def anyfile(d, pat):
    return str(sorted(d.glob(pat))[0])


def supertonic(lang):
    def mk():
        d = next(MODELS.glob("sherpa-onnx-supertonic-3*"))
        tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
            supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
                duration_predictor=anyfile(d, "duration_predictor*.onnx"), text_encoder=anyfile(d, "text_encoder*.onnx"),
                vector_estimator=anyfile(d, "vector_estimator*.onnx"), vocoder=anyfile(d, "vocoder*.onnx"),
                tts_json=anyfile(d, "tts.json"), unicode_indexer=anyfile(d, "unicode_indexer.bin"), voice_style=anyfile(d, "voice.bin")),
            num_threads=T)))

        def say(text):
            cfg = sherpa_onnx.GenerationConfig()
            cfg.extra["lang"] = lang
            cfg.extra["seed"] = "20260101"
            return tts.generate(text, cfg)
        return say
    return mk


def vits(name):
    def mk():
        d = MODELS / name
        tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
            vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=anyfile(d, "*.onnx"), tokens=str(d / "tokens.txt"), data_dir=""),
            num_threads=T)))
        return lambda text: tts.generate(text, sid=0, speed=1.0)
    return mk


def with_spoken(mk):
    def f():
        say = mk()
        return lambda text: say(verbalize(text, LANG))
    return f


if LANG == "id":
    BASE = {"Supertonic 3（印尼语，App 现有）": supertonic("id"), "MMS 印尼语": vits("vits-mms-ind")}
else:
    BASE = {"MMS 他加禄语": vits("vits-mms-tgl"), "Supertonic 3 借印尼语音色": supertonic("id"), "Supertonic 3 借西班牙语音色": supertonic("es")}
CANDS = {}
for k, v in BASE.items():
    CANDS[k] = v
    CANDS[k + " + 数字先写成读法"] = with_spoken(v)
_ONLY = [x for x in os.environ.get("IDTL_TTS_ONLY", "").split(",") if x]
if _ONLY:
    CANDS = {k: v for k, v in CANDS.items() if any(x in k for x in _ONLY)}

if LANG == "id":
    asr = sherpa_onnx.OfflineRecognizer.from_whisper(encoder=anyfile(ASR, "*encoder*.onnx"), decoder=anyfile(ASR, "*decoder*.onnx"),
                                                     tokens=anyfile(ASR, "*tokens.txt"), language="id", task="transcribe", num_threads=4)
else:
    asr = sherpa_onnx.OfflineRecognizer.from_transducer(encoder=anyfile(ASR, "encoder*.onnx"), decoder=anyfile(ASR, "decoder*.onnx"),
                                                        joiner=anyfile(ASR, "joiner*.onnx"), tokens=anyfile(ASR, "tokens.txt"),
                                                        num_threads=4, model_type="nemo_transducer")


def listen(y):
    st = asr.create_stream()
    if LANG == "id":
        st.set_option("max_tokens_per_second", "15")   # 默认每秒 6 个词元，语速快会被截断（老教训）
    st.accept_waveform(16000, y)
    asr.decode_stream(st)
    return st.result.text


def score(text, hyp):
    # 原文里的数字按“写成读法”后的样子比（听回来的是词，不是数字）
    r, h = norm_text(verbalize(text, LANG), LANG).split(), norm_text(verbalize(hyp, LANG), LANG).split()
    return sum(ops(r, h)), len(r)


res = []
for name, mk in CANDS.items():
    say = mk()
    err = n = dig_err = dig_n = dlg_err = dlg_n = empty = 0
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
        if len(x) < sr * 0.2:
            empty += 1
        if i < 4 or text in DIGITS[:6]:
            sf.write(OUT / f"{LANG}-{list(CANDS).index(name)}-{i:03d}.wav", x, sr)
        y = resample_poly(x, 16000, sr).astype(np.float32) if sr != 16000 and len(x) else x
        hyp = listen(y) if len(y) > 1600 else ""
        e, k = score(text, hyp)
        err += e
        n += k
        if text in DIGITS:
            dig_err += e
            dig_n += k
            samples.append((text, hyp))
        elif i < len(DLG):
            dlg_err += e
            dlg_n += k
    res.append(dict(name=name, wer=100 * err / n, dig=100 * dig_err / max(dig_n, 1), dlg=100 * dlg_err / max(dlg_n, 1), empty=empty,
                    per=secs / len(SENT), rtf=secs / max(dur, 1e-6), samples=samples))
    print(f"{name}: 回听 {100*err/n:.1f}%  对话 {100*dlg_err/max(dlg_n,1):.1f}%  数字句 {100*dig_err/max(dig_n,1):.1f}%  空 {empty}  "
          f"每句 {secs/len(SENT):.2f}s  实时率 {secs/max(dur,1e-6):.3f}", flush=True)

NAME = {"id": "印尼语", "tl": "菲律宾语"}[LANG]
with open(REPORT, "w", encoding="utf-8") as fo:
    fo.write(f"# {NAME}朗读候选（{len(SENT)} 句：对话台词 {len(DLG)}、FLEURS 书面句 {len(READ)}、带数字/钟点/英文词 {len(DIGITS)}；{T} 线程 CPU）\n\n")
    fo.write("回听错误率 = 合成语音交给识别模型听回来、和原文比的词错误率（越低越清楚；识别模型自己也会错，只用来比候选）。\n\n")
    fo.write("| 候选 | 回听错误率 | 对话台词 | 带数字句 | 没出声的句数 | 每句耗时 s | 实时率 |\n|---|---|---|---|---|---|---|\n")
    for r in sorted(res, key=lambda r: r["wer"]):
        fo.write(f"| {r['name']} | {r['wer']:.1f}% | {r['dlg']:.1f}% | {r['dig']:.1f}% | {r['empty']} | {r['per']:.2f} | {r['rtf']:.3f} |\n")
    fo.write("\n## 带数字的句子听回来的样子\n\n")
    for r in res:
        fo.write(f"**{r['name']}**\n\n" + "".join(f"- {a} → {b}\n" for a, b in r["samples"]) + "\n")
