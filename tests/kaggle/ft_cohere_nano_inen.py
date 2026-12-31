# R115（12-29，英语线 D-027E）：Cohere Transcribe 2.0 Nano 印度口音微调，只给“英语（印度）”这个语言选项用（选“英语”的不受影响）。
# 由 tests/kaggle/run_kernel.py 推成 Kaggle 脚本笔记本运行；参数写在文件头 FT_ARGS（tests/kaggle/run-train.txt 的 args）。
#
# 为什么是 Nano：App 现用的英语小模型 VoxNexus 24M 只发布了 ONNX/MNN，没有可训练的权重；Nano 有 HF 权重。
#   12-28 实测（云端运行 52284543248）安静时“英语（印度）”已经用 Nano：电话 28.0 / Svarah 9.2 / CV 7.2（VoxNexus 31.3/14.8/15.0）。
# 吸取 12-26 Nano 抗噪微调（nanoen-r1）变差的教训：
#   - 那次标签是 2B 识别结果、目标是合成噪声，真人集反而退步。这次标签用人工转写（equal-ai 训练集），词照人工、大小写和标点照
#     Nano 原版的写法（fuse），不让写法漂
#   - 只训编码器（口音是“听”的本事）+ L2-SP；解码器冻结 → 导出时只换编码器图
#   - 按留出的印度对话（不同 episode）挑模型；母语者朗读（LibriSpeech dev-clean 200 句）只当护栏：变差超过 native_guard 就不用这一轮
#   - 最后在测试包 accent-en（电话验证集 / Svarah / CV 印度口音，训练里一句没有）上原版和微调版各跑一遍，只报数
# 产物（/kaggle/working）：nano-inen/（HF 格式 fp16，挑中才有）、train.log、report.json
#
# 参数（FT_ARGS）：
#   packs      ["…en-inen-v1-part0.tar", "…part1.tar"]（conv-fetch.yml mode=inen-build 打的包）
#   test_pack  accent-en.tar.gz 下载地址（release speech-e2e）
#   smoke      True：每份包抽 600 句、训 40 步、测试包每个语料抽 60 句，验证整条流程
#   lr / l2sp / batch / accum / train_minutes / dev_episodes / max_style_wer / noisy / native_guard / steps
#   hf_extra  [{name, repo, split, dev_split, text, spk, hours, max_s}] 另加 HF 上的印度口音料（r3：TIE_shorts 讲课）
#   native_hours  混几小时 LibriSpeech train.clean.100 一起训（防遗忘）；keep_best_any  护栏没过也存印度对话最好的一轮并跑测试包
import json
import math
import os
import random
import re
import subprocess
import sys
import time
from pathlib import Path

A = FT_ARGS  # noqa: F821
T0 = time.time()
W = Path(os.environ.get("FT_WORK", "/kaggle/working"))
W.mkdir(parents=True, exist_ok=True)
TMP = Path(os.environ.get("FT_TMP", "/kaggle/tmp"))
TMP.mkdir(parents=True, exist_ok=True)
LOCAL = bool(os.environ.get("FT_LOCAL"))   # 本机快测：tests/kaggle/dryrun_nano.py 建随机小模型、合成声音再调用本文件
SR = 16000
SMOKE = bool(A.get("smoke", False))
STUDENT = A.get("student", "CohereLabs/cohere-transcribe-2.0-nano")
LR = float(A.get("lr", 2e-5))
L2SP = float(A.get("l2sp", 1e-3))
BATCH = int(A.get("batch", 8))
ACCUM = int(A.get("accum", 4))
TRAIN_MIN = float(A.get("train_minutes", 180))
NOISY = float(A.get("noisy", 0.25))
GUARD = float(A.get("native_guard", 1.0))
random.seed(20261229)
LOG = open(W / "train.log", "a", buffering=1)


def log(*a):
    s = f"[{(time.time() - T0) / 60:6.1f} 分] " + " ".join(str(x) for x in a)
    print(s, flush=True)
    LOG.write(s + "\n")


def sh(cmd, check=True):
    log("$", cmd)
    r = subprocess.run(cmd, shell=True, capture_output=True, text=True)
    log((r.stdout + r.stderr)[-3000:])
    if check and r.returncode:
        raise SystemExit(f"命令失败：{cmd}")
    return r


