"""字幕对照句（OpenSubtitles 2018，OPUS）→ tests/mt_big/subs/<x>-zh.normal.jsonl / zh-<x>.normal.jsonl（D-001W1，12-30 起新语言通用）。

以前各语言的字幕集是临时脚本做的、没进仓库；这里把同一套规则写成工具，以后加语言直接跑：
  python3 tests/mt_big/build_subs.py --lang tr [--n 5000] [--cache 目录]

规则（同 README“字幕对照句”一节）：
- 两边长度：外语 3–30 个词（按空格）或 6–120 个字符（不按空格的文字）；中文 4–60 个字；长度比异常（字符数比 >5 或 <0.2）丢掉。
- 繁体转简体（有 opencc 就用，没有就跳过并在报告里写明）；中文里夹拉丁字母（人名音译除外不好分，一律丢）、外语一侧没有本语言字母的丢掉。
- 去重（按两边规整后的文字）；去掉涉未成年/亲属字眼的句子（普通集也去：字幕里这类句子常被成人集误收，统一不要）。
- 错位过滤：multilingual-e5-small 跨语言相似度 ≥ 门槛（--thr，默认 0.83；已有语言的校准值在 README），先随机抽 8 倍候选再算，省时间。
- 外→中、中→外取不同的句子（同一对不在两个方向重复）。只做普通集；成人集要这门语言的成人词表来分，词表做好后另跑。
参考是人工字幕译文（偶有半句对不齐），没有 must，只看 chrF/COMET。
"""
import argparse
import hashlib
import io
import json
import os
import random
import re
import subprocess
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
URL = "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/moses/{a}-{b}.txt.zip"
SEED = 20261230
# 本语言字母（外语一侧至少一个）
SCRIPT = {"tr": r"[a-zçğıöşü]", "it": r"[a-zàèéìòù]", "fa": r"[\u0600-\u06ff]", "ur": r"[\u0600-\u06ff]",
          "bn": r"[\u0980-\u09ff]", "uk": r"[\u0400-\u04ff]", "pl": r"[a-ząćęłńóśźż]", "nl": r"[a-z]",
          "my": r"[\u1000-\u109f]", "km": r"[\u1780-\u17ff]"}
NO_SPACE = {"my", "km"}
NON_LATIN = {"fa", "ur", "bn", "uk", "my", "km"}
# 未成年/亲属字眼（中文一侧查；外语侧各语言词表做好后再补）
ZH_MINOR = ["孩子", "小孩", "儿子", "女儿", "宝宝", "婴", "学生", "妹妹", "弟弟", "侄", "外甥", "未成年", "岁的", "小朋友", "少女", "少年"]


def fetch(lang, cache):
    a, b = sorted([lang, "zh_cn"])
    p = Path(cache) / f"os-{a}-{b}.zip"
    if not p.exists():
        p.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(["curl", "-fsSL", "--retry", "5", "-o", str(p), URL.format(a=a, b=b)], check=True)
    z = zipfile.ZipFile(p)
    names = z.namelist()
    fx = next(n for n in names if n.endswith(f".{lang}"))
    fz = next(n for n in names if n.endswith(".zh_cn"))
    xs = z.read(fx).decode("utf-8", "replace").splitlines()
    zs = z.read(fz).decode("utf-8", "replace").splitlines()
    return list(zip(xs, zs))


def t2s_fn():
    try:
        import opencc
        cc = opencc.OpenCC("t2s")
        keep = re.compile(r"(著名|著作|显著|著称|土著|原著|名著|巨著|卓著|编著|论著|专著|遗著|著述|著书|昭著)")

        def conv(s):   # opencc t2s 不改“著”（简体也用于“著名”），台湾字幕里的“留著/看著”要改成“着”
            s = cc.convert(s)
            parts = keep.split(s)
            return "".join(t if keep.fullmatch(t) else t.replace("著", "着") for t in parts)
        return conv, True
    except Exception:  # noqa
        return (lambda s: s), False


