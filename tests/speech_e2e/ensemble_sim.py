#!/usr/bin/env python3
"""几个识别模型“互相裁判”能提多少（离线估算，不跑模型）。

用“识别候选实测”的逐句结果（release speech-e2e 的 hims-asr-detail.jsonl）：同一句、同一条件下各候选的识别文字都在，
这里算 ① 每个候选自己的错误率 ② 两个里每句挑对的上限 ③ 两个候选各识别一遍、由第三个当裁判（谁离裁判近用谁）
④ 三个里挑离另外两个最近的。按字算（去标点），方言集不计（R62）。

用法：python3 tests/speech_e2e/ensemble_sim.py <逐句结果.jsonl> <语言> <候选1,候选2,…> [列出前几名]
D-016L（12-23）：普通话 SenseVoice + VoxNexus、Paraformer 当裁判，171 句 × 三条件 7.9/23.9/41.1 → 7.7/19.5/38.0；
泰语、老挝语、日语、韩语、越南语同样算过，没有明显收益（第二个模型太弱或错得一样）。
"""
import collections
import itertools
import json
import sys
import unicodedata

from rapidfuzz.distance import Levenshtein


def norm(s):
    return [c for c in unicodedata.normalize("NFKC", s).lower() if unicodedata.category(c)[0] in "LMN"]


def ed(a, b):
    return Levenshtein.distance(a, b)


def load(path, lang):
    rows = collections.defaultdict(dict)
    for line in open(path, encoding="utf-8"):
        try:
            d = json.loads(line)
        except ValueError:
            continue
        if d.get("lang") == lang and d.get("type") == "row" and "hyp" in d:
            rows[(d["id"], d.get("cond", "clean"))][d["cand"]] = d
    return rows


def main():
    path, lang, cands = sys.argv[1], sys.argv[2], sys.argv[3].split(",")
    top = int(sys.argv[4]) if len(sys.argv) > 4 else 10
    acc = collections.defaultdict(lambda: collections.defaultdict(lambda: [0, 0]))
    n = collections.Counter()
    for (uid, cond), v in load(path, lang).items():
        if not all(k in v for k in cands) or "kespeech" in uid:
            continue
        ref = norm(v[cands[0]]["text"])
        h = {k: norm(v[k]["hyp"]) for k in cands}
        e = {k: ed(ref, h[k]) for k in cands}
        res = dict(e)
        for a, b in itertools.combinations(cands, 2):
            res[f"上限 {a}+{b}"] = min(e[a], e[b])
            for j in cands:
                if j not in (a, b):   # 一样近时用前一个（主模型）
                    res[f"{a}|{b} 裁判 {j}"] = e[min((a, b), key=lambda k: (ed(h[k], h[j]), k != a))]
        for t in itertools.combinations(cands, 3):
            res["三选一 " + "+".join(t)] = e[min(t, key=lambda k: sum(ed(h[k], h[o]) / max(1, len(h[o])) for o in t if o != k))]
        n[cond] += 1
        for k, val in res.items():
            acc[cond][k][0] += val
            acc[cond][k][1] += len(ref)
    conds = [c for c in ("clean", "phone", "noisy") if c in acc]
    if not conds:
        sys.exit("没有这些候选都识别过的句子")
    print(lang, dict(n), "错误率 % " + " / ".join(conds))
    score = {k: [100 * acc[c][k][0] / acc[c][k][1] for c in conds] for k in acc[conds[0]]}
    for k in cands:
        print(f"{k:44s}", " / ".join(f"{x:.1f}" for x in score[k]))
    print("--")
    for k, v in sorted(((k, v) for k, v in score.items() if k not in cands), key=lambda kv: sum(kv[1]))[:top]:
        print(f"{k:44s}", " / ".join(f"{x:.1f}" for x in v))


if __name__ == "__main__":
    main()
