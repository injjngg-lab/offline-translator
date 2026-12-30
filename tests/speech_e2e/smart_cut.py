#!/usr/bin/env python3
"""按意思切段（D-001D）的 Python 对照，和 app/src/main/java/com/offlinetranslator/app/cut/ 逐个对应：
SentenceEnd（句末小模型）、CutRule、PauseScorer（停顿打分）、TenVad（说话检测）、quietest（找最轻处）、SmartCut（切段逻辑）。
两边读同一批权重 app/src/main/assets/cut/。改了一边要同步另一边，SmartCutMirrorTest 用 gen_smart_cut_expected.py 生成的数据核对。

整链路测试用法：
    vad = TenVad(); probs = vad.windows(x, threshold)        # x：16 kHz、-1～1
    cuts = run(x, probs, "en", recognize)                    # recognize(b, e) -> (text, tokens, times)，b、e 是采样位置
"""
import math
import os
import re
import struct
from collections import deque
from dataclasses import dataclass

import numpy as np

ASSETS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "assets", "cut")
RATE, WINDOW = 16000, 512
FRAME = WINDOW / RATE


def _sig(x):
    return 1 / (1 + np.exp(-x))


class SentenceEnd:
    def __init__(self, lang):
        b = open(os.path.join(ASSETS, f"end-{lang}.bin"), "rb").read()
        n, self.left, self.right, d, h, m, t = struct.unpack(">7i", b[:28])
        at = 28 + t
        self.vocab = {w: i + 2 for i, w in enumerate(b[28:at].decode().split("\n"))}
        scale = np.frombuffer(b, ">f4", n, at).astype(np.float32)
        at += 4 * n
        self.emb = np.frombuffer(b, np.int8, n * d, at).reshape(n, d) * scale[:, None]
        at += n * d
        out = []
        for shape in ((3 * h, d), (3 * h, h), (3 * h,), (3 * h,), (m, h + self.right * d), (m,), (3, m), (3,)):
            k = int(np.prod(shape))
            out.append(np.frombuffer(b, ">f4", k, at).astype(np.float32).reshape(shape))
            at += 4 * k
        self.wih, self.whh, self.bih, self.bhh, self.w0, self.b0, self.w1, self.b1 = out
        self.h = h

    def probs(self, before, after):
        """[句中, 逗号处, 句末]"""
        ids = [self.vocab.get(w, 1) for w in before[-self.left:]]
        n, h = self.h, np.zeros(self.h, np.float32)
        for i in [0] * (self.left - len(ids)) + ids:
            a, b = self.wih @ self.emb[i] + self.bih, self.whh @ h + self.bhh
            g = _sig(a[:2 * n] + b[:2 * n])
            c = np.tanh(a[2 * n:] + g[:n] * b[2 * n:])
            h = (1 - g[n:]) * c + g[n:] * h
        r = [self.vocab.get(w, 1) for w in after[:self.right]]
        f = np.concatenate([h] + [self.emb[i] for i in r + [0] * (self.right - len(r))])
        o = self.w1 @ np.maximum(self.w0 @ f + self.b0, 0) + self.b1
        o = np.exp(o - o.max())
        return o / o.sum()


EN_OPEN = set("a an the and but or nor so because if that which who whose where when while as than of to in on at by for from with into about like is are was were am be been "
              "isn't aren't wasn't weren't don't doesn't didn't won't can't couldn't wouldn't shouldn't i'm you're we're they're he's she's it's that's there's i've you've we've "
              "my your his her our their its very really actually just basically not no".split())
ZH_OPEN = tuple("和 跟 把 被 在 就 也 都 很 因为 所以 但是 如果 而且 或者 以及 对于 关于 然后 那个 这个 就是 不 没 一个 比如 比如说 可能 还 又 再 最 太 更 从 向 给 让 与 而 并 且 "
                "虽然 不过 只 才 每 其实 的话 的话呢 就是说 呃 嗯 同时 同时呢 的时候 一般来讲 一般来说 什么什么 代表着是 是因为".split())
FUNCTION_WORDS = set("a an the to of in on at for with from by and but or so because that which who if when while as than is are was were be been am do does did have has had will would can could "
                     "should may might must i you he she we they it my your his her our their this these those not no very just like um uh well".split())


ZH_PRONOUNS = ("我们", "你们", "他们", "她们", "它们", "咱们", "我", "你", "他", "她", "它", "您", "咱", "这", "那")
ZH_OBJ_VERBS = set("上乎了于交亲令任住信偿入击动助励勾厌发受吃合吸吻告呼哄喜复夸如嫌害尝干应开弃弄引归待心怪恨想惹成打托扰找护抱拜拽拾掉接插摸撩操救教有杀楚欢止死求满烦爱理疼看着睡瞧碰磨笑等答管系紧约绑罚舔著要见解讪记识诉谅谢走起蹭迎近还迷逼醒重问闻陪随顶顾骂骑骗")


def zh_pronoun_open(text):
    """停在“我/你/他/这/那”上算没说完，除非人称代词前一个字是常带宾语的动词（和 App CutRule.zhPronounOpen 一致）"""
    raw = text.rstrip()
    while raw and not raw[-1].isalnum():
        raw = raw[:-1].rstrip()
    p = next((p for p in ZH_PRONOUNS if raw.endswith(p)), None)
    if p is None:
        return False
    if p in ("这", "那"):
        return True
    b = raw[:-len(p)][-1:]
    return not b or not ("\u4e00" <= b <= "\u9fff") or b not in ZH_OBJ_VERBS


def split_units(text, by_char):
    if by_char:
        return re.findall(r"[a-z0-9']+|[\u4e00-\u9fff]", text.lower())
    return [w for w in (re.sub(r"[^a-z0-9']", "", v) for v in text.lower().split()) if w]


