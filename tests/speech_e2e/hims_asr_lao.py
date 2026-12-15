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


# ---------------------------------------------------------------- 转成 sherpa-onnx 能直接读的格式（App 现有识别引擎）
def frontend_model():
    """作者的前端（反射补边 → 25 ms 汉宁窗 10 ms 步功率谱 → 80 维 HTK 梅尔 → log(+1e-6) → 整句按维度均值方差归一）写成 ONNX 图：
    输入 x (1, 采样点) → 输出 feats (1, T, 80)、lens (1,)。短时傅里叶用卷积（核 = 加窗的 cos/sin 基）实现，不依赖 STFT 算子。"""
    import onnx
    from onnx import TensorProto as TP, helper as H, numpy_helper as nh
    k = np.arange(N_FFT // 2 + 1)[:, None]
    n = np.arange(N_FFT)[None, :]
    ang = 2 * np.pi * k * n / N_FFT
    basis = np.concatenate([np.cos(ang), -np.sin(ang)], 0) * _WIN[None, :]          # (402, 400)
    W = basis[:, None, :].astype(np.float32)                                           # Conv 核 (402, 1, 400)
    nb = N_FFT // 2 + 1
    inits = [nh.from_array(W, "stft_w"), nh.from_array(_FB, "mel_fb"),
             nh.from_array(np.array([0, 0, N_FFT // 2, 0, 0, N_FFT // 2], np.int64), "pads"),
             nh.from_array(np.array([1], np.int64), "ax1"), nh.from_array(np.array([0], np.int64), "i0"),
             nh.from_array(np.array([nb], np.int64), "inb"), nh.from_array(np.array([2 * nb], np.int64), "i2nb"),
             nh.from_array(np.array(1e-6, np.float32), "eps"), nh.from_array(np.array(1e-5, np.float32), "eps2"),
             nh.from_array(np.array(1.0, np.float32), "one"), nh.from_array(np.array([2], np.int64), "ax2"),
             nh.from_array(np.array([0, 0, 0, 0, 0, 0], np.int64), "padf0"),
             nh.from_array(np.array(64, np.int64), "minT")]
    nodes = [
        H.make_node("Unsqueeze", ["x", "ax1"], ["x3"]),                                   # (1,1,S)
        H.make_node("Pad", ["x3", "pads"], ["xp"], mode="reflect"),
        H.make_node("Conv", ["xp", "stft_w"], ["spec"], strides=[HOP]),                   # (1,402,T)
        H.make_node("Slice", ["spec", "i0", "inb", "ax1"], ["re"]),
        H.make_node("Slice", ["spec", "inb", "i2nb", "ax1"], ["im"]),
        H.make_node("Mul", ["re", "re"], ["re2"]), H.make_node("Mul", ["im", "im"], ["im2"]),
        H.make_node("Add", ["re2", "im2"], ["pw"]),                                       # (1,201,T)
        H.make_node("Transpose", ["pw"], ["pwT"], perm=[0, 2, 1]),                        # (1,T,201)
        H.make_node("MatMul", ["pwT", "mel_fb"], ["mel"]),
        H.make_node("Add", ["mel", "eps"], ["mel_e"]), H.make_node("Log", ["mel_e"], ["lm"]),
        H.make_node("ReduceSum", ["lm", "ax1"], ["lsum"], keepdims=1),     # 均值 = 和 / T（ReduceMean 的 axes 写法随算子版本变，避开）
        H.make_node("Shape", ["lm"], ["shp"]), H.make_node("Gather", ["shp", "ax1"], ["T1"], axis=0),   # (1,) = T
        H.make_node("Cast", ["T1"], ["Tf"], to=TP.FLOAT),
        H.make_node("Div", ["lsum", "Tf"], ["mu"]),
        H.make_node("Sub", ["lm", "mu"], ["c"]),
        H.make_node("Mul", ["c", "c"], ["c2"]),
        H.make_node("ReduceSum", ["c2", "ax1"], ["ss"], keepdims=1),
        H.make_node("Sub", ["Tf", "one"], ["Tm1"]),
        H.make_node("Div", ["ss", "Tm1"], ["var"]), H.make_node("Sqrt", ["var"], ["sd"]),
        H.make_node("Add", ["sd", "eps2"], ["sde"]), H.make_node("Div", ["c", "sde"], ["fn"]),
        # 不足 64 帧在后面补 0（导出的识别图至少要 64 帧）
        H.make_node("Squeeze", ["T1"], ["Ts"]),
        H.make_node("Sub", ["minT", "Ts"], ["need"]), H.make_node("Max", ["need", "i0s"], ["padn"]),
        H.make_node("Unsqueeze", ["padn", "i0"], ["padn1"]),
        H.make_node("Concat", ["i0", "i0", "i0", "i0", "padn1", "i0"], ["padv"], axis=0),
        H.make_node("Pad", ["fn", "padv"], ["feats"]),
        H.make_node("Identity", ["T1"], ["lens"]),
    ]
    inits.append(nh.from_array(np.array(0, np.int64), "i0s"))
    g = H.make_graph(nodes, "chanpaai_frontend", [H.make_tensor_value_info("x", TP.FLOAT, [1, "S"])],
                     [H.make_tensor_value_info("feats", TP.FLOAT, [1, "T", N_MELS]), H.make_tensor_value_info("lens", TP.INT64, [1])],
                     inits)
    m = H.make_model(g, opset_imports=[H.make_opsetid("", 17)])
    m.ir_version = 8
    return m


def to_sherpa(src: Path, out: Path):
    """chanpaai（tiny_asr.int8.onnx + vocab.json）→ sherpa-onnx omnilingual-asr 格式（输入原始采样 x、输出 logits、空白 = 0）。
    前端拼在图前面；1–3 号特殊符号（<s></s><unk>）压成极小分数，贪心时不会出来。App 里用 from_omnilingual_asr_ctc 直接加载。"""
    import onnx
    from onnx import compose, helper as H, numpy_helper as nh
    src, out = Path(src), Path(out)
    out.mkdir(parents=True, exist_ok=True)
    fe = frontend_model()
    am = onnx.load(str(src / "tiny_asr.int8.onnx"))
    ins = [i.name for i in am.graph.input]
    outs = [o.name for o in am.graph.output]
    assert ins[:2] == ["feats", "lens"] and outs[0] == "logp", (ins, outs)
    ops = {o.domain: o.version for o in am.opset_import}
    fe.opset_import[0].version = max(17, ops.get("", 17))
    for o in am.opset_import:
        if o.domain not in ("", "ai.onnx"):
            fe.opset_import.append(o)
    fe.ir_version = am.ir_version
    m = compose.merge_models(fe, am, io_map=[("feats", "feats"), ("lens", "lens")], prefix1="fe_", prefix2="")
    itos = json.loads((src / "vocab.json").read_text("utf-8"))
    V = len(itos)
    bias = np.zeros(V, np.float32)
    bias[1:4] = -1e4
    g = m.graph
    lp = [o for o in g.output if o.name == "logp"][0]
    g.initializer.append(nh.from_array(bias, "special_bias"))
    g.node.append(H.make_node("Add", ["logp", "special_bias"], ["logits"]))
    while len(g.output):
        g.output.pop()
    g.output.append(H.make_tensor_value_info("logits", lp.type.tensor_type.elem_type, [1, "T", V]))
    old = g.input[0].name   # merge_models 给前端的输入加了前缀 fe_，改回 x（sherpa omnilingual 按位置取输入，名字只为可读）
    g.input[0].name = "x"
    for nd in g.node:
        for i, v in enumerate(nd.input):
            if v == old:
                nd.input[i] = "x"
    for k, v in {"vocab_size": V, "model_type": "omnilingual-asr", "version": "1", "sample_rate": 16000,
                 "model_author": "xaphdev/chanpaai-lao-asr-noi-v2", "comment": "chanpaai + 内置前端（D-006L）"}.items():
        e = m.metadata_props.add()
        e.key, e.value = k, str(v)
    onnx.checker.check_model(m)
    onnx.save(m, str(out / "model.int8.onnx"))
    with open(out / "tokens.txt", "w", encoding="utf-8") as fo:
        for i, t in enumerate(itos):
            t = "<blk>" if i == 0 else ("▁" if t == "|" else (t if t.strip() else f"<sp{i}>"))
            fo.write(f"{t} {i}\n")
    return out
