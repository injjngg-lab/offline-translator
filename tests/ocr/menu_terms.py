"""拍照翻译：菜单页菜名词表（D-001P）。App 里 ocr/MenuTerms.kt 照同样的规则做（G-mirror，期望值 menu_terms_expected.json）。

词表 app/src/main/assets/lexicon/menu_terms.json：外文菜名 → 通行中文名，中文菜名 → 英文菜单通行名。
- 匹配前原文做 NFC、小写；英/越/马来/印地（词之间有空格的语言）要求命中处前后不是字母/附加符号/数字，
  其余语言（中/日/韩/泰/老挝）按包含；
- 长的说法优先，已被占的位置不再匹配；按在原文里出现的先后输出，最多 LIMIT 条；
- 只在判断为菜单页时用（is_menu_page：价格块 ≥3 且占全部块 ≥15%，或带货币金额 ≥8 处）。
"""
import json
import os
import re
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
PATH = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "lexicon", "menu_terms.json")
WORD_LANGS = {"en", "vi", "ms", "hi"}
LIMIT = 8
_cache = {}


def _is_word_char(c):
    cat = unicodedata.category(c)
    return cat[0] in ("L", "M", "N")


def load(path=PATH):
    if path not in _cache:
        d = json.load(open(path, encoding="utf-8"))
        langs = {}
        for lang, v in d["langs"].items():
            rows = [(unicodedata.normalize("NFC", s).lower(), t) for s, t in v["terms"]]
            rows.sort(key=lambda r: (-len(r[0]), r[0]))
            langs[lang] = (v["target"], rows)
        _cache[path] = langs
    return _cache[path]


def exact(text, src, tgt, path=PATH):
    """整块原文（NFC、去首尾空格/制表符、小写）正好是词表里的一条：直接用词表译名，不调翻译模型。
    盲测 403 道菜里 95 道这样命中，词表译名 chrF 32.0 比模型 29.6 还高，每道省一次翻译。"""
    langs = load(path)
    if src not in langs or langs[src][0] != tgt:
        return None
    key = unicodedata.normalize("NFC", text).strip(" \t").lower()
    for s, t in langs[src][1]:
        if s == key:
            return t
    return None


def lookup(text, src, tgt, limit=LIMIT, path=PATH):
    """返回 [(原文里命中的那段, 译名)]"""
    langs = load(path)
    if src not in langs or langs[src][0] != tgt:
        return []
    norm = unicodedata.normalize("NFC", text)
    low = norm.lower()
    if len(low) != len(norm):  # 小写改变了长度（极少见），按小写串取原文
        norm = low
    taken = []
    hits = []
    for s, t in langs[src][1]:
        start = 0
        while True:
            i = low.find(s, start)
            if i < 0:
                break
            j = i + len(s)
            start = i + 1
            if src in WORD_LANGS:
                if (i > 0 and _is_word_char(low[i - 1])) or (j < len(low) and _is_word_char(low[j])):
                    continue
            if any(i < b and a < j for a, b in taken):
                continue
            taken.append((i, j))
            hits.append((i, norm[i:j], t))
            break
    hits.sort()
    return [(s, t) for _, s, t in hits[:limit]]


# 带货币的金额（数字+货币 或 货币+数字），用来补抓“菜名和价格在同一块里”的菜单（价格块数不够时）。
# 只用 ASCII 数字和普通空格，Kotlin 的 \d、\s 和 Python 含义不同。
PRICE_TOKEN_RE = re.compile(r"[0-9][0-9.,]* ?(?:RM|Rp|VND|vnd|บาท|ກີບ|[Kk]ip|[$€£¥￥₩₫₭฿₹đĐ円元원])|(?:RM|Rp|[$€£¥￥₩₫₭฿₹]) ?[0-9]")
PRICE_TOKENS_MIN = 8  # 模拟拍照 189 页文档/合同最多 5 个


def is_menu_page(kinds_price, texts=()):
    """kinds_price：本页每个块是不是价格（True/False）；texts：各块文字。
    价格块 ≥3 且占全部块 ≥15%，或全页带货币金额 ≥8 处。"""
    n = len(kinds_price)
    p = sum(1 for k in kinds_price if k)
    if p >= 3 and p >= 0.15 * n:
        return True
    return sum(len(PRICE_TOKEN_RE.findall(t)) for t in texts) >= PRICE_TOKENS_MIN


def prompt_prefix(terms):
    """混元官方术语干预格式（与 App TermGlossary.promptPrefix 相同）"""
    if not terms:
        return ""
    return "参考下面的翻译：\n" + "".join(f"{s} 翻译成 {t}\n" for s, t in terms) + "\n"


