"""新词表（R70，D-001W）：日常常说的新词、热词、流行说法、平台品牌名（团播、yyds、rizz、chốt đơn、推し活、갓생……）。

App 的 mt/NewWords.kt 的对照实现，读同一个 app/src/main/assets/lexicon/new_words.json（由 tests/bench/new_words/build.py 从
tests/bench/new_words/src/<语言>.json 生成）。三件事：
1. lookup：原文里出现的新词 → (原文说法, 目标语言译法)，按混元术语干预格式加进提示词（和场景术语一起，排在成人词表、场景术语后面）；
2. plain：不认术语表的翻译模型（VoxNexus 快模型、老挝语 MiLMMT）先把原文里的新词换成同语言的普通说法（团播→多人一起直播）再翻；
3. fix_asr：识别结果里听错的新词改回来——中文按读音（团拨/团波 → 团播，复用 zh_correct 的同音纠错做法），各语言另有少量写好的错写。

匹配规则（Kotlin 必须一致，NewWordsTest 逐句比对 app/src/test/resources/new_words_expected.json）：
- 不分大小写；长说法先占位，同一处文字只算一个词，每个词条一句里最多算一次；
- 英语、越南语按整词（前后不能紧挨字母/数字）；韩语只要求前面不紧挨字母（后面常跟助词）；中日泰老不看边界，
  但说法是拉丁字母（yyds、PK、emo）时前后不能紧挨拉丁字母/数字；泰语、老挝语的字之间允许有空格（识别结果有时带空格）；
- 成人向词条（adult: true，用户 12-22“热词搞个成人内容，场合，话题，只有打开亲密模式才用”）只在 intimate=True
  （App：亲密模式开着、且不是拍照/文件翻译，AdultContext.forced）时查、改写、纠错；关着时当它不存在；
- 词条有 context（正则）时，这句里还要能找到它才算（PK、上头、ライン 这类本来就有普通意思的词）；
  有 exclude（正则）时，这句里找到它就不算（中老铁路≠老铁、マチルダ≠チル）。
"""
import json
import re
import sys
from pathlib import Path

import long_words
import zh_words

ROOT = Path(__file__).resolve().parents[2]
ASSET = ROOT / "app/src/main/assets/lexicon/new_words.json"
LIMIT = 4   # 一句最多带几条新词译法（提示词别太长；术语表 6/8 条之外另算）
ENABLED = True   # 评测对照用：False = 不加新词术语（App 没有这个开关）
FORCE_INTIMATE = False   # 评测对照用：True = 当作亲密模式开着（App 里对应 AdultContext.forced）
SPACED = {"en", "vi", "ms", "hi", "ar", "ru"}
LEFT_ONLY = {"ko"}
GAPPY = {"th", "lo"}
_PH = re.compile(r"(?<![A-Za-z0-9])Z[0-9]")
_LATIN = re.compile(r"^[A-Za-z0-9 .&'+-]+$")


def _form_re(form, lang):
    f = form.lower()
    if lang in GAPPY and not _LATIN.match(f):
        body = r"\s*".join(re.escape(c) for c in f if not c.isspace())
    else:
        body = re.escape(f)
    if lang in SPACED:
        return re.compile(r"(?<![^\W_])" + body + r"(?![^\W_])")
    if lang in LEFT_ONLY:
        return re.compile(r"(?<![^\W\d_])" + body)
    if _LATIN.match(f):
        return re.compile(r"(?<![A-Za-z0-9])" + body + r"(?![A-Za-z0-9])")
    return re.compile(body)


def dedupe(entries):
    """去重（用户 12-23“别忘了每次更新去重”）：同一语言同一写法只留第一条（大小写、泰/老挝空白不算差别），
    同一编号只留第一条，写法全被占了的条目整条不要。与 NewWords.dedupe 一致。"""
    ids, seen, out = set(), set(), []
    for e in entries:
        if e["id"] in ids:
            continue
        ids.add(e["id"])
        forms = []
        for f in e["forms"]:
            k = f.lower()
            if e["src"] in GAPPY:
                k = re.sub(r"\s+", "", k)
            if (e["src"], k) not in seen:
                seen.add((e["src"], k))
                forms.append(f)
        if forms:
            out.append(e if len(forms) == len(e["forms"]) else {**e, "forms": forms})
    return out


