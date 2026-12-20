# D-001E（12-20 英语专项，快速档）：在 Kaggle 免费显卡上给 NVIDIA Parakeet（NeMo）做英语带噪 + 口语微调。
# 由 tests/kaggle/run_kernel.py 把本文件推成 Kaggle 脚本笔记本运行；参数由推送脚本写在文件最前面的 FT_ARGS（本地调试可放 ft_args.json）。
#
# 做法（取舍见 roadmap §六 “D-001E 英语专项”）：
#  1. 训练语音（只用训练集，和测试集不重叠）：AMI 近讲 train（多人会议口语）、People's Speech clean train（各种自由说话）、
#     VoxPopuli en train（欧洲议会即兴发言，自带标点大小写）。各取若干小时。
#  2. 标点大小写：AMI / People's Speech 的参考是全小写无标点，直接训会把模型的标点大小写训没（翻译要靠标点断句）→
#     先用原模型识别干净音频，按词对齐把识别结果里的大小写和标点“搬”到参考词上（对不上的词保持原样）。
#  3. 加噪声（测试集用的 noise-bank 语料整库排除，见 tests/kaggle/noise_exclude.txt）：OpenSLR 28 的房间冲激响应
#     和点声源噪声、训练集里别的句子叠出来的人声嘈杂、合成粉红/褐色噪声；另模拟“对方手机外放”（带通 + 轻削波 + 混响 + 底噪）。
#     每句按概率：干净 30%、噪声 0–20 dB（+混响）45%、外放 25%。
#  4. 微调：学习率 1e-4（小，免得忘掉原来的本事）、fp16、按时长限时训练；保存 .nemo 到输出目录。
import glob
import io
import json
import math
import os
import random
import re
import subprocess
import sys
import tarfile
import time
import zipfile
from pathlib import Path

T0 = time.time()
A = dict(globals().get("FT_ARGS") or {})   # run_kernel.py 推送时在文件最前面写 FT_ARGS = {...}
for p in ("/kaggle/src/ft_args.json", "ft_args.json"):
    if not A and os.path.exists(p):
        A = json.load(open(p))
BASE = A.get("base", "nvidia/parakeet-tdt_ctc-110m")
HOURS = A.get("hours", {"ami": 20, "ps": 20, "vp": 12})   # 约 50 小时：三个数据集并行流式读约 1 小时，训练 3 小时左右
TRAIN_MIN = float(A.get("train_minutes", 200))
SMOKE = bool(A.get("smoke", False))
LR = float(A.get("lr", 5e-5))   # 小学习率 + 余弦退火，少忘原来的本事
BATCH = int(A.get("batch", 16))
OUT = Path("/kaggle/working")
W = Path("/kaggle/tmp" if os.path.isdir("/kaggle") else "/tmp/ftw")
W.mkdir(parents=True, exist_ok=True)
SR = 16000
random.seed(20261220)


def log(*a):
    print(f"[{(time.time() - T0) / 60:6.1f} 分]", *a, flush=True)


def sh(cmd):
    log("$", cmd)
    subprocess.run(cmd, shell=True, check=True)


log("参数", json.dumps(A, ensure_ascii=False))
# OpenSLR 28（1.3 GB）从主站下要 25 分钟（12-20 冒烟），开头就在后台下，和装包、读数据同时进行；先试镜像
RIR_ZIP = W / "rirs.zip"
RIR_DL = subprocess.Popen(
    f"cd {W} && for u in https://us.openslr.org https://openslr.elda.org https://www.openslr.org; do "
    f"curl -fsSL --retry 2 --connect-timeout 20 -o rirs.zip.part $u/resources/28/rirs_noises.zip && mv rirs.zip.part rirs.zip && break; done",
    shell=True)
