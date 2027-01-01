#!/usr/bin/env python3
"""长段说话（一个人连着说十几秒到两分钟，中间有停顿）时，“边说边出字”的几种做法比准确和耗时（D-015，12-19）。

用户 12-19 原话：“说话时间长的时候能通过先翻译显示一部分译文和原文很好，但很容易失去前文的内容导致显示的识别和翻译不准确，
有没有两全其美的办法”“这样会不会导致延迟，还有分段即时显示能不能保证速度的前提下也提高准确”。

模拟方式：同一个人的连续几句真人录音（conv-*：同一段对话里同一个人连着说的几句，按原始间隔拼接）或长播报
（synth-ann-*：announce_long 一段 10 来句，句间停顿轮流取 0.35–1.8 秒）拼成一条长录音，按 App 的方式切段
（Silero 停顿 1.0 秒、最长 25 秒硬切、往前补 1 秒，app_chain.vad_segments），然后比：

识别（每一步 = 切出一段后屏幕上的原文；最后一步 = 定稿）
  A0 现状：每段单独识别，文字用 SpeechHold.join 接起来。
  A1-W 整轮重识别：同一轮里还没“定稿”的几段录音拼起来（段间垫 0.2 秒静音）一起重新识别，
       拼起来超过 W 秒就把前面的定稿（文字不再变），只重识别后面的。W=10/20/30。
翻译（输入是上面的识别结果；1.8B 贪心，和 App 同一份推理代码 mt_cli；只在涉及中文时有“上文”模板）
  M0 现状：前后几段并成一个气泡（同一个人一直在说、朗读一直压着——对现状最有利的情况），并起来超过 160 字（中日韩）/
       480 字母就另起一个气泡；每个气泡整体重译（>100 字切 ≤70 字的块，块之间不互相当上文），上文=前 2 个气泡的结尾 40 字。
  M1 每段独立（朗读关掉时、或用户停顿久一点朗读已放行时的现状）：每段自己一个气泡，上文=前 2 段。
  M2 提议：和 A1 同样的“定稿/未定稿”划分；未定稿部分每步整体重译，已定稿部分的译文不再变，并作为上文（结尾 60 字）带给后面。
  M2c 同 M2，且一段长文切块翻译时，后一块把前一块原文当上文。
指标：识别字/词错误率（参考=各句参考接起来，去标点）、最终译文 chrF（参考=各句中文参考接起来；只有外→中有参考）、
回改率（每一步屏幕上的译文被改掉的字数 ÷ 最终译文字数，越小越不闪）、最后一步耗时（说完到定稿要等的识别+翻译毫秒）、总计算量。

用法：
  PYTHONPATH=<jieba 源码目录> python3 tests/speech_e2e/longform_bench.py --data <放 conv-xx/、synth-ann-xx/ 的目录> \
      --models <模型目录> --mt-cli build-host/mt_cli --mt-model Hy-MT3-1.8B-Q4_K_M.gguf --langs en,ja,zh --out report.json
"""
import argparse
import json
import random
import re
import subprocess
import sys
import time
import wave
from collections import defaultdict
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent / "adult_dialogue"))
import app_chain as ac  # noqa: E402
sys.path.insert(0, str(HERE.parent / "adult_dialogue"))   # app_chain 会把 tests/bench 插到最前面，那边也有个 prompts.py，要再排到它前面
import segment as seg_py  # noqa: E402
import importlib.util as _iu  # noqa: E402
# app_chain 把 tests/bench 插到最前，那里也有一个 prompts.py（没有 base），按名字 import 会拿错；这里按路径取 adult_dialogue 那份
_sp = _iu.spec_from_file_location("ad_prompts", HERE.parent / "adult_dialogue" / "prompts.py")
prompts = _iu.module_from_spec(_sp)
_sp.loader.exec_module(prompts)

SR = 16000
GAP = np.zeros(int(0.2 * SR), dtype=np.float32)
PAUSES = (0.35, 0.6, 0.8, 1.2, 1.8)


def read_wav(p):
    with wave.open(str(p)) as w:
        assert w.getframerate() == SR and w.getnchannels() == 1, p
        return np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768


# ---------------------------------------------------------------- 测试流
def synth_streams(root: Path, lang):
    """synth-ann：announce_long 按 (段落, 语速) 分组，句间停顿按固定随机序列取"""
    d = root / f"synth-ann-{lang}" / lang
    if not d.exists():
        return []
    rows = [json.loads(x) for x in open(d / "manifest.jsonl")]
    groups = defaultdict(list)
    for r in rows:
        if r.get("style") == "announce_long":
            groups[(r["dlg"], r["rate"])].append(r)
    out = []
    for (dlg, rate), rs in sorted(groups.items()):
        rs.sort(key=lambda r: int(re.search(r"-(\d+)@", r["id"]).group(1)))
        rnd = random.Random(f"{dlg}@{rate}")
        parts, src, zh = [], [], []
        for i, r in enumerate(rs):
            if i:
                parts.append(np.zeros(int(rnd.choice(PAUSES) * SR), dtype=np.float32))
            parts.append(read_wav(d / r["wav"]))
            src.append(r.get("spoken") or r.get("text", ""))
            zh.append(r.get("zh", ""))
        parts.append(np.zeros(2 * SR, dtype=np.float32))
        out.append({"id": f"{dlg}@{rate}", "kind": "synth", "audio": np.concatenate(parts), "ref": src,
                    "zh": zh if all(zh) else None})
    return out


