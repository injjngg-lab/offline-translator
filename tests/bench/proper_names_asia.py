"""越/泰/老挝/日/韩 ↔ 中 专名词表（D-007N）对照实现，读 app/src/main/assets/lexicon/proper_names_asia.json
（tests/bench/proper_names_asia/build.py 生成）。做法和英语线的中英专名词表（tests/bench/proper_names.py，D-006E）一样：
句子里的地名、名胜、人名、品牌先换成另一种语言的标准译法，再交给不认术语表的快模型（VoxNexus、老挝语 MiLMMT）；混元可当术语用。

匹配规则：
- 从左往右，每个位置取最长的写法，占过的字不再用（上海南站：先占“上海”，不会再认“海南”）。
- 中文：不看边界（和英语线一致）。
- 越南语：按整词（前后不能紧挨字母/数字），不看大小写；写法带 ^（本身也是常用词，Hồng、Bình An）→ 原文里每个音节要大写，单个词时不能在句首。
- 韩语：前面不能紧挨韩文字母；后面只能是词尾、空白标点，或助词/系词（서울에서、부산까지）——마시자 不认 마시、고양이 不认 고양。
- 日语：片假名写法前后不能紧挨片假名/长音（パリ 不认 パリパリ 里的）；汉字写法前后不能紧挨汉字（認 東京都 → 要 東京都 这条自己）。
- 泰语、老挝语：不看边界，字之间允许空格（识别结果有时带空格）；词表只收不和常用词撞的写法（见 build.py）。
"""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSET = ROOT / "app/src/main/assets/lexicon/proper_names_asia.json"
LANGS = ["vi", "th", "lo", "ja", "ko"]
ENABLED = True

_KATA = "\u30a0-\u30ff\u31f0-\u31ff\uff66-\uff9f"
_HAN = "\u3400-\u9fff\uf900-\ufaff"
_HANGUL = "\uac00-\ud7a3\u1100-\u11ff\u3130-\u318f"
# 韩语名字后面只许跟助词/系词（서울에서、부산까지、김종국이랑）；跟别的字（마시자、고양이）不算
_KO_JOSA = "|".join(sorted(["은", "는", "이", "가", "을", "를", "에", "에서", "에게", "의", "도", "로", "으로", "와", "과", "까지", "부터", "처럼", "보다",
                            "랑", "이랑", "한테", "께", "만", "이나", "나", "야", "아", "이다", "이야", "이에요", "예요", "입니다", "에서는", "에는", "에도",
                            "으로는", "로는", "까지는", "하고", "씨", "님", "에서도", "이라", "라고", "이라고", "처럼", "같은", "같이", "쪽", "행", "산", "제", "시", "도"],
                           key=len, reverse=True))


_KO_JOSA_SET = sorted(set(_KO_JOSA.split("|")), key=len, reverse=True)
_IS_KATA = re.compile("[" + _KATA + "ー]")
_IS_HAN = re.compile("[" + _HAN + "]")
_IS_HANGUL = re.compile("[" + _HANGUL + "]")
_KATA_FORM = re.compile("[" + _KATA + r"・ー\s]+")
_HAN_FORM = re.compile("[" + _HAN + "]+")


def _kind(form, lang):
    """边界规则种类（不给每个写法编一个正则：2 万多条编正则加载要 20 多秒、多占 100 多 MB）"""
    f = form.lower()
    if lang == "ja":
        return "kata" if _KATA_FORM.fullmatch(f) else ("han" if _HAN_FORM.fullmatch(f) else "")
    return lang if lang in ("vi", "ko") else ""


def _word(c):
    return c.isalnum()


