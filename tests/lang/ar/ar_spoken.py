#!/usr/bin/env python3
"""阿拉伯语口语数字和高频词改写（D-001AR）：翻译前把嘴上说的数字、钟点改成阿拉伯数字，只改喂给翻译的文字，屏幕上的识别结果不变。
App 里的同一套是 lang/ar/ArSpoken.kt（ArSpokenTest 用 tests/lang/ar/gen_ar_spoken_expected.py 生成的期望值逐句核对，两边必须一致）。

为什么要有：快速档小模型认得标准语写法的数字（ثمانمئة → 800），认不得各地口语的说法——
تمانية وتلاتين（38）译成“凌晨三点”、تمانمية وأربعة（804 房间）译成“四间”、خمسمية（500）译成“第五个”、
الساعة إحدعش（11 点）译成“最后一刻”。换成数字就都对（95 句带关键信息的台词命中 22/35 → 31/35）。

规则（宁可不改，不乱改）：
  - 认标准语和海湾、埃及、黎凡特口语写法；先去元音符号，أ إ آ→ا、ة→ه、ى→ي 再查表。
  - 用 و 连起来的才并成一个数（ثلاثمية وسبعة → 307、خمسة وعشرين → 25、ألف وميتين → 1200）；
    “三个和四个”这种（个位 و 个位）不并。个位 + عشر 两个词的十几（خمسة عشر）并成 15。
  - 连着三个以上单个数字（房号、手机尾号）拼成一串：ثمانية ثلاثة صفر اثنان → 8302。
  - 钟点：前面是 الساعة 才当钟点，认 ونص / وربع / وتلت / إلا ربع / إلا تلت / إلا عشر / إلا خمس / وخمس / وعشر → 9:45 这种写法。
  - 不是钟点的“ونص”：前面的数 13～999 写成小数（38.5），几千、几百万后面的算半个千 / 半个百万（3500、3500000），否则只把 ونص 写成标准语 ونصف（十点半、两公斤半原来就翻得对）。
  - 前面粘着的 ب（价钱“卖多少”）、و、ل（“到”）拆开留着：بخمسين → ب 50、لميتين وخمسين → ل 250；
    ل 只拆完整写法的数（لست 是“我不是”，لتلت 之类不动）。
  - 单独的 واحد / وحدة 不改（常当“某个人、一个”用）；单独的 ست 后面是能数的词才改（平时是“女士”）；
    单独的 مية 后面是钱、能数的词才改（埃及话里也是“水”）；ألف شكر、ألف مبروك 这类客气话不改。
  - “十五到十八千”这种前一个数省了“千”的，补上：بين خمسة عشر وثمانية عشر ألف → بين 15000 و 18000。
  - جنيه 后面没写哪国的，补成 جنيه مصري（小模型见了单独的 جنيه 一律译“英镑”）。

口语高频词（WORDS）：海湾、埃及、黎凡特话里天天说、小模型常翻错的词换成标准语写法
（أبي أطلب“我要点”译成“爸爸”、هني“这儿”当人名、قديش“多少”、بكام“多少钱”、جعان“饿”、باجر“明天”）。
  - 只换整个词，认前面粘的 و；أبي 只在后面是“我…”的动词或前面是 ما 时才当“我要”，别处是“我父亲”。
  - 量过没用或者会撞的没收：شو/شنو/إيش（本来就翻得对）、كده/هيك、مفيش、منيح/كويس、فلوس、
    زين（也是人名）、باكر（标准语是“早”）、نبي（先知）、عيش（埃及是饼、海湾是米饭）、إيه（多义）。
"""
import re
import sys

DIAC = re.compile(r"[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")


def key(w):
    w = DIAC.sub("", w)
    return re.sub("[أإآٱ]", "ا", w).replace("ة", "ه").replace("ى", "ي")


def _tab(spec):
    return {key(w): v for v, ws in spec.items() for w in ws.split()}


