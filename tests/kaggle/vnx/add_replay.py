#!/usr/bin/env python3
"""D-022：给 VoxNexus 成人微调语料加“普通句回放”（mixed fine-tuning，防灾难性遗忘）。
r1 只用成人句训练，4 万句全量复比发现中→英普通句退 6.5 点、“我爸”被翻成 daddy（成人向外溢）。
做法：从对齐打过分的 OpenSubtitles 字幕对照（/tmp/d22/al/<lang>.normal*.jsonl，不在仓库）里，
按 select_subs.py 同样的过滤（对齐分阈值、中文里夹拉丁、长度比）选普通句，排除所有评测集原文（make_data.write 再过一遍），
每方向 N 句，标 cat=normal、from_=subs-replay，追加进 train.jsonl.gz（val 不加）。
用法：python3 tests/kaggle/vnx/add_replay.py /tmp/d22/al 2500
"""
import gzip, json, random, re, statistics, sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent))
import make_data as M

AL, N = Path(sys.argv[1]), int(sys.argv[2]) if len(sys.argv) > 2 else 2500
TH = {"en": .831, "vi": .845, "th": .831}
DIRS = {("en", "zh"), ("zh", "en"), ("vi", "zh"), ("zh", "th")}
LAT = re.compile(r"[A-Za-z]{4,}")
random.seed(20261222)


def pool(lang):
    rows = [json.loads(l) for k in ("normal", "normal2") if (AL / f"{lang}.{k}.jsonl").exists() for l in open(AL / f"{lang}.{k}.jsonl", encoding="utf-8")]
    rows = [r for r in rows if r["align"] >= TH[lang] and 3 <= len(r["zh"])]
    rows = [r for r in rows if (lang == "en" and len(LAT.findall(r["zh"])) <= 1) or (lang != "en" and not LAT.search(r["zh"]))]
    med = statistics.median(len(r["zh"]) / max(1, len(r["src"])) for r in rows)
    rows = [r for r in rows if 0.5 * med <= len(r["zh"]) / max(1, len(r["src"])) <= 2 * med]
    random.shuffle(rows)
    return rows


def main():
    ev = M.eval_sources()
    old = [json.loads(l) for sp in ("train",) for l in gzip.open(M.OUT / f"{sp}.jsonl.gz", "rt", encoding="utf-8")]
    old = [p for p in old if p.get("from_") != "subs-replay"]   # 重跑时先去掉上次的回放句
    seen = {M.norm(p["src"]) for p in old}
    add = []
    for lang in ("en", "vi", "th"):
        rows = pool(lang)
        for s, t in sorted(DIRS):
            if lang not in (s, t):
                continue
            n = 0
            for r in rows:
                src, tgt = (r["src"], r["zh"]) if s == lang else (r["zh"], r["src"])
                k = M.norm(src)
                if k in ev or M.norm(tgt) in ev or k in seen:
                    continue
                seen.add(k)
                add.append(dict(src=src, tgt=tgt, s=s, t=t, cat="normal", dlg=f"subs-{lang}", from_="subs-replay", split="train"))
                n += 1
                if n >= N:
                    break
            print(s, t, "回放", n)
    with gzip.open(M.OUT / "train.jsonl.gz", "wt", encoding="utf-8") as f:
        for p in old + add:
            f.write(json.dumps(p, ensure_ascii=False) + "\n")
    print("train 总数", len(old) + len(add), "其中回放", len(add))


if __name__ == "__main__":
    main()
