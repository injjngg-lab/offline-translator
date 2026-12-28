#!/usr/bin/env python3
"""诊断包自动打分表，并和上一个包并排对比（第七轮排查 N4）。

以前每个真机包都要人工读报告、手算一遍“录到多少、漏没漏、慢不慢”，再翻上一个包的数字来比。
这里把不需要参考文稿就能算的指标固定成一张表，每个包解开时自动算、自动和上一个包比：

  收音    开麦时长；说话检测认为有人说话的时间里有多少被切进了段；≥2.5 秒没出段而其间有人声的空白；没听清次数；
          放大顶到上限的段占比；被硬切（连着说太久、到上限）的段占比
  出字    开口到第一个字、屏幕上译文多久变一次（中位 / 慢的 10% / 最长）
  定稿    识别、翻译、排队各自的中位和慢的 10%；说完到译文定下来（三项相加）的中位和慢的 10%
  内容    相邻两句原文几乎一样的次数（整段重复）；半句接续重翻次数；切口去重次数
  稳定    出错、联网失败、译文卡住次数；有没有闪退记录
  用的模型  识别、翻译各用了哪些

要参考文稿或裁判才能量的（词错、整句意思对不对）不在这里，分析时另做。
只算这个包最后那个版本的记录（诊断记录是滚动的，会混着旧版本）。

用法：
  python3 tests/tools/diag_score.py 解开的目录                 # 写 score.json、score.md
  python3 tests/tools/diag_score.py 解开的目录 --prev 上一个包目录   # score.md 里加并排对比
diag_inbox.py 解开新包时会自动调用，并自动找上一个真机包来比。
"""
import argparse
import json
import os
import statistics
import sys
from collections import Counter, defaultdict

GAP_MS = 2500            # 这么久没出段、其间又有人声，算一处空白（和以前人工打分表同一个门槛）
SPEECH_ON = 0.5          # 说话检测高于这个算“有人说话”
TOP_GAIN = 32            # 放大上限
HARD_CUTS = {"force", "hard", "long"}


def pct(xs, q):
    xs = sorted(xs)
    return xs[min(len(xs) - 1, int(round(q * (len(xs) - 1))))] if xs else None


def load_journal(d):
    out = []
    p = os.path.join(d, "journal.jsonl")
    if os.path.exists(p):
        for line in open(p, encoding="utf-8"):
            try:
                e = json.loads(line)
            except ValueError:
                continue
            if isinstance(e, dict) and isinstance(e.get("t"), (int, float)):
                out.append(e)
    return out


def this_version(j):
    """只留最后那个版本的记录：从这个版本第一次启动算起。"""
    launches = [e for e in j if e.get("kind") == "launch" and e.get("version")]
    if not launches:
        return j, None
    ver = launches[-1]["version"]
    start = None
    for e in reversed(launches):       # 往回找连续同版本的最早一次启动
        if e["version"] != ver:
            break
        start = e["t"]
    return [e for e in j if e["t"] >= start], ver


def nums(events, field):
    return [e[field] for e in events if isinstance(e.get(field), (int, float))]


def mid_p90(xs, scale=1.0, nd=1):
    if not xs:
        return None, None
    return round(statistics.median(xs) / scale, nd), round(pct(xs, 0.9) / scale, nd)


def similar(a, b):
    """两句原文几乎一样：去掉空白后一句包含另一句，且短的那句不少于 12 个字符。"""
    a, b = "".join((a or "").split()).lower(), "".join((b or "").split()).lower()
    if min(len(a), len(b)) < 12:
        return False
    return a in b or b in a


