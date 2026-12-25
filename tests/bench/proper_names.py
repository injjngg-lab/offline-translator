"""专名词表（D-006E）对照实现，和 App mt/ProperNames.kt 逐句一致（ProperNamesTest 用 app/src/test/resources/proper_names_expected.json 核对）。
用户 12-23：“英中互译快速档普通句子默认小模型”“可以做个专有名词词表，结合小模型”“词表规模别太小”。
快模型 VoxNexus 不认术语表：句子里的专名先直接换成另一种语言的标准译法（故宫→the Forbidden City、Taylor Swift→泰勒·斯威夫特），再交给它；
它多半原样抄过去。本机试：拙政园 原来翻成 Juezheng Garden，换后 the Humble Administrator's Garden。
匹配规则：
- 中文：从左往右，每个位置取最长的写法（上海南站：先占“上海”，不会再认“海南”）；命中的一段要和整句分词对得上、
  也不能是音译名里的一截（zh_words.ok，D-009W：三明治→“Sanming治”、会安排→“Hoi An排”、克里斯→“Keri斯”）。
- 英文：按词切（字母数字），不看大小写、不看重音；词与词之间只能隔空格/撇号/连字符/点。
  写法带 ^（全是常用词：Nice、Reading、the White House）→ 词表里大写的词原文也要大写，且单个词时不能在句首（句首大写不算证据）。
  原文写法前面的 the 一起换掉（visit the Forbidden City → visit 故宫）。
- 中→英直接换成英文；英→中换成占位符 Z1、Z2，译完换回中文（快模型抄生僻汉字常抄错：泸沽湖→卢湖；占位符丢了 → 这句交混元）。
- 中→英 译文句中的 “The Forbidden City” 改回 “the”。
"""
import json
import re
import unicodedata
from pathlib import Path

from zh_words import ok as _zh_ok

ROOT = Path(__file__).resolve().parents[2]
ASSET = ROOT / "app/src/main/assets/lexicon/proper_names.json"
ENABLED = True   # 评测对照用：False = 不换专名（App 没有这个开关）

_WORD = re.compile(r"[a-z0-9]+")
_GAP = re.compile(r"[\s'’\-.]*")
_CJK = re.compile(r"[一-鿿]")
_PH = re.compile(r"(?<![A-Za-z0-9])Z[0-9]")


def _fold(s):
    """小写 + 去重音（é→e、Ü→u）；每个字符一对一（App 同样逐字符折叠，位置不变）"""
    out = []
    for ch in s:
        d = unicodedata.normalize("NFD", ch)
        b = "".join(c for c in d if unicodedata.category(c) != "Mn")
        out.append(b.lower() if len(b) == 1 else ch.lower()[:1] or ch)
    return "".join(out)


def en_key(form):
    """英文写法的查找键：去掉开头的 the，折叠后的词用空格连起来"""
    ws = _WORD.findall(_fold(form))
    if ws and ws[0] == "the" and len(ws) > 1:
        ws = ws[1:]
    return " ".join(ws)


