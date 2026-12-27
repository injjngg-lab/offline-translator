"""翻译前把口语里的时间、数字说法改写成阿拉伯数字（D-011L J5，App: SpokenNumbers.kt，两边逐条一致，
期望值 app/src/test/resources/spoken_numbers_expected.json 由 gen_spoken_numbers_expected.py 生成）。

为什么：时间数字用例（tests/general/cases_time.jsonl）里 1.8B 把泰语 หนึ่งทุ่มครึ่ง（晚上七点半）译成“晚上十点半”、
越南语 ba trăm năm mươi nghìn（35 万）译成“三百五万”；同一句把说法换成 19:30 / 350.000 就都译对了。
加括号注释（原说法 + 数字）反而更乱，所以直接替换；只改喂给翻译的文字，屏幕上显示的识别结果不变。

只做有把握、不会撞上普通词的几类：
- 泰语民间计时：ตีหนึ่ง～ตีห้า（凌晨 1–5 点）、หนึ่งทุ่ม～ห้าทุ่ม / ทุ่มหนึ่ง（19–23 点）、บ่ายโมง～บ่ายสี่โมง（13–16 点）、
  สี่โมงเย็น～หกโมงเย็น（16–18 点）、หกโมงเช้า～สิบเอ็ดโมงเช้า、เที่ยงวัน / เที่ยงคืน；后面跟 ครึ่ง 记 :30。
  单独的 ทุ่ม（ทุ่มเท 投入）、不带เช้า/เย็น 的“N โมง”、后面跟 ครั้ง/ที/หน（次）的 ตี（打）都不动。
- 越南语数字词：连在一起、含 mươi/trăm/nghìn/ngàn/triệu/tỷ/tỉ 至少一个、以数字词开头、至少两个词的串；
  mươi 后面的 1/5 只认 mốt/lăm（“năm mươi năm”= 五十年，后一个 năm 是“年”），mười 后面的 5 只认 lăm。
- 俄语“往前数”的钟点（H4，12-27）：полвосьмого / (в) половине восьмого = 7:30，четверть восьмого = 7:15，
  без четверти / без пяти / без десяти / без пятнадцати / без двадцати (пяти) восемь = 7:45 / 7:55 / …；
  “第八个钟头的一半”字面直译会差一小时，是学俄语的人和翻译模型都常错的地方。数字本身不改：快速档识别模型 GigaAM v4
  直接出阿拉伯数字，高质量档交 7B。只认后面紧跟钟点序数词（属格）/基数词的；“без пяти рублей”“четверть века”不动；
  “без двадцати восемь человек”这种后面跟量词/名词的不动。输出不补零、不分上下午（7:30），12 点写 12。
"""
import re

TH_NUM = {"หนึ่ง": 1, "สอง": 2, "สาม": 3, "สี่": 4, "ห้า": 5, "หก": 6, "เจ็ด": 7, "แปด": 8, "เก้า": 9, "สิบ": 10,
          "สิบเอ็ด": 11, "สิบสอง": 12}
_N = r"(สิบเอ็ด|สิบสอง|สิบ|หนึ่ง|สอง|สาม|สี่|ห้า|หก|เจ็ด|แปด|เก้า|[0-9]{1,2})"
_HALF = r"(\s?ครึ่ง)?(?!\s?\S{0,12}นาที)"   # 后面还带“几分钟”（บ่ายสามโมงสี่สิบนาที）的不改，免得变成 15:00 再加四十分


def _n(s):
    return int(s) if s.isascii() and s.isdigit() else TH_NUM[s]


def _hm(h, half):
    return f" {h:02d}:{'30' if half else '00'} "   # 两边加空格（泰文不分词，紧贴着数字模型容易读错），最后再合并多余空格


