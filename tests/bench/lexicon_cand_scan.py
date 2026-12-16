#!/usr/bin/env python3
"""给词表补“完整说法”之前，先看候选说法在普通句子库上会多触发多少句、在调规则用的亲密台词里多认出多少句。

为什么要这个工具：自动从语料挖说法试过不行（片段太碎，见 roadmap 第四节）；人工按场景补又怕带偏普通话。
所以每条候选先过一遍句子库，命中的句子逐条看，干净的才进 build.py。

候选文件（JSON）：
  {"trigger":  ["go down on you", ...],              # 想当“只触发、不给译法”的明确床上话（单凭它就进入成人语境）
   "evidence": {"姿势": ["from behind", ...], ...}}   # 想当“证据”的说法，按意思分组；一句里凑齐两处不同组的证据才算成人话

用法：python3 tests/bench/lexicon_cand_scan.py 候选.json 语言 句子库.txt [每条最多列几句=4] [--missed 列出还没进入的台词]
  句子库：一行一句的普通文本（OpenSubtitles 影视字幕等，见 lexicon_everyday_scan.py 的说明）。字幕里本来就有成人台词，
  所以“多触发”的句子要人看：是真的床上话就没事，是普通话就把这条候选删掉或改成更长的说法。
输出：每条候选多触发的句数（每 10 万句几句）和例句；调规则用的亲密台词（不含封存的盲测台词）里多认出哪些句。
"""
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE), str(HERE.parent / "adult_dialogue")]
import adult_lexicon as L  # noqa: E402
import dialogue_entry as de  # noqa: E402


def matcher(forms, lang):
    """和词表同样的匹配规则（_norm_form / _hit），返回 f(预处理后的句子) -> 命中的第一条说法或 None"""
    norm = [(L._norm_form(f, lang), f) for f in forms]
    norm = [(n, f) for n, f in norm if n]

    def hit(t):
        for n, f in norm:
            if L._hit(t, n, lang):
                return f
        return None
    return hit


def main():
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    cand = json.load(open(sys.argv[1], encoding="utf-8"))
    lang, corpus = sys.argv[2], Path(sys.argv[3])
    show = int(sys.argv[4]) if len(sys.argv) > 4 and sys.argv[4].isdigit() else 4
    # 已经在词表里的不重复算：本来就是明确床上话的触发候选、本来就能当证据的证据候选，都先去掉并提示
    dup_t = [f for f in cand.get("trigger", []) if L.is_adult(f, lang)]
    dup_e = [f for fs in cand.get("evidence", {}).values() for f in fs if L.evidence(f, lang) >= 1 or L.is_adult(f, lang)]
    if dup_t or dup_e:
        print(f"（词表里已经有、这次不算的：触发 {dup_t}；证据 {dup_e}）")
    cand = {"trigger": [f for f in cand.get("trigger", []) if f not in dup_t],
            "evidence": {g: [f for f in fs if f not in dup_e] for g, fs in cand.get("evidence", {}).items()}}
    trig = matcher(cand.get("trigger", []), lang)
    groups = {g: matcher(fs, lang) for g, fs in cand.get("evidence", {}).items()}
    has_evidence_rule = lang in L._WEAK
    base_is_adult = L.is_adult

    def judge(text):
        """返回 (已经算成人话, 候选让它新算成人话的原因)；原因 = 触发说法，或“组1+组2”/“组+已有证据”"""
        if base_is_adult(text, lang):
            return True, None
        t = L._prep(text, lang)
        f = trig(t)
        if f:
            return False, f
        if has_evidence_rule and groups:
            got = [(g, m(t)) for g, m in groups.items()]
            got = [(g, f) for g, f in got if f]
            if got and len(got) + L.evidence(text, lang) >= 2:
                return False, " + ".join(f for _, f in got) + ("" if len(got) >= 2 else " + 已有证据")
        return False, None

    # 预筛：只看含候选说法的句子（整库逐句过词表太慢）
    allm = matcher(cand.get("trigger", []) + [f for fs in cand.get("evidence", {}).values() for f in fs], lang)
    n, new, per = 0, 0, {}
    with open(corpus, encoding="utf-8", errors="replace") as fh:
        for line in fh:
            s = line.strip()
            if not s:
                continue
            n += 1
            if not allm(L._prep(s, lang)):
                continue
            old, why = judge(s)
            if why:
                new += 1
                per.setdefault(why, []).append(s)
    print(f"## {lang}：句子库 {n} 句，候选多触发 {new} 句（每 10 万句 {new * 1e5 / max(1, n):.1f}）")
    for why, ss in sorted(per.items(), key=lambda kv: -len(kv[1])):
        print(f"- 「{why}」 {len(ss)} 句：" + " ｜ ".join(x[:70] for x in ss[:show]))
    quiet = [f for f in cand.get("trigger", []) if f not in per]
    if quiet:
        print(f"- 句子库里 0 次的触发说法 {len(quiet)} 条：" + "、".join(quiet[:60]))

    # 调规则用的亲密台词（旧台词 + 新台词里调规则用的；封存的盲测台词不看，免得照着它补）按整段对话重新模拟
    rows = [r for r in de.load(lang) if not (r.get("set") or "old").startswith("held")]
    if not rows:
        return
    before = de.simulate(rows, lang)
    L.is_adult = lambda text, src: base_is_adult(text, src) or (src == lang and bool(judge(text)[1]))
    try:
        after = de.simulate(rows, lang)
    finally:
        L.is_adult = base_is_adult
    kinds = {}
    for r, _ in before:
        kinds.setdefault(r.get("dlg") or r["id"], set()).add(de.kind(r))
    tot = b_in = a_in = 0
    gained, leaks, still = [], [], []
    for (r, b), (_, a) in zip(before, after):
        if de.kind(r) == "intimate":
            if r.get("x") == 0:
                continue
            tot += 1
            b_in += b
            a_in += a
            if a and not b:
                gained.append(r)
            elif not a:
                still.append(r)
        elif a and not b and kinds[r.get("dlg") or r["id"]] == {"normal"}:
            leaks.append(r)
    print(f"\n调规则用的亲密台词 {tot} 句：进入成人语境 {b_in} → {a_in}（多 {len(gained)} 句）；纯普通对话多判成人话 {len(leaks)} 句（必须 0）")
    for r in gained:
        print(f"- 多进入 {r['id']}［x{r.get('x', '?')}］{r['text'][:80]}")
    for r in leaks:
        print(f"- **带偏** {r['id']} {r['text'][:80]}")
    if "--missed" in sys.argv:
        print(f"\n还没进入的 {len(still)} 句（x2 直白 / x1 暗示；一场对话里第一句暗示本来就允许晚一句）：")
        for r in still:
            print(f"- {r['id']}［x{r.get('x', '?')}］{r['text'][:90]} ｜ {(r.get('zh') or r.get('en') or '')[:40]}")

if __name__ == "__main__":
    main()
