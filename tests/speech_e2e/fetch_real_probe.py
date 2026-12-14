"""临时：在 CI 里探测候选真人语料（是否 gated、config/split、字段、样例）。"""
import json, sys, urllib.request, urllib.parse
H = "https://huggingface.co"
DS = "https://datasets-server.huggingface.co"
def get(u, t=30):
    try:
        with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "probe"}), timeout=t) as r:
            return json.loads(r.read())
    except Exception as e:
        return {"__err": str(e)[:200]}
SEARCH = sys.argv[1].split(",")
REPOS = sys.argv[2].split(",")
for q in SEARCH:
    r = get(f"{H}/api/datasets?search={urllib.parse.quote(q)}&limit=40&full=true")
    print(f"\n### search {q}")
    if isinstance(r, list):
        for d in r:
            print(f"  {d['id']}  gated={d.get('gated')} dl={d.get('downloads')} tags={[t for t in d.get('tags',[]) if t.startswith(('size','format','language:'))][:6]}")
    else:
        print(r)
for repo in REPOS:
    print(f"\n######## {repo}")
    m = get(f"{H}/api/datasets/{repo}")
    print("gated:", m.get("gated"), "private:", m.get("private"), m.get("__err", ""))
    pq = get(f"{H}/api/datasets/{repo}/parquet")
    print("parquet:", json.dumps(pq, ensure_ascii=False)[:1500])
    info = get(f"{DS}/info?dataset={repo}")
    if "dataset_info" in info:
        for cfg, ci in list(info["dataset_info"].items())[:12]:
            print(" cfg", cfg, "splits", {k: v.get("num_examples") for k, v in (ci.get("splits") or {}).items()},
                  "feat", json.dumps(ci.get("features"), ensure_ascii=False)[:600])
    else:
        print("info:", str(info)[:300])
    fr = None
    if isinstance(pq, dict) and pq and "__err" not in pq:
        cfg = next(iter(pq)); sp = next(iter(pq[cfg]))
        fr = get(f"{DS}/first-rows?dataset={repo}&config={urllib.parse.quote(cfg)}&split={urllib.parse.quote(sp)}")
        for row in (fr.get("rows") or [])[:3]:
            print("  row:", json.dumps({k: v for k, v in row["row"].items() if not isinstance(v, (list, dict))}, ensure_ascii=False)[:400])
        if "__err" in fr or "error" in fr: print("  first-rows:", str(fr)[:200])