def _th(text):
    def rep(pat, f):
        nonlocal text
        text = re.sub(pat, f, text)

    # ตีหนึ่ง～ตีห้า：凌晨 1–5 点（后面跟“次”的是“打”）
    rep(r"ตี\s?" + _N + _HALF + r"(?!\s?(?:ครั้ง|ที|หน))",
        lambda m: _hm(_n(m.group(1)), m.group(2)) if 1 <= _n(m.group(1)) <= 5 else m.group(0))
    # ทุ่มหนึ่ง = 19 点
    rep(r"ทุ่มหนึ่ง" + _HALF, lambda m: _hm(19, m.group(1)))
    # หนึ่งทุ่ม～ห้าทุ่ม：19–23 点
    rep(_N + r"\s?ทุ่ม" + _HALF, lambda m: _hm(18 + _n(m.group(1)), m.group(2)) if 1 <= _n(m.group(1)) <= 5 else m.group(0))
    # บ่ายโมง = 13；บ่ายสองโมง～บ่ายสี่โมง = 14–16（“บ่ายหนึ่งโมง”也算 13）
    rep(r"บ่าย\s?(?:" + _N + r"\s?)?โมง" + _HALF,
        lambda m: _hm(12 + (_n(m.group(1)) if m.group(1) else 1), m.group(2))
        if (not m.group(1) or 1 <= _n(m.group(1)) <= 4) else m.group(0))
    # สี่โมงเย็น～หกโมงเย็น = 16–18
    rep(_N + r"\s?โมง\s?เย็น" + _HALF, lambda m: _hm(12 + _n(m.group(1)), m.group(2)) if 4 <= _n(m.group(1)) <= 6 else m.group(0))
    # หกโมงเช้า～สิบเอ็ดโมงเช้า = 6–11
    rep(_N + r"\s?โมง\s?เช้า" + _HALF, lambda m: _hm(_n(m.group(1)), m.group(2)) if 6 <= _n(m.group(1)) <= 11 else m.group(0))
    rep(r"เที่ยงคืน", lambda m: " 00:00 ")
    rep(r"เที่ยงวัน", lambda m: " 12:00 ")
    return re.sub(r" {2,}", " ", text).strip()


VI_DIGIT = {"không": 0, "một": 1, "mốt": 1, "hai": 2, "ba": 3, "bốn": 4, "tư": 4, "năm": 5, "lăm": 5, "sáu": 6, "bảy": 7,
            "tám": 8, "chín": 9}
VI_SCALE = {"nghìn": 1000, "ngàn": 1000, "triệu": 1000000, "tỷ": 1000000000, "tỉ": 1000000000}
VI_WORDS = set(VI_DIGIT) | set(VI_SCALE) | {"mười", "mươi", "trăm", "linh", "lẻ"}
_VI_TOKEN = re.compile(r"[^\W\d_]+")   # 只取字母组成的词，标点不粘在词上（“ngàn.”）


def _vi_value(ws):
    total = section = cur = 0
    for w in ws:
        if w in VI_DIGIT:
            cur = VI_DIGIT[w]
        elif w == "mười":
            section += 10
        elif w == "mươi":
            section += cur * 10
            cur = 0
        elif w == "trăm":
            section += cur * 100
            cur = 0
        elif w in VI_SCALE:
            total += (section + cur) * VI_SCALE[w]
            section = cur = 0
    return total + section + cur


def _vi_ok_next(prev, w, nxt):
    """这个词能不能接在 prev 后面，组成同一个数（nxt 是再下一个词，没有为 None）"""
    if (prev == "trăm" or prev in VI_SCALE) and w in VI_DIGIT and nxt not in ("mươi", "trăm", *VI_SCALE):
        return False   # “nghìn một đêm”= 一千……一晚；百/千后面单独的数字词口语里是省略说法（một trăm hai），有歧义，不并
    if prev == "mươi" and w in ("một", "năm", "bốn"):
        return False   # 二十以上的 1/5/4 说 mốt/lăm/tư；“năm mươi năm”= 五十年
    if prev == "mười" and w in ("năm", "mốt", "bốn"):
        return False   # 十五是 mười lăm；“mười năm”= 十年
    if prev in VI_DIGIT and w in VI_DIGIT:
        return False   # 两个数字词直接相连（“hai ba”）不是一个数
    if w in ("mốt", "lăm", "tư") and prev not in ("mươi", "mười"):
        return False
    return True


