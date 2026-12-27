"""识别候选按“识别结果翻成中文的质量”比（newlang/D-004 的教训：只看字错误率会选错，老挝语尤其如此）。

输入：hims_asr.py bench 的明细（每句一行：cand、cond、id、text、zh=FLEURS 人工中文参考、hyp）。
做法：只取有人工中文参考的句子；每个候选每种条件的识别结果用与 App 相同的提示词交给 Hy-MT3-1.8B（mt_cli）翻成中文；
正确原文也翻一次当上限；COMET（wmt22-comet-da，参考 = 人工中文）+ chrF。
用法：python3 cand_mt.py --lang lo --mt-cli build-host/mt_cli --model model.gguf --out-md r.md --out-json s.json 明细.jsonl ...
"""
import argparse
import collections
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent / "adult_dialogue"))


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--lang", required=True)
    p.add_argument("--mt-cli", required=True)
    p.add_argument("--model", required=True)
    p.add_argument("--threads", type=int, default=4)
    p.add_argument("--out-md", required=True)
    p.add_argument("--out-json", required=True)
    p.add_argument("--out-rows", default="")
    p.add_argument("--no-comet", action="store_true")
    p.add_argument("--silver", action="store_true", help="没有人工译文的句子也算（参考 = 正确原文的译文）")
    p.add_argument("--lo-th", action="store_true", help="老挝语：另加“识别结果转泰文写法再按泰语翻”的对照")
    p.add_argument("inputs", nargs="+")
    a = p.parse_args()
    import prompts
    import e2e_bench as eb
    from eval import clean
    lang = a.lang
    rows = []
    for f in a.inputs:
        for l in open(f, encoding="utf-8"):
            r = json.loads(l)
            if r.get("type") == "row" and r.get("lang") == lang:
                r["ref"] = r.get("en") if lang == "zh" else r.get("zh")   # 中文录音 → 翻成英语（参考 = FLEURS 人工英文）
                r["ref_kind"] = "human" if r["ref"] else "silver"
                if r["ref"] or a.silver:
                    rows.append(r)
    # 同一候选同一句同一条件只留最后一次
    uniq = {}
    for r in rows:
        uniq[(r["cand"], r["id"], r.get("cond", "clean"))] = r
    rows = list(uniq.values())
    if a.lo_th and lang == "lo":   # 试验：老挝文识别结果转泰文写法、按泰语翻（翻译模型对泰文更熟，看嘈杂下能否少丢分）
        sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "bench"))
        import th2lo
        ext = [dict(r, cand=r["cand"] + "@泰写", hyp=th2lo.lo2th(r["hyp"]), src_lang="th")
               for r in rows if th2lo._LAO.search(r["hyp"] or "")]
        for r in ext:
            uniq[(r["cand"], r["id"], r.get("cond", "clean"))] = r
        rows += ext
    gold = {}
    for r in rows:
        gold.setdefault(r["id"], r)
    tgt = "en" if lang == "zh" else "zh"
    jobs = [prompts.base(r["text"], lang, tgt) for r in gold.values()]
    hyp_rows = [r for r in rows if r["hyp"].strip()]
    jobs += [prompts.base(r["hyp"], r.get("src_lang", lang), tgt) for r in hyp_rows]
    print(f"== {lang}：{len(gold)} 句有人工中文参考，候选 {sorted({r['cand'] for r in rows})}，翻译 {len(jobs)} 条", flush=True)
    outs = eb.run_cli(a, [j.replace("\n", "\\n") for j in jobs])
    g_out = {}
    for (i, r), o in zip(gold.items(), outs[:len(gold)]):
        g_out[i] = clean(o["out"])
    # 口语对话录音大多没有人工译文：用“正确原文的译文”当参考（银参考），量的是识别错误把翻译带偏了多少；和人工参考分开报
    for r in rows:
        if r["ref_kind"] == "silver":
            r["ref"] = g_out[r["id"]]
    for g in gold.values():
        if g["ref_kind"] == "silver":
            g["ref"] = g_out[g["id"]]
    for r, o in zip(hyp_rows, outs[len(gold):]):
        r["mt"] = clean(o["out"])
        r["mt_ms"] = o["total_ms"]
    for r in rows:
        r.setdefault("mt", "")
    trip = [(g["text"], g_out[i], g["ref"]) for i, g in gold.items()] + [(r["hyp"] or " ", r["mt"], r["ref"]) for r in rows]
    sc = eb.comet_scores(trip) if not a.no_comet else [0.0] * len(trip)
    g_sc = dict(zip(gold.keys(), sc[:len(gold)]))
    for r, c in zip(rows, sc[len(gold):]):
        r["comet"] = 0.0 if not r["mt"] else c   # 没识别出来 = 0 分
        r["chrf"] = eb.chrf(r["mt"], r["ref"])
    agg = collections.defaultdict(list)
    for r in rows:
        if r["ref_kind"] == "human":
            agg[(r["cand"], r.get("cond", "clean"))].append(r)
        else:
            agg[(r["cand"], r.get("cond", "clean") + "|silver")].append(r)
    conds = [c for c in ("clean", "phone", "noisy", "clean|silver", "phone|silver", "noisy|silver") if any(k[1] == c for k in agg)]
    cands = sorted({k[0] for k in agg}, key=lambda c: -sum(x["comet"] for x in agg.get((c, "clean"), [])) / max(len(agg.get((c, "clean"), [])), 1))
    hum = [v for i, v in g_sc.items() if gold[i]["ref_kind"] == "human"]
    summ = {"gold": {"comet": round(sum(hum) / max(len(hum), 1), 2), "n": len(hum)}}
    md = [f"## {lang}：识别结果翻成{'英文' if lang == 'zh' else '中文'}（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）", "",
          f"正确原文翻译（上限）：COMET **{summ['gold']['comet']}**（{len(hum)} 句有人工参考）。"
          "带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）", "",
          "| 候选 | " + " | ".join(f"{c} COMET（chrF）" for c in conds) + " | 句数 |", "|---|" + "---|" * (len(conds) + 1)]
    for (c, cd), rs in agg.items():   # 全部条件（含噪声矩阵）的平均分进 json
        summ.setdefault(c, {})[cd] = {"comet": round(sum(x["comet"] for x in rs) / len(rs), 2),
                                      "chrf": round(sum(x["chrf"] for x in rs) / len(rs), 1), "n": len(rs)}
    for c in cands:
        cells = []
        n = 0
        for cd in conds:
            rs = agg.get((c, cd), [])
            if not rs:
                cells.append("")
                continue
            m = sum(x["comet"] for x in rs) / len(rs)
            ch = sum(x["chrf"] for x in rs) / len(rs)
            cells.append(f"{m:.1f}（{ch:.1f}）")
            n = max(n, len(rs))
        md.append(f"| {c} | " + " | ".join(cells) + f" | {n} |")
    md += ["", "<details><summary>示例（干净录音前 4 句）</summary>", ""]
    for i in list(gold)[:4]:
        md.append(f"- 原文：{gold[i]['text'][:150]}；人工中文：{gold[i]['zh'][:100]}；原文译：{g_out[i][:100]}")
        for c in cands:
            r = uniq.get((c, i, "clean"))
            if r:
                md.append(f"  - {c}：{r['hyp'][:100]} → {r['mt'][:100]}（{r['comet']:.0f}）")
    md += ["", "</details>", ""]
    Path(a.out_md).write_text("\n".join(md) + "\n", "utf-8")
    Path(a.out_json).write_text(json.dumps(summ, ensure_ascii=False, indent=1), "utf-8")
    if a.out_rows:
        with open(a.out_rows, "w", encoding="utf-8") as fo:
            for r in rows:
                fo.write(json.dumps({k: r.get(k) for k in ("cand", "cond", "id", "hyp", "mt", "comet", "chrf", "ref_kind")}, ensure_ascii=False) + "\n")
    print("\n".join(md))


if __name__ == "__main__":
    main()
