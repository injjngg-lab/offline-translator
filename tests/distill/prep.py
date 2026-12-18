"""大模型当老师、微调 1.8B 的训练数据准备（D-006L，12-16 用户：最终目标“又快又准”，30B/7B 手机上慢就只当老师）。

源句 = OPUS OpenSubtitles v2018 影视字幕（日常口语，一对一说话多）：只用一边的原文，译文由老师（Hy-MT3-7B，贪心）重新翻，
字幕自带的人工对照译文质量参差、对不齐，不用。
  中→X：中文字幕句（en-zh_cn 的中文那边，转简体）→ 老师译成 X；X→中 两种来源：
    ① X 字幕句 → 老师译成中文（en/ja/th/ko/hi/vi 有字幕；老挝语 OPUS 没有）；
    ② 回译：中→X 老师译文当源句、原中文字幕当目标（老挝语只有这一种）。
提示词和 App 一样（mt_fleurs.make_prompt：有上文就带前两句，ctx 方案）。
排除测试集：日常口语对话基准（mt_fleurs dlg）和 FLEURS 句子原文完全相同的不要。

  python3 tests/distill/prep.py --zh-src 2000 --x-src 250 --langs en,ja,th,ko,hi,lo,vi --n-zh2x 350 --exclude dlg.jsonl --out shards/
输出 shards/<方向>.jsonl：每行 {id, dir, s, t, src, ctx, prompt}
"""
import argparse
import io
import json
import random
import re
import sys
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / "tests" / "mt_fleurs"), str(ROOT / "tests" / "adult_dialogue")]
OPUS = "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/moses/{pair}.txt.zip"
HAN = re.compile(r"[一-鿿]")
BAD = re.compile(r"[\\{}<>#@_=|*]|https?:|www\.")


def pair_name(x):
    return "-".join(sorted([x, "zh_cn"]))


def load_pair(x, cache: Path):
    """返回 [(x句, 中文句, 文档id)]，按原顺序"""
    pn = pair_name(x)
    z = cache / f"{pn}.zip"
    if not z.exists():
        print(f"下载 {pn}", flush=True)
        urllib.request.urlretrieve(OPUS.format(pair=pn), z)
    with zipfile.ZipFile(z) as zf:
        names = zf.namelist()
        def rd(suffix):
            n = next(n for n in names if n.endswith("." + suffix))
            return io.TextIOWrapper(zf.open(n), encoding="utf-8", errors="replace").read().split("\n")
        xs, zs, ids = rd(x), rd("zh_cn"), rd("ids")
    docs = [" ".join(l.split("\t")[:2]) for l in ids]
    n = min(len(xs), len(zs), len(docs))
    return [(xs[i].strip(), zs[i].strip(), docs[i]) for i in range(n)]


def clean_line(s):
    s = re.sub(r"^[-–—\s]+", "", s.replace("\\N", " ")).strip()
    return re.sub(r"\s+", " ", s)


def ok_zh(s):
    h = len(HAN.findall(s))
    return 6 <= h <= 40 and not re.search(r"[A-Za-z]{2,}", s) and not BAD.search(s) and h / max(1, len(s)) > 0.6


def ok_x(s, x):
    if BAD.search(s) or HAN.search(s) and x not in ("ja",):
        return False
    if x in ("en", "vi", "hi"):
        w = len(s.split())
        return 3 <= w <= 25 and len(s) <= 160
    return 4 <= len(s) <= 60


