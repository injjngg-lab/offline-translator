"""新词翻译评测（R70，D-001W）：tests/new_words/cases.jsonl 的新词例句，按 App 的普通对话提示词翻，看新词翻对没有。

方案（--cfg）：
  hy_base   混元，不加新词术语（改之前）          hy_terms  混元，加新词术语（App 现在）
  vnx_raw   VoxNexus 快模型直接翻（改之前）       vnx_plain 快模型，新词先换成普通说法（App 现在）
  mil_raw   老挝语专用 MiLMMT 直接翻              mil_plain MiLMMT，新词先换成普通说法
  vnx_mix / mil_mix  快模型，新词先直接换成目标语言译法（代码混写）
  vnx_ph    快模型，所有新词都换成占位符 Z1，译完换回译法（丢了记 lost；D-008W 用来给每个词条定用哪种做法）
  vnx_app   App 现在（D-008W/D-010W）：词条 ph 标了的用占位符，pl 标了的换普通说法，其余混写；占位符丢了用混写重翻一遍
  vnx_old   D-010W 之前：ph 用占位符，其余全混写    vnx_hyb  ph 用占位符，其余全换普通说法
  --plain-only 只跑普通词条（不含成人向）
用法：
  python3 run_eval.py run 方案 mt_cli或voxnexus-mt-cli 模型.gguf 输出.jsonl [--shard 2/8] [--dirs zh-en,en-zh] [--threads 4]
  python3 run_eval.py report 报告.md 结果1.jsonl 结果2.jsonl ...
新词算翻对：译文里出现词条给的译法或可接受的说法之一（不分大小写，中日泰老忽略空格）。另算 chrF（有参考译文的方向）。
不该命中的句子（neg）只看提示词里有没有混进新词术语（应为 0）。
"""
import json
import re
import subprocess
import sys
import time
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / "tests/adult_dialogue"))
sys.path.insert(0, str(ROOT / "tests/bench"))
import eval as E  # noqa: E402
import new_words as N  # noqa: E402
import prompts  # noqa: E402
import proper_names_asia as PA  # noqa: E402

VNX_DIRS = {"en-zh", "zh-th", "th-zh", "vi-zh", "zh-vi", "ja-zh", "zh-ja", "ko-zh", "zh-ko", "zh-en"}   # App ModelCatalog.VNX_DIRECTIONS + 可选 zh-en
MIL_DIRS = {"lo-zh", "zh-lo"}


def load(argv):
    cs = [json.loads(l) for l in (HERE / "cases.jsonl").read_text(encoding="utf-8").splitlines() if l.strip()]
    cs = [c for c in cs if not c.get("neg")]
    if "--ex0" in argv:   # 每个词条每个方向只取第 1 句例句（先看大数，省云端排队）
        cs = [c for c in cs if c["id"].split("-")[-2] == "0"]
    if "--ex" in argv:   # 只取第 N 句例句（D-010W：第 1 句用来逐词条挑做法，复核用没参与挑选的第 2 句）
        n = argv[argv.index("--ex") + 1]
        cs = [c for c in cs if c["id"].split("-")[-2] == n]
    if "--plain-only" in argv:
        cs = [c for c in cs if not c.get("adult")]
    if "--dirs" in argv:
        ds = set(argv[argv.index("--dirs") + 1].split(","))
        cs = [c for c in cs if f"{c['src_lang']}-{c['tgt_lang']}" in ds]
    if "--shard" in argv:
        i, n = map(int, argv[argv.index("--shard") + 1].split("/"))
        cs = [c for k, c in enumerate(cs) if k % n == i - 1]
    return cs


def norm(s, lang):
    s = s.lower()
    return "".join(s.split()) if lang in ("zh", "ja", "th", "lo") else " ".join(s.split())


def hit(out, want, lang):
    o = norm(out, lang)
    return any(norm(w, lang) in o for w in want if w)


KO_ENDS = ("하다", "되다", "다", "요")


def _units(s, lang):
    """宽松比对用的单位：有空格的语言按词，其他按相邻两字"""
    if lang in ("en", "vi", "ko"):
        return [w for w in re.findall(r"\w+", s.lower()) if w]
    t = norm(s, lang)
    return [t[i:i + 2] for i in range(len(t) - 1)] or [t]


