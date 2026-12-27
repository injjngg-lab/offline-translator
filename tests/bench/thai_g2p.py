#!/usr/bin/env python3
"""泰语朗读用的“文字 → 读音符号”（App 里 tts/ThaiG2p.kt 的电脑对照版，两边逐行对应）。

MakHam 泰语朗读模型不认泰文，只认一串读音符号。原作者用的是 FastThaiG2P（Python，依赖 pythainlp）：
规范化（数字、钟点、单位、字母）→ 按词典切词（newmm，切点受泰文字符簇限制）→ 查读音表 → 表里没有的词按规则拼。
这里照它的做法重写成不依赖任何第三方库的版本，好原样搬成 Kotlin。和原版不同的只有两处：
  1. 词典外的词：原版带一套 19 MB 的规则库，这里换成按泰文拼写规则直接拼（syllables()），够念人名、拟声词。
  2. 重复号 ๆ：原版用另一份大词典切词后重复上一个词，这里用同一份词典。

用法：
  python3 tests/bench/thai_g2p.py "ราคา 250 บาท"            # 打印读音符号
  python3 tests/bench/thai_g2p.py --check 对照.json          # 和原版逐句比（对照文件由 thai_g2p_ref.py 生成）
"""
from __future__ import annotations

import gzip
import heapq
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "app/src/main/assets/tts/th-g2p.tsv.gz.dat"

# ───────────────────────── 1. 规范化 ─────────────────────────
DIGITS = ["ศูนย์", "หนึ่ง", "สอง", "สาม", "สี่", "ห้า", "หก", "เจ็ด", "แปด", "เก้า"]
LETTERS = {
    "A": "เอ", "B": "บี", "C": "ซี", "D": "ดี", "E": "อี", "F": "เอฟ", "G": "จี", "H": "เอช", "I": "ไอ", "J": "เจ",
    "K": "เค", "L": "แอล", "M": "เอ็ม", "N": "เอ็น", "O": "โอ", "P": "พี", "Q": "คิว", "R": "อาร์", "S": "เอส", "T": "ที",
    "U": "ยู", "V": "วี", "W": "ดับเบิลยู", "X": "เอ็กซ์", "Y": "วาย", "Z": "แซด",
}
ABBR = {
    "ม.ค.": "มกราคม", "ก.พ.": "กุมภาพันธ์", "มี.ค.": "มีนาคม", "เม.ย.": "เมษายน", "พ.ค.": "พฤษภาคม", "มิ.ย.": "มิถุนายน",
    "ก.ค.": "กรกฎาคม", "ส.ค.": "สิงหาคม", "ก.ย.": "กันยายน", "ต.ค.": "ตุลาคม", "พ.ย.": "พฤศจิกายน", "ธ.ค.": "ธันวาคม",
    "พ.ศ.": "พุทธศักราช", "ค.ศ.": "คริสต์ศักราช", "น.ส.": "นางสาว", "นส.": "นางสาว", "ดร.": "ด็อกเตอร์",
    "ผศ.": "ผู้ช่วยศาสตราจารย์", "รศ.": "รองศาสตราจารย์", "นพ.": "นายแพทย์", "พญ.": "แพทย์หญิง", "ทพ.": "ทันตแพทย์",
    "ทพญ.": "ทันตแพทย์หญิง", "ภก.": "เภสัชกร", "ภญ.": "เภสัชกรหญิง", "พล.อ.": "พลเอก", "พล.ท.": "พลโท", "พล.ต.": "พลตรี",
    "พ.อ.": "พันเอก", "พ.ท.": "พันโท", "พ.ต.": "พันตรี", "ร.อ.": "ร้อยเอก", "ร.ท.": "ร้อยโท", "ร.ต.": "ร้อยตรี",
    "พล.ต.อ.": "พลตำรวจเอก", "พล.ต.ท.": "พลตำรวจโท", "พล.ต.ต.": "พลตำรวจตรี", "พ.ต.อ.": "พันตำรวจเอก",
    "พ.ต.ท.": "พันตำรวจโท", "พ.ต.ต.": "พันตำรวจตรี", "ร.ต.อ.": "ร้อยตำรวจเอก", "ร.ต.ท.": "ร้อยตำรวจโท",
    "ร.ต.ต.": "ร้อยตำรวจตรี", "ด.ต.": "ดาบตำรวจ", "ม.ร.ว.": "หม่อมราชวงศ์", "ม.ล.": "หม่อมหลวง",
    "กทม.": "กรุงเทพมหานคร", "รร.": "โรงเรียน", "ร.ร.": "โรงเรียน", "รพ.": "โรงพยาบาล", "ร.พ.": "โรงพยาบาล",
    "บจก.": "บริษัทจำกัด", "ฯลฯ": "เป็นต้น",
}
SYMBOLS = {"%": "เปอร์เซ็นต์", "°C": "องศาเซลเซียส", "°F": "องศาฟาเรนไฮต์", "°": "องศา", "@": " แอท ", "/": " ทับ "}
EN_WORDS = {
    "thb": "บาท", "usd": "ดอลลาร์", "eur": "ยูโร", "vat": "แวต", "pin": "พิน", "ram": "แรม", "wifi": "ไวไฟ", "otp": "โอทีพี",
    "covid": "โควิด", "fifa": "ฟีฟ่า", "line": "ไลน์", "facebook": "เฟซบุ๊ก", "instagram": "อินสตาแกรม", "amazon": "อมาซอน",
    "twitter": "ทวิตเตอร์", "google": "กูเกิล", "youtube": "ยูทูบ", "tiktok": "ติ๊กต็อก", "gmail": "จีเมล", "hotmail": "ฮอตเมล",
    "email": "อีเมล", "com": "คอม", "net": "เน็ต", "app": "แอป", "lazada": "ลาซาด้า", "shopee": "ช้อปปี้", "grab": "แกร็บ",
    "uber": "อูเบอร์", "whatsapp": "วอทส์แอป", "paypal": "เพย์พาล", "promptpay": "พร้อมเพย์", "truemoney": "ทรูมันนี่",
}
UNITS = {
    "km": "กิโลเมตร", "cm": "เซนติเมตร", "mm": "มิลลิเมตร", "ml": "มิลลิลิตร", "kwh": "กิโลวัตต์ชั่วโมง", "kw": "กิโลวัตต์",
    "mb": "เมกะไบต์", "gb": "กิกะไบต์", "tb": "เทราไบต์", "kb": "กิโลไบต์", "mbps": "เมกะบิตต่อวินาที",
    "กม.": "กิโลเมตร", "ซม.": "เซนติเมตร", "มม.": "มิลลิเมตร", "ตร.กม.": "ตารางกิโลเมตร", "ตร.ม.": "ตารางเมตร",
    "ตร.ซม.": "ตารางเซนติเมตร", "ตร.ว.": "ตารางวา", "ลบ.ม.": "ลูกบาศก์เมตร", "มล.": "มิลลิลิตร", "กก.": "กิโลกรัม",
    "มก.": "มิลลิกรัม", "kg": "กิโลกรัม", "mg": "มิลลิกรัม",
}
EMAIL_SEP = {"@": " แอท ", ".": " ดอท ", "-": " ขีด ", "_": " ขีดล่าง "}
EMAIL_WORDS = {"gmail": "จีเมล", "hotmail": "ฮอตเมล", "yahoo": "ยาฮู", "outlook": "เอาต์ลุก", "com": "คอม", "net": "เน็ต",
               "org": "ออร์ก", "mail": "เมล", "email": "อีเมล"}


