"""马来语朗读前把数字写成读法（D-001MC，12-30 模型调用核对）。Python 对照；App 里是 lang/ms/MsSpoken.kt，两边必须逐字一样
（python3 tests/lang/ms/ms_spoken.py --gen 生成期望值 app/src/test/resources/lang/ms/spoken_expected.json，App 单测 MsModuleTest 逐句核对）。

起因：马来语借印尼语交给 Supertonic 3 念（它没有马来语），阿拉伯数字原样给它时 40 句带数字的句子只有 10 句数字念对、
数字字符错 70%（念成一串听不懂的音）；先写成马来语读法后 37/40 句全对、错 2.2%。只影响念的声音，屏幕上的译文不变。
和印尼语（lang/id/IdSpoken）的不同：8 是 lapan、逐位念的 0 是 kosong、十亿是 bilion；马来西亚千位用逗号（25,000）、小数用点（38.5）；
RM 价格念成 ringgit（RM3.50 → tiga ringgit lima puluh sen，RM0.90 → sembilan puluh sen）；0 开头、共 9 位以上的电话整串逐位念；% → peratus；钟点 7:40 都算，7.40 只有前面是 jam/pukul 或后面是 pagi/tengah/petang/malam 才算。
"""
import json
import re
import sys
from pathlib import Path

ONES = ["sifar", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "lapan", "sembilan"]
DIGIT = ["kosong"] + ONES[1:]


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
    for div, name in ((1_000_000_000, "bilion"), (1_000_000, "juta")):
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
    return " ".join(DIGIT[int(c)] for c in s if c in "0123456789")


_HAS = re.compile(r"[0-9]")
_CLOCK_COLON = re.compile(r"(?<![0-9:.,])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![.,:]?[0-9])")
_CLOCK_DOT = re.compile(r"(?i)(?:(?<=jam )|(?<=pukul ))([01]?[0-9]|2[0-3])\.([0-5][0-9])(?![.,:]?[0-9])"
                        r"|(?<![0-9.,])([01]?[0-9]|2[0-3])\.([0-5][0-9])(?=\s*(?:pagi|tengah|petang|malam)\b)")
_RM = re.compile(r"(?i)\bRM\s?([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.([0-9]{1,2}))?(?![0-9])")
_PHONE = re.compile(r"(?<![0-9.,])0[0-9]{1,3}(?:[- ][0-9]{2,8}){1,3}(?![0-9.,]?[0-9])")
_AFTER_LETTER = re.compile(r"(?<=[A-Za-z])([0-9]+)")
_NUM = re.compile(r"(?<![0-9.,])([0-9]{1,3}(?:,[0-9]{3})+(?![0-9])|[0-9]+)(?:\.([0-9]+))?")
_PCT = re.compile(r"[ \t]*%")
_SPACES = re.compile(r" {2,}")


def _whole(s):
    if len(s) >= 9 or (len(s) > 1 and s[0] == "0"):
        return digits(s)
    return number(int(s))


def _amount(s):
    s = s.replace(",", "")
    return digits(s) if len(s) > 12 else number(int(s))


def _clock(h, mi):
    h, mi = int(h), int(mi)
    return number(h) if mi == 0 else number(h) + (" kosong " if mi < 10 else " ") + number(mi)


def verbalize(text):
    if not _HAS.search(text):
        return text
    text = _CLOCK_COLON.sub(lambda m: _clock(m.group(1), m.group(2)), text)
    text = _CLOCK_DOT.sub(lambda m: _clock(m.group(1), m.group(2)) if m.group(1) else _clock(m.group(3), m.group(4)), text)

    def rm_sub(m):
        whole = int(m.group(1).replace(",", ""))
        sen = m.group(2)
        c = int(sen if len(sen) == 2 else sen + "0") if sen else 0
        if whole == 0 and c:
            return number(c) + " sen"
        out = _amount(m.group(1)) + " ringgit"
        if c:
            out += " " + number(c) + " sen"
        return out
    text = _RM.sub(rm_sub, text)
    # 电话（0 开头、几组数字用 - 或空格隔开、共 9 位以上）整串逐位念
    text = _PHONE.sub(lambda m: digits(m.group(0)) if sum(c.isdigit() for c in m.group(0)) >= 9 else m.group(0), text)
    text = _AFTER_LETTER.sub(lambda m: " " + digits(m.group(1)), text)

    def num_sub(m):
        whole, frac = m.group(1), m.group(2)
        # 带千位分隔的数一定是数量，不是电话：直接按基数词
        w = _amount(whole) if "," in whole else _whole(whole)
        return w + (" perpuluhan " + digits(frac) if frac else "")
    text = _NUM.sub(num_sub, text)
    text = _PCT.sub(" peratus", text)
    return _SPACES.sub(" ", text).strip()


CASES = [
    "Harganya RM25.50, diskaun 10%.", "Kereta api bertolak jam 18.30 dari platform 3.", "Suhu badan 38.5 darjah.",
    "Penerbangan MH370 pukul 7:05.", "Nombor saya 0123456789.", "Tahun 2026 ada 1,250,000 orang.",
    "RM1,500 untuk 3.5 kg.", "Tiada nombor di sini.", "Bilik 1203 di tingkat 12.", "Jumlahnya RM1,500,000,000.",
    "Jam 10.00 kita jumpa di Gate A18.", "Naik bas nombor 11, 12, atau 19.", "Umurnya 100 tahun, 101, 110, 111, 999.",
    "Bayar 1000, 1001, 2000, 10000, 21500.", "Diskaun 12.5% sampai 30 haribulan.", "0 darjah.", "Pukul 23:59 dan 0:00.",
    "99999999999999 88888888888888% 7777777777777.5", "Lebih kurang 1,000,000 atau 2,000,000,000.", "Pukul 7.30 pagi, 15 minit lagi.",
    "Kita jumpa 8.15 malam nanti.", "Nasi lemak RM 8, teh tarik RM2.05, roti canai RM1.5.", "Harga RM0.90 sahaja.",
    "Saya dah tunggu 45 minit, bas 2 lambat.", "Hotel 3.5 bintang dekat Jalan 7.", "Telefon 03-2141 8888 sekarang.", "Call 012-345 6789 atau 019-8765432.", "Jam 3-4 petang, 0 5 6.",
]


def gen():
    root = Path(__file__).resolve().parents[3]
    out = root / "app/src/test/resources/lang/ms/spoken_expected.json"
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
