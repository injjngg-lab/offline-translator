#!/usr/bin/env python3
"""对话后精修记录的“整段分人”（Python 对照实现 ↔ App refine/RefineCluster.kt，G-mirror；
期望文件 app/src/test/resources/refine_cluster_expected.json，由 tests/refine/gen_cluster_expected.py 生成）。

旁听模式的在线分人（speaker_tracker.py ↔ core/SpeakerTracker.kt）只能看已经说过的句子。精修时整段录音都在手里：
1. 先按在线分人的规则从头到尾走一遍（同一套阈值，最多 MAX_SPEAKERS 人）当起点；
2. 再看完全部回头改（最多 REFINE_PASSES 轮）：每个人的中心 = 他名下够长（≥ 1 秒）的段的归一化声纹 × min(时长, 4 秒) 之和；
   说话时长占比不到 MIN_SHARE 的“人”多半是同一个人声音变了被分出去的，去掉；每段重新归给最像的中心；没有变化就停；
3. 没有声纹的段跟时间上最近的段同一个人（一样近取前面那段）。人编号按第一次出现的先后从 0 编。
真人对话 1945 句（tests/refine/eval_cluster.py）：分错 在线 8.6% → 6.3%；模拟一台手机放中间（同屋混响 + 底噪）11.7% → 8.7%。
试过不行的：直接从零层次聚类（各阈值、平均/中心连接）分错 10.5–25%，比在线还差。
"""
import math, os, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "speaker"))
import speaker_tracker as ST

MAX_SPEAKERS = 3
MIN_SHARE = 0.10
REFINE_PASSES = 2
MIN_RELIABLE = 1.0
WEIGHT_CAP = 4.0


def _norm(v):
    n = math.sqrt(sum(x * x for x in v))
    return [x / n for x in v] if n > 0 else list(v)


def _dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def cluster(embs, durs, max_speakers=MAX_SPEAKERS):
    """embs[i] 为 None 表示这段没有声纹。返回每段的人编号。"""
    n = len(durs)
    if n == 0:
        return []
    have = [i for i in range(n) if embs[i] is not None]
    if not have:
        return [0] * n
    tr = ST.SpeakerTracker(max_speakers)
    lab = {}
    for i in have:
        l, _ = tr.classify(embs[i], durs[i])
        tr.commit(i, l, embs[i], durs[i])
        lab[i] = l
    E = {i: _norm(embs[i]) for i in have}
    for _ in range(REFINE_PASSES):
        ks = sorted(set(lab.values()))
        total = sum(durs[i] for i in have)
        cents = {}
        for k in ks:
            mine = [i for i in have if lab[i] == k]
            if total > 0 and sum(durs[i] for i in mine) / total < MIN_SHARE:
                continue
            use = [i for i in mine if durs[i] >= MIN_RELIABLE] or mine
            c = [0.0] * len(E[use[0]])
            for i in use:
                w = min(durs[i], WEIGHT_CAP)
                for d in range(len(c)):
                    c[d] += E[i][d] * w
            cents[k] = _norm(c)
        if not cents:
            break
        order = sorted(cents)
        new = {}
        for i in have:
            best = order[0]; bs = _dot(E[i], cents[best])
            for k in order[1:]:
                s = _dot(E[i], cents[k])
                if s > bs:
                    best, bs = k, s
            new[i] = best
        if new == lab:
            break
        lab = new
    for i in range(n):
        if i in lab:
            continue
        near = min(lab, key=lambda j: (abs(j - i), j))
        lab[i] = lab[near]
    seen = {}
    return [seen.setdefault(lab[i], len(seen)) for i in range(n)]