def loose_hit(out, want, lang, share=0.75):
    """宽松翻对（D-003W）：逐字命中，或韩语去掉动词词尾后命中，或长短语（≥3 个词 / ≥4 个字）有四分之三的词/两字组出现在译文里。
    只用来看真实缺口，原来的逐字翻对率照旧报、照旧和历史比。"""
    if hit(out, want, lang):
        return True
    o = norm(out, lang)
    for w in want:
        if not w:
            continue
        if lang == "ko":
            stem = norm(w, lang)
            for e in KO_ENDS:
                if stem.endswith(e) and len(stem) > len(e) + 1:
                    stem = stem[:-len(e)]
                    break
            if stem != norm(w, lang) and stem in o:
                return True
        u = _units(w, lang)
        if len(u) >= 3:
            ou = set(_units(out, lang))
            if sum(x in ou for x in u) >= share * len(u):
                return True
    return False


def run(argv):
    cfg, cli, gguf, outp = argv[:4]
    th = argv[argv.index("--threads") + 1] if "--threads" in argv else "4"
    cs = load(argv)
    if cfg.startswith("vnx"):
        cs = [c for c in cs if f"{c['src_lang']}-{c['tgt_lang']}" in VNX_DIRS]
    if cfg.startswith("mil"):
        cs = [c for c in cs if f"{c['src_lang']}-{c['tgt_lang']}" in MIL_DIRS]
    N.ENABLED = cfg != "hy_base"
    prompts.PLAIN_FOR_UNGLOSSED = cfg.endswith("_plain")
    prompts.MIX_FOR_MIL = False   # 混写由下面按 cfg 显式做（mil_raw 是直接翻的对照）
    res = []
    if cfg.startswith(("hy", "mil")):
        lines = []
        for c in cs:
            s, t = c["src_lang"], c["tgt_lang"]
            N.FORCE_INTIMATE = bool(c.get("adult"))   # 成人向新词例句按亲密模式开着翻
            x = N.shared().mix(c["src"], s, t, bool(c.get("adult"))) if cfg.endswith("_mix") else c["src"]
            pr = prompts.milmmt_prompt(x, s, t) if cfg.startswith("mil") else prompts.build("prod", c["src"], s, t)
            lines.append(pr.replace("\n", "\\n"))
        p = subprocess.run([cli, gguf, th], input="\n".join(lines) + "\n", capture_output=True, text=True, errors="replace")
        raw = [json.loads(l) for l in p.stdout.splitlines() if l.startswith('{"out"')]
        assert len(raw) == len(lines), (len(raw), len(lines), p.stderr[-2000:])
        res = [(E.clean(r["out"]), r["total_ms"], pr) for r, pr in zip(raw, lines)]
    else:
        by = defaultdict(list)
        for k, c in enumerate(cs):
            by[(c["src_lang"], c["tgt_lang"])].append(k)
        res = [None] * len(cs)
        tmp = Path("vnx_in.txt")
        for (s, t), ks in by.items():
            nw = N.shared()

            def vnx(lines):
                tmp.write_text("\n".join(x.replace("\n", " ") for x in lines) + "\n", encoding="utf-8")
                p = subprocess.run([cli, "-m", gguf, "-s", s, "-t", t, "-f", str(tmp), "--output-nul", "-th", th, "-tb", th],
                                   capture_output=True, text=True, errors="replace")
                o = p.stdout.split("\0")[:len(lines)]
                assert len(o) == len(lines), (s, t, len(o), len(lines), p.stderr[-2000:])
                return [y.strip() for y in o]
            ad = lambda k: bool(cs[k].get("adult"))
            ins = [[] for _ in ks]
            if cfg in ("vnx_ph", "vnx_app", "vnx_hyb", "vnx_old"):
                q = [nw.mix_ph(cs[k]["src"], s, t, ad(k), force=cfg == "vnx_ph", rest={"vnx_hyb": "plain", "vnx_old": "mix"}.get(cfg)) for k in ks]
                xs, ins = [a for a, _ in q], [b for _, b in q]
            elif cfg.endswith("_mix"):
                xs = [nw.mix(cs[k]["src"], s, t, ad(k)) for k in ks]
            else:
                xs = [nw.plain(cs[k]["src"], s, ad(k)) if prompts.PLAIN_FOR_UNGLOSSED else cs[k]["src"] for k in ks]
            t0 = time.time()
            o = [PA.fix_output(y, i, t) if i else y for y, i in zip(vnx(xs), ins)]
            redo = [n for n, y in enumerate(o) if y is None]
            lost = set(redo)
            if redo:   # App: 占位符丢了，用混写的原文再翻一遍
                for n, y in zip(redo, vnx([nw._mix_pl(cs[ks[n]]["src"], s, t, ad(ks[n]), {"vnx_hyb": "plain", "vnx_old": "mix"}.get(cfg)) for n in redo])):
                    o[n] = y
            dt = (time.time() - t0) * 1000 / len(ks)
            for n, (k, y, x) in enumerate(zip(ks, o, xs)):
                if cfg in ("vnx_app", "vnx_hyb", "vnx_old"):   # App: fixCopiedText（主播被写成主持人这类固定的错改回来）
                    y = N.fix_copied(y, cs[k]["src"], s, t, ad(k))
                res[k] = (prompts.vnx_plain(y, s, t, False), dt, x, n in lost)
    with open(outp, "w", encoding="utf-8") as f:
        for c, (o, ms, pr, *lost) in zip(cs, res):
            f.write(json.dumps({"id": c["id"], "cfg": cfg, "d": f"{c['src_lang']}-{c['tgt_lang']}", "src": c["src"], "out": o, "ms": ms,
                                "hit": hit(o, c["want"], c["tgt_lang"]), "chrf": E.chrf(o, [c["ref"]]) if c.get("ref") else None,
                                "input": pr, "lost": bool(lost and lost[0])}, ensure_ascii=False) + "\n")


