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

D-011 第 6 项加的三种“卧室里”的条件（EXTRA_CONDITIONS；默认不跑，e2e_bench.py asr --conds 里点名才跑，
所以原来三种条件的结果和 baseline 一个数都不变）：
  close   ：贴着手机小声说（近讲）：低频抬高（近讲效应）、爆破音喷麦、句首吸气/句中换气/句尾呼气声、几乎没有混响，
            小声说话所以话筒本底噪声相对更响（SNR 22–30 dB）；
  muffled ：被窝里/隔着被子、脸埋在枕头里：高频被布料吃掉（1.2–2.5 kHz 以上每倍频程掉 12 dB，再整体压一档）、
            200–400 Hz 发闷的共振、呼吸声更响、被子窸窣声（一阵一阵）、话筒本底噪声（SNR 18–26 dB）；
  room    ：录音棚干净的合成音套上真人对话录音的“话筒和房间”：从同语种真人录音里随机挑一条，把长时频谱（话筒音色）
            对过去（±12 dB 以内）、把那条录音安静处的底噪按原来的响度垫在下面，再过一遍普通房间混响（RT60 0.3–0.6 秒）。
            起因：D-011 换的英语合成参考音色是录音棚录的，比真人录音干净，整链路反而比旧包好认。
  whisper ：D-014（即时翻译调研 J4）贴着手机气声耳语：声带不振动。按“伪耳语”做法（Lin 等 arXiv 2311.05179：
            LPC 声道包络 + 白噪声激励 + 共振峰上移）逐帧重合成：保留 LPC 16 阶包络、激励换成同能量白噪声，
            2 kHz 以下的共振峰上移 80–200 Hz、带宽放宽，500 Hz 以下削掉（耳语没有基频能量），
            再按贴近小声叠呼吸声和话筒本底噪声（SNR 12–20 dB，耳语比小声更轻）。
