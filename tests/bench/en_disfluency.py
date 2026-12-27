#!/usr/bin/env python3
"""英语口语填充词和口吃重复清理（A7，12-27）：对话里只改送给翻译的文字，屏幕原文不改。App asr/EnDisfluency.kt 的对照实现，规则逐字一致。
只删明显的：uh/um/erm/hmm 这类填充词（uh huh、mm-hmm 这类附和留着）；中间没有标点、紧挨着说了两遍的虚词（I I、and and）
和两三个词的短语（they put they put）。中间有逗号的重复（a day, a day and a half）、实词单词重复（very very、had had、that that）都不动。
生成 App 单测期望值：python3 tests/bench/en_disfluency.py --gen（写 app/src/test/resources/en_disfluency_expected.json）
"""
import json
import re
import sys
from pathlib import Path

# 正好说了两遍时去掉一遍的虚词（that、had、is 这类两遍可能是正常句子的不在内）
STUTTER = set("i i'm i've i'll it it's the a an to and we you they he she so but in of on for with my this if or there's we're they're you're".split())
FILLER = re.compile(r"(?i)(^|[\s,.;!?])(?:uh+|um+|uhm+|erm+|hmm+|mm+)(?![\s-]*(?:huh|hmm|hm)\b)(?=[\s,.;!?]|$)[,.]?")
AGREE = re.compile(r"(?i)\b(?:uh|mm)[\s-]*(?:huh|hmm|hm)\b")
PHRASE = re.compile(r"(?i)\b([a-z']+(?: [a-z']+){1,2}) \1\b")
WORD = re.compile(r"(?i)\b([a-z']+) \1\b")


def clean(text):
    t = text
    if not AGREE.search(t):
        t = FILLER.sub(r"\1", t)
    t = re.sub(r" {2,}", " ", t)
    for _ in range(3):
        n = PHRASE.sub(r"\1", t)
        n = WORD.sub(lambda m: m.group(1) if m.group(1).lower() in STUTTER else m.group(0), n)
        if n == t:
            break
        t = n
    t = re.sub(r" {2,}", " ", t)
    t = re.sub(r"\s+([,.?!;])", r"\1", t)
    t = re.sub(r"([,;])(?:\s*[,;])+", r"\1", t)
    t = re.sub(r"^[\s,;.]+", "", t)
    return t.strip() or text.strip()


CASES = [
    "So, um, but then today I was the only nurse.", "Okay, so so far, so good.", "Uh huh, she looked at me.",
    "It is a problem because I I I do have a nice old lady.", "they put they put a uh a type of base on it",
    "it lasted me for about a day, a day and a half", "Let me look for it, It's in here.", "I know that that is true.",
    "It was very very good.", "He had had enough.", "and they talked on and on and on and on", "Mm-hmm, yeah.",
    "Um.", "That's the most important thing, and and selling them the car.", "We're we're going home.",
]


def main(argv):
    if "--gen" in argv:
        root = Path(__file__).resolve().parents[2]
        rows = [{"text": t, "clean": clean(t)} for t in CASES]
        p = root / "app/src/test/resources/en_disfluency_expected.json"
        p.write_text(json.dumps(rows, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print("写入", p, len(rows), "条")
        return 0
    for t in CASES:
        print(t, "→", clean(t))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
