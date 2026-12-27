"""英语专名读音模糊纠错、全场人名统一、不认识的词原样保留（D-004W，与 App mt/EnSound.kt 逐条一致）。

起因：用户 12-23 真机外放英语团播视频，Tuanbo 先后被认成 Tuan Bowl / twinn bowl / Twan Bull / twine bowl，
补一个写法下次又换一个；Douyin 听成 Jovian / pornogium（译成“色情作品”）；同一个人名前后 5 种写法。
做法（自写，不靠现成库）：
  1. 读音编码 phon()：按英语拼写规则粗转成音（ph→f、c 在 e/i/y 前→s、元音连写只留第一个、全大写缩写按字母名读…），
     加权编辑距离 dist()：元音互换 0.3、同类辅音（p/b、t/d、m/n、l/r…）0.4、塞音之间 0.6，按较长一方归一。
  2. 识别结果里每 1–3 个词的窗口和词条的读音比；只在“窗口里有罕见词/不认识的词/缩写”且“同句或前文有场景词”时换。
     常用词组成的窗口一律不换（he signs a contract 和 he sets to a contract 读音分不开，宁可不改）。
  3. 人名：一段对话里第一次出现的写法登记下来，之后读音很近的大写词都统一成第一次的写法（Leo / Liu → Leo）。
  4. 不认识的词（不在词频表、不是新词、小写、5 个字母以上）翻译前换成占位符，翻完换回原词，不让小模型瞎猜。
"""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FREQ_PATH = ROOT / "app/src/main/assets/lexicon/en_freq.tsv"

VOW = set("AEIOU")
_CLS = [set("pb"), set("td"), set("kg"), set("fv"), set("szSZ"), set("CJ"), set("mnN"), set("lr"), set("T")]
_PLOS = set("pbtdkg")
_LET = {'a': 'ei', 'b': 'bi', 'c': 'si', 'd': 'di', 'e': 'i', 'f': 'ef', 'g': 'ji', 'h': 'eich', 'i': 'ai', 'j': 'jei', 'k': 'kei',
        'l': 'el', 'm': 'em', 'n': 'en', 'o': 'ou', 'p': 'pi', 'q': 'kyu', 'r': 'ar', 's': 'es', 't': 'ti', 'u': 'yu', 'v': 'vi',
        'w': 'dabelyu', 'x': 'eks', 'y': 'wai', 'z': 'zi'}
_RULES = [("tion", "Sn"), ("sion", "Zn"), ("ough", "o"), ("augh", "a"), ("eigh", "ei"), ("igh", "ai"), ("ph", "f"), ("gh", ""),
          ("ck", "k"), ("sch", "sk"), ("tch", "C"), ("ch", "C"), ("sh", "S"), ("th", "T"), ("wh", "w"), ("qu", "kw"), ("x", "ks"), ("dg", "J")]
_VMAP = {'a': 'A', 'e': 'E', 'i': 'I', 'o': 'O', 'u': 'U', 'Y': 'y'}
TOKEN = re.compile(r"[A-Za-z]+(?:['’][A-Za-z]+)?")
STOP = set("a an the and or but to of in on at for with by from as is are was were be been am i you he she it we they me him her us them "
           "my your his its our their this that these those so if not no does did have has had will would can could just like oh yeah uh um".split())
COMMON = 3.5      # 词频 zipf ≥ 3.5 算常用词
REAL = 2.0        # 单个词 zipf ≥ 2.0 是正经词（bonobo 2.4）：只有几乎一样才换
EDGE = 5.5        # 几个词的窗口两头是极常用词（want、now）不算：别把旁边的词吞进来
MIN_LEN = 0.75    # 窗口读音至少是目标读音长度的 3/4（dunno、Doun 这类短词太容易“像”）
TITLES = set("mr mrs ms miss dr doctor professor prof president sir madam uncle aunt auntie teacher coach captain officer".split())
NAME_COMMON = 4.5  # 人名统一：zipf ≥ 4.5 的常用词（German、Town、Time）不参与


