"""重新生成 App 单元测试用的期望值 app/src/test/resources/mil_adult_mix_expected.json（D-002LO）。
亲密模式下中→老挝给 MiLMMT 的原文：成人词表命中的说法直接换成老挝语译法（tests/adult_dialogue/prompts.py 的 mil_adult_mix）；
Kotlin 的 OfflineTranslator.milAdultMix 必须逐句一致（TermGlossaryTest.milAdultMixMatchesPython）。
句子：整链路台词 tests/speech_e2e/scripts/lo.jsonl 里亲密段的中文 + 几句边界情况；另放几句别的方向（必须原样不动）。
用法：python3 tests/bench/gen_mil_adult_mix_expected.py
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
sys.path.insert(0, str(ROOT / "tests/adult_dialogue"))
import prompts  # noqa: E402

OUT = ROOT / "app/src/test/resources/mil_adult_mix_expected.json"
EDGE = [
    ("哥要射了，能射里面吗？", "zh", "lo"),
    ("帅哥，今晚打一炮？", "zh", "lo"),
    ("哥哥，用力操我！我喜欢。", "zh", "lo"),
    ("先戴套，三点半（3:30）再说，打 8.5 折。", "zh", "lo"),
    ("今天天气不错，我们去吃饭吧。", "zh", "lo"),
    ("哥，明天几点的车？", "zh", "lo"),
    ("哥们儿都到了，表哥也来。", "zh", "lo"),
    ("射我嘴里射我嘴里", "zh", "lo"),
    ("宝贝你在发抖。要不要停一下？", "zh", "lo"),
    ("哥从后面操你，别停。", "zh", "lo"),
    ("腿都软了，路都走不动。", "zh", "lo"),
    ("ອ້າຍ ຈະແຕກແລ້ວ", "lo", "zh"),
    ("哥要射了，能射里面吗？", "zh", "th"),
    ("哥要射了，能射里面吗？", "zh", "en"),
]
items = list(EDGE)
for line in (ROOT / "tests/speech_e2e/scripts/lo.jsonl").read_text(encoding="utf-8").splitlines():
    c = json.loads(line)
    if c.get("cat") == "intimate" and (c["zh"], "zh", "lo") not in items:
        items.append((c["zh"], "zh", "lo"))
out = [{"text": x, "src": s, "tgt": t, "mixed": prompts.mil_adult_mix(x, s, t)} for x, s, t in items]
OUT.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
print(len(out), "句，其中换过的", sum(1 for c in out if c["mixed"] != c["text"]))
