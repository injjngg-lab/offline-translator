#!/usr/bin/env python3
"""老挝语对话题：带不带前文、前文怎么带，对整句意思的影响（D-001LO 扩大量）。

题目：tests/speech_e2e/scripts/lo.jsonl 的 449 句（按 dlg 分段，每句有老挝文和中文两边），两个方向都翻。
系统写成 “引擎:方向:带几句前文”：
  mi:lo-zh:0   MiLMMT 不带前文（App 现在的做法）
  mi:lo-zh:2   MiLMMT 带前 2 句，写成同一个提示词里接着往下翻的几对“原文/译文”（前文的译文用模型自己刚翻的）
  hy:lo-zh:5   混元 1.8B 带前 5 句（官方上下文模板，同 OfflineTranslator.buildPrompt）
用法：lao_dialogue_ctx.py <mt_cli> <模型.gguf> <输出.json> <系统,系统…> [--threads N]   可续跑
"""
import argparse
import json
import os
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/adult_dialogue"))
import prompts  # noqa: E402

HYN = {"zh": "中文", "lo": "老挝语"}


class Cli:
    def __init__(self, cli, model, threads):
        self.p = subprocess.Popen([cli, model, str(threads)], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                  text=True, errors="replace", env=dict(os.environ, MT_TEMP="0", MT_MAX_TOKENS="400"))

    def __call__(self, prompt):
        self.p.stdin.write(prompt.replace("\n", "\\n") + "\n")
        self.p.stdin.flush()
        while True:
            ln = self.p.stdout.readline()
            if not ln:
                raise RuntimeError("mt_cli 退出了")
            if ln.startswith('{"out"'):
                r = json.loads(ln)
                return r["out"].strip(), r.get("total_ms", 0)


def mil(text, s, t, hist, adult=False):
    base = prompts.milmmt_prompt(text, s, t, adult=adult)   # D-002LO：亲密段和 App 一样换进成人词表译法
    if not hist:
        return base
    sn, tn = prompts.milmmt_name(s), prompts.milmmt_name(t)
    head, tail = base.split("\n", 1)
    return head + "\n" + "".join(f"{sn}: {a}\n{tn}: {b}\n" for a, b in hist) + tail


def hy(text, s, t, hist, adult=False):
    if not hist:
        return f"将以下文本翻译为{HYN[t]}，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    return "\n".join(a for a, _ in hist) + f"\n参考上面的信息，把下面的文本翻译成{HYN[t]}，注意不需要翻译上文，也不要额外解释：\n{text}"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cli"); ap.add_argument("gguf"); ap.add_argument("out"); ap.add_argument("systems")
    ap.add_argument("--threads", type=int, default=4)
    a = ap.parse_args()
    dlgs = {}
    for ln in (ROOT / "tests/speech_e2e/scripts/lo.jsonl").read_text(encoding="utf-8").splitlines():
        if ln.strip():
            r = json.loads(ln)
            dlgs.setdefault(r["dlg"], []).append(r)
    res = json.load(open(a.out, encoding="utf-8")) if os.path.exists(a.out) else {}
    for name in a.systems.split(","):
        eng, d, n = name.split(":")
        n = int(n)
        s, t = d.split("-")
        cli = Cli(a.cli, a.gguf, a.threads)
        build = mil if eng == "mi" else hy
        got = res.setdefault(name, {})
        for did, rs in dlgs.items():
            if all(r["id"] in got for r in rs):
                continue
            hist = []
            for r in rs:
                src = r["text"] if s == "lo" else r["zh"]
                out, ms = cli(build(src, s, t, hist[-n:] if n else [], adult=r.get("cat") == "intimate"))
                out = out.split("\n")[0].strip()
                got[r["id"]] = dict(out=out, ms=ms)
                hist.append((src, out))
            json.dump(res, open(a.out, "w", encoding="utf-8"), ensure_ascii=False)
            print(name, did, len(got), flush=True)
        cli.p.kill()


if __name__ == "__main__":
    main()
