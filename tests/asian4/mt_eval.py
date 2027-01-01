"""日/韩/泰/越 ↔ 中文 翻译专项评测（用与 App 相同的推理代码 mt_cli）。

数据：tests/asian4/scripts/{lang}.jsonl 的对话台词，两个方向都测：X→中（参考 zh 字段）、中→X（参考 text 字段）。
方案：
  prod：与 App 当前完全相同（AdultContext 规则：本句或同一段对话前 6 句里有明确成人说法 → 成人词表（D-011 起不加语气引导，prompts.STYLE）；
        长句照 App 分句）；
  ctx ：在 prod 基础上，按混元官方“上下文翻译”格式带上同一段对话的前 2 句原文（不翻译），看能否改善人名、人称、省略主语；
  ctx4：同上，带前 4 句。
用法：
  python3 mt_eval.py gen mt_cli 模型.gguf 线程数 语言 方案[,方案] 输出.jsonl
  python3 mt_eval.py score 报告.md 输出1.jsonl 输出2.jsonl ...
"""
import json
import os
import subprocess
import sys
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "adult_dialogue"))
import prompts  # noqa: E402
import segment  # noqa: E402
import adult_lexicon  # noqa: E402
from eval import app_plan_after, clean  # noqa: E402

NAMES = {"ja": "日语", "ko": "韩语", "th": "泰语", "vi": "越南语", "zh": "中文"}


def ctx_prompt(body_prefix, text, s, t, ctx_lines):
    """混元官方上下文翻译模板：{上文}\n参考上面的信息，把下面的文本翻译成{目标语言}，注意不需要翻译上文，也不要额外解释：\n{原文}"""
    if not ctx_lines:
        return body_prefix + prompts.base(text, s, t)
    return (body_prefix + "\n".join(ctx_lines) +
            f"\n参考上面的信息，把下面的文本翻译成{prompts.LANGS[t][0]}{prompts.formality_note(s, t)}，注意不需要翻译上文，也不要额外解释：\n{text}")


def plan_rows(lang):
    rows = [json.loads(l) for l in (HERE / "scripts" / f"{lang}.jsonl").read_text("utf-8").splitlines() if l.strip()]
    cases = []
    for direction in ("x2zh", "zh2x"):
        s, t = (lang, "zh") if direction == "x2zh" else ("zh", lang)
        hist = defaultdict(list)
        for r in rows:
            src, ref = (r["text"], r["zh"]) if direction == "x2zh" else (r["zh"], r["text"])
            prev = hist[r["dlg"]]
            # 是否按成人语境翻：把同一段对话前面各句照 App 的规则逐句过一遍（词表规则 + 打分模型的热度）
            adult, segs = app_plan_after(src, s, prev)
            cases.append(dict(id=r["id"], cat=r["cat"], dir=direction, s=s, t=t, src=src, ref=ref, adult=adult, segs=segs, prev=list(prev)))
            prev.append(src)
    return cases