def spk(r):
    return str(r.get("speaker", "")).split("_")[-1]


def clip_streams(root: Path, lang, min_sec=18, limit=40):
    """没有对话时间轴的长录音（越南语 ViMD 采访/新闻，一条 12–30 秒、中间有自然停顿）：单条就是一条测试流"""
    d = root / f"conv-{lang}" / lang
    if not d.exists():
        return []
    rows = [json.loads(x) for x in open(d / "manifest.jsonl")]
    rows = [r for r in rows if not r.get("dlg") and r["dur"] >= min_sec][:limit]
    out = []
    for r in rows:
        x = np.concatenate([read_wav(d / r["wav"]), np.zeros(2 * SR, dtype=np.float32)])
        out.append({"id": r["id"], "kind": "clip", "audio": x, "ref": [r["text"]], "zh": None})
    return out


def edacc_streams(root: Path, min_sec=12, limit=80):
    """英语补充（D-016，R40）：EDACC 带口音的自由对话录音（real-en，一条 12–30 秒、中间有自然停顿），单条就是一条测试流"""
    d = root / "real-en" / "en"
    if not d.exists():
        return []
    rows = [json.loads(x) for x in open(d / "manifest.jsonl")]
    rows = [r for r in rows if r.get("corpus") == "edacc" and r["dur"] >= min_sec][:limit]
    out = []
    for r in rows:
        x = np.concatenate([read_wav(d / r["wav"]), np.zeros(2 * SR, dtype=np.float32)])
        out.append({"id": r["id"], "kind": "edacc", "audio": x, "ref": [r["text"]], "zh": None})
    return out


def conv_streams(root: Path, lang, min_sec=15, max_sec=120, limit=40):
    """conv：同一段对话里同一个人连着说（间隔 <3 秒）的几句，按原始间隔（夹在 0.25–2 秒）拼起来"""
    d = root / f"conv-{lang}" / lang
    if not d.exists():
        return []
    rows = [json.loads(x) for x in open(d / "manifest.jsonl")]
    seen, by = set(), defaultdict(list)
    for r in rows:
        k = (r.get("dlg"), r["text"])
        if k in seen or not r.get("dlg") or r.get("t0") is None:
            continue
        seen.add(k)
        by[r["dlg"]].append(r)
    runs = []
    for v in by.values():
        v.sort(key=lambda r: float(r["t0"]))
        cur = [v[0]]
        for a, b in zip(v, v[1:]):
            gap = float(b["t0"]) - float(a["t0"]) - a["dur"]
            if spk(b) == spk(a) and -0.5 < gap < 3 and sum(x["dur"] for x in cur) < max_sec:
                cur.append(b)
            else:
                runs.append(cur)
                cur = [b]
        runs.append(cur)
    runs = [r for r in runs if sum(x["dur"] for x in r) >= min_sec]
    runs.sort(key=lambda r: (r[0]["dlg"], float(r[0]["t0"])))
    out = []
    for run in runs[:limit]:
        parts, src = [], []
        for i, r in enumerate(run):
            if i:
                gap = float(r["t0"]) - float(run[i - 1]["t0"]) - run[i - 1]["dur"]
                parts.append(np.zeros(int(min(2.0, max(0.25, gap)) * SR), dtype=np.float32))
            parts.append(read_wav(d / r["wav"]))
            src.append(r["text"])
        parts.append(np.zeros(2 * SR, dtype=np.float32))
        out.append({"id": f"{run[0]['dlg']}@{run[0]['t0']}", "kind": "conv", "audio": np.concatenate(parts), "ref": src, "zh": None})
    return out


# ---------------------------------------------------------------- 识别
def norm_chars(t, lang):
    t = t.lower()
    t = re.sub(r"[^\w\s]|_", " ", t)
    if lang in ("zh", "ja", "th", "lo"):
        return [c for c in t if not c.isspace()]
    return t.split()


def edit_distance(a, b):
    prev = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i] + [0] * len(b)
        for j, y in enumerate(b, 1):
            cur[j] = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (x != y))
        prev = cur
    return prev[-1]


def err_rate(hyp, ref, lang):
    r, h = norm_chars(ref, lang), norm_chars(hyp, lang)
    return edit_distance(h, r), len(r)


