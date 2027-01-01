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
#   packs  {"native": [下载地址…], "accent": [下载地址…]}：conv-fetch.yml mode=train-build 打的句子包（D-014E，12-25）
#     native = CHiME-6 训练集：美国母语者家庭聚餐，每句有随身麦（close，老师听它）和远处麦（far，真远讲真噪声）。用户 12-25
#       “还是以英语母语为主” → 它是主料，留出整两场（dev_sessions）当“母语近/母语远”两栏验证：母语近讲变差 >0.3 就不要这一轮
#     accent = 亚洲口音约 4 小时，只当少量补充，只报数，不参与挑模型
#     人工文字可靠的句子（native 和 accent 里 exact=true）标签用“人工的词 + 2B 的大小写和标点”（fuse），和 2B 差超过 pack_max_wer 的丢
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
# 训练音频、冲激响应放临时目录：/kaggle/working 里的东西会整个被取回当产物（40 小时音频约 4.6 GB）
TMP = Path(os.environ.get("FT_TMP", "/kaggle/tmp"))
TMP.mkdir(parents=True, exist_ok=True)
# 本机快测（用户 12-24：先快测没问题再正式测）：FT_LOCAL=1 时不装包、不下载，用随机小模型和合成声音把流程走一遍
#   （tests/kaggle/dryrun_nano.py 建小模型并调用本文件）。真模型、真对话模板、真数据集仍要靠 Kaggle 冒烟
LOCAL = bool(os.environ.get("FT_LOCAL"))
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
RIR_DL = None
if not LOCAL:
    RIR_DL = subprocess.Popen(   # OpenSLR 28（冲激响应 + 点声源噪声），开头后台下
        f"cd {TMP} && for u in https://us.openslr.org https://openslr.elda.org https://www.openslr.org; do "
        f"curl -fsSL --retry 2 --connect-timeout 20 -o rirs.zip.part $u/resources/28/rirs_noises.zip && mv rirs.zip.part rirs.zip && break; done",
        shell=True)
    sh("nvidia-smi --query-gpu=name,memory.total --format=csv")
    sh("pip install -q 'transformers==5.27.1' soundfile librosa 'datasets>=3' 2>&1 | tail -3")

import numpy as np  # noqa: E402
import soundfile as sf  # noqa: E402
import torch  # noqa: E402
from scipy import signal  # noqa: E402
from transformers import AutoModelForSpeechSeq2Seq, AutoProcessor  # noqa: E402

dev = torch.device("cuda" if torch.cuda.is_available() else "cpu")
if dev.type != "cuda" and not LOCAL:
    sys.exit("没有显卡，停")
HALF = torch.float16 if dev.type == "cuda" else torch.float32
HF_TOKEN = os.environ.get("HF_TOKEN")   # 模型若要先同意条款，kaggle 密钥里放 HF_TOKEN

# ---------------------------------------------------------------- 1. 训练语音（只用 train 分割）
CLEAN = TMP / "clean"
CLEAN.mkdir(exist_ok=True)


def take(name, repo, cfg, split, text_key, hours, min_s=1.5, max_s=20.0):
    from datasets import Audio, load_dataset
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
if LOCAL:
    data = json.loads(Path(A["local_data"]).read_text(encoding="utf-8"))
else:
    with ThreadPoolExecutor(len(SRCS)) as ex:
        for rows in ex.map(take_safe, SRCS):
            data += rows
PACK = []
DEV_SES = set(A.get("dev_sessions", ["S24", "S12"]))
if not LOCAL:
    for kind, urls in A.get("packs", {}).items():
        d0 = TMP / kind
        d0.mkdir(exist_ok=True)
        for u in urls:
            sh(f"cd {TMP} && curl -fsSL --retry 5 -o p.tar '{u}' && tar xf p.tar -C {kind} && rm p.tar")
        rows = [json.loads(l_) for l_ in open(d0 / "manifest.jsonl", encoding="utf-8")]
        rows = [x for x in rows if x.get("ov", 0) <= 0.3]   # 别人抢话多的，随身麦里也是两个人的声音
        if SMOKE:
            rows = random.sample(rows, min(400, len(rows)))
        PACK += [dict(path=str(d0 / x["wav"]), far=str(d0 / x["far"]) if x.get("far") and (d0 / x["far"]).exists() else None,
                      dur=x["dur"], ref=x["text"], src=x["src"], spk=x["spk"], ses=x.get("ses"), kind=kind, exact=x.get("exact", True)) for x in rows]
        log(f"{kind}：{len(rows)} 句 {sum(x['dur'] for x in rows) / 3600:.1f} 小时")
    if SMOKE and PACK and not any(x["ses"] in DEV_SES for x in PACK):   # 冒烟包只有一场：拿它的一位说话人当验证
        s0 = next((x["spk"] for x in PACK if x["kind"] == "native"), None)
        for x in PACK:
            if x["spk"] == s0:
                x["ses"] = sorted(DEV_SES)[0]
    data += PACK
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