def is_acronym(w):
    return w.isupper() and 2 <= len(w) <= 5


def phon_word(w):
    raw = re.sub(r"[^A-Za-z]", "", w)
    if not raw:
        return ""
    if is_acronym(raw) or (len(raw) <= 4 and not re.search(r"[aeiouyAEIOUY]", raw)):
        raw = "".join(_LET[c] for c in raw.lower())
    s = raw.lower()
    if len(s) > 3 and s.endswith("e") and s[-2] not in "aeiouy":
        s = s[:-1]
    for a, b in _RULES:
        s = s.replace(a, b)
    s = re.sub(r"c(?=[eiy])", "s", s).replace("c", "k")
    s = re.sub(r"g(?=[eiy])", "J", s).replace("j", "J")
    s = re.sub(r"^y(?=[aeiou])", "Y", s)
    s = re.sub(r"(?<=[aeiou])y(?=[aeiou])", "Y", s)
    s = s.replace("y", "i")
    out = []
    for ch in s:
        c = _VMAP.get(ch, ch)
        if out and (out[-1] == c or (c in VOW and out[-1] in VOW)):
            continue
        out.append(c)
    return "".join(out)


def phon(text):
    return "".join(phon_word(w) for w in text.split())


def _sub(a, b):
    if a == b:
        return 0.0
    if a in VOW and b in VOW:
        return 0.3
    if a in VOW or b in VOW:
        return 1.0
    for c in _CLS:
        if a in c and b in c:
            return 0.4
    if a in _PLOS and b in _PLOS:
        return 0.6
    if {a, b} <= set("wy") or {a, b} <= set("hy"):
        return 0.5
    return 1.0


def _ind(c):
    return 0.3 if c in VOW else (0.4 if c in "hwyr" else 0.9)


def dist(a, b):
    prev = [0.0]
    for ch in b:
        prev.append(prev[-1] + _ind(ch))
    for ca in a:
        cur = [prev[0] + _ind(ca)]
        for j, cb in enumerate(b):
            cur.append(min(prev[j + 1] + _ind(ca), cur[j] + _ind(cb), prev[j] + _sub(ca, cb)))
        prev = cur
    return prev[-1]


def score(a, b):
    return dist(a, b) / max(len(a), len(b), 1)


_ZIPF = None


def zipf(w):
    global _ZIPF
    if _ZIPF is None:
        _ZIPF = {}
        for l in FREQ_PATH.read_text(encoding="utf-8").splitlines():
            if l and not l.startswith("#"):
                k, v = l.split("\t")
                _ZIPF[k] = int(v) / 10
    return _ZIPF.get(w.lower().replace("’", "'"), 0.0)


def known(w):
    """词频表里有，或者去掉常见词尾后有"""
    w = w.lower().replace("’", "'")
    if zipf(w) > 0:
        return True
    for suf, rep in (("'s", ""), ("s", ""), ("es", ""), ("ed", ""), ("ed", "e"), ("ing", ""), ("ing", "e"), ("ly", ""), ("er", ""),
                     ("est", ""), ("ies", "y"), ("ied", "y"), ("ness", ""), ("able", ""), ("able", "e")):
        if w.endswith(suf) and len(w) - len(suf) >= 3 and zipf(w[:-len(suf)] + rep) > 0:
            return True
    return False


class Target:
    """一个读音纠错目标：sound 是读法（几种拼法），scene 是场景词正则，acr=只认缩写样子的窗口（MCN）"""

    def __init__(self, form, sounds, scene, acr=False, rare=0.22, oov=0.26, own=()):
        self.form, self.scene, self.acr, self.rare, self.oov = form, scene, acr, rare, oov
        self.ph = [phon(s) for s in sounds]
        self.own = frozenset(x.lower() for x in own)   # 这个词条自己的写法/错写：窗口里含有就不按读音改（twan bo now 不吞掉 now）