"""
import json
import os
import re
import zlib

import numpy as np
from scipy import signal

SR = 16000
CONDITIONS = ("clean", "phone", "noisy")
EXTRA_CONDITIONS = ("close", "muffled", "room", "whisper")   # D-011 第 6 项：卧室里的三种 + D-014 耳语（默认不跑）
# D-001Q（12-22，线程“排查中英识别为什么差并改进”）：按真实用法量的两种条件（点名才跑，原来三种条件一个数都不变）
USAGE_CONDITIONS = ("near", "far", "phone_noecho", "scene_near", "scene_far")
# R61（12-22 用户：“有时候在公交车，火车站，地铁，机场，餐厅，商场等环境”）：按场景取实录噪声。
# 每个场景 = [(噪声库, 类别, 来源前缀)]；noise-bank（NOISE_BANK）+ 场景库（SCENE_BANK，scene_bank.py，TUT 2018）。
# 车站、机场再叠广播声（pa_speaker + 大厅混响）。每句按 id 轮换场景，scene_near / scene_far 的距离和信噪比同 near / far。
SCENES = {
    "bus": [("noise", "transport", ("demand-tbus", "chime3-bus")), ("scene", "tut_bus", None)],
    "metro": [("noise", "transport", ("demand-tmetro",)), ("scene", "tut_metro", None)],
    "station": [("noise", "transport", ("demand-pstation",)), ("scene", "tut_metro_station", None)],
    "airport": [("scene", "tut_airport", None)],
    "restaurant": [("noise", "restaurant", None)],
    "mall": [("scene", "tut_shopping_mall", None)],
}
SCENE_ZH = {"bus": "公交车", "metro": "地铁车厢", "station": "火车站/地铁站", "airport": "机场", "restaurant": "餐厅", "mall": "商场"}
PA_SCENES = ("station", "airport")
# 第三轮排查 G7（12-27）：小声。小米普通话模型对音量很敏感，小声时漏字多，选型要一起看这一栏（点名才跑）。
# 做法：在 clean 的基础上把人声整体压低 6 / 12 dB，话筒本底噪声保持同一个绝对电平（不跟着压低），
# 所以越小声信噪比越低——和真人离远一点、说得轻一点时手机收到的一样。不做自动增益：App 里的放大（AutoGain）另算。
QUIET_CONDITIONS = ("quiet6", "quiet12")
QUIET_FLOOR_DBFS = -66.0   # 话筒本底噪声（均方根，相对满幅），普通手机安静房间里大致这个量级
ALL_CONDITIONS = CONDITIONS + EXTRA_CONDITIONS + USAGE_CONDITIONS + QUIET_CONDITIONS
COND_ZH = {"clean": "干净", "phone": "外放", "noisy": "嘈杂", "close": "贴近小声", "muffled": "被窝闷声", "room": "真人话筒房间声", "whisper": "贴近耳语",
           "near": "日常近讲（手持 20–40 厘米，真实噪声 10–20 dB）", "phone_noecho": "外放（不加朗读回声）",
           "far": "桌上远讲（0.5–1.5 米，真实噪声 5–15 dB）",
           "scene_near": "场景实录·近讲", "scene_far": "场景实录·远讲",
           "quiet6": "小声（压低 6 dB）", "quiet12": "很小声（压低 12 dB）"}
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
        return self.clip_row(items[int(rng.integers(len(items)))], n, rng)

    def rows(self, cat, srcs=None):
        """cat 类里来源以 srcs 里某个开头的那些段（srcs 为空 = 全部）"""
        return [r for r in self.by.get(cat, []) if not srcs or r["src"].startswith(tuple(srcs))]

    def clip_row(self, r, n, rng):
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


_SCENE_BANK = None


def scene_bank():
    """场景库（环境变量 SCENE_BANK 指向 scene_bank.py 的产物目录；没有就是空库）"""
    global _SCENE_BANK
    if _SCENE_BANK is None:
        _SCENE_BANK = NoiseBank(os.environ.get("SCENE_BANK", ""))
    return _SCENE_BANK


def scene_noise(scene, n, rng, nb):
    """这个场景的一段实录噪声；场景里一段素材都没有返回 None"""
    cands = []
    for which, cat, srcs in SCENES[scene]:
        b = nb if which == "noise" else scene_bank()
        cands += [(b, r) for r in b.rows(cat, srcs)]
    if not cands:
        return None
    b, r = cands[int(rng.integers(len(cands)))]
    return b.clip_row(r, n, rng)


def scene_plan(key):
    return tuple(SCENES)[zlib.crc32(f"{key}|scene".encode()) % len(SCENES)]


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
    if cond in QUIET_CONDITIONS or re.fullmatch(r"quiet\d+", cond):   # 12-29：quiet24 / quiet32 = 真机那种极小声（放大前人声约 −60 dBFS）
        return _apply_quiet(wav, cond, key, pool, lead, trail)
    if cond in EXTRA_CONDITIONS:
        return _apply_bedroom(wav, cond, key, pool, lead, trail)
    if nb and cond == "phone_noecho":
        return _apply_real(wav, "phone", key, pool, nb, lead, trail, echo=False)
    if nb and cond == "near":
        return _apply_near(wav, key, pool, nb, lead, trail)
    if nb and cond == "far":
        return _apply_near(wav, key, pool, nb, lead, trail, far=True)
    if nb and cond in ("scene_near", "scene_far"):
        return _apply_scene(wav, key, pool, nb, lead, trail, far=cond == "scene_far")
    if nb and cond in ("phone", "noisy"):
        return _apply_real(wav, cond, key, pool, nb, lead, trail)
    meta = {} if cond == "clean" else {"noise": "synthetic"}
    return _apply_synth(wav, cond, key, pool, lead, trail), meta


def _apply_quiet(wav, cond, key, pool=None, lead=0.6, trail=1.2):
    """G7 小声：clean 那一版整体压低 N dB，再垫一层固定电平的话筒本底噪声（粉红 + 白，按句子固定种子）"""
    db = float(cond[len("quiet"):])
    y = _apply_synth(wav, "clean", key, pool, lead, trail) * np.float32(10 ** (-db / 20))
    rng = _rng(key, cond)
    nz = 0.7 * pink(len(y), rng) + 0.3 * rng.standard_normal(len(y)).astype(np.float32)
    nz = nz / (np.sqrt(np.mean(nz ** 2)) + 1e-9) * np.float32(10 ** (QUIET_FLOOR_DBFS / 20))
    out = (y + nz).astype(np.float32)
    sp = float(np.sqrt(np.mean(y ** 2)) + 1e-12)
    return out, {"noise": "mic_floor", "snr": float(round(20 * np.log10(sp / 10 ** (QUIET_FLOOR_DBFS / 20)), 1)), "gain_db": -db}


# ---------------------------------------------------------------- D-011 第 6 项：卧室里的三种条件
def _env(n, attack, release):
    """一口气的响度包络：升 attack、降 release（余弦），n 个采样点"""
    a = max(int(n * attack), 1)
    r = max(int(n * release), 1)
    e = np.ones(n, np.float32)
    e[:a] = 0.5 - 0.5 * np.cos(np.pi * np.arange(a) / a)
    e[n - r:] *= (0.5 + 0.5 * np.cos(np.pi * np.arange(r) / r)).astype(np.float32)
    return e


def breath(sec, rng, kind="in"):
    """一口呼吸声：吸气偏亮（1–5 kHz）、起得慢收得快；呼气偏暗（0.3–2.5 kHz）、起得快拖得长。"""
    n = int(sec * SR)
    w = rng.standard_normal(n).astype(np.float32)
    lo, hi = ((1000, 5000) if kind == "in" else (300, 2500))
    lo, hi = lo * rng.uniform(0.8, 1.2), hi * rng.uniform(0.85, 1.15)
    sos = signal.butter(2, [lo, min(hi, 7600)], btype="band", fs=SR, output="sos")
    w = signal.sosfilt(sos, w).astype(np.float32)
    w *= _env(n, 0.55, 0.25) if kind == "in" else _env(n, 0.15, 0.6)
    # 气流不稳：慢抖动
    w *= (1.0 + 0.25 * np.sin(2 * np.pi * rng.uniform(6, 14) * np.arange(n) / SR + rng.uniform(0, 6.28))).astype(np.float32)
    return w / (np.sqrt(np.mean(w ** 2)) + 1e-9)


def speech_gaps(x, min_ms=220, frame_ms=20):
    """句子里的停顿（响度低于句子响度 −30 dB、持续 min_ms 以上）：返回 [(起点, 终点)]（采样点）"""
    f = int(SR * frame_ms / 1000)
    k = len(x) // f
    if k < 3:
        return []
    e = np.sqrt(np.mean(x[: k * f].reshape(k, f) ** 2, axis=1) + 1e-12)
    quiet = e < np.percentile(e, 90) * 0.03
    gaps, st = [], None
    for i, q in enumerate(list(quiet) + [False]):
        if q and st is None:
            st = i
        elif not q and st is not None:
            if 0 < st and i < k and (i - st) * frame_ms >= min_ms:
                gaps.append((st * f, i * f))
            st = None
    return gaps


def add_breaths(y, x_start, x, rng, level_db, lowpass=None):
    """在句首前（吸气）、句中停顿（换气）、句尾后（呼气）加呼吸声。y：前后补了静音的整段；x_start：句子在 y 里的起点。
    level_db：呼吸声比句子响度低多少 dB（负数）。返回加了几口。"""
    sp = np.sqrt(np.mean(x[np.abs(x) > 0.02 * np.abs(x).max()] ** 2)) if np.abs(x).max() > 0 else 1e-3
    spots = []
    if rng.random() < 0.85:   # 句首吸气：停在开口前 40–120 ms
        sec = rng.uniform(0.25, 0.5)
        spots.append((x_start - int(rng.uniform(0.04, 0.12) * SR) - int(sec * SR), sec, "in"))
    for a, b in speech_gaps(x):   # 句中换气：放在停顿中间，不超过停顿长度
        if rng.random() < 0.7:
            sec = min((b - a) / SR * 0.9, rng.uniform(0.2, 0.4))
            spots.append((x_start + (a + b) // 2 - int(sec * SR / 2), sec, "in"))
    if rng.random() < 0.7:    # 句尾呼气
        sec = rng.uniform(0.3, 0.7)
        spots.append((x_start + len(x) + int(rng.uniform(0.05, 0.25) * SR), sec, "out"))
    n = 0
    for st, sec, kind in spots:
        b = breath(sec, rng, kind) * sp * 10 ** ((level_db + rng.uniform(-4, 4)) / 20)
        if lowpass is not None:
            b = signal.sosfilt(lowpass, b).astype(np.float32)
        st = max(st, 0)
        b = b[: max(len(y) - st, 0)]
        y[st:st + len(b)] += b
        n += 1
    return n


def plosive_pops(x, rng, prob=0.35):
    """喷麦：响度突然起来的地方（爆破音）有一定概率带一下 50–150 Hz 的气流冲击（20–40 ms）"""
    f = int(0.01 * SR)
    k = len(x) // f
    if k < 5:
        return x
    e = np.sqrt(np.mean(x[: k * f].reshape(k, f) ** 2, axis=1) + 1e-12)
    peak = np.percentile(e, 95)
    y = x.copy()
    last = -99
    for i in range(2, k):
        if e[i] > 0.35 * peak and e[i] > 4 * e[i - 2] and i - last > 15 and rng.random() < prob:
            n = int(rng.uniform(0.02, 0.04) * SR)
            t = np.arange(n) / SR
            pop = np.sin(2 * np.pi * rng.uniform(50, 150) * t) * np.exp(-t / rng.uniform(0.006, 0.012))
            st = i * f
            n = min(n, len(y) - st)
            y[st:st + n] += (pop[:n] * peak * rng.uniform(1.5, 3.5)).astype(np.float32)
            last = i
    return y


def rustle(n, rng):
    """被子/床单窸窣声：一阵一阵的宽带噪声（低通 3 kHz），每阵 0.1–0.5 秒，响度乱抖"""
    out = np.zeros(n, np.float32)
    sos = signal.butter(2, [200, 3000], btype="band", fs=SR, output="sos")
    for _ in range(int(rng.integers(1, 2 + max(1, n // (2 * SR))))):
        m = int(rng.uniform(0.1, 0.5) * SR)
        st = int(rng.integers(0, max(n - m, 1)))
        w = signal.sosfilt(sos, rng.standard_normal(m)).astype(np.float32)
        jit = np.abs(signal.lfilter([1], [1, -0.97], rng.standard_normal(m))).astype(np.float32)
        w *= _env(m, 0.3, 0.4) * jit / (jit.max() + 1e-9)
        m = min(m, n - st)
        out[st:st + m] += w[:m] / (np.sqrt(np.mean(w ** 2)) + 1e-9) * rng.uniform(0.4, 1.0)
    return out


def mic_noise(n, rng):
    """手机话筒本底噪声：白噪声略带高频（小声说话、增益拉高时听得见的“沙沙”）"""
    w = rng.standard_normal(n).astype(np.float32)
    return (0.7 * w + 0.3 * pink(n, rng) * 20).astype(np.float32)


def ltas(x, nfft=512):
    """长时平均频谱（功率），只算有声音的帧"""
    f, t, z = signal.stft(x, fs=SR, nperseg=nfft, noverlap=nfft // 2)
    p = np.abs(z) ** 2
    e = p.sum(axis=0)
    keep = e > np.percentile(e, 60) if p.shape[1] > 5 else np.ones(p.shape[1], bool)
    return f, p[:, keep].mean(axis=1) + 1e-12


def noise_floor(x, nfft=512):
    """一条真人录音里安静处的底噪频谱（功率，取最安静的 10% 帧）和它相对有声帧的响度差（dB）"""
    f, t, z = signal.stft(x, fs=SR, nperseg=nfft, noverlap=nfft // 2)
    p = np.abs(z) ** 2
    e = p.sum(axis=0)
    if p.shape[1] < 10:
        return None, None
    q = p[:, e <= np.percentile(e, 10)].mean(axis=1) + 1e-14
    loud = p[:, e > np.percentile(e, 60)].mean(axis=1).sum()
    return q, 10 * np.log10(loud / (q.sum() + 1e-14))


def shaped_noise(n, spec, rng, nfft=512):
    """按给定功率谱（rfft 的 nfft/2+1 个点）造一段平稳噪声"""
    w = rng.standard_normal(n + nfft).astype(np.float32)
    h = np.fft.irfft(np.sqrt(spec))
    h = np.roll(h, nfft // 2) * np.hanning(nfft)
    return signal.fftconvolve(w, h, mode="same")[:n].astype(np.float32)


def match_mic(x, ref, max_db=12.0, nfft=512):
    """把 x 的长时频谱对到 ref（一条真人录音）上：按 1/3 倍频程平滑、限幅 ±max_db 的线性相位均衡"""
    _, px = ltas(x, nfft)
    f, pr = ltas(ref, nfft)
    g = 10 * np.log10(pr / px)
    g -= np.median(g[(f > 300) & (f < 3400)])            # 只改音色，不改响度
    sm = np.empty_like(g)
    for i, fi in enumerate(f):                             # 1/3 倍频程平滑
        sel = (f >= fi / 1.12) & (f <= fi * 1.12 + 1)
        sm[i] = g[sel].mean()
    sm = np.clip(sm, -max_db, max_db)
    h = np.fft.irfft(10 ** (sm / 20))
    h = np.roll(h, nfft // 2) * np.hanning(nfft)
    return signal.fftconvolve(x, h, mode="same").astype(np.float32)


def _apply_bedroom(wav, cond, key, pool, lead, trail):
    rng = _rng(key, cond + "|bed")
    x = wav.astype(np.float32)
    x = x / (np.abs(x).max() + 1e-9) * 0.5
    n_lead = int(lead * SR)
    pre, post = np.zeros(n_lead, np.float32), np.zeros(int(trail * SR), np.float32)
    meta = {}
    if cond == "close":
        x = plosive_pops(x, rng)
        # 近讲效应：200 Hz 以下抬 6–10 dB（一阶低架）
        gain = 10 ** (rng.uniform(6, 10) / 20)
        sos = signal.butter(1, rng.uniform(160, 260), btype="low", fs=SR, output="sos")
        x = (x + (gain - 1) * signal.sosfilt(sos, x)).astype(np.float32)
        y = np.concatenate([pre, x, post])
        y = signal.fftconvolve(y, rir(0.12, rng, direct=1.0))[: len(y)].astype(np.float32)   # 贴着话筒：几乎只有直达声
        nb = add_breaths(y, n_lead, x, rng, level_db=rng.uniform(-16, -8))
        snr = float(rng.uniform(22, 30))
        y = _mix(y, mic_noise(len(y), rng), snr)
        meta = {"noise": "close", "snr": round(snr), "breaths": nb}
    elif cond == "muffled":
        fc = float(rng.uniform(1200, 2500))
        sos = signal.butter(2, fc, btype="low", fs=SR, output="sos")       # 布料吃高频
        x = signal.sosfilt(sos, x).astype(np.float32)
        b, a = signal.iirpeak(rng.uniform(200, 400), 1.5, fs=SR)            # 被窝里发闷的共振
        x = (x + rng.uniform(0.5, 1.2) * signal.lfilter(b, a, x)).astype(np.float32)
        y = np.concatenate([pre, x, post])
        y = signal.fftconvolve(y, rir(0.1, rng, direct=1.0))[: len(y)].astype(np.float32)
        lp = signal.butter(2, fc * 1.5, btype="low", fs=SR, output="sos")
        nb = add_breaths(y, n_lead, x, rng, level_db=rng.uniform(-12, -5), lowpass=lp)
        sp = np.sqrt(np.mean(x[np.abs(x) > 0.02 * np.abs(x).max()] ** 2))
        y = y + rustle(len(y), rng) * sp * 10 ** (rng.uniform(-18, -8) / 20)
        snr = float(rng.uniform(18, 26))
        y = _mix(y, mic_noise(len(y), rng), snr)
        meta = {"noise": "muffled", "snr": round(snr), "lowpass": round(fc), "breaths": nb}
    elif cond == "whisper":
        x = whisperize(x, rng)
        y = np.concatenate([pre, x, post])
        y = signal.fftconvolve(y, rir(0.12, rng, direct=1.0))[: len(y)].astype(np.float32)
        nb = add_breaths(y, n_lead, x, rng, level_db=rng.uniform(-10, -4))
        snr = float(rng.uniform(12, 20))
        y = _mix(y, mic_noise(len(y), rng), snr)
        meta = {"noise": "whisper", "snr": round(snr), "breaths": nb}
    else:   # room：真人录音的话筒音色 + 那条录音的底噪 + 普通房间混响
        ref = pool[int(rng.integers(len(pool)))] if pool else None
        if ref is not None and len(ref) > SR:
            x = match_mic(x, ref)
        y = np.concatenate([pre, x, post])
        rt = float(rng.uniform(0.3, 0.6))
        y = signal.fftconvolve(y, rir(rt, rng, direct=rng.uniform(0.5, 1.0)))[: len(y)].astype(np.float32)
        snr = None
        if ref is not None and len(ref) > SR:
            spec, snr = noise_floor(ref)
            if spec is not None:
                snr = float(np.clip(snr, 12, 40))
                y = _mix(y, shaped_noise(len(y), spec, rng), snr)
        if snr is None:
            snr = 30.0
            y = _mix(y, pink(len(y), rng), snr)
        meta = {"noise": "room", "snr": round(snr), "rt60": round(rt, 2)}
    return agc(y, rng), meta


def whisperize(x, rng, order=16, win_ms=25, hop_ms=10):
    """伪耳语：逐帧 LPC 包络 + 白噪声激励重合成，共振峰（2 kHz 以下）上移、带宽放宽，低频削掉。"""
    from scipy.linalg import solve_toeplitz
    x = x.astype(np.float64)
    n, hop = int(SR * win_ms / 1000), int(SR * hop_ms / 1000)
    w = np.hanning(n)
    shift = rng.uniform(80, 200)
    pre = signal.lfilter([1, -0.9], [1], x)                       # 预加重，LPC 估包络更稳
    out = np.zeros(len(x) + n)
    norm = np.zeros(len(x) + n)
    for st in range(0, max(1, len(x) - n), hop):
        f = pre[st:st + n] * w
        if len(f) < n:
            break
        r = np.correlate(f, f, "full")[n - 1:n + order]
        e = float(np.dot(f, f))
        if r[0] < 1e-8:
            continue
        r[0] *= 1.0001
        a = solve_toeplitz(r[:order], -r[1:order + 1])
        poly = np.r_[1.0, a]
        roots = np.roots(poly)
        ang, mag = np.angle(roots), np.abs(roots)
        hz = np.abs(ang) * SR / (2 * np.pi)
        up = np.where(hz < 2000, shift, np.where(hz < 3000, shift * (3000 - hz) / 1000, 0.0))
        ang = np.sign(ang) * np.minimum(np.abs(ang) + up * 2 * np.pi / SR, np.pi - 1e-3)
        roots = np.minimum(mag, 0.985) * 0.99 * np.exp(1j * ang)    # 带宽放宽（耳语共振峰更宽）
        poly = np.real(np.poly(roots))
        exc = rng.standard_normal(n)
        y = signal.lfilter([1.0], poly, exc) * w
        ey = float(np.dot(y, y))
        if ey > 0:
            y *= np.sqrt(e / ey)
        out[st:st + n] += y * w
        norm[st:st + n] += w * w
    out = out[:len(x)] / np.maximum(norm[:len(x)], 1e-3)
    out = signal.lfilter([1], [1, -0.9], out)                     # 去加重
    sos = signal.butter(2, rng.uniform(400, 600), btype="high", fs=SR, output="sos")
    out = signal.sosfilt(sos, out)
    out = out / (np.abs(out).max() + 1e-9) * 0.5
    return out.astype(np.float32)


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


def _apply_real(wav, cond, key, pool, nb, lead, trail, force=None, echo=True):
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
        # phone_noecho（D-001Q）：随机数照样抽（同一句的喇叭/房间/底噪和 phone 完全一样），只是不叠回声，量回声占多少
        if pool and not echo:
            rng.integers(len(pool))
        elif pool:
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


def _apply_near(wav, key, pool, nb, lead, trail, far=False):
    """D-001Q“日常近讲”：按真实用法——手机拿在手里或放在面前 20–40 厘米，人对着手机说。
    依据：日常场景实测的谈话信噪比（听者 1 米处）大多 +5 到 +15 dB，只有很吵（>69–75 dB SPL）时才到 0 dB 以下
    （Smeds 2015 JAAA 26(2)；Weisser & Buchholz 2019 JASA 145(1)）；嘴到麦克风 20–40 厘米比 1 米近 2.5–5 倍，
    直达声高 8–14 dB。所以这里噪声取 noisy 同一批真实素材（七类轮换），信噪比 10–20 dB 均匀，近场混响 RT60 0.2–0.4 秒，
    不叠电视人声、不叠朗读回声（App 有回声消除和回声文字过滤）。noisy 那种 0/5 dB + 一半远讲保留作压力测试。"""
    # far（D-001Q，12-22 用户“抗噪音环境不能仅作近距离”）：手机放桌上、对方坐/站在对面 0.5–1.5 米——
    # 直达声弱（direct 0.3–0.6）、混响重（RT60 0.4–0.8 秒）、信噪比 5–15 dB（比近讲低约 5–10 dB）。
    rng = _rng(key, ("far" if far else "near") + "|real")
    x = wav.astype(np.float32)
    x = x / (np.abs(x).max() + 1e-9) * 0.5
    y = np.concatenate([np.zeros(int(lead * SR), np.float32), x, np.zeros(int(trail * SR), np.float32)])
    rt = float(rng.uniform(0.4, 0.8) if far else rng.uniform(0.2, 0.4))
    y = signal.fftconvolve(y, rir(rt, rng, direct=float(rng.uniform(0.3, 0.6)) if far else 1.0))[: len(y)].astype(np.float32)
    cat = NOISE_CATS[zlib.crc32(f"{key}|cat".encode()) % len(NOISE_CATS)]
    nz = babble(len(y), pool, rng, (5, 8)) if cat == "babble" else nb.clip(cat, len(y), rng)
    if nz is None:
        nz, cat = babble(len(y), pool, rng, (5, 8)), "babble"
    snr = float(rng.uniform(5, 15) if far else rng.uniform(10, 20))
    return agc(_mix(y, nz, snr), rng), {"noise": cat, "snr": round(snr), "rt60": round(rt, 2), "far": far}


def _apply_scene(wav, key, pool, nb, lead, trail, far=False):
    """R61 场景实录：同 near/far 的距离、混响、信噪比，噪声换成该场景的实录；车站/机场 60% 的句子再叠广播
    （同语种另一段录音经广播喇叭 + 大厅混响，响度和场景底噪相当，−3～+3 dB）。场景素材缺了退回 babble 并记下。"""
    rng = _rng(key, ("scene_far" if far else "scene_near") + "|real")
    scene = scene_plan(key)
    x = wav.astype(np.float32)
    x = x / (np.abs(x).max() + 1e-9) * 0.5
    y = np.concatenate([np.zeros(int(lead * SR), np.float32), x, np.zeros(int(trail * SR), np.float32)])
    rt = float(rng.uniform(0.4, 0.8) if far else rng.uniform(0.2, 0.4))
    y = signal.fftconvolve(y, rir(rt, rng, direct=float(rng.uniform(0.3, 0.6)) if far else 1.0))[: len(y)].astype(np.float32)
    nz = scene_noise(scene, len(y), rng, nb)
    src = scene
    if nz is None:
        nz, src = babble(len(y), pool, rng, (5, 8)), scene + "(缺素材,babble)"
    nz = nz / (np.sqrt(np.mean(nz ** 2)) + 1e-9)
    pa = False
    if scene in PA_SCENES and pool and rng.random() < 0.6:
        e = pool[int(rng.integers(len(pool)))]
        e = np.tile(e, int(np.ceil(len(y) / max(len(e), 1))) + 1)[: len(y)]
        e = signal.fftconvolve(pa_speaker(e, rng), hall_rir(float(rng.uniform(1.2, 2.0)), rng))[: len(y)].astype(np.float32)
        nz = nz + e / (np.sqrt(np.mean(e ** 2)) + 1e-9) * 10 ** (float(rng.uniform(-3, 3)) / 20)
        pa = True
    snr = float(rng.uniform(5, 15) if far else rng.uniform(10, 20))
    return agc(_mix(y, nz, snr), rng), {"noise": "scene_" + scene, "scene": scene, "scene_src": src, "pa": pa,
                                        "snr": round(snr), "rt60": round(rt, 2), "far": far}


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
