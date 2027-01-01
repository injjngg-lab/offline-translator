#!/usr/bin/env python3
"""拍照翻译识别评测：在 make_testset.py 生成的图上跑各候选识别方案，算字错率、数字/价格对的比例、耗时。

字错率按“块”对齐算：标准行和识别行的四边形互相重叠（占较小一方面积 ≥30%）的连成一组，
组内按从上到下、从左到右拼起来比编辑距离；没对上的标准行算漏字，没对上的识别行算多字。
点线引导符（≥3 个 . · …）不计。主指标 CER 去掉空白后算（泰/老挝/中日本来就不靠空格）。

用法：
  python3 ocr_bench.py --set /tmp/ocrset --models /tmp/ocrm --configs v5m,v6s --langs zh,en --levels photo
  结果：--out 目录下 summary.json / summary.md / details.jsonl（逐张逐组）
"""
import math
import argparse
import json
import os
import re
import sys
import time
import unicodedata
from collections import defaultdict

import cv2
import numpy as np
from rapidfuzz.distance import Levenshtein
from shapely.geometry import Polygon

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ocr_engine as E  # noqa: E402
import layout as L  # noqa: E402
from make_testset import norm_text  # noqa: E402

# 候选方案：名字 → (检测模型目录, 识别方式, 识别模型目录, 检测边长)
DET = {"v5m": "PP-OCRv5_mobile_det_onnx", "v5s": "PP-OCRv5_server_det_onnx", "v6t": "PP-OCRv6_tiny_det_onnx",
       "v6s": "PP-OCRv6_small_det_onnx", "v6m": "PP-OCRv6_medium_det_onnx"}
REC = {
    "v5m": ("pp", "PP-OCRv5_mobile_rec_onnx"), "v5s": ("pp", "PP-OCRv5_server_rec_onnx"),
    "v6t": ("pp", "PP-OCRv6_tiny_rec_onnx"), "v6s": ("pp", "PP-OCRv6_small_rec_onnx"),
    "v6m": ("pp", "PP-OCRv6_medium_rec_onnx"),
    "th5": ("pp", "th_PP-OCRv5_mobile_rec_onnx"), "ko5": ("pp", "korean_PP-OCRv5_mobile_rec_onnx"),
    "hi5": ("pp", "devanagari_PP-OCRv5_mobile_rec_onnx"), "lat5": ("pp", "latin_PP-OCRv5_mobile_rec_onnx"),
    "lao": ("lao", "lao"), "lao32": ("lao32", "lao"),
    "othai": ("ppflat", "othai"), "th5othai": ("pair", "th5|othai"),
    "qota": ("pp", "qota"), "ko5qota": ("pair", "ko5|qota"),
    "vie": ("vie", "viesvtr/viesvtr_v7.onnx"), "astervie": ("pair", "aster|vie"),
    "vieb": ("vieb", "viesvtr/viesvtr_v7.onnx"), "astervieb": ("pair", "aster|vieb"),
    "cyr6s": ("pp", "cyr6_small"), "cyr5": ("pp", "cyrillic_rec"), "ar5": ("pprtl", "arabic_rec"),  # D-010P 俄文/阿拉伯文
    "aster": ("aster", "asternet"), "asterq": ("aster", "asternetq"), "v6mvi": ("pp", "pp-ocrv6-medium-rec-vietnamese"),
}
LEADER = re.compile(r"[.·…‥]{3,}|(?:[.·] ){3,}")


def norm(s, lang, keep_space=False):
    s = unicodedata.normalize("NFKC", s) if lang not in ("lo", "th") else unicodedata.normalize("NFC", s)
    s = norm_text(s, lang)
    s = s.translate(str.maketrans({"・": "·", "•": "·", "∙": "·"}))
    s = LEADER.sub(" ", s)
    s = re.sub(r"_{2,}", " ", s)  # 签字栏下划线不算字
    s = re.sub(r"(^|\s)·\s*", " ", s)  # 列表圆点不算字
    s = re.sub(r"(^|\s)[.·…]{1,2}(?=\S)|(?<=\S)[.·…]{2}(\s|$)", " ", s)  # 行首/行尾残留的点线
    # 全角半角、各种破折号/引号统一
    s = s.translate(str.maketrans({"–": "-", "—": "-", "－": "-", "“": '"', "”": '"', "‘": "'", "’": "'",
                                   "「": '"', "」": '"', "『": '"', "』": '"', "～": "~", "〜": "~"}))
    s = re.sub(r"\s+", " " if keep_space else "", s).strip()
    return s


NUM = re.compile(r"\d[\d.,:/]*\d|\d")


def poly(q):
    p = Polygon(q)
    return p if p.is_valid else p.buffer(0)