def sound_find(text, targets, prev="", skip=frozenset(), maxw=3):
    """[(分数, 起, 止, 换成的写法)]，互不重叠，按分数挑。
    skip：整段就是某个词条的写法/错写的窗口不改（本来就认得）；碰到这个词条自己写法的窗口也不改（twan bo now 不会改成 tuanbo bo now）"""
    # 整句全大写（字幕/识别偶尔这样）：按小写算，不把 MEAN、DANA 当缩写按字母读
    src = text.lower() if not re.search(r"[a-z]", text) else text
    toks = [(m.start(), m.end(), m.group()) for m in TOKEN.finditer(src)]
    best = []
    live = [t for t in targets if t.scene.search(prev + " " + text)]
    if not live:
        return []
    low = [t[2].lower() for t in toks]
    # 每个词的读音、词频、是否缩写只算一次（窗口读音 = 各词读音连起来，和 phon(整段) 一样）
    tph = [phon_word(t[2]) for t in toks]
    tz = [zipf(t[2]) for t in toks]
    tacr = [is_acronym(t[2]) for t in toks]
    prot = {}   # 每个目标：已经是它自己写法的那几个词，碰到的窗口不改
    for t in live:
        ps = set()
        for x in range(len(low)):
            for y in range(x + 1, min(x + 5, len(low)) + 1):
                if " ".join(low[x:y]) in t.own:
                    ps.update(range(x, y))
        prot[id(t)] = ps
    for i in range(len(toks)):
        for j in range(i, min(i + maxw, len(toks))):
            ws = [t[2] for t in toks[i:j + 1]]
            if ws[0].lower() in STOP or ws[-1].lower() in STOP or " ".join(ws).lower() in skip:
                continue
            p = "".join(tph[i:j + 1])
            if len(p) < 3:
                continue
            z = tz[i:j + 1]
            if len(ws) > 1 and max(z[0], z[-1]) >= EDGE:
                continue
            acr = any(tacr[i:j + 1])
            a, b = toks[i][0], toks[j][1]
            for t in live:
                if t.acr and not acr or any(k in prot[id(t)] for k in range(i, j + 1)):
                    continue
                if acr and not t.acr:   # 缩写（DNA）只给缩写类目标（MCN）
                    continue
                if not (MIN_LEN * len(t.ph[0]) <= len(p) <= 1.8 * max(len(x) for x in t.ph)):
                    continue
                if len(ws) == 1 and z[0] >= REAL and not acr:
                    lim = 0.12
                elif min(z) == 0:
                    lim = t.oov
                elif min(z) < COMMON or acr:
                    lim = t.rare
                else:
                    lim = 0.1
                s = min(score(p, x) for x in t.ph)
                if s > lim or not t.scene.search(prev + " " + text[:a] + " " + text[b:]):
                    continue
                best.append((s, a, b, t.form))
    best.sort()
    taken = []
    for x in best:
        if all(x[2] <= y[1] or x[1] >= y[2] for y in taken):
            taken.append(x)
    return sorted(taken, key=lambda x: x[1])


def sound_fix(text, targets, prev="", skip=frozenset()):
    out, last = [], 0
    for _, a, b, f in sound_find(text, targets, prev, skip):
        out.append(text[last:a])
        out.append(f)
        last = b
    out.append(text[last:])
    return "".join(out)


_SENT_START = re.compile(r"(?:^|[.!?]\s+|[\"“]\s*)$")


