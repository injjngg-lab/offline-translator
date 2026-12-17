"""声学条件模拟：把一句录音变成“真机上收到的样子”。

条件（每种都用固定随机种子，按句子 id 派生，可重复）：
  clean  ：原样，只在前后补静音（App 收音是连续的，句子前后总有一段环境声）；
  phone  ：对方的声音从另一台手机外放出来（小喇叭：300–7000 Hz 带通、3 kHz 附近略突出、轻微削波），
           在普通房间里（混响 RT60 0.25–0.5 秒），咖啡馆式底噪（远处人声嘈杂 + 粉红噪声，SNR 15–22 dB），手机麦克风自动增益；
  noisy  ：真实噪声/背景声（12-14 用户要求“语料添加噪音、底噪、背景声”）：从 noise-bank（noise_bank.py，DEMAND/CHiME-3/
           ESC-50/MUSAN/音乐的实录）里按句子轮换类别 × 信噪比档混进去，人随机站近/站远（混响 RT60 0.2–0.8 秒）。
           类别 NOISE_CATS（餐厅、街道、交通、音乐电视、风雨、室内、人声嘈杂），信噪比 SNRS（20/10/5/0 dB），
           两者按句子 id 独立轮换，所以每个“类别×信噪比”格子句数差不多，报告里分档统计。
  phone 也改用真实底噪（餐厅/室内），并叠一点 App 自己朗读漏进麦克风的回声（回声抑制没消干净的残留）。
人声嘈杂用同语种其他真人录音叠出来（4–8 个人同时说，听得出是人声但听不清内容）。
没有 noise-bank 时退回原来的合成噪声（类别记为 synthetic）。
"""
import json
import os
import zlib

import numpy as np
from scipy import signal

SR = 16000
CONDITIONS = ("clean", "phone", "noisy")
NOISE_CATS = ("restaurant", "street", "transport", "music_tv", "wind_rain", "indoor", "babble")
NOISE_CAT_ZH = {"restaurant": "餐厅人声", "street": "街道车流", "transport": "公交地铁", "music_tv": "音乐电视",
                "wind_rain": "风声雨声", "indoor": "室内底噪", "babble": "人群嘈杂", "talker": "旁边有人说话", "synthetic": "合成噪声"}
SNRS = (20, 10, 5, 0)
# 噪声矩阵（D-006L，12-15 用户“增加有噪音、背景声的测试集”）：同一批句子 × 每类噪声 × 每档信噪比都测，每格句数相同
MATRIX_CATS = NOISE_CATS + ("talker",)


class NoiseBank:
    """noise-bank 目录（manifest.jsonl + 各类 flac）。按需读文件、缓存。"""

    def __init__(self, root):
        self.root = root
        self.by = {}
        self._cache = {}
        mf = os.path.join(root, "manifest.jsonl") if root else ""
        if mf and os.path.exists(mf):
            for l in open(mf, encoding="utf-8"):
                r = json.loads(l)
                self.by.setdefault(r["cat"], []).append(r)

    def __bool__(self):
        return bool(self.by)

    def clip(self, cat, n, rng):
        """取 n 个采样点的一段 cat 类噪声（随机文件、随机起点，不够长就首尾相接）；没有这类返回 None"""
        items = self.by.get(cat)
        if not items:
            return None
        r = items[int(rng.integers(len(items)))]
        x = self._cache.get(r["file"])
        if x is None:
            import soundfile as sf
            x, sr = sf.read(os.path.join(self.root, r["file"]), dtype="float32")
            if x.ndim > 1:
                x = x.mean(axis=1)
            if len(self._cache) > 200:
                self._cache.clear()
            self._cache[r["file"]] = x
        reps = int(np.ceil(n / len(x))) + 1
        st = int(rng.integers(0, len(x)))
        return np.tile(x, reps)[st:st + n].astype(np.float32)


_BANK = None


def bank(root=None):
    """全局噪声库：默认读环境变量 NOISE_BANK（目录）"""
    global _BANK
    if _BANK is None or (root and _BANK.root != root):
        _BANK = NoiseBank(root or os.environ.get("NOISE_BANK", ""))
    return _BANK


def noise_plan(key):
    """这句在 noisy 条件下用哪类噪声、多大信噪比（类别和信噪比按 id 独立轮换，可重复）"""
    h1, h2 = zlib.crc32(f"{key}|cat".encode()), zlib.crc32(f"{key}|snr".encode())
    return NOISE_CATS[h1 % len(NOISE_CATS)], SNRS[h2 % len(SNRS)]


