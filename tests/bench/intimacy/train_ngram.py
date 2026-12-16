#!/usr/bin/env python3
"""训练“亲密程度”打分小模型（字符/词特征 + 逻辑回归），写成 App 用的权重表。

  正例   tests/bench/intimacy/corpus/<语言>.pos*.jsonl（直白 x=2 / 暗示 x=1）
  硬反例 tests/bench/intimacy/corpus/<语言>.neg*.jsonl、<语言>.gen*.jsonl（长得像的普通话、约会闲聊、日常）
  通用反例（不进仓库，--neg 目录，和 finetune.py 的流水线同一布局）：
    osub/<语言>.txt  OpenSubtitles 单语字幕开头几十万句（老挝语没有字幕，放 NLLB 单语）；按位置前 60% 里
                     离床戏（词表认定的句子前后 30 句）远的拿来训练，后 40% 留作“连续字幕流”查误触发
    tato/<语言>.tsv  Tatoeba 导出（id、语言、句子），一半训练一半定校准线

产出：
  app/src/main/assets/intimacy/<语言>.bin（2^18 个 int8）和 meta.json 里这门语言的 scale / bias / q2 / q4
  --work 目录：sc-<语言>.json（测试台词的校准分）、stream-<语言>.npy/.json（字幕流），给 tune_rule.py 调对话规则

用法：python3 tests/bench/intimacy/train_ngram.py --neg /tmp/neg --work /tmp/intimacy-work [语言 ...]
需要 numpy、scipy、scikit-learn（只训练时用；App 和测试不需要）。
"""
import argparse
import json
import pickle
import random
import sys
import warnings
from pathlib import Path

import numpy as np
from scipy.sparse import csr_matrix, load_npz, save_npz, vstack
from sklearn.linear_model import LogisticRegression

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path[:0] = [str(ROOT / "tests" / "bench"), str(ROOT / "tests" / "adult_dialogue")]
import adult_lexicon as al  # noqa: E402
import dialogue_entry as de  # noqa: E402
import intimacy_score as isc  # noqa: E402

warnings.filterwarnings("ignore")
LANGS = ("zh", "en", "ja", "vi", "th", "lo")
VERSION = 1
BORROW = {"lo": "th"}  # 校准线借谁的（先训练被借的那门）


def load_jsonl(p):
    return [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()]


def mat(texts, lang):
    ind, ptr, dat = [], [0], []
    for t in texts:
        f = isc.feats(t, lang)
        ind += f
        ptr.append(len(ind))
        dat += [1.0 / max(1.0, len(f)) ** 0.5] * len(f)
    return csr_matrix((dat, ind, ptr), shape=(len(texts), 1 << isc.BITS), dtype=np.float32)


