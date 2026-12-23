"""拍照翻译：原图上盖译文的白框会不会互相压（D-002P，12-21 真机“段落重叠”）。

用 ocr_bench 存下的识别结果（--pred，App 选定的各语言组合），按 App 的画法算每页白框：
  旧  每块按行四边形在原图上的外接矩形（照片一歪就比字大、互相压）
  新  layout.draw_boxes：转正坐标里的块框，碎片不画（layout.fragments），相邻框重叠处从中间切开
数“有框互相压的页数”（重叠面积超过较小框的 10%）和新画法框高保留比例（切完/切前）。

用法：python3 overlap_eval.py --pred /tmp/ob1/pred [--out 结果.json]
"""
import argparse
import glob
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import layout  # noqa: E402

APP_CFG = {"zh": "v6s", "en": "v6s", "ja": "v6s", "ms": "v6s", "vi": "v6s_aster", "th": "v6s_th5",
           "ko": "v6s_ko5", "hi": "v6s_hi5", "lo": "v6s_lao"}


def overlaps(rects, frac=0.1):
    n = 0
    for i in range(len(rects)):
        for j in range(i + 1, len(rects)):
            a, b = rects[i], rects[j]
            iw = min(a[2], b[2]) - max(a[0], b[0])
            ih = min(a[3], b[3]) - max(a[1], b[1])
            if iw > 0 and ih > 0 and iw * ih > frac * min((a[2] - a[0]) * (a[3] - a[1]), (b[2] - b[0]) * (b[3] - b[1])):
                n += 1
    return n


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pred", required=True)
    ap.add_argument("--out")
    a = ap.parse_args()
    res = {}
    for cond in ["scan", "photo", "hard"]:
        pages = old_bad = new_bad = frags = blocks = 0
        keep = []
        for lang, sub in APP_CFG.items():
            for f in sorted(glob.glob(os.path.join(a.pred, sub, f"{lang}-*-{cond}.json"))):
                lines = json.load(open(f, encoding="utf-8"))["lines"]
                bl = layout.blocks(lines)
                pages += 1
                old = []
                for b in bl:
                    if b["price"]:
                        continue
                    qs = [lines[i]["quad"] for i in b["lines"]]
                    xs = [x for q in qs for x, _ in q]
                    ys = [y for q in qs for _, y in q]
                    old.append([min(xs), min(ys), max(xs), max(ys)])
                old_bad += overlaps(old) > 0
                fr = layout.fragments(bl)
                db = layout.draw_boxes(bl, fr)
                new = [r for i, r in enumerate(db) if r is not None and not bl[i]["price"]]
                new_bad += overlaps(new) > 0
                frags += len(fr)
                blocks += sum(1 for b in bl if not b["price"])
                for i, r in enumerate(db):
                    if r is not None and not bl[i]["price"]:
                        h0 = bl[i]["box"][3] - bl[i]["box"][1]
                        keep.append((r[3] - r[1]) / max(1.0, h0))
        keep.sort()
        q = lambda p: round(keep[min(len(keep) - 1, int(len(keep) * p))], 2)
        res[cond] = {"pages": pages, "blocks": blocks, "fragments": frags, "pages_overlap_old": old_bad,
                     "pages_overlap_new": new_bad, "height_kept_min": round(keep[0], 2), "p1": q(0.01), "p5": q(0.05)}
        print(cond, res[cond], flush=True)
    if a.out:
        json.dump(res, open(a.out, "w", encoding="utf-8"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
