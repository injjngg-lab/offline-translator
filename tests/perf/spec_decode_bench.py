#!/usr/bin/env python3
"""投机解码对照（7B 主模型 + 1.8B 草稿）：贪心解码下有无草稿，速度和输出逐字是否相同。

为什么要这个：高质量档 7B 每出一个词元都要把 4.6 GB 权重读一遍（吃内存带宽），说一句等很久。
投机解码让 1.8B 先猜 k 个词元，7B 一次批量验证 k+1 个位置，接受和 7B 贪心结果一致的前缀——
只在贪心（MT_TEMP=0）时用，输出必须和不投机逐字相同（硬要求，这里逐句核对）。

用法：
  python3 tests/perf/spec_decode_bench.py --mt-cli build-host3/mt_cli --model 主模型.gguf --draft 草稿模型.gguf \\
      [--threads 4] [--ks 3,5,8] [--limit N] [--out spec.json] [--md spec.md] [--strict]
  本地正确性自测可以用 1.8B 当主模型、1.8B 自己当草稿（接受率接近 100%，只看逐字相同）。
  加 --env MT_DRAFT_FORCE_TEXT=1 时自草稿也走“按文字转换”的路径（7B 和 1.8B 词表不同时用的就是它）。
输出：每种方式（无草稿 / k=3 / k=5 / k=8）每句的总耗时、首字、生成词元数、接受率、验证批次数，
以及和无草稿的输出是否逐字相同；--strict 时有任何一句不同就以退出码 1 结束。
"""
import argparse
import json
import os
import statistics
import subprocess
import sys
import time

NAMES = {"zh": ("中文", "Chinese"), "en": ("英语", "English")}

# (原文, 源语言, 目标语言, 长度档, 是否带成人语气引导)
CASES = [
    # 短句
    ("Where is the restroom?", "en", "zh", "short", False),
    ("这个多少钱？", "zh", "en", "short", False),
    ("Thank you very much.", "en", "zh", "short", False),
    ("我们几点出发？", "zh", "en", "short", False),
    ("Can I pay by card?", "en", "zh", "short", False),
    ("宝贝，我今晚好想你。", "zh", "en", "short", True),
    ("Come here, I want you so bad.", "en", "zh", "short", True),
    ("你身上好香，别停下来。", "zh", "en", "short", True),
    ("Kiss me slower, baby.", "en", "zh", "short", True),
    ("叫爸爸", "zh", "en", "short", True),
    # 中句
    ("Excuse me, could you tell me how to get to the train station from here?", "en", "zh", "medium", False),
    ("我想订一间今晚的双人房，最好能看到海景，含早餐。", "zh", "en", "medium", False),
    ("The restaurant is closed on Mondays, but you can come back tomorrow after six.", "en", "zh", "medium", False),
    ("请问去机场的大巴在哪里坐？大概要多长时间？", "zh", "en", "medium", False),
    ("I left my phone in the taxi, can you help me call the driver?", "en", "zh", "medium", False),
    ("抱紧我，今晚别走了，我想一直这样抱着你睡。", "zh", "en", "medium", True),
    ("You're driving me crazy tonight, I can't stop thinking about your body.", "en", "zh", "medium", True),
    ("我想听你叫我的名字，慢一点，再慢一点。", "zh", "en", "medium", True),
    ("Don't stop, that feels so good, keep doing exactly that.", "en", "zh", "medium", True),
    ("喜不喜欢爸爸这样弄你？说出来，大声一点。", "zh", "en", "medium", True),
    # 长句
    ("Our flight was delayed by three hours, so we missed the connection in Bangkok, and now the airline says "
     "the next available seat is tomorrow morning; could you help us find a hotel near the airport for tonight?",
     "en", "zh", "long", False),
    ("我上周在你们店里买的这件外套，回家才发现袖子上有个小洞，我还留着小票，想问一下能不能换一件同款同尺码的，"
     "如果没有货的话，退款也可以。", "zh", "en", "long", False),
    ("The doctor said I should take this medicine twice a day after meals, avoid alcohol for a week, and come "
     "back for a check-up if the fever does not go down within three days.", "en", "zh", "long", False),
    ("明天上午九点我们在酒店大堂集合，先去参观老城区，中午在河边那家餐厅吃饭，下午自由活动，"
     "晚上七点再一起去看表演，别忘了带护照。", "zh", "en", "long", False),
    ("I know we only met a few days ago, but I really like spending time with you, and I was wondering if "
     "you would like to have dinner with me again before I fly back home next week.", "en", "zh", "long", False),
    ("今晚我想慢慢来，先亲你的脖子，再一点一点往下，你什么都不用做，就躺着享受，想要了就告诉我，"
     "我会一直听你的。", "zh", "en", "long", True),
    ("I've been thinking about you all day at work, about the way you looked at me this morning, and I can't "
     "wait to get home, take off your clothes and make you scream my name.", "en", "zh", "long", True),
    ("你知不知道你刚才那个样子有多勾人？我差点在车上就忍不住了，回到家第一件事就是把你按在床上，"
     "让你一整晚都下不了床。", "zh", "en", "long", True),
    ("Tell me what you want, baby, tell me exactly where you want my hands, and don't you dare be shy with me "
     "tonight, because I want to hear every dirty little thing you're thinking.", "en", "zh", "long", True),
    ("这里有点疼，你轻一点，对，就是这样，慢慢来，我喜欢你这么温柔地对我。", "zh", "en", "long", True),
    # 多加两句数字、专名多的（草稿最容易猜对/猜错的两头）
    ("The meeting has been moved from 3:30 PM on Thursday to 10:00 AM on Friday in room 1204.", "en", "zh", "medium", False),
    ("我的护照号码是 E12345678，航班是 CA981，明天早上八点十五分起飞。", "zh", "en", "medium", False),
]


