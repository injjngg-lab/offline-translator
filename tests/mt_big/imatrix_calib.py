"""混元 Q4_0 量化校准语料（12-31 排查亲密句变差）：从 tests/mt_big 全部测试句里去掉固定小子集（评测用的那 7000 句），
每个方向×类别（成人/普通）按 id 哈希取 N 句，按 App 同款提示词 + 参考译文拼成文本，给 llama-imatrix 统计哪些权重要紧。
用法：python3 tests/mt_big/imatrix_calib.py 输出.txt [每块句数=120]"""
import hashlib, sys
from collections import defaultdict
from pathlib import Path
HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import run_eval as R  # noqa: E402

out, n = sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 120
fx = R.fixed_subset(R.load())
fixed = {c["id"] for c in fx} | {c["src"] for c in fx}   # 同一句换了编号也不进校准
by = defaultdict(list)
for c in R.load():
    if c["id"] not in fixed and c["src"] not in fixed and c.get("ref") and c["ref"][0]:
        by[(c["d"], c["kind"])].append(c)
blocks = []
for k in sorted(by):
    cs = sorted(by[k], key=lambda c: hashlib.sha1(c["id"].encode()).hexdigest())[:n]
    for c in cs:
        pr = R.prompts.build("style_ctx" if c["kind"] == "adult" else "prod", c["src"], c["src_lang"], c["tgt_lang"])
        blocks.append(pr + "\n" + c["ref"][0])
blocks.sort(key=lambda b: hashlib.sha1(b.encode()).hexdigest())   # 打散方向，每段 512 词元里各语言都有
Path(out).write_text("\n\n".join(blocks), encoding="utf-8")
print(f"{len(blocks)} 段，{len(by)} 个方向×类别，评测固定子集 {len(fx)} 句已排除")
