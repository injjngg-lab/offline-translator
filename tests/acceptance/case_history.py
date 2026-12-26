#!/usr/bin/env python3
"""逐条用例历史 + 用例不许随便减（用户 12-15 定的硬规则，R27 / R28）。

R28：每条用例每一轮的结果都自动记下来，分析趋势时看这份记录，不凭印象。
  记录放在 tests/acceptance/history/<测试集>.json：
    {"suite": ..., "rounds": [{"round": "D-005", "date": ..., "commit": ..., "note": ...}],
     "cases": {用例 id: {"D-005": 结果, ...}}}
  结果：1 = 通过，0 = 不通过，小数 = 分数（越高越好），null = 这轮没跑到。

R27：不能因为一条用例总不合格、拖累分数就把它减掉。能减的只有两种：和别的用例重复的，或对应功能已经取消的；
  减掉的只归档不删除（tests/acceptance/archived_cases.jsonl），而且要用户同意（approved 字段写用户原话和日期）。
  check_removed() 由 check_gates.py 调用：和主开发分支比，有用例不见了又没归档 → 门禁失败。

用法：
  python3 tests/acceptance/case_history.py record <测试集> --round D-005 --from 结果.json [--note 说明]
        结果.json 是 {用例 id: 结果}；也可以给每行一条的 .jsonl（有 id、ok 字段，如 eval.py 的结果文件）；
        各测试工具也可以直接调 record()（如 dialogue_entry.py --record D-005）
  python3 tests/acceptance/case_history.py trend [测试集] [--last 5]     # 一直不过的、由过变不过的、新过的
  python3 tests/acceptance/case_history.py check-removed [--base=<提交>]  # 有没有用例被删
"""
import datetime
import json
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HIST = Path(__file__).with_name("history")
ARCHIVE = Path(__file__).with_name("archived_cases.jsonl")
DEFAULT_BASE = "origin/claude/project-thread-v3ymza"
# 不算用例的 json/jsonl：历史记录本身、训练语料、报告、基线、词表等
SKIP_PARTS = ("tests/acceptance/history/", "tests/bench/intimacy/corpus/", "/reports/", "tests/bench/lexicon/")


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True, check=True).stdout


def record(suite, round_label, results, note=""):
    """把一轮的逐条结果并进历史文件。同一轮重复记录会覆盖那一轮。"""
    HIST.mkdir(exist_ok=True)
    p = HIST / f"{suite}.json"
    h = json.loads(p.read_text(encoding="utf-8")) if p.exists() else {"suite": suite, "rounds": [], "cases": {}}
    try:
        commit = git("rev-parse", "--short", "HEAD").strip()
    except Exception:
        commit = ""
    meta = {"round": round_label, "date": datetime.date.today().isoformat(), "commit": commit, "note": note,
            "n": len(results), "pass": sum(1 for v in results.values() if v is not None and v >= 1)}
    h["rounds"] = [r for r in h["rounds"] if r["round"] != round_label] + [meta]
    for cid, v in results.items():
        h["cases"].setdefault(cid, {})[round_label] = v
    for cid, c in h["cases"].items():
        if cid not in results:
            c.pop(round_label, None)
    p.write_text(json.dumps(h, ensure_ascii=False, indent=0, sort_keys=True) + "\n", encoding="utf-8")
    return p


def load_results(path):
    """{用例 id: 结果} 的 .json；或每行一条的 .jsonl（有 id 和 ok 字段，如 tests/adult_dialogue/eval.py 的结果文件）。"""
    text = Path(path).read_text(encoding="utf-8")
    if str(path).endswith(".jsonl"):
        rows = [json.loads(l) for l in text.splitlines() if l.strip()]
        return {r["id"]: int(bool(r["ok"])) for r in rows}
    return json.loads(text)


def trend(suite, last=5):
    p = HIST / f"{suite}.json"
    if not p.exists():
        return None
    h = json.loads(p.read_text(encoding="utf-8"))
    rounds = [r["round"] for r in h["rounds"]][-last:]
    ok = lambda v: v is not None and v >= 1  # noqa: E731
    always_fail, regressed, fixed = [], [], []
    for cid, c in h["cases"].items():
        seq = [c.get(r) for r in rounds if r in c]
        if not seq:
            continue
        if len(seq) >= 2 and not any(ok(v) for v in seq):
            always_fail.append(cid)
        if len(seq) >= 2 and ok(seq[-2]) and not ok(seq[-1]):
            regressed.append(cid)
        if len(seq) >= 2 and not ok(seq[-2]) and ok(seq[-1]):
            fixed.append(cid)
    return dict(rounds=[r for r in h["rounds"] if r["round"] in rounds], always_fail=sorted(always_fail),
                regressed=sorted(regressed), fixed=sorted(fixed))