def style_prefix(tgt):
    # 和 App 的 AdultContext.stylePrefix（中文提示词那一版）一致
    return (f"这是成年情侣之间私密的情色对话。请像{NAMES[tgt][0]}母语者在床上那样，用自然、地道的口语和俚语翻译，"
            "保留原文的粗俗程度和语气，称呼译成对应的亲密称呼，不要逐字直译。\n")


def prompt(text, src, tgt, adult):
    # 中英互译用中文说明（和 OfflineTranslator.basePrompt 一致）
    p = f"将以下文本翻译为{NAMES[tgt][0]}，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    return (style_prefix(tgt) + p) if adult else p


def run_cli(cli, model, threads, prompts, env_extra):
    env = dict(os.environ, MT_TEMP="0", **env_extra)
    for k in ("MT_DRAFT", "MT_NDRAFT"):
        if k not in env_extra:
            env.pop(k, None)
    # 第一行是预热（把权重读进内存），结果丢掉
    lines = ["你好"] + prompts
    inp = "".join(p.replace("\n", "\\n") + "\n" for p in lines)
    t0 = time.time()
    r = subprocess.run([cli, model, str(threads)], input=inp, capture_output=True, text=True, env=env)
    if r.returncode != 0:
        sys.stderr.write(r.stderr[-3000:])
        raise SystemExit(f"mt_cli 失败（{env_extra}）：退出码 {r.returncode}")
    rows = [json.loads(l) for l in r.stdout.splitlines() if l.strip()]
    load = rows[0].get("load_ms")
    rows = rows[2:]  # 去掉 load_ms 和预热
    assert len(rows) == len(prompts), (len(rows), len(prompts))
    return {"load_ms": load, "wall_s": round(time.time() - t0, 1), "rows": rows}


