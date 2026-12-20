# D-012L W5（12-20，六语线）：在 Kaggle 免费显卡上给 SenseVoice-Small 做普通话耳语 + 带噪微调，导出 sherpa-onnx int8。
# 由 tests/kaggle/run_kernel.py 推成脚本笔记本运行（参数在文件最前面的 FT_ARGS）；数据挂载 Kaggle 私有数据集
# ot-aishell6-w5（tests/kaggle/w5_prep.py 在 GitHub Actions 上整理：AISHELL6-Whisper train/valid，16k flac，带标点参考）。
#
# 依据（roadmap §六 “W5”）：AISHELL6-Whisper 论文 Whisper-v3 中文耳语 18.9%→微调 6.7%；Normal2Whisper 伪耳语增强相对 −18%；
# W1 实测 SenseVoice 真耳语 13.4%、+15 dB 噪声 33%、+10 dB 47.5%（正常 1.5%）。降噪伤耳语 → 直接让模型学带噪耳语。
# 做法：
#  1. 训练集：train 的耳语每句 1 份干净 + N 份加噪（默认 2），正常说法每句 1 份（一半加噪）防止忘掉正常说话；
#     目标文字用带标点参考（withitn），另抽 20% 用无标点参考（woitn）。
#  2. 噪声（tests/kaggle/noise_exclude.txt：测试用的 DEMAND/CHiME-3/ESC-50/MUSAN noise 等整库不用）：OpenSLR 28 点声源噪声、
#     房间冲激响应混响、训练集里别的正常说法叠成人声嘈杂、合成粉红/褐色噪声；信噪比 0–20 dB；音量随机 −25–0 dB（小声）。
#  3. FunASR train_ds 微调（官方 finetune.sh 参数，学习率默认 1e-4），按时长限时；取最新检查点。
#  4. 用 sherpa-onnx 官方 export-onnx.py（改成读本地微调权重）导出 int8，在 valid 上和原版比字错率。
import glob
import json
import os
import random
import re
import shutil
import subprocess
import sys
import tarfile
import time
from pathlib import Path

T0 = time.time()
A = dict(globals().get("FT_ARGS") or {})
for p in ("/kaggle/src/ft_args.json", "ft_args.json"):
    if not A and os.path.exists(p):
        A = json.load(open(p))
SMOKE = bool(A.get("smoke", False))
NAME = A.get("name", "sv-zh-w5")
TRAIN_MIN = float(A.get("train_minutes", 15 if SMOKE else 300))
LR = float(A.get("lr", 1e-4))
N_AUG = int(A.get("n_aug", 2))
MAX_EPOCH = int(A.get("max_epoch", 1 if SMOKE else 20))
SAVE_EVERY = int(A.get("save_every", 20 if SMOKE else 400))
BATCH_TOK = int(A.get("batch_tokens", 6000))
WARMUP = int(A.get("warmup", 50 if SMOKE else 1000))   # 原配置 25000 步：冒烟 20 步时学习率才 8e-8，全量 4 小时也到不了峰值
OUT = Path("/kaggle/working")
W = Path("/kaggle/tmp" if os.path.isdir("/kaggle") else "/tmp/ftw")
W.mkdir(parents=True, exist_ok=True)
SR = 16000
random.seed(20261220)
LOG = {"args": A}


def log(*a):
    print(f"[{(time.time() - T0) / 60:6.1f} 分]", *a, flush=True)


def sh(cmd, check=True):
    log("$", cmd)
    return subprocess.run(cmd, shell=True, check=check)


def save_log():
    LOG["minutes"] = round((time.time() - T0) / 60, 1)
    (OUT / f"{NAME}-log.json").write_text(json.dumps(LOG, ensure_ascii=False, indent=1))


log("参数", json.dumps(A, ensure_ascii=False))
RIR_DL = subprocess.Popen(
    f"cd {W} && for u in https://us.openslr.org https://openslr.elda.org https://www.openslr.org; do "
    f"curl -fsSL --retry 2 --connect-timeout 20 -o rirs.zip.part $u/resources/28/rirs_noises.zip && mv rirs.zip.part rirs.zip && break; done",
    shell=True)
sh("nvidia-smi --query-gpu=name,memory.total --format=csv")
sh("pip install -q 'funasr>=1.2.6' onnx onnxruntime 'sherpa-onnx==2.0.4' soundfile kaldi-native-fbank 2>&1 | tail -3")
sh(f"cd {W} && rm -rf SenseVoice && git clone -q --depth 1 https://github.com/FunAudioLLM/SenseVoice")