def fuse(ref, hyp):
    """人工文字的词 + 老师的大小写和标点：一样的词照抄老师的写法，不一样的换成人工的词；老师写成数字的地方信老师（写法不同，不是听错）"""
    import difflib
    toks = [t for t in hyp.split() if words(t)]
    a, b = words(ref), [" ".join(words(t)) for t in toks]
    out = []
    for op, i1, i2, j1, j2 in difflib.SequenceMatcher(a=a, b=b, autojunk=False).get_opcodes():
        seg = toks[j1:j2]
        if seg and j1 == 0 and out and out[-1][-1] not in ".?!" and not re.match(r"I\b", seg[0]):   # 老师的句首词前面补了人工的词 → 不再大写
            seg = [seg[0][:1].lower() + seg[0][1:]] + seg[1:]
        if op == "equal" or (op == "replace" and any(re.search(r"\d", t) for t in seg)):
            out += seg
        elif op in ("replace", "delete"):
            w = [("I" + x[1:]) if x == "i" or x.startswith("i'") else x for x in a[i1:i2]]
            if (not out or out[-1][-1] in ".?!"):
                w[0] = w[0][:1].upper() + w[0][1:]
            tail = re.search(r"[.,?!]+$", seg[-1]) if seg else None
            out += w[:-1] + [w[-1] + (tail.group(0) if tail else "")]
    t = " ".join(out)
    return t if not t or t[-1] in ".?!" else t.rstrip(",") + "."


# ---------------------------------------------------------------- 2. 老师（2B）在干净音频上标注
proc = AutoProcessor.from_pretrained(STUDENT, token=HF_TOKEN)


@torch.no_grad()
def transcribe(model, p, items, bs=16):
    """items：波形数组或 wav 路径；路径用到才读（40 小时音频一次读进内存要 9 GB）"""
    out = [""] * len(items)
    order = list(range(len(items)))
    if items and isinstance(items[0], str):   # 长短相近的放一批，少补零
        order.sort(key=lambda i: os.path.getsize(items[i]))
    for i in range(0, len(order), bs):
        ids = order[i:i + bs]
        arr = [wav(items[j]) if isinstance(items[j], str) else items[j] for j in ids]
        x = p.apply_transcription_request(audio=arr, language="en", return_tensors="pt", sampling_rate=SR)
        x = {k: (v.to(dev, dtype=model.dtype) if torch.is_floating_point(v) else v.to(dev)) if torch.is_tensor(v) else v
             for k, v in x.items()}
        aci = x.pop("audio_chunk_index", None)
        g = model.generate(**x, max_new_tokens=256, do_sample=False, num_beams=1)
        txt = p.decode(g, skip_special_tokens=True, audio_chunk_index=aci) if aci is not None else p.batch_decode(g, skip_special_tokens=True)
        assert len(txt) == len(ids), (len(txt), len(ids))
        for j, t in zip(ids, txt):
            out[j] = t.strip()
    return out


tproc = AutoProcessor.from_pretrained(TEACHER, token=HF_TOKEN)
teacher = AutoModelForSpeechSeq2Seq.from_pretrained(TEACHER, dtype=HALF, token=HF_TOKEN).to(dev).eval()
labels = transcribe(teacher, tproc, [r["path"] for r in data])
kept = []
for r, h in zip(data, labels):
    r["label"] = h
    r["twer"] = wer(r["ref"], h)
    if r.get("kind") and r["exact"]:
        if h and r["twer"] <= float(A.get("pack_max_wer", 0.4)):
            r["label"] = fuse(r["ref"], h)
            kept.append(r)
    elif h and r["twer"] <= MAX_TW:
        kept.append(r)