def score(d):
    j, ver = this_version(load_journal(d))
    turns = [e for e in j if e.get("kind") == "turn"]
    vads = [e for e in j if e.get("kind") == "vad"]
    cuts = [e for e in j if e.get("kind") == "cut"]
    drafts = [e for e in j if e.get("kind") == "draft"]
    s = {"版本": ver, "句数": len(turns)}
    dirs = Counter(f"{e.get('from')}→{e.get('to')}" for e in turns)
    s["方向"] = dict(dirs.most_common())

    # 收音
    by_mic_v, by_mic_c = defaultdict(list), defaultdict(list)
    for e in vads:
        by_mic_v[e.get("micWall")].append(e)
    for e in cuts:
        by_mic_c[e.get("micWall")].append(e)
    speech_s = covered_s = 0
    gaps = 0
    for mic, vs in by_mic_v.items():
        segs = sorted((c.get("segStartMs", 0), c.get("segEndMs", 0)) for c in by_mic_c.get(mic, []))
        for v in vs:
            if (v.get("speech") or 0) < SPEECH_ON:
                continue
            speech_s += 1
            m = v.get("micMs", 0)
            if any(a - 1000 <= m <= b + 1000 for a, b in segs):   # 每秒一行，前后各让 1 秒
                covered_s += 1
        end = max((v.get("micMs", 0) for v in vs), default=0)
        starts = [a for a, _ in segs] + [end]             # 每段之前、以及最后一段之后到关麦
        ends = [0] + [b for _, b in segs]
        for prev_end, nxt in zip(ends, starts):
            if nxt - prev_end >= GAP_MS and any(prev_end + 500 < v.get("micMs", 0) < nxt - 500 and (v.get("speech") or 0) >= SPEECH_ON for v in vs):
                gaps += 1
    s["开麦分钟"] = round(len(vads) / 60, 1) if vads else None
    s["有人声的时间被录进段里%"] = round(100 * covered_s / speech_s, 1) if speech_s else None
    s["有人声却没出段的空白处"] = gaps if vads else None
    s["没听清次数"] = sum(1 for e in j if e.get("kind") == "unclear")
    s["放大顶到上限的段%"] = round(100 * sum(1 for c in cuts if (c.get("gainMed") or 0) >= TOP_GAIN) / len(cuts), 1) if cuts else None
    s["被硬切的段%"] = round(100 * sum(1 for c in cuts if c.get("cut") in HARD_CUTS) / len(cuts), 1) if cuts else None

    # 出字
    seen, first = set(), []                     # 每段说话第一次出字（turn 里的 draftFirstFromSpeechMs 连着说时不准，不用）
    for e in drafts:
        k = e.get("epoch")
        if e.get("stage") == "asr" and (e.get("srcLen") or 0) > 0 and k not in seen and isinstance(e.get("sinceStartMs"), (int, float)):
            seen.add(k)
            first.append(e["sinceStartMs"])
    s["开口到第一个字_秒_中位"], s["开口到第一个字_秒_慢10%"] = mid_p90(first, 1000)
    still = []                                  # 译文长度两次变化之间隔了多久（同一段说话内）
    last = {}
    for e in drafts:
        if e.get("stage") != "mt" or not isinstance(e.get("dstLen"), (int, float)):
            continue
        k = e.get("epoch")
        if k in last and e["dstLen"] != last[k][1]:
            still.append(e["t"] - last[k][0])
        if k not in last or e["dstLen"] != last[k][1]:
            last[k] = (e["t"], e["dstLen"])
    still = [x for x in still if x < 60000]     # 一分钟以上是没在说话，不算
    s["译文多久变一次_秒_中位"], s["译文多久变一次_秒_慢10%"] = mid_p90(still, 1000)
    s["译文最长没动_秒"] = round(max(still) / 1000, 1) if still else None

    # 定稿
    for name, field in (("识别", "asrMs"), ("翻译", "mtMs"), ("排队", "queueMs")):
        s[f"{name}_秒_中位"], s[f"{name}_秒_慢10%"] = mid_p90(nums(turns, field), 1000, 2)
    total = [e.get("asrMs", 0) + e.get("mtMs", 0) + e.get("queueMs", 0) for e in turns
             if isinstance(e.get("asrMs"), (int, float)) and isinstance(e.get("mtMs"), (int, float))]
    s["说完到译文定下来_秒_中位"], s["说完到译文定下来_秒_慢10%"] = mid_p90(total, 1000, 2)
    s["翻译超过1秒的句子%"] = round(100 * sum(1 for x in nums(turns, "mtMs") if x > 1000) / len(turns), 1) if turns else None

    per = {}
    for k in dirs:
        ts = [e for e in turns if f"{e.get('from')}→{e.get('to')}" == k]
        tot = [e["asrMs"] + e["mtMs"] + (e.get("queueMs") or 0) for e in ts if isinstance(e.get("asrMs"), (int, float)) and isinstance(e.get("mtMs"), (int, float))]
        per[k] = {"句数": len(ts), "识别": mid_p90(nums(ts, "asrMs"), 1000, 2), "翻译": mid_p90(nums(ts, "mtMs"), 1000, 2), "说完到译文定下来": mid_p90(tot, 1000, 2)}
    s["分方向"] = per

    # 内容
    rep = 0
    prev = {}
    for e in turns:
        k = (e.get("from"), e.get("side"))
        if k in prev and similar(prev[k], e.get("src")):
            rep += 1
        prev[k] = e.get("src")
    s["相邻两句原文几乎一样"] = rep
    s["半句接续重翻次数"] = sum(1 for e in j if e.get("kind") == "carry")
    s["切口去重次数"] = sum(1 for e in j if e.get("kind") == "seam")

    # 稳定
    s["出错次数"] = sum(1 for e in j if e.get("kind") == "fail")
    s["联网失败次数"] = sum(1 for e in j if e.get("kind") == "online_fail")
    s["译文卡住次数"] = sum(1 for e in j if e.get("kind") == "mt_stall")
    cr = os.path.join(d, "crashes.txt")
    s["有闪退记录"] = bool(os.path.exists(cr) and open(cr, encoding="utf-8", errors="replace").read().strip())

    s["识别模型"] = dict(Counter(e.get("asrModel") for e in turns if e.get("asrModel")).most_common(4))
    s["翻译模型"] = dict(Counter(e.get("model") for e in turns if e.get("model")).most_common(4))
    return s


