"""按 App 的模型包目录（release model-mirror 里的 ocr-det-v6s、ocr-rec-* 解开后：model.onnx + keys.txt + meta.json）
搭出和 App 同配置的识别流程（检测阈值取 meta.json，和 ocr/OcrEngine.kt 一样），给取景模拟量尺 live_sim.py、拍照计时用。

  python3 app_packs.py --packs <解开的模型包目录> --lang zh <图片>
"""
import json
import os
import sys

import onnxruntime as ort

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ocr_engine as E  # noqa: E402

REC_PACK = {"th": "ocr-rec-th", "ko": "ocr-rec-ko", "hi": "ocr-rec-hi", "lo": "ocr-rec-lo", "vi": "ocr-rec-vi",
            "ar": "ocr-rec-ar", "ru": "ocr-rec-ru", "fa": "ocr-rec-ar", "ur": "ocr-rec-ar"}
ALT_PACK = {"th": "ocr-rec-th2", "ko": "ocr-rec-ko2", "vi": "ocr-rec-vi2"}
PAIR_SKIP = 0.98   # 同 OcrEngine.PAIR_SKIP


def _meta(d):
    try:
        return json.load(open(os.path.join(d, "meta.json")))
    except OSError:
        return {}


class AppDetector(E.Detector):
    def __init__(self, d, side=1280, threads=4):  # noqa: super 不调：模型文件名和阈值来源不同
        self.sess = E.session(os.path.join(d, "model.onnx"), threads)
        m = _meta(d)
        self.thresh, self.box_thresh, self.unclip = m.get("thresh", 0.3), m.get("box_thresh", 0.6), m.get("unclip", 1.5)
        self.side = side


def _chars(d, kind):
    ch = ["<blank>"] + open(os.path.join(d, "keys.txt"), encoding="utf-8").read().split("\n")
    if ch[-1] == "":
        ch.pop()
    if kind == "pp":
        ch.append(" ")
    return ch


class AppPP(E.PPRecognizer):
    def __init__(self, d, threads=4, batch=8):  # noqa
        m = _meta(d)
        self.flat, self.rtl = bool(m.get("flatten")), bool(m.get("rtl"))
        self.sess = E.session(os.path.join(d, "model.onnx"), threads)
        self.inp = self.sess.get_inputs()[0].name
        self.chars = _chars(d, "pp")
        self.min_w = m.get("min_w", 320)
        self.batch = batch


class AppLao(E.LaoRecognizer):
    def __init__(self, d, threads=4):  # noqa
        self.sess = E.session(os.path.join(d, "model.onnx"), threads)
        self.chars = _chars(d, "lao")


class AppAster(E.AsterRecognizer):
    def __init__(self, d, threads=4):  # noqa
        self.sess = E.session(os.path.join(d, "model.onnx"), threads)
        self.chars = _chars(d, "aster")


def rec_for(d, threads=4):
    k = _meta(d).get("kind", "pp")
    if k == "lao":
        return AppLao(d, threads)
    if k == "aster":
        return AppAster(d, threads)
    if k == "vie":
        return E.VieRecognizer(os.path.join(d, "model.onnx"), threads)
    return AppPP(d, threads)


def pipeline(packs, lang, threads=4, side=1280):
    det = AppDetector(os.path.join(packs, "ocr-det-v6s"), side, threads)
    rec = rec_for(os.path.join(packs, REC_PACK.get(lang, "ocr-rec-v6")), threads)
    if lang in ALT_PACK and os.path.isdir(os.path.join(packs, ALT_PACK[lang])):
        rec = E.PairRecognizer(rec, rec_for(os.path.join(packs, ALT_PACK[lang]), threads), skip=PAIR_SKIP)
    return E.Pipeline(det, rec, lang)


if __name__ == "__main__":
    import argparse

    import cv2
    ap = argparse.ArgumentParser()
    ap.add_argument("--packs", required=True)
    ap.add_argument("--lang", default="zh")
    ap.add_argument("img")
    a = ap.parse_args()
    ort.set_default_logger_severity(3)
    p = pipeline(a.packs, a.lang)
    img = cv2.cvtColor(cv2.imread(a.img), cv2.COLOR_BGR2RGB)
    lines, t = p(img)
    print(t)
    for ln in lines:
        print(round(ln["score"], 3), ln["text"])
