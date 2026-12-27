#!/usr/bin/env python3
"""按改动的文件算出这次交付必须过的验收门禁，并做能自动做的检查。

用法：
  python3 tests/acceptance/check_gates.py                  # 和 origin/claude/project-thread-v3ymza 比
  python3 tests/acceptance/check_gates.py --base=<提交>     # 和指定提交比（看 base...HEAD 的改动）
  python3 tests/acceptance/check_gates.py --commit=<提交>   # 只看某一个提交的改动（回放历史返工用）
  python3 tests/acceptance/check_gates.py --files a b ...   # 直接给文件列表
  加 --markdown 输出成验收清单（贴进 PR 描述 / CI 摘要）；加 --json 输出机器可读结果

会失败（退出码 1）的情况：
  1. Python 对照实现和 App 的 Kotlin 实现只改了一边（G-mirror）。确实不需要同步时，在这次的某条提交说明里写
     “镜像无需同步:<镜像编号>（理由）”，例如“镜像无需同步:prompt（只改了上文拼接，不涉及提示词文本）”。
  2. 词表 App 副本和源文件内容不一致。
  3. requirements.md / rework-cases.md 引用了 gates.json 里没有的门禁编号。
  4. 上一轮收尾没写下一轮规划（R24）：delivery-log.md 里最新一轮是 D-N 时，roadmap.md 的“已覆盖到：D-xxx”
     必须 ≥ D-(N-1)。新一轮开工写 D-N 那条时不会失败；收尾时把 roadmap.md 更新到 D-N。
  5. 测试用例被删了又没归档（R27）：只有重复或功能已取消的用例才能减，要先经用户同意，
     并记进 tests/acceptance/archived_cases.jsonl（见 case_history.py）。
"""
import fnmatch
import json
import re
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import case_history  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
CFG = json.loads((Path(__file__).with_name("gates.json")).read_text(encoding="utf-8"))
DOCS = ROOT / "docs" / "acceptance"
DEFAULT_BASE = "origin/claude/project-thread-v3ymza"


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True, check=True).stdout


def match(path, glob):
    if glob.endswith("/**"):
        return path.startswith(glob[:-3] + "/")
    return fnmatch.fnmatchcase(path, glob)


def changed_files(base=None, commit=None):
    if commit:
        return [f for f in git("diff-tree", "--no-commit-id", "--name-only", "-r", "-m", "--first-parent", commit).split() if f]
    return [f for f in git("diff", "--name-only", f"{base}...HEAD").split() if f]


def commit_messages(base=None, commit=None):
    if commit:
        return git("log", "-1", "--format=%B", commit)
    return git("log", "--format=%B", f"{base}..HEAD")


def required_gates(files):
    gates, why = [], {}
    def add(g, reason):
        if g not in gates:
            gates.append(g)
        why.setdefault(g, []).append(reason)
    for g in CFG["always"]:
        add(g, "每次交付都要")
    for area in CFG["areas"]:
        hit = [f for f in files if any(match(f, gl) for gl in area["globs"])]
        if hit:
            for g in area["gates"]:
                add(g, f"{area['label']}（{', '.join(hit[:3])}{' 等' if len(hit) > 3 else ''}）")
    order = list(CFG["gates"])
    gates.sort(key=order.index)
    return gates, why


def diff_lines(path, base=None, commit=None):
    """某文件这次增删的行（不含 +++/--- 头）。拿不到 diff（--files 模式）时返回 None。"""
    if base is None and commit is None:
        return None
    rng = [f"{commit}^!"] if commit else [f"{base}...HEAD"]
    out = git("diff", "-U0", *rng, "--", path)
    return [l[1:] for l in out.splitlines() if l[:1] in "+-" and not l.startswith(("+++", "---"))]


def side_changed(m, side, files, base, commit):
    paths = [f for f in files if f in m[side]]
    pat = m.get(f"{side}_pattern")
    if not paths or not pat:
        return bool(paths)
    for p in paths:
        lines = diff_lines(p, base, commit)
        if lines is None or any(re.search(pat, l) for l in lines):
            return True
    return False


def mirror_problems(files, messages, base=None, commit=None):
    probs = []
    waived = set(re.findall(r"镜像无需同步[:：]\s*([\w-]+)", messages))
    for m in CFG["mirrors"]:
        if "same_file" in m:
            a, b = (ROOT / p for p in m["same_file"])
            if a.exists() and b.exists() and a.read_bytes() != b.read_bytes():
                probs.append(f"{m['label']}：{m['same_file'][0]} 和 {m['same_file'][1]} 内容不一致")
            continue
        py = side_changed(m, "python", files, base, commit)
        kt = side_changed(m, "kotlin", files, base, commit)
        if py != kt and m["id"] not in waived:
            side, other = ("Python", "Kotlin") if py else ("Kotlin", "Python")
            hint = f"；期望值：{m['expected']}" if m.get("expected") else ""
            probs.append(f"{m['label']}：只改了 {side} 一边（{other} 侧：{', '.join(m['kotlin' if py else 'python'])}）{hint}"
                         f"。确实不用同步就在提交说明里写“镜像无需同步:{m['id']}（理由）”")
    return probs


