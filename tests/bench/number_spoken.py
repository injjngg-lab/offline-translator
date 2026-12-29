"""数字先写成读法再朗读（H1，D-008J）：和 App tts/NumberSpoken.kt 逐条同步（G-mirror）。

为什么：老挝语、泰语离线朗读用 MMS（按字母念），它不认识阿拉伯数字和拉丁字母，会整个跳过
（“Skip unknown character”），所以价格、钟点、电话、航班号念出来是空的。先把数字写成本语言的词再念。
规则（老挝 lo、泰 th 相同，只是词不同）：
- 钟点 7:40 → 7 ໂມງ 40 ນາທີ / 7 นาฬิกา 40 นาที（整点只念小时）。
- 日/月 28/3 → 28 ເດືອນ 3 / 28 เดือน 3。
- 小数 38.5 → 38 ຈຸດ 5（小数点后逐位）；百分号 % → ເປີເຊັນ / เปอร์เซ็นต์。
- 电话：以 0 开头的数字串、或由空格/横线连成 7 位以上的数字 → 逐位念。
- 拉丁字母（航班号、登机口）→ 字母名；字母后面 3 位以上的数字逐位念（TG123 = ທີ ຈີ ໜຶ່ງ ສອງ ສາມ），否则按整数念。
- 其余整数按基数词：21 → ຊາວເອັດ / ยี่สิบเอ็ด，个位 1 在十位以上念 ເອັດ / เอ็ด；老挝语千以上念“几百几十几 ພັນ”（20000 = ຊາວພັນ），泰语用 หมื่น/แสน。
千分位逗号先去掉；老挝/泰文数字先换成阿拉伯数字；先做 NFKC（ำ/ຳ、ໜ/ໝ 拆开，MMS 才念得出）。只影响念的声音，屏幕上的译文不变。
"""
import re
import unicodedata

_W = {
    "lo": dict(
        d=["ສູນ", "ໜຶ່ງ", "ສອງ", "ສາມ", "ສີ່", "ຫ້າ", "ຫົກ", "ເຈັດ", "ແປດ", "ເກົ້າ"],
        ten="ສິບ", twenty="ຊາວ", et="ເອັດ", hundred="ຮ້ອຍ", thousand="ພັນ", tenk=None, hundredk=None, million="ລ້ານ",
        hour="ໂມງ", minute="ນາທີ", month="ເດືອນ", point="ຈຸດ", percent="ເປີເຊັນ",
        letters=["ເອ", "ບີ", "ຊີ", "ດີ", "ອີ", "ເອັຟ", "ຈີ", "ເອັຊ", "ໄອ", "ເຈ", "ເຄ", "ແອລ", "ເອັມ", "ເອັນ", "ໂອ",
                 "ພີ", "ຄິວ", "ອາ", "ເອັສ", "ທີ", "ຢູ", "ວີ", "ດັບເບິລຢູ", "ເອັກ", "ວາຍ", "ແຊັດ"],
        # D-002LO：MMS 老挝语不认拉丁字母，译文里夹的英文词（WeChat、WiFi、Facebook……中→老挝约 2% 的句子有）整个跳过不念；
        # 常见的写成老挝语读法，不在表里的 4 个字母以上按字母念（总比没声强）；1～3 个字母照旧按编号念。只管老挝语（App: NumberSpoken.LO.words）
        words={"wechat": "ວີແຊັດ", "wifi": "ວາຍຟາຍ", "facebook": "ເຟສບຸກ", "whatsapp": "ວັອດແອັບ", "line": "ລາຍ", "tiktok": "ຕິກຕັອກ", "youtube": "ຢູທູບ", "google": "ກູໂກ", "taxi": "ແທັກຊີ", "karaoke": "ຄາລາໂອເກະ", "email": "ອີເມວ", "online": "ອອນລາຍ", "internet": "ອິນເຕີເນັດ", "check": "ເຊັກ", "out": "ເອົ້າ", "in": "ອິນ", "apple": "ແອັບເປິ້ນ", "iphone": "ໄອໂຟນ", "android": "ແອນດອຍ", "sexy": "ເຊັກຊີ", "visa": "ວີຊາ", "shopping": "ຊັອບປິ້ງ", "pizza": "ພິດຊ່າ", "menu": "ເມນູ", "grab": "ແກັບ", "loca": "ໂລກ້າ", "bluetooth": "ບລູທູດ", "selfie": "ເຊວຟີ", "video": "ວິດີໂອ", "live": "ລາຍ", "zoom": "ຊູມ", "orgasm": "ຈຸດສຸດຍອດ", "ok": "ໂອເຄ", "okay": "ໂອເຄ", "bye": "ບາຍ", "app": "ແອັບ", "sim": "ຊິມ", "bar": "ບາ", "spa": "ສະປາ", "gym": "ຍິມ", "hi": "ຮາຍ", "hello": "ເຮລໂລ", "sorry": "ຊໍລີ", "happy": "ແຮັບປີ້", "party": "ປາຕີ້", "free": "ຟລີ", "sale": "ເຊວ", "size": "ໄຊສ", "code": "ໂຄດ", "qr": "ຄິວອາ"},
    ),
    "th": dict(
        d=["ศูนย์", "หนึ่ง", "สอง", "สาม", "สี่", "ห้า", "หก", "เจ็ด", "แปด", "เก้า"],
        ten="สิบ", twenty="ยี่สิบ", et="เอ็ด", hundred="ร้อย", thousand="พัน", tenk="หมื่น", hundredk="แสน", million="ล้าน",
        hour="นาฬิกา", minute="นาที", month="เดือน", point="จุด", percent="เปอร์เซ็นต์",
        letters=["เอ", "บี", "ซี", "ดี", "อี", "เอฟ", "จี", "เอช", "ไอ", "เจ", "เค", "แอล", "เอ็ม", "เอ็น", "โอ",
                 "พี", "คิว", "อาร์", "เอส", "ที", "ยู", "วี", "ดับเบิลยู", "เอ็กซ์", "วาย", "แซด"],
    ),
}
LANGS = tuple(_W)


