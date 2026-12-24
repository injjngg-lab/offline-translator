"""实时字幕纯逻辑（R55 V1/V2）：灰字“两次一致才显示”+ 两行排版。

和 App 的 app/src/main/java/com/offlinetranslator/app/core/LiveCaption.kt 逐条对应（G-mirror：
改一边要改另一边；app/src/test/resources/live_caption_expected.json 由 gen_live_caption_expected.py 生成，
LiveCaptionTest 逐条核对）。

为什么要“两次一致”：滚动重识别每 0.5 秒出一次灰字，句尾那几个字常常这次这样、下次那样，
屏幕上就一直在跳（本机中文对白试跑：显示过又被擦掉的字 = 最终字数的 97%）。
做法同 LocalAgreement-2（Macháček 等 2023，whisper_streaming）：只显示连续两次结果里开头相同的部分；
已经显示过的不往回收（除非定稿把它改了）；没对上的尾巴先不显示，下一拍再看。
代价是新字晚一拍（约 0.5 秒）出现，所以另给一个“尾巴淡显”选项：一致的部分正常灰字，新尾巴更淡。
"""
import re
import unicodedata

CHAR_LANGS = {"zh", "ja", "th", "lo", "yue", "ko_char"}
MAX_LINES = 2
LEADING_VOWELS = set("\u0e40\u0e41\u0e42\u0e43\u0e44\u0ec0\u0ec1\u0ec2\u0ec3\u0ec4")


def tokens(text, lang):
    """切成可比较的小块：中日泰老按字（空格跟着前一个字），其余按词（带后面的空格）"""
    s = text or ""
    if lang in CHAR_LANGS:
        out = []
        for ch in s:
            if out and (ch.isspace() or unicodedata.category(ch).startswith("M")
                        or out[-1][-1] in LEADING_VOWELS):
                out[-1] += ch          # 空格、泰/老挝的上下元音符和声调符跟着前一个字；前置元音（เ แ โ ใ ไ）带上后一个字
            elif not ch.isspace():
                out.append(ch)
        return out
    return re.findall(r"\S+\s*", s)


def key(tok):
    """比较用：去掉标点、空白、大小写差别"""
    t = unicodedata.normalize("NFKC", tok).lower()
    return "".join(c for c in t if not c.isspace() and not unicodedata.category(c).startswith(("P", "S")))


def agree(a, b):
    """两串小块开头一致到哪：返回 (a 里几块, b 里几块)。纯标点块跳过不比（“您好，请问”和“您好请问”算一致），
    大小写不算差别；结束在最后一个对上的有字块之后。"""
    i = j = 0
    na = nb = 0
    while True:
        while i < len(a) and not key(a[i]):
            i += 1
        while j < len(b) and not key(b[j]):
            j += 1
        if i >= len(a) or j >= len(b) or key(a[i]) != key(b[j]):
            return na, nb
        i += 1
        j += 1
        na, nb = i, j


def covers(shown, cur):
    """cur 的开头和 shown 全部有字块一致"""
    na, _ = agree(shown, cur)
    return all(not key(t) for t in shown[na:])


class GrayAgreement:
    """一段没定稿的录音的灰字。每拍 feed(新识别结果) 返回 (稳定部分, 未稳定尾巴)。"""

    def __init__(self, lang):
        self.lang = lang
        self.prev = []      # 上一拍的小块
        self.shown = []     # 已经显示过的稳定小块（只增不回收）

    def feed(self, text):
        cur = tokens(text, self.lang)
        _, n = agree(self.prev, cur)
        _, m = agree(self.shown, cur)
        ok = covers(self.shown, cur)
        if ok and n > m:
            self.shown = cur[:n]          # 一致部分变长了：用这次的写法（标点可能补上了）
        elif ok:
            self.shown = cur[:m]          # 和已显示的不冲突：沿用这次写法
        elif sum(1 for t in cur[:n] if key(t)) >= sum(1 for t in self.shown if key(t)):
            self.shown = cur[:n]          # 连着两次都改了口、而且改后的一致部分不比原来短：才收回重显
            ok = True
        self.prev = cur
        tail = cur[len(self.shown):] if ok else []
        return "".join(self.shown).rstrip(), "".join(tail).rstrip()

    def reset(self):
        self.prev, self.shown = [], []


