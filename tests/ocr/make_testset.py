#!/usr/bin/env python3
"""拍照翻译测试集生成：把 content/<lang>.json 的菜单、文档、合同排版成页面，再模拟手机拍照。

每页输出三档：
  scan  —— 平整清晰（扫描件 / 截图）
  photo —— 普通手机拍：轻微透视和旋转、光照不均、轻微模糊、噪点、JPEG 压缩
  hard  —— 难拍：角度更大、更暗、阴影、运动模糊、纸张弯曲
标准答案：每一行文字的原文和四边形（已随透视变换），以及每个块（菜名/价格/条款）的原文和参考译文。

用法：python3 make_testset.py --fonts /tmp/fonts --out /tmp/ocrset [--langs zh,en] [--seed 7]
字体：tests/ocr/fonts.txt 列出的 Google Fonts（OFL），用 scripts 下载到 --fonts 目录。
"""
import argparse
import json
import math
import os
import random
import unicodedata

import numpy as np
import regex
from fontTools.ttLib import TTFont
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))

# 每种语言用哪几种字体（第一个是正文，后面轮换）；拉丁字母、数字缺字时回退到 lat_noto
FONTS = {
    "zh": ["zh_sans", "zh_serif", "zh_deco", "zh_brush"],
    "ja": ["ja_sans", "ja_serif", "ja_round"],
    "ko": ["ko_sans", "ko_serif", "ko_deco"],
    "th": ["th_sans", "th_serif", "th_deco"],
    "lo": ["lo_sans", "lo_serif", "lo_looped"],
    "hi": ["hi_sans", "hi_serif", "hi_deco"],
    "en": ["lat_sans", "lat_serif", "lat_deco"],
    "vi": ["lat_sans", "lat_serif", "lat_deco"],
    "ms": ["lat_sans", "lat_serif", "lat_deco"],
}
FALLBACK = ["lat_noto", "zh_sans"]
NO_SPACE = {"zh", "ja"}  # 断行不靠空格（泰/老挝优先在空格处断，单段太长再按字形簇断）


class FontSet:
    def __init__(self, font_dir):
        self.dir = font_dir
        self.cmaps = {}
        self.cache = {}

    def cmap(self, name):
        if name not in self.cmaps:
            self.cmaps[name] = set(TTFont(os.path.join(self.dir, name + ".ttf"), lazy=True).getBestCmap().keys())
        return self.cmaps[name]

    def font(self, name, size):
        k = (name, size)
        if k not in self.cache:
            self.cache[k] = ImageFont.truetype(os.path.join(self.dir, name + ".ttf"), size,
                                               layout_engine=ImageFont.Layout.RAQM)
        return self.cache[k]

    def runs(self, text, primary):
        """按字体能不能显示把文字切成几段（字形簇不拆开）。"""
        out = []
        for g in regex.findall(r"\X", text):
            base = ord(g[0])
            name = primary
            if base not in self.cmap(primary) and not g.isspace():
                for fb in FALLBACK:
                    if base in self.cmap(fb):
                        name = fb
                        break
            if out and out[-1][0] == name:
                out[-1][1] += g
            else:
                out.append([name, g])
        return out

    def width(self, text, primary, size):
        return sum(self.font(n, size).getlength(t) for n, t in self.runs(text, primary))

    def draw(self, d, xy, text, primary, size, fill):
        x, y = xy
        for n, t in self.runs(text, primary):
            f = self.font(n, size)
            d.text((x, y), t, font=f, fill=fill)
            x += f.getlength(t)
        return x


def wrap(fs, text, primary, size, max_w, lang):
    """按宽度断行。无空格文字按字形簇断；有空格的按词断。"""
    if fs.width(text, primary, size) <= max_w:
        return [text]
    if lang in NO_SPACE:
        units = regex.findall(r"\X", text)
    else:
        units = []
        for u in regex.split(r"(?<=\s)", text):
            if fs.width(u, primary, size) > max_w:
                units.extend(regex.findall(r"\X", u))
            else:
                units.append(u)
    lines, cur = [], ""
    for u in units:
        if cur and fs.width(cur + u, primary, size) > max_w:
            lines.append(cur.rstrip())
            cur = u.lstrip() if lang not in NO_SPACE else u
        else:
            cur += u
    if cur.strip():
        lines.append(cur.rstrip())
    return lines