def evaluate(gt, pred, lang):
    G = [poly(l["quad"]) for l in gt["lines"]]
    P = [poly(l["quad"]) for l in pred]
    # 并查集：重叠的连在一起
    parent = list(range(len(G) + len(P)))

    def find(a):
        while parent[a] != a:
            parent[a] = parent[parent[a]]
            a = parent[a]
        return a

    for j, pp in enumerate(P):
        best = None
        for i, gg in enumerate(G):
            if not gg.intersects(pp):
                continue
            inter = gg.intersection(pp).area
            if inter / max(1e-6, min(gg.area, pp.area)) >= 0.3:
                parent[find(len(G) + j)] = find(i)
                best = i
        _ = best
    groups = defaultdict(lambda: ([], []))
    for i in range(len(G)):
        groups[find(i)][0].append(i)
    for j in range(len(P)):
        groups[find(len(G) + j)][1].append(j)

    _a = L.page_angle([{"quad": l["quad"]} for l in pred]) if pred else 0.0
    ca, sa = math.cos(-_a), math.sin(-_a)

    def ordered(idx, items, polys):
        """按行：竖直方向重叠一半以上的算同一行，行从上到下、行内从左到右。
        和 App（layout.blocks）一样先按整页倾角转正再排：歪拍的照片按原图外接框排会把段落里的行排乱，字错率虚高（D-004P）。"""
        boxes = {}
        for k in idx:
            q = [(x * ca - y * sa, x * sa + y * ca) for x, y in items[k]["quad"]]
            boxes[k] = (min(p[0] for p in q), min(p[1] for p in q), max(p[0] for p in q), max(p[1] for p in q))
        rows = []
        for k in sorted(idx, key=lambda k: boxes[k][1]):
            x0, y0, x1, y1 = boxes[k]
            for r in rows:
                ov = min(y1, r[1]) - max(y0, r[0])
                if ov >= 0.5 * min(y1 - y0, r[1] - r[0]):
                    r[2].append(k)
                    r[0], r[1] = min(r[0], y0), max(r[1], y1)
                    break
            else:
                rows.append([y0, y1, [k]])
        rows.sort(key=lambda r: r[0])
        return [k for r in rows for k in sorted(r[2], key=lambda k: boxes[k][0])]

    tot = {"ref": 0, "err": 0, "ref_sp": 0, "err_sp": 0, "num": 0, "num_ok": 0, "lines": len(G), "lines_ok": 0}
    det = []
    for _, (gi, pj) in groups.items():
        gtxt = " ".join(gt["lines"][i]["text"] for i in sorted(gi))  # 标准行本来就是阅读顺序
        ptxt = " ".join(pred[j]["text"] for j in ordered(pj, pred, P))
        a, b = norm(gtxt, lang), norm(ptxt, lang)
        e = Levenshtein.distance(a, b)
        a2, b2 = norm(gtxt, lang, True), norm(ptxt, lang, True)
        tot["ref"] += len(a)
        tot["err"] += e
        tot["ref_sp"] += len(a2)
        tot["err_sp"] += Levenshtein.distance(a2, b2)
        if gi and e == 0:
            tot["lines_ok"] += len(gi)
        bn = set(NUM.findall(b))
        for n in NUM.findall(a):
            tot["num"] += 1
            tot["num_ok"] += n in bn
        if e:
            det.append({"gt": a, "pred": b, "err": e})
    return tot, det