def display_width(s):
    """按显示宽度算：中日韩全角字 2，附加符号 0，其余 1"""
    w = 0
    for ch in s:
        if unicodedata.category(ch) in ("Mn", "Me"):
            continue                    # 泰/老挝上下的元音符、声调符不占宽度
        w += 2 if unicodedata.east_asian_width(ch) in ("W", "F") else 1
    return w


def layout(text, lang, max_cols, max_lines=MAX_LINES):
    """把一段字幕排成最多 max_lines 行，只留最后几行（新字在下面）。
    中日泰老可在任意字处断行；其余语言在空格处断行，单词太长才硬断。max_cols 按半角宽度算。"""
    s = re.sub(r"\s+", " ", text or "").strip()
    if not s:
        return []
    toks = tokens(s, lang)
    lines, cur = [], ""
    for t in toks:
        cand = cur + t
        if display_width(cand.rstrip()) <= max_cols or not cur:
            cur = cand
            while display_width(cur.rstrip()) > max_cols:      # 单个块就超长：硬断
                cut, w = 0, 0
                for i, ch in enumerate(cur):
                    w += display_width(ch)
                    if w > max_cols:
                        cut = i
                        break
                cut = max(cut, 1)
                lines.append(cur[:cut].rstrip())
                cur = cur[cut:]
        else:
            lines.append(cur.rstrip())
            cur = t
    if cur.strip():
        lines.append(cur.rstrip())
    return lines[-max_lines:]


_FILLERS = re.compile(r"(?i)(^|[\s,.;!?])(?:uh+|um+|uhm+|erm+|hmm+|mm+|ah+)(?=[\s,.;!?]|$)[,.]?")


def drop_fillers(text, lang):
    """英语口头填充词（uh、um、hmm…）不上字幕（App LiveCaption.dropFillers）"""
    if lang != "en":
        return text
    t = text
    for _ in range(3):
        t = _FILLERS.sub(lambda m: m.group(1), t)
    t = re.sub(r"\s{2,}", " ", t)
    t = re.sub(r"^[\s,.]+", "", t).strip()
    return t if any(c.isalnum() for c in t) else ""


# 只有声音、没有话的内容（喘息、呻吟、尖叫、哼声）被识别出来的样子：整句只由这些字/词组成才算。
# 有意思的应答不在里面（嗯好、不要、うん、ええ、응、yeah、ừ……照常出字幕）。
_NOISE_CHARS = {
    "zh": "啊阿呃额嗯恩唔哦噢喔哈呵嘿呜嗚嗷呼嘶哼嗬吁唉哎呀",
    "yue": "啊阿呃额嗯恩唔哦噢喔哈呵嘿呜嗚嗷呼嘶哼嗬吁唉哎呀",
    "ja": "あぁアァんンうぅウゥおぉオォはハふフひヒっッえぇエェー",
    "ko": "아으음하흐헉악흑윽앙읏",
}
_NOISE_KEEP = {"ja": {"うん", "ううん", "ええ", "おう", "はあ"}, "ko": set(), "zh": set(), "yue": set()}
_NOISE_WORD = re.compile(r"^(?:a+h*|aa+h+|o+h+|oo+|u+h+|m+h*|h+m+|(?:ha)+h*|(?:he){2,}h*|heh+|u+gh+|a+r*gh+|o+w+|e+h+|hu+h+|whoa+|á+|à+|ơ+|ớ+|ư+|ứ+)$")
_NOISE_TH = re.compile(r"^(?:อ[๊้๋]?า+ก*|อ๊ะ|อื้อ+|อืม+|อือ+|ฮือ+|ฮึ+|ອາ+|ອື+ມ*)+$")


# 日语拟声里还会出现的假名（すぅ、うわああ、うぐっ、キュッ）：这些字也能组成正经词（すぐ、わく），所以只在带小字/长音/促音、
# 或同一小截重复（すんすん）时才算没有内容
_NOISE_JA_EXT = "わワすスくクむムぐグゃャこコごゴげゲほホ"
_NOISE_JA_MARK = "ぁぃぅぇぉァィゥェォゃャっッー"
# 识别模型没听到话时编出来的说明，不是台词
_NOISE_DROP = {"台詞なし", "セリフなし", "无台词", "無台詞"}
# 中文模式下单独冒出来的英文虚词/单个字母（把喘气、咳嗽听成 “The.” “I.” “H.”），整截只有它才算
_ZH_STRAY_EN = {"the", "a", "an", "i", "it", "its", "and"}
_CJK_ALL = set("".join(_NOISE_CHARS[k] for k in ("zh", "ja", "ko")))