log("参数", json.dumps(A, ensure_ascii=False))
if not LOCAL:
    sh("nvidia-smi --query-gpu=name,memory.total --format=csv")
    sh("pip install -q 'transformers==5.27.1' soundfile librosa 'datasets>=3' 2>&1 | tail -3")

import numpy as np  # noqa: E402
import soundfile as sf  # noqa: E402
import torch  # noqa: E402
from transformers import AutoModelForSpeechSeq2Seq, AutoProcessor  # noqa: E402

dev = torch.device("cuda" if torch.cuda.is_available() else "cpu")
if dev.type != "cuda" and not LOCAL:
    sys.exit("没有显卡，停")
HALF = torch.float16 if dev.type == "cuda" else torch.float32
HF_TOKEN = os.environ.get("HF_TOKEN")


def wav(p):
    x, sr = sf.read(p, dtype="float32", always_2d=True)
    x = x[:, 0]
    if sr != SR:
        from scipy import signal
        x = signal.resample_poly(x, SR, sr).astype(np.float32)
    return x


def words(t):
    return re.sub(r"[^a-z0-9' ]", " ", t.lower()).split()


def wer(ref, hyp):
    import difflib
    a, b = words(ref), words(hyp)
    if not a:
        return 1.0
    sm = difflib.SequenceMatcher(a=a, b=b, autojunk=False)
    return sum(max(i2 - i1, j2 - j1) for t, i1, i2, j1, j2 in sm.get_opcodes() if t != "equal") / len(a)


def fuse(ref, hyp):
    """人工文字的词 + 原版 Nano 的大小写和标点（和 ft_cohere_nano_en.fuse 同一做法）：一样的词照抄模型写法，不一样的换成人工的词"""
    import difflib
    toks = [t for t in hyp.split() if words(t)]
    a, b = words(ref), [" ".join(words(t)) for t in toks]
    out = []
    for op, i1, i2, j1, j2 in difflib.SequenceMatcher(a=a, b=b, autojunk=False).get_opcodes():
        seg = toks[j1:j2]
        if seg and j1 == 0 and out and out[-1][-1] not in ".?!" and not re.match(r"I\b", seg[0]):
            seg = [seg[0][:1].lower() + seg[0][1:]] + seg[1:]
        if op == "equal" or (op == "replace" and any(re.search(r"\d", t) for t in seg)):
            out += seg
        elif op in ("replace", "delete"):
            w = [("I" + x[1:]) if x == "i" or x.startswith("i'") else x for x in a[i1:i2]]
            if not out or out[-1][-1] in ".?!":
                w[0] = w[0][:1].upper() + w[0][1:]
            tail = re.search(r"[.,?!]+$", seg[-1]) if seg else None
            out += w[:-1] + [w[-1] + (tail.group(0) if tail else "")]
    t = " ".join(out)
    return t if not t or t[-1] in ".?!" else t.rstrip(",") + "."


# ---------------------------------------------------------------- 1. 训练料、留出的印度对话、母语护栏、测试包
def fetch_tar(u, d):
    d.mkdir(parents=True, exist_ok=True)
    sh(f"cd {TMP} && curl -fsSL --retry 5 -o p.tar '{u}' && tar xf p.tar -C {d} && rm p.tar")


rows = []
if LOCAL:
    rows = json.loads(Path(A["local_data"]).read_text(encoding="utf-8"))
else:
    for k, u in enumerate(A["packs"]):
        d = TMP / f"inen{k}"
        fetch_tar(u, d)
        rs = [json.loads(l_) for l_ in open(d / "manifest.jsonl", encoding="utf-8")]
        if SMOKE:
            rs = random.sample(rs, min(600, len(rs)))
        rows += [dict(path=str(d / x["wav"]), dur=x["dur"], ref=x["text"], spk=x["spk"]) for x in rs]
log(f"训练料 {len(rows)} 句 {sum(r['dur'] for r in rows) / 3600:.1f} 小时，对话 {len({r['spk'] for r in rows})} 段")
eps = sorted({r["spk"] for r in rows})
random.shuffle(eps)
DEV_EPS = set(eps[: max(1, int(A.get("dev_episodes", 12)))])
dev_rows = [r for r in rows if r["spk"] in DEV_EPS]
dev_rows = random.sample(dev_rows, min(500 if not SMOKE else 80, len(dev_rows)))
rows = [r for r in rows if r["spk"] not in DEV_EPS]

