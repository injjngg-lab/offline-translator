"""把新语言误触发复核结果（review_new8/<代码>.json）落到词表（12-29，D-001AL）。
用法：python3 -I apply_review_new8.py [轮次后缀]   之后照常跑 build.py
- term → everyday.json term_only[代码]；ctx → ctx_only[代码]（复核里的写法是去标点的匹配写法，这里换回词表原写法）；
- ctx 里在 spill 两个语料任一个每 10 万句 ≥2 次的，同时进 weak（不能当“两处证据”）；
- drop → 从 <代码>.json 删掉，记进 <代码>.json 的 dropped（防止以后又加回来）；
- blockers → <代码>.json 的 blockers（build.py 合进屏蔽词）。"""
import json, re, sys
from pathlib import Path
D = Path(__file__).resolve().parent
R = D / "review_new8"


def norm(s):
    return " ".join(re.sub(r"[^\w]+", " ", s.lower()).split())


ev = json.load(open(D / "everyday.json", encoding="utf-8"))
for l in ("ru", "es", "pt", "fr", "de", "id", "tl"):
    rv = json.load(open(R / f"{l}.json", encoding="utf-8"))
    doc = json.load(open(D / f"{l}.json", encoding="utf-8"))
    ph = json.load(open(D / "phrases" / f"{l}.json", encoding="utf-8"))
    raw = {}
    lists = list(doc["forms"].values()) + [e["forms"] for e in doc["extras"]] + [v[l] for v in ph["add"].values()]
    for fs in lists:
        for f in fs:
            raw.setdefault(norm(f.lstrip("~@")), set()).add(f.lstrip("~@").lower())
    # spill 里每个说法的命中次数（两个语料分开）
    freq = {}
    for sp in sorted(R.glob(f"{l}.spill*.txt")):
        n = 0
        for line in open(sp, encoding="utf-8"):
            m = re.match(r"== \S+ \S+: (\d+) 句", line)
            if m:
                n = int(m.group(1))
                continue
            m = re.match(r"\s+(\d+) '(.*?)' \[", line)
            if m and n:
                freq[m.group(2)] = max(freq.get(m.group(2), 0), 1e5 * int(m.group(1)) / n)

    def expand(fs):
        out = []
        for f in fs:
            out += sorted(raw.get(norm(f), {f.lower()}))
        return out
    for key, src in (("term_only", "term"), ("ctx_only", "ctx")):
        ev.setdefault(key, {})[l] = sorted(set(ev[key].get(l, [])) | set(expand(rv.get(src, []))))
    hot = [f for f in rv.get("ctx", []) if freq.get(f, 0) >= 2]
    ev["weak"][l] = sorted(set(ev["weak"].get(l, [])) | {norm(f) for f in hot})
    dropped = doc.setdefault("dropped", {})
    for cid, fs in rv.get("drop", {}).items():
        kill = {norm(f) for f in fs}
        base = cid.split(":", 1)[-1]
        hit = False
        for k, v in list(doc["forms"].items()) + [(e["id"], e["forms"]) for e in doc["extras"]] + [(k, v[l]) for k, v in ph["add"].items()]:
            if k != base:
                continue
            keep = [f for f in v if norm(f.lstrip("~@")) not in kill]
            if len(keep) < len(v):
                hit = True
                dropped.setdefault(base, []).extend(f for f in v if f not in keep)
                v[:] = keep
        if not hit:
            print(f"提示：{l} drop {cid} {fs} 没找到")
    doc["blockers"] = sorted(set(doc.get("blockers", [])) | set(rv.get("blockers", [])))
    (D / f"{l}.json").write_text(json.dumps(doc, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    (D / "phrases" / f"{l}.json").write_text(json.dumps(ph, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(l, "term", len(rv.get("term", [])), "ctx", len(rv.get("ctx", [])), "进 weak", len(hot), "drop", sum(map(len, rv.get("drop", {}).values())), "blockers", len(rv.get("blockers", [])))
(D / "everyday.json").write_text(json.dumps(ev, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
