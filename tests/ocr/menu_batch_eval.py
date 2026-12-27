"""拍照翻译：菜名“几条合一次翻”复测（R40，D-006P）。

同一批菜名（三套：old / blind / blind2，用原文不经识别），同一个 Hy-MT3-1.8B，比两种做法：
  single  App 现在的做法：一道菜一次，菜名词表命中走混元术语干预，带同一份菜单前 2 道原文当上文
  batchN  同一份菜单里连续 N 道合成一次：术语取这 N 道的并集，编号列出，要求逐行输出译文；
          输出行数/编号对不上 → 这一组退回逐条（耗时把失败那次也算上）
两边都先查整块命中词表（MenuTerms.exact），命中的直接用词表译名、不进模型（和 App 一样），不计入比较。
和人工参考比 chrF，计每道菜平均耗时（mt_cli total_ms），逐条存 --out/rows-<语言>.jsonl。

用法：python3 menu_batch_eval.py --cli build-host/mt_cli --model Hy-MT3-1.8B-Q4_K_M.gguf --out /tmp/menubatch [--n 6] [--langs vi,ja,ko]
"""
import argparse
import json
import os
import re
import sys

import sacrebleu

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import menu_mt_eval as E  # noqa: E402
import menu_terms as MT  # noqa: E402

NUM = re.compile(r"^\s*(\d{1,2})\s*[\.、:：)）]\s*(.*)$")


def batch_prompt(srcs, src, tgt):
    terms, seen = [], set()
    for s in srcs:
        for t in MT.lookup(s, src, tgt):
            if t[0].lower() not in seen:
                seen.add(t[0].lower())
                terms.append(t)
    lines = "\n".join(f"{i + 1}. {s}" for i, s in enumerate(srcs))
    tname = E.LANGS[tgt][0]
    body = (f"下面是同一份菜单上的 {len(srcs)} 道菜名，逐行翻译成{tname}，保持编号和行数，每行只写译文，不要额外解释：\n{lines}")
    return MT.prompt_prefix(terms) + body


def parse(out, n):
    got = {}
    for l in out.splitlines():
        m = NUM.match(l)
        if m:
            k = int(m.group(1))
            if 1 <= k <= n and k not in got:
                got[k] = m.group(2).strip()
    if len(got) != n or any(not v for v in got.values()):
        return None
    return [got[i + 1] for i in range(n)]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cli", required=True)
    ap.add_argument("--model", required=True)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--out", required=True)
    ap.add_argument("--sets", default="old,blind,blind2")
    ap.add_argument("--langs", default="zh,en,ja,vi,th,lo,ko")
    ap.add_argument("--n", type=int, default=6)
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    summary = {}
    for lang in a.langs.split(","):
        tgt = "en" if lang == "zh" else "zh"
        rows = []
        for s in a.sets.split(","):
            for r in E.items(s, lang):
                r["menu"] = f"{s}:{r['menu']}"
                rows.append(r)
        for k, r in enumerate(rows):
            r["prev"] = [x["src"] for x in rows[max(0, k - 2):k] if x["menu"] == r["menu"]]
            r["exact"] = MT.exact(r["src"], lang, tgt)
        todo = [r for r in rows if not r["exact"]]
        # 逐条
        sp = [E.make_prompt("terms", r["src"], lang, tgt, r["prev"])[0] for r in todo]
        so = E.run_mt(a.cli, a.model, a.threads, sp)
        for r, o in zip(todo, so):
            r["single"], r["ms_single"] = o.get("out", ""), o.get("total_ms", 0)
        # 合批：同一份菜单里按顺序每 N 道一组
        groups, cur = [], []
        for r in todo:
            if cur and (cur[-1]["menu"] != r["menu"] or len(cur) >= a.n):
                groups.append(cur)
                cur = []
            cur.append(r)
        if cur:
            groups.append(cur)
        bp = [batch_prompt([r["src"] for r in g], lang, tgt) for g in groups]
        bo = E.run_mt(a.cli, a.model, a.threads, bp)
        fail = 0
        for g, o in zip(groups, bo):
            outs = parse(o.get("out", ""), len(g)) if len(g) > 1 else None
            ms = o.get("total_ms", 0)
            if len(g) == 1:
                g[0]["batch"], g[0]["ms_batch"] = g[0]["single"], g[0]["ms_single"]
                continue
            if outs is None:  # 对不上：退回逐条，失败那次的时间也算上
                fail += 1
                for r in g:
                    r["batch"], r["ms_batch"], r["fallback"] = r["single"], r["ms_single"] + ms / len(g), True
            else:
                for r, t in zip(g, outs):
                    r["batch"], r["ms_batch"] = t, ms / len(g)
        refs = [[r["ref"] for r in todo]]
        res = {
            "items": len(rows), "exact_hits": len(rows) - len(todo), "groups": sum(1 for g in groups if len(g) > 1), "fallback_groups": fail,
            "chrf_single": round(sacrebleu.corpus_chrf([r["single"] for r in todo], refs).score, 2),
            "chrf_batch": round(sacrebleu.corpus_chrf([r["batch"] for r in todo], refs).score, 2),
            "ms_single": round(sum(r["ms_single"] for r in todo) / len(todo)),
            "ms_batch": round(sum(r["ms_batch"] for r in todo) / len(todo)),
        }
        summary[lang] = res
        print(lang, json.dumps(res, ensure_ascii=False), flush=True)
        with open(os.path.join(a.out, f"rows-{lang}.jsonl"), "w", encoding="utf-8") as f:
            for r in rows:
                f.write(json.dumps({k: r.get(k) for k in ("menu", "src", "ref", "exact", "single", "batch", "ms_single", "ms_batch", "fallback")},
                                   ensure_ascii=False) + "\n")
        json.dump(summary, open(os.path.join(a.out, "summary.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
