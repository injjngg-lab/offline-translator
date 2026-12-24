# D-011E（英语线慢项，等 Kaggle 显卡）：Cohere Transcribe 2.0 Nano（456M）英语远讲/带噪微调，大号 2B 当老师。
# 由 tests/kaggle/run_kernel.py 推成 Kaggle 脚本笔记本运行；参数写在文件头 FT_ARGS（tests/kaggle/run-train.txt 的 args）。
#
# 为什么是 Nano：快速档吵的时候默认用大号 2B（用户 12-24 选“继续用大号”，另有“更快”选项用 Nano）。同批测试 Nano 外放/嘈杂比大号
#   高约 5.5 点、但快 2.6 倍。把 Nano 在吵/远的录音上往 2B 拉近，“更快”选项就不用多牺牲准确，韩语两档 Nano 也一起受益。
# 吸取 Parakeet 110M 两次微调变差的教训（D-001E，roadmap “微调查因”）：
#   r1 用人工参考 → 被 AMI 说法带偏、忘了原本事；r2 自蒸馏全模型 lr 2e-5 → 仍普遍小退。这次：
#   1. 标签 = 2B 在干净音频上的识别结果（写法、标点和 App 现在看到的一致；2B 和数据集参考差太多的句子丢掉，两边都不可信）
#   2. 只训编码器（抗噪是“听”的本事），解码器冻结 → 写法不漂；再加 L2-SP（往原权重拉），少忘
#   3. 训练时“干净 / 吵 / 远讲 / 外放”在线随机加，每轮不同；干净占 30% 保住安静
#   4. 验证分干净、吵两栏，干净只要变差超过 0.3 点就不用这一轮（DASH/CR-CTC 的“别让干净退步”约束的简化版）
# 产物（kout/）：nano-ft/（HF 格式 fp16）、sherpa 导出的 onnx（找得到导出脚本时）、train.log、report.json
#
# 参数（FT_ARGS）：
#   smoke        True：每个数据集只读 0.2 小时、训 40 步，验证整条流程（装包、老师标注、训练、保存、导出）
#   hours        {"ami": 15, "ps": 15, "vp": 10}：训练语音（只用训练集；测试集的噪声库整库排除，见 noise_exclude.txt）
#   lr / l2sp / batch / accum / train_minutes / max_teacher_wer
#   student / teacher  HF 模型名（默认 CohereLabs/cohere-transcribe-2.0-nano / CohereLabs/cohere-transcribe-2.0）
import glob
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
SR = 16000
SMOKE = bool(A.get("smoke", False))
HOURS = A.get("hours", {"ami": 15, "ps": 15, "vp": 10})
STUDENT = A.get("student", "CohereLabs/cohere-transcribe-2.0-nano")
TEACHER = A.get("teacher", "CohereLabs/cohere-transcribe-2.0")
LR = float(A.get("lr", 3e-5))
L2SP = float(A.get("l2sp", 1e-3))
BATCH = int(A.get("batch", 8))
ACCUM = int(A.get("accum", 4))
TRAIN_MIN = float(A.get("train_minutes", 210))
MAX_TW = float(A.get("max_teacher_wer", 0.25))
random.seed(20261226)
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
RIR_DL = subprocess.Popen(   # OpenSLR 28（冲激响应 + 点声源噪声），开头后台下
    f"cd {W} && for u in https://us.openslr.org https://openslr.elda.org https://www.openslr.org; do "
    f"curl -fsSL --retry 2 --connect-timeout 20 -o rirs.zip.part $u/resources/28/rirs_noises.zip && mv rirs.zip.part rirs.zip && break; done",
    shell=True)
sh("nvidia-smi --query-gpu=name,memory.total --format=csv")
sh("pip install -q 'transformers==5.27.1' soundfile librosa 'datasets>=3' torchaudio 2>&1 | tail -3")

import numpy as np  # noqa: E402
import soundfile as sf  # noqa: E402
import torch  # noqa: E402
from scipy import signal  # noqa: E402
from datasets import Audio, load_dataset  # noqa: E402
from transformers import AutoModelForSpeechSeq2Seq, AutoProcessor  # noqa: E402

dev = torch.device("cuda")
HF_TOKEN = os.environ.get("HF_TOKEN")   # 模型若要先同意条款，kaggle 密钥里放 HF_TOKEN

# ---------------------------------------------------------------- 1. 训练语音（只用 train 分割）
CLEAN = W / "clean"
CLEAN.mkdir(exist_ok=True)


