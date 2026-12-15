"""把补充的日常口语对话录音（conv-{lang}.tar.gz，fetch_real.py --set conv 产出）并进真人录音目录。

用法：python3 tests/speech_e2e/merge_conv.py <real 根目录> <conv 根目录> <lang>
  conv/{lang}/wav/<语料>/... 移到 real/{lang}/wav/<语料>/，manifest 追加（同 id 不重复加）。
real-{lang}.tar.gz 本身不动，所以别的线程的整链路基线不受影响；本线程的识别/噪声测试会多出这些口语语料。
"""
import json
import os
import shutil
import sys

real, conv, lang = sys.argv[1:4]
src, dst = os.path.join(conv, lang), os.path.join(real, lang)
if not os.path.exists(os.path.join(src, "manifest.jsonl")):
    sys.exit(f"没有 {src}/manifest.jsonl，跳过")
os.makedirs(os.path.join(dst, "wav"), exist_ok=True)
for d in os.listdir(os.path.join(src, "wav")):
    t = os.path.join(dst, "wav", d)
    if os.path.exists(t):
        shutil.rmtree(t)
    shutil.move(os.path.join(src, "wav", d), t)
mf = os.path.join(dst, "manifest.jsonl")
have = set()
if os.path.exists(mf):
    have = {json.loads(l)["id"] for l in open(mf, encoding="utf-8") if l.strip()}
n = 0
with open(mf, "a", encoding="utf-8") as fo:
    for l in open(os.path.join(src, "manifest.jsonl"), encoding="utf-8"):
        if l.strip() and json.loads(l)["id"] not in have:
            fo.write(l if l.endswith("\n") else l + "\n")
            n += 1
print(f"{lang}：并入口语对话录音 {n} 句")
