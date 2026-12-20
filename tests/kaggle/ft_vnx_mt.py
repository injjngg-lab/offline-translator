# D-021（成人入口线）：在 Kaggle 显卡上微调 VoxNexus-MT-0.6B（T5Gemma 2 编解码），学成人说法，产出手机用的 Q4_0 GGUF。
#
# 参数 FT_ARGS（run_kernel.py 插在文件头）：
#   weights   挂载的私有数据集目录（BF16 原始权重，kaggle-train-adult.yml mode=prep 从 HF 下好传上来）
#   data      训练/验证语料的网址前缀（tests/kaggle/vnx/{train,val}.jsonl.gz，指定提交的 raw 地址）
#   smoke     True 只跑几十步、验证整条流程（含转 GGUF）
#   epochs / lr / batch_tokens / qat
#   qat       True：每步把权重投到 Q4_0 格点上做前向/反向，梯度加回原权重（直通估计）。
#             官方 Q4_0 是量化感知训练出来的，公开的 BF16 直接转 Q4_0 每个张量都对不上，会掉分（官方 README）
# 输出（/kaggle/working → 工作流取回 kout/）：vnx-base-q4_0.gguf（原版 BF16 直接转，对照）、vnx-ft-q4_0.gguf、
#   vnx-ft-q8_0.gguf、train.log、report.json（验证集 chrF：原版 / 微调，分成人与普通）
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
W = Path("/kaggle/working")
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
sh("pip install -q 'transformers==5.12.1' 'safetensors>=0.5' sacrebleu sentencepiece")
VNX = Path("/kaggle/tmp/vnx")
if not VNX.exists():
    sh(f"git init -q {VNX} && git -C {VNX} fetch -q --depth 1 https://github.com/VoxNexusAI/voxnexus-mt.cpp.git "
       "8531fe2f33e425767f623457c1559dd0903e9e1c && git -C {VNX} checkout -q FETCH_HEAD")
sh(f"pip install -q -e {VNX}/gguf-py")

import importlib.util  # noqa: E402

import torch  # noqa: E402
from safetensors.torch import load_file, save_file  # noqa: E402

wdir = Path(A["weights"])
if not (wdir / "config.json").exists():
    cands = [p.parent for p in Path("/kaggle/input").rglob("config.json")]
    log("权重目录里没有 config.json，找到：", cands)
    wdir = cands[0]
log("权重", wdir, sorted(p.name for p in wdir.iterdir()))
spec = importlib.util.spec_from_file_location("voxnexus_textonly", wdir / "hf_textonly.py")
mod = importlib.util.module_from_spec(spec)
sys.modules["voxnexus_textonly"] = mod
spec.loader.exec_module(mod)
mod.register_t5gemma2_text_only()
from transformers import AutoModelForSeq2SeqLM, AutoTokenizer  # noqa: E402

dev = "cuda"
tok = AutoTokenizer.from_pretrained(wdir, local_files_only=True)
model, audit = AutoModelForSeq2SeqLM.from_pretrained(wdir, dtype=torch.float32, local_files_only=True,
                                                     attn_implementation="sdpa", output_loading_info=True)
log("加载检查", {k: v for k, v in audit.items() if v})
model.to(dev)
emb = model.get_input_embeddings().weight
outw = model.get_output_embeddings().weight
log("参数量", sum(p.numel() for p in model.parameters()), "词嵌入与输出层共用：", emb.data_ptr() == outw.data_ptr())

CODE = {"zh": "zho_Hans", "en": "eng_Latn", "th": "tha_Thai", "vi": "vie_Latn", "ja": "jpn_Jpan", "ko": "kor_Hang"}


def tag(role, lang):
    i = tok.convert_tokens_to_ids(f"<{role}={CODE[lang]}>")
    assert i not in (None, tok.unk_token_id), (role, lang)
    return i


def enc_src(r):
    return [2, tag("src", r["s"]), tag("tgt", r["t"]), *tok.encode(r["src"], add_special_tokens=False)[:400], 1]


