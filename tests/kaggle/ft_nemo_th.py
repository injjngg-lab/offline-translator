# D-017L（12-24 六语线）：在 Kaggle 免费显卡上给泰语 FastConformer（NeMo）做“真人远讲 + 带噪”微调。
# 由 tests/kaggle/run_kernel.py 推成 Kaggle 脚本笔记本运行；参数 = 文件最前面的 FT_ARGS。骨架沿用 ft_nemo_en.py（英语线 D-001E）。
#
# 做法（取舍见 roadmap §六 “D-017L 各语言带噪场景训练”）：
#  1. 远讲真人语料 LOTUSDIS 的 train 分割（九种麦克风 0.12–10 米，人工转写）——原样喂，不再加噪（本身就是真实混响 + 旁人说话）。
#     论文结论：只训一种麦克风会过拟合，所以各麦克风都取。测试用的是 validation 分割，不重叠。
#  2. 防遗忘：朗读/手机近讲语料（Common Voice 泰语 train；Gowajee 的 train 分割被测试集用了，不碰）混进去，按 ft_nemo_en 的办法加噪（干净 30%、噪声 45%、外放 25%），
#     这部分标签用“原模型在干净音频上的识别结果”（自蒸馏，英语线 r1 教训：用人工参考会把写法带偏）。
#  3. LOTUSDIS 的人工转写先统一成原模型的写法：原模型输出不带空格就去掉空格；不在模型词表里的字符去掉；去掉后太短的句子不要。
#  4. 小学习率 + 余弦退火 + 限时；训练前后在三份 dev 上量字错误率：远讲（LOTUSDIS train 留出 200 句）、近讲朗读加噪、近讲朗读干净——
#     干净那份变差超过 0.5 点就说明忘了，不接。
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
BASE = A.get("base", "auto")   # auto：Chao Phraya 仓库里有 .nemo 就用它，没有就用 Typhoon ASR edge
HOURS = A.get("hours", {"lotus": 40, "cv": 14})
TRAIN_MIN = float(A.get("train_minutes", 200))
SMOKE = bool(A.get("smoke", False))
LR = float(A.get("lr", 5e-5))   # 小学习率 + 余弦退火，少忘原来的本事
BATCH = int(A.get("batch", 16))
QUIET_P = float(A.get("quiet_p", 0.0))   # D-040L：真机那种极小声（人声只比话筒本底高 -2～10 dB）占近讲多少
OUT = Path("/kaggle/working")
W = Path("/kaggle/tmp" if os.path.isdir("/kaggle") else "/tmp/ftw")
W.mkdir(parents=True, exist_ok=True)
SR = 16000
random.seed(20261224)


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
TEXT_KEYS = ("sentence", "transcription", "text", "transcript")


def take(name, repo, cfg, split, hours, min_s=1.0, max_s=18.0):
    """流式读 HF 数据集，存 16k wav，直到凑够 hours 小时；LOTUSDIS 按麦克风轮着取，别让一种麦克风占满"""
    if SMOKE:
        hours = min(hours, 0.3)
    ds = load_dataset(repo, cfg, split=split, streaming=True)
    if not SMOKE:
        ds = ds.shuffle(seed=20261224, buffer_size=2000)
    ds = ds.cast_column("audio", Audio(sampling_rate=SR))
    rows, tot, mics = [], 0.0, {}
    for i, r in enumerate(ds):
        if i == 0:
            log(name, "列：", sorted(k for k in r if k != "audio"))
        t = next(((r.get(k) or "").strip() for k in TEXT_KEYS if r.get(k)), "")
        a = r["audio"]["array"]
        d = len(a) / SR
        if not t or d < min_s or d > max_s:
            continue
        mic = str(r.get("mic") or r.get("device") or "")
        f = CLEAN / f"{name}_{i:07d}.wav"
        sf.write(f, np.asarray(a, dtype=np.float32), SR)
        rows.append(dict(audio_filepath=str(f), duration=d, text=t, src=name, mic=mic))
        mics[mic] = mics.get(mic, 0) + 1
        tot += d
        if tot >= hours * 3600:
            break
    log(f"{name}: {len(rows)} 句 {tot / 3600:.1f} 小时；麦克风 {mics}")
    return rows


def take_safe(args):
    try:   # 某个数据集读不了（下线、改格式）不拖垮整次训练
        return take(*args, HOURS[args[0]])
    except Exception as e:
        log(f"{args[0]} 读取失败：{type(e).__name__}: {str(e)[:300]}")
        return []


