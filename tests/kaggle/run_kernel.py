"""把一个 Python 脚本推成 Kaggle 私有脚本笔记本（开 GPU、开网），等它跑完，把输出下载到 kout/。

用法（GitHub Actions 里，令牌见 check.py）：
  python3 tests/kaggle/run_kernel.py --script tests/kaggle/ft_nemo_en.py --slug ot-ft-en --args '{"smoke":true}' --wait-min 340
  python3 tests/kaggle/run_kernel.py --slug ot-ft-en --fetch-only      # 上次工作流等超时了，笔记本在 Kaggle 上跑完后再来取

参数通过在脚本最前面插一行 FT_ARGS = {...} 传进去（Kaggle 只上传 code_file 一个文件）。
坑（12-20 自检时踩过）：kaggle 命令行 2.2.5 缺 six；kernels push 失败时退出码也是 0，要看输出。
"""
import argparse
import json
import os
import pathlib
import subprocess
import sys
import time

ap = argparse.ArgumentParser()
ap.add_argument("--script")
ap.add_argument("--slug", required=True)
ap.add_argument("--args", default="{}")
ap.add_argument("--wait-min", type=float, default=340)
ap.add_argument("--fetch-only", action="store_true")
ap.add_argument("--out", default="kout")
ap.add_argument("--datasets", default="", help="逗号分隔的 Kaggle 数据集（owner/slug 或只写 slug=自己的），挂到 /kaggle/input/<slug>（六语线 W5 加）")
o = ap.parse_args()

home = pathlib.Path.home() / ".kaggle"
home.mkdir(exist_ok=True)
tok = os.environ.get("KAGGLE_API_TOKEN", "").strip()
js = os.environ.get("KAGGLE_JSON", "").strip()
user = os.environ.get("KAGGLE_USERNAME", "").strip()
if js:
    d = json.loads(js)
    user = user or d.get("username", "")
    (home / "kaggle.json").write_text(json.dumps(d))
    os.chmod(home / "kaggle.json", 0o600)
if tok:
    (home / "access_token").write_text(tok)
    os.chmod(home / "access_token", 0o600)


def mask_user(u):
    """隐私（项目指令第 16 条）：Kaggle 账号名不进公开日志。GitHub 日志里登记成要打码的值，之后所有输出（含 kaggle 命令自己的）都显示 ***"""
    if u:
        print(f"::add-mask::{u}", flush=True)


mask_user(user)


def run(*a, quiet=False):
    r = subprocess.run(a, capture_output=True, text=True)
    if not quiet:
        print("$", " ".join(a).replace(user + "/", "") if user else " ".join(a), "->", r.returncode)
        print((r.stdout + r.stderr)[-3000:].replace(user + "/", "") if user else (r.stdout + r.stderr)[-3000:])
    return r


if not user:
    try:
        from kaggle.api.kaggle_api_extended import KaggleApi
        api = KaggleApi()
        api.authenticate()
        user = api.get_config_value("username") or getattr(api, "config_values", {}).get("username", "")
    except Exception as e:
        print("取用户名出错", e)
if not user:
    sys.exit("取不到 Kaggle 用户名（设 KAGGLE_USERNAME 变量）")
mask_user(user)
kid = f"{user}/{o.slug}"

if not o.fetch_only:
    args = json.loads(o.args)
    kd = pathlib.Path("kaggle_kernel")
    kd.mkdir(exist_ok=True)
    code = pathlib.Path(o.script).read_text()
    head = f"FT_ARGS = {json.dumps(args, ensure_ascii=False)!r}\nimport json as _j; FT_ARGS = _j.loads(FT_ARGS)\n"
    (kd / "main.py").write_text(head + code)
    (kd / "kernel-metadata.json").write_text(json.dumps({
        "id": kid, "title": o.slug, "code_file": "main.py", "language": "python", "kernel_type": "script",
        "is_private": True, "enable_gpu": True, "enable_internet": True,
        "dataset_sources": [x if "/" in x else f"{user}/{x}" for x in o.datasets.split(",") if x.strip()], "competition_sources": [], "kernel_sources": []}))
    # Kaggle 同时最多 2 个显卡会话（各线共用）：满了就每 10 分钟再试，最多等约 3 小时，不算失败
    for tries in range(19):
        r = run("kaggle", "kernels", "push", "-p", str(kd))
        out = (r.stdout + r.stderr).lower()
        if "session count" in out and "reached" in out:
            print(f"Kaggle 显卡会话已满（别的线在用），10 分钟后再试（第 {tries + 1} 次）", flush=True)
            time.sleep(600)
            continue
        break
    if r.returncode != 0 or "error" in out:
        sys.exit("推笔记本失败")
    print("已推送", o.slug, "参数", args, flush=True)

t0 = time.time()
state = ""
while True:
    s = run("kaggle", "kernels", "status", kid, quiet=True)
    st = (s.stdout + s.stderr).strip()
    low = st.lower()
    if st != state:
        print(f"[{(time.time() - t0) / 60:6.1f} 分] {st.replace(user + '/', '')}", flush=True)
        state = st
    if any(k in low for k in ("complete", "error", "cancel")):
        break
    if (time.time() - t0) / 60 > o.wait_min:
        print("::warning::等超时了，笔记本仍在 Kaggle 上跑；跑完后用 mode=fetch 再取输出")
        sys.exit(0)
    time.sleep(60)

pathlib.Path(o.out).mkdir(exist_ok=True)
run("kaggle", "kernels", "output", kid, "-p", o.out)
for f in sorted(pathlib.Path(o.out).rglob("*")):
    if f.is_file():
        print("==", f, f.stat().st_size)
        if f.suffix in (".log", ".txt", ".json") and f.stat().st_size < 2_000_000:
            print(f.read_text(errors="replace")[-6000:])
if "error" in state.lower() or "cancel" in state.lower():
    sys.exit("笔记本出错/被取消，日志见上")
