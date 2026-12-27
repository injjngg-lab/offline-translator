#!/usr/bin/env python3
"""长段说话排队模拟（D-018L，用户 12-22 真机：“长段话每段识别、翻译、衔接还是太慢，查找原因”）。

输入 longform_scale.py run 的结果（每条测试流带 timeline：每段交出的时刻、每一步整轮重识别耗时、每一步各种翻译做法真翻的耗时）。
按 App 的处理方式模拟：段按交出时刻排队，一个一个处理（ConversationController 的处理循环），
每段处理时间 = 这一步整轮重识别 + 这一步要真翻的段的翻译时间（App 做法：英→中 VP；中→英 VP 草稿 + VH 混元精修）。
输出每段从“切出来”到“这段译文出全”要多久（含排队）、排队占多少、处理时间和说话时间之比。

  --scale k：手机比云端慢几倍（云端 4 核 x86；真机耗时截图来了再校准，没截图时看 1/2/3 倍三档）
  合并排队（D-018L App 改法）：轮到处理时把已经排着的同一方几段并成一段——整轮只识别一次；
    翻译这里保守地按“各步要翻的都照翻”算（只省识别），真实只会更省。

用法：python3 tests/speech_e2e/queue_sim.py run-*.jsonl [--scale 1,2,3] [--md 报告.md]
"""
import argparse
import json
import statistics as st


def app_mt(r):
    """App 标准档这一步翻译耗时（ms 列表）"""
    mm = r["timeline"]["mt_ms"]
    if r["lang"] == "zh" and "VH" in mm and "VP" in mm:
        # LONG_TURN_REFINE：每段先 VoxNexus 出草稿，有前文的再交混元精修（第一段没前文只跑 VoxNexus，这里略多算一点）
        return [a + b for a, b in zip(mm["VP"], mm["VH"])]
    if "VP" in mm:
        return mm["VP"]
    if "M4p" in mm:
        return mm["M4p"]
    return [0] * len(r["timeline"]["asr_ms"])


def simulate(t, asr, mt, k, coalesce):
    """返回每段 (等待秒, 处理秒, 切出到出全秒)"""
    n = len(t)
    out = [None] * n
    free = 0.0
    i = 0
    while i < n:
        start = max(free, t[i])
        j = i
        if coalesce:
            while j + 1 < n and t[j + 1] <= start:
                j += 1
        svc = (asr[j] + sum(mt[i:j + 1])) * k / 1000.0
        done = start + svc
        for x in range(i, j + 1):
            out[x] = (start - t[x], svc, done - t[x])
        free = done
        i = j + 1
    return out


def pct(xs, q):
    xs = sorted(xs)
    return xs[min(len(xs) - 1, int(q * len(xs)))] if xs else 0.0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("files", nargs="+")
    ap.add_argument("--scale", default="1,2,3")
    ap.add_argument("--md")
    a = ap.parse_args()
    rows = []
    for f in a.files:
        for line in open(f):
            d = json.loads(line)
            if "timeline" in d and d["timeline"]["t"]:
                rows.append(d)
    # 每条流只取第一个识别模型（App 标准档）
    first = {}
    for r in rows:
        first.setdefault(r["id"], r)
    rows = list(first.values())
    lines = [f"共 {len(rows)} 条测试流", ""]
    lines.append("| 方向 | 手机/云端倍数 | 做法 | 每段切出到出全 平均 | 90% | 最长 | 其中排队 平均 | 处理慢于说话的段 |")
    lines.append("|---|---|---|---|---|---|---|---|")
    for k in [float(x) for x in a.scale.split(",")]:
        for lang in ("en", "zh"):
            for co in (False, True):
                lat, wait, slow, tot = [], [], 0, 0
                for r in rows:
                    if r["lang"] != lang:
                        continue
                    tl = r["timeline"]
                    t, asr, mt = tl["t"], tl["asr_ms"], app_mt(r)
                    res = simulate(t, asr, mt, k, co)
                    lat += [x[2] for x in res]
                    wait += [x[0] for x in res]
                    for idx in range(1, len(t)):
                        tot += 1
                        if (asr[idx] + mt[idx]) * k / 1000.0 > t[idx] - t[idx - 1]:
                            slow += 1
                if not lat:
                    continue
                lines.append(f"| {'英→中' if lang == 'en' else '中→英'} | {k:g} | {'合并排队' if co else '现状（一段一段）'} | "
                             f"{st.mean(lat):.1f}s | {pct(lat, .9):.1f}s | {max(lat):.1f}s | {st.mean(wait):.1f}s | "
                             f"{(slow / tot * 100 if tot else 0):.0f}% |")
    # 各步拆开：识别、翻译、真翻段数
    lines += ["", "| 方向 | 每段间隔 平均 | 整轮重识别 平均/90% | 翻译 平均/90% | 每步真翻段数 平均 | 其中重翻前面的段 |", "|---|---|---|---|---|---|"]
    for lang in ("en", "zh"):
        gaps, asr_all, mt_all, miss, re = [], [], [], [], []
        for r in rows:
            if r["lang"] != lang:
                continue
            tl = r["timeline"]
            gaps += [b - a_ for a_, b in zip(tl["t"], tl["t"][1:])]
            asr_all += tl["asr_ms"]
            mt_all += app_mt(r)
            for n_, _, pieces in tl.get("miss", []):
                miss.append(n_)
                re.append(max(0, n_ - 1))
        if not asr_all:
            continue
        lines.append(f"| {'英→中' if lang == 'en' else '中→英'} | {st.mean(gaps) if gaps else 0:.1f}s | "
                     f"{st.mean(asr_all):.0f}/{pct(asr_all, .9):.0f} ms | {st.mean(mt_all):.0f}/{pct(mt_all, .9):.0f} ms | "
                     f"{st.mean(miss) if miss else 0:.2f} | {st.mean(re) if re else 0:.2f} |")
    txt = "\n".join(lines)
    print(txt)
    if a.md:
        open(a.md, "w").write(txt + "\n")


if __name__ == "__main__":
    main()
