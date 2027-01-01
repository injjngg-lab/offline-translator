#!/usr/bin/env python3
"""地道尺子（G1，用户 12-27 同意清单第三轮“分下去”）：每方向几百句日常对话，每轮固定量两栏——
“整句意思对”（2、3 分）和“又对又地道”（3 分），逐条记进 tests/acceptance/history/，以后地道微调就拿它判断有没有变好。

和 context_turns.py 的区别：那边只评几档译文不一样的句子（比哪档前文好）；这把尺子每句都评，数字能跨轮比。
翻法照 App：快速档小模型带前 2 句（Settings.FAST_AUTO_TURNS；越↔中不带，FAST_AUTO_TURNS_BY_DIR），混元带前 5 句（HQ_AUTO_TURNS），前文的译文用模型自己刚翻的。

题目（都是两人轮流说、一方说中文、普通日常内容、没进过任何训练料，check 子命令会查）：
  - tests/natural/ctx_dialogues/<语言>.jsonl：英日韩越泰各 100 段 × 6 句（D-021E 写的）
  - tests/natural/ruler/more/<语言>.jsonl：尺子另加的（中↔英先多加 100 段）
  不用 tests/natural/dialogues.jsonl 和 tests/kaggle/vnx/context_dialogues.txt：这两份的句子进过小模型微调料。

用法：
  ruler.py check                                         # 题目有没有混进训练料、每方向几句
  ruler.py tr vnx|hy <cli> <模型.gguf> <输出目录> [--langs en] [--threads 4]
  ruler.py paper <卷子目录> <系统名=译文目录> …           # 几个系统合一份盲评卷（译文一样的合并成一个选项）
  ruler.py report <卷子目录> <标题> [--record 轮次]       # api_judge 打完分后出报告；--record 记进逐条历史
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
TURNS = {"vnx": 2, "hy": 5, "mil": 0}   # mil：老挝/印地语专用模型（MiLMMT），App 里不带前文；   # 同 Settings.FAST_AUTO_TURNS / HQ_AUTO_TURNS（App 默认“自动”）
VNX_TURNS_BY_DIR = {("vi", "zh"): 0, ("zh", "vi"): 0}   # 同 Settings.FAST_AUTO_TURNS_BY_DIR（D-001VN：越↔中快速档不带前文）
# 候选模型筛查（D-001KO）：tr cand:<名字>，提示词照各自模型卡，先不带前文（最不利的条件；过了筛再按它支持的写法加）
EN_NAMES = {"zh": "Chinese", "en": "English", "ja": "Japanese", "ko": "Korean", "vi": "Vietnamese", "th": "Thai"}
EN_CODES = {"zh": "zh-Hans"}


def cand_prompt(name, text, s, t):
    """返回 (提示词, 是否原样喂)。index2b：B 站 Index-Translate 模型卡的中文模板；mini2b：MiniTranslator 模型卡；
    tgemma4b：TranslateGemma 对话模板渲染出来的文字；rosetta4b：模型卡的 instruction/source/translation 三段（角色名不是通用的，自己拼）"""
    sn, tn = EN_NAMES[s], EN_NAMES[t]
    if name.startswith("index"):
        return f"请将以下{ct.HY_NAMES[s]}文本翻译为{ct.HY_NAMES[t]}，直接输出翻译结果，不要进行任何解释。\n\n{text}", False
    if name.startswith("mini"):
        # 对话模板要带 enable_thinking=False（模型卡），llama.cpp 的简化模板带不上，自己拼：不然先“思考”几十秒还答错
        return (f"<|im_start|>user\nTranslate the following text into {tn}. Output only the translation:\n{text}<|im_end|>\n"
                f"<|im_start|>assistant\n<think>\n\n</think>\n\n"), True
    if name.startswith("tgemma"):
        sc, tc = EN_CODES.get(s, s), EN_CODES.get(t, t)
        return (f"You are a professional {sn} ({sc}) to {tn} ({tc}) translator. Your goal is to accurately convey the meaning and nuances of the "
                f"original {sn} text while adhering to {tn} grammar, vocabulary, and cultural sensitivities.\nProduce only the {tn} translation, "
                f"without any additional explanations or commentary. Please translate the following {sn} text into {tn}:\n\n\n{text}"), False
    if name.startswith("rosetta"):
        src = json.dumps({"text": text}, ensure_ascii=False)
        return (f"<start_of_turn>instruction\nTranslate the user's text to {tn}.\nOutput format: JSON\n"
                f"Provide the final translation immediately without any other text.<end_of_turn>\n<start_of_turn>source\n{src}<end_of_turn>\n"
                f"<start_of_turn>translation\n"), True
    if name.startswith("plamo"):   # PLaMo 3 Translate：和 tests/mt_big/run_eval.py 的 plamo 引擎同一个提示词（带普通术语）
        sys.path.insert(0, str(ROOT / "tests/adult_dialogue"))
        import prompts
        return prompts.plamo_prompt(text, s, t, False), False
    raise SystemExit(f"不认识的候选：{name}")


def cand_clean(name, out):
    out = re.sub(r"<think>.*?</think>", "", out, flags=re.S).strip()
    if name.startswith("plamo"):   # 偶尔在开头带出标记残片
        out = out.lstrip(">").lstrip()
    if name.startswith("rosetta"):
        m = re.search(r"\{.*\}", out, re.S)
        try:
            out = json.loads(m.group(0))["text"]
        except (ValueError, KeyError, TypeError, AttributeError):
            m2 = re.search(r'"text"\s*:\s*"(.*)', out, re.S)
            out = m2.group(1).rstrip('"} \n') if m2 else out
    return " ".join(str(out).split())

SOURCES = [ROOT / "tests/natural/ctx_dialogues", ROOT / "tests/natural/ruler/more"]
TRAIN = [ROOT / "tests/kaggle"]   # 微调料都在这下面


def dialogues(langs):
    out = []
    for d in SOURCES:
        for f in sorted(d.glob("*.jsonl")):
            if f.stem not in langs:
                continue
            by = defaultdict(list)
            for ln in f.read_text(encoding="utf-8").splitlines():
                if ln.strip():
                    r = json.loads(ln)
                    by[r["dlg"]].append(r)
            out += [[dict(id=r["id"], s=r["s"], t=r["t"], src=r["src"]) for r in sorted(rs, key=lambda r: r["n"])] for rs in by.values()]
    return out


def check():
    """题目不能进过训练料（用户 12-25 判分规则：题目和译文不拿去训练）；报每方向句数"""
    import gzip
    blob = []
    for d in TRAIN:
        for f in d.rglob("*"):
            if not f.is_file() or f.stat().st_size > 200_000_000:
                continue
            try:
                blob.append(gzip.open(f, "rt", encoding="utf-8").read() if f.suffix == ".gz" else f.read_text(encoding="utf-8"))
            except (OSError, UnicodeDecodeError, EOFError):
                pass
    blob = "\n".join(blob)
    n, leak = defaultdict(int), []
    for d in dialogues({"en", "ja", "ko", "vi", "th"}):
        for r in d:
            n[f"{r['s']}→{r['t']}"] += 1
            if len(r["src"]) >= 12 and r["src"] in blob:
                leak.append(r["id"])
    for k in sorted(n):
        print(f"{k}: {n[k]} 句")
    print("混进训练料的题目：", len(leak), leak[:10])
    return 1 if leak else 0


def tr(a):
    out = Path(a.out); out.mkdir(parents=True, exist_ok=True)
    dls = dialogues(set(a.langs.split(",")))
    n = TURNS.get(a.engine, 0) if a.turns is None else a.turns   # --turns：量带几句前文合适（D-001KO）
    res = [[dict(r, hyp="") for r in d] for d in dls]
    ms, cnt = 0.0, 0
    if a.engine == "mil":
        sys.path.insert(0, str(ROOT / "tests/adult_dialogue"))
        import prompts
        hy = ct.Hy(a.cli, a.gguf, a.threads)
        for di, d in enumerate(res):
            for r in d:
                r["hyp"], t = hy(prompts.milmmt_prompt(r["src"], r["s"], r["t"]))
                ms += t; cnt += 1
            if di % 20 == 19:
                print("对话", di + 1, "/", len(res), flush=True)
    elif a.engine.startswith("cand:"):
        import os
        name = a.engine[5:]
        raw = cand_prompt(name, "x", "ko", "zh")[1]
        if raw:
            os.environ["MT_RAW_PROMPT"] = "1"
        hy = ct.Hy(a.cli, a.gguf, a.threads)
        for di, d in enumerate(res):
            for r in d:
                h, t = hy(cand_prompt(name, r["src"], r["s"], r["t"])[0])
                r["hyp"] = cand_clean(name, h); ms += t; cnt += 1
            if di % 20 == 19:
                print("对话", di + 1, "/", len(res), flush=True)
        n = 0
    elif a.engine == "hy":
        hy = ct.Hy(a.cli, a.gguf, a.threads)
        for di, d in enumerate(res):
            for k, r in enumerate(d):
                h, t = hy(ct.hy_prompt(r["src"], r["s"], r["t"], ct.hy_ctx(d[:k], r["s"], n)))
                r["hyp"] = h; ms += t; cnt += 1
            if di % 20 == 19:
                print("对话", di + 1, "/", len(res), flush=True)
    else:
        load = min(ct.run_vnx(a.cli, a.gguf, a.threads, "en", "zh", ["OK"])[1] for _ in range(3))
        for k in range(max(map(len, res))):
            by = defaultdict(list)
            for di, d in enumerate(res):
                if k < len(d):
                    by[(d[k]["s"], d[k]["t"])].append(di)
            for (s, t), dis in by.items():
                lines = []
                for di in dis:
                    src, pre = ct.vnx_ctx(res[di][:k], s, VNX_TURNS_BY_DIR.get((s, t), n))
                    lines.append(f"{pre}\x1f{src}{res[di][k]['src']}" if pre else res[di][k]["src"])
                hyps, dt = ct.run_vnx(a.cli, a.gguf, a.threads, s, t, lines)
                for di, h in zip(dis, hyps):
                    res[di][k]["hyp"] = h
                ms += max(0.0, dt - load); cnt += len(dis)
    with open(out / "hyp.jsonl", "w", encoding="utf-8") as f:
        for d in res:
            for r in d:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")
    (out / "timing.json").write_text(json.dumps({"ms_per_line": round(ms / max(1, cnt), 1), "lines": cnt, "turns": n}, indent=1))
    print(a.engine, "句子", cnt, "每句", round(ms / max(1, cnt), 1), "毫秒")


def paper(out, systems):
    """每句都出题；前文给原话（最多 5 句）；几个系统译文一样（只差标点也算）的合并成一个选项，不写来源"""
    out = Path(out); out.mkdir(parents=True, exist_ok=True)
    hyp, timing = {}, {}
    for spec in systems:
        name, d = spec.split("=", 1)
        timing[name] = {p.parent.name: json.loads(p.read_text())["ms_per_line"] for p in sorted(Path(d).rglob("timing.json"))}
        rows = []
        for p in sorted(Path(d).rglob("hyp.jsonl")):
            rows += [json.loads(x) for x in p.read_text(encoding="utf-8").splitlines() if x.strip()]
        hyp[name] = {r["id"]: r for r in rows}
    names = list(hyp)
    ids = [i for i in hyp[names[0]] if all(i in hyp[n] for n in names)]
    byd = defaultdict(list)
    for i in ids:
        byd[i.rsplit("-", 1)[0]].append(hyp[names[0]][i])
    rnd = random.Random(27)
    blocks, key, q = [], {}, 0
    for d in byd.values():
        d.sort(key=lambda r: int(r["id"].rsplit("-", 1)[1]))
        for k, r in enumerate(d):
            opts = defaultdict(list)
            for n in names:
                opts[ct.tidy(hyp[n][r["id"]]["hyp"], r["t"])].append(n)
            q += 1
            items = list(opts.items()); rnd.shuffle(items)
            head = [f"{q}. [{r['s']}→{r['t']}]"]
            if k:
                head.append("前文：" + " / ".join(f"{ct.LANG_NAME[h['s']]}：{h['src']}" for h in d[max(0, k - 5):k]))
            head.append("原文：" + r["src"])
            blocks.append("\n".join(head + [f"{'abcdefgh'[i]} {h}" for i, (h, _) in enumerate(items)]))
            key[str(q)] = {"id": r["id"], "dir": f"{r['s']}→{r['t']}", "opts": ["+".join(ns) for _, ns in items]}
    (out / "paper.txt").write_text("\n\n".join(blocks) + "\n", encoding="utf-8")
    (out / "paper.key.json").write_text(json.dumps({"systems": names, "timing": timing, "key": key}, ensure_ascii=False, indent=0))
    print("系统", names, "题数", q, "选项", sum(len(v["opts"]) for v in key.values()))


def ci(xs, rnd, reps=2000):
    if not xs:
        return 0.0, 0.0
    bs = sorted(sum(rnd.choices(xs, k=len(xs))) / len(xs) for _ in range(reps))
    return bs[int(reps * 0.025)], bs[int(reps * 0.975) - 1]


def report(out, title, rnd_label=None):
    out = Path(out)
    k = json.loads((out / "paper.key.json").read_text(encoding="utf-8"))
    sc = json.loads((out / "scores.json").read_text(encoding="utf-8"))
    names, key = k["systems"], k["key"]
    # 每系统每句：(意思对的比例, 又对又地道的比例, 直译错的比例)，两位评分员平均
    S = {n: {} for n in names}
    agree = [0, 0]
    for q, v in key.items():
        rs = sc["scores"].get(q)
        if not rs or any(not r or len(r) != len(v["opts"]) for r in rs):
            continue
        for i, lab in enumerate(v["opts"]):
            g = [int(r[i]) for r in rs]
            if len(g) == 2:
                agree[0] += (g[0] >= 2) == (g[1] >= 2); agree[1] += 1
            for n in lab.split("+"):
                S[n][q] = (sum(x >= 2 for x in g) / len(g), sum(x == 3 for x in g) / len(g), sum(x == 1 for x in g) / len(g))
    qs = [q for q in key if all(q in S[n] for n in names)]
    dirs = sorted({key[q]["dir"] for q in qs}, key=lambda d: (d.endswith("zh") is False, d))
    rnd = random.Random(1)
    L = [f"# {title}", "",
         f"有效题 {len(qs)}（每句都评），两位评分员（意思对错一致 {100 * agree[0] / max(1, agree[1]):.0f}%），花费约 ${sc.get('cost_usd', 0):.2f}。",
         "打分规则见 tests/natural/README.md：先看整句意思对（2、3 分），再看又对又地道（3 分）。括号里是 95% 区间。", ""]
    L += ["| 方向 | 句数 | " + " | ".join(f"{n} 意思对 | {n} 又对又地道" for n in names) + " |",
          "|---|---|" + "---|---|" * len(names)]
    for dd in dirs + ["全部"]:
        qd = [q for q in qs if dd == "全部" or key[q]["dir"] == dd]
        cells = []
        for n in names:
            m = [S[n][q][0] for q in qd]; g = [S[n][q][1] for q in qd]
            lo, hi = ci(m, rnd); glo, ghi = ci(g, rnd)
            cells.append(f"{100 * sum(m) / len(m):.1f}% ({100 * lo:.0f}–{100 * hi:.0f})")
            cells.append(f"{100 * sum(g) / len(g):.1f}% ({100 * glo:.0f}–{100 * ghi:.0f})")
        L.append(f"| {dd} | {len(qd)} | " + " | ".join(cells) + " |")
    if len(names) > 1:
        b = names[0]
        L += ["", f"## 和 {b} 配对比（同一批句子；区间含 0 就是分不开）", "",
              "| 方向 | 系统 | 意思对差 | 又对又地道差 |", "|---|---|---|---|"]
        for dd in dirs + ["全部"]:
            qd = [q for q in qs if dd == "全部" or key[q]["dir"] == dd]
            for n in names[1:]:
                dm = [S[n][q][0] - S[b][q][0] for q in qd]; dg = [S[n][q][1] - S[b][q][1] for q in qd]
                (lo, hi), (glo, ghi) = ci(dm, rnd), ci(dg, rnd)
                L.append(f"| {dd} | {n} | {100 * sum(dm) / len(dm):+.1f} [{100 * lo:+.1f}, {100 * hi:+.1f}] | "
                         f"{100 * sum(dg) / len(dg):+.1f} [{100 * glo:+.1f}, {100 * ghi:+.1f}] |")
    for n, tm in k.get("timing", {}).items():
        if tm:
            L.append(f"\n{n} 每句耗时（电脑，扣掉加载）：" + "、".join(f"{sub} {v} 毫秒" for sub, v in tm.items()))
    (out / "report.md").write_text("\n".join(L) + "\n", encoding="utf-8")
    print("\n".join(L))
    if rnd_label:
        sys.path.insert(0, str(ROOT / "tests/acceptance"))
        import case_history
        for n in names:
            for col, idx in (("meaning", 0), ("natural", 1)):
                res = {key[q]["id"]: round(S[n][q][idx], 2) for q in qs}
                p = case_history.record(f"natural_ruler.{n}.{col}", rnd_label, res,
                                        note=f"{title}；{'整句意思对' if idx == 0 else '又对又地道'}（两位评分员平均）")
                print("记进", p.relative_to(ROOT))


def main():
    if sys.argv[1:2] == ["check"]:
        return check()
    if sys.argv[1:2] == ["paper"]:
        return paper(sys.argv[2], sys.argv[3:])
    if sys.argv[1:2] == ["report"]:
        ap = argparse.ArgumentParser(); ap.add_argument("cmd"); ap.add_argument("out"); ap.add_argument("title")
        ap.add_argument("--record")
        a = ap.parse_args()
        return report(a.out, a.title, a.record)
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["tr"]); ap.add_argument("engine", help="vnx | hy | mil | cand:<候选名>")
    ap.add_argument("cli"); ap.add_argument("gguf"); ap.add_argument("out")
    ap.add_argument("--langs", default="en"); ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--turns", type=int, default=None)
    t0 = time.time()
    tr(ap.parse_args())
    print("用时", round(time.time() - t0), "秒")


if __name__ == "__main__":
    sys.exit(main())
