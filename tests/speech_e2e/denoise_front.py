"""D-001DN（12-31，线程“提升吵闹环境下的识别”）：识别前降噪 / 人声提取的各种接法，给 e2e_bench.py asr 做对比用。

用户 12-31 问“放大声音、人声过滤、噪音模型”有没有用，又问“先过滤噪声再放大，和放大再过滤噪声哪种更好”。
以前量过（roadmap 第四节）：只用降噪后的声音更差（中文外放 24.4→40.8%）；降噪声与原声固定比例混合 ±1、方向不稳；VoxLock 更差。
这次没试过的几条（资料见 roadmap 第六节 D-001DN）：
  ① 放大和降噪的先后（GigaEdge Enhance 2025 的链路是“先调响度→降噪→门限→限幅”，作者说是经验做法、没比过）；
  ② 只在吵的时候降噪（按放大前整段信噪比开关）；
  ③ 降噪强度用“掩码指数”调（arXiv 2607.11157 极坐标投影：|M|^α，α≈0.25～0.3 时 Whisper/wav2vec 都比不降噪好），
     和以前的“时域按比例混合”不是一回事；
  ④ 按识别模型自己的把握挑：原声和降噪声都认一遍，挑平均对数概率高的（arXiv 2602.20967 的 Conf-Switch，
     弱的 CTC 小模型收益最大）——这一条要在识别那层做，e2e_bench 里用 E2E_DN_SWITCH=1 开。

变体写法（E2E_DN 逗号分隔，第一个通常写 base）：
  base                          App 现在的样子（不降噪）
  <模型>.<顺序>[.m<混合>][.a<指数>][.s<门槛>]
    模型：gtcrn（0.5 MB）、dpdf（DPDFNet-2 16k）、dpdfb（DPDFNet baseline）
    顺序：dnag = 先降噪、再交给 App 的放大（AutoGain 在 vad_segments 里）
          agdn = 先 App 放大（低切 + AutoGain）、再降噪（之后 vad_segments 里再放大一遍，基本不动）
          ndag = 先整段调到正常音量（说话帧 95 分位 −20 dBFS，峰值不超过 −1 dBFS，不削顶）、降噪、再交给 App 放大
          vadn = 只给说话检测用降噪声（同 ndag 的做法），识别仍用原声（第 1 批看到：耳语/小声时降噪后整句漏少很多，
                 但识别吃降噪声会变差 → 试“切段看降噪声、识别看原声”）；再写 .a30/.m5 时识别用那个轻度版本
          vadu = 原声和降噪声各做一遍说话检测，两边找到的说话区间取并集（重叠的合成一段），识别用原声
                 （第 2 批看到：vadn 耳语 −15～21，但外放 +3～7——降噪后外放的回声/混响被压掉、多切出停顿把句子切碎；
                 并集只补“原声没检测到”的话，不会比原声切得更碎）
          agnd = App 现在的做法（NoisyDenoise.run）：先 App 放大（低切 + AutoGain），段再按 normalize 只放大不削顶，
                 降噪、按放大后的两份算掩码（必须带 .a），乘回后除掉 normalize 的倍数（app_denoise）
          vado = 说话检测看原声、识别吃降噪声（同 ndag 的降噪）：把“降噪后切段变碎”和“识别模型不吃降噪声”两个原因分开量
                 （用户 12-31 问直接降噪变差是不是别的原因）
    m5   = 降噪声占 0.5、原声占 0.5（时域混合，原声是送进降噪的那份）
    a30  = 掩码指数 0.30：按短时傅里叶算降噪的等效增益 |Y|/|X|（限 0～1），开 0.30 次方后乘回原声（保留原声相位）
    s15  = 只在放大前整段估的信噪比 < 15 dB 时降噪，否则原样
    r10  = 只给 vadu 用：降噪声里新找到、原声没检测到的说话段，降噪后还留着至少 −10 dB 能量（和送进降噪的那份比）才补上
           （第 3 批看到：vadu 越南语“只有噪声时乱出字”44→57～69%——降噪后残留的噪声被当成话；真话降噪后能量大多还在，
           纯噪声被压掉一大截）。另外补的段不足 0.3 秒一律不补（第 3 批越南语 Zipformer 遇到极短段报错）
"""
import os
import re
import subprocess
from pathlib import Path

import numpy as np

SR = 16000
DENOISE_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models"
DENOISERS = {"gtcrn": "gtcrn_simple.onnx", "dpdf": "dpdfnet2.onnx", "dpdfb": "dpdfnet_baseline.onnx"}


