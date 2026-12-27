# D-021（成人入口线）：在 Kaggle 显卡上微调 VoxNexus-MT-0.6B（T5Gemma 2 编解码），学成人说法，产出手机用的 Q4_0 GGUF。
#
# 起点是 App 正在用的那份 Q4_0（model-mirror 公开附件），不是 HF 上的 BF16：
#   官方 Q4_0 是量化感知训练出来的，BF16 直接转 Q4_0 每个张量都对不上；而且 BF16 仓库另有门控。
#   这里把 Q4_0 反量化成 transformers 的 T5Gemma2（本机核对：分词 8404 句逐个一致，贪心译文和 voxnexus-mt-cli 逐字相同），
#   训练时每步投回 Q4_0 格点（直通估计），训完按原 GGUF 的元数据和张量顺序直接写回 Q4_0 / Q8_0（不经转换脚本）。
#
# 参数 FT_ARGS（run_kernel.py 插在文件头）：
#   gguf      起点 Q4_0 的下载地址（model-mirror/VoxNexus-MT-0.6B-Q4_0.gguf）
#   data      训练/验证语料的网址前缀（tests/kaggle/vnx/{train,val}.jsonl.gz，指定提交的 raw 地址）
#   smoke     True 只跑几十步、验证整条流程（含写回 GGUF）
#   epochs / lr / batch_tokens / max_hours / val_n（验证集最多几句，0=全部）
#   qat       True：每步把权重投到 Q4_0 格点上做前向/反向，梯度加回原权重
# 输出（FT_WORK，默认 /kaggle/working → 工作流取回 kout/）：vnx-ft-q4_0.gguf、vnx-ft-q8_0.gguf、vnx-same-q4_0.gguf（不训直接写回，
#   核对写回程序：应和起点逐字节相同的张量数）、train.log、report.json（验证集 chrF：原版 / 微调，分成人与普通）
import gzip
import json
import math
import os
import random
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

A = FT_ARGS  # noqa: F821  （run_kernel.py 注入）
W = Path(os.environ.get("FT_WORK", "/kaggle/working"))
TMP = Path(os.environ.get("FT_TMP", "/kaggle/tmp"))
W.mkdir(parents=True, exist_ok=True)
TMP.mkdir(parents=True, exist_ok=True)
LOG = open(W / "train.log", "a", buffering=1)


def log(*a):
    s = " ".join(str(x) for x in a)
    print(s, flush=True)
    LOG.write(s + "\n")


def sh(cmd, **kw):
    log("$", cmd)
    r = subprocess.run(cmd, shell=True, capture_output=True, text=True, **kw)
    log((r.stdout + r.stderr)[-4000:])
    if r.returncode != 0:
        raise SystemExit(f"命令失败：{cmd}")
    return r


T0 = time.time()
VNX = Path(os.environ.get("VNX_SRC", TMP / "vnx"))
if not os.environ.get("FT_LOCAL"):
    sh("pip install -q 'transformers==5.27.1' sacrebleu 'tokenizers>=0.22'")
    if not VNX.exists():
        sh(f"git init -q {VNX} && git -C {VNX} fetch -q --depth 1 https://github.com/VoxNexusAI/voxnexus-mt.cpp.git "
           f"8531fe2f33e425767f623457c1559dd0903e9e1c && git -C {VNX} checkout -q FETCH_HEAD")
sys.path.insert(0, str(VNX / "gguf-py"))

import numpy as np  # noqa: E402
import torch  # noqa: E402
import gguf  # noqa: E402
from gguf import GGUFReader  # noqa: E402
from gguf.quants import dequantize, quantize  # noqa: E402
from tokenizers import AddedToken, Tokenizer, decoders, models, normalizers  # noqa: E402
from transformers import T5Gemma2Config, T5Gemma2ForConditionalGeneration  # noqa: E402

src_gguf = TMP / "vnx-base-q4_0.gguf"
if not src_gguf.exists():
    if str(A["gguf"]).startswith("/"):
        src_gguf = Path(A["gguf"])
    else:
        log("下载", A["gguf"])
        urllib.request.urlretrieve(A["gguf"], src_gguf)
R = GGUFReader(src_gguf)
F = R.fields