def _bound_ok(low, a, b, kind):
    """low[a:b] 是写法本身；按种类查前后边界"""
    prev = low[a - 1] if a > 0 else ""
    if kind == "vi":
        return not (prev and _word(prev)) and not (b < len(low) and _word(low[b]))
    if kind == "ko":
        if prev and _IS_HANGUL.match(prev):
            return False
        if b >= len(low) or not _IS_HANGUL.match(low[b]):
            return True
        for j in _KO_JOSA_SET:
            if low.startswith(j, b) and (b + len(j) >= len(low) or not _IS_HANGUL.match(low[b + len(j)])):
                return True
        return False
    if kind in ("kata", "han"):
        rx = _IS_KATA if kind == "kata" else _IS_HAN
        return not (prev and rx.match(prev)) and not (b < len(low) and rx.match(low[b]))
    return True


# 中文没有词边界：音译名里的片段（加西亚里的“西亚”、阿曼达里的“阿曼”、索尼娅里的“索尼”）不算。
# 写法的头/尾是音译常用字，且紧挨着的字也是音译常用字（去掉单独成词很常见的字），就跳过。
_ZH_TRANS = set("阿埃艾安奥巴贝比波布查达德迪蒂杜多厄恩法菲费弗福伽盖戈格哈汉赫亨胡霍基吉加贾卡凯坎科克库奎拉莱兰朗劳勒雷里利莉丽列林琳隆卢鲁路伦罗洛马麦曼梅门米敏莫默姆穆纳奈南内尼妮娜诺欧帕佩彭皮普奇齐乔切丘萨塞桑瑟森沙莎尚舍什斯索苏塔泰坦汤特提图托瓦万威韦维温沃乌伍西希锡夏谢辛休雅亚扬耶伊因尤约泽扎詹兹佐娅")
_ZH_NEAR = _ZH_TRANS - set("达多南西万塔巴比法安马米林路沙特门因约休谢夏汤提图托普内利列隆默恩杜查布温雅扬朗福汉胡基吉科库乌伍")


def _zh_inside_name(text, a, b):
    return (a > 0 and text[a] in _ZH_TRANS and text[a - 1] in _ZH_NEAR) or \
        (b < len(text) and text[b - 1] in _ZH_TRANS and text[b] in _ZH_NEAR)


# 韩语：和普通说法撞车的几个写法，看前后文排除（세 대만=只打三下；홍콩 가다/보내다=爽上天；'…'이란=叫做…的）
_KO_NEG = {
    "대만": re.compile(r"(?:한|두|세|네|다섯|여섯|일곱|여덟|아홉|열|몇|스무|백)\s*$"),
    "홍콩": re.compile(r"^\s*(?:가|갔|간|갈|보내|보냈|보낼|가게|가는)"),
    "이란": re.compile(r"['’\"”」』]$"),
}


# 泰/老挝：国名前面紧挨“ภาษา/ພາສາ”（语言）就是语言名（ภาษาอังกฤษ 英语、ພາສາຈີນ 中文），不换成国名
_LANG_NAME = re.compile(r"(?:ภาษา|ພາສາ)\s*$")


def _sentence_start(text, i):
    j = i - 1
    while j >= 0 and text[j] in " \t\"'“‘(":
        j -= 1
    return j < 0 or text[j] in ".!?。！？…\n"


