"""成人语境下翻译前的整理：去掉口头重复、补上识别漏掉的断句、把长话拆成短句分别翻译，再把译文接起来。
App 里的 mt/SpeechSegmenter.kt 必须与这里逐条一致（单元测试用 segment_expected.json 核对）。

为什么要拆：1.8B 翻译模型遇到一长串没有主语的短句（床上说话就是这样）会把人称、结构搅在一起，
词表提示一多还互相打架；一句一句翻，每句只带自己的提示，结果稳得多。只在成人语境用，普通对话不动。
"""
import re

NOSPACE = {"zh", "ja", "th"}  # 不用空格分词的语言：按字数算长度
HARD = "。？！?!…；;؟؛\n"
SOFT = "，,、،"
_CJK = "一-鿿"
_Q_START = "能不能|可不可以|可以不可以|有没有|是不是|想不想|要不要"
# 这些字后面不补逗号：主语（你能不能）、动词（想知道是不是）、以及会被拆坏的词（但是/不是、可是/不是、需要/不要、所有/没有）
_NO_BREAK_BEFORE = "你我他她它您们这那的地得不要想看问说道知就都还才也又但可总于只算正真若如既老却便倒需重主所没"
_TAIL = "啊呀哇哦噢嗯呃"
_WS = " \t\r\n\u00a0\u3000"

_RE_REPEAT = re.compile(rf"([{_CJK}]{{3,12}}?)(?:[，,、 ]*\1)+(?=[{_CJK}])(?![{_TAIL}])")
_RE_HM = re.compile(rf"(?<=[{_CJK}])(?<![{_TAIL}哼])嗯(?=[{_CJK}])(?![{_TAIL}哼])")
_RE_MA = re.compile(rf"吗(?=[{_CJK}])(?!啡)")
_RE_QQ = re.compile(rf"(?<=[{_CJK}]{{5}})(?<![{_NO_BREAK_BEFORE}])(?={_Q_START})")
# 一句问话后面紧跟着“有…吗/能…吗/可以…吗”收尾（能不能操你的逼有口交吗、是裸口还是带套口能口爆吗）
_RE_Q_TAIL = re.compile(rf"(?<![{_CJK}])((?:{_Q_START}|是[{_CJK}]+?还是)[{_CJK}]{{2,}}?)(?<![{_NO_BREAK_BEFORE}])((?:有|能|可以)[{_CJK}]{{1,6}}吗)(?![{_CJK}])")


# 一串不带标点的指令（“龟头舔蛋蛋吸蛋蛋”）：部位名后面紧跟“动作+部位”时断开，否则会被当成一句（“龟头去舔蛋蛋”）
_PARTS = "龟头|蛋蛋|乳头|奶头|屁眼|阴蒂|奶子"
_RE_PART_VERB = re.compile(rf"(?<={_PARTS})(?=[舔吸含亲揉咬](?:我的|你的|爸爸的)?(?:{_PARTS}|鸡巴|逼))")
_RE_OPEN_MOUTH = re.compile(rf"(?<=嘴张开)(?=[{_CJK}])(?![点些了啊呀吧嘛着])")


def tidy(text, lang):
    """只处理中文识别结果：
    1. 说到一半重来的重复并成一次（想不想要想不想要爸爸的… → 想不想要爸爸的…）。只并 3–12 个汉字的单位，
       两个字的（爸爸爸爸、好好）不动，数字字母不动；重复完就结束的（我要到了我要到了！）是强调，不动。
    2. 句中单独的“嗯”是说话人的停顿，换成逗号。
    3. “吗”后面还接着话，补一个问号。
    4. 一口气连着问两句（…能不能…），第二个问句前补逗号（前面至少 5 个字，且不是 你/我/这 这类主语）；
       问句后面紧跟“有…吗/能…吗”收尾的，中间也补逗号。
    5. 一串不带标点的指令（龟头舔蛋蛋吸蛋蛋），部位名后面紧跟“动作+部位”的地方补逗号；“嘴张开”后面接着别的话也补。"""
    if lang != "zh":
        return text
    prev = None
    while prev != text:
        prev = text
        text = _RE_REPEAT.sub(r"\1", text)
    text = _RE_HM.sub("，", text)
    text = _RE_MA.sub("吗？", text)
    text = _RE_QQ.sub("，", text)
    text = _RE_Q_TAIL.sub(r"\1，\2", text)
    text = _RE_PART_VERB.sub("，", text)
    text = _RE_OPEN_MOUTH.sub("，", text)
    return text


def _len(s, lang):
    return len(s) if lang in NOSPACE else (len(s) + 2) // 3


