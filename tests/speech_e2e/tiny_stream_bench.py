#!/usr/bin/env python3
"""草稿改流式识别（D-005S 清单 D1）离线对比：韩语、老挝语 TinyASR。

现状（App）：说话中每 0.5 秒把“从这段开头到现在”的录音整段重新识别一遍（录音文件接口，束宽 4），一段越长每次越慢，
同一截声音被反复听好几遍。候选：TinyASR 自带的流式会话（tinyasr_session_*），每 0.5 秒只推新来的 0.5 秒，
已定的字不再重算，草稿 = 已定的词 + 还没定的词。

量什么（每条真人录音当一段连续说话，按 0.5 秒一拍推进）：
  处理器秒数：整段所有拍子加起来（单线程，和 App 草稿那份识别器一样 1 个线程）；
  每拍最慢：一拍最多花多久（草稿跟不跟得上）；
  第一次出字：开口后第几秒草稿第一次有字；
  草稿字错率：说完那一刻（还没定稿）的草稿和参考文本比；
  定稿字错率：整段录音文件接口束宽 4（App 正式识别那次，不受影响，列出来对照）。

用法：TINYASR_LIB=libtinyasr.so python3 tiny_stream_bench.py --models <有 ko.tzf/th-lo.tzf 和 silero_vad.onnx 的目录> \
        --data <real-ko 解开的目录> --lang ko [--n 120] [--out 结果.json]
"""
import argparse
import ctypes as C
import json
import os
import random
import re
import sys
import time
import wave
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
from hims_asr_tiny import FILES, louder  # noqa: E402

SR = 16000
STEP = SR // 2


def load_wav(p):
    with wave.open(str(p)) as w:
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768.0
        if w.getnchannels() > 1:
            x = x.reshape(-1, w.getnchannels()).mean(1)
        assert w.getframerate() == SR, p
    return x


def norm(s, lang):
    s = re.sub(r"[\s\.,!?;:\"'“”‘’()\[\]…·、。，！？-]+", "", s.lower())
    return s


def cer(hyp, ref):
    a, b = hyp, ref
    if not b:
        return 0.0 if not a else 1.0
    d = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        prev, d[0] = d[0], i
        for j in range(1, len(b) + 1):
            cur = d[j]
            d[j] = min(d[j] + 1, d[j - 1] + 1, prev + (a[i - 1] != b[j - 1]))
            prev = cur
    return d[len(b)] / len(b)


def words_text(ws):
    return "".join(("" if w.get("join") else " ") + w["text"] for w in ws).strip()


class Lib:
    def __init__(self, models: Path, lang):
        self.L = L = C.CDLL(os.environ["TINYASR_LIB"])
        vp, cp, sz, u32 = C.c_void_p, C.c_char_p, C.c_size_t, C.c_uint32
        L.tinyasr_load_file.restype = vp
        L.tinyasr_load_file.argtypes = [cp, cp, cp, sz]
        L.tinyasr_file_new.restype = vp
        L.tinyasr_file_new.argtypes = [vp, cp, u32, cp, sz]
        L.tinyasr_file_push.argtypes = [vp, C.POINTER(C.c_float), sz]
        L.tinyasr_file_finish.argtypes = L.tinyasr_file_free.argtypes = [vp]
        L.tinyasr_file_next.argtypes = [vp]
        L.tinyasr_file_next.restype = cp
        L.tinyasr_session_new.restype = vp
        L.tinyasr_session_new.argtypes = [vp, cp, vp, u32, C.c_int, cp, sz]
        L.tinyasr_session_push.restype = cp
        L.tinyasr_session_push.argtypes = [vp, C.POINTER(C.c_float), sz]
        L.tinyasr_session_finish.restype = cp
        L.tinyasr_session_finish.argtypes = [vp]
        L.tinyasr_session_free.argtypes = [vp]
        self.err = C.create_string_buffer(512)
        self.lang = lang.encode()
        self.m = L.tinyasr_load_file(str(models / f"{FILES.get(lang, lang)}.tzf").encode(), str(models / "silero_vad.onnx").encode(), self.err, 512)
        if not self.m:
            raise RuntimeError(self.err.value.decode())

    def file_decode(self, x, beam=0):
        x = np.ascontiguousarray(x, dtype=np.float32)
        f = self.L.tinyasr_file_new(self.m, self.lang, beam, self.err, 512)
        self.L.tinyasr_file_push(f, x.ctypes.data_as(C.POINTER(C.c_float)), len(x))
        self.L.tinyasr_file_finish(f)
        out = []
        while (r := self.L.tinyasr_file_next(f)) is not None:
            out += json.loads(r.decode("utf-8"))
        self.L.tinyasr_file_free(f)
        return words_text(out)


