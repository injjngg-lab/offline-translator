"""把 onnx-asr 版 GigaAM 模型改成 sherpa-onnx 能直接读的格式（D-001R 俄语）。

ctc：istupakov/gigaam-v4-onnx 的 v4_ctc.int8.onnx（快速档）。
rnnt：istupakov 的 GigaAM 多语 v2 RNN-T（高质量档）。编码器多一个 language_vector 输入（32 维独热，ru=第 1 格），
这里换成常量；解码器补一个原样传出的 unused_x_len，输出 dec 从 [B,1,320] 转成 sherpa 要的 [B,320,1]（同 GigaAM v3 的 sherpa 包）。

原模型有两个输出（e2e_log_probs 带标点 146 词元、raw_log_probs 不带标点 61 词元），sherpa 的 nemo_ctc 只认一个 log_probs。
这里只留带标点那路、改名 log_probs，补上 sherpa 认 GigaAM 用的元数据（is_giga_am=1 → 64 维梅尔特征），词表用 v4_ctc_e2e_vocab.txt。
用法：python3 gigaam4_to_sherpa.py ctc <v4 目录> <输出目录>
      python3 gigaam4_to_sherpa.py rnnt <多语 v2 目录> <输出目录> [语言，默认 ru]
"""
import copy
import shutil
import sys
from pathlib import Path

import json

import numpy as np
import onnx
from onnx import helper, numpy_helper, TensorProto


def ctc(src_dir, out_dir):
    src, out = Path(src_dir), Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    m = onnx.load(str(src / "v4_ctc.int8.onnx"))
    g = m.graph
    keep = copy.deepcopy(next(o for o in g.output if o.name == "e2e_log_probs"))
    keep.name = "log_probs"
    del g.output[:]
    g.output.append(keep)
    for n in g.node:
        for i, o in enumerate(n.output):
            if o == "e2e_log_probs":
                n.output[i] = "log_probs"
    meta = {"is_giga_am": "1", "comment": "GigaAM v4 e2e CTC", "language": "Russian", "version": "1",
            "model_type": "EncDecCTCModel", "subsampling_factor": "4", "normalize_type": "", "vocab_size": "146",
            "license": "MIT"}
    del m.metadata_props[:]
    for k, v in meta.items():
        p = m.metadata_props.add()
        p.key, p.value = k, v
    onnx.save(m, str(out / "model.int8.onnx"))
    shutil.copy(src / "v4_ctc_e2e_vocab.txt", out / "tokens.txt")


def _meta(m, meta):
    del m.metadata_props[:]
    for k, v in meta.items():
        p = m.metadata_props.add()
        p.key, p.value = k, str(v)


def rnnt(src_dir, out_dir, lang="ru"):
    src, out = Path(src_dir), Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    cfg = json.loads((src / "config.json").read_text())
    pre = "multilingual_v2_rnnt"
    vocab = (src / f"{pre}_e2e_vocab.txt").read_text().splitlines()
    # 编码器：language_vector 换成常量独热
    enc = onnx.load(str(src / f"{pre}_encoder.int8.onnx"))
    g = enc.graph
    vec = np.zeros((1, 32), np.float32)
    vec[0, cfg["language_slots"][lang]] = 1.0
    keep = [i for i in g.input if i.name != "language_vector"]
    del g.input[:]
    g.input.extend(keep)
    # 原来按 batch 维取 language_vector；常量写成 [1,32]，图里只在批大小 1 时用
    g.initializer.append(numpy_helper.from_array(vec, "language_vector"))
    _meta(enc, {"is_giga_am": "1", "language": lang, "version": "4", "model_type": "EncDecRNNTBPEModel",
                "subsampling_factor": cfg.get("subsampling_factor", 4), "normalize_type": "", "comment": "GigaAM multilingual v2",
                "pred_hidden": cfg["decoder_hidden_size"], "pred_rnn_layers": cfg["decoder_layers"], "vocab_size": len(vocab) - 1,
                "license": "MIT"})
    onnx.save(enc, str(out / "encoder.int8.onnx"), save_as_external_data=False)
    # 解码器：补 unused_x_len，dec 转置
    dec = onnx.load(str(src / f"{pre}_e2e_decoder.int8.onnx"))
    g = dec.graph
    for n in g.node:
        for i, o in enumerate(n.output):
            if o == "dec":
                n.output[i] = "dec_bt"
    g.node.append(helper.make_node("Transpose", ["dec_bt"], ["dec"], perm=[0, 2, 1]))
    g.node.append(helper.make_node("Identity", ["unused_x_len.1"], ["unused_x_len"]))
    g.input.insert(1, helper.make_tensor_value_info("unused_x_len.1", TensorProto.INT32, ["batch"]))
    # sherpa 传 int32 的 x，原图要 int64：入口改名后补一个 Cast
    for i in g.input:
        if i.name == "x":
            i.name = "x_i32"
            i.type.tensor_type.elem_type = TensorProto.INT32
    g.node.insert(0, helper.make_node("Cast", ["x_i32"], ["x"], to=TensorProto.INT64))
    outs = {o.name: o for o in g.output}
    del g.output[:]
    g.output.extend([helper.make_tensor_value_info("dec", TensorProto.FLOAT, ["batch", cfg["decoder_hidden_size"], 1]),
                     helper.make_tensor_value_info("unused_x_len", TensorProto.INT32, ["batch"]), outs["h"], outs["c"]])
    onnx.save(dec, str(out / "decoder.onnx"))
    shutil.copy(src / f"{pre}_e2e_joint.int8.onnx", out / "joiner.onnx")
    (out / "tokens.txt").write_text("\n".join(vocab) + "\n")


if __name__ == "__main__":
    {"ctc": ctc, "rnnt": rnnt}[sys.argv[1]](*sys.argv[2:])
