"""生成 src/stop-<语言>.txt：维基词典（kaikki.org 的 wiktextract 导出）里是普通词（词性不是专名）、又和专名候选写法同形的词。
只存交集，词表本身不进仓库。用法：python3 gen_stop.py <kaikki 普通词 json 目录（common-<语言>.json）>"""
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
LS = ["zh", "vi", "th", "lo", "ja", "ko"]


def variants_all():
    src = open(HERE / "build.py", encoding="utf-8").read()
    ns = {"__file__": str(HERE / "build.py")}
    exec(src.split("def main():")[0], ns)
    cand = {l: set() for l in LS}
    for line in (HERE / "src/wikidata.tsv").read_text(encoding="utf-8").splitlines():
        if line.startswith("#"):
            continue
        f = line.split("\t")
        for l, name in zip(LS[:1] + ["vi", "th", "lo", "ja", "ko"], f[3:9]):
            if name:
                for v in ns["variants"](l, name, f[1]):
                    cand[l].add(re.sub(r"\s+", "", v.lower()) if l in ("th", "lo") else v.lower())
    return cand


PRE = ("ชาว", "ภาษา", "คน", "ประเทศ", "จังหวัด", "เมือง", "กรุง", "ຊາວ", "ພາສາ", "ຄົນ", "ປະເທດ", "ແຂວງ", "ເມືອງ", "ນະຄອນ")


def thai_dict():
    """泰语普通词：PyThaiNLP 词典 + 泰国国家语料库 TNC 词频（Apache-2.0）；值 = 词频（词典里没频次的给 1）"""
    from pythainlp.corpus import thai_words, tnc
    d = {w: 1 for w in thai_words()}
    for w, f in tnc.word_freqs():
        d[w] = max(d.get(w, 0), f)
    return d


def inside_common(cand, words):
    """泰/老挝不按词分写：候选写法若是常用长词的一部分（เวล 在 เวลา 里、ปราก 在 ปรากฏ 里）就挡。
    写法 ≤4 个字母：只要在任何词里出现就挡；更长的：只在词频 ≥50、且不是“XX人/XX语/XX国”这类派生词里出现才挡"""
    sub = {}
    for w, f in words.items():
        if w.startswith(PRE):
            continue
        n = len(w)
        for i in range(n):
            for j in range(i + 3, min(n, i + 12) + 1):
                if j - i == n:
                    continue
                k = w[i:j]
                if k in cand:
                    sub[k] = max(sub.get(k, 0), f)
    return {k for k, f in sub.items() if len(k) <= 4 or f >= 50}


def main():
    d = Path(sys.argv[1])
    cand = variants_all()
    thd = thai_dict()
    sys.path.insert(0, str(HERE.parent))
    from th2lo import th2lo
    lod = {th2lo(w): f for w, f in thd.items()}
    ex = HERE.parents[2] / "tests/bench/new_words/src"
    for p in ex.glob("*lo.json"):
        for e in json.load(open(p, encoding="utf-8")):
            for f in e["forms"]:
                lod[re.sub(r"\s+", "", f)] = 100
    for l in LS:
        c = json.load(open(d / f"common-{l}.json", encoding="utf-8"))
        names = set(c["names"])
        common = {re.sub(r"\s+", "", w) if l in ("th", "lo") else w for w in c["common"]}
        hit = {w for w in cand[l] if w in common}
        if l == "th":
            hit |= inside_common(cand[l], thd)
        if l == "lo":
            hit |= inside_common(cand[l], lod)
        hit = sorted(hit)
        (HERE / f"src/stop-{l}.txt").write_text("# 维基词典（kaikki.org，CC BY-SA）里的普通词、又和专名候选同形；泰/老挝另加“是常用长词的一部分”的（gen_stop.py 生成）\n" + "\n".join(hit) + "\n", encoding="utf-8")
        print(l, len(hit), hit[:15])
        # 很常见的词形（韩：가자、나가、후에；日：ナンパ、サプライズ；泰：แมน、เช็ก）：维基词典没当普通词收的活用形、外来词，按词频挡。
        # 有名的地方本身也常见（파리、ロンドン、กรีซ），所以只挡知名度低的条目（build.py 里 FREQ_SCORE 以下），国家名不挡
        hit, hard = set(), set()
        if l in ("ko", "ja"):
            from wordfreq import get_frequency_dict
            fd = get_frequency_dict(l)
            kana = re.compile(r"^[\u3040-\u30ffー・]+$")
            hit |= {w for w in cand[l] if fd.get(w, 0) >= 1e-5 and (l == "ko" or kana.match(w))}
            hard = {w for w in cand[l] if fd.get(w, 0) >= 1e-4 and (l == "ko" or kana.match(w))}
        if l == "th":
            hit |= {w for w in cand[l] if thd.get(w, 0) >= 100}
            hard = {w for w in cand[l] if thd.get(w, 0) >= 1000}
        if hit:
            (HERE / f"src/freq-{l}.txt").write_text("# 词频很高的词形（韩/日：wordfreq，泰：TNC 语料库），只挡知名度低的专名（gen_stop.py 生成）\n" + "\n".join(sorted(hit)) + "\n", encoding="utf-8")
            print(l, "常见词形", len(hit))
        if hard:   # 极常见（가자、나가、후에、แมน）：不管多有名都挡（国家名除外），真要收的写进 allow.tsv
            (HERE / f"src/freq-hard-{l}.txt").write_text("# 词频极高的词形，除国家名和 allow.tsv 外一律不查（gen_stop.py 生成）\n" + "\n".join(sorted(hard)) + "\n", encoding="utf-8")
            print(l, "极常见", len(hard), sorted(hard)[:40])


main()