class Stream:
    """一段话一个会话：commit 追加、partial 整个换掉"""

    def __init__(self, lib: Lib, low_cpu, beam=0):
        self.lib = lib
        self.s = lib.L.tinyasr_session_new(lib.m, lib.lang, None, beam, low_cpu, lib.err, 512)
        if not self.s:
            raise RuntimeError(lib.err.value.decode())
        self.committed, self.partial = [], []

    def _events(self, r):
        for e in json.loads(r.decode("utf-8")) if r else []:
            t = e.get("type")
            if t == "commit":
                self.committed += e["words"]
                self.partial = []
            elif t == "partial":
                self.partial = e.get("open", []) + e.get("tail", [])
            elif t == "replace":
                self.committed, self.partial = e["words"], []

    def push(self, x):
        x = np.ascontiguousarray(x, dtype=np.float32)
        self._events(self.lib.L.tinyasr_session_push(self.s, x.ctypes.data_as(C.POINTER(C.c_float)), len(x)))
        return self.text()

    def text(self):
        return words_text(self.committed + self.partial)

    def close(self):
        self.lib.L.tinyasr_session_free(self.s)


def run_one(lib, x, mode):
    """返回 (处理器秒, 每拍最慢, 第一次出字秒, 说完时草稿)"""
    cpu, worst, first, text = 0.0, 0.0, None, ""
    st = None if mode == "redo" else Stream(lib, 1 if mode == "stream_low" else 0, 1 if mode == "stream_greedy" else 0)
    prev = 0
    for end in range(STEP, len(x) + STEP, STEP):
        end = min(end, len(x))
        t0 = time.process_time()
        if st is None:
            text = lib.file_decode(x[:end])
        else:
            text = st.push(x[prev:end])
        prev = end
        dt = time.process_time() - t0
        cpu += dt
        worst = max(worst, dt)
        if first is None and text.strip():
            first = end / SR
        if end == len(x):
            break
    if st is not None:
        st.close()
    return cpu, worst, first, text


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", required=True, type=Path)
    ap.add_argument("--data", required=True, type=Path)
    ap.add_argument("--lang", default="ko")
    ap.add_argument("--n", type=int, default=120)
    ap.add_argument("--seed", type=int, default=7)
    ap.add_argument("--corpus", help="只用这个语料（逗号分隔）")
    ap.add_argument("--concat", type=int, default=1, help="几句接成一段连续说话（中间 0.3 秒停顿），看长段时差多少")
    ap.add_argument("--out")
    a = ap.parse_args()
    rows = [json.loads(l) for l in open(a.data / "manifest.jsonl", encoding="utf-8")]
    if a.corpus:
        rows = [r for r in rows if r["corpus"] in a.corpus.split(",")]
    random.Random(a.seed).shuffle(rows)
    by = {}
    for r in rows:   # 各语料均匀取
        by.setdefault(r["corpus"], []).append(r)
    pick, i = [], 0
    while len(pick) < a.n and any(by.values()):
        k = list(by)[i % len(by)]
        if by[k]:
            pick.append(by[k].pop())
        i += 1
    lib = Lib(a.models, a.lang)
    modes = ["redo", "stream", "stream_greedy", "stream_low"]
    agg = {m: {"cpu": 0.0, "worst": [], "first": [], "cer": []} for m in modes}
    final_cer, audio_s, per = [], 0.0, []
    groups = [pick[i:i + a.concat] for i in range(0, len(pick), a.concat)]
    gap = np.zeros(int(0.3 * SR), dtype=np.float32)
    for grp in groups:
        x = np.concatenate([v for g in grp for v in (louder(load_wav(a.data / g["wav"])), gap)][:-1])
        r = {"id": "+".join(g["id"] for g in grp), "text": " ".join(g["text"] for g in grp)}
        audio_s += len(x) / SR
        ref = norm(r["text"], a.lang)
        fin = lib.file_decode(x)
        final_cer.append(cer(norm(fin, a.lang), ref))
        row = {"id": r["id"], "dur": round(len(x) / SR, 2), "final": fin}
        for m in modes:
            c, w, f, t = run_one(lib, x, m)
            g = agg[m]
            g["cpu"] += c
            g["worst"].append(w)
            g["first"].append(f if f is not None else len(x) / SR)
            g["cer"].append(cer(norm(t, a.lang), ref))
            row[m] = {"cpu": round(c, 3), "worst": round(w, 3), "first": f, "text": t}
        per.append(row)
    med = lambda v: float(np.median(v)) if v else 0.0
    summary = {"lang": a.lang, "n": len(pick), "concat": a.concat, "audio_s": round(audio_s, 1),
               "final_cer": round(float(np.mean(final_cer)), 4), "modes": {}}
    for m in modes:
        g = agg[m]
        summary["modes"][m] = {
            "cpu_s": round(g["cpu"], 2),
            "cpu_per_audio_s": round(g["cpu"] / audio_s, 4),
            "worst_tick_p90": round(float(np.percentile(g["worst"], 90)), 3),
            "first_text_med_s": round(med(g["first"]), 2),
            "draft_cer": round(float(np.mean(g["cer"])), 4),
        }
    print(json.dumps(summary, ensure_ascii=False, indent=1))
    if a.out:
        Path(a.out).write_text(json.dumps({"summary": summary, "rows": per}, ensure_ascii=False, indent=1), encoding="utf-8")


if __name__ == "__main__":
    main()
