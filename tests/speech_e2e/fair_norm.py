"""业界口径的识别打分规范化（D-001Q，线程“排查中英识别为什么差并改进”）。

为什么要第二种口径：原口径（e2e_bench.norm_tokens）只去标点、不分大小写，数字写法不同、参考里的注释都算错，
数字偏高，没法和公开榜单、别家论文直接比。逐句拆 d011l-zh-noisy2 / d002e-unified 发现：
  中文：FLEURS 参考里括号注的外文原名（如“罗兰多·门多萨 (Rolando Mendoza)”）朗读时不念，光这个 FLEURS 删字就 4%；
        “儿”化（81 处）、他/她/它（同音，听不出来）、的/地/得、阿拉伯数字 vs 汉字数字、语气词 嗯/呃/啊；
  英语：口语参考里的 uh/um（约 300 处）、英美拼写（cancelled/canceled）、缩写（wanna/want to）。
业界做法：英语用 Whisper 的 EnglishTextNormalizer（Open ASR Leaderboard 同款）；中文按 SpeechIO / WenetSpeech 评测常用的
文本规范化（繁简、数字统一、去语气词），同音代词统一是本项目加的（音频里本来就分不出）。
原口径照旧是门禁和基线用的数，这里只多报一列“业界口径”，两列一起看。
"""
import re
import unicodedata

_DIG = "零一二三四五六七八九"
_FILL_ZH = set("嗯呃啊哦唉诶嘶哎噢喔")
_EN_FILL = {"uh", "um", "umm", "uhm", "mm", "mmm", "hmm", "mhm", "er", "erm", "ah", "huh"}

try:   # CI 打分作业装了 whisper-normalizer 就用榜单同款，没装退回下面的简化版
    from whisper_normalizer.english import EnglishTextNormalizer as _EN
    _en_norm = _EN()
except Exception:  # noqa
    _en_norm = None

_CONTR = {"wanna": "want to", "gonna": "going to", "gotta": "got to", "ok": "okay", "won't": "will not", "can't": "can not",
          "n't": " not", "'re": " are", "'ve": " have", "'ll": " will", "'m": " am", "'d": " would"}


def _int_cn(n: int) -> str:
    """整数读法（一千二百零八）；超过一亿原样返回数字串"""
    if n == 0:
        return "零"
    if n >= 10 ** 8:
        return str(n)

    def below_10k(x):
        out, zero = "", False
        for unit, v in (("千", 1000), ("百", 100), ("十", 10), ("", 1)):
            d = x // v % 10
            if d:
                if zero:
                    out += "零"
                out += _DIG[d] + unit
                zero = False
            elif out:
                zero = True
        return out
    hi, lo = divmod(n, 10000)
    s = (below_10k(hi) + "万" if hi else "") + ("零" if hi and 0 < lo < 1000 else "") + below_10k(lo)
    return s[1:] if s.startswith("一十") else s


def _num_cn(m):
    t = m.group(0)
    pct = t.endswith("%")
    t = t.rstrip("%")
    if "." in t:
        a, b = t.split(".", 1)
        s = _int_cn(int(a)) + "点" + "".join(_DIG[int(c)] for c in b)
    else:
        s = _int_cn(int(t)) if len(t) < 9 else t
    return ("百分之" + s) if pct else s


def zh_text(s: str, is_ref: bool) -> str:
    s = unicodedata.normalize("NFKC", s or "")
    if is_ref:   # 参考里括号注的外文原名/缩写：朗读时不念
        s = re.sub(r"[（(][^（()）]*[A-Za-z][^（()）]*[)）]", "", s)
    s = re.sub(r"\d+(?:\.\d+)?%?", _num_cn, s)
    s = re.sub(r"(?<=[\u4e00-\u9fff])儿", "", s)
    s = s.translate(str.maketrans("她它地得", "他他的的"))
    return "".join(c for c in s if c not in _FILL_ZH)


def en_words(s: str):
    if _en_norm is not None:
        return _en_norm(s or "").split()
    s = unicodedata.normalize("NFKC", s or "").lower().replace("’", "'")
    for a, b in _CONTR.items():
        s = re.sub(rf"\b{re.escape(a)}\b" if a[0].isalpha() else re.escape(a), b, s)
    s = re.sub(r"[^\w\s']", " ", s).replace("'", " ")
    return [w for w in s.split() if w not in _EN_FILL]


def fair_tokens(s: str, lang: str, is_ref: bool, norm_tokens):
    """业界口径的词/字序列；中英以外的语言照原口径（norm_tokens）"""
    if lang == "zh":
        return norm_tokens(zh_text(s, is_ref), lang)
    if lang == "en":
        return en_words(s)
    return norm_tokens(s, lang)
