#!/usr/bin/env python3
"""俄文、阿拉伯文拍照认字评测（D-010P，M5）：现用多语一体模型没有西里尔/阿拉伯字母，比各专用模型。

数据（都是公开集，不进仓库，先下到 --data）：
  ru/   metrika-labs/ru-ocr-benchmark-hard：crops（3182 行，扫描/低质/印刷缺陷/扭曲）+ pages（145 页，同 29 份文件 5 种版本）
  rurc/ cdek-ocr/receipt-ocr-ru 的 test 切分（151 张手机实拍小票；标注框是假的，只用文字：每条标注在整页认出的行里找最像的一行）
  ar/   Melaraby EvArEST 识别测试 line_test.parquet（只算带阿拉伯字母的 1717 行）、检测测试 det_test.parquet（132 张街景实拍，词级框）、
        ahmedheakl/arocrbench_evarest（800 行，KITAB-Bench 里的 EvArEST）
模型（--models，同 ocr_bench）：PP-OCRv6_small_rec_onnx（现用）、cyrillic_rec / eslav_rec（PP-OCRv5）、cyr6_small/tiny/medium（metrika-labs v6 西里尔）、
  arabic_rec（PP-OCRv5 阿拉伯，出字要 rtl_logical 倒回阅读顺序）、ar6（medyas v6 阿拉伯微调，paddle2onnx 转）。
用法：
  python3 tests/ocr/ru_ar_eval.py lines ru cyr6_small        # 单行识别字错率、整行全对比例、每行毫秒
  python3 tests/ocr/ru_ar_eval.py pages ar_scene v6,ar5       # 检测 + 识别整页（App 同配置：PP-OCRv6 small 检测 1280）
"""
import argparse
import csv
import glob
import json
import os
import re
import sys
import time
import unicodedata

import cv2
import numpy as np
import pandas as pd
from rapidfuzz.distance import Levenshtein

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ocr_engine as E  # noqa: E402
import real_photo_eval as R  # noqa: E402

TASH = re.compile("[\u064B-\u0652\u0670\u0640]")


def norm(s, lang, loose):
    """strict：只统一 Unicode 和空白；loose：再去掉阿拉伯文元音符号/拉长线、波斯写法统一、ё→е、引号破折号统一、去空格。"""
    s = re.sub(r"\s+", " ", unicodedata.normalize("NFC", s)).strip()
    if loose:
        if lang == "ar":
            s = TASH.sub("", s).replace("\u200c", "").replace("ی", "ي").replace("ک", "ك").replace("ى", "ي")
            s = re.sub("[إأآ]", "ا", s)
        s = s.replace("ё", "е").replace("Ё", "Е").replace("«", '"').replace("»", '"').replace("—", "-").replace("–", "-").replace(" ", "")
    return s


def rec_of(models, k):
    d = {"v6": "PP-OCRv6_small_rec_onnx", "cyr5": "cyrillic_rec", "eslav5": "eslav_rec", "cyr6s": "cyr6_small", "cyr6t": "cyr6_tiny",
         "cyr6m": "cyr6_medium", "ar5": "arabic_rec", "ar6": "ar6"}.get(k, k)
    if k == "pairru":
        return E.PairRecognizer(rec_of(models, "cyr6s"), rec_of(models, "cyr5"), skip=0.98)
    return E.PPRecognizer(os.path.join(models, d), threads=4, batch=1, rtl=k.startswith("ar"))


def line_items(data, ds):
    if ds == "ru":
        for f, t in list(csv.reader(open(os.path.join(data, "ru/crops_meta.csv"), encoding="utf-8")))[1:]:
            yield f, cv2.imread(os.path.join(data, "ru/crops_" + f)), t
    elif ds == "ar_evarest":
        for _, r in pd.read_parquet(os.path.join(data, "ar/line_test.parquet")).iterrows():
            b = r.image_bytes["bytes"] if isinstance(r.image_bytes, dict) else r.image_bytes
            if re.search("[\u0600-\u06FF]", r.full_text):   # 一半是英文行，只算阿拉伯文
                yield r.image_name, cv2.imdecode(np.frombuffer(b, np.uint8), cv2.IMREAD_COLOR), r.full_text
    elif ds == "ar_kitab":
        for i, r in pd.read_parquet(glob.glob(os.path.join(data, "ar/kitab_*"))[0]).iterrows():
            yield str(i), cv2.imdecode(np.frombuffer(r.image["bytes"], np.uint8), cv2.IMREAD_COLOR), r.text


def page_items(data, ds):
    if ds == "ru_rc":
        for _, r in pd.read_parquet(os.path.join(data, "rurc/test.parquet")).iterrows():
            gts = [t for t in [r.seller_text] + list(r.item_texts if r.item_texts is not None else []) if isinstance(t, str) and len(t.strip()) >= 3]
            yield r.file_name, cv2.imdecode(np.frombuffer(r.image["bytes"], np.uint8), cv2.IMREAD_COLOR), {"strings": gts}, "receipt"
    elif ds == "ru_pages":
        for _, r in pd.read_parquet(os.path.join(data, "ru/pages_meta.parquet")).iterrows():
            yield r.file_name, cv2.imread(os.path.join(data, "ru/pages_" + r.file_name)), {"page": r.text}, r.variant
    elif ds == "ar_scene":
        for _, r in pd.read_parquet(os.path.join(data, "ar/det_test.parquet")).iterrows():
            b = r.image_bytes["bytes"] if isinstance(r.image_bytes, dict) else r.image_bytes
            words = [{"quad": np.array(i["coordinates"]).reshape(4, 2).tolist(), "text": i["text"]} for i in json.loads(r.instances)
                     if i.get("language") == "Arabic" and i["text"].strip() and "#" not in i["text"]]
            if words:
                yield r.image_name, cv2.imdecode(np.frombuffer(b, np.uint8), cv2.IMREAD_COLOR), {"words": words}, "scene"