def _rng(key, cond):
    return np.random.default_rng(zlib.crc32(f"{key}|{cond}".encode()))


def pink(n, rng):
    w = rng.standard_normal(n).astype(np.float32)
    b = np.fft.rfft(w)
    b /= np.maximum(np.sqrt(np.arange(len(b))), 1)
    return np.fft.irfft(b, n).astype(np.float32)


def brown(n, rng):
    w = np.cumsum(rng.standard_normal(n)).astype(np.float32)
    w = signal.lfilter([1, -1], [1, -0.995], w).astype(np.float32)
    return w


def rir(rt60, rng, direct=1.0, sr=SR):
    """简化的房间脉冲响应：直达声 + 几条早期反射 + 指数衰减的噪声尾巴"""
    n = int(sr * min(rt60 * 1.2, 1.2))
    t = np.arange(n) / sr
    tail = rng.standard_normal(n).astype(np.float32) * np.exp(-6.9 * t / rt60).astype(np.float32)
    tail[: int(0.004 * sr)] = 0
    tail *= 0.25
    h = tail
    h[0] += direct
    for _ in range(6):
        k = int(sr * rng.uniform(0.003, 0.03))
        h[k] += rng.uniform(-0.5, 0.5) * direct
    return h / (np.abs(h).sum() ** 0.5 + 1e-9)


def small_speaker(x, rng):
    """手机外放：带通 300–7000 Hz，2.5–3.5 kHz 小峰，轻微削波"""
    sos = signal.butter(4, [300, 7000], btype="band", fs=SR, output="sos")
    y = signal.sosfilt(sos, x).astype(np.float32)
    f0 = rng.uniform(2500, 3500)
    b, a = signal.iirpeak(f0, 2.0, fs=SR)
    y = (0.7 * y + 0.3 * signal.lfilter(b, a, y)).astype(np.float32)
    drive = rng.uniform(1.5, 3.0)
    y = y / (np.abs(y).max() + 1e-9)
    return (np.tanh(drive * y) / np.tanh(drive)).astype(np.float32)


def pa_speaker(x, rng):
    """公共广播喇叭（12-17 用户：机场/公交广播、导游扩音）：带通 300–4500 Hz、2 kHz 附近突出、压缩削波更重，
    远处第二只喇叭晚 40–120 ms 再来一遍（分布式广播常见的“重影”）。"""
    sos = signal.butter(4, [300, 4500], btype="band", fs=SR, output="sos")
    y = signal.sosfilt(sos, x).astype(np.float32)
    b, a = signal.iirpeak(rng.uniform(1600, 2600), 1.5, fs=SR)
    y = (0.6 * y + 0.4 * signal.lfilter(b, a, y)).astype(np.float32)
    drive = rng.uniform(2.5, 4.5)
    y = y / (np.abs(y).max() + 1e-9)
    y = (np.tanh(drive * y) / np.tanh(drive)).astype(np.float32)
    d = int(SR * rng.uniform(0.04, 0.12))
    y2 = np.zeros_like(y)
    y2[d:] = y[:-d] * rng.uniform(0.35, 0.6)
    return (y + y2).astype(np.float32)


def hall_rir(rt60, rng):
    """大厅（航站楼、车站、商场）长混响：衰减尾巴最长 2.5 秒，直达声弱。"""
    n = int(SR * min(rt60 * 1.1, 2.5))
    t = np.arange(n) / SR
    h = rng.standard_normal(n).astype(np.float32) * np.exp(-6.9 * t / rt60).astype(np.float32) * 0.3
    h[: int(0.01 * SR)] = 0
    h[0] += 0.5
    return h / (np.abs(h).sum() ** 0.5 + 1e-9)


def babble(n, pool, rng, k=(4, 6)):
    if not pool:
        return pink(n, rng)
    out = np.zeros(n, np.float32)
    for _ in range(int(rng.integers(k[0], k[1] + 1))):
        w = pool[int(rng.integers(len(pool)))]
        if len(w) < SR:
            continue
        reps = int(np.ceil(n / len(w))) + 1
        ww = np.tile(w, reps)
        st = int(rng.integers(0, len(w)))
        seg = ww[st:st + n]
        out += seg / (np.sqrt(np.mean(seg ** 2)) + 1e-9)
    # 周围的人离得远：过一遍混响、去掉一点高频
    out = signal.fftconvolve(out, rir(0.7, rng, direct=0.3))[:n].astype(np.float32)
    sos = signal.butter(2, 5000, btype="low", fs=SR, output="sos")
    return signal.sosfilt(sos, out).astype(np.float32)


