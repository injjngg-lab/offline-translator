"""把 api_judge.py 的打分按答案表解开，写成一页报告（D-004N）。

用法：python3 tests/natural/api_report.py 打分.json 答案表.json 报告.md [--base 系统名]

答案表三种写法都认：
- 每题一个系统名列表（选项 a b c … 依次是谁）；
- 每题一个对象，里面 "o" 是系统名列表；
- 每题一个对象、卷子只有一个选项：按对象里的 lang / d / hit 分组统计。
报告给三个数（README 的口径）：整句意思对（2～3 分）、又对又地道（3 分）、直译出错（1 分），
两位评分员取平均；有基准系统时，再给每个系统和基准的配对差和 95% 自助区间。
"""
import json
import random
import sys
from pathlib import Path


def systems_of(k):
    if isinstance(k, list):
        return k
    if isinstance(k, dict) and isinstance(k.get("o"), list):
        return k["o"]
    for f in ("lang", "d", "hit"):
        if isinstance(k, dict) and f in k:
            return [f"{f}={k[f]}"]
    return ["全部"]


def main():
    a = sys.argv[1:]
    base = None
    if "--base" in a:
        i = a.index("--base")
        base = a[i + 1]
        del a[i:i + 2]
    scores_p, key_p, out_p = a
    d = json.loads(Path(scores_p).read_text(encoding="utf-8"))
    key = json.loads(Path(key_p).read_text(encoding="utf-8"))
    S = {}   # 系统 → 题号 → (对, 地道, 直译错)，两位平均
    agree = tot = 0
    for n, rs in d["scores"].items():
        if n not in key or not rs or any(not r for r in rs):  # 打分失败的那位是 None，跳过这题
            continue
        sy = systems_of(key[n])
        if any(len(r) != len(sy) for r in rs):
            continue
        for i, s in enumerate(sy):
            v = [int(r[i]) for r in rs]
            S.setdefault(s, {})[n] = (sum(x >= 2 for x in v) / len(v), sum(x == 3 for x in v) / len(v), sum(x == 1 for x in v) / len(v))
            if len(v) == 2:
                tot += 1
                agree += (v[0] >= 2) == (v[1] >= 2)
    rnd = random.Random(1)
    L = [f"# 译文盲评报告：{Path(scores_p).stem}", "",
         f"Claude API 两位评分员（第二位看倒序选项），判分规则见 tests/natural/README.md。花费约 ${d.get('cost_usd', 0):.3f}，失败 {d.get('failed', 0)} 次。",
         f"两位在“整句意思对不对”上一致 {100 * agree / max(tot, 1):.0f}%。", "",
         "| 系统 | 题数 | 整句意思对 | 又对又地道 | 直译出错 | 比基准（意思对，95% 区间） |", "|---|---|---|---|---|---|"]
    for s in sorted(S, key=lambda s: -sum(v[0] for v in S[s].values()) / len(S[s])):
        v = S[s]
        m = [100 * sum(x[j] for x in v.values()) / len(v) for j in range(3)]
        cmp = ""
        if base and base in S and s != base:
            diffs = [v[n][0] - S[base][n][0] for n in v if n in S[base]]
            if diffs:
                bs = sorted(sum(rnd.choices(diffs, k=len(diffs))) / len(diffs) for _ in range(3000))
                cmp = f"{100 * sum(diffs) / len(diffs):+.1f} [{100 * bs[75]:+.1f}, {100 * bs[2924]:+.1f}]（{len(diffs)} 题）"
        L.append(f"| {s} | {len(v)} | {m[0]:.1f}% | {m[1]:.1f}% | {m[2]:.1f}% | {cmp} |")
    Path(out_p).write_text("\n".join(L) + "\n", encoding="utf-8")
    print("\n".join(L))


if __name__ == "__main__":
    main()
