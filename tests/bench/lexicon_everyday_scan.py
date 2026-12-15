"""在日常句子库上统计成人词表的每个说法命中多少句，用来找“日常也会说”的说法（定级依据，结果写进 lexicon/everyday.json）。

句子库用 Tatoeba 按语言导出的句子（日常口语为主，CC-BY；只在本地/CI 临时下载，不进仓库）：
  https://downloads.tatoeba.org/exports/per_language/<cmn|eng|jpn|kor|vie|tha|lao>/<同名>_sentences.tsv.bz2
用法：python3 tests/bench/lexicon_everyday_scan.py 句子库目录 语言[,语言…] [每语列多少条=80] [级别=0]
  级别 0：明确的床上话（单凭它就进入成人语境）——命中的日常句都要逐条看，不该进的降成话题词或撞车词；
  级别 2：话题词（照常给译法）——看有没有按成人意思翻会错的（快餐、butt in、make out），有就降成撞车词。
12-15 结果：日常句被当成成人话的比例 中文 0.33%→0.03%、英语 0.63%→0.07%（剩下的是句子库里真的成人句）。
"""
import bz2
import collections
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import adult_lexicon as L  # noqa: E402

FILES = {"zh": "cmn", "en": "eng", "ja": "jpn", "ko": "kor", "vi": "vie", "th": "tha", "lo": "lao", "hi": "hin", "ms": "zsm"}


def scan(corpus, lang, top, level, width=60):
    path = Path(corpus) / f"{FILES[lang]}_sentences.tsv.bz2"
    sents = [l.rstrip("\n").split("\t", 2)[2] for l in bz2.open(path, "rt", encoding="utf-8") if l.count("\t") >= 2]
    random.seed(1)
    if len(sents) > 300000:
        sents = random.sample(sents, 300000)
    forms = [(f, c["id"]) for f, c, lv, _ in L._INDEX.get(lang, []) if lv == level]
    cid = dict(forms)
    cnt, ex, nhit = collections.Counter(), collections.defaultdict(list), 0
    if lang in L.WORD_LANGS:
        maxn = max((len(f.split()) for f in cid), default=1)
        for s in sents:
            toks, hit = L._prep(s, lang).split(), False
            for i in range(len(toks)):
                for n in range(1, min(maxn, len(toks) - i) + 1):
                    g = " ".join(toks[i:i + n])
                    if g in cid:
                        cnt[g] += 1
                        hit = True
                        if len(ex[g]) < 2:
                            ex[g].append(s)
            nhit += hit
    else:
        by = collections.defaultdict(list)
        for f in cid:
            by[f[0]].append(f)
        for s in sents:
            t, hit = L._prep(s, lang), False
            for i, ch in enumerate(t):
                for f in by.get(ch, ()):
                    if t.startswith(f, i) and (not f.isascii() or L._hit(t, f, lang)):
                        cnt[f] += 1
                        hit = True
                        if len(ex[f]) < 2:
                            ex[f].append(s)
            nhit += hit
    print(f"== {lang}（级别 {level}）：{len(sents)} 句，命中 {nhit} 句 = {100 * nhit / max(len(sents), 1):.2f}%；"
          f"这一级说法 {len(cid)} 个，命中过的 {len(cnt)} 个")
    for f, k in cnt.most_common(top):
        print(f"  {k:5d} {f!r} [{cid[f]}] " + " | ".join(x[:width] for x in ex[f]))


if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    for lang in sys.argv[2].split(","):
        scan(sys.argv[1], lang, int(sys.argv[3]) if len(sys.argv) > 3 else 80, int(sys.argv[4]) if len(sys.argv) > 4 else 0)
