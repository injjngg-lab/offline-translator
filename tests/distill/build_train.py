"""把老师译文拼成训练样本（对话格式：user=App 提示词，assistant=目标译文）。
  python3 tests/distill/build_train.py --in teach/*.jsonl --bt 100 --bt-lo 350 --out train.jsonl
三种样本：中→X（中文字幕 → 老师 X）、X→中（X 字幕 → 老师中文）、回译 X→中（老师 X 当源句 → 原中文字幕，不带上文）。
过滤：空译文、译文还是原文、长度比离谱（>4 倍或 <1/4，按字符；中日泰老挝按字、其余按字符/3 粗算）、含 <think> 残留。
"""
import argparse
import glob
import json
import random
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / "tests" / "mt_fleurs"), str(ROOT / "tests" / "adult_dialogue")]
WIDE = {"zh", "ja", "th", "lo", "ko"}


def units(s, lang):
    s = s.replace(" ", "")
    return len(s) if lang in WIDE else len(s) / 3


def good(src, s, tgt, t):
    if not tgt or tgt.strip() == src.strip() or "<think" in tgt or "\n\n" in tgt:
        return False
    r = units(tgt, t) / max(1, units(src, s))
    return 0.25 <= r <= 4


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--in", dest="inp", nargs="+", required=True)
    ap.add_argument("--bt", type=int, default=100, help="每种语言回译样本数（老挝以外）")
    ap.add_argument("--bt-lo", type=int, default=350)
    ap.add_argument("--out", required=True)
    ap.add_argument("--seed", type=int, default=16)
    a = ap.parse_args()
    from mt_fleurs import make_prompt
    rng = random.Random(a.seed)
    files = [f for p in a.inp for f in glob.glob(p)]
    ex, stat = [], {}
    for f in files:
        rows = [json.loads(l) for l in open(f, encoding="utf-8")]
        bt = []
        for r in rows:
            s, t = r["s"], r["t"]
            if not good(r["src"], s, r["hyp"], t):
                stat[r["dir"] + " 丢弃"] = stat.get(r["dir"] + " 丢弃", 0) + 1
                continue
            ex.append(dict(id=r["id"], dir=r["dir"], user=r["prompt"], target=r["hyp"]))
            stat[r["dir"]] = stat.get(r["dir"], 0) + 1
            if s == "zh":
                bt.append(dict(id=r["id"] + "-bt", dir=f"{t}2zh(回译)", user=make_prompt("base", r["hyp"], t, "zh", []),
                               target=r["src"]))
        if bt:
            rng.shuffle(bt)
            k = a.bt_lo if rows[0]["t"] == "lo" else a.bt
            ex += bt[:k]
            stat[bt[0]["dir"]] = min(k, len(bt))
    rng.shuffle(ex)
    with open(a.out, "w", encoding="utf-8") as fo:
        for e in ex:
            fo.write(json.dumps(e, ensure_ascii=False) + "\n")
    for k in sorted(stat):
        print(f"  {k}: {stat[k]}")
    print(f"共 {len(ex)} 条 → {a.out}")


if __name__ == "__main__":
    main()