def _vi(text):
    toks = [(m.start(), m.end(), m.group(0)) for m in _VI_TOKEN.finditer(text)]
    out, last, i = [], 0, 0
    while i < len(toks):
        w = toks[i][2].lower()
        if w not in VI_DIGIT and w != "mười":
            i += 1
            continue
        j = i + 1
        while j < len(toks) and toks[j][2].lower() in VI_WORDS and _vi_ok_next(
                toks[j - 1][2].lower(), toks[j][2].lower(), toks[j + 1][2].lower() if j + 1 < len(toks) else None):
            j += 1
        ws = [t[2].lower() for t in toks[i:j]]
        while ws and ws[-1] in ("linh", "lẻ"):
            ws.pop()
            j -= 1
        if len(ws) >= 2 and any(w in ("mươi", "trăm") or w in VI_SCALE for w in ws) or (len(ws) >= 2 and ws[0] == "mười"):
            v = _vi_value(ws)
            out.append(text[last:toks[i][0]])
            out.append(f"{v:,}".replace(",", "."))
            last = toks[j - 1][1]
            i = j
        else:
            i += 1
    out.append(text[last:])
    return "".join(out)


RU_ORD = {"первого": 1, "второго": 2, "третьего": 3, "четвёртого": 4, "четвертого": 4, "пятого": 5, "шестого": 6,
          "седьмого": 7, "восьмого": 8, "девятого": 9, "десятого": 10, "одиннадцатого": 11, "двенадцатого": 12}
RU_CARD = {"час": 1, "одна": 1, "один": 1, "два": 2, "три": 3, "четыре": 4, "пять": 5, "шесть": 6, "семь": 7,
           "восемь": 8, "девять": 9, "десять": 10, "одиннадцать": 11, "двенадцать": 12}
RU_MIN = {"пяти": 5, "десяти": 10, "четверти": 15, "пятнадцати": 15, "двадцати": 20, "двадцати пяти": 25}
_RU_ORD = "(" + "|".join(sorted(RU_ORD, key=len, reverse=True)) + ")"
_RU_CARD = "(" + "|".join(sorted(RU_CARD, key=len, reverse=True)) + "|1[0-2]|[1-9])"
_RU_MIN = "(двадцати пяти|двадцати|пятнадцати|четверти|десяти|пяти)"
_RU_END = r"(?![\w-])"
# 后面跟量词/名词就不是钟点（без двадцати восемь человек、четверть восьмого века 之类）
_RU_NOT_UNIT = r"(?!\s+(?:рубл|доллар|евро|юан|тысяч|сот|процент|человек|штук|минут|секунд|метр|километр|лет|год|век|раз|дн|недел|месяц|копе|граммов|кило))"


# 分开写的“пол / половина / четверть + 序数词”后面紧跟属格名词时是“第 N 个……的一半”，不是钟点
# （половина второго урока、пол первого этажа = 一楼的地板）；连写的 полвосьмого / пол-восьмого 只能是钟点，不查这条
_RU_TIME_NEXT = {"утра", "вечера", "дня", "ночи", "она", "я", "мы", "вы", "они", "когда", "тогда", "сегодня", "завтра",
                 "вчера", "и", "а", "или", "тебя", "меня", "его", "её", "ее", "уже", "ровно", "где", "там", "тут"}
_RU_GEN_NEXT = re.compile(r"\s+([а-яё]+)", re.IGNORECASE)


def _ru_noun_next(text, end):
    m = _RU_GEN_NEXT.match(text, end)
    if not m:
        return False
    w = m.group(1).lower()
    return w not in _RU_TIME_NEXT and re.fullmatch(r"[а-яё]*(?:а|я|и|ы|ов|ей)", w) is not None


def _ru_prev(h):
    return 12 if h == 1 else h - 1


