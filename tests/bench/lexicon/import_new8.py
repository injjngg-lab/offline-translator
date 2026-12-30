"""把八种新语言（ru es pt fr de id tl）词表初稿转成仓库格式（12-29，D-001AL）。
用法：python3 -I import_new8.py 初稿目录 ref_extras.tsv
- forms 里不在 concepts.tsv 的 id（别的语言加过的补充意思）挪进 extras，中文意思/英文释义取 ref_extras；
- extras 每条补 zh_target（给中文那一侧用的首选中文说法：取 zh 第一段、去掉括号说明），build.py 写进 target.zh；
- phrases 写成 phrases/<代码>.json 的 add；targets（首选译法和匹配说法分开的）原样留给 build.py。"""
import csv, json, re, sys
from pathlib import Path
D = Path(__file__).resolve().parent
src, ref = Path(sys.argv[1]), sys.argv[2]
ids = {r["id"] for r in csv.DictReader(open(D / "concepts.tsv", encoding="utf-8"), delimiter="\t")}
ex = {}
for line in open(ref, encoding="utf-8"):
    p = line.rstrip("\n").split("\t")
    if len(p) >= 3:
        ex[p[0]] = (p[1], p[2])


def zh_target(z):
    z = re.sub(r"[（(][^）)]*[）)]", "", z or "").strip()
    return re.split(r"[、，,/；;]", z)[0].strip()


for l in ("ru", "es", "pt", "fr", "de", "id", "tl"):
    d = json.load(open(src / f"{l}.json", encoding="utf-8"))
    forms = {k: v for k, v in d["forms"].items() if k in ids}
    extras = []
    for k, v in d["forms"].items():
        if k not in ids:
            z, e = ex.get(k, ("", ""))
            extras.append({"id": k, "zh": z, "en": e, "forms": v})
    seen = {e["id"] for e in extras}
    extras += [e for e in d.get("extras", []) if e["id"] not in seen]
    for e in extras:
        e.setdefault("zh_target", zh_target(e["zh"]))
    out = {"lang": l, "forms": forms, "extras": extras}
    if d.get("targets"):
        out["targets"] = d["targets"]
    out["notes"] = d.get("notes", {})
    (D / f"{l}.json").write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    ph = {"_说明": f"{l}：床上口语短语（称呼/指令/反应/安全），12-29 新语言初稿。@ 开头的只在成人语境算数。",
          "add": {k: {l: v} for k, v in d.get("phrases", {}).items()}}
    (D / "phrases" / f"{l}.json").write_text(json.dumps(ph, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(l, len(forms), len(extras), len(ph["add"]))
