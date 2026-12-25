"""泰、老挝、日、韩、越语：词表命中的一段是不是更长的词里的一截（D-009W，用户 12-25“词表不能影响这个要求”）。
中文按分词判断（zh_words.py）；这几种语言手机上没有现成分词器，改用事先算好的清单（tests/bench/long_words/build.py 拿现成词典算出）：
写法 → 它落在长词里时前后多出来的字，如 스포 → |츠（스포츠 体育）、จกตา → กระ|（กระจกตา 眼角膜）。前后正好是这些字就不算命中。
与 App mt/LongWords.kt 逐句一致（LongWordsTest 用 long_words_expected.json 核对）。
"""
import json
import re
from pathlib import Path

ASSET = Path(__file__).resolve().parents[2] / "app/src/main/assets/lexicon/long_words.json"
GAPPY = ("th", "lo")   # 识别结果字之间有时带空格：去掉空白再比
SPAN = 40   # 前后最多看几个字
_D = None


def _load():
    global _D
    if _D is None:
        w = json.loads(ASSET.read_text(encoding="utf-8"))["words"]
        _D = {l: {f: [tuple(x.split("|")) for x in v] for f, v in d.items()} for l, d in w.items()}
    return _D


def inside(low, a, b, lang):
    """low = 小写的整句；low[a:b] 是更长的词里的一截（不算命中）返回 True"""
    d = _load().get(lang)
    if not d:
        return False
    f, left, right = low[a:b], low[max(0, a - SPAN):a], low[b:b + SPAN]
    if lang in GAPPY:   # 写法前后紧挨空格：空格本身就是断句，那一边不算连着长词
        if a > 0 and low[a - 1].isspace():
            left = ""
        if b < len(low) and low[b].isspace():
            right = ""
        f, left, right = (re.sub(r"\s+", "", x) for x in (f, left, right))
    return any(left.endswith(p) and right.startswith(q) for p, q in d.get(f, ()))