def _mix(x, nz, snr_db):
    sp = np.sqrt(np.mean(x[np.abs(x) > 0.02 * np.abs(x).max()] ** 2)) if np.abs(x).max() > 0 else 1e-3
    nz = nz / (np.sqrt(np.mean(nz ** 2)) + 1e-9) * sp / (10 ** (snr_db / 20))
    return x + nz


def agc(x, rng, target=None):
    """手机麦克风的自动增益：峰值拉到 0.3–0.7"""
    target = target or rng.uniform(0.3, 0.7)
    return (x / (np.abs(x).max() + 1e-9) * target).astype(np.float32)


def apply(wav, cond, key, pool=None, lead=0.6, trail=1.2):
    """wav：16 kHz 单声道 float32；返回加了前后环境声的一段录音"""
    return apply_meta(wav, cond, key, pool, lead, trail)[0]


def apply_meta(wav, cond, key, pool=None, lead=0.6, trail=1.2):
    """同 apply，另外返回这句用了什么噪声：{"noise": 类别, "snr": dB, "rt60": 秒}（clean 为空）"""
    nb = bank()
    if cond.startswith("nz:"):   # 噪声矩阵：指定类别和信噪比（D-006L）
        _, cat, snr = cond.split(":")
        return _apply_real(wav, "noisy", key, pool, nb, lead, trail, force=(cat, float(snr)))
    if cond == "pa":
        return _apply_pa(wav, key, pool, nb, lead, trail)
    if nb and cond in ("phone", "noisy"):
        return _apply_real(wav, cond, key, pool, nb, lead, trail)
    meta = {} if cond == "clean" else {"noise": "synthetic"}
    return _apply_synth(wav, cond, key, pool, lead, trail), meta


def talker(n, pool, rng):
    """旁边有一个人在说话（同语种另一段真人录音，离得近、听得清，比 babble 难：识别容易把别人的话也写进来）"""
    if not pool:
        return pink(n, rng)
    w = pool[int(rng.integers(len(pool)))]
    w = np.tile(w, int(np.ceil(n / max(len(w), 1))) + 1)
    st = int(rng.integers(0, max(len(w) - n, 1)))
    seg = w[st:st + n].astype(np.float32)
    return signal.fftconvolve(seg, rir(0.4, rng, direct=0.8))[:n].astype(np.float32)


def matrix_conds(cats=MATRIX_CATS, snrs=SNRS):
    """噪声矩阵的全部条件名：nz:<类别>:<信噪比>"""
    return [f"nz:{c}:{s}" for c in cats for s in snrs]


