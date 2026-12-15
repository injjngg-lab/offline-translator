"""中文 ↔ 英/日/泰/老挝/印地 文本翻译基准（人工参考译文，两个方向都测）。

为什么要有：整链路测试里“中→外”有人工参考的真人句每语只有 36–62 句（roadmap T1），而产品重心是 X↔中。
FLEURS 是多语平行的（同一个 id 在各语言里是同一句话的人工译文），所以中文句子在每种外语里都有人工参考。

数据：google/fleurs 测试集的 raw_transcription（CI 从 Hugging Face 下 parquet，只读文字列）。
每个外语取和中文共有的 id，固定种子抽 N 句；X→中 和 中→X 用同一批 id。

子命令：
  fetch  --out data.jsonl [--n 300]                     下载并配对 → 每行 {id, lang, zh, x}
  gen    --data data.jsonl --cli mt_cli --model m.gguf --cfg 名字 --dirs en2zh,zh2en,... --out out.jsonl [--n 300]
         提示词与 App 一致（prompts.base；不带术语表/成人引导，FLEURS 是新闻百科句）。环境变量 MT_TEMP=0 = 贪心。
  score  --out-md r.md --out-json s.json --hist h.jsonl out1.jsonl ...   COMET（wmt22-comet-da）+ chrF + 每句耗时
"""
import argparse
import collections
import json
import os
import random
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "adult_dialogue"))
sys.path.insert(0, str(HERE.parent / "speech_e2e"))

FLEURS = {"zh": "cmn_hans_cn", "en": "en_us", "ja": "ja_jp", "th": "th_th", "lo": "lo_la", "hi": "hi_in",
          "vi": "vi_vn", "ko": "ko_kr", "ms": "ms_my"}
LANGS_DEFAULT = ["en", "ja", "th", "lo", "hi"]
NAMES = {"zh": "中", "en": "英", "ja": "日", "th": "泰", "lo": "老挝", "hi": "印地", "vi": "越", "ko": "韩", "ms": "马来"}


def read_jsonl(p):
    return [json.loads(l) for l in Path(p).read_text("utf-8").splitlines() if l.strip()]


# ---------------------------------------------------------------- fetch
def fleurs_text(cfg, cache: Path):
    """一个 FLEURS 语言测试集：id → 原文（raw_transcription，同一 id 多个录音只取一次）"""
    import pyarrow.parquet as pq
    import urllib.request
    api = f"https://huggingface.co/api/datasets/google/fleurs/parquet/{cfg}/test"
    try:
        urls = json.loads(urllib.request.urlopen(api, timeout=60).read())
    except Exception as e:  # noqa
        print(f"  {cfg} 列分片失败（{e}），只用 0.parquet", flush=True)
        urls = [api + "/0.parquet"]
    out = {}
    for i, u in enumerate(urls):
        p = cache / f"{cfg}-{i}.parquet"
        if not p.exists():
            subprocess.run(["curl", "-fsSL", "--retry", "4", "-o", str(p), u], check=True)
        for r in pq.read_table(p, columns=["id", "raw_transcription"]).to_pylist():
            out.setdefault(int(r["id"]), r["raw_transcription"].strip())
        p.unlink()   # parquet 带录音，很大；读完就删
    print(f"  {cfg}: {len(out)} 句", flush=True)
    return out


def cmd_fetch(a):
    cache = Path(a.cache)
    cache.mkdir(parents=True, exist_ok=True)
    zh = fleurs_text(FLEURS["zh"], cache)
    rows = []
    for lang in a.langs.split(","):
        x = fleurs_text(FLEURS[lang], cache)
        ids = sorted(set(zh) & set(x))
        random.Random(20261215).shuffle(ids)
        for i in ids:
            rows.append(dict(id=i, lang=lang, zh=zh[i], x=x[i]))
        print(f"  中↔{NAMES[lang]}：共有 {len(ids)} 句", flush=True)
    with open(a.out, "w", encoding="utf-8") as fo:
        for r in rows:
            fo.write(json.dumps(r, ensure_ascii=False) + "\n")


# ---------------------------------------------------------------- gen
def parse_dir(d):
    s, t = d.split("2")
    return s, t


def cmd_gen(a):
    import prompts
    from e2e_bench import run_cli  # noqa
    data = read_jsonl(a.data)
    by = collections.defaultdict(list)
    for r in data:
        by[r["lang"]].append(r)
    jobs, meta = [], []
    for d in a.dirs.split(","):
        s, t = parse_dir(d)
        x = t if s == "zh" else s
        for r in by[x][:a.n]:
            src, ref = (r["zh"], r["x"]) if s == "zh" else (r["x"], r["zh"])
            jobs.append(prompts.base(src, s, t))
            meta.append(dict(id=r["id"], dir=d, src=src, ref=ref))
    print(f"== {a.cfg}：{len(jobs)} 句（{a.dirs}）", flush=True)
    t0 = time.time()

    class A:  # run_cli 要的参数
        mt_cli, model, threads = a.cli, a.model, a.threads
    outs = run_cli(A, [j.replace("\n", "\\n") for j in jobs])
    from eval import clean  # noqa
    with open(a.out, "w", encoding="utf-8") as fo:
        for m, o in zip(meta, outs):
            fo.write(json.dumps(dict(m, cfg=a.cfg, hyp=clean(o["out"]), ms=o["total_ms"], first_ms=o.get("first_ms"),
                                     n_gen=o.get("n_gen"), prefill_ms=o.get("prefill_ms"), decode_ms=o.get("decode_ms")),
                                ensure_ascii=False) + "\n")
    print(f"== {a.cfg} 完成，用时 {time.time() - t0:.0f}s", flush=True)


