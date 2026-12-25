"""生成 app/src/main/assets/lexicon/long_words.json：词表里的写法会出现在哪些更长的普通词、名字里（D-009W，用户 12-25“词表不能影响这个要求”）。
泰语、老挝语、日语不用空格分词，韩语后面连着助词，按子串认词会截断长词：
  กระจกตา（眼角膜）里的 จกตา→照骗，เซินเจิ้น（深圳）里的 จิ้น→嗑CP，스포츠（体育）里的 스포→剧透，아제르바이잔…；中文同类问题另由 zh_words 按分词判断。
做法：拿现成词典（PyThaiNLP、LaoNLP、JMdict、wordfreq、Viet74K）和专名原始表里的所有长词，找出含有词表写法的，记下它在写法前后多出来的字；
命中时前后正好是这些字，就说明只是长词的一截，不算命中（tests/bench/long_words.py、App 的 mt/LongWords.kt）。
  长词按最少词数切开后，写法自己不是单独一个词的才拦（โดน|เท 被甩、กิน|ยาคุม 吃避孕药、ประเทศ|บราซิล 照认；
  สตูดิโอ 里的 ตูด、กระจกตา 里的 จกตา 拦）；两种切法一样多时也拦（拿不准不用词表）。
词典不进仓库。用法：
  pip download pythainlp laonlp underthesea --no-deps -d 目录 && 各自解压；pip download jamdict-data --no-deps --no-binary :all: 后解出 jamdict.db
  python3 tests/bench/long_words/build.py 解压目录 jamdict.db
新词表、专名表、成人词表改了写法就重跑；发布新词表前 lexicon_guard.py 会查有没有漏跑。
"""
import collections
import hashlib
import json
import re
import sqlite3
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path[:0] = [str(ROOT / "tests/bench"), str(ROOT / "tests/adult_dialogue")]
OUT = ROOT / "app/src/main/assets/lexicon/long_words.json"
LANGS = ("th", "lo", "ja", "ko", "vi")
GAPPY = ("th", "lo")


# 前面加这些字意思不变（การ+动词 = 名词化，จังหวัด/ແຂວງ + 地名 = 某府、某省）：照认
PRE_OK = {"th": ("การ", "ความ", "ประเทศ", "จังหวัด", "รัฐ", "เมือง", "เกาะ", "กรุง", "อำเภอ", "อ.เมือง", "อำเภอเมือง", "แคว้น", "สาธารณรัฐ", "ท่าอากาศยาน"),
          "lo": ("ການ", "ຄວາມ", "ປະເທດ", "ແຂວງ", "ນະຄອນ", "ເມືອງ", "ສາທາລະນະລັດ"), "ja": ("お", "元"), "ko": (), "vi": ("thành phố ", "tỉnh ", "đảo ", "sân bay ", "tuổi ", "tính ")}


def sq(x):
    return re.sub(r"\s+", "", x.lower())


def norm(x, lang):
    return sq(x) if lang in GAPPY else x.lower().strip()


def forms():
    """各词表的写法：{语言: {写法: 来源集合}}；N 普通新词 A 成人向新词 P 专名 L 成人词表"""
    import adult_lexicon as A
    F = {l: collections.defaultdict(set) for l in LANGS}
    lex = ROOT / "app/src/main/assets/lexicon"
    for e in json.loads((lex / "new_words.json").read_text(encoding="utf-8"))["entries"]:
        if e["src"] in F:
            for f in e["forms"] + e.get("asr", []):
                F[e["src"]][norm(f, e["src"])].add("A" if e.get("adult") else "N")
    for e in json.loads((lex / "proper_names_asia.json").read_text(encoding="utf-8"))["entries"]:
        for l in ("th", "lo", "vi"):   # 日语、韩语专名另有边界规则（proper_names_asia._bound_ok）
            for f in e.get(l, [0, []])[1]:
                F[l][norm(f.lstrip("^"), l)].add("P")
    for l in ("th", "lo", "ja", "ko"):
        for f, *_ in A._INDEX[l]:
            F[l][norm(f, l)].add("L")
    return {l: {f: k for f, k in v.items() if len(f) >= 2} for l, v in F.items()}


def digest(F):
    """写法清单的指纹：词表改了写法、没重跑本脚本时，发布前检查能看出来"""
    return hashlib.md5("\n".join(sorted(f"{l}\t{f}\t{''.join(sorted(k))}" for l in F for f, k in F[l].items())).encode()).hexdigest()


def aligned(w, a, b, words):
    """长词 w 按最少词数切开（不许整个当一个词），w[a:b] 是不是单独一个词；和别的切法一样多就算不是（拿不准不用词表）"""
    n = len(w)

    def best(must):
        cost = [0] + [None] * n
        for i in range(n):
            if cost[i] is None:
                continue
            for j in range(i + 1, n + 1):
                if j - i == n:
                    continue
                if must and i < b and j > a and (i, j) != (a, b):
                    continue
                if (i, j) == (a, b):
                    if not must:
                        continue
                    c = 1
                elif j - i >= 2 and w[i:j] in words:
                    c = 1
                elif j - i == 1:
                    c = 2
                else:
                    continue
                if cost[j] is None or cost[j] > cost[i] + c:
                    cost[j] = cost[i] + c
        return cost[n]
    return best(True) < best(False)


