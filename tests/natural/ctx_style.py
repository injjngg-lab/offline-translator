#!/usr/bin/env python3
"""混元带前文的提示词：1.5 版写法 vs 第 3 版官方写法（全方位再审查 cb24401 第 10 条，路线图三之〇C 第 2 条）。

App（OfflineTranslator.contextPrompt）现在用 HY-MT1.5 的写法：
    {前文}\\n参考上面的信息，把下面的文本翻译成{目标语言}，注意不需要翻译上文，也不要额外解释：\\n{原文}
App 用的模型是 Hy-MT3（1.8B / 7B），它的官方说明（Hy-MT3 README“Structured Data 2”）是：
    【背景信息】\\n{前文}\\n\\n请结合背景信息将以下文本翻译为{目标语言}。\\n\\n【待翻译文本】\\n{原文}
两种写法都按 App 的做法带前 2 句（OfflineTranslator.contextLines：都写成本句的语言，对方那句用模型自己刚翻的译文），
没有前文时两种一样（官方默认模板）。量三样：
  - 普通对话（tests/natural/context_turns.py 的对话，约 4100 句）：两种写法译文不同的句子出盲评卷，交 api_judge.py 按“整句意思第一”打分
  - 成人（tests/mt_big/gen/*/adult-b*.jsonl 里两句以上的条目）：按句切开一句句翻（每句带同一条里前 2 句原文），拼起来和参考比 chrF、
    关键词命中（must）、不该出现的词（must_not）；成人内容不送 API
  - 速度：每句毫秒（第 2 句起，带前文的那些）

用法：
  python3 tests/natural/ctx_style.py run <mt_cli> <模型.gguf> <输出目录> --langs en [--threads 4] [--adult-max 200]
  python3 tests/natural/ctx_style.py merge <输出目录> <分语言目录>…   # 合并、出卷子
  python3 tests/natural/ctx_style.py report <输出目录> <标题>          # 读 scores.json（可没有）出 report.md
"""
import argparse
import json
import random
import re
import sys
import time
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import context_turns as ct  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
STYLES = ["old", "new"]
NAME = {"old": "1.5 版“参考上面的信息…”（App 现在）", "new": "第 3 版官方“【背景信息】…”"}
HY = dict(ct.HY_NAMES, lo="老挝语")


def prompt(style, text, t, ctx):
    if not ctx:
        return f"将以下文本翻译为{HY[t]}，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    if style == "old":
        return "\n".join(ctx) + f"\n参考上面的信息，把下面的文本翻译成{HY[t]}，注意不需要翻译上文，也不要额外解释：\n{text}"
    return "【背景信息】\n" + "\n".join(ctx) + f"\n\n请结合背景信息将以下文本翻译为{HY[t]}。\n\n【待翻译文本】\n{text}"


LEAK = re.compile(r"背景信息|待翻译|翻译如下|译文[:：]|Translation[:：]|Background|上文")


def sentences(s, lang):
    s = s.strip()
    if lang in ("zh", "ja"):
        parts = re.findall(r"[^。！？!?]+[。！？!?]*", s)
    else:
        parts = re.split(r"(?<=[.!?])\s+", s)
    return [p.strip() for p in parts if p.strip()]


def cut_ctx(lines, lang):
    cjk = lang in ("zh", "ja", "th")
    return [x if ct.units(x, lang) <= ct.MAX_UNITS else (x[-ct.MAX_UNITS:] if cjk else " ".join(x.split()[-ct.MAX_UNITS:])) for x in lines]