class Page:
    def __init__(self, fs, w, h, bg, fg, lang):
        self.fs, self.w, self.h, self.lang = fs, w, h, lang
        self.img = Image.new("RGB", (w, h), bg)
        self.d = ImageDraw.Draw(self.img)
        self.fg = fg
        self.lines = []  # {"text","box":[x0,y0,x1,y1],"block"}
        self.blocks = []  # {"id","kind","text","refs"}

    def block(self, kind, text, refs):
        bid = len(self.blocks)
        self.blocks.append({"id": bid, "kind": kind, "text": text, "refs": refs or {}})
        return bid

    def text(self, x, y, s, font, size, bid, fill=None, align="left"):
        """写一行；返回 (右边 x, 行高)。"""
        w = self.fs.width(s, font, size)
        if align == "right":
            x = x - w
        elif align == "center":
            x = x - w / 2
        self.fs.draw(self.d, (x, y), s, font, size, fill or self.fg)
        # 用字体的 ascent/descent 做框，比 bbox 稳定（上下标音符号不至于跑出框太多）
        f = self.fs.font(font, size)
        asc, desc = f.getmetrics()
        if s.strip():
            self.lines.append({"text": s, "box": [x, y, x + w, y + asc + desc], "block": bid})
        return x + w, asc + desc

    def para(self, x, y, s, font, size, max_w, bid, fill=None, gap=1.35, align="left"):
        h = 0
        for ln in wrap(self.fs, s, font, size, max_w, self.lang):
            xx = x + max_w / 2 if align == "center" else x
            self.text(xx, y + h, ln, font, size, bid, fill, align)
            h += size * gap
        return h


def ref_of(obj, key="refs"):
    return obj.get(key) or {}


# ---------------- 排版：菜单 ----------------
MENU_STYLES = ["classic", "twocol", "board", "card"]