sh("nvidia-smi --query-gpu=name,memory.total --format=csv")
sh("pip install -q 'nemo_toolkit[asr]==2.7.3' soundfile librosa 'datasets>=3' 2>&1 | tail -3")
# 12-20 冒烟踩坑：装 NeMo 会把 protobuf 降到 5.x，Kaggle 自带的 google-cloud 包要 ≥6.33.5，transcribe 时 smart_open 导入它就崩
sh("pip install -q -U 'protobuf>=6.33.5' 2>&1 | tail -2")

import numpy as np  # noqa: E402
import soundfile as sf  # noqa: E402
from scipy import signal  # noqa: E402
from datasets import load_dataset, Audio  # noqa: E402

# ---------------------------------------------------------------- 1. 训练语音
CLEAN = W / "clean"
CLEAN.mkdir(exist_ok=True)


def take(name, repo, cfg, split, text_key, hours, min_s=1.5, max_s=18.0):
    """流式读 HF 数据集，存 16k wav，直到凑够 hours 小时"""
    if SMOKE:
        hours = min(hours, 0.3)
    ds = load_dataset(repo, cfg, split=split, streaming=True).cast_column("audio", Audio(sampling_rate=SR))
    rows, tot = [], 0.0
    for i, r in enumerate(ds):
        t = (r.get(text_key) or "").strip()
        a = r["audio"]["array"]
        d = len(a) / SR
        if not t or d < min_s or d > max_s:
            continue
        if name == "ps" and re.search(r"\b(uh|um)\b", t) is None and len(t.split()) < 3:
            continue
        f = CLEAN / f"{name}_{i:07d}.wav"
        sf.write(f, np.asarray(a, dtype=np.float32), SR)
        rows.append(dict(audio_filepath=str(f), duration=d, text=t, src=name))
        tot += d
        if tot >= hours * 3600:
            break
    log(f"{name}: {len(rows)} 句 {tot / 3600:.1f} 小时")
    return rows


def take_safe(args):
    try:   # 某个数据集读不了（下线、改格式）不拖垮整次训练
        return take(*args, HOURS[args[0]])
    except Exception as e:
        log(f"{args[0]} 读取失败：{type(e).__name__}: {str(e)[:300]}")
        return []


from concurrent.futures import ThreadPoolExecutor  # noqa: E402

SRCS = [a for a in (("ami", "edinburghcstr/ami", "ihm", "train", "text"),
                    ("ps", "MLCommons/peoples_speech", "clean", "train", "text"),
                    ("vp", "facebook/voxpopuli", "en", "train", "raw_text")) if HOURS.get(a[0], 0) > 0]
data = []
with ThreadPoolExecutor(len(SRCS)) as ex:   # 冒烟时串行读 0.9 小时用了 2.1 分钟，三个并行读省时间
    for rows in ex.map(take_safe, SRCS):
        data += rows
if len(data) < 50:
    sys.exit("训练语音太少，停")
random.shuffle(data)

# ---------------------------------------------------------------- 2. 标点大小写搬到参考上
import nemo.collections.asr as nemo_asr  # noqa: E402
import torch  # noqa: E402

model = nemo_asr.models.ASRModel.from_pretrained(BASE)
model.eval().cuda()


def transfer_pnc(ref, hyp):
    """参考词序列不变，大小写/标点按对齐照抄识别结果；参考本来就有大写或标点（VoxPopuli）就不动"""
    if re.search(r"[A-Z]", ref) and re.search(r"[.,?!]", ref):
        return ref
    import difflib
    rw = ref.split()
    hw = hyp.split()
    key = lambda w: re.sub(r"[^a-z0-9']", "", w.lower())
    sm = difflib.SequenceMatcher(a=[key(w) for w in rw], b=[key(w) for w in hw], autojunk=False)
    out = [w.lower() for w in rw]
    for tag, i1, i2, j1, j2 in sm.get_opcodes():
        if tag == "equal":
            for k in range(i2 - i1):
                out[i1 + k] = hw[j1 + k]
    s = " ".join(out)
    if s and s[0].islower():
        s = s[0].upper() + s[1:]
    if s and s[-1] not in ".?!":
        s += "."
    s = re.sub(r"\bi\b", "I", s)
    return s