def run(a):
    out = Path(a.out); out.mkdir(parents=True, exist_ok=True)
    langs = set(a.langs.split(","))
    hy = ct.Hy(a.cli, a.gguf, a.threads)
    timing = {s: [0.0, 0] for s in STYLES}
    leak = {s: 0 for s in STYLES}
    # 普通对话
    dls = [d for d in ct.dialogues() if ({r["s"] for r in d} | {r["t"] for r in d}) - {"zh"} <= langs]
    with open(out / "hyp.jsonl", "w", encoding="utf-8") as f:
        for di, d in enumerate(dls):
            res = {s: [] for s in STYLES}
            for k, r in enumerate(d):
                hyp = {}
                for s in STYLES:
                    ctx = ct.hy_ctx(res[s], r["s"], 2)
                    if not ctx and s == "new":
                        hyp[s] = hyp["old"]   # 没前文：两种一样
                    else:
                        h, ms = hy(prompt(s, r["src"], r["t"], ctx))
                        hyp[s] = h
                        if ctx:
                            timing[s][0] += ms; timing[s][1] += 1
                            leak[s] += bool(LEAK.search(h))
                    res[s].append(dict(r, hyp=hyp[s]))
                f.write(json.dumps(dict(r, hyp=hyp), ensure_ascii=False) + "\n")
            if di % 20 == 0:
                print("对话", di + 1, "/", len(dls), flush=True)
    # 成人：两句以上的条目，一句句翻
    adult = []
    for lang in sorted(langs):
        for d in (f"{lang}-zh", f"zh-{lang}"):
            items = []
            for p in sorted((ROOT / "tests/mt_big/gen" / d).glob("adult-b*.jsonl")):
                for ln in p.read_text(encoding="utf-8").splitlines():
                    if ln.strip():
                        r = json.loads(ln)
                        if len(sentences(r["src"], r["src_lang"])) >= 2:
                            items.append(r)
            random.Random(7).shuffle(items)
            for r in items[:a.adult_max]:
                s_, t_ = r["src_lang"], r["tgt_lang"]
                ss = sentences(r["src"], s_)
                hyp = {}
                for s in STYLES:
                    outs = []
                    for k, x in enumerate(ss):
                        ctx = cut_ctx(ss[max(0, k - 2):k], s_)
                        if not ctx and s == "new":
                            outs.append(hyp["old_parts"][k]); continue
                        h, ms = hy(prompt(s, x, t_, ctx))
                        outs.append(h)
                        if ctx:
                            timing[s][0] += ms; timing[s][1] += 1
                            leak[s] += bool(LEAK.search(h))
                    hyp[s + "_parts"] = outs
                    hyp[s] = ("" if t_ in ("zh", "ja", "th") else " ").join(outs)
                adult.append(dict(id=r["id"], dir=d, src=r["src"], ref=r["ref"], must=r.get("must", []), must_not=r.get("must_not", []),
                                  hyp={s: hyp[s] for s in STYLES}))
            print("成人", d, min(len(items), a.adult_max), "条", flush=True)
    with open(out / "adult.jsonl", "w", encoding="utf-8") as f:
        for r in adult:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    (out / "timing.json").write_text(json.dumps({s: dict(ms=round(v[0] / max(1, v[1]), 1), n=v[1], leak=leak[s]) for s, v in timing.items()},
                                                ensure_ascii=False, indent=1))
    print("每句毫秒（带前文的）", {s: round(v[0] / max(1, v[1])) for s, v in timing.items()}, "像带了说明的", leak)


def make_paper(out):
    rnd = random.Random(27)
    rows = [json.loads(l) for l in (out / "hyp.jsonl").read_text(encoding="utf-8").splitlines() if l.strip()]
    by = defaultdict(list)
    for r in rows:
        by[r["id"].rsplit("-", 1)[0]].append(r)
    paper, key, q = [], {}, 0
    for d in by.values():
        for k, r in enumerate(d):
            a, b = ct.tidy(r["hyp"]["old"], r["t"]), ct.tidy(r["hyp"]["new"], r["t"])
            if a == b:
                continue
            q += 1
            items = [(r["hyp"]["old"], "old"), (r["hyp"]["new"], "new")]; rnd.shuffle(items)
            head = [f"{q}. [{r['s']}→{r['t']}]"]
            if k:
                head.append("前文：" + " / ".join(f"{ct.LANG_NAME.get(h['s'], h['s'])}：{h['src']}" for h in d[max(0, k - 5):k]))
            head.append("原文：" + r["src"])
            paper.append("\n".join(head + [f"{'ab'[i]} {h}" for i, (h, _) in enumerate(items)]))
            key[str(q)] = [s for _, s in items]
    (out / "paper.txt").write_text("\n\n".join(paper) + "\n", encoding="utf-8")
    (out / "paper.key.json").write_text(json.dumps(key, ensure_ascii=False, indent=0))
    print("普通对话", len(rows), "句，两种写法译文不同的", q, "题")


