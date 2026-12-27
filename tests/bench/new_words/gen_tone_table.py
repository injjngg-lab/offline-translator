"""生成 app/src/main/assets/zh_fix/char_pinyin_tone.tsv：每个字带声调的默认读音（pypinyin TONE3，轻声写 5），
字集和 char_pinyin.tsv 一样。新词同音纠错用（zh_correct.syl_tone 和 App ChineseHomophoneFixer.tonePinyin 都读这张表）。"""
from pathlib import Path
from pypinyin import Style, lazy_pinyin

ROOT = Path(__file__).resolve().parents[3]
src = ROOT / "app/src/main/assets/zh_fix/char_pinyin.tsv"
out = []
for line in src.read_text(encoding="utf-8").splitlines():
    if len(line) > 2 and line[1] == "\t":
        ch = line[0]
        out.append(f"{ch}\t{lazy_pinyin(ch, style=Style.TONE3, neutral_tone_with_five=True)[0]}")
(ROOT / "app/src/main/assets/zh_fix/char_pinyin_tone.tsv").write_text("\n".join(out) + "\n", encoding="utf-8")
print(len(out))
