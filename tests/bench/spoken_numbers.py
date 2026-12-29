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
    if prev == "mươi" and w in ("một", "năm"):
        return False   # 二十以上的 1/5 说 mốt/lăm；“năm mươi năm”= 五十年。4 两种说法都有（hai mươi bốn / hai mươi tư）
    if prev == "mười" and w in ("năm", "mốt"):
        return False   # 十五是 mười lăm；“mười năm”= 十年。十四只有 mười bốn 一种说法
    if prev in VI_DIGIT and w in VI_DIGIT:
        return False   # 两个数字词直接相连（“hai ba”）不是一个数
    if w in ("mốt", "lăm", "tư") and prev not in ("mươi", "mười"):
        return False
    return True


VI_PLAIN = {k: v for k, v in VI_DIGIT.items() if k not in ("mốt", "lăm", "tư")}   # 一个一个报数字时用的词
VI_AFTER = ("mươi", "trăm", "mười", *VI_SCALE)   # 数字词后面跟着这些，说明它属于一个“几十几百”的数，不是报号码
VI_CODE_BEFORE = {"số", "phòng", "mã", "thoại", "khoản"}   # 号码、房号、代码、电话、账号：后面三个以上数字词就是一串号


def _vi_digits(low, i):
    """从第 i 个词起一个一个报的数字串（电话、房号）：返回 (结束位置, 数字串)；不是就 (i, "")。
    整串至少 8 个词，或以 không 开头至少 4 个，或紧跟在 số/phòng/mã/thoại/khoản 后面至少 3 个才算——
    “hai ba ngày”（两三天）、“một hai ba”（数数）不动。号码里的 lẻ/linh 是 0（phòng ba lẻ năm = 305），只在有前面那几个词时认。"""
    coded = i > 0 and low[i - 1] in VI_CODE_BEFORE
    j, ds = i, []
    while j < len(low):
        w = low[j]
        if w in VI_PLAIN:
            ds.append(str(VI_PLAIN[w]))
        elif coded and ds and w in ("lẻ", "linh") and j + 1 < len(low) and low[j + 1] in VI_PLAIN:
            ds.append("0")
        else:
            break
        j += 1
    if j < len(low) and low[j] in VI_AFTER and ds:   # “… hai trăm”：最后一个数字词是后面那个数的开头
        j -= 1
        ds.pop()
    n = len(ds)
    if n >= 8 or (n >= 4 and ds[0] == "0") or (coded and n >= 3):
        return j, "".join(ds)
    return i, ""


def _vi_year(low, i):
    """“năm” 后面按位报的年份：năm hai không hai lăm = năm 2025，năm hai nghìn hai ba = năm 2023，sinh năm chín tám = sinh năm 98。返回 (结束位置, 年份)。"""
    if low[i] != "năm":
        return i, ""
    nx = low[i + 1:i + 6]
    if len(nx) >= 4 and (nx[0], nx[1]) in (("một", "chín"), ("hai", "không")) and nx[2] in VI_PLAIN and nx[3] in VI_DIGIT \
            and (len(nx) < 5 or (nx[4] not in VI_WORDS)):
        return i + 5, "".join(str(VI_DIGIT[w]) for w in nx[:4])
    if len(nx) >= 4 and nx[:2] == ["hai", "nghìn"] and nx[2] in ("không", "một", "hai", "ba") and nx[3] in VI_DIGIT \
            and (len(nx) < 5 or nx[4] not in VI_WORDS):   # năm hai nghìn hai ba = năm 2023（口语省掉“mươi”）
        return i + 5, "20" + "".join(str(VI_DIGIT[w]) for w in nx[2:4])
    if i > 0 and low[i - 1] == "sinh" and len(nx) >= 2 and nx[0] in VI_PLAIN and nx[1] in VI_DIGIT \
            and (len(nx) < 3 or nx[2] not in VI_WORDS):
        return i + 3, "".join(str(VI_DIGIT[w]) for w in nx[:2])
    return i, ""


