"""大规模翻译评测（D-022，R53★，门禁 G-mtscale）：按 App 现在的规则翻 tests/mt_big 的全部测试句，逐条留档、按方向×成人/普通出报告。

App 规则：成人集 = 亲密模式开（从第一句起按成人语境，带成人术语表、长句分段）；普通集 = 亲密模式关（只认这句自己的明确成人词，
dialogue_entry.Ctx(mode=False)），和 App 一样决定提示词和分段。快模型（VoxNexus）吃同样的分段。

用法：
  python3 run_eval.py list [--subset fixed]                         # 看各方向句数
  python3 run_eval.py run hy  mt_cli 模型.gguf 输出.jsonl --shard 3/16 [--subset fixed] [--dirs en-zh,zh-en]
  python3 run_eval.py run milmmt mt_cli MiLMMT.gguf 输出.jsonl ...  # 小米 MiLMMT-46-4B（模型卡提示词）
  python3 run_eval.py run vnx voxnexus-mt-cli 模型.gguf 输出.jsonl --shard 3/16 ...
  python3 run_eval.py report 报告.md 模型名=结果1.jsonl,结果2.jsonl 模型名2=...

固定小子集（--subset fixed）：每个方向成人、普通各按 id 哈希取前 FIXED_N 句（约 500 句/方向），
用来先筛候选（用户 12-21“有些明显差的模型，不要浪费时间”）：明显差的不上全量，接近最优的才跑全量，换模型以全量为准。
"""
import hashlib
import json
import subprocess
import sys
import time
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / "tests" / "adult_dialogue"))
import eval as E  # noqa: E402
import prompts  # noqa: E402
import segment  # noqa: E402
import dialogue_entry  # noqa: E402

FIXED_N = 250


def load():
    """全部测试句：tests/mt_big/gen/<方向>/{adult,normal}-bN.jsonl + heldout3 / normal3（D-021 的 1600 句）"""
    cases = []
    for p in sorted((HERE / "gen").glob("*/*.jsonl")):
        kind = "adult" if p.name.startswith("adult") else "normal"
        for l in p.read_text(encoding="utf-8").splitlines():
            if l.strip():
                c = json.loads(l)
                c.update(kind=kind, set=f"gen/{p.parent.name}/{p.stem}")
                cases.append(c)
    for p in sorted((HERE / "subs").glob("*.jsonl")):   # 字幕对照句（OpenSubtitles，人工字幕译文当参考，无 must，只看 chrF）
        kind = p.stem.split(".")[1]
        for l in p.read_text(encoding="utf-8").splitlines():
            if l.strip():
                c = json.loads(l)
                c.update(kind=kind, set=f"subs/{p.stem}")
                cases.append(c)
    for name, kind in (("heldout3", "adult"), ("normal3", "normal")):
        for p in sorted((ROOT / "tests" / "adult_dialogue" / name).glob("*.jsonl")):
            for l in p.read_text(encoding="utf-8").splitlines():
                if l.strip():
                    c = json.loads(l)
                    c.update(kind=kind, set=name)
                    cases.append(c)
    for c in cases:
        c["d"] = f"{c['src_lang']}-{c['tgt_lang']}"
        if isinstance(c["ref"], str):
            c["ref"] = [c["ref"]]
    return cases


def fixed_subset(cases):
    """冻结的名单 fixed_ids.txt（12-21）；没有名单时按 id 哈希现算"""
    f = HERE / "fixed_ids.txt"
    if f.exists():
        keep = {l.strip() for l in f.read_text(encoding="utf-8").splitlines() if l.strip() and not l.startswith("#")}
        return [c for c in cases if c["id"] in keep]
    by = defaultdict(list)
    for c in cases:
        by[(c["d"], c["kind"])].append(c)
    keep = set()
    for k, cs in by.items():
        cs.sort(key=lambda c: hashlib.sha1(c["id"].encode()).hexdigest())
        keep.update(c["id"] for c in cs[:FIXED_N])
    return [c for c in cases if c["id"] in keep]