def build(cfg, models, side, threads):
    """cfg 形如 v6s 或 v6s+th5（检测+识别）或 v5m:1600（检测边长）。"""
    side_ = side
    if ":" in cfg:
        cfg, s = cfg.split(":")
        side_ = int(s)
    det_k, rec_k = (cfg.split("+") + [None])[:2]
    rec_k = rec_k or det_k
    det = E.Detector(os.path.join(models, DET[det_k]), side=side_, threads=threads)
    kind, d = REC[rec_k]
    if kind == "pair":
        a, b = d.split("|")
        sk = os.environ.get("PAIR_SKIP", "0.98")  # App 默认 0.98（OcrEngine.PAIR_SKIP）；none = 两个都全认
        skip = None if sk == "none" else float(sk)
        rec = E.PairRecognizer(*[build("v6s+" + k, models, side, threads).rec for k in (a, b)], skip=skip)
    elif kind in ("pp", "ppflat", "pprtl"):
        rec = E.PPRecognizer(os.path.join(models, d), threads=threads, flat=(kind == "ppflat"), rtl=(kind == "pprtl"))
    elif kind in ("vie", "vieb"):
        rec = E.VieRecognizer(os.path.join(models, d), threads=threads, batch=8 if kind == "vieb" else 1)
    elif kind == "aster":
        rec = E.AsterRecognizer(os.path.join(models, d), threads=threads)
    else:
        rec = E.LaoRecognizer(os.path.join(models, d), threads=threads, int8=(kind == "lao"))
    return E.Pipeline(det, rec, cfg)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--set", default="/tmp/ocrset")
    ap.add_argument("--models", default="/tmp/ocrm")
    ap.add_argument("--configs", required=True, help="逗号分隔；可写 lang=cfg 只对某语言用，如 th=v6s+th5")
    ap.add_argument("--langs", default="zh,en,ja,vi,th,lo,ko,hi,ms")
    ap.add_argument("--levels", default="scan,photo,hard")
    ap.add_argument("--side", type=int, default=1280)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--out", default="/tmp/ocr_bench")
    ap.add_argument("--nofix", action="store_true", help="不做识别后小修正（post_fix），看模型原始输出")
    ap.add_argument("--rescore", action="store_true", help="不跑模型，用 --out/pred 里存的识别结果重算")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    man = [json.loads(l) for l in open(os.path.join(a.set, "manifest.jsonl"), encoding="utf-8")]
    langs, levels = a.langs.split(","), a.levels.split(",")
    man = [m for m in man if m["lang"] in langs and m["level"] in levels]
    summary = {}
    detf = open(os.path.join(a.out, "details.jsonl"), "w" if a.rescore else "a", encoding="utf-8")
    for cfg_spec in a.configs.split(","):
        only = None
        cfg = cfg_spec
        if "=" in cfg_spec:
            only, cfg = cfg_spec.split("=")
        pdir = os.path.join(a.out, "pred", cfg_spec.replace("=", "_").replace("+", "_").replace(":", "_"))
        os.makedirs(pdir, exist_ok=True)
        pipe = None if a.rescore else build(cfg, a.models, a.side, a.threads)
        agg = defaultdict(lambda: defaultdict(float))
        items = [m for m in man if only is None or m["lang"] == only]
        if a.limit:
            items = items[:a.limit]
        if pipe:
            pipe(np.zeros((64, 64, 3), np.uint8))  # 预热
        for m in items:
            gt = json.load(open(os.path.join(a.set, m["image"][:-4] + ".json"), encoding="utf-8"))
            pf = os.path.join(pdir, m["image"][:-4] + ".json")
            if a.rescore:
                if not os.path.exists(pf):
                    continue
                pred, tm, ms = (lambda d: (d["lines"], d["tm"], d["ms"]))(json.load(open(pf, encoding="utf-8")))
            else:
                img = cv2.cvtColor(cv2.imread(os.path.join(a.set, m["image"])), cv2.COLOR_BGR2RGB)
                t0 = time.perf_counter()
                pred, tm = pipe(img)
                ms = (time.perf_counter() - t0) * 1000
                json.dump({"lines": pred, "tm": tm, "ms": ms}, open(pf, "w", encoding="utf-8"), ensure_ascii=False)
            if not a.nofix:
                pred = [{**l, "text": E.post_fix(l["text"], m["lang"])} for l in pred]
                pred = [l for l in pred if l["text"].strip()]
            tot, det = evaluate(gt, pred, m["lang"])
            for key in [(m["lang"], "all"), (m["lang"], m["scene"]), (m["lang"], m["level"])]:
                g = agg[key]
                for k, v in tot.items():
                    g[k] += v
                g["ms"] += ms
                g["det_ms"] += tm["det_ms"]
                g["rec_ms"] += tm["rec_ms"]
                g["imgs"] += 1
            detf.write(json.dumps({"cfg": cfg_spec, "image": m["image"], "cer": tot["err"] / max(1, tot["ref"]),
                                   "ms": round(ms), "errors": det[:40]}, ensure_ascii=False) + "\n")
        res = {}
        for (lang, sub), g in sorted(agg.items()):
            res.setdefault(lang, {})[sub] = {
                "cer": round(100 * g["err"] / max(1, g["ref"]), 2),
                "cer_space": round(100 * g["err_sp"] / max(1, g["ref_sp"]), 2),
                "num_acc": round(100 * g["num_ok"] / max(1, g["num"]), 1),
                "line_acc": round(100 * g["lines_ok"] / max(1, g["lines"]), 1),
                "ms": round(g["ms"] / g["imgs"]), "det_ms": round(g["det_ms"] / g["imgs"]),
                "rec_ms": round(g["rec_ms"] / g["imgs"]), "imgs": int(g["imgs"])}
        summary[cfg_spec] = res
        for lang, r in res.items():
            al = r["all"]
            print(f"{cfg_spec:18s} {lang} CER {al['cer']:6.2f}%  数字 {al['num_acc']:5.1f}%  整行对 {al['line_acc']:5.1f}%  "
                  f"{al['ms']} ms/张  " + "  ".join(f"{k}:{v['cer']}" for k, v in r.items() if k != "all"), flush=True)
    old = {}
    sp = os.path.join(a.out, "summary.json")
    if os.path.exists(sp):
        old = json.load(open(sp))
    old.update(summary)
    json.dump(old, open(sp, "w"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