def layout_menu(fs, menu, lang, style, rnd):
    fonts = FONTS[lang]
    if style == "board":  # 深色黑板 / 价目牌
        bg, fg, acc = rnd.choice([((34, 40, 38), (236, 236, 228), (250, 210, 90)),
                                  ((150, 20, 20), (255, 245, 220), (255, 225, 80)),
                                  ((20, 30, 60), (240, 240, 250), (120, 220, 255))])
        title_font, body_font = fonts[-1], fonts[-1] if len(fonts) > 2 else fonts[0]
    else:
        bg = rnd.choice([(252, 250, 244), (255, 255, 255), (246, 238, 222), (240, 244, 236)])
        fg, acc = (30, 28, 26), rnd.choice([(150, 30, 30), (20, 70, 120), (60, 60, 60)])
        title_font, body_font = rnd.choice(fonts[1:] or fonts), fonts[0] if style != "card" else rnd.choice(fonts)
    n_items = sum(len(s["items"]) for s in menu["sections"])
    twocol = style == "twocol" or (style in ("board", "card") and n_items > 14)
    W = 1400 if twocol else 1100
    size = 30
    H = 5000
    p = Page(fs, W, H, bg, fg, lang)
    m = 70
    y = 60
    bid = p.block("title", menu["title"], ref_of(menu))
    y += p.para(m, y, menu["title"], title_font, 52, W - 2 * m, bid, acc, align="center") + 25
    cols = 2 if twocol else 1
    col_w = (W - 2 * m - (60 if cols == 2 else 0)) / cols
    # 按条目总数把分类平均分到两栏
    entries = []
    for sec in menu["sections"]:
        entries.append(("sec", sec))
        for it in sec["items"]:
            entries.append(("item", it))
    per_col = math.ceil(len(entries) / cols)
    y0 = y
    col_bottom = []
    for c in range(cols):
        x = m + c * (col_w + 60)
        y = y0
        chunk = entries[c * per_col:(c + 1) * per_col]
        for kind, e in chunk:
            if kind == "sec":
                if not e.get("name"):
                    continue
                bid = p.block("section", e["name"], ref_of(e))
                y += 14
                y += p.para(x, y, e["name"], title_font, 38, col_w, bid, acc) + 10
                continue
            price = str(e.get("price", "")).strip()
            pw = fs.width(price, body_font, size) if price else 0
            name_w = col_w - pw - 40 if pw < col_w * 0.45 else col_w
            bid = p.block("item", e["name"], ref_of(e))
            lines = wrap(fs, e["name"], body_font, size, name_w, lang)
            for i, ln in enumerate(lines):
                xr, lh = p.text(x, y, ln, body_font, size, bid)
                if i == len(lines) - 1 and price:
                    pb = p.block("price", price, {})
                    if name_w == col_w:  # 价格太长：另起一行右对齐
                        y += size * 1.3
                        p.text(x + col_w, y, price, body_font, size, pb, align="right")
                    else:
                        if style in ("classic", "twocol"):  # 点线引导
                            dots_x0, dots_x1 = xr + 10, x + col_w - pw - 10
                            yy = y + size * 0.85
                            for dx in np.arange(dots_x0, dots_x1, 10):
                                p.d.ellipse([dx, yy, dx + 2.4, yy + 2.4], fill=fg)
                        p.text(x + col_w, y, price, body_font, size, pb, align="right")
                y += size * 1.32
            if e.get("desc"):
                db = p.block("desc", e["desc"], ref_of(e, "desc_refs"))
                y += p.para(x + 12, y, e["desc"], body_font, 23, col_w - 24, db,
                            tuple(int(v * 0.75 + b * 0.25) for v, b in zip(fg, bg)))
            y += 10
        col_bottom.append(y)
    y = max(col_bottom) + 20
    for nt in menu.get("notes", []):
        bid = p.block("note", nt["text"], ref_of(nt))
        y += p.para(m, y, nt["text"], body_font, 22, W - 2 * m, bid) + 6
    return crop_page(p, y + 60)


def crop_page(p, h):
    h = int(min(p.h, max(h, p.w * 0.9)))
    p.img = p.img.crop((0, 0, p.w, h))
    p.h = h
    return p


# ---------------- 排版：文档 / 合同 ----------------
def layout_doc_page(fs, blocks, lang, rnd, contract=False):
    fonts = FONTS[lang]
    body_font = fonts[1] if contract and len(fonts) > 1 else fonts[0]
    head_font = fonts[0]
    W, H = 1240, 1754  # A4，150dpi
    bg = rnd.choice([(255, 255, 255), (252, 251, 246), (248, 248, 250)])
    p = Page(fs, W, H, bg, (20, 20, 22), lang)
    m = 110
    y = 110
    size = 27 if contract else 28
    shown = None
    for b in blocks:
        t = b.get("type", "para")
        text = b["text"]
        num = b.get("num")
        if num and (num == shown or text.startswith(num) or (shown and shown.startswith(num))):
            shown = shown if num == shown else num
            num = None  # 同一条款拆成多块时编号只写一次（标题里已有编号的也不重复）
        elif num:
            shown = num
        bid = p.block(t, (num + " " + text) if num and not text.startswith(num) else text, ref_of(b))
        if t == "title":
            y += p.para(m, y, text, head_font, 44, W - 2 * m, bid, align="center") + 28
        elif t == "heading":
            lab = (num + " " + text) if num and not text.startswith(num) else text
            y += 12 + p.para(m, y, lab, head_font, 33, W - 2 * m, bid) + 10
        elif t == "list":
            y += p.para(m + 30, y, "• " + text if not text[:2].strip().startswith(("•", "-", "·")) else text,
                        body_font, size, W - 2 * m - 30, bid) + 8
        elif t == "sign":
            y += 30 + p.para(m, y, text, body_font, size, W - 2 * m, bid) + 8
        else:
            lab = (num + " " + text) if num and not text.startswith(num) else text
            y += p.para(m, y, lab, body_font, size, W - 2 * m, bid) + 12
        if y > H - 100:  # 内容超过一页：拉长页面（真实场景是长截图/长纸）
            pass
    if y > H - 80:
        p.img = p.img.resize((W, H)) if False else p.img
    return crop_page(p, max(H, y + 100)) if y + 100 > H else p


