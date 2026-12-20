"""拍照翻译：菜名翻译对比（D-001P 合并前补）。

同一批菜名（tests/ocr/content 旧集 + content_blind 盲测集，只取 items 的 name，用原文不经识别），
用 App 同款离线翻译（Hy-MT3-1.8B）分别跑：
  base   App 原提示词
  terms  菜名词表命中 → 混元术语干预前缀 + App 原提示词
  hint   上文最前面加一行菜单场景说明
  both   词表前缀 + 菜单场景说明
每块都和 App 一样带同一份菜单里前 2 条原文当上文。
和人工参考比 chrF，逐条结果存 --out/rows-<集>-<语言>.jsonl 供裁判抽查。

用法：python3 menu_mt_eval.py --cli build-host/mt_cli --model Hy-MT3-1.8B-Q4_K_M.gguf --out /tmp/menumt [--sets blind,old] [--variants base,terms,both]
"""
import argparse
import json
import os
import subprocess
import sys

import sacrebleu

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", "host"))
import menu_terms as MT  # noqa: E402
from mt_test import LANGS, build_prompt  # noqa: E402

LANGS.update({"hi": ("印地语", "Hindi"), "ms": ("马来语", "Malay"), "lo": ("老挝语", "Lao")})
SETS = {"old": os.path.join(HERE, "content"), "blind": os.path.join(HERE, "content_blind"),
        "blind2": os.path.join(HERE, "content_blind2")}
LANG_LIST = ["zh", "en", "ja", "vi", "th", "lo", "ko", "hi", "ms"]


HINT_ZH = "这是餐厅、咖啡馆、酒吧或按摩店价目表上的一项。"


def ctx_prompt(text, tgt, context):
    """App 的上下文模板（OfflineTranslator.contextPrompt）：前几行原文放前面不翻译"""
    return "\n".join(context) + "\n参考上面的信息，把下面的文本翻译成" + LANGS[tgt][0] + "，注意不需要翻译上文，也不要额外解释：\n" + text


def make_prompt(variant, text, src, tgt, prev):
    """和 App 拍照翻译一致：每块带同页前 2 块原文当上文（涉及中文时用上下文模板）；
    hint/both 在上文最前面加一行菜单场景说明（App：MenuTerms.HINT_ZH）；terms/both 前面加词表术语干预。"""
    if variant == "milmmt":  # 老挝语专用模型 MiLMMT-4B 的提示词（App Translators.milmmtPrompt，不带词表和上文）
        en = {"zh": "Chinese", "en": "English", "ja": "Japanese", "vi": "Vietnamese", "th": "Thai", "lo": "Lao",
              "ko": "Korean", "hi": "Hindi", "ms": "Malay"}
        return f"Translate this from {en[src]} to {en[tgt]}:\n{en[src]}: {text}\n{en[tgt]}:", []
    terms = MT.lookup(text, src, tgt) if variant in ("terms", "both") else []
    ctx = ([HINT_ZH] if variant in ("hint", "both") else []) + prev[-2:]
    body = ctx_prompt(text, tgt, ctx) if ctx else build_prompt(text, src, tgt)
    return MT.prompt_prefix(terms) + body, terms


def items(set_name, lang):
    p = os.path.join(SETS[set_name], f"{lang}.json")
    if not os.path.exists(p):
        return []
    d = json.load(open(p, encoding="utf-8"))
    tgt = "en" if lang == "zh" else "zh"
    out = []
    for m in d.get("menus", []):
        for sec in m.get("sections", []):
            for it in sec.get("items", []):
                if it.get("name") and tgt in it.get("refs", {}):
                    out.append({"menu": m["id"], "src": it["name"], "ref": it["refs"][tgt]})
    return out


def run_mt(cli, model, threads, prompts):
    if not prompts:
        return []
    proc = subprocess.run([cli, model, str(threads)], input="\n".join(p.replace("\n", "\\n") for p in prompts) + "\n",
                          capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=6 * 3600)
    if proc.returncode != 0:
        print(proc.stderr[-2000:])
        raise SystemExit("mt_cli 失败")
    return [json.loads(l) for l in proc.stdout.splitlines() if l.startswith("{")][1:]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cli", required=True)
    ap.add_argument("--model", required=True)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--out", required=True)
    ap.add_argument("--sets", default="blind,old")
    ap.add_argument("--langs", default=",".join(LANG_LIST))
    ap.add_argument("--variants", default="base,terms,both")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    variants = a.variants.split(",")
    summary = {}
    for set_name in a.sets.split(","):
        for lang in a.langs.split(","):
            rows = items(set_name, lang)
            if not rows:
                continue
            tgt = "en" if lang == "zh" else "zh"
            cpath = os.path.join(a.out, f"cache-{lang}.json")
            cache = json.load(open(cpath, encoding="utf-8")) if os.path.exists(cpath) else {}
            for k, r in enumerate(rows):
                r["prev"] = [x["src"] for x in rows[max(0, k - 2):k] if x["menu"] == r["menu"]]
            todo = []
            for r in rows:
                for v in variants:
                    p, terms = make_prompt(v, r["src"], lang, tgt, r["prev"])
                    r.setdefault("terms", terms if terms else r.get("terms", []))
                    if p not in cache and p not in todo:
                        todo.append(p)
            outs = run_mt(a.cli, a.model, a.threads, todo)
            for p, o in zip(todo, outs):
                cache[p] = {"out": o.get("out", ""), "ms": o.get("total_ms", 0)}
            json.dump(cache, open(cpath, "w", encoding="utf-8"), ensure_ascii=False)
            res = {}
            for v in variants:
                hyp = []
                ms = 0
                for r in rows:
                    p, terms = make_prompt(v, r["src"], lang, tgt, r["prev"])
                    r["out_" + v] = cache[p]["out"]
                    ms += cache[p]["ms"]
                    if terms:
                        r["terms"] = terms
                    hyp.append(r["out_" + v])
                res[v] = {"chrf": round(sacrebleu.corpus_chrf(hyp, [[r["ref"] for r in rows]]).score, 2),
                          "ms_per_item": round(ms / len(rows))}
            hit = sum(1 for r in rows if r.get("terms"))
            summary[f"{set_name}-{lang}"] = {"items": len(rows), "with_terms": hit, **res}
            print(set_name, lang, len(rows), f"命中词表 {hit}", " ".join(f"{v} {res[v]['chrf']}" for v in variants), flush=True)
            with open(os.path.join(a.out, f"rows-{set_name}-{lang}.jsonl"), "w", encoding="utf-8") as f:
                for r in rows:
                    f.write(json.dumps(r, ensure_ascii=False) + "\n")
    json.dump(summary, open(os.path.join(a.out, "summary.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
