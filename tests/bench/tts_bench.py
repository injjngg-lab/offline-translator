"""朗读模型对比：ZONOS3-Mini（Zyphra 官方 C++/ggml 运行时，CPU）vs 现有 Supertonic 3。

测每种语言的合成耗时、实时率、首个音频块延迟，并用现有识别模型把合成的语音识别回来算错误率（听不听得清）。
合成的 wav 存到输出目录，供人耳试听。
用法：python3 tts_bench.py 现有模型目录 ZONOS3声音目录 输出目录 报告.md   （ZONOS3 服务地址：环境变量 ZONOS=http://127.0.0.1:1919）
"""
import base64
import io
import json
import os
import re
import sys
import time
import unicodedata
import urllib.request
from pathlib import Path

import numpy as np
import sherpa_onnx
import soundfile as sf

MODELS, VOICES, OUT, REPORT = map(Path, sys.argv[1:5])
OUT.mkdir(parents=True, exist_ok=True)
ZONOS = os.environ.get("ZONOS", "http://127.0.0.1:1919")
THREADS = os.cpu_count() or 4
CER_LANGS = {"zh", "ja", "th"}
ZLANG = {"zh": "cmn", "en": "en_us", "ja": "ja", "vi": "vi", "th": "th"}
SENTENCES = {
    "zh": ["你好，请问最近的地铁站怎么走？", "这个多少钱？可以便宜一点吗？", "我明天上午要去机场，现在出发来得及吗？",
           "不好意思，我听不懂，请您说慢一点。"],
    "en": ["Excuse me, how do I get to the nearest subway station?", "How much is this? Can you give me a discount?",
           "I need to be at the airport tomorrow morning.", "Sorry, I don't understand. Could you speak more slowly?"],
    "ja": ["すみません、一番近い駅はどこですか。", "これはいくらですか。少し安くなりますか。", "明日の朝、空港へ行きます。",
           "すみません、よく分かりません。もう少しゆっくり話してください。"],
    "vi": ["Xin lỗi, ga tàu điện ngầm gần nhất ở đâu?", "Cái này bao nhiêu tiền? Có thể bớt một chút không?",
           "Tôi cần đến sân bay vào sáng mai.", "Xin lỗi, tôi không hiểu. Bạn có thể nói chậm hơn được không?"],
    "th": ["ขอโทษครับ สถานีรถไฟฟ้าที่ใกล้ที่สุดอยู่ที่ไหน", "อันนี้ราคาเท่าไหร่ ลดได้ไหม", "พรุ่งนี้เช้าฉันต้องไปสนามบิน",
           "ขอโทษครับ ฉันไม่เข้าใจ ช่วยพูดช้าลงหน่อยได้ไหม"],
}


def find_onnx(dir_glob, prefix):
    d = next(p for p in MODELS.rglob(dir_glob) if p.is_dir())
    return str((sorted(d.rglob(f"{prefix}*.int8.onnx")) or sorted(d.rglob(f"{prefix}*.onnx")))[0])


def first(dir_glob, name):
    return str(next(p for p in MODELS.rglob(dir_glob) if p.is_dir()) / name)


# ---------- 识别（回听用） ----------
sense = sherpa_onnx.OfflineRecognizer.from_sense_voice(
    model=find_onnx("sherpa-onnx-sense-voice*", "model"), tokens=first("sherpa-onnx-sense-voice*", "tokens.txt"),
    language="auto", use_itn=False, num_threads=THREADS)
REC = {"zh": sense, "en": sense, "ja": sense}
for lang, g in (("vi", "sherpa-onnx-zipformer-vi*"), ("th", "sherpa-onnx-zipformer-thai*")):
    REC[lang] = sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=find_onnx(g, "encoder"), decoder=find_onnx(g, "decoder"), joiner=find_onnx(g, "joiner"),
        tokens=first(g, "tokens.txt"), num_threads=THREADS, model_type="transducer")


def to16k(x, sr):
    if sr == 16000:
        return x.astype(np.float32)
    n = int(len(x) * 16000 / sr)
    return np.interp(np.linspace(0, len(x) - 1, n), np.arange(len(x)), x).astype(np.float32)


def norm(s, lang):
    s = unicodedata.normalize("NFKC", re.sub(r"<\|[^|]*\|>", "", s)).lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    s = re.sub(r"\s+", " ", s).strip()
    return list(s.replace(" ", "")) if lang in CER_LANGS else s.split()


def edit(r, h):
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)]


def listen(lang, wav, sr):
    s = REC[lang].create_stream()
    s.accept_waveform(16000, to16k(wav, sr))
    REC[lang].decode_stream(s)
    return re.sub(r"<\|[^|]*\|>", "", s.result.text).strip()