log(f"老师标注：{len(data)} 句，和参考差 ≤{MAX_TW:.0%} 留下 {len(kept)}；例：", [(r["ref"][:50], r["label"][:50]) for r in data[:3]])
del teacher
torch.cuda.empty_cache()
PACK = [r for r in kept if r.get("kind")]
for sr_ in sorted({r["src"] for r in PACK}):
    v = [r for r in PACK if r["src"] == sr_]
    log(f"{sr_}：留下 {len(v)} 句 {sum(r['dur'] for r in v) / 3600:.1f} 小时（有真远讲 {sum(bool(r['far']) for r in v)} 句），老师平均差 "
        f"{sum(r['twer'] for r in v) / len(v):.1%}；例：", [(r["ref"][:60], r["label"][:60]) for r in v[:2]])
nat_dev = [r for r in PACK if r["kind"] == "native" and r["ses"] in DEV_SES and r["far"]]
nat_dev = random.sample(nat_dev, min(240, len(nat_dev)))
ACC = [r for r in PACK if r["kind"] == "accent"]
acc_dev, spk_dev = [], set()
for s_ in random.sample(sorted({r["spk"] for r in ACC}), len({r["spk"] for r in ACC})):   # 按说话人留出，验证的人不在训练里
    if len(acc_dev) >= min(160, len(ACC) // 5):
        break
    spk_dev.add(s_)
    acc_dev += random.sample(v := [r for r in ACC if r["spk"] == s_], min(12, len(v)))
PACK = [r for r in PACK if r["ses"] not in DEV_SES and not (r["kind"] == "accent" and r["spk"] in spk_dev)]
data = [r for r in kept if not r.get("kind")]
NDEV = min(240, len(data) // 5)
if len(data) - NDEV < BATCH:
    sys.exit("老师标注后剩的句子太少，停（看上面老师识别和参考差在哪）")

# ---------------------------------------------------------------- 3. 在线加噪：干净 / 吵 / 远讲 / 外放
def fetch_openslr28():
    d = TMP / "RIRS_NOISES"
    if not d.exists() and RIR_DL:
        RIR_DL.wait()
        if (TMP / "rirs.zip").exists():
            sh(f"cd {TMP} && unzip -q rirs.zip && rm rirs.zip")
    rirs = glob.glob(str(d / "simulated_rirs/*/*/*.wav")) + glob.glob(str(d / "real_rirs_isotropic_noises/*rir*.wav"))
    real = [f for f in rirs if "real_rirs" in f]
    noises = glob.glob(str(d / "pointsource_noises/*.wav"))
    if not LOCAL and (not rirs or not noises):   # 没有它就没有远讲，训了也白训
        sys.exit("OpenSLR 28 没下下来，停")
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
devset, data = data[:NDEV], data[NDEV:] + PACK
random.shuffle(data)
rs = random.getstate()
random.seed(7)
dev_clean = [(wav(r["path"]), r["label"]) for r in devset]
dev_noisy = [(augment(wav(r["path"]))[0], r["label"]) for r in devset]
dev_more = {"母语近": [(wav(r["path"]), r["label"]) for r in nat_dev], "母语远": [(wav(r["far"]), r["label"]) for r in nat_dev],
            "亚洲口音": [(wav(r["path"]), r["label"]) for r in acc_dev]}
random.setstate(rs)

# ---------------------------------------------------------------- 4. 学生（Nano）：只训编码器 + L2-SP
model = AutoModelForSpeechSeq2Seq.from_pretrained(STUDENT, dtype=torch.float32, token=HF_TOKEN).to(dev)
enc_names = [n for n, _ in model.named_parameters() if re.search(r"(^|\.)encoder\.", n) and ".decoder." not in n]
for n, p in model.named_parameters():
    p.requires_grad = n in set(enc_names)
params = [p for p in model.parameters() if p.requires_grad]
init = [p.detach().clone() for p in params]
log(f"可训练参数 {sum(p.numel() for p in params) / 1e6:.1f}M / 总 {sum(p.numel() for p in model.parameters()) / 1e6:.1f}M")
if not params:
    sys.exit("没找到编码器参数，参数名变了，停（看 train.log 里的模型结构）")


def train_mode():
    """BatchNorm 保持原版统计量（12-29 印度口音冒烟查到：跟着训练批次改统计量会让没训到的录音大幅变差，见 ft_cohere_nano_inen.train_mode）"""
    model.train()
    for m in model.modules():
        if isinstance(m, torch.nn.modules.batchnorm._BatchNorm):
            m.eval()


def dev_wer(tag):
    model.eval()
    rep = {}
    for nm, rows in [("干净", dev_clean), ("吵/远", dev_noisy)] + [(k, v) for k, v in dev_more.items() if v]:
        hy = transcribe(model, proc, [x for x, _ in rows])
        e = sum(wer(t, h) * len(words(t)) for (_, t), h in zip(rows, hy))
        rep[nm] = round(100 * e / max(1, sum(len(words(t)) for _, t in rows)), 2)
    log(f"验证（{tag}）", rep)
    train_mode()
    return rep


def prompts_for(texts):
    """带转写的解码提示：优先用对话模板的 assistant 轮；模板不认就退回“生成提示 + 转写 + 结束符”"""
    try:
        conv_ = [[{"role": "user", "content": [{"type": "audio", "audio": "x"}, {"type": "text", "language": "en", "transcript_mode": "verbatim"}]},
                  {"role": "assistant", "content": t}] for t in texts]
        out = proc.apply_chat_template(conv_, tokenize=False, add_generation_prompt=False)
        # 12-26 冒烟：assistant 内容写成列表时模板把整个列表原样打进去（"[{'type': 'text', ..."），转写虽然“包含在里面”却是错的
        if all(t in o and "'type'" not in o and '"type"' not in o for t, o in zip(texts, out)):
            return out
    except Exception as e:
        log("对话模板带转写失败，用退路：", str(e)[:200])
    gen = proc.apply_transcription_request(audio=[np.zeros(SR, np.float32)] * len(texts), language="en", tokenize=False)
    return [g + t + proc.tokenizer.eos_token for g, t in zip(gen, texts)]


def score(rep):
    return rep["吵/远"] + rep.get("母语远", 0.0)   # 挑模型：加噪的和母语者真远讲一起看；亚洲口音只报不挑


report = {"args": A, "rows": len(data), "base": dev_wer("训练前")}
opt = torch.optim.AdamW(params, lr=LR, weight_decay=0.0)
steps_total = int(A["steps"]) if A.get("steps") else 40 if SMOKE else max(50, int(len(data) * 1.0 / (BATCH * ACCUM)))
sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / 100) * 0.5 * (1 + math.cos(math.pi * min(1.0, s / steps_total))))
scaler = torch.amp.GradScaler(dev.type, enabled=dev.type == "cuda")
train_mode()
deadline = T0 + (TRAIN_MIN + 25) * 60 if not SMOKE else time.time() + 900
best = (None, report["base"], -1)
step, i, tags = 0, 0, {}
eval_every = max(1, steps_total // 2) if SMOKE else max(100, steps_total // 6)
while step < steps_total and time.time() < deadline:
    opt.zero_grad(set_to_none=True)
    for _ in range(ACCUM):
        batch = [data[(i + j) % len(data)] for j in range(BATCH)]
        i += BATCH
        auds = []
        for r in batch:
            if r.get("far") and random.random() < 0.5:   # 真远讲原样用，只随机音量
                y, tag = wav(r["far"]) * random.uniform(0.2, 1.0), "real_far"
            else:
                y, tag = augment(wav(r["path"]))
            auds.append(y)
            tags[tag] = tags.get(tag, 0) + 1
        x = proc(audio=auds, text=prompts_for([r["label"] for r in batch]), output_labels=True, return_tensors="pt", sampling_rate=SR)
        if step == 0 and i == BATCH:   # 训练标签必须正好是转写 + 结束符：对话模板和想的不一样就在第一步停，不白训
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
        log(f"第 {step}/{steps_total} 步 loss {loss.item() * ACCUM:.3f} L2SP {reg.item():.4f} 加噪分布 {tags}")
    if step % eval_every == 0 or step == steps_total:
        rep = dev_wer(f"第 {step} 步")
        report.setdefault("evals", []).append([step, rep])
        ok_clean = all(rep[k] <= report["base"][k] + 0.3 for k in ("干净", "母语近") if k in rep)
        if ok_clean and score(rep) < score(best[1]):
            best = ({n: p.detach().to("cpu", copy=True) for n, p in model.named_parameters() if p.requires_grad}, rep, step)
            log("目前最好", step, rep)

report["best_step"] = best[2]
report["best"] = best[1]
if best[0] is None and SMOKE:   # 冒烟步数少、多半没变好：照样存一次，好验证保存和导出
    best = ({n: p.detach().to("cpu", copy=True) for n, p in model.named_parameters() if p.requires_grad}, best[1], step)
    log("冒烟：没变好也存，只为验证保存和导出")
if best[0] is None:
    log("没有一轮在“干净不退步”的前提下让吵/远、母语远讲变好 → 不出新模型")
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
    r = None if LOCAL else sh("git clone -q --depth 1 --branch v2.0.4 https://github.com/k2-fsa/sherpa-onnx.git /kaggle/tmp/sherpa 2>&1; "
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