def doc_problems():
    probs = []
    known = set(CFG["gates"])
    for name in ("requirements.md", "rework-cases.md"):
        p = DOCS / name
        if not p.exists():
            probs.append(f"缺少 docs/acceptance/{name}")
            continue
        for g in set(re.findall(r"\bG-[a-z0-9-]+\b", p.read_text(encoding="utf-8"))):
            if g not in known:
                probs.append(f"docs/acceptance/{name} 引用了不存在的门禁 {g}")
    probs += roadmap_problems()
    # 用户 12-23：测试记录、文档不许带个人信息、电脑配置、本地路径、GitHub 账号（redact.py）
    import redact
    probs += redact.problems()
    return probs


def roadmap_problems(log_text=None, roadmap_text=None):
    """R24：每轮收尾必须更新滚动规划。交付记录最新一轮是 D-N 时，roadmap.md 至少要覆盖到 D-(N-1)。"""
    if log_text is None:
        p = DOCS / "delivery-log.md"
        log_text = p.read_text(encoding="utf-8") if p.exists() else ""
    if roadmap_text is None:
        p = DOCS / "roadmap.md"
        if not p.exists():
            return ["缺少 docs/acceptance/roadmap.md（每轮收尾要写下一轮规划，R24）"]
        roadmap_text = p.read_text(encoding="utf-8")
    rounds = [int(n) for n in re.findall(r"^## D-(\d+)\b", log_text, flags=re.M)]
    m = re.search(r"^已覆盖到：D-(\d+)", roadmap_text, flags=re.M)
    if not m:
        return ["docs/acceptance/roadmap.md 缺少“已覆盖到：D-编号”这一行"]
    if "资料与取舍" not in roadmap_text:
        return ["docs/acceptance/roadmap.md 缺少“资料与取舍”一节（R26：先搜资料再动手，查到什么、怎么取舍要写下来）"]
    if rounds and int(m.group(1)) < max(rounds) - 1:
        return [f"docs/acceptance/roadmap.md 只覆盖到 D-{int(m.group(1)):03d}，上一轮 D-{max(rounds) - 1:03d} 收尾时没写下一轮规划（R24）"]
    return []


def main(argv):
    base, commit, files = DEFAULT_BASE, None, None
    fmt = "text"
    args = list(argv)
    for a in list(args):
        if a.startswith("--base="):
            base = a.split("=", 1)[1]
        elif a.startswith("--commit="):
            commit = a.split("=", 1)[1]
        elif a == "--markdown":
            fmt = "md"
        elif a == "--json":
            fmt = "json"
    if "--files" in args:
        files = args[args.index("--files") + 1:]
        messages = ""
        base = commit = None
    else:
        files = changed_files(base, commit)
        messages = commit_messages(base, commit)

    gates, why = required_gates(files)
    probs = mirror_problems(files, messages, base if not commit else None, commit) + doc_problems()
    if base and not commit:
        probs += case_history.check_removed(base)

    if fmt == "json":
        print(json.dumps({"files": files, "gates": gates, "problems": probs}, ensure_ascii=False, indent=1))
    elif fmt == "md":
        print(f"### 这次交付必须过的验收门禁（{len(files)} 个文件改动）\n")
        print("| 门禁 | 为什么要过 | 怎么验 | 结果 |\n| --- | --- | --- | --- |")
        for g in gates:
            info = CFG["gates"][g]
            print(f"| {g} {info['name']} | {'；'.join(why[g])} | {info['how']} | 待填：通过 / 失败 / 无法验证（原因） |")
        if probs:
            print("\n**自动检查发现的问题（必须先处理）：**\n")
            for p in probs:
                print(f"- {p}")
        else:
            print("\n自动检查：镜像同步、词表副本、门禁编号、滚动规划、用例没被删，均无问题。")
    else:
        print(f"改动文件 {len(files)} 个 → 必须过的门禁：")
        for g in gates:
            print(f"  {g:14s} {CFG['gates'][g]['name']}  ← {'；'.join(why[g])}")
        if probs:
            print("\n问题：")
            for p in probs:
                print(f"  ✗ {p}")
        else:
            print("\n自动检查通过（镜像同步 / 词表副本 / 门禁编号 / 滚动规划 / 用例没被删 / 记录去隐私）")
    return 1 if probs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