def _below_million(n, w):
    """1–999999 → 词（不含“零”）；个位 1 在前面有数时念 ເອັດ/เอ็ด"""
    out = []
    rest = n
    if w["tenk"] is None:          # 老挝语：千以上按“几百几十几 ພັນ”（20000 = ຊາວພັນ）
        q, rest = divmod(rest, 1000)
        if q:
            out.append(_below_million(q, w) + w["thousand"])
        places = [(100, w["hundred"])]
    else:
        places = [(100000, w["hundredk"]), (10000, w["tenk"]), (1000, w["thousand"]), (100, w["hundred"])]
    for v, word in places:
        q, rest = divmod(rest, v)
        if q:
            out.append(w["d"][q] + word)
    t, u = divmod(rest, 10)
    if t == 1:
        out.append(w["ten"])
    elif t == 2:
        out.append(w["twenty"])
    elif t > 2:
        out.append(w["d"][t] + w["ten"])
    if u:
        out.append(w["et"] if u == 1 and n > 10 else w["d"][u])
    return "".join(out)


def number(n, lang):
    """非负整数 → 老挝/泰语基数词；百万以上按“X 百万”递归"""
    w = _W[lang]
    if n == 0:
        return w["d"][0]
    if n < 1_000_000:
        return _below_million(n, w)
    hi, lo = divmod(n, 1_000_000)
    return number(hi, lang) + w["million"] + (_below_million(lo, w) if lo else "")


def _digitwise(s, lang):
    return " ".join(_W[lang]["d"][int(c)] for c in s if c.isdigit())


def _n(s, lang):
    return number(int(s), lang) if len(s) <= 12 else _digitwise(s, lang)


_LOCAL_DIGITS = str.maketrans("໐໑໒໓໔໕໖໗໘໙๐๑๒๓๔๕๖๗๘๙", "01234567890123456789")
_THOUSANDS = re.compile(r"(?<=\d),(?=\d{3}(?!\d))")
_CLOCK = re.compile(r"(?<![\d.])(\d{1,2}):(\d{2})(?!\d)")
_DATE = re.compile(r"(?<![\d./])(\d{1,2})/(\d{1,2})(?![\d/])")
_PHONE = re.compile(r"(?<![\d.])(?:0\d+(?:[ \-]\d+)*|\d+(?:[ \-]\d+)+)(?!\d|\.\d)")
_WORD = re.compile(r"(?<![A-Za-z])[A-Za-z]{2,}(?![A-Za-z])")
_CODE = re.compile(r"(?<![A-Za-z])([A-Za-z]{1,3})[ \-]?(\d*)(?![A-Za-z])")
_DECIMAL = re.compile(r"(\d+)\.(\d+)")
_PERCENT = re.compile(r"\s*%")
_INT = re.compile(r"\d+")