def _vi(text):
    toks = [(m.start(), m.end(), m.group(0)) for m in _VI_TOKEN.finditer(text)]
    low = [t[2].lower() for t in toks]
    out, last, i = [], 0, 0
    while i < len(toks):
        w = low[i]
        if w not in VI_DIGIT and w != "mười":
            i += 1
            continue
        j, year = _vi_year(low, i)
        if year:   # “năm” 这个词留着，只换后面的数字
            out.append(text[last:toks[i + 1][0]])
            out.append(year)
            last = toks[j - 1][1]
            i = j
            continue
        j, digits = _vi_digits(low, i)
        if digits:
            out.append(text[last:toks[i][0]])
            out.append(digits)
            last = toks[j - 1][1]
            i = j
            continue
        j = i + 1
        while j < len(toks) and low[j] in VI_WORDS and _vi_ok_next(low[j - 1], low[j], low[j + 1] if j + 1 < len(toks) else None):
            j += 1
        ws = low[i:j]
        while ws and ws[-1] in ("linh", "lẻ"):
            ws.pop()
            j -= 1
        if len(ws) >= 2 and any(w in ("mươi", "trăm") or w in VI_SCALE for w in ws) or (len(ws) >= 2 and ws[0] == "mười"):
            v = _vi_value(ws)
            unit = 100 if ws[-1] == "trăm" else VI_SCALE.get(ws[-1], 0)
            if unit and j < len(toks) and low[j] == "rưỡi":   # một triệu rưỡi = 1.500.000（“一百万半”小模型会译成“一个月半”）
                v += unit // 2
                j += 1
            is_year = i > 0 and low[i - 1] == "năm" and 1900 <= v <= 2099   # 年份不加千位点：năm 2025，不是 2.025
            out.append(text[last:toks[i][0]])
            out.append(str(v) if is_year else f"{v:,}".replace(",", "."))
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


# ---------------------------------------------------------------- 韩语（B2，12-27）
# 快模型把 칠백이 호 译成“七百号”、만 이천 원 译成“两千韩元”、여덟 시 오 분 译成“八点五十分”（tests/general/cases_spoken_num.jsonl，30 句错 7 句）。
# 只改：①汉字词数字串（含 십/백/천/만/억 至少一个、或两个以上字）后面紧跟（可隔一个空格）计量词；②单个汉字词数字 + 空格 + 计量词（이 分 除外：“이 분”= 这位）；
# ③固有词钟点 한/두/세/…/열두 + 空格 + 시。前面必须是开头或空格（不拆词）。
KO_DIGIT = {"일": 1, "이": 2, "삼": 3, "사": 4, "오": 5, "육": 6, "칠": 7, "팔": 8, "구": 9, "공": 0}
KO_SMALL = {"십": 10, "백": 100, "천": 1000}
KO_BIG = {"만": 10000, "억": 100000000}
KO_UNIT = ("원", "번", "호", "년", "분", "층", "일", "월", "초", "달러", "미터", "킬로", "퍼센트", "개월", "주", "인분", "세", "호선", "번째", "등")
KO_NATIVE_H = {"한": 1, "두": 2, "세": 3, "네": 4, "다섯": 5, "여섯": 6, "일곱": 7, "여덟": 8, "아홉": 9, "열": 10, "열한": 11, "열두": 12}
_KO_NUM = r"(?:[일삼사오육칠팔구](?: (?=[십백천만억]))?|이|[십백천] ?|만 ?|억 ?)+"   # “삼 만원”“천오백 팔 호”中间带空格也连成一个数（“이 만원”的이是“这”，不连）
_KO_UNIT = "(?:" + "|".join(sorted(KO_UNIT, key=len, reverse=True)) + ")"
_KO_RE = re.compile(r"(?<![가-힣0-9])(" + _KO_NUM + r") ?(" + _KO_UNIT + r")")
_KO_H = re.compile(r"(?<![가-힣])(" + "|".join(sorted(KO_NATIVE_H, key=len, reverse=True)) + r") 시(?!간|장|청|작|험|계|골|내|민|설|기|절|합|인|각|점|키|켜|도|선|대|원|체|외|즌|트|스|리|드|즈|킨)")


def _ko_value(t):
    t = t.replace(" ", "")
    total = section = cur = 0
    for ch in t:
        if ch in KO_DIGIT:
            cur = KO_DIGIT[ch]
        elif ch in KO_SMALL:
            section += (cur or 1) * KO_SMALL[ch]
            cur = 0
        elif ch in KO_BIG:
            total += ((section + cur) or 1) * KO_BIG[ch]
            section = cur = 0
    return total + section + cur


