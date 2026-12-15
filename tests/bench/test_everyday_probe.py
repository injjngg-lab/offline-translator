"""日常句探针（秒级，不需要模型）：成人词表不能把日常句当成成人话，也不能给撞车词塞成人译法；明确的床上话必须照样触发。
句子在 tests/bench/lexicon/everyday_probe.jsonl：adult=false 的句子 is_adult 必须为假，且平时的术语表里不能出现 no 列的说法；
adult=true 的句子 is_adult 必须为真（防止降级降过头）。
用法：python3 tests/bench/test_everyday_probe.py
"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import adult_lexicon as L  # noqa: E402

bad = []
rows = [json.loads(x) for x in (HERE / "lexicon" / "everyday_probe.jsonl").read_text(encoding="utf-8").splitlines() if x.strip()]
for r in rows:
    lang, text = r["lang"], r["text"]
    got = L.is_adult(text, lang)
    if got != r["adult"]:
        hit = [f for f, c, lv, _ in L._INDEX.get(lang, []) if lv == 0 and L._hit(L._prep(text, lang), f, lang)]
        bad.append(f"[{lang}] {text} → 应{'进' if r['adult'] else '不进'}成人语境（命中 {hit}）")
    if not r["adult"]:
        terms = [L._norm_form(s, lang) for s, _ in L.glossary(text, lang, "en" if lang == "zh" else "zh")]
        wrong = [s for s in terms if s in [L._norm_form(x, lang) for x in r.get("no", [])]]
        if wrong:
            bad.append(f"[{lang}] {text} → 平时不该给这些说法塞成人译法：{wrong}")
print(f"日常句探针：{len(rows)} 句，{len(bad)} 处不符")
print("\n".join(bad))
sys.exit(1 if bad else 0)
