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
# ft2（12-21）：ft1 在 AISHELL6 上很好但日常口语整链路真人干净 9.8→17.5%（同音字乱替：度假→独假、沿岸→沿安），是只用一种朗读语料
# 训了 6.8 轮、学习率 1e-4 把原来的本事训没了。改法：混入通用普通话（AISHELL-1 train，OpenSLR 33，和整链路测试集无重叠）、
# 只训编码器下层（冻结 tp_encoders/ctc/embed）、学习率降、只训 1 轮；笔记本里先在 AISHELL-1 dev（通用）上比 base vs ft，退步就不用再跑整链路。
GENERAL_HOURS = float(A.get("general_hours", 0 if SMOKE else 40))
FREEZE = A.get("freeze", "encoder.tp_encoders,encoder.tp_norm,ctc,embed")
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

# ft3：场景背景声（用户 12-21：公交车、火车站、地铁、机场、餐厅、商场）。TAU Urban Acoustic Scenes 2020 Mobile development
# （Zenodo 3819968，真实城市场景录音：airport / shopping_mall / metro_station / metro / bus / tram / street_pedestrian / public_square，
# 不在 noise_exclude.txt 里）。只取前 SCENE_ZIPS 个音频分卷；餐厅没有专门类，用 商场/广场 + 多人说话 叠出来。下不到就照旧。
SCENE_ZIPS = int(A.get("scene_zips", 0 if SMOKE else 3))
# 分场景测试（scene-bank，中英识别线）用了 TUT 2018 的 6 个城市，TAU 2020 很可能含同一批录音 → 这 6 城整城不用（noise_exclude.txt exclude-city）
SCENE_SKIP_CITIES = set(filter(None, str(A.get("scene_skip_cities", "barcelona,helsinki,london,paris,stockholm,vienna")).split(",")))
SCENE_KEEP = ("airport", "shopping_mall", "metro_station", "metro", "bus", "tram", "street_pedestrian", "public_square")
scenes = {}
if SCENE_ZIPS > 0:
    try:
        import urllib.request
        rec = json.load(urllib.request.urlopen("https://zenodo.org/api/records/3819968", timeout=60))
        zs = sorted((f for f in rec["files"] if ".audio." in f["key"]), key=lambda f: int(f["key"].split(".audio.")[1].split(".")[0]))
        TAU = W / "tau"
        TAU.mkdir(exist_ok=True)
        for f in zs[:SCENE_ZIPS]:
            z = TAU / f["key"]
            sh(f"curl -fsSL --retry 3 -o {z} '{f['links']['self']}' && cd {TAU} && unzip -q -o {z.name} && rm -f {z.name}", check=False)
        for w in sorted(TAU.rglob("*.wav")):
            sc, city = w.name.split("-")[0], (w.name.split("-") + [""])[1]
            if sc in SCENE_KEEP and city not in SCENE_SKIP_CITIES:
                scenes.setdefault(sc, []).append(str(w))
    except Exception as e:
        log("场景背景声下载失败，照旧只用点声源噪声：", e)
log("场景背景声", {k: len(v) for k, v in scenes.items()})
LOG["scene_noise"] = {k: len(v) for k, v in scenes.items()}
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
    if scenes and k < 0.5:
        # 场景背景声；商场/广场/机场有一半再叠 1–3 路说话声（餐厅、候机厅那种“背景人声 + 环境声”）
        sc = random.choice(list(scenes))
        nz = fit(read(random.choice(scenes[sc])), len(y))
        if sc in ("shopping_mall", "public_square", "airport") and babble_src and random.random() < 0.5:
            bb = sum(fit(read(random.choice(babble_src)), len(y)) for _ in range(random.randint(1, 3)))
            nz = nz / rms(nz) + 0.7 * bb / rms(bb)
    elif k < 0.45 and noises:
        nz = fit(read(random.choice(noises)), len(y))
    elif k < 0.75 and babble_src:
        nz = sum(fit(read(random.choice(babble_src)), len(y)) for _ in range(random.randint(2, 4)))
    else:
        nz = colored(len(y), random.choice([1.0, 2.0]))
    snr = random.uniform(0, 20)
    nz = np.asarray(nz, dtype=np.float32)
    nz = nz * (rms(y) / (rms(nz) * 10 ** (snr / 20)))
    y = y + nz
    g = 10 ** (random.uniform(-25, 0) / 20) * 0.5 / max(np.abs(y).max(), 1e-6)
    return np.clip(y * g, -1, 1).astype(np.float32)


AUG = W / "aug"
AUG.mkdir(exist_ok=True)


