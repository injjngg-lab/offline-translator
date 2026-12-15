"""chanpaai 老挝语识别（xaphdev/chanpaai-lao-asr-noi-v2）在候选实测里的包装。

模型不是 sherpa-onnx 格式：作者给的是 onnxruntime + numpy 的推理代码（features.py 80 维对数梅尔 + 句内均值方差归一，
tiny_asr.int8.onnx 的 CTC 输出，vocab.json 字表，lm_char.npz 字符级拼写模型束搜索）。
特征和贪心解码按作者源码自己实现（接进 App 时照这个移植）；拼写模型束搜索用作者的 lm.py / chartok.py（CI 里下载的文件）。
第一次加载时把作者的源码打到日志里备查。
"""
import json
import sys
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


SR, N_FFT, HOP, N_MELS = 16000, 400, 160, 80


def _mel_fb():
    """80 维 HTK 梅尔滤波器（同作者 features.py）"""
    f = np.linspace(0, SR // 2, N_FFT // 2 + 1)
    hz2m = lambda h: 2595.0 * np.log10(1.0 + h / 700.0)  # noqa: E731
    m2hz = lambda m: 700.0 * (10.0 ** (m / 2595.0) - 1.0)  # noqa: E731
    pts = m2hz(np.linspace(hz2m(0.0), hz2m(SR / 2), N_MELS + 2))
    diff = np.diff(pts)
    slopes = pts[None, :] - f[:, None]
    down = -slopes[:, :-2] / diff[:-1]
    up = slopes[:, 2:] / diff[1:]
    return np.maximum(0.0, np.minimum(down, up)).astype(np.float32)


_FB = _mel_fb()
_WIN = np.hanning(N_FFT + 1)[:-1].astype(np.float32)   # 周期 Hann


def feats(wav):
    """16k 单声道 → (T, 80)：反射补边、25 ms 窗 10 ms 步、功率谱、log(梅尔+1e-6)、整句按维度均值方差归一（同作者 features.py）"""
    x = np.pad(np.asarray(wav, np.float32), (N_FFT // 2, N_FFT // 2), mode="reflect")
    n = 1 + (len(x) - N_FFT) // HOP
    idx = np.arange(N_FFT)[None, :] + HOP * np.arange(n)[:, None]
    p = np.abs(np.fft.rfft(x[idx] * _WIN, axis=1)) ** 2
    m = np.log(p.astype(np.float32) @ _FB + 1e-6)
    return ((m - m.mean(0)) / (m.std(0, ddof=1) + 1e-5)).astype(np.float32)


def postproc(text):
    """作者的输出规范：ໍາ→ຳ、ຫນ→ໜ、ຫມ→ໝ、ຫລ→ຫຼ"""
    return text.replace("ໍາ", "ຳ").replace("ຫນ", "ໜ").replace("ຫມ", "ໝ").replace("ຫລ", "ຫຼ")


class Chanpaai:
    """自己实现特征和贪心解码（以后照这个移植进 App）；lm=True 时用作者的字符拼写模型束搜索（lm.py / chartok.py）"""

    def __init__(self, d: Path, lm=True, threads=4):
        import onnxruntime as ort
        d = Path(d).resolve()
        _dump_sources(d)
        so = ort.SessionOptions()
        so.intra_op_num_threads = threads
        self.sess = ort.InferenceSession(str(d / "tiny_asr.int8.onnx"), so, providers=["CPUExecutionProvider"])
        self.itos = json.loads((d / "vocab.json").read_text("utf-8"))
        self.space = self.itos.index("|")
        self.lm = self.tok = None
        if lm:
            sys.path.insert(0, str(d))
            import chartok  # noqa
            import lm as lmmod  # noqa
            self.tok = chartok.get_tokenizer(str(d / "vocab.json"))
            self.lm = lmmod.CharLM(str(d / "lm_char.npz"))
            self.beam_search = lmmod.beam_search

    def logp(self, wav):
        f = feats(wav)[None]
        T = f.shape[1]
        f = np.pad(f, ((0, 0), (0, max(0, 64 - T)), (0, 0)))   # 导出的图至少要 64 帧
        lp, ol = self.sess.run(["logp", "olens"], {"feats": f, "lens": np.array([T], dtype=np.int64)})
        return lp[0][:int(ol[0])]

    def greedy(self, lp):
        ids = lp.argmax(-1)
        out = [int(x) for i, x in enumerate(ids) if x != 0 and (i == 0 or x != ids[i - 1])]
        return "".join(" " if i == self.space else self.itos[i] for i in out if i > 3).strip()

    def decode(self, wav):
        if len(wav) < 1600:
            return ""
        lp = self.logp(wav)
        t = self.beam_search(lp, self.tok, self.lm, 0.6, 2.0, 16) if self.lm is not None else self.greedy(lp)
        return postproc(t)
