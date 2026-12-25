"""译文“地道、自然、符合语境”盲评（R100）。chrF 偏向和参考字面一样，看不出生硬，所以换模型前要过这一关。

  python3 tests/natural/blind.py make 输出目录 系统名=译文.json …    译文.json：{"id": "译文", …}（id 见 dialogues.jsonl）
      → sheet.md：按对话排，带场景和前文，每句几个译文打乱成 A/B/…；key.json：谁是谁，打完分才看
  python3 tests/natural/blind.py score 输出目录                    读 grades.json：{"句子 id": {"A": 分, …}}

打分先后（用户 12-25“整句意思没错是最重要的，软件是给人用的，人要看的懂理解，然后是自然，通畅，地道”）：
  0 = 连起来整句意思不对、漏了要紧内容，或看不懂（每个词都对得上也算 0）；1 = 整句意思对、看得懂，但生硬或不合语境；
  2 = 意思对，放在这段对话里像母语者说的。
比模型先看“整句意思对”（1+2）的比例，不能比现用的低；再看“又对又地道”（2）的比例。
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
    print("| 模型 | 方向 | 整句意思对 | 又对又地道 | 句数 |\n|---|---|---|---|---|")
    for (n, d), (bad, stiff, ok) in sorted(c.items()):
        t = bad + stiff + ok
        print(f"| {n} | {d} | {(stiff + ok) / t:.0%} | {ok / t:.0%} | {t} |")



if __name__ == "__main__":
    make(Path(sys.argv[2]), sys.argv[3:]) if sys.argv[1] == "make" else score(Path(sys.argv[2]))
