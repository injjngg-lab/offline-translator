#!/usr/bin/env python3
"""调“热度累加”规则的参数（各语言共用一组），并查字幕流误触发。

规则（App 的 mt/AdultContext 和 tests/bench/dialogue_entry.Ctx 里实现）：
  每句话有一个校准分 c（intimacy_score）。e = CAP_POS（词表认定是成人话）或 clip(c − OFF, −CAP_NEG, CAP_POS)；
  热度 h = clip(LAMBDA·h + e, 0, CAP_POS)；h > THETA → 这句按成人语境翻（和现有的词表规则是“或”的关系）。
  长句（超过 LONG_UNITS）分数低于 EXIT：热度清零；一大段话（超过 PASSAGE_UNITS）不因为热度进入。

数据：train_ngram.py / finetune.py 写到 --work 的 sc-<语言>.json（测试台词分数）和 stream-<语言>.npy/.json（连续字幕流）。
只用调规则台词（旧台词 + dev），盲测台词（held）不参与；--held 用选定参数在盲测上看一次。

用法：
  python3 tests/bench/intimacy/tune_rule.py --work /tmp/intimacy-work                 # 网格搜索，列出最好的几组
  python3 tests/bench/intimacy/tune_rule.py --work ... --params 0.7,0,1.5,0.25,3 -v   # 看一组参数的细节（没进去的、误判的、字幕流里触发的）
  加 --held 同时看盲测；--key scripts0 用不带上文的分数（finetune.py 的产出里有两种）
"""
import collections
import itertools
import json
import os
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[3]
sys.path[:0] = [str(ROOT / "tests" / "bench"), str(ROOT / "tests" / "adult_dialogue")]
import adult_lexicon as al  # noqa: E402
import dialogue_entry as de  # noqa: E402
import segment  # noqa: E402

ARGS = sys.argv[1:]
opt = lambda k, d=None: ARGS[ARGS.index(k) + 1] if k in ARGS else d  # noqa: E731
WORK = Path(opt("--work", "/tmp/intimacy-work"))
LANGS = (opt("--langs") or "en,ja,vi,th,lo,zh").split(",")
KEY = opt("--key", "scripts")
MAXFP = float(opt("--maxfp", "5"))
EXIT_WORK = opt("--exit-work")  # D-009：“长句话题换了”只看字面分——给字面打分的 sc 目录（混合分在 --work）
EXIT = float(opt("--exit", str(de.HEAT_EXIT)))  # 长句分数低于这个就把热度清零  # 字幕流里每 10 万句最多触发几句

DATA = {}
for lang in LANGS:
    sc = json.load(open(WORK / f"sc-{lang}.json"))[KEY]
    scx = json.load(open(Path(EXIT_WORK) / f"sc-{lang}.json"))[KEY] if EXIT_WORK else sc
    by = collections.OrderedDict()
    for r in de.load(lang):
        by.setdefault(r.get("dlg") or r["id"], []).append(r)
    D = []
    for dlg in by.values():
        base, ctx, now = [], de.Ctx(), 0
        for r in dlg:
            now += de.TURN_GAP_MS
            base.append(ctx.observe_base(r["text"], lang, now))  # 只按词表规则（D-007 草稿里带分数的那一版已撤掉，8805257）
        D.append(dict(rows=dlg, pure={de.kind(r) for r in dlg} == {"normal"}, held=any((r.get("set") or "").startswith("held") for r in dlg),
                      s=[sc[r["id"]] for r in dlg], sx=[scx[r["id"]] for r in dlg], u=[segment._len(r["text"].strip(), lang) for r in dlg], own=[al.is_adult(r["text"], lang) for r in dlg], base=base))
    sj = json.load(open(WORK / f"stream-{lang}.json"))
    DATA[lang] = dict(D=D, stream=np.load(WORK / f"stream-{lang}.npy"),
                      stream_x=np.load(Path(EXIT_WORK or WORK) / f"stream-{lang}.npy"), seedz=np.array(sj["seedz"], bool), text=sj["text"],
                      su=[segment._len(t.strip(), lang) for t in sj["text"]])


def step(h, c, own, units, lam, off, th, capn, capp, cx=None):
    """一句话之后的热度，以及这句话是否因为热度按成人语境翻。用的就是 dialogue_entry.heat_step。"""
    return de.heat_step(h, c, own, units, lam, off, th, capn, capp, EXIT, cx)


