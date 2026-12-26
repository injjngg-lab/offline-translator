"""母语者远讲、嘈杂日常对话训练料：CHiME-6 训练集（美国家庭聚餐，4 人一场，CC BY-SA 4.0，OpenSLR 150）→ Nano 微调用的句子包（D-014E）。

来由：用户 12-25“还是以英语母语为主”。每句切两份：
  close/  说话人自己戴的麦（老师标注用它；训练时再加噪）
  far/    同一句在房间里远处麦克风录到的真远讲真噪声（几个阵列里挑和近讲起伏最像的一个；有别人抢话的句子不出远讲）
测试集（real-en 的 chime6 120 句）全部来自 eval 场次 S01，这里只读 train 场次，不重叠。
压缩包 97 GB，边下边切不落盘。用法：python3 build_chime6.py 输出目录 [最多几场]
"""
import collections
import io
import json
import queue
import re
import subprocess
import sys
import tarfile
import threading
import time
from pathlib import Path

import numpy as np
import soundfile as sf

OUT = Path(sys.argv[1])
MAX = int(sys.argv[2]) if len(sys.argv) > 2 else 99
HOSTS = ["https://openslr.elda.org", "https://openslr.trmal.net"]
SIZE, STEP, PAR = 97238876482, 64 << 20, 8
SR = 16000
OUT.mkdir(parents=True, exist_ok=True)


class Reader(io.RawIOBase):
    """并行分段下载、按顺序吐出来的数据流"""

    def __init__(self):
        self.q = [queue.Queue(2) for _ in range(PAR)]
        self.k, self.buf, self.stop = 0, b"", False
        for i in range(PAR):
            threading.Thread(target=self.work, args=(i,), daemon=True).start()

    def work(self, i):
        n = i
        while n * STEP < SIZE and not self.stop:
            a, b = n * STEP, min(SIZE, (n + 1) * STEP) - 1
            for t in range(12):
                r = subprocess.run(["curl", "-fsS", "-m", "600", "--connect-timeout", "20", "-r", f"{a}-{b}",
                                    HOSTS[(i + t) % len(HOSTS)] + "/resources/150/CHiME6_train.tar.gz"], capture_output=True)
                if r.returncode == 0 and len(r.stdout) == b - a + 1:
                    break
                time.sleep(5 * (t + 1))
            else:
                self.q[i].put(None)
                return
            self.q[i].put(r.stdout)
            n += PAR

    def readable(self):
        return True

    def read(self, n=-1):
        while len(self.buf) < n and self.k * STEP < SIZE:
            b = self.q[self.k % PAR].get()
            if b is None:
                raise OSError("下载断了")
            self.buf += b
            self.k += 1
        r, self.buf = self.buf[:n], self.buf[n:]
        return r


def sec(s):
    h, m, x = s.split(":")
    return int(h) * 3600 + int(m) * 60 + float(x)


def load_text():
    r = subprocess.run(["curl", "-fsSL", "--retry", "5", HOSTS[0] + "/resources/150/CHiME6_transcriptions.tar.gz"], capture_output=True, check=True)
    S = {}
    for m in (t := tarfile.open(fileobj=io.BytesIO(r.stdout))):
        g = re.search(r"/train/(S\d+)\.json$", m.name)
        if not g:
            continue
        us = []
        for u in json.load(t.extractfile(m)):
            us.append(dict(a=sec(u["start_time"]), b=sec(u["end_time"]), spk=u["speaker"], text=u["words"].strip()))
        for i, u in enumerate(us):
            ov = sum(max(0, min(u["b"], v["b"]) - max(u["a"], v["a"])) for v in us if v["spk"] != u["spk"])
            u["ov"] = ov / max(0.1, u["b"] - u["a"])
            u["id"] = f"{g[1]}_{u['spk']}_{int(u['a'] * 100):07d}"
        S[g[1]] = [u for u in us if 1.5 <= u["b"] - u["a"] <= 20 and "[" not in u["text"] and len(re.findall(r"[A-Za-z0-9']+", u["text"])) >= 3]
    return S


def env(x):
    n = len(x) // 320
    e = np.log((x[:n * 320].reshape(n, 320).astype(np.float32) ** 2).mean(axis=1) + 1e-7)
    e = np.convolve(e, np.ones(5) / 5, mode="same")
    return e - e.mean()


