"""成人/性话题多语词表（lexicon/adult_lexicon.json，由 lexicon/build.py 从各语言词表合并而来）。

两个用途：
1. 识别热词：hotwords(lang) 给出可触发的说法（不带 ~）；core=True 只取每个意思的前两个，给识别模型用的小集合。
2. 翻译术语表：glossary(原文, 源语言, 目标语言) → [(原文里的说法, 目标语言首选译法)]，按混元翻译模型官方的
   术语干预格式放进提示词。匹配规则（App 里要照做）：
   - 小写；先把 blockers 里的普通词抹成空格；
   - 英语/越南语按整词匹配：把非字母数字换成空格，两边补空格，查 " 说法 " 是否在里面；
   - 中日泰韩按子串匹配（其中纯拉丁字母的说法如 NTR、AV 按整词匹配）；
   - 阿拉伯语（AFFIX_LANGS）也按整词，但词前允许连写的 و/ف（和）、ب/ل（介词、口语现在时）、ال（冠词）及其组合，
     最后一个词后允许连写的代词 ني/ك/ه/ها/نا/كم/كن/هم/هن/و（我/你/他/她/我们/你们/他们）：ونيكني、بالزب、كسها 都能认，
     ميكانيكي、تكنيك、عكس、كسر、كسل 这种普通词不会误中（见 _affix_rx 的说明）；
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

import long_words
import zh_words

if os.environ.get("LEX") == "v1":
    from adult_lexicon_v1 import LANGS, glossary, hotwords  # noqa: F401
else:
    _D = json.loads(Path(os.environ.get("LEX_PATH") or Path(__file__).resolve().parent / "lexicon" / "adult_lexicon.json").read_text(encoding="utf-8"))
    LANGS = tuple(_D["langs"])
    WORD_LANGS = {"en", "vi", "ms", "ar", "ru", "es", "pt", "fr", "de", "id", "tl", "tr", "it", "fa", "ur"}
    # 阿拉伯语：整词匹配，但允许常见的连写前缀和代词后缀（见 _affix_rx）。屏蔽词也按整词抹（见 _prep）
    AFFIX_LANGS = {"ar"}
    # 12-29 新语言：屏蔽词也去标点、按整词抹（pique-nique、n'arrête pas de 这类带连字符/撇号的普通词组；也不会抹坏别的词）
    BLOCK_WORD_LANGS = {"ru", "es", "pt", "fr", "de", "id", "tl"}
    # 阿拉伯语只为匹配统一写法（不改显示）：去掉元音符号、拉长线（ـ），أ/إ/آ/ٱ→ا，ى→ي，ة→ه，波斯写法 ی→ي、ک→ك
    _AR_MARKS = re.compile("[\u064b-\u065f\u0670\u0640]")
    _AR_MAP = str.maketrans({"\u0623": "\u0627", "\u0625": "\u0627", "\u0622": "\u0627", "\u0671": "\u0627",
                             "\u0649": "\u064a", "\u0629": "\u0647", "\u06cc": "\u064a", "\u06a9": "\u0643"})
    # 前缀：و/ف（和）可再接 ب/ل（介词；ب 也是黎凡特、埃及口语的现在时 بنيكك）或冠词 ال（بال、لل 是介词连冠词的写法）；
    # 不收 ك（像）：ك+سكس 会拼出 كسكس（古斯米）；不收 ه/ح（埃及口语将来时）：拼出的普通词太多，常用的整个写进词表。
    # 后缀：宾格/所有格代词。不收 ي（我的）：سكسي（性感）、جنسي（性的）这种形容词都以 ي 结尾，زبي、كسي 这类直接写进词表。
    _AR_PRE = "(?:[\u0648\u0641]?(?:\u0628\u0627\u0644|\u0627\u0644|\u0644\u0644|[\u0628\u0644])?)"
    _AR_SUF = "(?:\u0646\u064a|\u0647\u0627|\u0647\u0645|\u0647\u0646|\u0646\u0627|\u0643\u0645|\u0643\u0646|[\u0643\u0647\u0648])?"
    _AFFIX_RX = {}

    def _affix_rx(f):
        """阿拉伯语说法 f（已规范化、词间一个空格）的匹配正则：第一个词前可带前缀，最后一个词后可带代词后缀，前后必须是空格
        （句子已按 _prep 换成“空格 词 空格 词 空格”）。App 里 TermGlossary.affixRegex 逐字一样。"""
        rx = _AFFIX_RX.get(f)
        if rx is None:
            rx = _AFFIX_RX[f] = re.compile("(?<= )" + _AR_PRE + " ".join(re.escape(w) for w in f.split(" ")) + _AR_SUF + "(?= )")
        return rx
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
        elif lang == "ar":
            s = _AR_MARKS.sub("", s).translate(_AR_MAP)
        return s

    _INDEX = {}  # lang -> [(form_lower, concept, level)] 长的在前；level 0=总是触发，1=只在成人语境触发
    def _norm_form(f, lang):
        """英语/越南语的说法和原文一样去标点（don't → don t），否则带撇号/连字符的说法永远匹配不上"""
        f = _lower(f, lang)
        return " ".join(re.sub(r"[^\w]+", " ", f).split()) if lang in WORD_LANGS else f

    # 阿拉伯语的屏蔽词按整词（规范化成和说法一样的写法），其余语言按子串
    _BLOCK = {l: sorted(((_norm_form(w, l) if l in AFFIX_LANGS or l in BLOCK_WORD_LANGS else _lower(w, l)) for w in ws), key=len, reverse=True)
              for l, ws in _D.get("blockers", {}).items()}

    _CTX_EXCLUDE = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("ctx_exclude", {}).items()}
    _TERM_ONLY = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("term_only", {}).items()}
    _CTX_ONLY = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("ctx_only", {}).items()}
    # “一句里凑齐两处证据就算成人话”用的两张表：weak = 不能当证据的弱撞车词；pair_terms = 可当证据的话题词
    _WEAK = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("weak", {}).items()}
    _PAIR_TERMS = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("pair_terms", {}).items()}
    # D-001K：亲密模式里日常常用的撞车词（weak 表里 Tatoeba 日常句常出现的），本句另有成人/话题说法才给成人译法（见 glossary）
    _GATE = {l: {_norm_form(w, l) for w in ws} for l, ws in _D.get("intimate_gate", {}).items()}
    # D-009W：交叉评审后只在这个方向去掉的译法：方向 → {(小写说法, 译法)}（与 TermGlossary.pairDrop 一致）
    _PAIR_DROP = {d: {(f.lower(), t) for f, t in ps} for d, ps in _D.get("pair_drop", {}).items()}
    # 日语片假名短撞车词（≤3 字、只在成人语境触发的，如 イク、バック、ゴム）：前一个字是片假名、或后一个字是片假名大字（不是 ッ/ァィゥェォ/ャュョ/ー、
    # 也不是同一个说法重复）就算长词中间（マイク、フィードバック、イクラ），不算命中。明确/话题词（ゲイ、レイプ、ポルノ、フェチ）不限：
    # セカンドレイプ、ゲイカップル、メガネフェチ 本来就该认
    _KATA = re.compile("[\u30a1-\u30fa\u30fc]+")
    _KATA_BIG = "[\u30a2\u30a4\u30a6\u30a8\u30aa-\u30c2\u30c4-\u30e2\u30e4\u30e6\u30e8-\u30fa]"
    _BOUND = {}
    _KATA_LV1 = {}  # lang -> 只在成人语境触发（level 1）的说法，索引建好后填

    def _bound(f, src):
        """要按边界匹配的说法的正则（中日泰韩里的纯拉丁字母说法；日语片假名短说法），其余返回 None。App 里 Entry.ascii"""
        if src in WORD_LANGS:
            return None
        k = (src, f)
        if k not in _BOUND:
            if f.isascii():
                _BOUND[k] = re.compile(r"(?<![a-z0-9])" + re.escape(f) + r"(?![a-z0-9])")
            elif src == "ja" and len(f) <= 3 and _KATA.fullmatch(f) and f in _KATA_LV1.get(src, ()):
                e = re.escape(f)
                _BOUND[k] = re.compile("(?<![\u30a1-\u30fa\u30fc])" + e + "(?!(?!" + e + ")" + _KATA_BIG + ")")
            else:
                _BOUND[k] = None
        return _BOUND[k]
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
        _KATA_LV1[_l] = {w for w, _c, lvl, _d in _INDEX[_l] if lvl == 1}
    # D-022：同一个说法既在骂人类又在别的类（asshole/dick/prick/twat/bitch）时，按前一个词取舍（见 everyday.json dual_insult）。
    # _DUAL[lang] = (这语言里两类共用的说法, insult_before, body_before)；只对按词分写的语言启用
    _DUAL = {}
    for _l, _cfg in _D.get("dual_insult", {}).items():
        if _l not in WORD_LANGS or not isinstance(_cfg, dict):
            continue
        _cats = {}
        for w, c, lv, _ in _INDEX.get(_l, []):
            _cats.setdefault(w, set()).add(c.get("cat") == "骂人")
        _DUAL[_l] = ({w for w, cs in _cats.items() if len(cs) == 2},
                     set(_cfg.get("insult_before", [])), set(_cfg.get("body_before", [])))

    def _dual_skip(t, f, c, src):
        """骂人/身体两可的说法：按前一个词决定这条（意思 c）该不该让给另一个意思。True = 跳过这条。"""
        d = _DUAL.get(src)
        if not d or f not in d[0]:
            return False
        i = t.find(f" {f} ")
        if i < 0:
            return False
        prev = t[:i].split()
        prev = prev[-1] if prev else ""
        insult = c.get("cat") == "骂人"
        if prev == "" or prev in d[1]:
            return not insult
        if prev in d[2]:
            return insult
        return False

    def _prep(text, lang):
        t = _lower(text, lang)
        if lang in AFFIX_LANGS or lang in BLOCK_WORD_LANGS:  # 阿拉伯语和 12-29 新语言：先分好词，屏蔽词按整词抹（عكس 这种词不会被子串抹坏别的词）
            t = " " + re.sub(r"[^\w]+", " ", t) + " "
            for b in _BLOCK.get(lang, []):
                t = t.replace(f" {b} ", " " * (len(b) + 2))
            return t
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
        if any(_hit(t, f, src, text) for f, c, lv, _ in _INDEX.get(src, []) if lv == 0):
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
            if src in AFFIX_LANGS:
                rx = _affix_rx(f)
                if not rx.search(t):
                    continue
                t = rx.sub(" ", t)
            elif _bound(f, src):
                m = _bound(f, src).search(t)
                if not m:
                    continue
                t = t[:m.start()] + " " * len(f) + t[m.end():]
            else:
                key = f" {f} " if src in WORD_LANGS else f
                if not _in(key, t, src, text):
                    continue
                t = t.replace(key, " " * len(key) if src not in WORD_LANGS else "  ")
            used.add(c["id"])
            if (f not in weak) if lv == 1 else (f in pair):
                n += 1
                if n >= max_hits:
                    break
        return n

    def _in(key, t, src, text):
        """说法 key 在不在 t 里。中文没有空格（D-009W，用户 12-25“词表不能影响这个要求”）：只是常见长词里的一截、或两个词中间凑出来的
        （诵【经期】间、结【伴游】泳、我的手【指交】叉）不算，泰老日韩同理（long_words）；text = 原句（t 是抹掉屏蔽词、已命中说法后的，位置不变）。App 里 TermGlossary.inText"""
        i = t.find(key)
        if src in WORD_LANGS or src in AFFIX_LANGS:
            return i >= 0
        low = text.lower()
        low = low if len(low) == len(t) else t
        while i >= 0:
            if not (zh_words.accident(low, i, i + len(key)) if src == "zh" else long_words.inside(low, i, i + len(key), src)):
                return True
            i = t.find(key, i + 1)
        return False

    def _hit(t, f, src, text=None):
        if src in AFFIX_LANGS:
            return _affix_rx(f).search(t) is not None
        if _bound(f, src):
            return _bound(f, src).search(t) is not None
        return _in(f" {f} " if src in WORD_LANGS else f, t, src, t if text is None else text)

    def context_hits(text, src, max_hits=2):
        """这句话里有几处只在成人语境才算数的说法（@ / ~ / 撞车词 / 话题词，按意思去重，数到 max_hits 为止）。App 里 TermGlossary.contextHits。"""
        t = _prep(text, src)
        used = set()
        for f, c, lv, _ in _INDEX.get(src, []):
            if not lv or c["id"] in used:
                continue
            if src in AFFIX_LANGS:
                rx = _affix_rx(f)
                if not rx.search(t):
                    continue
                t = rx.sub(" ", t)
            elif _bound(f, src):
                m = _bound(f, src).search(t)
                if not m:
                    continue
                t = t[:m.start()] + " " * len(f) + t[m.end():]
            else:
                key = f" {f} " if src in WORD_LANGS else f
                if not _in(key, t, src, text):
                    continue
                t = t.replace(key, " " * len(key) if src not in WORD_LANGS else "  ")
            used.add(c["id"])
            if len(used) >= max_hits:
                break
        return len(used)

    def glossary(text, src, tgt, limit=None, adult=False, warm=False):
        """adult=True 表示处在成人语境（这句或最近几句有明确成人说法），这时有歧义的说法也触发，最多 8 条（平时 6 条）"""
        if limit is None:
            limit = 8 if adult else 6
        t = _prep(text, src)
        found, used, ev = [], set(), None
        for f, c, lv, disp in _INDEX.get(src, []):
            if lv == 1 and not adult:
                continue
            if lv == 1 and f in _GATE.get(src, ()):
                # 亲密模式里的日常常用撞车词：本句没有别的成人/话题说法、前面几句也没有明确成人说法（warm，App 里 AdultContext.warm）
                # 就不给（“一起去吃饭”不该提示成高潮）
                if ev is None:
                    ev = warm or is_adult(text, src) or context_hits(text, src, 3) >= 2
                if not ev:
                    continue
            if c["id"] in used or tgt not in c["target"]:
                continue
            if (disp, c["target"][tgt]) in _PAIR_DROP.get(f"{src}-{tgt}", ()):
                continue
            key = f" {f} " if src in WORD_LANGS else f
            if src in WORD_LANGS and _dual_skip(t, f, c, src):
                continue
            if src in AFFIX_LANGS:
                rx = _affix_rx(f)
                if not rx.search(t):
                    continue
                found.append((disp, c["target"][tgt]))
                used.add(c["id"])
                t = rx.sub(" ", t)
                if len(found) >= limit:
                    break
                continue
            if _bound(f, src):
                # 中日泰韩里的拉丁字母说法（NTR、BJ、AV）要整词匹配，免得命中 Sintra 这种词的一部分；日语片假名短说法同理（マイク≠イク）
                m = _bound(f, src).search(t)
                if not m:
                    continue
                found.append((disp, c["target"][tgt]))
                used.add(c["id"])
                t = t[:m.start()] + " " * len(f) + t[m.end():]
                if len(found) >= limit:
                    break
                continue
            if _in(key, t, src, text):
                found.append((disp, c["target"][tgt]))
                used.add(c["id"])
                t = t.replace(key, " " * len(key) if src not in WORD_LANGS else "  ")
                if len(found) >= limit:
                    break
        return found