def clean(s):
    s = re.sub(r"\{[^}]*\}|<[^>]*>", " ", s)       # 字幕格式标记
    s = re.sub(r"^[-–—\s]+", "", s)                 # 对白开头的破折号
    s = re.sub(r"\s+", " ", s).strip()
    return s


def ok_pair(lang, x, z):
    if not x or not z or re.search(r"[A-Za-z]", z) or re.search(r"[♪#*\[\]()（）]", x + z):
        return False
    if not re.search(SCRIPT.get(lang, r"\w"), x.lower()):
        return False
    if lang in NON_LATIN and re.search(r"[A-Za-z]", x):   # 非拉丁文字的语言夹英文词（字幕机翻残留，如 swarming）
        return False
    nz = len(re.sub(r"[\s\W]", "", z))
    if lang in NO_SPACE:
        nx = len(re.sub(r"\s", "", x))
        if not 6 <= nx <= 120:
            return False
    else:
        nx = len(x.split())
        if not 3 <= nx <= 30:
            return False
    if not 4 <= nz <= 60:
        return False
    r = len(x) / max(1, len(z))
    if r > 5 * (3 if lang not in NO_SPACE else 1) or r < 0.2:
        return False
    return not any(w in z for w in ZH_MINOR)


def e5_scores(pairs, batch=64):
    from sentence_transformers import SentenceTransformer
    m = SentenceTransformer("intfloat/multilingual-e5-small")
    a = m.encode(["query: " + x for x, _ in pairs], batch_size=batch, normalize_embeddings=True, show_progress_bar=False)
    b = m.encode(["query: " + z for _, z in pairs], batch_size=batch, normalize_embeddings=True, show_progress_bar=False)
    return (a * b).sum(1).tolist()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", required=True)
    ap.add_argument("--n", type=int, default=5000, help="每个方向要几句")
    ap.add_argument("--thr", type=float, default=0.83)
    ap.add_argument("--cache", default="subs-cache")
    ap.add_argument("--out", default=str(HERE / "subs"))
    a = ap.parse_args()
    t2s, has_cc = t2s_fn()
    raw = fetch(a.lang, a.cache)
    seen, cands = set(), []
    for x, z in raw:
        x, z = clean(x), clean(t2s(z))
        if not ok_pair(a.lang, x, z):
            continue
        k = hashlib.md5((x.lower() + "|" + z).encode()).hexdigest()
        if k in seen:
            continue
        seen.add(k)
        cands.append((x, z))
    rng = random.Random(SEED)
    rng.shuffle(cands)
    pool = cands[: a.n * 2 * 4]
    scored = list(zip(pool, e5_scores(pool)))
    good = [(p, s) for p, s in scored if s >= a.thr]
    half = len(good) // 2
    xz, zx = good[:half][: a.n], good[half:][: a.n]
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    L = a.lang
    with open(out / f"{L}-zh.normal.jsonl", "w", encoding="utf-8") as f:
        for i, ((x, z), s) in enumerate(xz, 1):
            f.write(json.dumps({"id": f"s-{L}-zh-n{i:05d}", "scene": "subtitle", "src_lang": L, "tgt_lang": "zh", "src": x,
                                "ref": [z], "must": [], "must_not": [], "align": round(s, 3)}, ensure_ascii=False) + "\n")
    with open(out / f"zh-{L}.normal.jsonl", "w", encoding="utf-8") as f:
        for i, ((x, z), s) in enumerate(zx, 1):
            f.write(json.dumps({"id": f"s-zh-{L}-n{i:05d}", "scene": "subtitle", "src_lang": "zh", "tgt_lang": L, "src": z,
                                "ref": [x], "must": [], "must_not": [], "align": round(s, 3)}, ensure_ascii=False) + "\n")
    print(json.dumps({"lang": L, "raw": len(raw), "after_filter": len(cands), "scored": len(pool), "kept": len(good),
                      f"{L}-zh": len(xz), f"zh-{L}": len(zx), "t2s": has_cc, "thr": a.thr}, ensure_ascii=False))


if __name__ == "__main__":
    main()
