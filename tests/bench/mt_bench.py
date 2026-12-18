"""离线翻译模型对比：用 FLEURS（FLoRes 句子，人工翻译参考）5 种语言之间 20 个方向，每方向 N 句。
指标：chrF（字符重合度）和 COMET（wmt22-comet-da，接近人工评分），以及每句耗时。提示词与 App 相同。

用法：
  生成：python3 mt_bench.py gen mt_cli路径 线程数 输出.json 名称 模型.gguf
  评分：python3 mt_bench.py score 报告.md 结果1.json [结果2.json ...]
"""
import json
import os
import subprocess
import sys
import time
from pathlib import Path

import fsspec
import pyarrow.parquet as pq
import sacrebleu

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "host"))
from mt_test import LANGS  # noqa: E402
# 新语言（只在评测里用；mt_test.LANGS 是同一个字典，App 同款提示词会用到这些名字）
LANGS.update({"hi": ("印地语", "Hindi"), "ms": ("马来语", "Malay"), "lo": ("老挝语", "Lao")})
sys.path.insert(0, str(Path(__file__).resolve().parent))
from prompts import build_prompt  # noqa: E402  默认与 App 相同，PROMPT 环境变量可换

N = int(os.environ.get("N", "15"))
CFG = {"zh": "cmn_hans_cn", "en": "en_us", "ja": "ja_jp", "vi": "vi_vn", "th": "th_th", "ko": "ko_kr",
       "hi": "hi_in", "ms": "ms_my", "lo": "lo_la"}
CFG = {k: v for k, v in CFG.items() if k in os.environ.get("MT_LANGS", "zh,en,ja,vi,th,ko").split(",")}


def load_text():
    per = {}
    for lang, cfg in CFG.items():
        url = f"https://huggingface.co/api/datasets/google/fleurs/parquet/{cfg}/test/0.parquet"
        with fsspec.open(url, "rb", block_size=8 << 20) as f:
            t = pq.read_table(f, columns=["id", "raw_transcription"]).to_pylist()
        per[lang] = {}
        for r in t:
            per[lang].setdefault(r["id"], r["raw_transcription"].strip())
    common = sorted(set.intersection(*(set(v) for v in per.values())))[:N]
    print("共同句子数", len(common), flush=True)
    return {lang: [per[lang][i] for i in common] for lang in CFG}


def run(cli, threads, model, prompts):
    lines = [p.replace("\n", "\\n") for p in prompts]
    proc = subprocess.run([cli, model, threads], input="\n".join(lines) + "\n", capture_output=True, text=True,
                          encoding="utf-8", errors="replace", timeout=6 * 3600)
    if proc.returncode != 0:
        print(proc.stderr[-3000:])
        raise SystemExit("mt_cli 失败")
    outs = [json.loads(l) for l in proc.stdout.splitlines() if l.startswith("{")]
    return outs[0]["load_ms"], outs[1:]


PAIRS = [(a, b) for a in CFG for b in CFG if a != b]
# NEW_LANGS=hi,ms,lo：只测新语言与其他语言之间的方向（不测老语言之间）
_NEW = [x for x in os.environ.get("NEW_LANGS", "").split(",") if x]
if _NEW:
    PAIRS = [(a, b) for a, b in PAIRS if (a in _NEW) != (b in _NEW)]


def gen(cli, threads, out, name, model):
    data = load_text()
    jobs = [(a, b, i) for a, b in PAIRS for i in range(len(data[a]))]
    prompts = [build_prompt(data[a][i], a, b) for a, b, i in jobs]
    t = time.time()
    load_ms, outs = run(cli, threads, model, prompts)
    stats = dict(load=load_ms / 1000, per=sum(o["total_ms"] for o in outs) / len(outs) / 1000,
                 first=sum(o["first_ms"] for o in outs) / len(outs) / 1000, wall=time.time() - t)
    print(name, stats, flush=True)
    Path(out).write_text(json.dumps(dict(name=name, data=data, jobs=jobs, hyps=[o["out"].strip() for o in outs],
                                         stats=stats), ensure_ascii=False), encoding="utf-8")


def score(report, files):
    res = [json.loads(Path(f).read_text(encoding="utf-8")) for f in files]
    data, jobs = res[0]["data"], [tuple(j) for j in res[0]["jobs"]]
    hyps = {r["name"]: r["hyps"] for r in res}
    stats = {r["name"]: r["stats"] for r in res}
    MODELS = hyps
    REPORT = Path(report)
    pairs = PAIRS
    from comet import download_model, load_from_checkpoint
    cm = load_from_checkpoint(download_model("Unbabel/wmt22-comet-da"))
    comet = {}
    for name in MODELS:
        d = [{"src": data[a][i], "mt": h, "ref": data[b][i]} for (a, b, i), h in zip(jobs, hyps[name])]
        comet[name] = cm.predict(d, batch_size=32, gpus=0, progress_bar=False).scores

    names = list(MODELS)
    lines = [f"# 离线翻译对比（FLEURS/FLoRes 人工参考译文，{len(pairs)} 个方向 × {N} 句，CI 电脑 2 线程，每个模型单独一台）", "",
             "chrF 和 COMET 越高越好（COMET 满分 100，85 以上算很好）。耗时是每句平均。", "",
             "| 模型 | 平均 COMET | 平均 chrF | 每句耗时 | 首字延迟 | 加载 |", "|---|---|---|---|---|---|"]
    per_dir = {}
    for name in names:
        cs, ch = [], []
        for (a, b) in pairs:
            idx = [k for k, (x, y, _) in enumerate(jobs) if (x, y) == (a, b)]
            c = sum(comet[name][k] for k in idx) / len(idx) * 100
            f = sacrebleu.corpus_chrf([hyps[name][k] for k in idx], [[data[b][jobs[k][2]] for k in idx]]).score
            per_dir[(name, a, b)] = (c, f)
            cs.append(c)
            ch.append(f)
        s = stats[name]
        lines.append(f"| {name} | {sum(cs)/len(cs):.1f} | {sum(ch)/len(ch):.1f} | {s['per']:.2f}s | {s['first']:.2f}s | {s['load']:.1f}s |")
    lines += ["", "## 各方向 COMET / chrF", "", "| 方向 | " + " | ".join(names) + " |", "|---" * (len(names) + 1) + "|"]
    for a, b in pairs:
        lines.append(f"| {a}→{b} | " + " | ".join(f"{per_dir[(n, a, b)][0]:.1f} / {per_dir[(n, a, b)][1]:.1f}" for n in names) + " |")
    lines += ["", "## 示例（每方向第 1 句）", ""]
    for a, b in pairs:
        k = next(k for k, (x, y, i) in enumerate(jobs) if (x, y, i) == (a, b, 0))
        lines.append(f"**{a}→{b}** 原文：{data[a][0]}")
        lines.append(f"- 参考：{data[b][0]}")
        for n in names:
            lines.append(f"- {n}：{hyps[n][k]}")
        lines.append("")
    REPORT.write_text("\n".join(lines), encoding="utf-8")
    print("\n".join(lines))


if sys.argv[1] == "gen":
    gen(*sys.argv[2:7])
else:
    score(sys.argv[2], sys.argv[3:])
