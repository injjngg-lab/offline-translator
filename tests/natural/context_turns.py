#!/usr/bin/env python3
"""翻译时带前文几句最合适（D-021E，用户 12-26“设置里可选前文几句结合”，选项 0/1/2/3/5）。

按 App 的做法（VnxContext / OfflineTranslator.contextLines）把对话一句句翻下去：每句带前面 n 句，前文的译文用模型
自己刚翻出来的（App 里就是这样），量每档的译文和每句耗时，再出一份盲评卷（同一句几档译文一样的只出一次），
交 tests/natural/api_judge.py 按“整句意思第一”打分。

对话来源（都是两人轮流说、一方说中文）：
  - tests/natural/dialogues.jsonl：16 段英中对话，每段 6 句（考题，没进过任何训练料）
  - tests/kaggle/vnx/context_dialogues.txt：42 段，每段 5 句，英/日/韩 各配中文轮流说（原版小模型没见过；微调料里有，测微调版别用）

用法：
  python3 tests/natural/context_turns.py vnx <voxnexus-mt-cli（打过 scripts/patches 补丁）> <模型.gguf> <输出目录> [--threads 4]
输出：<输出目录>/hyp.jsonl（每句每档）、timing.json（每档每句毫秒）、paper.txt + paper.key.json（盲评卷和答案表）
"""
import argparse
import json
import re
import subprocess
import tempfile
import time
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CHOICES = [0, 1, 2, 3, 5]
MARK = "◆"
MAX_UNITS = 40   # 同 VnxContext.MAX_UNITS：前文一句超过这么多字就不带
LANG_NAME = {"en": "英", "zh": "中", "ja": "日", "ko": "韩", "vi": "越", "th": "泰", "hi": "印地", "ms": "马来"}


def units(s, lang):
    """同 SpeechSegmenter.units：中日按字，其他按 3 个字母算 1"""
    s = re.sub(r"\s+", "", s) if lang in ("zh", "ja") else s
    return len(s) if lang in ("zh", "ja", "th") else (len(s) + 2) // 3


def dialogues():
    out = []
    by = defaultdict(list)
    for l in (ROOT / "tests/natural/dialogues.jsonl").read_text(encoding="utf-8").splitlines():
        r = json.loads(l)
        by[r["dlg"]].append(r)
    for k, rs in by.items():
        out.append([dict(id=r["id"], s=r["s"], t=r["t"], src=r["src"]) for r in sorted(rs, key=lambda r: r["n"])])
    # D-021E 扩大：用 make_dialogues.py 写的英日韩越泰各 100 段（tests/natural/ctx_dialogues/），和 asian4 越泰日韩对话里的非亲密段
    for f in sorted((ROOT / "tests/natural/ctx_dialogues").glob("*.jsonl")):
        by = defaultdict(list)
        for l in f.read_text(encoding="utf-8").splitlines():
            if l.strip():
                r = json.loads(l); by[r["dlg"]].append(r)
        out += [[dict(id=r["id"], s=r["s"], t=r["t"], src=r["src"]) for r in sorted(rs, key=lambda r: r["n"])] for rs in by.values()]
    for lang in ("vi", "th", "ja", "ko"):
        by = defaultdict(list)
        for l in (ROOT / f"tests/asian4/scripts/{lang}.jsonl").read_text(encoding="utf-8").splitlines():
            if l.strip():
                r = json.loads(l); by[r["dlg"]].append(r)
        for dlg, rs in by.items():
            if any(r.get("cat") == "intimate" for r in rs):
                continue   # 亲密台词不送 API
            rows = []
            for i, r in enumerate(rs):   # A 说外语、B 说中文（用参考中文当 B 的原话）
                rows.append(dict(id=f"{r['id']}", s=lang, t="zh", src=r["text"]) if r.get("spk", "A") == "A"
                            else dict(id=f"{r['id']}", s="zh", t=lang, src=r["zh"]))
            out.append(rows)
    blocks = (ROOT / "tests/kaggle/vnx/context_dialogues.txt").read_text(encoding="utf-8").split("\n\n")
    blocks = [[ln.split(" | ") for ln in b.splitlines() if ln.strip() and not ln.startswith("#")] for b in blocks]
    blocks = [b for b in blocks if b and all(len(x) == 4 for x in b)]
    for fi, fl in ((0, "en"), (2, "ja"), (3, "ko")):
        for d, b in enumerate(blocks):
            rows = []
            for i, x in enumerate(b):   # 外语一方先说，两人轮流
                if i % 2 == 0:
                    rows.append(dict(id=f"cd{d:02d}-{fl}-{i}", s=fl, t="zh", src=x[fi].strip()))
                else:
                    rows.append(dict(id=f"cd{d:02d}-{fl}-{i}", s="zh", t=fl, src=x[1].strip()))
            out.append(rows)
    return out