def fetch(name):
    url = A["data"].rstrip("/") + "/" + name
    log("下载", url)
    raw = urllib.request.urlopen(url, timeout=120).read()
    return [json.loads(l) for l in gzip.decompress(raw).decode().splitlines() if l.strip()]


train, val = fetch("train.jsonl.gz"), fetch("val.jsonl.gz")
if A.get("smoke"):
    random.Random(0).shuffle(val)
    val = val[:60]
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


QPARAMS = [p for n, p in model.named_parameters() if p.dim() == 2 and p.shape[-1] % 32 == 0]
log("Q4_0 投影的矩阵", len(QPARAMS), "个，共", sum(p.numel() for p in QPARAMS))


class OnGrid:
    """进入时把矩阵换成 Q4_0 格点上的值（原值另存），退出时换回原值：前向/反向在格点上算，梯度加到原值上。"""

    def __init__(self, on):
        self.on = on

    def __enter__(self):
        if self.on:
            self.keep = [p.data.clone() for p in QPARAMS]
            with torch.no_grad():
                for p in QPARAMS:
                    p.data.copy_(q4_0(p.data))

    def __exit__(self, *a):
        if self.on:
            with torch.no_grad():
                for p, k in zip(QPARAMS, self.keep):
                    p.data.copy_(k)
            self.keep = None


@torch.no_grad()
def translate(rows, bs=32):
    model.eval()
    out = [None] * len(rows)
    order = sorted(range(len(rows)), key=lambda i: len(rows[i]["src"]))
    for o in range(0, len(order), bs):
        ids = order[o:o + bs]
        e = [enc_src(rows[i]) for i in ids]
        wd = max(map(len, e))
        x = torch.tensor([s + [0] * (wd - len(s)) for s in e], device=dev)
        m = torch.tensor([[1] * len(s) + [0] * (wd - len(s)) for s in e], device=dev)
        g = model.generate(input_ids=x, attention_mask=m, do_sample=False, num_beams=1, max_new_tokens=160,
                           bos_token_id=2, eos_token_id=1, pad_token_id=0, decoder_start_token_id=2)
        for i, t in zip(ids, g.tolist()):
            out[i] = tok.decode(t, skip_special_tokens=True)
    return out


def chrf_report(name, grid):
    import sacrebleu
    with OnGrid(grid):
        hyp = translate(val)
    rep = {}
    for key, sel in (("成人", lambda r: r.get("cat") == "intimate"), ("普通", lambda r: r.get("cat") != "intimate")):
        for d in sorted({(r["s"], r["t"]) for r in val}):
            pr = [(h, r["tgt"]) for h, r in zip(hyp, val) if sel(r) and (r["s"], r["t"]) == d]
            if pr:
                sc = sacrebleu.corpus_chrf([h for h, _ in pr], [[t for _, t in pr]], char_order=6, word_order=0).score
                rep[f"{key} {d[0]}-{d[1]}"] = [round(sc, 2), len(pr)]
    log(name, json.dumps(rep, ensure_ascii=False))
    ex = [(r["src"], h) for h, r in zip(hyp, val) if r.get("cat") == "intimate"][:8]
    for s, h in ex:
        log("   ", s[:60], "→", h[:80])
    return rep, hyp


report = {"args": A}
report["base_bf16"], _ = chrf_report("原版（不投格点）", False)
report["base_q4grid"], _ = chrf_report("原版投 Q4_0 格点（≈公开 BF16 直接转 Q4_0）", True)

# ---------------- 训练
qat = A.get("qat", True)
lr = float(A.get("lr", 1e-5))
epochs = float(A.get("epochs", 2))
btok = int(A.get("batch_tokens", 3000))
data = []
for r in train:
    src = enc_src(r)
    tgt = tok.encode(r["tgt"], add_special_tokens=False)[:300] + [1]
    data.append((src, tgt))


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
total = 30 if A.get("smoke") else int(math.ceil(steps_per_epoch * epochs))
log("每轮", steps_per_epoch, "步，共", total, "步；lr", lr, "qat", qat)
try:   # 8 位 Adam 省约 3.7 GB 显存（T4 15 GB：fp32 权重 2.5 + 梯度 2.5 + 格点备份 2.5 + 词表 12.8 万的输出层）
    sh("pip install -q bitsandbytes")
    import bitsandbytes as bnb
    opt = bnb.optim.AdamW8bit([p for p in model.parameters() if p.requires_grad], lr=lr, weight_decay=0.0, betas=(0.9, 0.98))
    log("优化器 AdamW8bit")
