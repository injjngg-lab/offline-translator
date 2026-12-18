"""“亲密程度”打分小模型（App 里 mt/IntimacyScorer.kt 的对照实现，两边必须逐句同分）。

每种语言一张权重表（app/src/main/assets/intimacy/<语言>.bin，2^18 个 int8）+ meta.json（缩放、偏置、校准分位数）。
句子 → 哈希特征 → 分数：
  1. 规整：NFC；小写；只留字母、数字、附加符号（Unicode 类别 L*、M*、Nd），其余换成空格；压掉多余空格。
     英语、越南语按词；其余语言（中日泰老挝）去掉空格按字符。
  2. 特征（每个只算一次）：
       按词的语言：词 "w:词"、相邻两词 "b:词 词"、词内字符 3–5 元 "c:…"（词两头加 < >）
       按字符的语言：字符 1–4 元 "1:字" "2:字字" …
     特征编号 = crc32(utf8) 的低 18 位。
  3. 原始分 = scale × Σ 权重[特征] / sqrt(特征数) + bias；
     校准分 = (原始分 − q2) / (q4 − q2)：q2 / q4 是普通句子里最高的 1% / 0.01% 的分数线，
     所以校准分 0 ≈ 百句里最像的那一句，1 ≈ 万句里最像的那一句；各语言同一把尺。
训练见 tests/bench/intimacy/train_ngram.py。
"""
import json
import math
import unicodedata
import zlib
from pathlib import Path

BITS = 18
MASK = (1 << BITS) - 1
WORD_LANGS = ("en", "vi")
ASSETS = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "assets" / "intimacy"


def norm(text, lang):
    t = unicodedata.normalize("NFC", text).lower()
    out = []
    for ch in t:
        c = unicodedata.category(ch)
        out.append(ch if c[0] in "LM" or c == "Nd" else " ")
    t = " ".join("".join(out).split())
    return t if lang in WORD_LANGS else t.replace(" ", "")


def feats(text, lang):
    """这句话的特征编号（去重、升序）。"""
    t = norm(text, lang)
    out = set()
    h = lambda s: zlib.crc32(s.encode("utf-8")) & MASK  # noqa: E731
    if lang in WORD_LANGS:
        ws = t.split()
        for i, w in enumerate(ws):
            out.add(h("w:" + w))
            if i + 1 < len(ws):
                out.add(h("b:" + w + " " + ws[i + 1]))
            p = "<" + w + ">"
            for n in (3, 4, 5):
                for j in range(len(p) - n + 1):
                    out.add(h("c:" + p[j:j + n]))
    else:
        for n in (1, 2, 3, 4):
            for j in range(len(t) - n + 1):
                out.add(h(str(n) + ":" + t[j:j + n]))
    return sorted(out)


_META = None
_W = {}


def meta():
    global _META
    if _META is None:
        p = ASSETS / "meta.json"
        _META = json.loads(p.read_text(encoding="utf-8")) if p.exists() else {"langs": {}}
    return _META


def available(lang):
    return lang in meta()["langs"]


def _weights(lang):
    if lang not in _W:
        b = (ASSETS / f"{lang}.bin").read_bytes()
        assert len(b) == 1 << BITS
        _W[lang] = memoryview(b).cast("b")
    return _W[lang]


def raw(text, lang):
    m = meta()["langs"][lang]
    f = feats(text, lang)
    if not f:
        return m["bias"]
    w = _weights(lang)
    return m["scale"] * sum(w[i] for i in f) / math.sqrt(len(f)) + m["bias"]


def score(text, lang):
    """校准分；这种语言没有模型时返回 None。"""
    if not available(lang):
        return None
    m = meta()["langs"][lang]
    return (raw(text, lang) - m["q2"]) / (m["q4"] - m["q2"])
