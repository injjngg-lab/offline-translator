"""成人/性话题多语词表（lexicon/adult_lexicon.json，由 lexicon/build.py 从各语言词表合并而来）。

两个用途：
1. 识别热词：hotwords(lang) 给出可触发的说法（不带 ~）；core=True 只取每个意思的前两个，给识别模型用的小集合。
2. 翻译术语表：glossary(原文, 源语言, 目标语言) → [(原文里的说法, 目标语言首选译法)]，按混元翻译模型官方的
   术语干预格式放进提示词。匹配规则（App 里要照做）：
   - 小写；先把 blockers 里的普通词抹成空格；
   - 英语/越南语按整词匹配：把非字母数字换成空格，两边补空格，查 " 说法 " 是否在里面；
   - 中日泰韩按子串匹配（其中纯拉丁字母的说法如 NTR、AV 按整词匹配）；
   - 最长的说法优先，同一个意思只取一次，命中后把那段抹掉，最多 6 条。
3. 说法分三级（词表里 term_only / ctx_only 两张表按语言列出降级的说法，见 lexicon/everyday.json）：
   - 明确的床上话（鸡巴、操我、射里面）：总是给译法，并且单凭它就进入成人语境；
   - 话题词 term_only（怀孕、避孕套、同性恋、性骚扰、妓女、阴道、卧槽……看病、买药、报警、聊新闻时也会说）：
     总是给译法，但不单凭它进入成人语境；已经在成人语境里时算一处命中；
   - 撞车词 ctx_only（上床→上床睡觉、快餐、harder、turn on、penetrate）以及带 @ / ~ 的说法：只在成人语境里才给译法。
4. 没有明确床上话的句子，一句里凑齐两处证据也算成人话（is_adult / evidence）：韩语、日语很多床上话本身和日常词撞车
   （보지、자지、入れて），只能靠两处同时出现来认。日常高频的撞车词和称呼（weak 表）不算证据。
环境变量 LEX=v1 时改用第一版 57 个意思的小词表（对比用）。
"""
import json
import os
import re
from pathlib import Path

if os.environ.get("LEX") == "v1":
    from adult_lexicon_v1 import LANGS, glossary, hotwords  # noqa: F401