from concurrent.futures import ThreadPoolExecutor  # noqa: E402

SRCS = [a for a in (("lotus", "nectec/LOTUSDIS", "default", "train"),
                    ("cv", "fixie-ai/common_voice_17_0", "th", "train")) if HOURS.get(a[0], 0) > 0]
data = []
with ThreadPoolExecutor(len(SRCS)) as ex:
    for rows in ex.map(take_safe, SRCS):
        data += rows
far = [r for r in data if r["src"] == "lotus"]
near = [r for r in data if r["src"] != "lotus"]
log(f"远讲 {len(far)} 句，近讲 {len(near)} 句")
if len(far) < 50:
    sys.exit("远讲训练语音太少，停")
random.shuffle(far)
random.shuffle(near)

# ---------------------------------------------------------------- 2. 原模型、标签统一写法
import nemo.collections.asr as nemo_asr  # noqa: E402
import torch  # noqa: E402


def load_base():
    if BASE != "auto":
        return BASE, (nemo_asr.models.ASRModel.restore_from(BASE) if BASE.endswith(".nemo") else nemo_asr.models.ASRModel.from_pretrained(BASE))
    from huggingface_hub import hf_hub_download, list_repo_files
    for repo in ("Mahasamut-Lab/chaophraya-asr-th-edge", "typhoon-ai/typhoon-asr-edge"):
        try:
            fs = [f for f in list_repo_files(repo) if f.endswith(".nemo")]
            log(repo, ".nemo 文件：", fs)
            if fs:
                return repo + "/" + fs[0], nemo_asr.models.ASRModel.restore_from(hf_hub_download(repo, fs[0]))
        except Exception as e:
            log(repo, "读不了：", type(e).__name__, str(e)[:200])
    sys.exit("没有可微调的泰语 .nemo 原模型，停")


BASE_USED, model = load_base()
log("原模型", BASE_USED, type(model).__name__)
model.eval().cuda()


def transcribe(files):
    out = []
    with torch.no_grad():
        for i in range(0, len(files), 64):
            hy = model.transcribe(files[i:i + 64], batch_size=32, verbose=False)
            out += [h.text if hasattr(h, "text") else str(h) for h in (hy[0] if isinstance(hy, tuple) else hy)]
    return out


# 近讲：标签 = 原模型干净识别结果（自蒸馏），认不出几个字的不要
for r, h in zip(near, transcribe([r["audio_filepath"] for r in near])):
    r["ref"] = r["text"]
    r["text"] = h.strip()
near = [r for r in near if len(r["text"].replace(" ", "")) >= 4]
# 远讲：人工转写统一成原模型的写法
VOCAB = set("".join(getattr(model.decoder, "vocabulary", None) or model.tokenizer.vocab))
HAS_SPACE = sum(" " in r["text"] for r in near) > 0.2 * max(len(near), 1)
log(f"原模型输出带空格：{HAS_SPACE}；词表字符 {len(VOCAB)}")


def norm_ref(t):
    t = re.sub(r"\[[^\]]*\]|<[^>]*>|\([^)]*\)", " ", t)   # 转写里的事件标记
    t = "".join(c for c in t if c in VOCAB or c == " ")
    t = re.sub(r"\s+", " ", t).strip()
    return t if HAS_SPACE else t.replace(" ", "")


for r in far:
    r["ref"] = r["text"]
    r["text"] = norm_ref(r["text"])
far = [r for r in far if len(r["text"].replace(" ", "")) >= 4]
log("远讲示例：", [(r["ref"], r["text"]) for r in far[:5]])
log("近讲示例：", [(r["ref"], r["text"]) for r in near[:5]])
data = near   # 下面第 3 节的加噪函数从这里面挑“旁人说话”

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


def mic_floor(x, snr):
    """D-040L：极小声——人声只比话筒本底（粉红 + 白噪声）高 snr dB，App 放大后模型看到的就是这样"""
    z = 0.7 * colored(len(x), "pink")
    z = z / (rms(z) + 1e-9) + 0.3 * np.random.randn(len(x)).astype(np.float32)
    out = x + z * rms(x) / (rms(z) + 1e-9) / (10 ** (snr / 20))
    return (out / (np.abs(out).max() + 1e-6) * random.uniform(0.2, 0.9)).astype(np.float32)


