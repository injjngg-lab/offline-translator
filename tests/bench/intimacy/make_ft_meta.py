#!/usr/bin/env python3
"""把云端微调打分模型的产物（finetune.py 的 --out/llama/：用和 App 同一份 C++ 代码打的分）变成 App 和对照实现用的两份文件：

  app/src/main/assets/intimacy/ft-meta.json   线性头、每语校准（q2/q4）和热度扣分 off、只列接进来的语言
  tests/bench/intimacy/ft_cache.json          接进来的语言里，全部测试台词（带前两句上文）的原始分（入口模拟秒级跑用）

用法：
  python3 tests/bench/intimacy/make_ft_meta.py --work /tmp/ft3/llama --head /tmp/ft3/head.json --langs en:0.4,th:0.45,lo:0.25
  （off 按调规则台词选：tune_rule.py --work … --params 0.9,OFF,1.0,0.5,1.5，混合方式 max）
"""
import argparse
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import dialogue_entry as de  # noqa: E402
import intimacy_ft  # noqa: E402

MODEL_FILE = "intimacy-ft-q8_0.gguf"  # 和 ModelCatalog.INTIMACY_FT 的文件名一致


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--work", required=True, help="sc-<语言>.json 所在目录（raw、q2、q4）")
    ap.add_argument("--head", required=True)
    ap.add_argument("--langs", required=True, help="语言:off，逗号分隔；空串 = 全部不接")
    a = ap.parse_args()
    head = json.load(open(a.head))
    langs, cache = {}, {}
    for item in filter(None, a.langs.split(",")):
        lang, off = item.split(":")
        sc = json.load(open(Path(a.work) / f"sc-{lang}.json"))
        langs[lang] = dict(q2=sc["q2"], q4=sc["q4"], off=float(off))
        rawd = sc["raw"]
        by = {}
        for r in de.load(lang):
            by.setdefault(r.get("dlg") or r["id"], []).append(r)
        c = {}
        miss = 0
        for dlg in by.values():
            for i, r in enumerate(dlg):
                if r["id"] not in rawd:
                    miss += 1
                    continue
                c[intimacy_ft.key(r["text"], [x["text"] for x in dlg[max(0, i - intimacy_ft.CTX_TURNS):i]])] = round(rawd[r["id"]], 5)
        cache[lang] = dict(sorted(c.items()))
        print(f"{lang}: off {off} q2 {sc['q2']:.3f} q4 {sc['q4']:.3f} 缓存 {len(c)} 句" + (f"（{miss} 句台词没有分数：云端打分之后新加的）" if miss else ""))
    meta = {"model": MODEL_FILE, "head": {"w": [round(x, 7) for x in head["w"]], "b": head["b"]}, "langs": langs}
    intimacy_ft.META.write_text(json.dumps(meta, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    intimacy_ft.CACHE.write_text(json.dumps(cache, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
    print(f"写了 {intimacy_ft.META.relative_to(de.ROOT)}、{intimacy_ft.CACHE.relative_to(de.ROOT)}")


if __name__ == "__main__":
    main()
