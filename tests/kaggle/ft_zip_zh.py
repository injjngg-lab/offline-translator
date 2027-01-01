# D-035L（12-25，六语线）：在 Kaggle 免费显卡上给小米 Zipformer（CTC，中英）做普通话嘈杂 / 远处说话 / 口音微调，导出 sherpa-onnx int8。
# 由 tests/kaggle/run_kernel.py 推成脚本笔记本运行（参数在文件最前面的 FT_ARGS）。
#
# 和前三版 SenseVoice 微调（ft_sensevoice_zh.py，干净变差、整链路没涨）不同的地方，依据见 roadmap §六 D-035L、D-017L：
#  1. 底子换成小米 Zipformer（官方放了 model.pt）；训练代码用官方包 zipformer（pkufool/zipformer，Apache-2.0）。
#  2. 干净当老师：冻结的原模型听干净录音，它听到的字当标签——写法不会被带偏，也不用人工转写。有人工转写的对话语料只用来挑句子：
#     老师听得和人工差太多（错字率 > max_teacher_cer）的不要。
#  3. 一致性（CR-CTC）：同一句做两份，每份各自随机加噪 / 混响 / 小声，要求两份输出一致；其中约三成保持原样，防止忘了干净说话。
#  4. 小学习率、限时；训练前后在留出的句子上量 干净 / 外放远讲 / 嘈杂 三栏，干净变差超过 0.3 点就不接。
# 语料：MagicData-RAMC train（手机自由对话，全国各地口音，人工转写；测试集用的是它的 test 分割，不重叠）。
# 噪声：TAU 2020 城市场景（避开测试用的 6 城）+ OpenSLR 28 点声源和房间混响 + 别人说话；测试用过的噪声库不碰（noise_exclude.txt）。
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
from pathlib import Path

T0 = time.time()
A = dict(globals().get("FT_ARGS") or {})
SMOKE = bool(A.get("smoke", False))
NAME = A.get("name", "zip-zh")
SIZE = A.get("size", "xlarge")
CONVS = int(A.get("convs", 4 if SMOKE else 120))           # RAMC 训练对话段数（每段约 30 分钟）
TRAIN_MIN = float(A.get("train_minutes", 15 if SMOKE else 300))
MAX_STEPS = int(A.get("max_steps", 0))
LR = float(A.get("lr", 0.002))                              # ScaledAdam 的学习率（从头训是 0.045，官方微调例子 0.0045）
BATCH_S = float(A.get("batch_seconds", 80))                 # 一批里原始录音总秒数（一致性要做两份，实际是两倍）
ACCUM = int(A.get("accum", 2))
CR = float(A.get("cr_scale", 0.2))
CLEAN_P = float(A.get("clean_p", 0.3))
QUIET_P = float(A.get("quiet_p", 0.0))                      # D-040L：真机那种极小声（话筒本底噪声里只高出 -2～10 dB）占多少
MAX_T_CER = float(A.get("max_teacher_cer", 0.25))
SCENE_ZIPS = int(A.get("scene_zips", 1 if SMOKE else 3))
DEV_N = int(A.get("dev_n", 60 if SMOKE else 300))
OUT = Path(A.get("out", "/kaggle/working"))
W = Path(A.get("work", "/kaggle/tmp"))
LOCAL = A.get("local_wavs", "")                             # 本机自检用：不下语料，直接读这个目录的 manifest.jsonl
W.mkdir(parents=True, exist_ok=True)
OUT.mkdir(parents=True, exist_ok=True)
SR = 16000
random.seed(20261225)
LOG = {"args": A}
CFG = {
    "xlarge": dict(layers=(2, 2, 4, 5, 4, 2), ff=(512, 1024, 2048, 3072, 2048, 1024), dim=(192, 384, 768, 1024, 768, 384), un=(192, 256, 320, 512, 320, 256)),
    "large": dict(layers=(2, 2, 4, 5, 4, 2), ff=(512, 768, 1536, 2048, 1536, 768), dim=(192, 256, 512, 768, 512, 256), un=(192, 192, 256, 320, 256, 192)),
    "medium": dict(layers=(2, 2, 3, 4, 3, 2), ff=(512, 768, 1024, 1536, 1024, 768), dim=(192, 256, 384, 512, 384, 256), un=(192, 192, 256, 256, 256, 192)),
    "small": dict(layers=(2, 2, 2, 2, 2, 2), ff=(512, 768, 768, 768, 768, 768), dim=(192, 256, 256, 256, 256, 256), un=(192, 192, 192, 192, 192, 192)),
}[SIZE]