def gen(cli, model, threads, lang, variants, out):
    cases = plan_rows(lang)
    lines, meta = [], []
    for v in variants:
        nctx = {"prod": 0, "ctx": 2, "ctx4": 4}[v]
        for ci, c in enumerate(cases):
            adult, segs = c["adult"], c["segs"]
            for k, x in enumerate(segs):
                pre = (prompts.style_prefix(c["s"], c["t"]) if adult else "") + prompts.terms_prefix(
                    adult_lexicon.glossary(x, c["s"], c["t"], adult=adult))
                # 与 App 一致（OfflineTranslator.contextLines）：分句的各段带同样的上文；这句不按成人语境翻时去掉带成人说法的上文
                prev = c["prev"] if adult else [p for p in c["prev"] if not adult_lexicon.is_adult(p, c["s"])]
                ctx = prev[-nctx:] if nctx else []
                lines.append(ctx_prompt(pre, x, c["s"], c["t"], ctx).replace("\n", "\\n"))
                meta.append((v, ci, k, len(segs), adult))
    p = subprocess.run([cli, model, str(threads)], input="\n".join(lines) + "\n", capture_output=True, text=True, errors="replace", timeout=5 * 3600)
    raw = [json.loads(l) for l in p.stdout.splitlines() if l.startswith("{\"out\"")]
    if len(raw) != len(lines):
        sys.exit(f"输出条数不对：{len(raw)}/{len(lines)}\n{p.stderr[-2000:]}")
    acc = {}
    for (v, ci, k, n, adult), o in zip(meta, raw):
        a = acc.setdefault((v, ci), dict(parts=[], ms=0, first=None, adult=adult, n=n))
        a["parts"].append(clean(o["out"]))
        a["ms"] += o["total_ms"]
        if a["first"] is None:
            a["first"] = o.get("first_ms")
    with open(out, "w", encoding="utf-8") as fo:
        for (v, ci), a in acc.items():
            c = cases[ci]
            segs = c["segs"]
            text = (segment.join([segment.polish(o, x, c["s"], c["t"], sole=len(segs) == 1, more=i < len(segs) - 1) for i, (o, x) in enumerate(zip(a["parts"], segs))], c["t"])
                    if (a["adult"] or len(segs) > 1) else a["parts"][0])
            fo.write(json.dumps(dict(model=Path(model).stem if not os.environ.get("MODEL_NAME") else os.environ["MODEL_NAME"],
                                     variant=v, lang=lang, id=c["id"], cat=c["cat"], dir=c["dir"], src=c["src"], ref=c["ref"],
                                     out=text, ms=a["ms"], adult=a["adult"], pieces=a["n"]), ensure_ascii=False) + "\n")


def score(report, files):
    rows = [json.loads(l) for f in files for l in Path(f).read_text("utf-8").splitlines() if l.strip()]
    from comet import download_model, load_from_checkpoint
    cm = load_from_checkpoint(download_model("Unbabel/wmt22-comet-da"))
    sc = cm.predict([dict(src=r["src"], mt=r["out"], ref=r["ref"]) for r in rows], batch_size=32, gpus=0, progress_bar=False).scores
    for r, s in zip(rows, sc):
        r["comet"] = s * 100
    Path(report).with_suffix(".scored.jsonl").write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), "utf-8")
    g = defaultdict(list)
    for r in rows:
        g[(r["model"], r["variant"], r["lang"], r["dir"])].append(r)
        g[(r["model"], r["variant"], r["lang"], r["dir"], r["cat"])].append(r)
    keys = sorted({k[:2] for k in g})
    L = ["# 日韩泰越 ↔ 中文 翻译专项（COMET wmt22-da ×100，越高越好；括号内为每句平均耗时 秒，CI CPU）", ""]
    langs = ["ja", "ko", "th", "vi"]
    L.append("| 模型 / 方案 | " + " | ".join(f"{NAMES[l]}→中 | 中→{NAMES[l]}" for l in langs) + " |")
    L.append("|---|" + "---|" * (2 * len(langs)))
    for m, v in keys:
        cells = []
        for l in langs:
            for d in ("x2zh", "zh2x"):
                rs = g.get((m, v, l, d), [])
                cells.append(f"{sum(r['comet'] for r in rs) / len(rs):.1f}（{sum(r['ms'] for r in rs) / len(rs) / 1000:.1f}）" if rs else "—")
        L.append(f"| {m} / {v} | " + " | ".join(cells) + " |")
    L += ["", "## 按类别（两个方向平均）", ""]
    cats = ["daily", "fast", "dialect", "travel", "intimate"]
    L.append("| 模型 / 方案 / 语言 | " + " | ".join(cats) + " |")
    L.append("|---|" + "---|" * len(cats))
    for m, v in keys:
        for l in langs:
            cells = []
            for c in cats:
                rs = g.get((m, v, l, "x2zh", c), []) + g.get((m, v, l, "zh2x", c), [])
                cells.append(f"{sum(r['comet'] for r in rs) / len(rs):.1f}" if rs else "—")
            if any(x != "—" for x in cells):
                L.append(f"| {m} / {v} / {l} | " + " | ".join(cells) + " |")
    Path(report).write_text("\n".join(L) + "\n", "utf-8")
    print("\n".join(L))


if __name__ == "__main__":
    if sys.argv[1] == "gen":
        gen(sys.argv[2], sys.argv[3], sys.argv[4], sys.argv[5], sys.argv[6].split(","), sys.argv[7])
    else:
        score(sys.argv[2], sys.argv[3:])
