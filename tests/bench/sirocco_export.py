#!/usr/bin/env python3
"""把 AI71 Sirocco-ASR-v1（Cohere Transcribe Arabic 的方言再训版，cohere_asr v1 结构 + CTC 头）
导出成 sherpa-onnx Cohere Transcribe v1 接口（encoder.onnx + decoder.onnx + tokens.txt），
这样 App 现有的 sherpa 2.0.4 就能直接跑，不用换主线库。

只导出注意力解码器那条路（贪心），CTC 头和 CTC 重打分丢掉——arabic-asr2c 实测这样只差 1.9 点
（方言加权 36.9% → 38.8%，现用 Cohere Arabic 51.1%）。

张量接口照 sherpa scripts/cohere_transcribe/v2/export_onnx.py（它写明和 v1 同一套接口），
v1 和 v2 的差别在这里处理：学到的位置编码（pos_emb + embedding_layernorm）而不是 RoPE、
多头注意力（没有 q/k norm）、ReLU 两层前馈、LayerNorm、交叉注意力前先过 decoder.proj。
开导前先读参考包（现用 alkaoudabdullah Cohere Arabic int8）的输入输出名、形状和元数据，照抄过来。

用法：python3 sirocco_export.py <Sirocco 目录> <参考包目录> <输出目录> [--quantize]
"""
import argparse
import gc
import json
import os
import re
import sys
from pathlib import Path

import numpy as np
import torch
import torch.nn as nn


def onnx_io(path):
    import onnx
    m = onnx.load(str(path), load_external_data=False)
    def dims(v):
        return [d.dim_param or d.dim_value for d in v.type.tensor_type.shape.dim]
    io = {"inputs": {i.name: dims(i) for i in m.graph.input},
          "outputs": {o.name: dims(o) for o in m.graph.output},
          "meta": {p.key: p.value for p in m.metadata_props}}
    return io


def find_ref(d, kind):
    hits = sorted([p for p in Path(d).rglob(f"*{kind}*.onnx")], key=lambda p: len(p.name))
    if not hits:
        sys.exit(f"参考包里没有 {kind}*.onnx")
    return hits[0]


class Encoder(nn.Module):
    """log-mel (batch, 128, T) → 每层交叉注意力 K/V（头折叠回 hidden）(L, batch, T', 1024)"""

    def __init__(self, enc, dec, transpose):
        super().__init__()
        self.enc = enc
        self.proj = dec.proj
        self.k = nn.ModuleList([l.encoder_attn.k_proj for l in dec.layers])
        self.v = nn.ModuleList([l.encoder_attn.v_proj for l in dec.layers])
        self.transpose = transpose

    def forward(self, mel):
        x = mel.transpose(1, 2).contiguous() if self.transpose else mel
        h = self.enc(x).last_hidden_state
        h = self.proj(h)
        return torch.stack([k(h) for k in self.k]), torch.stack([v(h) for v in self.v])


class Decoder(nn.Module):
    def __init__(self, dec, proj_out):
        super().__init__()
        self.dec = dec
        self.proj_out = proj_out
        sa = dec.layers[0].self_attn
        self.hd = sa.head_dim
        self.nh = sa.q_proj.out_features // self.hd
        self.nkv = sa.k_proj.out_features // self.hd
        ca = dec.layers[0].encoder_attn
        self.chd = ca.head_dim
        self.cnh = ca.q_proj.out_features // self.chd

    def forward(self, tokens, in_k, in_v, cross_k, cross_v, offset):
        b, n = tokens.shape
        pos = torch.arange(n, device=tokens.device) + offset
        x = self.dec.embed_tokens(tokens) + self.dec.pos_emb(pos).unsqueeze(0)
        x = self.dec.embedding_layernorm(x)
        total = offset + n
        kpos = torch.arange(total, device=tokens.device).unsqueeze(0)
        mask = torch.zeros((n, total), dtype=x.dtype, device=x.device)
        mask = mask.masked_fill(kpos > pos.unsqueeze(1), float("-inf")).unsqueeze(0).unsqueeze(0)
        rep = self.nh // self.nkv
        outk, outv = [], []
        for i, L in enumerate(self.dec.layers):
            sa = L.self_attn
            r = x
            h = L.input_layernorm(x)
            q = sa.q_proj(h).view(b, n, self.nh, self.hd).transpose(1, 2)
            k = sa.k_proj(h).view(b, n, self.nkv, self.hd).transpose(1, 2)
            v = sa.v_proj(h).view(b, n, self.nkv, self.hd).transpose(1, 2)
            kc = in_k[i].clone()
            vc = in_v[i].clone()
            kc[:, :, offset:offset + n, :] = k
            vc[:, :, offset:offset + n, :] = v
            ck = kc[:, :, :total, :]
            cv = vc[:, :, :total, :]
            if rep > 1:
                ck = ck.repeat_interleave(rep, dim=1)
                cv = cv.repeat_interleave(rep, dim=1)
            a = torch.nn.functional.scaled_dot_product_attention(q, ck, cv, attn_mask=mask, scale=sa.scaling)
            x = r + sa.o_proj(a.transpose(1, 2).reshape(b, n, -1))
            outk.append(kc)
            outv.append(vc)

            ea = L.encoder_attn
            r = x
            h = L.post_attention_layernorm(x)
            cq = ea.q_proj(h).view(b, n, self.cnh, self.chd).transpose(1, 2)
            t = cross_k.shape[2]
            kk = cross_k[i].view(b, t, self.cnh, self.chd).transpose(1, 2)
            vv = cross_v[i].view(b, t, self.cnh, self.chd).transpose(1, 2)
            a = torch.nn.functional.scaled_dot_product_attention(cq, kk, vv, scale=ea.scaling)
            x = r + ea.o_proj(a.transpose(1, 2).reshape(b, n, -1))

            r = x
            x = r + L.mlp(L.final_layernorm(x))
        x = self.dec.norm(x)
        return self.proj_out(x), torch.stack(outk), torch.stack(outv)