else:
    _D = json.loads(Path(os.environ.get("LEX_PATH") or Path(__file__).resolve().parent / "lexicon" / "adult_lexicon.json").read_text(encoding="utf-8"))
    LANGS = tuple(_D["langs"])
    WORD_LANGS = {"en", "vi", "ms"}
    # 老挝文同一个字有两种写法：ຳ 和拆开的 ໍ+າ、ໜ/ໝ/ຫຼ 和 ຫ+ນ/ມ/ລ（网页语料、人工转写多是拆开的，识别模型多是合一的），匹配前统一成合一写法
    #（拆开写时声调符号可能在 ໍ 前也可能夹在 ໍ 和 າ 中间：ນ້ໍາ、ນໍ້າ → ນ້ຳ）
    _LO_AM = re.compile("\u0ecd([\u0ec8-\u0ecb]?)\u0eb2")
    _LO_NORM = (("\u0eab\u0e99", "\u0edc"), ("\u0eab\u0ea1", "\u0edd"), ("\u0eab\u0ea5", "\u0eab\u0ebc"))
    # 老挝文按词断开的识别结果（chanpaai 等，“ອ້າຍ ງຽນ ຫຼາຍ”）：老挝字之间的空格去掉再匹配（老挝文书写本来不按词空格）
    _LO_SP = re.compile(r"(?<=[\u0e80-\u0eff])\s+(?=[\u0e80-\u0eff])")

    def _lower(s, lang):
        s = s.lower()
        if lang == "lo":
            s = _LO_AM.sub("\\1\u0eb3", s)
            for a, b in _LO_NORM:
                s = s.replace(a, b)
            s = _LO_SP.sub("", s)
        return s

    _BLOCK = {l: sorted((_lower(w, l) for w in ws), key=len, reverse=True) for l, ws in _D.get("blockers", {}).items()}
    _INDEX = {}  # lang -> [(form_lower, concept, level)] 长的在前；level 0=总是触发，1=只在成人语境触发
    def _norm_form(f, lang):
        """英语/越南语的说法和原文一样去标点（don't → don t），否则带撇号/连字符的说法永远匹配不上"""
        f = _lower(f, lang)
        return " ".join(re.sub(r"[^\w]+", " ", f).split()) if lang in WORD_LANGS else f

    _CTX_EXCLUDE = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("ctx_exclude", {}).items()}
    _TERM_ONLY = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("term_only", {}).items()}
    _CTX_ONLY = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("ctx_only", {}).items()}
    # “一句里凑齐两处证据就算成人话”用的两张表：weak = 不能当证据的弱撞车词；pair_terms = 可当证据的话题词
    _WEAK = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("weak", {}).items()}
    _PAIR_TERMS = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("pair_terms", {}).items()}
    for _c in _D["concepts"]:
        for _l, _forms in _c["forms"].items():
            for _f in _forms:
                lvl = 1 if _f[:1] in "@~" else 0
                w = _norm_form(_f[1:] if lvl else _f, _l)
                if not w:
                    continue
                if _f.startswith("~"):
                    # 成人语境里，有歧义的说法大多就是成人意思；但中日韩泰单字（干、操、日）和 ctx_exclude 里的仍不触发
                    if not ((_l in WORD_LANGS or len(w) >= 2) and w not in _CTX_EXCLUDE.get(_l, ())):
                        continue
                disp = (_f[1:] if lvl else _f).lower()
                if not lvl and w in _CTX_ONLY.get(_l, ()):
                    lvl = 1
                # level：0=明确的床上话，1=只在成人语境触发，2=话题词（总是给译法，但不单凭它进入成人语境）
                if not lvl and w in _TERM_ONLY.get(_l, ()):
                    lvl = 2
                _INDEX.setdefault(_l, []).append((w, _c, lvl, disp))
    for _l in _INDEX:
        _INDEX[_l].sort(key=lambda x: -len(x[0]))

    def _prep(text, lang):
        t = _lower(text, lang)
        for b in _BLOCK.get(lang, []):
            t = t.replace(b, " " * len(b))
        if lang in WORD_LANGS:
            t = " " + re.sub(r"[^\w]+", " ", t) + " "
        return t

    def hotwords(lang, core=False):
        seen, out = set(), []
        for c in _D["concepts"]:
            n = 0
            for f in c["forms"].get(lang, []):
                if f.startswith("~") or f.startswith("@"):
                    continue
                if core and n >= 2:
                    break
                n += 1
                if f.lower() not in seen:
                    seen.add(f.lower())
                    out.append(f)
        return out

    def is_adult(text, src):
        """这句话本身算不算成人话：有明确的床上话；或者一句里凑齐两处证据（见 evidence）。话题词、撞车词单独一处不算。"""
        t = _prep(text, src)
        if any(_hit(t, f, src) for f, c, lv, _ in _INDEX.get(src, []) if lv == 0):
            return True
        return evidence(text, src) >= 2

    def evidence(text, src, max_hits=2):
        """一句话里有几处够当证据的说法（按意思去重，数到 max_hits 为止）。App 里 TermGlossary.evidence。
        证据 = 只在成人语境才算数的说法（@ / ~ / 撞车词）里不在 weak 表的，加上 pair_terms 里的话题词；
        weak 表里的（称呼、日常高频的撞车词：오빠、보지、パパ、爸爸、harder、baby）和其余话题词不算，但照样占位（长说法优先、命中后抹掉）。
        这种语言没有 weak 表（印地、马来）时不启用，返回 0（老挝语 D-007 起有 weak 表）。"""
        if src not in _WEAK:
            return 0
        t = _prep(text, src)
        used, n = set(), 0
        weak, pair = _WEAK[src], _PAIR_TERMS.get(src, ())
        for f, c, lv, _ in _INDEX.get(src, []):
            if not lv or c["id"] in used:
                continue
            if src not in WORD_LANGS and f.isascii():
                m = re.search(r"(?<![a-z0-9])" + re.escape(f) + r"(?![a-z0-9])", t)
                if not m:
                    continue
                t = t[:m.start()] + " " * len(f) + t[m.end():]
            else:
                key = f" {f} " if src in WORD_LANGS else f
                if key not in t:
                    continue
                t = t.replace(key, " " * len(key) if src not in WORD_LANGS else "  ")
            used.add(c["id"])
            if (f not in weak) if lv == 1 else (f in pair):
                n += 1
                if n >= max_hits:
                    break
        return n

    def _hit(t, f, src):
        if src not in WORD_LANGS and f.isascii():
            return re.search(r"(?<![a-z0-9])" + re.escape(f) + r"(?![a-z0-9])", t) is not None
        return (f" {f} " if src in WORD_LANGS else f) in t

    def context_hits(text, src, max_hits=2):
        """这句话里有几处只在成人语境才算数的说法（@ / ~ / 撞车词 / 话题词，按意思去重，数到 max_hits 为止）。App 里 TermGlossary.contextHits。"""
        t = _prep(text, src)
        used = set()
        for f, c, lv, _ in _INDEX.get(src, []):
            if not lv or c["id"] in used:
                continue
            if src not in WORD_LANGS and f.isascii():
                m = re.search(r"(?<![a-z0-9])" + re.escape(f) + r"(?![a-z0-9])", t)
                if not m:
                    continue
                t = t[:m.start()] + " " * len(f) + t[m.end():]
            else:
                key = f" {f} " if src in WORD_LANGS else f
                if key not in t:
                    continue
                t = t.replace(key, " " * len(key) if src not in WORD_LANGS else "  ")
            used.add(c["id"])
            if len(used) >= max_hits:
                break
        return len(used)

    def glossary(text, src, tgt, limit=None, adult=False):
        """adult=True 表示处在成人语境（这句或最近几句有明确成人说法），这时有歧义的说法也触发，最多 8 条（平时 6 条）"""
        if limit is None:
            limit = 8 if adult else 6
        t = _prep(text, src)
        found, used = [], set()
        for f, c, lv, disp in _INDEX.get(src, []):
            if lv == 1 and not adult:
                continue
            if c["id"] in used or tgt not in c["target"]:
                continue
            key = f" {f} " if src in WORD_LANGS else f
            if src not in WORD_LANGS and f.isascii():
                # 中日泰韩里的拉丁字母说法（NTR、BJ、AV）要整词匹配，免得命中 Sintra 这种词的一部分
                m = re.search(r"(?<![a-z0-9])" + re.escape(f) + r"(?![a-z0-9])", t)
                if not m:
                    continue
                found.append((disp, c["target"][tgt]))
                used.add(c["id"])
                t = t[:m.start()] + " " * len(f) + t[m.end():]
                if len(found) >= limit:
                    break
                continue
            if key in t:
                found.append((disp, c["target"][tgt]))
                used.add(c["id"])
                t = t.replace(key, " " * len(key) if src not in WORD_LANGS else "  ")
                if len(found) >= limit:
                    break
        return found
