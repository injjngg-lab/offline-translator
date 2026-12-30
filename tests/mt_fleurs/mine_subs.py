"""从 OpenSubtitles v2018 的 X–简体中文 对照里挖口语字幕句（西班牙语、葡萄牙语用；以后别的语言照此加一行）。

做法同俄语线（tests/mt_big/RU.md）：长度、字符集粗筛 → 中文繁转简 → 多语 e5 句向量相似度 ≥ 门槛才留（字幕对不齐的很多）→
去掉涉未成年 / 亲属字眼的成人句。成人句 = 原文和中文都命中成人词（两边都中才算，少误收）。

  python3 mine_subs.py scan  --lang es --src OpenSubtitles.es-zh_cn.es --zh OpenSubtitles.es-zh_cn.zh_cn --out cand-es.jsonl
  python3 mine_subs.py score --lang es --cand cand-es.jsonl --out scored-es.jsonl          # 要 sentence-transformers
  python3 mine_subs.py emit  --lang es --scored scored-es.jsonl                           # 写 tests/mt_fleurs/subs_es.jsonl 和 tests/mt_big/subs/*

语料许可：OpenSubtitles（opus.nlpl.eu），只作测试参考；字幕译文偏松，分数只作参考（同俄语）。
"""
import argparse
import json
import random
import re
import sys
import unicodedata
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SIM = 0.845
N_NORMAL_CAND = 45000

# 成人词（词干，按词开头匹配）：只为把成人字幕句分出来，不是词表
ADULT_SRC = {
    "es": r"foll|coge[rs]?me|cogi[oó]|cogiendo|polla|verga|coño|chup[aáe]|mamada|corr(?:erme|erte|erse|í|iste)\b|orgasmo|sexo|sexual|"
          r"desnud|cond[oó]n|preservativo|tetas|pezon|cachond|excitad|masturb|penetr|pene\b|vagina|cl[ií]toris|puta\b|putas\b|"
          r"acost(?:arme|arte|arse|é|aste|amos) con|hacer el amor|hacerte el amor|hicimos el amor|culo|erecci|eyacul|caliente\b",
    "pt": r"fod[ea]|foder|transa|trepar|trepa\b|pau\b|pica\b|buceta|boceta|chup[aáeo]|boquete|goz[aeo]|orgasmo|sexo|sexual|"
          r"pelad[oa]|nu[as]?\b|camisinha|preservativo|peitos|mamilo|tes[ãa]o|excitad|masturb|penetr|p[eê]nis|vagina|clit[oó]ris|"
          r"puta\b|putas\b|dorm(?:ir|i|iu|imos) com|fazer amor|fizemos amor|bunda|ere[çc][ãa]o|ejacul|gostos[ao]",
}
ADULT_ZH = re.compile(r"做爱|性爱|上床|操|干我|干你|干她|鸡巴|屌|阴茎|阴道|阴蒂|高潮|射了|射在|口交|吹箫|舔|裸|避孕套|安全套|套套|乳头|奶子|胸部|"
                      r"屁股|硬了|湿了|勃起|自慰|手淫|性感|性欲|睡了|睡过|婊子|妓|淫|骚|肏|插进")
# 涉未成年 / 亲属字眼：成人句里一律不要
BAN_ZH = re.compile(r"孩子|小孩|儿童|未成年|女儿|儿子|妈妈|爸爸|母亲|父亲|姐姐|妹妹|哥哥|弟弟|学生|岁|少女|男孩|女孩|幼|强奸|强暴|轮奸")
BAN_SRC = re.compile(r"\b(niñ[oa]s?|hij[oa]s?|menor(?:es)?|madre|padre|mam[aá]|pap[aá]|herman[oa]s?|alumn[oa]s?|años|viol[aó]\w*|"
                     r"crian[çc]as?|filh[oa]s?|menin[oa]s?|m[ãa]e|pai|irm[ãa]o?s?|alun[oa]s?|anos|estupr\w*|garot[oa]s?)\b", re.I)
CJK = re.compile(r"[\u4e00-\u9fff]")
LAT = re.compile(r"[A-Za-zÀ-ÿ]")


def clean_src(s):
    s = unicodedata.normalize("NFC", s).strip()
    s = re.sub(r"^[-–—]\s*", "", s)
    return re.sub(r"\s+", " ", s)


def ok_src(s):
    if not (12 <= len(s) <= 110) or not (3 <= len(s.split()) <= 20):
        return False
    if re.search(r"[♪#\[\]{}<>|\\/_*=~]|\.\.\.\s*$|^\.\.\.|www|http|\d{4}", s):
        return False
    if sum(c.isupper() for c in s) > max(3, len(s) * 0.2):
        return False
    return bool(re.search(r"[.!?]$", s)) and not re.search(r"[^\x00-\u024f¡¿…“”‘’«»—–]", s)


def ok_zh(z):
    n = len(CJK.findall(z))
    if not (5 <= n <= 36) or n < len(z.replace(" ", "")) * 0.75:
        return False
    return not LAT.search(z) and not re.search(r"[♪#\[\]{}<>|\\/_*=~]|字幕|翻译|校对|时间轴|\d{4}", z)


