"""印尼语、菲律宾语朗读前把数字写成读法（D-001IT）。Python 对照；App 里是 tts/IndonesianSpoken.kt、tts/TagalogSpoken.kt，
两边必须逐字一样（期望值由 gen_idtl_spoken_expected.py 生成，App 单测 IdTlSpokenTest 核对）。

只影响念的声音，屏幕上的译文不变。为什么要有：菲律宾语用的 MMS 朗读模型遇到数字整个跳过不念；印尼语 Supertonic 念数字常错。

规则（两种语言一样的部分）：
- 钟点 7:40 / 18.30（印尼语钟点常用句点）按钟点念；
- 千位分隔：印尼语 25.000、菲律宾语 1,250 先去掉分隔符；小数：印尼语逗号 38,5 → koma，菲律宾语句点 38.5 → punto；
- 紧跟在字母后面的数字（航班号 GA812、门牌 A18）、0 开头或 9 位以上不带分隔的数字（电话）逐位念；
- % → persen / porsiyento；其余整数按基数词，超过 999 999 999 999 逐位念。
菲律宾语钟点按当地习惯用西班牙语借词（alas-siyete kuwarenta），其余数字用他加禄语本族词（dalawampu't tatlo）。
"""
import re

# ---------------------------------------------------------------- 印尼语
ID_ONES = ["nol", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan"]


def _id_below1000(n):
    out = []
    h, r = divmod(n, 100)
    if h == 1:
        out.append("seratus")
    elif h > 1:
        out.append(ID_ONES[h] + " ratus")
    if r == 10:
        out.append("sepuluh")
    elif r == 11:
        out.append("sebelas")
    elif 12 <= r <= 19:
        out.append(ID_ONES[r - 10] + " belas")
    else:
        t, u = divmod(r, 10)
        if t == 1:
            out.append("sepuluh")
        elif t > 1:
            out.append(ID_ONES[t] + " puluh")
        if u > 0 and t != 1:
            out.append(ID_ONES[u])
    return " ".join(out)


def id_number(n):
    if n == 0:
        return ID_ONES[0]
    if n > 999_999_999_999:
        return id_digits(str(n))
    parts = []
    for div, name in ((1_000_000_000, "miliar"), (1_000_000, "juta")):
        q = n // div % 1000
        if q:
            parts.append(_id_below1000(q) + " " + name)
    q = n // 1000 % 1000
    if q == 1:
        parts.append("seribu")
    elif q:
        parts.append(_id_below1000(q) + " ribu")
    if n % 1000:
        parts.append(_id_below1000(n % 1000))
    return " ".join(parts)


def id_digits(s):
    return " ".join(ID_ONES[int(c)] for c in s if c.isdigit())


# ---------------------------------------------------------------- 菲律宾语（他加禄语）
TL_ONES = ["sero", "isa", "dalawa", "tatlo", "apat", "lima", "anim", "pito", "walo", "siyam"]
TL_TEENS = ["sampu", "labing-isa", "labindalawa", "labintatlo", "labing-apat", "labinlima", "labing-anim", "labimpito",
            "labingwalo", "labinsiyam"]
TL_TENS = ["", "sampu", "dalawampu", "tatlumpu", "apatnapu", "limampu", "animnapu", "pitumpu", "walumpu", "siyamnapu"]
# 钟点用的西班牙语借词
TL_ES = ["", "uno", "dos", "tres", "kuwatro", "singko", "sais", "siyete", "otso", "nuwebe", "diyes", "onse", "dose", "trese",
         "katorse", "kinse", "disisais", "disisiyete", "disiotso", "disinuwebe", "bente"]
TL_ES_TENS = {2: "bente", 3: "trenta", 4: "kuwarenta", 5: "singkuwenta"}


def _tl_link(word, nxt):
    """数词接“百/千/百万”：元音结尾加 -ng，n 结尾加 -g，其余用 na（apat na raan）"""
    if word[-1] in "aeiou":
        return word + "ng " + nxt
    if word[-1] == "n":
        return word + "g " + nxt
    return word + " na " + ("raan" if nxt == "daan" else nxt)


def _tl_below100(n):
    if n < 10:
        return TL_ONES[n]
    if n < 20:
        return TL_TEENS[n - 10]
    t, u = divmod(n, 10)
    return TL_TENS[t] + ("'t " + TL_ONES[u] if u else "")


def _tl_below1000(n):
    h, r = divmod(n, 100)
    out = []
    if h:
        out.append(_tl_link(TL_ONES[h], "daan"))
    if r:
        out.append(_tl_below100(r))
    return " at ".join(out)


def tl_number(n):
    if n == 0:
        return TL_ONES[0]
    if n > 999_999_999_999:
        return tl_digits(str(n))
    parts = []
    for div, name in ((1_000_000_000, "bilyon"), (1_000_000, "milyon"), (1000, "libo")):
        q = n // div % 1000
        if q:
            parts.append(_tl_link(_tl_below1000(q), name))
    if n % 1000:
        parts.append(_tl_below1000(n % 1000))
    if len(parts) > 1 and " at " not in parts[-1]:
        return " ".join(parts[:-1]) + " at " + parts[-1]
    return " ".join(parts)


def tl_digits(s):
    return " ".join(TL_ONES[int(c)] for c in s if c.isdigit())


def _tl_es(n):
    """1–59 的西班牙语借词读法（钟点的分钟）"""
    if n <= 20:
        return TL_ES[n]
    t, u = divmod(n, 10)
    if t == 2:
        return "bente " + TL_ES[u] if u else "bente"
    return TL_ES_TENS[t] + ("'y " + TL_ES[u] if u else "")


def tl_clock(h, m):
    h12 = h % 12 or 12
    head = "ala-una" if h12 == 1 else "alas-" + TL_ES[h12]
    if m == 0:
        return head
    if m == 30:
        return head + " y medya"
    return head + " " + _tl_es(m)


# ---------------------------------------------------------------- 整句
_CLOCK = r"(?<![\d:])(?<!\d[.,])([01]?\d|2[0-3])[:.]([0-5]\d)(?![.,:]?\d)"
_NUM = re.compile(r"\d+")


def _verbalize(text, lang):
    idn = lang == "id"
    number, digits = (id_number, id_digits) if idn else (tl_number, tl_digits)
    tsep = "." if idn else ","
    dword, pct = ("koma", "persen") if idn else ("punto", "porsiyento")
    if not re.search(r"\d", text):
        return text
    # 钟点：冒号两种语言都认；句点只有印尼语当钟点（18.30），前后不能再连着数字（25.000 是两万五，不是钟点）
    clock = re.compile(_CLOCK if idn else _CLOCK.replace("[:.]", ":"))

    def clock_sub(m):
        h, mi = int(m.group(1)), int(m.group(2))
        if idn:
            return id_number(h) if mi == 0 else f"{id_number(h)} {'nol ' if mi < 10 else ''}{id_number(mi)}"
        return tl_clock(h, mi)
    text = clock.sub(clock_sub, text)
    text = re.sub(r"(?<=[A-Za-z])(\d+)", lambda m: " " + digits(m.group(1)), text)   # 航班号、门牌：逐位

    def num_sub(m):
        whole, frac = m.group(1), m.group(2)
        # 带千位分隔的数（25.000 / 1,250,000）一定是数量，不是电话：直接按基数词
        w = number(int(whole.replace(tsep, ""))) if tsep in whole else _whole(whole, number, digits)
        return w + (f" {dword} {digits(frac)}" if frac else "")
    T = re.escape(tsep)   # 小数点两种写法都认（印尼语偶尔也写 3.5）
    text = re.sub(r"(?<![\d.,])(\d{1,3}(?:" + T + r"\d{3})+(?!\d)|\d+)(?:[.,](\d+))?", num_sub, text)
    text = re.sub(r"\s*%", " " + pct, text)
    return re.sub(r" {2,}", " ", text).strip()


def _whole(s, number, digits):
    if len(s) >= 9 or (len(s) > 1 and s[0] == "0"):
        return digits(s)
    return number(int(s))


def verbalize(text, lang):
    """lang：id / tl；别的语言原样返回"""
    return _verbalize(text, lang) if lang in ("id", "tl") else text


if __name__ == "__main__":
    for lg, ss in (("id", ["Harganya Rp 25.000, diskon 10%.", "Kereta berangkat jam 18.30 dari jalur 3.", "Suhunya 38,5 derajat.",
                           "Penerbangan GA812 pukul 7:05.", "Nomor saya 081234567890.", "Tahun 2026 ada 1.250.000 orang."]),
                   ("tl", ["Ang presyo ay 1,250 pesos, may 10% discount.", "Aalis ang bus ng 7:40 sa Gate 12.", "Ang lagnat niya ay 38.5.",
                           "Flight PR358 ng 6:30.", "Tawagan mo ako sa 09171234567.", "May 2350 katao noong 2026.", "Kita tayo ng 1:00, 400 lang."])):
        for s in ss:
            print(lg, s, "→", verbalize(s, lg))