def cmd_lines(a):
    lang = "ar" if a.set.startswith("ar") else "ru"
    rec = rec_of(a.models, a.model)
    E_, N_, exact, n, rows = {"strict": 0, "loose": 0}, {"strict": 0, "loose": 0}, 0, 0, []
    t0 = time.perf_counter()
    for k, bgr, gt in line_items(a.data, a.set):
        if bgr is None or not gt.strip():
            continue
        txt, sc = rec([cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)])[0]
        for m in E_:
            ref = norm(gt, lang, m == "loose")
            E_[m] += Levenshtein.distance(norm(txt, lang, m == "loose"), ref)
            N_[m] += len(ref)
        exact += norm(txt, lang, True) == norm(gt, lang, True)
        n += 1
        rows.append({"id": k, "gt": gt, "hyp": txt, "score": round(sc, 3)})
    res = {"set": a.set, "model": a.model, "n": n, "cer_strict": round(100 * E_["strict"] / N_["strict"], 2), "cer_loose": round(100 * E_["loose"] / N_["loose"], 2),
           "line_acc": round(100 * exact / n, 2), "ms_per_line": round(1000 * (time.perf_counter() - t0) / n, 1)}
    print(json.dumps(res, ensure_ascii=False))
    os.makedirs(a.out, exist_ok=True)
    json.dump({"summary": res, "rows": rows}, open(os.path.join(a.out, f"lines-{a.set}-{a.model}.json"), "w", encoding="utf-8"), ensure_ascii=False)


def cmd_pages(a):
    lang = "ar" if a.set.startswith("ar") else "ru"
    nz = lambda s: norm(s, lang, True).casefold()  # noqa: E731
    det = E.Detector(os.path.join(a.models, "PP-OCRv6_small_det_onnx"), side=1280, threads=4)
    data = list(page_items(a.data, a.set))
    out = {}
    os.makedirs(a.out, exist_ok=True)
    for cfg in a.models_cfg.split(","):
        pipe = E.Pipeline(det, rec_of(a.models, cfg), cfg)
        agg, rows = {}, []
        for name, bgr, gt, kind in data:
            img = cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)
            t0 = time.perf_counter()
            pred, _ = pipe(img)
            ms = (time.perf_counter() - t0) * 1000
            tg = R.tags(img, [w["quad"] for w in gt.get("words", [])])
            ref_n = err = 0
            if "page" in gt:   # 整页文字（App 同样按转正后从上到下、从左到右拼）
                ref, hyp = nz(gt["page"]), nz(R.reading_text(pred))
                ref_n, err = len(ref), Levenshtein.distance(ref, hyp)
            elif "strings" in gt:   # 每条标注在认出的行里找最像的一行（半全局编辑距离）
                for s in gt["strings"]:
                    r_ = nz(s)
                    ref_n += len(r_)
                    err += min([R.sg_dist(r_, nz(p["text"])) for p in pred] + [len(r_)])
            else:   # 每个标注词：和它重叠的识别行里找
                for w in gt["words"]:
                    h = " ".join(nz(p["text"]) for p in pred if R.overlaps(p["quad"], [w["quad"]]))
                    r_ = nz(w["text"])
                    ref_n += len(r_)
                    err += R.sg_dist(r_, h)
            rows.append({"name": name, "kind": kind, "tags": tg, "cer": round(err / max(1, ref_n), 4), "ms": round(ms)})
            for k in ["all", kind] + tg:
                g = agg.setdefault(k, [0, 0, 0, 0.0])
                g[0] += ref_n
                g[1] += err
                g[2] += 1
                g[3] += ms
        out[cfg] = {k: {"cer": round(100 * g[1] / max(1, g[0]), 2), "imgs": g[2], "chars": g[0], "ms": round(g[3] / g[2])} for k, g in agg.items()}
        print(a.set, cfg, json.dumps(out[cfg], ensure_ascii=False), flush=True)
        json.dump(rows, open(os.path.join(a.out, f"pages-{a.set}-{cfg}.json"), "w", encoding="utf-8"), ensure_ascii=False)
    json.dump(out, open(os.path.join(a.out, f"pages-{a.set}.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["lines", "pages"])
    ap.add_argument("set", help="lines：ru / ar_evarest / ar_kitab；pages：ru_rc / ru_pages / ar_scene")
    ap.add_argument("models_cfg", help="lines 一个模型；pages 逗号分隔")
    ap.add_argument("--data", default="/tmp/m5data")
    ap.add_argument("--models", default="/tmp/ocrm")
    ap.add_argument("--out", default="/tmp/m5/out")
    a = ap.parse_args()
    a.model = a.models_cfg
    cmd_lines(a) if a.cmd == "lines" else cmd_pages(a)


if __name__ == "__main__":
    main()
