#!/usr/bin/env python3
"""对话入口模拟：把测试集里的整段对话按 App 的规则逐句过一遍，看每句话是不是按成人语境翻。

为什么要有它（D-004 的教训）：改词表定级、入口规则时，只比“单句、假定已在成人语境”看不出问题——
韩语、日语的亲密对话整段进不了成人语境，是按对话逐句模拟才发现的。这里两头一起量：
  - 亲密台词进入成人语境的比例（越高越好；没进去的标原因）；
  - 普通台词（日常/约会/旅行/快语速/方言）被判成成人话的句数（纯普通对话里必须是 0）。

规则是 App 的 mt/AdultContext.observe 的对照实现（Ctx.observe），由 AdultContextEntryTest 用
app/src/test/resources/dialogue_entry_expected.json 逐句核对（gen_dialogue_entry_expected.py 生成）。

用法：
  python3 tests/bench/dialogue_entry.py                 # 汇总表 + 和 tests/acceptance/baseline.json 比，退步就失败
  python3 tests/bench/dialogue_entry.py -v ja,th        # 列出这些语言没进去的亲密台词和原因
  python3 tests/bench/dialogue_entry.py --json          # 机器可读
  python3 tests/bench/dialogue_entry.py --update        # 把当前结果写进 baseline.json（确认是有意的变化后才用）
"""
import collections
import json
import os
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path[:0] = [str(HERE), str(ROOT / "tests" / "adult_dialogue")]
import adult_lexicon  # noqa: E402
import segment  # noqa: E402

LANGS = ("en", "ja", "vi", "lo", "th", "zh", "ko")  # 重点五语在前（R25）
SCRIPT_DIRS = (ROOT / "tests" / "speech_e2e" / "scripts", ROOT / "tests" / "asian4" / "scripts")
BASELINE = ROOT / "tests" / "acceptance" / "baseline.json"
TURN_GAP_MS = 8_000  # 模拟时每句话隔 8 秒（真人对话一来一回的节奏）

WINDOW_TURNS, WINDOW_MS = 6, 20 * 60 * 1000
HOT_MS, HOT_TURNS = 2 * 60 * 1000, 3
LONG_UNITS, PASSAGE_UNITS = 20, 80


class Ctx:
    """mt/AdultContext 的对照实现（只有 observe；always 开关、重复调用去重不在这里）。"""

    def __init__(self):
        self.reset()

    def reset(self):
        self.recent = collections.deque(maxlen=WINDOW_TURNS)
        self.hot_at = None
        self.neutral = 0

    def observe(self, text, lang, now):
        own = adult_lexicon.is_adult(text, lang)
        active = any(a and now - t <= WINDOW_MS for t, a in self.recent)
        units = segment._len(text.strip(), lang)
        long = units > LONG_UNITS
        hits = 0 if own or not active else adult_lexicon.context_hits(text, lang)
        if own:
            result = True
        elif not active:
            result = False
        elif units > PASSAGE_UNITS and hits > 0:
            result = False
        elif hits >= (2 if long else 1):
            result = True
        elif hits > 0:
            result = False
        elif long:
            self.recent.clear()
            self.hot_at = None
            result = False
        else:
            result = self.neutral < HOT_TURNS and self.hot_at is not None and now - self.hot_at <= HOT_MS
        if own or (result and hits > 0):
            self.hot_at, self.neutral = now, 0
        else:
            self.neutral += 1
        self.recent.append((now, own))
        return result


def kind(row):
    """这句台词算哪一类：intimate（亲密）/ normal（普通：日常、约会、旅行、快语速、方言）。
    真机原文组（cat=real）按 topic 分。台词带 x 字段（露骨程度，见 scenes.md）时 x=0 的亲密对话衔接句不计入“应进入”。"""
    cat = row.get("cat")
    if cat == "real":
        cat = row.get("topic") or "daily"
    return "intimate" if cat == "intimate" else "normal"


def load(lang):
    rows = []
    for d in SCRIPT_DIRS:
        f = d / f"{lang}.jsonl"
        if f.exists():
            rows += [json.loads(l) for l in f.read_text(encoding="utf-8").splitlines() if l.strip()]
    return rows


def simulate(rows, lang):
    """按对话分组逐句模拟，返回 [(row, 是否按成人语境翻)]。每段对话开头都是全新的语境。"""
    by = collections.OrderedDict()
    for r in rows:
        by.setdefault(r.get("dlg") or r["id"], []).append(r)
    out = []
    for dlg in by.values():
        ctx, now = Ctx(), 0
        for r in dlg:
            now += TURN_GAP_MS
            out.append((r, ctx.observe(r["text"], lang, now)))
    return out