def _strs(k):
    fld = F[k]
    return [bytes(fld.parts[i]).decode("utf-8") for i in fld.data]


# ---------------- 分词：用 GGUF 里的词表和合并规则搭一个同样的 BPE（Gemma 式：空格换 ▁、不加前缀空格、字节兜底）
_toks = _strs("tokenizer.ggml.tokens")
_tt = [int(F["tokenizer.ggml.token_type"].parts[i][0]) for i in F["tokenizer.ggml.token_type"].data]
tk = Tokenizer(models.BPE(vocab={t: i for i, t in enumerate(_toks)}, merges=[tuple(m.split(" ", 1)) for m in _strs("tokenizer.ggml.merges")],
                          byte_fallback=True, unk_token=_toks[3], fuse_unk=False))
tk.normalizer = normalizers.Replace(" ", "\u2581")
tk.decoder = decoders.Sequence([decoders.Replace("\u2581", " "), decoders.ByteFallback(), decoders.Fuse()])
tk.add_special_tokens([AddedToken(t, special=True, normalized=False) for t, ty in zip(_toks, _tt) if ty == 3])


def encode(text):
    return tk.encode(text, add_special_tokens=False).ids


def decode(ids):
    return tk.decode(ids, skip_special_tokens=True).strip()


# ---------------- 模型：按 GGUF 的超参数搭 T5Gemma2（视觉塔只是配置要求，给一个最小的、不用、不训）
def g(k):
    return F["t5gemma2." + k].contents()


n_enc, n_dec = g("block_count"), g("decoder_block_count")
rope = {"full_attention": {"rope_type": "linear", "factor": g("rope.scaling.factor"), "rope_theta": g("rope.freq_base")},
        "sliding_attention": {"rope_type": "default", "rope_theta": g("rope.freq_base_swa")}}
common = dict(vocab_size=len(_toks), hidden_size=g("embedding_length"), intermediate_size=g("feed_forward_length"),
              num_attention_heads=g("attention.head_count"), num_key_value_heads=g("attention.head_count_kv"),
              head_dim=g("attention.key_length"), rms_norm_eps=g("attention.layer_norm_rms_epsilon"),
              sliding_window=g("attention.sliding_window"), query_pre_attn_scalar=g("attention.key_length"),
              max_position_embeddings=g("context_length"), rope_parameters=rope, hidden_activation="gelu_pytorch_tanh",
              pad_token_id=0, eos_token_id=1, bos_token_id=2)
lt = lambda pat: ["sliding_attention" if x else "full_attention" for x in pat]  # noqa: E731
cfg = T5Gemma2Config(
    encoder=dict(text_config=dict(common, num_hidden_layers=n_enc, layer_types=lt(g("attention.sliding_window_pattern"))),
                 vision_config=dict(model_type="siglip_vision_model", hidden_size=32, intermediate_size=64, num_hidden_layers=1,
                                    num_attention_heads=2, image_size=28, patch_size=14), mm_tokens_per_image=4),
    decoder=dict(common, num_hidden_layers=n_dec, layer_types=lt(g("decoder.attention.sliding_window_pattern"))),
    tie_word_embeddings=True, decoder_start_token_id=g("decoder_start_token_id"))
model = T5Gemma2ForConditionalGeneration(cfg)
LAY = {"self_attn.q_proj": "attn_q", "self_attn.k_proj": "attn_k", "self_attn.v_proj": "attn_v", "self_attn.o_proj": "attn_o",
       "self_attn.q_norm": "attn_q_norm", "self_attn.k_norm": "attn_k_norm", "pre_self_attn_layernorm": "attn_norm",
       "post_self_attn_layernorm": "post_attention_norm", "mlp.gate_proj": "ffn_gate", "mlp.up_proj": "ffn_up",
       "mlp.down_proj": "ffn_down", "pre_feedforward_layernorm": "ffn_norm", "post_feedforward_layernorm": "post_ffw_norm"}


