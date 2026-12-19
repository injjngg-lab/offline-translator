"""D-011L J2：越南/老挝/泰语识别结果没有标点，翻译掉分（越 chrF 32.6→27.2）。这里测现成的补标点模型能不能把标点补回来。
输入：mt_fleurs dlg 口语对话（带人写的标点）→ 去标点、小写（仿识别结果）→ 各模型补标点 → 和原文比：
句末（. ? !）位置 F1、问号 F1；输出补好标点的 dlg 数据（mt_fleurs gen 能直接拿去翻，x / x_prev 换成补好的）。
用法：python3 punct_test.py <dlg.jsonl> <模型名> <输出目录>
模型名：pcs47（1-800-BAD-CODE/punct_cap_seg_47_language）、pcs47nfd（同一模型，越南语先拆声调再送入）。xlmr47 不在 punctuators 包里，已去掉
"""
import json
import re
import sys
import time
import unicodedata
from pathlib import Path

END = re.compile(r"[.?!。？！]")


def strip(s):
    return re.sub(r"\s+", " ", re.sub(r"[?？!！.,，;:…\"“”]", " ", s)).strip().lower()


def marks(s):
    """每个词后面跟的标点：返回 [(词序号, 标点)]，只看 . ? !"""
    out, k = [], 0
    for tok in re.findall(r"[^\s.?!。？！,，;:…\"“”]+|[.?!。？！]", s):
        if END.fullmatch(tok):
            out.append((k - 1, "?" if tok in "?？" else "."))
        else:
            k += 1
    return set(out)


def f1(ref, hyp, kind=None):
    r = {x for x in ref if kind is None or x[1] == kind}
    h = {x for x in hyp if kind is None or x[1] == kind}
    if kind is None:
        r, h = {x[0] for x in r}, {x[0] for x in h}
    tp = len(r & h)
    p = tp / len(h) if h else 0
    rc = tp / len(r) if r else 0
    return round(100 * 2 * p * rc / (p + rc), 1) if p + rc else 0.0


def main():
    data, name, out = sys.argv[1], sys.argv[2], Path(sys.argv[3])
    out.mkdir(parents=True, exist_ok=True)
    from punctuators.models import PunctCapSegModelONNX
    # pcs47nfd：12-19 第一次跑 pcs47 越南语带声调的字母全成了 <UNK>（词表只有拆开写法），改成先拆成基本字母+声调符号再送进去，出来再合回
    nfd = name.endswith("nfd")
    m = PunctCapSegModelONNX.from_pretrained({"pcs47": "pcs_47lang", "pcs47nfd": "pcs_47lang"}.get(name, name))
    rows = [json.loads(l) for l in open(data, encoding="utf-8")]
    rows = [r for r in rows if r["lang"] in ("vi", "lo", "th")]
    cache = {}

    def punct(s):
        if s not in cache:
            t0 = time.time()
            res = m.infer([unicodedata.normalize("NFD", s) if nfd else s], apply_sbd=True)[0]
            txt = " ".join(res) if isinstance(res, list) else str(res)
            cache[s] = (unicodedata.normalize("NFC", txt), time.time() - t0)
        return cache[s][0]

    stats, fo = {}, open(out / f"dlg-{name}.jsonl", "w", encoding="utf-8")
    for r in rows:
        src = r["x"]
        hyp = punct(strip(src))
        st = stats.setdefault(r["lang"], {"ref": [], "hyp": [], "ms": []})
        st["ref"].append(marks(src)); st["hyp"].append(marks(hyp)); st["ms"].append(cache[strip(src)][1] * 1000)
        r2 = dict(r, x=hyp, x_prev=[punct(strip(x)) for x in r.get("x_prev") or []], x_orig=src)
        fo.write(json.dumps(r2, ensure_ascii=False) + "\n")
    fo.close()
    lines = [f"## 补标点 {name}", "", "| 语言 | 句数 | 句末位置 F1 | 问号 F1 | 每句耗时 ms |", "|---|---|---|---|---|"]
    for lang, st in stats.items():
        R = {(i, k, m_) for i, s in enumerate(st["ref"]) for k, m_ in s}
        H = {(i, k, m_) for i, s in enumerate(st["hyp"]) for k, m_ in s}
        R2, H2 = {(i, k) for i, k, _ in R}, {(i, k) for i, k, _ in H}
        def f(a, b):
            tp = len(a & b); p = tp / len(b) if b else 0; rc = tp / len(a) if a else 0
            return round(200 * p * rc / (p + rc), 1) if p + rc else 0.0
        qa, qb = {x for x in R if x[2] == "?"}, {x for x in H if x[2] == "?"}
        lines.append(f"| {lang} | {len(st['ref'])} | {f(R2, H2)} | {f(qa, qb)} | {sum(st['ms']) / len(st['ms']):.0f} |")
    ex = [json.loads(l) for l in open(out / f"dlg-{name}.jsonl", encoding="utf-8")][:12]
    lines += ["", "例子（原文 → 补好的）："] + [f"- {e['x_orig']} → {e['x']}" for e in ex]
    (out / f"punct-{name}.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))


if __name__ == "__main__":
    main()