def variants():
    v = [x.strip() for x in os.environ.get("E2E_DN", "").split(",") if x.strip()]
    return v or ["base"]


def parse(v):
    if v == "base":
        return None
    parts = v.split(".")
    cfg = dict(model=parts[0], order=parts[1], mix=None, alpha=None, snr=None, keep_db=None)
    assert cfg["model"] in DENOISERS, v
    assert cfg["order"] in ("dnag", "agdn", "ndag", "vadn", "vadu", "vado", "agnd"), v
    for p in parts[2:]:
        m = re.fullmatch(r"([masr])(\d+)", p)
        assert m, v
        k, n = m.group(1), int(m.group(2))
        if k == "m":
            cfg["mix"] = n / 10
        elif k == "a":
            cfg["alpha"] = n / 100
        elif k == "r":
            cfg["keep_db"] = -float(n)
        else:
            cfg["snr"] = float(n)
    return cfg


def fetch(models: Path, names):
    d = models / "_denoise"
    d.mkdir(parents=True, exist_ok=True)
    for n in names:
        f = d / DENOISERS[n]
        if not f.exists():
            subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", str(f), f"{DENOISE_URL}/{f.name}"], check=True)


_DN = {}


def denoiser(models: Path, name, threads=2):
    if name not in _DN:
        import sherpa_onnx as so
        f = str(models / "_denoise" / DENOISERS[name])
        mc = so.OfflineSpeechDenoiserModelConfig(num_threads=threads)
        if name == "gtcrn":
            mc.gtcrn = so.OfflineSpeechDenoiserGtcrnModelConfig(model=f)
        else:
            mc.dpdfnet = so.OfflineSpeechDenoiserDpdfNetModelConfig(model=f)
        _DN[name] = so.OfflineSpeechDenoiser(so.OfflineSpeechDenoiserConfig(model=mc))
    return _DN[name]


def run_dn(dn, x):
    out = dn(np.asarray(x, dtype=np.float32), SR)
    y = np.asarray(out.samples, dtype=np.float32)
    if out.sample_rate != SR:
        y = np.interp(np.linspace(0, len(y) - 1, int(len(y) * SR / out.sample_rate)), np.arange(len(y)), y).astype(np.float32)
    n = len(x)
    if len(y) < n:
        y = np.concatenate([y, np.zeros(n - len(y), np.float32)])
    return y[:n]


def normalize_gain(x, target_db=-20.0, peak_db=-1.0, frame=400):
    """normalize 的放大倍数（≥1）。App NoisyDenoise.gain 同样算（MaskPowerTest 核对）"""
    x = np.asarray(x, dtype=np.float32)
    nf = len(x) // frame
    if nf < 4:
        return 1.0
    rms = np.sqrt(np.mean(x[:nf * frame].reshape(nf, frame).astype(np.float64) ** 2, axis=1) + 1e-12)
    lvl = float(np.percentile(rms, 95))   # numpy 默认线性插值；App 同样插值
    g = 10 ** (target_db / 20) / max(lvl, 1e-7)
    pk = float(np.max(np.abs(x))) + 1e-9
    g = min(g, 10 ** (peak_db / 20) / pk)
    return max(g, 1.0)


def normalize(x, target_db=-20.0, peak_db=-1.0, frame=400):
    """整段调到正常音量：说话帧（25 ms 均方根的 95 分位）到 target_db，峰值不超过 peak_db（不削顶）；只放大不缩小"""
    x = np.asarray(x, dtype=np.float32)
    return (x * normalize_gain(x, target_db, peak_db, frame)).astype(np.float32)


def app_denoise(x, y_of, alpha):
    """App 里的做法（NoisyDenoise.run）：段先按 normalize 放大，降噪（y_of），按放大后的两份算掩码，乘回后除掉放大倍数（原来的音量）"""
    g = normalize_gain(x)
    xn = (np.asarray(x, dtype=np.float32) * g).astype(np.float32)
    return (mask_power(xn, y_of(xn), alpha) / g).astype(np.float32)


def mask_power(x, y, alpha, n_fft=512, hop=128):
    """极坐标投影（arXiv 2607.11157）的简化版：降噪的等效幅度增益 |Y|/|X|，开 alpha 次方乘回原声（原声相位）"""
    from scipy.signal import stft, istft
    _, _, X = stft(x, SR, nperseg=n_fft, noverlap=n_fft - hop)
    _, _, Y = stft(y, SR, nperseg=n_fft, noverlap=n_fft - hop)
    m = np.clip(np.abs(Y) / (np.abs(X) + 1e-8), 0.0, 1.0) ** alpha
    _, z = istft(X * m, SR, nperseg=n_fft, noverlap=n_fft - hop)
    z = np.asarray(z, dtype=np.float32)
    n = len(x)
    return np.concatenate([z, np.zeros(max(0, n - len(z)), np.float32)])[:n]