def verbalize(text, lang):
    if lang == "en":
        return _en(text)
    if lang == "zh":
        return _zh(text)
    if lang == "ja":
        return _ja(text)
    if lang == "ko":
        return _ko(text)
    if lang == "vi":
        return _vi(text)
    if lang not in _W:
        return text
    w = _W[lang]
    # MMS 的字表里没有合写的 ำ/ຳ 和 ໜ/ໝ（日志 Skip unknown character U+0E33/U+0EDC/U+0EDD，“ทำ”“น้ำ”“ໜຶ່ງ”“ທັງໝົດ”会丢音），
    # NFKC 把它们拆成字表里有的 ํา/ໍາ、ຫນ/ຫມ（读音不变）
    text = unicodedata.normalize("NFKC", text)
    t = text.translate(_LOCAL_DIGITS)
    if not any(c.isdigit() for c in t) and not re.search(r"[A-Za-z]", t):
        return text
    t = _THOUSANDS.sub("", t)
    t = _CLOCK.sub(lambda m: f" {_n(m[1], lang)} {w['hour']}" + ("" if m[2] == "00" else f" {_n(m[2], lang)} {w['minute']}") + " ", t)
    t = _DATE.sub(lambda m: f" {_n(m[1], lang)} {w['month']} {_n(m[2], lang)} ", t)

    def phone(m):
        s = m.group()
        dig = re.sub(r"\D", "", s)
        if s.startswith("0") and len(dig) >= 2 or len(dig) >= 7:
            return f" {_digitwise(dig, lang)} "
        return s
    t = _PHONE.sub(phone, t)

    def code(m):
        letters = " ".join(w["letters"][ord(c) - 97] for c in m[1].lower())
        num = m[2]
        if not num:
            return f" {letters} "
        return f" {letters} {_digitwise(num, lang) if len(num) >= 3 else _n(num, lang)} "
    if w.get("words"):
        def word(m):
            x = m.group().lower()
            if x in w["words"]:
                return f" {w['words'][x]} "
            if len(x) >= 4:
                return " " + " ".join(w["letters"][ord(c) - 97] for c in x) + " "
            return m.group()
        t = _WORD.sub(word, t)
    t = _CODE.sub(code, t)
    t = _DECIMAL.sub(lambda m: f"{_n(m[1], lang)} {w['point']} {_digitwise(m[2], lang)}", t)
    t = _PERCENT.sub(f" {w['percent']}", t)
    t = _INT.sub(lambda m: _n(m.group(), lang), t)
    t = unicodedata.normalize("NFKC", t)   # 写进去的读法里也有 ໜ（ໜຶ່ງ），同样拆开
    return re.sub(r"\s+([.,!?])", r"\1", re.sub(r"\s+", " ", t)).strip()