def gname(k):
    """transformers 参数名 → GGUF 张量名（词嵌入、解码器词嵌入、输出层三者共用 token_embd）"""
    if k in ("model.encoder.text_model.embed_tokens.weight", "model.decoder.embed_tokens.weight", "lm_head.out_proj.weight"):
        return "token_embd.weight"
    if k == "model.encoder.text_model.norm.weight":
        return "enc.output_norm.weight"
    if k == "model.decoder.norm.weight":
        return "dec.output_norm.weight"
    for pre, gp in (("model.encoder.text_model.layers.", "enc.blk."), ("model.decoder.layers.", "dec.blk.")):
        if k.startswith(pre):
            i, rest = k[len(pre):].split(".", 1)
            return f"{gp}{i}.{LAY[rest.rsplit('.', 1)[0]]}.weight"
    return None


GT = {t.name: t for t in R.tensors}
SKIP = lambda k: ".vision_tower." in k or "multi_modal_projector" in k or k.endswith("eoi_embedding")  # noqa: E731
used, missing = set(), []
with torch.no_grad():
    for k, p in model.state_dict().items():
        if SKIP(k):
            continue
        gk = gname(k)
        if gk not in GT:
            missing.append(k)
            continue
        t = GT[gk]
        a = np.asarray(t.data) if t.tensor_type in (0, 1) else dequantize(t.data, t.tensor_type)
        a = torch.from_numpy(np.array(a, dtype=np.float32)).reshape(p.shape)
        p.copy_(a - 1.0 if k.endswith("norm.weight") else a)   # Gemma 的 RMSNorm 乘 (1+w)，GGUF 里存的是 1+w
        used.add(gk)
assert not missing and used == set(GT), (missing[:5], sorted(set(GT) - used)[:5])
for n, p in model.named_parameters():
    if SKIP(n):
        p.requires_grad_(False)
dev = "cuda" if torch.cuda.is_available() else "cpu"
model.to(dev)
emb = model.get_input_embeddings().weight
log("参数量", sum(p.numel() for p in model.parameters()), "词嵌入/解码器词嵌入/输出层共用：",
    emb.data_ptr() == model.model.decoder.embed_tokens.weight.data_ptr() == model.get_output_embeddings().weight.data_ptr(), "设备", dev)

CODE = {"zh": "zho_Hans", "en": "eng_Latn", "th": "tha_Thai", "vi": "vie_Latn", "ja": "jpn_Jpan", "ko": "kor_Hang", "ar": "arb_Arab"}
MARK = "\u25c6"   # ◆：App 带前文时的分隔（VnxContext，D-002N）


def tag(role, lang):
    i = tk.token_to_id(f"<{role}={CODE[lang]}>")
    assert i is not None, (role, lang)
    return i


def line(t):
    return " ".join(t.split())


def enc_src(r, ctx=None):
    """ctx = [[本句语言的原文, 译文], …]：和 App 的 VnxContext 一样，用 ◆ 连在本句前面"""
    pre = "".join(f"{line(a)} {MARK} " for a, _ in ctx or [])
    return [2, tag("src", r["s"]), tag("tgt", r["t"]), *encode(pre + r["src"])[:400], 1]


def bare(t):
    """越南语识别结果的写法：没标点、全小写"""
    import re
    return " ".join(re.sub(r"[^\w\s%]|_", " ", t.lower()).split())


def enc_prefix(ctx):
    """前文的译文，直接当译文开头喂给解码器（不算损失）"""
    return encode(" ".join(f"{line(b)} {MARK}" for _, b in ctx)) if ctx else []


def fetch(name):
    url = A["data"].rstrip("/") + "/" + name
    log("下载", url)
    raw = urllib.request.urlopen(url, timeout=120).read()
    return [json.loads(l) for l in gzip.decompress(raw).decode().splitlines() if l.strip()]


train, val = fetch("train.jsonl.gz"), fetch("val.jsonl.gz")
vn = int(A.get("val_n", 60 if A.get("smoke") else 0))
if vn:
    random.Random(0).shuffle(val)
    val = val[:vn]
if A.get("train_n"):
    train = train[:int(A["train_n"])]
log("训练", len(train), "验证", len(val))


