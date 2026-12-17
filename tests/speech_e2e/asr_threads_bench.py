#!/usr/bin/env python3
"""识别线程数对每句耗时的影响（D-007L 提速：按模型定线程数，见 SpeechRecognizer.threadsFor）。

同一批录音、同一模型分别用 2/3/4 线程各跑 3 遍取最快，核对结果逐字相同，输出每句毫秒。
--app 输出“改前（一律 2 线程）/ 改后（App 按模型选的线程数）”两份 perf 结果，可直接给 perf_history.py record。

例：python3 tests/speech_e2e/asr_threads_bench.py --models /tmp/m --wavs '/tmp/wavs/*.wav' --app out
模型目录下放 sherpa-onnx 官方包解压后的目录（sense-voice / nemo-haas-ja / zipformer-vi / zipformer-thai / chaophraya-th / whisper-base）。
"""
import argparse, glob, json, os, time, wave

import numpy as np
import sherpa_onnx as so

# App 里各模型的线程数（和 SpeechRecognizer.threadsFor 一致，上限 4）
APP_THREADS = {"sensevoice": 4, "chaophraya": 4, "whisper_lid": 2, "haas": 2, "zip_vi": 2, "zip_th": 2}


def rd(w):
    f = wave.open(w)
    x = np.frombuffer(f.readframes(f.getnframes()), dtype=np.int16).astype(np.float32) / 32768
    return x, f.getframerate()


def find(d, pre):
    c = sorted(glob.glob(os.path.join(d, pre + "*.int8.onnx"))) or sorted(glob.glob(os.path.join(d, pre + "*.onnx")))
    return c[0] if c else None


def builders(root):
    def sub(key):
        m = [p for p in glob.glob(os.path.join(root, "*")) if key in os.path.basename(p)]
        return m[0] if m else None
    b = {}
    if d := sub("sense-voice"):
        b["sensevoice"] = lambda t, d=d: so.OfflineRecognizer.from_sense_voice(
            model=find(d, "model"), tokens=d + "/tokens.txt", use_itn=True, num_threads=t)
    if d := sub("chaophraya"):
        b["chaophraya"] = lambda t, d=d: so.OfflineRecognizer.from_nemo_ctc(model=find(d, "model"), tokens=d + "/tokens.txt", num_threads=t)
    if d := sub("haas"):
        b["haas"] = lambda t, d=d: so.OfflineRecognizer.from_transducer(
            encoder=find(d, "encoder"), decoder=find(d, "decoder"), joiner=find(d, "joiner"), tokens=d + "/tokens.txt",
            model_type="nemo_transducer", num_threads=t)
    for key, name in (("zipformer-vi", "zip_vi"), ("zipformer-thai", "zip_th")):
        if d := sub(key):
            # App 的 findOnnx 先找 .int8.onnx，没有再用普通 .onnx（越南语包的 decoder 只有普通版）
            b[name] = lambda t, d=d: so.OfflineRecognizer.from_transducer(
                encoder=find(d, "encoder"), decoder=find(d, "decoder"), joiner=find(d, "joiner"), tokens=d + "/tokens.txt", num_threads=t)
    if d := sub("whisper-base"):
        b["whisper_lid"] = lambda t, d=d: so.SpokenLanguageIdentification(so.SpokenLanguageIdentificationConfig(
            whisper=so.SpokenLanguageIdentificationWhisperConfig(encoder=find(d, "base-encoder"), decoder=find(d, "base-decoder")),
            num_threads=t))
    return b


def run(obj, au):
    out = []
    for x, sr in au:
        s = obj.create_stream()
        s.accept_waveform(sr, x)
        if isinstance(obj, so.SpokenLanguageIdentification):
            out.append(obj.compute(s))
        else:
            obj.decode_stream(s)
            out.append(s.result.text)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", required=True)
    ap.add_argument("--wavs", required=True)
    ap.add_argument("--n", type=int, default=40)
    ap.add_argument("--threads", default="2,3,4")
    ap.add_argument("--reps", type=int, default=3)
    ap.add_argument("--app", help="输出前缀：写 <前缀>-before.json / <前缀>-after.json（perf_history 格式）")
    a = ap.parse_args()
    au = [rd(w) for w in sorted(glob.glob(a.wavs, recursive=True))[: a.n]]
    secs = sum(len(x) / sr for x, sr in au)
    ths = sorted({int(t) for t in a.threads.split(",")} | ({2, 4} if a.app else set()))
    table = {}
    for name, mk in builders(a.models).items():
        objs = {t: mk(t) for t in ths}
        run(objs[ths[0]], au[:1])
        best, texts = {}, {}
        for _ in range(a.reps):
            for t in ths:
                t0 = time.time()
                texts[t] = run(objs[t], au)
                best[t] = min(best.get(t, 1e9), (time.time() - t0) / len(au) * 1000)
        same = all(texts[t] == texts[ths[0]] for t in ths)
        table[name] = {"ms": {t: round(v, 1) for t, v in best.items()}, "same_text": same}
        print(name, table[name], flush=True)
    print(f"{len(au)} 句，平均 {secs / len(au):.1f} 秒/句，CPU {os.cpu_count()} 核")
    if a.app:
        for tag, pick in (("before", lambda n: 2), ("after", lambda n: APP_THREADS.get(n, 2))):
            ms = {f"asr_{n}_ms": {"value": v["ms"][pick(n)], "unit": "ms"} for n, v in table.items()}
            json.dump({"device": {"host": True, "cpus": os.cpu_count()}, "wavs": None, "metrics": ms},
                      open(f"{a.app}-{tag}.json", "w"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
