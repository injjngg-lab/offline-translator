"""chanpaai 老挝语识别（xaphdev/chanpaai-lao-asr-noi-v2）在候选实测里的包装。

模型不是 sherpa-onnx 格式：作者给的是 onnxruntime + numpy 的推理代码（features.py 80 维对数梅尔 + 句内均值方差归一，
tiny_asr.int8.onnx 的 CTC 输出，vocab.json 字表，lm_char.npz 字符级拼写模型束搜索）。
实测时直接调作者的 Transcriber（CI 里下载的文件，只在 CI 跑）；第一次加载时把作者的源码打到日志里，接进 App 时照着移植成 Kotlin。
lm=False 时：作者的接口如果能关拼写模型就用作者的，否则用这里的贪心解码（同样的特征和字表）。
"""
import inspect
import json
import os
import sys
import tempfile
from pathlib import Path

import numpy as np

_DUMPED = set()


def _dump_sources(d: Path):
    if str(d) in _DUMPED:
        return
    _DUMPED.add(str(d))
    for name in ("features.py", "lao_asr.py", "chartok.py", "lm.py", "model.py", "export_onnx.py"):
        p = d / name
        if p.exists():
            print(f"\n======== chanpaai 源码 {name} ========\n{p.read_text('utf-8', 'replace')}\n======== 完 ========", flush=True)
    v = d / "vocab.json"
    if v.exists():
        print("vocab.json 前 400 字：", v.read_text("utf-8")[:400], flush=True)


class Chanpaai:
    def __init__(self, d: Path, lm=True, threads=4):
        d = Path(d)
        _dump_sources(d)
        sys.path.insert(0, str(d))
        old = os.getcwd()
        os.chdir(d)   # 作者代码在模块旁边或当前目录找模型文件
        try:
            import lao_asr  # noqa
            import features  # noqa
        finally:
            os.chdir(old)
        self.features = features
        self.lm = lm
        kw = {}
        params = inspect.signature(lao_asr.Transcriber).parameters
        for n in params:
            if n in ("use_lm", "lm"):
                kw[n] = lm
            elif n == "no_lm":
                kw[n] = not lm
            elif n in ("threads", "num_threads", "n_threads"):
                kw[n] = threads
        print(f"chanpaai Transcriber 参数 {list(params)} → {kw}", flush=True)
        os.chdir(d)
        try:
            self.t = lao_asr.Transcriber(**kw)
        finally:
            os.chdir(old)
        self.own_greedy = (not lm) and not any(k in kw for k in ("use_lm", "lm", "no_lm"))
        self.tparams = list(inspect.signature(self.t.transcribe).parameters)
        print(f"chanpaai transcribe 参数 {self.tparams}；自带贪心={self.own_greedy}", flush=True)
        if self.own_greedy:
            import onnxruntime as ort
            so = ort.SessionOptions()
            so.intra_op_num_threads = threads
            self.sess = ort.InferenceSession(str(d / "tiny_asr.int8.onnx"), so, providers=["CPUExecutionProvider"])
            voc = json.loads((d / "vocab.json").read_text("utf-8"))
            if isinstance(voc, dict):
                inv = {}
                for k, v in voc.items():
                    if isinstance(v, int):
                        inv[v] = k
                    elif str(k).isdigit():
                        inv[int(k)] = v
                self.id2tok = inv
            else:
                self.id2tok = dict(enumerate(voc))
            print("chanpaai 输入", [(i.name, i.shape) for i in self.sess.get_inputs()], "输出",
                  [(o.name, o.shape) for o in self.sess.get_outputs()], flush=True)

    def _greedy(self, wav):
        f = self.features.feats(wav.astype(np.float32))
        ins = self.sess.get_inputs()
        x = f[None].astype(np.float32)
        if len(ins[0].shape) == 3 and ins[0].shape[1] == 80:
            x = np.transpose(x, (0, 2, 1))
        feed = {ins[0].name: x}
        for extra in ins[1:]:
            feed[extra.name] = np.array([f.shape[0]], dtype=np.int64)
        logits = self.sess.run(None, feed)[0][0]
        ids = logits.argmax(-1)
        blank = 0
        for k, v in self.id2tok.items():
            if v in ("<blank>", "<b>", "_", "<pad>", "<eps>"):
                blank = k
                break
        out, prev = [], -1
        for i in ids:
            i = int(i)
            if i != blank and i != prev:
                out.append(self.id2tok.get(i, ""))
            prev = i
        text = "".join(out).replace("▁", " ").replace("|", " ")
        pp = getattr(self.features, "postproc", None)
        return pp(text) if pp else text

    def decode(self, wav):
        if self.own_greedy:
            return self._greedy(wav)
        first = self.tparams[0] if self.tparams else ""
        if first in ("wav", "audio", "samples", "x", "waveform", "signal"):
            try:
                if len(self.tparams) > 1 and self.tparams[1] in ("sr", "sample_rate", "rate"):
                    return self.t.transcribe(wav, 16000)
                return self.t.transcribe(wav)
            except TypeError:
                pass
        import soundfile as sf
        with tempfile.NamedTemporaryFile(suffix=".wav") as tf:
            sf.write(tf.name, wav, 16000)
            return self.t.transcribe_file(tf.name)