def corr(a, b):
    n = min(len(a), len(b))
    a, b = a[:n], b[:n]
    return float((a * b).sum() / (np.sqrt((a ** 2).sum() * (b ** 2).sum()) + 1e-9))


def cut(x, u, pad=0.15):
    return x[max(0, int((u["a"] - pad) * SR)):int((u["b"] + pad) * SR)]


S = load_text()
print("场次", {k: len(v) for k, v in S.items()}, flush=True)
mf = open(OUT / "manifest.jsonl", "w", encoding="utf-8")
close, far, cur = {}, collections.defaultdict(list), None
tot, t0, done = collections.Counter(), time.time(), 0


def flush(s):
    """一场的近讲、远讲都到齐了：写句子"""
    global close, far, done
    for u in S.get(s, []):
        c = close.get(u["id"])
        if c is None or len(c) < SR:
            continue
        (OUT / "close").mkdir(exist_ok=True)
        (OUT / "far").mkdir(exist_ok=True)
        d = dict(id=u["id"], wav=f"close/{u['id']}.flac", text=u["text"], dur=round(len(c) / SR, 2), spk=u["spk"], ses=s, src="chime6", ov=round(u["ov"], 2))
        sf.write(OUT / d["wav"], c, SR, subtype="PCM_16")
        tot["close"] += len(c) / SR / 3600
        if u["ov"] < 0.1 and far[u["id"]]:
            e = env(c)
            k, f = max(((corr(e, env(x)), x) for x in far[u["id"]] if len(x) > SR), key=lambda v: v[0], default=(0, None))
            d["far_corr"] = round(k, 2)
            if k >= 0.45:
                d["far"] = f"far/{u['id']}.flac"
                pk = np.abs(f.astype(np.float32)).max()
                g = min(20.0, 9000 / (pk + 1))   # 远处麦录得很小，放大到正常再存，免得量化噪声
                sf.write(OUT / d["far"], (f * g).astype(np.int16), SR, subtype="PCM_16")
                tot["far"] += len(f) / SR / 3600
        mf.write(json.dumps(d, ensure_ascii=False) + "\n")
        tot["n"] += 1
    mf.flush()
    done += 1
    print(f"{s} 完成：累计 {tot['n']} 句，近讲 {tot['close']:.1f} 小时，远讲 {tot['far']:.1f} 小时，用时 {(time.time() - t0) / 60:.0f} 分", flush=True)
    close, far = {}, collections.defaultdict(list)


rd = Reader()
gz = subprocess.Popen(["gzip", "-dc"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, bufsize=1 << 20)


def feed():
    try:
        while b := rd.read(1 << 20):
            gz.stdin.write(b)
        gz.stdin.close()
    except (BrokenPipeError, OSError) as e:
        print("供流结束：", e, flush=True)
        gz.kill()   # 下载断了：已写完的场次照样能用


threading.Thread(target=feed, daemon=True).start()
tar = tarfile.open(fileobj=gz.stdout, mode="r|", bufsize=1 << 20)
try:
    for m in tar:
        g = re.search(r"/(S\d+)_(P\d+|U\d+\.CH1)\.wav$", m.name)
        if g and g[1] != cur:
            if cur:
                flush(cur)
                if done >= MAX:
                    cur = None
                    break
            cur = g[1]
        if not g:
            continue
        x, sr = sf.read(io.BytesIO(tar.extractfile(m).read()), dtype="int16", always_2d=True)
        assert sr == SR, sr
        x = x.astype(np.int32).mean(axis=1).astype(np.int16)   # 随身麦是左右耳两路，取平均；远讲只有一路
        for u in S.get(cur, []):
            if g[2].startswith("P"):
                if u["spk"] == g[2]:
                    close[u["id"]] = cut(x, u)
            elif u["ov"] < 0.1:
                far[u["id"]].append(cut(x, u))
        print("  ", m.name.rsplit("/", 1)[-1], f"{(time.time() - t0) / 60:.1f} 分", flush=True)
    if cur:
        flush(cur)
except (tarfile.ReadError, EOFError, OSError) as e:
    print("提前结束：", type(e).__name__, e, flush=True)
rd.stop = True
gz.kill()
mf.close()
json.dump({**tot, "sessions": done}, open(OUT / "stats.json", "w"))
print("合计", dict(tot), "场次", done, flush=True)
