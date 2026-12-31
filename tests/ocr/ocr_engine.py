"""拍照翻译的离线文字识别（Python 对照实现；App 里 Kotlin 版 ocr/OcrEngine.kt 照同样的步骤做）。

流程：检测文字行（PP-OCR DB 检测）→ 按四边形裁出每行、竖的转正 → 按文字类型选识别模型（CTC）→ 行列表。
识别模型：
  ppocr    —— PaddleOCR 的识别模型（v5 各文字版、v6 多语一体版），inference.yml 里带字表
  lao      —— champaai-lao-ocr（老挝文专用，灰度、高 48、减中位数）
  ppflat   —— 同 ppocr，但先把每行“拉平”成白底黑字（flatten；泰文 OpenThai，见 D-003P）
  pair     —— 两个识别模型都认一遍，每行取把握大的（泰文：PP-OCRv5 th + OpenThai）
  vie      —— VieSVTR 越南文（高 64、宽取 4 的倍数 32–1600、(x/255-0.5)/0.5、输出未归一化；D-003P 和 AsterNet 配对）
  aster    —— AsterNet 越南文专用（高 32、0..1、彩色；深底浅字先反色；最长 1024 像素，超长行在最空的列切开分段认）
"""
import math
import re
import os
import time

import cv2
import numpy as np
import onnxruntime as ort
import pyclipper
import yaml
from shapely.geometry import Polygon


def session(path, threads=4):
    so = ort.SessionOptions()
    so.intra_op_num_threads = threads
    so.inter_op_num_threads = 1
    so.log_severity_level = 3
    return ort.InferenceSession(path, so, providers=["CPUExecutionProvider"])


class Detector:
    def __init__(self, model_dir, side=1280, threads=4, thresh=None, box_thresh=None, unclip=None):
        self.sess = session(os.path.join(model_dir, "inference.onnx"), threads)
        y = yaml.safe_load(open(os.path.join(model_dir, "inference.yml")))
        pp = y.get("PostProcess", {})
        self.thresh = thresh or pp.get("thresh", 0.3)
        self.box_thresh = box_thresh or pp.get("box_thresh", 0.6)
        self.unclip = unclip or pp.get("unclip_ratio", 1.5)
        self.side = side

    def __call__(self, img):
        h, w = img.shape[:2]
        s = self.side / max(h, w)
        nh, nw = max(32, int(round(h * s / 32)) * 32), max(32, int(round(w * s / 32)) * 32)
        x = cv2.resize(img, (nw, nh)).astype(np.float32) / 255.0
        x = (x - np.array([0.485, 0.456, 0.406], np.float32)) / np.array([0.229, 0.224, 0.225], np.float32)
        x = x.transpose(2, 0, 1)[None]
        prob = self.sess.run(None, {"x": x})[0][0, 0]
        return self.boxes(prob, w / nw, h / nh)

    def boxes(self, prob, sx, sy):
        """DB 后处理（与 App 的 ocr/OcrCore.kt DbPost.boxes 同一算法）：
        二值化 → 8 连通块 → 块内平均概率 ≥ box_thresh → 凸包最小外接矩形 → 按 面积×unclip/周长 向外扩 → 换回原图坐标。"""
        bitmap = (prob > self.thresh).astype(np.uint8)
        n, labels, stats, _ = cv2.connectedComponentsWithStats(bitmap, connectivity=8)
        out = []
        for k in range(1, min(n, 3001)):
            x0, y0, bw, bh, area = stats[k]
            if area < 4:
                continue
            sub = labels[y0:y0 + bh, x0:x0 + bw] == k
            score = float(prob[y0:y0 + bh, x0:x0 + bw][sub].mean())
            if score < self.box_thresh:
                continue
            ys, xs = np.nonzero(sub)
            pts = np.stack([xs + x0, ys + y0], 1).astype(np.float32)
            (cx, cy), (rw, rh), ang = cv2.minAreaRect(pts)
            # 像素中心 → 像素外沿：各边加 1
            rw, rh = rw + 1, rh + 1
            if min(rw, rh) < 3:
                continue
            d = rw * rh * self.unclip / (2 * (rw + rh))
            rw, rh = rw + 2 * d, rh + 2 * d
            if min(rw, rh) < 5:
                continue
            q = order_points(cv2.boxPoints(((cx, cy), (rw, rh), ang)))
            q[:, 0] = (q[:, 0] + 0.5) * sx
            q[:, 1] = (q[:, 1] + 0.5) * sy
            out.append((q, score))
        out.sort(key=lambda t: (t[0][:, 1].mean(), t[0][:, 0].min()))
        return [q for q, _ in out]


