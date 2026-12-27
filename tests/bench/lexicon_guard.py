"""词表、热词发布前的自动检查（D-009W，用户 12-25“词表，热词更新功能也要注意，不影响的词才加进来”“最后影响的词就删了”）。

  python3 tests/bench/lexicon_guard.py check [--base 提交]    查，不过就退出码 1（发布新词表的工作流、门禁 G-lexguard 都跑它）
  python3 tests/bench/lexicon_guard.py write                  查过了再给 new_words.json 写上 checked: true（App 只用带这个标记的更新包）

查什么：
1. 删掉过的写法没有加回来（tests/bench/new_words/removed.json、专名各自的 dropped/stop 表由 build.py 管）；
2. 长词清单 long_words.json 是按现在的写法算的（写法改了没重跑 tests/bench/long_words/build.py 就不过）；
3. 和上一版（--base，默认主开发分支）比，新加或改了的新词条：在仓库普通句子（几万句日常对话、播报，不含成人和新词例句）里命中的，
   每句都要在 tests/bench/lexicon_reviewed.json 里有人看过的结论（ok = 带词表整句意思没变差；drop = 会带偏，必须删掉）。
   没看过的就不过，并列出要看的句子：照用户的翻译标准先看整句意思对不对，再看自然通顺。
4. 结论是 drop 的写法不能还在词表里。
"""
import hashlib
import json
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path[:0] = [str(HERE), str(ROOT / "tests/adult_dialogue"), str(ROOT / "tests/lexicon_ab")]
NW = ROOT / "app/src/main/assets/lexicon/new_words.json"
LEDGER = HERE / "lexicon_reviewed.json"
MAIN = "claude/project-thread-v3ymza"


def key(e, f):
    return f"{e['id']}|{f}"


def base_entries(base):
    try:
        old = subprocess.run(["git", "show", f"{base}:app/src/main/assets/lexicon/new_words.json"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        return {e["id"]: e for e in json.loads(old)["entries"]}
    except (subprocess.CalledProcessError, ValueError):
        return {}


def narrowed(old, new):
    """只是收窄了认词范围（D-010W 给误触发的词条加条件）：exclude 在原来后面追加“|…”、原来没有 context 的加上 context、写法只删不加，其余一样。
    只会少命中、不会多命中，不用再看普通句子"""
    if not old:
        return False
    rest = lambda e: {k: v for k, v in e.items() if k not in ("pl", "exclude", "context", "forms")}
    if rest(old) != rest(new) or not set(new["forms"]) <= set(old["forms"]):   # 写法只删不加（交叉评审删掉的写法）也算收窄
        return False
    oe, ne = old.get("exclude") or "", new.get("exclude") or ""
    oc, nc = old.get("context") or "", new.get("context") or ""
    return (ne == oe or (ne.startswith(oe + "|") if oe else bool(ne))) and (nc == oc or not oc)


def check(base):
    sys.path.insert(0, str(HERE / "long_words"))
    import build as LB   # tests/bench/long_words/build.py
    import new_words as N
    errs = []
    cfg = json.loads(NW.read_text(encoding="utf-8"))
    removed = {(r["src"], r["form"].lower(), r["id"]) for r in json.loads((HERE / "new_words/removed.json").read_text(encoding="utf-8"))}
    for e in cfg["entries"]:
        for f in e["forms"]:
            if (e["src"], f.lower(), e["id"]) in removed:
                errs.append(f"删掉过的写法又回来了：{f}（{e['id']}）")
    lw = json.loads((ROOT / "app/src/main/assets/lexicon/long_words.json").read_text(encoding="utf-8"))
    if lw.get("forms") != LB.digest(LB.forms()):
        errs.append("词表写法改了，长词清单没重跑：python3 tests/bench/long_words/build.py（见文件开头）")
    led = json.loads(LEDGER.read_text(encoding="utf-8")) if LEDGER.exists() else {}
    for e in cfg["entries"]:
        for f in e["forms"]:
            if led.get(key(e, f), {}).get("verdict") == "drop":
                errs.append(f"结论是会带偏整句的写法还在词表里：{f}（{e['id']}）——删掉并记进 removed.json")
    old = base_entries(base)
    # pl（D-010W：快模型前换普通说法还是混写）不改认词，只改喂给模型的写法，由 pick_plain.py 的 API 盲评定，不算“改过”
    strip = lambda e: e and {k: v for k, v in e.items() if k != "pl"}
    changed = [e for e in cfg["entries"] if strip(old.get(e["id"])) != strip(e) and not narrowed(old.get(e["id"]), e)]
    if changed:
        import run as R   # tests/lexicon_ab/run.py：仓库普通句子
        corp = R.corpus()
        nw = N.NewWords({"version": 0, "entries": changed})
        todo = {}
        for lang, xs in corp.items():
            for x in xs:
                for a, b, e in nw.hits(x, lang, intimate=True):
                    k = next((key(e, f) for f in e["forms"] if f.lower() == x[a:b].lower()), key(e, x[a:b].lower()))
                    if k not in led:
                        todo.setdefault(k, []).append(x)
        for k, xs in sorted(todo.items()):
            errs.append(f"新加/改过的词条在普通句子里命中、还没人看过整句：{k}，例：" + " ／ ".join(xs[:3]) + f"（共 {len(xs)} 句）")
    return errs, len(changed)


def main():
    cmd = sys.argv[1] if len(sys.argv) > 1 else "check"
    base = sys.argv[sys.argv.index("--base") + 1] if "--base" in sys.argv else f"origin/{MAIN}"
    errs, n = check(base)
    print(f"和 {base} 比，新加或改了 {n} 条新词条")
    for x in errs:
        print("✗", x)
    if errs:
        sys.exit(1)
    if cmd == "write":
        s = NW.read_text(encoding="utf-8")
        d = json.loads(s)
        if not d.get("checked"):
            d = {**{k: v for k, v in d.items() if k != "entries"}, "checked": True, "entries": d["entries"]}
            NW.write_text(json.dumps(d, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print("✓ 词表发布检查通过" + ("，已写 checked" if cmd == "write" else ""))


if __name__ == "__main__":
    main()