class CutRule:
    def __init__(self, lang):
        self.lang, self.model = lang, SentenceEnd(lang)
        self.left_words, self.right_words, self.words_after, self.min_seconds, self.comma, self.lag = {
            "en": (15, 3, 2, 2.5, 0.3, 0.4), "zh": (23, 5, 4, 2.0, 0.8, 0.0)}[lang]

    def units(self, text):
        return split_units(text, self.lang == "zh")

    def finished(self, text):
        if self.lang == "zh":
            t = "".join(self.units(text))
            return bool(t) and not t.endswith(ZH_OPEN) and not zh_pronoun_open(text)
        t = text.strip()
        if not t or t.endswith(("...", "…", ",", "-", "—")):
            return False
        w = [v for v in (re.sub(r"[^a-z']", "", u) for u in t.lower().split()) if v]
        return bool(w) and w[-1] not in EN_OPEN


@dataclass
class Heard:
    text: str
    words: list          # [文字（带后面的标点）, 开始, 最后一小截]
    last_sound: float
    turn: float = None   # 停顿处只听声音得的分（TurnSense），有它就不看文字

    @staticmethod
    def of(text, tokens, times, start, by_char):
        out, sound = [], None
        for k, at in zip(tokens, times):
            raw = k.replace("▁", " ")
            t = raw.strip()
            at = math.floor((start + at) * 1000 + 0.5) / 1000
            if t and any(c not in ".,?!" for c in t):
                sound = at
            if by_char:
                if not t:
                    continue
                if all(c in "。？！?!，,、；：;.…" for c in t):
                    if out:
                        out[-1][0] += t
                else:
                    out.append([t, at, at + 0.2])
            elif raw.startswith(" ") or not out:
                out.append([t, at, at])
            else:
                out[-1][0] += raw
                out[-1][2] = at
        return Heard(text, [w for w in out if w[0]], sound)

    @staticmethod
    def within(tokens, times, lo, hi, by_char, prev="", said="", sure=False):
        """只留开始时刻在 [lo, hi) 里的词（秒，从这截录音开头算），接成文字；prev = 紧挨着的前一段的文字，切口上的词拿它对一下；
        said = 下刀前这一段单独认出来的文字，段尾按它对；sure = 它的最后一个字和草稿一样"""
        words = []
        for k, at in zip(tokens, times):
            raw = k.replace("▁", " ")
            glue = all(c in "。？！?!，,、；：;.…" for c in raw.strip()) if by_char else not raw.startswith(" ")
            if glue and words:
                words[-1][0] += raw
            else:
                words.append([raw, at])
        first = next((i for i, w in enumerate(words) if w[1] >= lo), len(words))
        end = next((i for i, w in enumerate(words) if w[1] >= hi), len(words))
        more = ""
        if first < end and said.strip():
            end, more = Heard._tail(words, end, hi, by_char, said, sure)
        if 0 < first < end and prev.strip():
            first = Heard._seam([w for w, _ in words], first, end, by_char, prev)
        text = re.sub(r"\s+", " ", "".join(w for w, _ in words[first:end])).strip()
        return text.rstrip("。？！?!，,、；：;.…") + more if more and text else text

    @staticmethod
    def _tail(words, end, hi, by_char, said, sure):
        """这段到第几个词为止、末尾要补哪个字：刀离下一句第一个字常常不到识别时刻的一格，按单独听这一段停在哪个字对（Heard.tail）"""
        def unit(i):
            return "".join(split_units(words[i][0], by_char)) if 0 <= i < len(words) else ""
        p = split_units(said, by_char)
        if not p or unit(end - 1) == p[-1]:
            return end, ""
        # 句号打在这个词后面、前面没有（“…the feet today.”，单独听漏了 today）：词是这一句的，不挪
        ends = lambda i: words[i][0].strip()[-1:] in tuple("。？！?!.")
        if unit(end - 2) == p[-1] and hi - words[end - 1][1] < 0.1 and (not ends(end - 1) or ends(end - 2)):
            return end - 1, ""
        if unit(end) == p[-1] and words[end][1] - hi < 0.1:
            return end + 1, ""
        if by_char and sure and len(p) >= 2 and unit(end - 1) == p[-2]:
            return end, p[-1]
        return end, ""

    @staticmethod
    def _seam(words, first, end, by_char, prev):
        """开头的词前一段末尾已经有了、录音里只说了一遍 → 去掉；中间漏了一个词 → 补上"""
        u, p = ["".join(split_units(w, by_char)) for w in words], split_units(prev, by_char)[-2:]
        for n in range(len(p), 0, -1):
            if first + n >= end or u[first:first + n] != p[-n:] or u[max(0, first - n):first] == p[-n:]:
                continue
            if prev.strip()[-1] in "。？！?!." and words[first + n - 1].strip()[-1] not in "。？！?!，,、；：;.…":
                return first
            return first + n
        if first >= 3 and len(p) == 2 and u[first - 1] and u[first - 1] != p[1] and u[first - 3:first - 1] == p:
            return first - 1
        return first

    @staticmethod
    def suspect(tokens, times, lo, hi):
        """连着前一段一起听，这一段 [lo, hi) 的开头像是被模型跳过了：空了 0.3 秒以上才出字，或者每秒不到 2.5 个字"""
        at = [t for k, t in zip(tokens, times) if lo <= t < hi and _letters(k)]
        return not at or at[0] - lo >= 0.3 or len(at) / (hi - lo) < 2.5

    @staticmethod
    def refill(kept, alone, prev):
        """中文：[kept] = 连着前一段一起听、按时刻留下的字；[alone] = 只听这一段得到的字；[prev] = 前一段的文字。
        两份比一下，把被跳过的字补回来。单独听的开头常把切口上那个字又认一遍，先和 prev 的末尾去重"""
        u, p, h = _letters(alone), _letters(prev), _letters(kept)
        n = next((n for n in range(min(4, len(u) - 1, len(p)), 0, -1) if p.endswith(u[:n])), 0)
        u, alone = u[n:], _drop(alone, n)
        if not h:
            return alone
        a, b = len(_solid(u)), len(_solid(h))
        if a - b >= max(2, 0.15 * b):
            return alone
        for off in (0, 1):   # 只少了开头一两个字；连着听的头一个字也可能认错了（“到底干什么”→“底干什么”）
            run = h[off:off + 2]
            x = u.find(run) - off
            if len(run) == 2 and 1 <= x <= 2:
                if _solid(u[:x]) and p[-1:] != u[x - 1]:
                    return alone[:len(alone) - len(_drop(alone, x))] + _drop(kept, 0)
                return kept
        return kept