def order_points(pts):
    pts = np.array(pts, np.float32)
    xs = pts[np.argsort(pts[:, 0])]
    left, right = xs[:2], xs[2:]
    tl, bl = left[np.argsort(left[:, 1])]
    tr, br = right[np.argsort(right[:, 1])]
    return np.array([tl, tr, br, bl], np.float32)


def crop_line(img, q):
    w = int(max(np.linalg.norm(q[0] - q[1]), np.linalg.norm(q[2] - q[3])))
    h = int(max(np.linalg.norm(q[0] - q[3]), np.linalg.norm(q[1] - q[2])))
    w, h = max(w, 2), max(h, 2)
    M = cv2.getPerspectiveTransform(q.astype(np.float32), np.float32([[0, 0], [w, 0], [w, h], [0, h]]))
    c = cv2.warpPerspective(img, M, (w, h), borderMode=cv2.BORDER_REPLICATE, flags=cv2.INTER_CUBIC)
    if h / w >= 1.5:
        c = np.rot90(c)
    return c


def flatten(g):
    """一行灰度图 → 白底黑字（OpenThai 作者的做法，App OcrCore.Flatten 照抄）：
    每列背景 = 上下边几行的中位数、沿行方向再做中值平滑；和背景差得越多越黑，按差值 98% 分位拉满。
    深底浅字、彩色底都能变成白底黑字。"""
    h, w = g.shape
    k = max(2, h // 6)
    bg = np.median(np.concatenate([g[:k], g[-k:]], 0), axis=0)
    bg = np.floor(bg).astype(np.uint8)
    win = max(3, min(h | 1, 255))
    bg = median1d(bg, win).astype(np.float32)
    d = np.abs(g.astype(np.float32) - bg[None, :])
    hist = np.cumsum(np.bincount(d.astype(np.uint8).ravel(), minlength=256))
    hi = max(float(np.searchsorted(hist, 0.98 * hist[-1])), 24.0)
    return (255 - np.clip(d * (255.0 / hi), 0, 255)).astype(np.uint8)


def median1d(a, win):
    """一维中值滤波，两端按边缘值复制补齐（和 cv2.medianBlur 对单行的效果一致）"""
    r = win // 2
    p = np.concatenate([np.repeat(a[:1], r), a, np.repeat(a[-1:], r)])
    return np.array([np.median(p[i:i + win]) for i in range(len(a))]).astype(np.uint8)


def flatten_crop(c):
    """彩色行图（高 48）→ 灰度拉平 → 三通道"""
    g = np.rint(0.299 * c[:, :, 0] + 0.587 * c[:, :, 1] + 0.114 * c[:, :, 2]).astype(np.uint8)
    f = flatten(g)
    return np.repeat(f[:, :, None], 3, 2)


class PairRecognizer:
    """两个识别模型各认一遍，每行取平均置信度高的（相等取第一个）"""

    def __init__(self, a, b, skip=None):
        self.a, self.b, self.skip = a, b, skip

    def __call__(self, crops):
        ra = self.a(crops)
        # skip：第一个模型这一行平均把握 ≥ skip 就不再让第二个认（省时间）
        need = [i for i, x in enumerate(ra) if self.skip is None or x[1] < self.skip]
        rb = dict(zip(need, self.b([crops[i] for i in need]))) if need else {}
        return [x if i not in rb or x[1] >= rb[i][1] else rb[i] for i, x in enumerate(ra)]


from vie_vocab import VIE_VOCAB  # noqa: E402


def vie_width(w, h):
    """VieSVTR 输入宽：按高 64 等比、向上取 4 的倍数，限 32–1600"""
    nw = int(math.ceil(64 * float(w) / float(h)))
    nw = int(math.ceil(nw / 4) * 4)
    return max(32, min(nw, 1600))


class VieRecognizer:
    """VieSVTR v7（ngocthua830/viesvtr，CC BY-NC 4.0）：一行一行认，输出 logits 先 softmax，置信度 = 非空白步最大概率均值"""

    def __init__(self, path, threads=4, batch=1):
        self.sess = session(path, threads)
        self.name = self.sess.get_inputs()[0].name
        self.batch = batch

    def _prep(self, c, tw):
        h, w = c.shape[:2]
        r = cv2.resize(c, (vie_width(w, h), 64), interpolation=cv2.INTER_AREA if h > 64 else cv2.INTER_LINEAR)
        if r.shape[1] < tw:   # 批量：右边按最后一列补齐（贴近背景，不引入新笔画）
            r = cv2.copyMakeBorder(r, 0, 0, 0, tw - r.shape[1], cv2.BORDER_REPLICATE)
        return ((r.astype(np.float32).transpose(2, 0, 1) / 255.0) - 0.5) / 0.5

    def __call__(self, crops):
        if self.batch > 1:
            return self._batched(crops)
        out = []
        for c in crops:
            h, w = c.shape[:2]
            tw = vie_width(w, h)
            r = cv2.resize(c, (tw, 64), interpolation=cv2.INTER_AREA if h > 64 else cv2.INTER_LINEAR)
            x = ((r.astype(np.float32).transpose(2, 0, 1)[None] / 255.0) - 0.5) / 0.5
            lg = self.sess.run(None, {self.name: x})[0][0]
            e = np.exp(lg - lg.max(-1, keepdims=True))
            p = e / e.sum(-1, keepdims=True)
            out.append(ctc(p, ["<blank>"] + list(VIE_VOCAB)))
        return out

    def _batched(self, crops):
        res = [None] * len(crops)
        ws = [vie_width(c.shape[1], c.shape[0]) for c in crops]
        order = sorted(range(len(crops)), key=lambda i: ws[i])
        for b in range(0, len(order), self.batch):
            idx = order[b:b + self.batch]
            tw = max(ws[i] for i in idx)
            x = np.stack([self._prep(crops[i], tw) for i in idx])
            lg = self.sess.run(None, {self.name: x})[0]
            for k, i in enumerate(idx):
                l = lg[k][: max(1, int(round(lg.shape[1] * ws[i] / tw)))]   # 只看本行宽度对应的时间步
                e = np.exp(l - l.max(-1, keepdims=True))
                res[i] = ctc(e / e.sum(-1, keepdims=True), ["<blank>"] + list(VIE_VOCAB))
        return res


RTL_KEEP = re.compile(r"[a-zA-Z0-9 :*./%+\-,،٫\u0660-\u0669\u06F0-\u06F9]")


def rtl_logical(pred):
    """从右往左的文字（阿拉伯文）：PP-OCR 阿拉伯文模型按画面从左到右出字，整串倒过来才是阅读顺序；
    拉丁字母、数字（含阿拉伯-印度数字）、常见符号连成的一段本来就从左到右写，段内保持原序。
    和 PaddleOCR 的 pred_reverse 同一做法，多保留了阿拉伯-印度数字和千分号（D-010P）。App 里 Rtl.logical 照抄。"""
    out, cur = [], ""
    for c in pred:
        if not RTL_KEEP.match(c):
            if cur:
                out.append(cur)
            out.append(c)
            cur = ""
        else:
            cur += c
    if cur:
        out.append(cur)
    return "".join(out[::-1])


class PPRecognizer:
    def __init__(self, model_dir, threads=4, batch=8, flat=False, rtl=False):
        self.flat, self.rtl = flat, rtl
        self.sess = session(os.path.join(model_dir, "inference.onnx"), threads)
        self.inp = self.sess.get_inputs()[0].name
        y = yaml.safe_load(open(os.path.join(model_dir, "inference.yml")))
        chars = y["PostProcess"]["character_dict"]
        self.chars = ["<blank>"] + [str(c) for c in chars] + [" "]
        shp = y["PreProcess"]["transform_ops"]
        self.min_w = 320
        for op in shp:
            if "RecResizeImg" in op:
                self.min_w = op["RecResizeImg"]["image_shape"][2]
        self.batch = batch

    def __call__(self, crops):
        res = [None] * len(crops)
        order = sorted(range(len(crops)), key=lambda i: crops[i].shape[1] / crops[i].shape[0])
        for b in range(0, len(order), self.batch):
            idx = order[b:b + self.batch]
            max_r = max(max(crops[i].shape[1] / crops[i].shape[0] for i in idx), self.min_w / 48)
            W = int(math.ceil(48 * max_r))
            x = np.zeros((len(idx), 3, 48, W), np.float32)
            for k, i in enumerate(idx):
                c = crops[i]
                nw = min(W, int(math.ceil(48 * c.shape[1] / c.shape[0])))
                r = cv2.resize(c, (nw, 48))
                if self.flat:
                    r = flatten_crop(r)
                r = r.astype(np.float32) / 255.0
                x[k, :, :, :nw] = ((r - 0.5) / 0.5).transpose(2, 0, 1)
            prob = self.sess.run(None, {self.inp: x})[0]
            for k, i in enumerate(idx):
                res[i] = ctc(prob[k], self.chars)
                if self.rtl:
                    res[i] = (rtl_logical(res[i][0]), res[i][1])
        return res


def ctc(p, chars):
    ids = p.argmax(-1)
    conf = p.max(-1)
    out, sc, last = [], [], 0
    for t, i in enumerate(ids):
        if i != last and i != 0:
            out.append(chars[i] if i < len(chars) else "")
            sc.append(conf[t])
        last = i
    return "".join(out), float(np.mean(sc)) if sc else 0.0


class LaoRecognizer:
    def __init__(self, model_dir, threads=4, int8=True):
        import json
        self.sess = session(os.path.join(model_dir, "reader.int8.onnx" if int8 else "reader.onnx"), threads)
        self.chars = ["<blank>"] + json.load(open(os.path.join(model_dir, "chars.json"), encoding="utf-8"))

    def __call__(self, crops):
        out = []
        for c in crops:
            g = cv2.cvtColor(c, cv2.COLOR_RGB2GRAY)
            nw = max(16, round(g.shape[1] * 48 / g.shape[0]))
            a = cv2.resize(g, (nw, 48), interpolation=cv2.INTER_CUBIC).astype(np.float32) / 255
            a = np.clip(a - np.median(a), -1, 1).astype(np.float32)
            lg = self.sess.run(None, {"x": a[None, None]})[0][0]
            e = np.exp(lg - lg.max(-1, keepdims=True))
            out.append(ctc(e / e.sum(-1, keepdims=True), self.chars))
        return out


PUNCT_ONLY = re.compile(r"^[\s.:·…‥_\-]+$")
LEAD_RESIDUE = re.compile(r"^[.:·…‥_]+(?=\w)")
DEVA_DIGITS = str.maketrans("०१२३४५६७८९", "0123456789")


_JA = None


def ja_kanji(text):
    """日文：简体字改回日文写法（表在 App 的 ocr/JaKanji.kt，由 gen_ja_kanji.py 生成，两边同一份）"""
    global _JA
    if _JA is None:
        kt = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "java",
                          "com", "offlinetranslator", "app", "ocr", "JaKanji.kt")
        pairs = re.search(r'PAIRS = "([^"]*)"', open(kt, encoding="utf-8").read()).group(1)
        _JA = {pairs[i]: pairs[i + 1] for i in range(0, len(pairs) - 1, 2)}
    return "".join(_JA.get(c, c) for c in text)


