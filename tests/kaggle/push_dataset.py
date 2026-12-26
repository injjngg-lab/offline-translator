"""把一个目录传成 Kaggle 私有数据集（没有就建，有就出新版本）。令牌处理同 run_kernel.py。

用法：python3 tests/kaggle/push_dataset.py --dir w5data_pkg --slug ot-aishell6-w5 --title "AISHELL6 whisper W5"
D-012L W5 起用：HF 申请制数据在 GitHub Actions 上下好、整理后传到 Kaggle，训练笔记本挂载（不把 HF 令牌放进笔记本）。
"""
import argparse
import json
import os
import pathlib
import subprocess
import sys

ap = argparse.ArgumentParser()
ap.add_argument("--dir", required=True)
ap.add_argument("--slug", required=True)
ap.add_argument("--title", required=True)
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
if not user:
    from kaggle.api.kaggle_api_extended import KaggleApi
    api = KaggleApi()
    api.authenticate()
    user = api.get_config_value("username") or getattr(api, "config_values", {}).get("username", "")
if not user:
    sys.exit("取不到 Kaggle 用户名（设 KAGGLE_USERNAME 变量）")
print(f"::add-mask::{user}", flush=True)   # 隐私：账号名不进公开日志，之后输出里显示 ***


def run(*a):
    r = subprocess.run(a, capture_output=True, text=True)
    print("$", " ".join(a), "->", r.returncode)
    print((r.stdout + r.stderr)[-3000:])
    return r


d = pathlib.Path(o.dir)
(d / "dataset-metadata.json").write_text(json.dumps({"title": o.title, "id": f"{user}/{o.slug}",
                                                     "licenses": [{"name": "other"}]}))
st = run("kaggle", "datasets", "status", f"{user}/{o.slug}")
exists = st.returncode == 0 and "not found" not in (st.stdout + st.stderr).lower() and "404" not in (st.stdout + st.stderr)
if exists:
    r = run("kaggle", "datasets", "version", "-p", str(d), "-m", "update", "-r", "skip")
else:
    r = run("kaggle", "datasets", "create", "-p", str(d), "-r", "skip")   # 默认私有
low = (r.stdout + r.stderr).lower()
if r.returncode != 0 or "error" in low:
    sys.exit("传数据集失败")
print("已传", o.slug)
