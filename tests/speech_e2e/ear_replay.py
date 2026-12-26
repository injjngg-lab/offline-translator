#!/usr/bin/env python3
"""耳机同声传译“什么时候念”的大样本重放（D-005J，用户 12-25：“8.7秒感觉太慢了，是有问题的，排查下”“你这测的太少了”）。

replay  真人长段按 App 的收音 → 切段 → 识别跑一遍，记下每段的切口、下刀时刻、定稿原文，和说话过程中每半秒的草稿原文；
        英语按新切段（PR 170，--app 指向那份代码），日韩越泰老挝按现在的停顿切段。安静 / 外放 / 嘈杂三种条件。
judge   在同一份重放上比各种念法：第一声（从一段话的多个位置冷启动）、平时落后、断在句中的比例、念出的字数，译文用 App 快速档的模型。
        录音按编号分两半：tune（调参）和 hold（验收），报告分开。
report  汇总成表。

手机上的耗时按真机记录拟合：草稿识别 0.17+0.024×秒，定稿 0.30+0.03×秒；翻译 小模型 0.25+0.02×词、混元 0.5+0.05×词；合成 0.3 秒；
中文朗读 4.85 字/秒（1.0 倍，去掉头尾空白后实测）。

念法的写法：
  now         现在的做法：草稿里定下来的小半句就念，旧的语速曲线
  clause      同上，新的语速曲线 + 去空白
  whole       只念定稿的整句
  A/B[/Z]     稍等：耳机空着时最多等 A 秒，正在念时最多等 B 秒；到点就在小句边界断开（边界的把握不低于 Z，默认 0.6）；
              A 写 c = 耳机空着时有逗号就念，不看意思完不完整；cN = 另外空等满 N 秒时把握放宽到 0.3；
              c+N = 有逗号就念只用在开口第一声（或耳机空了 4 秒以上），中途空着时最多等 N 秒；
              c 换成 w = 识别没标点的语言再按连接词、句尾词找小半句（CUES）
"""
import argparse
import difflib
import importlib.util
import json
import os
import re
import subprocess
import sys
import zlib
from pathlib import Path

import numpy as np

SR = 16000
CONDS = {"clean": "clean", "phone": "phone_noecho", "noisy": "noisy"}   # 耳机里的声音录不到，外放条件不叠自己的回声
PACKS = {"en": "voxnexus-en", "ja": "haas15-ja", "ko": "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17",
         "vi": "sherpa-onnx-zipformer-vi-30M-int8-2026-02-09", "th": "chaophraya-th", "lo": "fastconf-lao"}
GOLD_EN = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8"   # 人工稿的标点很不全（GigaSpeech 约 25 词才一个），统一用另一家模型听干净录音得到的标点当“句末在哪”
UNSPACED = ("ja", "th", "lo")
END, BR = ".?!。？！", ",.?!;:，。？！；：、"
POLICIES = ["now", "clause", "whole", "c/8", "2/8", "3/8", "4/8", "5/8", "6/8", "8/8", "3/6", "3/12", "3/8/0.8", "c+3/12/0.8"]
# 识别结果没标点的语言（韩语是每段末尾都打句号，也不可信），小半句的边界看连接词：[断在它前面, 断在它后面]，先是强的，
# 再是弱的（“那么、为了、并且、话题助词”：断开后两半都不完整，只在耳机空等满 WEAK 秒才用）；最后是最短几个词或字
CUES = {
    "vi": ([r"(?:nhưng|tuy nhiên|thế nhưng|cho nên|nên|do vậy|do đó|vì vậy|vì thế|bởi vì|tại vì|nếu|sau đó|còn|thế thì|thế nên|đồng thời|ngoài ra)(?= )", None],
           [r"(?:thì|và|mà|rồi|vì|bởi)(?= )", None], 7),
    "th": ([r"แล้วก็|แต่ว่า|แต่|เพราะว่า|เพราะ|ก็เลย|ซึ่ง|ถ้า|ดังนั้น|หลังจาก", r"นะครับ|นะคะ|ครับ|ค่ะ|คะ"], [r"เพื่อ|โดย", r"เนี่ย|นะ"], 14),
    "lo": ([r"ແຕ່|ເພາະ|ເຊິ່ງ|ຊຶ່ງ|ຖ້າ|ດັ່ງນັ້ນ|ຫຼັງຈາກ|ແລ້ວກໍ", r"ເດີ້|ຄັບ|ເຈົ້າ"], [r"ເພື່ອ|ໂດຍ|ແລະ|ໃນລະຫວ່າງ", None], 14),
    "ko": ([None, r"(?:는데|은데|인데|니까|면서|지만|거든요|어요|아요|습니다|거든|잖아|더라고)(?=[ .]|$)"], [None, r"(?:어서|아서|해서|려고|고|면)(?= )"], 3),
}
WEAK = 8
PACE = {"old": ([2, 10], [1.0, 1.5]), "new": ([1, 3, 8], [1.0, 1.2, 1.5])}
CPS, TTS = 4.85, 0.3
SPEAKING = 1.5   # 排队还剩这么多秒以上，算“正在念”


