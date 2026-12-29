"""中文、日文译文里的半角标点换成全角（App: mt/CjkPunct.kt，两边要一起改，G-mirror）。

来由（D-001JP，12-28）：快速小翻译模型译成中文/日文时约七成句子带半角标点（“今天的连衣裙,非常适合你。”“喝醉了吗?”），
各语言→中、中→日都一样。译文收尾（App ZhOut.finish / ZhOut.partial，草稿和定稿同一处）统一换：
  , ? ! : ;  →  ，？！：；（日文的逗号换成 、）
只换紧挨着汉字、假名（或全角标点、引号）的；句尾的 ? ! 只要整句里有汉字假名也换。
不动的：数字中间的（1,000、3:30、1,2,3）、网址（https://…）、英文专名里的（Yahoo! 后面还是英文时）。换掉的标点后面多出来的一个空格一起去掉。

用法：cjk_punct.fix(text, "zh" | "ja")；其他目标语言原样返回。
生成 App 单测期望值：python3 tests/bench/cjk_punct.py --gen（写 app/src/test/resources/cjk_punct_expected.json，CjkPunctTest 核对）。
"""
import json
import re
import sys
from pathlib import Path

_CJK = "\u3040-\u30ff\u3400-\u4dbf\u4e00-\u9fff\uff00-\uffef\u3000-\u303f“”‘’…—"
_HAS_CJK = re.compile("[\u3040-\u30ff\u3400-\u4dbf\u4e00-\u9fff]")
_HALF = re.compile(r"[,?!:;]")
_MAP = {",": "，", "?": "？", "!": "！", ":": "：", ";": "；"}
_IS_CJK = re.compile("[" + _CJK + "]")


def fix(text, tgt):
    if tgt not in ("zh", "ja") or not _HALF.search(text) or not _HAS_CJK.search(text):
        return text
    out, n, i = [], len(text), 0
    while i < n:
        c = text[i]
        if c not in _MAP:
            out.append(c)
            i += 1
            continue
        prev = text[i - 1] if i > 0 else ""
        j = i + 1
        while j < n and text[j] == " ":
            j += 1
        nxt = text[j] if j < n else ""
        near = bool(prev and _IS_CJK.match(prev)) or bool(nxt and _IS_CJK.match(nxt))
        tail = c in "?!" and (nxt == "" or nxt in "?!\"'”’」』)") and not (prev == "" or prev == " ")
        if near or tail:
            out.append("、" if c == "," and tgt == "ja" else _MAP[c])
            i = j if (j < n or j == i + 1) else i + 1   # 后面的空格一起去掉（句尾空格留给调用方）
        else:
            out.append(c)
            i += 1
    return "".join(out)


CASES = [
    ("zh", "今天的连衣裙,非常适合你。"), ("zh", "突然说什么啊?喝醉了吗?"), ("zh", "太好了!真的非常打扰人啊。"), ("zh", "好的, 我知道了。"),
    ("zh", "他说:\"明天一早就要出发哦。\""), ("zh", "一共1,000日元,可以吗?"), ("zh", "3:30在门口见,别迟到!"), ("zh", "比分是2:1。"),
    ("zh", "请看 https://example.com/a?b=1,谢谢。"), ("zh", "你用的是iPhone?"), ("zh", "这是Wi-Fi密码: abc123"), ("zh", "我买了苹果;他买了梨。"),
    ("zh", "1,2,3,开始!"), ("zh", "真的吗?!"), ("zh", "Hello, world!"), ("zh", "已经是全角了，不用改？对！"), ("zh", "A座,B座和C座"),
    ("zh", "OK, 我马上到"), ("zh", "今天,"), ("zh", "共3,"), ("zh", "诶,没有啊,其实有啊。"), ("zh", "8000日元啊!"), ("zh", "\"明天去吗?\""),
    ("ja", "はい,わかりました。"), ("ja", "本当ですか?"), ("ja", "すごい!ありがとう。"), ("ja", "合計は1,000円です。"), ("ja", "3:30に会いましょう,いいですか?"),
    ("ja", "Yahoo! JAPANで調べました。"), ("ja", "師匠, こんにちは!"), ("en", "Yes, really?"), ("ko", "네, 알겠습니다."),
]


def main(argv):
    if "--gen" in argv:
        p = Path(__file__).resolve().parents[2] / "app/src/test/resources/cjk_punct_expected.json"
        p.write_text(json.dumps([{"to": t, "text": s, "fixed": fix(s, t)} for t, s in CASES], ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print("写入", p, len(CASES), "条")
        return 0
    for t, s in CASES:
        print(t, s, "→", fix(s, t))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
