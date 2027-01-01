"""App mt/EndPunct.kt 的对照实现（逐字一致）：原文句末有 。！？.!? 而译文没有句末标点时补上（66eb58f 真机中文包，12-31）。"""
import unicodedata

QUESTION = "?？؟"
EXCLAIM = "!！"
PERIOD = "。.．।۔"
CLOSE = "\"'”’」』）)"


def fix(src, out, tgt):
    if tgt in ("th", "lo"):
        return out
    s = src.rstrip()
    while s and (s[-1].isspace() or s[-1] in CLOSE):
        s = s[:-1]
    t = out.rstrip()
    if not s or not t:
        return out
    if s.endswith("..") or s.endswith("…"):
        return out
    c = s[-1]
    if c in QUESTION:
        kind = "?"
    elif c in EXCLAIM:
        kind = "!"
    elif c in PERIOD:
        kind = "."
    else:
        return out
    if unicodedata.category(t[-1])[0] not in "LNM":   # 文字、数字，或印地文等的元音符号
        return out
    if tgt in ("zh", "ja"):
        mark = {"?": "？", "!": "！"}.get(kind, "。")
    elif tgt in ("hi", "bn"):
        mark = "।" if kind == "." else kind
    elif tgt in ("ar", "fa"):
        mark = "؟" if kind == "?" else kind
    elif tgt == "ur":
        mark = {".": "۔", "?": "؟"}.get(kind, kind)
    else:
        mark = kind
    return t + mark