def log(*a):
    print(f"[{(time.time() - T0) / 60:6.1f} 分]", *a, flush=True)


def sh(cmd, check=True):
    log("$", cmd)
    return subprocess.run(cmd, shell=True, check=check)


def save_log():
    LOG["minutes"] = round((time.time() - T0) / 60, 1)
    (OUT / f"{NAME}-log.json").write_text(json.dumps(LOG, ensure_ascii=False, indent=1))


log("参数", json.dumps(A, ensure_ascii=False))
if not LOCAL:
    RIR_DL = subprocess.Popen(
        f"cd {W} && for u in https://us.openslr.org https://openslr.elda.org https://www.openslr.org; do "
        f"curl -fsSL --retry 2 --connect-timeout 20 -o rirs.zip.part $u/resources/28/rirs_noises.zip && mv rirs.zip.part rirs.zip && break; done",
        shell=True)
    sh("nvidia-smi --query-gpu=name,memory.total --format=csv")
    # zipformer 包把 torch 限死在 2.8 以下：不带依赖装，免得把笔记本自带的 torch 换掉
    sh("pip install -q --no-deps zipformer atdataset kaldifst kaldialign simple-sentencepiece onnxconverter_common 2>&1 | tail -3")
    sh("pip install -q 'sherpa-onnx==2.0.4' kaldi-native-fbank onnx onnxruntime soundfile huggingface_hub tensorboard packaging tqdm webdataset 2>&1 | tail -3")

import kaldi_native_fbank as knf  # noqa: E402
import numpy as np  # noqa: E402
import soundfile as sf  # noqa: E402
import torch  # noqa: E402
from scipy import signal  # noqa: E402
from zipformer.modules.model import AsrModel, OnnxCtcWrapper  # noqa: E402
from zipformer.modules.optim import ScaledAdam  # noqa: E402
from zipformer.utils import get_parameter_groups_with_lrs  # noqa: E402

DEV = "cuda" if torch.cuda.is_available() else "cpu"
torch.manual_seed(20261225)


# ---------------------------------------------------------------- 模型
def hf(repo, f):
    from huggingface_hub import hf_hub_download
    return hf_hub_download(repo, f, local_dir=str(W / "hf" / repo.split("/")[-1]))


TOKENS_F = A.get("tokens") or hf(f"pkufool/zipformer-{SIZE}", "data/tokens.txt")
CKPT = A.get("ckpt") or hf(f"pkufool/zipformer-{SIZE}", "model.pt")
TOK = {}
for line in open(TOKENS_F, encoding="utf-8"):
    t, i = line.rstrip("\n").rsplit(" ", 1)
    TOK[int(i)] = t


def ids2text(ids):
    b = b""
    for i in ids:
        t = TOK.get(int(i), "")
        b += bytes([int(t[1:-1], 16)]) if re.fullmatch(r"<0x[0-9A-Fa-f]{2}>", t) else t.encode()
    return b.decode("utf-8", "ignore").replace("▁", " ").strip()


