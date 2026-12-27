#!/usr/bin/env python3
"""拍照翻译：真实照片评测（R44，D-008P）。

用户没时间拍真实菜单，改用公开的真人实拍数据集（都是手机/相机实拍，不是合成）：
  ko  韩文餐馆菜单实拍（AI Hub 관광 음식메뉴판，HF nopanderer/tourist_food_menu_ocr 验证集，每道菜的框+文字+人工中/英/日译名）
  ja  日文小票实拍（HF IngCrowd/japanese-receipts-detailed，100 张，部分字段标注）
  vi  越南文街景（VinText 测试集 300 张，词级四边形）
  zh  中文街景招牌（ICDAR2019 LSVT 全标注训练集里抽 300 张）
  en  英文小票实拍（CORD v2 测试集 100 张）
  th  泰文实拍/截图文档整页文字（ThaiOCRBench 的 Full-page OCR 题，没有框，按整页比）
老挝文没找到公开的实拍标注数据。

子命令：
  prep --raw /tmp/realocr --set /tmp/realset            把各数据集转成统一格式（gt/*.json + manifest.jsonl）
  run  --set /tmp/realset --models /tmp/ocrm --out /tmp/realrun [--langs ...]
       按 App 每种语言的识别配置跑，算字错率；只看标注到的文字（标注不全的数据集多认出的字不算错），
       再按难点分开报：暗、糊、歪（倾角 >5°）、反光（过曝亮斑 >2%）、干净。
  mt   --run /tmp/realrun --cli mt_cli --model hy18.gguf     韩文菜单：识别出的菜名按 App 菜单做法译成中文，和人工中文译名比 chrF；
       同时用标注原文翻一遍，分出“认字丢的分”和“翻译丢的分”。
数据集只下载到本机临时目录，图片不进仓库；结果（逐张字错、逐道菜译文）进 test-records/ocr-bench。
"""
import argparse
import glob
import io
import json
import math
import os
import random
import sys
import time
import unicodedata
from collections import defaultdict

import cv2
import numpy as np
from rapidfuzz.distance import Levenshtein

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ocr_bench as B  # noqa: E402
import ocr_engine as E  # noqa: E402
import layout as L  # noqa: E402

# App 每种语言用的识别配置（OcrEngine：检测 PP-OCRv6 small；泰/韩/越双模型配对）
APP_CFG = {"zh": "v6s", "en": "v6s", "ja": "v6s", "ko": "v6s+ko5qota", "vi": "v6s+astervie", "th": "v6s+th5othai"}


# ---------- prep ----------
def ls_quad(v, W, H):
    """Label Studio 矩形（百分比坐标，绕左上角顺时针转 rotation 度）→ 像素四边形"""
    x, y = v["x"] * W / 100, v["y"] * H / 100
    w, h = v["width"] * W / 100, v["height"] * H / 100
    t = math.radians(v.get("rotation") or 0)
    c, s = math.cos(t), math.sin(t)
    pts = [(0, 0), (w, 0), (w, h), (0, h)]
    return [[x + dx * c - dy * s, y + dx * s + dy * c] for dx, dy in pts]


def save(setdir, lang, name, img_bytes, gt, man):
    os.makedirs(os.path.join(setdir, lang, "img"), exist_ok=True)
    os.makedirs(os.path.join(setdir, lang, "gt"), exist_ok=True)
    open(os.path.join(setdir, lang, "img", name + ".jpg"), "wb").write(img_bytes)
    json.dump(gt, open(os.path.join(setdir, lang, "gt", name + ".json"), "w", encoding="utf-8"), ensure_ascii=False)
    man.write(json.dumps({"lang": lang, "name": name, "source": gt["source"]}, ensure_ascii=False) + "\n")