def locate(model):
    """在 Sirocco 自定义的 Hybrid 模型里找 cohere_asr 的编码器、解码器和输出层"""
    print("顶层子模块：", [(n, type(m).__name__) for n, m in model.named_children()])
    dec = enc = None
    for name, m in model.named_modules():
        if hasattr(m, "layers") and hasattr(m, "embed_tokens") and hasattr(m, "pos_emb"):
            dec, dec_name = m, name
            break
    if dec is None:
        sys.exit("没找到 cohere_asr 解码器（要有 layers/embed_tokens/pos_emb）")
    parent = model.get_submodule(dec_name.rsplit(".", 1)[0]) if "." in dec_name else model
    enc = getattr(parent, "encoder", None)
    vocab = dec.embed_tokens.num_embeddings
    proj_out = getattr(model, "proj_out", None)
    if proj_out is None:
        cands = [(n, m) for n, m in model.named_modules()
                 if isinstance(m, nn.Linear) and m.out_features == vocab and "ctc" not in n.lower()]
        print("输出层候选：", [n for n, _ in cands])
        proj_out = cands[0][1]
    print(f"解码器 {dec_name}（{len(dec.layers)} 层）、编码器 {type(enc).__name__}、词表 {vocab}")
    return enc, dec, proj_out


def parity(model, enc, dec, proj_out, wrap):
    """包装后的解码器 vs 原模型解码器：整段一次算和分两步带缓存算，最后一步 logits 要一致"""
    torch.manual_seed(0)
    hid = dec.proj.in_features
    enc_out = torch.randn(1, 40, hid)
    toks = torch.randint(5, 1000, (1, 7))
    with torch.no_grad():
        ref = proj_out(dec(input_ids=toks, encoder_hidden_states=enc_out).last_hidden_state)
        h = dec.proj(enc_out)
        ck = torch.stack([l.encoder_attn.k_proj(h) for l in dec.layers])
        cv = torch.stack([l.encoder_attn.v_proj(h) for l in dec.layers])
        L = len(dec.layers)
        z = torch.zeros(L, 1, wrap.nkv, 64, wrap.hd)
        full, _, _ = wrap(toks, z, z.clone(), ck, cv, torch.tensor(0))
        l1, k1, v1 = wrap(toks[:, :4], z, z.clone(), ck, cv, torch.tensor(0))
        l2, _, _ = wrap(toks[:, 4:], k1, v1, ck, cv, torch.tensor(4))
    d1 = (full - ref).abs().max().item()
    d2 = (l2[:, -1] - ref[:, -1]).abs().max().item()
    print(f"对齐检查：整段 max|Δ|={d1:.2e}，带缓存两步 max|Δ|={d2:.2e}")
    if d1 > 1e-3 or d2 > 1e-3:
        sys.exit("解码器包装和原模型对不上，别导出")