def split(text, lang, soft_over=18, whole_max=20):
    """整句不超过 whole_max 个字（英/越/韩按 3 个字母算 1）就不拆：短短两三句连在一起翻，上下文更完整。
    超过了先按句末标点拆；中文里一句超过 soft_over 个字再按逗号拆，不到 3 个字的小片段并到后一段（最后一段并到前一段）。
    只有中文按逗号拆：中文口语一串短句都不带主语，其他语言没有这个问题，拆了反而丢上下文。"""
    text = text.strip()
    if not text.strip(SOFT + HARD + " "):
        return []
    if _len(text, lang) <= whole_max:
        return [text]
    if lang in NOSPACE:
        sents = _RE_SENT_NOSPACE.findall(text)
    else:
        # 英语、越南语、韩语、阿拉伯语：句末标点后面跟空白才算断句（3.5、U.S. 不拆）
        sents = _RE_SENT_SPACE.split(text)
    out = []
    for s in sents:
        s = s.strip()
        if not s.strip(SOFT + HARD + " "):
            continue
        if lang != "zh" or _len(s, lang) <= soft_over:
            out.append(s)
            continue
        cur = ""
        for p in re.findall(r"[^，,、]+[，,、]*", s):
            if not cur:
                cur = p
            elif _len(cur.rstrip(SOFT + " "), lang) < 3:
                cur += p
            else:
                out.append(cur)
                cur = p
        if cur:
            if out and _len(cur.rstrip(SOFT + HARD + " "), lang) < 3 and out[-1][-1] in SOFT:
                out[-1] += cur
            else:
                out.append(cur)
    return out


def clean_piece(p, lang):
    """送去翻译的片段：去掉末尾的逗号；中文再去掉句尾的语气字（屁股抬起来啊 → 屁股抬起来），
    剩下不到 3 个字的不去（好爽啊）。句末标点保留。"""
    p = p.strip().rstrip(SOFT + " ")
    if lang == "zh":
        m = re.fullmatch(rf"(.*?[{_CJK}]{{3}})[{_TAIL}]+([{re.escape(HARD)}]*)", p, re.S)
        if m and m.group(1)[-1] not in _TAIL:
            p = m.group(1) + m.group(2)
    return p


def is_question(piece, lang):
    p = piece.rstrip(" ")
    if p.endswith(("?", "？")):
        return True
    if lang != "zh":
        return False
    p = p.rstrip(HARD + _TAIL)
    return bool(re.search(r"(吗|呢|么|没有)$", p) or re.search(rf"([{_CJK}])不\1", p) or re.search(rf"^({_Q_START})", p))


def polish(out, src_piece, src, tgt, sole=False, more=False):
    """一段译文的收尾：去掉首尾空白和结尾的逗号；英语/越南语句首字母大写；原文是问句而译文没有问号就补上。
    分成几段翻的（sole=False）每段没有句末标点还要补句号，好接成一整段；整句只有一段时不补句号。
    D-007E（真机诊断 340c67d：长句在逗号处切开后每块补句号，译文中间断成两句）：原文这一块本身没以句末标点结尾（句中切开的），
    不补句号；后面还有块（more=True）就补逗号接上。中文译文统一全角标点、金额满万按“万/亿”写（zh_tidy）。"""
    t = out.strip()
    while t and t[-1] in ",，、":
        t = t[:-1].rstrip()
    if not t:
        return t
    if tgt in ("en", "vi") and t[0].islower():
        t = t[0].upper() + t[1:]
    if tgt == "zh":
        t = zh_tidy(t)
    q = is_question(src_piece, src)
    wide = tgt in ("zh", "ja")
    if q and t[-1] in ".。" and not t.endswith(("..", "。。")):
        t = t[:-1].rstrip()
        if not t:
            return t
    mid = not sole and ends_soft(src_piece)
    if mid and not q:
        if t[-1] in ".。" and not t.endswith(("..", "。。", "...")):
            t = t[:-1].rstrip()
            if not t:
                return t
        if more and t[-1] not in END_OK + "—":
            t += "，" if wide else ","
        return t
    if t[-1] not in END_OK:
        if q:
            t += "？" if wide else "?"
        elif not sole:
            t += "。" if wide else "."
    return t


def ends_soft(piece):
    """原文这一块是不是在句中逗号处切开的（以逗号、顿号、冒号结尾；切块时逗号留在前一块）"""
    p = piece.strip(_WS)
    return bool(p) and p[-1] in ",，、:：،"