class NewWords:
    def __init__(self, cfg):
        self.version = cfg["version"]
        self.entries = dedupe(cfg["entries"])
        self.by_lang = {}
        for e in self.entries:
            ctx = re.compile(e["context"], re.I) if e.get("context") else None
            exc = re.compile(e["exclude"], re.I) if e.get("exclude") else None
            for f in e["forms"]:
                key = re.sub(r"\s+", "", f) if e["src"] in GAPPY else f   # 先用普通子串筛（与 NewWords.Form.key 一致，只为快）
                self.by_lang.setdefault(e["src"], []).append((len(f), key, e, _form_re(f, e["src"]), ctx, exc))
        for v in self.by_lang.values():
            v.sort(key=lambda x: -x[0])   # 长说法先占位（稳定排序：同长度按词表顺序）
        # D-004W：英语专名读音模糊纠错（词条带 sound 读法 + scene 场景词；en_sound.py，与 EnSound.kt 一致）
        import en_sound
        self.sound = {}
        self.sound_skip = set()
        for e in self.entries:
            if e.get("sound") and e["src"] == "en":
                lim = e.get("sound_max", [0.22, 0.26])   # [窗口有罕见词时, 有不认识的词时] 的读音距离上限
                self.sound.setdefault(e["src"], []).append((e, en_sound.Target(e["forms"][0], e["sound"], re.compile(e["scene"], re.I),
                                                                              bool(e.get("acr")), lim[0], lim[1], e["forms"] + e.get("asr", []))))
            if e["src"] == "en":   # 本来就是词条写法/错写的不再按读音改（整段比）
                self.sound_skip.update(f.lower() for f in e["forms"] + e.get("asr", []))

    def hits(self, text, lang, intimate=False):
        """[(起, 止, 词条)]，按出现位置排序；intimate=False 时成人向词条不算"""
        low = text.lower()
        taken, used = [], set()
        squeezed = re.sub(r"\s+", "", low) if lang in GAPPY else low
        for _, key, e, rx, ctx, exc in self.by_lang.get(lang, ()):
            if e["id"] in used or e.get("adult") and not intimate:
                continue
            if key not in squeezed:
                continue
            if ctx is not None and not ctx.search(text) or exc is not None and exc.search(text):
                continue
            for m in rx.finditer(low):
                if any(m.start() < b and a < m.end() for a, b, _ in taken):
                    continue
                # D-009W：只是常见长词里的一截、两个词中间凑出来的不算
                if zh_words.accident(low, m.start(), m.end()) if lang == "zh" else long_words.inside(low, m.start(), m.end(), lang):
                    continue
                taken.append((m.start(), m.end(), e))
                used.add(e["id"])
                break
        return sorted(taken, key=lambda x: x[0])

    def lookup(self, text, src, tgt, intimate=False):
        out = []
        for a, b, e in self.hits(text, src, intimate):
            t = e["tr"].get(tgt)
            if t:
                out.append((text[a:b].lower(), t))
        return out[:LIMIT]

    def plain(self, text, src, intimate=False):
        """把新词换成同语言的普通说法（给不认术语表的模型用）"""
        out, last = [], 0
        for a, b, e in self.hits(text, src, intimate):
            out.append(text[last:a])
            out.append(e.get("plain") or text[a:b])
            last = b
        out.append(text[last:])
        return "".join(out)

    def mix(self, text, src, tgt, intimate=False):
        """把新词直接换成目标语言的译法（代码混写，给不认术语表的快模型用：模型多半原样抄过去）"""
        out, last = [], 0
        for a, b, e in self.hits(text, src, intimate):
            out.append(text[last:a])
            out.append(e["tr"].get(tgt) or text[a:b])
            last = b
        out.append(text[last:])
        return "".join(out)

    def mix_ph(self, text, src, tgt, intimate=False, force=False, rest=None):
        """D-008W：词条 ph 里写了这个目标语言的（名词类，实测占位符更好）换成占位符 Z1、Z2…，译完用 proper_names_asia.fix_output 换回译法
        （快模型会把换进去的中文再改写一遍：团播→群组直播、打赏榜→奖励榜，占位符它原样抄）；其余新词照 mix 直接换译法。
        返回 (换后的文字, [(占位符, 译法)])。原文本来就有 Z+数字的不用占位符。force=True 全用占位符（评测用）。
        D-010W：词条 pl 里写了这个目标语言的，不用占位符时换成同语言的普通说法（plain）（与 NewWords.mixPh 一致）。
        rest：评测对照用，"plain" = 不用占位符的全换普通说法，"mix" = 全混写（D-010W 之前的做法），None = 照词条 pl（App）。"""
        hs = self.hits(text, src, intimate)
        if not hs:
            return text, []
        if _PH.search(text):
            return self._mix_pl(text, src, tgt, intimate, rest), []
        out, last, ins, prev_ph = [], 0, [], False
        for a, b, e in hs:
            if a < last:   # 被前一个词条带上的中心名词（见下）
                continue
            t = e["tr"].get(tgt)
            out.append(text[last:a])
            # N1（12-27）：紧挨着上一个占位符的（“these Z1 Z2 go live”）不再用占位符、直接写译法：两个占位符连着小模型没有中心词，
            # 会自己补一个（团播直播间→“8000 台 Z1 设备”）；写成“Z1 直播间”就对了。force（评测全用占位符）不管
            adj = prev_ph and not text[last:a].strip()
            prev_ph = bool(t and (force or tgt in e.get("ph", ())) and (force or not adj))
            if prev_ph:
                ins.append((f"Z{len(ins) + 1}", t))
                if a > 0 and text[a - 1].isascii() and text[a - 1].isalnum():   # 别和前后的拉丁字母、数字连成一个词
                    out.append(" ")
                out.append(ins[-1][0])
                # 12-27 真机：“修饰词+中心名词”的词条后面还跟着名词（group live stream rooms）时，占位符只盖修饰词、留下中心词，
                # 不然小模型把不认识的 Z1 rooms 猜成“客房/设备”（与 NewWords.mixPh 一致）
                mm = e.get("ph_mod") and e.get("ph_next") and re.match(e["ph_next"], text[b:], re.I) and re.match(e["ph_mod"], text[a:b], re.I)
                if mm:   # 后面的中心名词原样带上，不再当新词换（rooms 本身是“直播间”词条）
                    nx = re.match(e["ph_next"], text[b:], re.I)
                    out.append(" " + text[a + mm.end():b].strip(" -").replace("-", " ") + nx.group(0))
                    b += nx.end()
                if b < len(text) and text[b].isascii() and text[b].isalnum():
                    out.append(" ")
            else:
                out.append(self._pl_or(e, tgt, rest, t or text[a:b]))
            last = b
        out.append(text[last:])
        return "".join(out), ins

    @staticmethod
    def _pl_or(e, tgt, rest, other):
        use = rest == "plain" or (rest is None and tgt in e.get("pl", ()))
        return e["plain"] if use and e.get("plain") else other

    def _mix_pl(self, text, src, tgt, intimate, rest):
        out, last = [], 0
        for a, b, e in self.hits(text, src, intimate):
            out.append(text[last:a])
            out.append(self._pl_or(e, tgt, rest, e["tr"].get(tgt) or text[a:b]))
            last = b
        out.append(text[last:])
        return "".join(out)

    def zh_forms(self, intimate=False):
        """中文新词（给同音纠错当目标词）：纯汉字 2–4 字；nofix 的、带 context 的（本来就有普通意思）不当目标（驿站、盒马、医美 这类和普通说法同音同调的）"""
        return [f for e in self.entries if e["src"] == "zh" and not e.get("nofix") and not e.get("context")
                and (intimate or not e.get("adult")) for f in e["forms"] if 2 <= len(f) <= 4 and re.fullmatch(r"[一-鿿]+", f)]

    def _asr_rules(self, lang):
        """这个语言带错写的词条：(词条, [(错写, 筛选用子串, 正则)], context, exclude, scene)，算一次存起来"""
        cache = self.__dict__.setdefault("_asr_cache", {})
        if lang not in cache:
            out = []
            for e in self.entries:
                if e["src"] != lang or not e.get("asr"):
                    continue
                rules = [(v, re.sub(r"\s+", "", v.lower()) if lang in GAPPY else v.lower(), _form_re(v, lang)) for v in e["asr"]]
                out.append((e, rules, re.compile(e["context"], re.I) if e.get("context") else None,
                            re.compile(e["exclude"], re.I) if e.get("exclude") else None,
                            re.compile(e["scene"], re.I) if e.get("scene") and e.get("asr_scene") else None))
            cache[lang] = out
        return cache[lang]

    def fix_asr(self, text, lang, zh_fix=None, intimate=False, prev=""):
        """识别结果里听错的新词改回来：先换写好的错写（asr），中文再按读音纠（zh_fix = zh_correct.correct_with 的偏函数）；
        英语再按读音模糊匹配（D-004W，sound + scene，prev = 前文，场景词可以在前文里）；
        asr_scene 的词条（错写本身是正经词，如 jovian→douyin）错写也要场景词"""
        for e, rules, ctx, exc, scn in self._asr_rules(lang):
            if e.get("adult") and not intimate:
                continue
            for v, key, rx in rules:
                low = text.lower()
                if key not in (re.sub(r"\s+", "", low) if lang in GAPPY else low):   # 先用普通子串筛（与 NewWords.fixAsr 一致）
                    continue
                if rx.search(low) and (ctx is None or ctx.search(text)) and (exc is None or not exc.search(text)) \
                        and (scn is None or scn.search(prev + " " + text)):
                    text = _sub_ci(rx, text, e["forms"][0], lang)
        if lang == "zh" and zh_fix is not None:
            text = zh_fix(text)
        if self.sound.get(lang):
            import en_sound
            ts = [t for e, t in self.sound[lang] if intimate or not e.get("adult")]
            text = en_sound.sound_fix(text, ts, prev, self.sound_skip)
        return text