# ---------- 英语（Supertonic 3 自己念数字常丢“一千”、把年份念成两位、电话串念错） ----------
_EN_ONES = ["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"]
_EN_TENS = ["", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"]
_EN_ORD = {"one": "first", "two": "second", "three": "third", "five": "fifth", "eight": "eighth", "nine": "ninth", "twelve": "twelfth"}


def _en_below1000(n):
    out = []
    if n >= 100:
        out.append(_EN_ONES[n // 100] + " hundred")
        n %= 100
    if n >= 20:
        out.append(_EN_TENS[n // 10] + ("-" + _EN_ONES[n % 10] if n % 10 else ""))
    elif n > 0:
        out.append(_EN_ONES[n])
    return " ".join(out)


def en_number(n):
    if n == 0:
        return "zero"
    parts = []
    for v, name in ((10 ** 9, "billion"), (10 ** 6, "million"), (1000, "thousand")):
        if n >= v:
            parts.append(_en_below1000(n // v) + " " + name)
            n %= v
    if n:
        parts.append(_en_below1000(n))
    return " ".join(parts)


def _en_pair(n):
    """两位一组：5 → oh five，40 → forty，0 → hundred（只给年份/钟点用）"""
    return "oh " + _EN_ONES[n] if n < 10 else en_number(n)


def en_year(n):
    """1999 → nineteen ninety-nine；2000–2009 → two thousand five；2023 → twenty twenty-three"""
    hi, lo = divmod(n, 100)
    if 2000 <= n <= 2009:
        return "two thousand" + (" " + _EN_ONES[lo] if lo else "")
    return en_number(hi) + (" hundred" if lo == 0 else " " + _en_pair(lo))


def en_ordinal(n):
    w = en_number(n)
    head, sep, last = w.rpartition(" ") if "-" not in w.rsplit(" ", 1)[-1] else w.rpartition("-")
    if last in _EN_ORD:
        last = _EN_ORD[last]
    elif last.endswith("y"):
        last = last[:-1] + "ieth"
    else:
        last += "th"
    return head + sep + last


def _en_digits(s):
    return " ".join(_EN_ONES[int(c)] for c in s if c.isdigit())


_EN_LETTERS = re.compile(r"(?<![A-Za-z])([A-Z]{1,3})(\d{3,})(?![\dA-Za-z])")
_EN_CLOCK = re.compile(r"(?<![\d.])(\d{1,2}):(\d{2})(?!\d)(\s*(?:[ap]\.?m\.?)?)", re.I)
_EN_ORDINAL = re.compile(r"(?<![\d.])(\d+)(?:st|nd|rd|th)\b")
# 年份念法只在“in/since/year/from…”后面用（价格、房号、距离照常按整数念）
_EN_YEAR = re.compile(r"(?i)\b(in|since|year|from|until|till|by|before|after|around|of|born|back to)(\s+)(1[1-9]\d\d|20\d\d)\b(?![.,]\d|\s*%)")


def _en(text):
    if not any(c.isdigit() for c in text):
        return text
    t = _THOUSANDS.sub("", text)
    # 钟点：1:00 → one o'clock；9:05 → nine oh five；11:40 → eleven forty
    t = _EN_CLOCK.sub(lambda m: en_number(int(m[1])) + (" o'clock" if m[2] == "00" and not m[3].strip() else
                                                         "" if m[2] == "00" else " " + _en_pair(int(m[2]))) + m[3], t)
    # 电话：0 开头、或空格/横线连成 7 位以上 → 逐位
    def phone(m):
        dig = re.sub(r"\D", "", m.group())
        return _en_digits(dig) if (m.group().startswith("0") and len(dig) >= 3) or len(dig) >= 7 else m.group()
    t = _PHONE.sub(phone, t)
    # 航班号/型号：字母后跟 3 位以上数字 → 字母照写、数字逐位（RA164 → RA one six four）
    t = _EN_LETTERS.sub(lambda m: " ".join(m[1]) + " " + _en_digits(m[2]), t)
    t = _EN_ORDINAL.sub(lambda m: en_ordinal(int(m[1])), t)
    t = _EN_YEAR.sub(lambda m: m[1] + m[2] + en_year(int(m[3])), t)
    t = re.sub(r"(?<=[A-Za-z])(?=\d)", " ", t)       # B31 → B thirty-one
    t = _DECIMAL.sub(lambda m: f"{en_number(int(m[1])) if len(m[1]) <= 12 else _en_digits(m[1])} point {_en_digits(m[2])}", t)
    t = re.sub(r"(\d+)\s*%", lambda m: m[1] + " percent", t)
    t = _INT.sub(lambda m: en_number(int(m.group())) if len(m.group()) <= 12 else _en_digits(m.group()), t)
    return t


# ---------- 中文（Matcha zh-en：数字由自带规则念，没问题；拉丁字母和 % 会被整个跳过） ----------
_ZH_LETTER = {"A": "诶", "B": "比", "C": "西", "D": "迪", "E": "伊", "F": "艾弗", "G": "吉", "H": "艾尺", "I": "艾", "J": "杰",
              "K": "开", "L": "艾勒", "M": "艾姆", "N": "恩", "O": "欧", "P": "皮", "Q": "丘", "R": "阿尔", "S": "艾斯", "T": "提",
              "U": "优", "V": "维", "W": "达不溜", "X": "艾克斯", "Y": "歪", "Z": "贼"}
# 只换“像编号的”字母：全大写 1–4 个、或紧挨着数字的（CA123、B12、5G）；普通英文单词不动
_ZH_CODE = re.compile(r"(?<![A-Za-z])(?:[A-Z]{1,4}(?![a-z])|[A-Za-z]{1,3}(?=\d)|(?<=\d)[A-Za-z]{1,2})(?![A-Za-z])")


def _zh(text):
    t = re.sub(r"(\d+(?:\.\d+)?)\s*[%％]", r"百分之\1", text)
    t = _ZH_CODE.sub(lambda m: "".join(_ZH_LETTER[c] for c in m.group().upper()), t)
    return t


# ---------- 日语（Supertonic 3 念阿拉伯数字几乎每句出错：2847 → 287、50% → 5アセント）→ 写成假名读法 ----------
_JA_D = ["ゼロ", "いち", "に", "さん", "よん", "ご", "ろく", "なな", "はち", "きゅう"]
_JA_100 = {1: "ひゃく", 3: "さんびゃく", 6: "ろっぴゃく", 8: "はっぴゃく"}
_JA_1000 = {1: "せん", 3: "さんぜん", 8: "はっせん"}


def _ja_below10000(n):
    out = ""
    k, n = divmod(n, 1000)
    if k:
        out += _JA_1000.get(k, _JA_D[k] + "せん")
    h, n = divmod(n, 100)
    if h:
        out += _JA_100.get(h, _JA_D[h] + "ひゃく")
    t, u = divmod(n, 10)
    if t:
        out += ("" if t == 1 else _JA_D[t]) + "じゅう"
    if u:
        out += _JA_D[u]
    return out


def ja_number(n):
    if n == 0:
        return "ゼロ"
    out = ""
    for v, name in ((10 ** 12, "ちょう"), (10 ** 8, "おく"), (10 ** 4, "まん")):
        q, n = divmod(n, v)
        if q:
            out += ("いち" if q == 1 else _ja_below10000(q)) + name
    return out + (_ja_below10000(n) if n else "")


_JA_HOUR = {4: "よ", 7: "しち", 9: "く"}
_JA_MONTH = {4: "し", 7: "しち", 9: "く"}
_JA_DAY = {1: "ついたち", 2: "ふつか", 3: "みっか", 4: "よっか", 5: "いつか", 6: "むいか", 7: "なのか", 8: "ようか", 9: "ここのか",
           10: "とおか", 14: "じゅうよっか", 20: "はつか", 24: "にじゅうよっか"}
_JA_FUN = {1: "いっぷん", 3: "さんぷん", 4: "よんぷん", 6: "ろっぷん", 8: "はっぷん"}


def _ja_minute(m):
    t, u = divmod(m, 10)
    head = (("" if t == 1 else _JA_D[t]) + "じゅう") if t else ""
    if u == 0:
        return ("" if t <= 1 else _JA_D[t]) + "じゅっぷん" if t else "ゼロふん"
    return head + _JA_FUN.get(u, _JA_D[u] + "ふん")


def _ja_digits(s):
    return "".join(_JA_D[int(c)] for c in s if c.isdigit())


def _ja_n(s):
    return ja_number(int(s)) if len(s) <= 12 else _ja_digits(s)


def _ja(text):
    if not any(c.isdigit() for c in text):
        return text
    t = unicodedata.normalize("NFKC", text)
    t = _THOUSANDS.sub("", t)
    t = re.sub(r"(\d{1,2})時(\d{1,2})分", lambda m: _JA_HOUR.get(int(m[1]), ja_number(int(m[1]))) + "じ" + _ja_minute(int(m[2])), t)
    t = re.sub(r"(?<![\d.])(\d{1,2}):(\d{2})(?!\d)", lambda m: _JA_HOUR.get(int(m[1]), ja_number(int(m[1]))) + "じ" +
               ("" if m[2] == "00" else _ja_minute(int(m[2]))), t)
    t = re.sub(r"(\d{1,2})時", lambda m: _JA_HOUR.get(int(m[1]), ja_number(int(m[1]))) + "じ", t)
    t = re.sub(r"(\d{1,2})分", lambda m: _ja_minute(int(m[1])), t)
    t = re.sub(r"(\d{1,2})月", lambda m: _JA_MONTH.get(int(m[1]), ja_number(int(m[1]))) + "がつ", t)
    t = re.sub(r"(\d{1,2})日", lambda m: _JA_DAY.get(int(m[1]), ja_number(int(m[1])) + "にち"), t)

    def phone(m):
        groups = re.split(r"[ \-]", m.group())
        dig = "".join(groups)
        if (dig.startswith("0") and len(dig) >= 3) or len(dig) >= 7:
            return "の".join(_ja_digits(g) for g in groups if g)
        return m.group()
    t = _PHONE.sub(phone, t)
    t = re.sub(r"(?<=[A-Za-z])(\d{3,})", lambda m: _ja_digits(m[1]), t)          # AU525 → AU ごにご
    t = re.sub(r"(\d+)\.(\d+)", lambda m: _ja_n(m[1]) + "てん" + _ja_digits(m[2]), t)
    t = re.sub(r"(\d+)\s*[%％]", lambda m: _ja_n(m[1]) + "パーセント", t)
    t = _INT.sub(lambda m: _ja_n(m.group()), t)
    return t


# ---------- 韩语：汉字词数字（원/층/호/분/퍼센트…）+ 固有词数字（시/장/명/개/살… 99 以内） ----------
_KO_D = ["영", "일", "이", "삼", "사", "오", "육", "칠", "팔", "구"]
_KO_PHONE_D = ["공"] + _KO_D[1:]
_KO_NATIVE_1 = ["", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉"]
_KO_NATIVE_10 = ["", "열", "스물", "서른", "마흔", "쉰", "예순", "일흔", "여든", "아흔"]
_KO_NATIVE_COUNTERS = ("시간", "시", "장", "명", "개", "살", "잔", "병", "마리", "권", "대", "사람")


def _ko_below10000(n):
    out = ""
    for v, name in ((1000, "천"), (100, "백"), (10, "십")):
        q, n = divmod(n, v)
        if q:
            out += ("" if q == 1 else _KO_D[q]) + name
    return out + (_KO_D[n] if n else "")


def ko_number(n):
    if n == 0:
        return "영"
    out = ""
    for v, name in ((10 ** 12, "조"), (10 ** 8, "억"), (10 ** 4, "만")):
        q, n = divmod(n, v)
        if q:
            out += ("" if q == 1 and v == 10 ** 4 else _ko_below10000(q)) + name + " "
    return (out + (_ko_below10000(n) if n else "")).strip()


def ko_native(n):
    """1–99 固有词，接量词：20 → 스무"""
    t, u = divmod(n, 10)
    if n == 20:
        return "스무"
    return _KO_NATIVE_10[t] + _KO_NATIVE_1[u]


def _ko_digits(s, d=_KO_D):
    return "".join(d[int(c)] for c in s if c.isdigit())


def _ko_n(s):
    return ko_number(int(s)) if len(s) <= 12 else _ko_digits(s)


def _ko(text):
    if not any(c.isdigit() for c in text):
        return text
    t = unicodedata.normalize("NFKC", text)
    t = _THOUSANDS.sub("", t)
    t = re.sub(r"(?<![\d.])(\d{1,2}):(\d{2})(?!\d)", lambda m: ko_native(int(m[1])) + " 시" +
               ("" if m[2] == "00" else " " + ko_number(int(m[2])) + " 분"), t)
    t = re.sub(r"(?<![\d.])(6|10)(\s*)월", lambda m: ("유월" if m[1] == "6" else "시월"), t)

    def phone(m):
        groups = re.split(r"[ \-]", m.group())
        dig = "".join(groups)
        if (dig.startswith("0") and len(dig) >= 3) or len(dig) >= 7:
            return " ".join(_ko_digits(g, _KO_PHONE_D) for g in groups if g)
        return m.group()
    t = _PHONE.sub(phone, t)
    t = re.sub(r"(?<=[A-Za-z])(\d{3,})", lambda m: " " + _ko_digits(m[1]), t)
    t = re.sub(r"(?<![\d.])(\d{1,2})(\s*)(" + "|".join(_KO_NATIVE_COUNTERS) + ")",
               lambda m: (ko_native(int(m[1])) if 0 < int(m[1]) < 100 else ko_number(int(m[1]))) + " " + m[3], t)
    t = re.sub(r"(\d+)\.(\d+)", lambda m: _ko_n(m[1]) + " 점 " + _ko_digits(m[2]), t)
    t = re.sub(r"(\d+)\s*[%％]", lambda m: _ko_n(m[1]) + " 퍼센트", t)
    t = _INT.sub(lambda m: _ko_n(m.group()), t)
    return t


# ---------- 越南语（Supertonic 3 念数字常丢位、年份念乱）：mốt/lăm/linh 规则 ----------
_VI_D = ["không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín"]


def _vi_below1000(n, full):
    """full=True：前面还有更高位，百位为 0 也念“không trăm”、十位为 0 念“linh”"""
    h, r = divmod(n, 100)
    t, u = divmod(r, 10)
    out = []
    if h or full:
        out.append(_VI_D[h] + " trăm")
    if t == 0:
        if u:
            out.append(("linh " if (h or full) else "") + _VI_D[u])
    else:
        out.append("mười" if t == 1 else _VI_D[t] + " mươi")
        if u == 1 and t > 1:
            out.append("mốt")
        elif u == 5:
            out.append("lăm")
        elif u:
            out.append(_VI_D[u])
    return " ".join(out)


def vi_number(n):
    if n == 0:
        return "không"
    parts, higher = [], False
    for v, name in ((10 ** 9, "tỷ"), (10 ** 6, "triệu"), (1000, "nghìn"), (1, "")):
        q, n = divmod(n, v)
        if q:
            parts.append((_vi_below1000(q, higher) + (" " + name if name else "")).strip())
            higher = True
        elif higher and v == 1 and n == 0:
            pass
    return " ".join(parts)


def _vi_digits(s):
    return " ".join(_VI_D[int(c)] for c in s if c.isdigit())


def _vi_n(s):
    return vi_number(int(s)) if len(s) <= 12 else _vi_digits(s)


def _vi(text):
    if not any(c.isdigit() for c in text):
        return text
    t = unicodedata.normalize("NFC", text)
    t = re.sub(r"(?<![\d.,])(\d{1,2}):(\d{2})(?!\d)", lambda m: vi_number(int(m[1])) + " giờ" +
               ("" if m[2] == "00" else " " + vi_number(int(m[2])) + " phút"), t)
    t = re.sub(r"(?<![\d./])(\d{1,2})/(\d{1,2})(?![\d/])", lambda m: vi_number(int(m[1])) + " tháng " + vi_number(int(m[2])), t)

    def phone(m):
        groups = re.split(r"[ \-]", m.group())
        dig = "".join(groups)
        if (dig.startswith("0") and len(dig) >= 3) or len(dig) >= 7:
            return ", ".join(_vi_digits(g) for g in groups if g)
        return m.group()
    t = _PHONE.sub(phone, t)
    t = re.sub(r"(?<=[A-Za-z])(\d{3,})", lambda m: " " + _vi_digits(m[1]), t)
    t = re.sub(r"(?<=[A-Za-z])(?=\d)", " ", t)
    # 越南语千分位是点（1.250.000）；英文写法的逗号千分位也认；剩下的点/逗号是小数（phẩy）
    t = re.sub(r"(?<![\d.,])\d{1,3}(?:\.\d{3})+(?![\d,]|\.\d)", lambda m: m.group().replace(".", ""), t)
    t = _THOUSANDS.sub("", t)
    t = re.sub(r"(\d+)[.,](\d+)", lambda m: _vi_n(m[1]) + " phẩy " +
               (vi_number(int(m[2])) if len(m[2]) <= 2 and not m[2].startswith("0") else _vi_digits(m[2])), t)
    t = re.sub(r"(\d+)\s*[%％]", lambda m: _vi_n(m[1]) + " phần trăm", t)
    t = _INT.sub(lambda m: _vi_n(m.group()), t)
    return t


if __name__ == "__main__":
    import sys
    lang = sys.argv[1]
    for line in sys.stdin:
        print(verbalize(line.rstrip("\n"), lang))
