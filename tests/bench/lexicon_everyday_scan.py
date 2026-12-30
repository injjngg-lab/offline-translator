"""在日常句子库上统计成人词表的每个说法命中多少句，用来找“日常也会说”的说法（定级依据，结果写进 lexicon/everyday.json）。

句子库（只在本地/CI 临时下载，不进仓库），放在同一个目录里，两种都认：
  - Tatoeba 按语言导出的句子（日常口语为主，CC-BY）：<cmn|eng|jpn|kor|vie|tha|lao>_sentences.tsv.bz2
    https://downloads.tatoeba.org/exports/per_language/<代码>/<代码>_sentences.tsv.bz2
  - 一行一句的纯文本 <语言>.txt（比如 OpenSubtitles 影视字幕：
    https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/<ko|ja|th|vi|zh_cn|en>.txt.gz，隔行抽到 50 万句以内）。
    字幕里本来就有成人台词，所以它只用来看“撞车”，命中的句子要人看。
用法：python3 tests/bench/lexicon_everyday_scan.py 句子库目录 语言[,语言…] [每语列多少条=80] [级别=0]
  级别 0：明确的床上话（单凭它就进入成人语境）——命中的日常句都要逐条看，不该进的降成话题词或撞车词；
  级别 2：话题词（照常给译法）——看有没有按成人意思翻会错的（快餐、butt in、make out），有就降成撞车词；
  级别 1：只在成人语境算数的说法（@ / ~ / 撞车词）——列出每 10 万句出现几次；≥2 次的该进 everyday.json 的 weak 表（不能当证据）；
  级别 pair：“一句里凑齐两处证据就算成人话”的规则在句子库上触发多少句（不含本来就有明确床上话的），逐条列出来看。
12-15 结果：日常句被当成成人话的比例（Tatoeba）中文 0.33%→0.03%、英语 0.63%→0.07%（剩下的是句子库里真的成人句）；
  两处证据规则在 180 万句字幕上触发 0.002%～0.005%，几乎都是真的成人台词。
"""
import bz2
import collections
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import adult_lexicon as L  # noqa: E402

FILES = {"zh": "cmn", "en": "eng", "ja": "jpn", "ko": "kor", "vi": "vie", "th": "tha", "lo": "lao", "hi": "hin", "ms": "zsm", "ar": "ara", "ru": "rus", "es": "spa", "pt": "por", "fr": "fra", "de": "deu", "id": "ind", "tl": "tgl"}
# 阿拉伯语：词前可带的连写前缀、最后一个词后可带的代词后缀（和 adult_lexicon._AR_PRE / _AR_SUF 一样，下面开头会核对）
AR_PREFIXES = [a + b for a in ("", "\u0648", "\u0641") for b in ("", "\u0628", "\u0644", "\u0627\u0644", "\u0628\u0627\u0644", "\u0644\u0644")]
AR_SUFFIXES = ["", "\u0646\u064a", "\u0647\u0627", "\u0647\u0645", "\u0647\u0646", "\u0646\u0627", "\u0643\u0645", "\u0643\u0646", "\u0643", "\u0647", "\u0648"]


def load(corpus, lang):
    """返回 [(来源名, 句子列表)]；每个来源最多随机取 30 万句"""
    out = []
    tato, txt = Path(corpus) / f"{FILES[lang]}_sentences.tsv.bz2", Path(corpus) / f"{lang}.txt"
    if tato.exists():
        out.append(("Tatoeba", [l.rstrip("\n").split("\t", 2)[2] for l in bz2.open(tato, "rt", encoding="utf-8") if l.count("\t") >= 2]))
    if txt.exists():
        out.append((txt.name, [l.rstrip("\n") for l in open(txt, encoding="utf-8", errors="replace") if l.strip()]))
    random.seed(1)
    return [(name, random.sample(s, 300000) if len(s) > 300000 else s) for name, s in out]