def tokens_txt(model_dir, out):
    tj = json.load(open(Path(model_dir) / "tokenizer.json", encoding="utf-8"))
    vocab = dict(tj["model"]["vocab"])
    for e in tj.get("added_tokens", []):
        vocab[e["content"]] = e["id"]
    inv = {}
    for t, i in vocab.items():
        inv.setdefault(i, t)
    with open(out, "w", encoding="utf-8") as f:
        for i in range(max(vocab.values()) + 1):
            f.write(f"{inv.get(i, f'<unused_{i}>')} {i}\n")


def consolidate(path, data_name):
    """torch 导出大模型会散成几百个外部权重文件，合成一个 .data（sherpa 包的习惯）"""
    import onnx
    m = onnx.load(str(path))
    d = Path(path).parent
    for p in d.iterdir():
        if p.name not in (Path(path).name,) and not p.suffix in (".onnx", ".txt", ".json", ".md", ".data") and p.is_file():
            p.unlink()
    onnx.save_model(m, str(path), save_as_external_data=True, all_tensors_to_one_file=True,
                    location=data_name, size_threshold=1024)


def set_meta(path, meta, external):
    import onnx
    m = onnx.load(str(path), load_external_data=False)
    del m.metadata_props[:]
    for k, v in meta.items():
        p = m.metadata_props.add()
        p.key, p.value = k, str(v)
    onnx.save_model(m, str(path)) if not external else _save_header(m, path)


def _save_header(m, path):
    # 只改元数据、不动外部权重文件：外部引用原样保留
    with open(path, "wb") as f:
        f.write(m.SerializeToString())