# 完整写法的个位（带 ب 前缀也认）
UNIT_FULL = _tab({
    2: "اثنين اثنان اتنين تنين ثنين اثنتين اثنتان ثنتين تنتين",
    3: "ثلاثة تلاتة تلاته", 4: "أربعة", 5: "خمسة", 6: "ستة", 7: "سبعة", 8: "ثمانية تمانية تمنية ثمنية", 9: "تسعة", 10: "عشرة",
})
# 后面接名词时的短写法（不拆 ب 前缀）
UNIT_SHORT = _tab({3: "ثلاث تلات تلت", 4: "أربع", 5: "خمس", 7: "سبع", 8: "ثمان ثماني تمن تمان", 9: "تسع", 10: "عشر"})
ONE = _tab({1: "واحد واحدة وحدة وحده"})
SIX_SHORT = key("ست")
TEEN = _tab({
    11: "أحدعش إحدعش احدعشر حدعش حداشر احداشر أحدعشر هدعش",
    12: "اثنعش اتنعش اثناعشر اتناشر اطنعش ثنعش طنعش اثنعشر",
    13: "ثلاثطعش ثلطعش تلتاشر تلاتاشر تلطعش ثلاثتعش",
    14: "أربعطعش اربعتاشر أربعتعش",
    15: "خمسطعش خمستاشر خمسطاشر خمستعش",
    16: "ستطعش ستاشر سطعش ستعش",
    17: "سبعطعش سبعتاشر سبعتعش",
    18: "ثمنطعش ثمانطعش تمنتاشر تمنطعش ثمنتعش",
    19: "تسعطعش تسعتاشر تسعتعش",
})
TEN = _tab({
    20: "عشرين عشرون", 30: "ثلاثين ثلاثون تلاتين", 40: "أربعين أربعون", 50: "خمسين خمسون", 60: "ستين ستون",
    70: "سبعين سبعون", 80: "ثمانين ثمانون تمانين", 90: "تسعين تسعون",
})
HUNDRED = _tab({
    200: "ميتين مئتين مئتان مائتين مائتان ميتان",
    300: "ثلاثمية ثلاثمئة ثلاثمائة تلتمية تلاتمية ثلثمية",
    400: "أربعمية أربعمئة أربعمائة ربعمية",
    500: "خمسمية خمسمئة خمسمائة",
    600: "ستمية ستمئة ستمائة",
    700: "سبعمية سبعمئة سبعمائة",
    800: "ثمانمية ثمانمئة ثمانمائة تمانمية تمنمية ثمنمية ثمانيمية",
    900: "تسعمية تسعمئة تسعمائة",
})
HUNDRED_SURE = {key(w) for w in "مئة مائة".split()}     # 一定是“百”
HUNDRED_MAYBE = {key(w) for w in "مية ميه ميت".split()}     # 埃及话里 مية 也是“水”，ميت 也是“死的”
THOUSAND = {key(w) for w in "ألف آلاف الاف تلاف".split()}
TWO_THOUSAND = {key(w) for w in "ألفين ألفان".split()}
MILLION = {key(w) for w in "مليون ملايين".split()}
TWO_MILLION = {key("مليونين")}
ZERO = key("صفر")
TEEN_TAIL = {key("عشر"), key("عشرة")}
HOUR = key("الساعة")
HALF = {key("نص"), key("نصف")}
QUARTER = key("ربع")
THIRD = {key("تلت"), key("ثلث")}
EXCEPT = {key("إلا"), key("الا")}
POLITE = {key(w) for w in "شكر مبروك سلامة تحية رحمة مرة".split()}   # ألف شكر / ألف مبروك / ألف مرة 不改
# 单独的 ست、مية 后面跟这些才算数字
COUNTED = {key(w) for w in (
    "جنيه دولار ريال درهم دينار ليرة يوان يورو ألف آلاف مليون كيلو متر جرام غرام سنة سنين سنوات يوم أيام ايام ساعة ساعات دقيقة دقايق دقائق "
    "شهر شهور أشهر أسبوع أسابيع مرة مرات شخص أشخاص نفر أنفار محطات ليالي ليلة بالمية بالمئة درجة قطعة قطع حبة حبات").split()}
