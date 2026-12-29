#!/usr/bin/env python3
"""取回云端算出的各语言行为快照，覆盖 app/src/test/resources/lang_snapshot/（LangSnapshotTest 用）。

  python3 tests/lang/fetch_snapshot.py <云端运行编号>            # 只补还没录的语言
  python3 tests/lang/fetch_snapshot.py <云端运行编号> vi th      # 重录指定语言（有意改了这些语言自己的行为时）
  python3 tests/lang/fetch_snapshot.py <云端运行编号> --all      # 全部重录（只在第一次建快照时用）

运行编号是“打包与测试”那次运行的编号（网址里 /actions/runs/ 后面那串数字）。用 gh api，只读。
"""
import io, json, subprocess, sys, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DST = ROOT / "app/src/test/resources/lang_snapshot"
REPO = subprocess.run(["git", "-C", str(ROOT), "remote", "get-url", "origin"], capture_output=True, text=True).stdout.strip()
REPO = REPO.rstrip("/").removesuffix(".git").split("github.com/")[-1].split("github.com:")[-1]


def main(argv):
    if not argv:
        print(__doc__); return 2
    run, want = argv[0], set(argv[1:])
    arts = json.loads(subprocess.check_output(["gh", "api", f"repos/{REPO}/actions/runs/{run}/artifacts"]))["artifacts"]
    art = next((a for a in arts if a["name"] == "lang-snapshot"), None)
    if not art:
        print("这次运行没有 lang-snapshot 附件（单元测试那步没跑到？）"); return 1
    data = subprocess.check_output(["gh", "api", f"repos/{REPO}/actions/artifacts/{art['id']}/zip"])
    DST.mkdir(parents=True, exist_ok=True)
    done = []
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        for n in z.namelist():
            code = Path(n).stem
            if not n.endswith(".tsv"):
                continue
            exists = (DST / f"{code}.tsv").exists()
            if "--all" in want or code in want or (not want and not exists):
                (DST / f"{code}.tsv").write_bytes(z.read(n)); done.append(code)
    print("已写入：" + (", ".join(sorted(done)) or "（没有要写的）"))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