def take(name, repo, cfg, split, text_key, hours, min_s=1.5, max_s=20.0):
    hours = min(hours, 0.2) if SMOKE else hours
    ds = load_dataset(repo, cfg, split=split, streaming=True).cast_column("audio", Audio(sampling_rate=SR))
    rows, tot = [], 0.0
    for i, r in enumerate(ds):
        t = (r.get(text_key) or "").strip()
        a = np.asarray(r["audio"]["array"], dtype=np.float32)
        d = len(a) / SR
        if not t or d < min_s or d > max_s or len(t.split()) < 3:
            continue
        f = CLEAN / f"{name}_{i:07d}.wav"
        sf.write(f, a, SR)
        rows.append(dict(path=str(f), dur=d, ref=t, src=name))
        tot += d
        if tot >= hours * 3600:
            break
    log(f"{name}: {len(rows)} 句 {tot / 3600:.1f} 小时")
    return rows


def take_safe(a):
    try:
        return take(*a, HOURS[a[0]])
    except Exception as e:  # 某个数据集读不了不拖垮整次训练
        log(f"{a[0]} 读取失败：{type(e).__name__}: {str(e)[:300]}")
        return []


from concurrent.futures import ThreadPoolExecutor  # noqa: E402

SRCS = [a for a in (("ami", "edinburghcstr/ami", "ihm", "train", "text"),
                    ("ps", "MLCommons/peoples_speech", "clean", "train", "text"),
                    ("vp", "facebook/voxpopuli", "en", "train", "raw_text")) if HOURS.get(a[0], 0) > 0]
data = []
with ThreadPoolExecutor(len(SRCS)) as ex:
    for rows in ex.map(take_safe, SRCS):
        data += rows
if len(data) < 40:
    sys.exit("训练语音太少，停")
random.shuffle(data)


def wav(p):
    return sf.read(p, dtype="float32")[0]


def words(t):
    return re.sub(r"[^a-z0-9' ]", " ", t.lower()).split()


def wer(ref, hyp):
    import difflib
    a, b = words(ref), words(hyp)
    if not a:
        return 1.0
    sm = difflib.SequenceMatcher(a=a, b=b, autojunk=False)
    return sum(max(i2 - i1, j2 - j1) for t, i1, i2, j1, j2 in sm.get_opcodes() if t != "equal") / len(a)


# ---------------------------------------------------------------- 2. 老师（2B）在干净音频上标注
proc = AutoProcessor.from_pretrained(STUDENT, token=HF_TOKEN)


@torch.no_grad()
def transcribe(model, p, arrays, bs=16):
    out = []
    for i in range(0, len(arrays), bs):
        x = p.apply_transcription_request(audio=arrays[i:i + bs], language="en", return_tensors="pt", sampling_rate=SR)
        x = {k: (v.to(dev, dtype=model.dtype) if torch.is_floating_point(v) else v.to(dev)) if torch.is_tensor(v) else v
             for k, v in x.items()}
        aci = x.pop("audio_chunk_index", None)
        g = model.generate(**x, max_new_tokens=256, do_sample=False, num_beams=1)
        out += p.decode(g, skip_special_tokens=True, audio_chunk_index=aci) if aci is not None else p.batch_decode(g, skip_special_tokens=True)
    return [o.strip() for o in out]


tproc = AutoProcessor.from_pretrained(TEACHER, token=HF_TOKEN)
teacher = AutoModelForSpeechSeq2Seq.from_pretrained(TEACHER, torch_dtype=torch.float16, token=HF_TOKEN).to(dev).eval()
labels = transcribe(teacher, tproc, [wav(r["path"]) for r in data])
kept = []
for r, h in zip(data, labels):
    r["label"] = h
    r["twer"] = wer(r["ref"], h)
    if h and r["twer"] <= MAX_TW:
        kept.append(r)
log(f"老师标注：{len(data)} 句，和参考差 ≤{MAX_TW:.0%} 留下 {len(kept)}；例：", [(r["ref"][:50], r["label"][:50]) for r in data[:3]])
del teacher
torch.cuda.empty_cache()
data = kept

# ---------------------------------------------------------------- 3. 在线加噪：干净 / 吵 / 远讲 / 外放
def fetch_openslr28():
    d = W / "RIRS_NOISES"
    if not d.exists():
        RIR_DL.wait()
        if (W / "rirs.zip").exists():
            sh(f"cd {W} && unzip -q rirs.zip && rm rirs.zip")
    rirs = glob.glob(str(d / "simulated_rirs/*/*/*.wav")) + glob.glob(str(d / "real_rirs_isotropic_noises/*rir*.wav"))
    real = [f for f in rirs if "real_rirs" in f]
    noises = glob.glob(str(d / "pointsource_noises/*.wav"))
    log(f"OpenSLR 28：冲激响应 {len(rirs)}（真实 {len(real)}），点声源噪声 {len(noises)}")
    return rirs, real, noises


RIRS, REAL_RIRS, NOISES = fetch_openslr28()
_cache = {}


