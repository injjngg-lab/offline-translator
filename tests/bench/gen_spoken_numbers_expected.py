"""重新生成 App 单元测试用的期望值 app/src/test/resources/spoken_numbers_expected.json（SpokenNumbersTest 逐句核对）。
句子：spoken_numbers.CASES 边界句 + 仓库测试集里所有泰/越/俄/韩/日/老挝语句子中会被改写的全部 + 每种语言不改写的前 400 句（证明不误改）。
用法：python3 tests/bench/gen_spoken_numbers_expected.py
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import spoken_numbers as sn  # noqa: E402

THAI = re.compile("[\u0e00-\u0e7f]")
CYR = re.compile("[а-яё]", re.I)
VIET = re.compile("[ăâđêôơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]", re.I)
items, seen = [(l, s) for l, s in sn.CASES], set()
KOREAN = re.compile("[\uac00-\ud7a3]")
KANA = re.compile("[\u3040-\u30ff]")
LAO = re.compile("[\u0e80-\u0eff]")
same = {"th": 0, "vi": 0, "ru": 0, "ko": 0, "ja": 0, "lo": 0}
for p in sorted(ROOT.glob("tests/**/*.jsonl")):
    if "speech_e2e" in p.parts:
        continue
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
            elif isinstance(o, str) and 4 <= len(o) <= 300 and o not in seen:
                seen.add(o)
                lang = ("th" if THAI.search(o) else "lo" if LAO.search(o) else "ko" if KOREAN.search(o)
                        else "ja" if KANA.search(o) else "vi" if VIET.search(o) else "ru" if CYR.search(o) else None)
                if not lang:
                    continue
                if sn.normalize(o, lang) != re.sub(" {2,}", " ", o).strip():
                    items.append((lang, o))
                elif same[lang] < 400:
                    same[lang] += 1
                    items.append((lang, o))
out = [{"lang": l, "text": s, "norm": sn.normalize(s, l)} for l, s in items]
dst = ROOT / "app/src/test/resources/spoken_numbers_expected.json"
dst.write_text(json.dumps(out, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
print(f"{len(out)} 句 → {dst}（会改写的 {sum(o['norm'] != re.sub(' {2,}', ' ', o['text']).strip() for o in out)} 句）")
