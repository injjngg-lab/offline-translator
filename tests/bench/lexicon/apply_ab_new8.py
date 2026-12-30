"""把混元带/不带词表整句对比的评审结论（review_new8/ab_<代码>.json）落到词表（12-29，D-001AL 第二步）。
用法：先跑一次 build.py（target 按现在的外语译法找意思），再 python3 -I apply_ab_new8.py，之后再跑 build.py
ab_<代码>.json 字段（写法都按词表原写法，不分大小写、去掉 ~@ 比较）：
- drop:  [外语说法]         从这门语言的 forms/extras/phrases 删掉，记进 dropped
- ctx:   [外语说法]         只在成人语境算数（ctx_only），亲密模式下也要本句另有成人说法（intimate_gate）
- zh:    {外语说法: 中文}    外→中改中文译法：写进 form_targets.json（src=ab-new8），build 按写法拆出新意思，分级跟原意思
- target:{旧外语译法: 新}    中→外改外语译法：核心意思写 targets，extras 写 target，phrases 写 prefer
理由写在 ab_<代码>.json 的 why 里（评审逐句记录在共享目录 adult-lexicon-new8/ab/）。"""
import json, re
from pathlib import Path
D = Path(__file__).resolve().parent
R = D / "review_new8"
BUILT = json.load(open(D / "adult_lexicon.json", encoding="utf-8"))


def key(f):
    return f.lstrip("~@").lower()


ev = json.load(open(D / "everyday.json", encoding="utf-8"))
ftd = json.load(open(D / "form_targets.json", encoding="utf-8"))
for l in ("ru", "es", "pt", "fr", "de", "id", "tl"):
    fp = R / f"ab_{l}.json"
    if not fp.exists():
        continue
    fx = json.load(open(fp, encoding="utf-8"))
    doc = json.load(open(D / f"{l}.json", encoding="utf-8"))
    ph = json.load(open(D / "phrases" / f"{l}.json", encoding="utf-8"))
    lists = [(k, v) for k, v in doc["forms"].items()] + [(e["id"], e["forms"]) for e in doc["extras"]] + [(k, v[l]) for k, v in ph["add"].items()]
    extras = {e["id"]: e for e in doc["extras"]}
    dropped = doc.setdefault("dropped", {})
    miss = []
    kill = {key(f) for f in fx.get("drop", [])}
    for k, v in lists:
        keep = [f for f in v if key(f) not in kill]
        if len(keep) < len(v):
            dropped.setdefault(k, []).extend(f for f in v if f not in keep)
            v[:] = keep
    have = {key(f) for _, v in lists for f in v}
    miss += [f for f in fx.get("drop", []) if key(f) in have]
    ctx = [f for f in fx.get("ctx", []) if key(f) not in kill]   # 同时在 drop 里的以 drop 为准
    miss += [f for f in ctx if key(f) not in have]
    ev.setdefault("ctx_only", {})[l] = sorted(set(ev["ctx_only"].get(l, [])) | {key(f) for f in ctx if key(f) in have})
    ev.setdefault("intimate_gate", {})[l] = sorted(set(ev["intimate_gate"].get(l, [])) | {key(f) for f in ctx if key(f) in have})
    # 外→中改译法走写法级译法 form_targets.json（build 把这个写法拆到紧跟着的新意思里，分级跟原意思走）
    ftd["targets"] = [t for t in ftd["targets"] if not (t.get("src") == "ab-new8" and t["lang"] == l)]
    for f, zh in fx.get("zh", {}).items():
        if key(f) not in have:
            miss.append(f)
            continue
        ftd["targets"].append({"lang": l, "form": f.lstrip("~@"), "zh": zh, "src": "ab-new8", "why": fx.get("why", {}).get(f, "整句对比评审")[:120]})
    for old, new in fx.get("target", {}).items():
        cids = [c["id"] for c in BUILT["concepts"] if c.get("target", {}).get(l) == old]
        cids = [c for c in cids if "__ft" not in c or c.split("__ft")[0] not in cids] or cids   # __ft 是 build 按译法拆出来的，跟着原意思走
        cids = [c.split("__ft")[0] for c in cids]
        if not cids:
            miss.append(old)
        for cid in cids:
            base = cid.split(":", 1)[-1]
            if base in doc["forms"]:
                doc.setdefault("targets", {})[base] = new
            elif base in extras:
                extras[base]["target"] = new
            else:
                ph.setdefault("prefer", {}).setdefault(cid, {})[l] = new
    (D / f"{l}.json").write_text(json.dumps(doc, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    (D / "phrases" / f"{l}.json").write_text(json.dumps(ph, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(l, {k: len(fx.get(k, [])) for k in ("drop", "ctx", "zh", "target")}, "没找到:", miss)
(D / "form_targets.json").write_text(json.dumps(ftd, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
(D / "everyday.json").write_text(json.dumps(ev, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