def use_app(root):
    sys.path[:0] = [str(Path(root) / p) for p in ("tests/speech_e2e",)]
    # tests/bench 里也有一个 prompts.py，app_chain 会把那个目录插到最前面，longform_bench 就拿错；先按路径把对的那个装好
    f = Path(root) / "tests/adult_dialogue/prompts.py"
    spec = importlib.util.spec_from_file_location("prompts", f)
    sys.path.insert(1, str(f.parent))
    sys.modules["prompts"] = m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)


def split_of(sid):
    return "tune" if zlib.crc32(sid.encode()) % 2 else "hold"


# ---------------------------------------------------------------- replay
def streams(data, lang, limit):
    import longform_bench as lb
    out = []
    if lang == "en":
        import longform_scale as ls
        by = {}
        for s in ls.real_streams(data, "en"):
            by.setdefault(s["scene"], []).append(s)
        for scene, v in sorted(by.items()):
            v.sort(key=lambda s: zlib.crc32(s["id"].encode()))
            out += [dict(id=s["id"], scene=scene, ref=s["src"], wav=s["wav"]) for s in v[:limit]]
    else:
        v = lb.conv_streams(data, lang, limit=9999) + lb.clip_streams(data, lang, limit=9999)
        v.sort(key=lambda s: zlib.crc32(s["id"].encode()))
        out = [dict(id=f"{lang}:{s['id']}", scene=s["kind"], ref=s["ref"], audio=s["audio"]) for s in v[:limit]]
    return out


def replay_one(ac, x, lang, rec, pack, vad):
    ends, spans = [], []
    if lang == "en":
        ps = ac.smart_segments(x, lang, rec, ends)
        cuts = [(p["b"], p["e"], p["why"]) for p in ps]
    else:
        ps = ac.vad_segments(x, vad, silence=ac.pause_default(lang), ends=ends, spans=spans, lang=lang)
        cuts = [(b, e, "pause") for b, e in spans]
    y = np.asarray(ac.auto_gain(ac.low_cut(x) if ac.LOW_CUT else x, []), np.float32)
    out, free = [], 0.0
    for p, (b, e, why), at in zip(ps, cuts, ends):
        b, e, dl = b / SR, e / SR, at / SR
        drafts, t = [], b + .5
        while t < dl:
            st = max(t, free)
            if st >= dl:
                break
            text = ac.post(ac._words(rec, y[int(b * SR):int(st * SR)])[0], lang, pack)
            free = st + .17 + .024 * (st - b)
            drafts.append((round(free, 2), text))
            t = max(t + .5, free)
        raw = ac.decode_piece(rec, pack, lang, p) if lang == "en" else ac.decode(rec, p)[0]
        free = max(dl, free) + .30 + .03 * min(e - b + (4.5 if lang == "en" else 0), 16)
        out.append(dict(b=round(b, 2), e=round(e, 2), dl=round(dl, 2), why=why, at=round(free, 2),
                        text=ac.post(raw, lang, pack), drafts=drafts))
    return out


