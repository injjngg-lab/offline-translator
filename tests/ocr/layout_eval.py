#!/usr/bin/env python3
"""版面分块评测：用标准答案的行（或识别结果）跑 layout.blocks，看分出的块和标准块一致的比例。
完全一致 = 一个预测块正好是一个标准块的全部行。"""
import json, os, sys, glob
from collections import defaultdict
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import layout

def main(setdir, langs=None, level="photo"):
    agg = defaultdict(lambda: [0, 0, 0, 0])  # 标准块数, 完全一致, 被拆开, 被并错
    for f in sorted(glob.glob(os.path.join(setdir, f"*-{level}.json"))):
        g = json.load(open(f, encoding="utf-8"))
        if langs and g["lang"] not in langs:
            continue
        lines = [{"quad": l["quad"], "text": l["text"]} for l in g["lines"]]
        bl = layout.blocks(lines)
        gb = defaultdict(set)
        for i, l in enumerate(g["lines"]):
            gb[l["block"]].add(i)
        pred_sets = [set(b["lines"]) for b in bl]
        key = (g["lang"], g["scene"])
        a = agg[key]
        a[0] += len(gb)
        for k, s in gb.items():
            if s in pred_sets:
                a[1] += 1
            elif any(p < s for p in pred_sets):
                a[2] += 1
        for p in pred_sets:
            if len({g["lines"][i]["block"] for i in p}) > 1:
                a[3] += 1
    for k, (n, ok, split, wrong) in sorted(agg.items()):
        print(f"{k[0]} {k[1]:8s} 标准块 {n:4d}  一致 {100*ok/n:5.1f}%  拆开 {split:3d}  并错 {wrong:3d}")

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2].split(",") if len(sys.argv) > 2 else None)