class Asr:
    def __init__(self, models: Path, lang, pack):
        self.lang, self.pack = lang, pack
        self.rec = ac.build_recognizer(models / pack, lang, threads=4)
        self.ms = 0.0

    def __call__(self, audio):
        t = time.perf_counter()
        txt = ac.post(ac.decode(self.rec, audio)[0], self.lang, self.pack)
        dt = (time.perf_counter() - t) * 1000
        self.ms += dt
        return txt, dt


def open_seconds(lang):
    """App TurnWindow.openSecondsFor：未定稿窗口几秒（D-016 提速：中文/越南语 10 秒，D-017L 英语也 10 秒，D-001JP 日语也 10 秒，其他 20 秒）"""
    return 10 if lang in ("zh", "vi", "en", "ja") else 20


def window_steps(segs, asr, w_sec):
    """A1-W：返回每一步 (已定稿文字列表, 未定稿文字, 这一步识别耗时ms, 未定稿包含的段下标)"""
    steps, committed, open_ids, open_text = [], [], [], ""
    for i, s in enumerate(segs):
        size = sum(len(segs[j]) for j in open_ids) + len(GAP) * len(open_ids) + len(s)
        if open_ids and size > w_sec * SR:
            committed.append(open_text)
            open_ids = []
        open_ids.append(i)
        audio = np.concatenate([x for j in open_ids for x in (segs[j], GAP)][:-1])
        open_text, dt = asr(audio)
        steps.append((list(committed), open_text, dt, list(open_ids)))
    return steps


def join_all(parts, lang):
    out = ""
    for p in parts:
        out = ac.join_two(out, p, lang) if out else p.strip()
    return out


# ---------------------------------------------------------------- 翻译
class Mt:
    """mt_cli 常驻进程（贪心，结果确定）。cache_file：提示词→(译文, 耗时) 存盘，重跑时不重算"""
    def __init__(self, cli, model, threads=4, cache_file=None):
        env = {"MT_TEMP": "0", "PATH": "/usr/bin:/bin"}
        self.cli, self.model, self.threads, self.env = cli, model, threads, env
        self.p = None
        self.cache_file = Path(cache_file) if cache_file else None
        self.cache = {}
        if self.cache_file and self.cache_file.exists():
            for line in open(self.cache_file):
                d = json.loads(line)
                self.cache[d["p"]] = (d["o"], d["ms"])

    def gen(self, prompt):
        """返回 (译文, 这次真算的耗时ms；命中缓存时仍返回第一次的耗时，便于按“每一步都要算”累计)"""
        if prompt not in self.cache:
            if self.p is None:
                self.p = subprocess.Popen([self.cli, self.model, str(self.threads)], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                          stderr=subprocess.DEVNULL, text=True, env=self.env)
                json.loads(self.p.stdout.readline())
            self.p.stdin.write(prompt.replace("\n", "\\n") + "\n")
            self.p.stdin.flush()
            r = json.loads(self.p.stdout.readline())
            self.cache[prompt] = (r["out"].strip(), r["total_ms"])
            if self.cache_file:
                with open(self.cache_file, "a") as f:
                    f.write(json.dumps({"p": prompt, "o": self.cache[prompt][0], "ms": self.cache[prompt][1]}, ensure_ascii=False) + "\n")
        return self.cache[prompt]


