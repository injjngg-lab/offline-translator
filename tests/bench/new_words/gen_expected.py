"""重新生成 App 单元测试用的新词表期望值 app/src/test/resources/new_words_expected.json（NewWordsTest 逐句比对）。
- 每句都记亲密模式关（terms/plain/out）和开（terms_i/plain_i/out_i）两种结果：成人向新词只有开着才出现；
- lookup：新词例句（每句轮换一个目标语言）、不该命中的句子、普通句子库里命中新词的句子和随机普通句；记 lookup / plain / 和成人词表、场景术语合并后的结果；
- asr：把例句里的新词换成写好的错写、换成读音声调都一样的别的字（模拟识别听错），加上干净普通句（不该被改）；记 fix_asr 结果。
用法：PYTHONPATH=<jieba 源码目录> python3 tests/bench/new_words/gen_expected.py
"""
import glob
import json
import random
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "tests/bench"))
import adult_lexicon as A  # noqa: E402
import new_words as N  # noqa: E402
import scene_terms as S  # noqa: E402
import zh_correct as Z  # noqa: E402

rnd = random.Random(7)
nw = N.shared()
fx = N.zh_fixer()
fxi = N.zh_fixer(intimate=True)
LANGS = ["zh", "en", "vi", "th", "lo", "ja", "ko"]
cases = [json.loads(l) for l in (ROOT / "tests/new_words/cases.jsonl").read_text(encoding="utf-8").splitlines()]
normal = {l: set() for l in LANGS}
for p in sorted(glob.glob(str(ROOT / "tests/mt_big/gen/*/normal-*.jsonl"))) + sorted(glob.glob(str(ROOT / "tests/general/*.jsonl"))):
    for line in open(p, encoding="utf-8"):
        try:
            c = json.loads(line)
        except Exception:
            continue
        if c.get("src_lang") in normal:
            normal[c["src_lang"]].add(c["src"])

items, seen = [], set()
for c in cases:
    k = (c["src"], c["src_lang"])
    if k in seen:
        continue
    seen.add(k)
    items.append((c["src"], c["src_lang"], c["tgt_lang"]))
for l in LANGS:
    ns = sorted(normal[l])
    tgt = "en" if l == "zh" else "zh"
    hit = [s for s in ns if nw.hits(s, l)]
    items += [(s, l, tgt) for s in hit[:60]]
    items += [(s, l, tgt) for s in rnd.sample(ns, min(60, len(ns)))]
lookup = []
for text, src, tgt in items:
    lookup.append({"text": text, "src": src, "tgt": tgt, "terms": [list(x) for x in nw.lookup(text, src, tgt)], "plain": nw.plain(text, src),
                   "terms_i": [list(x) for x in nw.lookup(text, src, tgt, True)], "plain_i": nw.plain(text, src, True),
                   "merged": [list(x) for x in S.merge(A.glossary(text, src, tgt), text, src, tgt, 6)]})

# 读音声调都一样的别的字（模拟识别听错）
by_py = {}
Z.char_py_tone("一")   # 读表
for ch, py in Z._TONE.items():
    by_py.setdefault(py, []).append(ch)
asr = []
for e in nw.entries:
    ex = next((c["src"] for c in cases if c["entry"] == e["id"] and not c.get("neg")), None)
    if not ex:
        continue
    f = next((x for x in e["forms"] if x in ex.lower()), None)
    if f is None:
        continue
    i = ex.lower().index(f)
    for v in e.get("asr", []):
        asr.append((ex[:i] + v + ex[i + len(f):], e["src"]))
    if e["src"] == "zh" and all("一" <= ch <= "鿿" for ch in f):
        alt = "".join(rnd.choice([x for x in by_py.get(Z.char_py_tone(ch), [ch]) if x != ch] or [ch]) if k == len(f) - 1 else ch
                      for k, ch in enumerate(f))
        asr.append((ex[:i] + alt + ex[i + len(f):], "zh"))
for l in LANGS:
    ns = sorted(normal[l])
    asr += [(s, l) for s in rnd.sample(ns, min(80, len(ns)))]
asr_out = [{"text": t, "lang": l, "out": nw.fix_asr(t, l, fx if l == "zh" else None),
            "out_i": nw.fix_asr(t, l, fxi if l == "zh" else None, intimate=True)} for t, l in asr]
out = {"version": nw.version, "lookup": lookup, "asr": asr_out}
(ROOT / "app/src/test/resources/new_words_expected.json").write_text(json.dumps(out, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
print(f"lookup {len(lookup)} 句（命中 {sum(1 for x in lookup if x['terms'])}），asr {len(asr_out)} 句（改了 {sum(1 for x in asr_out if x['out'] != x['text'])}）")