def vnx_ctx(hist, frm, n):
    """同 VnxContext.of：从近往远取 n 句，碰到太长的就停；对方说的那句用它的译文当原文"""
    if n <= 0:
        return "", ""
    pairs = []
    for h in reversed(hist[-n:]):
        if not h["hyp"] or units(h["src"], h["s"]) > MAX_UNITS or MARK in h["src"] or MARK in h["hyp"]:
            break
        a, b = (h["src"], h["hyp"]) if h["s"] == frm else (h["hyp"], h["src"])
        pairs.append((" ".join(a.split()), " ".join(b.split())))
    pairs.reverse()
    return "".join(a + f" {MARK} " for a, _ in pairs), " ".join(b + f" {MARK}" for _, b in pairs)


def hy_ctx(hist, frm, n):
    """同 OfflineTranslator.contextLines：最近 n 句，都写成本句的语言（对方那句用译文），太长的只留结尾 40 个字"""
    out = []
    for h in hist:
        ln = h["src"] if h["s"] == frm else h["hyp"]
        if ln and ln.strip():
            out.append(ln.strip())
    out = out[-n:] if n > 0 else []
    cjk = frm in ("zh", "ja", "th")
    return [x if units(x, frm) <= MAX_UNITS else (x[-MAX_UNITS:] if cjk else " ".join(x.split()[-MAX_UNITS:])) for x in out]


HY_NAMES = {"zh": "中文", "en": "英语", "ja": "日语", "ko": "韩语", "vi": "越南语", "th": "泰语", "hi": "印地语", "ms": "马来语"}


def hy_prompt(text, s, t, ctx):
    """同 OfflineTranslator.buildPrompt 的普通句（混元官方模板；带上文时用官方上下文模板）"""
    if not ctx:
        return f"将以下文本翻译为{HY_NAMES[t]}，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    return "\n".join(ctx) + f"\n参考上面的信息，把下面的文本翻译成{HY_NAMES[t]}，注意不需要翻译上文，也不要额外解释：\n{text}"


class Hy:
    """mt_cli（和 App 同一套推理代码）常驻，一行一个提示词；MT_TEMP=0 贪心，几档之间可比（App 用采样，每次会差一点）"""
    def __init__(self, cli, gguf, threads):
        import os
        self.p = subprocess.Popen([cli, gguf, str(threads)], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                  text=True, env=dict(os.environ, MT_TEMP="0"))
        self.p.stdout.readline()

    def __call__(self, prompt):
        self.p.stdin.write(prompt.replace("\n", "\\n") + "\n"); self.p.stdin.flush()
        r = json.loads(self.p.stdout.readline())
        return r["out"].strip(), r["total_ms"]


def run_vnx(cli, gguf, threads, s, t, lines):
    with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False, encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    t0 = time.time()
    p = subprocess.run([cli, "-m", gguf, "-s", s, "-t", t, "-f", f.name, "--output-nul", "-th", str(threads), "-tb", str(threads)],
                       capture_output=True, text=True, errors="replace")
    dt = (time.time() - t0) * 1000
    o = p.stdout.split("\0")[:len(lines)]
    assert len(o) == len(lines), (s, t, len(o), len(lines), p.stderr[-1500:])
    return [y.split(MARK)[0].strip() for y in o], dt


def tidy(h, t):
    """只为合并“只差标点”的选项：中文里的半角标点换全角、弯引号换直引号（意思一样，不用重复打分）"""
    h = h.replace("’", "'").replace("‘", "'").replace("“", '"').replace("”", '"').strip()
    if t in ("zh", "ja"):
        h = re.sub(r"\s*,\s*", "，", h)
        for a, b in (("?", "？"), ("!", "！"), (":", "："), (";", "；")):
            h = h.replace(a, b)
    return h


