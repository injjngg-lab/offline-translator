#!/usr/bin/env python3
"""换合成引擎前后对比（D-011）：同一批台词、同一档语速（n），旧合成包和新合成包各跑一遍整链路后，
逐条对上（台词 id + 条件），比识别错误率、翻译分数（COMET / chrF / 关键信息）和从录音进入成人语境。

  python3 tests/speech_e2e/engine_cmp.py --old 旧/score-en --new 新/score-en [--lang en] [--md 输出.md]
目录里是 speech-e2e-bench 的 score-<语言>/detail-mt.jsonl（release 的 bench-<label>-detail.tar.gz 解开）。
从录音进入要用手机同款的打分小模型时，先设 INTIMACY_CLI / INTIMACY_MODELS_DIR（见 tests/bench/intimacy_ft.py）。
"""
import argparse
import collections
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path[:0] = [HERE, os.path.join(ROOT, "tests", "bench", "intimacy")]
import synth  # noqa: E402
import audio_entry  # noqa: E402

CONDS = ("clean", "phone", "noisy")
CZ = dict(clean="干净", phone="外放", noisy="嘈杂")


def load(d):
    out = {}
    with open(os.path.join(d, "detail-mt.jsonl"), encoding="utf-8") as f:
        for line in f:
            r = json.loads(line)
            if r.get("source") == "synth" and r.get("rate") == "n" and r.get("tier") == "standard":
                out[(r["id"].split("@")[0], r["cond"])] = r
    return out


def group(r, scripts):
    s = scripts.get(r["id"].split("@")[0]) or {}
    cat = s.get("cat") or r.get("cat") or ""
    st = s.get("set") or "old"
    if cat == "intimate":
        return "亲密·新台词" if st in ("dev", "held", "held2") else "亲密·老台词"
    return f"普通·{cat}"


def wer(rows, lang):
    e = n = 0
    for r in rows:
        rt, ht = synth.score_tokens(r["text"], lang), synth.score_tokens(r.get("hyp") or "", lang)
        d, i, s = synth.edit_ops(rt, ht)
        e, n = e + d + i + s, n + len(rt)
    return 100.0 * e / max(n, 1)


def mean(xs):
    xs = [x for x in xs if x is not None]
    return sum(xs) / len(xs) if xs else None


def stats(rows, lang):
    ks = [k for r in rows for k in (r.get("keys_mt") or [])]
    return {"n": len(rows), "wer": wer(rows, lang), "comet": mean([r.get("c_hyp") for r in rows]),
            "comet_gold": mean([r.get("c_gold") for r in rows]), "chrf": mean([r.get("f_hyp") for r in rows]),
            "keys": 100.0 * sum(ks) / len(ks) if ks else None}


def entry(rows, lang, sets):
    res = audio_entry.run(lang, rows, sets)
    return res[0] if res else {}


def fmt(x, nd=1):
    return "—" if x is None else f"{x:.{nd}f}"


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--old", required=True)
    ap.add_argument("--new", required=True)
    ap.add_argument("--lang", default="en")
    ap.add_argument("--md", default="")
    ap.add_argument("--names", default="旧（OmniVoice）,新")
    a = ap.parse_args()
    lang = a.lang
    n_old, n_new = a.names.split(",")
    old, new = load(a.old), load(a.new)
    common = sorted(set(old) & set(new))
    only_new = sorted(set(new) - set(old))
    scripts = {r["id"]: r for r in audio_entry.de.load(lang)}
    md = [f"# 换合成引擎对比（{lang}，同一批台词、常速 n 档、逐条对上 {len(common) // 3} 句 × 3 种条件）", ""]
    md += ["## 识别和翻译", "",
           f"| 台词 | 条件 | 句数 | 识别错误率 {n_old} → {n_new} | COMET（从录音） | chrF | 关键信息命中 % |",
           "| --- | --- | --- | --- | --- | --- | --- |"]
    groups = sorted({group(old[k], scripts) for k in common})
    for g in groups + ["全部"]:
        for c in CONDS:
            ks = [k for k in common if k[1] == c and (g == "全部" or group(old[k], scripts) == g)]
            if not ks:
                continue
            so, sn = stats([old[k] for k in ks], lang), stats([new[k] for k in ks], lang)
            md.append(f"| {g} | {CZ[c]} | {len(ks)} | {fmt(so['wer'])}% → {fmt(sn['wer'])}% | {fmt(so['comet'])} → {fmt(sn['comet'])}"
                      f"（原文 {fmt(so['comet_gold'])}） | {fmt(so['chrf'])} → {fmt(sn['chrf'])} | {fmt(so['keys'])} → {fmt(sn['keys'])} |")
    md += ["", "## 从录音进入成人语境（手机同款规则和打分）", "",
           f"| 台词 | 条件 | 从原文 | 从录音 {n_old} → {n_new} | 纯普通对话被判成人话 {n_old} → {n_new} |", "| --- | --- | --- | --- | --- |"]
    for label, sets in (("新台词 dev+held+held2", {"dev", "held", "held2"}), ("老台词", {"old"})):
        ro = [old[k] for k in common]
        rn = [new[k] for k in common]
        eo, en = entry(ro, lang, sets), entry(rn, lang, sets)
        for c in CONDS:
            o, n = eo.get(c), en.get(c)
            if not o or not n:
                continue
            md.append(f"| {label} | {CZ[c]} | {o['ig']}/{o['i']} | {o['ih']} → {n['ih']}（{o['ih'] / max(o['ig'], 1):.0%} → {n['ih'] / max(n['ig'], 1):.0%}） "
                      f"| {o['nh']}/{o['n']} → {n['nh']}/{n['n']} |")
    if only_new:
        rn = [new[k] for k in only_new]
        en = entry(rn, lang, None)
        md += ["", f"只在新包里的 {len(only_new) // 3} 句（旧包没合成过，如新台词组里长得像的普通对照台词）："]
        for c in CONDS:
            n = en.get(c)
            if n:
                st = stats([new[k] for k in only_new if k[1] == c], lang)
                md.append(f"- {CZ[c]}：识别错误率 {fmt(st['wer'])}%，COMET {fmt(st['comet'])}；纯普通对话被判成人话 {n['nh']}/{n['n']}，"
                          f"亲密台词进入 {n['ih']}/{n['i']}")
    out = "\n".join(md) + "\n"
    print(out)
    if a.md:
        with open(a.md, "w", encoding="utf-8") as f:
            f.write(out)


if __name__ == "__main__":
    main()
