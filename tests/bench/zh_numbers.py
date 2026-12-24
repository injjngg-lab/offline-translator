"""中文识别结果里的汉字数字改写成阿拉伯数字（D-017L，App: asr/ZhNumbers.kt，两边逐条一致）。

为什么：普通话高质量档的 Qwen3-ASR 把数字全写成汉字（“十五分钟”“二百六十八”“一八八九年”），快速档 SenseVoice 写阿拉伯数字
（“15分钟”“268”“1889年”）。同一句话两档写法不一样，翻译模型拿到汉字数字更容易译错金额/时间（D-014L：关键信息 85→81%）。
sherpa 自带的中文数字规则太激进（“一下子”→“1下子”），所以自己写，只改有把握的三类：
1. 带“十百千万”的多位数：十五、二十八、二百六十八、八百零八、十万三千。后面跟“来/多/几/余”的约数不动；“十分”“千万”“万一”
   “百分之”“一五一十”这类词不动。
2. 四位年份：一八八九年 → 1889年。其他一位一位念的号码（房号、尾号、电话）不动——参考文本里它们本来就多写汉字。
3. 一位数 + 明确的量词：五分钟、两号线、三公斤、八块、六岁、二十八寸里的个位数；“N点M”的钟点（八点四十 → 8点40、九点半 → 9点半）。
   单独的“一点”“一下”“一些”“两个人”不动。
"""
import os
import re

D = {"零": 0, "〇": 0, "一": 1, "二": 2, "两": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9}
U = {"十": 10, "百": 100, "千": 1000}
_DIG = "零〇一二两三四五六七八九"
_NUM = "[" + _DIG + "十百千万]"
# 多位数：至少含一个“十/百/千/万”，长度 ≥2
_COMPOUND = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺])(" + _NUM + r"{2,})(?![" + _DIG + r"十百千万亿])")
_SKIP_AFTER = "来多几余把"
_SKIP_WORDS = {"十分", "千万", "万一", "百万", "十万", "一十", "万千", "千百", "百千", "万万", "十百", "百十", "千千", "百百", "十十"}
_UNITS = r"(?:分钟|小时|秒钟|公斤|公里|公分|厘米|毫米|毫升|英寸|英里|块钱|号线|块|元|岁|寸|度|楼|排|折|斤|米|克|页|路)"
# “一”只在不会撞词的量词前改（一块儿、一度、一路、一排、一米多高……不动）
_UNITS_ONE = r"(?:分钟|小时|秒钟|公斤|公里|公分|厘米|毫米|毫升|英寸|英里|块钱|号线)"
_SINGLE = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺点])(?:([" + _DIG[3:] + r"])(?=" + _UNITS + r")|(一)(?=" + _UNITS_ONE + r"))")
_YEAR = re.compile(r"(?<![" + _DIG + r"幺])([" + _DIG + r"]{4})(?=年)")
# 钟点：N点半、N点M（M 是两位以上的分钟数，或后面明写“分”）；“一点都不”“三点一四”“有一点”不动
_CLOCK = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺有])([一二两三四五六七八九]|十[一二]?)(点)(半|[一二三四五]?十[一二三四五六七八九]?|[零〇][一二三四五六七八九]|[一二三四五六七八九](?=分))(?![" + _DIG + r"十百千万亿])")


# 不许动的说法（人名地名、成语、新词：五十岚、八千代、明十三陵、双十一、十八禁、五十步笑百步……），整词原样保留。
# 清单 app/src/main/assets/asr/zh_num_keep.txt 由 gen_zh_num_keep.py 从各词表 + 成语表生成，App 和这里读同一份。
_KEEP_FILE = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))),
                          "app", "src", "main", "assets", "asr", "zh_num_keep.txt")


def _load_keep(path=_KEEP_FILE):
    try:
        ws = [x.strip() for x in open(path, encoding="utf-8") if x.strip() and not x.startswith("#")]
    except OSError:
        return []
    return sorted(set(ws), key=lambda w: (-len(w), w))


KEEP = _load_keep()
_PUA = 0xE000   # 保留词先换成私用区的占位字符（一个词一个），改完数字再换回来


# 整点：前面有时间词（下午三点、到三点），或后面是“钟/整/左右/前/后/见/出发/开会/开始”或句末（三点见、两点左右）才改；
# “这三点很重要”“第三点”“有三点建议”不动。“一点”只在前面有时间词时才算钟点。
_HOUR_PRE = re.compile(r"(?:(?<=上午|下午|早上|晚上|中午|凌晨|傍晚|今晚|明晚|明早)|(?<=到|从))(十[一二]?|[一二两三四五六七八九])点(?![" + _DIG + r"十百千万亿\d])")
_HOUR_POST = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺有这那几\d])(十[一二]?|[二两三四五六七八九])点(?=钟|整|左右|之前|之后|以前|以后|前|后|见|出发|开会|开始|[，。！？,.!?]|$)")


