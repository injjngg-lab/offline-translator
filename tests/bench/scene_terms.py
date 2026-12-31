"""场景术语表（普通对话用）——App mt/SceneTerms.kt 的对照实现，规则读同一个 assets/lexicon/scene_terms.json。"""
import json
import re
from pathlib import Path

import new_words  # noqa: E402  同目录

_CFG = json.loads((Path(__file__).resolve().parents[2] / "app/src/main/assets/lexicon/scene_terms.json").read_text(encoding="utf-8"))
_CTX = {k: re.compile(v, re.I) for k, v in _CFG["contexts"].items()}
# 场景模式（12-31）选了的场景：这些命名语境当作一直成立。默认空，和以前完全一样。与 SceneTerms.forcedContexts 一致
FORCED = set()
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
        if c_re is not None and r["context"] not in FORCED and not c_re.search(text):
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


# ---- N1（12-27）：快速档小模型不认术语表，机场 gate 译成“门”、connection 译成“连接”、passes 译成“通行证” ----
# App vnxTranslate：小模型译完先查“命中的场景术语译法在不在译文里”（规则的 accept 写可接受的别的说法）；
# 少了 → 把术语译法直接写进原文（mix）再让小模型翻一次；还少 → 交混元。没少的句子一个字不动（直接写进原文对每句都做反而弄坏 2 句）。
def _hit_rules(text, src, tgt):
    hits, taken = [], []
    for r, m_re, c_re in _RULES:
        if r["src"] != src or tgt not in r["target"]:
            continue
        if c_re is not None and r["context"] not in FORCED and not c_re.search(text):
            continue
        ms = [m for m in m_re.finditer(text) if not any(m.start() < e and s < m.end() for s, e in taken)]
        if ms:
            taken.extend((m.start(), m.end()) for m in ms)
            hits.append((r, ms))
    return hits


def missing(out, text, src, tgt):
    """命中了、译文里却没有对应译法（也没有 accept 里的说法）的场景术语，返回 [原文说法]"""
    miss = []
    low = out.lower()
    for r, ms in _hit_rules(text, src, tgt):
        want = r["target"][tgt]
        acc = (r.get("accept") or {}).get(tgt)
        if want.lower() in low or (acc and re.search(acc, out, re.I)):
            continue
        miss.append(ms[0].group(0).lower())
    return miss


def mix(text, src, tgt):
    """命中的场景术语在原文里全部换成目标语言译法（gate 12 → 登机口 12）；没命中原样返回"""
    spans = sorted((m.start(), m.end(), r["target"][tgt]) for r, ms in _hit_rules(text, src, tgt) for m in ms)
    if not spans:
        return text
    out, last = [], 0
    for a, b, t in spans:
        out.append(text[last:a])
        out.append(t)
        last = b
    out.append(text[last:])
    return "".join(out)
