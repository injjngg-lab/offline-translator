"""印尼语朗读前把数字写成读法（D-001IT）。Python 对照；App 里是 lang/id/IdSpoken.kt，两边必须逐字一样
（python3 tests/lang/id/id_spoken.py --gen 生成期望值 app/src/test/resources/lang/id/spoken_expected.json，App 单测 IdModuleTest 逐句核对）。

只影响念的声音，屏幕上的译文不变。规则：
- 钟点 7:40 / 18.30（印尼语钟点常用句点）按钟点念，前后还连着数字的不算（25.000 是两万五）；
- 千位分隔 25.000 / 1.250.000 去掉分隔符按基数词；小数 38,5（偶尔写 3.5）→ koma + 逐位；
- 紧跟在字母后面的数字（航班号 GA812、门牌 A18）、0 开头或 9 位以上不带分隔的数字（电话）逐位念；
- % → persen；超过 999 999 999 999 逐位念。
"""
import json
import re
import sys
from pathlib import Path

ONES = ["nol", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan"]


def _below1000(n):
    out = []
    h, r = divmod(n, 100)
    if h == 1:
        out.append("seratus")
    elif h > 1:
        out.append(ONES[h] + " ratus")
    if r == 10:
        out.append("sepuluh")
    elif r == 11:
        out.append("sebelas")
    elif 12 <= r <= 19:
        out.append(ONES[r - 10] + " belas")
    else:
        t, u = divmod(r, 10)
        if t > 1:
            out.append(ONES[t] + " puluh")
        if u > 0:
            out.append(ONES[u])
    return " ".join(out)


def number(n):
    if n == 0:
        return ONES[0]
    if n > 999_999_999_999:
        return digits(str(n))
    parts = []
    for div, name in ((1_000_000_000, "miliar"), (1_000_000, "juta")):
        q = n // div % 1000
        if q:
            parts.append(_below1000(q) + " " + name)
    q = n // 1000 % 1000
    if q == 1:
        parts.append("seribu")
    elif q:
        parts.append(_below1000(q) + " ribu")
    if n % 1000:
        parts.append(_below1000(n % 1000))
    return " ".join(parts)


def digits(s):
    return " ".join(ONES[int(c)] for c in s if c in "0123456789")


_HAS = re.compile(r"[0-9]")
_CLOCK = re.compile(r"(?<![0-9:])(?<![0-9][.,])([01]?[0-9]|2[0-3])[:.]([0-5][0-9])(?![.,:]?[0-9])")
_AFTER_LETTER = re.compile(r"(?<=[A-Za-z])([0-9]+)")
_NUM = re.compile(r"(?<![0-9.,])([0-9]{1,3}(?:\.[0-9]{3})+(?![0-9])|[0-9]+)(?:[.,]([0-9]+))?")
_PCT = re.compile(r"[ \t]*%")
_SPACES = re.compile(r" {2,}")


def _whole(s):
    if len(s) >= 9 or (len(s) > 1 and s[0] == "0"):
        return digits(s)
    return number(int(s))


def verbalize(text):
    if not _HAS.search(text):
        return text

    def clock_sub(m):
        h, mi = int(m.group(1)), int(m.group(2))
        return number(h) if mi == 0 else number(h) + (" nol " if mi < 10 else " ") + number(mi)
    text = _CLOCK.sub(clock_sub, text)
    text = _AFTER_LETTER.sub(lambda m: " " + digits(m.group(1)), text)

    def num_sub(m):
        whole, frac = m.group(1), m.group(2)
        # 带千位分隔的数一定是数量，不是电话：直接按基数词
        w = number(int(whole.replace(".", ""))) if "." in whole else _whole(whole)
        return w + (" koma " + digits(frac) if frac else "")
    text = _NUM.sub(num_sub, text)
    text = _PCT.sub(" persen", text)
    return _SPACES.sub(" ", text).strip()


CASES = [
    "Harganya Rp 25.000, diskon 10%.", "Kereta berangkat jam 18.30 dari jalur 3.", "Suhunya 38,5 derajat.",
    "Penerbangan GA812 pukul 7:05.", "Nomor saya 081234567890.", "Tahun 2026 ada 1.250.000 orang.",
    "Rp 25.000 jam 9.05, 3.5 kg.", "Tidak ada angka di sini.", "Kamar 1203 di lantai 12.", "Totalnya Rp 1.500.000.000.",
    "Jam 10.00 kita ketemu di Gate A18.", "Naik bus nomor 11, 12, atau 19.", "Umurnya 100 tahun, 101, 110, 111, 999.",
    "Bayar 1000, 1001, 2000, 10000, 21500.", "Diskon 12,5% sampai tanggal 30.", "0 derajat.", "Jam 23:59 dan 0:00.",
    "99999999999999 88888888888888% 7777777777777,5", "Sekitar 1.000.000 atau 2.000.000.000.", "Pukul 7.30 pagi, 15 menit lagi.",
]


def gen():
    root = Path(__file__).resolve().parents[3]
    out = root / "app/src/test/resources/lang/id/spoken_expected.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    rows = [{"text": t, "spoken": verbalize(t)} for t in CASES] + [{"n": n, "spoken": number(n)} for n in
            list(range(0, 131)) + [199, 200, 201, 999, 1000, 1001, 1100, 1999, 2000, 2026, 10000, 11000, 15500, 99999, 100000,
                                   111111, 1000000, 1000001, 2500000, 999999999, 1000000000, 123456789012, 999999999999, 1000000000000]]
    out.write_text(json.dumps(rows, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(f"{len(rows)} 条 → {out.relative_to(root)}")


if __name__ == "__main__":
    if "--gen" in sys.argv:
        gen()
    else:
        for s in CASES:
            print(s, "→", verbalize(s))
