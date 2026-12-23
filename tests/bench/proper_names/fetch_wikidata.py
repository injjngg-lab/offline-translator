"""专名词表原料（D-006E）：从维基数据取各类专名的中英标签，存进 src/wd_<类>.json（构建时只读这些文件，不联网）。
用 www.wikidata.org/w/api.php（搜索 haswbstatement + wbgetentities），不用 SPARQL（查询服务限流）。
用法：python3 tests/bench/proper_names/fetch_wikidata.py [类名…]
"""
import json
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
API = "https://www.wikidata.org/w/api.php"
UA = {"User-Agent": "offline-translator-lexicon/0.1"}

# 类名: (搜索条件列表, 每个条件最多取几条（按被链接数排序）)
CATS = {
    "cn_admin": (["haswbstatement:P31=Q1615742", "haswbstatement:P31=Q57362", "haswbstatement:P31=Q1748406",
                  "haswbstatement:P31=Q779415", "haswbstatement:P31=Q748149", "haswbstatement:P31=Q1062710",
                  "haswbstatement:P31=Q13739039"], 3000),
    "country": (["haswbstatement:P31=Q3624078", "haswbstatement:P31=Q6256", "haswbstatement:P31=Q46395"], 400),
    "city": (["haswbstatement:P31=Q1637706", "haswbstatement:P31=Q5119", "haswbstatement:P31=Q1549591",
              "haswbstatement:P31=Q515"], 4000),
    "region": (["haswbstatement:P31=Q35657", "haswbstatement:P31=Q11828004", "haswbstatement:P31=Q50337",
                "haswbstatement:P31=Q1221156"], 600),
    "person": (["haswbstatement:P31=Q5"], 10000),
    "person_cn": (["haswbstatement:P31=Q5 haswbstatement:P27=Q148", "haswbstatement:P31=Q5 haswbstatement:P27=Q865",
                   "haswbstatement:P31=Q5 haswbstatement:P27=Q8646", "haswbstatement:P31=Q5 haswbstatement:P27=Q13426199"], 4000),
    "landmark": (["haswbstatement:P1435=Q9259", "haswbstatement:P31=Q570116", "haswbstatement:P31=Q570116 haswbstatement:P17=Q148",
                  "haswbstatement:P1435=Q1187405", "haswbstatement:P31=Q33506", "haswbstatement:P31=Q22698",
                  "haswbstatement:P31=Q12280", "haswbstatement:P31=Q44539", "haswbstatement:P31=Q8502 haswbstatement:P17=Q148",
                  "haswbstatement:P31=Q23397 haswbstatement:P17=Q148", "haswbstatement:P31=Q1248784"], 2500),
    "org": (["haswbstatement:P31=Q4830453", "haswbstatement:P31=Q891723", "haswbstatement:P31=Q431289",
             "haswbstatement:P31=Q6881511", "haswbstatement:P31=Q3918", "haswbstatement:P31=Q18127",
             "haswbstatement:P31=Q476028", "haswbstatement:P31=Q1004"], 2500),
}


def get(params):
    url = API + "?" + urllib.parse.urlencode({**params, "format": "json"})
    for i in range(6):
        try:
            return json.load(urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60))
        except Exception as e:   # 限流/网络抖动：退避重试
            time.sleep(5 * (i + 1))
            err = e
    raise err


def search(q, limit):
    ids, off = [], 0
    while off < limit:
        d = get({"action": "query", "list": "search", "srsearch": q, "srlimit": 50, "sroffset": off,
                 "srsort": "incoming_links_desc", "srprop": "", "srnamespace": 0})
        hits = d.get("query", {}).get("search", [])
        ids += [h["title"] for h in hits]
        if "continue" not in d or not hits:
            break
        off = d["continue"]["sroffset"]
        time.sleep(0.2)
    return ids[:limit]


def entities(ids):
    out = {}
    for i in range(0, len(ids), 50):
        d = get({"action": "wbgetentities", "ids": "|".join(ids[i:i + 50]), "props": "labels|aliases|sitelinks|claims",
                 "languages": "en|zh-hans|zh-cn|zh|zh-hant|zh-tw|zh-hk"})
        for k, e in d.get("entities", {}).items():
            if "missing" in e:
                continue
            lab = {l: v["value"] for l, v in e.get("labels", {}).items()}
            ali = {l: [a["value"] for a in v] for l, v in e.get("aliases", {}).items()}
            p31 = [c["mainsnak"].get("datavalue", {}).get("value", {}).get("id") for c in e.get("claims", {}).get("P31", [])]
            p17 = [c["mainsnak"].get("datavalue", {}).get("value", {}).get("id") for c in e.get("claims", {}).get("P17", [])]
            p27 = [c["mainsnak"].get("datavalue", {}).get("value", {}).get("id") for c in e.get("claims", {}).get("P27", [])]
            out[k] = {"id": k, "labels": lab, "aliases": ali, "sitelinks": len(e.get("sitelinks", {})),
                      "zhwiki": e.get("sitelinks", {}).get("zhwiki", {}).get("title"),
                      "enwiki": e.get("sitelinks", {}).get("enwiki", {}).get("title"),
                      "p31": [x for x in p31 if x], "p17": [x for x in p17 if x], "p27": [x for x in p27 if x]}
        time.sleep(0.2)
    return out


def main():
    for cat in sys.argv[1:] or list(CATS):
        qs, lim = CATS[cat]
        ids = []
        for q in qs:
            got = search(q, lim)
            print(cat, q, len(got), flush=True)
            ids += got
        ids = list(dict.fromkeys(ids))
        ents = entities(ids)
        (HERE / "src" / f"wd_{cat}.json").write_text(json.dumps(list(ents.values()), ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
        print(cat, "实体", len(ents), flush=True)


main()
