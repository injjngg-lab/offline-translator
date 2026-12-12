"""离线翻译模型对比：用 FLEURS（FLoRes 句子，人工翻译参考）5 种语言之间 20 个方向，每方向 N 句。
指标：chrF（字符重合度）和 COMET（wmt22-comet-da，接近人工评分），以及每句耗时。提示词与 App 相同。

用法：python3 mt_bench.py mt_cli路径 线程数 报告.md 名称=模型.gguf [名称=模型.gguf ...]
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
from mt_test import LANGS, build_prompt  # noqa: E402  与 App 相同的提示词

CLI, THREADS, REPORT = sys.argv[1], sys.argv[2], Path(sys.argv[3])
MODELS = dict(a.split("=", 1) for a in sys.argv[4:])
N = int(os.environ.get("N", "15"))
CFG = {"zh": "cmn_hans_cn", "en": "en_us", "ja": "ja_jp", "vi": "vi_vn", "th": "th_th"}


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


def run(model, prompts):
    lines = [p.replace("\n", "\\n") for p in prompts]
    proc = subprocess.run([CLI, model, THREADS], input="\n".join(lines) + "\n", capture_output=True, text=True,
                          timeout=7200)
    if proc.returncode != 0:
        print(proc.stderr[-3000:])
        raise SystemExit("mt_cli 失败")
    outs = [json.loads(l) for l in proc.stdout.splitlines() if l.startswith("{")]
    return outs[0]["load_ms"], outs[1:]


def main():
    data = load_text()
    pairs = [(a, b) for a in LANGS for b in LANGS if a != b]
    jobs = [(a, b, i) for a, b in pairs for i in range(len(data[a]))]
    prompts = [build_prompt(data[a][i], a, b) for a, b, i in jobs]
    hyps, stats = {}, {}
    for name, path in MODELS.items():
        t = time.time()
        load_ms, outs = run(path, prompts)
        hyps[name] = [o["out"].strip() for o in outs]
        stats[name] = dict(load=load_ms / 1000, per=sum(o["total_ms"] for o in outs) / len(outs) / 1000,
                           first=sum(o["first_ms"] for o in outs) / len(outs) / 1000, wall=time.time() - t)
        print(name, stats[name], flush=True)

    from comet import download_model, load_from_checkpoint
    cm = load_from_checkpoint(download_model("Unbabel/wmt22-comet-da"))
    comet = {}
    for name in MODELS:
        d = [{"src": data[a][i], "mt": h, "ref": data[b][i]} for (a, b, i), h in zip(jobs, hyps[name])]
        comet[name] = cm.predict(d, batch_size=32, gpus=0, progress_bar=False).scores

    names = list(MODELS)
    lines = [f"# 离线翻译对比（FLEURS/FLoRes 人工参考译文，20 个方向 × {N} 句，CI 电脑 {THREADS} 线程）", "",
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


main()
