"""菜单菜名翻译盲测汇总（D-001P）：把 menu_mt_eval.py 的逐条结果算成 App 实际做法的分数并存档。

App 做法 = 整块正好是词表一条 → 词表译名；否则 → 带词表的模型译文（out_terms）。
用法：python3 tests/ocr/menu_report.py --run 1.8B=/tmp/menumt --run 7B=/tmp/menumt7 --set blind --out test-records/ocr-bench/D-001P-menu
"""
import argparse
import gzip
import json
import os
import sys

import sacrebleu

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import menu_terms as MT  # noqa: E402

LANGS = ["zh", "en", "ja", "vi", "th", "lo", "ko", "hi", "ms"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--run", action="append", required=True, help="名字=menu_mt_eval 输出目录")
    ap.add_argument("--set", default="blind")
    ap.add_argument("--out", required=True, help="输出前缀（写 -summary.json 和 -rows.jsonl.gz）")
    a = ap.parse_args()
    summary, allrows = {}, []
    for spec in a.run:
        name, d = spec.split("=", 1)
        for lang in LANGS:
            p = os.path.join(d, f"rows-{a.set}-{lang}.jsonl")
            if not os.path.exists(p):
                continue
            rows = [json.loads(x) for x in open(p, encoding="utf-8")]
            tgt = "en" if lang == "zh" else "zh"
            app, n_exact = [], 0
            for r in rows:
                e = MT.exact(r["src"], lang, tgt)
                n_exact += e is not None
                r["app"] = e if e is not None else r.get("out_terms", "")
                app.append(r["app"])
                allrows.append({"model": name, "lang": lang, "src": r["src"], "ref": r["ref"], "base": r.get("out_base"),
                                "terms": r.get("out_terms"), "app": r["app"], "matched": r.get("terms", [])})
            refs = [[r["ref"] for r in rows]]
            summary[f"{name}-{lang}"] = {
                "items": len(rows), "exact": n_exact,
                "chrf_base": round(sacrebleu.corpus_chrf([r.get("out_base", "") for r in rows], refs).score, 2),
                "chrf_terms": round(sacrebleu.corpus_chrf([r.get("out_terms", "") for r in rows], refs).score, 2),
                "chrf_app": round(sacrebleu.corpus_chrf(app, refs).score, 2),
            }
            print(name, lang, summary[f"{name}-{lang}"])
    os.makedirs(os.path.dirname(a.out) or ".", exist_ok=True)
    json.dump(summary, open(a.out + "-summary.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    with gzip.open(a.out + "-rows.jsonl.gz", "wt", encoding="utf-8") as f:
        for r in allrows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    main()
