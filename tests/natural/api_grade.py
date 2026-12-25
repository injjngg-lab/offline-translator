"""D-018E：用 API 给训完的翻译小模型盲评（R100★：先看整句意思对不对、看不看得懂，再看地道）。

读 ft_vnx_mt.py 写的 val_hyp.json 里 cat=natural 的对话题（tests/natural/dialogues.jsonl，带场景和前文），
每句四个译文：原版单句 base、微调单句 ft、原版带前两句 base_ctx、微调带前两句 ft_ctx。打乱成 A–D、不写来源，
按 tests/natural/README.md 的 0–3 分规则一段对话一次请求打分。只送普通对话，不送亲密台词。

密钥只从环境变量 ANTHROPIC_API_KEY 读，不写进日志。每次请求记下用量（spend.jsonl），
累计估算花费超过 --budget 美元、或接口报额度/权限错误就停，不重试。

用法：python3 tests/natural/api_grade.py val_hyp.json 输出目录 [--model claude-sonnet-5-6] [--budget 5]
"""
import argparse
import json
import os
import random
import re
import sys
import time
import urllib.error
import urllib.request
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
SYS = ["base", "ft", "base_ctx", "ft_ctx"]
NAME = {"base": "原版 单句", "ft": "微调 单句", "base_ctx": "原版 带前两句", "ft_ctx": "微调 带前两句"}
# 每百万词元美元，粗估用（偏高估）：入 / 出
PRICE = {"claude-sonnet-5-6": (3.0, 15.0), "claude-opus-5-5": (15.0, 75.0), "claude-haiku-5-5": (1.0, 5.0)}

RULES = """先看整句意思对不对、人看不看得懂，过了才比自然、通畅、地道。每个词都对、连起来意思不对，算翻错。
3 分：整句意思对，像母语者当面会说的话。
2 分：整句意思对、看得懂，但生硬、书面或别扭；细节有小偏差但听的人不会误解。
1 分：逐词都有来历，连起来整句意思错或看不懂（直译造成的错）。
0 分：其他翻错：漏要紧内容、编造、数字/否定/人称弄反、没翻。"""   # 同 tests/natural/README.md（PR 173）


def ask(key, model, prompt):
    body = json.dumps({"model": model, "max_tokens": 4000, "messages": [{"role": "user", "content": prompt}]}).encode()
    req = urllib.request.Request("https://api.anthropic.com/v1/messages", data=body, headers={
        "x-api-key": key, "anthropic-version": "2023-06-01", "content-type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        return json.loads(r.read())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("hyp")
    ap.add_argument("out")
    ap.add_argument("--model", default="claude-sonnet-5-6")
    ap.add_argument("--budget", type=float, default=5.0)
    a = ap.parse_args()
    key = os.environ.get("ANTHROPIC_API_KEY", "")
    if not key:
        print("没有 ANTHROPIC_API_KEY，跳过打分")
        return 0
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    rows = [r for r in json.loads(Path(a.hyp).read_text(encoding="utf-8"))["val"] if r.get("cat") == "natural"]
    scene = {json.loads(l)["dlg"]: json.loads(l).get("scene", "") for l in (HERE / "dialogues.jsonl").read_text(encoding="utf-8").splitlines() if l.strip()}
    dl = defaultdict(list)
    for r in rows:
        dl[r["dlg"]].append(r)
    pin, pout = PRICE.get(a.model, (15.0, 75.0))
    spent, grades, keymap = 0.0, {}, {}
    rng = random.Random(7)
    spend = open(out / "spend.jsonl", "a")
    for d, rs in sorted(dl.items()):
        rs.sort(key=lambda r: r["n"])
        lines = [f"场景：{scene.get(d, '')}", "两人轮流说，下面按顺序列出每句原文和几个候选译文（来源不告诉你）。"]
        for r in rs:
            sy = [s for s in SYS if r.get(s) is not None]
            rng.shuffle(sy)
            keymap[r["id"]] = {chr(65 + i): s for i, s in enumerate(sy)}
            lines.append(f"\n[{r['id']}] {r['s']}→{r['t']} 原文：{r['src']}")
            lines += [f"  {chr(65 + i)}. {r.get(s) or '（空）'}" for i, s in enumerate(sy)]
        prompt = ("你是严格的翻译评审。按下面的规则给每个候选译文打 0–3 分，必须结合前文和场景判断。\n\n" + RULES +
                  "\n\n" + "\n".join(lines) +
                  '\n\n只输出一个 JSON 对象，不要别的文字：{"句子编号": {"A": 分, "B": 分, …}, …}')
        if spent > a.budget:
            print(f"估算花费 {spent:.2f} 美元超过上限 {a.budget}，停")
            break
        try:
            res = ask(key, a.model, prompt)
        except urllib.error.HTTPError as e:
            print("接口报错，停：", e.code, e.read()[:300].decode("utf-8", "replace"))
            break
        u = res.get("usage", {})
        cost = u.get("input_tokens", 0) / 1e6 * pin + u.get("output_tokens", 0) / 1e6 * pout
        spent += cost
        spend.write(json.dumps({"t": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "model": a.model, "dlg": d,
                                "in": u.get("input_tokens"), "out": u.get("output_tokens"), "usd_est": round(cost, 4)}) + "\n")
        text = "".join(c.get("text", "") for c in res.get("content", []))
        m = re.search(r"\{.*\}", text, re.S)
        try:
            grades.update(json.loads(m.group(0)))
        except (AttributeError, ValueError):
            print("这段解析不了，跳过：", d)
    (out / "grades.json").write_text(json.dumps(grades, ensure_ascii=False, indent=0), encoding="utf-8")
    (out / "key.json").write_text(json.dumps(keymap, ensure_ascii=False, indent=0), encoding="utf-8")
    tot = defaultdict(lambda: [0, 0, 0, 0])   # 句数、意思对、地道、直译错
    dirs = {r["id"]: f"{r['s']}-{r['t']}" for r in rows}
    for sid, g in grades.items():
        for letter, sc in g.items():
            s = keymap.get(sid, {}).get(letter)
            if s is None or not isinstance(sc, (int, float)):
                continue
            for k in (("全部", s), (dirs.get(sid, "?"), s)):
                t = tot[k]
                t[0] += 1
                t[1] += sc >= 2
                t[2] += sc >= 3
                t[3] += sc == 1
    md = [f"# 翻译小模型盲评（API 打分，{a.model}，估算花费 {spent:.2f} 美元）", "",
          "规则见 tests/natural/README.md：先看整句意思对（2、3 分），再看又对又地道（3 分）；1 分是逐词直译造成的错。", "",
          "| 范围 | 译文 | 句数 | 整句意思对 | 又对又地道 | 直译错 |", "|---|---|---|---|---|---|"]
    for (scope, s), t in sorted(tot.items()):
        n = max(1, t[0])
        md.append(f"| {scope} | {NAME[s]} | {t[0]} | {100 * t[1] / n:.0f}% | {100 * t[2] / n:.0f}% | {100 * t[3] / n:.0f}% |")
    (out / "score.md").write_text("\n".join(md) + "\n", encoding="utf-8")
    print("\n".join(md))
    return 0


if __name__ == "__main__":
    sys.exit(main())