def _ko_num(m):
    if re.search(r"[0-9] ?$", m.string[:m.start()]):
        return m.group(0)   # “3 만원”：前面已是阿拉伯数字，不再改
    num, unit = m.group(1), m.group(2)
    core = num.replace(" ", "")
    if core in KO_SMALL or core in KO_BIG:
        if " " not in m.group(0) and unit in ("호", "세", "번째", "등"):
            return m.group(0)   # 백호（白虎）、만세（万岁）不是数字
    multi = len(core) >= 2 or core in KO_SMALL or core in KO_BIG
    if not multi:
        # 单个数字字：要和计量词隔空格（“오 분”），“이 분”是“这位”，“이 일/사 일”也太常见（这件事/买），不改
        if " " not in m.group(0) or core == "이" or (unit in ("일", "주", "세", "등") and core in ("이", "사", "오", "구")):
            return m.group(0)
    if all(c in KO_DIGIT for c in core) and len(core) >= 2 and unit not in ("번", "호", "호선"):
        return m.group(0)   # 两个以上纯数字字连读只在号码里（공일공），别的地方多半是词
    return f"{_ko_value(core)}{unit}"


def _ko(text):
    text = _KO_RE.sub(_ko_num, text)
    text = _KO_H.sub(lambda m: f"{KO_NATIVE_H[m.group(1)]}시", text)
    return text


