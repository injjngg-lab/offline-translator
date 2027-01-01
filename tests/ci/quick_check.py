#!/usr/bin/env python3
"""快测里最便宜的一层（几秒，不下模型）：开慢测试、开谷歌云机器之前先跑，过不了就不往下走。

用户 12-25：“每次改动测试万一有问题太浪费时间了，之后都先快速测试一下没问题再测试”。
查：Python 语法、shell 语法、工作流和 JSON 能解析、测试参数文件没写错键/语言/条件/模型名
（写错键时工作流会悄悄用默认值，跑几小时才发现）、整链路翻译拆作业和不拆挑到的句子一样。

用法：python3 tests/ci/quick_check.py [--script tests/gcp/xxx.sh]
"""
import argparse
import json
import os
import re
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
os.chdir(ROOT)
LANGS = {"zh", "en", "ja", "ko", "vi", "th", "lo", "hi", "ms", "ar", "ru", "es", "pt", "fr", "de", "id", "tl"}
CONDS = {"clean", "phone", "noisy", "close", "muffled", "room", "whisper", "near", "far", "phone_noecho", "scene_near", "scene_far"}
TIERS = {"standard", "high"}
BENCH_KEYS = {"langs", "asr_tiers", "label", "shards", "limit_real", "comet", "asr_run", "asr_override", "ft_tag", "quiet", "ensemble", "zh_num",
              "quiet_sweep", "synth_pkg", "conds", "mt_groups", "mt_rates", "mt_tiers", "molo", "smoke_only"}
MTBIG_KEYS = {"models", "subset", "shards", "shards7", "shards_vnx", "dirs", "pick", "comet", "tag", "smoke_only"}
MTBIG_MODELS = {"hy18", "hy7bh", "milmmt", "vnxft", "vnxbase", "vnxlex"}


def files(*pats):
    out = subprocess.run(["git", "ls-files", "-z", "--", *pats], capture_output=True, text=True).stdout
    # 谷歌云机器上没有 .git，退回直接找文件
    got = [f for f in out.split("\0") if f] or [str(p.relative_to(ROOT)) for q in pats for p in ROOT.rglob(q.lstrip(":(glob)*/"))]
    return [f for f in got if not f.startswith("test-records/") and Path(f).is_file()]


def read_cfg(path):
    kv = {}
    for n, l in enumerate(Path(path).read_text(encoding="utf-8").splitlines(), 1):
        if not l.strip() or l.startswith("#"):
            continue
        if "=" not in l:
            yield n, None, l
            continue
        k, v = l.split("=", 1)
        yield n, k, v


def check_python():
    bad = []
    for f in files("*.py"):
        try:
            compile(Path(f).read_text(encoding="utf-8"), f, "exec")
        except (SyntaxError, ValueError) as e:
            bad.append(f"{f}:{getattr(e, 'lineno', '?')} Python 语法错：{e}")
    return bad


def check_shell():
    def one(f):
        p = subprocess.run(["bash", "-n", f], capture_output=True, text=True)
        return [] if p.returncode == 0 else [f"{f} shell 语法错：{p.stderr.strip()[:300]}"]
    with ThreadPoolExecutor(8) as ex:
        return [m for r in ex.map(one, files("*.sh")) for m in r]


def check_json():
    bad = []
    for f in files("*.json"):
        try:
            json.loads(Path(f).read_text(encoding="utf-8"))
        except ValueError as e:
            bad.append(f"{f} JSON 读不了：{e}")
    return bad


def check_workflows():
    try:
        import yaml
    except ImportError:
        print("（没装 pyyaml，跳过工作流检查）")
        return []
    bad = []
    for f in sorted(Path(".github/workflows").glob("*.yml")):
        try:
            jobs = yaml.safe_load(f.read_text(encoding="utf-8"))["jobs"]
        except Exception as e:  # noqa: BLE001
            bad.append(f"{f} 工作流读不了：{e}")
            continue
        for name, j in jobs.items():
            needs = j.get("needs") or []
            for n in [needs] if isinstance(needs, str) else needs:
                if n not in jobs:
                    bad.append(f"{f} 的 {name} 依赖不存在的 {n}")
            u = str(j.get("uses", ""))
            if u.startswith("./") and not Path(u).is_file():
                bad.append(f"{f} 的 {name} 引用的 {u} 不存在")
    return bad


def check_bench_cfg(path):
    if not Path(path).is_file():
        return []
    bad = []

    def subset(n, k, vals, allowed):
        for v in vals:
            if v and v not in allowed:
                bad.append(f"{path}:{n} {k} 里的“{v}”不认识，可用：{' '.join(sorted(allowed))}")
    for n, k, v in read_cfg(path):
        if k not in BENCH_KEYS:
            bad.append(f"{path}:{n} 不认识的参数“{k or v}”，可用：{' '.join(sorted(BENCH_KEYS))}")
        elif k == "langs":
            subset(n, k, v.split(), LANGS)
        elif k in ("conds", "mt_groups"):
            subset(n, k, re.split(r"[ ,]+", v), CONDS)
        elif k == "mt_tiers":
            subset(n, k, v.split(","), TIERS)
        elif k in ("shards", "limit_real") and v and not re.fullmatch(r"-?\d+", v):
            bad.append(f"{path}:{n} {k} 要写数字，现在是“{v}”")
    return bad


def check_mtbig_cfg(path="tests/mt_big/run.txt"):
    if not Path(path).is_file():
        return []
    bad = []
    for n, k, v in read_cfg(path):
        if k not in MTBIG_KEYS and not (k or "").startswith("pick_"):
            bad.append(f"{path}:{n} 不认识的参数“{k or v}”")
        elif k == "models":
            bad += [f"{path}:{n} 不认识的模型“{m}”" for m in v.split() if m not in MTBIG_MODELS]
    return bad


def run_test(path, what):
    try:
        import numpy  # noqa: F401
    except ImportError:
        print(f"（没装 numpy，跳过{what}检查）")
        return []
    p = subprocess.run([sys.executable, path], capture_output=True, text=True)
    return [] if p.returncode == 0 else [f"{what}检查没过：{(p.stdout + p.stderr).strip()[-1500:]}"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--script", help="这次要在谷歌云机器上跑的脚本，必须存在")
    a = ap.parse_args()
    checks = {
        "Python 语法": check_python, "shell 语法": check_shell, "JSON": check_json, "工作流": check_workflows,
        "整链路参数": lambda: check_bench_cfg("tests/speech_e2e/run-bench.txt") + check_bench_cfg("tests/gcp/run-e2e.txt"),
        "翻译评测参数": check_mtbig_cfg, "翻译拆作业": lambda: run_test("tests/speech_e2e/test_mt_split.py", "翻译拆作业"),
        "快测把关": lambda: run_test("tests/gcp/test_smoke.py", "快测把关"),
        "花费开关": lambda: run_test("tests/gcp/test_spend_gate.py", "花费开关") + run_test("tools/gcp/killswitch/test_main.py", "断路器"),
    }
    bad = []
    if a.script and not Path(a.script).is_file():
        bad.append(f"要跑的脚本 {a.script} 不存在")
    for name, f in checks.items():
        r = f()
        print(f"{'✗' if r else '✓'} {name}")
        bad += r
    for b in bad:
        print(f"::error::{b}" if os.environ.get("GITHUB_ACTIONS") else f"  {b}")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
