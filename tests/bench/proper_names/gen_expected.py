"""生成 app/src/test/resources/proper_names_expected.json：专名词表对照实现（tests/bench/proper_names.py）逐句的结果，
ProperNamesTest 拿 App 的 ProperNames.kt 逐句核对（G-mirror）。改了词表、匹配规则或测试句后重跑：
  python3 tests/bench/proper_names/gen_expected.py
"""
import glob
import json
import random
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
sys.path.insert(0, str(ROOT / "tests/adult_dialogue"))
import proper_names as pn   # noqa: E402
import prompts   # noqa: E402

EDGE = [
    ("zh", "上海南站怎么走？"), ("zh", "故宫离天坛远吗？我想先去故宫。"), ("zh", "“故宫”人多吗"), ("zh", "我在中心医院上班。"),
    ("zh", "这个花园很漂亮。"), ("zh", "你喜欢李秀英吗？"), ("zh", "故宫"), ("zh", "张伟昨天去了西安，又去了乌鲁木齐。"),
    ("en", "Let's visit the Forbidden City tomorrow."), ("en", "Nice to meet you."), ("en", "I live in Nice now."),
    ("en", "Have you been to the White House?"), ("en", "We stayed in a white house."), ("en", "Reading is fun."),
    ("en", "I met Taylor Swift's mom in Sydney."), ("en", "Georgia is beautiful."), ("en", "Turkey is a big country, we ate turkey."),
    ("en", "I took a train from Shanghai to Suzhou."), ("en", "Z1 is a code, visit Beijing."), ("en", "Visit SÃO PAULO and São Paulo and Sao Paulo."),
    ("en", "the forbidden city is huge. The Forbidden City is huge."), ("en", "He works at Apple. Apple pie is nice."),
    ("en", "We went to Xi'an, Xi’an and Xian."), ("en", "I love New York-style pizza in New York."),
]
FIX = [
    ("Let's go to The Forbidden City tomorrow.", ["The Forbidden City"], "zh", "en"),
    ("Let's go to The Forbidden City tomorrow. The Forbidden City is big.", ["the Forbidden City"], "zh", "en"),
    ("We visited the Bund, The Bund was crowded.", ["the Bund"], "zh", "en"),
    ("明天我们去 Z1 吧。", [("Z1", "故宫")], "en", "zh"),
    ("我在Z1和Z2之间。Z10不变", [("Z1", "北京"), ("Z2", "上海")], "en", "zh"),
    ("明天我们去吧。", [("Z1", "故宫")], "en", "zh"),
]
PARTIAL = [("明天我们去Z", [("Z1", "故宫")]), ("明天我们去Z1", [("Z1", "故宫")]), ("明天我们去Z1吧，Z", [("Z1", "故宫")]), ("Z1和Z2", [("Z1", "北京"), ("Z2", "上海")])]


def fix_partial(part, ins):
    import re
    for ph, t in ins:
        part = re.sub(ph + r"(?![0-9])", t, part)
    return re.sub(r"\s*(?<![A-Za-z0-9])Z[0-9]*$", "", part)


def main():
    rnd = random.Random(7)
    P = pn.shared()
    sents = list(EDGE)
    for d, lang in (("zh-en", "zh"), ("en-zh", "en")):
        for l in (ROOT / "tests/mt_big/gen" / d / "normal-names.jsonl").read_text(encoding="utf-8").splitlines():
            sents.append((lang, json.loads(l)["src"]))
        subs = [json.loads(l)["src"] for l in (ROOT / "tests/mt_big/subs" / f"{d}.normal.jsonl").read_text(encoding="utf-8").splitlines() if l.strip()]
        sents += [(lang, s) for s in rnd.sample(subs, 400)]
    cases = []
    for lang, s in sents:
        tgt = "en" if lang == "zh" else "zh"
        m, ins = P.mix(s, lang, tgt)
        c = {"src": lang, "text": s, "mixed": m, "inserted": [list(x) if isinstance(x, tuple) else ["", x] for x in ins]}
        if lang == "en":
            c["covered"] = P.covered_caps(s)
            c["unlisted"] = prompts.en_has_unlisted_name(s)
        cases.append(c)
    fixes = []
    for out, ins, s, t in FIX:
        got = pn.fix_output(out, ins, s, t)
        fixes.append({"out": out, "inserted": [list(x) if isinstance(x, tuple) else ["", x] for x in ins], "src": s, "tgt": t, "fixed": got})
    partial = [{"part": p, "inserted": [list(x) for x in ins], "fixed": fix_partial(p, ins)} for p, ins in PARTIAL]
    out = {"version": P.version, "cases": cases, "fix": fixes, "partial": partial}
    p = ROOT / "app/src/test/resources/proper_names_expected.json"
    p.write_text(json.dumps(out, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
    print(len(cases), "句 →", p.relative_to(ROOT))


main()
