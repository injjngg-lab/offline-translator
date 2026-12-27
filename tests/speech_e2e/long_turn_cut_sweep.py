"""长段先切参数扫描（D-008H）：各语言把多句录音（先去掉首尾安静）拼成“一个人连着讲”，句间停顿随机 0.3–0.9 秒（固定种子），
每 8 句插一次 1.5 秒的真停顿；比较不同“满几秒 / 停多久就切”下：
- 每句说完到交出去识别翻译的等待（平均、九成句子不超过、最长）；
- 句中误切：交出时刻落在某句话中间（离这句开头、结尾都超过 0.2 秒）= 用户说的“一句没说完就跳”。

用法：python3 tests/speech_e2e/long_turn_cut_sweep.py <silero_vad.onnx> <语言=目录>... [--n 40]
"""
import argparse
import glob
import sys
from pathlib import Path

import numpy as np
import soundfile as sf

sys.path.insert(0, str(Path(__file__).resolve().parent))
import app_chain as ac  # noqa: E402

SR = ac.SR
CONFIGS = [  # (名字, long_cut, 满几秒, 停多久)
    ("关", False, 3.0, 0.5),
    ("3秒/0.5", True, 3.0, 0.5),
    ("3秒/0.4", True, 3.0, 0.4),
    ("3秒/0.3", True, 3.0, 0.3),
    ("2秒/0.5", True, 2.0, 0.5),
    ("2秒/0.4", True, 2.0, 0.4),
    ("2秒/0.3", True, 2.0, 0.3),
    ("1.5秒/0.4", True, 1.5, 0.4),
]


def trim(a, frame=320, db=-30.0, keep=0.1):
    """去掉录音首尾的安静（真人录音常带一两秒空白，不去掉的话“这句话的结尾”会算错）：
    以 20 ms 帧能量相对全段最响帧低于 db 分贝为安静，首尾各留 keep 秒。"""
    n = len(a) // frame
    if n < 3:
        return a
    e = np.sqrt((a[:n * frame].reshape(n, frame) ** 2).mean(1)) + 1e-9
    on = np.where(20 * np.log10(e / e.max()) > db)[0]
    if len(on) == 0:
        return a
    k = int(keep * SR)
    return a[max(0, on[0] * frame - k):min(len(a), (on[-1] + 1) * frame + k)]


def build(files, seed=7):
    rng = np.random.default_rng(seed)
    parts, t, spans = [], 0, []
    for i, f in enumerate(files):
        a, sr = sf.read(f, dtype="float32")
        if a.ndim > 1:
            a = a.mean(1)
        assert sr == SR, sr
        a = trim(a)
        spans.append((t, t + len(a)))
        gap = 1.5 if i % 8 == 7 else float(rng.uniform(0.3, 0.9))
        t += len(a) + int(gap * SR)
        parts += [a, np.zeros(int(gap * SR), dtype=np.float32)]
    return np.concatenate(parts), spans


def score(spans, ends):
    waits, mid = [], 0
    for s, e in spans:
        after = [h for h in ends if h >= e - SR // 10]
        waits.append(((after[0] if after else spans[-1][1]) - e) / SR)
    for h in ends:
        if any(s + SR // 5 < h < e - SR // 5 for s, e in spans):
            mid += 1
    w = np.array(waits)
    return w.mean(), np.percentile(w, 90), w.max(), mid, len(ends)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("vad")
    ap.add_argument("sets", nargs="+")
    ap.add_argument("--n", type=int, default=40)
    ap.add_argument("--configs", default="", help="只跑这些设置名，逗号分隔（如 关,3秒/0.5,2秒/0.5）")
    a = ap.parse_args()
    want = set(a.configs.split(",")) - {""}
    configs = [c for c in CONFIGS if not want or c[0] in want]
    print("| 语言 | 设置 | 平均等待 | 九成≤ | 最长 | 句中误切 | 段数 |")
    print("|---|---|---|---|---|---|---|")
    for item in a.sets:
        lang, d = item.split("=", 1)
        files = sorted(glob.glob(str(Path(d) / "**" / "*.wav"), recursive=True))[:a.n]
        x, spans = build(files)
        for name, lc, cs, cp in configs:
            ends = []
            ac.vad_segments(x, a.vad, long_cut=lc, cut_pause=cp, cut_seconds=cs, ends=ends)
            m, p90, mx, mid, k = score(spans, ends)
            print(f"| {lang} | {name} | {m:.2f} | {p90:.2f} | {mx:.2f} | {mid} | {k} |", flush=True)


if __name__ == "__main__":
    main()