def _sect(t):
    """万以内的汉字数 → 整数；一位一位念的号码、“三千五”这类省略说法返回 None"""
    if not t:
        return 0
    tot, cur, last_unit, zero = 0, None, 10000, False
    for i, ch in enumerate(t):
        if ch in D:
            if cur is not None:
                return None   # 两个数字连着：一位一位念的号码
            if D[ch] == 0:
                if zero or i == len(t) - 1:
                    return None
                zero = True
                continue
            cur = D[ch]
        else:
            u = U[ch]
            if u >= last_unit:
                return None
            if cur is None:
                if ch != "十" or (i != 0 and not zero):
                    return None
                cur = 1
            tot += cur * u
            last_unit, cur, zero = u, None, False
    if cur is not None:
        if last_unit > 10 and last_unit != 10000 and not zero:
            return None   # 二百五、三千五：省略说法不改
        tot += cur
    return tot


def _value(s):
    """汉字多位数 → 整数；不合语法的返回 None"""
    if "万" in s:
        a, b = s.split("万", 1)
        if "万" in b or not a or (len(b) == 1 and b in D):
            return None   # “一万二”这类省略说法不改
        va, vb = _sect(a), _sect(b)
        if va is None or vb is None or va == 0:
            return None
        return va * 10000 + vb
    return _sect(s)


def _clock_hour(h):
    return str(D[h]) if h in D else str(_sect(h))


def normalize(text):
    if not text or not re.search(_NUM, text):
        return text
    held = []
    for w in KEEP:
        if w in text and len(held) < 6000:
            text = text.replace(w, chr(_PUA + len(held)))
            held.append(w)
    out = _normalize(text)
    for i, w in enumerate(held):
        out = out.replace(chr(_PUA + i), w)
    return out


_TAIL = re.compile("[" + _DIG + "十百千万点半]+.{0,2}$", re.S)


def stream_safe(partial):
    """译文一个字一个字往外出时用：末尾还没出完的数字（数字后面不足 2 个字，量词/“多、来”还没看到）先不显示，
    前面的照常统一写法——这样已经显示的字不会回头改。整句出完再用 normalize。"""
    m = _TAIL.search(partial)
    if not m:
        return normalize(partial)
    return normalize(partial[:m.start()])


def _normalize(text):
    text = _YEAR.sub(lambda m: "".join(str(D[c]) for c in m.group(1)), text)

    def comp(m):
        s = m.group(1)
        if not re.search("[十百千万]", s) or s in _SKIP_WORDS or s == "十":
            return s
        nxt = text[m.end():m.end() + 1]
        if nxt and nxt in _SKIP_AFTER:
            return s
        if s.startswith("十分") and nxt != "钟":
            return s
        if s == "一千零一" and nxt == "夜":
            return s
        if nxt == "之" or text[max(0, m.start() - 3):m.start()] in ("百分之", "千分之"):
            return s
        v = _value(s)
        if v is None or v < 10:
            return s
        if s.endswith("万"):
            return f"{v // 10000}万"
        return str(v)

    # 钟点先做（“十点十分”“十一点二十”里的“十分”“二十”要跟着钟点一起改）
    def clock(m):
        h, sep, mm = m.group(1), m.group(2), m.group(3)
        if mm == "半":
            return _clock_hour(h) + "点半"
        zero = mm[0] in "零〇"
        v = D[mm] if mm in D else _sect(mm[1:] if zero else mm)
        if v is None or v >= 60:
            return m.group(0)
        return f"{_clock_hour(h)}点{'0' if zero else ''}{v}"

    out = _CLOCK.sub(clock, text)
    out = _HOUR_PRE.sub(lambda m: _clock_hour(m.group(1)) + "点", out)
    out = _HOUR_POST.sub(lambda m: _clock_hour(m.group(1)) + "点", out)
    text = out
    out = _COMPOUND.sub(comp, out)
    out = re.sub(r"(?<![" + _DIG + r"十百千万亿第幺有\d])([一二两三四五六七八九])(?=点(?:\d|半))", lambda m: str(D[m.group(1)]), out)
    out = _SINGLE.sub(lambda m: str(D[m.group(1) or m.group(2)]), out)
    return out
