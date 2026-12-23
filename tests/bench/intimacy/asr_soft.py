#!/usr/bin/env python3
"""D-017：给识别结果训练句加软标签 y_soft（老师分）。

做法（参考 ASR 鲁棒分类里“干净文本当老师、识别结果当学生”的一致性/蒸馏思路，arXiv 2405.15097、2205.11008）：
每条识别结果（<语言>.pairs.jsonl，id = 台词 id@条件）找回同一句的干净原文和同一段对话里同样多句的干净上文，
用现用打分模型（老师，默认 pair3）在 App 同一份推理代码（intimacy_cli）上打原始分，y_soft = sigmoid(原始分)。
训练时 finetune.py --asr-soft 用 y_soft 代替 0/1：学生学“听歪了也打出和原文一样的分”，不再把所有识别结果硬推到 0/1
（D-014 的 asr3–asr5 那样整体分数漂高、字幕流误触发每十万句 26–98）。

用法：python3 tests/bench/intimacy/asr_soft.py --lang en --cli build-host/intimacy_cli --model intimacy-ft-q8_0.gguf --head head.json
      （head.json 取 app/src/main/assets/intimacy/ft-meta.json 顶层 head；原地改写 corpus/asr/<语言>.pairs.jsonl，只加 y_soft/t_raw，不动 y）
"""
import argparse
import json
import math
import subprocess
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", default="en")
    ap.add_argument("--cli", required=True)
    ap.add_argument("--model", required=True)
    ap.add_argument("--head", required=True)
    ap.add_argument("--threads", default="2")
    a = ap.parse_args()
    ref, dl = {}, defaultdict(list)
    for d in ("scripts", "scripts_train"):
        p = ROOT / "tests" / "speech_e2e" / d / f"{a.lang}.jsonl"
        if p.exists():
            for line in p.open(encoding="utf-8"):
                x = json.loads(line)
                ref[x["id"]] = x
                dl[x["dlg"]].append(x["id"])
    pos = {i: (k, n) for k, v in dl.items() for n, i in enumerate(v)}
    path = ROOT / "tests" / "bench" / "intimacy" / "corpus" / "asr" / f"{a.lang}.pairs.jsonl"
    items = [json.loads(l) for l in path.open(encoding="utf-8") if l.strip()]
    keys = []
    for it in items:
        rid = it["id"].split("@")[0]
        k, n = pos[rid]
        ctx = tuple(ref[c]["text"] for c in dl[k][max(0, n - len(it["ctx"])):n])  # 和识别结果带一样多句上文
        keys.append((ref[rid]["text"], ctx))
    uniq = list(dict.fromkeys(keys))
    inp = "".join("\t".join((t,) + c).replace("\n", " ") + "\n" for t, c in uniq)
    out = subprocess.run([a.cli, a.model, a.head, a.threads], input=inp, capture_output=True, text=True, check=True).stdout
    raws = [float(x) for x in out.splitlines()[1:] if x.strip()]
    assert len(raws) == len(uniq), (len(raws), len(uniq))
    score = dict(zip(uniq, raws))
    with path.open("w", encoding="utf-8") as f:
        for it, k in zip(items, keys):
            r = score[k]
            it["y_soft"] = round(1 / (1 + math.exp(-r)), 4)
            it["t_raw"] = round(r, 4)
            f.write(json.dumps(it, ensure_ascii=False) + "\n")
    print(f"{a.lang}：{len(items)} 条、{len(uniq)} 句原文打了老师分")


if __name__ == "__main__":
    main()