def _apply_real(wav, cond, key, pool, nb, lead, trail, force=None):
    rng = _rng(key, cond + "|real" + (f"|{force[0]}|{force[1]}" if force else ""))
    x = wav.astype(np.float32)
    x = x / (np.abs(x).max() + 1e-9) * 0.5
    pre, post = np.zeros(int(lead * SR), np.float32), np.zeros(int(trail * SR), np.float32)
    if cond == "phone":
        x = small_speaker(x, rng)
        y = np.concatenate([pre, x, post])
        rt = float(rng.uniform(0.25, 0.5))
        y = signal.fftconvolve(y, rir(rt, rng, direct=1.0))[: len(y)].astype(np.float32)
        cat = "restaurant" if rng.random() < 0.5 else "indoor"
        nz = nb.clip(cat, len(y), rng)
        if nz is None:
            nz = babble(len(y), pool, rng)
            cat = "babble"
        snr = float(rng.uniform(15, 22))
        y = _mix(y, nz, snr)
        # App 自己朗读的回声残留：另一段人声（经小喇叭+房间），比对方声音低 15–25 dB
        if pool:
            e = pool[int(rng.integers(len(pool)))]
            e = small_speaker(np.tile(e, int(np.ceil(len(y) / max(len(e), 1))) + 1)[: len(y)], rng)
            e = signal.fftconvolve(e, rir(0.3, rng, direct=0.5))[: len(y)].astype(np.float32)
            y = _mix(y, e, float(rng.uniform(15, 25)))
        return agc(y, rng), {"noise": cat, "snr": round(snr), "rt60": round(rt, 2)}
    cat, snr = force if force else noise_plan(key)
    y = np.concatenate([pre, x, post])
    far = rng.random() < 0.5
    rt = float(rng.uniform(0.5, 0.8) if far else rng.uniform(0.2, 0.4))
    y = signal.fftconvolve(y, rir(rt, rng, direct=0.4 if far else 1.0))[: len(y)].astype(np.float32)
    if cat == "babble":
        nz = babble(len(y), pool, rng, (5, 8))
    elif cat == "talker":
        nz = talker(len(y), pool, rng)
    else:
        nz = nb.clip(cat, len(y), rng)
        if nz is None:
            nz, cat = babble(len(y), pool, rng, (5, 8)), "babble"
        elif cat == "music_tv" and pool and rng.random() < 0.5:
            # 电视：音乐/配乐上叠一个人说话（同语种另一段录音，经电视喇叭）
            tv = pool[int(rng.integers(len(pool)))]
            tv = np.tile(tv, int(np.ceil(len(y) / max(len(tv), 1))) + 1)[: len(y)]
            tv = small_speaker(tv, rng)
            nz = nz / (np.sqrt(np.mean(nz ** 2)) + 1e-9) + 0.8 * tv / (np.sqrt(np.mean(tv ** 2)) + 1e-9)
    return agc(_mix(y, nz, snr), rng), {"noise": cat, "snr": snr, "rt60": round(rt, 2), "far": far}


def _apply_pa(wav, key, pool, nb, lead, trail):
    """广播条件：广播喇叭 + 大厅混响 RT60 1.2–2.2 秒 + 车站/人声嘈杂/室内底噪，信噪比 8–15 dB。"""
    rng = _rng(key, "pa")
    x = wav.astype(np.float32)
    x = pa_speaker(x / (np.abs(x).max() + 1e-9) * 0.5, rng)
    y = np.concatenate([np.zeros(int(lead * SR), np.float32), x, np.zeros(int(trail * SR), np.float32)])
    rt = float(rng.uniform(1.2, 2.2))
    y = signal.fftconvolve(y, hall_rir(rt, rng))[: len(y)].astype(np.float32)
    cat = ("transport", "babble", "indoor")[int(rng.integers(3))]
    nz = None if cat == "babble" or not nb else nb.clip(cat, len(y), rng)
    if nz is None:
        nz, cat = babble(len(y), pool, rng, (6, 10)), "babble"
    snr = float(rng.uniform(8, 15))
    return agc(_mix(y, nz, snr), rng), {"noise": cat, "snr": round(snr), "rt60": round(rt, 2), "pa": True}


def _apply_synth(wav, cond, key, pool=None, lead=0.6, trail=1.2):
    rng = _rng(key, cond)
    x = wav.astype(np.float32)
    x = x / (np.abs(x).max() + 1e-9) * 0.5
    pre, post = np.zeros(int(lead * SR), np.float32), np.zeros(int(trail * SR), np.float32)
    if cond == "clean":
        y = np.concatenate([pre, x, post])
        nz = pink(len(y), rng)
        return agc(_mix(y, nz, 40), rng, 0.5)
    if cond == "phone":
        x = small_speaker(x, rng)
        y = np.concatenate([pre, x, post])
        y = signal.fftconvolve(y, rir(rng.uniform(0.25, 0.5), rng, direct=1.0))[: len(y)].astype(np.float32)
        nz = 0.7 * babble(len(y), pool, rng) / 1.0 + 0.3 * pink(len(y), rng) * 3
        return agc(_mix(y, nz, rng.uniform(15, 22)), rng)
    if cond == "noisy":
        y = np.concatenate([pre, x, post])
        y = signal.fftconvolve(y, rir(rng.uniform(0.5, 0.8), rng, direct=0.4))[: len(y)].astype(np.float32)
        b = babble(len(y), pool, rng, (5, 8))
        r = brown(len(y), rng)
        r = r / (np.sqrt(np.mean(r ** 2)) + 1e-9)
        b = b / (np.sqrt(np.mean(b ** 2)) + 1e-9)
        return agc(_mix(y, 0.6 * b + 0.4 * r, rng.uniform(6, 10)), rng)
    raise ValueError(cond)