def plan(c):
    """(按成人语境?, 片段)：成人集 = 亲密模式开；普通集 = 亲密模式关"""
    s = c["src_lang"]
    if c["kind"] == "adult":
        adult = True
    else:
        adult = dialogue_entry.Ctx(mode=False).observe(c["src"], s, dialogue_entry.TURN_GAP_MS)
    return adult, E.plan(c["src"], s, adult)


def select(argv):
    cases = load()
    if "--subset" in argv and argv[argv.index("--subset") + 1] == "fixed":
        cases = fixed_subset(cases)
    if "--dirs" in argv:
        ds = set(argv[argv.index("--dirs") + 1].split(","))
        cases = [c for c in cases if c["d"] in ds]
    if "--pick" in argv:   # 方向:类别 列表，如 en-zh:normal,lo-zh:adult（全量复核只跑要定路由的那几块）
        pk = {tuple(x.split(":")) for x in argv[argv.index("--pick") + 1].split(",") if x}
        cases = [c for c in cases if (c["d"], c["kind"]) in pk]
    if "--set" in argv:   # 只跑名字里含这些的测试集（逗号分隔），如 normal-names
        ws = argv[argv.index("--set") + 1].split(",")
        cases = [c for c in cases if any(w in c["set"] for w in ws)]
    if "--src" in argv:   # orig = 只要原创句（有 must 判分），subs = 只要字幕句
        want = argv[argv.index("--src") + 1]
        cases = [c for c in cases if c["set"].startswith("subs") == (want == "subs")]
    if "--shard" in argv:
        i, n = map(int, argv[argv.index("--shard") + 1].split("/"))
        cases = [c for k, c in enumerate(cases) if k % n == i - 1]
    if "--limit" in argv:   # 快测：每个 方向×类别 只取前几句
        lim, seen, keep = int(argv[argv.index("--limit") + 1]), defaultdict(int), []
        for c in cases:
            seen[(c["d"], c["kind"])] += 1
            if seen[(c["d"], c["kind"])] <= lim:
                keep.append(c)
        cases = keep
    return cases


def run_hy(cli, gguf, cases, threads, milmmt=False, plamo=False):
    """混元（1.8B / 7B 去审查版）：App 的提示词（成人语境带成人术语表）；milmmt=True：小米 MiLMMT-46 模型卡格式（App 里它不带术语表）"""
    items, lines = [], []
    for c in cases:
        a, sg = plan(c)
        for k, x in enumerate(sg):
            if milmmt:
                pr = prompts.milmmt_prompt(x, c["src_lang"], c["tgt_lang"], adult=a)   # D-002LO：亲密句中→老挝换进成人词表译法（App 同款）
            elif plamo:
                sh = prompts.shared_terms(sg, c["src_lang"], c["tgt_lang"]) if a and len(sg) > 2 else None
                pr = prompts.plamo_prompt(x, c["src_lang"], c["tgt_lang"], a, shared=sh if k > 0 else None)
            else:
                sh = prompts.shared_terms(sg, c["src_lang"], c["tgt_lang"]) if a and len(sg) > 2 else None
                pr = prompts.build("style_ctx" if a else "prod", x, c["src_lang"], c["tgt_lang"], shared=sh if k > 0 else None)
            lines.append(pr.replace("\n", "\\n"))
            items.append((c, k, x))
    p = subprocess.run([cli, gguf, str(threads)], input="\n".join(lines) + "\n", capture_output=True, text=True, errors="replace")
    raw = [json.loads(l) for l in p.stdout.splitlines() if l.startswith('{"out"')]
    assert len(raw) == len(lines), (len(raw), len(lines), p.stderr[-2000:])
    if plamo:   # PLaMo 偶尔在开头带出 PFML 标记残片（“>”）或换行
        return [(E.clean(r["out"].lstrip().lstrip(">").lstrip()), r["total_ms"]) for r in raw], items
    return [(E.clean(r["out"]), r["total_ms"]) for r in raw], items


NAMES = False   # D-006E：--names = 快模型前先按专名词表换标准译法（App 的英↔中快模型路子）


