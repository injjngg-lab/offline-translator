#!/usr/bin/env python3
"""把云端微调打分模型的产物（finetune.py 的 --out/llama/：用和 App 同一份 C++ 代码打的分）变成 App 和对照实现用的两份文件：

  app/src/main/assets/intimacy/ft-meta.json   线性头、每语校准（q2/q4）和热度扣分 off、只列接进来的语言
  tests/bench/intimacy/ft_cache.json          接进来的语言里，全部测试台词（带前两句上文）的原始分（入口模拟秒级跑用）

用法：
  python3 tests/bench/intimacy/make_ft_meta.py --work /tmp/ft3/llama --head /tmp/ft3/head.json --langs en:0.4,th:0.45,lo:0.25
  （off 按调规则台词选：tune_rule.py --work … --params 0.9,OFF,1.0,0.5,1.5，混合方式 max）

D-010 起按语言可以用别的模型、可以加 veto，而且是**合并**：命令里没列的语言（和它们的缓存）原样保留，列了的整条换掉。
  python3 tests/bench/intimacy/make_ft_meta.py --work /tmp/d10/j1L --langs vi:0.35:javi:0.2 \
      --model javi=intimacy-ft-javi-q8_0.gguf,/tmp/d10/dl1/head/head.json
  --langs 每项 语言:off[:模型名[:veto]]（模型名空 = 顶层默认那份）；--model 名字=GGUF 文件名,线性头 json（文件名和
  ModelCatalog 里那包的 fileName 一致）；--head 换默认那份的线性头；--replace 不合并、只留命令里列的语言（旧用法）；
  --norm vi：这些语言打分前统一写法（intimacy_ft.normalize：去标点小写再首字母大写加句号；sc-<语言>.json 必须是按同样统一过的文字打的分），
  缓存的键也用统一后的文字。
"""
import argparse
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import dialogue_entry as de  # noqa: E402
import intimacy_ft  # noqa: E402

MODEL_FILE = "intimacy-ft-q8_0.gguf"  # 默认那份，和 ModelCatalog.INTIMACY_FT 的文件名一致


def _head(path):
    h = json.load(open(path))
    return {"w": [round(x, 7) for x in h["w"]], "b": h["b"]}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--work", required=True, help="sc-<语言>.json 所在目录（raw、q2、q4）")
    ap.add_argument("--head", help="默认那份模型的线性头（新建或要换时给）")
    ap.add_argument("--langs", required=True, help="语言:off[:模型名[:veto]]，逗号分隔")
    ap.add_argument("--model", action="append", default=[], help="名字=GGUF 文件名,线性头 json（可多次）")
    ap.add_argument("--replace", action="store_true", help="不合并：只留命令里列的语言")
    ap.add_argument("--norm", default="", help="打分前统一写法的语言，逗号分隔")
    a = ap.parse_args()
    old = {} if a.replace or not intimacy_ft.META.exists() else json.loads(intimacy_ft.META.read_text(encoding="utf-8"))
    meta = {"model": old.get("model", MODEL_FILE), "head": old.get("head")}
    if a.head:
        meta["model"], meta["head"] = MODEL_FILE, _head(a.head)
    models = dict(old.get("models", {}))
    for item in a.model:
        name, rest = item.split("=", 1)
        file, head = rest.split(",", 1)
        models[name] = {"file": file, "head": _head(head)}
    langs = dict(old.get("langs", {}))
    cache = {} if a.replace or not intimacy_ft.CACHE.exists() else json.loads(intimacy_ft.CACHE.read_text(encoding="utf-8"))
    for item in filter(None, a.langs.split(",")):
        parts = item.split(":") + ["", ""]
        lang, off, model, veto = parts[0], float(parts[1]), parts[2], parts[3]
        if model and model not in models:
            sys.exit(f"{lang} 用的模型 {model} 没有登记（加 --model {model}=文件名,线性头）")
        if not model and meta["head"] is None:
            sys.exit("还没有默认那份模型的线性头（加 --head）")
        sc = json.load(open(Path(a.work) / f"sc-{lang}.json"))
        cal = dict(q2=sc["q2"], q4=sc["q4"], off=off)
        if model:
            cal["model"] = model
        if veto:
            cal["veto"] = float(veto)
        norm = lang in a.norm.split(",")
        if norm:
            cal["norm"] = True
        nz = intimacy_ft.normalize if norm else (lambda x: x)
        langs[lang] = cal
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
                c[intimacy_ft.key(nz(r["text"]), [nz(x["text"]) for x in dlg[max(0, i - intimacy_ft.CTX_TURNS):i]])] = round(rawd[r["id"]], 5)
        cache[lang] = dict(sorted(c.items()))
        print(f"{lang}: 模型 {model or '默认'} off {off} veto {veto or '无'}{' 统一写法' if norm else ''} q2 {sc['q2']:.3f} q4 {sc['q4']:.3f} 缓存 {len(c)} 句"
              + (f"（{miss} 句台词没有分数：云端打分之后新加的）" if miss else ""))
    used = {c.get("model") for c in langs.values()} - {None}
    if models:
        meta["models"] = {k: v for k, v in sorted(models.items()) if k in used}
    meta["langs"] = langs
    intimacy_ft.META.write_text(json.dumps(meta, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    intimacy_ft.CACHE.write_text(json.dumps(cache, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
    print(f"写了 {intimacy_ft.META.relative_to(de.ROOT)}、{intimacy_ft.CACHE.relative_to(de.ROOT)}")


if __name__ == "__main__":
    main()