class Vnx:
    """VoxNexus-MT 小模型（App 标准档 英↔中/中→泰/越→中 普通对话用它；不能带上文）。每个方向一个常驻 voxnexus-mt-cli"""
    def __init__(self, cli, model):
        self.cli, self.model, self.procs, self.cache = cli, model, {}, {}

    def translate(self, text, src, tgt):
        key = (src, tgt, text)
        if key not in self.cache:
            p = self.procs.get((src, tgt))
            if p is None:
                p = subprocess.Popen([self.cli, "-m", self.model, "-s", src, "-t", tgt, "-th", "4", "--output-nul"],
                                     stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
                self.procs[(src, tgt)] = p
            t = time.perf_counter()
            p.stdin.write(text.replace("\n", " ").encode() + b"\n")
            p.stdin.flush()
            buf = b""
            while not buf.endswith(b"\0"):
                buf += p.stdout.read1(65536)
            self.cache[key] = (buf[:-1].decode().strip(), (time.perf_counter() - t) * 1000)
        return self.cache[key]


def vnx_runs(vnx, seg_texts, steps, src, tgt):
    """V0 现状（并气泡 ≤160/480 字整体重译，不带上文）、V1 每段独立、V2 定稿冻结只译未定稿部分（不带上文）"""
    sep = "" if tgt in ("zh", "ja") else " "
    out = {}
    # V0
    done, cur, disp, ms = [], "", [], []
    last = ""
    for t in seg_texts:
        if not t.strip():
            disp.append(disp[-1] if disp else ""); ms.append(0.0); continue
        merged = ac.join_two(cur, t, src) if cur else t
        if cur and not within_limit(merged, src):
            done.append(last); merged = t
        cur = merged
        last, m = vnx_chunks(vnx, cur, src, tgt)
        disp.append(sep.join(done + [last])); ms.append(m)
    out["V0"] = (disp, ms)
    trs, disp, ms = [], [], []
    for t in seg_texts:
        m = 0.0
        if t.strip():
            o, m = vnx_chunks(vnx, t, src, tgt); trs.append(o)
        disp.append(sep.join(trs)); ms.append(m)
    out["V1"] = (disp, ms)
    frozen, disp, ms, last = [], [], [], None
    for committed, open_text, _, _ in steps:
        while len(frozen) < len(committed):
            frozen.append(last or "")
        o, m = vnx_chunks(vnx, open_text, src, tgt) if open_text.strip() else ("", 0.0)
        last = o
        disp.append(sep.join([x for x in frozen if x] + ([o] if o else []))); ms.append(m)
    out["V2"] = (disp, ms)
    return out


def vnx_chunks(vnx, text, src, tgt):
    outs, ms = [], 0.0
    for p in seg_py.chunks(text, src):
        o, m = vnx.translate(p, src, tgt)
        outs.append(o); ms += m
    return ("" if tgt in ("zh", "ja") else " ").join(outs), ms


def units(s, lang):
    return seg_py._len(s, lang)


def tail(s, lang, n):
    if units(s, lang) <= n:
        return s
    if lang in ("zh", "ja", "th"):
        return s[-n:]
    if lang == "lo":   # 词间不空格，3 个字母算 1（TurnWindow.tail）
        return s[-n * 3:]
    return " ".join(s.split()[-n:])


def translate(mt, text, src, tgt, ctx, chain=False):
    """App 的 OfflineTranslator.translate（普通对话）：>100 字切块；ctx=上文列表（只在涉及中文时用模板）。
    chain=True 时后一块把前一块原文也当上文（M2c）。返回 (译文, 耗时ms)"""
    pieces = seg_py.chunks(text, src) if text.strip() else []
    outs, ms, prev = [], 0.0, None
    for p in pieces:
        c = list(ctx) + ([tail(prev, src, 60)] if chain and prev else [])
        c = c[-prompts_ctx_turns(chain):]
        if c and (src == "zh" or tgt == "zh"):
            prompt = "\n".join(c) + f"\n参考上面的信息，把下面的文本翻译成{prompts.LANGS[tgt][0]}，注意不需要翻译上文，也不要额外解释：\n{p}"
        else:
            prompt = prompts.base(p, src, tgt)
        o, dt = mt.gen(prompt)
        outs.append(o)
        ms += dt
        prev = p
    sep = "" if tgt in ("zh", "ja") else " "
    return sep.join(outs), ms


def translate4(mt, text, src, tgt, ctx):
    """同 translate，但上文最多 4 段（J7 候选）"""
    pieces = seg_py.chunks(text, src) if text.strip() else []
    outs, ms = [], 0.0
    for p in pieces:
        c = list(ctx)[-4:]
        if c and (src == "zh" or tgt == "zh"):
            prompt = "\n".join(c) + f"\n参考上面的信息，把下面的文本翻译成{prompts.LANGS[tgt][0]}，注意不需要翻译上文，也不要额外解释：\n{p}"
        else:
            prompt = prompts.base(p, src, tgt)
        o, dt = mt.gen(prompt)
        outs.append(o)
        ms += dt
    return ("" if tgt in ("zh", "ja") else " ").join(outs), ms


def prompts_ctx_turns(chain):
    return 3 if chain else 2


def within_limit(text, lang):
    return len(text) <= (160 if lang in ("zh", "ja", "ko") else 480)


def lcp(a, b):
    n = 0
    for x, y in zip(a, b):
        if x != y:
            break
        n += 1
    return n


def erasure(displays):
    if not displays or not displays[-1]:
        return 0.0
    e = sum(len(a) - lcp(a, b) for a, b in zip(displays, displays[1:]))
    return e / len(displays[-1])


def run_m0(mt, seg_texts, src, tgt):
    done_src, done_tr, cur, displays, step_ms = [], [], "", [], []
    for t in seg_texts:
        if not t.strip():
            displays.append(displays[-1] if displays else "")
            step_ms.append(0.0)
            continue
        merged = ac.join_two(cur, t, src) if cur else t
        if cur and not within_limit(merged, src):
            done_src.append(cur)
            done_tr.append(last_tr)
            merged = t
        cur = merged
        ctx = [tail(x, src, 40) for x in done_src[-2:]]
        last_tr, ms = translate(mt, cur, src, tgt, ctx)
        sep = "" if tgt in ("zh", "ja") else " "
        displays.append(sep.join(done_tr + [last_tr]))
        step_ms.append(ms)
    return displays, step_ms


def run_m5(mt, steps, src, tgt):
    """M5（D-016 英语）：整轮重识别 + 每步把整轮原文（定稿 + 未定稿）整段重翻；整段超过 480 字母/160 字时，
    前面已定稿的部分翻好定下来、后面另起（App：英语原文的长段走这个，TurnWindow 整段模式）"""
    sep = "" if tgt in ("zh", "ja") else " "
    displays, step_ms, head_tr, frozen = [], [], [], 0
    for committed, open_text, _, ids in steps:
        text = join_all(committed[frozen:] + [open_text], src)
        ms = 0.0
        if not within_limit(text, src) and len(committed) > frozen:
            t, m = translate(mt, join_all(committed[frozen:], src), src, tgt, [])
            head_tr.append(t)
            ms += m
            frozen = len(committed)
            text = open_text
        tr, m = translate(mt, text, src, tgt, [])
        displays.append(sep.join(head_tr + [tr]))
        step_ms.append(ms + m)
    return displays, step_ms


def run_m1(mt, seg_texts, src, tgt):
    trs, srcs, displays, step_ms = [], [], [], []
    sep = "" if tgt in ("zh", "ja") else " "
    for t in seg_texts:
        if t.strip():
            ctx = [tail(x, src, 40) for x in srcs[-2:]]
            o, ms = translate(mt, t, src, tgt, ctx)
            trs.append(o)
            srcs.append(t)
        else:
            ms = 0.0
        displays.append(sep.join(trs))
        step_ms.append(ms)
    return displays, step_ms


def run_m2(mt, steps, src, tgt, chain=False, ctx_units=60):
    """steps：window_steps 的输出（或用 A0 文字按同样的段下标拼出来的）。已定稿的译文冻结"""
    frozen_src, frozen_tr, displays, step_ms = [], [], [], []
    sep = "" if tgt in ("zh", "ja") else " "
    last = None
    for committed, open_text, _, _ in steps:
        while len(frozen_src) < len(committed):
            frozen_src.append(committed[len(frozen_src)])
            frozen_tr.append(last or "")
        ctx = [tail(join_all(frozen_src, src), src, ctx_units)] if frozen_src else []
        o, ms = translate(mt, open_text, src, tgt, ctx, chain=chain) if open_text.strip() else ("", 0.0)
        last = o
        displays.append(sep.join([x for x in frozen_tr if x] + ([o] if o else [])))
        step_ms.append(ms)
    return displays, step_ms


SENT_END = re.compile(r"(?<=[。？！?!…])|(?<=[.](?=\s))")


def sentences(text, lang):
    """按识别结果里的句末标点断句（没有标点的语言就是一整句）"""
    if lang in ("zh", "ja"):
        parts = re.split(r"(?<=[。？！?!…])", text)
    else:
        parts = re.split(r"(?<=[.?!])\s+", text)
    return [p.strip() for p in parts if p.strip()]


def run_m3(mt, steps, src, tgt, ctx_n=2):
    """M3 按句重译、句子没变就沿用译文：整轮原文（定稿+未定稿）按句末标点断句，每句带前 2 句原文当上文单独翻；
    某句原文和上文都没变就直接用上次的译文（App 里按 (句子, 上文) 记住），所以每步只翻新出现/被改的句子。
    耗时只算这一步真正要翻的句子。"""
    sep = "" if tgt in ("zh", "ja") else " "
    memo, displays, step_ms = {}, [], []
    for committed, open_text, _, _ in steps:
        full = join_all(committed + [open_text], src)
        sents = sentences(full, src)
        outs, ms = [], 0.0
        for i, snt in enumerate(sents):
            ctx = tuple(tail(x, src, 60) for x in sents[max(0, i - ctx_n):i])
            key = (snt, ctx)
            if key not in memo:
                o, m = translate(mt, snt, src, tgt, list(ctx))
                memo[key] = o
                ms += m
            outs.append(memo[key])
        displays.append(sep.join(outs))
        step_ms.append(ms)
    return displays, step_ms


def split_like(full, parts, lang):
    """把整轮重识别的文字 full 按逐段识别的分段 parts 切开（字级对齐，D-015 M4）：返回和 parts 一样多的片段"""
    import difflib
    a = "".join(parts)
    bounds, acc = [], 0
    for p in parts[:-1]:
        acc += len(p)
        bounds.append(acc)
    sm = difflib.SequenceMatcher(None, a, full, autojunk=False)
    amap = [None] * (len(a) + 1)
    for i, j, n in sm.get_matching_blocks():
        for k in range(n + 1):
            if i + k <= len(a):
                amap[i + k] = j + k
    cuts = []
    for b in bounds:
        k = b
        while k <= len(a) and amap[k] is None:
            k += 1
        c = amap[k] if k <= len(a) else len(full)
        # 切点挪到词边界（用空格分词的语言）
        if lang not in ("zh", "ja", "th", "lo"):
            while 0 < c < len(full) and not full[c - 1].isspace() and not full[c].isspace():
                c += 1
        cuts.append(max(c, cuts[-1] if cuts else 0))
    pieces, prev = [], 0
    for c in cuts + [len(full)]:
        pieces.append(full[prev:c].strip(" ，,、"))
        prev = c
    return pieces


def run_m4(mt, steps, seg_texts, src, tgt, ctx_n=2):
    """M4 整轮重识别 + 按段增量翻译：未定稿部分的重识别文字按停顿分段切开，每段带前 2 段（已改正的）原文当上文单独翻；
    某段原文和上文都没变就沿用译文。每步通常只翻最新一段（前面被重识别改了字的那段也重翻）"""
    sep = "" if tgt in ("zh", "ja") else " "
    memo, displays, step_ms = {}, [], []
    frozen_units = []
    prev_committed = 0
    last_units = []
    for committed, open_text, _, ids in steps:
        if len(committed) > prev_committed:
            frozen_units += last_units
            prev_committed = len(committed)
        parts = [seg_texts[j] for j in ids]
        units_now = split_like(open_text, parts, src) if len(parts) > 1 else [open_text.strip()]
        last_units = units_now
        allu = [u for u in frozen_units + units_now if u]
        outs, ms = [], 0.0
        for i, u in enumerate(allu):
            ctx = tuple(tail(x, src, 60) for x in allu[max(0, i - ctx_n):i])
            key = (u, ctx)
            if key not in memo:
                o, m = translate(mt, u, src, tgt, list(ctx))
                memo[key] = o
                ms += m
            outs.append(memo[key])
        displays.append(sep.join(outs))
        step_ms.append(ms)
    return displays, step_ms


def split_prev(full, prev, lang):
    """App 同款（TurnWindow.splitLike）：按上一次切好的几段 prev 对齐切 full，返回 len(prev)+1 段"""
    if not prev:
        return [full.strip()]
    a = "".join(prev)
    n, m = len(a), len(full)
    dp = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n - 1, -1, -1):
        for j in range(m - 1, -1, -1):
            dp[i][j] = dp[i + 1][j + 1] + 1 if a[i] == full[j] else max(dp[i + 1][j], dp[i][j + 1])
    amap = [-1] * n
    i = j = 0
    while i < n and j < m:
        if a[i] == full[j] and dp[i][j] == dp[i + 1][j + 1] + 1:
            amap[i] = j
            i += 1
            j += 1
        elif dp[i + 1][j] >= dp[i][j + 1]:
            i += 1
        else:
            j += 1
    cuts, end = [], 0
    for p in prev:
        end += len(p)
        k = end - 1
        while k >= 0 and amap[k] < 0:
            k -= 1
        c = amap[k] + 1 if k >= 0 else 0
        if lang not in ("zh", "ja", "th", "lo"):
            while 0 < c < m and not full[c - 1].isspace() and not full[c].isspace():
                c += 1
        cuts.append(max(c, cuts[-1] if cuts else 0))
    out, fr = [], 0
    for c in cuts + [m]:
        out.append(full[fr:c].strip().strip("，,、").strip())
        fr = c
    return out