def _ru(text):
    # без четверти восемь = 7:45（先做，免得 четверти 被后面吃掉）
    text = re.sub(r"(?<![\w-])без\s+" + _RU_MIN + r"\s+" + _RU_CARD + _RU_END + _RU_NOT_UNIT,
                  lambda m: f"{_ru_prev(RU_CARD.get(m.group(2).lower()) or int(m.group(2)))}:{60 - RU_MIN[m.group(1).lower()]:02d}",
                  text, flags=re.IGNORECASE)

    def ordinal(minutes):
        def f(m):
            if m.group(1) is None and _ru_noun_next(m.string, m.end()):   # 分开写的才查后面是不是名词
                return m.group(0)
            return f"{_ru_prev(RU_ORD[m.group(2).lower()])}:{minutes}"
        return f

    # 连写 полвосьмого / пол-восьмого（第 1 组非空）；分开写 пол восьмого / (в) половине восьмого / половина восьмого
    text = re.sub(r"(?<![\w-])(?:пол(-?)(?=[а-яё])|(?:пол|половин[аеуы])\s+)" + _RU_ORD + _RU_END + _RU_NOT_UNIT,
                  ordinal("30"), text, flags=re.IGNORECASE)
    # четверть восьмого = 7:15
    text = re.sub(r"(?<![\w-])четверть()\s+" + _RU_ORD + _RU_END + _RU_NOT_UNIT,
                  lambda m: m.group(0) if _ru_noun_next(m.string, m.end()) else f"{_ru_prev(RU_ORD[m.group(2).lower()])}:15",
                  text, flags=re.IGNORECASE)
    return text


def normalize(text, lang):
    if lang == "ru":
        return _ru(text)
    if lang == "th":
        return _th(text)
    if lang == "vi":
        return _vi(text)
    return text


CASES = [
    ("th", "หนึ่งทุ่มครึ่งร้านปิดแล้ว"), ("th", "ตีสองแล้ว ยังไม่นอนอีกเหรอ"), ("th", "เจอกันตอนห้าโมงเย็นนะ"),
    ("th", "บ่ายโมงตรงเจอกัน"), ("th", "บ่ายสามโมงครึ่ง"), ("th", "สองทุ่ม"), ("th", "5 ทุ่มแล้ว"), ("th", "ทุ่มหนึ่งค่อยมา"),
    ("th", "เจ็ดโมงเช้าออกเดินทาง"), ("th", "เที่ยงคืนแล้ว"), ("th", "เที่ยงวันกินข้าว"),
    ("th", "เขาทุ่มเทมาก"), ("th", "ตีสองครั้ง"), ("th", "เจ็ดโมงเจอกัน"), ("th", "สิบทุ่ม"), ("th", "ตีเก้า"),
    ("vi", "Ba trăm năm mươi nghìn một đêm."), ("vi", "năm mươi năm rồi"), ("vi", "hai mươi mốt tuổi"), ("vi", "mười lăm phút"),
    ("vi", "mười năm trước"), ("vi", "một trăm linh năm"), ("vi", "hai triệu ba trăm nghìn đồng"), ("vi", "hai người"),
    ("vi", "trăm năm"), ("vi", "ba mươi phút nữa"), ("vi", "Một nghìn"), ("vi", "mười một giờ"), ("vi", "hai ba ngày"),
    ("en", "seven thirty"),
    ("ru", "Встретимся в полвосьмого у метро."), ("ru", "Давай в половине девятого?"), ("ru", "Уже половина первого ночи"),
    ("ru", "Поезд в четверть одиннадцатого."), ("ru", "Без четверти восемь буду дома."), ("ru", "без пяти час"),
    ("ru", "Приходи без двадцати пяти семь"), ("ru", "Самолёт без десяти 3"), ("ru", "Пол-шестого уже, вставай"),
    ("ru", "Это стоит без пяти рублей тысячу"), ("ru", "четверть века назад"), ("ru", "половина второго урока прошла"),
    ("ru", "без двадцати восемь человек"), ("ru", "Пол первого, а ты не спишь?"), ("ru", "Полвторого"),
    ("ru", "половину пятого места заняли"), ("ru", "Я приду в восемь."), ("ru", "Он полностью прав"), ("ru", "пол первого этажа мокрый"), ("ru", "Пол-восьмого вечера"),
    ("ru", "в пол восьмого утра"), ("ru", "ПОЛДЕВЯТОГО"),
]

if __name__ == "__main__":
    for lang, s in CASES:
        print(lang, s, "→", normalize(s, lang))