def post_fix(text, lang):
    """识别后的小修正（App 里 OcrFix.apply 照抄）：
    - 整行只有点线/冒号/短横的碎片去掉（返回空，调用方丢掉这一行）；
    - 行首残留的点线/冒号（菜单点线被切开后粘在价格或菜名前）去掉；
    - 泰文：识别模型把 ฿ 认成 $（$ 紧跟数字时改回 ฿）；泰文、印地文不用英文句点（印地用 ।），字母后单个句点是点线残留，去掉（老挝文句末常用句点，不动）；
    - 印地文：天城文数字统一成阿拉伯数字（菜单价格实际多用阿拉伯数字，模型常混着出），र 紧跟数字是 ₹；
    - 日文：中日共用的识别模型常把 費/対/値 认成简体 费/对/值，查表改回日文写法（D-008P）。"""
    if PUNCT_ONLY.match(text):
        return ""  # 整行只有点线/冒号：点线被单独框出来的碎片
    t = LEAD_RESIDUE.sub("", text)
    if lang == "th":
        t = re.sub(r"\$(?=\d)", "฿", t)
    if lang == "ja":
        t = ja_kanji(t)
    if lang == "hi":
        t = t.translate(DEVA_DIGITS)
        t = re.sub(r"र(?=\d)", "₹", t)
    if lang in ("th", "hi"):
        lo, hi = {"th": (0x0E00, 0x0E7F), "hi": (0x0900, 0x097F)}[lang]
        if len(t) >= 2 and t[-1] == "." and lo <= ord(t[-2]) <= hi:
            t = t[:-1]
    return t