def _sub_ci(rx, text, to, lang):
    """在原文上替换（匹配用小写；小写不改长度的字符才这样做——新词表里的字都满足）"""
    low = text.lower()
    out, last = [], 0
    for m in rx.finditer(low):
        if long_words.inside(low, m.start(), m.end(), lang):
            continue
        out.append(text[last:m.start()])
        out.append(to)
        last = m.end()
    out.append(text[last:])
    return "".join(out)


_SHARED = None


def shared():
    global _SHARED
    if _SHARED is None:
        _SHARED = NewWords(json.loads(ASSET.read_text(encoding="utf-8")))
    return _SHARED


def lookup(text, src, tgt, intimate=False):
    return shared().lookup(text, src, tgt, intimate)


def zh_fixer(intimate=False):
    """中文新词同音纠错（团拨→团播）：用 zh_correct 的做法，目标词换成新词表的中文说法；不按 cold 规则（新词都是普通话题词），但读音要连声调都一样（不带声调时 搞得→高德、脸埋→连麦 这类误改很多）。
    App: SpeechRecognizer.fixZh 里 ChineseHomophoneFixer.withForms(NewWords.zhForms) 的 correct(text, cold=false)。"""
    import zh_correct
    idx, forms = zh_correct.build_index(shared().zh_forms(intimate), zh_correct.syl_tone)
    return lambda t: zh_correct.correct(t, idx=idx, forms=forms, sylf=zh_correct.syl_tone)[0]


