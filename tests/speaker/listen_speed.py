#!/usr/bin/env python3
"""旁听固定对方语言 vs 自动模式：每句省下的语种判断耗时（D-016S 提速项，R29）。

App 自动模式（recognizeAuto）每句先跑一次 SenseVoice 判语种（4 线程），和越南语/泰语配对时 SenseVoice 说是中英日韩还要
Whisper base 复核（2 线程，int8）；判完再用该语言的专用模型识别。旁听固定对方语言，直接用专用模型识别——
专用模型这一步两边一样，省下的就是 SenseVoice（+ Whisper）这一步。这里在同一批真人对话片段上量这一步的耗时。
用法：python3 tests/speaker/listen_speed.py [条数]   （数据/模型见 fetch.sh；另需 sherpa-onnx-whisper-base 放在 /tmp/spk/models）
"""
import json, sys, time, random, os
import numpy as np, sherpa_onnx as so
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from spk_a import sessions, read
M = "/tmp/spk/models"
SV = f"{M}/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17"
W = f"{M}/sherpa-onnx-whisper-base"
n = int(sys.argv[1]) if len(sys.argv) > 1 else 120
rec = so.OfflineRecognizer.from_sense_voice(model=f"{SV}/model.int8.onnx", tokens=f"{SV}/tokens.txt", num_threads=4, use_itn=False, language="auto")
lid = so.SpokenLanguageIdentification(so.SpokenLanguageIdentificationConfig(
    whisper=so.SpokenLanguageIdentificationWhisperConfig(encoder=f"{W}/base-encoder.int8.onnx", decoder=f"{W}/base-decoder.int8.onnx"), num_threads=2))
rows = [r for v in sessions().values() for r in v]
random.Random(1).shuffle(rows)
rows = rows[:n]
sv, wh, dur = [], [], []
for r in rows:
    x = read(r["wav"])
    s = rec.create_stream(); s.accept_waveform(16000, x)
    t = time.perf_counter(); rec.decode_stream(s); sv.append((time.perf_counter() - t) * 1000)
    s = lid.create_stream(); s.accept_waveform(16000, x)
    t = time.perf_counter(); lid.compute(s); wh.append((time.perf_counter() - t) * 1000)
    dur.append(r["dur"])
out = {"n": len(rows), "avg_dur_s": round(float(np.mean(dur)), 2),
       "sensevoice_ms_mean": round(float(np.mean(sv))), "sensevoice_ms_p90": round(float(np.percentile(sv, 90))),
       "whisper_lid_ms_mean": round(float(np.mean(wh))), "whisper_lid_ms_p90": round(float(np.percentile(wh, 90))),
       "saved_ms_zh_en_ja_ko": round(float(np.mean(sv))), "saved_ms_vi_th_when_checked": round(float(np.mean(sv) + np.mean(wh)))}
print(json.dumps(out, ensure_ascii=False, indent=1))
p = os.path.join(os.path.dirname(os.path.abspath(__file__)), "results", "listen_speed.json")
json.dump(out, open(p, "w"), ensure_ascii=False, indent=1)