def load(f):
    if f not in _cache:
        x, sr = sf.read(f, dtype="float32", always_2d=True)
        x = x[:, 0]
        if sr != SR:
            x = signal.resample_poly(x, SR, sr).astype(np.float32)
        if len(_cache) > 4000:
            _cache.clear()
        _cache[f] = x
    return _cache[f]


def rms(x):
    return float(np.sqrt(np.mean(x ** 2) + 1e-12))


def babble(n):
    z = np.zeros(n, np.float32)
    for _ in range(random.randint(3, 7)):
        y = load(random.choice(data)["path"])
        st = random.randint(0, max(0, n - len(y)))
        y = y[: n - st]
        z[st:st + len(y)] += y / (rms(y) + 1e-6)
    return z


def noise(n):
    k = random.random()
    if k < 0.45 and NOISES:
        z = load(random.choice(NOISES))
    elif k < 0.85:
        z = babble(n)      # 餐厅/商场/车站最难的是人声嘈杂
    else:
        w = np.random.randn(n).astype(np.float32)
        F = np.fft.rfft(w)
        F = F / (np.arange(len(F)) + 1) ** random.choice([0.5, 1.0])
        z = np.fft.irfft(F, n).astype(np.float32)
    if len(z) < n:
        z = np.tile(z, n // max(len(z), 1) + 1)
    st = random.randint(0, len(z) - n)
    return z[st:st + n]


def conv(x, pool, keep_direct):
    if not pool:
        return x
    h = load(random.choice(pool))[: int(0.9 * SR)].copy()
    h /= np.abs(h).max() + 1e-9
    if not keep_direct:   # 远讲：削弱直达声，混响占比高（桌对面 1–2 米）
        pk = int(np.argmax(np.abs(h)))
        h[max(0, pk - 40): pk + 40] *= random.uniform(0.3, 0.7)
    y = signal.fftconvolve(x, h)[: len(x)]
    return (y * rms(x) / (rms(y) + 1e-9)).astype(np.float32)


def mix(y, snr):
    z = noise(len(y))
    return y + z * rms(y) / (rms(z) + 1e-9) / (10 ** (snr / 20))


def augment(x):
    k = random.random()
    if k < 0.30:
        y, tag = x, "clean"
    elif k < 0.60:
        y, tag = mix(conv(x, RIRS, True) if random.random() < 0.4 else x, random.uniform(-2, 20)), "noisy"
    elif k < 0.85:
        y, tag = mix(conv(x, REAL_RIRS or RIRS, False), random.uniform(0, 18)), "far"
    else:
        lo, hi = random.uniform(250, 450), random.uniform(5000, 7500)
        b, a = signal.butter(4, [lo / (SR / 2), hi / (SR / 2)], btype="band")
        y = signal.lfilter(b, a, x)
        g = random.uniform(1.5, 4.0)
        y = np.tanh(g * y / (np.abs(y).max() + 1e-9)) / math.tanh(g)
        y, tag = mix(conv(y.astype(np.float32), RIRS, True), random.uniform(10, 24)), "phone"
    y = y / (np.abs(y).max() + 1e-6) * random.uniform(0.05, 0.9)   # 也练小声（App 前面有自动放大，但放大前就小的录音也常见）
    return y.astype(np.float32), tag


# 验证集：从训练语音里留 240 句（同源不同句），各做一份干净、一份吵/远讲（固定种子，前后可比）
devset, data = data[:240], data[240:]
rs = random.getstate()
random.seed(7)
dev_clean = [(wav(r["path"]), r["label"]) for r in devset]
dev_noisy = [(augment(wav(r["path"]))[0], r["label"]) for r in devset]
random.setstate(rs)

# ---------------------------------------------------------------- 4. 学生（Nano）：只训编码器 + L2-SP
model = AutoModelForSpeechSeq2Seq.from_pretrained(STUDENT, torch_dtype=torch.float32, token=HF_TOKEN).to(dev)
enc_names = [n for n, _ in model.named_parameters() if re.search(r"(^|\.)encoder\.", n) and ".decoder." not in n]
for n, p in model.named_parameters():
    p.requires_grad = n in set(enc_names)
params = [p for p in model.parameters() if p.requires_grad]
init = [p.detach().clone() for p in params]
log(f"可训练参数 {sum(p.numel() for p in params) / 1e6:.1f}M / 总 {sum(p.numel() for p in model.parameters()) / 1e6:.1f}M")
if not params:
    sys.exit("没找到编码器参数，参数名变了，停（看 train.log 里的模型结构）")


def dev_wer(tag):
    model.eval()
    rep = {}
    for nm, rows in (("干净", dev_clean), ("吵/远", dev_noisy)):
        hy = transcribe(model, proc, [x for x, _ in rows])
        e = sum(wer(t, h) * len(words(t)) for (_, t), h in zip(rows, hy))
        rep[nm] = round(100 * e / max(1, sum(len(words(t)) for _, t in rows)), 2)
    log(f"验证（{tag}）", rep)
    model.train()
    return rep


def prompts_for(texts):
    """带转写的解码提示：优先用对话模板的 assistant 轮；模板不认就退回“生成提示 + 转写 + 结束符”"""
    try:
        conv_ = [[{"role": "user", "content": [{"type": "audio", "audio": "x"}, {"type": "text", "language": "en", "transcript_mode": "verbatim"}]},
                  {"role": "assistant", "content": [{"type": "text", "text": t}]}] for t in texts]
        out = proc.apply_chat_template(conv_, tokenize=False, add_generation_prompt=False)
        if all(t in o for t, o in zip(texts, out)):
            return out
    except Exception as e:
        log("对话模板带转写失败，用退路：", str(e)[:200])
    gen = proc.apply_transcription_request(audio=[np.zeros(SR, np.float32)] * len(texts), language="en", tokenize=False)
    return [g + t + proc.tokenizer.eos_token for g, t in zip(gen, texts)]


report = {"args": A, "rows": len(data), "base": dev_wer("训练前")}
opt = torch.optim.AdamW(params, lr=LR, weight_decay=0.0)
steps_total = 40 if SMOKE else max(50, int(len(data) * 1.0 / (BATCH * ACCUM)))
sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / 100) * 0.5 * (1 + math.cos(math.pi * min(1.0, s / steps_total))))
scaler = torch.amp.GradScaler("cuda")
model.train()
deadline = T0 + (TRAIN_MIN + 25) * 60 if not SMOKE else time.time() + 900
best = (None, report["base"], -1)
step, i, tags = 0, 0, {}
eval_every = 20 if SMOKE else max(100, steps_total // 6)
while step < steps_total and time.time() < deadline:
    opt.zero_grad(set_to_none=True)
    for _ in range(ACCUM):
        batch = [data[(i + j) % len(data)] for j in range(BATCH)]
        i += BATCH
        auds = []
        for r in batch:
            y, tag = augment(wav(r["path"]))
            auds.append(y)
            tags[tag] = tags.get(tag, 0) + 1
        x = proc(audio=auds, text=prompts_for([r["label"] for r in batch]), output_labels=True, return_tensors="pt", sampling_rate=SR)
        x = {k: v.to(dev) for k, v in x.items() if torch.is_tensor(v)}
        with torch.autocast("cuda", dtype=torch.float16):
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
        log(f"第 {step}/{steps_total} 步 loss {loss.item() * ACCUM:.3f} L2SP {reg.item():.4f} 加噪分布 {tags}")
    if step % eval_every == 0 or step == steps_total:
        rep = dev_wer(f"第 {step} 步")
        report.setdefault("evals", []).append([step, rep])
        ok_clean = rep["干净"] <= report["base"]["干净"] + 0.3
        if ok_clean and rep["吵/远"] < best[1]["吵/远"]:
            best = ({n: p.detach().to("cpu", copy=True) for n, p in model.named_parameters() if p.requires_grad}, rep, step)
            log("目前最好", step, rep)

report["best_step"] = best[2]
report["best"] = best[1]
if best[0] is None:
    log("没有一轮在“干净不退步”的前提下让吵/远变好 → 不出新模型")
else:
    with torch.no_grad():
        for n, p in model.named_parameters():
            if n in best[0]:
                p.copy_(best[0][n])
    out = W / "nano-ft"
    model.half().save_pretrained(out)
    proc.save_pretrained(out)
    log("已存", out)
    # 导出成 sherpa-onnx 能读的 onnx（App 用 sherpa）：找 sherpa-onnx 仓库里的 Cohere 导出脚本，找不到就只留 HF 权重
    r = sh("git clone -q --depth 1 --branch v2.0.4 https://github.com/k2-fsa/sherpa-onnx.git /kaggle/tmp/sherpa 2>&1; "
           "ls /kaggle/tmp/sherpa/scripts | grep -i cohere", check=False)
    cands = glob.glob("/kaggle/tmp/sherpa/scripts/*cohere*/*.py")
    report["export_scripts"] = cands
    log("sherpa 导出脚本候选", cands)
    for c in cands:
        if re.search(r"export", Path(c).name):
            e = sh(f"cd {Path(c).parent} && pip install -q onnx onnxruntime 2>&1 | tail -1; python3 {Path(c).name} --help 2>&1 | head -40", check=False)
            report.setdefault("export_help", {})[c] = (e.stdout + e.stderr)[-2000:]
report["minutes"] = round((time.time() - T0) / 60, 1)
(W / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=1))
log("完成", json.dumps({k: report[k] for k in ("base", "best", "best_step", "minutes")}, ensure_ascii=False))