def has_hit(text, src, tgt, intimate=False):
    """有要按术语翻的新词：App 高质量档不交给不认术语表的快模型/老挝专用模型，用混元带术语翻（标准档照旧走快模型，用户 12-23 嫌慢）（与 NewWords.hasHit 一致）"""
    return bool(lookup(text, src, tgt, intimate or FORCE_INTIMATE))


def fix_copied(out, text, src, tgt, intimate=False):
    """译文里原样抄了原文新词说法（文字和译文语言不同）就换成词条译法，去掉紧跟的括注音译。与 NewWords.fixCopied 一致。"""
    res = out
    for a, b, e in shared().hits(text, src, intimate or FORCE_INTIMATE):
        t = e["tr"].get(tgt)
        if not t:
            continue
        if t not in res:   # D-008W：快模型把换进去的“主播”又写成“主持人”这类固定的错，改回来
            for w in e.get("mis", {}).get(tgt, ()):
                res = res.replace(w, t)
        surf = text[a:b].strip()
        if not surf or surf.lower() == t.lower():
            continue
        latin = all(ord(c) < 0x250 for c in surf)
        if latin == (tgt in ("en", "vi")):
            continue
        res = _swap_copied(res, surf, t)
        if t in res:
            continue
        # 长词条盖住了短词条（tuanbo room 盖住 tuanbo），译文只抄了短的那截：按短词条换
        for p in _pieces(surf):
            if p.lower() not in res.lower():
                continue
            h = [x for x in shared().hits(p, src, intimate or FORCE_INTIMATE) if x[0] == 0 and x[1] == len(p)]
            pt = h[0][2]["tr"].get(tgt) if h else None
            if pt and p.lower() not in pt.lower():   # 译法本来就带原词（NFT数字藏品）的不算抄错
                res = _swap_copied(res, p, pt)
                break
    return _dedup_apposition(res, [e["tr"].get(tgt) for _, _, e in shared().hits(text, src, intimate or FORCE_INTIMATE)])