def apply(x, v, models: Path, ac, threads=2):
    """返回 (送进 App 切段/放大/识别的录音, 信息)。信息：dn_snr（放大前整段估的信噪比）、on（这句降噪没有）"""
    import time
    cfg = parse(v)
    if cfg is None:
        return x, {}
    snr = float(ac.estimate_snr(x))
    info = {"dn_snr": round(snr, 1), "on": True}
    if cfg["snr"] is not None and snr >= cfg["snr"]:
        info["on"] = False
        return x, info
    t0 = time.time()
    if cfg["order"] == "agnd":
        xin = ac.low_cut(x) if ac.LOW_CUT else np.asarray(x, np.float32)
        xin = np.asarray(ac.auto_gain(xin), dtype=np.float32)
        dn = denoiser(models, cfg["model"], threads)
        y = app_denoise(xin, lambda v: run_dn(dn, v), cfg["alpha"])
        info["dn_ms"] = round((time.time() - t0) * 1000)
        return np.clip(y, -1.0, 1.0).astype(np.float32), info
    if cfg["order"] == "agdn":
        xin = ac.low_cut(x) if ac.LOW_CUT else np.asarray(x, np.float32)
        xin = np.asarray(ac.auto_gain(xin), dtype=np.float32)
    elif cfg["order"] in ("ndag", "vadn", "vadu", "vado"):
        xin = normalize(x)
    else:
        xin = np.asarray(x, dtype=np.float32)
    y = run_dn(denoiser(models, cfg["model"], threads), xin)
    if cfg["order"] in ("vadn", "vadu"):   # 说话检测看全量降噪声；识别看原声（或下面的轻度版本）
        info["vad_union"] = cfg["order"] == "vadu"
        info["vad_y"] = np.clip(y, -1.0, 1.0).astype(np.float32)
        info["vad_xn"] = np.asarray(xin, dtype=np.float32)
        info["vad_keep_db"] = cfg["keep_db"]
        if cfg["alpha"] is None and cfg["mix"] is None:
            info["dn_ms"] = round((time.time() - t0) * 1000)
            return np.asarray(x, dtype=np.float32), info
    if cfg["alpha"] is not None:
        y = mask_power(xin, y, cfg["alpha"])
    if cfg["mix"] is not None:
        y = (cfg["mix"] * y + (1 - cfg["mix"]) * xin).astype(np.float32)
    info["dn_ms"] = round((time.time() - t0) * 1000)
    if cfg["order"] == "vado":
        info["asr_y"] = np.clip(y, -1.0, 1.0).astype(np.float32)
        return np.asarray(x, dtype=np.float32), info
    return np.clip(y, -1.0, 1.0).astype(np.float32), info


EXTRA_MIN = int(0.3 * SR)


def extra_spans(sp0, spy, xn, y, keep_db=None):
    """vadu：降噪声里找到的段，和原声的段有重叠的照收（并集时合进去）；不重叠的（原声完全没检测到）要不短于 0.3 秒，
    且给了 keep_db 时降噪后能量 ≥ 送进降噪那份的 keep_db 分贝才收。返回 (留下的段, 丢掉的段数)"""
    out, drop = [], 0
    for a, b in spy:
        if any(a < e and s < b for s, e in sp0):
            out.append((a, b))
            continue
        if b - a < EXTRA_MIN:
            drop += 1
            continue
        if keep_db is not None:
            ex = float(np.sqrt(np.mean(np.square(xn[a:b], dtype=np.float64))) + 1e-9)
            ey = float(np.sqrt(np.mean(np.square(y[a:b], dtype=np.float64))) + 1e-9)
            if 20 * np.log10(ey / ex) < keep_db:
                drop += 1
                continue
        out.append((a, b))
    return out, drop


def union_spans(a, b):
    """两组 (起, 止) 采样区间取并集，重叠或相接的合成一段，按起点排序"""
    out = []
    for s0, e0 in sorted(list(a) + list(b)):
        if out and s0 <= out[-1][1]:
            out[-1] = (out[-1][0], max(out[-1][1], e0))
        else:
            out.append((s0, e0))
    return out
