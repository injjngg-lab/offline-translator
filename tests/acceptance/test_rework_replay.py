#!/usr/bin/env python3
"""回放历史返工：把当初那次改动交给 check_gates.py，断言新流程会要求跑“能拦住这个问题”的门禁。

另外核对 rework_cases.json 与 docs/acceptance/rework-cases.md 的编号和门禁一致，gates.json 的结构没写坏。
用法：python3 tests/acceptance/test_rework_replay.py（需要完整 git 历史：CI 里 checkout 用 fetch-depth: 0）
"""
import json
import re
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))
import check_gates as cg  # noqa: E402


def main():
    fails = []
    cases = json.loads((HERE / "rework_cases.json").read_text(encoding="utf-8"))
    md = (ROOT / "docs/acceptance/rework-cases.md").read_text(encoding="utf-8")
    md_rows = dict(re.findall(r"^\| (RW\d+) \|.*?\| (G-[a-z-]+)[^|]*\|", md, re.M))

    for g in cg.CFG["always"] + [g for a in cg.CFG["areas"] for g in a["gates"]]:
        if g not in cg.CFG["gates"]:
            fails.append(f"gates.json：区域引用了未定义的门禁 {g}")

    for c in cases:
        if md_rows.get(c["id"]) != c["gate"]:
            fails.append(f"{c['id']}：rework-cases.md 写的是 {md_rows.get(c['id'])}，json 写的是 {c['gate']}")
        if "commit" in c:
            try:
                files = cg.changed_files(commit=c["commit"])
            except subprocess.CalledProcessError:
                fails.append(f"{c['id']}：找不到提交 {c['commit']}（CI checkout 要 fetch-depth: 0）")
                continue
        else:
            files = c["files"]
        gates, _ = cg.required_gates(files)
        ok = c["gate"] in gates
        print(f"{'✓' if ok else '✗'} {c['id']} {c['gate']:13s} ← {c.get('commit', 'files')}（{len(files)} 个文件）{c['note']}")
        if not ok:
            fails.append(f"{c['id']}：改动 {c.get('commit')} 没有触发 {c['gate']}，同类问题会漏过")

    missing = set(md_rows) - {c["id"] for c in cases}
    if missing:
        fails.append(f"rework-cases.md 里有、json 里没有：{sorted(missing)}")

    if fails:
        print("\n失败：")
        for f in fails:
            print("  ✗", f)
        return 1
    print(f"\n{len(cases)} 个历史返工全部会被新流程要求的门禁覆盖")
    return 0


if __name__ == "__main__":
    sys.exit(main())
