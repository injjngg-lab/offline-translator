#!/usr/bin/env python3
"""给 run.sh 准备句子：tests/speech_e2e/scripts/<语言>.jsonl 的台词 + 字幕流（可选，--stream-dir 下 stream-<语言>.json）前 2 万句不重复的。"""
import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
ap = argparse.ArgumentParser()
ap.add_argument("out")
ap.add_argument("--stream-dir")
a = ap.parse_args()
out = Path(a.out)
out.mkdir(parents=True, exist_ok=True)
for lang in ["en", "zh", "vi", "th", "lo", "ja", "ko", "hi"]:
    xs = []
    p = ROOT / "tests" / "speech_e2e" / "scripts" / f"{lang}.jsonl"
    if p.exists():
        xs += [json.loads(l)["text"] for l in p.open(encoding="utf-8") if l.strip()]
    if a.stream_dir and (Path(a.stream_dir) / f"stream-{lang}.json").exists():
        d = json.loads((Path(a.stream_dir) / f"stream-{lang}.json").read_text(encoding="utf-8"))
        d = d["text"] if isinstance(d, dict) else d  # finetune.py 存的 {"text": [...], "seedz": [...]}
        xs += list(dict.fromkeys(x for x in d if isinstance(x, str)))[:20000]
    xs = list(dict.fromkeys(x.replace("\n", " ").strip() for x in xs if x and x.strip()))
    if xs:
        (out / f"{lang}.txt").write_text("\n".join(xs) + "\n", encoding="utf-8")
        print(lang, len(xs))
