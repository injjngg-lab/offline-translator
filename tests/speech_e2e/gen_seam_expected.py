#!/usr/bin/env python3
"""生成 app/src/test/resources/seam_merge_expected.json：SeamMergeMirrorTest 用它核对 SeamMerge.kt 和 seam_merge.py 一致。

用仓库里的英语长段台词（scripts_longform/en.jsonl）造切口：在一段话中间切一刀，两侧各带几个词的重叠，
再按切口附近常见的识别错误加噪（被切到的词丢掉或只剩半截、个别词认错或漏掉），固定随机种子。
"""
import json
import os
import random
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import seam_merge as sm  # noqa: E402

OUT = os.path.join(HERE, "..", "..", "app", "src", "test", "resources", "seam_merge_expected.json")


def noisy(words, rng, head_cut, tail_cut, vocab):
    out = []
    for i, w in enumerate(words):
        edge = min(i, len(words) - 1 - i)
        if (i == 0 and head_cut) or (i == len(words) - 1 and tail_cut):
            r = rng.random()
            if r < 0.5:
                continue
            if r < 0.8 and len(w) >= 4:
                k = rng.randint(2, len(w) - 1)
                out.append(w[-k:] if i == 0 else w[:k])
                continue
        r = rng.random()
        drop, sub = (0.15, 0.10) if edge < 2 else (0.04, 0.03)
        if r < drop:
            continue
        if r < drop + sub:
            out.append(rng.choice(vocab))
            continue
        out.append(w)
    return out


def main():
    rng = random.Random(20261224)
    dialogs = {}
    for line in open(os.path.join(HERE, "scripts_longform", "en.jsonl"), encoding="utf-8"):
        c = json.loads(line)
        dialogs.setdefault(c["dlg"], []).append(c["text"])
    texts = [" ".join(v).split() for v in dialogs.values()]
    texts = [t for t in texts if len(t) >= 60]
    vocab = sorted({w for t in texts for w in t if len(w) >= 3})
    cases, trims = [], []
    for n in range(400):
        t = rng.choice(texts)
        cut = rng.randint(25, len(t) - 25)
        ov = rng.choice([0, 0, 2, 3, 4, 4, 5, 6, 7])       # 每侧重叠几个词（0 = 没有重叠）
        a = noisy(t[cut - 20:cut + ov], rng, False, ov > 0, vocab)
        b = noisy(t[cut - ov:cut + 20], rng, ov > 0, False, vocab)
        if rng.random() < 0.5 and a:
            a[-1] = a[-1].rstrip(".,!?") + "."              # 识别模型爱在段尾补句号
        if b:
            b[0] = b[0][:1].upper() + b[0][1:]
        secs = round(2 * ov / 3.6, 2)
        mid = rng.random() < 0.8
        words, how = sm.join(" ".join(a), " ".join(b), secs, mid)
        cases.append({"a": " ".join(a), "b": " ".join(b), "overlap": secs, "mid": mid, "out": " ".join(words), "how": how})
        t, th = sm.trim_head(" ".join(a), " ".join(b), secs)
        trims.append({"a": " ".join(a), "b": " ".join(b), "overlap": secs, "out": t, "how": th})
    hows = {}
    for c in cases:
        hows[c["how"]] = hows.get(c["how"], 0) + 1
    ratios = []
    for _ in range(200):
        x, y = rng.choice(vocab), rng.choice(vocab)
        if rng.random() < 0.5:
            y = x[: rng.randint(1, len(x))] + rng.choice(vocab)[: rng.randint(0, 3)]
        x, y = sm.key(x), sm.key(y)
        ratios.append({"a": x, "b": y, "ratio": round(__import__("difflib").SequenceMatcher(None, x, y).ratio(), 6), "sim": sm.wsim(x, y)})
    json.dump({"join": cases, "trim": trims, "ratio": ratios}, open(OUT, "w", encoding="utf-8"), ensure_ascii=False, indent=0)
    print(len(cases), "例", hows)


if __name__ == "__main__":
    main()