def run_m4p(mt, steps, src, tgt, ctx_n=2):
    """M4p = App 实际做法：不另外逐段识别，用上一次切好的段对齐切新的整轮识别结果（TurnWindow.splitOpen）"""
    sep = "" if tgt in ("zh", "ja") else " "
    memo, displays, step_ms = {}, [], []
    frozen, prev_committed, pieces = [], 0, []
    for committed, open_text, _, ids in steps:
        if len(committed) > prev_committed:
            frozen += [p for p in pieces if p]
            prev_committed = len(committed)
            pieces = []
        new = [x for x in split_prev(open_text, pieces, src) if x] if pieces and len(ids) > 1 else [open_text.strip()]
        new = new or [open_text.strip()]
        pieces = new
        allu = frozen + pieces
        outs, ms = [], 0.0
        for i, u in enumerate(allu):
            ctx = tuple(tail(x, src, 60) for x in allu[max(0, i - ctx_n):i])
            key = (u, ctx)
            if key not in memo:
                o, m = translate(mt, u, src, tgt, list(ctx))
                memo[key] = o
                ms += m
            outs.append(memo[key])
        displays.append(sep.join(outs))
        step_ms.append(ms)
    return displays, step_ms


def chrf(hyp, ref):
    import sacrebleu
    return sacrebleu.sentence_chrf(hyp, [ref]).score