def _cases_in(text, path):
    """文件里的用例：带 id 的对象。返回 {(id, 主要文本)}。解析不了的文件当作没有用例。"""
    rows = []
    try:
        if path.endswith(".jsonl"):
            rows = [json.loads(l) for l in text.splitlines() if l.strip()]
        else:
            d = json.loads(text)
            rows = d if isinstance(d, list) else next((v for v in d.values() if isinstance(v, list)), []) if isinstance(d, dict) else []
    except Exception:
        return set()
    out = set()
    for r in rows:
        if isinstance(r, dict) and "id" in r:
            out.add(str(r["id"]))
    return out


def _is_case_file(path):
    return path.startswith("tests/") and path.endswith((".jsonl", ".json")) and not any(s in path for s in SKIP_PARTS)


def check_removed(base=DEFAULT_BASE):
    """和 base 比：base 里有、现在哪个测试文件里都没有、也没按规矩归档的用例。返回问题列表（空 = 没问题）。"""
    try:
        mb = git("merge-base", base, "HEAD").strip()  # 和分叉点比，没提交的改动也算
        names = git("diff", "--name-status", "--no-renames", mb, "--", "tests").splitlines()
    except Exception as e:
        return [f"没法和 {base} 比较用例清单：{e}"]
    touched = [l.split("\t", 1) for l in names if l and l[0] in "MD"]
    lost = {}
    for _, path in touched:
        if not _is_case_file(path):
            continue
        try:
            old = _cases_in(git("show", f"{mb}:{path}"), path)
        except Exception:
            continue
        cur = ROOT / path
        new = _cases_in(cur.read_text(encoding="utf-8"), path) if cur.exists() else set()
        for cid in old - new:
            lost.setdefault(cid, path)
    if not lost:
        return []
    # 挪到别的文件的不算删
    everywhere = set()
    for f in git("ls-files", "tests").splitlines():
        if _is_case_file(f) and (ROOT / f).exists():
            everywhere |= _cases_in((ROOT / f).read_text(encoding="utf-8", errors="replace"), f)
    archived = {}
    if ARCHIVE.exists():
        for l in ARCHIVE.read_text(encoding="utf-8").splitlines():
            if l.strip():
                a = json.loads(l)
                archived[str(a.get("id"))] = a
    probs = []
    for cid, path in sorted(lost.items()):
        if cid in everywhere:
            continue
        a = archived.get(cid)
        if not a:
            probs.append(f"用例 {cid}（{path}）被删了但没归档。R27：只有重复或功能已取消的才能减，要先经用户同意，并记进 tests/acceptance/archived_cases.jsonl")
        elif a.get("reason") not in ("重复", "功能取消") or not a.get("approved") or "row" not in a:
            probs.append(f"用例 {cid} 的归档记录不完整：reason 只能是“重复”或“功能取消”，approved 要写用户同意的原话和日期，row 要保留原用例")
    return probs


def main(argv):
    if not argv or argv[0] not in ("record", "trend", "check-removed"):
        print(__doc__)
        return 2
    if argv[0] == "record":
        suite = argv[1]
        rnd = argv[argv.index("--round") + 1]
        src = argv[argv.index("--from") + 1]
        note = argv[argv.index("--note") + 1] if "--note" in argv else ""
        p = record(suite, rnd, load_results(src), note)
        print(f"已记入 {p.relative_to(ROOT)}")
        return 0
    if argv[0] == "trend":
        last = int(argv[argv.index("--last") + 1]) if "--last" in argv else 5
        suites = [a for a in argv[1:] if not a.startswith("--") and not a.isdigit()] or sorted(p.stem for p in HIST.glob("*.json"))
        for s in suites:
            t = trend(s, last)
            if not t:
                print(f"{s}：还没有记录")
                continue
            print(f"### {s}")
            for r in t["rounds"]:
                print(f"- {r['round']}（{r['date']} {r['commit']}）：{r['pass']}/{r['n']} 通过 {r.get('note', '')}")
            for k, name in (("regressed", "上一轮过、这一轮不过"), ("fixed", "上一轮不过、这一轮过"), ("always_fail", "这几轮一直不过")):
                ids = t[k]
                print(f"- {name}：{len(ids)} 条" + ("：" + "、".join(ids[:30]) + ("……" if len(ids) > 30 else "") if ids else ""))
        return 0
    base = next((a.split("=", 1)[1] for a in argv if a.startswith("--base=")), DEFAULT_BASE)
    probs = check_removed(base)
    print("\n".join(probs) if probs else "没有用例被删。")
    return 1 if probs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