RANGE_LINK = {key(w) for w in "و أو او إلى الى ل لين لحد".split()}
POUND = key("جنيه")
POUND_KIND = {key(w) for w in "مصري مصرية إسترليني استرليني سوداني ذهب".split()}

TOKEN = re.compile(r"[\u0621-\u065F\u0670-\u06D3]+|[0-9]+(?:[.:][0-9]+)?|[ \t\r\n]+|.", re.S)   # 不含 ، ؛ ؟ 这些标点
AR_WORD = re.compile(r"[\u0621-\u064A\u0670-\u06D3]")


def _sp(s):
    """只有空白（和 Kotlin 一样只认空格、制表、换行）"""
    return s != "" and all(c in " \t\r\n" for c in s)


def _is_word(t):
    return bool(AR_WORD.match(t))


class _Tok:
    __slots__ = ("raw", "k", "word")

    def __init__(self, raw):
        self.raw, self.word = raw, _is_word(raw)
        self.k = key(raw) if self.word else raw


def _lookup(k):
    """→ (类别, 值) 或 None。类别：u 个位全写 / s 个位短写 / 1 / 6s / t 十几 / T 整十 / h 几百 / H 百（乘）/ M 可能是百 / k 千 / 2k / m 百万 / 2m / 0"""
    if k in UNIT_FULL:
        return "u", UNIT_FULL[k]
    if k in UNIT_SHORT:
        return "s", UNIT_SHORT[k]
    if k in ONE:
        return "1", 1
    if k == SIX_SHORT:
        return "6s", 6
    if k in TEEN:
        return "t", TEEN[k]
    if k in TEN:
        return "T", TEN[k]
    if k in HUNDRED:
        return "h", HUNDRED[k]
    if k in HUNDRED_SURE:
        return "H", 100
    if k in HUNDRED_MAYBE:
        return "M", 100
    if k in THOUSAND:
        return "k", 1000
    if k in TWO_THOUSAND:
        return "2k", 2000
    if k in MILLION:
        return "m", 1000000
    if k in TWO_MILLION:
        return "2m", 2000000
    if k == ZERO:
        return "0", 0
    return None


def _split(k):
    """拆前缀 → (前缀, 类别, 值) 或 None。前缀只认 و、ب、وب、ل、ول；短写法不拆 ب"""
    hit = _lookup(k)
    if hit:
        return "", hit[0], hit[1]
    for p in ("وب", "ول", "و", "ب", "ل"):
        if k.startswith(p) and len(k) > len(p) + 1:
            hit = _lookup(k[len(p):])
            if not hit or ("ب" in p and hit[0] in ("s", "6s", "1", "0")):
                continue
            if "ل" in p and (hit[0] not in ("u", "t", "T", "h", "2k") or hit[1] == 6):   # ل 只拆完整写法的数；لست / لستة 是“我不是”
                continue
            return p, hit[0], hit[1]
    return None


def _next_word(toks, i):
    """i 之后第一个不是空白的 token 的下标（中间只能隔空白），没有返回 -1"""
    j = i + 1
    while j < len(toks) and _sp(toks[j].raw):
        j += 1
    return j if j < len(toks) else -1


def _prev_word(toks, i):
    j = i - 1
    while j >= 0 and _sp(toks[j].raw):
        j -= 1
    return j


