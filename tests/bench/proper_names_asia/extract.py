"""越/泰/老挝/日/韩 ↔ 中 专名词表原料抽取（D-007N，用户 12-23“去搜集其他语言的专有名词词表”）。
来源（都是维基数据 Wikidata 的名字，CC0）：
- ParaNames 1.0（bltlab/ParaNames，Hugging Face；论文 arXiv 2405.09496）：人名/地名/机构名在 400+ 语言里的写法。
  这里只留 中文 + 越/泰/老挝/日/韩 至少一种有写法的实体；n = 这个实体在多少种语言里有名字（越出名越多，当知名度用）。
- 维基数据查询服务按类别拉的表（城市、一级行政区、名胜、世界遗产、机场、企业、品牌、大学、球会、机构、山、岛、湖、虚构角色、乐队、节日等），
  带简体中文名（zh-hans/zh-cn）和维基站点数 sl（知名度）。
输出 src/wikidata.tsv：qid  类型  知名度  中文  越  泰  老挝  日  韩（中文统一转简体；没有的写法留空）。
用法：python3 extract.py <ParaNames 精简 json> <维基数据类别表目录>   （原始下载不进仓库，只进这份 tsv）
"""
import json
import re
import sys
from pathlib import Path

import opencc

HERE = Path(__file__).resolve().parent
LS = ["vi", "th", "lo", "ja", "ko"]
cc = opencc.OpenCC("t2s")
T = {"PER": "人", "LOC": "地", "ORG": "机构"}
WD_T = {"city": "地", "admin1": "地", "attraction": "名胜", "heritage": "名胜", "airport": "名胜", "station": "名胜", "mountain": "地",
        "island": "地", "lake": "地", "river": "地", "business": "品牌", "brand": "品牌", "product": "品牌", "university": "机构", "club": "机构",
        "org": "机构", "fiction": "人", "band": "人", "festival": "名胜"}


def clean(s):
    s = re.sub(r"\s*[（(][^）)]*[）)]\s*", "", s or "").strip()
    return s if s and "\t" not in s and len(s) <= 40 else ""


def keep(r):
    """收哪些：维基数据按类别拉的（已按站点数过滤）全收；ParaNames 只收够出名的：
    人名：中文名带间隔号的（外国人）要 ≥90 种语言有名字且越泰老日韩里至少 3 种有，东亚人名 ≥25 且至少 2 种；
    地名 ≥60 且至少 3 种（法国村镇常被机器人批量建几十种语言的名字，但泰/越文没有）；机构 ≥40 且至少 2 种"""
    if r["src"] == "wd":
        return True
    n, pt = r["score"], r["pt"]
    k = sum(1 for l in LS if r[l])   # 越泰老日韩里有几种有名字
    if pt == "PER":
        return n >= 90 and k >= 3 if re.search(r"[·・\-A-Za-z]", r["zh"]) else n >= 25 and k >= 2
    if pt == "LOC":
        return n >= 60 and k >= 3
    return n >= 40 and k >= 2


def main():
    pn = json.load(open(sys.argv[1], encoding="utf-8"))
    rows = {}
    for q, v in pn.items():
        rows[q] = {"src": "pn", "pt": v["type"], "t": T.get(v["type"], "地"), "score": v["n"], "zh": cc.convert(clean(v.get("zh"))), **{l: clean(v.get(l)) for l in LS}}
    for p in sorted(Path(sys.argv[2]).glob("*.json")):
        t = WD_T.get(p.stem, "地")
        for r in json.load(open(p, encoding="utf-8")):
            zh = clean(r.get("zh-hans") or r.get("zh-cn") or r.get("zh"))
            if not zh:
                continue
            old = rows.get(r["q"], {})
            new = {"src": "wd", "t": t, "score": max(old.get("score", 0), r["sl"] * 2), "zh": cc.convert(zh)}   # 站点数×2 ≈ 有名字的语言数，两种知名度取大
            for l in LS:
                new[l] = clean(r.get(l)) or old.get(l, "")
            rows[r["q"]] = new
    out = ["#qid\t类型\t知名度\tzh\t" + "\t".join(LS)]
    n = 0
    for q, r in sorted(rows.items(), key=lambda x: (-x[1]["score"], x[0])):
        if not r["zh"] or not any(r[l] for l in LS) or not keep(r):
            continue
        out.append("\t".join([q, r["t"], str(r["score"]), r["zh"]] + [r[l] for l in LS]))
        n += 1
    (HERE / "src/wikidata.tsv").write_text("\n".join(out) + "\n", encoding="utf-8")
    print("实体", n)


main()
