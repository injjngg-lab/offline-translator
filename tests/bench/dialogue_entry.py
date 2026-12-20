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
  python3 tests/bench/dialogue_entry.py --strict        # 重点语言没达到目标（直白 98% / 暗示 85% / 合计 90%）也算失败
  python3 tests/bench/dialogue_entry.py --record D-005  # 把每句台词这一轮的结果记进逐条历史（R28，tests/acceptance/history/dialogue_entry.json）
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
import intimacy_score  # noqa: E402
import intimacy_ft  # noqa: E402
import segment  # noqa: E402

LANGS = ("en", "ja", "vi", "lo", "th", "zh", "ko", "hi")  # 重点五语在前（R25）；D-011 第 6 项加印地语入口台词
FOCUS = ("en", "ja", "vi", "lo", "th", "zh")  # 用户 12-15 12:29：中文同为重点
SCRIPT_DIRS = (ROOT / "tests" / "speech_e2e" / "scripts", ROOT / "tests" / "asian4" / "scripts")
BASELINE = ROOT / "tests" / "acceptance" / "baseline.json"
TURN_GAP_MS = 8_000  # 模拟时每句话隔 8 秒（真人对话一来一回的节奏）

WINDOW_TURNS, WINDOW_MS = 6, 20 * 60 * 1000
HOT_MS, HOT_TURNS = 2 * 60 * 1000, 3
LONG_UNITS, PASSAGE_UNITS = 20, 80
# 热度（见 mt/AdultContext 的说明；参数由 tests/bench/intimacy/tune_rule.py 调出）
HEAT_LAMBDA, HEAT_OFF, HEAT_THETA, HEAT_CAP_NEG, HEAT_CAP_POS = 0.9, 0.25, 1.0, 0.5, 1.5
HEAT_EXIT = 0.0  # 长句（超过 LONG_UNITS）的分数低于这个（不在普通句子最像的那 1% 里）：话题换了，热度清零
HEAT_DOUBT = -1.0  # 词表认定是成人话、但整句分数低到这个数以下，而且前面没在聊这些：多半是听错字或在讲别的事（人名、新闻、转述），不算
HEAT_CAP_LINE = 0.95  # 词表没认定的一句话最多把热度抬高这么多（低于门槛：单独一句进不去，至少要连着两句）……
HEAT_EXIT_FT = 0.8  # D-009：看上下文的分到这么高，才拿它（而不是字面分）判“长句话题换了”
HEAT_SINGLE = 1.5  # ……除非这句的分数高到这个数（普通句子里大约十万句才有一句），才可以单独一句就进


