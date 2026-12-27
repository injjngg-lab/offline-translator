"""GitHub Actions 里检查 Kaggle 令牌能不能用，并推一个 GPU 小笔记本确认显卡可用。
令牌来源二选一：KAGGLE_API_TOKEN（新版 KGAT_ 令牌）或 KAGGLE_JSON（旧版 kaggle.json 全文）。"""
import json, os, pathlib, subprocess, sys, time

home = pathlib.Path.home() / ".kaggle"; home.mkdir(exist_ok=True)
tok = os.environ.get("KAGGLE_API_TOKEN", "").strip()
js = os.environ.get("KAGGLE_JSON", "").strip()
print("有 KAGGLE_API_TOKEN:", bool(tok))
print("有 KAGGLE_JSON:", bool(js))
user = os.environ.get("KAGGLE_USERNAME", "").strip()
if js:
    d = json.loads(js); user = user or d.get("username", "")
    (home / "kaggle.json").write_text(json.dumps(d)); os.chmod(home / "kaggle.json", 0o600)
    os.environ.pop("KAGGLE_API_TOKEN", None) if not tok else None
if tok:
    (home / "access_token").write_text(tok); os.chmod(home / "access_token", 0o600)
if user:
    print(f"::add-mask::{user}", flush=True)   # 隐私：账号名不进公开日志

def run(*a):
    r = subprocess.run(a, capture_output=True, text=True)
    print("$", " ".join(a), "->", r.returncode); print((r.stdout + r.stderr)[-3000:]); return r

run("kaggle", "--version")
r = run("kaggle", "kernels", "list", "--mine", "--page-size", "5")
if r.returncode != 0:
    sys.exit("登录 Kaggle 失败")
if not user:
    try:
        from kaggle.api.kaggle_api_extended import KaggleApi
        api = KaggleApi(); api.authenticate()
        for k in ("username",):
            user = api.get_config_value(k) or user
        if not user and hasattr(api, "config_values"):
            user = api.config_values.get("username", "")
    except Exception as e:
        print("取用户名出错", e)
if user:
    print(f"::add-mask::{user}", flush=True)
print("用户名:", "取到了（已打码）" if user else "(取不到)")
if not user:
    sys.exit("登录成功，但取不到用户名，推不了笔记本（请设 KAGGLE_USERNAME 变量）")

kd = pathlib.Path("kaggle_kernel"); kd.mkdir(exist_ok=True)
(kd / "gpu_hello.py").write_text(pathlib.Path("tests/kaggle/gpu_hello.py").read_text())
slug = "ot-gpu-check"
(kd / "kernel-metadata.json").write_text(json.dumps({
    "id": f"{user}/{slug}", "title": slug, "code_file": "gpu_hello.py", "language": "python",
    "kernel_type": "script", "is_private": True, "enable_gpu": True, "enable_internet": True,
    "dataset_sources": [], "competition_sources": [], "kernel_sources": []}))
r = run("kaggle", "kernels", "push", "-p", str(kd))
out = (r.stdout + r.stderr).lower()
if r.returncode != 0 or "error" in out:  # 新版命令行推失败时退出码也是 0
    if "too new" in out:
        sys.exit("登录成功，但 Kaggle 说账号太新、暂时不让跑笔记本：过一段时间再试")
    sys.exit("推笔记本失败")
for i in range(60):
    time.sleep(20)
    s = run("kaggle", "kernels", "status", f"{user}/{slug}").stdout.lower()
    if "complete" in s or "error" in s or "cancel" in s:
        break
run("kaggle", "kernels", "output", f"{user}/{slug}", "-p", "kout")
for f in pathlib.Path("kout").glob("*"):
    print("==", f); print(f.read_text(errors="replace")[-4000:])
log = "".join(f.read_text(errors="replace") for f in pathlib.Path("kout").glob("*"))
if "cuda True" not in log:
    sys.exit("笔记本跑了，但没拿到显卡（可能没做手机验证，或每周额度用完）")
print("Kaggle GPU 可用")
