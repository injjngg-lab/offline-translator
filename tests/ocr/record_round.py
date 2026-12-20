"""把一轮拍照识别评测的结果留档（R28 逐条历史 + 用户 12-17“所有测试记录进 GitHub”）。

用 ocr_bench.py 存下的识别结果（不重跑模型），按 App 实际选的组合（每种语言一个），
算每张图的字错率 → tests/acceptance/history/ocr-bench.json（值 = 1 - 字错率），
汇总和逐条 → test-records/ocr-bench/<轮次>-summary.json、<轮次>-details.jsonl.gz，
每页耗时 → tests/acceptance/history/perf.json（ocr-det-ms、ocr-rec-ms，电脑 4 线程）。

用法：python3 record_round.py --round D-001P --pred /tmp/ob1/pred \\
        --cfg zh=v6s,ja=v6s,en=v6s,ms=v6s,vi=v6s_aster,th=v6s_th5,ko=v6s_ko5,hi=v6s_hi5,lo=v6s_lao [--mt /tmp/ocrmt/summary.json]
"""
import argparse
import datetime
import gzip
import json
import os
import subprocess
import sys
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(ROOT, "tests", "acceptance"))
import ocr_bench as B  # noqa: E402
import ocr_engine as E  # noqa: E402
import case_history  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--round", required=True)
    ap.add_argument("--set", default="/tmp/ocrset")
    ap.add_argument("--pred", required=True)
    ap.add_argument("--cfg", required=True)
    ap.add_argument("--mt", help="ocr_mt_eval.py 的 summary.json，一起存")
    a = ap.parse_args()
    cfg = dict(x.split("=") for x in a.cfg.split(","))
    man = [json.loads(l) for l in open(os.path.join(a.set, "manifest.jsonl"), encoding="utf-8")]
    results, details = {}, []
    agg = defaultdict(lambda: defaultdict(lambda: [0, 0]))
    det_ms, rec_ms, n_pages = 0.0, 0.0, 0
    for m in man:
        sub = cfg.get(m["lang"])
        pf = os.path.join(a.pred, sub or "-", m["image"][:-4] + ".json")
        if not sub or not os.path.exists(pf):
            continue
        gt = json.load(open(os.path.join(a.set, m["image"][:-4] + ".json"), encoding="utf-8"))
        d = json.load(open(pf, encoding="utf-8"))
        pred = [dict(l, text=E.post_fix(l["text"], m["lang"])) for l in d["lines"]]
        pred = [l for l in pred if l["text"].strip()]
        tot, errs = B.evaluate(gt, pred, m["lang"])
        cer = tot["err"] / max(1, tot["ref"])
        results[m["image"][:-4]] = round(1 - cer, 4)
        details.append({"image": m["image"], "lang": m["lang"], "cfg": sub, "cer": round(cer, 4), "ms": d["ms"],
                        "tm": d["tm"], "errors": errs})
        for key in ("all", m["level"], gt["scene"]):
            agg[m["lang"]][key][0] += tot["err"]
            agg[m["lang"]][key][1] += tot["ref"]
        det_ms += d["tm"]["det_ms"]
        rec_ms += d["tm"]["rec_ms"]
        n_pages += 1
    summary = {"round": a.round, "date": datetime.date.today().isoformat(), "set": "tests/ocr/make_testset.py 97 页×3 档",
               "cfg": cfg, "cer_percent": {l: {k: round(100 * e / max(1, c), 2) for k, (e, c) in v.items()} for l, v in agg.items()},
               "det_ms_per_page": round(det_ms / max(1, n_pages)), "rec_ms_per_page": round(rec_ms / max(1, n_pages))}
    if a.mt:
        summary["ocr_then_mt"] = json.load(open(a.mt, encoding="utf-8"))
    out = os.path.join(ROOT, "test-records", "ocr-bench")
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, f"{a.round}-summary.json"), "w", encoding="utf-8") as f:
        json.dump(summary, f, ensure_ascii=False, indent=1)
    with gzip.open(os.path.join(out, f"{a.round}-details.jsonl.gz"), "wt", encoding="utf-8") as f:
        for r in details:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    p = case_history.record("ocr-bench", a.round, results, note="值 = 1 - 字错率；每种语言用 App 选定的识别组合")
    # 耗时留档（perf.json 的格式：rounds 列表，每条 metrics）
    pp = os.path.join(ROOT, "tests", "acceptance", "history", "perf.json")
    perf = json.load(open(pp, encoding="utf-8"))
    commit = subprocess.run(["git", "rev-parse", "--short", "HEAD"], cwd=ROOT, capture_output=True, text=True).stdout.strip()
    metrics = {"ocr_det_ms": {"value": summary["det_ms_per_page"], "unit": "ms"},
               "ocr_rec_ms": {"value": summary["rec_ms_per_page"], "unit": "ms"}}
    if a.mt:
        mt = summary["ocr_then_mt"]
        ms = [v["mt_ms_per_block"] for v in mt.values()]
        metrics["ocr_mt_block_ms"] = {"value": round(sum(ms) / max(1, len(ms))), "unit": "ms"}
    perf["rounds"] = [r for r in perf["rounds"] if not (r.get("round") == a.round and r.get("source") == "host-ocr")]
    perf["rounds"].append({"round": a.round, "date": summary["date"], "source": "host-ocr", "commit": commit, "ref": None,
                           "wavs": None, "metrics": metrics})
    with open(pp, "w", encoding="utf-8") as f:
        json.dump(perf, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(json.dumps(summary["cer_percent"], ensure_ascii=False))
    print("逐条历史", p, "；记录", out)


if __name__ == "__main__":
    main()
