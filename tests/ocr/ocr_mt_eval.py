"""拍照翻译：识别出错对翻译有多大影响（D-001P）。

同一页、同一块（菜名/段落/条款），分别把“原文”（测试集真值）和“识别结果”交给 App 同款离线翻译，
和人工参考译文比 chrF，看识别后翻译比直接翻原文掉多少分（通过条件：每种语言掉分 ≤3）。

- 识别结果按位置对到真值的块：识别行盖住某真值行一半以上就归到那行所在的块（菜名、点线、价格被框成一行时，
  菜名块和价格块都会拿到它），同块的行按真值行顺序拼起来（只看认字错误对翻译的影响；版面分组另由 layout_eval.py 评）。
- 两边都先过 App 同款 layout.clean（去点线、签字栏下划线）；菜名块里多带出来的价格（真值没有的币种+数字）去掉。
- 价格块不翻译（App 也是原样保留），不计分。
- 外语 → 中文，参考 refs.zh；中文页 → 英文，参考 refs.en。
- 识别结果和原文一字不差的块直接复用原文译文（贪心解码，结果相同）。

用法：
  python3 ocr_mt_eval.py --pred /tmp/ob1/pred --cfg zh=v6s,en=v6s,vi=v6s_aster,th=v6s_th5,... \\
      --cli build-host/mt_cli --model Hy-MT3-1.8B-Q4_K_M.gguf --levels photo --out /tmp/ocrmt
"""
import argparse
import json
import os
import re
import subprocess
import sys
import time
from collections import defaultdict

import sacrebleu
from shapely.geometry import Polygon

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", "bench"))
sys.path.insert(0, os.path.join(HERE, "..", "host"))
import ocr_engine as E  # noqa: E402
import layout  # noqa: E402
from mt_test import LANGS  # noqa: E402

LANGS.update({"hi": ("印地语", "Hindi"), "ms": ("马来语", "Malay"), "lo": ("老挝语", "Lao")})
from prompts import build_prompt  # noqa: E402  与 App 相同的提示词

NO_SPACE = {"zh", "ja", "th", "lo"}


def poly(q):
    p = Polygon(q)
    return p if p.is_valid else p.buffer(0)


def ocr_blocks(gt, pred, lang):
    """返回 {真值块 id: 识别出的文字}"""
    G = [poly(l["quad"]) for l in gt["lines"]]
    by_block = defaultdict(dict)
    for j, pl in enumerate(pred):
        P = poly(pl["quad"])
        best, bi = 0.0, -1
        for i, g in enumerate(G):
            if not P.intersects(g):
                continue
            inter = P.intersection(g).area
            ov = inter / max(1e-6, min(P.area, g.area))
            if ov > best:
                best, bi = ov, i
            if inter >= 0.5 * g.area:  # 盖住这行一半以上：这行所在的块也拿到它
                by_block[gt["lines"][i]["block"]].setdefault(j, (i, min(x for x, _ in pl["quad"]), pl["text"]))
        if bi >= 0 and best >= 0.3:
            by_block[gt["lines"][bi]["block"]].setdefault(j, (bi, min(x for x, _ in pl["quad"]), pl["text"]))
    sep = "" if lang in NO_SPACE else " "
    return {b: sep.join(t for _, _, t in sorted(v.values())) for b, v in by_block.items()}


PRICE_TOKEN = re.compile(r"(?:" + layout.CURRENCY_RE.pattern + r")?\s*\d[\d.,]*\s*(?:" + layout.CURRENCY_RE.pattern + r")?")


def strip_extra_price(ocr, gt):
    """菜名块里多带出来的价格：识别文字末尾的价格，真值里没有就去掉。"""
    m = re.search(r"\s*(" + PRICE_TOKEN.pattern + r")\s*$", ocr)
    if m and m.group(1).strip() and re.search(r"\d", m.group(1)) and m.group(1).strip() not in gt and m.start() > 0:
        return ocr[:m.start()].rstrip()
    return ocr