# label=self（12-20 r1 教训）：r1 用人工参考训，AMI 大幅变好（20.9→12.7）但其他来源全变差（covost 10.8→14.1、
# svarah 20.0→26.6），是被 AMI 的说法/口头禅带偏 + 忘了原来的本事。改成“自蒸馏”：标签 = 原模型在干净音频上的识别结果，
# 只让模型学“吵了也照样认出干净时认得出的字”，不改它的说话风格和写法。
LABEL = A.get("label", "ref")
if LABEL == "self":
    need = list(data)
else:
    need = [r for r in data if not (re.search(r"[A-Z]", r["text"]) and re.search(r"[.,?!]", r["text"]))]
log(f"要补标点大小写 {len(need)} 句")
with torch.no_grad():
    for i in range(0, len(need), 64):
        b = need[i:i + 64]
        hy = model.transcribe([r["audio_filepath"] for r in b], batch_size=32, verbose=False)
        hy = [h.text if hasattr(h, "text") else str(h) for h in (hy[0] if isinstance(hy, tuple) else hy)]
        for r, h in zip(b, hy):
            r["text"] = h.strip() if LABEL == "self" else transfer_pnc(r["text"], h)
if LABEL == "self":
    data = [r for r in data if len(r["text"].split()) >= 2]   # 原模型几乎没认出字的句子不要
log("示例：", [r["text"] for r in need[:5]])

# ---------------------------------------------------------------- 3. 加噪声 / 外放 / 混响
def fetch_openslr28():
    d = W / "RIRS_NOISES"
    if not d.exists():
        RIR_DL.wait()
        log("OpenSLR 28 下载结束", RIR_ZIP.exists())
        if RIR_ZIP.exists():
            sh(f"cd {W} && unzip -q rirs.zip && rm rirs.zip")
    rirs = glob.glob(str(d / "simulated_rirs/*/*/*.wav")) + glob.glob(str(d / "real_rirs_isotropic_noises/*rir*.wav"))
    noises = glob.glob(str(d / "pointsource_noises/*.wav"))
    log(f"OpenSLR 28：冲激响应 {len(rirs)}，点声源噪声 {len(noises)}")
    return rirs, noises


RIRS, NOISES = fetch_openslr28()
_cache = {}


def load(f):
    if f not in _cache:
        x, sr = sf.read(f, dtype="float32", always_2d=True)
        x = x[:, 0]
        if sr != SR:
            x = signal.resample_poly(x, SR, sr).astype(np.float32)
        if len(_cache) < 3000:
            _cache[f] = x
        return x
    return _cache[f]


def rms(x):
    return float(np.sqrt(np.mean(x ** 2) + 1e-12))


def colored(n, kind):
    w = np.random.randn(n).astype(np.float32)
    F = np.fft.rfft(w)
    f = np.arange(len(F)) + 1
    F = F / (np.sqrt(f) if kind == "pink" else f)
    return np.fft.irfft(F, n).astype(np.float32)


