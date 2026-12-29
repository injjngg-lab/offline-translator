"""把补漏说法（review_new8/add_<代码>.json，{意思id: [说法]}）并进新语言词表（12-29，D-001AL）。意思 id 可以是 concepts、本语言 extras 或 phrases 里的。"""
import json
from pathlib import Path
D = Path(__file__).resolve().parent
for l in ("ru", "es", "pt", "fr", "de", "id", "tl"):
    add = json.load(open(D / "review_new8" / f"add_{l}.json", encoding="utf-8"))
    doc = json.load(open(D / f"{l}.json", encoding="utf-8"))
    ph = json.load(open(D / "phrases" / f"{l}.json", encoding="utf-8"))
    ex = {e["id"]: e["forms"] for e in doc["extras"]}
    allp = {c["id"] for f in (D / "phrases").glob("*.json") for c in json.load(open(f, encoding="utf-8")).get("concepts", [])}
    allp |= {k for f in (D / "phrases").glob("*.json") for k in json.load(open(f, encoding="utf-8")).get("add", {})}
    dropped = {f.lstrip("~@").lower() for v in doc.get("dropped", {}).values() for f in v}
    n = 0
    for cid, fs in add.items():
        fs = [f for f in fs if f.lstrip("~@").lower() not in dropped]
        if cid in doc["forms"]:
            tgt = doc["forms"][cid]
        elif cid in ex:
            tgt = ex[cid]
        elif cid in ph["add"] or cid in allp:
            tgt = ph["add"].setdefault(cid, {}).setdefault(l, [])
        else:
            print(f"提示：{l} 没有意思 {cid}，跳过 {fs}")
            continue
        have = {f.lstrip("~@").lower() for f in tgt}
        new = [f for f in fs if f.lstrip("~@").lower() not in have]
        tgt.extend(new)
        n += len(new)
    (D / f"{l}.json").write_text(json.dumps(doc, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    (D / "phrases" / f"{l}.json").write_text(json.dumps(ph, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(l, "补", n)