def main():
    import wordfreq
    import adult_lexicon as A
    P, jam = Path(sys.argv[1]), sys.argv[2]

    def rd(p):
        return Path(p).read_text(encoding="utf-8", errors="ignore").split("\n")

    def find(name):
        return next(P.rglob(name))
    W = {
        "th": {sq(x) for n in ("words_th.txt", "volubilis_words_th.txt") for x in rd(find(n))},
        "lo": {sq(x) for n in ("lo_spellcheck_dict.txt", "Lao-Dictionary.txt", "wiktionary-20210720.txt", "lao-wannaphong.txt") for x in rd(find(n))},
        "ko": set(wordfreq.top_n_list("ko", 50000)),
        "vi": {x.lower().strip() for x in rd(find("Viet74K.txt"))},
    }
    W["lo"] |= {sq(A._lower(x, "lo")) for x in W["lo"]}   # 老挝文同一个字有拆开、合一两种写法（成人词表匹配前统一成合一的）
    con = sqlite3.connect(jam)
    W["ja"] = {r[0] for t in ("Kanji", "Kana") for r in con.execute(f"select text from {t}")} | set(wordfreq.top_n_list("ja", 60000))
    names = collections.defaultdict(set)
    for line in rd(ROOT / "tests/bench/proper_names_asia/src/wikidata.tsv"):
        if line and not line.startswith("#"):
            for l, x in zip(["zh", "vi", "th", "lo", "ja", "ko"], line.split("\t")[3:9]):
                names[l].update(norm(y, l) for y in x.split("|"))
    allow = {tuple(x.split("\t")[:2]) for x in rd(HERE / "allow.tsv") if x and not x.startswith("#")} if (HERE / "allow.tsv").exists() else set()
    # 手写补充（词典里没有的语法搭配）：语言\t写法\t前|后…
    extra = [x.split("\t") for x in rd(HERE / "extra.tsv") if x.strip() and not x.startswith("#")]
    F = forms()
    out, stats = {}, {}
    for l in LANGS:
        words = W[l]
        ws = {w for w in (words if l == "vi" else words | names[l]) if 2 < len(w) <= 30}
        by = collections.defaultdict(set)
        for f in F[l]:
            by[len(f)].add(f)
        hit = collections.defaultdict(set)
        for w in ws:
            for n in by:
                for i in range(len(w) - n + 1):
                    f = w[i:i + n]
                    if n == len(w) or f not in by[n] or (l, w) in allow or w in F[l]:   # 长词自己也在词表里（ガマン汁）：意思相关，不拦
                        continue
                    pre, post = w[:i], w[i + n:]
                    if post.strip("ๆໆ~!.") == "" and not pre:   # 叠用、语气符号
                        continue
                    if pre in PRE_OK[l] and not post:
                        continue
                    if l == "vi" and (pre and pre[-1] not in " -" or post and post[0] not in " -"):   # 本来就按整词认
                        continue
                    if l == "ko" and pre and F[l][f] <= {"N", "A"}:   # 本来就要求前面不紧挨字母
                        continue
                    if l == "ja" and not pre and len(post) <= 2 and re.fullmatch("[\u3041-\u3096]+", post) and re.match("[\u3041-\u3096]", f[-1]):
                        continue   # 动词、形容词变形（ぶっかけ→ぶっかける、くびれ→くびれる）
                    if aligned(w, i, i + n, words | names[l]):   # 长词能切成“写法 + 别的词”（โดน|เท 被甩、กิน|ยาคุม 吃避孕药）：照认
                        continue
                    if f == norm(w, l):
                        continue
                    hit[f].add((pre, post))
        for x in extra:
            if x[0] == l and x[1] in F[l]:
                hit[x[1]].update(tuple(p.split("|", 1)) for p in x[2:] if "|" in p)
        o = {}
        for f, ps in hit.items():
            keep = []   # 短的已经拦住的，更长的不用再记
            for a, b in sorted(ps, key=lambda x: (len(x[0]) + len(x[1]), x)):
                if not any(a.endswith(x) and b.startswith(y) for x, y in keep):
                    keep.append((a, b))
            o[f] = [f"{a}|{b}" for a, b in keep]
        out[l] = dict(sorted(o.items()))
        stats[l] = (len(ws), len(o), sum(map(len, o.values())))
    OUT.write_text(json.dumps({"_comment": "词表写法会落在哪些长词里（写法 → [前面的字|后面的字]）：tests/bench/long_words/build.py 生成，别手改。App: mt/LongWords.kt。"
                                           "长词来自 PyThaiNLP、LaoNLP、JMdict（CC BY-SA 4.0）、wordfreq、Viet74K 和维基数据。",
                               "format": 1, "forms": digest(F), "words": out}, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(stats, OUT.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