class ProperNames:
    def __init__(self, cfg):
        self.version = cfg["version"]
        self.zh = {}
        self.en = {}
        self.zh_max = 1
        self.en_max = 1
        kn = cfg.get("known", {})
        kz, ke = set(kn.get("zh-en", [])), set(kn.get("en-zh", []))
        self.known_zh, self.known_en = set(), set()
        for i, (zo, eo, zf, ef) in enumerate(cfg["entries"]):
            for z in zf:
                if z not in self.zh and i in kz:
                    self.known_zh.add(z)
                self.zh.setdefault(z, (zo, eo))
                self.zh_max = max(self.zh_max, len(z))
            for e in ef:
                cap = e.startswith("^")
                e = e.lstrip("^")
                k = en_key(e)
                if not k:
                    continue
                caps = [w[:1].isupper() for w in re.findall(r"[A-Za-z0-9À-ɏ]+", strip_the(e))]
                if k not in self.en and i in ke:
                    self.known_en.add(k)
                self.en.setdefault(k, (zo, eo, cap, caps))
                self.en_max = max(self.en_max, k.count(" ") + 1)

    def hits_zh(self, text):
        """[(起, 止, 英文译法)]"""
        out, i, n = [], 0, len(text)
        while i < n:
            for L in range(min(self.zh_max, n - i), 1, -1):
                v = self.zh.get(text[i:i + L])
                if v and _zh_ok(text, i, i + L):
                    out.append((i, i + L, v[1]))
                    i += L
                    break
            else:
                i += 1
        return out

    def hits_en(self, text):
        """[(起, 止, 中文译法)]；起点含前面的 the"""
        low = _fold(text)
        toks = [(m.start(), m.end()) for m in _WORD.finditer(low)]
        out, i = [], 0
        while i < len(toks):
            done = False
            for L in range(min(self.en_max, len(toks) - i), 0, -1):
                seg = toks[i:i + L]
                if any(not _GAP.fullmatch(text[seg[j][1]:seg[j + 1][0]]) for j in range(L - 1)):
                    continue
                v = self.en.get(" ".join(low[a:b] for a, b in seg))
                if not v:
                    continue
                zo, eo, cap, caps = v
                if cap:
                    initial = _sentence_start(text, seg[0][0])
                    ok = True
                    for j, (a, b) in enumerate(seg):
                        need = caps[j] if j < len(caps) else False
                        if need and not text[a].isupper():
                            ok = False
                    if L == 1 and initial:
                        ok = False
                    if not ok:
                        continue
                a = seg[0][0]
                if i > 0 and low[toks[i - 1][0]:toks[i - 1][1]] == "the" and _GAP.fullmatch(text[toks[i - 1][1]:a]) and text[toks[i - 1][1]:a].strip() == "":
                    a = toks[i - 1][0]
                out.append((a, seg[-1][1], zo))
                i += L
                done = True
                break
            if not done:
                i += 1
        return out

    def skip(self, text, hit, src):
        """小模型不用词表也译得对的名字不换（D-009W，逐个实测，见 build.py 的 known.tsv）：换了整句反而容易变生硬、变错"""
        f = text[hit[0]:hit[1]]
        return f in self.known_zh if src == "zh" else en_key(f) in self.known_en

    def mix(self, text, src, tgt, start=0):
        """专名换成目标语言的标准译法（只做中↔英）；返回 (换后的文字, 换进去的东西)。
        中→英：直接换成英文（我们明天去the Forbidden City玩吧）；换进去的东西 = [英文译法]。
        英→中：换成占位符 Z1、Z2（快模型抄生僻汉字常抄错：泸沽湖→卢湖、婺源→婀源；占位符它原样抄），
        译完再换回中文（[fix_output]）；换进去的东西 = [(占位符, 中文译法)]。原文本来就有 Z+数字的不换；
        start = 前面新词（new_words.mix_ph）已经用掉几个编号，接着往下编。"""
        if not ENABLED or {src, tgt} != {"zh", "en"}:
            return text, []
        if src == "en" and start == 0 and _PH.search(text):
            return text, []
        hs = [h for h in (self.hits_zh(text) if src == "zh" else self.hits_en(text)) if not self.skip(text, h, src)]
        if not hs:
            return text, []
        sb, last, ins = [], 0, []
        for k, (a, b, t) in enumerate(hs):
            sb.append(text[last:a])
            if src == "zh":
                if t.lower().startswith("the ") and _zh_sentence_start(text, a):
                    t = "The" + t[3:]
                sb.append(t)
                ins.append(t)
            else:
                ph = f"Z{start + k + 1}"
                sb.append(ph)
                ins.append((ph, t))
            last = b
        sb.append(text[last:])
        return "".join(sb), ins

    def covered_caps(self, text):
        """英文原文里被词表认出来的专名去掉后的样子（给 hasEnName 判断“还有没有词表外的专名”）"""
        out, last = [], 0
        for a, b, _ in self.hits_en(text):
            out.append(text[last:a])
            out.append(" x ")
            last = b
        out.append(text[last:])
        return "".join(out)


def strip_the(e):
    return e[4:] if e.lower().startswith("the ") and len(e) > 4 else e


def _sentence_start(text, i):
    j = i - 1
    while j >= 0 and text[j] in " \t\"'“‘(":
        j -= 1
    return j < 0 or text[j] in ".!?。！？…\n"


def _zh_sentence_start(text, i):
    j = i - 1
    while j >= 0 and text[j] in " \t\"“‘「（(":
        j -= 1
    return j < 0 or text[j] in "。！？!?…\n"


def fix_output(out, inserted, src, tgt):
    """快模型译文的两处修补（与 ProperNames.fixOutput 一致）"""
    if not inserted:
        return out
    if src == "zh" and tgt == "en":
        for t in inserted:
            if t.lower().startswith("the "):
                body = t[4:]
                out = re.sub(r"(?<=[^.!?\s]) The " + re.escape(body), " the " + body, out)
                out = re.sub(r"(?<=[^.!?]\s)The " + re.escape(body), "the " + body, out)
    elif src == "en" and tgt == "zh":
        for ph, t in inserted:
            if not re.search(ph + r"(?![0-9])", out):
                return None   # 占位符丢了：这句交回混元
            out = re.sub(r"\s*" + ph + r"(?![0-9])\s*", t, out)
    return out


_SHARED = None


def shared():
    global _SHARED
    if _SHARED is None:
        _SHARED = ProperNames(json.loads(ASSET.read_text(encoding="utf-8")))
    return _SHARED
