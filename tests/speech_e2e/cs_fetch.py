"""下载 CS-Dialogue 短段测试集（只下测试集用到的音频包），给 cs_lid.py 用。
用法：python3 cs_fetch.py <输出目录> [最多下几个包]
"""
import io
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
# 短段音频是整个 short_wav 目录打成一个 tar.gz 再切成 19 片（short_wav.tar.gz00…18，共约 12 GB）：
# 一片一片下、按顺序接起来流式解包，只留测试集用到的 wav，下完一片删一片（磁盘放不下全部）
parts = sorted(f for f in files if re.search(r"short_wav\.tar\.gz\d+$", f))
need = {Path(l.split(maxsplit=1)[-1].strip()).name for l in scp}   # 按文件名比（文件名就是句子编号，不重复）
print(f"短段音频分片 {len(parts)} 个，测试集要 {len(need)} 个 wav", flush=True)


class Chain(io.RawIOBase):
    def __init__(self, names):
        self.names, self.f, self.cur = list(names), None, None

    def readable(self):
        return True

    def readinto(self, b):
        while True:
            if self.f is None:
                if not self.names:
                    return 0
                n = self.names.pop(0)
                self.cur = hf_hub_download(REPO, n, repo_type="dataset", token=tok)
                self.f = open(self.cur, "rb")
                print("  下好", n, flush=True)
            k = self.f.readinto(b)
            if k:
                return k
            self.f.close(); os.remove(os.path.realpath(self.cur)); self.f = None


wavs = out / "wavs"; wavs.mkdir(exist_ok=True)
got = 0
with tarfile.open(fileobj=io.BufferedReader(Chain(parts[:max_tars]), 1 << 20), mode="r|gz") as tf:
    for m in tf:
        if m.isfile() and Path(m.name).name in need:
            tf.extract(m, wavs, filter="data"); got += 1
            if got % 1000 == 0:
                print("  测试集 wav", got, flush=True)
            if got >= len(need):
                break
print("共解出测试集 wav", got, flush=True)
