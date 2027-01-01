#!/usr/bin/env python3
"""I3（12-27，用户同意清单第五轮“分下去”）：英语快速档吵时用 Cohere（Nano/2B）识别的段，让 VoxNexus 小模型再听一遍，
两边听出来的词对不上（按主模型的词算，最长公共子序列占比 < MIN_AGREE），多半是背景人声/电视被编成了通顺英文 → 当没听清。
App 对照实现：app/src/main/java/com/offlinetranslator/app/asr/EnGhost.kt（镜像 enghost，逐条一致见 EnGhostTest）。

用法：
  python3 tests/bench/en_ghost.py --gen                 # 写 app/src/test/resources/en_ghost_expected.json
  python3 tests/bench/en_ghost.py --eval 结果.jsonl …    # 每行 {cond, ref, nano, vnx}：按条件报标出比例、好句误标
"""
import json
import re
import sys
from pathlib import Path

MIN_AGREE = 0.3
WORD = re.compile(r"[a-z0-9']+")


def words(s):
    """小写英文词；连着重复的只留一个（“No, no, no.”和“No.”算对上）"""
    out = []
    for w in WORD.findall(s.lower()):
        if not out or out[-1] != w:
            out.append(w)
    return out


def lcs(a, b):
    if not a or not b:
        return 0
    prev = [0] * (len(b) + 1)
    for x in a:
        cur = [0]
        for j, y in enumerate(b):
            cur.append(prev[j] + 1 if x == y else max(prev[j + 1], cur[j]))
        prev = cur
    return prev[-1]


def agree(main, check):
    a = words(main)
    if not a:
        return 1.0
    return lcs(a, words(check)) / len(a)


def ghost(main, check):
    return agree(main, check) < MIN_AGREE


def says_english(lid):
    """SenseVoice 的语种标签（“<|en|>”这种）是不是英语"""
    return lid is not None and re.sub(r"[<|>]", "", lid).strip().lower() == "en"


def ghost2(main, check, lid):
    """D-028E：两边对不上、而且 SenseVoice 明确判成别的语言或“没有人声”才当没听清；lid=None（没判出来）拿不准 → 留下"""
    return agree(main, check) < MIN_AGREE and lid is not None and not says_english(lid)


CASES = [
    ("Wikipedia promising new world in vain.", "Social media process people."),
    ("I'm a professional broadcast gamer.", "I pay professional broadcast again."),
    ("Figure that out.", "So figure that out."),
    ("It's just a massive, relentless digital ecosystem.", "It's just a massive, relentless digital ecosystem."),
    ("Exactly.", ""),
    ("", "hello there"),
    ("So the poor guy starts going like 5 a.m. every day.", "So poor guy."),
    ("Yeah, it's a huge leap.", "Yeah, it's a huge thing."),
    ("Thank you very much!", "Thank you very much."),
    ("No, no, no, no.", "No."),
    ("The only people watching were like friends and family.", "Young, highly streamers."),
]

# D-028E：带 SenseVoice 语种标签的（12-29 真机 92d7847 小声外放：小模型认不出、SenseVoice 判英语 → 留下；背景中文 → 照旧拦）
LID_CASES = [
    ("She quit because her managers were actively pressuring her.", "", "<|en|>"),
    ("Suggested private photos of herself.", "suggested a result.", "<|en|>"),
    ("Okay, let me get the time. Let me get the time.", "", "<|zh|>"),
    ("The big screen is on.", "", "<|zh|>"),
    ("Wikipedia promising new world in vain.", "Social media process people.", None),
    ("Figure that out.", "So figure that out.", "<|zh|>"),
    ("I was about to say something.", "", "<|EN|>"),
    ("Thank you for watching.", "", "<|nospeech|>"),
]


def gen():
    out = {"MIN_AGREE": MIN_AGREE, "cases": [{"main": m, "check": c, "agree": round(agree(m, c), 6), "ghost": ghost(m, c)}
                                             for m, c in CASES],
           "lid_cases": [{"main": m, "check": c, "lid": l, "english": says_english(l), "ghost": ghost2(m, c, l)} for m, c, l in LID_CASES]}
    p = Path(__file__).resolve().parents[2] / "app/src/test/resources/en_ghost_expected.json"
    p.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print("写好", p.name, len(CASES) + len(LID_CASES), "条")


def wer(r, h):
    r, h = words(r), words(h)
    d = list(range(len(h) + 1))
    for i in range(1, len(r) + 1):
        p = d[:]; d[0] = i
        for j in range(1, len(h) + 1):
            d[j] = min(p[j] + 1, d[j - 1] + 1, p[j - 1] + (r[i - 1] != h[j - 1]))
    return d[-1] / max(1, len(r))


def evaluate(files, th=MIN_AGREE):
    from collections import defaultdict
    by = defaultdict(list)
    for f in files:
        for ln in open(f, encoding="utf-8"):
            r = json.loads(ln)
            by[r["cond"]].append(r)
    for c, rs in sorted(by.items()):
        has = [r for r in rs if words(r["nano"])]
        fl = [r for r in has if agree(r["nano"], r["vnx"]) < th]
        line = f"{c}: 段 {len(rs)}，Nano 出了字 {len(has)}，标没听清 {len(fl)}（{100 * len(fl) / max(1, len(has)):.1f}%）"
        if any(r.get("ref") for r in rs):
            good = [r for r in has if wer(r["ref"], r["nano"]) <= 0.2]
            bad = [r for r in has if wer(r["ref"], r["nano"]) >= 0.6]
            line += (f"；Nano 好句（词错≤20%）误标 {sum(agree(r['nano'], r['vnx']) < th for r in good)}/{len(good)}"
                     f"，烂句（≥60%）标出 {sum(agree(r['nano'], r['vnx']) < th for r in bad)}/{len(bad)}")
        print(line)


if __name__ == "__main__":
    if sys.argv[1:2] == ["--gen"]:
        gen()
    elif sys.argv[1:2] == ["--eval"]:
        th = MIN_AGREE
        args = sys.argv[2:]
        if args[:1] == ["--th"]:
            th, args = float(args[1]), args[2:]
        evaluate(args, th)
