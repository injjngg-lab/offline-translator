#!/usr/bin/env python3
"""生成中文同音纠错用的 assets（来自评估线程 zh_fix/）：
- jieba_words.gz.dat（gzip；不用 .gz 扩展名，因为打包工具会把 assets 里的 .gz 自动解压并改名）：jieba 原词典（MIT），每行 "词\t频次"，按 Java 字符串顺序（UTF-16）排好，同词保留最后一次；
  第一行 "#total\t总频次"（= 原词典所有行频次之和，与 jieba 的 total 一致）。App 用二分查找，不建哈希表，省内存。
- char_pinyin.tsv：原样复制（字→默认读音，ing→in、eng→en 已合并）。
用法：build_zh_fix_assets.py <zh_fix 目录> <assets/zh_fix 输出目录>
"""
import gzip, shutil, sys
from pathlib import Path

src, out = Path(sys.argv[1]), Path(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)
freq, total = {}, 0
with gzip.open(src / "jieba_dict.txt.gz", "rt", encoding="utf-8") as f:
    for line in f:
        parts = line.rstrip("\n").split(" ")
        if len(parts) < 2:
            continue
        w, n = parts[0], int(parts[1])
        freq[w] = n
        total += n
key = lambda w: w.encode("utf-16-be")
with gzip.open(out / "jieba_words.gz.dat", "wt", encoding="utf-8", compresslevel=9) as g:
    g.write(f"#total\t{total}\n")
    for w in sorted(freq, key=key):
        g.write(f"{w}\t{freq[w]}\n")
shutil.copy(src / "char_pinyin.tsv", out / "char_pinyin.tsv")
print(len(freq), total)