def make_paper(out):
    """盲评卷：前文给原话（最多 5 句，评的人才看得出哪档用对了前文）；几档译文一样（只差标点也算）的合并成一个选项，不写哪档"""
    import random
    rnd = random.Random(26)
    rows = [json.loads(l) for l in (out / "hyp.jsonl").read_text(encoding="utf-8").splitlines()]
    by = defaultdict(list)
    for r in rows:
        by[r["id"].rsplit("-", 1)[0]].append(r)
    paper, key, q = [], {}, 0
    for d in by.values():
        for k, r in enumerate(d):
            opts = defaultdict(list)
            for n in CHOICES:
                opts[tidy(r["hyp"][str(n)], r["t"])].append(f"n{n}")
            if len(opts) < 2:
                continue
            q += 1
            items = list(opts.items()); rnd.shuffle(items)
            head = [f"{q}. [{r['s']}→{r['t']}]"]
            if k:
                head.append("前文：" + " / ".join(f"{LANG_NAME[h['s']]}：{h['src']}" for h in d[max(0, k - 5):k]))
            head.append("原文：" + r["src"])
            paper.append("\n".join(head + [f"{'abcdefgh'[i]} {h}" for i, (h, _) in enumerate(items)]))
            key[str(q)] = ["+".join(ns) for _, ns in items]
    (out / "paper.txt").write_text("\n\n".join(paper) + "\n", encoding="utf-8")
    (out / "paper.key.json").write_text(json.dumps(key, ensure_ascii=False, indent=0))
    print("有分歧要打分的", q, "题")


def run_hy(a, dls, out):
    hy = Hy(a.cli, a.gguf, a.threads)
    res = {n: [[dict(r, hyp="") for r in d] for d in dls] for n in CHOICES}
    timing = defaultdict(lambda: [0.0, 0])
    for di, d in enumerate(dls):
        for k, r in enumerate(d):
            for n in CHOICES:
                ctx = hy_ctx(res[n][di][:k], r["s"], n)
                if not ctx and n and k and res[0][di][k]["hyp"]:
                    h, ms = res[0][di][k]["hyp"], None   # 没有能带的前文：和不带一样
                else:
                    h, ms = hy(hy_prompt(r["src"], r["s"], r["t"], ctx))
                res[n][di][k].update(hyp=h, ctx_used=len(ctx))
                if ms is not None and k:
                    timing[n][0] += ms; timing[n][1] += 1
        print("对话", di + 1, "/", len(dls), flush=True)
    with open(out / "hyp.jsonl", "w", encoding="utf-8") as f:
        for di, d in enumerate(dls):
            for k, r in enumerate(d):
                f.write(json.dumps(dict(r, hyp={n: res[n][di][k]["hyp"] for n in CHOICES},
                                        used={n: res[n][di][k]["ctx_used"] for n in CHOICES}), ensure_ascii=False) + "\n")
    (out / "timing.json").write_text(json.dumps({n: round(v[0] / max(1, v[1]), 1) for n, v in timing.items()}, indent=1))
    print("每句毫秒（第 2 句起）", {n: round(v[0] / max(1, v[1])) for n, v in timing.items()})
    make_paper(out)


def report(scores, key_p, paper_p, out_md, title):
    """按档解开 api_judge 的打分（合并的选项算给每一档），出整体、分方向的整句意思对/地道和与前 2 句的配对差（95% 自助区间）"""
    import random
    d = json.loads(Path(scores).read_text(encoding="utf-8")); key = json.loads(Path(key_p).read_text(encoding="utf-8"))
    dirs = {}
    for b in Path(paper_p).read_text(encoding="utf-8").split("\n\n"):
        m = re.match(r"(\d+)\. \[(\S+)\]", b.strip())
        if m:
            dirs[m.group(1)] = m.group(2)
    N = [f"n{n}" for n in CHOICES]
    S = {n: {} for n in N}
    for q, rs in d["scores"].items():
        if q not in key or not rs or any(not r for r in rs) or any(len(r) != len(key[q]) for r in rs):
            continue
        for i, lab in enumerate(key[q]):
            v = [int(r[i]) for r in rs]
            for n in lab.split("+"):
                S[n][q] = (sum(x >= 2 for x in v) / len(v), sum(x == 3 for x in v) / len(v))
    qs = [q for q in S["n0"] if all(q in S[n] for n in N)]
    rnd = random.Random(1)
    L = [f"# {title}", "", f"有效题 {len(qs)}（只出几档译文不一样的句子），花费约 ${d.get('cost_usd', 0):.2f}。两位评分员平均。", "",
         "| 档 | 整句意思对 | 又对又地道 | 比前 2 句（意思对，95% 区间） |", "|---|---|---|---|"]
    for n in N:
        ok = 100 * sum(S[n][q][0] for q in qs) / max(1, len(qs)); g = 100 * sum(S[n][q][1] for q in qs) / max(1, len(qs))
        df = [S[n][q][0] - S["n2"][q][0] for q in qs]
        bs = sorted(sum(rnd.choices(df, k=len(df))) / len(df) for _ in range(2000)) if df else [0] * 2000
        L.append(f"| {n[1:]} 句 | {ok:.1f}% | {g:.1f}% | {100 * sum(df) / max(1, len(df)):+.1f} [{100 * bs[50]:+.1f}, {100 * bs[1949]:+.1f}] |")
    L += ["", "| 方向 | 题数 | " + " | ".join(f"{n[1:]} 句" for n in N) + " |", "|---|---|" + "---|" * len(N)]
    for dd in sorted(set(dirs.values())):
        qd = [q for q in qs if dirs.get(q) == dd]
        if qd:
            L.append(f"| {dd} | {len(qd)} | " + " | ".join(f"{100 * sum(S[n][q][0] for q in qd) / len(qd):.0f}%" for n in N) + " |")
    Path(out_md).write_text("\n".join(L) + "\n", encoding="utf-8")
    print("\n".join(L))