# 每个指标：数越小越好(-1)、越大越好(+1)、只列不评(0)
ROWS = [
    ("句数", 0), ("开麦分钟", 0),
    ("有人声的时间被录进段里%", +1), ("有人声却没出段的空白处", -1), ("没听清次数", -1),
    ("放大顶到上限的段%", 0), ("被硬切的段%", -1),
    ("开口到第一个字_秒_中位", -1), ("开口到第一个字_秒_慢10%", -1),
    ("译文多久变一次_秒_中位", -1), ("译文多久变一次_秒_慢10%", -1), ("译文最长没动_秒", -1),
    ("识别_秒_中位", -1), ("识别_秒_慢10%", -1), ("翻译_秒_中位", -1), ("翻译_秒_慢10%", -1),
    ("排队_秒_中位", -1), ("排队_秒_慢10%", -1),
    ("说完到译文定下来_秒_中位", -1), ("说完到译文定下来_秒_慢10%", -1), ("翻译超过1秒的句子%", -1),
    ("相邻两句原文几乎一样", -1), ("半句接续重翻次数", 0), ("切口去重次数", 0),
    ("出错次数", -1), ("联网失败次数", -1), ("译文卡住次数", -1),
]


def show(v):
    if v is None:
        return "没有数据"
    if isinstance(v, bool):
        return "有" if v else "没有"
    return f"{v:g}" if isinstance(v, (int, float)) else str(v)


def verdict(a, b, way):
    if way == 0 or not isinstance(a, (int, float)) or not isinstance(b, (int, float)) or isinstance(a, bool) or isinstance(b, bool):
        return ""
    if abs(b - a) <= max(0.1 * abs(a), 0.05):      # 一成以内的波动不算变化
        return "差不多"
    return "变好" if (b - a) * way > 0 else "变差"