def augment(x, pool):
    k = random.random()
    if k < 0.30:
        return x, "clean"
    if k < 0.30 + QUIET_P:
        return mic_floor(x, random.uniform(-2, 10)), "quiet"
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
dev_far, far = far[:200], far[200:]
dev_near, near = near[:200], near[200:]
man = [dict(audio_filepath=r["audio_filepath"], duration=r["duration"], text=r["text"]) for r in far]   # 远讲原样
cnt = {"far": len(man)}
for r in near:
    x = sf.read(r["audio_filepath"], dtype="float32")[0]
    y, tag = augment(x, near)
    f = AUG / Path(r["audio_filepath"]).name
    sf.write(f, y, SR)
    man.append(dict(audio_filepath=str(f), duration=r["duration"], text=r["text"]))
    cnt[tag] = cnt.get(tag, 0) + 1
log("训练清单", cnt)
random.shuffle(man)
tr = man
DEVS = {"远讲": [dict(audio_filepath=r["audio_filepath"], duration=r["duration"], text=r["text"]) for r in dev_far],
        "近讲干净": [dict(audio_filepath=r["audio_filepath"], duration=r["duration"], text=r["text"]) for r in dev_near], "近讲加噪": []}
for r in dev_near:
    x = sf.read(r["audio_filepath"], dtype="float32")[0]
    y = x
    while y is x:
        y, _ = augment(x, near)
    f = AUG / ("dev_" + Path(r["audio_filepath"]).name)
    sf.write(f, y, SR)
    DEVS["近讲加噪"].append(dict(audio_filepath=str(f), duration=r["duration"], text=r["text"]))
if QUIET_P:   # D-040L：极小声单独一份验证集
    DEVS["极小声"] = []
    for r in dev_near:
        x = sf.read(r["audio_filepath"], dtype="float32")[0]
        f = AUG / ("devq_" + Path(r["audio_filepath"]).name)
        sf.write(f, mic_floor(x, random.uniform(0, 6)), SR)
        DEVS["极小声"].append(dict(audio_filepath=str(f), duration=r["duration"], text=r["text"]))
dev = DEVS["远讲"] + DEVS["近讲加噪"]
for nm, rows in (("train", tr), ("dev", dev)):
    with open(W / f"{nm}.json", "w") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")


def edit(a, b):
    p = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        c = [i]
        for j, y in enumerate(b, 1):
            c.append(min(p[j] + 1, c[-1] + 1, p[j - 1] + (x != y)))
        p = c
    return p[-1]


def dev_wer(tag):
    """三份 dev 的字错误率（去空格按字算），训练前后各量一次，只作冒烟参考；正式比较用整链路真人测试集"""
    model.eval()
    res = {}
    for nm, rows in DEVS.items():
        hy = transcribe([r["audio_filepath"] for r in rows])
        e = n = 0
        for r, h in zip(rows, hy):
            a, b = r["text"].replace(" ", ""), h.replace(" ", "")
            e += edit(a, b)
            n += len(a)
        res[nm] = round(100.0 * e / max(n, 1), 2)
    log(f"dev 字错误率（{tag}）{res}")
    return res


WER0 = dev_wer("训练前")

# ---------------------------------------------------------------- 4. 微调
import lightning.pytorch as pl  # noqa: E402
from omegaconf import OmegaConf, open_dict  # noqa: E402

model.unfreeze()   # 12-20 第 3 次冒烟：transcribe 会把编码器/解码器冻住，不解冻训练时报 “No inf checks were recorded”
for prm in model.parameters():
    prm.requires_grad_(True)
model.train()
log("可训练参数", sum(p_.numel() for p_ in model.parameters() if p_.requires_grad))
with open_dict(model.cfg):
    for k, mf, sh_ in (("train_ds", W / "train.json", True), ("validation_ds", W / "dev.json", False)):
        if model.cfg.get(k) is None:   # 12-26 冒烟：这个泰语底子发布时去掉了 train_ds/validation_ds（是 None），自己补一份
            model.cfg[k] = OmegaConf.create({"sample_rate": int(model.cfg.get("sample_rate", 16000)), "trim_silence": False})
        c = model.cfg[k]
        if c.get("sample_rate") is None:   # 冒烟 2：validation_ds 在但缺 sample_rate，NeMo 建数据集时报错
            c.sample_rate = int(model.cfg.get("sample_rate", 16000))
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
json.dump(dict(args=A, base=BASE_USED, n_train=len(tr), aug=cnt, dev_wer_before=WER0, dev_wer_after=WER1,
               minutes=(time.time() - T0) / 60), open(OUT / f"{name}.json", "w"), ensure_ascii=False)
log("完成，保存", name)
