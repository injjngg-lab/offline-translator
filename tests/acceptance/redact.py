#!/usr/bin/env python3
"""测试记录、文档去隐私（用户 12-21 16:05 / 12-23 00:26：“测试记录详细记录，上传 github，但不要泄露我的信息，
包括但不限于个人信息，电脑配置，本地路径等等”；项目指令 16）。

仓库目前是公开的，测试记录（test-records/）、交付记录和各测试报告都会被人看到。这里统一把下面几类换成中性说法：
  - 本机/云端绝对路径（/home/…、/tmp/…、/mnt/project-files/…、C:\\Users\\…、/Users/…）→ <本机目录> 等占位
  - 机器配置（CPU 型号）→ 云端机器
  - GitHub 账号（仓库地址里的账号名、云端运行链接）→ 本仓库 / 云端运行 <编号>
  - 邮箱、用户手机型号、所在城市

用法：
  python3 tests/acceptance/redact.py --check     # 只查，有就列出并返回 1（check_gates 调用）
  python3 tests/acceptance/redact.py --fix       # 就地改（.gz 解压改完再压回去）
sync_records.py 写入记录前也调用 scrub()，以后同步进来的记录自动去掉。
"""
import gzip
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]

# 要查/改的范围：测试记录、验收文档、各测试的报告和说明（.py 代码里的 /tmp 默认参数是通用临时目录，不算本地信息，不动）
SCOPES = [
    ("test-records", None),
    ("docs/acceptance", (".md",)),
    ("tests", (".md",)),          # 各测试的说明、子智能体任务书、reports/ 下的报告
    ("tests", ("report.json",)),  # reports/ 下云端报告的 json
]
TEXT_EXT = (".md", ".json", ".jsonl", ".txt", ".csv", ".tsv", ".log")

_REPOS = r"(?:offline-translator|speech-testsets|video-subtitle-tool)"
RULES = [
    # 云端运行链接 → 只留编号（链接里带账号名）
    (re.compile(r"https?://github\.com/[A-Za-z0-9_.-]+/" + _REPOS + r"/actions/runs/(\d+)(?:/job/\d+|/attempts/\d+)?"), r"云端运行 \1"),
    (re.compile(r"https?://github\.com/[A-Za-z0-9_.-]+/(" + _REPOS + r")(?=[/\s)）\]>\"'`，,。]|$)"), r"本仓库（\1）"),
    (re.compile(r"\b[A-Za-z0-9_.-]+-lab/(" + _REPOS + r")\b"), r"本仓库（\1）"),
    # 邮箱
    # 个人邮箱（论文作者、机构的公开联系邮箱不算）
    (re.compile(r"[A-Za-z0-9._%+-]+@(?:gmail|googlemail|outlook|hotmail|live|icloud|me|qq|163|126|yeah|foxmail|proton|protonmail)\.(?:com|me|net|cn)\b"), "<邮箱>"),
    # CPU 型号（机器配置）
    (re.compile(r"(?:Intel\(R\)\s*)?Xeon\(R\)[^；;,，|\n)）]*"), "云端机器"),
    (re.compile(r"AMD EPYC[^；;,，|\n)）]*"), "云端机器"),
    (re.compile(r"Intel\(R\) (?:Core|Celeron|Pentium)[^；;,，|\n)）]*"), "云端机器"),
    # 绝对路径
    (re.compile(r"/home/[A-Za-z0-9_.-]+/offline-translator/?"), ""),
    (re.compile(r"/home/[A-Za-z0-9_.-]+(?:/[^\s'\"`)）,，;；:|<>\]]*)?"), "<本机目录>"),
    (re.compile(r"/mnt/project-files/[^\s'\"`)）,，;；|<>\]]*"), "<私有共享目录>"),
    (re.compile(r"(?<![A-Za-z0-9_./-])/tmp/[^\s'\"`)）,，;；|<>\]]*"), "<本机临时目录>"),
    (re.compile(r"[A-Za-z]:\\\\?(?:Users|用户)\\\\?[^\s'\"`)）,，;；|<>\]]*"), "<本机目录>"),
    (re.compile(r"(?<![A-Za-z0-9_.-])/Users/[A-Za-z0-9_.-]+[^\s'\"`)）,，;；|<>\]]*"), "<本机目录>"),
    # 用户手机型号、所在城市
    (re.compile(r"(?:Xiaomi\s*)?24122RKC7C"), "用户手机"),
    (re.compile(r"Australia/Brisbane|Brisbane"), "用户当地"),
    (re.compile(r"布里斯班"), "用户当地"),
]


def scrub(text):
    for rx, rep in RULES:
        text = rx.sub(rep, text)
    return text


def files():
    for scope, exts in SCOPES:
        base = ROOT / scope
        if not base.exists():
            continue
        for p in base.rglob("*"):
            if not p.is_file() or ".git" in p.parts:
                continue
            name = p.name
            if p.suffix == ".py":
                continue
            core = name.split("@")[0]   # 被覆盖的旧版本：report.md@20261220T0900
            if core.endswith(".gz"):
                if exts is not None and ".gz" not in exts:
                    continue
            elif exts is None:
                if not core.endswith(TEXT_EXT):
                    continue
            elif not core.endswith(exts):
                continue
            yield p


def read(p):
    if p.name.split("@")[0].endswith(".gz"):
        with gzip.open(p, "rb") as f:
            return f.read().decode("utf-8", errors="surrogateescape")
    return p.read_bytes().decode("utf-8", errors="surrogateescape")


def write(p, text):
    data = text.encode("utf-8", errors="surrogateescape")
    if p.name.split("@")[0].endswith(".gz"):
        with gzip.open(p, "wb", compresslevel=9) as f:
            f.write(data)
    else:
        p.write_bytes(data)


def problems():
    out = []
    for p in files():
        try:
            t = read(p)
        except (OSError, EOFError):
            continue
        for rx, _ in RULES:
            m = rx.search(t)
            if m:
                out.append(f"{p.relative_to(ROOT)}：含隐私信息（{m.group(0)[:40]}…），先跑 python3 tests/acceptance/redact.py --fix")
                break
    return out


def main(argv):
    if "--fix" in argv:
        n = 0
        for p in files():
            try:
                t = read(p)
            except (OSError, EOFError):
                continue
            s = scrub(t)
            if s != t:
                write(p, s)
                n += 1
        print(f"改了 {n} 个文件")
        return 0
    probs = problems()
    for x in probs:
        print(x)
    print("隐私检查：" + ("通过" if not probs else f"{len(probs)} 个文件有问题"))
    return 1 if probs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
