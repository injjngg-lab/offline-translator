"""朗读前把数字写成读法的公共骨架（12-30 土耳其、意大利、波斯、孟加拉、乌尔都语共用；各语言只给自己的数词和钟点读法）。
App 里是 lang/shared/SpokenCore.kt，两边必须逐字一样（各语言 tests/lang/<代码>/<代码>_spoken.py --gen 生成期望值，App 单测逐句核对）。

为什么要有：MMS 朗读模型（波斯、孟加拉、乌尔都语）遇到数字整个跳过不念；Supertonic 念土耳其、意大利语数字也常念错。只影响念的声音，屏幕上的译文不变。
处理顺序：先把波斯/阿拉伯/孟加拉数字换成 0-9（٫ 当小数点、٬ 当千位分隔）→ 百分号（土耳其语 %10 写在前面）→ 钟点 7:40 →
紧跟在拉丁字母后的数字（航班号 PR358）逐位念 → 带千位分隔的数（1,250 / 1.250 / 南亚写法 1,25,000）、小数 → 剩下的整数。
0 开头或 9 位以上不带分隔的数字（电话号码）逐位念；超过 12 位逐位念。
"""
import re

NATIVE_DIGITS = {**{chr(0x06F0 + i): str(i) for i in range(10)}, **{chr(0x0660 + i): str(i) for i in range(10)},
                 **{chr(0x09E6 + i): str(i) for i in range(10)}, "\u066B": ".", "\u066C": ","}
HAS = re.compile(r"[0-9\u06F0-\u06F9\u0660-\u0669\u09E6-\u09EF]")
PCT_SUFFIX = re.compile(r"(?<![0-9.,])([0-9](?:[0-9.,]*[0-9])?)[ \t]*[%\u066A]")
PCT_PREFIX = re.compile(r"[%\u066A][ \t]*(?=[0-9])")
PCT = re.compile(r"[ \t]*[%\u066A]")
CLOCK = re.compile(r"(?<![0-9:.,])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![0-9:])")
AFTER_LETTER = re.compile(r"(?<=[A-Za-z])([0-9]+)")
NUM = re.compile(r"(?<![0-9.,])([0-9]{1,2}(?:,[0-9]{2})+,[0-9]{3}(?![0-9])|[0-9]{1,3}(?:[.,][0-9]{3})+(?![0-9])|[0-9]+)(?:[.,]([0-9]+))?")
SPACES = re.compile(r" {2,}")


class Rules:
    """各语言填：DIGIT（0–9 单念）、number(n)、clock(h, m)、POINT（小数点读法）、PERCENT、PERCENT_BEFORE（百分比读法在数字前面）"""
    DIGIT = []
    POINT = ""
    PERCENT = ""
    PERCENT_BEFORE = False

    def number(self, n):
        raise NotImplementedError

    def clock(self, h, m):
        raise NotImplementedError

    def tidy(self, t):
        """各语言写完后的小整理（默认不动；乌尔都语去掉钟点后面重复的 بجے）"""
        return t

    def digits(self, s):
        return " ".join(self.DIGIT[int(c)] for c in s if c.isdigit() and c.isascii())

    def whole(self, w):
        if "," in w or "." in w:
            d = w.replace(",", "").replace(".", "")
            return self.digits(d) if len(d) > 12 else self.number(int(d))
        if len(w) >= 9 or (len(w) > 1 and w[0] == "0"):
            return self.digits(w)
        return self.number(int(w))

    def verbalize(self, text):
        if not HAS.search(text):
            return text
        t = "".join(NATIVE_DIGITS.get(c, c) for c in text)
        if self.PERCENT_BEFORE:
            t = PCT_SUFFIX.sub(r"%\1", t)
            t = PCT_PREFIX.sub(self.PERCENT + " ", t)
        t = CLOCK.sub(lambda m: self.clock(int(m.group(1)), int(m.group(2))), t)
        t = AFTER_LETTER.sub(lambda m: " " + self.digits(m.group(1)), t)
        t = NUM.sub(lambda m: self.whole(m.group(1)) + (" " + self.POINT + " " + self.digits(m.group(2)) if m.group(2) else ""), t)
        if not self.PERCENT_BEFORE:
            t = PCT.sub(" " + self.PERCENT, t)
        return SPACES.sub(" ", self.tidy(t)).strip()


def gen_expected(rules, code, cases, numbers, clocks):
    """写期望值 app/src/test/resources/lang/<代码>/spoken_expected.json：句子、单个数、钟点三类"""
    import json
    from pathlib import Path
    rows = [{"text": s, "spoken": rules.verbalize(s)} for s in cases]
    rows += [{"n": n, "spoken": rules.number(n)} for n in numbers]
    rows += [{"h": h, "m": m, "spoken": rules.clock(h, m)} for h, m in clocks]
    p = Path(__file__).resolve().parents[3] / f"app/src/test/resources/lang/{code}/spoken_expected.json"
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(json.dumps(rows, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print("写好", p.relative_to(p.parents[6]), len(rows), "条")


# 各语言共用的单个数和钟点检查范围（0–1100 全部、再挑一批大数）
NUMBERS = list(range(0, 1101)) + [1250, 1999, 2000, 2024, 2026, 10000, 12345, 15000, 99999, 100000, 125000, 250000,
                                   999999, 1000000, 1200000, 2500000, 10000000, 12345678, 100000000, 999999999,
                                   1000000000, 2000000001, 999999999999]
CLOCKS = [(h, m) for h in range(24) for m in (0, 5, 10, 15, 30, 40, 45, 59)]