def cmd_scan(a):
    import opencc
    t2s = opencc.OpenCC("t2s")
    ad = re.compile(r"(?<![A-Za-zÀ-ÿ])(?:" + ADULT_SRC[a.lang] + ")", re.I)
    rng = random.Random(20261229)
    normal, adult, seen, n = [], [], set(), 0
    with open(a.src, encoding="utf-8", errors="replace") as fs, open(a.zh, encoding="utf-8", errors="replace") as fz:
        for i, (s, z) in enumerate(zip(fs, fz)):
            s, z = clean_src(s), z.strip()
            if not ok_src(s):
                continue
            z = re.sub(r"\s+", " ", t2s.convert(z))
            z = re.sub(r"^[-–—]\s*", "", z)
            if not ok_zh(z):
                continue
            key = re.sub(r"\W+", "", s.lower())
            if key in seen:
                continue
            seen.add(key)
            r = dict(line=i, x=s, zh=z)
            if ad.search(s) and ADULT_ZH.search(z):
                if not BAN_ZH.search(z) and not BAN_SRC.search(s):
                    adult.append(r)
                continue
            if ad.search(s) or ADULT_ZH.search(z):   # 只一边像成人话：两类都不收，免得普通集混进成人句
                continue
            n += 1   # 水库抽样，普通句只留 N_NORMAL_CAND 条去算相似度
            if len(normal) < N_NORMAL_CAND:
                normal.append(r)
            else:
                j = rng.randrange(n)
                if j < N_NORMAL_CAND:
                    normal[j] = r
    rng.shuffle(adult)
    with open(a.out, "w", encoding="utf-8") as fo:
        for kind, rows in (("normal", normal), ("adult", adult[:20000])):
            for r in rows:
                fo.write(json.dumps(dict(r, kind=kind), ensure_ascii=False) + "\n")
    print(f"{a.lang}：普通候选 {len(normal)}（粗筛后共 {n}），成人候选 {len(adult)}", flush=True)


def cmd_score(a):
    from sentence_transformers import SentenceTransformer
    m = SentenceTransformer(a.model)
    rows = [json.loads(l) for l in open(a.cand, encoding="utf-8")]
    ex = m.encode(["query: " + r["x"] for r in rows], batch_size=64, normalize_embeddings=True, show_progress_bar=False)
    ez = m.encode(["query: " + r["zh"] for r in rows], batch_size=64, normalize_embeddings=True, show_progress_bar=False)
    with open(a.out, "w", encoding="utf-8") as fo:
        for r, u, v in zip(rows, ex, ez):
            fo.write(json.dumps(dict(r, sim=round(float((u * v).sum()), 3)), ensure_ascii=False) + "\n")
    print("打完分", len(rows), flush=True)


def cmd_emit(a):
    L = a.lang
    rows = [json.loads(l) for l in open(a.scored, encoding="utf-8")]
    rows = [r for r in rows if r["sim"] >= SIM]
    rows.sort(key=lambda r: r["line"])
    rng = random.Random(20261229)
    by = {k: [r for r in rows if r["kind"] == k] for k in ("normal", "adult")}
    for v in by.values():
        rng.shuffle(v)
    small = [("normal", r) for r in by["normal"][:400]] + [("adult", r) for r in by["adult"][:200]]
    with open(HERE / f"subs_{L}.jsonl", "w", encoding="utf-8") as fo:   # 快筛用（mt_fleurs dlg）：普通 400 + 成人 200
        for kind, r in small:
            fo.write(json.dumps({"id": f"{L}-sub-{kind[0]}{r['line']}", "kind": kind, L: r["x"], "zh": r["zh"], "sim": r["sim"]}, ensure_ascii=False) + "\n")
    big = ROOT / "tests/mt_big/subs"
    for kind, lo, cap in (("normal", 400, 5000), ("adult", 200, 5000)):   # 大规模集不和快筛那批重复
        part = by[kind][lo:lo + cap]
        for d, sl, tl, sf, tf in ((f"{L}-zh", L, "zh", "x", "zh"), (f"zh-{L}", "zh", L, "zh", "x")):
            with open(big / f"{d}.{kind}.jsonl", "w", encoding="utf-8") as fo:
                for i, r in enumerate(part, 1):
                    fo.write(json.dumps(dict(id=f"s-{d}-{kind[0]}{i:05d}", scene="subtitle", src_lang=sl, tgt_lang=tl, src=r[sf],
                                             ref=[r[tf]], must=[], must_not=[], align=r["sim"]), ensure_ascii=False) + "\n")
        print(f"{L} {kind}：过相似度门槛 {len(by[kind])}，快筛 {min(lo, len(by[kind]))}，大规模每方向 {len(part)}", flush=True)


def main():
    ap = argparse.ArgumentParser()
    sp = ap.add_subparsers(dest="cmd", required=True)
    q = sp.add_parser("scan")
    q.add_argument("--lang", required=True)
    q.add_argument("--src", required=True)
    q.add_argument("--zh", required=True)
    q.add_argument("--out", required=True)
    q = sp.add_parser("score")
    q.add_argument("--lang", required=True)
    q.add_argument("--cand", required=True)
    q.add_argument("--out", required=True)
    q.add_argument("--model", default="intfloat/multilingual-e5-base")
    q = sp.add_parser("emit")
    q.add_argument("--lang", required=True)
    q.add_argument("--scored", required=True)
    a = ap.parse_args()
    {"scan": cmd_scan, "score": cmd_score, "emit": cmd_emit}[a.cmd](a)


if __name__ == "__main__":
    sys.exit(main())