def vnx_context(turns, n=2):
    """App 的 VnxContext（D-002N）：turns = [(本句语言的原文, 译文), …] 最近 n 句（设置“翻译时参考前文”，默认 2）→ (拼在本句前面的原文, 直接喂给解码器的译文开头)"""
    if n <= 0:
        return "", ""
    ps = [(" ".join(a.split()), " ".join(b.split())) for a, b in turns[-n:]]
    return "".join(a + " ◆ " for a, _ in ps), " ".join(b + " ◆" for _, b in ps)


def run_vnx(cli, gguf, cases, threads):
    """题目带 turns（见 vnx_context）时第一段连同前文一起翻；命令行工具的输入写成“译文开头 + 0x1F + 原文”（要打过 scripts/patches 的补丁）"""
    items = []
    for c in cases:
        a, sg = plan(c)
        items += [(c, k, x) for k, x in enumerate(sg)]
    out = [None] * len(items)
    by = defaultdict(list)
    for n, (c, k, x) in enumerate(items):
        by[(c["src_lang"], c["tgt_lang"])].append((n, x))
    tmp = Path("vnx_in.txt")
    for (s, t), its in by.items():
        nw = prompts.new_words.shared()
        # App: vnxTranslate 同样先换新词；D-008W：名词类新词换占位符 Z1…（快模型会把换进去的中文再改写），其余直接换译法
        pl = ((lambda x: (nw.plain(x, s), [])) if prompts.PLAIN_FOR_UNGLOSSED
              else (lambda x: nw.mix_ph(x, s, t)) if prompts.MIX_FOR_VNX else (lambda x: (x, [])))
        nws = [pl(x.replace("\n", " ")) for _, x in its]
        mixed = [prompts.vnx_names_in(x, s, t, len(i)) if NAMES else (x, []) for x, i in nws]   # D-006E：英↔中专名先换标准译法
        xs = [m for m, _ in mixed]
        # D-009N：App vnxTranslate 新词之后，中↔越泰日韩冷门专名换占位符，译完换回标准译法；占位符丢了用直接换译法的再翻一遍
        phs = [prompts.names_asia_ph(x, s, t, len(i)) if prompts.NAMES_ASIA_VNX else (x, []) for x, (_, i) in zip(xs, nws)]
        phs = [(x, i + j) for (x, j), (_, i) in zip(phs, nws)]

        ctx = [vnx_context(items[n][0]["turns"]) if items[n][1] == 0 and items[n][0].get("turns") else ("", "") for n, _ in its]

        def vnx(lines, cs):
            lines = [f"{b}\x1f{a}{x}" if b else x for x, (a, b) in zip(lines, cs)]
            tmp.write_text("\n".join(lines) + "\n", encoding="utf-8")
            p = subprocess.run([cli, "-m", gguf, "-s", s, "-t", t, "-f", str(tmp), "--output-nul", "-th", str(threads), "-tb", str(threads)],
                               capture_output=True, text=True, errors="replace")
            o = p.stdout.split("\0")[:len(lines)]
            assert len(o) == len(lines), (s, t, len(o), len(lines), p.stderr[-2000:])
            return [y.split("◆")[0].strip() if b else y.strip() for y, (_, b) in zip(o, cs)]
        t0 = time.time()
        o = vnx([a for a, _ in phs], ctx)
        o = [prompts.names_asia_fix(y, ins, t) if ins else y for y, (_, ins) in zip(o, phs)]
        redo = [k for k, y in enumerate(o) if y is None]
        if redo:
            for k in redo:   # App: 占位符丢了，新词改用直接换译法的原文，专名照旧
                if nws[k][1]:
                    x = nw.mix(its[k][1].replace("\n", " "), s, t)
                    mixed[k] = prompts.vnx_names_in(x, s, t) if NAMES else (x, [])
                    xs[k] = mixed[k][0]
            for k, y in zip(redo, vnx([prompts.names_asia(xs[k], s, t) for k in redo], [ctx[k] for k in redo])):
                o[k] = y
        dt = (time.time() - t0) * 1000 / len(its)
        for (n, _), y, (_, ins) in zip(its, o, mixed):
            c, _, _ = items[n]
            y = prompts.vnx_names_out(y.strip(), ins, s, t) if NAMES else y.strip()
            if y is not None and not prompts.PLAIN_FOR_UNGLOSSED:   # App: NewWords.fixCopiedText
                y = prompts.new_words.fix_copied(y, items[n][2], s, t)
            if y is None:   # 占位符丢了：App 这句交混元；评测里记成空（按不合格算，偏保守）
                y = ""
            out[n] = (prompts.vnx_plain(y, s, t, plan(c)[0]), dt)   # App 规则：非成人语境中→英 daddy→dad（D-022）
    return out, items


