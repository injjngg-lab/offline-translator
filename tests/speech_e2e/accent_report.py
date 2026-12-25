"""整链路识别结果按口音分栏（用户 12-25：英语、普通话都要测不那么标准的口音）。

用法：python3 tests/speech_e2e/accent_report.py detail-asr.jsonl [--cond clean] [--min 100]
错误率按词数（中文等按字数）加权；句数少于 --min 的标“句数少”，只看大概，不拿来定模型。
"""
import argparse
import collections
import json
import statistics


def size(text, lang):
    return len("".join(text.split())) if lang in ("zh", "ja", "th", "lo") else len(text.split())


def rows(lines, cond):
    by = collections.defaultdict(list)
    for line in lines:
        d = json.loads(line)
        if d.get("cond") == cond and d.get("accent") and d.get("err") is not None:
            by[(d["lang"], d["accent"])].append((d["err"], max(1, size(d.get("text") or "", d["lang"]))))
    out = []
    for (lang, accent), v in by.items():
        w = sum(n for _, n in v)
        out.append((lang, accent, len(v), 100 * sum(e * n for e, n in v) / w, 100 * statistics.median(e for e, _ in v)))
    return sorted(out, key=lambda r: (r[0], -r[3]))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("detail")
    ap.add_argument("--cond", default="clean")
    ap.add_argument("--min", type=int, default=100)
    a = ap.parse_args()
    with open(a.detail, encoding="utf-8") as f:
        table = rows(f, a.cond)
    print("| 语言 | 口音 | 句数 | 错误率 % | 中位 % | 备注 |\n|---|---|---|---|---|---|")
    for lang, accent, n, err, med in table:
        print(f"| {lang} | {accent} | {n} | {err:.1f} | {med:.1f} | {'句数少' if n < a.min else ''} |")


if __name__ == "__main__":
    main()
