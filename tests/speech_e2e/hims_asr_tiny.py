"""TinyASR（github.com/dkaraush/tinyasr，Rust 库，不走 onnxruntime）的 Python 包装，给 hims_asr.py 的候选实测用。

准备：克隆源码，把 Cargo.toml 的 crate-type 改成 cdylib，cargo build --release --features c-api，
环境变量 TINYASR_LIB 指向 libtinyasr.so；模型目录里放解压后的 <语言>.tzf 和 silero_vad.onnx（仓库 models/ 里有）。
整段识别走它的“录音文件”接口（带完整上下文，束宽默认 4）。"""
import ctypes as C
import json
import os
from pathlib import Path

import numpy as np

FILES = {"th": "th-lo", "lo": "th-lo"}


LOUD_PEAK, LOUD_MAX = 0.5, 8.0


def louder(x):
    """App: TinyText.louder——太小声的段补到峰值 0.5 再识别（自带的说话检测对音量敏感，小声时会整句不出字），够响的不动"""
    peak = float(np.abs(x).max()) if len(x) else 0.0
    return x if peak <= 1e-4 or peak >= LOUD_PEAK else np.asarray(x, dtype=np.float32) * np.float32(min(LOUD_MAX, LOUD_PEAK / peak))


class Tiny:
    def __init__(self, d: Path, lang, threads=1):
        self.L = L = C.CDLL(os.environ["TINYASR_LIB"])
        L.tinyasr_load_file.restype = L.tinyasr_file_new.restype = C.c_void_p
        L.tinyasr_load_file.argtypes = [C.c_char_p, C.c_char_p, C.c_char_p, C.c_size_t]
        L.tinyasr_file_new.argtypes = [C.c_void_p, C.c_char_p, C.c_uint32, C.c_char_p, C.c_size_t]
        L.tinyasr_file_push.argtypes = [C.c_void_p, C.POINTER(C.c_float), C.c_size_t]
        L.tinyasr_file_finish.argtypes = L.tinyasr_file_free.argtypes = [C.c_void_p]
        L.tinyasr_file_next.argtypes = [C.c_void_p]
        L.tinyasr_file_next.restype = C.c_char_p
        L.tinyasr_set_threads.argtypes = [C.c_void_p, C.c_uint32]
        self.err = C.create_string_buffer(512)
        self.lang = lang.encode()
        self.m = L.tinyasr_load_file(str(d / f"{FILES.get(lang, lang)}.tzf").encode(), str(d / "silero_vad.onnx").encode(), self.err, 512)
        if not self.m:
            raise RuntimeError(self.err.value.decode())
        if threads > 1:
            L.tinyasr_set_threads(self.m, threads)

    def decode(self, wav):
        x = np.ascontiguousarray(louder(wav), dtype=np.float32)
        f = self.L.tinyasr_file_new(self.m, self.lang, 0, self.err, 512)
        if not f:
            raise RuntimeError(self.err.value.decode())
        self.L.tinyasr_file_push(f, x.ctypes.data_as(C.POINTER(C.c_float)), len(x))
        self.L.tinyasr_file_finish(f)
        out = []
        while (r := self.L.tinyasr_file_next(f)) is not None:
            out += [("" if p.get("join") else " ") + p["text"] for p in json.loads(r.decode("utf-8"))]   # join = 和前一片连着写
        self.L.tinyasr_file_free(f)
        return "".join(out).strip()