import numpy as np  # noqa: E402
import soundfile as sf  # noqa: E402
from scipy import signal  # noqa: E402

# ---------------------------------------------------------------- 1. 数据
man = sorted(glob.glob("/kaggle/input/**/manifest.jsonl", recursive=True))
if not man:
    sys.exit("找不到数据集 manifest.jsonl（笔记本没挂 ot-aishell6-w5？）")
DS = Path(man[0]).parent
log("数据集", DS, os.listdir(DS)[:20])
DATA = W / "data"
DATA.mkdir(exist_ok=True)
for t in sorted(DS.glob("*.tar")):
    with tarfile.open(t) as tf:
        tf.extractall(DATA)
rows = [json.loads(l) for l in open(man[0], encoding="utf-8")]
# 12-20 冒烟踩坑：Kaggle 收到 .tar 会自动解开（数据集里是 w5-000/wav/... 目录，不是 .tar 文件）→ 按 “split/style/文件名” 在整个挂载目录里找
found = {}
for root in (DATA, Path("/kaggle/input")):
    for f in root.rglob("*.flac"):
        found.setdefault("/".join(f.parts[-3:]), str(f))
for r in rows:
    r["abs"] = found.get("/".join(Path(r["path"]).parts[-3:]), "")
log("音频找到", sum(bool(r["abs"]) for r in rows), "/", len(rows))
rows = [r for r in rows if r["abs"]]
# 12-20 数据准备的坑：耳语和正常说法文件名不同（不是同名），耳语句没配上正常说法的识别结果，只在末尾补了句号 →
# 按参考文字配：同一句话的正常说法有带标点结果就拿来用
pbr = {r["text_ref"]: r["text_punc"] for r in rows if r["style"] == "normal" and r["text_punc"] != r["text_ref"] + "。"}
fixed = 0
for r in rows:
    if r["style"] == "whisper" and r["text_ref"] in pbr:
        fixed += r["text_punc"] != pbr[r["text_ref"]]
        r["text_punc"] = pbr[r["text_ref"]]
LOG["punc_fixed_by_text"] = fixed
train = [r for r in rows if r["split"] == "train"]
valid = [r for r in rows if r["split"] == "valid"]
random.Random(1).shuffle(valid)   # manifest 里 valid 先正常后耳语，打乱后两种说法都有（冒烟第 2 次只评到正常说法）
if SMOKE:
    random.shuffle(train)
    train = train[:600]
    valid = valid[:120]
LOG["n"] = {"train_w": sum(r["style"] == "whisper" for r in train), "train_n": sum(r["style"] == "normal" for r in train),
            "valid": len(valid)}
log("条数", LOG["n"])

RIR_DL.wait()
noises, rirs = [], []
if (W / "rirs.zip").exists():
    sh(f"cd {W} && unzip -q -o rirs.zip 'RIRS_NOISES/pointsource_noises/*' 'RIRS_NOISES/simulated_rirs/*' || true", check=False)
    noises = sorted(glob.glob(str(W / "RIRS_NOISES/pointsource_noises/*.wav")))
    rirs = sorted(glob.glob(str(W / "RIRS_NOISES/simulated_rirs/*/*/*.wav")))
log("噪声", len(noises), "混响", len(rirs))
babble_src = [r["abs"] for r in train if r["style"] == "normal"]


def read(p):
    x, sr = sf.read(p, dtype="float32", always_2d=False)
    if x.ndim > 1:
        x = x[:, 0]
    if sr != SR:
        x = signal.resample_poly(x, SR, sr).astype(np.float32)
    return x


