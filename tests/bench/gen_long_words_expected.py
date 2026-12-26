"""生成 app/src/test/resources/long_words_expected.json（LongWordsTest 用）：泰老日韩越“长词里的一截”判断的对照结果。
句子：清单里每种语言抽的长词例子（拼进句子、前后加空格的各一种）+ 普通回归集的句子；位置：每个写法在句子里出现的地方。
用法：python3 tests/bench/gen_long_words_expected.py"""
import json
import random
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import long_words as L  # noqa: E402

rnd = random.Random(5)
D = L._load()
texts = []
for lang, d in D.items():
    for f in rnd.sample(sorted(d), min(60, len(d))):
        p, q = rnd.choice(d[f])
        texts += [(lang, p + f + q), (lang, "xx " + p + f + q + " yy"), (lang, p + f + " " + q), (lang, f)]
for p in sorted((ROOT / "tests/general").glob("*.jsonl")):
    for line in p.read_text(encoding="utf-8").splitlines():
        if line.strip():
            c = json.loads(line)
            if c["src_lang"] in D:
                texts.append((c["src_lang"], c["src"]))
out = []
for lang, t in dict.fromkeys(texts):
    low = t.lower()
    hits = []
    for f in D[lang]:
        i = low.find(f)
        while i >= 0 and len(hits) < 20:
            hits.append([i, i + len(f), L.inside(low, i, i + len(f), lang)])
            i = low.find(f, i + 1)
    if hits:
        out.append({"lang": lang, "text": t, "hits": hits})
(ROOT / "app/src/test/resources/long_words_expected.json").write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
print(len(out), "句", sum(len(x["hits"]) for x in out), "处，其中长词里的", sum(h[2] for x in out for h in x["hits"]))