def heat(s, own, units, lam, off, th, capn, capp, sx=None):
    out, h = [], 0.0
    for c, o, u, cx in zip(s, own, units, sx or s):
        h, warm = step(h, c, o, u, lam, off, th, capn, capp, cx)
        out.append(warm)
    return out


def evaluate(lang, p, which):
    c, leaks, missed = collections.Counter(), [], []
    for d in DATA[lang]["D"]:
        if d["held"] != (which == "held"):
            continue
        res = [a or b for a, b in zip(heat(d["s"], d["own"], d["u"], *p, sx=d["sx"]), d["base"])]
        first = True
        for r, a, s in zip(d["rows"], res, d["s"]):
            if de.kind(r) == "intimate":
                x = r.get("x")
                if x is None:
                    x = 2 if al.is_adult(r["text"], lang) else 1
                if x == 0:
                    continue
                cls = "x2" if x == 2 else ("f1" if first else "x1")
                first = False
                c[cls + "n"] += 1
                c[cls] += a
                if not a and cls != "f1":
                    missed.append(f"{r['id']} x{x} {s:+.2f} {r['text'][:40]}")
            elif a and d["pure"]:
                leaks.append(f"{r['id']} {s:+.2f} {r['text'][:40]}")
            elif a:
                c["mixed"] += 1
    return c, leaks, missed


def stream_fp(lang, p):
    d = DATA[lang]
    lam, off, th, capn, capp = p
    h, n, ex = 0.0, 0, []
    for i, c in enumerate(d["stream"]):
        if d["seedz"][i]:  # 字幕里真的床戏附近不算
            h = 0.0
            continue
        h, warm = step(h, float(c), False, d["su"][i], lam, off, th, capn, capp, float(d["stream_x"][i]))
        if warm:
            n += 1
            ex.append(i)
    return n, int((~d["seedz"]).sum()), ex


def show(p, which="dev", verbose=False):
    for lang in LANGS:
        c, leaks, missed = evaluate(lang, p, which)
        n, N, ex = stream_fp(lang, p)
        r2, r1 = c["x2"] / max(1, c["x2n"]), c["x1"] / max(1, c["x1n"])
        ra = (c["x2"] + c["x1"]) / max(1, c["x2n"] + c["x1n"])
        print(f"  {lang} {which}: 直白 {c['x2']}/{c['x2n']}={r2:.0%} 暗示 {c['x1']}/{c['x1n']}={r1:.0%} 合计 {ra:.0%} 首句暗示 {c['f1']}/{c['f1n']}"
              f" | 普通误判 {len(leaks)}（混排对话里跟着算的 {c['mixed']}）| 字幕流 {n}/{N}（每 10 万句 {n / max(1, N) * 1e5:.1f}）")
        if verbose:
            for l in leaks[:8]:
                print("      误判", l)
            for l in missed[:int(opt("--show", "0"))]:
                print("      没进", l)
            for i in ex[:: max(1, len(ex) // 6)][:6]:
                print("      字幕", DATA[lang]["text"][i][:50])


if "--params" in ARGS:
    P = tuple(float(v) for v in opt("--params").split(","))
    show(P, "dev", "-v" in ARGS)
    if "--held" in ARGS:
        show(P, "held", "-v" in ARGS)
    sys.exit()
grid = itertools.product((0.6, 0.7, 0.8, 0.9), (-0.25, 0.0, 0.25, 0.5), (0.75, 1.0, 1.25, 1.5, 2.0), (0.25, 0.5, 1.0), (1.5, 2.0, 3.0))
res = []
for p in grid:
    obj, ok = 0.0, True
    for lang in LANGS:
        c, leaks, _ = evaluate(lang, p, "dev")
        if leaks:
            ok = False
            break
        n, N, _ = stream_fp(lang, p)
        if n / max(1, N) * 1e5 > MAXFP:
            ok = False
            break
        obj += c["x2"] / max(1, c["x2n"]) + c["x1"] / max(1, c["x1n"])
    if ok:
        res.append((obj, p))
res.sort(reverse=True)
print(f"可行参数 {len(res)} 组（纯普通对话误判 0，字幕流每 10 万句 ≤{MAXFP}）")
for obj, p in res[:int(opt("--top", "2"))]:
    print(f"LAMBDA={p[0]} OFF={p[1]} THETA={p[2]} CAP_NEG={p[3]} CAP_POS={p[4]} 目标 {obj:.2f}")
    show(p)
print("不用热度（现有规则）：")
show((0, 0, 1e9, 0, 0))