def _parse(toks, i):
    """从第 i 个 token 起读一个数 → (前缀, 值, 读到的最后一个下标, 千之前的那截值或 None) 或 None"""
    first = _split(toks[i].k) if toks[i].word else None
    if not first:
        return None
    prefix, kind, val = first
    if kind in ("k", "m") and prefix == "" :
        nx = _next_word(toks, i)
        if nx >= 0 and toks[nx].k in POLITE:
            return None
    total, cur, last, pre_k = 0, 0, i, None
    seen = []          # 已并进来的类别，用来判断下一个能不能接
    lone_maybe = False

    def add(kind, val):
        nonlocal total, cur, pre_k
        if kind in ("u", "s", "1", "6s", "t", "T", "h", "0"):
            cur += val
        elif kind in ("H", "M"):
            cur = cur * 100 if 0 < cur < 10 else cur + 100
        elif kind == "k":
            pre_k = cur or 1
            total += (cur or 1) * 1000
            cur = 0
        elif kind == "2k":
            total += 2000 + cur * 0
        elif kind == "m":
            total += (cur or 1) * 1000000
            cur = 0
        elif kind == "2m":
            total += 2000000

    add(kind, val)
    seen.append(kind)
    while True:
        j = _next_word(toks, last)
        if j < 0 or not toks[j].word:
            break
        nk = toks[j].k
        prev = seen[-1]
        # 个位 + عشر（两个词的十几）
        if nk in TEEN_TAIL and prev in ("u", "s", "1", "6s") and 0 < cur % 100 < 10:
            cur += 10
            seen[-1] = "t"
            last = j
            continue
        sp = _split(nk)
        if not sp:
            break
        p, k2, v2 = sp
        if p == "" and k2 in ("k", "m", "H", "M") and prev not in ("k", "m", "2k", "2m"):
            if k2 in ("H", "M") and not (prev in ("u", "s", "6s") and 2 < cur < 10):
                break
            add(k2, v2); seen.append(k2); last = j
            continue
        if p != "و":
            break
        # و 后面能不能并：大的在前（千 > 百 > 十/个）；个位（1–9）可以在整十前（خمسة وعشرين）
        ok = False
        if prev in ("k", "2k", "m", "2m"):
            ok = k2 in ("u", "s", "1", "6s", "t", "T", "h", "H", "M", "2k", "k") and not (prev in ("k", "2k") and k2 in ("2k", "k"))
        elif prev in ("h", "H", "M"):
            ok = k2 in ("u", "s", "1", "6s", "t", "T")
        elif prev in ("u", "s", "1", "6s"):
            ok = k2 == "T" and 0 < cur % 100 < 10
        if not ok:
            break
        add(k2, v2); seen.append(k2); last = j
    value = total + cur
    # 单独一个词时的保守规则
    if len(seen) == 1:
        nx = _next_word(toks, last)
        nxk = toks[nx].k if nx >= 0 and toks[nx].word else ""
        pv = _prev_word(toks, i)
        after_hour = pv >= 0 and toks[pv].k == HOUR
        if kind == "1" and not after_hour:
            return None
        if kind in ("k", "m"):          # 单独的“千、百万”模型认得，不动（也免得 ميت مليون 这种认不全的改一半）
            return None
        pvk = toks[pv].k if pv >= 0 and toks[pv].word else ""
        if value == 10 and not prefix and pvk[:2] == "ال" and _lookup(pvk[2:]):   # الثلاث عشرة：带冠词的十几不拆开改
            return None
        if kind in ("6s", "M") and not after_hour and prefix != "ب" and nxk not in COUNTED:
            return None
        if kind == "0":   # صفر 只在一串单个数字里才改
            near = [toks[x].k for x in (pv, nx) if x >= 0 and toks[x].word]
            if prefix or not any((_lookup(k) or ("", 0))[0] in ("u", "s", "1", "6s", "0") for k in near):
                return None
    return prefix, value, last, pre_k, seen[-1]


