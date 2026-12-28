"""Paxa PoopeyASR-50M（泰语/英语，50.5M，CC BY-SA 4.0）的 onnxruntime 包装：直接用模型仓库 onnx/ 目录里作者自带的
onnx_transcribe.py（只依赖 numpy + onnxruntime），整段识别（不走流式）。模型仓库要登录同意才能下，云端用 HF_TOKEN 取。"""
import importlib.util
from pathlib import Path

import numpy as np


class Poopey:
    def __init__(self, d: Path, int8=True, threads=4, stream=False):
        py = next(Path(d).rglob("onnx_transcribe.py"))
        spec = importlib.util.spec_from_file_location("poopey_onnx_transcribe", str(py))
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        self.stream = stream
        self.r = mod.Recognizer(str(py.parent), int8=int8, threads=threads)

    def decode(self, wav):
        wav = np.asarray(wav, dtype=np.float32)
        if len(wav) < 1600:
            return ""
        return (self.r.transcribe(wav, stream=self.stream).get("text") or "").strip()