_RE_ZH_COMMA = re.compile(rf"(?<=[{_CJK}”’）」』])[ ]*,[ ]*|(?<![0-9]),[ ]*(?=[{_CJK}“‘（「『])")
_RE_ZH_Q = re.compile(rf"(?<=[{_CJK}”’）」』0-9%])[ ]*\?")
_RE_ZH_EX = re.compile(rf"(?<=[{_CJK}”’）」』])[ ]*!")
_RE_ZH_COLON = re.compile(rf"(?<=[{_CJK}])[ ]*:[ ]*")
_RE_ZH_SEMI = re.compile(rf"(?<=[{_CJK}])[ ]*;[ ]*")
_RE_ZH_DOTS = re.compile(r"\.{3,}|。{3,}|…+")
_RE_ZH_PERIOD = re.compile(rf"(?<=[{_CJK}”’）」』])\.(?![0-9.])")
_RE_ZH_MONEY = re.compile(r"(?<![0-9.,])([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{5,})(?![0-9.,])(?=[ ]*(?:元|美元|人民币|欧元|英镑|日元|港元|港币|韩元|泰铢|越南盾|澳元|加元|新元|卢比|块钱|块))")


def _wan(m):
    n = int(m.group(1).replace(",", ""))
    for unit, div in (("亿", 10 ** 8), ("万", 10 ** 4)):
        if n >= div and n % (div // 100) == 0:
            v = n // (div // 100)
            whole, frac = divmod(v, 100)
            return f"{whole}" + (f".{frac:02d}".rstrip("0") if frac else "") + unit
    return m.group(0)


def zh_tidy(t):
    """中文译文：半角标点换全角（快模型出半角、混元出全角，同一气泡里混着）；省略号统一“……”；金额满万写成“2.8万美元”“21亿元”"""
    t = _RE_ZH_DOTS.sub("……", t)
    t = _RE_ZH_COMMA.sub("，", t)
    t = _RE_ZH_Q.sub("？", t)
    t = _RE_ZH_EX.sub("！", t)
    t = _RE_ZH_COLON.sub("：", t)
    t = _RE_ZH_SEMI.sub("；", t)
    t = _RE_ZH_PERIOD.sub("。", t)
    return _RE_ZH_MONEY.sub(_wan, t)


END_OK = ".?!。？！…~～♡♥\"'”’)）"


def join(pieces, tgt):
    return ("" if tgt in ("zh", "ja") else " ").join(p for p in pieces if p)


def segments(text, lang, soft_over=18):
    return [q for q in (clean_piece(p, lang) for p in split(tidy(text, lang), lang, soft_over)) if q]


LONG_MAX = 100   # 超过这么多字的话要切块翻译
CHUNK_MAX = 70   # 切块翻译时每块最多这么多字
_RE_SENT_NOSPACE = re.compile(r"[^。？！?!…；;؟؛\n]+[。？！?!…；;؟؛\n]*")
_RE_SENT_SPACE = re.compile(rf"(?<=[.?!…;؟؛])[{_WS}]+|\n+")
_RE_PART_NOSPACE = re.compile(r"[^，,、]+[，,、]*")
_RE_SOFT_SPACE = re.compile(rf"(?<=[,;:،])[{_WS}]+")


def chunks(text, lang, long_max=LONG_MAX, chunk_max=CHUNK_MAX):
    """很长的一段话切成模型装得下的几块（App 里 SpeechSegmenter.chunks 的对照实现）。"""
    t = text.strip(_WS)
    if _len(t, lang) <= long_max:
        return [text]
    tight = lang in ("zh", "ja")
    sep = "" if tight else " "
    atoms = []
    sents = _RE_SENT_NOSPACE.findall(t) if lang in NOSPACE else _RE_SENT_SPACE.split(t)
    for raw in sents:
        s = raw.strip(_WS)
        if not s:
            continue
        if _len(s, lang) <= long_max:   # D-007E：单句不超过 long_max 整句送，不在逗号处切（原来按 chunk_max）
            atoms.append(s)
            continue
        parts = _RE_PART_NOSPACE.findall(s) if tight else _RE_SOFT_SPACE.split(s)
        for raw_part in parts:
            p = raw_part.strip(_WS)
            if not p:
                continue
            if _len(p, lang) <= chunk_max:
                atoms.append(p)
            elif tight:
                atoms.extend(p[i:i + chunk_max] for i in range(0, len(p), chunk_max))
            else:
                cur = ""
                for w in re.split(rf"[{_WS}]+", p):
                    if not w:
                        continue
                    if cur and _len(cur + " " + w, lang) > chunk_max:
                        atoms.append(cur)
                        cur = w
                    else:
                        cur = w if not cur else cur + " " + w
                if cur:
                    atoms.append(cur)
    out, cur = [], ""
    for a in atoms:
        if not cur:
            cur = a
        elif _len(cur + sep + a, lang) <= chunk_max:
            cur += sep + a
        else:
            out.append(cur)
            cur = a
    if cur:
        out.append(cur)
    return out or [text]