def _clock(toks, i, value, last):
    """前面是 الساعة、值 1–12 → (H:MM 文字, 新的最后下标)；不是钟点返回 None"""
    pv = _prev_word(toks, i)
    if pv < 0 or toks[pv].k != HOUR or not 1 <= value <= 12:
        return None
    h, m, end = value, 0, last
    j = _next_word(toks, last)
    if j >= 0 and toks[j].word:
        k = toks[j].k
        if k in EXCEPT:
            j2 = _next_word(toks, j)
            k2 = toks[j2].k if j2 >= 0 and toks[j2].word else ""
            minus = 15 if k2 == QUARTER else 20 if k2 in THIRD else 10 if k2 in (key("عشر"), key("عشرة")) else 5 if k2 in (key("خمس"), key("خمسة")) else 0
            if minus:
                h, m, end = (h - 1) or 12, 60 - minus, j2
        elif k.startswith("و"):
            r = k[1:]
            plus = 30 if r in HALF else 15 if r == QUARTER else 20 if r in THIRD else 10 if r in (key("عشر"), key("عشرة")) else 5 if r in (key("خمس"), key("خمسة")) else 0
            if plus:
                m, end = plus, j
    return "%d:%02d" % (h, m), end


def _numbers(text):
    toks = [_Tok(t) for t in TOKEN.findall(text)]
    out, i, nums = [], 0, []     # nums：(out 里的位置, 值, 千之前的值, 是不是纯数)
    while i < len(toks):
        t = toks[i]
        r = _parse(toks, i) if t.word else None
        if not r:
            out.append(t.raw)
            i += 1
            continue
        prefix, value, last, pre_k, tail = r
        lead = (prefix + " ") if prefix else ""
        ck = _clock(toks, i, value, last) if not prefix else None
        if ck:
            nums.append((len(out), value, None, False))
            out.append(ck[0])
            i = ck[1] + 1
            continue
        # 不是钟点的“ونص”
        j = _next_word(toks, last)
        if j >= 0 and toks[j].word and toks[j].k[:1] == "و" and toks[j].k[1:] in HALF:
            half = {"k": 500, "2k": 500, "m": 500000, "2m": 500000}.get(tail)   # 三千半 = 3500、三百万半 = 3500000
            if half or 13 <= value < 1000:
                out.append(lead + (str(value + half) if half else str(value) + ".5"))
                i = j + 1
                continue
        nums.append((len(out), value, pre_k, last == i and value < 10 and not prefix))
        out.append(lead + str(value))
        i = last + 1
    # 连着三个以上单个数字拼成一串（中间只隔空白）
    k = 0
    while k < len(nums):
        run = [nums[k]]
        while k + len(run) < len(nums):
            a, b = run[-1], nums[k + len(run)]
            if a[3] and b[3] and all(_sp(s) or s == "" for s in out[a[0] + 1:b[0]]):
                run.append(b)
            else:
                break
        if len(run) >= 3 and nums[k][3]:
            out[run[0][0]] = "".join(str(x[1]) for x in run)
            for a in run[1:]:
                out[a[0]] = ""
            for a, b in zip(run, run[1:]):
                for q in range(a[0] + 1, b[0]):
                    out[q] = ""
        k += len(run)
    # “十五到十八千”：前一个数补上千
    for a, b in zip(nums, nums[1:]):
        if b[2] and a[2] is None and a[1] < 1000 and b[2] < 1000 and a[1] < b[2]:
            mid = [key(s) for s in out[a[0] + 1:b[0]] if not _sp(s)]
            if len(mid) <= 1 and (not mid or mid[0] in RANGE_LINK) and re.fullmatch("[0-9]+", out[a[0]]):
                # b 的前缀是 و 时 mid 为空（و 粘在数字前被拆成“و 18000”）
                if mid or out[b[0]].startswith("و "):
                    out[a[0]] = str(a[1] * 1000)
    return "".join(out)


_L = r"\u0621-\u065F\u0670-\u06D3"
_HALF_DIALECT = re.compile(r"(?<![" + _L + r"])ونص(?![" + _L + r"])")
_POUND = re.compile(r"(?<![" + _L + r"])(جنيه|جنيها|جنيهات)(?![" + _L + r"])(?![ \t\r\n]+(?:مصري|مصرية|إسترليني|استرليني|سوداني|ذهب))")


