#!/usr/bin/env python3
"""参考转写自动清洗（R35，12-17 用户：“我没办法人工标记”，同意“三个以上最强的识别模型交叉比对，结果一致的才当标准答案；
不一致的句子再让大模型结合上下文复核；算分前统一口头禅、标点和写法”）。

输入：识别候选明细（hims-asr-detail.jsonl 或 e2e detail-asr.jsonl），同一句有多个模型的识别结果。
每句按“统一写法”后的文本比：
  A 可信   —— 至少 MIN_AGREE 个模型和参考一致（规整后错误率 ≤ TOL），参考可当标准答案
  B 参考可疑 —— 至少 MIN_AGREE 个模型彼此一致、但都和参考不同 → 待大模型复核（多数是参考错/写法不同）
  C 难句   —— 模型之间也不一致（真难或录音差）：留在全集，不进干净子集
输出：<out>/ref-clean-<lang>.json（每句分类、模型一致的写法）、<out>/ref-clean-<lang>.md（各语料可信比例、可疑例句）。
干净子集 = A 类；局限（写进报告）：多模型都能认对的句子偏容易，子集分数偏乐观，所以全集和子集两个数一起报；
模型全一致但都错（同音词、专名）这里查不出来。

用法：python3 ref_clean.py --detail hims-asr-detail.jsonl --lang en --out ref-clean [--cands a,b,c] [--cond clean]
"""
import argparse
import collections
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hims_asr as H  # noqa: E402  打分用同一套规整和编辑距离

MIN_AGREE = 3
TOL = 0.0   # 规整后完全一致才算“一致”（1% 目标下，差一个词就不算）


def units(text, lang):
    """统一写法后的比较单位：英语用 relax_en（口头禅、数字、拼写），其他语言用 norm_text；中日韩泰老挝按字。"""
    if lang == "en":
        return H.relax_en(text).split()
    t = H.norm_text(text, lang)
    if lang in H.CHAR_LANGS:
        return list(t.replace(" ", ""))
    return t.split()


SRC = {}   # 候选名 → 模型来源（明细里 type=meta 的行）；同一个模型文件只算一票


def family(name):
    """同一模型加不同降噪/切分/热词的变体、或同一模型不同接法，只算一票（否则一个模型的错会被当成“多数一致”）。"""
    import re
    if name in SRC:
        return SRC[name]
    return re.sub(r"-(gtcrn\w*|voxlock\w*|dpdf\w*|hw\w*|beam\w*|long\d+|pause\d+|pad\d+|deva|ctc|k\d+)$", "", name)


def votes(names):
    return len({family(n) for n in names})


def err(a, b):
    a, b = H.merge_compound(a, b), H.merge_compound(b, a)
    return sum(H.ops(a, b)) / max(len(a), 1)


def load(path, lang, cond, cands):
    by = collections.defaultdict(dict)
    meta = {}
    for line in open(path, encoding="utf-8"):
        r = json.loads(line)
        if r.get("type") == "meta" and r.get("src"):
            SRC[r["cand"]] = r["src"].split(":", 1)[-1].replace("-int8", "")
        if r.get("type", "row") != "row" or r.get("lang") != lang or "hyp" not in r:
            continue
        if (r.get("cond") or "clean") != cond:
            continue
        name = r.get("cand") or f"{r.get('tier')}:{r.get('pack')}"
        if cands and name not in cands:
            continue
        by[r["id"]][name] = r["hyp"] or ""
        meta[r["id"]] = dict(text=r["text"], corpus=r.get("corpus"), dlg=r.get("dlg"), t0=r.get("t0"))
    return by, meta


def classify(ref, hyps, lang):
    ru = units(ref, lang)
    hu = {k: units(v, lang) for k, v in hyps.items()}
    agree_ref = [k for k, u in hu.items() if err(ru, u) <= TOL]
    if votes(agree_ref) >= MIN_AGREE:
        return "A", agree_ref, None
    # 模型之间的最大一致群（和某个模型完全一致的个数）
    best, best_k = [], None
    for k, u in hu.items():
        grp = [k2 for k2, u2 in hu.items() if err(u, u2) <= TOL and (u or u2)]
        if votes(grp) > votes(best):
            best, best_k = grp, k
    if votes(best) >= MIN_AGREE:
        return "B", best, hyps[best_k]
    return "C", agree_ref, None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--detail", required=True)
    ap.add_argument("--lang", required=True)
    ap.add_argument("--out", default="ref-clean")
    ap.add_argument("--cond", default="clean")
    ap.add_argument("--cands", default="", help="逗号分隔；空 = 明细里所有模型")
    ap.add_argument("--min-models", type=int, default=MIN_AGREE)
    a = ap.parse_args()
    by, meta = load(a.detail, a.lang, a.cond, set(filter(None, a.cands.split(","))))
    rows, per = [], collections.defaultdict(collections.Counter)
    models = collections.Counter()
    for i, hyps in by.items():
        if votes(hyps) < a.min_models:
            continue
        models.update(hyps.keys())
        cls, who, alt = classify(meta[i]["text"], hyps, a.lang)
        rows.append(dict(id=i, cls=cls, corpus=meta[i]["corpus"], text=meta[i]["text"], consensus=alt, models=who,
                         n_models=len(hyps), dlg=meta[i].get("dlg"), t0=meta[i].get("t0")))
        per[meta[i]["corpus"]][cls] += 1
        per["_全部"][cls] += 1
    os.makedirs(a.out, exist_ok=True)
    jp = os.path.join(a.out, f"ref-clean-{a.lang}.json")
    with open(jp, "w", encoding="utf-8") as f:
        json.dump(dict(lang=a.lang, cond=a.cond, min_agree=MIN_AGREE, models=dict(models), rows=rows), f,
                  ensure_ascii=False, indent=0)
    md = [f"# 参考转写自动清洗 · {H.LANG_ZH.get(a.lang, a.lang)}（{a.cond}）", "",
          f"模型 {len(models)} 个：{', '.join(sorted(models))}；至少 {MIN_AGREE} 个不同模型（同一模型的降噪/切分变体只算一个）规整后完全一致才算数。", "",
          "| 语料 | 句数 | A 可信 | B 参考可疑 | C 难句 | 可信比例 |", "|---|---|---|---|---|---|"]
    for cp in sorted(per, key=lambda c: (c != "_全部", c)):
        c = per[cp]
        n = sum(c.values())
        md.append(f"| {cp} | {n} | {c['A']} | {c['B']} | {c['C']} | {100 * c['A'] / max(n, 1):.0f}% |")
    md += ["", "A = 参考和多数模型一致（进干净子集）；B = 多数模型彼此一致但和参考不同（待大模型复核，多半是参考错或写法不同）；"
           "C = 模型之间也不一致（难句，只留全集）。", "",
           "局限：多模型都能认对的句子偏容易，干净子集上的错误率偏乐观，全集和子集两个数一起报；模型全一致但都错（同音词、专名）查不出来。",
           "", "## 参考可疑例句（前 30）", "", "| 语料 | 参考 | 模型一致的写法 |", "|---|---|---|"]
    for r in [r for r in rows if r["cls"] == "B"][:30]:
        md.append(f"| {r['corpus']} | {r['text'][:90]} | {(r['consensus'] or '')[:90]} |")
    mp = os.path.join(a.out, f"ref-clean-{a.lang}.md")
    open(mp, "w", encoding="utf-8").write("\n".join(md) + "\n")
    print("\n".join(md[:12 + len(per)]))


if __name__ == "__main__":
    main()
