"""拍照翻译：识别出的文字行 → 翻译用的“块”（与 App 的 ocr/OcrCore.kt OcrLayout 同一算法）。

规则（菜单、文档、合同通用）：
  1. 去掉点线引导符（菜名……价格）和行首尾的孤立点；空行扔掉。
  2. 纯价格/数字行（“58元”“฿180”“45.000đ”“¥1,200”）单独成块，不翻译，原样显示。
  3. 段落续行合并：下一行左边对齐（差 ≤1.5 行高）、行距小（空隙 ≤0.8 行高）、字高相近（比 ≤1.25），
     同一行右边有价格的（菜单条目）不并；且上一行“写满了”（宽度 ≥ 同栏最宽行的 75%）、上一行不以冒号结尾、下一行不以条款号/列表号开头。
     菜单里一条一条的短菜名不会被合并（写不满）；合同里折行的长条款会被合并成一段。
  4. 块按从上到下、同一行从左到右排序。价格块记下同一行左边最近的文字块（列表显示“菜名 … 价格”）。
"""
import math
import re

LEADER_RE = re.compile(r"[.·…‥・_]{2,}|(?:[.·] ){2,}")
LIST_START_RE = re.compile(
    r"^\s*(?:[0-9０-９]{1,2}[.)、．）]|[(（][0-9一二三四五六七八九十]{1,3}[)）]|第[一二三四五六七八九十百0-9]+[条章款]|"
    r"[一二三四五六七八九十]{1,3}、|Điều\s*\d|ข้อ\s*\d|ມາດຕາ\s*\d|Article\s*\d|Section\s*\d|Clause\s*\d|"
    r"제\s*\d+\s*조|第\d+条|Fasal\s*\d|धारा\s*\d|[•·\-–—*]\s)")


def clean(text):
    t = LEADER_RE.sub(" ", text)
    t = re.sub(r"^[\s.·…]+|[\s.·…]+$", "", t)
    return re.sub(r"\s{2,}", " ", t).strip()


CURRENCY_RE = re.compile(r"RM|Rp|VND|vnd|SAR|AED|EGP|RUB|บาท|ກີບ|[Kk]ip|руб|ر\.س|د\.إ|ج\.م|(?<![\u0621-\u064A])(?:رس|دإ|جم)(?![\u0621-\u064A])|ريال|درهم|جنيه|[$€£¥￥₩₫₭฿₹₽đĐ円元원]")


def is_price(text):
    """价格/数字行：去掉数字、分隔符、货币符号后，剩下不超过 1 个字（如 K、k、x）。"""
    t = text.strip()
    if not t or not any(c.isdigit() for c in t):
        return False
    rest = re.sub(r"[\d\s.,:/\-~～+%()（）×*]", "", CURRENCY_RE.sub("", t))
    return len(rest) <= 1


def box_of(q):
    xs = [p[0] for p in q]
    ys = [p[1] for p in q]
    return min(xs), min(ys), max(xs), max(ys)