def build():
    sd = torch.load(CKPT, map_location="cpu", weights_only=False)
    sd = sd.get("model", sd)
    j = lambda t: ",".join(map(str, t))  # noqa: E731  官方代码收逗号分隔的字符串
    m = AsrModel(feature_dim=80, downsampling_factor="1,2,4,8,4,2", encoder_dim=j(CFG["dim"]), num_encoder_layers=j(CFG["layers"]),
                 encoder_unmasked_dim=j(CFG["un"]), query_head_dim="32", pos_head_dim="4", value_head_dim="12", num_heads="4,4,4,8,4,4",
                 feedforward_dim=j(CFG["ff"]), cnn_module_kernel="31,31,15,15,15,31", pos_dim=48, causal=False,
                 chunk_size="16,32,64,-1", left_context_frames="64,128,256,-1",
                 use_ctc=True, use_transducer=False, vocab_size=len(TOK), blank_id=0)
    miss, extra = m.load_state_dict(sd, strict=False)
    # 小/中/大三档的权重里还有转写器头，这里只用 CTC，多出来的不管；少一个都不行
    extra = [k for k in extra if not k.startswith(("decoder.", "joiner.", "simple_am_proj", "simple_lm_proj", "attention_decoder."))]
    assert not miss and not extra, (miss[:5], extra[:5])
    for x in m.modules():   # ScheduledFloat（dropout、balancer 等）按“早就过了热身期”取值
        if hasattr(x, "batch_count"):
            x.batch_count = 100000.0
    return m


def fbank(x):
    o = knf.FbankOptions()
    o.frame_opts.dither = 0
    o.frame_opts.snip_edges = False
    o.frame_opts.samp_freq = SR
    o.mel_opts.num_bins = 80
    o.mel_opts.high_freq = -400
    f = knf.OnlineFbank(o)
    f.accept_waveform(SR, x.tolist())
    f.input_finished()
    return torch.from_numpy(np.stack([f.get_frame(i) for i in range(f.num_frames_ready)]))


def pad(fs):
    n = torch.tensor([len(f) for f in fs])
    y = torch.full((len(fs), int(n.max()), 80), math.log(1e-10))
    for i, f in enumerate(fs):
        y[i, :len(f)] = f
    return y, n


def amp():
    return torch.autocast("cuda", dtype=torch.float16, enabled=DEV == "cuda")


@torch.no_grad()
def greedy(m, xs):
    x, n = pad([fbank(x) for x in xs])
    with amp():
        h, hn = m.forward_encoder(x.to(DEV), n.to(DEV))
        best = m.ctc_output(h.float()).argmax(-1).cpu()
    out = []
    for i in range(len(xs)):
        p, ids = 0, []
        for t in best[i, :int(hn[i])].tolist():
            if t != p and t != 0:
                ids.append(t)
            p = t
        out.append(ids)
    return out


def norm(s):
    return re.sub(r"[^0-9a-z\u4e00-\u9fff]", "", s.lower())


def edit(a, b):
    d = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        p, d[0] = d[0], i
        for j, y in enumerate(b, 1):
            p, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, p + (x != y))
    return d[-1]


# ---------------------------------------------------------------- 语料
def read(p):
    x, sr = sf.read(p, dtype="float32", always_2d=True)
    x = x[:, 0]
    return signal.resample_poly(x, SR, sr).astype(np.float32) if sr != SR else x


def ramc(n_conv):
    """边下边切 RAMC train：每段对话切成 1.5–15 秒的句子存 flac，够 n_conv 段就停（整包 12.8 GB，不全下）"""
    from huggingface_hub import hf_hub_url
    d = W / "ramc"
    d.mkdir(exist_ok=True)
    p = subprocess.Popen(["curl", "-fsSL", "--retry", "3", hf_hub_url("EaseZh/magicdata_ramc", "train.tar.gz", repo_type="dataset")], stdout=subprocess.PIPE)
    wav, txt, rows, done = {}, {}, [], 0
    with tarfile.open(fileobj=p.stdout, mode="r|gz") as tf:
        for m in tf:
            if not m.isfile() or not m.name.endswith((".wav", ".txt")):
                continue
            k = Path(m.name).stem
            (wav if m.name.endswith(".wav") else txt)[k] = tf.extractfile(m).read()
            if k not in wav or k not in txt:
                if len(wav) > 60:
                    raise RuntimeError(f"RAMC 录音和转写对不上：{list(wav)[:3]} / {list(txt)[:3]}")
                continue
            x, sr = sf.read(io.BytesIO(wav.pop(k)), dtype="float32", always_2d=True)
            x = x[:, 0]
            for ln in txt.pop(k).decode("utf-8", "ignore").splitlines():
                g = re.match(r"\[([\d.]+),([\d.]+)\]\t(\S+)\t([^\t]*)\t(.*)$", ln)
                if not g:
                    continue
                b, e, t = float(g[1]), float(g[2]), g[5]
                if not 1.5 <= e - b <= 15 or re.search(r"[\[<*]", t) or len(norm(t)) < 4:
                    continue
                s = x[int(b * sr):int(e * sr)]
                s = signal.resample_poly(s, SR, sr).astype(np.float32) if sr != SR else s
                f = d / f"{k}-{len(rows)}.flac"
                sf.write(f, s, SR)
                rows.append(dict(wav=str(f), text=t, conv=k, dur=len(s) / SR))
            done += 1
            if done % 10 == 0:
                log("RAMC 对话", done, "句", len(rows))
            if done >= n_conv:
                break
    p.kill()
    return rows