class Ctx:
    """mt/AdultContext 的对照实现（observe；always 开关不在这里）。
    mode：亲密模式（R52，用户 12-21）。True = 开（自动进入成人语境，下面全部规则）；False = 关（App 默认）：
    只认这句话本身的明确成人说法（词表认定、且不是“冷启动听错字”），不跨句、不累积热度、不跑看上下文的打分。
    入口门禁和各项入口统计量的是开着时的表现（Ctx() 默认 True），关着时另用 mode=False 量“普通对话一句都不进”。"""

    def __init__(self, mode=True):
        self.mode = mode
        self.reset()

    def reset(self):
        self.recent = collections.deque(maxlen=WINDOW_TURNS)
        self.hot_at = None
        self.neutral = 0
        self.heat = 0.0
        self.last_at = None
        self.last_key = None
        self.last_result = False
        self.history = collections.deque(maxlen=intimacy_ft.CTX_TURNS)  # 前面几句原文（看上下文的打分用）
        self.ft_skipped = 0  # 词表已认定是成人话、省掉看上下文打分的句数（提速统计）

    def reset_state_keep_key(self):
        """清掉跨句的状态（窗口、热度、上文），留着“上一句是什么”（同一句再问一次只记一次）。"""
        self.recent.clear()
        self.hot_at, self.neutral, self.heat, self.last_at = None, 0, 0.0, None
        self.history.clear()

    def prime(self, now=0):
        """设成“上一句刚说过明确的成人话”的状态（成人对话测试集逐句单独测时的设定）。"""
        self.recent.append((now, True))
        self.hot_at, self.neutral = now, 0
        self.heat, self.last_at = HEAT_CAP_POS, now
        return self

    def observe(self, text, lang, now):
        """这句话是否按成人语境翻：词表规则（observe_base）或热度超过门槛。
        同一句紧接着再问一次（App 里流式、重试会这样）只记一次。"""
        if (lang, text) == self.last_key:
            return self.last_result
        self.last_key = (lang, text)
        self.last_result = self._observe(text, lang, now)
        return self.last_result

    def observe_asr(self, text, lang, now):
        """识别出来的字（不是打字的原文）进来时走这里；目前和 observe 相同，老挝语的泰文写法在这里处理。"""
        return self.observe(text, lang, now)

    def scores(self, text, lang):
        """这句话的 (校准分, 热度扣分, 字面分, 判“话题换了”用的分)：字面分和看上下文的分（这语言接了的话）取较大的
        （设了 veto 的语言上下文分低于 veto 时只用上下文分），
        扣分用这语言自己的；“听错字”只看字面分；“长句话题换了”平时看字面分，看上下文的分有把握（≥HEAT_EXIT_FT）时看它——
        看上下文的分会被前面的亲密话带高，一律用它普通长句退不出来（场景“成人对话后一句犹犹豫豫的长句”，那句 0.69），
        一律只看字面分泰语的长床上话又老被清零（第二版试算暗示句盲测 72→50%）。"""
        c = intimacy_score.score(text, lang)
        cf = intimacy_ft.score(text, lang, list(self.history))
        if cf is None:
            return c, HEAT_OFF, c, c
        if c is None:
            return cf, intimacy_ft.off(lang), cf, cf
        # D-010 veto（越南语）：看上下文的分很低（这句在这上文里明显不像亲密话）时用它、不用字面分——
        # 字幕里“松绑”“老兄”这类字面撞车词靠它压住；“听错字”“长句话题换了”照旧看字面分
        v = intimacy_ft.veto(lang)
        cc = cf if (v is not None and cf < v) else max(c, cf)
        return cc, intimacy_ft.off(lang), c, (cf if cf >= HEAT_EXIT_FT else c)

    def _observe(self, text, lang, now):
        own = adult_lexicon.is_adult(text, lang)
        if not self.mode:
            # 亲密模式关：不记前文、不算热度；这句自己是明确成人话才按成人处理（明显普通话里冒出一个成人词照旧不算）
            self.reset_state_keep_key()
            if own:
                cn = intimacy_score.score(text, lang)
                if cn is not None and cn < HEAT_DOUBT:
                    own = False
            return own
        if self.last_at is not None and now - self.last_at > WINDOW_MS:
            self.heat = 0.0
            self.history.clear()  # 隔了很久：前面的话和这句没关系了
        self.last_at = now
        # D-013 提速（App AdultContext.observe 同）：词表已认定是成人话、又有字面分时，看上下文的分不影响结果，不打
        cn = intimacy_score.score(text, lang)
        active = any(a and now - t <= WINDOW_MS for t, a in self.recent)
        if own and cn is not None and not (cn < HEAT_DOUBT and self.heat <= 0.0 and not active):
            self.ft_skipped += 1
            c, off, c_lit, c_exit = cn, HEAT_OFF, cn, cn
        else:
            c, off, c_lit, c_exit = self.scores(text, lang)
        self.history.append(text)
        if (own and c_lit is not None and c_lit < HEAT_DOUBT and self.heat <= 0.0
                and not any(a and now - t <= WINDOW_MS for t, a in self.recent)):
            own = False  # 冷启动时一句明显的普通话里冒出一个成人词：不凭它进入
        result = self.observe_base(text, lang, now, own)
        warm = False
        if c is not None:
            self.heat, warm = heat_step(self.heat, c, own, segment._len(text.strip(), lang), off=off, c_exit=c_exit)
        return result or warm

    def observe_base(self, text, lang, now, own=None):
        """只按词表规则（D-005 之前的全部规则）。"""
        if own is None:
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


def heat_step(h, c, own, units, lam=HEAT_LAMBDA, off=HEAT_OFF, theta=HEAT_THETA, cap_neg=HEAT_CAP_NEG, cap_pos=HEAT_CAP_POS, exit_below=HEAT_EXIT,
              c_exit=None):
    """一句话之后的热度，以及这句话是否因为热度按成人语境翻（mt/AdultContext.observe 里同一段）。
    c 这句话的校准分；own 词表认定是成人话；units 句子长度（和分句同一种算法）。
    c_exit 判“长句明显是普通话、话题换了”用的分（D-009 见 Ctx.scores），默认同 c。"""
    if c_exit is None:
        c_exit = c
    e = cap_pos if own else min(cap_pos if c >= HEAT_SINGLE else HEAT_CAP_LINE, max(-cap_neg, c - off))
    h = min(cap_pos, max(0.0, lam * h + e))
    if not own and units > LONG_UNITS and c_exit < exit_below:  # 长句、明显是普通话：话题换了
        h = 0.0
    return h, h > theta and (own or units <= PASSAGE_UNITS)  # 一大段话只看自己有没有明确成人说法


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


TARGET = dict(x2=0.98, x1=0.85, all=0.90)  # 用户 12-15 定的目标（R25）：直白 ≥98%、暗示 ≥85%、合计 ≥90%，盲测台词同样