def raw_hits(sents, lang, forms):
    """每句粗匹配到的说法（不去重叠），只返回有命中的 [(句子, [说法…])]"""
    out = []
    if lang in L.AFFIX_LANGS:
        # 阿拉伯语：每段连续的词去掉可能的前缀/后缀后查表（和 _affix_rx 一样：前缀只在第一个词前，后缀只在最后一个词后）
        import re
        assert all(re.fullmatch(L._AR_PRE, p) for p in AR_PREFIXES) and all(re.fullmatch(L._AR_SUF, x) for x in AR_SUFFIXES)
        maxn = max((len(f.split()) for f in forms), default=1)
        for s in sents:
            toks, h = L._prep(s, lang).split(), []
            for i in range(len(toks)):
                for n in range(1, min(maxn, len(toks) - i) + 1):
                    g = " ".join(toks[i:i + n])
                    for p in AR_PREFIXES:
                        if not g.startswith(p):
                            continue
                        for x in AR_SUFFIXES:
                            if g.endswith(x) and len(g) > len(p) + len(x) and g[len(p):len(g) - len(x)] in forms:
                                h.append(g[len(p):len(g) - len(x)])
            if h:
                out.append((s, h))
    elif lang in L.WORD_LANGS:
        maxn = max((len(f.split()) for f in forms), default=1)
        for s in sents:
            toks, h = L._prep(s, lang).split(), []
            for i in range(len(toks)):
                for n in range(1, min(maxn, len(toks) - i) + 1):
                    g = " ".join(toks[i:i + n])
                    if g in forms:
                        h.append(g)
            if h:
                out.append((s, h))
    else:
        by = collections.defaultdict(list)
        for f in forms:
            by[f[0]].append(f)
        for s in sents:
            t, h = L._prep(s, lang), []
            for i, ch in enumerate(t):
                for f in by.get(ch, ()):
                    if t.startswith(f, i) and (not f.isascii() or L._hit(t, f, lang)):
                        h.append(f)
            if h:
                out.append((s, h))
    return out


def scan(name, sents, lang, top, level, width=60):
    cid = {f: c["id"] for f, c, lv, _ in L._INDEX.get(lang, []) if lv == level}
    cnt, ex = collections.Counter(), collections.defaultdict(list)
    hits = raw_hits(sents, lang, cid)
    for s, h in hits:
        for f in set(h):
            cnt[f] += 1
            if len(ex[f]) < 2:
                ex[f].append(s)
    print(f"== {lang}（级别 {level}，{name}）：{len(sents)} 句，命中 {len(hits)} 句 = {100 * len(hits) / max(len(sents), 1):.2f}%；"
          f"这一级说法 {len(cid)} 个，命中过的 {len(cnt)} 个")
    weak = L._WEAK.get(lang, ())
    for f, k in cnt.most_common(top):
        rate = f"（每 10 万句 {1e5 * k / len(sents):.1f}{'，已在 weak 表' if f in weak else ''}）" if level == 1 else ""
        print(f"  {k:5d} {f!r} [{cid[f]}]{rate} " + " | ".join(x[:width] for x in ex[f]))


def scan_pair(name, sents, lang, top, width=90):
    forms = {f: lv for f, c, lv, _ in L._INDEX.get(lang, [])}
    fired, own = [], 0
    for s, h in raw_hits(sents, lang, forms):
        if any(forms[f] == 0 for f in h):
            own += 1
        elif len(set(h)) >= 2 and L.evidence(s, lang) >= 2:
            fired.append(s)
    print(f"== {lang}（两处证据，{name}）：{len(sents)} 句，规则触发 {len(fired)} 句 = {100 * len(fired) / max(len(sents), 1):.4f}%"
          f"（另有 {own} 句 = {100 * own / max(len(sents), 1):.3f}% 本来就有明确床上话）")
    random.seed(5)
    random.shuffle(fired)
    for s in fired[:top]:
        print("   " + s[:width])


if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    top, level = int(sys.argv[3]) if len(sys.argv) > 3 else 80, sys.argv[4] if len(sys.argv) > 4 else "0"
    for lang in sys.argv[2].split(","):
        srcs = load(sys.argv[1], lang)
        if not srcs:
            print(f"== {lang}：{sys.argv[1]} 里没有这种语言的句子库")
        for name, sents in srcs:
            if level == "pair":
                scan_pair(name, sents, lang, top)
            else:
                scan(name, sents, lang, top, int(level))