native = []
if LOCAL:
    native = json.loads(Path(A["local_native"]).read_text(encoding="utf-8")) if A.get("local_native") else []
else:
    try:
        from datasets import Audio, load_dataset
        ds = load_dataset("openslr/librispeech_asr", "clean", split="validation", streaming=True).cast_column("audio", Audio(sampling_rate=SR))
        for i, r in enumerate(ds):
            if i % 13:
                continue   # 隔着取，别都是同一个人
            native.append((np.asarray(r["audio"]["array"], dtype=np.float32), r["text"].lower().capitalize() + "."))
            if len(native) >= (200 if not SMOKE else 40):
                break
    except Exception as e:
        log("母语护栏集读取失败（不挑护栏，只按印度对话挑）：", type(e).__name__, str(e)[:200])
log(f"留出印度对话 {len(DEV_EPS)} 段 {len(dev_rows)} 句，母语护栏 {len(native)} 句")
# r1（云端运行 52445861400）：印度对话 28.3→23.8 但母语朗读 1.93→3.04，超护栏没出模型 → 混几小时母语朗读一起训（防遗忘的常规做法），
# 它们的标签和印度料一样“人工的词 + 原版写法”；母语句和护栏集不重叠（护栏是 validation，这里取 train.clean.100）
NH = float(A.get("native_hours", 0))
if NH > 0 and not LOCAL:
    try:
        from datasets import Audio, load_dataset
        ds = load_dataset("openslr/librispeech_asr", "clean", split="train.100", streaming=True).cast_column("audio", Audio(sampling_rate=SR))
        (TMP / "ls").mkdir(exist_ok=True)
        tot, n0 = 0.0, len(rows)
        for i, r in enumerate(ds):
            a = np.asarray(r["audio"]["array"], dtype=np.float32)
            if len(a) > 20 * SR:
                continue
            f = TMP / "ls" / f"{i:06d}.flac"
            sf.write(f, a, SR)
            rows.append(dict(path=str(f), dur=len(a) / SR, ref=r["text"].lower(), spk="librispeech"))
            tot += len(a) / SR
            if tot >= (min(NH, 0.1) if SMOKE else NH) * 3600:
                break
        log(f"母语朗读一起训：{len(rows) - n0} 句 {tot / 3600:.1f} 小时")
    except Exception as e:
        log("母语朗读读取失败（只用印度料训）：", type(e).__name__, str(e)[:200])
# r2（12-29）转 App 格式后 2200 段逐句比：电话 27.6→27.0，但 Svarah 9.3→11.4、CV 7.0→10.3——训练料全是窄带电话，编码器往电话音质偏，
# 正常音质下生词、人名丢了 → r3 加正常音质的印度口音（raianand/TIE_shorts：NPTEL 印度老师讲课约 70 小时，16 kHz，每段 25–30 秒，
# 有大小写标点的转写；测试集里没有），它的验证分割另留一栏“印度讲课”，挑模型时和电话对话一起看、自己也不能变差
TIE_DEV = []
for ex in A.get("hf_extra", []) if not LOCAL else []:
    try:
        from datasets import Audio, load_dataset
        d0 = TMP / ex["name"]
        d0.mkdir(exist_ok=True)
        for split, cap in ((ex.get("split", "train"), ex["hours"]), (ex.get("dev_split", "validation"), 0)):
            ds = load_dataset(ex["repo"], split=split, streaming=True).cast_column("audio", Audio(sampling_rate=SR))
            tot, n0 = 0.0, len(rows)
            for i, r in enumerate(ds):
                a = np.asarray(r["audio"]["array"], dtype=np.float32)
                t = " ".join((r.get(ex["text"]) or "").split())
                if not t or not 2 <= len(a) / SR <= float(ex.get("max_s", 30)):
                    continue
                if cap == 0:   # 验证：抽 150 段
                    TIE_DEV.append((a, t))
                    if len(TIE_DEV) >= (150 if not SMOKE else 20):
                        break
                    continue
                f = d0 / f"{split}_{i:06d}.flac"
                sf.write(f, a, SR)
                rows.append(dict(path=str(f), dur=len(a) / SR, ref=t, spk=f"{ex['name']}-{r.get(ex.get('spk', 'Speaker_ID'), i)}"))
                tot += len(a) / SR
                if tot >= (min(cap, 0.2) if SMOKE else cap) * 3600:
                    break
            if cap:
                log(f"{ex['name']}：{len(rows) - n0} 句 {tot / 3600:.1f} 小时")
        log(f"{ex['name']} 验证 {len(TIE_DEV)} 段")
    except Exception as e:
        log(f"{ex.get('name')} 读取失败：", type(e).__name__, str(e)[:200])