def _pieces(text):
    """按空白、标点切成小截（每截去掉大小写差别）"""
    out, cur = [], []
    for c in unicodedata.normalize("NFKC", text).lower():
        if c.isspace() or unicodedata.category(c).startswith(("P", "S")):
            if cur:
                out.append("".join(cur))
                cur = []
        else:
            cur.append(c)
    if cur:
        out.append("".join(cur))
    return out


def _repeats(p):
    """同一个字连着三个以上（うわあああ），或整截是两三个字重复两次以上（すんすん、ゲホゲホ）；ここ这种一字叠一次不算"""
    if re.search(r"(.)\1\1", p):
        return True
    n = len(p)
    return any(n % k == 0 and n // k >= 2 and p == p[:k] * (n // k) for k in (2, 3))


def _piece_noise(p, lang):
    if p in _NOISE_KEEP.get(lang, ()):
        return False
    own = _NOISE_CHARS[lang]
    if all(c in own for c in p):
        return True
    if lang == "ja" and all(c in own or c in _NOISE_JA_EXT for c in p) and (any(c in _NOISE_JA_MARK for c in p) or _repeats(p)):
        return True
    if lang in ("zh", "yue"):
        # 中文视频里把呻吟、喘气听成别的语言：整截只有日韩拟声字（うあ、はぁ）、英文拟声词（Oh、Mmm）；正经的日韩语句子不动（自动判断语言可能还没切过去）
        if all(c in _CJK_ALL for c in p):
            return True
        if _NOISE_WORD.match(p) or p in _ZH_STRAY_EN or (len(p) == 1 and "a" <= p <= "z"):
            return True
    if _NOISE_WORD.match(p) or re.fullmatch(r"z{2,}", p):
        return True
    return False


def is_noise(text, lang):
    """整句只是喘息、呻吟、尖叫这类没有内容的声音：不出字幕、不送翻译（App LiveCaption.isNoise；
    用户 12-22：“喘息、尖叫、嚎叫这类没有内容的声音不出字幕，过滤掉”）。空串不算；只有标点（中文模型把喘气听成“.”）算。
    12-24 按 OpenSLR 99 成人无内容声音实测补：中文模式下的日韩拟声、日语すぅ/うわああ类、“台詞なし”。"""
    if not (text or "").strip():
        return False
    bare = key(text)
    if not bare:
        return True
    if bare in _NOISE_DROP:
        return True
    if lang in _NOISE_CHARS:
        if bare in _NOISE_KEEP[lang]:
            return False
        return all(_piece_noise(p, lang) for p in _pieces(text))
    if lang in ("th", "lo"):
        return bool(_NOISE_TH.match(bare))
    words = [key(w) for w in re.findall(r"\S+", text or "")]
    words = [w for w in words if w]
    return bool(words) and all(_NOISE_WORD.match(w) for w in words)


def is_fragment(text, lang):
    """定稿太碎（中日泰老 ≤4 字、其他 ≤2 词），且不是问句：先不单独成行，并到下一句前面（App LiveCaption.isFragment）"""
    t = (text or "").strip()
    if not t or t[-1] in "?？":
        return False
    n = sum(1 for x in tokens(t, lang) if key(x))
    return 0 < n <= (4 if lang in CHAR_LANGS else 2)


def min_show_ms(text):
    """一句字幕至少留在屏幕上多久（毫秒）：中日韩泰老每字约 0.16 秒、其他每字母约 0.06 秒，加 0.4 秒反应，
    限在 0.8–2 秒（App LiveCaption.minShowMs）"""
    ms = 400.0
    for c in text or "":
        if c.isspace() or not (c.isalpha() or unicodedata.category(c) == "Nd"):
            continue
        wide = unicodedata.east_asian_width(c) in ("W", "F") or 0x0E00 <= ord(c) <= 0x0EFF
        ms += 160.0 if wide else 60.0
    return int(min(2000.0, max(800.0, ms)))
