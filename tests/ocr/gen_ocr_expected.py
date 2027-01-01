#!/usr/bin/env python3
"""生成 App 拍照翻译纯计算部分的对照期望值：app/src/test/resources/ocr_expected.json（OcrCoreMirrorTest 核对）。

  layout：测试集若干张图的标准行（四边形 + 文字）→ layout.blocks 的结果
  dbpost：几张合成概率图 → Detector.boxes 的框
  ctc   ：几组随机概率 → ctc 解码
用法：python3 tests/ocr/gen_ocr_expected.py [--set /tmp/ocrset]
测试集不在时只更新 dbpost/ctc，layout 用文件里原有的输入重算。
"""
import argparse
import json
import os
import sys

import cv2
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import layout  # noqa: E402
import ocr_engine as E  # noqa: E402

OUT = os.path.join(HERE, "..", "..", "app", "src", "test", "resources", "ocr_expected.json")
PICK = ["zh-menu-1-p1-photo", "zh-contract-1-p1-photo", "en-menu-2-p1-photo", "en-contract-1-p1-hard", "ja-menu-4-p1-photo",
        "vi-doc-2-p1-photo", "th-menu-2-p1-photo", "th-contract-1-p1-photo", "lo-contract-1-p1-photo", "lo-menu-4-p1-hard",
        "ko-menu-1-p1-photo", "hi-contract-1-p1-photo", "ms-menu-3-p1-scan", "en-menu-3-p1-photo"]


class _Det(E.Detector):
    def __init__(self, thresh, box_thresh, unclip):  # 不加载模型，只用后处理
        self.thresh, self.box_thresh, self.unclip = thresh, box_thresh, unclip


def synth_prob(seed, w=128, h=96):
    rng = np.random.default_rng(seed)
    img = np.zeros((h, w), np.float32)
    for _ in range(rng.integers(3, 7)):
        cx, cy = rng.uniform(10, w - 10), rng.uniform(8, h - 8)
        rw, rh = rng.uniform(8, 60), rng.uniform(3, 12)
        ang = rng.uniform(-20, 20)
        box = cv2.boxPoints(((cx, cy), (rw, rh), ang)).astype(np.int32)
        cv2.fillPoly(img, [box], float(rng.uniform(0.5, 0.95)))
    img += rng.normal(0, 0.05, img.shape).astype(np.float32)
    return np.clip(img, 0, 1).round(3)