VNX_DIRS = {"en-zh", "zh-en", "ja-zh", "zh-ja", "zh-th", "vi-zh", "zh-ar", "ar-zh", "ru-zh", "zh-ru"}   # 快模型能翻的方向（评测用；App 实际交给它的见 ModelCatalog.VNX_DIRECTIONS，D-022 起不含 zh-en）


def cmd_run(argv):
    eng, cli, gguf, outp = argv[2:6]
    cases = select(argv)
    if eng == "vnx":
        cases = [c for c in cases if c["d"] in VNX_DIRS]
    threads = int(argv[argv.index("--threads") + 1]) if "--threads" in argv else 4
    global NAMES
    NAMES = "--names" in argv
    if eng == "milmmt":
        cases = [c for c in cases if "zh" in (c["src_lang"], c["tgt_lang"])]
        outs, items = run_hy(cli, gguf, cases, threads, milmmt=True)
    elif eng == "plamo":   # PLaMo 3 Translate（D-023 候选，没有老挝语）
        cases = [c for c in cases if "zh" in (c["src_lang"], c["tgt_lang"]) and "lo" not in (c["src_lang"], c["tgt_lang"])]
        outs, items = run_hy(cli, gguf, cases, threads, plamo=True)
    else:
        outs, items = (run_vnx if eng == "vnx" else run_hy)(cli, gguf, cases, threads)
    parts = defaultdict(list)
    for (c, k, x), (o, ms) in zip(items, outs):
        parts[c["id"]].append((k, x, o, ms))
    with open(outp, "w", encoding="utf-8") as f:
        for c in cases:
            ps = sorted(parts[c["id"]])
            sg = [x for _, x, _, _ in ps]
            adult = plan(c)[0]
            tidy = adult or len(sg) > 1
            text = segment.join([segment.polish(o, x, c["src_lang"], c["tgt_lang"], sole=len(sg) == 1, more=i < len(ps) - 1) for i, (_, x, o, _) in enumerate(ps)],
                                c["tgt_lang"]) if tidy else ps[0][2]
            f.write(json.dumps(dict(id=c["id"], d=c["d"], kind=c["kind"], set=c["set"], adult_plan=adult, segs=len(sg),
                                    out=text, ms=round(sum(m for *_, m in ps))), ensure_ascii=False) + "\n")
    print(f"{eng} {len(cases)} 句 → {outp}")