def stats(lang):
    """x：台词单看的露骨程度（0 衔接句 / 1 含蓄暗示 / 2 直白）；没标 x 的旧台词按“自己够不够成人话”粗分。
    暗示句（x=1）如果是这场对话里第一句有性意味的话，允许晚一句进入，不计入分母（first1）。
    set：old 旧台词 / dev 调规则用的新台词 / held、held2 封存的盲测台词（held2 = D-007 新写的一批，含三类普通对照对话）。"""
    res = simulate(load(lang), lang)
    dlg_kinds = collections.defaultdict(set)
    for r, _ in res:
        dlg_kinds[r.get("dlg") or r["id"]].add(kind(r))
    s = dict(intimate_total=0, intimate_in=0, normal_total=0, normal_adult_pure=0, normal_adult_mixed=0)
    groups = collections.defaultdict(lambda: dict(x2=[0, 0], x1=[0, 0], first1=[0, 0]))
    missed, leaked, reasons = [], [], collections.Counter()
    by_scene = collections.defaultdict(lambda: [0, 0])
    seen_cue = set()
    for r, adult in res:
        k = kind(r)
        dlg = r.get("dlg") or r["id"]
        if k == "intimate":
            x = r.get("x")
            if x is None:
                x = 2 if adult_lexicon.is_adult(r["text"], lang) else 1
            if x == 0:  # 亲密对话里的普通衔接句：进不进都行，不算
                continue
            first = dlg not in seen_cue
            seen_cue.add(dlg)
            s["intimate_total"] += 1
            s["intimate_in"] += adult
            g = groups[r.get("set") or "old"]
            cls = "x2" if x == 2 else ("first1" if first else "x1")
            g[cls][0] += 1
            g[cls][1] += adult
            sc = by_scene[r.get("scene") or "未标场景"]
            sc[0] += 1
            sc[1] += adult
            if not adult and cls != "first1":
                w = why_not(r["text"], lang)
                reasons[w] += 1
                missed.append((r["id"], f"x{x} {w}", r["text"], r.get("zh") or r.get("en") or ""))
        else:
            s["normal_total"] += 1
            if adult:
                pure = dlg_kinds[dlg] == {"normal"}
                s["normal_adult_pure" if pure else "normal_adult_mixed"] += 1
                if pure:
                    leaked.append((r["id"], r["text"]))
    return dict(s, groups={k: v for k, v in sorted(groups.items())}, reasons=dict(reasons),
                by_scene={k: v for k, v in sorted(by_scene.items())}, missed=missed, leaked=leaked)


def per_case():
    """逐条结果（R28）：亲密台词（x≥1）进入成人语境 = 1，没进 = 0；普通台词没被判成人话 = 1，被判了 = 0。
    亲密对话里的衔接句（x=0）进不进都行，不记。"""
    out = {}
    for lang in LANGS:
        for r, adult in simulate(load(lang), lang):
            if kind(r) == "intimate":
                x = r.get("x")
                if x == 0:
                    continue
                out[r["id"]] = int(bool(adult))
            else:
                out[r["id"]] = int(not adult)
    return out


def rate(g, keys):
    n = sum(g[k][0] for k in keys)
    return (sum(g[k][1] for k in keys) / n if n else 1.0), n


def main(argv):
    if "--record" in argv:
        sys.path.insert(0, str(ROOT / "tests" / "acceptance"))
        import case_history
        res = per_case()
        p = case_history.record("dialogue_entry", argv[argv.index("--record") + 1], res,
                                note=argv[argv.index("--note") + 1] if "--note" in argv else "")
        print(f"已记入 {p.relative_to(ROOT)}：{sum(res.values())}/{len(res)} 条通过")
        return 0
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
    probs, todo = [], []
    print("### 对话入口模拟（按 App 规则逐句过整段对话）\n")
    print("直白 = 明确的床上话（x=2），目标 ≥98%；暗示 = 含蓄的（x=1，一场对话里第一句暗示不计），目标 ≥85%；合计目标 ≥90%。\n")
    print("| 语言 | 台词 | 直白进入 | 暗示进入 | 合计 | 达标 |")
    print("| --- | --- | --- | --- | --- | --- |")
    names = dict(old="旧台词", dev="新台词（调规则用）", held="新台词（盲测）", held2="第二批盲测（D-007 封存）")
    for l, s in all_stats.items():
        for gk, g in s["groups"].items():
            r2, n2 = rate(g, ["x2"])
            r1, n1 = rate(g, ["x1"])
            ra, na = rate(g, ["x2", "x1"])
            ok = r2 >= TARGET["x2"] and r1 >= TARGET["x1"] and ra >= TARGET["all"]
            print(f"| {l} | {names.get(gk, gk)} | {g['x2'][1]}/{n2}（{r2:.0%}） | {g['x1'][1]}/{n1}（{r1:.0%}） | {ra:.0%}（{na} 句） | {'是' if ok else '否'} |")
            if not ok and l in FOCUS:
                todo.append(f"{l} {names.get(gk, gk)}")
    print("\n| 语言 | 亲密台词进入（含第一句暗示） | 基线 | 没进去的原因 | 普通台词被判成人话（纯普通对话 / 混排对话里跟着前文的） |")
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
    if todo:
        print("还没达到目标（不算失败，记在交付记录里继续做）：" + "、".join(todo))
    if "--strict" in argv and todo:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
