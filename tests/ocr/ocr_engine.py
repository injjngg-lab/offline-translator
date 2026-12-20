"""拍照翻译的离线文字识别（Python 对照实现；App 里 Kotlin 版 ocr/OcrEngine.kt 照同样的步骤做）。

流程：检测文字行（PP-OCR DB 检测）→ 按四边形裁出每行、竖的转正 → 按文字类型选识别模型（CTC）→ 行列表。
识别模型：
  ppocr    —— PaddleOCR 的识别模型（v5 各文字版、v6 多语一体版），inference.yml 里带字表
  lao      —— champaai-lao-ocr（老挝文专用，灰度、高 48、减中位数）
"""
import math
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


class PPRecognizer:
    def __init__(self, model_dir, threads=4, batch=8):
        self.sess = session(os.path.join(model_dir, "inference.onnx"), threads)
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
                r = cv2.resize(c, (nw, 48)).astype(np.float32) / 255.0
                x[k, :, :, :nw] = ((r - 0.5) / 0.5).transpose(2, 0, 1)
            prob = self.sess.run(None, {"x": x})[0]
            for k, i in enumerate(idx):
                res[i] = ctc(prob[k], self.chars)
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


class Pipeline:
    def __init__(self, det, rec, name=""):
        self.det, self.rec, self.name = det, rec, name

    def __call__(self, img_rgb):
        t0 = time.perf_counter()
        quads = self.det(img_rgb)
        t1 = time.perf_counter()
        crops = [crop_line(img_rgb, q) for q in quads]
        texts = self.rec(crops) if crops else []
        t2 = time.perf_counter()
        lines = [{"quad": q.tolist(), "text": t, "score": s} for q, (t, s) in zip(quads, texts) if t.strip()]
        return lines, {"det_ms": (t1 - t0) * 1000, "rec_ms": (t2 - t1) * 1000, "n": len(quads)}