# ---------------- Q4_0 格点（和 llama.cpp quantize_row_q4_0_ref 一样：每 32 个一块，按绝对值最大的那个数定比例，比例存 fp16）
def q4_0(w):
    shp = w.shape
    x = w.reshape(-1, 32)
    idx = x.abs().argmax(dim=1, keepdim=True)
    mx = x.gather(1, idx)
    d = mx / -8.0
    inv = torch.where(d != 0, 1.0 / d, torch.zeros_like(d))   # 取整用 fp32 的比例，存和还原用 fp16 的（同 C 参考实现）
    q = torch.clamp(torch.trunc(x * inv + 8.5), max=15.0)
    return ((q - 8.0) * d.half().float()).reshape(shp)


QPARAMS = [p for n, p in model.named_parameters() if p.requires_grad and p.dim() == 2 and p.shape[-1] % 32 == 0]
log("Q4_0 投影的矩阵", len(QPARAMS), "个，共", sum(p.numel() for p in QPARAMS))


class OnGrid:
    """进入时把矩阵换成 Q4_0 格点上的值（原值另存），退出时换回原值：前向/反向在格点上算，梯度加到原值上。"""

    def __init__(self, on):
        self.on = on

    def __enter__(self):
        if self.on:
            # 原值备份放内存不放显存（T4 只有 15 GB，D-021 第一次冒烟就在这里爆显存）
            self.keep = [p.data.to("cpu", copy=True).pin_memory() if p.is_cuda else p.data.clone() for p in QPARAMS]
            with torch.no_grad():
                for p in QPARAMS:
                    p.data.copy_(q4_0(p.data))

    def __exit__(self, *a):
        if self.on:
            with torch.no_grad():
                for p, k in zip(QPARAMS, self.keep):
                    p.data.copy_(k, non_blocking=True)
                if dev == "cuda":
                    torch.cuda.synchronize()
            self.keep = None


@torch.no_grad()
def translate(rows, bs=32, beams=1):
    model.eval()
    out = [None] * len(rows)
    order = sorted(range(len(rows)), key=lambda i: len(rows[i]["src"]))
    for o in range(0, len(order), bs):
        ids = order[o:o + bs]
        e = [enc_src(rows[i]) for i in ids]
        wd = max(map(len, e))
        x = torch.tensor([s + [0] * (wd - len(s)) for s in e], device=dev)
        m = torch.tensor([[1] * len(s) + [0] * (wd - len(s)) for s in e], device=dev)
        g = model.generate(input_ids=x, attention_mask=m, do_sample=False, num_beams=beams, max_new_tokens=160,
                           bos_token_id=2, eos_token_id=1, pad_token_id=0, decoder_start_token_id=2, use_cache=True)
        for i, t in zip(ids, g.tolist()):
            out[i] = decode(t)
    return out


@torch.no_grad()
def translate_ctx(rows, ctxs):
    """带前文翻：译文开头长短不一，一句一句来"""
    model.eval()
    out = []
    for r, c in zip(rows, ctxs):
        if not c:
            out.append(translate([r])[0])
            continue
        x = torch.tensor([enc_src(r, c)], device=dev)
        d = torch.tensor([[2] + enc_prefix(c)], device=dev)
        g = model.generate(input_ids=x, attention_mask=torch.ones_like(x), decoder_input_ids=d, do_sample=False, max_new_tokens=160,
                           bos_token_id=2, eos_token_id=1, pad_token_id=0, decoder_start_token_id=2, use_cache=True)
        out.append(decode(g[0].tolist()[d.shape[1]:]).split(MARK)[0].strip())
    return out


def natural_ctx():
    """盲评对话带前文再翻一遍：前文的译文用这个模型自己刚翻的，和 App 一样。返回 {题号: 译文}"""
    dl = {}
    for r in val:
        if r.get("cat") == "natural":
            dl.setdefault(r["dlg"], []).append(r)
    done = {}
    for rs in dl.values():
        prev = []
        for r in sorted(rs, key=lambda r: r["n"]):
            c = [[a, b] if s == r["s"] else [b, a] for a, b, s in prev[-2:]]
            h = translate_ctx([r], [c])[0]
            done[r["id"]] = h
            if h:
                prev.append((r["src"], h, r["s"]))
    return done


