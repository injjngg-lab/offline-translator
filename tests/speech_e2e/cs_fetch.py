"""下载 CS-Dialogue 短段测试集（只下测试集用到的音频包），给 cs_lid.py 用。
用法：python3 cs_fetch.py <输出目录> [最多下几个包]
"""
import os
import re
import sys
import tarfile
from pathlib import Path

from huggingface_hub import hf_hub_download, list_repo_files

REPO = "BAAI/CS-Dialogue"
out = Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
max_tars = int(sys.argv[2]) if len(sys.argv) > 2 else 12
tok = os.environ.get("HF_TOKEN") or None
files = list_repo_files(REPO, repo_type="dataset", token=tok)
print(f"仓库共 {len(files)} 个文件：", [f for f in files if "/index/" not in f], flush=True)
idx = out / "index"; idx.mkdir(exist_ok=True)
for name in ("text", "wav.scp"):
    src = next(f for f in files if f.endswith(f"index/short_wav/test/{name}"))
    p = hf_hub_download(REPO, src, repo_type="dataset", token=tok)
    (idx / name).write_bytes(Path(p).read_bytes())
scp = (idx / "wav.scp").read_text(encoding="utf-8").splitlines()
print("wav.scp 前 3 行：", scp[:3], f"共 {len(scp)} 行", flush=True)
tars = sorted(f for f in files if "short" in f.lower() and re.search(r"\.(tar\.gz|tgz|tar)$", f))
print(f"短段音频包 {len(tars)} 个，前几个：", tars[:8], flush=True)
parts = {c for l in scp for c in Path(l.split(maxsplit=1)[-1]).parts}
want = [t for t in tars if Path(t).name.split(".")[0] in parts] or [t for t in tars if "test" in t]
print(f"按名字匹配到测试集用的包 {len(want)} 个", flush=True)
if not want:
    want = tars
wavs = out / "wavs"; wavs.mkdir(exist_ok=True)
for t in want[:max_tars]:
    p = hf_hub_download(REPO, t, repo_type="dataset", token=tok)
    with tarfile.open(p) as tf:
        tf.extractall(wavs, filter="data")
    os.remove(os.path.realpath(p))
    print("  解开", t, sum(1 for _ in wavs.rglob("*.wav")), "个 wav", flush=True)