class ProperNamesAsia:
    def __init__(self, cfg):
        self.version = cfg["version"]
        # 语言 -> [(长度, 写法键, 正则, 只认大写, 条目号)]，长写法在前
        self.forms = {l: [] for l in ["zh"] + LANGS}
        self.entries = cfg["entries"]
        self.known = set(cfg.get("known", []))   # 名气大的条目：占位符做法不换（快模型本来就认识）
        for i, e in enumerate(self.entries):
            for l, (out, fs) in e.items():
                for f in fs:
                    cap = f.startswith("^")
                    f = f.lstrip("^")
                    key = re.sub(r"\s+", "", f.lower()) if l in ("th", "lo") else f.lower()
                    self.forms[l].append((len(key), key, _kind(f, l) if l != "zh" else None, cap, i, f))
        for v in self.forms.values():
            v.sort(key=lambda x: -x[0])
        self.zh_map = {}
        for _, key, _, _, i, _ in self.forms["zh"]:
            self.zh_map.setdefault(key, i)
        # 其他语言：按写法前两个字分桶，桶里长的在前
        self.index = {}
        for l in LANGS:
            d = self.index.setdefault(l, {})
            for _, key, rx, cap, i, _ in self.forms[l]:
                d.setdefault(key[:2], []).append((key, rx, cap, i))
        self.zh_max = max((x[0] for x in self.forms["zh"]), default=1)

    def hits(self, text, lang):
        """[(起, 止, 条目号)]，按位置排序：从左往右，每个位置取最长的写法"""
        if lang == "zh":
            out, i, n = [], 0, len(text)
            while i < n:
                for L in range(min(self.zh_max, n - i), 1, -1):
                    j = self.zh_map.get(text[i:i + L])
                    if j is not None and not _zh_inside_name(text, i, i + L):
                        out.append((i, i + L, j))
                        i += L
                        break
                else:
                    i += 1
            return out
        low = text.lower()
        if lang in ("th", "lo"):   # 去掉空白再匹配，位置映射回原文
            pos = [k for k, c in enumerate(low) if not c.isspace()]
            sq = "".join(low[k] for k in pos)
        else:
            pos, sq = None, low
        idx = self.index.get(lang, {})
        out, i, n = [], 0, len(sq)
        while i < n:
            got = None
            for key, rx, cap, j in idx.get(sq[i:i + 2], ()):
                if not sq.startswith(key, i):
                    continue
                a = pos[i] if pos else i
                b = (pos[i + len(key) - 1] + 1) if pos else i + len(key)
                if pos is None and not _bound_ok(low, a, b, rx):
                    continue
                if lang in ("th", "lo") and _LANG_NAME.search(text[:a]):   # ภาษาอังกฤษ = 英语，不是“英国”
                    continue
                if lang == "ko" and key in _KO_NEG:
                    neg = _KO_NEG[key]
                    if neg.search(text[:a]) if neg.pattern.endswith("$") else neg.search(text[b:]):
                        continue
                if cap:
                    words = re.findall(r"[^\W\d_]+", text[a:b])
                    if not all(w[:1].isupper() for w in words) or (len(words) == 1 and _sentence_start(text, a)):
                        continue
                got = (a, b, j, len(key))
                break
            if got:
                out.append(got[:3])
                i += got[3]
            else:
                i += 1
        return out

    def mix(self, text, src, tgt):
        """专名换成目标语言的标准译法（只做中↔越泰老日韩）；返回 (换后的文字, [(原文写法, 换进去的译法)])"""
        if not ENABLED or "zh" not in (src, tgt) or src == tgt or (src if src != "zh" else tgt) not in LANGS:
            return text, []
        out, last, ins = [], 0, []
        for a, b, j in self.hits(text, src):
            t = self.entries[j].get(tgt)
            if not t:
                continue
            out.append(text[last:a])
            sep_l = " " if tgt in ("vi",) and a > 0 and not text[a - 1].isspace() and src == "zh" else ""
            out.append(sep_l + t[0])
            ins.append((text[a:b], t[0]))
            last = b
        out.append(text[last:])
        return "".join(out), ins

    def mix_ph(self, text, src, tgt, start=0):
        """占位符做法（D-007N 本机实测更好）：专名换成 Z1、Z2…交给快模型，译完再换成目标语言标准译法（fix_output）。
        快模型抄汉字/泰文常抄错或改拼法（头顿→原东），占位符它原样保留。返回 (换后的文字, [(占位符, 译法)])；start = 前面新词已经用掉几个编号"""
        if not ENABLED or "zh" not in (src, tgt) or src == tgt or (src if src != "zh" else tgt) not in LANGS:
            return text, []
        out, last, ins = [], 0, []
        for a, b, j in self.hits(text, src):
            t = self.entries[j].get(tgt)
            if not t:
                continue
            if j in self.known and KNOWN_MODE == "skip":
                continue
            if j in self.known and KNOWN_MODE == "direct":
                out.append(text[last:a])
                out.append(t[0])
                last = b
                continue
            ph = f"Z{start + len(ins) + 1}"
            sep_l = " " if src in ("vi", "ko") and a > 0 and text[a - 1].isalnum() else ""
            sep_r = " " if src in ("vi", "ko") and b < len(text) and text[b].isalnum() and not (src == "ko" and _IS_HANGUL.match(text[b])) else ""
            out.append(text[last:a])
            out.append(sep_l + ph + sep_r)
            ins.append((ph, t[0]))
            last = b
        out.append(text[last:])
        return "".join(out), ins

    def lookup(self, text, src, tgt):
        """给认术语表的模型（混元）：[(原文写法, 译法)]"""
        return self.mix(text, src, tgt)[1]