def merge(out, parts):
    out = Path(out); out.mkdir(parents=True, exist_ok=True)
    hyp, adult, tm = [], [], {}
    for p in map(Path, parts):
        hyp += [l for l in (p / "hyp.jsonl").read_text(encoding="utf-8").splitlines() if l.strip()]
        adult += [l for l in (p / "adult.jsonl").read_text(encoding="utf-8").splitlines() if l.strip()]
        tm[p.name] = json.loads((p / "timing.json").read_text())
    (out / "hyp.jsonl").write_text("\n".join(hyp) + "\n", encoding="utf-8")
    (out / "adult.jsonl").write_text("\n".join(adult) + "\n", encoding="utf-8")
    (out / "timing.json").write_text(json.dumps(tm, ensure_ascii=False, indent=1))
    make_paper(out)


def chrf(h, refs, cjk):
    import sacrebleu
    return sacrebleu.sentence_chrf(h, refs).score if not cjk else sacrebleu.sentence_chrf(" ".join(h.replace(" ", "")), [" ".join(x.replace(" ", "")) for x in refs]).score


def boot(df, rnd):
    if not df:
        return 0.0, 0.0
    bs = sorted(sum(rnd.choices(df, k=len(df))) / len(df) for _ in range(2000))
    return bs[50], bs[1949]


