"""成人/性话题多语词表（lexicon/adult_lexicon.json，由 lexicon/build.py 从各语言词表合并而来）。

两个用途：
1. 识别热词：hotwords(lang) 给出可触发的说法（不带 ~）；core=True 只取每个意思的前两个，给识别模型用的小集合。
2. 翻译术语表：glossary(原文, 源语言, 目标语言) → [(原文里的说法, 目标语言首选译法)]，按混元翻译模型官方的
   术语干预格式放进提示词。匹配规则（App 里要照做）：
   - 小写；先把 blockers 里的普通词抹成空格；
   - 英语/越南语按整词匹配：把非字母数字换成空格，两边补空格，查 " 说法 " 是否在里面；
   - 中日泰韩按子串匹配（其中纯拉丁字母的说法如 NTR、AV 按整词匹配）；
   - 最长的说法优先，同一个意思只取一次，命中后把那段抹掉，最多 6 条。
环境变量 LEX=v1 时改用第一版 57 个意思的小词表（对比用）。
"""
import json
import os
import re
from pathlib import Path

if os.environ.get("LEX") == "v1":
    from adult_lexicon_v1 import LANGS, glossary, hotwords  # noqa: F401
else:
    _D = json.loads((Path(__file__).resolve().parent / "lexicon" / "adult_lexicon.json").read_text(encoding="utf-8"))
    LANGS = tuple(_D["langs"])
    WORD_LANGS = {"en", "vi"}
    _BLOCK = {l: sorted((w.lower() for w in ws), key=len, reverse=True) for l, ws in _D.get("blockers", {}).items()}
    _INDEX = {}  # lang -> [(form_lower, concept)] 长的在前
    for _c in _D["concepts"]:
        for _l, _forms in _c["forms"].items():
            for _f in _forms:
                if not _f.startswith("~"):
                    _INDEX.setdefault(_l, []).append((_f.lower(), _c))
    for _l in _INDEX:
        _INDEX[_l].sort(key=lambda x: -len(x[0]))

    def _prep(text, lang):
        t = text.lower()
        for b in _BLOCK.get(lang, []):
            t = t.replace(b, " " * len(b))
        if lang in WORD_LANGS:
            t = " " + re.sub(r"[^\w]+", " ", t) + " "
        return t

    def hotwords(lang, core=False):
        seen, out = set(), []
        for c in _D["concepts"]:
            n = 0
            for f in c["forms"].get(lang, []):
                if f.startswith("~"):
                    continue
                if core and n >= 2:
                    break
                n += 1
                if f.lower() not in seen:
                    seen.add(f.lower())
                    out.append(f)
        return out

    def glossary(text, src, tgt, limit=6):
        t = _prep(text, src)
        found, used = [], set()
        for f, c in _INDEX.get(src, []):
            if c["id"] in used or tgt not in c["target"]:
                continue
            key = f" {f} " if src in WORD_LANGS else f
            if src not in WORD_LANGS and f.isascii():
                # 中日泰韩里的拉丁字母说法（NTR、BJ、AV）要整词匹配，免得命中 Sintra 这种词的一部分
                m = re.search(r"(?<![a-z0-9])" + re.escape(f) + r"(?![a-z0-9])", t)
                if not m:
                    continue
                found.append((f, c["target"][tgt]))
                used.add(c["id"])
                t = t[:m.start()] + " " * len(f) + t[m.end():]
                if len(found) >= limit:
                    break
                continue
            if key in t:
                found.append((f, c["target"][tgt]))
                used.add(c["id"])
                t = t.replace(key, " " * len(key) if src not in WORD_LANGS else "  ")
                if len(found) >= limit:
                    break
        return found