except Exception as e:  # noqa: BLE001
    log("bitsandbytes 不可用，用 torch AdamW：", e)
    opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad], lr=lr, weight_decay=0.0, betas=(0.9, 0.98))
warm = max(1, int(total * 0.05))
sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / warm) * max(0.0, (total - s) / max(1, total - warm)))
model.train()
step, ep, seen = 0, 0, 0.0
while step < total:
    for b in batches(ep):
        if step >= total:
            break
        src = [data[i][0] for i in b]
        tgt = [data[i][1] for i in b]
        ws, wt = max(map(len, src)), max(map(len, tgt))
        x = torch.tensor([s + [0] * (ws - len(s)) for s in src], device=dev)
        m = torch.tensor([[1] * len(s) + [0] * (ws - len(s)) for s in src], device=dev)
        din = torch.tensor([[2] + t[:-1] + [0] * (wt - len(t)) for t in tgt], device=dev)
        dm = torch.tensor([[1] * len(t) + [0] * (wt - len(t)) for t in tgt], device=dev)
        lab = torch.tensor([t + [-100] * (wt - len(t)) for t in tgt], device=dev)
        with OnGrid(qat):
            logits = model(input_ids=x, attention_mask=m, decoder_input_ids=din, decoder_attention_mask=dm).logits
            loss = torch.nn.functional.cross_entropy(logits.float().view(-1, logits.size(-1)), lab.view(-1), ignore_index=-100)
            loss.backward()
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

report["ft_bf16"], _ = chrf_report("微调后（不投格点）", False)
report["ft_q4grid"], _ = chrf_report("微调后投 Q4_0 格点（≈手机）", True)


# ---------------- 转 GGUF：按原 safetensors 的张量名写回（转换脚本认原始布局），再 --pure 量化
def export(name, grid):
    d = Path(f"/kaggle/tmp/{name}")
    d.mkdir(parents=True, exist_ok=True)
    orig = load_file(wdir / "model.safetensors")
    with OnGrid(grid), torch.no_grad():
        sd = {k: v.detach().float().cpu().clone() for k, v in model.state_dict().items()}
    miss = [k for k in orig if k not in sd]
    log(name, "写回张量", len(orig), "缺", miss[:5])
    out = {k: (sd[k] if k in sd else v.float()).contiguous() for k, v in orig.items()}
    save_file(out, d / "model.safetensors")
    for f in wdir.iterdir():
        if f.name != "model.safetensors" and f.is_file():
            (d / f.name).write_bytes(f.read_bytes())
    return d


qbin = VNX / "build/bin/llama-quantize"
if not qbin.exists():
    sh(f"cmake -S {VNX} -B {VNX}/build -DCMAKE_BUILD_TYPE=Release -DLLAMA_CURL=OFF -DLLAMA_OPENSSL=OFF -DGGML_CUDA=OFF "
       f"-DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF > /dev/null && "
       f"cmake --build {VNX}/build --target llama-quantize -j4 > /dev/null")


def to_gguf(src_dir, stem, types):
    f32 = Path(f"/kaggle/tmp/{stem}-f32.gguf")
    sh(f"python3 {VNX}/convert_hf_to_gguf.py {src_dir} --outtype f32 --outfile {f32} --model-name VoxNexus-MT-0.6B-{stem}")
    for t in types:
        sh(f"{qbin} --pure {f32} {W}/vnx-{stem}-{t.lower()}.gguf {t}")
    f32.unlink()


to_gguf(wdir, "base", ["Q4_0"])
ft_dir = export("ft", grid=qat)
to_gguf(ft_dir, "ft", ["Q4_0", "Q8_0"])
report["minutes"] = round((time.time() - T0) / 60, 1)
(W / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=1))
log("完成", report["minutes"], "分钟")