_SOFT = "嗯啊哦呃额唉哎"
_CUT_PUNCT = "。？！?!，,、；：;.… "


def _letters(t):
    return re.sub(r"[^\u4e00-\u9fffa-zA-Z0-9]", "", t)


def _solid(t):
    return "".join(c for c in t if c not in _SOFT)


def _drop(t, n):
    """去掉前 n 个字（标点不算字），再去掉露在最前面的标点"""
    i = 0
    while n > 0 and i < len(t):
        n -= 1 if _letters(t[i]) else 0
        i += 1
    return t[i:].lstrip(_CUT_PUNCT)


def joins(rule, tail, after):
    """SentenceJoin.joins：前一段最后一片和紧接着的一段是不是一句话"""
    l, r = rule.units(tail), rule.units(after)
    if not l or not r:
        return False
    if len(l) >= 4 and len(l) == len(r) and sum(x != y for x, y in zip(l, r)) * 6 <= len(l):   # 同一句话又说一遍：是两句
        return False
    if rule.lang == "en":
        if tail.strip()[-1] not in ".?!" or after.strip()[0].islower():
            return True
        return r[0] not in ("and", "but", "so", "because") and rule.model.probs(l, r)[2] < 0.25
    return rule.model.probs(l, r)[2] < 0.4


def split_tail(piece, lang, clause=False):
    """TurnWindow.splitTail / splitTailTight：说完整的句子 + 后面没说完的半句（中文没句号就整段当半句；
    clause：D-037L 试过的只留最后一个小句，12-28 长段测评更差，留作对照）"""
    t = piece.strip()
    if lang == "zh" and clause and not re.search(r"[。！？?!](?=.)", t):
        m = list(re.finditer(r"[，,、；;：:](?=.)", t))   # 没有句号时只把最后一个小句当半句（D-037L）
        return (t[:m[-1].end()].strip(), t[m[-1].end():].strip()) if m else ("", t)
    m = list(re.finditer(r"[。！？?!](?=.)" if lang == "zh" else r"(?<![A-Z])(?<!\bMr)(?<!\bMrs)(?<!\bMs)(?<!\bDr)(?<!\bSt)(?<!\bvs)(?<!\betc)[.!?][\"”’)]*\s+(?=\S)", t))
    return (t[:m[-1].end()].strip(), t[m[-1].end():].strip()) if m else ("", t)