# ---------------------------------------------------------------- score
def cmd_score(a):
    from e2e_bench import chrf, comet_scores  # noqa
    rows = [r for f in a.inputs for r in read_jsonl(f)]
    sc = comet_scores([(r["src"], r["hyp"], r["ref"]) for r in rows]) if not a.no_comet else [None] * len(rows)
    for r, c in zip(rows, sc):
        r["comet"] = None if c is None else round(c, 2)
        r["chrf"] = round(chrf(r["hyp"], r["ref"]), 1)
    agg = collections.defaultdict(lambda: collections.defaultdict(list))
    for r in rows:
        g = agg[(r["cfg"], r["dir"])]
        for k in ("comet", "chrf", "ms", "n_gen", "decode_ms", "prefill_ms"):
            if r.get(k) is not None:
                g[k].append(r[k])
    summ = {}
    for (cfg, d), g in agg.items():
        summ.setdefault(cfg, {})[d] = {k: round(sum(v) / len(v), 2) for k, v in g.items() if v} | {"n": len(g["chrf"])}
        if g.get("decode_ms") and g.get("n_gen"):
            summ[cfg][d]["ms_per_tok"] = round(sum(g["decode_ms"]) / max(sum(g["n_gen"]), 1), 1)
    cfgs = sorted(summ)
    dirs = sorted({d for c in summ.values() for d in c}, key=lambda d: (d.startswith("zh"), d))
    lines = ["# 中文 ↔ 五语 文本翻译基准（FLEURS 人工参考）", "",
             "每格：COMET（chrF）· 每句平均耗时 ms。COMET = Unbabel/wmt22-comet-da，参考是 FLEURS 同一 id 的人工译文。", "",
             "| 方向 | " + " | ".join(cfgs) + " |", "|---|" + "---|" * len(cfgs)]
    for d in dirs:
        s, t = parse_dir(d)
        cells = []
        for c in cfgs:
            v = summ[c].get(d)
            cells.append("" if not v else f"{v.get('comet', '-')}（{v['chrf']}）· {v.get('ms', 0):.0f}")
        lines.append(f"| {NAMES[s]}→{NAMES[t]}（{summ[cfgs[0]].get(d, {}).get('n', '')} 句） | " + " | ".join(cells) + " |")
    for part, pred in [("外→中 平均", lambda d: d.endswith("2zh")), ("中→外 平均", lambda d: d.startswith("zh2"))]:
        cells = []
        for c in cfgs:
            vs = [summ[c][d] for d in summ[c] if pred(d)]
            if vs and all(v.get("comet") is not None for v in vs):
                cells.append(f"**{sum(v['comet'] for v in vs) / len(vs):.2f}** · {sum(v.get('ms', 0) for v in vs) / len(vs):.0f}")
            else:
                cells.append("")
        lines.append(f"| {part} | " + " | ".join(cells) + " |")
    lines += ["", "<details><summary>每个方向最差的 5 句（第一个配置）</summary>", ""]
    for d in dirs:
        rs = sorted([r for r in rows if r["cfg"] == cfgs[0] and r["dir"] == d], key=lambda r: r["comet"] if r["comet"] is not None else r["chrf"])[:5]
        lines.append(f"**{d}**")
        for r in rs:
            lines.append(f"- {r['comet']}：{r['src'][:120]} → {r['hyp'][:120]}（参考：{r['ref'][:120]}）")
    lines.append("</details>")
    Path(a.out_md).write_text("\n".join(lines) + "\n", "utf-8")
    Path(a.out_json).write_text(json.dumps(summ, ensure_ascii=False, indent=1), "utf-8")
    if a.hist:   # 逐条留档：每句每个配置一行（项目规矩：每条用例每轮结果都记下来）
        with open(a.hist, "w", encoding="utf-8") as fo:
            for r in rows:
                fo.write(json.dumps({k: r.get(k) for k in ("cfg", "dir", "id", "comet", "chrf", "ms", "hyp")}, ensure_ascii=False) + "\n")
    print("\n".join(lines[:len(dirs) + 10]))


def main():
    p = argparse.ArgumentParser()
    sp = p.add_subparsers(dest="cmd", required=True)
    f = sp.add_parser("fetch")
    f.add_argument("--out", required=True)
    f.add_argument("--langs", default=",".join(LANGS_DEFAULT))
    f.add_argument("--cache", default="fleurs-cache")
    g = sp.add_parser("gen")
    g.add_argument("--data", required=True)
    g.add_argument("--cli", required=True)
    g.add_argument("--model", required=True)
    g.add_argument("--cfg", required=True)
    g.add_argument("--dirs", required=True)
    g.add_argument("--out", required=True)
    g.add_argument("--n", type=int, default=300)
    g.add_argument("--threads", type=int, default=os.cpu_count() or 4)
    s = sp.add_parser("score")
    s.add_argument("--out-md", required=True)
    s.add_argument("--out-json", required=True)
    s.add_argument("--hist")
    s.add_argument("--no-comet", action="store_true")
    s.add_argument("inputs", nargs="+")
    a = p.parse_args()
    {"fetch": cmd_fetch, "gen": cmd_gen, "score": cmd_score}[a.cmd](a)


if __name__ == "__main__":
    main()