def prep_ko(raw, setdir, man):
    for f in sorted(glob.glob(os.path.join(raw, "ko", "lab", "*.json"))):
        d = json.load(open(f, encoding="utf-8"))
        name = os.path.basename(f)[:-5]
        img = open(os.path.join(raw, "ko", "img", name + ".jpg"), "rb").read()
        im = cv2.imdecode(np.frombuffer(img, np.uint8), cv2.IMREAD_COLOR)
        H, W = im.shape[:2]
        lines = []
        for a in d["annotations"]:
            o, mi = a.get("ocr"), a.get("menu_information") or {}
            if not o or not o.get("text"):
                continue
            lines.append({"quad": ls_quad(o, W, H), "text": o["text"], "zh": mi.get("zh_CN"), "en": mi.get("en")})
        if lines:
            save(setdir, "ko", name, img, {"source": "ai-hub-tourist-menu", "kind": "menu", "lines": lines, "partial": True}, man)


def prep_ja(raw, setdir, man):
    for d in json.load(open(os.path.join(raw, "ja", "ann.json"), encoding="utf-8")):
        path = os.path.join(raw, "ja", d["data"]["image"])
        lines = []
        for r in d["annotations"][0]["result"]:
            if r.get("from_name") != "transcription":
                continue
            t = "".join(r["value"].get("text") or []).strip()
            if t:
                lines.append({"quad": ls_quad(r["value"], r["original_width"], r["original_height"]), "text": t})
        if lines:
            name = os.path.basename(path)[:-4]
            save(setdir, "ja", name, open(path, "rb").read(), {"source": "ingcrowd-receipts", "kind": "receipt", "lines": lines, "partial": True}, man)


def prep_vi(raw, setdir, man):
    base = os.path.join(raw, "vi", "vietnamese")
    for p in sorted(glob.glob(os.path.join(base, "test_image", "*.jpg"))):
        k = int(os.path.basename(p)[2:-4])
        lines, ign = [], []
        for l in open(os.path.join(base, "labels", f"gt_{k}.txt"), encoding="utf-8-sig"):
            parts = l.rstrip("\n").split(",", 8)
            if len(parts) < 9:
                continue
            q = [[float(parts[i]), float(parts[i + 1])] for i in range(0, 8, 2)]
            t = unicodedata.normalize("NFC", parts[8])
            (ign if t == "###" else lines).append({"quad": q, "text": t})
        if lines:
            save(setdir, "vi", f"im{k}", open(p, "rb").read(), {"source": "vintext-test", "kind": "scene", "lines": lines, "ignore": [x["quad"] for x in ign], "partial": True}, man)


def prep_zh(raw, setdir, man):
    labels = json.load(open(os.path.join(raw, "zh", "labels.json"), encoding="utf-8"))
    for p in sorted(glob.glob(os.path.join(raw, "zh", "img", "*.jpg"))):
        k = os.path.basename(p)[:-4]
        lines, ign = [], []
        for a in labels.get(k, []):
            (ign if a.get("illegibility") or a["transcription"] == "###" else lines).append({"quad": a["points"], "text": a["transcription"]})
        if lines:
            save(setdir, "zh", k, open(p, "rb").read(), {"source": "lsvt2019", "kind": "scene", "lines": lines, "ignore": [x["quad"] for x in ign], "partial": True}, man)


def prep_en(raw, setdir, man):
    import pyarrow.parquet as pq
    for i, r in enumerate(pq.read_table(os.path.join(raw, "en", "cord_test.parquet")).to_pylist()):
        g = json.loads(r["ground_truth"])
        img = r["image"]["bytes"]
        im = cv2.imdecode(np.frombuffer(img, np.uint8), cv2.IMREAD_COLOR)
        sh, sw = im.shape[0] / g["meta"]["image_size"]["height"], im.shape[1] / g["meta"]["image_size"]["width"]
        lines = []
        for vl in g["valid_line"]:
            for w in vl["words"]:
                q = w["quad"]
                lines.append({"quad": [[q["x1"] * sw, q["y1"] * sh], [q["x2"] * sw, q["y2"] * sh], [q["x3"] * sw, q["y3"] * sh], [q["x4"] * sw, q["y4"] * sh]], "text": w["text"]})
        if lines:
            save(setdir, "en", f"cord{i:03d}", img, {"source": "cord-v2-test", "kind": "receipt", "lines": lines, "partial": True}, man)


