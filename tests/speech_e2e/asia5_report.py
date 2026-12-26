#!/usr/bin/env python3
"""五语识别选型的并排表（D-001Y）：吃 hims_asr.py bench 的逐条结果，分“日常 / 口音 / 朗读”三栏 × 条件，
只算所有候选都有的句子；差值给 95% 区间（按句成对重抽样 1000 次）。越南语按词，日/韩/泰/老挝按字（韩语不计空格）。
用法：python3 tests/speech_e2e/asia5_report.py --lang vi --base vi30 结果*.jsonl [--corpora] [--data 快测目录]
口音 = 语料名 acc_ 开头；给了 --data 时，自报是外国人、外国口音或非母语的另列“外国人（参考）”，不影响选型（R98，用户 12-25“口音主要是对应语言的母语者为主要”）；
daily 的划分同 hims_asr.is_daily。"""
import argparse
import collections
import json
import re
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import hims_asr as h  # noqa: E402

COND_ZH = {"clean": "安静", "phone": "外放", "noisy": "嘈杂", "close": "贴近小声", "whisper": "耳语"}
# 风格没标或标成朗读、但内容是平时说话的
DAILY = {"lao_stt", "bud500", "gigaspeech2", "ksponspeech_clean", "ksponspeech_other", "lotusdis"}

# 自报的外国口音 / 非母语（Common Voice 的 accents 列；Hmong 是老挝境内另一种母语，也算非母语）
FOREIGN = re.compile(r"foreign|non-native|ukrain|hmong|外国|英語の訛り|^mỹ$|nguoi my", re.I)
FOREIGN_IDS = set()


def group(r):
    return "外国人（参考）" if r["id"] in FOREIGN_IDS else "口音" if r["corpus"].startswith("acc_") else "日常" if r["corpus"] in DAILY or h.is_daily(r) else "朗读"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("files", nargs="+")
    ap.add_argument("--lang", required=True)
    ap.add_argument("--base", required=True)
    ap.add_argument("--corpora", action="store_true", help="再列分语料")
    ap.add_argument("--data", help="快测目录（读 real/<语言>/manifest.jsonl 里自报的口音）")
    a = ap.parse_args()
    if a.data:
        for line in open(Path(a.data) / "real" / a.lang / "manifest.jsonl", encoding="utf-8"):
            r = json.loads(line)
            if r["corpus"].startswith("acc_") and FOREIGN.search(r.get("accent") or ""):
                FOREIGN_IDS.add(r["id"])
    from rapidfuzz.distance import Levenshtein
    err, info, cost, size = collections.defaultdict(dict), {}, collections.defaultdict(lambda: [0.0, 0.0]), {}
    for f in a.files:
        for line in open(f, encoding="utf-8"):
            r = json.loads(line)
            if r["type"] == "meta":
                size[r["cand"]] = r.get("size_mb", size.get(r["cand"]))
                continue
            ref, hyp = h.norm_text(r["text"], a.lang), h.norm_text(r["hyp"], a.lang)
            rt, ht = (list(ref.replace(" ", "")), list(hyp.replace(" ", ""))) if a.lang in h.CHAR_LANGS else (ref.split(), hyp.split())
            ops = collections.Counter(o.tag for o in Levenshtein.editops(rt, ht))
            k = (r["id"], r["cond"])
            err[r["cand"]][k] = (ops["delete"], ops["insert"], ops["replace"])
            info[k] = (group(r), r["corpus"], len(rt))
            cost[r["cand"]][0] += r["asr_s"]
            cost[r["cand"]][1] += r["audio_s"]
    keys = sorted(set.intersection(*[set(v) for v in err.values()]))
    order = [a.base] + sorted(c for c in err if c != a.base)
    rng = np.random.default_rng(1)

    def table(title, field):
        print(f"\n### {title}\n")
        cols = sorted({(info[k][field], k[1]) for k in keys}, key=lambda x: (x[0] != "日常", x[0], list(COND_ZH).index(x[1])))
        print("| 模型 | " + " | ".join(f"{g} {COND_ZH[c]}" for g, c in cols) + " |\n|" + "---|" * (len(cols) + 1))
        print("| 句数 | " + " | ".join(str(sum(info[k][field] == g and k[1] == c for k in keys)) for g, c in cols) + " |")
        for m in order:
            cells = []
            for g, c in cols:
                sel = [k for k in keys if info[k][field] == g and k[1] == c]
                n = np.array([info[k][2] for k in sel], float)
                e = np.array([sum(err[m][k]) for k in sel], float)
                t = f"{100 * e.sum() / n.sum():.1f}"
                if m != a.base and field == 0:
                    d = e - np.array([sum(err[a.base][k]) for k in sel], float)
                    ix = rng.integers(0, len(sel), (1000, len(sel)))
                    lo, hi = np.percentile(100 * d[ix].sum(1) / n[ix].sum(1), [2.5, 97.5])
                    t += f"（{lo:+.1f}～{hi:+.1f}）"
                elif field == 0:
                    t += f"（漏 {100 * sum(err[m][k][0] for k in sel) / n.sum():.1f}）"
                cells.append(t)
            print(f"| {m} | " + " | ".join(cells) + " |")

    print(f"## {h.LANG_ZH[a.lang]}（对照 {a.base}，共同 {len(keys)} 条；括号里是和对照之差的 95% 区间，负数=更好）")
    table("分栏", 0)
    if a.corpora:
        table("分语料", 1)
    print("\n体积 MB / 实时率（同时跑多个模型时只看相对）：",
          "；".join(f"{m} {size.get(m)} / {cost[m][0] / max(cost[m][1], 1e-9):.3f}" for m in order))


if __name__ == "__main__":
    main()