def cmd_report(argv):
    md = argv[2]
    cases = {c["id"]: c for c in load()}
    fixed = {c["id"] for c in fixed_subset(list(cases.values()))}
    models = {}
    for spec in argv[3:]:
        name, files = spec.split("=", 1)
        rows = []
        for f in files.split(","):
            for p in sorted(Path().glob(f)):
                rows += [json.loads(l) for l in p.read_text(encoding="utf-8").splitlines() if l.strip()]
        models[name] = {r["id"]: r for r in rows}
    lines = ["# 大规模翻译评测（R53★ G-mtscale）", "",
             "判分：must 每组至少命中一个、且不含 must_not（不分大小写子串）= 合格；另报 chrF（对两个参考取高）、COMET（C 开头，wmt22-comet-da 对第一个参考，跑了才有）和每句耗时（同一台云端机器，4 线程）。",
             "成人集按亲密模式开（App 规则：成人术语表 + 分段），普通集按亲密模式关。", ""]
    per = []
    for scope, keep in (("全量", None), ("固定小子集", fixed)):
        lines += [f"## {scope}", "", "| 方向 | 类别 | " + " | ".join(f"{m} 合格 / chrF / ms" for m in models) + " | 句数 |",
                  "|---|---|" + "---|" * len(models) + "---|"]
        src_of = lambda c: "字幕" if c["set"].startswith("subs") else "原创"
        keys = sorted({(r["d"], r["kind"], src_of(cases[r["id"]])) for m in models.values() for r in m.values() if r["id"] in cases})
        for d, kind, sv in keys:
            ids = [i for i, c in cases.items() if c["d"] == d and c["kind"] == kind and src_of(c) == sv and (keep is None or i in keep)]
            cells, n0 = [], None
            for name, rs in models.items():
                got = [i for i in ids if i in rs]
                if not got:
                    cells.append("—")
                    continue
                jm = [i for i in got if cases[i]["must"] or cases[i]["must_not"]]
                ok = sum(E.judge(cases[i], rs[i]["out"])[0] for i in jm)
                cf = sum(E.chrf(rs[i]["out"], cases[i]["ref"]) for i in got) / len(got)
                ms = sum(rs[i]["ms"] for i in got) / len(got)
                cm = [rs[i]["comet"] for i in got if "comet" in rs[i]]
                cmt = f" / C{sum(cm) / len(cm):.1f}" if len(cm) == len(got) else ""   # 有 COMET 时（全有才报）
                cells.append(f"{(f'{ok / len(jm) * 100:.1f}%') if jm else '—'} / {cf:.1f}{cmt} / {ms:.0f}")
                n0 = len(got) if n0 is None else min(n0, len(got))
            lines.append(f"| {d} | {'成人' if kind == 'adult' else '普通'}·{sv} | " + " | ".join(cells) + f" | {n0} |")
        lines.append("")
    for name, rs in models.items():
        for i, r in rs.items():
            c = cases.get(i)
            if c:
                g, miss, bad = E.judge(c, r["out"])
                per.append(dict(model=name, id=i, d=r["d"], kind=r["kind"], ok=g, miss=miss, bad=bad, out=r["out"], ms=r["ms"],
                                **({"comet": r["comet"]} if "comet" in r else {})))
    Path(md).write_text("\n".join(lines) + "\n", encoding="utf-8")
    with open(Path(md).with_suffix(".jsonl"), "w", encoding="utf-8") as f:
        for r in per:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    print("\n".join(lines))


def cmd_comet(argv):
    """给 run 的输出逐句补 COMET（Unbabel/wmt22-comet-da，对第一个参考；云端 CPU）：python3 run_eval.py comet out.jsonl
    字幕普通句只有 chrF，参考是人工字幕译文、写法自由，chrF 偏差大，COMET 看意思（D-022 r5 起）。原地改写，加 comet 字段。"""
    sys.path.insert(0, str(ROOT / "tests" / "speech_e2e"))
    from e2e_bench import comet_scores
    cases = {c["id"]: c for c in load()}
    for fp in argv[2:]:
        rows = [json.loads(l) for l in Path(fp).read_text(encoding="utf-8").splitlines() if l.strip()]
        todo = [r for r in rows if "comet" not in r and r["id"] in cases]
        sc = comet_scores([(cases[r["id"]]["src"], r["out"], cases[r["id"]]["ref"][0]) for r in todo])
        for r, v in zip(todo, sc):
            r["comet"] = round(v, 2)
        Path(fp).write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
        print(fp, len(todo), "句补了 COMET")


if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd == "list":
        cs = select(sys.argv)
        n = defaultdict(int)
        for c in cs:
            n[(c["d"], c["kind"])] += 1
        for k in sorted(n):
            print(*k, n[k])
        print("合计", len(cs))
    elif cmd == "run":
        cmd_run(sys.argv)
    elif cmd == "report":
        cmd_report(sys.argv)
    elif cmd == "comet":
        cmd_comet(sys.argv)