def prep_th(raw, setdir, man):
    import pyarrow.parquet as pq
    for f in sorted(glob.glob(os.path.join(raw, "th", "t*.parquet"))):
        t = pq.read_table(f)
        for r in t.to_pylist():
            if r["Task"] != "Full-page OCR":
                continue
            save(setdir, "th", "tob" + str(r["Id"]).replace("/", "_"), r["image"]["bytes"],
                 {"source": "thaiocrbench-fullpage", "kind": r["category"], "page_text": r["answer"]}, man)


# ---------- run ----------
def tags(img, gt_quads):
    """难点：暗 / 糊 / 歪 / 反光（只看图本身和标注框，不看识别结果）"""
    g = cv2.cvtColor(img, cv2.COLOR_RGB2GRAY)
    s = 1024 / max(g.shape)
    small = cv2.resize(g, None, fx=s, fy=s, interpolation=cv2.INTER_AREA) if s < 1 else g
    hsv = cv2.cvtColor(cv2.resize(img, (small.shape[1], small.shape[0])), cv2.COLOR_RGB2HSV)
    out = []
    if small.mean() < 90:
        out.append("dark")
    if cv2.Laplacian(small, cv2.CV_64F).var() < 120:
        out.append("blur")
    if gt_quads and abs(math.degrees(L.page_angle([{"quad": q} for q in gt_quads]))) > 5:
        out.append("skew")
    if ((hsv[..., 2] > 250) & (hsv[..., 1] < 30)).mean() > 0.02:
        out.append("glare")
    return out or ["clean"]


def sg_dist(ref, hyp):
    """半全局编辑距离：识别行两头多出来的字不算错（标注只框了菜名/字段，同一行的价格、备注没标）。"""
    if not hyp:
        return len(ref)
    prev = [0] * (len(hyp) + 1)          # 识别行开头可以白白跳过
    for i, rc in enumerate(ref, 1):
        cur = [i] + [0] * len(hyp)
        for j, hc in enumerate(hyp, 1):
            cur[j] = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (rc != hc))
        prev = cur
    return min(prev)                      # 结尾也可以白白跳过


def nz(s, lang):
    return B.norm(s, lang).casefold()     # 街景标注大小写不统一（越南文常全大写），大小写不算错


def overlaps(q, quads, frac=0.3):
    p = B.poly(q)
    if p.area <= 0:
        return False
    for g in quads:
        gg = B.poly(g)
        if gg.intersects(p) and gg.intersection(p).area / max(1e-6, min(gg.area, p.area)) >= frac:
            return True
    return False


def reading_text(pred):
    """无框的整页标准文字：识别行按整页倾角转正后从上到下、从左到右拼"""
    if not pred:
        return ""
    a = L.page_angle([{"quad": l["quad"]} for l in pred])
    ca, sa = math.cos(-a), math.sin(-a)
    items = []
    for l in pred:
        q = [(x * ca - y * sa, x * sa + y * ca) for x, y in l["quad"]]
        items.append((min(p[0] for p in q), min(p[1] for p in q), max(p[0] for p in q), max(p[1] for p in q), l["text"]))
    rows = []
    for it in sorted(items, key=lambda t: t[1]):
        for r in rows:
            if min(it[3], r[1]) - max(it[1], r[0]) >= 0.5 * min(it[3] - it[1], r[1] - r[0]):
                r[2].append(it)
                r[0], r[1] = min(r[0], it[1]), max(r[1], it[3])
                break
        else:
            rows.append([it[1], it[3], [it]])
    rows.sort(key=lambda r: r[0])
    return "\n".join(" ".join(t[4] for t in sorted(r[2], key=lambda t: t[0])) for r in rows)