def noise_like(n, pool):
    k = random.random()
    if k < 0.45 and NOISES:
        z = load(random.choice(NOISES))
    elif k < 0.75:   # 人声嘈杂：叠 3–6 句别的训练语音
        z = np.zeros(n, np.float32)
        for _ in range(random.randint(3, 6)):
            y = load(random.choice(pool)["audio_filepath"])
            st = random.randint(0, max(0, n - len(y)))
            y = y[:n - st]
            z[st:st + len(y)] += y / (rms(y) + 1e-6)
    else:
        z = colored(n, random.choice(["pink", "brown"]))
    if len(z) < n:
        z = np.tile(z, n // max(len(z), 1) + 1)
    st = random.randint(0, len(z) - n)
    return z[st:st + n]


def reverb(x):
    if not RIRS:
        return x
    h = load(random.choice(RIRS))
    h = h[: int(0.8 * SR)]
    h = h / (np.abs(h).max() + 1e-9)
    y = signal.fftconvolve(x, h)[: len(x)]
    return (y * rms(x) / (rms(y) + 1e-9)).astype(np.float32)


def phone_play(x):
    lo, hi = random.uniform(250, 450), random.uniform(5500, 7500)
    b, a = signal.butter(4, [lo / (SR / 2), hi / (SR / 2)], btype="band")
    y = signal.lfilter(b, a, x)
    g = random.uniform(1.5, 4.0)   # 小喇叭推到轻微失真
    y = np.tanh(g * y / (np.abs(y).max() + 1e-9)) / math.tanh(g)
    return reverb(y.astype(np.float32))


def augment(x, pool):
    k = random.random()
    if k < 0.30:
        return x, "clean"
    if k < 0.75:
        y = reverb(x) if random.random() < 0.5 else x
        snr = random.choice([0, 5, 10, 15, 20]) + random.uniform(-2, 2)
        tag = "noisy"
    else:
        y = phone_play(x)
        snr = random.uniform(12, 24)
        tag = "phone"
    z = noise_like(len(y), pool)
    z = z * rms(y) / (rms(z) + 1e-9) / (10 ** (snr / 20))
    out = y + z
    out = out / (np.abs(out).max() + 1e-6) * random.uniform(0.2, 0.9)
    return out.astype(np.float32), tag


AUG = W / "aug"
AUG.mkdir(exist_ok=True)
man = []
cnt = {}
for i, r in enumerate(data):
    x = sf.read(r["audio_filepath"], dtype="float32")[0]
    y, tag = augment(x, data)
    f = AUG / Path(r["audio_filepath"]).name
    sf.write(f, y, SR)
    man.append(dict(audio_filepath=str(f), duration=r["duration"], text=r["text"]))
    cnt[tag] = cnt.get(tag, 0) + 1
log("加噪完成", cnt)
dev = man[:200]
tr = man[200:]
for nm, rows in (("train", tr), ("dev", dev)):
    with open(W / f"{nm}.json", "w") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")



def dev_wer(tag):
    """dev 200 句（已加噪）上的词错误率，训练前后各量一次，只作冒烟参考；正式比较用 hims 真人测试集"""
    import difflib
    key = lambda t: re.sub(r"[^a-z0-9' ]", " ", t.lower()).split()
    model.eval()
    with torch.no_grad():
        hy = model.transcribe([r["audio_filepath"] for r in dev], batch_size=32, verbose=False)
    hy = [h.text if hasattr(h, "text") else str(h) for h in (hy[0] if isinstance(hy, tuple) else hy)]
    e = n = 0
    for r, h in zip(dev, hy):
        a, b = key(r["text"]), key(h)
        sm = difflib.SequenceMatcher(a=a, b=b, autojunk=False)
        e += sum(max(i2 - i1, j2 - j1) for t, i1, i2, j1, j2 in sm.get_opcodes() if t != "equal")
        n += len(a)
    w = 100.0 * e / max(n, 1)
    log(f"dev 词错误率（{tag}）{w:.2f}%")
    return w


WER0 = dev_wer("训练前")

# ---------------------------------------------------------------- 4. 微调
import lightning.pytorch as pl  # noqa: E402
from omegaconf import open_dict  # noqa: E402

model.unfreeze()   # 12-20 第 3 次冒烟：transcribe 会把编码器/解码器冻住，不解冻训练时报 “No inf checks were recorded”
for prm in model.parameters():
    prm.requires_grad_(True)
model.train()
log("可训练参数", sum(p_.numel() for p_ in model.parameters() if p_.requires_grad))
with open_dict(model.cfg):
    for k, mf, sh_ in (("train_ds", W / "train.json", True), ("validation_ds", W / "dev.json", False)):
        c = model.cfg[k]
        c.manifest_filepath = str(mf)
        c.batch_size = BATCH
        c.shuffle = sh_
        c.num_workers = 4
        c.pin_memory = True
        c.max_duration = 20.0
        c.min_duration = 0.5
        c.is_tarred = False
        c.tarred_audio_filepaths = None
        c.use_lhotse = False if "use_lhotse" in c else c.get("use_lhotse", False)
    model.cfg.optim.lr = LR
    # 按限时估总步数（12-20 冒烟：T4 32 位每批约 2 秒，累积 2 批一步）；必须写 max_steps，否则 NeMo 不建学习率调度
    est = max(50, int((TRAIN_MIN if not SMOKE else 6) * 60 / (2.1 * int(A.get("accum", 2)))))
    model.cfg.optim.sched = {"name": "CosineAnnealing", "warmup_steps": min(300, est // 10), "min_lr": LR / 20, "max_steps": est}
model.setup_training_data(model.cfg.train_ds)
model.setup_validation_data(model.cfg.validation_ds)
left = TRAIN_MIN if not SMOKE else 6
trainer = pl.Trainer(accelerator="gpu", devices=1, precision=str(A.get("precision", "32")), max_steps=-1 if not SMOKE else 60,
                     max_time={"minutes": left}, val_check_interval=max(1, min(1000, len(tr) // (BATCH * int(A.get("accum", 2))) - 1, len(tr) // BATCH - 1)), limit_val_batches=20,
                     logger=False, enable_checkpointing=False, log_every_n_steps=100, gradient_clip_val=1.0,
                     accumulate_grad_batches=int(A.get("accum", 2)))
model.set_trainer(trainer)
model.setup_optimization(model.cfg.optim)   # 要在 set_trainer 之后：没有 trainer 时 NeMo 不建调度（冒烟日志 Scheduler will not be instantiated）
log("学习率调度", model._scheduler is not None if hasattr(model, "_scheduler") else "?")
# 诊断（12-20 第 3–5 次冒烟；放在 set_trainer 之后，training_step 要用 trainer.global_step：混合精度下报 No inf checks = 优化器里没有一个参数拿到梯度）：手动跑一批看梯度
try:
    model.cuda().train()
    _b = next(iter(model._train_dl))
    _b = [x.cuda() if hasattr(x, "cuda") else x for x in _b] if isinstance(_b, (list, tuple)) else _b
    _out = model.training_step(_b, 0)
    _loss = _out["loss"] if isinstance(_out, dict) else _out
    log("诊断：loss", float(_loss), "requires_grad", getattr(_loss, "requires_grad", None), "grad_fn", type(getattr(_loss, "grad_fn", None)).__name__)
    if getattr(_loss, "requires_grad", False):
        _loss.backward()
    _ng = sum(1 for p_ in model.parameters() if p_.grad is not None)
    _opt = sum(len(g["params"]) for g in model._optimizer.param_groups) if getattr(model, "_optimizer", None) else -1
    _same = len({id(p_) for p_ in model.parameters()} & {id(q) for g in model._optimizer.param_groups for q in g["params"]}) if _opt > 0 else -1
    log(f"诊断：有梯度的参数 {_ng}，优化器参数 {_opt}，其中是模型参数的 {_same}，grad_enabled {torch.is_grad_enabled()}")
except Exception as _e:
    log("诊断没跑成（不影响训练）：", type(_e).__name__, str(_e)[:300])
model.zero_grad(set_to_none=True)
torch.set_grad_enabled(True)
log(f"开始训练：{len(tr)} 句，限时 {left} 分钟")
trainer.fit(model)
name = A.get("name", "ft")
WER1 = dev_wer("训练后")
model.save_to(str(OUT / f"{name}.nemo"))
json.dump(dict(args=A, n_train=len(tr), aug=cnt, dev_wer_before=WER0, dev_wer_after=WER1,
               minutes=(time.time() - T0) / 60), open(OUT / f"{name}.json", "w"))
log("完成，保存", name)