def chrf_report(name, grid, beams=1, natural=False):
    import sacrebleu
    with OnGrid(grid):
        plain = [i for i, r in enumerate(val) if not r.get("ctx")]
        withc = [i for i, r in enumerate(val) if r.get("ctx")]
        hyp = [""] * len(val)
        for i, h in zip(plain, translate([val[i] for i in plain], bs=32 // beams, beams=beams)):
            hyp[i] = h
        for i, h in zip(withc, translate_ctx([val[i] for i in withc], [val[i]["ctx"] for i in withc])):
            hyp[i] = h
        if natural:
            NAT[name] = natural_ctx()
    rep = {}
    asr = lambda r: str(r.get("cat", "")).startswith("asr")   # D-011E：识别错的原文（tests/kaggle/vnx_asr）单列，三栏互不重叠
    for key, sel in (("成人", lambda r: r.get("cat") == "intimate"), ("普通", lambda r: r.get("cat") != "intimate" and not asr(r) and not r.get("ctx") and r.get("cat") != "bare-val"),
                     ("没标点", lambda r: r.get("cat") == "bare-val"),
                     ("带前文", lambda r: r.get("cat") == "ctx-val"), ("前文不相干", lambda r: r.get("cat") == "xctx-val"),
                     ("识别错", asr)):
        for d in sorted({(r["s"], r["t"]) for r in val}):
            pr = [(h, r["tgt"]) for h, r in zip(hyp, val) if r["tgt"] and sel(r) and (r["s"], r["t"]) == d]
            if pr:
                sc = sacrebleu.corpus_chrf([h for h, _ in pr], [[t for _, t in pr]], char_order=6, word_order=0).score
                rep[f"{key} {d[0]}-{d[1]}"] = [round(sc, 2), len(pr)]
    log(name, json.dumps(rep, ensure_ascii=False))
    ex = [(r["src"], h) for h, r in zip(hyp, val) if r.get("cat") == "intimate"][:8]
    for s, h in ex:
        log("   ", s[:60], "→", h[:80])
    return rep, hyp


report = {"args": A}
NAT = {}
# D-020E（12-26）：周六第一版整句意思掉了（小模型学会“随便改写”）。anchor=x：从英↔中重写译文的原文里抽 x 倍，
# 再加一份“起点模型自己的译文”当标签，和重写译文同时出现，等于把模型往原版拉住，只学一半口语味，不丢意思。
ANCHOR = float(A.get("anchor", 0))
if ANCHOR > 0:
    _pool = [r for r in train if r.get("from_") == "natural" and {r["s"], r["t"]} == {"en", "zh"} and not r.get("ctx")]
    _n = min(len(_pool), int(len(_pool) * ANCHOR))
    train += [dict(src=r["src"], tgt="", s=r["s"], t=r["t"], cat="self", from_="anchor") for r in random.Random(7).sample(_pool, _n)]
    log("英↔中回放（起点模型自己的译文）", _n, "句")
SELF = [r for r in train if r.get("cat") == "self"]   # 越→中、中→泰没有靠得住的地道译文：用起点模型自己的译文当标签，只保住原样
if SELF:
    if A.get("smoke") or A.get("train_n"):
        SELF = SELF[:40]
    for r_, h_ in zip(SELF, translate(SELF)):
        r_["tgt"] = h_.strip()
    # 反过来当“外语→中文”的料：外语是模型自己翻的，中文是人写的自然话；翻回中文和原句差太远的（多半翻错了）不要。
    # 门槛抽 300 句看过：35 分只剩一字不差的直译、口语全被筛掉；低于 10 分的错译最多
    import sacrebleu
    bt = [dict(src=r["tgt"], tgt=r["src"], s=r["t"], t=r["s"], cat="bt", bare=bool(r.get("bare"))) for r in SELF if r.get("bt") and r["tgt"]]
    keep = [r for r, h in zip(bt, translate(bt)) if sacrebleu.sentence_chrf(h, [r["tgt"]], word_order=0).score >= 12] if bt else []
    log("反向料", len(keep), "/", len(bt), "句，例：", [(r["s"], r["src"][:30], r["tgt"][:30]) for r in keep[:3]])
    report["bt"] = [len(keep), len(bt)]
    train = [r for r in train if r["tgt"]] + keep
    log("自己翻的标签", len(SELF), "句，例：", [(r["src"][:30], r["tgt"][:40]) for r in SELF[:3]])
for r_ in train + val:
    if r_.get("bare") and r_["s"] == "vi":   # 标签、回翻筛选都用带标点的原文做完了，这里才改
        r_["src"] = bare(r_["src"])
        r_["ctx"] = [[bare(a), b] for a, b in r_["ctx"]] if r_.get("ctx") else None
log("越南语去标点的训练句", sum(bool(r.get("bare")) and r["s"] == "vi" for r in train), "例：", [r["src"][:50] for r in train if r.get("bare") and r["s"] == "vi"][:2])
# 配两句不相干的前文（同方向随机抽的别的句子），译文不变：学会前文没用时别被带偏
_by = {}
for r_ in train:
    if len(r_["src"]) <= 60 and not r_.get("ctx") and not r_.get("xctx") and not str(r_.get("cat", "")).startswith("asr"):
        _by.setdefault((r_["s"], r_["t"]), []).append(r_)
_rx = random.Random(5)
for r_ in train:
    if r_.get("xctx") and len(_by.get((r_["s"], r_["t"]), [])) > 20:
        r_["ctx"] = [[c["src"], c["tgt"]] for c in _rx.sample(_by[(r_["s"], r_["t"])], _rx.choice((1, 2, 2))) if c["src"] != r_["src"]]
log("带前文的训练句", sum(r.get("cat") == "ctx" for r in train), "前文不相干的", sum(bool(r.get("ctx")) and r.get("cat") != "ctx" for r in train))
report["base"], HYP_BASE = chrf_report("原版（App 现用的 Q4_0）", False, natural=True)
nb0 = NAT["原版（App 现用的 Q4_0）"]
if A.get("beam_probe"):   # D-011E：App 的 voxnexus-mt 只有贪心；先在这里量束宽 4 值不值得去 C++ 里实现
    report["base_beam4"], _ = chrf_report("原版 束宽 4", False, beams=4)

# ---------------- 写回 GGUF：元数据、张量顺序照抄起点，Q4_0 张量换成新权重重新量化（Q8_0 版全部 Q4_0 张量改 Q8_0），F32 范数写 1+w
def export(path, grid, qtype):
    with OnGrid(grid), torch.no_grad():
        sd = {k: v.detach().float().cpu() for k, v in model.state_dict().items() if not SKIP(k)}
    by_g = {}
    for k, v in sd.items():
        by_g.setdefault(gname(k), (k, v))
    wr = gguf.GGUFWriter(str(path), arch=F["general.architecture"].contents())
    for fld in R.fields.values():
        if fld.name == gguf.Keys.General.ARCHITECTURE or fld.name.startswith("GGUF."):
            continue
        vt = fld.types[0]
        val = fld.contents()
        if fld.name == "general.file_type" and qtype == gguf.GGMLQuantizationType.Q8_0:
            val = int(gguf.LlamaFileType.MOSTLY_Q8_0)
        wr.add_key_value(fld.name, val, vt, sub_type=fld.types[-1] if vt == gguf.GGUFValueType.ARRAY else None)
    datas = []
    for t in R.tensors:
        k, v = by_g[t.name]
        a = v.numpy().astype(np.float32)
        if t.tensor_type == gguf.GGMLQuantizationType.F32:
            d = (a + 1.0 if k.endswith("norm.weight") else a).reshape(np.asarray(t.data).shape).astype(np.float32)
            wr.add_tensor_info(t.name, d.shape, d.dtype, d.nbytes, gguf.GGMLQuantizationType.F32)
        else:
            d = quantize(a.reshape(-1, a.shape[-1]), qtype)
            wr.add_tensor_info(t.name, d.shape, d.dtype, d.nbytes, qtype)
        datas.append(d)
    wr.write_header_to_file()
    wr.write_kv_data_to_file()
    wr.write_ti_data_to_file()
    for d in datas:
        wr.write_tensor_data(d)
    wr.close()
    log("写好", path, round(path.stat().st_size / 2**20, 1), "MiB")


def same_bytes(path):
    r2 = GGUFReader(path)
    a = {t.name: bytes(np.asarray(t.data).tobytes()) for t in R.tensors}
    n = sum(a[t.name] == bytes(np.asarray(t.data).tobytes()) for t in r2.tensors)
    return n, len(R.tensors)


Q4, Q8 = gguf.GGMLQuantizationType.Q4_0, gguf.GGMLQuantizationType.Q8_0
export(W / "vnx-same-q4_0.gguf", False, Q4)
report["same_bytes"] = same_bytes(W / "vnx-same-q4_0.gguf")
log("不训直接写回：和起点逐字节相同的张量", report["same_bytes"])

# ---------------- 训练
qat = A.get("qat", True)
lr = float(A.get("lr", 1e-5))
epochs = float(A.get("epochs", 2))
btok = int(A.get("batch_tokens", 3000))
micro = int(A.get("micro_tokens", 800))   # 每小份最多 长度×句数
if dev == "cuda":
    model.gradient_checkpointing_enable()
    model.config.use_cache = False
data = []
for r in train:
    c = r.get("ctx")
    pre = enc_prefix(c)
    own = encode((" " if pre else "") + r["tgt"])[:300] + [1]
    data.append((enc_src(r, c), pre + own, len(pre)))


def batches(seed):
    rnd = random.Random(seed)
    idx = list(range(len(data)))
    rnd.shuffle(idx)
    idx.sort(key=lambda i: len(data[i][0]) + len(data[i][1]) + rnd.random() * 8)
    bs, cur, mx = [], [], 0
    for i in idx:
        L = max(len(data[i][0]), len(data[i][1]))
        if cur and max(mx, L) * (len(cur) + 1) > btok:
            bs.append(cur)
            cur, mx = [], 0
        cur.append(i)
        mx = max(mx, L)
    if cur:
        bs.append(cur)
    rnd.shuffle(bs)
    return bs


steps_per_epoch = len(batches(0))
total = int(A.get("steps") or (30 if A.get("smoke") else math.ceil(steps_per_epoch * epochs)))
log("每轮", steps_per_epoch, "步，共", total, "步；lr", lr, "qat", qat)
try:   # 8 位 Adam 省约 3.7 GB 显存（T4 15 GB：fp32 权重 2.5 + 梯度 2.5 + 格点备份 2.5 + 词表 12.8 万的输出层）
    if dev != "cuda":
        raise RuntimeError("没有显卡")
    if not os.environ.get("FT_LOCAL"):
        sh("pip install -q bitsandbytes")
    import bitsandbytes as bnb
    opt = bnb.optim.AdamW8bit([p for p in model.parameters() if p.requires_grad], lr=lr, weight_decay=0.0, betas=(0.9, 0.98))
    log("优化器 AdamW8bit")
except Exception as e:  # noqa: BLE001
    log("bitsandbytes 不可用：", e)
    if dev != "cuda":   # 本机核对流程用，省内存
        opt = torch.optim.SGD([p for p in model.parameters() if p.requires_grad], lr=lr)
        log("优化器 SGD（只用于本机核对流程）")
    else:
        opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad], lr=lr, weight_decay=0.0, betas=(0.9, 0.98))