def _alt(keys) -> str:
    return "|".join(re.escape(k) for k in sorted(keys, key=len, reverse=True))


RX_EMAIL = re.compile(r"[A-Za-z0-9._-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
RX_EN = re.compile("(?i)(" + _alt(EN_WORDS) + ")")
RX_UNIT = re.compile(r"(?<=[0-9]) *(" + _alt(UNITS) + ")")
RX_SYMBOL = re.compile(_alt(SYMBOLS))
RX_TIME = re.compile(r"([0-9]{1,2}):([0-9]{2})(?: *(?:นาฬิกา|น\.))?")
RX_PHONE = re.compile(r"[0-9]{2,4}[-.][0-9]{3,4}[-.][0-9]{3,4}")
RX_ALNUM = re.compile(r"[A-Za-z]+-?[0-9]+[-0-9A-Za-z]*|[0-9]+-?[A-Za-z]+[-0-9A-Za-z]*")
RX_COMMA_NUM = re.compile(r"-?[0-9]{1,3}(?:,[0-9]{3})+(?:\.[0-9]+)?")
RX_NUM = re.compile(r"-?[0-9]+(?:\.[0-9]+)?")
RX_ABBR = re.compile(_alt(ABBR))
RX_LATIN = re.compile(r"[A-Za-z]+")
RX_AM = re.compile("ํ([่-๋]?)า")


def _is_word(c: str) -> bool:
    """字母或数字（泰文辅音、元音字母算，声调和上下元音符号不算）；用来判断“词的开头”"""
    return c.isalnum() or c == "_"


def _at_word_start(text: str, i: int) -> bool:
    return i == 0 or not _is_word(text[i - 1])


def _sub(rx: re.Pattern, text: str, fn, need_start: bool = False) -> str:
    """和 Kotlin 里的 replaceAll 同一个写法：逐个匹配换，need_start 时只换“词开头”的"""
    out, last = [], 0
    for m in rx.finditer(text):
        if need_start and not _at_word_start(text, m.start()):
            continue
        out.append(text[last:m.start()])
        out.append(fn(m))
        last = m.end()
    out.append(text[last:])
    return "".join(out)


def _group_thai(n: int) -> str:
    if n == 0:
        return ""
    out, rest = [], n
    for place, name in ((100000, "แสน"), (10000, "หมื่น"), (1000, "พัน"), (100, "ร้อย"), (10, "สิบ"), (1, "")):
        d, rest = rest // place, rest % place
        if d == 0:
            continue
        if place == 1:
            out.append("เอ็ด" if n > 1 and d == 1 else DIGITS[d])
        elif place == 10:
            out.append("สิบ" if d == 1 else "ยี่สิบ" if d == 2 else DIGITS[d] + "สิบ")
        else:
            out.append(DIGITS[d] + name)
    return "".join(out)


def int_thai(n: int) -> str:
    if n == 0:
        return "ศูนย์"
    if n < 0:
        return "ลบ" + int_thai(-n)
    parts, k = [], 0
    while n > 0:
        g, n = n % 1000000, n // 1000000
        if g > 0:
            parts.append(_group_thai(g) + "ล้าน" * k)
        k += 1
    return "".join(reversed(parts))


def _digits_thai(s: str) -> str:
    return "".join(DIGITS[int(c)] for c in s)


def _decimal_thai(s: str) -> str:
    if "." in s:
        a, b = s.split(".", 1)
        return int_thai(int(a or "0")) + "จุด" + _digits_thai(b)
    return int_thai(int(s))


def _number(m: re.Match) -> str:
    text = m.group(0)
    neg, raw = text.startswith("-"), text.lstrip("-")
    a, _, b = raw.partition(".")
    if len(a) >= 7:                                     # 七位以上当编号，一个个念
        r = _digits_thai(a) + ("จุด" + _digits_thai(b) if b else "")
        return ("ลบ" if neg else "") + r
    return _decimal_thai(text)


def _email(m: re.Match) -> str:
    out, tok = [], ""

    def flush():
        nonlocal tok
        if tok:
            out.append(EMAIL_WORDS.get(tok.lower()) or "".join(
                DIGITS[int(c)] if c in "0123456789" else LETTERS.get(c.upper(), c) for c in tok))
            tok = ""
    for c in m.group(0):
        if c in EMAIL_SEP:
            flush()
            out.append(EMAIL_SEP[c])
        else:
            tok += c
    flush()
    return "".join(out)


def _time(m: re.Match) -> str:
    h, mi = int(m.group(1)), int(m.group(2))
    return int_thai(h) + "นาฬิกา" + (int_thai(mi) + "นาที" if mi else "")


def _alnum(m: re.Match) -> str:
    return "".join(DIGITS[int(c)] if c in "0123456789" else LETTERS.get(c.upper(), " " if c == "-" else c) for c in m.group(0))


def normalize(text: str, g2p: "ThaiG2p | None" = None) -> str:
    text = RX_AM.sub(lambda m: m.group(1) + "ำ", text)   # 拆开写的 ํา 合回 ำ，不然词典查不到（ทำ、น้ำ）
    if "ๆ" in text and g2p is not None:
        text = g2p.expand_repeat(text)
    for i, c in enumerate("๐๑๒๓๔๕๖๗๘๙"):
        text = text.replace(c, str(i))
    text = _sub(RX_EMAIL, text, _email)
    text = _sub(RX_EN, text, lambda m: EN_WORDS[m.group(0).lower()], need_start=True)
    text = _sub(RX_UNIT, text, lambda m: UNITS[m.group(1)])
    text = _sub(RX_SYMBOL, text, lambda m: SYMBOLS[m.group(0)])
    text = _sub(RX_TIME, text, _time, need_start=True)
    text = _sub(RX_PHONE, text, lambda m: " ".join(_digits_thai(p) for p in re.split(r"[-.]", m.group(0))))
    text = _sub(RX_ALNUM, text, _alnum)
    text = _sub(RX_COMMA_NUM, text, lambda m: _decimal_thai(m.group(0).replace(",", "")))
    text = _sub(RX_NUM, text, _number)
    text = _sub(RX_ABBR, text, lambda m: ABBR[m.group(0)])
    text = _sub(RX_LATIN, text, lambda m: "".join(LETTERS[c.upper()] for c in m.group(0)))
    return text.replace("-", " ")


# ───────────────────────── 2. 切词（newmm：词典最大匹配，切点只能落在字符簇边界） ─────────────────────────
_TCC = """\
เc็ck
เcctาะk
เccีtยะk
เccีtย(?=[เ-ไก-ฮ]|$)k
เcc็ck
เcิc์ck
เcิtck
เcีtยะ?k
เcืtอะ?k
เc[ิีุู]tย(?=[เ-ไก-ฮ]|$)k
เctา?ะ?k
cัtวะk
c[ัื]tc[ุิะ]?k
c[ิุู]์
c[ะ-ู]tk
cรรc์
c็
ct[ะาำ]?k
ck
แc็c
แcc์
แctะ
แcc็c
แccc์
โctะ
[เ-ไ]ct
ก็
อึ
หึ
""".replace("k", "(cc?[dิ]?[์])?").replace("c", "[ก-ฮ]").replace("t", "[่-๋]?").replace("d", "ูุ").split()
RX_TCC = re.compile("|".join(_TCC))
RX_NONTHAI = re.compile(r"[-a-zA-Z]+|[0-9]+([,.][0-9]+)*|[ \t]+|\r?\n|[^\u0E00-\u0E7F \t\r\n]+")
MAX_GRAPH = 50
PLAIN_PUNCT = False                                     # 标点原样交给模型（试验用，见 tts_compare 的 makham-app-p）


def tcc_ends(text: str) -> bytearray:
    """哪些位置可以下刀（字符簇的结尾）"""
    ok = bytearray(len(text) + 1)
    p = 0
    while p < len(text):
        m = RX_TCC.match(text, p)
        p += (m.end() - p) if m and m.end() > p else 1
        ok[p] = 1
    return ok


def _is_cons(c: str) -> bool:
    return "ก" <= c <= "ฮ"


class ThaiG2p:
    def __init__(self, data: Path = DATA):
        self.ph: dict[str, str] = {}
        self.vocab: dict[str, int] = {}
        self.trie: dict = {}
        with gzip.open(data, "rt", encoding="utf-8") as f:
            for line in f:
                line = line.rstrip("\n")
                if line.startswith("#v\t"):               # 第一行：模型认的符号，按编号排
                    for i, c in enumerate(line[3:].split("\t")):
                        if c:
                            self.vocab[c] = i
                    continue
                w, _, p = line.partition("\t")
                if not w:
                    continue
                self.ph[w] = p
                node = self.trie
                for c in w:
                    node = node.setdefault(c, {})
                node[""] = True

    def prefixes(self, text: str, start: int) -> list[int]:
        """词典里从 start 开始的所有词的结束位置（短的在前）"""
        out, node, i = [], self.trie, start
        while i < len(text):
            node = node.get(text[i])
            if node is None:
                break
            i += 1
            if "" in node:
                out.append(i)
        return out

    def _skip_end(self, text: str, begin: int, ok: bytearray) -> int:
        m = RX_NONTHAI.match(text, begin)
        if m and m.end() > begin:
            return m.end()
        for pos in range(begin + 1, len(text)):
            if ok[pos]:
                for e in self.prefixes(text, pos):
                    # 后面接得上一个“像样的词”（不是一两个光辅音）就在这里断
                    if ok[e] and not (e - pos <= 2 and all(_is_cons(c) for c in text[pos:e])):
                        return pos
                m = RX_NONTHAI.match(text, pos)
                if m and m.end() > pos:
                    return pos
        return len(text)

    def tokenize(self, text: str) -> list[str]:
        out: list[str] = []
        if not text:
            return out
        n = len(text)
        ok = tcc_ends(text)
        graph: dict[int, list[int]] = {}
        size = 0
        heap = [0]
        end = 0
        while heap[0] < n:
            begin = heapq.heappop(heap)
            for e in self.prefixes(text, begin):
                if ok[e]:
                    graph.setdefault(begin, []).append(e)
                    size += 1
                    if e not in heap:
                        heapq.heappush(heap, e)
                    if size > MAX_GRAPH:
                        break
            if len(heap) == 1:                              # 只剩一个候选，前面这段没有歧义了
                path = self._bfs(graph, end, heap[0])
                size = 0
                graph = {}
                for p in path[1:]:
                    out.append(text[end:p])
                    end = p
            elif len(heap) == 0:                            # 词典里没有，整段当生词
                end = self._skip_end(text, begin, ok)
                size = 0
                graph = {}
                out.append(text[begin:end])
                heapq.heappush(heap, end)
        return out

    @staticmethod
    def _bfs(graph: dict[int, list[int]], start: int, goal: int) -> list[int]:
        seen = {start}
        queue = [(start, [start])]
        qi = 0
        while qi < len(queue):
            v, path = queue[qi]
            qi += 1
            for p in graph.get(v, []):
                if p == goal:
                    return path + [p]
                if p not in seen:
                    seen.add(p)
                    queue.append((p, path + [p]))
        return [start, goal]

    def expand_repeat(self, text: str) -> str:
        """重复号 ๆ：把前一个词再念一遍"""
        toks: list[str] = []
        for t in self.tokenize(text):
            if "ๆ" in t and t != "ๆ":
                for i, part in enumerate(t.split("ๆ")):
                    if i > 0:
                        toks.append("ๆ")
                    if part:
                        toks.append(part)
            else:
                toks.append(t)
        out: list[str] = []
        rep = 0
        for t in reversed(toks):
            if t == "ๆ":
                rep += 1
            elif rep == 0:
                out.append(t)
            elif not t.isspace():
                out.extend([t] * (rep + 1))
                rep = 0
        return "".join(reversed(out))

    # ───────────────────────── 3. 查表，查不到按拼写规则拼 ─────────────────────────
    def phonemes(self, text: str) -> str:
        """整句的读音符号串：词之间空格，音节之间点"""
        out = []
        for t in self.tokenize(normalize(text, self)):
            if not t.strip():
                continue
            p = self.ph.get(t)
            if p is None:
                if any("ก" <= c <= "๎" for c in t):
                    p = spell(t)
                elif PLAIN_PUNCT:
                    p = t
                else:
                    p = t.replace("?", "ʔ") + "→"         # 原版的写法：标点后面带一个平调符号，问号变成喉塞
            if p:
                out.append(p)
        return " ".join(out)

    def ids(self, text: str, limit: int = 508) -> list[int]:
        body = [self.vocab[c] for c in self.phonemes(text) if c in self.vocab][:limit]
        return [0] + body + [0]

    def vachana_symbols(self, text: str) -> str:
        """同一套切词和读音表，换成 Vachana（Piper 式）认的写法：声调写成元音上的附加符号，音节连写，
        只留句号逗号，原文的空格多停一拍"""
        out = []
        for t in self.tokenize(normalize(text, self)):
            if not t.strip():
                if out and out[-1] != "":
                    out.append("")
                continue
            p = self.ph.get(t)
            if p is None:
                if any("ก" <= c <= "๎" for c in t):
                    p = spell(t)
                else:
                    p = "".join(c for c in t if c in ".,")
                    if p and out:                       # 标点贴着前一个词
                        if out[-1] == "":
                            out.pop()
                        out[-1] += p[0]
                    continue
            if p:
                out.append(" ".join(vachana_word(w) for w in p.split(" ")))
        while out and out[-1] == "":
            out.pop()
        return " ".join(out)

    def vachana_ids(self, text: str, limit: int = 600) -> list[int]:
        ids = [1, 0]
        for c in self.vachana_symbols(text)[:limit]:
            i = VACHANA_IDS.get(c)
            if i is not None:
                ids += [i, 0]
        return ids + [2]


VACHANA_TONE = {"→": "", "↓": "\u0300", "↘": "\u0302", "↑": "\u0301", "↗": "\u030C"}
VACHANA_IDS = {" ": 3, ",": 8, ".": 10, "a": 14, "b": 15, "d": 17, "e": 18, "f": 19, "h": 20, "i": 21, "j": 22, "k": 23,
               "l": 24, "m": 25, "n": 26, "o": 27, "p": 28, "r": 30, "s": 31, "t": 32, "u": 33, "w": 35, "ŋ": 44,
               "ɔ": 54, "ɕ": 55, "ə": 59, "ɛ": 61, "ɯ": 79, "ʔ": 109, "ː": 122, "ʰ": 145,
               "\u0300": 161, "\u0301": 162, "\u0302": 163, "\u030C": 164}
VOWELS = "aiueoɯɛɔə"


def vachana_word(word: str) -> str:
    """一个词的读音串（音节用点隔开、末尾是声调箭头）→ Vachana 的写法"""
    out = []
    for syl in word.split("."):
        tone = ""
        if syl and syl[-1] in VACHANA_TONE:
            tone, syl = VACHANA_TONE[syl[-1]], syl[:-1]
        syl = syl.replace("ʨ", "tɕ").replace("ɤ", "ə").replace("ia", "iə").replace("ɯa", "ɯə").replace("ua", "uə")
        for i, c in enumerate(syl):
            if c in VOWELS:
                syl = syl[:i + 1] + tone + syl[i + 1:]
                break
        out.append(syl)
    return "".join(out)


# ───────────────────────── 4. 生词按泰文拼写规则拼读 ─────────────────────────
MID = {"ก": "k", "จ": "ʨ", "ด": "d", "ฎ": "d", "ต": "t", "ฏ": "t", "บ": "b", "ป": "p", "อ": "ʔ"}
HIGH = {"ข": "kʰ", "ฃ": "kʰ", "ฉ": "ʨʰ", "ฐ": "tʰ", "ถ": "tʰ", "ผ": "pʰ", "ฝ": "f", "ศ": "s", "ษ": "s", "ส": "s", "ห": "h"}
LOW = {"ค": "kʰ", "ฅ": "kʰ", "ฆ": "kʰ", "ง": "ŋ", "ช": "ʨʰ", "ซ": "s", "ฌ": "ʨʰ", "ญ": "j", "ฑ": "tʰ", "ฒ": "tʰ", "ณ": "n",
       "ท": "tʰ", "ธ": "tʰ", "น": "n", "พ": "pʰ", "ฟ": "f", "ภ": "pʰ", "ม": "m", "ย": "j", "ร": "r", "ล": "l", "ว": "w",
       "ฬ": "l", "ฮ": "h"}
FINAL = {}
for _cs, _s in (("กขคฆ", "k"), ("จชซฎฏฐฑฒดตถทธศษส", "t"), ("บปพฟภ", "p"), ("นณญรลฬ", "n"), ("ม", "m"), ("ง", "ŋ"),
                ("ย", "j"), ("ว", "w")):
    for _c in _cs:
        FINAL[_c] = _s
SONOR = "งญนมยรลว"
CLUSTER2 = {"ร": "กขคตปพดฟบท", "ล": "กขคปพผฟบ", "ว": "กขค"}      # 第二个辅音 → 能和它连读的第一个辅音
TONE_MARK = "่้๊๋"
LEAD = "เแโใไ"
TONES = {"mid": "→", "low": "↓", "fall": "↘", "high": "↑", "rise": "↗"}


def _initial(s: str, i: int) -> tuple[str, str, int]:
    """从 i 读声母：返回（读音，高中低，新位置）"""
    c = s[i]
    nxt = s[i + 1] if i + 1 < len(s) else ""
    if c == "ห" and nxt and nxt in SONOR and _joins(s, i + 2):            # ห 带低辅音：按高辅音算
        return LOW[nxt], "high", i + 2
    if c == "อ" and nxt == "ย" and _joins(s, i + 2):
        return "j", "mid", i + 2
    cls = "mid" if c in MID else "high" if c in HIGH else "low"
    snd = MID.get(c) or HIGH.get(c) or LOW.get(c) or ""
    if nxt and nxt in CLUSTER2 and c in CLUSTER2[nxt] and _joins(s, i + 2):
        return snd + LOW[nxt], cls, i + 2
    return snd, cls, i + 1


def _joins(s: str, i: int) -> bool:
    """前面两个辅音算不算一个声母：后面紧跟写出来的元音、声调，或者当元音用的 อ ว"""
    return _has_nucleus(s, i) or (i < len(s) and s[i] in "อว" and i + 1 < len(s))


def _has_nucleus(s: str, i: int) -> bool:
    """i 处是不是写出来的元音或声调符号（有的话前面两个辅音才算一个声母）"""
    return i < len(s) and (s[i] in "ะัาำิีึืุู็" or s[i] in TONE_MARK)


def _tone(cls: str, mark: str, live: bool, long: bool) -> str:
    if mark == "่":
        return TONES["fall"] if cls == "low" else TONES["low"]
    if mark == "้":
        return TONES["high"] if cls == "low" else TONES["fall"]
    if mark == "๊":
        return TONES["high"]
    if mark == "๋":
        return TONES["rise"]
    if live:
        return TONES["rise"] if cls == "high" else TONES["mid"]
    if cls == "low":
        return TONES["fall"] if long else TONES["high"]
    return TONES["low"]


def _final_ok(s: str, i: int) -> bool:
    """i 处的辅音是不是当前音节的韵尾：后面没有它自己的元音才是"""
    if i >= len(s) or not _is_cons(s[i]):
        return False
    j = i + 1
    if j >= len(s):
        return True
    if s[j] == "อ" and (j + 1 >= len(s) or _is_cons(s[j + 1])):          # 后面的 อ 是它的元音（ดอก 的 ด）
        return False
    return not (s[j] in "ะัาำิีึืุู็" or s[j] in TONE_MARK)


def spell(word: str) -> str:
    """词典里没有的泰文按拼写规则拼成读音符号；不是泰文（标点等）返回空串"""
    s = re.sub(r"[ก-ฮ][ิุ]?์", "", word)                  # 不发音的字母
    s = s.replace("เเ", "แ").replace("ํา", "ำ")
    s = re.sub(r"[^ก-ฮะ-ูเ-๋]", "", s)
    out: list[str] = []
    i, n = 0, len(s)
    carry = ""                                              # 前一个音节是“高/中辅音 + 没写的 a”时，把高低带给后面的响音
    closed = False
    while i < n:
        if closed and i == n - 1 and _is_cons(s[i]):        # 闭音节后面多出来的一个辅音不念（จุรณ、ตรึงศ）
            break
        lead = ""
        if s[i] in LEAD:
            lead = s[i]
            i += 1
        if i >= n or not _is_cons(s[i]):
            i += 1 if not lead else 0                       # 落单的符号，跳过
            continue
        start = i
        ini, cls, i = _initial(s, i) if not lead else _initial_after_lead(s, i)
        if carry and i == start + 1 and s[start] in SONOR:
            cls = carry
        carry = ""
        mark = ""
        vowel, long, fin = "", False, ""

        def take_mark():
            nonlocal i, mark
            while i < n and (s[i] in TONE_MARK or s[i] == "็"):
                if s[i] in TONE_MARK:
                    mark = s[i]
                i += 1

        short_sign = i < n and s[i] == "็"
        take_mark()
        c = s[i] if i < n else ""
        if lead in ("ใ", "ไ"):
            vowel, fin = "a", "j"
            if c == "ย":
                i += 1
        elif lead == "เ":
            if c in ("ี", "ื"):                                   # เ-ีย เ-ือ
                i += 1
                take_mark()
                if i < n and s[i] in "ยอ":
                    vowel, long = ("ia" if c == "ี" else "ɯa"), True
                    i += 1
                    if i < n and s[i] == "ะ":
                        i += 1
                else:
                    vowel, long = "eː", True
            elif c == "ิ":                                  # เ-ิ-
                i += 1
                take_mark()
                vowel, long = "ɤː", True
            elif c == "า":
                i += 1
                if i < n and s[i] == "ะ":
                    i += 1
                    vowel = "ɔ"
                else:
                    vowel, fin = "a", "w"
            elif c == "อ" and not _has_nucleus(s, i + 1):
                i += 1
                if i < n and s[i] == "ะ":
                    i += 1
                    vowel = "ɤ"
                else:
                    vowel, long = "ɤː", True
            elif c == "ย" and i + 1 >= n:
                i += 1
                vowel, long, fin = "ɤː", True, "j"
            elif c == "ะ":
                i += 1
                vowel = "e"
            else:
                vowel, long = ("e", False) if short_sign else ("eː", True)
        elif lead == "แ":
            if c == "ะ":
                i += 1
                vowel = "ɛ"
            else:
                vowel, long = ("ɛ", False) if short_sign else ("ɛː", True)
        elif lead == "โ":
            if c == "ะ":
                i += 1
                vowel = "o"
            else:
                vowel, long = "oː", True
        elif c == "ะ":
            i += 1
            vowel = "a"
        elif c == "ั":
            i += 1
            take_mark()
            if i < n and s[i] == "ว" and (not _has_nucleus(s, i + 1) or s[i + 1] == "ะ"):
                i += 1
                vowel, long = "ua", True
                if i < n and s[i] == "ะ":
                    i += 1
            else:
                vowel = "a"
        elif c == "า":
            i += 1
            vowel, long = "aː", True
        elif c == "ำ":
            i += 1
            vowel, fin = "a", "m"
        elif c and c in "ิีึืุู":
            i += 1
            take_mark()
            vowel, long = {"ิ": ("i", False), "ี": ("iː", True), "ึ": ("ɯ", False), "ื": ("ɯː", True),
                           "ุ": ("u", False), "ู": ("uː", True)}[c]
            if c == "ื" and i < n and s[i] == "อ" and not _has_nucleus(s, i + 1):
                i += 1
        elif c == "ร" and i + 1 < n and s[i + 1] == "ร":   # -รร-
            i += 2
            vowel = "a"
            if not _final_ok(s, i):
                fin = "n"
        elif c == "อ" and not _has_nucleus(s, i + 1):
            i += 1
            vowel, long = ("ɔ", False) if short_sign else ("ɔː", True)
        elif c == "ว" and _final_ok(s, i + 1) and not _has_nucleus(s, i + 1):
            i += 1
            vowel, long = "ua", True
        elif _final_ok(s, i):
            vowel = "o"                                     # 两个辅音夹着没写的 o
        else:
            vowel = "a" if i < n else "ɔː"                  # 光一个辅音：词中间念 a，落单的念字母名
            long = i >= n
            if i < n and cls != "low" and not lead:
                carry = cls
        take_mark()
        open_only = (i > 0 and s[i - 1] == "ะ") or lead in ("ใ", "ไ")      # 写了 ะ 的音节后面不再带韵尾
        if not fin and not open_only and _final_ok(s, i):
            fin = FINAL.get(s[i], "")
            i += 1
            if mark == "่" and vowel in ("ɔː", "eː", "ɛː"):                 # 带第一声调号又有韵尾的，多数念短（ต้อง 之类不在此列）
                vowel, long = vowel[0], False
        live = fin in ("n", "m", "ŋ", "j", "w") or (not fin and long)
        tone = _tone(cls, mark, live, long)
        if not fin and not long and i >= n:
            fin = "ʔ"                                       # 词尾的短元音收喉塞（读音表里就是这么标的）
        closed = bool(fin) and fin != "ʔ"
        out.append(ini + vowel + fin + tone)
    return ".".join(out)


def _initial_after_lead(s: str, i: int) -> tuple[str, str, int]:
    """前置元音后面的声母：เกรียน 这种两个辅音连读的也认"""
    c = s[i]
    nxt = s[i + 1] if i + 1 < len(s) else ""
    cls = "mid" if c in MID else "high" if c in HIGH else "low"
    snd = MID.get(c) or HIGH.get(c) or LOW.get(c) or ""
    after = s[i + 2] if i + 2 < len(s) else ""
    if c == "ห" and nxt and nxt in SONOR and (not after or not _is_cons(after) or _final_ok(s, i + 2)):
        return LOW[nxt], "high", i + 2
    if nxt and nxt in CLUSTER2 and c in CLUSTER2[nxt] and (not after or not _is_cons(after) or _final_ok(s, i + 2)):
        return snd + LOW[nxt], cls, i + 2
    return snd, cls, i + 1


# 期望值里除 200 句日常话外，再加数字、钟点、单位、字母、重复号等容易出错的写法，和一批词典外的生词
EXTRA = [
    "ราคา 1,250.50 บาท ลด 20% เที่ยวบิน CA123 เวลา 14:30 น.", "โทร 02-123-4567 หรืออีเมล somchai.w@gmail.com",
    "iPhone 15 Pro ราคา ๓๕,๙๐๐ บาท", "เด็กๆ ไปโรงเรียนทุกๆ วัน", "ระยะทาง 12km อุณหภูมิ 35°C ก.พ. 2026",
    "-5 องศา 1000000 และ 12345678", "ทํางานที่ กทม. ดร.สมชาย Wi-Fi แผน A", "ห้อง B12 ชั้น 3 ประตู 7/2", "ไปไหนมา? สบายดีไหม!",
    "คุณแจ็คกับนิกิต้าจะไปฟลอริด้า", "อืม... เเล้วเเต่นะ", "21 คน 101 บาท 11 โมง", "0.5 กก. 3 มล. 250ml", "08:05 12:00 น. 7:30นาฬิกา",
]
SPELL = ["แจ็ค", "นิกิต้า", "ฟลอริด้า", "มั๊ย", "เฮ้", "แคลร์", "เตอร์", "กลอก", "หยวน", "สนุก", "กนก", "โปร", "เกรียน", "ค", "ข", "ล่ะ",
         "กระบม", "จ้อง", "บ่อน", "เเล้ว", "ดอก", "จุรณ", "น้ำ", "ไวทย์", "เบลล์", "ซาวด์", "ร๊อค", "เวย์", "จั๊วะ", "เมือง", "เสีย", "เกาะ",
         "เถอะ", "เดิน", "เลย", "ธรรม", "สวน", "ตัว", "ใจ", "ไทย", "เอา", "โต๊ะ", "แพะ", "เตะ", "เป็น", "แข็ง", "ก็", "ผู้", "ชื่อ", "คือ"]


def main() -> None:
    a = sys.argv[1:]
    g = ThaiG2p()
    if a and a[0] == "--check":
        rows = json.load(open(a[1], encoding="utf-8"))
        same = tok_same = 0
        diff = []
        for r in rows:
            mine = g.phonemes(r["text"])
            tok_same += [t for t in g.tokenize(normalize(r["text"], g)) if t.strip()] == [t for t in r["tok"] if t.strip()]
            if mine == r["ph"]:
                same += 1
            else:
                diff.append((r["text"], r["ph"], mine))
        print(f"{len(rows)} 句：读音符号完全一致 {same}（{same / len(rows):.1%}），切词一致 {tok_same}（{tok_same / len(rows):.1%}）")
        for t, ref, mine in diff[: int(a[2]) if len(a) > 2 else 10]:
            print("  原文", t, "\n  原版", ref, "\n  本版", mine)
        return
    if a and a[0] == "--expected":                          # 重新生成 App 单元测试的期望值（ThaiG2pTest 逐条核对）
        rows = [json.loads(l)["text"] for l in open(ROOT / "tests/bench/tts_compare/sent/th.jsonl", encoding="utf-8")] + EXTRA
        out = {"sentences": [{"text": t, "ph": g.phonemes(t), "ids": g.ids(t), "vph": g.vachana_symbols(t), "vids": g.vachana_ids(t)} for t in rows],
               "spell": [{"word": w, "ph": spell(w)} for w in SPELL]}
        dst = ROOT / "app/src/test/resources/thai_g2p_expected.json"
        dst.write_text(json.dumps(out, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
        print(f"写了 {len(rows)} 句 + {len(SPELL)} 个生词到 {dst.relative_to(ROOT)}")
        return
    for t in a:
        print(g.phonemes(t))
        print(g.ids(t))


if __name__ == "__main__":
    main()
