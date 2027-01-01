#!/usr/bin/env python3
"""用 Claude API 批量盲评译文（D-004N）：按 tests/natural/README.md 的 0～3 分打分，代替在对话里开子智能体（省线程用量）。

输入是盲评卷（每题“N. [方向]\\n原文：…\\na 译文\\nb 译文…”，可带“前文：”行），不含译文来自哪个系统。
两位“评分员”= 同一题独立问两次，第二次把选项倒过来排，打完再按原顺序还原，用来看一致率。
走批量接口（半价）。密钥只从环境变量 ANTHROPIC_API_KEY 读；额度不足就停，不重试。
用法：python3 api_judge.py 卷子.txt 输出.json [--raters 2] [--dry]
输出：{"1": ["3120", "3021"], ...}（每位评分员一个字符串，按卷面 a b c… 顺序）和花费记账。
"""
import argparse
import json
import re
import sys
import time
from pathlib import Path

MODEL = "claude-opus-5-6"
PRICE_IN, PRICE_OUT = 4.0 / 2, 20.0 / 2   # 美元/百万 token，批量半价
RULES = (Path(__file__).with_name("README.md")).read_text(encoding="utf-8").split("`context_cases.jsonl`")[0]

SYSTEM = ("你是严格的翻译评审，精通中文、英语、越南语、泰语、老挝语、日语、韩语。按下面的规则给每个译文打 0～3 分，"
          "只看译文让听的人理解成什么，不看用词是否和某个参考一样。\n\n" + RULES +
          "\n\n回答只写一行：按 a b c … 的顺序把每个译文的分数连写成一串数字（例如 3120），不要写别的。")


def items(path):
    for b in re.split(r"\n(?=\d+\. \[)", Path(path).read_text(encoding="utf-8").strip()):
        n = re.match(r"(\d+)\.", b)[1]
        head = [ln for ln in b.splitlines() if not re.match(r"^[a-z] ", ln)]
        opts = re.findall(r"^([a-z]) (.*)$", b, re.M)
        yield n, "\n".join(head), [t for _, t in opts]


def prompt(head, opts):
    return head + "\n" + "\n".join(f"{'abcdefgh'[i]} {t}" for i, t in enumerate(opts))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("paper"); ap.add_argument("out")
    ap.add_argument("--raters", type=int, default=2); ap.add_argument("--dry", action="store_true")
    ap.add_argument("--max-usd", type=float, default=0, help="预计花费超过这个数就不提交（0 = 不限）")
    a = ap.parse_args()
    import anthropic
    from anthropic.types.message_create_params import MessageCreateParamsNonStreaming
    from anthropic.types.messages.batch_create_params import Request
    its = list(items(a.paper))
    reqs = []
    for n, head, opts in its:
        for r in range(a.raters):
            o = opts if r % 2 == 0 else opts[::-1]
            reqs.append(Request(custom_id=f"{n}-{r}", params=MessageCreateParamsNonStreaming(
                model=MODEL, max_tokens=4000, system=SYSTEM, output_config={"effort": "low"},
                messages=[{"role": "user", "content": prompt(head, o)}])))
    est_in = sum(len(SYSTEM) + len(r["params"]["messages"][0]["content"]) for r in reqs) / 1.5   # 中文约 1.5 字/token，粗估
    est = est_in * PRICE_IN / 1e6 + len(reqs) * 600 * PRICE_OUT / 1e6
    print(f"{len(its)} 题 × {a.raters} 位 = {len(reqs)} 次，预计约 ${est:.2f}（模型 {MODEL}，批量半价）")
    if a.dry:
        return
    if a.max_usd and est > a.max_usd:
        sys.exit(f"预计 ${est:.2f} 超过上限 ${a.max_usd:.2f}，不提交")
    import os
    k = os.environ.get("ANTHROPIC_API_KEY", "")
    # 只报密钥的类型，不打印内容：控制台 API 密钥以 sk-ant-api 开头；sk-ant-oat 是订阅登录令牌，不能当 API 密钥用
    kind = "api" if k.strip().startswith("sk-ant-api") else "oat" if k.strip().startswith("sk-ant-oat") else "其他"
    print(f"密钥类型 {kind}，长度 {len(k)}，首尾有空白 {k != k.strip()}")
    client = anthropic.Anthropic(api_key=k.strip())
    try:
        batch = client.messages.batches.create(requests=reqs)
    except (anthropic.BadRequestError, anthropic.AuthenticationError, anthropic.PermissionDeniedError) as e:
        sys.exit(f"提交被拒，不重试：{e.message}")
    while True:
        b = client.messages.batches.retrieve(batch.id)
        if b.processing_status == "ended":
            break
        time.sleep(30)
    got, tin, tout, bad = {}, 0, 0, 0
    for res in client.messages.batches.results(batch.id):
        n, r = res.custom_id.rsplit("-", 1)
        if res.result.type != "succeeded":
            bad += 1
            continue
        msg = res.result.message
        tin += msg.usage.input_tokens; tout += msg.usage.output_tokens
        text = "".join(c.text for c in msg.content if c.type == "text")
        k = len(next(o for m, _, o in its if m == n))
        digits = re.findall(r"[0-3]", text.strip().splitlines()[-1] if text.strip() else "")
        if msg.stop_reason != "end_turn" or len(digits) != k:
            bad += 1
            continue
        s = "".join(digits)
        got.setdefault(n, [None] * a.raters)[int(r)] = s if int(r) % 2 == 0 else s[::-1]
    cost = tin * PRICE_IN / 1e6 + tout * PRICE_OUT / 1e6
    out = {"scores": got, "model": MODEL, "batch": batch.id, "input_tokens": tin, "output_tokens": tout,
           "cost_usd": round(cost, 4), "failed": bad}
    Path(a.out).write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"完成 {len(got)} 题，失败 {bad} 次；输入 {tin} / 输出 {tout} token，实际约 ${cost:.3f}")


if __name__ == "__main__":
    main()
