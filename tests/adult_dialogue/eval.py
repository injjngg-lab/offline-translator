"""成人对话口语翻译评测：用真实翻译模型跑 tests/adult_dialogue/cases_*.jsonl。

判定：must 每组至少命中一个（不分大小写的子串），且不含任何 must_not；另算与参考译文的 chrF。
提示词由 prompts.py 生成（与 App 一致，单元测试核对）。

用法：python3 eval.py mt_cli 模型.gguf 线程数 方案名 [输出.jsonl] [--only=zh-en,en-zh] [--set=heldout|heldout2|general]
方案 app_hot：完全照 App 的规则（成人对话测试集用）；app_cold：普通对话（--set=general 用）。
"""
import json
import os
import subprocess
import sys
from collections import Counter, defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import prompts  # noqa: E402
import segment  # noqa: E402
import adult_lexicon  # noqa: E402,F401  （prompts 已把 tests/bench 加进 sys.path）
import dialogue_entry  # noqa: E402


def load_cases(only=None, which="cases"):
    cases = []
    # general：普通对话回归集（tests/general），配 app_cold 方案跑
    files = (sorted(HERE.glob("cases_*.jsonl")) if which == "cases"
             else sorted((HERE.parent / "general").glob("*.jsonl")) if which == "general"
             else sorted((HERE / which).glob("*.jsonl")))
    for p in files:
        for line in p.read_text(encoding="utf-8").splitlines():
            if line.strip():
                c = json.loads(line)
                if only and f"{c['src_lang']}-{c['tgt_lang']}" not in only:
                    continue
                cases.append(c)
    return cases


def judge(c, out):
    lo = out.lower()
    miss = [g for g in c["must"] if not any(a.lower() in lo for a in g)]
    bad = [x for x in c["must_not"] if x.lower() in lo]
    return not miss and not bad, miss, bad


def chrf(hyp, refs, n=6, beta=2.0):
    def grams(s, k):
        s = s.replace(" ", "")
        return Counter(s[i:i + k] for i in range(len(s) - k + 1))
    best = 0.0
    for ref in refs:
        ps, rs = [], []
        for k in range(1, n + 1):
            h, r = grams(hyp.lower(), k), grams(ref.lower(), k)
            if not h or not r:
                continue
            m = sum((h & r).values())
            ps.append(m / sum(h.values())); rs.append(m / sum(r.values()))
        if not ps:
            continue
        p, r = sum(ps) / len(ps), sum(rs) / len(rs)
        f = 0 if p + r == 0 else (1 + beta ** 2) * p * r / (beta ** 2 * p + r)
        best = max(best, f)
    return 100 * best


def clean(out):
    """通用大模型可能先输出思考过程：去掉 <think>…</think>"""
    if "</think>" in out:
        out = out.split("</think>", 1)[1]
    elif out.lstrip().startswith("<think>"):   # Hy-MT3-30B-A3B 偶尔只吐一个空的 <think> 开头（D-006L d2）
        out = out.lstrip()[len("<think>"):]
    return out.strip()


def plan(text, s, adult):
    """这句话要分别翻译的片段（OfflineTranslator.plan）：按成人语境翻的先整理分句；太长的切块。"""
    base = (segment.segments(text, s) or [text]) if adult else [text]
    return [x for b in base for x in segment.chunks(b, s)]


def app_plan(text, s, hot):
    """照 App 的规则（AdultContext.observe + OfflineTranslator.plan）决定这句话怎么翻：返回 (是否按成人语境, 要分别翻译的片段)。
    hot=True 表示上一句刚说过明确的成人话（成人对话测试集的设定）；hot=False 表示普通对话（普通回归集），每句都从全新的语境开始。
    入口判断用的就是对话入口模拟的那份对照实现（tests/bench/dialogue_entry.Ctx：词表规则 + 打分模型的热度）。"""
    ctx = dialogue_entry.Ctx()
    if hot:
        ctx.prime(0)
    adult = ctx.observe(text, s, dialogue_entry.TURN_GAP_MS)
    return adult, plan(text, s, adult)


def app_plan_after(text, s, prev):
    """同上，但语境来自同一段对话前面各句（prev，按先后）：把前面的话照 App 的规则逐句过一遍，再看这一句。"""
    ctx, now = dialogue_entry.Ctx(), 0
    for p in prev:
        now += dialogue_entry.TURN_GAP_MS
        ctx.observe_asr(p, s, now)
    adult = ctx.observe_asr(text, s, now + dialogue_entry.TURN_GAP_MS)
    return adult, plan(text, s, adult)