def cmd_run(a):
    man = [json.loads(l) for l in open(os.path.join(a.set, "manifest.jsonl"), encoding="utf-8")]
    langs = a.langs.split(",")
    os.makedirs(a.out, exist_ok=True)
    summary = {}
    for lang in langs:
        items = [m for m in man if m["lang"] == lang]
        if a.limit:
            items = items[:a.limit]
        if not items:
            continue
        pipe = B.build(APP_CFG[lang], a.models, a.side, a.threads)
        if a.box_thresh:
            pipe.det.box_thresh = a.box_thresh
        if a.thresh:
            pipe.det.thresh = a.thresh
        pipe(np.zeros((64, 64, 3), np.uint8))
        agg = defaultdict(lambda: defaultdict(float))
        rows = open(os.path.join(a.out, f"rows-{lang}.jsonl"), "w", encoding="utf-8")
        for m in items:
            gt = json.load(open(os.path.join(a.set, lang, "gt", m["name"] + ".json"), encoding="utf-8"))
            img = cv2.cvtColor(cv2.imread(os.path.join(a.set, lang, "img", m["name"] + ".jpg")), cv2.COLOR_BGR2RGB)
            t0 = time.perf_counter()
            pred, tm = pipe(img)
            ms = (time.perf_counter() - t0) * 1000
            pred = [{**l, "text": E.post_fix(l["text"], lang)} for l in pred]
            pred = [l for l in pred if l["text"].strip()]
            gq = [l["quad"] for l in gt.get("lines", [])]
            tg = tags(img, gq)
            if "page_text" in gt:
                ref = nz(gt["page_text"], lang)
                hyp = nz(reading_text(pred), lang)
                tot = {"ref": len(ref), "err": Levenshtein.distance(ref, hyp)}
                rec = {"name": m["name"], "kind": gt.get("kind"), "tags": tg, "cer": round(tot["err"] / max(1, tot["ref"]), 4), "ms": round(ms)}
            else:
                ign = gt.get("ignore", [])
                if gt.get("partial"):
                    pred = [l for l in pred if overlaps(l["quad"], gq) and not (ign and overlaps(l["quad"], ign, 0.5))]
                # 每条标注行：和它重叠的识别行按阅读顺序拼起来，半全局编辑距离
                per, det, tot = [], [], {"ref": 0, "err": 0}
                for l in gt["lines"]:
                    hit = [p for p in pred if overlaps(p["quad"], [l["quad"]])]
                    h = reading_text(hit).replace("\n", " ")
                    per.append(h)
                    r_, h_ = nz(l["text"], lang), nz(h, lang)
                    e = sg_dist(r_, h_)
                    tot["ref"] += len(r_)
                    tot["err"] += e
                    if e:
                        det.append({"gt": r_, "pred": h_, "err": e})
                rec = {"name": m["name"], "kind": gt.get("kind"), "tags": tg, "cer": round(tot["err"] / max(1, tot["ref"]), 4), "ms": round(ms),
                       "lines": [{"gt": l["text"], "ocr": p, **({"zh": l["zh"], "en": l.get("en")} if l.get("zh") else {})} for l, p in zip(gt["lines"], per)],
                       "errors": det[:30]}
            rows.write(json.dumps(rec, ensure_ascii=False) + "\n")
            for key in ["all"] + tg:
                g = agg[key]
                g["ref"] += tot["ref"]
                g["err"] += tot["err"]
                g["imgs"] += 1
                g["ms"] += ms
        rows.close()
        summary[lang] = {k: {"cer": round(100 * g["err"] / max(1, g["ref"]), 2), "imgs": int(g["imgs"]), "chars": int(g["ref"]), "ms": round(g["ms"] / g["imgs"])}
                         for k, g in sorted(agg.items())}
        summary[lang]["cfg"] = APP_CFG[lang]
        summary[lang]["source"] = items[0]["source"]
        print(lang, json.dumps(summary[lang], ensure_ascii=False), flush=True)
    json.dump(summary, open(os.path.join(a.out, "summary.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)


# ---------- mt（韩文菜单 → 中文）----------
def cmd_mt(a):
    import sacrebleu
    import menu_mt_eval as ME
    import menu_terms as MT
    rows = [json.loads(l) for l in open(os.path.join(a.run, "rows-ko.jsonl"), encoding="utf-8")]
    items = []
    for r in rows:
        for k, l in enumerate(r["lines"]):
            if l.get("zh"):
                items.append({"menu": r["name"], "gt": l["gt"], "ocr": l["ocr"], "ref": l["zh"],
                              "prev_gt": [x["gt"] for x in r["lines"][max(0, k - 2):k]],
                              "prev_ocr": [x["ocr"] for x in r["lines"][max(0, k - 2):k] if x["ocr"]]})
    random.Random(3).shuffle(items)
    items = items[:a.n]
    out = {}
    for side in ("gt", "ocr"):
        todo, res = [], {}
        for i, it in enumerate(items):
            src = it[side]
            if not src.strip():
                res[i] = ("", 0, "empty")
                continue
            ex = MT.exact(src, "ko", "zh") or (None if a.no_tail else MT.exact_tail(src, "ko", "zh"))
            if ex:
                res[i] = (ex, 0, "exact")
            else:
                todo.append(i)
        prompts = [ME.make_prompt("terms", items[i][side], "ko", "zh", items[i]["prev_" + side])[0] for i in todo]
        outs = ME.run_mt(a.cli, a.model, a.threads, prompts)
        for i, o in zip(todo, outs):
            res[i] = (MT.fix_currency(items[i][side], o["out"].strip(), "ko", "zh"), o["total_ms"], "mt")
        hyp = [res[i][0] for i in range(len(items))]
        ref = [it["ref"] for it in items]
        out[side] = {"chrf": round(sacrebleu.corpus_chrf(hyp, [ref]).score, 2),
                     "exact": sum(res[i][2] == "exact" for i in res), "empty": sum(res[i][2] == "empty" for i in res),
                     "ms_mt": round(sum(res[i][1] for i in res) / max(1, len(todo)))}
        for i, it in enumerate(items):
            it["hyp_" + side], it["how_" + side] = res[i][0], res[i][2]
    out["n"] = len(items)
    json.dump(out, open(os.path.join(a.run, "mt-ko.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    with open(os.path.join(a.run, "mt-ko-rows.jsonl"), "w", encoding="utf-8") as f:
        for it in items:
            f.write(json.dumps(it, ensure_ascii=False) + "\n")
    print(json.dumps(out, ensure_ascii=False))


def main():
    ap = argparse.ArgumentParser()
    sp = ap.add_subparsers(dest="cmd", required=True)
    p = sp.add_parser("prep")
    p.add_argument("--raw", default="/tmp/realocr")
    p.add_argument("--set", default="/tmp/realset")
    p.add_argument("--langs", default="ko,ja,vi,zh,en,th")
    r = sp.add_parser("run")
    r.add_argument("--set", default="/tmp/realset")
    r.add_argument("--models", default="/tmp/ocrm")
    r.add_argument("--out", default="/tmp/realrun")
    r.add_argument("--langs", default="ko,ja,vi,zh,en,th")
    r.add_argument("--threads", type=int, default=4)
    r.add_argument("--limit", type=int, default=0)
    r.add_argument("--side", type=int, default=1280, help="检测边长（App 1280）")
    r.add_argument("--box-thresh", type=float, default=0, help="检测框平均概率门槛（模型默认 0.6）")
    r.add_argument("--thresh", type=float, default=0, help="检测二值化门槛（模型默认 0.3）")
    m = sp.add_parser("mt")
    m.add_argument("--run", default="/tmp/realrun")
    m.add_argument("--cli", required=True)
    m.add_argument("--model", required=True)
    m.add_argument("--threads", type=int, default=4)
    m.add_argument("--n", type=int, default=600)
    m.add_argument("--no-tail", action="store_true", help="不用 exact_tail（D-008P 之前的做法）")
    a = ap.parse_args()
    if a.cmd == "prep":
        os.makedirs(a.set, exist_ok=True)
        with open(os.path.join(a.set, "manifest.jsonl"), "w", encoding="utf-8") as man:
            for lang in a.langs.split(","):
                globals()["prep_" + lang](a.raw, a.set, man)
    elif a.cmd == "run":
        cmd_run(a)
    else:
        cmd_mt(a)


if __name__ == "__main__":
    main()