test = {}
if not LOCAL and A.get("test_pack"):
    d = TMP / "test"
    d.mkdir(exist_ok=True)
    sh(f"cd {TMP} && curl -fsSL --retry 5 -o t.tgz '{A['test_pack']}' && tar xzf t.tgz -C {d} && rm t.tgz")
    for l_ in open(d / "en/manifest.jsonl", encoding="utf-8"):
        x = json.loads(l_)
        test.setdefault(x["corpus"], []).append((str(d / "en" / x["wav"]), x["text"]))
    if SMOKE:
        test = {k: random.sample(v, min(60, len(v))) for k, v in test.items()}
    log("测试包", {k: len(v) for k, v in test.items()})

# ---------------------------------------------------------------- 2. 原版 Nano 识别一遍：给标签抄写法，也得到“训练前”的数
proc = AutoProcessor.from_pretrained(STUDENT, token=HF_TOKEN)
model = AutoModelForSpeechSeq2Seq.from_pretrained(STUDENT, dtype=torch.float32, token=HF_TOKEN).to(dev)


def train_mode():
    """训练时编码器卷积模块里的 BatchNorm 仍用原版的均值方差（eval）。12-29 冒烟：BatchNorm 跟着训练批次改了统计量（L2-SP 管不到，
    印度电话录音频带窄），训 40 步权重几乎没动、母语朗读 1.95→28.7、CV 印度口音 8.9→72.3；12-26 nanoen-r1 一开始就变差多半也是它"""
    model.train()
    for m in model.modules():
        if isinstance(m, torch.nn.modules.batchnorm._BatchNorm):
            m.eval()


@torch.no_grad()
def transcribe(items, bs=16):
    """items：波形或 wav 路径（路径用到才读）"""
    was = model.training
    model.eval()
    out = [""] * len(items)
    order = list(range(len(items)))
    if items and isinstance(items[0], str):
        order.sort(key=lambda i: os.path.getsize(items[i]))
    for i in range(0, len(order), bs):
        ids = order[i:i + bs]
        arr = [wav(items[j]) if isinstance(items[j], str) else items[j] for j in ids]
        x = proc.apply_transcription_request(audio=arr, language="en", return_tensors="pt", sampling_rate=SR)
        x = {k: (v.to(dev, dtype=HALF) if torch.is_floating_point(v) else v.to(dev)) if torch.is_tensor(v) else v for k, v in x.items()}
        aci = x.pop("audio_chunk_index", None)
        with torch.autocast(dev.type, dtype=HALF, enabled=dev.type == "cuda"):
            g = model.generate(**x, max_new_tokens=256, do_sample=False, num_beams=1)
        txt = proc.decode(g, skip_special_tokens=True, audio_chunk_index=aci) if aci is not None else proc.batch_decode(g, skip_special_tokens=True)
        for j, t in zip(ids, txt):
            out[j] = t.strip()
    if was:
        train_mode()
    return out


def wer_of(pairs, hyps):
    e = sum(wer(t, h) * len(words(t)) for (_, t), h in zip(pairs, hyps))
    return round(100 * e / max(1, sum(len(words(t)) for _, t in pairs)), 2)


hyp0 = transcribe([r["path"] for r in rows])
MAXW = float(A.get("max_style_wer", 0.6))
kept = []
for r, h in zip(rows, hyp0):
    r["w0"] = wer(r["ref"], h)
    if r["w0"] <= MAXW:   # 原版差太多的多是抢话、串音、人工文字对不上，留着会教模型瞎编
        r["label"] = fuse(r["ref"], h) if h else r["ref"]
        kept.append(r)
log(f"原版 Nano 在训练料上平均差 {100 * sum(r['w0'] for r in rows) / max(1, len(rows)):.1f}%；≤{MAXW:.0%} 留下 {len(kept)} 句 "
    f"{sum(r['dur'] for r in kept) / 3600:.1f} 小时；例：", [(r["ref"][:60], r["label"][:60]) for r in kept[:3]])