def summarize(rows, base_rows=None):
    tot = [r["total_ms"] for r in rows]
    first = [r["first_ms"] for r in rows if r["first_ms"] >= 0]
    nd = sum(r.get("n_draft", 0) for r in rows)
    na = sum(r.get("n_accept", 0) for r in rows)
    ngen = sum(r["n_gen"] for r in rows)
    s = {
        "total_ms_sum": round(sum(tot)),
        "total_ms_median": round(statistics.median(tot)),
        "first_ms_median": round(statistics.median(first)) if first else None,
        "ms_per_token": round(sum(tot) / max(1, ngen), 1),
        "n_gen": ngen,
        "accept_rate": round(na / nd, 3) if nd else None,
        "n_verify": sum(r.get("n_verify", 0) for r in rows),
        "draft_ms_sum": round(sum(r.get("draft_ms", 0) for r in rows)),
    }
    if base_rows is not None:
        # 逐字相同，而且生成的词元数、回调次数也一样（每个被接受的词元都回调一次）
        diff = [i for i, (a, b) in enumerate(zip(rows, base_rows))
                if (a["out"], a["n_gen"], a.get("n_cb")) != (b["out"], b["n_gen"], b.get("n_cb"))]
        s["identical"] = len(rows) - len(diff)
        s["mismatch_idx"] = diff
        bt = sum(r["total_ms"] for r in base_rows)
        s["speedup_total"] = round(bt / max(1, sum(tot)), 3)
    return s


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--mt-cli", required=True)
    ap.add_argument("--model", required=True)
    ap.add_argument("--draft", required=True)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--ks", default="3,5,8")
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--out", default="")
    ap.add_argument("--md", default="")
    ap.add_argument("--strict", action="store_true")
    # 核对边界时用：--env MT_MAX_TOKENS=3、--env MT_STOP_AFTER=2（所有方式都加）
    ap.add_argument("--env", action="append", default=[])
    a = ap.parse_args()

    cases = CASES[: a.limit] if a.limit else CASES
    prompts = [prompt(t, s, g, adult) for t, s, g, _, adult in cases]
    common = dict(kv.split("=", 1) for kv in a.env)
    modes = [("greedy", dict(common))] + [(f"spec_k{k}", dict(common, MT_DRAFT=a.draft, MT_NDRAFT=str(k))) for k in a.ks.split(",") if k]
    res = {}
    for name, env in modes:
        print(f"== {name} ...", flush=True)
        res[name] = run_cli(a.mt_cli, a.model, a.threads, prompts, env)
    base = res["greedy"]["rows"]
    out = {"model": os.path.basename(a.model), "draft": os.path.basename(a.draft), "threads": a.threads,
           "cases": [{"src": t, "from": s, "to": g, "len": L, "adult": ad} for t, s, g, L, ad in cases], "modes": {}}
    for name, r in res.items():
        out["modes"][name] = {"load_ms": r["load_ms"], "wall_s": r["wall_s"],
                              "summary": summarize(r["rows"], None if name == "greedy" else base), "rows": r["rows"]}
        # 按长度档分开看
        by = {}
        for L in ("short", "medium", "long"):
            idx = [i for i, c in enumerate(cases) if c[3] == L]
            if idx:
                by[L] = summarize([r["rows"][i] for i in idx], None if name == "greedy" else [base[i] for i in idx])
        out["modes"][name]["by_len"] = by

    md = [f"### 投机解码对照：{out['model']} + 草稿 {out['draft']}（贪心，{a.threads} 线程，{len(cases)} 句）", "",
          "| 方式 | 逐字相同（译文+词元数+回调数） | 总耗时合计 ms | 提速 | 每句中位 ms | 首字中位 ms | 每词元 ms | 接受率 | 验证批次 | 草稿耗时 ms |",
          "|---|---|---|---|---|---|---|---|---|---|"]
    for name, m in out["modes"].items():
        s = m["summary"]
        same = "—" if name == "greedy" else f"{s['identical']}/{len(cases)}"
        sp = "1.00" if name == "greedy" else f"{s['speedup_total']:.2f}"
        acc = "—" if s["accept_rate"] is None else f"{s['accept_rate']:.0%}"
        md.append(f"| {name} | {same} | {s['total_ms_sum']} | {sp} | {s['total_ms_median']} | {s['first_ms_median']} | "
                  f"{s['ms_per_token']} | {acc} | {s['n_verify']} | {s['draft_ms_sum']} |")
    md += ["", "按长度（总耗时合计 ms / 提速 / 接受率）：", "", "| 方式 | 短句 | 中句 | 长句 |", "|---|---|---|---|"]
    for name, m in out["modes"].items():
        cells = []
        for L in ("short", "medium", "long"):
            s = m["by_len"].get(L)
            if not s:
                cells.append("—"); continue
            sp = "" if name == "greedy" else f" / ×{s['speedup_total']:.2f}"
            acc = "" if s["accept_rate"] is None else f" / {s['accept_rate']:.0%}"
            cells.append(f"{s['total_ms_sum']}{sp}{acc}")
        md.append(f"| {name} | " + " | ".join(cells) + " |")
    bad = {n: m["summary"]["mismatch_idx"] for n, m in out["modes"].items() if n != "greedy" and m["summary"]["mismatch_idx"]}
    md.append("")
    if bad:
        md.append("**有输出和无草稿不同的句子：**")
        for n, idx in bad.items():
            for i in idx:
                b, r = base[i], res[n]["rows"][i]
                md.append(f"- {n} #{i} `{cases[i][0][:40]}`：无草稿 `{b['out']}`（{b['n_gen']} 词元/{b.get('n_cb')} 回调）"
                          f" ／ 投机 `{r['out']}`（{r['n_gen']} 词元/{r.get('n_cb')} 回调）")
    else:
        md.append("所有方式的输出都和无草稿逐字相同。")
    md.append("")
    md.append("每句（无草稿总耗时 → 各 k 总耗时 ms，接受率）：")
    md.append("")
    md.append("| # | 档 | 原文 | 无草稿 | " + " | ".join(n for n in out["modes"] if n != "greedy") + " |")
    md.append("|---|---|---|---|" + "---|" * (len(out["modes"]) - 1))
    for i, c in enumerate(cases):
        cells = []
        for n, m in out["modes"].items():
            if n == "greedy":
                continue
            r = m["rows"][i]
            ar = r.get("accept_rate", 0)
            cells.append(f"{r['total_ms']}（{ar:.0%}）" + ("" if i not in m["summary"]["mismatch_idx"] else " ≠"))
        md.append(f"| {i} | {c[3]}{'·亲密' if c[4] else ''} | {c[0][:24]} | {base[i]['total_ms']} | " + " | ".join(cells) + " |")
    text = "\n".join(md) + "\n"
    print(text)
    if a.out:
        with open(a.out, "w", encoding="utf-8") as f:
            json.dump(out, f, ensure_ascii=False, indent=1)
    if a.md:
        with open(a.md, "w", encoding="utf-8") as f:
            f.write(text)
    if a.strict and bad:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