def page_angle(lines):
    """文字行的中位倾角（弧度），按行宽加权取中位：拍歪了先转正再分块。"""
    angs = []
    for l in lines:
        q = l["quad"]
        dx, dy = q[1][0] - q[0][0], q[1][1] - q[0][1]
        if dx > 0 and abs(dx) > 2 * abs(dy):
            angs.append(math.atan2(dy, dx))
    if not angs:
        return 0.0
    angs.sort()
    return angs[len(angs) // 2]


def blocks(lines, rtl=False):
    """lines: [{"quad": [[x,y]*4], "text": str}] → [{"lines": [行号], "text", "price": bool, "box", "label_of": 块号|None}]
    box 是转正后的坐标（只用于排序和合并判断）。
    rtl=从右往左的文字（阿拉伯文）：横坐标镜像后同一套规则（右边对齐才并段、同一行从右往左、价格挂右边的菜名），框再镜像回来（D-010P）。"""
    items = []
    a = page_angle(lines)
    ca, sa = math.cos(-a), math.sin(-a)
    for i, l in enumerate(lines):
        t = clean(l["text"])
        if not t:
            continue
        q = [(x * ca - y * sa, x * sa + y * ca) for x, y in l["quad"]]
        x0, y0, x1, y1 = box_of(q)
        if rtl:
            x0, x1 = -x1, -x0
        items.append({"i": i, "text": t, "x0": x0, "y0": y0, "x1": x1, "y1": y1, "h": y1 - y0, "price": is_price(t)})
    if not items:
        return []
    # 阅读顺序：竖直重叠一半以上算同一行
    items.sort(key=lambda it: it["y0"])
    rows = []
    for it in items:
        for r in rows:
            ov = min(it["y1"], r["y1"]) - max(it["y0"], r["y0"])
            if ov >= 0.5 * min(it["h"], r["y1"] - r["y0"]):
                r["items"].append(it)
                r["y0"], r["y1"] = min(r["y0"], it["y0"]), max(r["y1"], it["y1"])
                break
        else:
            rows.append({"y0": it["y0"], "y1": it["y1"], "items": [it]})
    rows.sort(key=lambda r: r["y0"])
    order = [it for r in rows for it in sorted(r["items"], key=lambda it: it["x0"])]
    row_of = {}
    for ri, r in enumerate(rows):
        for it in r["items"]:
            row_of[it["i"]] = ri

    priced_rows = {row_of[it["i"]] for it in order if it["price"]}

    def priced_row(it):
        """这一行右边有价格 → 是菜单条目，不和上下行并段。"""
        return row_of[it["i"]] in priced_rows and not it["price"]

    def col_width(it):
        """同一栏（左边对齐 ≤1.5 行高）里最宽一行的右边界 − 本行左边界。"""
        right = max(o["x1"] for o in order if abs(o["x0"] - it["x0"]) <= 1.5 * it["h"] and not o["price"])
        return max(1.0, right - it["x0"])

    out = []
    open_blk = []  # 还能接续的文字块（每栏一个）
    for it in order:
        merged = False
        if not it["price"] and not LIST_START_RE.match(it["text"]):
            for b in open_blk:
                last = b["last"]
                gap = it["y0"] - last["y1"]
                if (abs(it["x0"] - last["x0"]) <= 1.5 * last["h"] and -0.3 * last["h"] <= gap <= 0.8 * last["h"]
                        and max(it["h"], last["h"]) / max(1.0, min(it["h"], last["h"])) <= 1.25
                        and (last["x1"] - last["x0"]) >= 0.75 * col_width(last)
                        and not priced_row(last) and not priced_row(it)
                        and not last["text"].rstrip().endswith((":", "：")) and row_of[it["i"]] != row_of[last["i"]]):
                    joiner = "" if _cjk_end(last["text"]) and _cjk_start(it["text"]) else " "
                    b["text"] += joiner + it["text"]
                    b["lines"].append(it["i"])
                    b["last"] = it
                    b["box"] = [min(b["box"][0], it["x0"]), b["box"][1], max(b["box"][2], it["x1"]), it["y1"]]
                    merged = True
                    break
        if merged:
            continue
        b = {"lines": [it["i"]], "text": it["text"], "price": it["price"], "box": [it["x0"], it["y0"], it["x1"], it["y1"]],
             "last": it, "label_of": None, "row": row_of[it["i"]]}
        out.append(b)
        # 同一栏旧的可接续块换成新的
        open_blk = [o for o in open_blk if abs(o["last"]["x0"] - it["x0"]) > 1.5 * it["h"]]
        if not it["price"]:
            open_blk.append(b)
    # 价格块挂到同一行左边最近的文字块
    for k, b in enumerate(out):
        if b["price"]:
            best = None
            for j, c in enumerate(out):
                if c["price"] or c["box"][2] > b["box"][0] + 2:
                    continue
                if row_of[c["last"]["i"]] == b["row"] or row_of[c["lines"][0]] == b["row"]:
                    if best is None or c["box"][2] > out[best]["box"][2]:
                        best = j
            b["label_of"] = best
    for b in out:
        b.pop("last", None)
        if rtl:
            b["box"] = [-b["box"][2], b["box"][1], -b["box"][0], b["box"][3]]
    return out


def _cjk(c):
    o = ord(c)
    return 0x3000 <= o <= 0x9FFF or 0xF900 <= o <= 0xFAFF or 0xFF00 <= o <= 0xFFEF or 0x0E00 <= o <= 0x0EFF


def _cjk_end(t):
    return bool(t) and _cjk(t[-1])


def _cjk_start(t):
    return bool(t) and _cjk(t[0])


def fragments(blocks):
    """原图上不单独盖译文、也不单独翻译的碎片块：去掉空白后不超过 4 个字，且一半以上面积落在另一个更大的块里
    （泰文叠加声调、杂点被检测成单独的小框，夹在段落中间）。返回块下标集合。"""
    out = set()
    for i, b in enumerate(blocks):
        if b["price"]:
            continue
        t = "".join(c for c in b["text"] if not c.isspace())
        if len(t) > 4:
            continue
        r = b["box"]
        ar = max(1e-6, (r[2] - r[0]) * (r[3] - r[1]))
        for j, o in enumerate(blocks):
            if j == i:
                continue
            q = o["box"]
            iw = min(r[2], q[2]) - max(r[0], q[0])
            ih = min(r[3], q[3]) - max(r[1], q[1])
            if iw > 0 and ih > 0 and iw * ih >= 0.5 * ar and (q[2] - q[0]) * (q[3] - q[1]) > ar:
                out.add(i)
                break
    return out


JUNK_SCORE = 0.6
JUNK_SCORE_SHORT = 0.75


def junk(blocks, scores):
    """认得没把握的块（↔ OcrLayout.junk）：各行平均把握 <0.6，或 <0.75 且字母不超过 2 个；价格块不算。返回块下标集合。"""
    out = set()
    for i, b in enumerate(blocks):
        if b["price"] or not b["lines"]:
            continue
        m = sum(scores[k] if k < len(scores) else 1.0 for k in b["lines"]) / len(b["lines"])
        letters = sum(1 for c in b["text"] if c.isalpha())
        if m < JUNK_SCORE or (m < JUNK_SCORE_SHORT and letters <= 2):
            out.add(i)
    return out


def in_target(text, src, tgt):
    """原文已经是中文、译成中文时不用翻（↔ OcrLayout.inTarget）：原文不是中日文、汉字占字母六成以上"""
    if tgt != "zh" or src in ("zh", "ja"):
        return False
    letters = sum(1 for c in text if c.isalpha())
    if letters == 0:
        return False
    han = sum(1 for c in text if 0x4E00 <= ord(c) <= 0x9FFF or 0x3400 <= ord(c) <= 0x4DBF)
    return han * 10 >= letters * 6


def ink_blocks(blocks, lines):
    """画译文底框用的块（↔ OcrCore.kt OcrLayout.inkBlocks）：框换成各行贴字四边形（line["ink"]，没有就用 quad）
    在转正坐标里的外框；分块本身不变。"""
    a = page_angle(lines)
    ca, sa = math.cos(-a), math.sin(-a)
    out = []
    for b in blocks:
        if not b["lines"]:
            out.append(b)
            continue
        pts = [(x * ca - y * sa, x * sa + y * ca) for i in b["lines"] for x, y in (lines[i].get("ink") or lines[i]["quad"])]
        nb = dict(b)
        nb["box"] = [min(p[0] for p in pts), min(p[1] for p in pts), max(p[0] for p in pts), max(p[1] for p in pts)]
        out.append(nb)
    return out


def draw_boxes(blocks, skip=()):
    """在原图上盖译文用的框（转正后的坐标，和 box 同一坐标系，画的时候整体按 page_angle 转回去）。
    拍斜、检测框外扩会让相邻块的框互相压住：两两重叠时从重叠窄的那个方向的中线切开（上下叠就切上下，左右叠就切左右），
    来回 3 遍。skip 里的块返回 None。"""
    idx = [i for i in range(len(blocks)) if i not in skip]
    R = {i: [float(v) for v in blocks[i]["box"]] for i in idx}
    for _ in range(3):
        for i in idx:
            for j in idx:
                if i == j:
                    continue
                a, b = R[i], R[j]
                iw = min(a[2], b[2]) - max(a[0], b[0])
                ih = min(a[3], b[3]) - max(a[1], b[1])
                if iw <= 0 or ih <= 0:
                    continue
                if ih <= iw and (a[1] + a[3]) < (b[1] + b[3]):
                    m = (a[3] + b[1]) / 2
                    a[3] = min(a[3], m)
                    b[1] = max(b[1], m)
                elif ih > iw and (a[0] + a[2]) < (b[0] + b[2]):
                    m = (a[2] + b[0]) / 2
                    a[2] = min(a[2], m)
                    b[0] = max(b[0], m)
    return [R.get(i) for i in range(len(blocks))]