def fetch_aishell1(hours, dev_n=300):
    """AISHELL-1（OpenSLR 33，170 h 普通话朗读，400 人）：流式解 data_aishell.tgz，train 取够 hours 小时、dev 取 dev_n 句；
    参考在同一个包开头的 transcript/ aishell_transcript_v0.8.txt（词间有空格，无标点）。返回 (train_rows, dev_rows)，行格式同 manifest。"""
    import io

    def stream(fn):
        # 12-21 冒烟踩坑：Python requests 连 us.openslr.org 报证书主机名不符（curl 正常，英语线 OpenSLR 28 就是 curl 下的）
        # → 用 curl 流式读，按镜像顺序先探一下哪个能用
        for host in ("https://us.openslr.org", "https://openslr.elda.org", "https://www.openslr.org"):
            u = f"{host}/resources/33/{fn}"
            if subprocess.run(["curl", "-fsSI", "--connect-timeout", "20", u], capture_output=True).returncode == 0:
                log("下载", u)
                return subprocess.Popen(["curl", "-fsSL", "--retry", "3", u], stdout=subprocess.PIPE).stdout
        raise RuntimeError(f"OpenSLR 33 {fn} 各镜像都连不上")

    # 12-21 smoke4 踩坑：参考文本不在 resource_aishell.tgz，而在 data_aishell.tgz 开头的 transcript/aishell_transcript_v0.8.txt
    # （排在 wav/*.tar.gz 前面），所以边读同一个流边装参考
    tr = {}
    A1 = W / "aishell1"
    A1.mkdir(exist_ok=True)
    train, dev, h = [], [], 0.0
    def wavs(tf):
        # data_aishell.tgz 里是每个说话人一个 .tar.gz（wav/S0002.tar.gz → train/S0002/*.wav），要再解一层
        for m in tf:
            if not m.isfile():
                continue
            if m.name.endswith("aishell_transcript_v0.8.txt"):
                for l in tf.extractfile(m).read().decode("utf-8").splitlines():
                    k, _, t = l.strip().partition(" ")
                    tr[k] = t.replace(" ", "")
                log("AISHELL-1 参考", len(tr))
                continue
            if m.name.endswith(".tar.gz"):
                with tarfile.open(fileobj=tf.extractfile(m), mode="r|gz") as inner:
                    for m2 in inner:
                        if m2.isfile() and m2.name.endswith(".wav"):
                            yield m2.name, inner.extractfile(m2).read()
            elif m.name.endswith(".wav"):
                yield m.name, tf.extractfile(m).read()

    with tarfile.open(fileobj=stream("data_aishell.tgz"), mode="r|gz") as tf:
        # 12-21 smoke5 踩坑：参考文本排在包的最后（wav 读完才读到），所以先按小时数存音频，读完整个包再按参考过滤
        for name, data in wavs(tf):
            parts = name.split("/")
            split = parts[-3] if len(parts) >= 3 else ""
            stem = Path(name).stem
            if split not in ("train", "dev"):
                continue
            if split == "train" and h >= hours * 3600:
                continue
            if split == "dev" and len(dev) >= dev_n:
                continue
            x, sr = sf.read(io.BytesIO(data), dtype="float32")
            if sr != SR:
                x = signal.resample_poly(x, SR, sr).astype(np.float32)
            dur = len(x) / SR
            if dur < 0.8 or dur > 20:
                continue
            p = A1 / f"{stem}.flac"
            sf.write(p, x, SR, format="FLAC")
            row = {"key": f"a1-{stem}", "stem": stem, "style": "normal", "spk": parts[-2], "split": split,
                   "path": str(p), "abs": str(p), "dur": round(dur, 2)}
            if split == "train":
                train.append(row)
                h += dur
                if len(train) % 5000 == 0:
                    log("AISHELL-1 train", len(train), round(h / 3600, 1), "小时")
            else:
                dev.append(row)
    def fill(rows):
        out = []
        for r in rows:
            t = tr.get(r["stem"])
            if t:
                r["text_ref"] = r["text_punc"] = t
                out.append(r)
        return out
    train, dev = fill(train), fill(dev)
    h = sum(r["dur"] for r in train)
    log("AISHELL-1", len(train), "句", round(h / 3600, 1), "小时；dev", len(dev))
    return train, dev


def punc_transfer(ref, hyp):
    """hyp 带标点；把标点搬到无标点参考上（同 tests/kaggle/w5_prep.py）"""
    import difflib
    PUNC = "，。？！、；：,.?!"
    bare = "".join(c for c in hyp if c not in PUNC and not c.isspace())
    if bare == ref:
        return hyp.strip()
    after, j = {}, -1
    for c in hyp:
        if c.isspace():
            continue
        if c in PUNC:
            if j >= 0:
                after[j] = after.get(j, "") + c
        else:
            j += 1
    ins = {}
    for a, b, n in difflib.SequenceMatcher(None, ref, bare, autojunk=False).get_matching_blocks():
        for k in range(n):
            if (b + k) in after:
                ins[a + k] = after[b + k]
    if j in after and (len(ref) - 1) not in ins:
        ins[len(ref) - 1] = after[j]
    return "".join(c + ins.get(i, "") for i, c in enumerate(ref))