def merge(out, parts):
    """几个语言分开跑的 hyp.jsonl / timing.json 合成一份，再出卷子"""
    out = Path(out); out.mkdir(parents=True, exist_ok=True)
    rows, tm = [], {}
    for p in parts:
        p = Path(p)
        rows += (p / "hyp.jsonl").read_text(encoding="utf-8").splitlines()
        tm[p.name] = json.loads((p / "timing.json").read_text())
    (out / "hyp.jsonl").write_text("\n".join(rows) + "\n", encoding="utf-8")
    (out / "timing.json").write_text(json.dumps(tm, ensure_ascii=False, indent=1))
    make_paper(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("engine", choices=["vnx", "hy", "paper"])
    ap.add_argument("cli"); ap.add_argument("gguf"); ap.add_argument("out")
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--langs", default="en,ja,ko", help="只测这几种外语和中文的对话（混元慢，可只测 en）")
    import sys
    if len(sys.argv) == 3 and sys.argv[1] == "paper":   # 只重出卷子：context_turns.py paper <输出目录>
        return make_paper(Path(sys.argv[2]))
    if sys.argv[1:2] == ["merge"]:   # context_turns.py merge <输出目录> <分语言目录>…
        return merge(sys.argv[2], sys.argv[3:])
    if sys.argv[1:2] == ["report"]:   # context_turns.py report 打分.json 答案表.json 卷子.txt 报告.md 标题
        return report(*sys.argv[2:7])
    a = ap.parse_args()
    out = Path(a.out); out.mkdir(parents=True, exist_ok=True)
    dls = [d for d in dialogues() if ({r["s"] for r in d} | {r["t"] for r in d}) - {"zh"} <= set(a.langs.split(","))]
    if a.engine == "hy":
        return run_hy(a, dls, out)
    res = {n: [[dict(r, hyp="") for r in d] for d in dls] for n in CHOICES}
    timing = defaultdict(lambda: [0.0, 0])
    load = min(run_vnx(a.cli, a.gguf, a.threads, "en", "zh", ["OK"])[1] for _ in range(3))   # 每次调用的加载开销，从批耗时里扣掉
    print("加载一次约", round(load), "毫秒")
    for n in CHOICES:
        for k in range(max(map(len, dls))):
            by = defaultdict(list)
            for di, d in enumerate(res[n]):
                if k < len(d):
                    by[(d[k]["s"], d[k]["t"])].append(di)
            for (s, t), dis in by.items():
                lines = []
                for di in dis:
                    src, pre = vnx_ctx(res[n][di][:k], s, n)
                    lines.append(f"{pre}\x1f{src}{res[n][di][k]['src']}" if pre else res[n][di][k]["src"])
                hyps, dt = run_vnx(a.cli, a.gguf, a.threads, s, t, lines)
                for di, h, ln in zip(dis, hyps, lines):
                    res[n][di][k].update(hyp=h, ctx_used=ln.count(MARK) // 2 if "\x1f" in ln else 0)
                timing[n][0] += max(0.0, dt - load); timing[n][1] += len(dis)
        print("前文", n, "句：每句", round(timing[n][0] / timing[n][1], 1), "毫秒（扣掉加载，按批平均）", flush=True)
    with open(out / "hyp.jsonl", "w", encoding="utf-8") as f:
        for di, d in enumerate(dls):
            for k, r in enumerate(d):
                f.write(json.dumps(dict(r, hyp={n: res[n][di][k]["hyp"] for n in CHOICES},
                                        used={n: res[n][di][k].get("ctx_used", 0) for n in CHOICES}), ensure_ascii=False) + "\n")
    (out / "timing.json").write_text(json.dumps({n: round(v[0] / v[1], 1) for n, v in timing.items()}, indent=1))
    make_paper(out)
    print("对话", len(dls), "段，句子", sum(map(len, dls)))


if __name__ == "__main__":
    main()