class NameBook:
    """一段对话里的人名：第一次出现的写法为准，之后读音很近的统一成它。
    连着的几个大写词算一个名字（Leo Kwame Yang）：和登记过的名字有一个词完全一样、其余词读音近（≤0.35）→ 整个换成登记的写法
    （Liu Kwame Yang → Leo Kwame Yang）；单个词只在几乎一样（≤0.12、读音 4 个以上）时才统一，免得把两个人并成一个。"""

    def __init__(self):
        self.names = []   # [[(写法, 读音), ...]]

    def _is_name(self, text, m):
        w = re.sub(r"['’]s$", "", m.group())
        if not w[:1].isupper() or w.isupper() or len(w) < 2 or w.lower() in STOP:
            return None
        if _SENT_START.search(text[:m.start()]):
            return None
        return w

    def _runs(self, text):
        runs, cur = [], []
        for m in TOKEN.finditer(text):
            w = self._is_name(text, m)
            if w is not None and (not cur or text[cur[-1][1]:m.start()].strip() == ""):
                cur.append((m.start(), m.start() + len(w), w))
                if w != m.group():   # 带 's 的名字到这里为止
                    runs.append(cur)
                    cur = []
                continue
            if cur:
                runs.append(cur)
            cur = [(m.start(), m.start() + len(w), w)] if w is not None else []
        if cur:
            runs.append(cur)
        return runs

    def _match(self, ws):
        ph = [phon_word(w) for w in ws]
        for reg in self.names:
            rw = [x[0] for x in reg]
            if rw == ws:
                return None
            if len(reg) == len(ws) and len(ws) >= 2:
                same = sum(a == b and a.lower() not in TITLES for a, b in zip(rw, ws))
                if same >= 1 and all(a == b or (pa[:1] == pb[:1] and score(pa, pb) <= 0.35 and zipf(a) < NAME_COMMON and zipf(b) < NAME_COMMON)
                                     for (a, pa), b, pb in zip(reg, ws, ph)):
                    return rw
            if len(ws) == 1 and len(reg) >= 1:
                for a, pa in reg:
                    if a != ws[0] and len(pa) >= 4 and len(ph[0]) >= 4 and pa[0] == ph[0][0] and score(pa, ph[0]) <= 0.12 \
                            and zipf(a) < NAME_COMMON and zipf(ws[0]) < NAME_COMMON:
                        return [a]
        return None

    def unify(self, text):
        out, last = [], 0
        for run in self._runs(text):
            ws = [w for _, _, w in run]
            to = self._match(ws)
            if to is None:
                if not any([x[0] for x in reg] == ws for reg in self.names):
                    self.names.append([(w, phon_word(w)) for w in ws])
                continue
            out.append(text[last:run[0][0]])
            out.append(" ".join(to))
            last = run[-1][1]
        out.append(text[last:])
        return "".join(out)


OOV_TOKEN = re.compile(r"(?<![\w'’-])[a-z][a-z]{4,}(?![\w'’-])")
PLACEHOLDERS = ["XQZ", "XQV", "XQJ"]


_KEEP = None


def keep_words():
    """成人词表英语说法里的词（cumslut、cocktease 这类词频表没有，但不能当成不认识的词挡掉）"""
    global _KEEP
    if _KEEP is None:
        d = json.loads((ROOT / "app/src/main/assets/lexicon/adult_lexicon.json").read_text(encoding="utf-8"))
        forms = [f for c in d["concepts"] for f in c.get("forms", {}).get("en", [])]
        for k in ("term_only", "ctx_only", "weak"):
            forms += d.get(k, {}).get("en", [])
        _KEEP = {w for f in forms for w in re.findall(r"[a-z]+", f.lower())}
    return _KEEP


def oov_mask(text, keep=frozenset()):
    """不认识的小写词换成占位符（最多 3 个），返回 (换过的句子, [(占位符, 原词)])；
    keep：另外要放过的词（新词表写法），成人词表的词总是放过"""
    pairs = []
    kw = keep_words()
    def rep(m):
        w = m.group()
        if len(pairs) >= len(PLACEHOLDERS) or w in keep or w in kw or known(w):
            return w
        ph = PLACEHOLDERS[len(pairs)]
        pairs.append((ph, w))
        return ph
    return OOV_TOKEN.sub(rep, text), pairs


def oov_restore(out, pairs):
    for ph, w in pairs:
        out = out.replace(ph, w)
    return out