def fit(nz, n):
    if len(nz) < n:
        nz = np.tile(nz, n // max(len(nz), 1) + 1)
    s = random.randint(0, len(nz) - n)
    return nz[s:s + n]


def colored(n, beta):
    f = np.fft.rfftfreq(n)
    f[0] = f[1] if n > 1 else 1
    spec = (np.random.randn(len(f)) + 1j * np.random.randn(len(f))) / f ** (beta / 2)
    return np.fft.irfft(spec, n).astype(np.float32)


def rms(x):
    return float(np.sqrt(np.mean(x ** 2) + 1e-12))


def augment(x):
    y = x.copy()
    if rirs and random.random() < 0.3:
        h = read(random.choice(rirs))
        y = signal.fftconvolve(y, h)[:len(y)].astype(np.float32)
    k = random.random()
    if k < 0.45 and noises:
        nz = fit(read(random.choice(noises)), len(y))
    elif k < 0.75 and babble_src:
        nz = sum(fit(read(random.choice(babble_src)), len(y)) for _ in range(random.randint(2, 4)))
    else:
        nz = colored(len(y), random.choice([1.0, 2.0]))
    snr = random.uniform(0, 20)
    nz = nz * (rms(y) / (rms(nz) * 10 ** (snr / 20)))
    y = y + nz
    g = 10 ** (random.uniform(-25, 0) / 20) * 0.5 / max(np.abs(y).max(), 1e-6)
    return np.clip(y * g, -1, 1).astype(np.float32)


AUG = W / "aug"
AUG.mkdir(exist_ok=True)


def item(key, path, dur, r, itn=True):
    tgt = r["text_punc"] if itn else r["text_ref"]
    return {"key": key, "source": path, "source_len": int(dur * 100), "target": tgt, "target_len": len(tgt),
            "text_language": "<|zh|>", "emo_target": "<|NEUTRAL|>", "event_target": "<|Speech|>",
            "with_or_wo_itn": "<|withitn|>" if itn else "<|woitn|>"}


items = []
for i, r in enumerate(train):
    reps = (1 + N_AUG) if r["style"] == "whisper" else 1
    for j in range(reps):
        itn = random.random() > 0.2
        noisy = j > 0 or (r["style"] == "normal" and random.random() < 0.5)
        if noisy:
            p = AUG / f"{r['key']}-{j}.flac"
            sf.write(p, augment(read(r["abs"])), SR, format="FLAC")
            items.append(item(f"{r['key']}-{j}", str(p), r["dur"], r, itn))
        else:
            items.append(item(r["key"], r["abs"], r["dur"], r, itn))
    if i % 2000 == 0:
        log("加噪", i, "/", len(train))
random.shuffle(items)
with open(W / "train.jsonl", "w", encoding="utf-8") as f:
    for it in items:
        f.write(json.dumps(it, ensure_ascii=False) + "\n")
with open(W / "val.jsonl", "w", encoding="utf-8") as f:
    for r in valid[:400]:
        f.write(json.dumps(item(r["key"], r["abs"], r["dur"], r), ensure_ascii=False) + "\n")
LOG["train_items"] = len(items)
LOG["train_hours"] = round(sum(it["source_len"] for it in items) / 100 / 3600, 2)
log("训练条数", len(items), "小时", LOG["train_hours"])
save_log()

# ---------------------------------------------------------------- 2. 微调
from huggingface_hub import snapshot_download  # noqa: E402
BASE = Path(snapshot_download("FunAudioLLM/SenseVoiceSmall", local_dir=str(W / "base")))
log("原版模型", os.listdir(BASE))
import torch  # noqa: E402
ngpu = max(torch.cuda.device_count(), 1)
EXP = W / "exp"
tool = subprocess.run("python -c 'import funasr,os;print(os.path.dirname(funasr.__file__))'", shell=True,
                      capture_output=True, text=True).stdout.strip() + "/bin/train_ds.py"
cmd = (f"torchrun --nnodes 1 --nproc_per_node {ngpu} --master_port 26669 {tool} "
       f"++model={BASE} ++trust_remote_code=true "
       f"++train_data_set_list={W}/train.jsonl ++valid_data_set_list={W}/val.jsonl "
       f"++dataset_conf.data_split_num=1 ++dataset_conf.batch_sampler=BatchSampler ++dataset_conf.batch_size={BATCH_TOK} "
       f"++dataset_conf.sort_size=1024 ++dataset_conf.batch_type=token ++dataset_conf.num_workers=4 "
       f"++train_conf.max_epoch={MAX_EPOCH} ++train_conf.log_interval=10 ++train_conf.resume=true "
       f"++train_conf.validate_interval={SAVE_EVERY} ++train_conf.save_checkpoint_interval={SAVE_EVERY} "
       f"++train_conf.keep_nbest_models=3 ++train_conf.avg_nbest_model=1 ++train_conf.use_deepspeed=false "
       f"++optim_conf.lr={LR} ++scheduler_conf.warmup_steps={WARMUP} ++output_dir={EXP}")
log("$", cmd)
t_train = time.time()
with open(OUT / f"{NAME}-train.log", "w") as lf:
    pr = subprocess.Popen(cmd, shell=True, stdout=lf, stderr=subprocess.STDOUT, start_new_session=True)
    try:
        pr.wait(timeout=TRAIN_MIN * 60)
        log("训练结束，退出码", pr.returncode)
    except subprocess.TimeoutExpired:
        log("到时限，停止训练")
        os.killpg(pr.pid, 15)
        time.sleep(20)
        try:
            os.killpg(pr.pid, 9)
        except ProcessLookupError:
            pass
LOG["train_minutes"] = round((time.time() - t_train) / 60, 1)
tail = Path(OUT / f"{NAME}-train.log").read_text(errors="replace").splitlines()
LOG["train_log_tail"] = tail[-40:]
print("\n".join(tail[-60:]))
cks = sorted(glob.glob(str(EXP / "model.pt*")), key=os.path.getmtime)
log("检查点", [os.path.basename(c) for c in cks])
if not cks or not items:
    save_log()
    sys.exit("没有训练数据或检查点（看日志 音频找到 / train.log）")
best = [c for c in cks if c.endswith("model.pt.best")]
ck = best[-1] if best else cks[-1]
LOG["checkpoint"] = os.path.basename(ck)
sd = torch.load(ck, map_location="cpu")
sd = sd.get("state_dict", sd) if isinstance(sd, dict) else sd
sd = {k[7:] if k.startswith("module.") else k: v for k, v in sd.items()}
FT = W / "ftmodel"
shutil.rmtree(FT, ignore_errors=True)
shutil.copytree(BASE, FT)
torch.save({"state_dict": sd}, FT / "model.pt")

# ---------------------------------------------------------------- 3. 导出 sherpa-onnx int8
EX = W / "export"
EX.mkdir(exist_ok=True)
sh(f"curl -fsSL -o {EX}/export-onnx.py https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/master/scripts/sense-voice/export-onnx.py")
src = (EX / "export-onnx.py").read_text()
src = src.replace('model="iic/SenseVoiceSmall"', f'model="{FT}"')
src = src.replace("opset_version=opset_version,", "opset_version=opset_version, **({'dynamo': False} if 'dynamo' in __import__('inspect').signature(torch.onnx.export).parameters else {}),")
src = src.replace('"comment": "iic/SenseVoiceSmall"', f'"comment": "{NAME} (AISHELL6-Whisper whisper+noise finetune)"')
(EX / "export-onnx.py").write_text(src)
sh(f"cd {EX} && PYTHONPATH={W}/SenseVoice:$PYTHONPATH python export-onnx.py > export.log 2>&1 || (tail -40 export.log; false)")
MD = OUT / NAME
MD.mkdir(exist_ok=True)
shutil.copy(EX / "model.int8.onnx", MD / "model.int8.onnx")
shutil.copy(EX / "tokens.txt", MD / "tokens.txt")
log("导出", {f: os.path.getsize(MD / f) for f in os.listdir(MD)})

# ---------------------------------------------------------------- 4. valid 上快速对比（CPU，sherpa，和 App 一样 use_itn）
import sherpa_onnx as so  # noqa: E402
sh(f"cd {W} && curl -fsSL https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/"
   f"sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2 | tar xj", check=False)
PUN = re.compile(r"[\s，。？！、；：,.?!\"'“”‘’]")


def cer(ref, hyp):
    a, b = PUN.sub("", ref), PUN.sub("", hyp)
    d = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        p, d[0] = d[0], i
        for j in range(1, len(b) + 1):
            p, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, p + (a[i - 1] != b[j - 1]))
    return d[len(b)], len(a)


evalset = valid[:600]
res = {}
for tag, md in (("base", W / "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17"), ("ft", MD)):
    mf = sorted(md.glob("model*.onnx"))
    if not mf:
        continue
    rec = so.OfflineRecognizer.from_sense_voice(model=str(mf[0]), tokens=str(md / "tokens.txt"), language="auto",
                                                use_itn=True, num_threads=4)
    for cond in ("clean", "noisy"):
        random.seed(7)
        np.random.seed(7)
        acc = {}
        for r in evalset:
            x = read(r["abs"])
            if cond == "noisy":
                x = augment(x)
            s = rec.create_stream()
            s.accept_waveform(SR, x)
            rec.decode_stream(s)
            e, n = cer(r["text_ref"], s.result.text)
            k = r["style"]
            acc.setdefault(k, [0, 0])
            acc[k][0] += e
            acc[k][1] += n
        res[f"{tag}/{cond}"] = {k: round(100 * e / max(n, 1), 2) for k, (e, n) in acc.items()}
        log("valid 字错率", tag, cond, res[f"{tag}/{cond}"])
LOG["valid_cer"] = res
sh(f"cd {OUT} && tar cjf {NAME}.tar.bz2 {NAME} && rm -rf {NAME}")
save_log()
log("完成")