def run_mt(cli, model, threads, prompts):
    if not prompts:
        return []
    lines = [p.replace("\n", "\\n") for p in prompts]
    proc = subprocess.run([cli, model, str(threads)], input="\n".join(lines) + "\n", capture_output=True, text=True,
                          encoding="utf-8", errors="replace", timeout=6 * 3600)
    if proc.returncode != 0:
        print(proc.stderr[-3000:])
        raise SystemExit("mt_cli 失败")
    outs = [json.loads(l) for l in proc.stdout.splitlines() if l.startswith("{")]
    return outs[1:]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--set", default="/tmp/ocrset")
    ap.add_argument("--pred", required=True, help="ocr_bench 的 pred 目录")
    ap.add_argument("--cfg", required=True, help="语言=pred 子目录，逗号分隔")
    ap.add_argument("--cli", required=True)
    ap.add_argument("--model", required=True)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--levels", default="photo")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    cfg = dict(x.split("=") for x in a.cfg.split(","))
    levels = a.levels.split(",")
    man = [json.loads(l) for l in open(os.path.join(a.set, "manifest.jsonl"), encoding="utf-8")]
    summary = {}
    for lang, sub in cfg.items():
        tgt = "en" if lang == "zh" else "zh"
        rows = []
        for m in man:
            if m["lang"] != lang or m["level"] not in levels:
                continue
            gt = json.load(open(os.path.join(a.set, m["image"][:-4] + ".json"), encoding="utf-8"))
            pf = os.path.join(a.pred, sub, m["image"][:-4] + ".json")
            if not os.path.exists(pf):
                continue
            pred = [dict(l, text=E.post_fix(l["text"], lang)) for l in json.load(open(pf, encoding="utf-8"))["lines"]]
            pred = [l for l in pred if l["text"].strip()]
            got = ocr_blocks(gt, pred, lang)
            for b in gt["blocks"]:
                if b["kind"] == "price" or tgt not in b.get("refs", {}):
                    continue
                g = layout.clean(b["text"])
                o = strip_extra_price(layout.clean(got.get(b["id"], "")), g)
                rows.append({"image": m["image"], "block": b["id"], "kind": b["kind"], "gt": g, "ocr": o, "ref": b["refs"][tgt]})
        uniq = sorted({r["gt"] for r in rows} | {r["ocr"] for r in rows if r["ocr"]})
        cpath = os.path.join(a.out, f"cache-{lang}.json")
        cache = json.load(open(cpath, encoding="utf-8")) if os.path.exists(cpath) else {}
        todo = [t for t in uniq if t not in cache]
        t0 = time.time()
        outs = run_mt(a.cli, a.model, a.threads, [build_prompt(t, lang, tgt) for t in todo])
        for t, o in zip(todo, outs):
            cache[t] = {"out": o.get("out", ""), "total_ms": o.get("total_ms", 0)}
        json.dump(cache, open(cpath, "w", encoding="utf-8"), ensure_ascii=False)
        tr = {t: cache[t]["out"] for t in uniq}
        ms = sum(cache[t]["total_ms"] for t in uniq) / max(1, len(uniq))
        for r in rows:
            r["mt_gt"] = tr.get(r["gt"], "")
            r["mt_ocr"] = tr.get(r["ocr"], "") if r["ocr"] else ""
        refs = [[r["ref"] for r in rows]]
        tok = "zh" if tgt == "zh" else "13a"
        c_gt = sacrebleu.corpus_chrf([r["mt_gt"] for r in rows], refs).score
        c_ocr = sacrebleu.corpus_chrf([r["mt_ocr"] for r in rows], refs).score
        b_gt = sacrebleu.corpus_bleu([r["mt_gt"] for r in rows], refs, tokenize=tok).score
        b_ocr = sacrebleu.corpus_bleu([r["mt_ocr"] for r in rows], refs, tokenize=tok).score
        same = sum(r["gt"] == r["ocr"] for r in rows)
        summary[lang] = {"blocks": len(rows), "same_text": same, "chrf_gt": round(c_gt, 2), "chrf_ocr": round(c_ocr, 2),
                         "chrf_drop": round(c_gt - c_ocr, 2), "bleu_gt": round(b_gt, 2), "bleu_ocr": round(b_ocr, 2),
                         "mt_ms_per_block": round(ms)}
        print(f"{lang}->{tgt}  块 {len(rows)}（识别全对 {same}）  chrF 原文 {c_gt:.2f}  识别后 {c_ocr:.2f}  "
              f"掉 {c_gt - c_ocr:.2f}  BLEU {b_gt:.1f}/{b_ocr:.1f}  {ms:.0f} ms/块", flush=True)
        with open(os.path.join(a.out, f"rows-{lang}.jsonl"), "w", encoding="utf-8") as f:
            for r in rows:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")
    with open(os.path.join(a.out, "summary.json"), "w", encoding="utf-8") as f:
        json.dump(summary, f, ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
