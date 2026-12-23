#!/usr/bin/env python3
"""把解开的诊断包整理成一页报告（R71，D-001G）：设备与版本、闪退、每句话（方向/听到的/原文/译文/耗时/模型）、
各方向识别与翻译耗时中位数和慢的那 10%、出错、联网失败、模型切换。

用法：python3 tests/tools/diag_report.py 解开的目录 [> report.md]
"""
import json
import os
import statistics
import sys
import time
from collections import defaultdict


def pct(xs, q):
    xs = sorted(xs)
    if not xs:
        return None
    return xs[min(len(xs) - 1, int(round(q * (len(xs) - 1))))]


def fmt_t(ms):
    return time.strftime("%m-%d %H:%M:%S", time.localtime(ms / 1000))


def load_journal(d):
    out = []
    p = os.path.join(d, "journal.jsonl")
    if os.path.exists(p):
        for line in open(p, encoding="utf-8"):
            line = line.strip()
            if line:
                try:
                    out.append(json.loads(line))
                except ValueError:
                    pass
    return out


def report(d) -> str:
    L = []
    info = os.path.join(d, "info.txt")
    L.append("# 诊断报告\n")
    if os.path.exists(info):
        L.append("## 设备与版本\n```\n" + open(info, encoding="utf-8").read().strip() + "\n```\n")
    cr = os.path.join(d, "crashes.txt")
    if os.path.exists(cr):
        txt = open(cr, encoding="utf-8").read().strip()
        L.append("## 闪退记录（最近）\n```\n" + txt[-6000:] + "\n```\n")
    j = load_journal(d)
    turns = [e for e in j if e.get("kind") in ("turn", "text")]
    fails = [e for e in j if e.get("kind") == "fail"]
    online = [e for e in j if e.get("kind") == "online_fail"]
    models = [e for e in j if e.get("kind") == "model"]
    launches = [e for e in j if e.get("kind") == "launch"]
    L.append(f"## 概况\n句子 {len(turns)}，出错 {len(fails)}，联网失败 {len(online)}，模型切换 {len(models)}，启动 {len(launches)} 次\n")
    by = defaultdict(lambda: defaultdict(list))
    for e in turns:
        k = f"{e.get('from')}→{e.get('to')}"
        for f in ("asrMs", "mtMs", "firstMs", "queueMs"):
            if isinstance(e.get(f), (int, float)):
                by[k][f].append(e[f])
    if by:
        L.append("## 各方向耗时（毫秒：中位数 / 慢的 10%）\n")
        L.append("| 方向 | 句数 | 识别 | 翻译整句 | 翻译首字 | 排队 |\n|---|---|---|---|---|---|")
        for k, v in sorted(by.items()):
            def c(f):
                xs = v.get(f) or []
                return f"{int(statistics.median(xs))} / {int(pct(xs, 0.9))}" if xs else "—"
            n = max(len(x) for x in v.values())
            L.append(f"| {k} | {n} | {c('asrMs')} | {c('mtMs')} | {c('firstMs')} | {c('queueMs')} |")
        L.append("")
    if turns:
        L.append("## 每句话\n")
        for e in turns:
            head = f"**{fmt_t(e['t'])}** {e.get('side', '')} {e.get('from')}→{e.get('to')}"
            if e.get("tier"):
                head += f" {e['tier']}"
            if e.get("auto"):
                head += " 自动判断"
            L.append(head)
            if e.get("heard") and e.get("heard") != e.get("src"):
                L.append(f"- 识别原样：{e['heard']}")
            L.append(f"- 原文：{e.get('src', '')}")
            L.append(f"- 译文：{e.get('dst', '')}")
            if e.get("timing"):
                L.append(f"- 耗时：{e['timing']}")
            elif e.get("mtMs") is not None:
                L.append(f"- 翻译 {e['mtMs']} ms（{e.get('model')}）")
            if e.get("audio"):
                L.append(f"- 录音：audio/{e['audio']}（{e.get('audioSec', 0):.1f} 秒）")
            L.append("")
    sd = os.path.join(d, "screen")
    if os.path.isdir(sd):
        vids = sorted(n for n in os.listdir(sd) if n.endswith(".mp4"))
        if vids:
            L.append("## 对话页录屏\n")
            for n in vids:
                try:
                    t0 = int(n.split("-")[1].split(".")[0])
                    L.append(f"- screen/{n}：{fmt_t(t0)} 开始（和上面每句话的时间对照）")
                except (IndexError, ValueError):
                    L.append(f"- screen/{n}")
            L.append("")
    if fails:
        L.append("## 出错\n")
        for e in fails:
            L.append(f"- {fmt_t(e['t'])} 显示“{e.get('shown')}”；实际：{e.get('error')}  \n  {e.get('stack', '')}")
        L.append("")
    if online:
        L.append("## 联网失败\n")
        for e in online:
            L.append(f"- {fmt_t(e['t'])} {e.get('error')}")
        L.append("")
    if models:
        L.append("## 模型切换\n")
        for e in models:
            L.append(f"- {fmt_t(e['t'])} {e.get('which')}：{e.get('desc')}")
        L.append("")
    return "\n".join(L)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(2)
    print(report(sys.argv[1]))
