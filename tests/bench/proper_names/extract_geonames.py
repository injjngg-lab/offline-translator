"""专名词表原料（D-006E）：从 GeoNames（CC BY 4.0）导出地名的中英写法到 src/geo.tsv（构建时只读它，不联网）。
需要先下（几百 MB，别进仓库）：download.geonames.org/export/dump/ 的 allCountries.zip、alternateNamesV2.zip。
  python3 extract_geonames.py 解开的allCountries.txt 解开的alternateNamesV2.txt
挑选（知名度用“别的语言写法有几个”近似）：
- 城镇：人口 ≥ 10 万，或省会/首都；中国另收地级、县级政府驻地（人口 ≥ 3 万）
- 一级行政区（省、州、都道府县等）：别名 ≥ 5
- 名胜、山水、机场车站等：别名 ≥ 15
中文名用标注为首选的那个（繁体转简体），英文名优先用英语别名里的首选，再用 GeoNames 主名。
"""
import sys
from collections import defaultdict
from pathlib import Path

import opencc

HERE = Path(__file__).resolve().parent
T2S = opencc.OpenCC("t2s")
S_CODES = {"MUS", "PAL", "TMPL", "CSTL", "MNMT", "HSTS", "RUIN", "PGDA", "AIRP", "RSTN", "UNIV", "ZOO", "AMUS", "STDM", "TOWR",
           "BDG", "SQR", "SHRN", "GDN", "CH", "MSQE", "CTRB", "OPRA", "THTR", "PYR", "PYRS", "ARCH", "WALLA"}
NATURE = {"L": {"PRK", "RES", "AMUS", "RESN", "RESF"}, "T": {"MT", "MTS", "VLC", "ISL", "ISLS", "PK", "DSRT", "CNYN", "GRGE", "BCH", "CAPE", "PEN", "PLAT"},
          "H": {"LK", "FLLS", "BAY", "SEA", "OCN", "GULF", "STRT", "GLCR", "LGN", "STM", "CNL", "LKS"}}


def main(ac_path, alt_path):
    zh, en = defaultdict(list), defaultdict(list)
    with open(alt_path, encoding="utf-8") as f:
        for line in f:
            r = line.rstrip("\n").split("\t")
            if len(r) < 4:
                continue
            lang = r[2]
            if lang in ("zh", "zh-CN", "zh-Hans"):
                if r[7:8] == ["1"]:   # 历史名
                    continue
                zh[r[1]].append((r[4] == "1", lang != "zh", r[3]))
            elif lang == "en" and not (len(r) > 7 and r[7] == "1"):
                en[r[1]].append((r[4] == "1", r[5] == "1", r[3]))
    rows = []
    with open(ac_path, encoding="utf-8") as f:
        for line in f:
            r = line.rstrip("\n").split("\t")
            gid, name, asc, alts, fcl, fco, cc = r[0], r[1], r[2], r[3], r[6], r[7], r[8]
            if gid not in zh:
                continue
            n = len(alts.split(",")) if alts else 0
            pop = int(r[14] or 0)
            if fcl == "P":
                ok = pop >= 100000 or fco in ("PPLC", "PPLA") or cc == "CN" and fco in ("PPLA2", "PPLA3") and pop >= 30000
                kind = "city"
            elif fcl == "A":
                ok = fco in ("ADM1",) and n >= 5
                kind = "region"
            elif fcl == "S":
                ok = fco in S_CODES and n >= 15
                kind = "landmark"
            else:
                ok = fco in NATURE.get(fcl, ()) and n >= 15
                kind = "nature"
            if not ok:
                continue
            z = sorted(zh[gid], key=lambda x: (not x[0], not x[1]))[0][2]
            z = T2S.convert(z).strip()
            e = sorted(en[gid], key=lambda x: (not x[0], x[1]))[0][2] if en[gid] else name
            rows.append((kind, cc, fco, n, pop, z, e, name if name != e else "", asc if asc not in (e, name) else ""))
    rows.sort(key=lambda x: ({"city": 0, "region": 1, "landmark": 2, "nature": 3}[x[0]], -x[4], -x[3]))
    out = HERE / "src" / "geo.tsv"
    with open(out, "w", encoding="utf-8") as f:
        f.write("# 由 extract_geonames.py 从 GeoNames（CC BY 4.0，geonames.org）生成，别手改。类\t国家\t地物码\t别名数\t人口\t中文\t英文\t主名\tASCII名\n")
        for x in rows:
            f.write("\t".join(map(str, x)) + "\n")
    print(len(rows), "条 →", out)


main(*sys.argv[1:3])