# ---------- Supertonic 3（现有） ----------
sdir = "sherpa-onnx-supertonic-3*"
supertonic = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(
    model=sherpa_onnx.OfflineTtsModelConfig(
        supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
            duration_predictor=find_onnx(sdir, "duration_predictor"), text_encoder=find_onnx(sdir, "text_encoder"),
            vector_estimator=find_onnx(sdir, "vector_estimator"), vocoder=find_onnx(sdir, "vocoder"),
            tts_json=first(sdir, "tts.json"), unicode_indexer=first(sdir, "unicode_indexer.bin"),
            voice_style=first(sdir, "voice.bin")),
        num_threads=THREADS)))


def supertonic_say(lang, text):
    if lang in ("zh", "th"):
        return None
    cfg = sherpa_onnx.GenerationConfig()
    cfg.extra["lang"] = lang
    cfg.extra["seed"] = "20260101"
    t = time.time()
    a = supertonic.generate(text, cfg)
    dt = time.time() - t
    return np.array(a.samples, dtype=np.float32), a.sample_rate, dt, dt


# ---------- ZONOS3-Mini ----------
def voice_b64(lang):
    pat = "Savannah*embedding.npy" if lang == "en" else "Meilin*embedding.npy"
    return base64.b64encode(next(VOICES.rglob(pat)).read_bytes()).decode()


def zonos_req(lang, text, stream):
    body = {"text": text, "language": ZLANG[lang], "stream": stream, "seed": 1, "speaker_mode": "embedding",
            "speaker_embedding_base64": voice_b64(lang)}
    if not stream:
        body["format"] = "wav"
    return urllib.request.Request(ZONOS + "/v2/generate", data=json.dumps(body).encode(),
                                  headers={"Content-Type": "application/json"})


def zonos_say(lang, text):
    # 流式请求：记录首个音频块到达时间（App 边合成边播放时用户等待的时间）
    t = time.time()
    first_dt, buf = None, b""
    with urllib.request.urlopen(zonos_req(lang, text, True), timeout=600) as r:
        while True:
            chunk = r.read(4096)
            if not chunk:
                break
            if first_dt is None:
                first_dt = time.time() - t
            buf += chunk
    dt = time.time() - t
    wav = np.frombuffer(buf[: len(buf) // 4 * 4], dtype="<f4").astype(np.float32)
    return wav, 44100, dt, first_dt or dt


SYSTEMS = {"ZONOS3-Mini": zonos_say, "Supertonic 3（现有）": supertonic_say}


def main():
    zonos_say("en", "Warm up.")
    rows, examples = [], []
    for lang, texts in SENTENCES.items():
        for name, fn in SYSTEMS.items():
            errs = tot = 0
            synth = audio = firsts = 0.0
            got = False
            for i, text in enumerate(texts):
                r = fn(lang, text)
                if r is None:
                    break
                got = True
                wav, sr, dt, fdt = r
                sf.write(OUT / f"{lang}-{i+1}-{name.split('（')[0].replace(' ', '')}.wav", wav, sr)
                hyp = listen(lang, wav, sr)
                ref_n, hyp_n = norm(text, lang), norm(hyp, lang)
                errs += edit(ref_n, hyp_n)
                tot += len(ref_n)
                synth += dt
                audio += len(wav) / sr
                firsts += fdt
                examples.append((lang, name, text, hyp))
            if got:
                n = len(texts)
                rows.append((lang, name, errs / tot, synth / n, synth / audio, firsts / n))
                print(rows[-1], flush=True)
    lines = [f"# 朗读模型对比（CI 电脑 CPU，{THREADS} 线程）", "",
             "回听错误率：把合成的语音用现有识别模型识别回来，与原文比较（中/日/泰按字，英/越按词），越低越清楚。",
             "实时率 = 合成耗时 / 语音时长，小于 1 才能边合成边播放。首块延迟 = 流式输出第一段声音的等待时间（Supertonic 不流式，等于整句耗时）。",
             "中文和泰语现有方案用手机系统语音，CI 上无法测试。", "",
             "| 语言 | 模型 | 回听错误率 | 每句合成耗时 | 实时率 | 首块延迟 |", "|---|---|---|---|---|---|"]
    for lang, name, e, s, rtf, f in rows:
        lines.append(f"| {lang} | {name} | {e*100:.1f}% | {s:.2f}s | {rtf:.2f} | {f:.2f}s |")
    lines += ["", "## 回听结果", ""]
    for lang, name, text, hyp in examples:
        lines.append(f"- {lang} {name}：{text} → {hyp}")
    REPORT.write_text("\n".join(lines), encoding="utf-8")
    print("\n".join(lines))


main()
