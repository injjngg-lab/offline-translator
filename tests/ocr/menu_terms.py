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
