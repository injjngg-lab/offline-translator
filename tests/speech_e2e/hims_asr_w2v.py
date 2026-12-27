"""把 Hugging Face 上 Wav2Vec2ForCTC 格式的 Omnilingual CTC 微调模型转成 sherpa-onnx 的 omnilingual-asr 格式（int8）。

照 sherpa-onnx 官方 scripts/omnilingual-asr/export-onnx.py：输入 x（N, 采样点，已做句内均值方差归一，sherpa 内部会做），
输出 logits（N, 帧, 词表）；元数据 model_type=omnilingual-asr、vocab_size；tokens.txt 每行“字 编号”。
CTC 空白必须是 0 号（sherpa 按 0 号当空白）：HF 的空白是 pad_token_id，不是 0 时把输出列重排、tokens.txt 跟着重排。
只在 CI 跑（要访问 huggingface.co，要 torch/transformers/onnx/onnxruntime）。
用法：python3 hims_asr_w2v.py <HF repo> <输出目录>
"""
import json
import sys
from pathlib import Path


def convert(repo, out: Path, ops=("MatMul",)):
    import onnx
    import torch
    from huggingface_hub import hf_hub_download
    from onnxruntime.quantization import QuantType, quantize_dynamic
    from transformers import Wav2Vec2ForCTC

    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    for f in ("preprocessor_config.json", "tokenizer_config.json", "special_tokens_map.json", "added_tokens.json", "LICENSE"):
        try:
            p = hf_hub_download(repo, f)
            print(f"--- {f} ---\n{Path(p).read_text('utf-8', 'replace')[:1500]}", flush=True)
        except Exception as e:  # noqa
            print(f"  没有 {f}：{e}", flush=True)
    vocab = json.loads(Path(hf_hub_download(repo, "vocab.json")).read_text("utf-8"))
    try:
        vocab.update(json.loads(Path(hf_hub_download(repo, "added_tokens.json")).read_text("utf-8")))
    except Exception:  # noqa
        pass
    m = Wav2Vec2ForCTC.from_pretrained(repo, torch_dtype=torch.float32)
    m.eval()
    V = m.config.vocab_size
    blank = m.config.pad_token_id if m.config.pad_token_id is not None else 0
    id2tok = {int(v): k for k, v in vocab.items() if isinstance(v, int)}
    print(f"词表 {V}（vocab.json {len(id2tok)} 个）；空白 = {blank} '{id2tok.get(blank)}'；示例 {[id2tok.get(i) for i in range(12)]}", flush=True)
    perm = list(range(V))
    if blank != 0:
        perm[0], perm[blank] = blank, 0
    has_bar, has_sp = "|" in vocab, "▁" in vocab

    class W(torch.nn.Module):
        def __init__(self, m, perm):
            super().__init__()
            self.m = m
            self.register_buffer("perm", torch.tensor(perm, dtype=torch.long))

        def forward(self, x):
            return self.m(x).logits.index_select(-1, self.perm)

    w = W(m, perm)
    fp = out / "model.onnx"
    torch.onnx.export(w, torch.rand(1, 16000 * 5), str(fp), opset_version=14, input_names=["x"], output_names=["logits"],
                      dynamic_axes={"x": {0: "N", 1: "num_samples"}, "logits": {0: "N", 1: "num_frames"}})
    mo = onnx.load(str(fp))
    while len(mo.metadata_props):
        mo.metadata_props.pop()
    for k, v in {"vocab_size": V, "model_type": "omnilingual-asr", "version": "1", "sample_rate": 16000,
                 "model_author": repo, "comment": "converted from HF Wav2Vec2ForCTC"}.items():
        e = mo.metadata_props.add()
        e.key, e.value = k, str(v)
    onnx.save(mo, str(fp))
    quantize_dynamic(model_input=str(fp), model_output=str(out / "model.int8.onnx"), op_types_to_quantize=list(ops),
                     weight_type=QuantType.QUInt8)
    fp.unlink()
    with open(out / "tokens.txt", "w", encoding="utf-8") as fo:
        for new_i, old_i in enumerate(perm):
            t = id2tok.get(old_i, f"<unused{old_i}>")
            if t == "|" and has_bar and not has_sp:
                t = "▁"
            if new_i == 0:
                t = "<blk>"
            if not t.strip():
                fo.write(f"{new_i}\n")   # 空格字（sherpa 读到只有编号的一行当空格）
            else:
                fo.write(f"{t} {new_i}\n")
    print(f"转换完成：{[p.name for p in out.iterdir()]}", flush=True)


if __name__ == "__main__":
    convert(sys.argv[1], Path(sys.argv[2]))
