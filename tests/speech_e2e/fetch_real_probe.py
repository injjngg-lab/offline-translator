"""临时：在 CI 里探测候选真人语料（是否 gated、config/split、字段、样例）。"""
import json, sys, urllib.request, urllib.parse
H = "https://huggingface.co"
DS = "https://datasets-server.huggingface.co"
def get(u, t=40):
    try:
        with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "probe"}), timeout=t) as r:
            return json.loads(r.read())
    except Exception as e:
        return {"__err": str(e)[:200]}
SEARCH = [s for s in sys.argv[1].split(",") if s]
REPOS = [s for s in sys.argv[2].split(",") if s]
for q in SEARCH:
    r = get(f"{H}/api/datasets?search={urllib.parse.quote(q)}&limit=40&full=true")
    print(f"\n### search {q}")
    if isinstance(r, list):
        for d in r:
            if (d.get('downloads') or 0) < 20: continue
            print(f"  {d['id']}  gated={d.get('gated')} dl={d.get('downloads')} tags={[t for t in d.get('tags',[]) if t.startswith(('size','format'))][:4]}")
for spec in REPOS:
    repo, _, want = spec.partition(":")
    print(f"\n######## {repo}")
    m = get(f"{H}/api/datasets/{repo}")
    print("gated:", m.get("gated"), m.get("__err", ""), "license:", (m.get("cardData") or {}).get("license"))
    pq = get(f"{H}/api/datasets/{repo}/parquet")
    if isinstance(pq, dict) and pq and "__err" not in pq:
        print("parquet:", {c: {s: len(v) for s, v in d.items()} for c, d in pq.items()})
    else:
        print("parquet: none", str(pq)[:100])
        tr = get(f"{H}/api/datasets/{repo}/tree/main?recursive=1&limit=60")
        if isinstance(tr, list):
            for f in tr[:40]: print("  file:", f.get("path"), f.get("size"))
        continue
    cfg, sp = (want.split("/") + [None])[:2] if want else (None, None)
    cfg = cfg or next(iter(pq)); sp = sp or next(iter(pq[cfg]))
    info = get(f"{DS}/info?dataset={repo}&config={urllib.parse.quote(cfg)}")
    di = info.get("dataset_info") or {}
    print(" cfg", cfg, "splits", {k: v.get("num_examples") for k, v in (di.get("splits") or {}).items()},
          "feat", json.dumps(di.get("features"), ensure_ascii=False).replace('"_type": "Value"', '')[:500])
    fr = get(f"{DS}/first-rows?dataset={repo}&config={urllib.parse.quote(cfg)}&split={urllib.parse.quote(sp)}")
    for row in (fr.get("rows") or [])[:4]:
        print("  row:", json.dumps({k: v for k, v in row["row"].items() if not isinstance(v, (list, dict))}, ensure_ascii=False)[:350])
    if "__err" in fr: print("  first-rows:", fr["__err"])
