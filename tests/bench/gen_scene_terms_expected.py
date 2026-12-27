"""重新生成 App 单元测试用的场景术语期望值 app/src/test/resources/scene_terms_expected.json。
句子：普通对话回归集 tests/general 全部 + 成人对话开发集每个方向前 6 句（用来证明成人句不触发）+ 几条边界句。
Kotlin SceneTerms.lookup / merge 必须逐句一致（SceneTermsTest）。用法：python3 tests/bench/gen_scene_terms_expected.py
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import adult_lexicon as a  # noqa: E402
import scene_terms as s  # noqa: E402

items = []
for p in sorted((ROOT / "tests/general").glob("*.jsonl")):
    for line in p.read_text(encoding="utf-8").splitlines():
        if line.strip():
            c = json.loads(line)
            items.append((c["src"], c["src_lang"], c["tgt_lang"]))
per = {}
for p in sorted((ROOT / "tests/adult_dialogue").glob("cases_*.jsonl")):
    for line in p.read_text(encoding="utf-8").splitlines():
        c = json.loads(line)
        k = (c["src_lang"], c["tgt_lang"])
        if per.get(k, 0) < 6:
            per[k] = per.get(k, 0) + 1
            items.append((c["src"], *k))
items += [
    ("The garden gate is open, come in.", "en", "zh"),          # 没有机场场景：gate 不触发
    ("We lost the connection, can you hear me?", "en", "zh"),   # 网络断线：不触发
    ("Gate B12 is closing, final call for flight 88.", "en", "ja"),
    ("Show your boarding pass and photo ID at gate 7.", "en", "ko"),
    ("Is there a standby list for the next flight?", "en", "zh"),
]
out = []
for text, src, tgt in items:
    out.append({"text": text, "src": src, "tgt": tgt,
                "scene": [list(x) for x in s.lookup(text, src, tgt)],
                "merged": [list(x) for x in s.merge(a.glossary(text, src, tgt), text, src, tgt, 6)]})
(ROOT / "app/src/test/resources/scene_terms_expected.json").write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
print(f"{len(out)} 句，命中场景术语 {sum(1 for o in out if o['scene'])} 句")