def percentile(vals, q):
    """和 numpy.percentile 默认（线性插值）一样；Kotlin 版照抄。"""
    a = sorted(vals)
    if not a:
        return 0.0
    pos = q / 100.0 * (len(a) - 1)
    lo = int(math.floor(pos))
    hi = min(lo + 1, len(a) - 1)
    return float(a[lo] + (a[hi] - a[lo]) * (pos - lo))


def aster_should_invert(gray):
    """gray: H×W 的 0..255 灰度（已缩到高 32）。深底浅字返回 True（AsterNet 说明里的极性判断）。"""
    h = len(gray)
    b = max(1, h // 6)
    border = [float(v) for r in list(gray[:b]) + list(gray[h - b:]) for v in r]
    center = [float(v) for r in (gray[b:h - b] if h > 2 * b else gray) for v in r]
    m = percentile(border, 50)
    d_bright = percentile(center, 90) - m
    d_dark = m - percentile(center, 10)
    return d_bright > d_dark and d_bright > 20


ASTER_MAX_W = 1024


def aster_cuts(ink, max_w=ASTER_MAX_W, lo=512, hi=1000):
    """超长行切段：每段从 start 起，在 [start+lo, start+hi) 里找墨最少的列（同样少取最左）切开。ink = 每列墨量。"""
    w = len(ink)
    parts, st = [], 0
    while w - st > max_w:
        win = ink[st + lo:st + hi]
        best = min(range(len(win)), key=lambda i: (win[i], i))
        cut = st + lo + best
        parts.append((st, cut))
        st = cut
    parts.append((st, w))
    return parts


class AsterRecognizer:
    def __init__(self, model_dir, threads=4):
        import json
        self.sess = session(os.path.join(model_dir, "asternet.onnx"), threads)
        self.chars = json.load(open(os.path.join(model_dir, "vocab.json"), encoding="utf-8"))["chars"]

    def _run(self, c):
        x = (c.astype(np.float32) / 255.0).transpose(2, 0, 1)[None]
        lp = self.sess.run(None, {"images": x})[0][:, 0]
        return ctc(np.exp(lp), self.chars)

    def __call__(self, crops):
        out = []
        for c in crops:
            nw = max(16, round(c.shape[1] * 32 / c.shape[0]))
            c = cv2.resize(c, (nw, 32), interpolation=cv2.INTER_LINEAR)
            g = cv2.cvtColor(c, cv2.COLOR_RGB2GRAY)
            if aster_should_invert(g.astype(np.float32).tolist()):
                c = 255 - c
                g = 255 - g
            ink = (255.0 - g.astype(np.float32)).sum(0).tolist()
            texts, scores = [], []
            for a, b in aster_cuts(ink):
                t, s = self._run(c[:, a:b])
                texts.append(t)
                scores.append(s)
            out.append((" ".join(t for t in texts if t).replace("  ", " "), float(np.mean(scores))))
        return out


class Pipeline:
    def __init__(self, det, rec, name=""):
        self.det, self.rec, self.name = det, rec, name

    def __call__(self, img_rgb):
        t0 = time.perf_counter()
        if os.environ.get("OCR_PRE") == "clahe":   # 实验：先做局部对比度均衡（暗、反光照片）
            lab = cv2.cvtColor(img_rgb, cv2.COLOR_RGB2LAB)
            lab[..., 0] = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8)).apply(lab[..., 0])
            img_rgb = cv2.cvtColor(lab, cv2.COLOR_LAB2RGB)
        quads = self.det(img_rgb)
        t1 = time.perf_counter()
        crops = [crop_line(img_rgb, q) for q in quads]
        texts = self.rec(crops) if crops else []
        t2 = time.perf_counter()
        lines = [{"quad": q.tolist(), "text": t, "score": s} for q, (t, s) in zip(quads, texts) if t.strip()]
        return lines, {"det_ms": (t1 - t0) * 1000, "rec_ms": (t2 - t1) * 1000, "n": len(quads)}