def to_md(cur, name, prev=None, prev_name=None):
    L = [f"# 打分表：{name}", ""]
    if prev:
        L += [f"和上一个真机包 {prev_name} 并排比。两次用法不一样（说的内容、语言、时长）时，数字只能看个大概；一成以内的波动不算变化。", "",
              f"| 指标 | 上一个包（{prev.get('版本')}） | 这个包（{cur.get('版本')}） | 变化 |", "|---|---|---|---|"]
        worse = []
        for key, way in ROWS:
            v = verdict(prev.get(key), cur.get(key), way)
            if v == "变差":
                worse.append(key.replace("_", " "))
            L.append(f"| {key.replace('_', ' ')} | {show(prev.get(key))} | {show(cur.get(key))} | {v} |")
        L.append(f"| 有闪退记录 | {show(prev.get('有闪退记录'))} | {show(cur.get('有闪退记录'))} | |")
        L += ["", ("变差的项：" + "、".join(worse) + "。") if worse else "没有变差的项。"]
    else:
        L += [f"版本 {cur.get('版本')}。没有找到上一个真机包，只列这个包。", "", "| 指标 | 这个包 |", "|---|---|"]
        L += [f"| {key.replace('_', ' ')} | {show(cur.get(key))} |" for key, _ in ROWS]
        L.append(f"| 有闪退记录 | {show(cur.get('有闪退记录'))} |")
    L += ["", "## 分方向（秒，中位 / 慢的 10%）", "", "| 方向 | 包 | 句数 | 识别 | 翻译 | 说完到译文定下来 |", "|---|---|---|---|---|---|"]
    for label, sc in (("上一个", prev), ("这个", cur)):
        for k, v in ((sc or {}).get("分方向") or {}).items():
            c = lambda x: "没有数据" if not x or x[0] is None else f"{x[0]:g} / {x[1]:g}"   # noqa: E731
            L.append(f"| {k} | {label} | {v.get('句数')} | {c(v.get('识别'))} | {c(v.get('翻译'))} | {c(v.get('说完到译文定下来'))} |")
    L += ["", f"方向：{cur.get('方向')}", f"识别模型：{cur.get('识别模型')}", f"翻译模型：{cur.get('翻译模型')}", "",
          "词错多少、整句意思对不对要对照文稿和裁判，不在这张表里。"]
    return "\n".join(L) + "\n"


def write(d, prev_dir=None):
    """算分并写进包目录，返回 score.md 的内容。"""
    cur = score(d)
    prev = prev_name = None
    if prev_dir:
        pj = os.path.join(prev_dir, "score.json")
        prev = json.load(open(pj, encoding="utf-8")) if os.path.exists(pj) else score(prev_dir)
        prev_name = os.path.basename(os.path.normpath(prev_dir))
    json.dump(cur, open(os.path.join(d, "score.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    md = to_md(cur, os.path.basename(os.path.normpath(d)), prev, prev_name)
    open(os.path.join(d, "score.md"), "w", encoding="utf-8").write(md)
    return md


def previous_real(d):
    """同一输出目录里排在它前面的上一个真机包（CI 自测包 selftest-* 不算）。"""
    parent, me = os.path.split(os.path.normpath(d))
    olds = sorted(n for n in os.listdir(parent) if n.startswith("diag-") and n < me and os.path.exists(os.path.join(parent, n, "journal.jsonl")))
    return os.path.join(parent, olds[-1]) if olds else None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dir")
    ap.add_argument("--prev", help="上一个包的目录；不给就自动找同一目录里的上一个真机包")
    a = ap.parse_args()
    sys.stdout.write(write(a.dir, a.prev or previous_real(a.dir)))


if __name__ == "__main__":
    main()
