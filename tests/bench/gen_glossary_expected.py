"""重新生成 App 单元测试用的术语表期望值 app/src/test/resources/glossary_expected.json。
每句给出平时（adult=false）和成人语境（adult=true）两种结果，以及 is_adult；Kotlin 的 TermGlossary 必须逐句一致。
句子：原有的 107 句 + tests/adult_dialogue 里的对话句（每个方向取前 8 句）+ 日常句探针。
用法：python3 tests/bench/gen_glossary_expected.py
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import adult_lexicon as a  # noqa: E402

OUT = ROOT / "app/src/test/resources/glossary_expected.json"
old = json.loads(OUT.read_text(encoding="utf-8"))
items = [(c["text"], c["src"], c["tgt"]) for c in old if not c.get("adult")]
seen = set(items)
per_dir = {}
for p in sorted((ROOT / "tests/adult_dialogue").glob("**/*.jsonl")):
    for line in p.read_text(encoding="utf-8").splitlines():
        c = json.loads(line)
        if "src_lang" not in c:  # reports/ 下的译文结果、抽查记录不是用例
            continue
        k = (c["src_lang"], c["tgt_lang"])
        if (c["src"], *k) in seen:
            per_dir[k] = per_dir.get(k, 0) + 1  # 已经收过的也算数，重跑不会越加越多
            continue
        if per_dir.get(k, 0) >= 8:
            continue
        per_dir[k] = per_dir.get(k, 0) + 1
        items.append((c["src"], *k))
        seen.add((c["src"], *k))
# 日常句探针（tests/bench/lexicon/everyday_probe.jsonl）：话题词、撞车词、屏蔽词在 App 里也必须同样处理
for line in (ROOT / "tests/bench/lexicon/everyday_probe.jsonl").read_text(encoding="utf-8").splitlines():
    c = json.loads(line)
    k = (c["text"], c["lang"], "en" if c["lang"] == "zh" else "zh")
    if k not in seen:
        items.append(k)
        seen.add(k)
# 12-29 新语言（ru es pt fr de id tl）：独立出题的测试句每类前 8 句 + 屏蔽词组句，App 的整词屏蔽（BLOCK_WORD_LANGS）也要一致
# 只收 App 的 Lang 枚举里已经有的语言（TermGlossaryTest 用 Lang.fromCode 取语言）；西葡法德印尼菲的 Lang 合进来后重跑本脚本就会带上
import re as _re
APP_LANGS = set(_re.findall(r'^\s+[A-Z]+\("([a-z]+)"', (ROOT / "app/src/main/java/com/offlinetranslator/app/core/Lang.kt").read_text(encoding="utf-8"), _re.M))
for p in sorted((ROOT / "tests/bench/lexicon/adult_testset_new8").glob("*.jsonl")):
    if p.stem not in APP_LANGS:
        continue
    per_kind = {}
    for line in p.read_text(encoding="utf-8").splitlines():
        c = json.loads(line)
        if per_kind.get(c["kind"], 0) >= 8:
            continue
        per_kind[c["kind"]] = per_kind.get(c["kind"], 0) + 1
        k = (c["src"], p.stem, "zh")
        if k not in seen:
            items.append(k)
            seen.add(k)
for text, s in (("On pourrait faire un pique-nique au parc.", "fr"), ("Il n'arrête pas de pleuvoir.", "fr"), ("Хуй его знает, когда приедет автобус", "ru"),
                ("Mabar ML yuk, aku butuh tank.", "id"), ("Nafsu makanku hilang gara-gara flu.", "id"), ("Ese concierto estuvo de puta madre.", "es")):
    if s in APP_LANGS and (text, s, "zh") not in seen:
        items.append((text, s, "zh"))
        seen.add((text, s, "zh"))
items = [x for x in items if x[1] in APP_LANGS and x[2] in APP_LANGS]
out = []
for text, s, t in items:
    out.append({"text": text, "src": s, "tgt": t, "terms": [list(x) for x in a.glossary(text, s, t)]})
    out.append({"text": text, "src": s, "tgt": t, "adult": True, "is_adult": a.is_adult(text, s),
                "terms": [list(x) for x in a.glossary(text, s, t, adult=True)]})
OUT.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
print(len(items), "句，", len(out), "条期望值")
