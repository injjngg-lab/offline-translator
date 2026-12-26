"""把 onnx-asr 版 GigaAM v4 CTC（istupakov/gigaam-v4-onnx 的 v4_ctc.int8.onnx）改成 sherpa-onnx 能直接读的格式（D-001R）。

原模型有两个输出（e2e_log_probs 带标点 146 词元、raw_log_probs 不带标点 61 词元），sherpa 的 nemo_ctc 只认一个 log_probs。
这里只留带标点那路、改名 log_probs，补上 sherpa 认 GigaAM 用的元数据（is_giga_am=1 → 64 维梅尔特征），词表用 v4_ctc_e2e_vocab.txt。
用法：python3 gigaam4_to_sherpa.py <v4 目录> <输出目录>
"""
import copy
import shutil
import sys
from pathlib import Path

import onnx


def main(src_dir, out_dir):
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


if __name__ == "__main__":
    main(*sys.argv[1:3])