def cmd_replay(a):
    use_app(a.app)
    import acoustics
    import app_chain as ac
    import longform_bench as lb
    rec = ac.build_recognizer(a.models / PACKS[a.lang], a.lang, threads=os.cpu_count(), assets=Path(a.app) / "app/src/main/assets")
    k, n = (int(v) for v in a.shard.split("/"))
    todo = [s for i, s in enumerate(streams(a.data, a.lang, a.limit)) if i % n == k - 1]
    judge = None
    with open(a.out, "w") as f:
        for s in todo:
            x = s["audio"] if "audio" in s else lb.read_wav(s["wav"])
            x = np.asarray(x, np.float32)
            x *= .05 / max(float(np.sqrt((x ** 2).mean())), 1e-6)
            gold = " ".join(s["ref"])
            if a.lang == "en":
                if judge is None:
                    judge = ac.build_recognizer(a.models / GOLD_EN, "en", threads=os.cpu_count())
                gold = " ".join(ac._words(judge, x[i:i + 60 * SR])[0] for i in range(0, len(x), 60 * SR))
            for cond in CONDS:
                z = acoustics.apply(x, CONDS[cond], s["id"], pool=[x[::-1].copy()])
                segs = replay_one(ac, np.asarray(z, np.float32), a.lang, rec, PACKS[a.lang], str(a.models / "silero_vad.onnx"))
                f.write(json.dumps(dict(id=s["id"], lang=a.lang, scene=s["scene"], cond=cond, split=split_of(s["id"]),
                                        dur=round(len(z) / SR, 1), gold=gold, segs=segs), ensure_ascii=False) + "\n")
                f.flush()
            print(s["id"], s["scene"], round(len(x) / SR), "秒", flush=True)


# ---------------------------------------------------------------- judge
def key(w):
    return re.sub(r"[\W_]", "", w.lower())


def toks(text, lang):
    """按词（日泰老挝按字）切开，标点跟着前一个"""
    ws = re.findall(r"[A-Za-z0-9]+[^\w\s]*|\w[^\w\s]*", text) if lang in UNSPACED else text.split()
    return [w for w in ws if key(w)]