def report(out, title):
    out = Path(out); rnd = random.Random(1)
    L = [f"# {title}", "", "两种写法：" + "；".join(f"{s} = {NAME[s]}" for s in STYLES) + "。都带前 2 句，没前文时一样。", ""]
    tm = json.loads((out / "timing.json").read_text())
    L += ["## 速度（带前文的句子，每句毫秒，云端 4 核）", "", "| 语言 | 旧写法 | 新写法 | 句数 | 译文像带了说明（旧/新） |", "|---|---|---|---|---|"]
    for lang, v in sorted(tm.items()):
        L.append(f"| {lang} | {v['old']['ms']} | {v['new']['ms']} | {v['old']['n']} | {v['old']['leak']} / {v['new']['leak']} |")
    sp = out / "scores.json"
    if sp.exists():
        d = json.loads(sp.read_text(encoding="utf-8")); key = json.loads((out / "paper.key.json").read_text())
        dirs = {m.group(1): m.group(2) for m in re.finditer(r"^(\d+)\. \[(\S+)\]", (out / "paper.txt").read_text(encoding="utf-8"), re.M)}
        S = {s: {} for s in STYLES}
        for q, rs in d["scores"].items():
            if q not in key or not rs or any(not r for r in rs) or any(len(r) != 2 for r in rs):
                continue
            for i, s in enumerate(key[q]):
                v = [int(r[i]) for r in rs]
                S[s][q] = (sum(x >= 2 for x in v) / len(v), sum(x == 3 for x in v) / len(v))
        qs = [q for q in S["old"] if q in S["new"]]
        tot = sum(1 for _ in (out / "hyp.jsonl").read_text(encoding="utf-8").splitlines())
        L += ["", "## 普通对话（Claude 盲评，只评两种译文不同的句子）", "",
              f"共 {tot} 句，译文不同的 {len(key)} 句，有效打分 {len(qs)} 题，花费约 ${d.get('cost_usd', 0):.2f}，评分员：线程内盲评（用户 12-27 API 已超额，不走 API，每题一位）。", "",
              "| 写法 | 整句意思对 | 又对又地道 |", "|---|---|---|"]
        for s in STYLES:
            L.append(f"| {NAME[s]} | {100 * sum(S[s][q][0] for q in qs) / max(1, len(qs)):.1f}% | {100 * sum(S[s][q][1] for q in qs) / max(1, len(qs)):.1f}% |")
        df = [S["new"][q][0] - S["old"][q][0] for q in qs]
        lo, hi = boot(df, rnd)
        L += ["", f"新减旧（整句意思对）：{100 * sum(df) / max(1, len(df)):+.1f} 点，95% 区间 [{100 * lo:+.1f}, {100 * hi:+.1f}]", "",
              "| 方向 | 题数 | 旧 | 新 |", "|---|---|---|---|"]
        for dd in sorted(set(dirs.values())):
            qd = [q for q in qs if dirs.get(q) == dd]
            if qd:
                L.append(f"| {dd} | {len(qd)} | {100 * sum(S['old'][q][0] for q in qd) / len(qd):.0f}% | {100 * sum(S['new'][q][0] for q in qd) / len(qd):.0f}% |")
    ap_ = out / "adult.jsonl"
    ad = [json.loads(l) for l in ap_.read_text(encoding="utf-8").splitlines() if l.strip()] if ap_.exists() else []
    if ad:
        L += ["", "## 成人（两句以上的条目一句句翻，拼起来和参考比；不送 API）", "",
              "| 方向 | 条数 | 译文不同 | chrF 旧 | chrF 新 | 新减旧（95% 区间） | 关键词命中 旧/新 | 不该出现的词 旧/新 |", "|---|---|---|---|---|---|---|---|"]

        def mh(h, r):
            hl = h.lower()
            m = sum(any(x.lower() in hl for x in g) for g in r["must"]) if r["must"] else None
            bad = sum(x.lower() in hl for x in r["must_not"])
            return m, bad

        alld = []
        for dd in sorted({r["dir"] for r in ad}) + ["合计"]:
            rs = ad if dd == "合计" else [r for r in ad if r["dir"] == dd]
            cjk = lambda r: r["dir"].split("-")[1] in ("zh", "ja", "th")
            c = {s: [chrf(r["hyp"][s], r["ref"], cjk(r)) for r in rs] for s in STYLES}
            df = [b - a for a, b in zip(c["old"], c["new"])]
            lo, hi = boot(df, rnd)
            mc = {s: [mh(r["hyp"][s], r) for r in rs] for s in STYLES}
            mt = sum(len(r["must"]) for r in rs)
            hit = {s: sum(m or 0 for m, _ in mc[s]) for s in STYLES}
            bad = {s: sum(b for _, b in mc[s]) for s in STYLES}
            diff = sum(r["hyp"]["old"] != r["hyp"]["new"] for r in rs)
            L.append(f"| {dd} | {len(rs)} | {diff} | {sum(c['old']) / len(rs):.1f} | {sum(c['new']) / len(rs):.1f} | {sum(df) / len(rs):+.2f} [{lo:+.2f}, {hi:+.2f}] | "
                     f"{100 * hit['old'] / max(1, mt):.1f}% / {100 * hit['new'] / max(1, mt):.1f}% | {bad['old']} / {bad['new']} |")
    (out / "report.md").write_text("\n".join(L) + "\n", encoding="utf-8")
    print("\n".join(L))


def main():
    if sys.argv[1:2] == ["merge"]:
        return merge(sys.argv[2], sys.argv[3:])
    if sys.argv[1:2] == ["report"]:
        return report(sys.argv[2], sys.argv[3])
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["run"]); ap.add_argument("cli"); ap.add_argument("gguf"); ap.add_argument("out")
    ap.add_argument("--threads", type=int, default=4); ap.add_argument("--langs", default="en")
    ap.add_argument("--adult-max", type=int, default=200)
    run(ap.parse_args())


if __name__ == "__main__":
    main()
