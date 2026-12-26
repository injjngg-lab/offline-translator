"""D-009W：交叉评审后删掉的词条（tests/bench/lexicon_removed.json），各词表构建脚本照这份跳过对应写法，防止以后扩词表时又加回来。

每条：list（哪张词表）、d（翻译方向）、form（原文写法）、to（原来的译法）、why（为什么删）、bad（出错的句子：原文、带词表、不带词表）。
专名和新词按“原文写法”整条不认（同一写法换个目标语言也会被误认）；成人词表只去掉这个方向的这条译法（识别成人语境不受影响）。
"""
import json
from pathlib import Path

FILE = Path(__file__).resolve().parent / "lexicon_removed.json"


def load():
    return json.loads(FILE.read_text(encoding="utf-8")) if FILE.exists() else []


def forms(lst):
    """{(原文语言, 小写写法)}：这张词表里不再认的写法"""
    return {(r["d"].split("-")[0], r["form"].lower()) for r in load() if r["list"] == lst}


def pairs(lst):
    """{方向: [[写法, 译法], ...]}：只在这个方向去掉的译法"""
    out = {}
    for r in load():
        if r["list"] == lst:
            out.setdefault(r["d"], []).append([r["form"].lower(), r["to"]])
    return out