# ---------------------------------------------------------------- 主流程
ASR_FOR = {"zh": [ac.M_SENSEVOICE], "en": ["voxnexus-en", ac.M_PARAKEET_EN], "ja": [ac.M_HAAS15_JA], "vi": [ac.M_ZIP_VI]}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True)
    ap.add_argument("--models", required=True)
    ap.add_argument("--mt-cli")
    ap.add_argument("--mt-model")
    ap.add_argument("--langs", default="en,ja,zh")
    ap.add_argument("--windows", default="10,20,30")
    ap.add_argument("--conv-limit", type=int, default=25)
    ap.add_argument("--vnx", help="voxnexus-mt-cli 路径:模型.gguf（加测 VoxNexus 的 V0/V1/V2）")
    ap.add_argument("--mt-cache", help="翻译结果缓存文件（jsonl，贪心结果确定，重跑不重算）")
    ap.add_argument("--full", action="store_true", help="另加 M2c、M3-A0（慢）")
    ap.add_argument("--no-hy", action="store_true", help="不跑混元的 M0–M2c（只跑 --vnx）")
    ap.add_argument("--refs", help="参考译文 json：{测试流 id: 译文}（没有人工参考的真人录音用，见 --make-refs）")
    ap.add_argument("--make-refs", help="只生成参考译文：用 --mt-model（建议 7B）把人工转写按句带前两句上文翻好，写到这个文件")
    ap.add_argument("--out", required=True)
    ap.add_argument("--en-extra", action="store_true", help="英语补样本（D-016）：SBCSAE 同一人连续 ≥8 秒 + EDACC ≥12 秒，只跑这两类")
    ap.add_argument("--list-only", action="store_true", help="只列出有 ≥2 段的测试流和人工转写（写参考译文用）")
    ap.add_argument("--packs", help="只用这些识别模型（逗号分隔）")
    a = ap.parse_args()
    root, models = Path(a.data), Path(a.models)
    vad_model = str(models / "silero_vad.onnx")
    wins = [int(x) for x in a.windows.split(",")]
    mt = Mt(a.mt_cli, a.mt_model, cache_file=a.mt_cache) if a.mt_cli and not a.no_hy else None
    vnx = Vnx(*a.vnx.split(":", 1)) if a.vnx else None
    refs = json.loads(Path(a.refs).read_text()) if a.refs else {}
    if a.make_refs:
        make_refs(mt, root, a.langs.split(","), a.conv_limit, Path(a.make_refs))
        return
    rows = []
    for lang in a.langs.split(","):
        if a.en_extra and lang == "en":
            streams = conv_streams(root, lang, min_sec=8, limit=200) + edacc_streams(root)
        else:
            streams = (synth_streams(root, lang) + conv_streams(root, lang, min_sec=10 if lang == "en" else 15, limit=a.conv_limit)
                       + clip_streams(root, lang, limit=a.conv_limit))
        if a.list_only:
            lst = []
            for st in streams:
                n = len(ac.vad_segments(st["audio"], vad_model))
                if n >= 2:
                    lst.append({"id": st["id"], "kind": st["kind"], "n_seg": n, "src": join_all(st["ref"], lang)})
            Path(a.out).write_text(json.dumps(lst, ensure_ascii=False, indent=1))
            print(len(lst), "条有 ≥2 段")
            return
        for pack in ASR_FOR[lang]:
            if a.packs and pack not in a.packs.split(","):
                continue
            if not (models / pack).exists():
                print("缺模型", pack, file=sys.stderr)
                continue
            asr = Asr(models, lang, pack)
            for st in streams:
                segs = ac.vad_segments(st["audio"], vad_model)
                if len(segs) < 2:
                    continue
                ref = join_all(st["ref"], lang)
                r = {"lang": lang, "pack": pack, "id": st["id"], "kind": st["kind"], "dur": len(st["audio"]) / SR,
                     "n_seg": len(segs), "seg_sec": [round(len(s) / SR, 1) for s in segs]}
                # A0
                seg_out = [asr(s) for s in segs]
                seg_texts = [t for t, _ in seg_out]
                a0 = join_all(seg_texts, lang)
                e, n = err_rate(a0, ref, lang)
                r["A0"] = {"err": e, "n": n, "last_ms": seg_out[-1][1], "total_ms": sum(d for _, d in seg_out)}
                win_steps = {}
                for w in wins:
                    steps = window_steps(segs, asr, w)
                    win_steps[w] = steps
                    final = join_all(steps[-1][0] + [steps[-1][1]], lang)
                    e, n = err_rate(final, ref, lang)
                    shown = [join_all(c + [o], lang) for c, o, _, _ in steps]
                    r[f"A1-{w}"] = {"err": e, "n": n, "last_ms": steps[-1][2], "total_ms": sum(s[2] for s in steps),
                                    "src_erasure": erasure(shown)}
                r["text"] = {"ref": ref, "A0": a0, "A1-20": join_all(win_steps[20][-1][0] + [win_steps[20][-1][1]], lang)
                             if 20 in win_steps else ""}
                tgt = "en" if lang == "zh" else "zh"
                zref = refs.get(st["id"]) or ("".join(st["zh"]) if st["zh"] else None)
                if vnx and zref and f"{lang}-{tgt}" in ("en-zh", "zh-en", "vi-zh"):
                    r.setdefault("mt", {})
                    for name, (disp, ms) in vnx_runs(vnx, seg_texts, win_steps[20], lang, tgt).items():
                        r["mt"][name] = {"chrf": chrf(disp[-1], zref), "erasure": erasure(disp), "last_ms": ms[-1],
                                         "total_ms": sum(ms), "final": disp[-1]}
                    r["zh_ref"] = zref
                if mt and zref:
                    res = {}
                    for name, (disp, ms) in {
                        "M0": run_m0(mt, seg_texts, lang, tgt),
                        "M1": run_m1(mt, seg_texts, lang, tgt),
                        "M2-A0": run_m2(mt, regroup(win_steps[20], seg_texts, lang), lang, tgt),
                        "M2": run_m2(mt, win_steps[20], lang, tgt),
                        **({"M2c": run_m2(mt, win_steps[20], lang, tgt, chain=True),
                            "M3-A0": run_m3(mt, regroup(win_steps[20], seg_texts, lang), lang, tgt)} if a.full else {}),
                        "M3": run_m3(mt, win_steps[20], lang, tgt),
                        "M4": run_m4(mt, win_steps[20], seg_texts, lang, tgt),
                        "M4p": run_m4p(mt, win_steps[20], lang, tgt),
                        "M5": run_m5(mt, win_steps[20], lang, tgt),
                    }.items():
                        res[name] = {"chrf": chrf(disp[-1], zref), "erasure": erasure(disp), "last_ms": ms[-1],
                                     "total_ms": sum(ms), "final": disp[-1]}
                    r.setdefault("mt", {}).update(res)
                    r["zh_ref"] = zref
                if r.get("mt"):
                    r["seg_texts"] = seg_texts
                rows.append(r)
                print(json.dumps({k: v for k, v in r.items() if k not in ("text", "mt", "seg_sec", "zh_ref")}, ensure_ascii=False)[:400],
                      {k: round(v["chrf"], 1) for k, v in r.get("mt", {}).items()}, flush=True)
    Path(a.out).write_text(json.dumps(rows, ensure_ascii=False, indent=1))
    summarize(rows)


