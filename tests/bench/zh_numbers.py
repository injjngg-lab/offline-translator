"""中文识别结果里的汉字数字改写成阿拉伯数字（D-017L，App: asr/ZhNumbers.kt，两边逐条一致）。

为什么：普通话高质量档的 Qwen3-ASR 把数字全写成汉字（“十五分钟”“二百六十八”“一八八九年”），快速档 SenseVoice 写阿拉伯数字
（“15分钟”“268”“1889年”）。同一句话两档写法不一样，翻译模型拿到汉字数字更容易译错金额/时间（D-014L：关键信息 85→81%）。
sherpa 自带的中文数字规则太激进（“一下子”→“1下子”），所以自己写，只改有把握的三类：
1. 带“十百千万”的多位数：十五、二十八、二百六十八、八百零八、十万三千。后面跟“来/多/几/余”的约数不动；“十分”“千万”“万一”
   “百分之”“一五一十”这类词不动。
2. 四位年份：一八八九年 → 1889年。其他一位一位念的号码（房号、尾号、电话）不动——参考文本里它们本来就多写汉字。
3. 一位数 + 明确的量词：五分钟、两号线、三公斤、八块、六岁、二十八寸里的个位数；“N点M”的钟点（八点四十 → 8点40、九点半 → 9点半）。
   单独的“一点”“一下”“一些”“两个人”不动。
4. D-035L（12-25）：换成小米普通话模型后，数字全是汉字（SenseVoice 自带转换），按 R87“统一阿拉伯数字”再补：
   一位一位念的号码三位以上（幺六幺八房 → 1618房、二零零五 → 2005），“三四五个”这种挨着数的约数不动；
   百分之几（→ 20%，“百分之百”“百分之八九十”不动）；几点几的小数（六点五级、零点五、三点一四）；
   日期（八月十五日 → 8月15日，“八月”单独说不动）；几号会议室/楼/线。
5. 12-27 真机包 3f091bd：型号里紧挨英文字母的汉字数字（S九T → S9T、ET五T → ET5T、一T五 → 1T5、A四纸 → A4纸）。
   字母在前、数字在句中时，后面是量词（个/下/些/点/次/步/代……）不改；单个“一”后面接汉字一律不改（FBI一步、X一代、Sam一起）；
   数字在字母前时，只在前面不是汉字（句首、空格、标点）或“数字-字母-数字”时改（“唯一ID”不动）。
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
# 一位一位念的号码（三位以上）
_CODE = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺点])([零〇幺一二三四五六七八九]{3,})(?![" + _DIG + r"十百千万亿幺])")
_RUNS = {"一二三四五六七八九"[i:j] for i in range(9) for j in range(i + 3, 10)}
_RUNS |= {w[::-1] for w in _RUNS}   # 挨着数（三四五个、三二一开始）：约数、数数，不是号码
# G5（12-27 真机 S九T、ET五T）：字母加数字的型号（车型、手机、航班、座位）。和 ZhNumbers.kt 同步。
# ① 两边都是字母：一律改（S九T、ET五T、iPhone十五Pro）。
# ② 只有前面是字母：两位或带“十”的（iPhone十五、MU五七三五）后面不接数字、“十百千万”、量词就改；单独一位要前面是大写字母，
#    后面只能是结尾、标点、字母或“号型款”（“一”）；二～九只要后面不接数字、“十百千万”、量词，免得 DIY一批、FBI一步、AI一键 被改。
# ③ 只有后面是单个大写字母（五G、四S店、三D、六E）：前面不能是数字或字母，T恤不算。
_MD = "零〇幺一二三四五六七八九"
_MP = r"[\s，。！？、；：,.!?;:）)」』\"'…~-]"
_MULTI = "(十[一二三四五六七八九]?|[二三四五六七八九]十[一二三四五六七八九]?|[" + _MD + "]{2})"
_MODEL_BOTH = re.compile(r"(?<=[A-Za-z])(十[一二三四五六七八九]?|[二三四五六七八九]十[一二三四五六七八九]?|[" + _MD + "]{1,2})(?=[A-Za-z])")
_MODEL_PRE = re.compile(r"(?<=[A-Z])([二三四五六七八九])(?![" + _DIG + r"十百千万亿幺点个只件台部张块元岁天年月倍层位人分维日回腰又])"
                        r"|(?<=[A-Z])([一幺零〇])(?=" + _MP + r"|$|[A-Za-z号型款])"
                        r"|(?<=[A-Za-z])" + _MULTI + r"(?![" + _DIG + r"十百千万亿幺点个只件台部张块元岁天年月倍层位人分维腰又])")
_MODEL_POST = re.compile(r"(?<![" + _DIG + r"十百千万亿幺第点0-9A-Za-z])([一二三四五六七八九])(?=[A-Z](?![A-Za-z]))(?!T恤)")
_DEC_UNIT = (r"(?:倍|万|亿|公斤|公里|公分|千克|千米|厘米|毫米|毫升|平米|平方|英寸|英里|斤|米|克|吨|升|寸|元|块钱|级|折|度|赫兹|个百分点|G|g|K|k|M|%)")
_PCT = re.compile(r"百分之([" + _DIG + r"十百]+?)(?:点([" + _DIG + r"]+?))?(?=(?:一[般些样下直起定点旦共])|[^" + _DIG + r"十百千万亿几多]|$)")
# 小数：零点几、几点几几（钟点的“零五”“四十”先归钟点）、几点几 + 单位
_DEC = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺有点])(?:([零〇])点([" + _DIG + r"]+)(?![" + _DIG + r"到过刚])|([" + _DIG + r"十百]+)点([一二三四五六七八九][" + _DIG + r"]+)|([" + _DIG
                  + r"十百]+)点([一二三四五六七八九])(?=" + _DEC_UNIT + r"))(?![" + _DIG + r"十百千点])")
_MON = r"(十[一二]?|[一二三四五六七八九]|1[0-2]|[1-9])月"
_DATE = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺个\d])" + _MON + r"(?:(三十一?|二?十[一二三四五六七八九]?|[一二三四五六七八九](?=日|号))(日|号|)|(?=份|底|初|中旬|上旬|下旬|\d))")
_YMON = re.compile(r"(?<=\d年)(十[一二]?|[一二三四五六七八九])(?=月)")
_NO = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺\d])([一二三四五六七八九])(?=号[会楼桌房门车登柜窗机馆厅院库船])")
_TEN = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺几数\d])十(?=" + _UNITS_ONE + r"|元)")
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


def models(text):
    """只做字母加数字型号（S九T → S9T）；日语识别结果也用（M十六ライフル → M16ライフル）"""
    def code(s):
        return "".join("1" if c == "幺" else str(D[c]) for c in s)

    def model(m):
        g = m.group(1) or m.group(2) or m.group(3)
        return str(_sect(g)) if "十" in g else code(g)

    text = _MODEL_BOTH.sub(model, text)
    text = _MODEL_PRE.sub(model, text)
    return _MODEL_POST.sub(lambda m: code(m.group(1)), text)


def normalize(text):
    if not text or not re.search(_NUM + "|幺", text):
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


_TAIL = re.compile("(?:百分之|[" + _DIG + "十]+月)?[" + _DIG + "幺十百千万点半]+.{0,2}$", re.S)


def stream_safe(partial):
    """译文一个字一个字往外出时用：末尾还没出完的数字（数字后面不足 2 个字，量词/“多、来”还没看到）先不显示，
    前面的照常统一写法——这样已经显示的字不会回头改。整句出完再用 normalize。"""
    m = _TAIL.search(partial)
    if not m:
        return normalize(partial)
    return normalize(partial[:m.start()])


_CJK = re.compile(r"[\u4e00-\u9fff]")
_MODEL = re.compile(r"(?<![" + _DIG + r"十百千万亿第幺])([零〇一二三四五六七八九]{1,3})(?![" + _DIG + r"十百千万亿幺])")
_MODEL_MEASURE = "个下些点样次种件位只条张句遍把份会天周起直定般共倍岁步代分人口年月号维"


def _is_lat(c):
    return c.isascii() and c.isalpha()


def _model(text):
    """型号里紧挨英文字母的汉字数字 → 阿拉伯数字（S九T → S9T、ET五 → ET5、一T五 → 1T5）"""
    def rep(m):
        a, b = m.start(), m.end()
        prev = text[a - 1] if a > 0 else ""
        nxt = text[b] if b < len(text) else ""
        left, right = _is_lat(prev), _is_lat(nxt)
        ok = False
        if left and (right or (nxt != "" and nxt in "0123456789")):
            ok = True
        elif left:
            # “一”后面多半是词（FBI一步、X一代、Sam一起），只在句末/标点/空格前改；其他数字后面不是量词就改
            if m.group(1) == "一":
                ok = nxt == "" or not _CJK.match(nxt)
            else:
                ok = nxt == "" or nxt not in _MODEL_MEASURE
        elif right:
            k = b
            while k < len(text) and _is_lat(text[k]):
                k += 1
            after = text[k] if k < len(text) else ""
            ok = (prev != "" and prev in "0123456789") or not _CJK.match(prev or " ") or (after != "" and (after in "0123456789" or after in D))
        return "".join(str(D[c]) for c in m.group(1)) if ok else m.group(1)
    return _MODEL.sub(rep, text)


def _normalize(text):
    def code(s):
        return "".join("1" if c == "幺" else str(D[c]) for c in s)

    text = models(text)

    def num(s):
        """整数部分：二十三 → 23、八零二 → 802；说不准的返回 None"""
        if re.search("[十百]", s):
            return _sect(s)
        return code(s) if len(s) == 1 or (len(s) >= 3 and s not in _RUNS) else None

    text = _YEAR.sub(lambda m: code(m.group(1)), text)

    def pct(m):
        v = num(m.group(1))
        if v is None or m.group(1) == "百":
            return m.group(0)
        return f"{v}{'.' + code(m.group(2)) if m.group(2) else ''}%"

    def dec(m):
        a, b = next((m.group(i), m.group(i + 1)) for i in (1, 3, 5) if m.group(i))
        v = num(a)
        return m.group(0) if v is None or b in _RUNS else f"{v}.{code(b)}"

    def date(m):
        mon = m.group(1)
        mon = mon if mon.isdigit() else _clock_hour(mon)
        return f"{mon}月{_clock_hour(m.group(2))}{m.group(3)}" if m.group(2) else f"{mon}月"

    text = _PCT.sub(pct, text)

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
    out = _DEC.sub(dec, out)
    out = _CODE.sub(lambda m: m.group(1) if m.group(1) in _RUNS else code(m.group(1)), out)
    out = _YMON.sub(lambda m: _clock_hour(m.group(1)), out)
    out = _DATE.sub(date, out)
    out = _NO.sub(lambda m: str(D[m.group(1)]), out)
    out = _TEN.sub("10", out)
    out = _HOUR_PRE.sub(lambda m: _clock_hour(m.group(1)) + "点", out)
    out = _HOUR_POST.sub(lambda m: _clock_hour(m.group(1)) + "点", out)
    text = out
    out = _COMPOUND.sub(comp, out)
    out = re.sub(r"(?<![" + _DIG + r"十百千万亿第幺有\d])([一二两三四五六七八九])(?=点(?:\d|半))", lambda m: str(D[m.group(1)]), out)
    out = _SINGLE.sub(lambda m: str(D[m.group(1) or m.group(2)]), out)
    return _model(out)
