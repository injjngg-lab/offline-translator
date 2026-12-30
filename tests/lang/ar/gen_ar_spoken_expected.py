"""重新生成 App 单元测试用的期望值 app/src/test/resources/lang/ar/ar_spoken_expected.json（ArSpokenTest 逐句核对）。
句子：ar_spoken.CASES 边界句 + 仓库测试集里所有带阿拉伯文的句子（会被改写的全部 + 不改写的）。
用法：python3 tests/lang/ar/gen_ar_spoken_expected.py
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(Path(__file__).resolve().parent))
import ar_spoken  # noqa: E402

AR = re.compile("[\u0621-\u064a]")
seen, items = set(), []
for src, _ in ar_spoken.CASES:
    seen.add(src)
    items.append(src)
for p in sorted(ROOT.glob("tests/**/*.jsonl")):
    for line in p.read_text(encoding="utf-8", errors="ignore").splitlines():
        try:
            obj = json.loads(line)
        except ValueError:
            continue
        stack = [obj]
        while stack:
            o = stack.pop()
            if isinstance(o, dict):
                stack += list(o.values())
            elif isinstance(o, list):
                stack += o
            elif isinstance(o, str) and 2 <= len(o) <= 300 and o not in seen and AR.search(o):
                seen.add(o)
                items.append(o)
out = [{"text": t, "norm": ar_spoken.normalize(t)} for t in items]
dst = ROOT / "app/src/test/resources/lang/ar/ar_spoken_expected.json"
dst.parent.mkdir(parents=True, exist_ok=True)
dst.write_text(json.dumps(out, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
print("共", len(out), "句，其中改写", sum(1 for o in out if o["text"] != o["norm"]), "句 →", dst.relative_to(ROOT))
