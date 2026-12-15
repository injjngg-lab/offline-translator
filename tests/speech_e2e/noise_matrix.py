"""噪声/背景声矩阵报告（D-006L，12-15 用户：“增加有噪音、背景声的测试集”）。

同一批真人录音（FLEURS，带人工参考译文）× 每类噪声（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂、旁边有人说话）
× 每档信噪比（20/10/5/0 dB）全都测，每格句数相同，按 App 方式切段识别，再翻成中文（中文录音翻成英文）打分。
输入：hims_asr.py bench 明细（识别）+ cand_mt.py --out-rows（翻译分）。
输出：每语言每个模型一张“类别 × 信噪比”表（识别错误率 / 翻译 COMET），summary json（门禁和下一轮对比用），逐条留档 jsonl。
用法：python3 noise_matrix.py --out-md r.md --out-json s.json --out-items items.jsonl 明细和翻译分.jsonl ...
"""
import argparse
import collections
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import acoustics  # noqa: E402
import e2e_bench as eb  # noqa: E402


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--out-md", required=True)
    p.add_argument("--out-json", required=True)
    p.add_argument("--out-items", default="")
    p.add_argument("inputs", nargs="+")
    a = p.parse_args()
    asr, mt = {}, {}
    for f in a.inputs:
        for l in open(f, encoding="utf-8"):
            r = json.loads(l)
            if r.get("type") == "row":
                asr[(r["lang"], r["cand"], r["id"], r.get("cond", "clean"))] = r
            elif "comet" in r and "cand" in r:
                mt[(r["cand"], r["id"], r["cond"])] = r
    cells = collections.defaultdict(lambda: [0, 0, [], 0, 0, []])   # (lang, cand, cond) → 错字, 参考字数, COMET（人工参考）, 句数, 多写的字, COMET（银参考）
    items = []
    for (lang, cand, iid, cond), r in asr.items():
        rt, ht = eb.norm_tokens(r["text"], lang), eb.norm_tokens(r["hyp"], lang)
        d, i, s = eb.edit_ops(rt, ht)
        c = cells[(lang, cand, cond)]
        c[0] += d + i + s
        c[1] += len(rt)
        c[3] += 1
        c[4] += i
        m = mt.get((cand, iid, cond))
        if m is not None:
            (c[2] if m.get("ref_kind", "human") == "human" else c[5]).append(m["comet"])
        items.append(dict(lang=lang, cand=cand, id=iid, cond=cond, corpus=r.get("corpus"), err=round(100 * (d + i + s) / max(len(rt), 1), 1),
                          ins=round(100 * i / max(len(rt), 1), 1),
                          comet=None if m is None else round(m["comet"], 1), hyp=r["hyp"], mt=None if m is None else m.get("mt")))
    summ = {}
    for (lang, cand, cond), (e, n, cs, k, ins, ss) in cells.items():
        summ.setdefault(lang, {}).setdefault(cand, {})[cond] = {
            "err": round(100 * e / max(n, 1), 1), "ins": round(100 * ins / max(n, 1), 1),
            "comet": round(sum(cs) / len(cs), 1) if cs else None, "comet_silver": round(sum(ss) / len(ss), 1) if ss else None, "n": k}
    md = ["# 噪声/背景声矩阵（同一批真人句 × 8 类噪声 × 4 档信噪比）", "",
          "场景：一对一对话，主说话人在近处说，背景是环境声、远处人群，或旁边有人插话（12-15 用户：主要是一对一对话，真实场景有噪音、干扰、背景音）。",
          "每格：识别错误率 % / 多写进来的字 %（被背景人声带偏）/ 翻译 COMET（翻成中文，中文录音翻成英文；朗读句按人工参考）/ 口语对话句翻译保真度"
          "（COMET，参考 = 正确原文的译文，量识别错误把翻译带偏多少）。",
          "clean = 原样录音。信噪比越低越吵（0 dB = 噪声和人声一样响）。", ""]
    for lang in sorted(summ):
        for cand in sorted(summ[lang]):
            d = summ[lang][cand]
            cl = d.get("clean", {})
            n = cl.get("n") or next(iter(d.values()))["n"]
            md += [f"## {lang} · {cand}（每格 {n} 句；干净 {cl.get('err', '-')} / {cl.get('comet', '-')}）", "",
                   "| 噪声 | " + " | ".join(f"{s} dB" for s in acoustics.SNRS) + " | 平均 |", "|---|" + "---|" * (len(acoustics.SNRS) + 1)]
            tot_e, tot_c = [], []
            for cat in acoustics.MATRIX_CATS:
                row, es, cs = [], [], []
                for snr in acoustics.SNRS:
                    v = d.get(f"nz:{cat}:{snr}")
                    if not v:
                        row.append("")
                        continue
                    es.append(v["err"])
                    if v["comet_silver"] is not None:
                        cs.append(v["comet_silver"])
                    row.append(f"{v['err']} / {v['ins']} / {v['comet'] if v['comet'] is not None else '-'} / "
                               f"{v['comet_silver'] if v['comet_silver'] is not None else '-'}")
                if es:
                    tot_e += es
                    tot_c += cs
                    row.append(f"**{sum(es) / len(es):.1f} / {(sum(cs) / len(cs)) if cs else 0:.1f}**")
                    md.append(f"| {acoustics.NOISE_CAT_ZH.get(cat, cat)} | " + " | ".join(row) + " |")
            if tot_e:
                avg = {"err": round(sum(tot_e) / len(tot_e), 1), "comet_silver": round(sum(tot_c) / len(tot_c), 1) if tot_c else None}
                summ[lang][cand]["matrix_avg"] = avg
                md += ["", f"矩阵平均：错误率 **{avg['err']}**，口语句翻译保真度 **{avg['comet_silver']}**（行末加粗 = 错误率 / 保真度的平均）", ""]
    Path(a.out_md).write_text("\n".join(md) + "\n", "utf-8")
    Path(a.out_json).write_text(json.dumps(summ, ensure_ascii=False, indent=1), "utf-8")
    if a.out_items:
        with open(a.out_items, "w", encoding="utf-8") as fo:
            for it in items:
                fo.write(json.dumps(it, ensure_ascii=False) + "\n")
    print("\n".join(md[:60]))


if __name__ == "__main__":
    main()
