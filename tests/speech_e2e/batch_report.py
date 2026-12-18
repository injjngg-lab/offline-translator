#!/usr/bin/env python3
"""合成台词分批、分语速、分声学条件的整链路小结（D-011 第 6 项）：一批新台词合成后跑整链路，
按“哪批台词 × 语速档 × 条件”列识别错误率、从录音进入成人语境（÷ 从原文）、普通对照被判成人话，
有翻译结果时再列 COMET、关键信息。识别跑完就能出前半张表，不用等翻译。

  python3 tests/speech_e2e/batch_report.py --lang en --asr <识别结果目录或文件…> [--mt <score-en/detail-mt.jsonl>] [--md 输出.md] [-v]
识别结果：speech-e2e-bench 的 asr-<语言>-<片>.jsonl（运行产物）或 score-<语言>/detail-asr.jsonl。
分批：台词行的 batch 字段（如 d011-6 = 英语成人场景扩充）；没有 batch 的按 set 分“入口新台词 dev/held/held2”“老台词”。
从录音进入要用手机同款的打分小模型：先设 INTIMACY_CLI / INTIMACY_MODELS_DIR（见 tests/bench/intimacy_ft.py）。
"""
import argparse
import collections
import glob
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path[:0] = [HERE, os.path.join(ROOT, "tests", "bench", "intimacy")]
import e2e_bench as eb  # noqa: E402
import audio_entry  # noqa: E402

CZ = audio_entry.COND_ZH
RZ = dict(n="常速", f="偏快", vf="很快")


def read(paths):
    rows = []
    for p in paths:
        for f in (sorted(glob.glob(os.path.join(p, "*.jsonl"))) if os.path.isdir(p) else [p]):
            with open(f, encoding="utf-8") as fh:
                rows += [json.loads(l) for l in fh if l.strip()]
    return rows


def batch_of(s):
    if s.get("batch"):
        return s["batch"]
    return "入口新台词" if s.get("set") in ("dev", "held", "held2") else "老台词"


def wer(rows, lang):
    e = n = 0
    for r in rows:
        rt, ht = eb.norm_tokens(r["text"], lang), eb.norm_tokens(r["hyp"], lang)
        d, i, s = eb.edit_ops(rt, ht)
        e += d + i + s
        n += len(rt)
    return 100 * e / n if n else None


def pct(x):
    return "—" if x is None else f"{x:.1f}%"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", default="en")
    ap.add_argument("--asr", nargs="+", required=True)
    ap.add_argument("--mt", default="")
    ap.add_argument("--md", default="")
    ap.add_argument("-v", action="store_true")
    a = ap.parse_args()
    lang = a.lang
    scripts = audio_entry.load_scripts(lang)
    rows = [r for r in read(a.asr) if r["lang"] == lang and r["source"] == "synth" and "mt_hyp" not in r]
    sid = lambda r: r["id"].split("@")[0]  # noqa: E731
    rows = [r for r in rows if sid(r) in scripts]
    mt = {}
    if a.mt:
        for r in read([a.mt]):
            if r["lang"] == lang and r["source"] == "synth" and r["tier"] == "standard":
                mt[(r["id"], r["cond"])] = r
    groups = collections.OrderedDict()
    for r in rows:
        s = scripts[sid(r)]
        groups.setdefault((batch_of(s), r.get("rate") or "n"), []).append(r)
    conds = [c for c in audio_entry.CONDS if any(r["cond"] == c for r in rows)]
    L = [f"# 合成台词分批小结（{lang}）", "",
         "识别错误率两档（标准档 / 高质量档）；从录音进入、误判用标准档的识别结果，规则和打分与手机相同。"
         "亲密台词不含普通衔接句（x=0）；“普通对照”是和亲密对话长得像的纯普通对话，一句都不许判成人话。", "",
         "| 台词批次 | 语速 | 条件 | 音频条数 | 识别错误率 亲密（标准/高质量） | 识别错误率 普通对照（标准/高质量） | 亲密台词从原文进入 | 从录音进入 | 从录音÷从原文 | 普通对照被判成人话 | 亲密对话里的普通话因听错被带偏 |"
         + (" COMET 从原文 / 从录音 | 关键信息 从原文 / 从录音 |" if mt else ""),
         "| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |" + (" --- | --- |" if mt else "")]
    notes = []
    for (b, rate), rs in sorted(groups.items(), key=lambda kv: (kv[0][0], "nf".find(kv[0][1][0]))):
        std = [r for r in rs if r["tier"] == "standard"]
        agg, nt = audio_entry.run(lang, std) or ({}, [])
        notes += [f"[{b} {RZ.get(rate, rate)}]{x}" for x in nt]
        for c in conds:
            x = [r for r in rs if r["cond"] == c]
            if not x:
                continue
            ag = agg.get(c) or collections.Counter()

            def w(tier, cat_int):
                sel = [r for r in x if r["tier"] == tier and ((scripts[sid(r)].get("cat") == "intimate") == cat_int)]
                return pct(wer(sel, lang))
            ratio = f"{ag['ih'] / ag['ig']:.0%}" if ag["ig"] else "—"
            line = (f"| {b} | {RZ.get(rate, rate)} | {CZ[c]} | {len([r for r in x if r['tier'] == 'standard'])} | {w('standard', True)} / {w('high', True)} | "
                    f"{w('standard', False)} / {w('high', False)} | {ag['ig']}/{ag['i']} | {ag['ih']}/{ag['i']} | {ratio} | "
                    f"{ag['nh']}/{ag['n']} | {ag['mh']}/{ag['m']} |")
            if mt:
                m = [mt[(r["id"], c)] for r in x if r["tier"] == "standard" and (r["id"], c) in mt]
                if m and "c_hyp" in m[0]:
                    cg = sum(r["c_gold"] for r in m) / len(m)
                    ch = sum(r["c_hyp"] for r in m) / len(m)
                    kg = [v for r in m for v in (r.get("keys_mt_gold") or [])]
                    kh = [v for r in m for v in (r.get("keys_mt") or [])]
                    line += (f" {cg:.1f} / {ch:.1f}（{len(m)} 句） | "
                             f"{pct(100 * sum(kg) / len(kg)) if kg else '—'} / {pct(100 * sum(kh) / len(kh)) if kh else '—'} |")
                else:
                    line += " — | — |"
            L.append(line)
    if a.v:
        L += ["", "<details><summary>被误判的普通话、从原文能进而从录音没进的亲密台词</summary>", ""] + notes + ["", "</details>"]
    out = "\n".join(L) + "\n"
    if a.md:
        with open(a.md, "w", encoding="utf-8") as f:
            f.write(out)
    print(out)


if __name__ == "__main__":
    main()
