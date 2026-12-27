#!/usr/bin/env python3
"""把小米 Zipformer 官方的未压缩 CTC 模型（ctc.onnx）做成 App 用的包（D-035L）：
1. int8 压缩按通道来（官方 ctc.int8.onnx 是整层一个尺度）：大小、速度一样，嘈杂少错约 0.8 个字 / 100 字；
2. 输出层后给“不出字”减 blank_bias（默认 1.0）：CTC 吵的时候爱整段漏字，减 1 后漏字少、总错误率降；减 2 以上开始凭空多字。
用法：python3 tests/speech_e2e/ctc_pack.py ctc.onnx 输出目录 [--blank-bias 1.0]   （tokens.txt 先放进输出目录，词数按它算）"""
import argparse
from pathlib import Path


def pack(src, dst, blank_bias=1.0, blank_id=0):
    import numpy as np
    import onnx
    from onnx import helper, numpy_helper
    from onnxruntime.quantization import QuantType, quantize_dynamic
    dst = Path(dst)
    dst.mkdir(parents=True, exist_ok=True)
    out = dst / "ctc.int8.onnx"
    quantize_dynamic(str(src), str(out), weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul"], per_channel=True)
    if blank_bias:
        m = onnx.load(str(out))
        g = m.graph
        name = g.output[0].name
        vocab = sum(1 for ln in open(dst / "tokens.txt", encoding="utf-8") if ln.strip())
        for n in g.node:
            n.output[:] = [name + "_raw" if x == name else x for x in n.output]
            n.input[:] = [name + "_raw" if x == name else x for x in n.input]
        v = np.zeros((1, 1, vocab), np.float32)
        v[0, 0, blank_id] = -blank_bias
        g.initializer.append(numpy_helper.from_array(v, "blank_bias"))
        g.node.append(helper.make_node("Add", [name + "_raw", "blank_bias"], [name]))
        onnx.save(m, str(out))
    print(f"  已打包 {out}：{out.stat().st_size / 1e6:.0f} MB，按通道压缩，“不出字”减 {blank_bias}", flush=True)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("src")
    ap.add_argument("dst")
    ap.add_argument("--blank-bias", type=float, default=1.0)
    a = ap.parse_args()
    pack(a.src, a.dst, a.blank_bias)