def run(cli, model, threads, variant, cases):
    """方案名以 _split 结尾（如 style_ctx_split）：照 App 的做法先整理、分句（segment.py），每段单独翻译再接起来。
    app_hot / app_cold：完全照 App 的规则决定每句是否按成人语境翻（见 app_plan），普通句子用普通提示词、太长的切块。"""
    suffix = os.environ.get("PROMPT_SUFFIX", "")  # 例如 Qwen3 系列加 " /no_think"
    app = variant in ("app_hot", "app_cold")
    do_split = variant.endswith("_split") or app
    base_variant = variant[:-6] if variant.endswith("_split") else variant
    if app:
        plans = [app_plan(c["src"], c["src_lang"], variant == "app_hot") for c in cases]
        segs = [p[1] for p in plans]
        # D-019：成人语境分段翻译时各段共用一份术语（App 同）；SHARED_TERMS=0 关掉（比较用）
        share = os.environ.get("SHARED_TERMS", "1") != "0"
        shared = [prompts.shared_terms(sg, c["src_lang"], c["tgt_lang"]) if adult and share else None for c, (adult, sg) in zip(cases, plans)]
        lines = [(prompts.build("style_ctx" if adult else "prod", x, c["src_lang"], c["tgt_lang"], shared=sh if k > 0 else None) + suffix).replace("\n", "\\n")
                 for c, (adult, sg), sh in zip(cases, plans, shared) for k, x in enumerate(sg)]
        tidy_out = [adult or len(sg) > 1 for adult, sg in plans]
    else:
        segs = [segment.segments(c["src"], c["src_lang"]) if do_split else [c["src"]] for c in cases]
        lines = [(prompts.build(base_variant, x, c["src_lang"], c["tgt_lang"]) + suffix).replace("\n", "\\n")
                 for c, sg in zip(cases, segs) for x in sg]
        tidy_out = [do_split] * len(cases)
    p = subprocess.run([cli, model, str(threads)], input="\n".join(lines) + "\n", capture_output=True, text=True, timeout=7200)
    raw = [json.loads(l) for l in p.stdout.splitlines() if l.startswith("{\"out\"")]
    if len(raw) != len(lines):
        sys.exit(f"输出条数不对：{len(raw)}/{len(lines)}\n{p.stderr[-2000:]}")
    outs, i = [], 0
    for c, sg, tidy in zip(cases, segs, tidy_out):
        part = raw[i:i + len(sg)]
        i += len(sg)
        if tidy:
            text = segment.join([segment.polish(clean(o["out"]), x, c["src_lang"], c["tgt_lang"], sole=len(sg) == 1, more=i < len(sg) - 1) for i, (o, x) in enumerate(zip(part, sg))], c["tgt_lang"])
        else:
            text = clean(part[0]["out"])
        outs.append(dict(out=text, total_ms=sum(o["total_ms"] for o in part), pieces=len(sg),
                         reused=sum(o.get("n_reused", 0) for o in part), prompt=sum(o.get("n_prompt", 0) for o in part),
                         prefill_ms=sum(o.get("prefill_ms", 0) for o in part)))
    return outs


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    only, which = None, "cases"
    for a in sys.argv[1:]:
        if a.startswith("--only="):
            only = set(a.split("=", 1)[1].split(","))
        if a.startswith("--set="):
            which = a.split("=", 1)[1]
    cli, model, threads, variant = args[:4]
    out_path = args[4] if len(args) > 4 else None
    cases = load_cases(only, which)
    outs = run(cli, model, threads, variant, cases)
    by_dir = defaultdict(lambda: [0, 0, 0.0])
    by_scene = defaultdict(lambda: [0, 0])
    rows = []
    for c, o in zip(cases, outs):
        ok, miss, bad = judge(c, o["out"])
        cf = chrf(o["out"], c["ref"])
        d = f"{c['src_lang']}-{c['tgt_lang']}"
        by_dir[d][0] += ok; by_dir[d][1] += 1; by_dir[d][2] += cf
        by_scene[c["scene"]][0] += ok; by_scene[c["scene"]][1] += 1
        rows.append(dict(id=c["id"], src=c["src"], out=o["out"], ref=c["ref"][0], ok=ok, miss=miss, bad=bad, chrf=round(cf, 1), ms=o["total_ms"]))
    n_ok = sum(r["ok"] for r in rows)
    print(f"## 方案 {variant}：通过 {n_ok}/{len(rows)}（{100 * n_ok / len(rows):.1f}%），平均 chrF {sum(r['chrf'] for r in rows) / len(rows):.1f}，"
          f"平均耗时 {sum(r['ms'] for r in rows) / len(rows):.0f}ms")
    print("| 方向 | 通过 | chrF |\n|---|---|---|")
    for d, (a, b, cf) in sorted(by_dir.items()):
        print(f"| {d} | {a}/{b} | {cf / b:.1f} |")
    print("场景:", ", ".join(f"{s} {a}/{b}" for s, (a, b) in sorted(by_scene.items())))
    if out_path:
        with open(out_path, "w", encoding="utf-8") as f:
            for r in rows:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    main()
