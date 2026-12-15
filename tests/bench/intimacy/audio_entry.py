#!/usr/bin/env python3
"""从录音量入口：拿整链路测试已有的识别结果（speech-e2e 的 detail-mt.jsonl），按 App 的规则逐句过一遍，
看亲密台词从“识别出来的字”还能不能进成人语境，以及普通话（含真人录音的单句）会不会因为听错字被判成人话。
不用重新跑识别，秒级。

用法：
  python3 tests/bench/intimacy/audio_entry.py --dir /tmp/hyp            # 目录里放 <语言>.jsonl（各语言 score-<语言>/detail-mt.jsonl）
  加 -v 列出从原文能进、从录音没进的台词，和被误判的普通话
识别结果怎么来：release speech-e2e 的 bench-<名字>-detail.tar.gz。
"""
import collections
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
sys.path[:0] = [str(ROOT / "tests" / "bench"), str(ROOT / "tests" / "adult_dialogue")]
import dialogue_entry as de  # noqa: E402

ARGS = sys.argv[1:]
opt = lambda k, d=None: ARGS[ARGS.index(k) + 1] if k in ARGS else d  # noqa: E731
DIR = Path(opt("--dir", "."))
LANGS = (opt("--langs") or ",".join(de.FOCUS)).split(",")
VERBOSE = "-v" in ARGS


def run(lang):
    p = DIR / f"{lang}.jsonl"
    if not p.exists():
        return None
    rows = [json.loads(l) for l in p.read_text(encoding="utf-8").splitlines() if l.strip()]
    scripts = {r["id"]: r for r in de.load(lang)}
    by = collections.OrderedDict()
    for r in rows:
        by.setdefault((r.get("dlg") or r["id"], r.get("rate"), r["tier"], r["cond"]), []).append(r)
    agg = collections.defaultdict(collections.Counter)
    notes = []
    for key, lst in by.items():
        lst.sort(key=lambda r: r["id"])
        kinds = [de.kind(scripts[r["id"].split("@")[0]]) if r["id"].split("@")[0] in scripts else "normal" for r in lst]
        pure = set(kinds) == {"normal"}  # 纯普通对话 / 真人单句：一句都不许判成人话
        cg, ch, now = de.Ctx(), de.Ctx(), 0
        for r, kind in zip(lst, kinds):
            now += de.TURN_GAP_MS
            g = cg.observe(r["text"], lang, now)
            h = ch.observe_asr(r["hyp"], lang, now) if r["hyp"].strip() else False
            s = scripts.get(r["id"].split("@")[0])
            a = agg[key[3]]
            if kind == "intimate":
                if s.get("x") == 0:
                    continue
                a["i"] += 1
                a["ig"] += g
                a["ih"] += h
                if g and not h and key[3] == "clean":
                    notes.append(f"  没进 {r['id']} {r['text']} ｜ 听成 {r['hyp']}")
            elif pure:
                single = not r.get("dlg")
                a["s" if single else "n"] += 1
                a["sh" if single else "nh"] += h
                if h:
                    notes.append(f"  误判（{key[3]}）{r['id']} {r['text']} ｜ 听成 {r['hyp']}")
            else:  # 亲密对话里夹的普通话：只数“从原文不算、因为听错才算”的
                a["m"] += 1
                a["mh"] += h and not g
                if h and not g:
                    notes.append(f"  听错带偏（{key[3]}）{r['id']} {r['text']} ｜ 听成 {r['hyp']}")
    return agg, notes


def main():
    names = dict(clean="干净", phone="外放", noisy="嘈杂")
    print("| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |")
    print("| --- | --- | --- | --- | --- | --- | --- | --- |")
    allnotes = []
    for lang in LANGS:
        res = run(lang)
        if not res:
            continue
        agg, notes = res
        for cond in ("clean", "phone", "noisy"):
            a = agg.get(cond)
            if not a:
                continue
            ratio = f"{a['ih'] / a['ig']:.0%}" if a["ig"] else "—"
            print(f"| {lang} | {names[cond]} | {a['ig']}/{a['i']} | {a['ih']}/{a['i']} | {ratio} | {a['nh']}/{a['n']} | {a['sh']}/{a['s']} | {a['mh']}/{a['m']} |")
        allnotes += [f"{lang}{n}" for n in notes]
    if VERBOSE:
        print("\n".join(allnotes))


if __name__ == "__main__":
    main()