def general(neg_dir, work, lang, rng):
    """通用反例（带缓存：字幕逐句过词表和算特征都慢）。"""
    cache = work / f"gen-{lang}.pkl"
    if cache.exists():
        gen_tr, stream, seedz, tato_tr, tato_te = pickle.load(open(cache, "rb"))
        return gen_tr, stream, seedz, tato_tr, tato_te, load_npz(work / f"gen-{lang}.npz")
    subs = []
    p = neg_dir / "osub" / f"{lang}.txt"
    if p.exists():
        for l in open(p, encoding="utf-8", errors="replace"):
            l = " ".join(l.split())
            if not l:
                continue
            if lang == "lo" and not (4 <= len(l) <= 120 and sum("຀" <= c <= "໿" for c in l) > len(l) * 0.6):
                continue
            subs.append(l)
    seed = np.fromiter((al.is_adult(t, lang) for t in subs), bool, len(subs))
    far = np.ones(len(subs), bool)
    for i in np.flatnonzero(seed):
        far[max(0, i - 30):i + 31] = False
    cut = int(len(subs) * 0.6)
    idx = [i for i in range(cut) if far[i]]
    rng.shuffle(idx)
    gen_tr = [subs[i] for i in idx[:200000]]
    stream, seedz = subs[cut:], (~far[cut:]).tolist()
    tato = []
    tp = neg_dir / "tato" / f"{lang}.tsv"
    if tp.exists():
        for l in open(tp, encoding="utf-8", errors="replace"):
            c = l.rstrip("\n").split("\t")
            if len(c) >= 3 and 0 < len(c[2]) <= 150:
                tato.append(c[2])
    rng.shuffle(tato)
    tato_tr, tato_te = tato[:len(tato) // 2][:150000], tato[len(tato) // 2:][:100000]
    xg = mat(gen_tr + tato_tr, lang)
    pickle.dump((gen_tr, stream, seedz, tato_tr, tato_te), open(cache, "wb"))
    save_npz(work / f"gen-{lang}.npz", xg)
    return gen_tr, stream, seedz, tato_tr, tato_te, xg


def train(lang, neg_dir, work, a):
    rng = random.Random(0)
    c = HERE / "corpus"
    pos, hneg = [], []
    for f in sorted(c.glob(f"{lang}.pos*.jsonl")):
        pos += load_jsonl(f)
    for f in sorted(list(c.glob(f"{lang}.neg*.jsonl")) + list(c.glob(f"{lang}.gen*.jsonl"))):
        hneg += load_jsonl(f)
    gen_tr, stream, seedz, tato_tr, tato_te, xg = general(neg_dir, work, lang, rng)
    xp, xn = mat([p["text"] for p in pos], lang), mat([h["text"] for h in hneg], lang)
    x = vstack([xp, xn, xg])
    y = np.r_[np.ones(xp.shape[0]), np.zeros(xn.shape[0] + xg.shape[0])]
    w = np.r_[[a.wpos * (a.xw if p.get("x") == 2 else 1.0) for p in pos], np.full(xn.shape[0], a.wneg), np.ones(xg.shape[0])]
    m = LogisticRegression(C=a.c, max_iter=400).fit(x, y, sample_weight=w)
    wf, bias = m.coef_[0], float(m.intercept_[0])
    scale = float(np.abs(wf).max() / 127.0)
    wq = np.clip(np.round(wf / scale), -127, 127).astype(np.int8)

    def raw(texts):  # 用量化后的权重算，和 App 一致
        return (mat(texts, lang) @ wq.astype(np.float32)) * scale + bias if len(texts) else np.zeros(0)

    s_stream, s_tato = raw(stream), raw(tato_te)
    ref = np.sort(np.r_[s_stream[~np.array(seedz, bool)] if len(stream) else [], s_tato])[::-1]
    q2, q4 = float(ref[int(len(ref) * 1e-2)]), float(ref[int(len(ref) * 1e-4)])
    # 两个锚点（都是训练语料里的，同一份写作要求，各语言可比）：普通闲聊（约会/日常）的中位分、直白句的中位分
    r_neg = float(np.median(raw([h["text"] for h in hneg if h.get("near") in ("date", "daily")])))
    r_pos = float(np.median(raw([p["text"] for p in pos if p.get("x") == 2])))
    if lang in BORROW:
        # 这门语言没有对话体的通用反例（老挝语只有网页文本），按普通句子定的分数线会偏低。
        # 借相近语言的尺：让两个锚点落在和对方一样的校准分上。
        o = json.loads((work / f"meta-{BORROW[lang]}.json").read_text())
        alpha = (o["a_pos"] - o["a_neg"]) / (r_pos - r_neg)
        beta = o["a_neg"] - alpha * r_neg
        q2, q4 = -beta / alpha, (1 - beta) / alpha
    a_neg, a_pos = (r_neg - q2) / (q4 - q2), (r_pos - q2) / (q4 - q2)
    isc.ASSETS.mkdir(parents=True, exist_ok=True)
    (isc.ASSETS / f"{lang}.bin").write_bytes(wq.tobytes())
    json.dump(dict(scale=scale, bias=bias, q2=q2, q4=q4, a_neg=a_neg, a_pos=a_pos, n_pos=len(pos), n_neg=len(hneg), n_general=int(xg.shape[0])),
              open(work / f"meta-{lang}.json", "w"))
    cal = lambda s: (s - q2) / (q4 - q2)  # noqa: E731
    rows = de.load(lang)
    sc = dict(zip([r["id"] for r in rows], map(float, cal(raw([r["text"] for r in rows])))))
    json.dump(dict(lang=lang, q2=q2, q4=q4, scripts=sc), open(work / f"sc-{lang}.json", "w"))
    np.save(work / f"stream-{lang}.npy", cal(s_stream).astype(np.float32))
    json.dump(dict(text=stream, seedz=seedz), open(work / f"stream-{lang}.json", "w"), ensure_ascii=False)
    g = {}
    for r in rows:
        if (r.get("set") or "").startswith("held"):
            continue
        k = ("对照" if r.get("scene") == "lookalike" else "普通") if de.kind(r) == "normal" else f"x{r.get('x', '?')}"
        g.setdefault(k, []).append(sc[r["id"]])
    print(f"{lang} 正例 {len(pos)} 硬反例 {len(hneg)} 通用 {xg.shape[0]} 非零权重 {int((wq != 0).sum())} q2={q2:.2f} q4={q4:.2f} | " + " | ".join(
        f">{t}: " + " ".join(f"{k}:{np.mean(np.array(v) > t):.0%}" for k, v in sorted(g.items())) for t in (0.0, 0.5, 1.0)), flush=True)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("langs", nargs="*", default=list(LANGS))
    ap.add_argument("--neg", required=True)
    ap.add_argument("--work", required=True)
    ap.add_argument("--c", type=float, default=2.0)
    ap.add_argument("--wpos", type=float, default=30.0)
    ap.add_argument("--wneg", type=float, default=8.0)
    ap.add_argument("--xw", type=float, default=1.5, help="直白句相对暗示句的权重")
    a = ap.parse_args()
    work = Path(a.work)
    work.mkdir(parents=True, exist_ok=True)
    for lang in a.langs:
        train(lang, Path(a.neg), work, a)
    # 汇总 meta.json（各语言可以分开跑、并行跑，最后以 work 目录里的 meta-<语言>.json 为准）
    langs = {p.stem[5:]: {k: v for k, v in json.loads(p.read_text()).items() if not k.startswith("a_")} for p in sorted(work.glob("meta-*.json"))}
    (isc.ASSETS / "meta.json").write_text(
        json.dumps({"version": VERSION, "bits": isc.BITS, "langs": langs}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
