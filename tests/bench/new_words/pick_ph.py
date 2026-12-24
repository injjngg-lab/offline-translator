"""D-008W：按实测给每个新词、每个目标语言定快模型用哪种做法，写 tests/bench/new_words/ph.json（build.py 合进词表的 ph 字段）。
- 混写（vnx_mix）：直接把译法换进原文，快模型常再改写一遍（团播→群组直播）；
- 占位符（vnx_ph）：换成 Z1…，译完换回，词保得住；但动词、整句俚语会变得不通顺，占位符偶尔丢。
规则：占位符比混写多翻对、整句 chrF 不比混写低超过 SLACK、占位符没有丢过半，才用占位符；其余照旧混写。
“留一句验证”：每条例句的做法只用同一词条的其他例句来定，再看这一句——防止照着例句挑出来的数字虚高。
中→日韩泰越没有参考译文、算不了 chrF，另外要求是名词（zh_nouns.json：分词词性 + 人工增删），动词和整句俚语不用。
方向整体要“留一句验证”翻对更多、chrF 不降才开（12-24：中→英混写已有 78%，chrF 反而降，不开）。
用法：python3 pick_ph.py 逐条结果.jsonl...（new-words-eval 的 results-new-words.jsonl） [--write]
"""
import json
import sys
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
SLACK = 2.0


# 直播行业名词：例句只有一两句，恰好翻对不代表稳（真机 b62bc61 和私有回放里照样被改写：打赏榜→奖励榜、补光灯→照明设备），一律用占位符
ALWAYS = {i: ["zh"] for i in ("en-tuanbo", "en-tuanbo-room", "en-group-livestream", "en-live-room", "en-room-live", "en-tipping-leaderboard",
                              "en-leaderboard-live", "en-ring-light", "en-scam-compound", "en-northern-myanmar", "en-big-tipper", "en-bot-traffic", "en-influencer")}
# 指人的词（主播）换占位符后句子会怪（“一只雄性主播”“主播球员”）：照旧混写，译错成“主持人”的由词条 mis 改回（new_words.fix_copied）；
# 公会、机构、抖音、MCN、虚拟礼物、PK 混写在整段回放里已经稳，不强制
NEVER = {"en-streamer", "en-live-host"}
ZH_NOUNS = set(json.loads((HERE / "zh_nouns.json").read_text(encoding="utf-8")))


def use_ph(entry, rs, slack=SLACK):
    """rs = [(mix 结果, ph 结果)]"""
    if not rs or rs[0][0]["chrf"] is None and entry not in ZH_NOUNS:
        return False
    hm, hp = (sum(bool(r[k]["hit"]) for r in rs) for k in (0, 1))
    cm, cp = (sum(r[k]["chrf"] or 0 for r in rs) / len(rs) for k in (0, 1))
    return hp > hm and cp >= cm - slack and 2 * sum(bool(r[1]["lost"]) for r in rs) <= len(rs)


def main():
    files = [a for a in sys.argv[1:] if not a.startswith("--")]
    cases = {c["id"]: c for c in map(json.loads, (HERE.parents[1] / "new_words/cases.jsonl").read_text(encoding="utf-8").splitlines())}
    got = defaultdict(dict)
    for f in files:
        for r in map(json.loads, open(f, encoding="utf-8")):
            got[r["id"]][r["cfg"]] = r
    by = defaultdict(list)
    for i, r in got.items():
        if {"vnx_mix", "vnx_ph"} <= r.keys() and i in cases:
            by[(cases[i]["entry"], r["vnx_mix"]["d"])].append((r["vnx_mix"], r["vnx_ph"]))
    avg = lambda v: sum(v) / max(1, len(v))
    good = set()
    print("方向 | 句数 | 混写 翻对/chrF | 全占位符 | 留一句验证（只看有 2 句以上的） | 同批混写 | 选中占比")
    for d in sorted({k[1] for k in by}):
        rows = [(k[0], v) for k, v in by.items() if k[1] == d]
        al = [p for _, v in rows for p in v]
        loo = [(p, use_ph(e, [q for q in v if q is not p])) for e, v in rows if len(v) > 1 for p in v]
        st = lambda xs: f"{100 * avg([bool(x['hit']) for x in xs]):.1f}% / {avg([x['chrf'] or 0 for x in xs]):.2f}"
        pick, base = [p[u] for p, u in loo], [p[0] for p, _ in loo]
        ok = bool(loo) and avg([x["hit"] for x in pick]) > avg([x["hit"] for x in base]) + 0.01 and avg([x["chrf"] or 0 for x in pick]) >= avg([x["chrf"] or 0 for x in base]) - 0.1
        if ok:
            good.add(d)
        print(f"{d} | {len(al)} | {st([p[0] for p in al])} | {st([p[1] for p in al])} | {st(pick)} | {st(base)} | {100 * avg([u for _, u in loo]):.0f}% {'用' if ok else '不用'}")
    out = defaultdict(list)
    for (e, d), v in sorted(by.items()):
        if d in good and e not in NEVER and use_ph(e, v):
            out[e].append(d.split("-")[1])
    for e, ds in ALWAYS.items():
        out[e] = sorted(set(out[e]) | set(ds))
    print(f"用占位符的词条 {len(out)}，词条×方向 {sum(map(len, out.values()))}")
    if "--write" in sys.argv:
        (HERE / "ph.json").write_text(json.dumps(out, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")


main()