# 口语高频词 → 标准语写法。只收量过有用、不和别的意思撞的；没收的和原因见文件头
WORDS = {key(k): v for v, ks in {
    "هنا": "هني هون هنيه", "غدا": "باجر بكره بكرا", "الآن": "الحين هلق دلوقتي دلوقت هسه", "كثيرا": "وايد كتير",
    "كيف حالك": "شلونك شلونج شلونكم كيفك ازيك", "أريد": "بدي عايز عاوز عايزه عاوزه ابغي ابغا", "تريد": "بدك تبي تبغي",
    "نريد": "بدنا نبغي", "كم": "قديش اديش", "مباشرة": "دغري", "نقود": "مصاري", "أحد": "حدا", "بكم السعر": "بكام",
    "جائع": "جعان جوعان", "كيف": "ازاي شلون", "جدا": "اوي", "اليوم": "النهارده", "أمس": "امبارح مبارح", "أين": "فين وين",
    "لماذا": "ليه ليش", "يخجل": "يتكسف بيتكسف", "غضبت": "اتعصبت", "أيضا": "كمان", "للنساء": "للنسوان", "النساء": "النسوان",
}.items() for k in ks.split()}
_WANT = key("أبي")
_NOT = key("ما")
_LEFT = key("شمال")
_TURN = {key(w) for w in "لف بتلف وبتلف تلف لفي خد خش ادخل عالشمال".split()}


def _words(text):
    ts = TOKEN.findall(text)
    ks = [key(t) if _is_word(t) else t for t in ts]

    def near(i, step):
        j = i + step
        while 0 <= j < len(ts) and _sp(ts[j]):
            j += step
        return ks[j] if 0 <= j < len(ts) and _is_word(ts[j]) else ""

    out = []
    for i, (t, k) in enumerate(zip(ts, ks)):
        if not _is_word(t):
            out.append(t)
        elif k == _WANT and near(i, -1) == _NOT:        # ما أبي → لا أريد（把前面的 ما 换成 لا）
            q = len(out) - 1
            while q >= 0 and _sp(out[q]):
                q -= 1
            out[q] = "لا"
            out.append("أريد")
        elif k == _WANT and near(i, 1)[:1] == "ا":      # 海湾话“我要”：后面是“我…”的动词才改，别的当“我父亲”不动
            out.append("أريد أن")
        elif k == _LEFT and near(i, -1) in _TURN:       # 拐弯后面的 شمال 是“左”，别处是“北”
            out.append("يسار")
        elif k in WORDS:
            out.append(WORDS[k])
        elif k[:1] == "و" and k[1:] in WORDS:
            out.append("و" + WORDS[k[1:]])
        else:
            out.append(t)
    return "".join(out)


def normalize(text):
    if not re.search(r"[\u0600-\u06FF]", text or ""):
        return text
    t = _words(_numbers(text))
    t = _HALF_DIALECT.sub("ونصف", t)
    t = _POUND.sub(lambda m: m.group(1) + " مصري", t)
    return t