def prosody(x):
    """说话停下之前（最多 4 秒）的音调、音量走势，10 个数"""
    win, hop = 640, 160
    n = max(0, 1 + (len(x) - win) // hop)
    if n < 20:
        return np.zeros(10, np.float32)
    f = np.lib.stride_tricks.sliding_window_view(x.astype(np.float64), win)[::hop][:n]
    f = f - f.mean(1, keepdims=True)
    en = (f * f).sum(1)
    ac = np.stack([(f[:, :win - k] * f[:, k:]).sum(1) for k in range(RATE // 400, RATE // 70)], 1)
    f0 = np.where((en >= 1e-4) & (ac.max(1) / (en + 1e-9) > 0.45), RATE / (ac.argmax(1) + RATE // 400), 0.0)
    voiced = int((f0 > 0).sum())
    ref = float(np.median(np.log(f0[f0 > 0]))) if voiced > 5 else 0.0
    tail = lambda k: np.log(f0[-k:][f0[-k:] > 0])
    slope = lambda y: float(np.polyfit(np.arange(len(y)), y, 1)[0])
    l20, l50 = tail(20), tail(50)
    k = n - 1
    while k >= 0 and f0[k] <= 0:
        k -= 1
    j = k
    while j >= 0 and f0[j] > 0:
        j -= 1
    loud = np.log(en + 1e-6)
    return np.array([
        l20.mean() - ref if len(l20) else 0, slope(l50) * 100 if len(l50) > 8 else 0, l50.min() - ref if len(l50) else 0,
        (k - j) / 100, (n - 1 - k) / 100, loud[-20:].mean() - np.percentile(loud, 80), slope(loud[-50:]) * 100 if n >= 50 else 0,
        (f0[-100:] > 0).mean(), ref, voiced / n], np.float32)


class PauseScorer:
    def __init__(self, rule):
        self.rule = rule
        if rule.lang == "en":
            lines = open(os.path.join(ASSETS, "pause-en.txt")).read().strip().split("\n")
            self.base = float(lines[0])
            self.trees = [[float(n[1:]) if n[0] == "=" else (int(n.split(":")[0]), float(n.split(":")[1]), int(n.split(":")[2]), int(n.split(":")[3]))
                           for n in l.split(" ")] for l in lines[1:]]

    def tree(self, f):
        s = self.base
        for t in self.trees:
            n = t[0]
            while isinstance(n, tuple):
                n = t[n[2] if float(f[n[0]]) <= n[1] else n[3]]
            s += n
        return 1 / (1 + math.exp(-s))

    def score(self, heard, open_from, speech_end, sound):
        r = self.rule
        if r.lang == "zh":
            w = r.units(heard.text)
            if not w:
                return 0.0
            if not r.finished(heard.text):
                return 0.25
            q = r.model.probs(w, [])
            return float(q[2] + 0.7 * q[1])
        t = heard.text.strip()
        w = r.units(t)
        p, p2, tail = r.model.probs(w, []), r.model.probs(w[:-1], []), t[-1]
        since = 0
        for v in reversed(t.split()[:-1]):
            if v[-1] in ".?!":
                break
            since += 1
        gap = speech_end - heard.last_sound if heard.last_sound is not None else 2.0
        f = [p[2], p[1], p[0], p2[2], tail in ".!", tail == "?", tail == ",", bool(w) and w[-1] in FUNCTION_WORDS,
             len(w), since, min(gap, 3.0), min(speech_end - open_from, 20.0)]
        return self.tree(np.concatenate([np.array(f, np.float32), prosody(sound())]))


class TurnSense:
    """中文停顿处“说完没有”只听声音（TurnSense.kt）：最后 8 秒 → 80 维 fbank，7 帧拼 1、隔 6 帧取 1 → 模型给 说完/没说完/不是话 三个概率，取前两个的差（-1～1）"""
    SECONDS, DONE, OPEN = 8, 0.79, -0.24

    def __init__(self, model=None):
        b = open(os.path.join(ASSETS, "turn-mvn.bin"), "rb").read()
        self.shift, self.scale = (np.frombuffer(b, ">f4", 560, at).astype(np.float32) for at in (4, 2248))
        mel = lambda f: 1127 * np.log(1 + f / 700)
        lo, hi = mel(20.0), mel(8000.0)
        d, m = (hi - lo) / 81, mel(np.arange(256) * RATE / 512)
        self.mel = np.maximum(0, np.stack([np.minimum((m - lo - i * d) / d, (lo + (i + 2) * d - m) / d) for i in range(80)])).astype(np.float32)
        self.session = None
        if model:
            import onnxruntime as ort
            o = ort.SessionOptions()
            o.intra_op_num_threads = 1
            self.session = ort.InferenceSession(model, o)

    def features(self, x):
        x = x[-self.SECONDS * RATE:].astype(np.float64) * 32768
        f = np.lib.stride_tricks.sliding_window_view(x, 400)[::160]
        f = f - f.mean(1, keepdims=True)
        f = np.concatenate([f[:, :1] * 0.03, f[:, 1:] - 0.97 * f[:, :-1]], 1) * (0.54 - 0.46 * np.cos(2 * np.pi * np.arange(400) / 399))
        p = np.abs(np.fft.rfft(f, 512)[:, :256]) ** 2
        a = np.log(np.maximum(p @ self.mel.T, np.finfo(np.float32).eps)).astype(np.float32)
        at = np.clip(np.arange(-(-len(a) // 6))[:, None] * 6 + np.arange(-3, 4), 0, len(a) - 1)
        return (a[at].reshape(len(at), -1) + self.shift) * self.scale

    def score(self, x):
        if len(x) < 400:
            return None
        f = self.features(x)
        p = self.session.run(None, {"feats": f[None], "feat_lengths": np.array([len(f)], np.int64)})[0][0]
        return float(p[0] - p[1])

    @classmethod
    def chance(cls, z):
        """换算成停顿打分那把尺（SmartCut 的 0.6 / 0.3 两道门槛）"""
        return 0.9 if z >= cls.DONE else 0.1 if z < cls.OPEN else 0.45


def quietest(x, lo, hi, win):
    """[lo, hi] 秒之间连着 win 秒能量最小处的中点（秒）；范围太短就取正中"""
    a, b = (min(max(int(v * RATE), 0), len(x)) for v in (lo, hi))
    if b - a < int(2 * win * RATE):
        return (lo + hi) / 2
    n = int(win * RATE)
    s = np.concatenate([[0], np.cumsum(x[a:b].astype(np.float64) ** 2)])
    at = np.arange(0, len(s) - n, 160)
    return (a + int(at[np.argmin(s[at + n] - s[at])]) + n / 2) / RATE


BESIDE = os.environ.get("E2E_BESIDE", "1") != "0"   # D-010D 旁边小声的人声要求更严；=0 做对照


def faint_gate(p, faint, sure=0.5, windows=2, keep=10.0):
    """FaintGate.kt：很小声的窗里，最近 keep 秒内连着 windows 窗到过 sure（真有人说话）的才放宽门槛"""
    out, run, since = np.zeros(len(p), bool), 0, None
    for i, v in enumerate(p):
        run = run + 1 if v >= sure else 0
        since = 0 if run >= windows else None if since is None else since + 1
        out[i] = bool(faint[i]) and since is not None and since * 512 <= keep * 16000
    return out


def beside_gate(p, x, usual, gap=12.0, strict=0.8, clear=4, fade=0.032, capped=None):
    """BesideGate.kt（capped = 每窗放大是不是封顶还不够，这些窗不管）：比刚才说话的人小声 gap dB 以上的窗，门槛提到 strict；连着 clear 窗都过了就放行到他说完。返回每窗的门槛"""
    level = 10 * np.log10((np.asarray(x[:len(p) * 512], np.float64).reshape(-1, 512) ** 2).mean(1) + 1e-10)
    out = np.broadcast_to(np.asarray(usual, np.float32), len(p)).copy()
    voice, run, low, ok, recent = -200.0, 0, 0, False, deque([-200.0] * 5, maxlen=5)
    for i, v in enumerate(p):
        recent.append(level[i])
        voice -= fade
        far = max(recent) < voice - gap
        run = run + 1 if v >= strict else 0
        low = low + 1 if v < 0.3 else 0
        if low >= 19 or not far:
            ok = False
        elif run >= clear:
            ok = True
        if v >= 0.5 and level[i] > voice:
            voice = level[i]
        if far and not ok and not (capped is not None and capped[i]):
            out[i] = max(out[i], strict)
    return out


def scaled(p, threshold):
    """TenVad.scaled：把门槛换算到 0.5"""
    return np.where(p >= threshold, 0.5 + 0.5 * (p - threshold) / (1 - threshold), 0.5 * p / threshold).astype(np.float32)


class TenVad:
    """每 256 个采样一步；[windows] 每 512 个采样取两步里大的，门槛换算到 0.5"""

    def __init__(self):
        b, at, w = open(os.path.join(ASSETS, "ten-vad.bin"), "rb").read(), 0, []
        while at < len(b):
            n = struct.unpack(">i", b[at:at + 4])[0]
            w.append(np.frombuffer(b, ">f4", n, at + 4).astype(np.float32))
            at += 4 + 4 * n
        self.mean, self.scale, self.window = w[:3]
        self.k0, self.p0, self.b0 = w[3].reshape(3, 3), w[4], w[5]
        self.conv = [(w[6].reshape(16, 3), w[7].reshape(16, 16), w[8], 1), (w[9].reshape(16, 3), w[10].reshape(16, 16), w[11], 0)]
        self.lstm = [(w[12].reshape(256, 80), w[13].reshape(256, 64), w[14][:256] + w[14][256:]), (w[15].reshape(256, 64), w[16].reshape(256, 64), w[17][:256] + w[17][256:])]
        self.d1, self.d1b, self.d2, self.d2b = w[18].reshape(128, 32), w[19], w[20], w[21][0]
        top = 2595 * math.log10(1 + 8000 / 700)
        e = [int(700 * (10 ** (top * i / 41 / 2595) - 1) * 1025 / 16000) for i in range(42)]
        self.mel = np.zeros((40, 513), np.float32)
        for i in range(40):
            for j in range(e[i] + 1, e[i + 2]):
                self.mel[i, j] = (j - e[i]) / (e[i + 1] - e[i]) if j <= e[i + 1] else (e[i + 2] - j) / (e[i + 2] - e[i + 1])

    def steps(self, x, warm=0):
        """warm：先拿开头这么多采样垫听一遍、结果不要（TenVad.warm：刚开始那几窗会把放大过的底噪当成人声）"""
        if warm:
            return self.steps(np.concatenate([x[:warm], x]))[warm // 256:]
        n = len(x) // 256
        y = np.concatenate([np.zeros(513, np.float32), x[:n * 256].astype(np.float32) * 32768])
        # 预加重的“上一个采样”在每一步开头取的是上一步窗口的最后一个，照 App（官方也这样）
        f = np.lib.stride_tricks.sliding_window_view(y[1:], 768)[::256][:n].copy()
        prev = np.concatenate([np.concatenate([[0], f[:-1, -1]])[:, None], f[:, :-1]], 1)
        spec = np.abs(np.fft.rfft((f - 0.97 * prev) * self.window, 1024)) ** 2
        m = np.zeros((n, 41), np.float32)
        m[:, :40] = np.log(spec @ self.mel.T + 1e-10) - 20.794415
        m = (m - self.mean) * self.scale
        m = np.concatenate([np.zeros((2, 41), np.float32), m])
        a = sum(self.k0[r, k] * m[r:n + r, k:k + 39] for r in range(3) for k in range(3))
        v = np.maximum(a[:, None] * self.p0[:, None] + self.b0[:, None], 0)
        v = np.stack([v[:, :, 2 * i:2 * i + 3].max(2) for i in range((v.shape[2] - 3) // 2 + 1)], 2)
        for k, p, b, pad in self.conv:
            v = np.pad(v, ((0, 0), (0, 0), (pad, 1)))
            d = np.stack([(v[:, :, 2 * i:2 * i + 3] * k).sum(2) for i in range((v.shape[2] - 3) // 2 + 1)], 2)
            v = np.maximum(np.einsum("oc,nci->noi", p, d) + b[:, None], 0)
        flat, s, out = v.transpose(0, 2, 1).reshape(n, -1), [np.zeros(64, np.float32) for _ in range(4)], np.zeros(n, np.float32)
        for t in range(n):
            u = flat[t]
            for i, (wx, wh, b) in enumerate(self.lstm):
                g = wx @ u + wh @ s[2 * i] + b
                s[2 * i + 1] = _sig(g[128:192]) * s[2 * i + 1] + _sig(g[:64]) * np.tanh(g[192:])
                u = s[2 * i] = _sig(g[64:128]) * np.tanh(s[2 * i + 1])
            out[t] = _sig(np.maximum(np.concatenate([s[2], s[0]]) @ self.d1 + self.d1b, 0) @ self.d2 + self.d2b)
        return out

    def windows(self, x, threshold=0.5, faint=None, faint_threshold=0.3, beside=False, capped=None, warm=0):
        """faint：每一窗是不是很小声；是、而且最近确实听到过人说话（faint_gate）才用 faint_threshold；
        beside：比刚才说话的人小声很多的窗要求更严（beside_gate）"""
        p = self.steps(x, warm)
        p = p[:len(p) // 2 * 2].reshape(-1, 2).max(1)
        if faint is not None:
            threshold = np.where(faint_gate(p, faint), faint_threshold, threshold)
        return scaled(p, beside_gate(p, x, threshold, capped=capped) if beside else threshold)


class SmartCut:
    """逐窗喂说话概率；回调和常数的含义见 SmartCut.kt"""
    PRE_ROLL, CHECK, WAIT_FAST, WAIT_MID, WAIT_SLOW, SCORE_DONE, SCORE_OPEN, SCORE_SPAN = 0.3, 0.2, 0.25, 0.55, 1.3, 0.6, 0.3, 12.0
    HOLD_PRE_ROLL, PAUSE_PATIENCE = 2.0, 0.9
    TOP_ZH = 0.8
    TEXT_AFTER, SCORE_TEXT = 0.35, 0.4   # 只听声音说“没说完”时再看文字（SmartCut.TEXT_AFTER / SCORE_TEXT）
    PRE_ROLL_EN = 1.0   # SmartCut.PRE_ROLL（英语等；中文 PRE_ROLL_ZH = 0.3，另在 SmartLine 多带 0.7 秒）
    MIN_SPEECH, DRAFT_AFTER, DRAFT_EVERY, TOP, LOW, DIP, HARD, LONG_PATIENCE = 0.25, 3.5, 0.5, 0.95, 0.65, 0.3, 16.0, 2.5

    # 听出换了语言就在停顿处切：又说了 SWITCH_AFTER 秒先听一遍，像是换了，说到 SWITCH_SURE 秒（或又停下）再听一遍，两遍都是才切（SmartCut.SWITCH_*）
    SWITCH_AFTER, SWITCH_SURE, SWITCH_GAP, SWITCH_HEAD = 1.0, 1.7, 0.15, 1.0

    CAPTION = {"HARD": 8.0, "WAIT_SLOW": 0.8, "TOP_ZH": 0.7}   # 实时字幕（中文）切得快一些：CutPace.CAPTION

    def __init__(self, rule, ask, cut, quiet, score, from_start=False, two_way=False, pace=None):
        self.__dict__.update(pace or {})   # 切得快慢（CutPace）：盖住同名的默认值
        self.from_start, self.two_way = from_start, two_way
        self.rule, self.ask, self.cut, self.quiet, self.score = rule, ask, cut, quiet, score
        self.pre_roll = self.PRE_ROLL if rule.lang == "zh" or two_way else self.PRE_ROLL_EN
        self.gap, self.gap_next, self.gap_look = None, math.inf, 1   # 这段里最近一次停顿（停在哪, 又开口的时刻）；什么时候听前后是不是换了语言，第几遍
        self.frames, self.now, self.open, self.last_cut, self.silence, self.speech_end, self.speech = 0, 0.0, -1.0, 0.0, 0.0, 0.0, 0.0
        self.wait, self.pause_asked, self.pause_no, self.next_draft, self.epoch, self.draft_busy, self.long_asked = -1.0, False, 0, 0.0, 0, False, -1.0
        self.rejected, self.long_spots, self.long_next, self.recent = deque(maxlen=32), [], 0, []
        self.doubt, self.text_of = False, -1
        self.said, self.long_said = "", ""   # 回头切的这一刀左边单独认出来是什么字；只在 cut 回调里有意义
        self.missed = {}   # 打分还没回来就又开口的停顿：编号 → (停在哪, 停了多久, 又开口的时刻, 那时说了多少)

    def window(self, prob):
        self.recent.append(float(prob))
        began = self.frames * FRAME
        self.frames += 1
        self.now = now = self.frames * FRAME
        speaking = prob >= 0.5
        if speaking:
            if self.open < 0:
                self.open = max(self.last_cut, began - (self.HOLD_PRE_ROLL if self.from_start and self.last_cut == 0 else self.pre_roll))
                self.speech, self.next_draft, self.draft_busy, self.long_asked = 0.0, self.open + self.DRAFT_AFTER, False, -1.0
                self.epoch += 1
            texting = self.text_of == self.pause_no
            if self.pause_asked and (self.wait < 0 and self.silence >= self.WAIT_FAST or texting and self.silence >= self.WAIT_MID):
                self.missed[self.pause_no] = (self.speech_end, self.silence, began, self.speech)
            elif self.pause_asked and texting:
                self.text_of = -1
            if self.silence >= self.SWITCH_GAP and self.speech > 0:
                self.gap, self.gap_next, self.gap_look = (self.speech_end, began), began + self.SWITCH_AFTER, 1
            self.speech += FRAME
            self.speech_end, self.silence = now, 0.0
            if self.pause_asked:
                self.pause_asked, self.wait = False, -1.0
            self.doubt = False
        else:
            self.silence += FRAME
        if self.open < 0:
            return
        if not speaking:
            if not self.pause_asked and self.silence >= self.CHECK:
                self.pause_asked = True
                if self.speech < self.MIN_SPEECH:
                    self.wait = self.WAIT_MID
                else:
                    self.pause_no += 1
                    self.ask(("pause", max(self.open, now - self.SCORE_SPAN), now, self.epoch, self.pause_no))
            if self.doubt and self.silence >= self.TEXT_AFTER:
                self.doubt, self.text_of = False, self.pause_no
                self.ask(("text", max(self.open, now - self.SCORE_SPAN), now, self.epoch, self.pause_no))
            if self._cut_at_pause():
                return
        if self.two_way and self.gap_next < math.inf and (now >= self.gap_next if speaking else self.gap_look == 2 and self.silence < self.CHECK):
            self.gap_next = math.inf
            if self.gap[0] - self.open >= self.SWITCH_HEAD:
                self.ask(("switch", self.open, now, self.epoch, (*self.gap, self.gap_look)))
                if self.open < 0:
                    return
        if self.long_asked < 0 and not self.draft_busy and now >= self.next_draft and now - self.open >= self.DRAFT_AFTER and (speaking or self.silence < self.CHECK):
            self.next_draft, self.draft_busy = now + self.DRAFT_EVERY, True
            self.ask(("draft", self.open, now, self.epoch, 0))
            if self.open < 0:
                return
        if now - self.open >= self.HARD:
            if self.long_asked < 0:
                self.long_asked, self.long_spots = now, []
                self.ask(("long", self.open, now, self.epoch, 0))
            elif now - self.long_asked >= self.LONG_PATIENCE:
                self._deliver(self.quiet(now - 4, now - 0.2, 0.096), True, "long-quiet")

    def _cut_at_pause(self):
        if not self.pause_asked:
            return False
        if self.wait < 0:
            if self.silence < self.PAUSE_PATIENCE:
                return False
            self._deliver(min(self.speech_end + 0.1, self.now), False, "pause-late")
            return True
        if self.silence < self.wait:
            return False
        self._deliver(min(self.speech_end + 0.1, self.now), False, {self.WAIT_FAST: "pause-fast", self.WAIT_SLOW: "pause-slow"}.get(self.wait, "pause-mid"))
        return True

    def _wait_for(self, kind, heard, end):
        if kind == "text":
            done = heard is not None and self.rule.finished(heard.text) and self.score(heard, self.open, end) >= self.SCORE_TEXT
            return self.WAIT_MID if done else self.WAIT_SLOW
        s = (0.5 if heard is None else TurnSense.chance(heard.turn) if heard.turn is not None
             else 0.0 if not heard.text.strip() else self.score(heard, self.open, end))
        return self.WAIT_FAST if s >= self.SCORE_DONE else self.WAIT_SLOW if s < self.SCORE_OPEN else self.WAIT_MID

    def _cut_late(self, kind, at, heard):
        """打分回来晚了、人已经接着说了：那次停顿够长就补切在那里，和识别没有延迟时一样"""
        if at not in self.missed:
            return
        end, gap, began, said = self.missed.pop(at)
        if gap < self._wait_for(kind, heard, end):
            return
        after, self.speech = self.speech - said, said
        self._deliver(min(end + 0.1, self.now), False, "pause-back")
        self.open, self.speech = max(self.last_cut, began - self.pre_roll), after
        self.next_draft = max(self.open + self.DRAFT_AFTER, self.now)

    def reply(self, a, heard):
        kind, _, to, epoch, at = a
        if epoch != self.epoch or self.open < 0:
            return
        if kind == "switch":
            if heard:   # 停顿前后是两种语言：换人了，切在停顿处，后面接着算下一段
                end, began, look = at
                if look == 1:   # 只听了一秒，容易听错：再听一遍才算
                    if self.gap == (end, began):
                        self.gap_look, self.gap_next = 2, began + self.SWITCH_SURE
                    return
                cut = min(end + 0.1, (end + began) / 2)
                self._deliver(cut, False, "switch")
                self.open, self.speech = max(cut, began - self.pre_roll), max(self.speech_end - began, FRAME)
                self.next_draft = max(self.open + self.DRAFT_AFTER, self.now)
        elif kind == "pause":
            if not self.pause_asked or at != self.pause_no:
                self._cut_late(kind, at, heard)
                return
            self.wait = self._wait_for(kind, heard, self.speech_end)
            self.doubt = heard is not None and heard.turn is not None and heard.turn < TurnSense.OPEN
            self._cut_at_pause()
        elif kind == "text":
            if at != self.text_of:
                return
            self.text_of = -1
            if not self.pause_asked or at != self.pause_no:
                self._cut_late(kind, at, heard)
                return
            self.wait = min(self.wait, self._wait_for(kind, heard, self.speech_end))
            self._cut_at_pause()
        elif kind == "draft":
            sp = self._spots(heard.words, to, False) if heard else []
            if not sp:
                self.draft_busy = False
                return
            best = max(sp, key=lambda z: z[1])
            self.tail = best[2] if self.rule.lang == "zh" else None   # 英语没量过，不查
            self.ask(("check", self.open, best[0], self.epoch, best[0]))
        elif kind == "long":
            words = heard.words if heard else []
            self.long_spots = sorted((z for z in self._spots(words, to, True) if z[0] >= to - 9), key=lambda z: -z[1])
            self.long_next = 0
            if self.long_spots:
                self.ask(("check", self.open, self.long_spots[0][0], self.epoch, self.long_spots[0][0]))
                return
            near = [w for w in words if to - 6 <= w[1] <= to - 0.3]
            if len(near) > 1:
                p, q = max(zip(near, near[1:]), key=lambda z: z[1][1] - z[0][2])
                self._deliver((p[2] + q[1]) / 2 + 0.05, True, "long-gap")
            else:
                self._deliver(self.quiet(to - 4, to - 0.2, 0.096), True, "long-gap")
        else:
            whole = heard is not None and self.rule.finished(heard.text)
            if whole and not self.long_spots and self.tail and self.rule.units(heard.text)[-1] != self.tail:
                whole = False   # 草稿和单独听左半句，句尾的字对不上：多半漏字、听错了，先不切
            if whole:
                self.said = heard.text
            if self.long_spots:
                if self.long_next == 0:
                    self.long_said = heard.text if heard else ""
                self.long_next += 1
                if whole:
                    self._deliver(at, True, "long-sentence")
                elif self.long_next < min(3, len(self.long_spots)):
                    n = self.long_spots[self.long_next][0]
                    self.ask(("check", self.open, n, self.epoch, n))
                else:
                    self.said = self.long_said
                    self._deliver(self.long_spots[0][0], True, "long-sentence")
            elif whole:
                self._deliver(at, True, "sentence")
            else:
                self.draft_busy = False
                self.rejected.append(at)

    def finish(self):
        if self.open >= 0:
            if self.speech >= self.MIN_SPEECH:
                self._deliver(self.now, False, "stop")
            else:
                self.open = -1.0
                self.epoch += 1

    def _deliver(self, at, keep, why):
        start, had = self.open, self.speech
        self.last_cut = at
        if self.gap and self.gap[1] <= at:
            self.gap_next = math.inf
        self.epoch += 1
        self.wait, self.pause_asked, self.draft_busy, self.long_asked, self.long_spots = -1.0, False, False, -1.0, []
        self.doubt, self.text_of = False, -1
        self.missed.clear()
        if keep:
            self.open, self.speech, self.next_draft = at, max(0.3, self.now - at), self.now + self.DRAFT_EVERY
        else:
            self.open = -1.0
        if (had >= self.MIN_SPEECH or keep) and at - start >= 0.25:
            self.cut(start, at, keep, why)
        self.said = ""

    def _spots(self, words, heard_to, must):
        r, out = self.rule, []
        after = 1 if must else r.words_after
        units = [r.units(w[0]) for w in words]
        top = self.TOP_ZH if r.lang == "zh" else self.TOP   # SmartCut.TOP_ZH
        need = 0.0 if must else top - (top - self.LOW) * min(max((heard_to - self.open - 4) / 7, 0.0), 1.0)
        for k in range(1, len(words) - after):
            nxt = words[k + 1][1]
            if nxt - self.open < r.min_seconds or heard_to - nxt < 0.4:
                continue
            left = [u for w in units[max(0, k - r.left_words):k + 1] for u in w]
            right = [u for w in units[k + 1:k + 2 + r.right_words] for u in w][:r.right_words]
            q = r.model.probs(left, right)
            s = float(q[2]) + r.comma * float(q[1]) + (0.1 if words[k][0][-1] in ".?!。？！" else 0.0)
            if s < need:
                continue
            if r.lag == 0:
                at = min(max(nxt - 0.1, words[k][2] + 0.12), nxt - 0.02)
            else:
                hi = nxt - r.lag + 0.12
                lo = max(min(words[k][2] - r.lag + 0.05, hi - 0.15), hi - 0.6, self.open + 0.5)
                at = self.quiet(lo, hi, 0.048)
            a, b = int(max(at - 0.12, 0) / FRAME), min(int((at + 0.12) / FRAME) + 1, self.frames)
            s += self.DIP * (0.5 - min([1.0] + self.recent[max(a, self.frames - 1024):b]))
            if s < need or (not must and any(abs(at - z) < 0.2 for z in self.rejected)):
                continue
            out.append((at, s, left[-1] if left else ""))
        return out


def run(x, probs, lang, recognize, rule=None, turn=None, pace=None, saids=None):
    """整段录音从头跑到尾，识别当作马上出结果。turn = 停顿处只听声音打分（[TurnSense.score]，不识别）；pace = 切得快慢（SmartCut.CAPTION）。返回 [(从, 到, 下刀时刻, 原因)]（秒）；
    saids 给一个列表时依次记下每段下刀前单独认出来的文字（没有就是空）"""
    rule = rule or CutRule(lang)
    scorer, todo, cuts = PauseScorer(rule), deque(), []
    c = SmartCut(rule, todo.append, lambda b, e, keep, why: (cuts.append((b, e, c.now, why)), saids.append(c.said) if saids is not None else None), lambda lo, hi, w: quietest(x, lo, hi, w),
                 lambda h, o, e: scorer.score(h, o, e, lambda: x[max(0, int((e - 4) * RATE)):int(e * RATE)]), pace=pace)
    for p in probs:
        c.window(p)
        while todo:
            a = todo.popleft()
            z = turn(x[int(a[1] * RATE):int(a[2] * RATE)]) if turn and a[0] == "pause" else None
            if z is not None:
                c.reply(a, Heard("", [], None, z))
                continue
            r = recognize(int(a[1] * RATE), int(a[2] * RATE))
            c.reply(a, None if r is None else Heard.of(*r, int(a[1] * RATE) / RATE, lang == "zh"))
    c.finish()
    return cuts


SURE = 3.0   # 听满这么多秒认定的语种，这段里不再改（SmartLine.SURE_SECONDS）


def run_two(x, probs, rules, hear, tell, first):
    """中英轮流说、不知道是谁（SmartLine 的两语那路）：边听边认语种，用那种语言的规则；停顿前后语种不同就切开。
    rules = {语言: CutRule}；tell(从, 到, 参考语种) → 语种或 None；hear(语言, 从, 到) → (文字, 词元, 时刻)；first = 先当成哪种。
    返回 [(从, 到, 下刀时刻, 原因, 语种)]"""
    scorers, todo, cuts, sure = {k: PauseScorer(r) for k, r in rules.items()}, deque(), [], -1
    c = SmartCut(rules[first], todo.append, lambda b, e, keep, why: cuts.append((b, e, c.now, why, c.rule.lang)), lambda lo, hi, w: quietest(x, lo, hi, w),
                 lambda h, o, e: scorers[c.rule.lang].score(h, o, e, lambda: x[max(0, int((e - 4) * RATE)):int(e * RATE)]), two_way=True)
    for p in probs:
        c.window(p)
        while todo:
            a = todo.popleft()
            b, e = int(a[1] * RATE), int(a[2] * RATE)
            if a[0] == "switch":
                end, began, _ = a[4]
                left, right = tell(b, int(end * RATE), None), tell(max(int(began * RATE) - RATE // 10, 0), e, None)
                if left is not None and right is not None and left != right:
                    if a[4][2] == 2:
                        c.rule = rules[left]
                    c.reply(a, True)
                    if a[4][2] == 2:
                        c.rule = rules[right]
                continue
            # 这段已经听满 SURE 秒认定过了就不再每次判断（省一遍识别）
            if sure != c.epoch:
                lang = tell(b, e, c.rule.lang)
                if lang is not None:
                    c.rule = rules[lang]
                    if e - b >= RATE * SURE:
                        sure = c.epoch
            r = hear(c.rule.lang, b, e)
            c.reply(a, None if r is None else Heard.of(*r, b / RATE, c.rule.lang == "zh"))
    c.finish()
    return cuts