def rtl_cases():
    """从右往左排版（阿拉伯文，D-010P）：右对齐的段落（行宽不一）+ 菜单（菜名在右、价格在左）+ 同一行两个框。"""
    def q(x0, y0, x1, y1, tilt=0.0):
        return [[round(x0, 1), round(y0 + tilt * x0, 1)], [round(x1, 1), round(y0 + tilt * x1, 1)],
                [round(x1, 1), round(y1 + tilt * x1, 1)], [round(x0, 1), round(y1 + tilt * x0, 1)]]
    para = [(120, 100, 900, 140, "يسعدنا أن نرحب بكم في مطعمنا"), (60, 150, 900, 190, "نقدم لكم أشهى المأكولات العربية الأصيلة"),
            (400, 200, 900, 240, "كل يوم من الساعة"), (700, 300, 900, 340, "المشاوي"),
            (560, 360, 900, 400, "شاورما دجاج"), (80, 360, 240, 400, "٢٥ ر.س"), (520, 420, 900, 460, "كباب لحم مشوي"), (80, 420, 220, 460, "45 SAR"),
            (600, 520, 900, 560, "شارع الملك فهد"), (100, 520, 420, 560, "هاتف 0123")]
    c1 = {"name": "ar-rtl-synth-1", "rtl": True, "quads": [q(*p[:4]) for p in para], "texts": [p[4] for p in para]}
    c2 = {"name": "ar-rtl-synth-tilt", "rtl": True, "quads": [q(*p[:4], tilt=0.04) for p in para], "texts": [p[4] for p in para]}
    return [c1, c2]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--set", default="/tmp/ocrset")
    a = ap.parse_args()
    old = json.load(open(OUT, encoding="utf-8")) if os.path.exists(OUT) else {}
    cases = []
    if os.path.isdir(a.set):
        for n in PICK:
            g = json.load(open(os.path.join(a.set, n + ".json"), encoding="utf-8"))
            cases.append({"name": n, "quads": [[[round(x, 1), round(y, 1)] for x, y in l["quad"]] for l in g["lines"]],
                          "texts": [l["text"] for l in g["lines"]]})
    else:
        cases = [{k: c[k] for k in ("name", "quads", "texts")} for c in old.get("layout", [])]
    rtl_names = {c["name"] for c in rtl_cases()}
    cases = [c for c in cases if not c.get("rtl") and c["name"] not in rtl_names] + rtl_cases()
    for c in cases:
        bl = layout.blocks([{"quad": q, "text": t} for q, t in zip(c["quads"], c["texts"])], rtl=bool(c.get("rtl")))
        c["blocks"] = [{"lines": b["lines"], "text": b["text"], "price": b["price"], "label_of": b["label_of"], "box": b["box"]} for b in bl]
        fr = layout.fragments(bl)
        c["fragments"] = sorted(fr)
        c["draw_boxes"] = layout.draw_boxes(bl, fr)
    clean = ["加蛋......", "……58元", "...3元", "Fish & Chips .......... £14.50", "  · 2. 入住时间  ", "ข้าวผัด . . . . ฿60"]
    prices = ["58元", "฿180", "45.000đ", "¥1,200", "$2.75 / $3.25 / $3.75", "RM 8.50", "25.000 ກີບ", "1 ชม. ฿300", "Aタイプ",
              "15元/份", "₹15 / ₹25", "M 45.000đ / L 55.000đ", "300 บาท", "10:00-22:00", "第3条"]
    db = []
    for seed in range(4):
        p = synth_prob(seed)
        det = _Det(0.3, 0.6, 1.5) if seed % 2 == 0 else _Det(0.2, 0.45, 1.4)
        boxes = det.boxes(p, 1.7, 1.6)
        db.append({"w": p.shape[1], "h": p.shape[0], "thresh": det.thresh, "box_thresh": det.box_thresh, "unclip": det.unclip,
                   "sx": 1.7, "sy": 1.6, "prob": p.flatten().tolist(),
                   "boxes": [[[round(float(x), 2), round(float(y), 2)] for x, y in q] for q in boxes]})
    ctc = []
    rng = np.random.default_rng(5)
    chars = ["<blank>", "a", "b", "中", "文", "ก", "ີ", " "]
    for _ in range(4):
        t = int(rng.integers(5, 14))
        x = rng.random((t, len(chars))).astype(np.float32)
        x[rng.random(t) < 0.4, 0] += 1.0  # 多一些空白
        p = (x / x.sum(1, keepdims=True)).round(4)
        txt, sc = E.ctc(p, chars)
        ctc.append({"t": t, "c": len(chars), "data": p.flatten().tolist(), "text": txt, "score": round(sc, 4)})
    # AsterNet 前处理：反色判断（各种深浅底）和超长行切段
    aster_inv, aster_cut = [], []
    for k in range(8):
        h, w = 32, int(rng.integers(20, 90))
        bg, fg = [(240, 30), (30, 240), (128, 140), (200, 60), (50, 90), (90, 50), (255, 255), (10, 250)][k]
        g = np.full((h, w), bg, np.float32)
        g[8:24, 3:w - 3:4] = fg
        g += rng.normal(0, 6, g.shape).round()
        g = g.clip(0, 255)
        aster_inv.append({"w": w, "h": h, "gray": g.flatten().tolist(), "out": E.aster_should_invert(g.tolist())})
    for w in (300, 1024, 1025, 1800, 2600, 3333):
        ink = rng.integers(0, 50, w).astype(float)
        ink[rng.random(w) < 0.05] = 0
        aster_cut.append({"ink": ink.tolist(), "out": [list(c) for c in E.aster_cuts(ink.tolist())]})
    # 泰文 OpenThai 识别前的“拉平”（D-003P）：浅底深字、深底浅字、彩色底、窄行
    flat = []
    for k, (h, w, bg, fg) in enumerate([(48, 60, (245, 240, 230), (20, 20, 20)), (48, 41, (20, 30, 60), (250, 250, 240)),
                                         (48, 90, (200, 40, 40), (255, 255, 0)), (48, 16, (128, 128, 128), (0, 0, 0)),
                                         (48, 73, (90, 160, 90), (10, 60, 10)), (30, 50, (240, 240, 240), (60, 60, 60))]):
        c = np.zeros((h, w, 3), np.float32) + np.array(bg, np.float32)
        c[h // 4:3 * h // 4, 2:w - 2:3] = fg
        c[:, : w // 3] *= 0.8  # 一侧阴影
        c += rng.normal(0, 8, c.shape)
        c = c.clip(0, 255).round().astype(np.uint8)
        px = [(int(r) << 16) | (int(g) << 8) | int(b) for r, g, b in c.reshape(-1, 3)]
        flat.append({"w": w, "h": h, "px": px, "out": E.flatten_crop(c)[:, :, 0].flatten().tolist()})
    fixes_ja = [("ja", "消费税等（8%）¥52"), ("ja", "(税率10%对象 ¥4)"), ("ja", "值引合計"), ("zh", "消费税对象")]
    fixes = [("lo", ".35.000ກີບ"), ("lo", ":25.000ກີບ"), ("lo", "ເຂົ້າ."), ("th", "$180"), ("th", ".$90"), ("th", "ปลา."),
             ("th", "ราคา $1,200 บาท"), ("hi", "र2१०"), ("hi", "₹१५/₹२५"), ("hi", "नीर."), ("hi", "होगा।"), ("ko", "부담한다."),
             ("ko", ".500원"), ("en", "Hello."), ("en", "..."), ("en", "$5.50"), ("zh", "…宫保鸡丁"), ("ja", "・ラーメン"),
             ("vi", "_Phở bò"), ("ms", "."), ("th", "ก."), ("en", " .. "), ("zh", "……"), ("en", "- -"), ("en", ""), ("lo", "ເຂົ້າ.")]
    rtl = ["ﺔﺒﺣﺮﻣ", "ابحرم 2025", "SAR 45 مالس", "١٢٠ ر.س", "abc", "", " ا ب ", "x-1،٢ ي"]
    prices += ["350 ₽", "1 200 руб.", "٢٥ ر.س", "45 SAR", "١٢٠", "هاتف 0123", "25 رس", "30 درهم", "شاورما 25 رس", "درس 5", "مدرسة 12"]
    # 译文底框贴字（D-012P，12-31）：行小图找笔画上下左右、背景色/字色；有字/没字/深底/彩色底/很扁
    ink = []
    for k, (h, w, bg, fg, y0, y1) in enumerate([(24, 120, (245, 240, 230), (20, 20, 20), 6, 18), (24, 90, (30, 40, 70), (250, 250, 240), 4, 21),
                                                 (24, 150, (200, 40, 40), (255, 240, 0), 8, 16), (24, 60, (128, 128, 128), (120, 120, 120), 6, 18),
                                                 (24, 80, (240, 240, 240), (40, 40, 40), 11, 13), (24, 200, (90, 160, 90), (10, 50, 10), 2, 23)]):
        c = np.zeros((h, w, 3), np.float32) + np.array(bg, np.float32)
        c[y0:y1, 5:w - 6:3] = fg
        c += rng.normal(0, 5, c.shape)
        c = c.clip(0, 255).round().astype(np.uint8)
        px = [(int(r) << 16) | (int(g) << 8) | int(b) for r, g, b in c.reshape(-1, 3)]
        f = E.ink_fit(c)
        ink.append({"w": w, "h": h, "px": px, "out": None if f is None else [round(v, 5) for v in f[:4]] + [list(f[4]), list(f[5])]})
    # 不翻的块（乱码、本来就是中文）和贴字后的画框：用第一个版面用例，每行随机把握、随机收紧
    c0 = cases[0]
    lines0 = [{"quad": q, "text": t} for q, t in zip(c0["quads"], c0["texts"])]
    bl0 = layout.blocks(lines0)
    scores = [round(float(v), 3) for v in rng.uniform(0.3, 1.0, len(lines0))]
    for i, l in enumerate(lines0):
        if i % 3 != 2:
            f = (0.15, 0.85, 0.02, 0.97, (0, 0, 0), (0, 0, 0))
            l["ink"] = [[round(float(x), 2), round(float(y), 2)] for x, y in E.ink_apply(l["quad"], f)]
    skip_case = {"name": c0["name"], "scores": scores, "ink": [l.get("ink") for l in lines0],
                 "junk": sorted(layout.junk(bl0, scores)),
                 "ink_boxes": [[round(v, 2) for v in b["box"]] for b in layout.ink_blocks(bl0, lines0)]}
    targets = [(t, s_, d) for t in ["돼지국밥 猪肉汤饭", "猪肉汤饭", "Phở 河粉", "牛肉麺", "ラーメン", "Coffee 咖啡", "123", "宫保鸡丁"]
               for s_, d in [("ko", "zh"), ("ja", "zh"), ("en", "zh"), ("zh", "en")]]
    # 译文字色（WCAG 对比度 ≥4.5 照用原字色，否则黑/白挑对比度高的）：随机底色/字色 + 几种难的（中灰底、红底红字）
    tc_pairs = [((128, 128, 128), (120, 120, 120)), ((119, 119, 119), (0, 0, 0)), ((200, 40, 40), (230, 60, 60)), ((245, 240, 230), (220, 30, 30)),
                ((30, 40, 70), (250, 250, 240)), ((255, 255, 0), (255, 255, 255))]
    tc_pairs += [(tuple(int(v) for v in rng.integers(0, 256, 3)), tuple(int(v) for v in rng.integers(0, 256, 3))) for _ in range(40)]
    out = {"ink_color": [{"bg": list(b), "fg": list(f), "out": list(E.ink_text_color(b, f))} for b, f in tc_pairs],
           "ink_bold": [{"bg": list(b), "fg": list(f), "out": [list(x) for x in E.ink_bold_colors(b, f)]} for b, f in tc_pairs], "ink_fit": ink, "skip": skip_case, "in_target": [{"text": t, "from": s_, "to": d, "out": layout.in_target(t, s_, d)} for t, s_, d in targets],
           "rtl": [{"in": t, "out": E.rtl_logical(t)} for t in rtl], "post_fix": [{"lang": l, "in": t, "out": E.post_fix(t, l)} for l, t in fixes + fixes_ja], "aster_invert": aster_inv, "aster_cuts": aster_cut, "layout": cases, "clean": [{"in": s, "out": layout.clean(s)} for s in clean],
           "price": [{"in": s, "out": layout.is_price(s)} for s in prices], "dbpost": db, "ctc_chars": chars, "ctc": ctc, "flatten": flat}
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False)
    print("写入", os.path.normpath(OUT), "layout", len(cases), "dbpost", len(db))


if __name__ == "__main__":
    main()