_APPO = r"\s*(?:或者|或|、|，|,|即|也就是说|也就是|または|つまり|또는|즉|หรือ|คือ|hoặc|tức là|or)\s*"   # 同类排查：日韩泰越英译文的“或/即”也算


def _dedup_apposition(out, ts):
    """同位语里两个新词译成一样或一个包含另一个（a tuanbo Room, a group live stream → 团播直播间或团播）：留长的那个。
    只在原文里同时命中这两个新词时才看。与 NewWords.dedupApposition 一致。"""
    ts = [t for t in ts if t]
    for i, a in enumerate(ts):
        for j, b in enumerate(ts):
            if i == j or b not in a:
                continue
            out = re.sub(re.escape(a) + _APPO + re.escape(b), a, out)
            if a != b:
                out = re.sub(re.escape(b) + _APPO + re.escape(a), a, out)
    return out


def _swap_copied(out, surf, t):
    return re.sub(re.escape(surf) + r"\s*(?:[（(][^）)]{0,24}[）)])?", lambda m: t, out, flags=re.I)


def _pieces(surf):
    """长说法里连续的几截（不含整条），长的在前；有空格按词切；没有空格的按字切、至少两个字，拉丁字母的整词不切。与 NewWords.pieces 一致。"""
    if " " not in surf and all(ord(c) < 0x250 for c in surf):
        return []
    sep = " " if " " in surf else ""
    ws = surf.split(" ") if sep else list(surf)
    low = 1 if sep else 2
    return [sep.join(ws[i:i + n]) for n in range(len(ws) - 1, low - 1, -1) for i in range(len(ws) - n + 1)]


_EN_KEEP = None


def en_keep():
    """英语新词表写法里的词（小写）：生词保留时不当成不认识的词（与 NewWords.enKeep 一致）"""
    global _EN_KEEP
    if _EN_KEEP is None:
        _EN_KEEP = {w for e in shared().entries if e["src"] == "en" for f in e["forms"] for w in f.lower().split(" ")}
    return _EN_KEEP


# D-009W 交叉评审（云端运行 51739427325，两判官 + 裁定）：只因“生词原样保留”改动的英→中 80 句，整句意思变差 46、变好 1、一样 33
# （unpierceable、teensiest、错拼的 funneral 等被留成英文，中文读者看不懂）。按用户 12-25“最后影响的词就删了”关掉；专名、新词照常走词表。
KEEP_OOV = False


def keep_terms(text, src, tgt, intimate=False):
    """D-004W：英语原文里不认识的词（en_sound.oov_mask 认定的，最多 3 个）补“X 翻译成 X”，让混元原样保留不意译；亲密模式开着不加。与 NewWords.keepTerms 一致"""
    if not KEEP_OOV or src != "en" or tgt == "en" or intimate:
        return []
    import en_sound
    return [(w, w) for _, w in en_sound.oov_mask(text, en_keep())[1]]


def merge(terms, text, src, tgt, intimate=False):
    """术语表（成人词表 + 场景术语）在前，新词补在后面（最多 LIMIT 条，同一说法不重复）。与 NewWords.merge 一致。"""
    out = list(terms)
    if not ENABLED:
        return out
    seen = {a.lower() for a, _ in out}
    n = 0
    for a, b in lookup(text, src, tgt, intimate or FORCE_INTIMATE) + keep_terms(text, src, tgt, intimate or FORCE_INTIMATE):
        if n >= LIMIT:
            break
        if a not in seen:
            out.append((a, b))
            seen.add(a)
            n += 1
    return out


if __name__ == "__main__":
    nw = shared()
    src, tgt = sys.argv[1], sys.argv[2]
    for line in sys.stdin:
        t = line.strip()
        if t:
            print(t, "→", nw.lookup(t, src, tgt), "|", nw.plain(t, src))
