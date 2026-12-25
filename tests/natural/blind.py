"""译文“地道、自然、符合语境”盲评（R100）。chrF 偏向和参考字面一样，看不出生硬，所以换模型前要过这一关。

  python3 tests/natural/blind.py make 输出目录 系统名=译文.json …    译文.json：{"id": "译文", …}（id 见 dialogues.jsonl）
      → sheet.md：按对话排，带场景和前文，每句几个译文打乱成 A/B/…；key.json：谁是谁，打完分才看
  python3 tests/natural/blind.py score 输出目录                    读 grades.json：{"句子 id": {"A": 分, …}}

分：2 = 意思对、放在这段对话里像母语者说的；1 = 意思对但生硬、逐词对应或不合语境（算没过）；0 = 意思错或漏了要紧的内容。
"""
import json
import random
import sys
from collections import defaultdict
from pathlib import Path

D = [json.loads(l) for l in (Path(__file__).parent / "dialogues.jsonl").read_text(encoding="utf-8").splitlines()]


def make(out, specs):
    sysm = {k: json.loads(Path(v).read_text(encoding="utf-8")) for k, v in (s.split("=", 1) for s in specs)}
    rng, key, md = random.Random(1225), {}, []
    for i, x in enumerate(D):
        if i == 0 or D[i - 1]["dlg"] != x["dlg"]:
            md.append(f"\n## {x['dlg']} {x['scene']}")
        uniq = sorted({m[x["id"]].strip() for m in sysm.values()})   # 译文一样的并成一个，免得同一句打出两个分
        rng.shuffle(uniq)
        md.append(f"- {x['id']} 【{x['src']}】")
        key[x["id"]] = {}
        for c, h in zip("ABCDEFGH", uniq):
            md.append(f"  - {c}: {h}")
            key[x["id"]][c] = [k for k, m in sysm.items() if m[x["id"]].strip() == h]
    out.mkdir(parents=True, exist_ok=True)
    (out / "sheet.md").write_text("\n".join(md) + "\n", encoding="utf-8")
    (out / "key.json").write_text(json.dumps(key, ensure_ascii=False, indent=0), encoding="utf-8")


def score(out):
    key, g = (json.loads((out / f).read_text(encoding="utf-8")) for f in ("key.json", "grades.json"))
    dirs, c = {x["id"]: f"{x['s']}-{x['t']}" for x in D}, defaultdict(lambda: [0, 0, 0])
    for i, m in key.items():
        for letter, names in m.items():
            for n in names:
                c[n, dirs[i]][g[i][letter]] += 1
    print("| 模型 | 方向 | 地道（过） | 意思对但生硬 | 错 | 过的比例 |\n|---|---|---|---|---|---|")
    for (n, d), (bad, stiff, ok) in sorted(c.items()):
        print(f"| {n} | {d} | {ok} | {stiff} | {bad} | {ok / (bad + stiff + ok):.0%} |")


if __name__ == "__main__":
    make(Path(sys.argv[2]), sys.argv[3:]) if sys.argv[1] == "make" else score(Path(sys.argv[2]))
