#!/usr/bin/env python3
"""给“搬迁前后行为不变”快照测试（app LangSnapshotTest）备每种语言的样例句。

每种语言固定抽 N 句（固定随机种子，可重复）：仓库里已有测试集的这种语言的句子（作原文的、作译文参考的都收），
再加每种语言都一样的边角句（数字、钟点、钱、夹英文、空白、标点）。写到 app/src/test/resources/lang_samples/<代码>.txt。
新加一种语言：跑一次这个脚本（有这种语言的测试集就自动收进来），再按 docs/lang/ADD-A-LANGUAGE.md 第 6 步重录快照。
"""
import json, random, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "app/src/test/resources/lang_samples"
N = 300
LANGS = sys.argv[1:] or ["zh", "en", "ja", "vi", "th", "ko", "lo", "hi", "ms", "ar", "ru"]
EDGE = ["", "  ", "3", "12:30", "2026-12-29", "100%", "¥350", "$25.99", "CA123", "iPhone 15 Pro", "Wi-Fi", "OK", "...", "？", "!",
        "1.5", "10,000", "3/4", "No. 7", "A4"]
TEXT_KEYS = ("src", "text", "ref", "sentence", "tgt")


def harvest():
    got = {l: set() for l in LANGS}
    for f in sorted((ROOT / "tests").rglob("*.jsonl")):
        if f.stat().st_size > 30_000_000:
            continue
        try:
            lines = f.read_text(encoding="utf-8").splitlines()
        except Exception:
            continue
        for ln in lines:
            try:
                d = json.loads(ln)
            except Exception:
                continue
            if not isinstance(d, dict):
                continue
            src_l = d.get("src_lang") or d.get("lang") or d.get("language")
            tgt_l = d.get("tgt_lang")
            if isinstance(src_l, str) and src_l in got and isinstance(d.get("src", d.get("text")), str):
                got[src_l].add(d.get("src", d.get("text")).strip())
            if isinstance(tgt_l, str) and tgt_l in got:
                ref = d.get("ref")
                for r in (ref if isinstance(ref, list) else [ref]):
                    if isinstance(r, str):
                        got[tgt_l].add(r.strip())
    # 常用句（每种语言都有译文，马来语、阿拉伯语测试集少时靠它补）
    ph = json.loads((ROOT / "app/src/main/assets/phrases/phrases.json").read_text(encoding="utf-8"))
    for c in ph.get("categories", []):
        for it in c.get("items", []):
            for l in LANGS:
                if isinstance(it.get(l), str):
                    got[l].add(it[l].strip())
    return got


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    got = harvest()
    for l in LANGS:
        pool = sorted(s for s in got[l] if 0 < len(s) <= 200 and "\n" not in s)
        random.Random(20261229).shuffle(pool)
        lines = pool[:N] + EDGE
        (OUT / f"{l}.txt").write_text("\n".join(x.replace("\t", " ") for x in lines) + "\n", encoding="utf-8")
        print(f"{l}: {min(N, len(pool))} 句 + {len(EDGE)} 条边角（候选 {len(pool)}）")


if __name__ == "__main__":
    main()