def report(argv):
    outp, files = argv[0], argv[1:]
    rows = defaultdict(lambda: defaultdict(list))
    for fn in files:
        for l in open(fn, encoding="utf-8"):
            r = json.loads(l)
            rows[r["d"]][r["cfg"]].append(r)
    cfgs = ["hy_base", "hy_terms", "vnx_raw", "vnx_plain", "vnx_mix", "vnx_ph", "vnx_app", "vnx_hyb", "vnx_old", "mil_raw", "mil_plain", "mil_mix"]
    md = ["# 新词翻译评测（D-001W）", "", "新词翻对率（译文里出现词条译法/可接受说法之一）/ chrF / 每句毫秒", "",
          "| 方向 | 句数 | " + " | ".join(cfgs) + " |", "|---|---|" + "---|" * len(cfgs)]
    tot = defaultdict(list)
    for d in sorted(rows):
        n = max(len(v) for v in rows[d].values())
        cells = []
        for c in cfgs:
            v = rows[d].get(c)
            if not v:
                cells.append("")
                continue
            tot[c] += v
            ch = [x["chrf"] for x in v if x["chrf"] is not None]
            cells.append(f"{100 * sum(x['hit'] for x in v) / len(v):.1f}% / {sum(ch) / len(ch) if ch else 0:.1f} / {sum(x['ms'] for x in v) / len(v):.0f}")
        md.append(f"| {d} | {n} | " + " | ".join(cells) + " |")
    md.append("| 合计 | | " + " | ".join(f"{100 * sum(x['hit'] for x in tot[c]) / len(tot[c]):.1f}%" if tot[c] else "" for c in cfgs) + " |")
    # D-003W：宽松翻对（韩语去词尾、长短语按词重合）——逐字翻对把动词变形、换个说法都算错，低估了快模型
    cases = {c["id"]: c for c in (json.loads(l) for l in (HERE / "cases.jsonl").read_text(encoding="utf-8").splitlines() if l.strip())}
    def lh(x):
        c = cases.get(x["id"])
        return loose_hit(x["out"], c["want"], c["tgt_lang"]) if c else bool(x["hit"])
    md += ["", "宽松翻对率（韩语去动词词尾、长短语有 3/4 的词或两字组出现也算；只看真实缺口用）", "",
           "| 方向 | " + " | ".join(cfgs) + " |", "|---|" + "---|" * len(cfgs)]
    for d in sorted(rows):
        md.append(f"| {d} | " + " | ".join(f"{100 * sum(lh(x) for x in rows[d][c]) / len(rows[d][c]):.1f}%" if rows[d].get(c) else "" for c in cfgs) + " |")
    md.append("| 合计 | " + " | ".join(f"{100 * sum(lh(x) for x in tot[c]) / len(tot[c]):.1f}%" if tot[c] else "" for c in cfgs) + " |")
    Path(outp).write_text("\n".join(md) + "\n", encoding="utf-8")
    print("\n".join(md))


if __name__ == "__main__":
    {"run": run, "report": report}[sys.argv[1]](sys.argv[2:])