# ---- 译文底框贴字（↔ OcrCore.kt InkFit，12-31 用户“白色底…有点偏大会覆盖”） ----
INK_MIN_CONTRAST = 40
INK_PAD_PCT = 12
INK_WHITE = (255, 255, 255)
INK_BLACK = (0, 0, 0)


def _lum(rgb):
    rgb = np.asarray(rgb, np.int64)
    return (rgb[..., 0] * 299 + rgb[..., 1] * 587 + rgb[..., 2] * 114) // 1000


def ink_fit(rgb):
    """rgb：转正后的行小图 h×w×3（uint8）。返回 (top, bottom, left, right 比例, 背景 RGB, 字色 RGB) 或 None（找不到可靠笔画）。
    和 Kotlin InkFit.fit 逐步一致：外圈中位亮度当背景 → 偏差 95 分位 ≥40 才算有字 → 阈值 max(40, p95/2) →
    行/列笔画数过门槛的首尾 → 笔画高度 ×0.12+1 的边距；背景色 = 外圈里非笔画像素各通道中位，字色 = 笔画像素各通道中位。"""
    h, w = rgb.shape[:2]
    if w < 4 or h < 4:
        return None
    lum = _lum(rgb)
    border = np.concatenate([lum[0], lum[h - 1], lum[1:h - 1, 0], lum[1:h - 1, w - 1]]) if h > 2 else np.concatenate([lum[0], lum[h - 1]])
    bpx = np.concatenate([rgb[0], rgb[h - 1], rgb[1:h - 1, 0], rgb[1:h - 1, w - 1]]).astype(np.int64)
    bl = int(np.sort(border)[len(border) // 2])
    dev = np.abs(lum - bl)
    flat = np.sort(dev.ravel())
    n = h * w
    p95 = int(flat[min(n - 1, n * 95 // 100)])
    if p95 < INK_MIN_CONTRAST:
        return None
    thr = max(INK_MIN_CONTRAST, p95 // 2)
    ink = dev >= thr
    rows, cols = ink.sum(1), ink.sum(0)
    rmin, cmin = max(1, w * 2 // 100), max(1, h // 16)
    ry = np.nonzero(rows >= rmin)[0]
    cx = np.nonzero(cols >= cmin)[0]
    if len(ry) == 0 or len(cx) == 0:
        return None
    top, bottom, left, right = int(ry[0]), int(ry[-1]), int(cx[0]), int(cx[-1])
    ih = bottom - top + 1
    if ih * 4 < h or right - left + 1 < ih:
        return None
    pad = ih * INK_PAD_PCT // 100 + 1

    def med(a):
        a = np.sort(a, axis=0)
        return tuple(int(v) for v in a[len(a) // 2])

    bdev = np.abs(border - bl)
    bg = med(bpx[bdev < thr]) if (bdev < thr).any() else med(bpx)
    fg = med(rgb.reshape(-1, 3).astype(np.int64)[ink.ravel()])
    return (max(0, top - pad) / h, min(h, bottom + 1 + pad) / h, max(0, left - pad) / w, min(w, right + 1 + pad) / w, bg, fg)


def ink_apply(q, f):
    """按比例在原四边形（左上、右上、右下、左下）里取收紧后的四边形（双线性插值）"""
    q = np.asarray(q, np.float64)

    def at(u, v):
        t = q[0] + (q[1] - q[0]) * u
        b = q[3] + (q[2] - q[3]) * u
        return t + (b - t) * v
    t, b, l, r = f[:4]
    return np.array([at(l, t), at(r, t), at(r, b), at(l, b)])


INK_MIN_RATIO = 4.5


def ink_rel_lum(c):
    """WCAG 相对亮度（↔ InkFit.relLum），c = (r, g, b)"""
    def ch(v):
        x = v / 255.0
        return x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4
    return 0.2126 * ch(c[0]) + 0.7152 * ch(c[1]) + 0.0722 * ch(c[2])


def ink_ratio(a, b):
    la, lb = ink_rel_lum(a), ink_rel_lum(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)


def ink_text_color(bg, fg):
    """↔ InkFit.textColor：原字色对比度 ≥4.5:1 照用，否则近黑/白里挑对比度高的"""
    if ink_ratio(fg, bg) >= INK_MIN_RATIO:
        return tuple(fg)
    return INK_BLACK if ink_ratio(INK_BLACK, bg) >= ink_ratio(INK_WHITE, bg) else INK_WHITE


INK_BOLD_PUSH_MIN = 15
INK_BOLD_PUSH_STEP = 5
INK_BOLD_RATIO = 7.0


def ink_bold_colors(bg, fg):
    """↔ InkFit.boldColors：“醒目”样式。字纯白/纯黑，底色从原图底色往远离字色那边推，推到对比 ≥7:1 为止（至少 15%、每次加 5%），
    描边=字色 40% 不透明。返回 (底, 字, 描边 rgba)"""
    light = ink_rel_lum(ink_text_color(bg, fg)) > ink_rel_lum(bg)
    nt = INK_WHITE if light else INK_BLACK
    p = INK_BOLD_PUSH_MIN
    while True:
        if light:
            nb = tuple(int(c) * (100 - p) // 100 for c in bg)
        else:
            nb = tuple(int(c) + (255 - int(c)) * p // 100 for c in bg)
        if p >= 100 or ink_ratio(nt, nb) >= INK_BOLD_RATIO:
            break
        p += INK_BOLD_PUSH_STEP
    return nb, tuple(nt), tuple(nt) + (102,)
