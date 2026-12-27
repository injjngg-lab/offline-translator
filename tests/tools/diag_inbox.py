#!/usr/bin/env python3
"""取回用户从 App 上传的诊断包、解开、出报告（R71，D-001G）。

用户在 App“设置 → 问题反馈 → 上传诊断数据”点上传后，加密包落在私有收件箱仓库 diag-inbox 的 inbox/ 里。
本工具：拉取收件箱（git clone/pull）→ 用私钥解开每个新包 → 每包一个目录 + report.md；
真机包另出打分表 score.md（diag_score.py），自动和上一个真机包并排比。
解开的内容含对话原文和录音，只放项目私有文件夹，不进公开仓库。

用法：python3 tests/tools/diag_inbox.py --inbox 收件箱克隆目录 --key 私钥.pem --out 输出目录 [--all]
"""
import argparse
import os
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from diag_decrypt import extract  # noqa: E402
from diag_report import report  # noqa: E402
import diag_score  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--inbox", required=True)
    ap.add_argument("--key", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--all", action="store_true", help="已解开过的也重解")
    a = ap.parse_args()
    if os.path.isdir(os.path.join(a.inbox, ".git")):
        subprocess.run(["git", "-C", a.inbox, "pull", "-q", "--ff-only"], check=False)
    src = os.path.join(a.inbox, "inbox")
    names = sorted(n for n in os.listdir(src) if n.endswith(".otdiag")) if os.path.isdir(src) else []
    key = open(a.key, "rb").read()
    new = 0
    for n in names:
        dst = os.path.join(a.out, n[:-len(".otdiag")])
        if os.path.exists(os.path.join(dst, "report.md")) and not a.all:
            continue
        os.makedirs(dst, exist_ok=True)
        try:
            files = extract(open(os.path.join(src, n), "rb").read(), key, dst)
            open(os.path.join(dst, "report.md"), "w", encoding="utf-8").write(report(dst))
            print(f"新包 {n}：{len(files)} 个文件 → {dst}/report.md")
            if n.startswith("diag-"):      # 真机包自动打分，并和上一个真机包并排比（CI 自测包不打分）
                md = diag_score.write(dst, diag_score.previous_real(dst))
                print(f"  打分表 → {dst}/score.md；" + next((l for l in md.splitlines() if l.startswith(("变差的项", "没有变差"))), ""))
            new += 1
        except Exception as e:  # noqa: BLE001
            print(f"解不开 {n}：{e}")
    print(f"收件箱共 {len(names)} 个包，这次新解开 {new} 个")


if __name__ == "__main__":
    main()