class Judge:
    def __init__(self, lang, rule, sc, mt, split_tail):
        self.lang, self.rule, self.sc, self.mt, self.split_tail = lang, rule, sc, mt, split_tail
        self.join = "" if lang in UNSPACED else " "
        self.few = 8 if lang in UNSPACED else 4
        self.hold = 6.0 if rule else 0.0

    def marks(self, c, cue):
        """c 里每个词后面能不能算小半句的边界；cue：0 只看标点，1 加强连接词，2 再加弱的"""
        m = [w[-1] in BR for w in c]
        if not cue or self.lang not in CUES:
            return m
        if self.lang == "ko":
            m = [False] * len(c)
        *tiers, least = CUES[self.lang]
        at, n = {}, 0
        for i, w in enumerate(c):
            n += len(w)
            at[n] = i
            n += len(self.join)
        t, last = self.join.join(c).lower(), 0
        cut = set()
        for before, after in tiers[:cue]:
            cut |= {x.start() - len(self.join) for x in re.finditer(before, t)} if before else set()
            cut |= {x.end() for x in re.finditer(after, t)} if after else set()
        cut = sorted(cut)
        for x in cut:
            i = at.get(x)
            if i is not None and i + 1 - last >= least:
                m[i], last = True, i + 1
        return m

    def mt_time(self, n):
        if self.lang in UNSPACED:
            n /= 2
        return .25 + .02 * n if self.lang in ("en", "vi") else .5 + .05 * n

    def load(self, segs):
        S, W = [], []
        for s in segs:
            ws = toks(s["text"], self.lang)
            if not ws:
                continue
            s = dict(s, i0=len(W), d=[(t, toks(x, self.lang)) for t, x in s["drafts"]])
            for k, w in enumerate(ws):
                W.append((w, s["b"] + (k + 1) / len(ws) * (s["e"] - s["b"])))
            S.append(dict(s, i1=len(W)))
        return S, W

    # 草稿里能断在哪
    def sentence(self, c, cur):
        for k in range(len(c) - 1, 1, -1):
            if c[k][-1] in END and len(cur) - k - 1 >= 2:
                left = self.join.join(c[:k + 1])
                if self.rule is None:
                    return k + 1
                if self.rule.finished(left):
                    q = self.rule.model.probs(self.rule.units(left), self.rule.units(self.join.join(cur[k + 1:k + 4])))
                    if q[2] >= .5:
                        return k + 1
        return 0

    def clause(self, c, cur, z, cue=0):
        best, mark = (0., 0), self.marks(c, cue)
        for k in range(self.few + 1, len(c)):
            if len(cur) - k - 1 < 2:
                break
            if self.rule is None:
                if mark[k]:
                    best = (1., k + 1)
                continue
            left = self.join.join(c[:k + 1])
            if not self.rule.finished(left.rstrip(",")):
                continue
            q = self.rule.model.probs(self.rule.units(left), self.rule.units(self.join.join(cur[k + 1:k + 4])))
            v = float(q[1] + q[2]) + .1 * (c[k][-1] in BR)
            if v >= z and v >= best[0] - .1:
                best = (v, k + 1)
        return best[1]

    def opened(self, t):
        u = self.rule.units(t)
        return bool(u) and (not self.rule.finished(t) or self.rule.model.probs(u, [])[0] > .9)

    @staticmethod
    def rest(ws, hand):
        k, h = [key(w) for w in ws], [key(w) for w in hand]
        a = min(3, len(h))
        if a:
            for d in range(7):
                for p in ([len(h)] if d == 0 else [len(h) - d, len(h) + d]):
                    if a <= p <= len(k) and k[p - a:p] == h[-a:]:
                        return ws[p:]
        return ws[len(h):]

    @staticmethod
    def mapto(hand, fin):
        a, b = [key(w) for w in hand], [key(w) for w in fin]
        m = [x for x in difflib.SequenceMatcher(None, a, b, False).get_matching_blocks() if x.size]
        if not m:
            return min(len(a), len(b))
        return min(len(b), m[-1].b + m[-1].size + (len(a) - m[-1].a - m[-1].size))

    def run(self, S, W, pol, stop=None):
        """按 pol 念一遍：[(开始念, 念完, 第几个词起, 到第几个词, 译文, 语速)]。stop=1 时念出第一段就停（量第一声）"""
        whole, old, eager = pol == "whole", pol == "now", pol in ("now", "clause")
        cued, pol = pol[0] == "w" and "/" in pol, pol.replace("w+", "c+")
        comma = pol[0] == "c" and "/" in pol
        first = pol[2:].split("/")[0] if pol[:2] == "c+" else None
        rush = float(pol[1:].split("/")[0] or 1e9) if comma and not first else 1e9
        lim = [float(v) for v in [first or "0", *pol.split("/")[1:]]] if comma else [float(v) for v in pol.split("/")] if "/" in pol else None
        pace, blank = PACE["old" if old else "new"], .25 if old else .05
        out, state = [], [0., 0.]   # 播完的时刻、翻译空出来的时刻

        def say(t, i0, i1, words):
            zh = self.mt("".join(words) if not self.join else " ".join(words)) if words else ""
            n = len(re.findall(r"[A-Za-z]+|\d|[一-鿿]", zh))
            if not n:
                return
            state[1] = max(t, state[1]) + self.mt_time(len(words))
            ready = state[1] + TTS
            rate = float(np.interp(max(0, state[0] - ready), *pace))
            st = max(ready, state[0])
            state[0] = st + n / CPS / rate + blank
            out.append((round(st, 2), round(state[0], 2), i0, i1, zh, round(rate, 2)))

        glue = lambda x, y: [*x[:-1], x[-1].rstrip(".?!,…")] + y
        pend = None   # 定稿停在半句上、留着等下一段：(i0, i1, 从什么时候起等)
        for n, s in enumerate(S):
            if stop and out:
                break
            fin, hand, before, done = [w[0] for w in W[s["i0"]:s["i1"]]], [], [], 0
            for t, ws in ([] if whole else s["d"]):
                cur, pre, k = self.rest(ws, hand), self.rest(before, hand), 0
                before = ws
                while k < min(len(cur), len(pre)) and key(cur[k]) == key(pre[k]):
                    k += 1
                c = cur[:k]
                if eager:
                    cut = max([i + 1 for i, w in enumerate(c) if w[-1] in BR and i + 1 >= self.few], default=0)
                    if not cut and self.rule is not None and len(c) >= 8:
                        cut = len(c)
                else:
                    cut = self.sentence(c, cur)
                    o = pend[0] if pend else s["i0"] + done
                    busy = state[0] - t > SPEAKING
                    cue = 0 if not cued else 2 if not busy and o < len(W) and t - W[o][1] >= WEAK else 1
                    if not cut and comma and not busy and (not first or not out or t - state[0] > 4):
                        cut = max([i + 1 for i, y in enumerate(self.marks(c, cue)) if y and i + 1 >= self.few], default=0)
                    if not cut and o < len(W) and t - W[o][1] >= lim[busy]:
                        cut = self.clause(c, cur, lim[2] if len(lim) > 2 else .6, cue)
                        if not cut and not busy and t - W[o][1] >= rush:
                            cut = self.clause(c, cur, .3, cue)
                if not cut:
                    continue
                words, i0 = c[:cut], s["i0"] + done
                hand = hand + words
                to = max(done, self.mapto(hand, fin))
                if pend:
                    held = [w[0] for w in W[pend[0]:pend[1]]]
                    if self.sc.joins(self.rule, " ".join(held), " ".join(words)):
                        i0, words = pend[0], glue(held, words)
                    else:
                        say(max(t, pend[2]), pend[0], pend[1], held)
                    pend = None
                say(t, i0, s["i0"] + to, words)
                done = to
            a, b, t = s["i0"] + done, s["i1"], s["at"]
            words = [w[0] for w in W[a:b]]
            if pend:
                held = [w[0] for w in W[pend[0]:pend[1]]]
                if words and s["b"] - S[n - 1]["e"] < 2 and self.sc.joins(self.rule, " ".join(held), " ".join(words)):
                    a, words = pend[0], glue(held, words)
                else:
                    say(min(max(pend[2], s["b"] + 2), t), pend[0], pend[1], held)
                pend = None
            if not words:
                continue
            nxt = S[n + 1] if n + 1 < len(S) else None
            if self.hold and not eager:
                head, half = self.split_tail(" ".join(words), self.lang)
                if half.strip() and self.opened(half) and nxt and nxt["b"] - s["e"] < 2:
                    m = len(toks(head, self.lang))
                    if m:
                        say(t, a, a + m, words[:m])
                    if nxt["at"] <= t + self.hold:
                        pend = (a + m, b, t)
                    else:
                        say(t + self.hold, a + m, b, words[m:])
                    continue
            say(t, a, b, words)
        return out


