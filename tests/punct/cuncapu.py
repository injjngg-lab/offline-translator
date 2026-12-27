#!/usr/bin/env python3
"""越南语补标点 CunCAPU（D-004N）的最小调用：没标点、全小写的识别文字 → 加标点和句首大写，不改字、不改词序。

按模型自带的 docs/ONNX_CONTRACT.md 写（音节查表 + blake2b 哈希、字符、4 个特征、整段一次）。
只处理识别结果这种纯文字：没有网址、代码、引号这类要保护的片段。
want_scores=True 时同时给每个音节后面“断开”的把握（1 − 不加标点的概率），草稿可自己定门槛。
用法：python3 cuncapu.py 模型目录 < 每行一段
"""
import hashlib
import json
import sys
import unicodedata
from pathlib import Path

import numpy as np

LEAD = "\"'([`{«‘‚“„‹《「『【〝"
TRAIL = "!\"%),.:;?]}»’”›》」』】〞"
PUNCT = ["", ",", ".", ":", "?", "!"]


class Capu:
    def __init__(self, model_dir, threads=1):
        import onnxruntime as ort
        d = Path(model_dir)
        v = json.load(open(d / "vocab.json", encoding="utf-8"))
        self.syll, self.chars, self.buckets, self.maxc = v["syll"], v["chars"], v["hash_buckets"], v["max_chars"]
        self.n = len(self.syll)
        so = ort.SessionOptions()
        so.intra_op_num_threads = threads
        self.sess = ort.InferenceSession(str(d / "cun-capu.onnx"), so, providers=["CPUExecutionProvider"])

    def _id(self, low):
        if low in self.syll:
            return self.syll[low]
        h = int.from_bytes(hashlib.blake2b(low.encode("utf-8"), digest_size=8).digest(), "little")
        return self.n + 1 + h % self.buckets

    def tokens(self, text):
        out = []
        for tok in unicodedata.normalize("NFC", text).split():
            core = tok.lstrip(LEAD).rstrip(TRAIL)
            if any(c.isalnum() for c in core):
                out.append(core)
        return out

    def predict(self, toks):
        T = len(toks)
        ids = np.zeros((1, T), np.int64)
        cid = np.zeros((1, T, self.maxc), np.int64)
        cm = np.zeros((1, T, self.maxc), np.float32)
        ft = np.zeros((1, T, 4), np.float32)
        for i, t in enumerate(toks):
            low = t.lower()
            ids[0, i] = self._id(low)
            for j, ch in enumerate(low[:self.maxc]):
                cid[0, i, j] = self.chars.get(ch, 0)
                cm[0, i, j] = 1
            ft[0, i] = [any(c.isdigit() for c in t), any(not c.isalnum() for c in t), t[:1].isupper() and t[1:].islower(), t.isupper() and len(t) > 1]
        p, c = self.sess.run(None, {"syll_ids": ids, "char_ids": cid, "char_mask": cm, "feats": ft, "mask": np.ones((1, T, 1), np.float32)})
        return p[0], c[0]

    def restore(self, text, stream=False, want_scores=False):
        toks = self.tokens(text)
        if not toks:
            return (text, []) if want_scores else text
        p, c = self.predict(toks[:512])   # 识别结果一段远不到 512 个音节；更长的照契约开窗，这里不需要
        e = np.exp(p - p.max(-1, keepdims=True))
        prob = e / e.sum(-1, keepdims=True)
        out, cap = [], not stream
        for i, t in enumerate(toks[:512]):
            w = t
            ci = int(c[i].argmax())
            if t.islower():
                if ci == 1 or cap:
                    w = t[:1].upper() + t[1:]
                elif ci == 2:
                    w = t.upper()
            mark = PUNCT[int(p[i].argmax())]
            if stream and i == len(toks) - 1:
                mark = ""
            out.append(w + mark)
            cap = mark in (".", "?", "!")
        res = " ".join(out + toks[512:])
        return (res, [float(1 - x[0]) for x in prob]) if want_scores else res


if __name__ == "__main__":
    m = Capu(sys.argv[1])
    for line in sys.stdin:
        print(m.restore(line.strip()))