general_train, general_dev = [], []
if GENERAL_HOURS > 0 or SMOKE:
    try:
        general_train, general_dev = fetch_aishell1(GENERAL_HOURS if not SMOKE else 0.2, dev_n=300 if not SMOKE else 40)
    except Exception as e:
        log("AISHELL-1 下载失败，停下（ft2 必须有通用数据，否则会重蹈 ft1 遗忘）：", e)
        LOG["error"] = f"aishell1: {e}"
        save_log()
        sys.exit(1)


# ft3（12-22）：ft2 整链路外放/嘈杂识别降 2–4 点，但数字全写成了汉字（干净录音识别结果里数字 1149→258 个），
# 关键信息 85→81%。原因：AISHELL 参考是“两分钟/四十”，却配了 <|withitn|> 标签，把原版“2分钟/40”的写法训没了。
# 改法：withitn 目标沿用原版模型自己的数字写法——原版识别结果和参考只差在“数字写法”的地方取原版的写法，其余仍以人工参考为准。
_NUM_ZH = set("零〇一二两三四五六七八九十百千万亿点半分之第")
_NUM_HYP = set("0123456789.:%：")


def itn_merge(ref, hyp):
    """ref 无标点人工参考（数字写汉字）；hyp 原版模型带标点、数字写阿拉伯数字的结果。返回带标点、数字按原版写法的目标"""
    import difflib
    PUNC = "，。？！、；：,.?!"
    bare = "".join(c for c in hyp if c not in PUNC and not c.isspace())
    out = []
    for op, i1, i2, j1, j2 in difflib.SequenceMatcher(None, ref, bare, autojunk=False).get_opcodes():
        if op == "equal" or ref[i1:i2] == "一":   # 单个“一”不动（一起/一下 被原版写成 1起 的不学）
            out.append(ref[i1:i2])
        elif (op == "replace" and any(c.isdigit() for c in bare[j1:j2]) and all(c in _NUM_HYP or c in _NUM_ZH for c in bare[j1:j2])
              and all(c in _NUM_ZH for c in ref[i1:i2])):
            out.append(bare[j1:j2])
        else:
            out.append(ref[i1:i2])
    return punc_transfer("".join(out), hyp)


if general_train or train:
    from huggingface_hub import snapshot_download
    from funasr import AutoModel
    from funasr.utils.postprocess_utils import rich_transcription_postprocess
    BASE0 = Path(snapshot_download("FunAudioLLM/SenseVoiceSmall", local_dir=str(W / "base")))
    am = AutoModel(model=str(BASE0), trust_remote_code=True, remote_code=str(W / "SenseVoice" / "model.py"),
                   device="cuda:0", disable_update=True)

    def label(rs, name):
        got = digits = 0
        for i in range(0, len(rs), 64):
            chunk = rs[i:i + 64]
            res = am.generate(input=[r["abs"] for r in chunk], language="zh", use_itn=True, batch_size=64)
            for r, o in zip(chunk, res):
                h = rich_transcription_postprocess(o["text"])
                r["text_punc"] = itn_merge(r["text_ref"], h)
                got += r["text_punc"] != r["text_ref"]
                digits += any(c.isdigit() for c in r["text_punc"])
            if i % 6400 == 0:
                log(name, "标点/数字写法", i, "/", len(rs))
        log(name, "带上标点的句数", got, "含阿拉伯数字的句数", digits, "/", len(rs))
        LOG.setdefault("itn_label", {})[name] = {"n": len(rs), "punc": got, "digits": digits}

    label(general_train, "AISHELL-1")
    # 耳语集：正常说法过一遍原版模型，耳语句按同一句参考文字取它的结果（耳语本身原版识别不准，不能直接用）
    normal = [r for r in train if r["style"] == "normal"]
    label(normal, "耳语集正常说法")
    by_ref = {r["text_ref"]: r["text_punc"] for r in normal}
    for r in train:
        if r["style"] == "whisper" and r["text_ref"] in by_ref:
            r["text_punc"] = by_ref[r["text_ref"]]
    del am
    import torch as _t
    _t.cuda.empty_cache()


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
for i, r in enumerate(general_train):
    itn = random.random() > 0.2
    if random.random() < 0.5:
        p = AUG / f"{r['key']}-0.flac"
        sf.write(p, augment(read(r["abs"])), SR, format="FLAC")
        items.append(item(f"{r['key']}-0", str(p), r["dur"], r, itn))
    else:
        items.append(item(r["key"], r["abs"], r["dur"], r, itn))
    if i % 5000 == 0:
        log("通用数据加噪", i, "/", len(general_train))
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
       f"++optim_conf.lr={LR} ++scheduler_conf.warmup_steps={WARMUP} ++output_dir={EXP}"
       + (f' ++freeze_param="\'{FREEZE}\'"' if FREEZE else ""))
LOG["freeze"] = FREEZE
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


evalset = valid[:600] + [dict(r, style="general") for r in general_dev]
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