if LOCAL:
    rows = [json.loads(l) for l in open(Path(LOCAL) / "manifest.jsonl", encoding="utf-8")]
    rows = [dict(wav=str(Path(LOCAL) / r["wav"]), text=r["text"], conv=r["id"], dur=r["dur"]) for r in rows if r["dur"] <= 15]
else:
    rows = ramc(CONVS + max(1, CONVS // 20))
convs = sorted({r["conv"] for r in rows})
random.shuffle(convs)
held = set(convs[:max(1, len(convs) // 20)])   # 整段对话留出来当 dev，说话人不和训练混
dev = [r for r in rows if r["conv"] in held][:DEV_N]
train = [r for r in rows if r["conv"] not in held]
LOG["n"] = {"train": len(train), "train_h": round(sum(r["dur"] for r in train) / 3600, 2), "dev": len(dev), "convs": len(convs)}
log("条数", LOG["n"])

noises, rirs, scenes = [], [], {}
if not LOCAL:
    RIR_DL.wait()
    if (W / "rirs.zip").exists():
        sh(f"cd {W} && unzip -q -o rirs.zip 'RIRS_NOISES/pointsource_noises/*' 'RIRS_NOISES/simulated_rirs/*' || true", check=False)
        noises = sorted(glob.glob(str(W / "RIRS_NOISES/pointsource_noises/*.wav")))
        rirs = sorted(glob.glob(str(W / "RIRS_NOISES/simulated_rirs/*/*/*.wav")))
    # 测试用的场景库来自这 6 城，整城不用（noise_exclude.txt exclude-city）
    skip = {"barcelona", "helsinki", "london", "paris", "stockholm", "vienna"}
    try:
        import urllib.request
        rec = json.load(urllib.request.urlopen("https://zenodo.org/api/records/3819968", timeout=60))
        zs = sorted((f for f in rec["files"] if ".audio." in f["key"]), key=lambda f: int(f["key"].split(".audio.")[1].split(".")[0]))
        tau = W / "tau"
        tau.mkdir(exist_ok=True)
        for f in zs[:SCENE_ZIPS]:
            z = tau / f["key"]
            sh(f"curl -fsSL --retry 3 -o {z} '{f['links']['self']}' && cd {tau} && unzip -q -o {z.name} && rm -f {z.name}", check=False)
        for w in sorted(tau.rglob("*.wav")):
            p = w.name.split("-")
            if len(p) > 1 and p[1] not in skip and p[0] != "park":
                scenes.setdefault(p[0], []).append(str(w))
    except Exception as e:  # noqa: BLE001
        log("场景背景声下不到，只用点声源噪声和人声：", e)
LOG["noise"] = {"point": len(noises), "rir": len(rirs), "scene": {k: len(v) for k, v in scenes.items()}}
log("噪声", LOG["noise"])


def rms(x):
    return float(np.sqrt(np.mean(x ** 2) + 1e-12))


def fit(n_, k):
    if len(n_) < k:
        n_ = np.tile(n_, k // max(len(n_), 1) + 1)
    s = random.randint(0, len(n_) - k)
    return n_[s:s + k]


def noise_like(k):
    r = random.random()
    talk = lambda n: sum(fit(read(random.choice(train)["wav"]), k) for _ in range(n))  # noqa: E731
    if scenes and r < 0.6:
        z = fit(read(random.choice(scenes[random.choice(list(scenes))])), k)
        if random.random() < 0.4:   # 餐厅、候车厅：环境声上再叠几个人说话
            b = talk(random.randint(1, 3))
            z = z / rms(z) + random.uniform(0.3, 0.8) * b / rms(b)
        return z
    if noises and r < 0.75:
        return fit(read(random.choice(noises)), k)
    if r < 0.92 or not noises:
        return talk(random.randint(2, 5))
    w = np.random.randn(k + 1).astype(np.float32)
    return np.cumsum(w)[1:] * 0.02 + w[1:]


def far(x):
    """外放 / 离得远：房间混响 + 手机喇叭那样砍掉低频"""
    if rirs:
        h = read(random.choice(rirs))
        x = signal.fftconvolve(x, h)[:len(x)].astype(np.float32)
    if random.random() < 0.6:
        x = signal.sosfilt(signal.butter(2, random.uniform(150, 450), "hp", fs=SR, output="sos"), x).astype(np.float32)
    return x


def mix(x, snr):
    z = noise_like(len(x)).astype(np.float32)
    return x + z * (rms(x) / (rms(z) * 10 ** (snr / 20)))


def level(x, lo=-30, hi=0):
    return np.clip(x / max(np.abs(x).max(), 1e-6) * 0.5 * 10 ** (random.uniform(lo, hi) / 20), -1, 1).astype(np.float32)


def mic_floor(x, snr):
    """D-040L：极小声——人声只比话筒本底（粉红 + 白噪声）高 snr dB，App 放大后模型看到的就是这样"""
    k = len(x)
    w = np.random.randn(k).astype(np.float32)
    F = np.fft.rfft(np.random.randn(k))
    pk = np.fft.irfft(F / np.sqrt(np.arange(len(F)) + 1), k).astype(np.float32)
    z = 0.7 * pk / rms(pk) + 0.3 * w / rms(w)
    return x + z * (rms(x) / (rms(z) * 10 ** (snr / 20)))


def augment(x):
    r = random.random()
    if r < CLEAN_P:
        return x
    if r < CLEAN_P + QUIET_P:
        return level(mic_floor(x, random.uniform(-2, 10)))
    if r < CLEAN_P + 0.4:
        x = far(x)
    if random.random() < 0.8:
        x = mix(x, random.uniform(0, 20))
    return level(x)


# ---------------------------------------------------------------- 训练前后量三栏（同一批句子、同一批噪声）
st = random.getstate()
random.seed(7)
np.random.seed(7)
devset = {"clean": [], "far": [], "noisy": []}
if QUIET_P:
    devset["quiet"] = []
for r in dev:
    x = read(r["wav"])
    devset["clean"].append(x)
    devset["far"].append(level(mix(far(x), 18), -20, -10))
    devset["noisy"].append(level(mix(x, random.uniform(3, 10)), -15, -5))
    if QUIET_P:
        devset["quiet"].append(level(mic_floor(x, random.uniform(0, 6))))
random.setstate(st)


def evaluate(m):
    m.eval()
    out = {}
    for c, xs in devset.items():
        e = n = 0
        for i in range(0, len(xs), 8):
            for ids, r in zip(greedy(m, xs[i:i + 8]), dev[i:i + 8]):
                ref = norm(r["text"])
                e += edit(ref, norm(ids2text(ids)))
                n += len(ref)
        out[c] = round(100 * e / max(n, 1), 2)
    return out


teacher = build().to(DEV).eval()
for p in teacher.parameters():
    p.requires_grad_(False)
LOG["before"] = evaluate(teacher)
log("训练前 字错误率", LOG["before"])
save_log()

model = build().to(DEV)
LOG["params_m"] = round(sum(p.numel() for p in model.parameters()) / 1e6, 1)
opt = ScaledAdam(get_parameter_groups_with_lrs(model, lr=LR, include_names=True), lr=LR, clipping_scale=2.0)
scaler = torch.amp.GradScaler("cuda", enabled=DEV == "cuda", init_scale=1024.0)


def batches():
    while True:
        random.shuffle(train)
        for i in range(0, len(train), 400):
            pool = sorted(train[i:i + 400], key=lambda r: r["dur"])
            bs, cur, m = [], [], 0.0
            for r in pool:
                if cur and max(m, r["dur"]) * (len(cur) + 1) > BATCH_S:
                    bs.append(cur)
                    cur, m = [], 0.0
                cur.append(r)
                m = max(m, r["dur"])
            if cur:
                bs.append(cur)
            random.shuffle(bs)
            yield from bs


def prepare(b):
    xs = [read(r["wav"]) for r in b]
    va, vb = [fbank(augment(x)) for x in xs], [fbank(augment(x)) for x in xs]
    return b, xs, va, vb


def loader(k=6):
    """几个线程提前把加噪、算特征做好（卷积和特征都放开了解释器锁）"""
    from concurrent.futures import ThreadPoolExecutor
    ex, it, q = ThreadPoolExecutor(os.cpu_count() or 2), batches(), []
    while True:
        while len(q) < k:
            q.append(ex.submit(prepare, next(it)))
        yield q.pop(0).result()


t_train, step, seen, dropped, acc, hist = time.time(), 0, 0, 0, [0.0, 0.0, 0], []
end = t_train + TRAIN_MIN * 60
model.train()
for b, xs, va, vb in loader():
    if time.time() > end or (MAX_STEPS and step >= MAX_STEPS):
        break
    lab = greedy(teacher, xs)
    ok = []
    for i, r in enumerate(b):
        ref = norm(r["text"])
        ok.append(len(lab[i]) > 0 and edit(ref, norm(ids2text(lab[i]))) <= MAX_T_CER * max(1, len(ref)))
    keep = [i for i, k_ in enumerate(ok) if k_]
    seen += len(b)
    dropped += len(b) - len(keep)
    if not keep:
        continue
    x, n = pad([va[i] for i in keep] + [vb[i] for i in keep])
    y = torch.tensor([t for i in keep for t in lab[i]] * 2)
    yn = torch.tensor([len(lab[i]) for i in keep] * 2)
    frac = min(1.0, (time.time() - t_train) / (TRAIN_MIN * 60))
    if MAX_STEPS:
        frac = max(frac, step / MAX_STEPS)
    for g in opt.param_groups:   # 热身 100 步，再按时间余弦降到一成
        g["lr"] = LR * min(1.0, (step + 1) / 100) * (0.1 + 0.9 * 0.5 * (1 + math.cos(math.pi * frac)))
    with amp():
        h, hn = model.forward_encoder(x.to(DEV), n.to(DEV))
    ctc, cr = model.forward_cr_ctc(h.float(), hn, y, yn)
    frames = float(hn.sum())
    loss = (ctc + CR * cr) / frames
    if not torch.isfinite(loss):
        log("损失不是有限数，跳过这一批", step)
        opt.zero_grad(set_to_none=True)
        continue
    scaler.scale(loss / ACCUM).backward()
    acc = [acc[0] + float(ctc.detach()) / frames, acc[1] + float(cr.detach()) / frames, acc[2] + 1]
    step += 1
    if step % ACCUM == 0:
        scaler.step(opt)
        scaler.update()
        opt.zero_grad(set_to_none=True)
    if step % (1 if MAX_STEPS and MAX_STEPS < 20 else 50) == 0:
        mem = torch.cuda.max_memory_allocated() / 1e9 if DEV == "cuda" else 0
        hist.append([step, round(acc[0] / acc[2], 4), round(acc[1] / acc[2], 4)])
        log(f"第 {step} 批 识别损失 {hist[-1][1]} 一致性 {hist[-1][2]} 已过 {seen} 句（老师听不准丢掉 {dropped}）显存 {mem:.1f} GB "
            f"每批 {(time.time() - t_train) / step:.2f} 秒")
        acc = [0.0, 0.0, 0]
        LOG.update(hist=hist, steps=step, seen=seen, dropped=dropped, sec_per_step=round((time.time() - t_train) / step, 3))
        save_log()
opt.zero_grad(set_to_none=True)

LOG["after"] = evaluate(model)
log("训练后 字错误率", LOG["after"], "训练前", LOG["before"])
save_log()

# ---------------------------------------------------------------- 存权重、导出 onnx（写法同官方 export.py），再用 sherpa 读一遍核对
torch.save({"model": {k: v.half() if v.is_floating_point() else v for k, v in model.state_dict().items()}}, OUT / f"{NAME}-fp16.pt")
import onnx  # noqa: E402
from onnxruntime.quantization import QuantType, quantize_dynamic  # noqa: E402

del teacher, opt
m = model.float().cpu().eval()
wrap = OnnxCtcWrapper(encoder=m.encoder, encoder_embed=m.encoder_embed, ctc_output=m.ctc_output)
F32, I8 = W / f"{NAME}-ctc.onnx", OUT / f"{NAME}-ctc.int8.onnx"
kw = {"dynamo": False} if tuple(map(int, torch.__version__.split("+")[0].split(".")[:2])) >= (2, 5) else {}   # 新版 torch 默认换了导出器
with torch.no_grad():
    torch.onnx.export(wrap, (torch.zeros(1, 100, 80), torch.tensor([100], dtype=torch.int64)), str(F32), opset_version=13,
                      input_names=["x", "x_lens"], output_names=["log_probs", "log_probs_len"],
                      dynamic_axes={"x": {0: "N", 1: "T"}, "x_lens": {0: "N"}, "log_probs": {0: "N", 1: "T"}, "log_probs_len": {0: "N"}}, **kw)
o = onnx.load(str(F32))
for k, v in {"model_type": "zipformer2_ctc", "version": "1", "model_author": "k2-fsa", "comment": "non-streaming zipformer2 CTC"}.items():
    q = o.metadata_props.add()
    q.key, q.value = k, v
onnx.save(o, str(F32))
quantize_dynamic(model_input=str(F32), model_output=str(I8), op_types_to_quantize=["MatMul"], weight_type=QuantType.QInt8, per_channel=True)  # 按通道压缩比整层压缩嘈杂少错约 0.8 字；减“不出字”另由 ctc_pack.py 做
LOG["onnx_mb"] = {"fp32": round(F32.stat().st_size / 1e6), "int8": round(I8.stat().st_size / 1e6)}
import shutil  # noqa: E402

import sherpa_onnx  # noqa: E402

shutil.copy(TOKENS_F, OUT / f"{NAME}-tokens.txt")
LOG["sherpa"] = {}
_flags = open("/proc/cpuinfo").read() if os.path.exists("/proc/cpuinfo") else ""
LOG["cpu_vnni"] = ("avx512_vnni" in _flags) or ("avx_vnni" in _flags)
if not LOG["cpu_vnni"]:   # D-040L 坑：int8 识别模型在只有 AVX2、没有 VNNI 的机器上整句出错（手机和有 VNNI 的电脑正常），这里量出的 int8 不作数，回仓库本机再量
    log("这台机器没有 VNNI，int8 结果不作数")
for tag, f in (("fp32", F32), ("int8", I8)):   # 官方提醒 CTC 量化后可能掉准确率，两份都量
    rec = sherpa_onnx.OfflineRecognizer.from_zipformer_ctc(model=str(f), tokens=str(TOKENS_F), num_threads=os.cpu_count() or 2)
    res = {}
    for c, xs in devset.items():
        e = n = 0
        for x, r in zip(xs, dev):
            s_ = rec.create_stream()
            s_.accept_waveform(SR, x)
            rec.decode_stream(s_)
            ref = norm(r["text"])
            e += edit(ref, norm(s_.result.text))
            n += len(ref)
        res[c] = round(100 * e / max(n, 1), 2)
    LOG["sherpa"][tag] = res
    log("sherpa", tag, res)
save_log()
log("完成", json.dumps({k: LOG.get(k) for k in ("n", "before", "after", "sherpa", "onnx_mb")}, ensure_ascii=False))
