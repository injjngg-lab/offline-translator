"""OpenThai2.1 ASR Edge（iapp/OpenThai2.1-ASR-Edge-20261205）作者 onnx/ 目录的 onnxruntime 包装。

作者给的不是 sherpa-onnx 格式：onnx/ 下有 encoder.onnx + decoder_joint.onnx（TDT 头）、ctc.onnx（CTC 头）、
frontend.npz（梅尔前端参数）、tokenizer.model、meta.json 和不依赖 PyTorch 的推理脚本 edge_onnx.py。
这里直接调用作者的 edge_onnx.py（模型卡写法：EdgeASR(路径, head="tdt"|"ctc", threads=N).transcribe(16k float32)）；
类名/参数对不上时按“有 transcribe 方法的类”去找。第一次加载把作者源码打到日志里备查（以后照它移植进 App，
或者走 hims_asr_nemo_export.py 的 NeMo → sherpa 导出，那条路 App 现成能用）。
"""
import importlib.util
import inspect
import sys
from pathlib import Path

import numpy as np

_DUMPED = set()


def _load_module(d: Path):
    p = d / "edge_onnx.py"
    if str(d) not in _DUMPED:
        _DUMPED.add(str(d))
        print(f"\n======== OpenThai edge_onnx.py ========\n{p.read_text('utf-8', 'replace')}\n======== 完 ========", flush=True)
        for m in ("meta.json",):
            if (d / m).exists():
                print(f"{m}：{(d / m).read_text('utf-8', 'replace')[:1000]}", flush=True)
    sys.path.insert(0, str(d))
    spec = importlib.util.spec_from_file_location(f"edge_onnx_{abs(hash(str(d)))}", str(p))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def _pick_class(mod):
    if hasattr(mod, "EdgeASR"):
        return mod.EdgeASR
    for _, obj in inspect.getmembers(mod, inspect.isclass):
        if obj.__module__ == mod.__name__ and hasattr(obj, "transcribe"):
            return obj
    raise AttributeError("edge_onnx.py 里找不到带 transcribe 的识别类")


class EdgeOrt:
    def __init__(self, d: Path, head="tdt", threads=4):
        d = Path(d).resolve()
        cls = _pick_class(_load_module(d))
        params = inspect.signature(cls.__init__).parameters
        kw = {}
        if "head" in params:
            kw["head"] = head
        for t in ("threads", "num_threads", "n_threads"):
            if t in params:
                kw[t] = threads
                break
        self.r = cls(str(d), **kw)
        print(f"  OpenThai 包装：{cls.__name__}({d.name}, {kw})", flush=True)

    def decode(self, wav):
        if len(wav) < 1600:
            return ""
        out = self.r.transcribe(np.asarray(wav, dtype=np.float32))
        if isinstance(out, (list, tuple)):
            out = out[0] if out else ""
        if isinstance(out, dict):
            out = out.get("text", "")
        return getattr(out, "text", out) or ""