def quantize(src, dst, exclude=()):
    import onnx
    from onnxruntime.quantization import QuantType, quantize_dynamic
    m = onnx.load(str(src), load_external_data=False)
    mm = [n.name for n in m.graph.node if n.op_type == "MatMul"]
    ex = sorted(set(exclude(mm))) if callable(exclude) else sorted(
        {x for x in mm if any(s in x for s in exclude)})
    del m
    print(f"量化 {src} → {dst}（跳过 {len(ex)} 个 MatMul）")
    quantize_dynamic(model_input=str(src), model_output=str(dst), op_types_to_quantize=["MatMul"],
                     nodes_to_exclude=ex, per_channel=True, weight_type=QuantType.QInt8,
                     use_external_data_format=True)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("model_dir")
    ap.add_argument("ref_dir")
    ap.add_argument("out_dir")
    ap.add_argument("--quantize", action="store_true")
    ap.add_argument("--opset", type=int, default=17)
    a = ap.parse_args()
    out = Path(a.out_dir)
    (out / "fp32").mkdir(parents=True, exist_ok=True)

    ref_e, ref_d = onnx_io(find_ref(a.ref_dir, "encoder")), onnx_io(find_ref(a.ref_dir, "decoder"))
    print("参考编码器：", json.dumps(ref_e, ensure_ascii=False))
    print("参考解码器：", json.dumps(ref_d, ensure_ascii=False))
    mel_dims = list(ref_e["inputs"].values())[0]
    transpose = mel_dims[1] == 128
    kin = ref_d["inputs"].get("in_n_layer_self_k_cache")
    if kin is None:
        sys.exit("参考解码器没有 in_n_layer_self_k_cache，接口不是预想的 v1，停")
    S = kin[3] if isinstance(kin[3], int) and kin[3] > 0 else None
    print(f"mel 要转置：{transpose}；自注意力缓存长度：{S or '动态'}")

    tokens_txt(a.model_dir, out / "tokens.txt")
    ref_tok = next(Path(a.ref_dir).rglob("tokens.txt"), None)
    if ref_tok:
        x, y = open(ref_tok, encoding="utf-8").read().split("\n"), open(out / "tokens.txt", encoding="utf-8").read().split("\n")
        print(f"tokens.txt 和参考包：{len(y)} vs {len(x)} 行，不同 {sum(1 for p, q in zip(x, y) if p != q) + abs(len(x) - len(y))} 行")

    from transformers import AutoModelForSpeechSeq2Seq
    try:
        model = AutoModelForSpeechSeq2Seq.from_pretrained(a.model_dir, trust_remote_code=True, dtype=torch.float32)
    except Exception as e:  # noqa: BLE001
        print("AutoModelForSpeechSeq2Seq 失败，改用 pipeline：", e)
        from transformers import pipeline
        model = pipeline("automatic-speech-recognition", model=a.model_dir, trust_remote_code=True, device="cpu").model
    model.eval()
    enc, dec, proj_out = locate(model)
    wrap = Decoder(dec, proj_out).eval()
    print(f"自注意力 {wrap.nh} 头 / kv {wrap.nkv} 头 / 每头 {wrap.hd}；交叉 {wrap.cnh} 头")
    parity(model, enc, dec, proj_out, wrap)

    L = len(dec.layers)
    hidden = dec.embed_tokens.embedding_dim
    Sd = S or 1024
    z = torch.zeros(L, 1, wrap.nkv, Sd, wrap.hd)
    ck = torch.zeros(L, 1, 100, hidden)
    dyn = {"tokens": {0: "batch", 1: "n_tokens"},
           "in_n_layer_self_k_cache": {1: "batch"}, "in_n_layer_self_v_cache": {1: "batch"},
           "n_layer_cross_k": {1: "batch", 2: "T_enc"}, "n_layer_cross_v": {1: "batch", 2: "T_enc"},
           "logits": {0: "batch", 1: "n_tokens"},
           "out_n_layer_self_k_cache": {1: "batch"}, "out_n_layer_self_v_cache": {1: "batch"}}
    if S is None:
        for k in ("in_n_layer_self_k_cache", "in_n_layer_self_v_cache", "out_n_layer_self_k_cache", "out_n_layer_self_v_cache"):
            dyn[k][3] = "S"
    dpath = out / "fp32" / "decoder.onnx"
    with torch.no_grad():
        torch.onnx.export(wrap, (torch.zeros(1, 9, dtype=torch.int64), z, z.clone(), ck, ck.clone(), torch.tensor(0)),
                          str(dpath), input_names=["tokens", "in_n_layer_self_k_cache", "in_n_layer_self_v_cache",
                                                   "n_layer_cross_k", "n_layer_cross_v", "offset"],
                          output_names=["logits", "out_n_layer_self_k_cache", "out_n_layer_self_v_cache"],
                          dynamic_axes=dyn, opset_version=a.opset, do_constant_folding=True, dynamo=False)
    print("解码器导出完", os.path.getsize(dpath) >> 20, "MB")

    ewrap = Encoder(enc, dec, transpose).eval()
    epath = out / "fp32" / "encoder.onnx"
    mel = torch.randn(1, 128, 800) if transpose else torch.randn(1, 800, 128)
    in_name = list(ref_e["inputs"])[0]
    with torch.no_grad():
        torch.onnx.export(ewrap, (mel,), str(epath), input_names=[in_name],
                          output_names=["n_layer_cross_k", "n_layer_cross_v"],
                          dynamic_axes={in_name: {0: "batch", 2 if transpose else 1: "T"},
                                        "n_layer_cross_k": {1: "batch", 2: "T_enc"},
                                        "n_layer_cross_v": {1: "batch", 2: "T_enc"}},
                          opset_version=a.opset, do_constant_folding=True, dynamo=False)
    print("编码器导出完")
    del model, enc, dec, proj_out, wrap, ewrap
    gc.collect()

    consolidate(epath, "encoder.onnx.data")
    for p, ref in ((epath, ref_e), (dpath, ref_d)):
        meta = dict(ref["meta"])
        meta["comment"] = "AI71ai/Sirocco-ASR-v1 exported to sherpa-onnx cohere v1 interface (attention decoder, greedy)"
        set_meta(p, meta, external=(p == epath))
        mine = onnx_io(p)
        miss = set(ref["inputs"]) ^ set(mine["inputs"]) | set(ref["outputs"]) ^ set(mine["outputs"])
        print(p.name, "输入输出名和参考包差异：", miss or "无", json.dumps(mine, ensure_ascii=False))

    if a.quantize:
        (out / "int8").mkdir(exist_ok=True)
        quantize(epath, out / "int8" / "encoder.int8.onnx")
        # 和 sherpa v2 导出脚本一样：解码器自注意力的 q/k 投影不量化（误差经 softmax 放大会把贪心带偏）。
        # 导出后节点名没有层路径：解码器里 k_proj 只有自注意力有；q_proj 每层先自注意力后交叉，偶数个是自注意力
        def self_qk(names):
            q = [x for x in names if re.match(r"/q_proj(_\d+)?/MatMul$", x)]
            return [x for x in names if re.match(r"/k_proj(_\d+)?/MatMul$", x)] + q[0::2]
        quantize(dpath, out / "int8" / "decoder.int8.onnx", exclude=self_qk)
        import shutil
        for d in ("fp32", "int8"):
            shutil.copy(out / "tokens.txt", out / d / "tokens.txt")
        for p in sorted((out / "int8").iterdir()):
            print(p.name, os.path.getsize(p) >> 20, "MB")


if __name__ == "__main__":
    main()
