"""从整链路真人录音包（release speech-e2e 的 real-<语言>.tar.gz 解开的目录）里固定挑几句给 LangChainDeviceTest 用。
用法：lang_chain_clips.py <解开的 real 目录> <语言代码> <输出目录> [句数=6]
每个语料按清单顺序取 3～9 秒、参考不少于 4 个词的头几句，各语料轮着取；写 <代码>-<序号>.wav（16 kHz 单声道）和 <代码>.tsv。"""
import json
import subprocess
import sys
from pathlib import Path

src, lang, out = Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3])
n = int(sys.argv[4]) if len(sys.argv) > 4 else 6
root = src / lang if (src / lang / "manifest.jsonl").exists() else src
by = {}
for line in open(root / "manifest.jsonl", encoding="utf-8"):
    r = json.loads(line)
    if 3 <= r.get("dur", 0) <= 9 and len(r["text"].split()) >= 4 and (root / r["wav"]).exists():
        by.setdefault(r.get("corpus", ""), []).append(r)
# 这种语言只想用其中几份语料时（比如阿拉伯语只用标准语朗读的，方言电视剧对白不拿来卡“词对上六成”），
# 在 tests/lang/<代码>/chain-corpora.txt 里一行写一个语料名
only = Path(__file__).resolve().parents[1] / "lang" / lang / "chain-corpora.txt"
if only.exists():
    keep = {ln.strip() for ln in only.read_text(encoding="utf-8").splitlines() if ln.strip() and not ln.startswith("#")}
    by = {c: v for c, v in by.items() if c in keep}
picked, k = [], 0
while len(picked) < n and any(by.values()):
    for c in sorted(by):
        if by[c] and len(picked) < n:
            picked.append(by[c].pop(0))
out.mkdir(parents=True, exist_ok=True)
with open(out / f"{lang}.tsv", "w", encoding="utf-8") as f:
    for i, r in enumerate(picked):
        name = f"{lang}-{i}.wav"
        subprocess.run(["sox", str(root / r["wav"]), "-r", "16000", "-c", "1", "-b", "16", str(out / name)], check=True)
        f.write(f"{name}\t{r['text']}\n")
        print(r["id"], r.get("corpus"), r["dur"], r["text"])
