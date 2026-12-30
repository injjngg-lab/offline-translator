"""菲律宾语朗读前把数字写成读法（D-001IT）。Python 对照；App 里是 lang/tl/TlSpoken.kt，两边必须逐字一样
（python3 tests/lang/tl/tl_spoken.py --gen 生成期望值 app/src/test/resources/lang/tl/spoken_expected.json，App 单测 TlModuleTest 逐句核对）。

只影响念的声音，屏幕上的译文不变。为什么要有：菲律宾语用的朗读模型遇到数字整个跳过不念。规则：
- 钟点 7:40 按当地习惯用西班牙语借词念（alas-siyete kuwarenta、ala-una、alas-sais y medya）；
- 千位分隔 1,250 去掉逗号；小数 38.5 → punto + 逐位；其余数字用他加禄语本族词（dalawampu't tatlo、apat na raan）；
- 紧跟在字母后面的数字（航班号 PR358）、0 开头或 9 位以上不带分隔的数字（电话）逐位念；
- % → porsiyento；超过 999 999 999 999 逐位念。
"""
import json
import re
import sys
from pathlib import Path

ONES = ["sero", "isa", "dalawa", "tatlo", "apat", "lima", "anim", "pito", "walo", "siyam"]
TEENS = ["sampu", "labing-isa", "labindalawa", "labintatlo", "labing-apat", "labinlima", "labing-anim", "labimpito",
         "labingwalo", "labinsiyam"]
TENS = ["", "sampu", "dalawampu", "tatlumpu", "apatnapu", "limampu", "animnapu", "pitumpu", "walumpu", "siyamnapu"]
# 钟点用的西班牙语借词
ES = ["", "uno", "dos", "tres", "kuwatro", "singko", "sais", "siyete", "otso", "nuwebe", "diyes", "onse", "dose", "trese",
      "katorse", "kinse", "disisais", "disisiyete", "disiotso", "disinuwebe", "bente"]
ES_TENS = {2: "bente", 3: "trenta", 4: "kuwarenta", 5: "singkuwenta"}


def _link(word, nxt):
    """数词接“百/千/百万”：元音结尾加 -ng，n 结尾加 -g，其余用 na（apat na raan）"""
    if word[-1] in "aeiou":
        return word + "ng " + nxt
    if word[-1] == "n":
        return word + "g " + nxt
    return word + " na " + ("raan" if nxt == "daan" else nxt)


def _below100(n):
    if n < 10:
        return ONES[n]
    if n < 20:
        return TEENS[n - 10]
    t, u = divmod(n, 10)
    return TENS[t] + ("'t " + ONES[u] if u else "")


def _below1000(n):
    h, r = divmod(n, 100)
    out = []
    if h:
        out.append(_link(ONES[h], "daan"))
    if r:
        out.append(_below100(r))
    return " at ".join(out)


def number(n):
    if n == 0:
        return ONES[0]
    if n > 999_999_999_999:
        return digits(str(n))
    parts = []
    for div, name in ((1_000_000_000, "bilyon"), (1_000_000, "milyon"), (1000, "libo")):
        q = n // div % 1000
        if q:
            parts.append(_link(_below1000(q), name))
    if n % 1000:
        parts.append(_below1000(n % 1000))
    if len(parts) > 1 and " at " not in parts[-1]:
        return " ".join(parts[:-1]) + " at " + parts[-1]
    return " ".join(parts)


def digits(s):
    return " ".join(ONES[int(c)] for c in s if c in "0123456789")


def _es(n):
    """1–59 的西班牙语借词读法（钟点的分钟）"""
    if n <= 20:
        return ES[n]
    t, u = divmod(n, 10)
    if t == 2:
        return "bente " + ES[u] if u else "bente"
    return ES_TENS[t] + ("'y " + ES[u] if u else "")


def clock(h, m):
    h12 = h % 12 or 12
    head = "ala-una" if h12 == 1 else "alas-" + ES[h12]
    if m == 0:
        return head
    if m == 30:
        return head + " y medya"
    return head + " " + _es(m)


_HAS = re.compile(r"[0-9]")
# 前面已经写了 alas / ala 的（“Alas 4:00”）一起换掉，不念两遍
_CLOCK = re.compile(r"(?:(?<![A-Za-z])[Aa]las?[ -])?(?<![0-9:])(?<![0-9][.,])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![.,:]?[0-9])")
_AFTER_LETTER = re.compile(r"(?<=[A-Za-z])([0-9]+)")
_NUM = re.compile(r"(?<![0-9.,])([0-9]{1,3}(?:,[0-9]{3})+(?![0-9])|[0-9]+)(?:[.,]([0-9]+))?")
_PCT = re.compile(r"[ \t]*%")
_SPACES = re.compile(r" {2,}")


def _whole(s):
    if len(s) >= 9 or (len(s) > 1 and s[0] == "0"):
        return digits(s)
    return number(int(s))


def verbalize(text):
    if not _HAS.search(text):
        return text
    text = _CLOCK.sub(lambda m: clock(int(m.group(1)), int(m.group(2))), text)
    text = _AFTER_LETTER.sub(lambda m: " " + digits(m.group(1)), text)

    def num_sub(m):
        whole, frac = m.group(1), m.group(2)
        w = number(int(whole.replace(",", ""))) if "," in whole else _whole(whole)
        return w + (" punto " + digits(frac) if frac else "")
    text = _NUM.sub(num_sub, text)
    text = _PCT.sub(" porsiyento", text)
    return _SPACES.sub(" ", text).strip()


CASES = [
    "Ang presyo ay 1,250 pesos, may 10% discount.", "Aalis ang bus ng 7:40 sa Gate 12.", "Ang lagnat niya ay 38.5.",
    "Flight PR358 ng 6:30.", "Tawagan mo ako sa 09171234567.", "May 2350 katao noong 2026.", "Kita tayo ng 1:00, 400 lang.",
    "₱1,500.50 ang kabuuan.", "Walang numero dito.", "Kuwarto 1203 sa ika-12 palapag.", "Mga 1,000,000 o 2,000,000,000.",
    "Sakay ka ng bus 11, 12, o 19.", "Edad niya ay 100, 101, 110, 111, 999.", "Bayad 1000, 1001, 2000, 10000, 21500.",
    "12:15, 13:45, 0:05, 23:59, 9:21, 10:30.", "0 degrees.", "99999999999999 88888888888888% 7777777777777.5",
    "Alas 4:00 ng hapon, 15 minuto na lang.", "May 20, 21, 30, 44, 99 piraso.",
]


def gen():
    root = Path(__file__).resolve().parents[3]
    out = root / "app/src/test/resources/lang/tl/spoken_expected.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    rows = [{"text": t, "spoken": verbalize(t)} for t in CASES] + [{"n": n, "spoken": number(n)} for n in
            list(range(0, 131)) + [199, 200, 201, 400, 600, 900, 999, 1000, 1001, 1100, 1999, 2000, 2026, 4000, 6000, 10000, 11000,
                                   15500, 99999, 100000, 111111, 1000000, 1000001, 2500000, 999999999, 1000000000, 123456789012,
                                   999999999999, 1000000000000]] + \
           [{"h": h, "m": m, "spoken": clock(h, m)} for h in range(24) for m in (0, 1, 5, 10, 15, 20, 21, 30, 35, 45, 59)]
    out.write_text(json.dumps(rows, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(f"{len(rows)} 条 → {out.relative_to(root)}")


if __name__ == "__main__":
    if "--gen" in sys.argv:
        gen()
    else:
        for s in CASES:
            print(s, "→", verbalize(s))
