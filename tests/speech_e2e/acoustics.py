"""声学条件模拟：把一句录音变成“真机上收到的样子”。

条件（每种都用固定随机种子，按句子 id 派生，可重复）：
  clean  ：原样，只在前后补静音（App 收音是连续的，句子前后总有一段环境声）；
  phone  ：对方的声音从另一台手机外放出来（小喇叭：300–7000 Hz 带通、3 kHz 附近略突出、轻微削波），
           在普通房间里（混响 RT60 0.25–0.5 秒），咖啡馆式底噪（远处人声嘈杂 + 粉红噪声，SNR 15–22 dB），手机麦克风自动增益；
  noisy  ：远场 + 嘈杂：人站得远（混响 RT60 0.5–0.8 秒、直达声弱），街头/餐馆底噪（人声嘈杂 + 低频轰鸣，SNR 6–10 dB）。
人声嘈杂用同语种其他真人录音叠出来（4–6 个人同时说，听得出是人声但听不清内容），更接近真实场景里的干扰。
"""
import zlib

import numpy as np
from scipy import signal

SR = 16000
CONDITIONS = ("clean", "phone", "noisy")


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
