"""把热词表审校清单（fixes.jsonl）套用到 tests/bench/new_words/src/*.json 上。

用法（在 offline-translator 仓库根目录）：
    python3 review/hotword-audit-c451939/apply_fixes.py review/hotword-audit-c451939/fixes.jsonl            # 试跑：只检查，不写文件
    python3 review/hotword-audit-c451939/apply_fixes.py review/hotword-audit-c451939/fixes.jsonl --write    # 写回 src/*.json
    可加 --only-adult / --lang ja,en,zh / --min-severity 中 / --ids id1,id2 只套一部分。

fixes.jsonl 每行：{"id", "file", "lang", "adult", "severity", "types", "issue", "suggest", "ops", "confidence"}
ops（按顺序套到该词条上）：
    {"op":"set","path":"tr.zh","value":...}     path 用点分隔，数字是列表下标（ex.1.ref.zh）
    {"op":"remove_form","value":...} / {"op":"add_form","value":...}
    {"op":"remove_asr","value":...}
    {"op":"add_neg","value":...} / {"op":"remove_neg","value":...}
    {"op":"drop"}                              整条删除
    {"op":"add_entry","entry":{...}}           新增词条（写进原条所在的文件，紧跟原条之后）
套完后用 tests/bench/new_words.py 的匹配器检查：改过和新增的词条，例句仍命中本条、neg 不命中；正则可编译；同语言同写法不重复。
"""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path.cwd()
SRC = ROOT / "tests/bench/new_words/src"
SEV = {"高": 3, "中": 2, "低": 1}


def _walk(obj, parts, create=True):
    for p in parts[:-1]:
        if isinstance(obj, list):
            obj = obj[int(p)]
        else:
            if p not in obj and create:
                obj[p] = {}
            obj = obj[p]
    return obj, parts[-1]


def apply_ops(e, ops, log):
    """返回 (词条或 None 表示删除, 新增词条列表)"""
    added = []
    for op in ops:
        k = op.get("op")
        v = op.get("value")
        if k == "drop":
            return None, added
        if k == "set":
            try:
                parent, last = _walk(e, op["path"].split("."))
            except (KeyError, IndexError, ValueError):
                log.append(f"{e['id']}: set 路径不存在 {op['path']}")
                continue
            if isinstance(parent, list):
                i = int(last)
                if i == len(parent):
                    parent.append(v)   # 下标正好在末尾 = 追加一句
                elif i < len(parent):
                    parent[i] = v
                else:
                    log.append(f"{e['id']}: set 下标越界 {op['path']}")
            elif v in (None, "", [], False) and last in ("context", "exclude", "adult", "nofix"):
                parent.pop(last, None)
            else:
                parent[last] = v
        elif k in ("remove_form", "remove_asr", "remove_neg"):
            key = {"remove_form": "forms", "remove_asr": "asr", "remove_neg": "neg"}[k]
            lst = e.get(key, [])
            low = [x.lower() for x in lst]
            if v.lower() in low:
                del lst[low.index(v.lower())]
            else:
                log.append(f"{e['id']}: {k} 找不到 {v!r}（可能对方已删）")
        elif k in ("add_form", "add_neg"):
            key = "forms" if k == "add_form" else "neg"
            lst = e.setdefault(key, [])
            if v.lower() not in [x.lower() for x in lst]:
                lst.append(v)
        elif k == "add_entry":
            added.append(op["entry"])
        else:
            log.append(f"{e['id']}: 不认识的操作 {k}")
    return e, added


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("fixes")
    ap.add_argument("--write", action="store_true")
    ap.add_argument("--only-adult", action="store_true")
    ap.add_argument("--lang")
    ap.add_argument("--min-severity", default="低")
    ap.add_argument("--ids")
    a = ap.parse_args()
    fixes = [json.loads(l) for l in open(a.fixes, encoding="utf-8") if l.strip()]
    if a.only_adult:
        fixes = [f for f in fixes if f.get("adult")]
    if a.lang:
        fixes = [f for f in fixes if f["lang"] in a.lang.split(",")]
    fixes = [f for f in fixes if SEV.get(f.get("severity"), 1) >= SEV[a.min_severity]]
    if a.ids:
        fixes = [f for f in fixes if f["id"] in a.ids.split(",")]
    by_id = {f["id"]: f for f in fixes}

    files = {p.name: json.loads(p.read_text(encoding="utf-8")) for p in sorted(SRC.glob("*.json"))}
    log, touched, missing = [], set(), set(by_id)
    for name, ents in files.items():
        out = []
        for e in ents:
            f = by_id.get(e["id"])
            if not f:
                out.append(e)
                continue
            missing.discard(e["id"])
            new, added = apply_ops(e, f["ops"], log)
            if new is not None:
                out.append(new)
                touched.add(new["id"])
            for x in added:
                out.append(x)
                touched.add(x["id"])
        files[name] = out
    for m in sorted(missing):
        log.append(f"{m}: 词表里找不到这条（可能对方已删或改了编号）")

    # 检查
    sys.path.insert(0, str(ROOT / "tests/bench"))
    import new_words as NW
    allents = [e for ents in files.values() for e in ents if not e.get("drop")]
    errs = []
    seen, ids = {}, set()
    for e in allents:
        if e["id"] in ids:
            errs.append(f"编号重复：{e['id']}")
        ids.add(e["id"])
        for k in ("context", "exclude"):
            if e.get(k):
                try:
                    re.compile(e[k])
                except re.error as ex:
                    errs.append(f"{e['id']}: {k} 正则错：{ex}")
        for fm in dict.fromkeys(x.lower() for x in e["forms"]):
            key = (e["src"], re.sub(r"\s+", "", fm) if e["src"] in ("th", "lo") else fm)
            if key in seen and seen[key] != e["id"]:
                errs.append(f"写法重复：{key} 在 {seen[key]} 和 {e['id']}")
            seen[key] = e["id"]
    cfg = {"version": 0, "entries": [dict({k: v for k, v in e.items() if k not in ("ex", "neg", "ok", "_file")},
                                          forms=[x.lower() for x in e["forms"]]) for e in allents]}
    nw = NW.NewWords(cfg)
    for e in allents:
        if e["id"] not in touched:
            continue
        for x in e.get("ex", []):
            hs = nw.hits(x["src"], e["src"], True)
            if e["id"] not in [h[2]["id"] for h in hs]:
                low = x["src"].lower()
                spans = [(m.start(), m.end()) for fm in e["forms"] for m in re.finditer(re.escape(fm.lower()), low)]
                other = [h[2]["id"] for h in hs if any(a < h[1] and h[0] < b for a, b in spans)]
                if other:   # 本条写法在句中，但被别条更长的写法占了位（那条会给提示），不算错
                    log.append(f"{e['id']}: 例句由更长写法 {other[0]} 命中：{x['src']}")
                else:
                    errs.append(f"{e['id']}: 例句不命中本条：{x['src']}")
        for x in e.get("neg", []):
            if e["id"] in [h[2]["id"] for h in nw.hits(x, e["src"], True)]:
                errs.append(f"{e['id']}: 反例被命中：{x}")
    print(f"套用 {len(by_id)} 条修改，改动/新增词条 {len(touched)} 条")
    for l in log:
        print("提示", l)
    for l in errs:
        print("检查不过", l)
    if a.write:
        for name, ents in files.items():
            (SRC / name).write_text(json.dumps(ents, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print("已写回 src/*.json；接着跑 python3 tests/bench/new_words/build.py <新版本号> 和单元测试")
    sys.exit(1 if errs else 0)


main()