def pick(rows, k, ok, idx, excl, rng, seen, conv=lambda x: x):
    """从 rows 里随机挑 k 句（第 idx 列，满足 ok），带同一文档的前两句当上文"""
    cand = list(range(len(rows)))
    rng.shuffle(cand)
    out = []
    for i in cand:
        s = conv(clean_line(rows[i][idx]))
        if s in seen or s in excl or not ok(s):
            continue
        ctx = []
        for j in (i - 2, i - 1):
            if j >= 0 and rows[j][2] == rows[i][2]:
                c = conv(clean_line(rows[j][idx]))
                if c:
                    ctx.append(c)
        seen.add(s)
        out.append((s, ctx))
        if len(out) >= k:
            break
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--langs", default="en,ja,th,ko,hi,lo,vi")
    ap.add_argument("--n-zh2x", type=int, default=350, help="每种语言 中→X 句数")
    ap.add_argument("--n-x2zh", type=int, default=250, help="每种语言 X→中（X 字幕原句）句数")
    ap.add_argument("--exclude", nargs="*", default=[])
    ap.add_argument("--cache", default="opus")
    ap.add_argument("--out", default="shards")
    ap.add_argument("--seed", type=int, default=16)
    ap.add_argument("--max-shard", type=int, default=400,
                    help="每个分片最多几句（老师 7B 在 CI 上每句约 4 秒，一个作业最多 5.5 小时；s2lo 2500 句一片超时）")
    a = ap.parse_args()
    import opencc
    t2s = opencc.OpenCC("t2s")
    from mt_fleurs import make_prompt
    rng = random.Random(a.seed)
    cache, out = Path(a.cache), Path(a.out)
    cache.mkdir(exist_ok=True)
    out.mkdir(exist_ok=True)
    excl = set()
    for p in a.exclude:
        for l in open(p, encoding="utf-8"):
            r = json.loads(l)
            for k in ("x", "zh", "text"):
                if r.get(k):
                    excl.add(r[k].strip())
    langs = a.langs.split(",")
    # 中文源句：en-zh_cn 的中文那边（最大），转简体
    en = load_pair("en", cache)
    seen = set()
    zh_all = pick(en, a.n_zh2x * len(langs), ok_zh, 1, excl, rng, seen, conv=t2s.convert)
    print(f"中文源句 {len(zh_all)}", flush=True)
    for li, x in enumerate(langs):
        part = zh_all[li * a.n_zh2x:(li + 1) * a.n_zh2x]
        with open(out / f"zh2{x}.jsonl", "w", encoding="utf-8") as fo:
            for k, (s, ctx) in enumerate(part):
                fo.write(json.dumps(dict(id=f"zh2{x}-{k}", dir=f"zh2{x}", s="zh", t=x, src=s, ctx=ctx,
                                         prompt=make_prompt("ctx", s, "zh", x, ctx)), ensure_ascii=False) + "\n")
        if x in ("lo",) or a.n_x2zh <= 0:
            continue
        try:
            rows = load_pair(x, cache)
        except Exception as e:  # noqa
            print(f"{x} 没有字幕平行库：{e}", flush=True)
            continue
        got = pick(rows, a.n_x2zh, lambda s: ok_x(s, x), 0, excl, rng, seen)
        with open(out / f"{x}2zh.jsonl", "w", encoding="utf-8") as fo:
            for k, (s, ctx) in enumerate(got):
                fo.write(json.dumps(dict(id=f"{x}2zh-{k}", dir=f"{x}2zh", s=x, t="zh", src=s, ctx=ctx,
                                         prompt=make_prompt("ctx", s, x, "zh", ctx)), ensure_ascii=False) + "\n")
        print(f"{x}：中→X {len(part)}，X→中 {len(got)}", flush=True)
    for p in sorted(out.glob("*.jsonl")):
        lines = open(p, encoding="utf-8").readlines()
        if len(lines) > a.max_shard:
            p.unlink()
            for i in range(0, len(lines), a.max_shard):
                with open(out / f"{p.stem}-p{i // a.max_shard}.jsonl", "w", encoding="utf-8") as fo:
                    fo.writelines(lines[i:i + a.max_shard])
    for p in sorted(out.glob("*.jsonl")):
        print(p.name, sum(1 for _ in open(p, encoding="utf-8")))


if __name__ == "__main__":
    main()