def gold_ends(W, gold, lang):
    """每个词后面在人工稿里是不是句末 / 有没有标点；对不上的是 None。人工稿没标点就整条不算"""
    g = toks(gold, lang)
    if sum(w[-1] in END for w in g) * 80 < len(g):
        return None
    G = [None] * len(W)
    for m in difflib.SequenceMatcher(None, [key(w[0]) for w in W], [key(w) for w in g], False).get_matching_blocks():
        for k in range(m.size):
            G[m.a + k] = (g[m.b + k][-1] in END, g[m.b + k][-1] in BR)
    return G


def cmd_judge(a):
    use_app(a.app)
    import longform_bench as lb
    cache = {}
    vnx = lb.Vnx(*a.vnx.split(":")) if a.vnx else None
    hy = None

    def mt_for(lang):
        def f(text):
            nonlocal hy
            if (lang, text) not in cache:
                if lang in ("en", "vi"):
                    cache[lang, text] = lb.vnx_chunks(vnx, text, lang, "zh")[0]
                else:
                    if hy is None:
                        hy = lb.Mt(a.mt_cli, a.mt_model)
                    cache[lang, text] = lb.translate(hy, text, lang, "zh", [])[0]
            return cache[lang, text]
        return f

    J = {}
    with open(a.out, "w") as f:
        for path in a.runs:
            for line in open(path):
                r = json.loads(line)
                lang = r["lang"]
                if lang not in J:
                    import smart_cut as sc
                    rule = sc.CutRule("en") if lang == "en" else None
                    J[lang] = Judge(lang, rule, sc, mt_for(lang), sc.split_tail)
                j = J[lang]
                S, W = j.load(r["segs"])
                if not S:
                    continue
                G = gold_ends(W, r["gold"], lang)
                # 从每处“前面有停顿”的地方冷启动，量第一声
                starts = [n for n, s in enumerate(S) if n == 0 or s["b"] - S[n - 1]["e"] > .25][::a.every]
                for pol in (a.policies.split(",") if a.policies else POLICIES):
                    cold = []
                    for n in starts:
                        o = j.run(S[n:n + 6], W, pol, stop=1)
                        if o:
                            end = W[o[0][3] - 1]
                            g = G[o[0][3] - 1] if G else None
                            cold.append((round(o[0][0] - S[n]["b"], 2), round(end[1] - S[n]["b"], 2), None if g is None else int(not g[0])))
                    pl = j.run(S, W, pol)
                    lag = [round(st + (k - i0 + .5) / max(i1 - i0, 1) * (en - st) - W[k][1], 1)
                           for st, en, i0, i1, _, _ in pl for k in range(i0, i1, 4)]
                    cuts = [G[p[3] - 1] for p in pl if p[3] > p[2] and G and G[p[3] - 1]]
                    f.write(json.dumps(dict(id=r["id"], lang=lang, scene=r["scene"], cond=r["cond"], split=r["split"], dur=r["dur"], pol=pol,
                                            cold=cold, lag=lag, mid=sum(not c[0] for c in cuts), bare=sum(not c[1] for c in cuts), tot=len(cuts),
                                            pieces=pl, src=" ".join(w[0] for w in W) if pol == "now" else ""), ensure_ascii=False) + "\n")
                f.flush()
                print(r["id"], r["cond"], len(S), flush=True)