_SHARED = None


def shared():
    global _SHARED
    if _SHARED is None:
        _SHARED = ProperNamesAsia(json.loads(ASSET.read_text(encoding="utf-8")))
    return _SHARED


_NOSPACE = ("zh", "ja", "th", "lo")
KNOWN_MODE = "skip"   # 名气大的条目在占位符做法里：ph=也换占位符，skip=不换（本机字幕句整句分数不掉、冷门名字仍 97～100% 对），direct=直接换译法


def _batchim(c):
    o = ord(c) - 0xAC00
    return 0 <= o < 11172 and o % 28 != 0, 0 <= o < 11172 and o % 28 == 8   # (有收音, 收音是 ㄹ)


_KO_PAIRS = [("을", "를"), ("은", "는"), ("과", "와"), ("이", "가")]


def _ko_josa(out, end, name):
    """韩语：占位符换回名字后，后面紧跟的助词按名字最后一个字有没有收音改（오코너을 → 오코너를）"""
    last = name[-1:]
    if not last or not (0xAC00 <= ord(last) <= 0xD7A3):
        return out
    has, rieul = _batchim(last)
    rest = out[end:]
    if rest.startswith("으로") or (rest.startswith("로") and not rest.startswith("로서")):
        want = "로" if (not has or rieul) else "으로"
        cur = "으로" if rest.startswith("으로") else "로"
        return out[:end] + want + rest[len(cur):]
    for a, b in _KO_PAIRS:
        for cur in (a, b):
            if rest.startswith(cur):
                nxt = rest[len(cur):len(cur) + 1]
                if a == "이" and nxt and _IS_HANGUL.match(nxt):   # 이다/이에요 这类不是主格助词，不动
                    return out
                want = a if has else b
                return out[:end] + want + rest[len(cur):]
    return out


def fix_output(out, ins, tgt):
    """快模型译文里的占位符换回标准译法；有占位符丢了返回 None（调用方改用换译法的做法再翻）。
    泰/老挝/日/中文译文去掉占位符两边模型加的空格；韩语改名字后面的助词。与 App ProperNamesAsia.fixOutput 一致"""
    for ph, t in ins:
        if not re.search(ph + r"(?![0-9])", out):
            return None
    for ph, t in ins:
        while True:
            m = re.search((r"[ \t]*" if tgt in _NOSPACE else "") + ph + r"(?![0-9])" + (r"[ \t]*" if tgt in _NOSPACE else ""), out)
            if not m:
                break
            a, b = m.start(), m.end()
            if tgt in _NOSPACE:   # 左边是拉丁字母/数字时留一个空格（日语 Wi-Fi Z1 之类）
                lsp = " " if a > 0 and out[a - 1].isascii() and out[a - 1].isalnum() else ""
                rsp = " " if b < len(out) and out[b].isascii() and out[b].isalnum() else ""
                out = out[:a] + lsp + t + rsp + out[b:]
                end = a + len(lsp) + len(t)
            else:
                out = out[:a] + t + out[b:]
                end = a + len(t)
            if tgt == "ko":
                out = _ko_josa(out, end, t)
    return out


def fix_partial(part, ins):
    """流式出字时：已出现的占位符先换回去，末尾半截的占位符（Z、Z1 还没出完）先不显示"""
    for ph, t in ins:
        part = re.sub(ph + r"(?![0-9])", t, part)
    return re.sub(r"\s*(?<![A-Za-z0-9])Z[0-9]*$", "", part)

