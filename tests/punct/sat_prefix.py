#!/usr/bin/env python3
"""断句模型 SaT（wtpsplit）在没标点的越/泰/老挝识别文字上断得准不准，草稿只有前半截时会不会乱断（D-004N，耳机同传共用）。

题：tests/speech_e2e/scripts 里同一段对话连着的 4 句拼起来，去标点、小写；句子接缝和句中的 . ? ! 是标准断点。
报：看得到全文时的断点 F1；只看到断点后面 0/1/2/4 个词时，真断点认出多少（召回）、不是断点的地方误断多少（误标）；每次耗时。
用法：python3 tests/punct/sat_prefix.py 模型名 输出.md
"""
import json
import random
import re
import sys
import time
from itertools import groupby
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ADULT = {"intimate", "adult", "sex"}
END = re.compile(r"[.?!。？！…]+")
DROP = re.compile(r"[,，;:、\"“”]")


def passages(lang, n=4):
    rows = [json.loads(x) for x in open(ROOT / f"tests/speech_e2e/scripts/{lang}.jsonl", encoding="utf-8")]
    out = []
    for _, g in groupby((r for r in rows if r["cat"] not in ADULT), key=lambda r: r["dlg"]):
        g = list(g)
        for i in range(0, len(g) - 1, n):
            parts = [" ".join(DROP.sub(" ", p).split()).lower() for r in g[i:i + n] for p in END.split(r["text"])]
            parts = [p for p in parts if p]
            if len(parts) > 1:
                out.append(parts)
    return out


def main():
    from wtpsplit import SaT
    name, dst = sys.argv[1], sys.argv[2]
    sat = SaT(name, ort_providers=["CPUExecutionProvider"])
    rng = random.Random(1)
    lines = [f"## {name}", ""]
    for lang in ("vi", "th", "lo"):
        ps = passages(lang)[:60]
        lines += [f"### {lang}：{len(ps)} 段", "", "| 门槛 | 全文 查准 | 全文 召回 | F1 |" + "".join(f" 后面 {k} 词 召回/误标 |" for k in (0, 1, 2, 4)),
                  "|---|---|---|---|" + "---|" * 4]
        ms, full, cut = [], [], {k: ([], []) for k in (0, 1, 2, 4)}
        for parts in ps:
            text = " ".join(parts)
            gold, pos = set(), 0
            for p in parts[:-1]:
                pos += len(p)
                gold.add(pos - 1)
                pos += 1
            t0 = time.time()
            pr = sat.predict_proba(text)
            ms.append((time.time() - t0) * 1000)
            # 模型把断点概率放在句末那个字或后面的空格上，两处取大的
            at = lambda q, i: max(float(q[i]), float(q[i + 1]) if i + 1 < len(q) else 0.0)
            ends = [m.end() - 1 for m in re.finditer(r"\S+", text)][:-1]
            full += [(at(pr, i), i in gold) for i in ends]
            neg = [i for i in ends if i not in gold]
            for i in list(gold)[:2] + rng.sample(neg, min(2, len(neg))):
                k0 = ends.index(i)
                for k in cut:
                    e = ends[k0 + k] if k0 + k < len(ends) else len(text) - 1
                    q = sat.predict_proba(text[:e + 1])
                    cut[k][0 if i in gold else 1].append(at(q, i))
        for th in (0.01, 0.025, 0.05, 0.1, 0.25, 0.5):
            tp = sum(p >= th and g for p, g in full)
            hyp, ref = sum(p >= th for p, _ in full), sum(g for _, g in full)
            pc, rc = tp / max(hyp, 1), tp / max(ref, 1)
            row = f"| {th} | {100 * pc:.0f} | {100 * rc:.0f} | {200 * pc * rc / max(pc + rc, 1e-9):.0f} |"
            for k in cut:
                a, b = cut[k]
                row += f" {100 * sum(x >= th for x in a) / max(len(a), 1):.0f} / {100 * sum(x >= th for x in b) / max(len(b), 1):.0f} |"
            lines.append(row)
        lines += ["", f"整段每次中位 {sorted(ms)[len(ms) // 2]:.0f} 毫秒（云端电脑）", ""]
    Path(dst).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))


if __name__ == "__main__":
    main()