CASES = [
    ("حرارتي كانت تمانية وتلاتين الصبح", "حرارتي كانت 38 الصبح"),
    ("غرفة تمانمية وأربعة", "غرفة 804"),
    ("رحلتي إي كي ثلاثمية وسبعة لدبي", "رحلتي إي كي 307 لدبي"),
    ("دي بألف وميتين جنيه", "دي ب 1200 جنيه مصري"),
    ("الصعود يبدأ الساعة عشرة إلا ربع", "الصعود يبدأ الساعة 9:45"),
    ("هكون هناك الساعة إحدعش", "هكون هناك الساعة 11:00"),
    ("الساعة وحدة ونص", "الساعة 1:30"),
    ("خليها عشرة ونص", "خليها 10 ونصف"),
    ("تمانية وتلاتين ونص", "38.5"),
    ("ثمانية ثلاثة صفر اثنان", "8302"),
    ("بين خمسة عشر وثمانية عشر ألف يوان", "بين 15000 و 18000 يوان"),
    ("سنة ألفين وخمسة وعشرين", "سنة 2025"),
    ("ألف شكر", "ألف شكر"),
    ("المية سخنة", "المية سخنة"),
    ("عايز مية", "أريد مية"),
    ("مية وخمسين جنيه زيادة", "150 جنيه مصري زيادة"),
    ("الست دي", "الست دي"),
    ("ست ساعات", "6 ساعات"),
    ("لست متأكدا", "لست متأكدا"),
    ("واحد سلطة", "واحد سلطة"),
    ("اتنين كبار واتنين أطفال", "2 كبار و 2 أطفال"),
    ("تلاتة وأربعة", "3 و 4"),
    ("خمسة بالمية", "5 بالمية"),
    ("ثلاثة آلاف وخمسمئة", "3500"),
    ("بخمسين دولار", "ب 50 دولار"),
    ("كل تمن ساعات", "كل 8 ساعات"),
    ("جنيه إسترليني", "جنيه إسترليني"),
    ("دي بألف وميتين جنيه، شغل يدوي", "دي ب 1200 جنيه مصري، شغل يدوي"),
    ("تلاتة بميّة وعشرة، وهاد آخر سعر", "3 ب 110، وهاد آخر سعر"),
    ("والسريع ثلاثة لأربعة أيام", "والسريع 3 ل 4 أيام"),
    ("الفطور من الساعة سبعة لعشرة.", "الفطور من الساعة 7:00 ل 10."),
    ("إحنا أربعة، اتنين كبار", "إحنا 4، 2 كبار"),
    ("لسه ما وصلش؟ لأ، لسه.", "لسه ما وصلش؟ لأ، لسه."),
    ("تقدر تنزل لميتين وخمسين؟", "تقدر تنزل ل 250؟"),
    ("هل لديكم طاولة لأربعة أشخاص؟", "هل لديكم طاولة ل 4 أشخاص؟"),
    ("لست أدري، أنت لستة يابانيا", "لست أدري، أنت لستة يابانيا"),
    ("شكلت الولايات الثلاث عشرة أولا حكومة", "شكلت الولايات الثلاث عشرة أولا حكومة"),
    ("حتى لو بعد مليون سنة", "حتى لو بعد مليون سنة"),
    ("سرق من البنك ميت مليون دولار", "سرق من البنك 100000000 دولار"),
    ("الراجل ميت من الجوع", "الراجل ميت من الجوع"),
    ("فيها بطاقتان بنكيتان وألف يوان نقدًا", "فيها بطاقتان بنكيتان وألف يوان نقدًا"),
    ("ثلاثة ملايين ونص", "3500000"),
    ("ألفين ونص", "2500"),
    ("ألو، أبي أطلب توصيل.", "ألو، أريد أن أطلب توصيل."),
    ("ما أبي غرفة داخلية.", "لا أريد غرفة داخلية."),
    ("أبي يشتغل في البنك", "أبي يشتغل في البنك"),
    ("يمه، شلونج؟ وحشتيني وايد.", "يمه، كيف حالك؟ وحشتيني كثيرا."),
    ("بتضلك ماشي دغري وبتلف شمال عند الجامع.", "بتضلك ماشي مباشرة وبتلف يسار عند الجامع."),
    ("شمال المدينة", "شمال المدينة"),
    ("وبدّي كيس كبير كمان", "وأريد كيس كبير أيضا"),
    ("آخر كلام بكام؟", "آخر كلام بكم السعر؟"),
    ("أنا مسافر بعد بكرا.", "أنا مسافر بعد غدا."),
]

if __name__ == "__main__":
    bad = 0
    for src, want in CASES:
        got = normalize(src)
        if got != want:
            bad += 1
            print("不对:", src, "→", got, "| 应为", want)
    print("自测", len(CASES) - bad, "/", len(CASES))
    for ln in sys.stdin if not sys.stdin.isatty() else []:
        print(normalize(ln.rstrip("\n")))
    sys.exit(1 if bad else 0)
