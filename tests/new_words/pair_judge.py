#!/usr/bin/env python3
"""D-010W：同一批新词例句两种做法的译文配对，交给 tests/lexicon_ab/judge.py 的两判官 + 裁定盲评整句意思（API，先估价、超上限就停）。

  pair_judge.py rows <items.jsonl> <基准cfg> <新cfg> <结果.jsonl...>   配对写成 judge.py 的输入（raw=基准，list=新做法）
  pair_judge.py rates <judge输出目录> <报告.md>                       按方向报两种做法“整句意思对”的比例和配对差（95% 区间）
"""
import collections
import json
import math
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[0] / "lexicon_ab"))
sys.path.insert(0, str(HERE.parents[0] / "bench"))


def rows(argv):
    import hashlib
    import new_words as N
    out, base, new, files = argv[0], argv[1], argv[2], argv[3:]
    by = collections.defaultdict(dict)
    for f in files:
        for line in open(f, encoding="utf-8"):
            r = json.loads(line)
            by[r["id"]][r["cfg"]] = r
    n = 0
    with open(out, "w", encoding="utf-8") as f:
        for cid, d in sorted(by.items()):
            if base not in d or new not in d:
                continue
            a, b = d[base], d[new]
            s, t = a["d"].split("-")
            hits = [[a["src"][x:y], e.get("plain") or e["tr"].get(t, "")] for x, y, e in N.shared().hits(a["src"], s)]
            k = hashlib.md5((cid + a["src"]).encode()).hexdigest()[:16]
            f.write(json.dumps({"e": "nw", "d": a["d"], "src": a["src"], "raw": a["out"], "list": b["out"], "hits": hits, "k": k, "id": cid}, ensure_ascii=False) + "\n")
            n += 1
    print("配对", n, "句")


def rates(argv):
    import judge as J
    outd, rep = Path(argv[0]), argv[1]
    per = collections.defaultdict(lambda: {"n": 0, "raw": 0, "list": 0, "d": []})
    for line in open(outd / "verdicts.jsonl", encoding="utf-8"):
        x = json.loads(line)
        if not (x.get("A") and x.get("B")):
            continue
        def ok(side):
            a, b = x["A"][side], x["B"][side]
            if a == b:
                return a
            return x["C"][side] if x.get("C") else None
        r, l = ok("raw_ok"), ok("list_ok")
        if r is None or l is None:
            continue
        p = per[x["d"]]
        p["n"] += 1
        p["raw"] += r
        p["list"] += l
        p["d"].append(int(l) - int(r))
    L = ["# 新词例句：两种做法整句意思对的比例（D-010W，两判官 + 裁定盲评）\n\n",
         "| 方向 | 句数 | 现做法（混写） | 新做法（普通说法） | 差（95% 区间） |\n|---|---|---|---|---|\n"]
    for d, p in sorted(per.items()):
        n = p["n"]
        m = sum(p["d"]) / n
        sd = math.sqrt(sum((v - m) ** 2 for v in p["d"]) / max(n - 1, 1))
        h = 1.96 * sd / math.sqrt(n)
        L.append(f"| {d} | {n} | {100 * p['raw'] / n:.1f}% | {100 * p['list'] / n:.1f}% | {100 * m:+.1f} [{100 * (m - h):+.1f}, {100 * (m + h):+.1f}] |\n")
    Path(rep).write_text("".join(L), encoding="utf-8")
    print("".join(L))


if __name__ == "__main__":
    {"rows": rows, "rates": rates}[sys.argv[1]](sys.argv[2:])