warm = max(1, int(total * 0.05))
sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / warm) * max(0.0, (total - s) / max(1, total - warm)))
model.train()
step, ep, seen = 0, 0, 0.0
best = (-1.0, 0, None)
while step < total:
    for b in batches(ep):
        if step >= total:
            break
        # 一步的样本按目标长度切成几小份分别反向（梯度累加）：词表 12.8 万，输出层的 logits 最占显存
        ntok = sum(len(data[i][1]) - data[i][2] for i in b)   # 前文译文那截是给定的，不算
        parts, cur, mx = [], [], 0
        for i in sorted(b, key=lambda i: len(data[i][1])):
            L = max(len(data[i][0]), len(data[i][1]))
            if cur and max(mx, L) * (len(cur) + 1) > micro:
                parts.append(cur)
                cur, mx = [], 0
            cur.append(i)
            mx = max(mx, L)
        parts.append(cur)
        tot = 0.0
        with OnGrid(qat):
            for pb in parts:
                src = [data[i][0] for i in pb]
                tgt = [data[i][1] for i in pb]
                ws, wt = max(map(len, src)), max(map(len, tgt))
                x = torch.tensor([s + [0] * (ws - len(s)) for s in src], device=dev)
                m = torch.tensor([[1] * len(s) + [0] * (ws - len(s)) for s in src], device=dev)
                din = torch.tensor([[2] + t[:-1] + [0] * (wt - len(t)) for t in tgt], device=dev)
                dm = torch.tensor([[1] * len(t) + [0] * (wt - len(t)) for t in tgt], device=dev)
                lab = torch.tensor([[-100] * data[i][2] + t[data[i][2]:] + [-100] * (wt - len(t)) for i, t in zip(pb, tgt)], device=dev)
                logits = model(input_ids=x, attention_mask=m, decoder_input_ids=din, decoder_attention_mask=dm).logits
                ls = torch.nn.functional.cross_entropy(logits.float().view(-1, logits.size(-1)), lab.view(-1), ignore_index=-100, reduction="sum")
                (ls / ntok).backward()
                tot += ls.item()
                del logits, ls
        loss = torch.tensor(tot / ntok)
        torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        opt.step()
        sched.step()
        opt.zero_grad(set_to_none=True)
        seen = 0.98 * seen + 0.02 * loss.item() if step else loss.item()
        step += 1
        if step % 20 == 0 or step == 1:
            log(f"步 {step}/{total} 损失 {seen:.4f} 学习率 {sched.get_last_lr()[0]:.2e} 用时 {(time.time() - T0) / 60:.1f} 分")
        if time.time() - T0 > float(A.get("max_hours", 1.6)) * 3600:
            log("到时间上限，提前停")
            total = step
            break
    ep += 1
    # 每轮末在格点上评一次验证集（成人+普通平均 chrF），留最好的一轮（原值放内存）
    keep_ep = bool(A.get("keep_epochs"))   # D-020E：每轮都留译文和模型，按 API 整句意思分挑轮次，不只看 chrF
    rep, hyp_ep = chrf_report(f"第 {ep} 轮末（格点）", True, natural=keep_ep)
    if keep_ep:
        ne = NAT[f"第 {ep} 轮末（格点）"]
        (W / f"val_hyp-ep{ep}.json").write_text(json.dumps({"val": [dict(r, base=b, ft=f, **({"base_ctx": nb0.get(r["id"], ""), "ft_ctx": ne.get(r["id"], "")} if r.get("cat") == "natural" else {})) for r, b, f in zip(val, HYP_BASE, hyp_ep)]}, ensure_ascii=False))
        export(W / f"vnx-ft-ep{ep}-q4_0.gguf", qat, Q4)
    score = sum(v[0] * v[1] for v in rep.values()) / max(1, sum(v[1] for v in rep.values()))
    report.setdefault("epochs_eval", []).append([ep, step, round(score, 2), rep])
    if score > best[0]:
        best = (score, ep, {n: p.detach().to("cpu", copy=True) for n, p in model.named_parameters() if p.requires_grad})
    model.train()