# ---------------------------------------------------------------- report
def table(rows, by):
    out = ["| " + " | ".join(by) + " | 念法 | 开头数 | 第一声 中位 / 慢一成 | 平时落后 中位 / 慢一成 | 断在句中（全程 / 第一小段） | 切口没标点 | 念出字数 | 平均语速 |",
           "|" + "---|" * (len(by) + 8)]
    g = {}
    for r in rows:
        g.setdefault(tuple(r[k] for k in by) + (r["pol"],), []).append(r)
    order = {p: i for i, p in enumerate(POLICIES)}
    for k in sorted(g, key=lambda k: (k[:-1], order.get(k[-1], 99))):
        v = g[k]
        cold = [c for r in v for c in r["cold"]]
        lag = [x for r in v for x in r["lag"]]
        first = [c[2] for c in cold if c[2] is not None]
        tot, pcs = sum(r["tot"] for r in v), [p for r in v for p in r["pieces"]]
        q = lambda x: f"{np.median(x):.1f} / {np.percentile(x, 90):.1f}" if x else "—"
        pc = lambda x, n: f"{100 * x / n:.0f}%" if n else "—"
        ch = sum(len(re.findall(r"[一-鿿]", p[4])) for p in pcs)
        sec = sum(p[1] - p[0] for p in pcs)
        out.append("| " + " | ".join(k) + f" | {len(cold)} | {q([c[0] for c in cold])} | {q(lag)} | {pc(sum(r['mid'] for r in v), tot)} / "
                   f"{pc(sum(first), len(first))} | {pc(sum(r['bare'] for r in v), tot)} | {ch} | {sum(p[5] * (p[1] - p[0]) for p in pcs) / max(sec, 1):.2f} |")
    return "\n".join(out)


def cmd_report(a):
    rows = [json.loads(x) for p in a.runs for x in open(p)]
    dur = {}
    for r in rows:
        if r["cond"] == "clean":
            dur.setdefault((r["lang"], r["scene"], r["split"]), {})[r["id"]] = r["dur"]
    print("# 耳机同传：什么时候念（大样本重放）\n\n录音：")
    for k in sorted(dur):
        print("-", *k, f"{len(dur[k])} 段 {sum(dur[k].values()) / 60:.0f} 分钟")
    for sp in ("tune", "hold"):
        v = [r for r in rows if r["split"] == sp]
        if v:
            print(f"\n## {'调参用' if sp == 'tune' else '验收用'}\n\n" + table(v, ["lang"]) + "\n\n" + table(v, ["lang", "cond"]))
            print("\n" + table([r for r in v if r["lang"] == "en"], ["scene"]))


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    q = sub.add_parser("replay")
    q.add_argument("--app", required=True)
    q.add_argument("--data", type=Path, required=True)
    q.add_argument("--models", type=Path, required=True)
    q.add_argument("--lang", required=True)
    q.add_argument("--limit", type=int, default=40)
    q.add_argument("--shard", default="1/1")
    q.add_argument("--out", required=True)
    q = sub.add_parser("judge")
    q.add_argument("--app", required=True)
    q.add_argument("--vnx")
    q.add_argument("--mt-cli")
    q.add_argument("--mt-model")
    q.add_argument("--policies", default="")
    q.add_argument("--every", type=int, default=2)
    q.add_argument("--out", required=True)
    q.add_argument("runs", nargs="+")
    q = sub.add_parser("report")
    q.add_argument("runs", nargs="+")
    a = p.parse_args()
    {"replay": cmd_replay, "judge": cmd_judge, "report": cmd_report}[a.cmd](a)


if __name__ == "__main__":
    main()