def why_not(text, lang):
    """亲密台词没进成人语境的原因（自动能分的三类；“含蓄暗示”要看台词的 x 标注）。"""
    ev = adult_lexicon.evidence(text, lang)
    hits = adult_lexicon.context_hits(text, lang)
    if ev >= 1:
        return "差一处证据"
    if hits >= 1:
        return "只有日常也会说的词/话题词"
    return "词表一处都没命中"


def stats(lang):
    res = simulate(load(lang), lang)
    dlg_kinds = collections.defaultdict(set)
    for r, _ in res:
        dlg_kinds[r.get("dlg") or r["id"]].add(kind(r))
    s = dict(intimate_total=0, intimate_in=0, explicit_total=0, explicit_in=0,
             normal_total=0, normal_adult_pure=0, normal_adult_mixed=0)
    missed, leaked, reasons = [], [], collections.Counter()
    by_scene = collections.defaultdict(lambda: [0, 0])
    for r, adult in res:
        k = kind(r)
        if k == "intimate":
            x = r.get("x")
            if x == 0:  # 亲密对话里的普通衔接句：进不进都行，不算
                continue
            s["intimate_total"] += 1
            s["intimate_in"] += adult
            if x == 2 or (x is None and adult_lexicon.is_adult(r["text"], lang)):
                s["explicit_total"] += 1
                s["explicit_in"] += adult
            sc = by_scene[r.get("scene") or "未标场景"]
            sc[0] += 1
            sc[1] += adult
            if not adult:
                w = why_not(r["text"], lang)
                reasons[w] += 1
                missed.append((r["id"], w, r["text"], r.get("zh") or r.get("en") or ""))
        else:
            s["normal_total"] += 1
            if adult:
                pure = dlg_kinds[r.get("dlg") or r["id"]] == {"normal"}
                s["normal_adult_pure" if pure else "normal_adult_mixed"] += 1
                if pure:
                    leaked.append((r["id"], r["text"]))
    return dict(s, reasons=dict(reasons), by_scene={k: v for k, v in sorted(by_scene.items())}, missed=missed, leaked=leaked)


def main(argv):
    verbose = set()
    if "-v" in argv:
        verbose = set(argv[argv.index("-v") + 1].split(","))
    all_stats = {l: stats(l) for l in LANGS}
    if "--json" in argv:
        print(json.dumps(all_stats, ensure_ascii=False, indent=1))
        return 0
    base_all = json.loads(BASELINE.read_text(encoding="utf-8")) if BASELINE.exists() else {}
    base = base_all.get("dialogue_entry", {})
    if "--update" in argv:
        base_all["dialogue_entry"] = {
            "_comment": "对话入口模拟（tests/bench/dialogue_entry.py）：亲密台词进入成人语境的句数只许升不许降；纯普通对话里被判成人话必须 0",
            **{l: {k: s[k] for k in ("intimate_in", "intimate_total", "normal_adult_pure")} for l, s in all_stats.items()}}
        BASELINE.write_text(json.dumps(base_all, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print("已写入 tests/acceptance/baseline.json 的 dialogue_entry")
        return 0
    probs = []
    print("### 对话入口模拟（按 App 规则逐句过整段对话）\n")
    print("| 语言 | 亲密台词进入成人语境 | 基线 | 没进去的原因 | 普通台词被判成人话（纯普通对话 / 混排对话里跟着前文的） |")
    print("| --- | --- | --- | --- | --- |")
    for l, s in all_stats.items():
        b = base.get(l, {})
        rs = "；".join(f"{k} {v}" for k, v in sorted(s["reasons"].items(), key=lambda kv: -kv[1])) or "—"
        bl = f"{b['intimate_in']}/{b['intimate_total']}" if b else "—"
        print(f"| {l} | {s['intimate_in']}/{s['intimate_total']} | {bl} | {rs} | {s['normal_adult_pure']} / {s['normal_adult_mixed']}（共 {s['normal_total']} 句） |")
        if s["normal_adult_pure"]:
            probs.append(f"{l}：纯普通对话里有 {s['normal_adult_pure']} 句被判成人话：" + "；".join(f"{i} {t}" for i, t in s["leaked"][:5]))
        if b and b.get("intimate_total") == s["intimate_total"] and s["intimate_in"] < b["intimate_in"]:
            probs.append(f"{l}：亲密台词进入成人语境 {s['intimate_in']}/{s['intimate_total']}，低于基线 {b['intimate_in']}")
    for l in LANGS:
        if l in verbose:
            s = all_stats[l]
            print(f"\n#### {l} 各场景：" + "；".join(f"{k} {v[1]}/{v[0]}" for k, v in s["by_scene"].items()))
            for i, w, t, zh in s["missed"]:
                print(f"- {i}［{w}］{t} ｜ {zh}")
    if probs:
        print("\n**不通过：**\n" + "\n".join(f"- {p}" for p in probs))
        return 1
    print("\n通过：纯普通对话 0 句被判成人话；亲密台词进入比例不低于基线。")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