if best[2] is not None and best[1] != ep:
    log("用第", best[1], "轮末的权重（验证集最好）")
    with torch.no_grad():
        for n, p in model.named_parameters():
            if n in best[2]:
                p.copy_(best[2][n])
report["best_epoch"] = best[1]

report["ft_q4grid"], HYP_FT = chrf_report("微调后投 Q4_0 格点（≈手机）", True, natural=True)
# 逐句留底，给“地道自然”盲评用（tests/natural/blind.py，带前文看，chrF 只当参考）
nb, nf = NAT["原版（App 现用的 Q4_0）"], NAT["微调后投 Q4_0 格点（≈手机）"]
(W / "val_hyp.json").write_text(json.dumps({"val": [dict(r, base=b, ft=f, **({"base_ctx": nb.get(r["id"], ""), "ft_ctx": nf.get(r["id"], "")} if r.get("cat") == "natural" else {})) for r, b, f in zip(val, HYP_BASE, HYP_FT)]}, ensure_ascii=False))


export(W / "vnx-ft-q4_0.gguf", qat, Q4)
export(W / "vnx-ft-q8_0.gguf", qat, Q8)   # 只在格点上好用：Q8_0 也从格点值存
report["minutes"] = round((time.time() - T0) / 60, 1)
(W / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=1))
log("完成", report["minutes"], "分钟")
