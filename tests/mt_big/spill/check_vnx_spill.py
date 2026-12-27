#!/usr/bin/env python3
"""快模型普通句外溢回归（12-22，字幕线日语“イチャつかれても”→“被这么操”）。

vnx_normal_spill.jsonl：用户/字幕线报的句子 + 大规模测试集普通句里成人口语微调版冒出原版没有的性词的句子（must_not = 冒出来的词）。
App 普通句用原版 VoxNexus（ModelCatalog.MT_VNX_BASE），微调版只翻成人句；这里核对原版在这些句子上不冒性词。

用法：python3 check_vnx_spill.py voxnexus-mt-cli 模型.gguf [结果.json]
通过条件：命中 must_not 的句子 ≤ 2（原版在 5000+ 句里本来就有零星“射击→射”这类，和微调版的 51 句比）。
"""
import json
import subprocess
import sys
import tempfile
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
MAX_HITS = 2


def main(argv):
    cli, model = argv[1], argv[2]
    cases = [json.loads(l) for l in (HERE / "vnx_normal_spill.jsonl").read_text(encoding="utf-8").splitlines() if l.strip()]
    by = defaultdict(list)
    for c in cases:
        by[(c["src_lang"], c["tgt_lang"])].append(c)
    res = []
    for (s, t), cs in by.items():
        with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False, encoding="utf-8") as f:
            f.write("".join(c["src"].replace("\n", " ") + "\n" for c in cs))
        out = subprocess.run([cli, "-m", model, "-s", s, "-t", t, "-f", f.name, "--output-nul", "-th", "4", "-tb", "4"],
                             capture_output=True).stdout.decode("utf-8").split("\0")
        for c, o in zip(cs, out):
            hit = [w for w in c["must_not"] if w in o]
            res.append(dict(id=c["id"], src=c["src"], out=o.strip(), hit=hit))
    bad = [r for r in res if r["hit"]]
    if len(argv) > 3:
        Path(argv[3]).write_text(json.dumps(dict(model=Path(model).name, n=len(res), bad=len(bad), rows=res), ensure_ascii=False, indent=1), encoding="utf-8")
    for r in bad:
        print("命中", r["hit"], r["src"], "→", r["out"])
    print(f"{Path(model).name}：{len(res)} 句里冒性词 {len(bad)} 句（上限 {MAX_HITS}）")
    return 0 if len(bad) <= MAX_HITS else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