# ---- D-008P（真实韩文菜单实拍 600 道）：菜名后面带数字尾巴、价格货币 ----
# 译成中文时数字后面的单位/货币换成中文；只收意思唯一的。g/kg/ml/L/cc/oz/$ 原样留着（中文读者也认得）。
UNIT_ZH = {"개": "个", "인분": "人份", "그릇": "碗", "잔": "杯", "병": "瓶", "마리": "只", "접시": "盘", "원": "韩元",
           "個": "个", "人前": "人份", "皿": "盘", "円": "日元", "đ": "越南盾", "₫": "越南盾", "vnd": "越南盾",
           "บาท": "泰铢", "ชิ้น": "个", "ກີບ": "基普", "kip": "基普", "pcs": "个", "pc": "个"}
CUR_PREFIX_ZH = {"₩": "韩元", "￦": "韩元", "฿": "泰铢", "₭": "基普", "₫": "越南盾"}
KEEP_UNITS = ("g", "kg", "ml", "l", "cc", "oz", "杯")
_UNITS = sorted(list(UNIT_ZH) + list(KEEP_UNITS), key=len, reverse=True)
_NUM = r"[0-9][0-9.,]*"
_UNIT_RE = "|".join(re.escape(u) for u in _UNITS)
# 一个尾巴小段：(200g) / ₩15,000 / 15,000원 / 6개 / 5,000
_TAIL_TOKEN = re.compile(r"(?:[\(（]\s*(?P<pin>" + _NUM + r")\s*(?P<pu>" + _UNIT_RE + r")?\s*[\)）]"
                         r"|(?P<cur>[₩￦฿₭₫])\s*(?P<cn>" + _NUM + r")"
                         r"|(?P<n>" + _NUM + r")\s*(?P<u>" + _UNIT_RE + r")?)\s*$", re.I)
_LEAD_INDEX = re.compile(r"^\s*[0-9]{1,2}[.)]?\s+(?=\D)")


def _unit_zh(u):
    if not u:
        return ""
    return UNIT_ZH.get(u.lower(), UNIT_ZH.get(u, u))


def exact_tail(text, src, tgt, path=PATH):
    """菜名后面跟着份量/价格（“고로케 6개”“오징어볶음 15,000원”“등심(200g)”）或前面有编号（“8 처음처럼”）时，
    去掉这些数字小段后正好是词表里的一条：词表译名 + 换成中文单位的数字（编号丢掉），不调翻译模型。
    只在译成中文时用；尾巴里有认不得的东西就不用（返回 None，照旧走模型）。整块本来就命中的由 exact 管。"""
    if tgt != "zh":
        return None
    t = unicodedata.normalize("NFC", text).strip(" \t")
    t = _LEAD_INDEX.sub("", t)
    parts = []
    while True:
        m = _TAIL_TOKEN.search(t)
        if not m or m.start() == 0:
            break
        g = m.groupdict()
        if g["pin"] is not None:
            parts.append("(" + g["pin"] + _unit_zh(g["pu"]) + ")")
        elif g["cur"] is not None:
            parts.append(g["cn"] + CUR_PREFIX_ZH[g["cur"]])
        else:
            parts.append(g["n"] + _unit_zh(g["u"]))
        t = t[:m.start()].rstrip(" \t_-/·:")
    if not parts or not t:
        return None
    name = exact(t, src, tgt, path)
    if not name:
        return None
    return name + " " + " ".join(reversed(parts))


_CUR_ZH = [("韩元", re.compile(r"[0-9]\s*원|[₩￦]\s*[0-9]")), ("日元", re.compile(r"[0-9]\s*円")),
           ("泰铢", re.compile(r"[0-9]\s*บาท|฿\s*[0-9]")), ("基普", re.compile(r"[0-9]\s*ກີບ|₭\s*[0-9]")),
           ("越南盾", re.compile(r"[0-9]\s*[đ₫]"))]
_YUAN = re.compile(r"([0-9][0-9.,]*)\s*元")


def fix_currency(src_text, out, src, tgt):
    """译成中文后：原文是当地货币（15,000원、980円、60บาท…）而译文写成“15,000元”（成了人民币）→ 改成“15,000韩元”。
    实拍韩文菜单 19 处带 원 的价格里 4 处这样错。原文只有一种当地货币时才改；已经写对的（韩元/日元…）不动。
    （D-008P 先试过往提示词里加货币术语：4 处改对了，却又多出 2 处菜名不翻、原样留韩文，所以改成翻完再修。）"""
    if tgt != "zh":
        return out
    hits = [name for name, rx in _CUR_ZH if rx.search(src_text)]
    if len(hits) != 1:
        return out
    name = hits[0]
    return _YUAN.sub(lambda m: m.group(1) + name, out)   # “15,000韩元”本来就不匹配（数字后面不是“元”）
