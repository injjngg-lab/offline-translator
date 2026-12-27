#!/usr/bin/env python3
"""现状总表：各语言现在的识别、翻译、速度水平，从已经留档的测试记录里自动汇总。

为什么要有：路线图“现在的水平”是手写的，停在 12-15 的数字；各线每轮的结果散在几百份记录里，
想知道“现在到底多少”只能翻交付记录。这张表不手写，每次同步测试记录时自动重算。

数据来源（都在仓库里，不联网）：
  1. 整链路语音测试的汇总 test-records/speech-e2e/bench-*-summary.json
     每种语言、每个档位取“现用”的那一份：tests/acceptance/status_sources.json 里点名的优先，
     没点名就取真人录音句数够（每个条件 ≥ MIN_N 句）的最新一份。
  2. 地道尺子 test-records/natural/<最新一期>/score.md
  3. 各段耗时留档 tests/acceptance/history/perf.json（每个指标取最新一轮）
  4. 门禁基线 tests/acceptance/baseline.json

用法：
  python3 tests/acceptance/status_table.py            # 重算并写 docs/acceptance/status.md
  python3 tests/acceptance/status_table.py --check    # 只查：文件不是最新的就返回 1（云端门禁用）
sync_records.py 同步完记录后会自动调用，平时不用手动跑。
换了模型、某份测试才是“现用配置”时，在 status_sources.json 的 pin 里点名那份测试的标签。
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
REC = ROOT / "test-records"
OUT = ROOT / "docs" / "acceptance" / "status.md"
SRC = ROOT / "tests" / "acceptance" / "status_sources.json"
PERF = ROOT / "tests" / "acceptance" / "history" / "perf.json"
BASE = ROOT / "tests" / "acceptance" / "baseline.json"

MIN_N = 500           # 真人录音安静条件少于这么多句的测试不拿来当“现状”（用户：样本量要够）
ASR_GOAL = 1.0        # 识别最终目标：错误率 1% 以下（R35）
MT_GOAL = 95.0        # 翻译最终目标：95 分（用户 12-16）
LANG_ORDER = ["zh", "en", "vi", "th", "lo", "ja", "ko", "ru", "hi", "ms", "ar"]
LANG_NAME = {"zh": "普通话", "en": "英语", "vi": "越南语", "th": "泰语", "lo": "老挝语", "ja": "日语",
             "ko": "韩语", "ru": "俄语", "hi": "印地语", "ms": "马来语", "ar": "阿拉伯语"}
TIER_NAME = {"standard": "快速档", "high": "高质量档"}
CONDS = [("clean", "安静"), ("phone", "外放"), ("noisy", "嘈杂")]


def load_json(path, default):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return default


def real_agg(datasets, field, keep=None):
    """把真人录音的各个语料按句数加权合起来：{条件: (句数, 加权平均)}。合成语音不算进现状。
    keep 给了就只合它挑中的语料（按语料名判断）。"""
    agg = {}
    for name, conds in (datasets or {}).items():
        if not name.startswith("real:") or name == "real:全部" or not isinstance(conds, dict):
            continue
        if keep and not keep(name[5:]):
            continue
        for cond, v in conds.items():
            if not isinstance(v, dict) or not v.get("n") or not isinstance(v.get(field), (int, float)):
                continue
            a = agg.setdefault(cond, [0, 0.0])
            a[0] += v["n"]
            a[1] += v["n"] * v[field]
    out = {c: (n, s / n) for c, (n, s) in agg.items() if n}
    whole = (datasets or {}).get("real:全部")
    if not keep and isinstance(whole, dict):
        # 测试自己给了“真人全部”那一行（按字/词合起来算的）就用它，和测试报告里的数一致
        for cond, v in whole.items():
            if isinstance(v, dict) and v.get("n") and isinstance(v.get(field), (int, float)):
                out[cond] = (v["n"], v[field])
    return out


def benches():
    """所有整链路汇总：[(更新时间, 标签, 内容)]，新的在前。"""
    man = load_json(REC / "manifest.json", {})
    out = []
    for key, meta in man.items():
        m = re.fullmatch(r"speech-e2e/bench-(.+)-summary\.json", key)
        if not m:
            continue
        data = load_json(REC / key, None)
        if isinstance(data, dict):
            out.append((str(meta.get("updated_at", "")), m.group(1), data))
    out.sort(key=lambda x: (x[0], x[1]), reverse=True)
    return [(t[:10], tag, data) for t, tag, data in out]


def pick(all_benches, pins, lang, tier):
    """这种语言这个档位现用的那份测试，以及比它新、句数也够但没被采用的标签。"""
    usable = []
    for date, tag, data in all_benches:
        asr = (data.get(lang) or {}).get("asr") if isinstance(data.get(lang), dict) else None
        agg = real_agg((asr or {}).get(tier), "err")
        if agg.get("clean", (0, 0))[0] >= MIN_N:
            usable.append((date, tag, data[lang], agg))
    if not usable:
        return None, [], False
    pin = (pins.get(lang) or {}).get(tier)
    if pin:
        for i, u in enumerate(usable):
            if u[1] == pin:
                return u, [x[1] for x in usable[:i]], True
    return usable[0], [], False


def fmt(x, nd=1):
    return "没量" if x is None else f"{x:.{nd}f}"


def asr_section(all_benches, pins, notes, paused, clear=()):
    clear = set(clear)
    rows, newer, mt_rows = [], [], []
    langs = [l for l in LANG_ORDER] + sorted({l for _, _, d in all_benches for l in d if l not in LANG_ORDER})
    for lang in langs:
        for tier in ("standard", "high"):
            got, skipped, pinned = pick(all_benches, pins, lang, tier)
            if not got:
                continue
            date, tag, data, agg = got
            name = LANG_NAME.get(lang, lang) + ("（暂缓）" if lang in paused else "")
            cells = [fmt(agg[c][1]) + "%" if c in agg else "没量" for c, _ in CONDS]
            asr_tier = (data.get("asr") or {}).get(tier)
            part = []
            for keep in (lambda n: n in clear, lambda n: n not in clear):
                a = real_agg(asr_tier, "err", keep).get("clean")
                part.append(f"{fmt(a[1])}%（{a[0]} 句）" if a else "没有")
            rtf = (data.get("rtf") or {}).get(tier)
            speed = f"{rtf:.2f} 秒" if isinstance(rtf, (int, float)) else "没量"
            gap = f"{agg['clean'][1] / ASR_GOAL:.0f} 倍"
            how = "点名" if pinned else "最新"
            rows.append(f"| {name} | {TIER_NAME[tier]} | {part[0]} | {part[1]} | {cells[0]} | {cells[1]} | {cells[2]} | {agg['clean'][0]} | {speed} | {gap} | {tag}（{date}，{how}） |")
            if skipped:
                newer.append(f"- {name}{TIER_NAME[tier]}：现用 {tag}；比它新但没采用的有 {'、'.join(skipped)}。" + (f"原因：{notes[lang + '/' + tier]}" if notes.get(lang + "/" + tier) else ""))
            mt = real_agg(data.get("mt"), "comet_hyp")
            gold = real_agg(data.get("mt"), "comet_gold")
            ms = real_agg(data.get("mt"), "ms")
            if mt.get("clean") and tier == "standard":
                c = [fmt(mt[k][1]) if k in mt else "没量" for k, _ in CONDS]
                g = fmt(gold["clean"][1]) if gold.get("clean") else "没量"
                t = f"{ms['clean'][1]:.0f} 毫秒" if ms.get("clean") else "没量"
                mt_rows.append(f"| {name} | {c[0]} | {c[1]} | {c[2]} | {g} | {MT_GOAL - mt['clean'][1]:.1f} | {t} | {mt['clean'][0]} | {tag}（{date}） |")
    return rows, newer, mt_rows


def natural_section():
    base = REC / "natural"
    dirs = sorted([p for p in base.iterdir() if p.is_dir() and (p / "score.md").exists()]) if base.exists() else []
    if not dirs:
        return None, []
    rows = [l for l in (dirs[-1] / "score.md").read_text(encoding="utf-8").splitlines() if l.startswith("|")]
    return dirs[-1].name, rows


def perf_section():
    rounds = load_json(PERF, {}).get("rounds", [])
    latest = {}
    for r in rounds:
        for key, v in (r.get("metrics") or {}).items():
            if key.endswith("_before") or not isinstance(v, dict) or not isinstance(v.get("value"), (int, float)):
                continue
            latest[key] = (v["value"], v.get("unit", ""), r.get("round", ""), r.get("date", ""))
    recent = sorted({x[3] for x in latest.values()})[-6:]      # 只列最近几个有记录的日子，旧指标留在 perf.json 里
    return [f"| {k} | {v[0]:g} {v[1]} | {v[2]} | {v[3]} |" for k, v in sorted(latest.items(), key=lambda kv: (kv[1][3], kv[0]), reverse=True) if v[3] in recent]


def baseline_section():
    rows = []
    for key, v in load_json(BASE, {}).items():
        if isinstance(v, dict) and isinstance(v.get("pass"), int) and isinstance(v.get("total"), int):
            rows.append(f"| {key} | {v['pass']}/{v['total']} | {v.get('date', '')} | {v.get('machine', '')} |")
    return rows


def render():
    src = load_json(SRC, {})
    pins, notes = src.get("pin", {}), src.get("why", {})
    all_benches = benches()
    asr_rows, newer, mt_rows = asr_section(all_benches, pins, notes, set(src.get("paused", [])), src.get("clear_corpora", []))
    nat_name, nat_rows = natural_section()
    L = ["# 现状总表（自动生成，勿手改）", "",
         "各语言现在的识别、翻译、速度水平。由 `python3 tests/acceptance/status_table.py` 从已留档的测试记录算出，"
         "同步测试记录（`sync_records.py`）时自动重算；想换“现用”的那份测试，改 `tests/acceptance/status_sources.json`。",
         "", "怎么读：只算真人录音，合成语音不算；每格后面写了用的是哪份测试、哪天的。"
         "云端机器上量的速度只能互相比，手机上的快慢以真机为准。", "",
         "## 一、识别错误率（真人录音，按 App 的方式切段和识别）", "",
         f"目标是日常环境 {ASR_GOAL:g}% 以下。“离目标”是安静时的错误率除以目标。“速度”是每 1 秒录音识别要用多少秒。", "",
         "安静条件拆成两栏：“清楚朗读”是照着稿子念的录音，最接近对着手机清楚说话；“自由聊天和口音”是开会、电话、聚餐、访谈、带口音、专业问诊这类，最难。"
         "两栏按句数合，“安静合计”按字词数合，所以合计不一定正好落在两栏中间。", "",
         "| 语言 | 档位 | 安静·清楚朗读 | 安静·自由聊天和口音 | 安静合计 | 外放 | 嘈杂 | 每种条件句数 | 速度 | 离目标 | 用的测试 |", "|---|---|---|---|---|---|---|---|---|---|---|"]
    L += asr_rows or ["| 还没有句数够的整链路测试 | | | | | | | | | | |"]
    if newer:
        L += ["", "点名的测试后面还有更新的结果没采用："] + newer
    L += ["", "## 二、识别之后翻译的分数（整链路，快速档）", "",
          f"目标 {MT_GOAL:g} 分。分数是 COMET。“原文直接翻”是不经过识别、拿正确原文去翻的分数，也就是识别全对时的上限。"
          + (src.get("mt_note") or ""), "",
          "| 说话的语言 | 安静 | 外放 | 嘈杂 | 原文直接翻 | 离目标 | 每句翻译用时 | 句数 | 用的测试 |", "|---|---|---|---|---|---|---|---|---|"]
    L += mt_rows or ["| 还没有 | | | | | | | | |"]
    L += ["", "## 三、译文地道不地道（地道尺子）", ""]
    if nat_rows:
        L += [f"来自 test-records/natural/{nat_name}/score.md，裁判按“先看整句意思对不对，再看地道”打分。", ""] + nat_rows
    else:
        L += ["还没有记录。"]
    L += ["", "## 四、各段耗时（每个指标最新一轮）", "",
          "来自 tests/acceptance/history/perf.json，只列最近几个有记录的日子；名字是测试里的指标名。", "",
          "| 指标 | 数值 | 轮次 | 日期 |", "|---|---|---|---|"] + (perf_section() or ["| 还没有 | | | |"])
    L += ["", "## 五、每次必过的小测试集基线", "",
          "| 测试集 | 通过 | 定基线的日期 | 条件 |", "|---|---|---|---|"] + (baseline_section() or ["| 还没有 | | | |"])
    return "\n".join(L) + "\n"


def main(argv):
    text = render()
    try:
        sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
        import redact
        text = redact.scrub(text)
    except Exception:  # 去隐私模块不在时照样出表，门禁里的 redact --check 还会再查一遍
        pass
    if "--check" in argv:
        if not OUT.exists() or OUT.read_text(encoding="utf-8") != text:
            print("现状总表不是最新的：跑一下 python3 tests/acceptance/status_table.py 并把 docs/acceptance/status.md 一起提交")
            return 1
        print("现状总表是最新的")
        return 0
    OUT.write_text(text, encoding="utf-8")
    print(f"已写 {OUT.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
