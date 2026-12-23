"""场景术语表（普通对话用）——App mt/SceneTerms.kt 的对照实现，规则读同一个 assets/lexicon/scene_terms.json。"""
import json
import re
from pathlib import Path

import new_words  # noqa: E402  同目录

_CFG = json.loads((Path(__file__).resolve().parents[2] / "app/src/main/assets/lexicon/scene_terms.json").read_text(encoding="utf-8"))
_CTX = {k: re.compile(v, re.I) for k, v in _CFG["contexts"].items()}
_RULES = []
for r in _CFG["rules"]:
    ctx = r["context"]
    _RULES.append((r, re.compile(r["match"], re.I), _CTX.get(ctx) or (re.compile(ctx, re.I) if ctx else None)))


def lookup(text, src, tgt):
    """返回 [(原文说法, 译法)]：每条规则最多一次，按表里的顺序；同一处文字只给第一条命中的规则（长说法排前面）。"""
    found, taken = [], []
    for r, m_re, c_re in _RULES:
        if r["src"] != src or tgt not in r["target"]:
            continue
        if c_re is not None and not c_re.search(text):
            continue
        for m in m_re.finditer(text):
            if any(m.start() < e and s < m.end() for s, e in taken):
                continue
            taken.append((m.start(), m.end()))
            found.append((m.group(0).lower(), r["target"][tgt]))
            break
    return found


def merge(terms, text, src, tgt, limit, intimate=False):
    """词表命中在前，场景术语补在后面，总数不超过 limit，同一说法不重复；最后再补新词表（new_words.merge，另算最多 4 条；
    intimate = 亲密模式开着，才带成人向新词）。"""
    return new_words.merge(_merge_scene(terms, text, src, tgt, limit), text, src, tgt, intimate)


def _merge_scene(terms, text, src, tgt, limit):
    out = list(terms)
    seen = {a.lower() for a, _ in out}
    for a, b in lookup(text, src, tgt):
        if len(out) >= limit:
            break
        if a not in seen:
            out.append((a, b))
            seen.add(a)
    return out