rows = kept
if len(rows) < BATCH * ACCUM:
    sys.exit("训练料太少，停")
dev_pairs = [(wav(r["path"]), r["ref"]) for r in dev_rows]


def dev_wer(tag):
    rep = {"印度对话": wer_of(dev_pairs, transcribe([x for x, _ in dev_pairs]))}
    if TIE_DEV:
        rep["印度讲课"] = wer_of(TIE_DEV, transcribe([x for x, _ in TIE_DEV], bs=4))
    if native:
        rep["母语朗读"] = wer_of(native, transcribe([x for x, _ in native]))
    log(f"验证（{tag}）", rep)
    return rep


def test_wer(tag):
    rep = {k: wer_of(v, transcribe([p for p, _ in v])) for k, v in test.items()}
    if rep:
        log(f"测试包（{tag}）", rep)
    return rep


report = {"args": A, "rows": len(rows), "base": dev_wer("训练前"), "test_base": test_wer("原版")}

# ---------------------------------------------------------------- 3. 轻度加噪（安静时才用这个模型；吵时 App 仍按原路由）
def rms(x):
    return float(np.sqrt(np.mean(x ** 2) + 1e-12))


def augment(x):
    if random.random() >= NOISY:
        return x * random.uniform(0.2, 1.0)
    n = len(x)
    if random.random() < 0.6:   # 旁边有人说话：别的训练句叠 1–3 句
        z = np.zeros(n, np.float32)
        for _ in range(random.randint(1, 3)):
            y = wav(random.choice(rows)["path"])[:n]
            st = random.randint(0, n - len(y))
            z[st:st + len(y)] += y / (rms(y) + 1e-6)
    else:
        w = np.random.randn(n).astype(np.float32)
        F = np.fft.rfft(w) / (np.arange(n // 2 + 1) + 1) ** random.choice([0.0, 0.5, 1.0])
        z = np.fft.irfft(F, n).astype(np.float32)
    y = x + z * rms(x) / (rms(z) + 1e-9) / (10 ** (random.uniform(5, 20) / 20))
    return (y / (np.abs(y).max() + 1e-6) * random.uniform(0.1, 0.9)).astype(np.float32)


# ---------------------------------------------------------------- 4. 只训编码器 + L2-SP
enc_names = {n for n, _ in model.named_parameters() if re.search(r"(^|\.)encoder\.", n) and ".decoder." not in n}
for n, p in model.named_parameters():
    p.requires_grad = n in enc_names
params = [p for p in model.parameters() if p.requires_grad]
init = [p.detach().clone() for p in params]
log(f"可训练参数 {sum(p.numel() for p in params) / 1e6:.1f}M / 总 {sum(p.numel() for p in model.parameters()) / 1e6:.1f}M")
if not params:
    sys.exit("没找到编码器参数，参数名变了，停")


def prompts_for(texts):
    conv_ = [[{"role": "user", "content": [{"type": "audio", "audio": "x"}, {"type": "text", "language": "en", "transcript_mode": "verbatim"}]},
              {"role": "assistant", "content": t}] for t in texts]
    try:
        out = proc.apply_chat_template(conv_, tokenize=False, add_generation_prompt=False)
        if all(t in o and "'type'" not in o and '"type"' not in o for t, o in zip(texts, out)):
            return out
    except Exception as e:
        log("对话模板带转写失败，用退路：", str(e)[:200])
    gen = proc.apply_transcription_request(audio=[np.zeros(SR, np.float32)] * len(texts), language="en", tokenize=False)
    return [g + t + proc.tokenizer.eos_token for g, t in zip(gen, texts)]


def ok(rep):
    return ("母语朗读" not in rep or rep["母语朗读"] <= report["base"]["母语朗读"] + GUARD) and \
        ("印度讲课" not in rep or rep["印度讲课"] <= report["base"]["印度讲课"])


def score(rep):
    return rep["印度对话"] + rep.get("印度讲课", 0.0)


opt = torch.optim.AdamW(params, lr=LR, weight_decay=0.0)
steps_total = int(A["steps"]) if A.get("steps") else 40 if SMOKE else max(50, int(len(rows) * 1.5 / (BATCH * ACCUM)))
sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / 100) * 0.5 * (1 + math.cos(math.pi * min(1.0, s / steps_total))))
scaler = torch.amp.GradScaler(dev.type, enabled=dev.type == "cuda")
train_mode()
deadline = T0 + TRAIN_MIN * 60 if not SMOKE else time.time() + 900
best = (None, report["base"], -1)
loose = (None, report["base"], -1)   # 不看护栏、只看印度对话最好的一轮
step, i = 0, 0
random.shuffle(rows)
eval_every = max(1, steps_total // 2) if SMOKE else max(100, steps_total // 8)
while step < steps_total and time.time() < deadline:
    opt.zero_grad(set_to_none=True)
    for _ in range(ACCUM):
        batch = [rows[(i + j) % len(rows)] for j in range(BATCH)]
        i += BATCH
        x = proc(audio=[augment(wav(r["path"])) for r in batch], text=prompts_for([r["label"] for r in batch]),
                 output_labels=True, return_tensors="pt", sampling_rate=SR)
        if step == 0 and i == BATCH:   # 训练标签必须正好是转写 + 结束符
            for r0, lab in zip(batch, x["labels"]):
                ids = lab[lab != -100].tolist()
                got = proc.tokenizer.decode(ids, skip_special_tokens=True).strip()
                if words(got) != words(r0["label"]) or not ids or ids[-1] != proc.tokenizer.eos_token_id:
                    sys.exit(f"训练标签不对：想要 {r0['label'][:80]!r}，拼出来 {got[:80]!r}，结尾 {ids[-3:]}")
            log("训练标签核对通过，例：", got[:80])
        x = {k: v.to(dev) for k, v in x.items() if torch.is_tensor(v)}
        with torch.autocast(dev.type, dtype=torch.float16 if dev.type == "cuda" else torch.bfloat16):
            loss = model(**x).loss / ACCUM
        scaler.scale(loss).backward()
    reg = sum(((p - q) ** 2).sum() for p, q in zip(params, init)) * L2SP
    scaler.scale(reg).backward()
    scaler.unscale_(opt)
    torch.nn.utils.clip_grad_norm_(params, 1.0)
    scaler.step(opt)
    scaler.update()
    sched.step()
    step += 1
    if step % 20 == 0:
        log(f"第 {step}/{steps_total} 步 loss {loss.item() * ACCUM:.3f} L2SP {reg.item():.4f}")
    if step % eval_every == 0 or step == steps_total:
        rep = dev_wer(f"第 {step} 步")
        report.setdefault("evals", []).append([step, rep])
        if score(rep) < score(loose[1]) and A.get("keep_best_any"):
            loose = ({n: p.detach().to("cpu", copy=True) for n, p in model.named_parameters() if p.requires_grad}, rep, step)
        if ok(rep) and score(rep) < score(best[1]):
            best = ({n: p.detach().to("cpu", copy=True) for n, p in model.named_parameters() if p.requires_grad}, rep, step)
            log("目前最好", step, rep)

report["best_step"], report["best"] = best[2], best[1]
if best[0] is None and A.get("keep_best_any") and loose[0] is not None:
    # 母语护栏没过但印度对话确实变好：也存下来并跑测试包，标 guard_ok=false，由人看全量数字再定（“英语（印度）”只给选了它的人用）
    best = loose
    report["best_step"], report["best"], report["guard_ok"] = best[2], best[1], False
    log("母语护栏没过，按 keep_best_any 存印度对话最好的一轮", best[2], best[1])
if best[0] is None and SMOKE:
    best = ({n: p.detach().to("cpu", copy=True) for n, p in model.named_parameters() if p.requires_grad}, best[1], step)
    log("冒烟：没变好也存，只为验证保存")
if best[0] is None:
    log("没有一轮在母语护栏内让留出的印度对话变好 → 不出新模型")
else:
    with torch.no_grad():
        for n, p in model.named_parameters():
            if n in best[0]:
                p.copy_(best[0][n])
    report["test_ft"] = test_wer(f"微调版（第 {best[2]} 步）")
    out = W / "nano-inen"
    model.half().save_pretrained(out)
    proc.save_pretrained(out)
    log("已存", out)
report["minutes"] = round((time.time() - T0) / 60, 1)
(W / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=1))
log("完成", json.dumps({k: report.get(k) for k in ("base", "best", "best_step", "test_base", "test_ft", "minutes")}, ensure_ascii=False))