def make_refs(mt, root, langs, limit, out):
    """人工转写逐句翻译（带前两句原文当上文，贪心），整条接起来当参考译文。已有的不重算"""
    got = json.loads(out.read_text()) if out.exists() else {}
    for lang in langs:
        tgt = "en" if lang == "zh" else "zh"
        sep = " " if tgt == "en" else ""
        streams = (conv_streams(root, lang, min_sec=10 if lang == "en" else 15, limit=limit) + clip_streams(root, lang, limit=limit)
                   + [s for s in synth_streams(root, lang) if not s["zh"]])
        for st in streams:
            if st["id"] in got:
                continue
            outs = []
            for i, sent in enumerate(st["ref"]):
                ctx = st["ref"][max(0, i - 2):i]
                o, _ = translate(mt, sent, lang, tgt, ctx)
                outs.append(o)
            got[st["id"]] = sep.join(outs)
            out.write_text(json.dumps(got, ensure_ascii=False, indent=1))
            print(st["id"], got[st["id"]][:80], flush=True)


def regroup(steps, seg_texts, lang):
    """把 A0 的逐段文字按 A1 同样的定稿/未定稿划分拼起来（只看翻译做法、识别不变时的效果）"""
    out, committed_ids = [], []
    prev_ids = []
    for c, _, _, ids in steps:
        if len(c) > len(committed_ids):
            committed_ids.append(prev_ids)
        out.append(([join_all([seg_texts[j] for j in g], lang) for g in committed_ids],
                    join_all([seg_texts[j] for j in ids], lang), 0, ids))
        prev_ids = ids
    return out


def summarize(rows):
    from collections import OrderedDict
    agg = OrderedDict()
    for r in rows:
        key = (r["lang"], r["pack"], r["kind"])
        g = agg.setdefault(key, defaultdict(lambda: [0.0, 0.0, 0]))
        for k, v in r.items():
            if k.startswith("A") and isinstance(v, dict):
                g[k][0] += v["err"]
                g[k][1] += v["n"]
                g[k + ":last_ms"][0] += v["last_ms"]
                g[k + ":last_ms"][2] += 1
        for k, v in r.get("mt", {}).items():
            g["MT:" + k][0] += v["chrf"]
            g["MT:" + k][2] += 1
            g["MT:" + k + ":erasure"][0] += v["erasure"]
            g["MT:" + k + ":erasure"][2] += 1
            g["MT:" + k + ":last_ms"][0] += v["last_ms"]
            g["MT:" + k + ":last_ms"][2] += 1
    for key, g in agg.items():
        print("==", key)
        for k, (a, b, c) in g.items():
            print(f"  {k:22s} {a / b * 100:6.2f}%" if b else f"  {k:22s} {a / max(c, 1):8.2f}")


if __name__ == "__main__":
    main()