# ---------------------------------------------------------------- 日语（B2）
# 快模型把 九時十分 译成“九点刚好”、八時五分 译成“八点五十分”、七百二号室 译成“七百二号”。只改：①钟点 N時（M分 / 半）；
# ②两个字以上的汉字数字（含十百千万或〇）后面紧跟计量词；③三个以上连着的单个数字字（二〇二六、〇九〇）。“十分”（足够）、“一番”“一人”这类不动。
JA_DIGIT = {"〇": 0, "零": 0, "一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9}
JA_SMALL = {"十": 10, "百": 100, "千": 1000}
JA_BIG = {"万": 10000, "億": 100000000}
JA_UNIT = ("円", "号室", "号", "番線", "番", "階", "年", "歳", "人", "回", "分", "秒", "メートル", "キロ", "ドル", "ページ", "枚", "杯", "個",
           "本", "台", "泊", "日間", "日", "月", "パーセント", "%", "ヶ月", "か月", "カ月", "週間", "時間", "度", "グラム", "cm", "km")
_JN = "〇零一二三四五六七八九十百千万億"
_JA_UNIT = "(?:" + "|".join(sorted(JA_UNIT, key=len, reverse=True)) + ")"
_JA_TIME = re.compile(r"(?<![" + _JN + r"0-9０-９何数])([〇一二三四五六七八九十]{1,3})時(?!間)(?:([〇一二三四五六七八九十]{1,3})分|(半))?")   # N時間 是时长，归下面的多位数规则（一時間、二時間 不动）
_JA_NUM = re.compile(r"(?<![" + _JN + r"0-9０-９何数])([" + _JN + r"]{2,})(?=" + _JA_UNIT + r")")
_JA_SEQ = re.compile(r"(?<![" + _JN + r"])([〇一二三四五六七八九]{3,})(?![" + _JN + r"])")


def _ja_value(t):
    if all(c in JA_DIGIT for c in t):
        return int("".join(str(JA_DIGIT[c]) for c in t))
    total = section = cur = 0
    for ch in t:
        if ch in JA_DIGIT:
            cur = cur * 10 + JA_DIGIT[ch] if cur else JA_DIGIT[ch]
        elif ch in JA_SMALL:
            section += (cur or 1) * JA_SMALL[ch]
            cur = 0
        elif ch in JA_BIG:
            total += ((section + cur) or 1) * JA_BIG[ch]
            section = cur = 0
    return total + section + cur


_JA_ICHIJI = ("停止", "的", "期", "保", "預", "金", "帰", "休", "退", "中断", "解", "払", "滞", "閉", "しのぎ", "代", "は")


def _ja_time(m):
    if m.group(1) == "一" and not m.group(2) and not m.group(3) and m.string[m.end():].startswith(_JA_ICHIJI):
        return m.group(0)   # 一時停止 / 一時的 / 一時は（一度）是“暂时”，不是一点
    h = _ja_value(m.group(1))
    if not 0 <= h <= 24:
        return m.group(0)
    if m.group(2):
        mi = _ja_value(m.group(2))
        return f"{h}時{mi:02d}分" if 0 <= mi < 60 else m.group(0)
    return f"{h}時半" if m.group(3) else f"{h}時"


def _ja(text):
    text = _JA_TIME.sub(_ja_time, text)
    text = _JA_NUM.sub(lambda m: str(_ja_value(m.group(1))), text)
    text = _JA_SEQ.sub(lambda m: "".join(str(JA_DIGIT[c]) for c in m.group(1)), text)
    return text


# ---------------------------------------------------------------- 老挝语（B2）：钟点说法和泰语一样（ຕີ、ທຸ່ມ、ບ່າຍ…ໂມງ、…ໂມງແລງ/ເຊົ້າ、ທ່ຽງຄືນ），
# 另加 “N ໂມງ M ນາທີ”；大数字只在后面跟钱/计量词时改（ສາມ 也在 ສາມາດ 里、ແສນ 也在 ແສນດີ 里，不能见字就改）。
LO_NUM = {"ໜຶ່ງ": 1, "ນຶ່ງ": 1, "ສອງ": 2, "ສາມ": 3, "ສີ່": 4, "ຫ້າ": 5, "ຫົກ": 6, "ເຈັດ": 7, "ແປດ": 8, "ເກົ້າ": 9, "ສິບ": 10,
          "ສິບເອັດ": 11, "ສິບສອງ": 12}
_LN = r"(ສິບເອັດ|ສິບສອງ|ສິບ|ໜຶ່ງ|ນຶ່ງ|ສອງ|ສາມ|ສີ່|ຫ້າ|ຫົກ|ເຈັດ|ແປດ|ເກົ້າ|[0-9]{1,2})"
_LHALF = "(\\s?ເຄິ່ງ)?"
_LMIN = "(?:\\s?(ສິບເອັດ|ສິບສອງ|ສິບ|ຊາວ|ສາມສິບ|ສີ່ສິບ|ຫ້າສິບ|ໜຶ່ງ|ສອງ|ສາມ|ສີ່|ຫ້າ|ຫົກ|ເຈັດ|ແປດ|ເກົ້າ)(?:(ເອັດ|ໜຶ່ງ|ສອງ|ສາມ|ສີ່|ຫ້າ|ຫົກ|ເຈັດ|ແປດ|ເກົ້າ))?\\s?ນາທີ)?"
LO_DIG = {"ສູນ": 0, "ໜຶ່ງ": 1, "ນຶ່ງ": 1, "ເອັດ": 1, "ສອງ": 2, "ສາມ": 3, "ສີ່": 4, "ຫ້າ": 5, "ຫົກ": 6, "ເຈັດ": 7, "ແປດ": 8, "ເກົ້າ": 9}
LO_SCALE = {"ສິບ": 10, "ຮ້ອຍ": 100, "ພັນ": 1000, "ໝື່ນ": 10000, "ແສນ": 100000, "ລ້ານ": 1000000}
_LO_TOK = re.compile("ສູນ|ໜຶ່ງ|ນຶ່ງ|ເອັດ|ສອງ|ສາມ|ສີ່|ຫ້າ|ຫົກ|ເຈັດ|ແປດ|ເກົ້າ|ສິບ|ຊາວ|ຮ້ອຍ|ພັນ|ໝື່ນ|ແສນ|ລ້ານ")
_LO_UNIT = "(?=\\s?(?:ກີບ|ບາດ|ໂດລາ|ແມັດ|ກິໂລ|ຄົນ|ປີ|ເທື່ອ|ມື້|ຊົ່ວໂມງ|ນາທີ|ວິນາທີ|ເປີເຊັນ|ໂຕ|ອັນ|ໃບ|ຈອກ|ໜ່ວຍ|ຫ້ອງ))"
_LO_BIG = re.compile("((?:" + _LO_TOK.pattern + ")+)" + _LO_UNIT)
_LO_AFTER = re.compile("(ເບີ|ສາຍ|ປີ|ຊັ້ນ|ຫ້ອງ|ອາຍຸ)\\s?((?:" + _LO_TOK.pattern + ")+)")


_LO_BIGSCALE = ("ພັນ", "ໝື່ນ", "ແສນ", "ລ້ານ")
# D-001LO：讲价时常不带“基普”（ສາມແສນ ຕ່ຳສຸດແລ້ວ = 三十万最低了，模型翻成“三万”）：数字字开头、带 千/万/十万/百万 的一串也改
_LO_PRICE = re.compile("(?:" + _LO_TOK.pattern + ")+")


def _lo_value(t, short=True):
    """short：末尾省掉单位的口语说法 ສາມແສນຫ້າ = 35 万、ພັນຫ້າ = 1500（年份、房号不这么读，传 False）"""
    toks = _LO_TOK.findall(t)
    if len(toks) >= 2 and all(w in LO_DIG for w in toks):
        return int("".join(str(LO_DIG[w]) for w in toks))   # ສອງສູນຫ້າ = 205（房号、门牌逐位念）
    if len(toks) == 2 and toks[0] in _LO_BIGSCALE and toks[1] in ("ໜຶ່ງ", "ນຶ່ງ"):
        return LO_SCALE[toks[0]]   # ແສນໜຶ່ງ = 十万（“一”放在后面），不是 100001
    if short and len(toks) >= 2 and toks[-1] in LO_DIG and toks[-1] != "ສູນ" and toks[-2] in _LO_BIGSCALE:
        return _lo_value("".join(toks[:-1]), False) + LO_DIG[toks[-1]] * LO_SCALE[toks[-2]] // 10
    total = section = cur = 0
    for w in toks:
        if w in LO_DIG:
            cur = LO_DIG[w]
        elif w == "ຊາວ":
            section += 20
        elif w == "ສິບ":
            section += (cur or 1) * 10
            cur = 0
        elif w == "ຮ້ອຍ":
            section += (cur or 1) * 100
            cur = 0
        else:
            k = LO_SCALE[w]
            if section + cur == 0 and 0 < total < k:
                total *= k   # ພັນລ້ານ = 十亿、ສາມພັນລ້ານ = 三十亿（小单位在大单位前面是相乘）
            else:
                total += ((section + cur) or 1) * k
            section = cur = 0
    return total + section + cur


def _lo_n(s):
    return int(s) if s.isascii() and s.isdigit() else LO_NUM[s]


def _lo_min(a, b):
    if not a:
        return None
    v = _lo_value(a + (b or ""))
    return v if 0 <= v < 60 else None


def _lo(text):
    def hm(h, half, mi=None):
        return f" {h:02d}:{('30' if half else '00') if mi is None else f'{mi:02d}'} "

    def rep(pat, f):
        nonlocal text
        text = re.sub(pat, f, text)

    rep("ຕີ\\s?" + _LN + _LHALF + "(?!\\s?(?:ເທື່ອ|ຄັ້ງ))",
        lambda m: hm(_lo_n(m.group(1)), m.group(2)) if 1 <= _lo_n(m.group(1)) <= 5 else m.group(0))
    rep(_LN + "\\s?ທຸ່ມ" + _LHALF + _LMIN,
        lambda m: hm(18 + _lo_n(m.group(1)), m.group(2), _lo_min(m.group(3), m.group(4))) if 1 <= _lo_n(m.group(1)) <= 5 else m.group(0))
    rep("ບ່າຍ\\s?(?:" + _LN + "\\s?)?ໂມງ" + _LHALF + _LMIN,
        lambda m: hm(12 + (_lo_n(m.group(1)) if m.group(1) else 1), m.group(2), _lo_min(m.group(3), m.group(4)))
        if (not m.group(1) or 1 <= _lo_n(m.group(1)) <= 5) else m.group(0))
    rep(_LN + "\\s?ໂມງ\\s?ແລງ" + _LHALF,
        lambda m: hm(12 + _lo_n(m.group(1)), m.group(2)) if 4 <= _lo_n(m.group(1)) <= 6 else m.group(0))
    rep(_LN + "\\s?ໂມງ\\s?ເຊົ້າ" + _LHALF + _LMIN,
        lambda m: hm(_lo_n(m.group(1)), m.group(2), _lo_min(m.group(3), m.group(4))) if 5 <= _lo_n(m.group(1)) <= 11 else m.group(0))
    # “N ໂມງ (ກາງ)ຄືນ / ຄ່ຳ” = 晚上 N 点
    rep(_LN + "\\s?ໂມງ" + _LHALF + _LMIN + "\\s?(?:ກາງຄືນ|ຄືນ|ຄ່ຳ)(?!ນີ້)",
        lambda m: hm(_lo_n(m.group(1)) % 12 + 12 if _lo_n(m.group(1)) != 12 else 0, m.group(2), _lo_min(m.group(3), m.group(4)))
        if 6 <= _lo_n(m.group(1)) <= 12 else m.group(0))

    # 不带 ເຊົ້າ/ແລງ 的 “N ໂມງ”：只改 7～12 点（ສອງໂມງ、ສີ່ໂມງເຄິ່ງ 多半是下午，留给模型）；
    # 前面 12 个字内有 ຄືນ/ແລງ/ຄ່ຳ（ຄືນນີ້ແປດໂມງ = 今晚八点）就加 12，不能写成 08:00
    def bare(m):
        h = _lo_n(m.group(1))
        if not 7 <= h <= 12:
            return m.group(0)
        if h != 12 and re.search("ຄືນ|ແລງ|ຄ່ຳ|ທຸ່ມ", m.string[max(0, m.start() - 12):m.start()]):
            h += 12
        return hm(h, m.group(2), _lo_min(m.group(3), m.group(4)))

    rep(_LN + "\\s?ໂມງ" + _LHALF + _LMIN + "(?!\\s?(?:ເຊົ້າ|ແລງ|ກວ່າ|ບ່າຍ|[0-9]))", bare)
    rep("ທ່ຽງຄືນ", lambda m: " 00:00 ")
    # 大数字：后面跟钱/计量词，或前面是 ເບີ/ສາຍ/ປີ/ຊັ້ນ/ຫ້ອງ/ອາຍຸ；单个数字字（ສາມ ຄົນ）留给模型
    def big(m):
        before = m.string[max(0, m.start() - 4):m.start()]
        if re.search("[0-9] ?$", before) or before.endswith(("ຫຼາຍ", "ຫລາຍ")):
            return m.group(0)   # “20 ລ້ານ” 前面已是数字；ຫຼາຍສິບປີ = 几十年，不是 10 年
        toks = _LO_TOK.findall(m.group(1))
        if all(w in LO_DIG for w in toks):
            return m.group(0)   # ຫ້າຫົກເທື່ອ = 五六次、ສອງສາມມື້ = 两三天，是约数不是 56
        if any(a in LO_DIG and b in LO_DIG for a, b in zip(toks, toks[1:])):
            return m.group(0)   # ສອງສາມພັນກີບ = 两三千基普，也是约数
        return f" {_lo_value(m.group(1))} " if len(toks) >= 2 or m.group(1) in LO_SCALE or m.group(1) == "ຊາວ" else m.group(0)

    rep(_LO_BIG, big)
    rep(_LO_AFTER, lambda m: f"{m.group(1)} {_lo_value(m.group(2), False)} " if len(_LO_TOK.findall(m.group(2))) >= 2 or m.group(1) in ("ຊັ້ນ", "ເບີ", "ສາຍ") else m.group(0))

    def price(m):
        toks = _LO_TOK.findall(m.group(0))
        before = m.string[max(0, m.start() - 4):m.start()]
        if len(toks) < 2 or toks[0] in _LO_BIGSCALE or toks[0] == "ສູນ" or not any(w in _LO_BIGSCALE for w in toks):
            return m.group(0)   # ສູນພັນ = 灭绝，不是数字
        if re.match(" ?[0-9]", m.string[m.end():]):
            return m.group(0)   # 后面还接着阿拉伯数字（识别把一个数写成两半）：不动，免得更乱
        if any(a in LO_DIG and b in LO_DIG for a, b in zip(toks, toks[1:])):
            return m.group(0)   # ສອງສາມພັນ = 两三千，是约数
        if re.search("[0-9] ?$", before) or before.endswith(("ຫຼາຍ", "ຫລາຍ")):
            return m.group(0)
        return f" {_lo_value(m.group(0))} "

    rep(_LO_PRICE, price)
    return re.sub(r" {2,}", " ", text).strip()

# D-027E（R115 印度英语）：lakh = 10 万、crore = 1000 万。快模型把 fifty lakhs 译成“五千万”（应是 500 万）；
# 改写成 5 million / 500,000 再翻就对。只改“数字 + lakh/crore”，没带数字的（lakhs of people）不动。
_EN_ONES = {w: i for i, w in enumerate("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split())}
_EN_TENS = {w: 10 * i for i, w in enumerate("_ _ twenty thirty forty fifty sixty seventy eighty ninety".split()) if w != "_"}
_EN_SCALE = re.compile(r"(?i)\b(\d+(?:\.\d+)?|a|(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)(?:[- ](?:one|two|three|four|five|six|seven|eight|nine))?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen)\s+(lakhs?|lacs?|crores?)\b")


def _en_num(w):
    w = w.lower()
    if w == "a":
        return 1.0
    if re.fullmatch(r"\d+(?:\.\d+)?", w):
        return float(w)
    ps = re.split(r"[- ]", w)
    return float(sum(_EN_TENS.get(x, _EN_ONES.get(x, 0)) for x in ps))


def _en_fmt(v):
    def short(x):
        return ("%.2f" % x).rstrip("0").rstrip(".")
    if v >= 1e9:
        return short(v / 1e9) + " billion"
    if v >= 1e6:
        return short(v / 1e6) + " million"
    return "{:,}".format(int(round(v)))


def _en(text):
    return _EN_SCALE.sub(lambda m: _en_fmt(_en_num(m.group(1)) * (1e7 if m.group(2).lower().startswith("c") else 1e5)), text)


def normalize(text, lang):
    if lang == "en":
        return _en(text)
    if lang == "ru":
        return _ru(text)
    if lang == "th":
        return _th(text)
    if lang == "vi":
        return _vi(text)
    if lang == "ko":
        return _ko(text)
    if lang == "ja":
        return _ja(text)
    if lang == "lo":
        return _lo(text)
    return text


CASES = [
    ("en", "The flat costs around fifty lakhs."), ("en", "The company made two crore in profit."), ("en", "He paid 2.5 lakh rupees."),
    ("en", "It is a lakh per month."), ("en", "Twenty-five lakhs is too much."), ("en", "They spent 1500 crore on it."),
    ("en", "Lakhs of people came."), ("en", "Three crores, yaar!"), ("en", "I have two lakh questions."), ("en", "He lives near Lakhimpur."),
    ("th", "หนึ่งทุ่มครึ่งร้านปิดแล้ว"), ("th", "ตีสองแล้ว ยังไม่นอนอีกเหรอ"), ("th", "เจอกันตอนห้าโมงเย็นนะ"),
    ("th", "บ่ายโมงตรงเจอกัน"), ("th", "บ่ายสามโมงครึ่ง"), ("th", "สองทุ่ม"), ("th", "5 ทุ่มแล้ว"), ("th", "ทุ่มหนึ่งค่อยมา"),
    ("th", "เจ็ดโมงเช้าออกเดินทาง"), ("th", "เที่ยงคืนแล้ว"), ("th", "เที่ยงวันกินข้าว"),
    ("th", "เขาทุ่มเทมาก"), ("th", "ตีสองครั้ง"), ("th", "เจ็ดโมงเจอกัน"), ("th", "สิบทุ่ม"), ("th", "ตีเก้า"),
    ("vi", "Ba trăm năm mươi nghìn một đêm."), ("vi", "năm mươi năm rồi"), ("vi", "hai mươi mốt tuổi"), ("vi", "mười lăm phút"),
    ("vi", "mười năm trước"), ("vi", "một trăm linh năm"), ("vi", "hai triệu ba trăm nghìn đồng"), ("vi", "hai người"),
    ("vi", "trăm năm"), ("vi", "ba mươi phút nữa"), ("vi", "Một nghìn"), ("vi", "mười một giờ"), ("vi", "hai ba ngày"),
    # 越南语线 12-28：一百五十万、报号码、房号、年份、十四
    ("vi", "Một triệu rưỡi một tháng"), ("vi", "hai trăm rưỡi"), ("vi", "hai nghìn rưỡi một cân"), ("vi", "ba tiếng rưỡi"),
    ("vi", "Số điện thoại của em là không chín một hai ba bốn năm sáu bảy tám"), ("vi", "Không chín ba, bảy bảy tám"),
    ("vi", "phòng ba lẻ năm"), ("vi", "Phòng hai không một ở tầng hai"), ("vi", "mã số bốn năm sáu bảy"), ("vi", "một hai ba"),
    ("vi", "giai đoạn là hai hai một hai hai năm."), ("vi", "không chín một hai trăm"),
    ("vi", "năm hai nghìn không trăm hai mươi lăm"), ("vi", "năm hai không hai lăm anh sang Trung Quốc"), ("vi", "năm một chín chín tám"),
    ("vi", "năm hai nghìn hai ba"), ("vi", "năm hai nghìn hai người"), ("vi", "Em sinh năm chín tám"), ("vi", "sinh năm hai không không một"),
    ("vi", "năm năm trước"), ("vi", "năm hai nghìn hai trăm"), ("vi", "mười bốn người"), ("vi", "hai mươi bốn giờ"), ("vi", "mười bốn năm"),
    ("ko", "방 번호는 칠백이 호예요"), ("ko", "이 셔츠 만 이천 원이에요"), ("ko", "기차는 여덟 시 오 분에 떠나요"), ("ko", "이 분이 선생님이에요"),
    ("ko", "여덟 시간 남았네"), ("ko", "1 박 에 3 만원 추가"), ("ko", "이것만 주세요"), ("ko", "이천이십육 년에 왔어요"), ("ko", "사과 세 개"),
    ("ja", "電車は八時五分に出ます"), ("ja", "部屋番号は七百二号室です"), ("ja", "十分です"), ("ja", "一時停止"), ("ja", "一時は心配した"),
    ("ja", "一時から会議"), ("ja", "何百万人も"), ("ja", "５百万ドル"), ("ja", "二〇二六年"), ("ja", "一番好き"), ("ja", "九時十分"),
    ("lo", "ຄືນນີ້ແປດໂມງ ພົບກັນ"), ("lo", "ຫ້ອງສອງສູນຫ້າ"), ("lo", "ມື້ລະຫ້າຫົກເທື່ອ"), ("lo", "ດຽວນີ້ສີ່ໂມງເຄິ່ງ"), ("lo", "ສິບເອັດໂມງເຄິ່ງ"),
    ("lo", "ຍົນຈະຮອດສີ່ທຸ່ມສີ່ສິບນາທີ"), ("lo", "ຂ້ອຍສາມາດໄປໄດ້"), ("lo", "ລາວແສນດີ"), ("lo", "ມາຫຼາຍສິບປີແລ້ວ"), ("lo", "20 ລ້ານໂດລາ"),
    ("lo", "ສາມແສນຫ້າ ຫຼານ, ຜ້າໄໝແທ້ທໍມືເດີ້."), ("lo", "ບໍ່ໄດ້ດອກຫຼານ, ສາມແສນ ຕ່ຳສຸດແລ້ວ."), ("lo", "ສອງແສນໄດ້ບໍ່?"), ("lo", "ຫົກສິບພັນໄດ້ບໍ?"),
    ("lo", "ໃຊ້ເງິນເປັນພັນລ້ານກີບ"), ("lo", "ສາມພັນລ້ານກີບ"), ("lo", "ຢືມກ່ອນ ຮ້ອຍພັນ"), ("lo", "ປີສອງພັນຫ້າ"), ("lo", "ສອງສາມພັນກີບ"), ("lo", "ສອງສາມພັນ"),
    ("lo", "ຫຼາຍພັນຄົນ"), ("lo", "ພັນຫ້າກີບ"), ("lo", "ສາມລ້ານແປດແສນກີບ"), ("lo", "ຫ້າພັນ"), ("lo", "ລາວຫົວລ້ານ"), ("lo", "ພັນແຜ"), ("lo", "ສອງພັນຫ້າຮ້ອຍ"), ("lo", "ປາສອງຊະນິດໄດ້ສູນພັນໄປແລ້ວ"), ("lo", "ສາມລ້ານ 8 ແສນກີບ"), ("lo", "ຄ່າຫ້ອງແສນໜຶ່ງ"), ("lo", "ສອງແສນໜຶ່ງກີບ"),
    ("lo", "ຫຼັງ 10 ໂມງກາງຄືນ"), ("lo", "ເສື້ອໂຕນີ້ແສນສອງໝື່ນກີບ"), ("lo", "ບ່າຍສາມໂມງມີປະຊຸມ"), ("lo", "ຕີສອງແລ້ວ"),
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
