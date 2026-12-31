#!/usr/bin/env python3
"""拍照翻译“几块一起翻”（D-012P）对照：同一批菜名提示词，一块一块翻 vs 几块一起翻（translator_core.generate_batch）。

提示词和 App 菜单页一样（菜名词表术语干预 + 同页前 2 块原文当上文，见 menu_mt_eval.make_prompt 的 terms 变体）。
比三样：和人工参考的 chrF、两种翻法逐条一样的比例、每块平均耗时。
用法：python3 tests/ocr/photo_batch_eval.py --cli build-host/mt_cli --model 混元1.8B.gguf --out 结果目录 [--sets blind,blind2,old]
"""
import argparse, json, os, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import menu_mt_eval as M  # noqa: E402


def run(cli, model, threads, prompts, batch):
    env = dict(os.environ)
    if batch:
        env["MT_BATCH"] = "1"
    t0 = time.time()
    p = subprocess.run([cli, model, str(threads)], input="\n".join(x.replace("\n", "\\n") for x in prompts) + "\n",
                       capture_output=True, text=True, encoding="utf-8", errors="replace", env=env, timeout=6 * 3600)
    if p.returncode != 0:
        raise SystemExit(p.stderr[-2000:])
    lines = [json.loads(l) for l in p.stdout.splitlines() if l.startswith("{")]
    load = lines[0].get("load_ms", 0)
    return [l["out"] for l in lines[1:]], (time.time() - t0) * 1000 - load


def main():
    import sacrebleu
    ap = argparse.ArgumentParser()
    ap.add_argument("--cli", required=True)
    ap.add_argument("--model", required=True)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--out", required=True)
    ap.add_argument("--sets", default="blind,blind2,old")
    ap.add_argument("--langs", default="en,ja,vi,th,ko,lo,zh")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    summary = {}
    for lang in a.langs.split(","):
        rows = []
        for s in a.sets.split(","):
            items = M.items(s, lang)
            for k, r in enumerate(items):
                r["prev"] = [x["src"] for x in items[max(0, k - 2):k] if x["menu"] == r["menu"]]
                r["set"] = s
            rows += items
        if not rows:
            continue
        tgt = "en" if lang == "zh" else "zh"
        prompts = [M.make_prompt("terms", r["src"], lang, tgt, r["prev"])[0] for r in rows]
        seq, ms_seq = run(a.cli, a.model, a.threads, prompts, False)
        bat, ms_bat = run(a.cli, a.model, a.threads, prompts, True)
        refs = [[r["ref"] for r in rows]]
        res = {"n": len(rows), "chrf_seq": round(sacrebleu.corpus_chrf(seq, refs).score, 2),
               "chrf_batch": round(sacrebleu.corpus_chrf(bat, refs).score, 2),
               "same": round(sum(x == y for x, y in zip(seq, bat)) / len(rows), 3),
               "ms_seq": round(ms_seq / len(rows)), "ms_batch": round(ms_bat / len(rows))}
        summary[lang] = res
        print(lang, res, flush=True)
        with open(os.path.join(a.out, f"rows-{lang}.jsonl"), "w", encoding="utf-8") as f:
            for r, x, y in zip(rows, seq, bat):
                f.write(json.dumps({"set": r["set"], "src": r["src"], "ref": r["ref"], "seq": x, "batch": y}, ensure_ascii=False) + "\n")
    json.dump(summary, open(os.path.join(a.out, "summary.json"), "w"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