# ---------------- 模拟拍照 ----------------
def order_quad(b):
    x0, y0, x1, y1 = b
    return np.array([[x0, y0], [x1, y0], [x1, y1], [x0, y1]], np.float32)


def photo(p, level, rnd):
    """返回 (图片 uint8, 变换后的行四边形列表)。level: scan/photo/hard"""
    import cv2
    img = np.asarray(p.img).copy()
    h, w = img.shape[:2]
    quads = [order_quad(l["box"]) for l in p.lines]
    if level == "scan":
        out = img
        M = np.eye(3, dtype=np.float32)
        pad = 0
    else:
        k = 0.05 if level == "photo" else 0.12
        pad = int(0.08 * max(w, h))
        src = np.float32([[0, 0], [w, 0], [w, h], [0, h]])
        jit = lambda s: rnd.uniform(-k, k) * s
        dst = np.float32([[pad + jit(w), pad + jit(h)], [pad + w + jit(w), pad + jit(h)],
                          [pad + w + jit(w), pad + h + jit(h)], [pad + jit(w), pad + h + jit(h)]])
        ang = math.radians(rnd.uniform(-3, 3) if level == "photo" else rnd.uniform(-8, 8))
        cx, cy = pad + w / 2, pad + h / 2
        R = np.float32([[math.cos(ang), -math.sin(ang), 0], [math.sin(ang), math.cos(ang), 0], [0, 0, 1]])
        T1 = np.float32([[1, 0, -cx], [0, 1, -cy], [0, 0, 1]])
        T2 = np.float32([[1, 0, cx], [0, 1, cy], [0, 0, 1]])
        M = T2 @ R @ T1 @ cv2.getPerspectiveTransform(src, dst)
        W2, H2 = w + 2 * pad, h + 2 * pad
        bgc = rnd.choice([(120, 90, 60), (80, 80, 85), (170, 160, 150), (60, 50, 40)])
        out = cv2.warpPerspective(img, M, (W2, H2), flags=cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT,
                                  borderValue=bgc)
        # 光照不均 + 阴影（四分之一分辨率算再放大）
        sh, sw = H2 // 4, W2 // 4
        gx = np.linspace(0, 1, sw)[None, :]
        gy = np.linspace(0, 1, sh)[:, None]
        a, b_ = rnd.uniform(-0.5, 0.5), rnd.uniform(-0.5, 0.5)
        light = 1 - (0.18 if level == "photo" else 0.35) * np.clip(a * gx + b_ * gy + rnd.uniform(0, .4), 0, 1)
        if level == "hard":
            # 一道手机/手的影子
            x0 = rnd.uniform(0.1, 0.8)
            light = light * np.where(gx + 0.3 * gy > x0 + 0.5, 0.65, 1.0)
            light *= rnd.uniform(0.7, 0.9)
        light = cv2.resize(cv2.GaussianBlur(light.astype(np.float32), (0, 0), 6), (W2, H2))
        out = np.clip(out.astype(np.float32) * light[..., None], 0, 255).astype(np.uint8)
        if level == "photo":
            out = cv2.GaussianBlur(out, (0, 0), rnd.uniform(0.4, 1.0))
        else:
            ksz = rnd.choice([5, 7, 9])
            kern = np.zeros((ksz, ksz), np.float32)
            kern[ksz // 2, :] = 1 / ksz
            rot = cv2.getRotationMatrix2D((ksz / 2 - .5, ksz / 2 - .5), rnd.uniform(0, 180), 1)
            kern = cv2.warpAffine(kern, rot, (ksz, ksz))
            kern /= kern.sum()
            out = cv2.filter2D(out, -1, kern)
        noise = np.random.default_rng(rnd.randint(0, 1 << 30)).normal(0, 4 if level == "photo" else 8, out.shape[:2])
        out = np.clip(out.astype(np.int16) + noise[..., None].astype(np.int16), 0, 255).astype(np.uint8)
    # 手机照片缩到长边 2000（App 里也会先缩到这个量级再识别）
    hh, ww = out.shape[:2]
    s = min(1.0, 2000 / max(hh, ww))
    if s < 1:
        out = cv2.resize(out, (int(ww * s), int(hh * s)), interpolation=cv2.INTER_AREA)
    S = np.float32([[s, 0, 0], [0, s, 0], [0, 0, 1]]) @ M
    tq = [cv2.perspectiveTransform(q[None], S)[0] for q in quads]
    return out, tq


def norm_text(s, lang):
    s = unicodedata.normalize("NFC", s)
    if lang == "lo":
        s = regex.sub("([\u0ec8-\u0ecb]+)([\u0eb4-\u0eb9\u0ebb\u0ebc\u0ecd]+)", r"\2\1", s)
        s = regex.sub("\u0ecd([\u0ec8-\u0ecb]*)\u0eb2", "\\1\u0eb3", s)
    if lang == "th":
        s = s.replace("\u0e4d\u0e32", "\u0e33")
    return s


def pages_of(doc):
    for i, pg in enumerate(doc["pages"]):
        yield i, pg


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--fonts", default="/tmp/fonts")
    ap.add_argument("--content", default=os.path.join(HERE, "content"))
    ap.add_argument("--out", default="/tmp/ocrset")
    ap.add_argument("--langs", default="zh,en,ja,vi,th,lo,ko,hi,ms")
    ap.add_argument("--levels", default="scan,photo,hard")
    ap.add_argument("--seed", type=int, default=7)
    a = ap.parse_args()
    import cv2
    fs = FontSet(a.fonts)
    os.makedirs(a.out, exist_ok=True)
    manifest = []
    for lang in a.langs.split(","):
        rnd = random.Random(f"{a.seed}-{lang}")
        d = json.load(open(os.path.join(a.content, lang + ".json"), encoding="utf-8"))
        pages = []
        for i, mn in enumerate(d["menus"]):
            style = MENU_STYLES[i % len(MENU_STYLES)] if mn.get("scene") != "nightlife" else "board"
            pages.append(("menu", mn["id"], 0, 1, layout_menu(fs, mn, lang, style, rnd)))
        for doc in d["docs"]:
            n = len(doc["pages"])
            for j, pg in pages_of(doc):
                pages.append(("doc", doc["id"], j, n, layout_doc_page(fs, pg, lang, rnd)))
        for doc in d["contracts"]:
            n = len(doc["pages"])
            for j, pg in pages_of(doc):
                pages.append(("contract", doc["id"], j, n, layout_doc_page(fs, pg, lang, rnd, contract=True)))
        for scene, did, j, n, p in pages:
            for level in a.levels.split(","):
                img, quads = photo(p, level, rnd)
                name = f"{did}-p{j + 1}-{level}"
                cv2.imwrite(os.path.join(a.out, name + ".jpg"), cv2.cvtColor(img, cv2.COLOR_RGB2BGR),
                            [cv2.IMWRITE_JPEG_QUALITY, 92 if level == "scan" else rnd.randint(70, 88)])
                gt = {"image": name + ".jpg", "lang": lang, "scene": scene, "doc": did, "page": j + 1,
                      "pages": n, "level": level, "size": [img.shape[1], img.shape[0]],
                      "lines": [{"text": norm_text(l["text"], lang), "quad": q.round(1).tolist(), "block": l["block"]}
                                for l, q in zip(p.lines, quads)],
                      "blocks": p.blocks}
                with open(os.path.join(a.out, name + ".json"), "w", encoding="utf-8") as f:
                    json.dump(gt, f, ensure_ascii=False)
                manifest.append({k: gt[k] for k in ("image", "lang", "scene", "doc", "page", "pages", "level")})
        print(lang, len(pages), "页", flush=True)
    with open(os.path.join(a.out, "manifest.jsonl"), "w", encoding="utf-8") as f:
        for m in manifest:
            f.write(json.dumps(m, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    main()
