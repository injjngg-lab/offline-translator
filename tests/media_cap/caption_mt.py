#!/usr/bin/env python3
"""实时字幕译文量尺（R68：准确、自然、流畅前提下尽量接近同声传译）。

caption_bench 只量原文；这里接着量译文：说话中途什么时候看得到译文、看到的字后来改了多少。
  asr  跑一遍 caption_bench 的媒体流（roll 做法），把每次灰字/定稿的时刻和文字记下来（只跑一次，各种翻译做法共用）
  mt   用 App 同款快速翻译模型（voxnexus-mt-cli 常驻进程，记真实耗时）按各种做法重放，算指标
  report 汇总

做法（--policies，写法 起翻字数/起翻词数/多几个字/多几个词 + 标记）：
  old        12-22 包里的做法：一致原文 ≥8 字/4 词才先翻，多 4 字/2 词再翻，译文整句替换；定稿要等在跑的先翻译完
  s6g3 等    s=起翻、g=再翻的增量（中日韩泰老按字；其他语言按一半取整的词数）
  标记 A     译文也“两次一致才显示”（GrayAgreement 用在译文上；动态遮盖，Yao & Haddow 2020），没一致的尾巴不显示
  标记 K<n>  译文藏掉最后 n 个字/词（mask-k，Arivazhagan 等 2020）
  标记 D     半句先固定（同 App core/LiveDraft.kt）：一致原文按标点切成小半句，说完的小半句只翻一次就不再动，
             定稿时原文没变的小半句沿用旧译文、只翻剩下的；DT = 没说完的尾巴也先翻出来显示（App 里淡色）；
             DS = 只在句末标点断（句尾才有动词的语言）；U<n> = 尾巴不等两次一致，最新识别够 n 字（词减半）就先翻
  标记 C     定稿来了就取消在跑的先翻；定稿原文和刚先翻过的一样就直接用，不再翻
  标记 M     排队的几句定稿并成一次翻（不丢句）；不带 M = 排队过时的跳过
指标：
  首次出译文  一段从开始说到屏幕上第一次出现这段的译文
  看得到      译文第 j 个字所对应的原文说出后多久，屏幕上译文长度到了第 j 个字
  不再变      同上，但要等这个字和它前面的都定下来不再改（Translation Lag）
  改写率      被改掉的字数 ÷ 最终译文字数（Normalized Erasure，越小越不跳）
  漏翻        没翻出来的段数
  翻译占用    翻译总耗时 ÷ 录音时长
"""
import argparse
import json
import re
import subprocess
import sys
import time
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from live_caption import CHAR_LANGS, GrayAgreement, drop_fillers, key, tokens  # noqa: E402


def units(text, lang):
    return [t for t in (key(z) for z in tokens(text, lang)) if t]


def pct(v, q):
    v = sorted(v)
    return round(v[min(len(v) - 1, int(len(v) * q / 100))], 2) if v else None


class Mt:
    def __init__(self, spec, src, tgt):
        cli, model = spec.split(":")
        self.p = subprocess.Popen([cli, "-m", model, "-s", src, "-t", tgt, "-th", "4", "--output-nul"],
                                  stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        self.cache = {}
        self("OK")

    def __call__(self, text):
        if text not in self.cache:
            t = time.perf_counter()
            self.p.stdin.write(text.replace("\n", " ").encode() + b"\n")
            self.p.stdin.flush()
            buf = b""
            while not buf.endswith(b"\0"):
                buf += self.p.stdout.read1(65536)
            self.cache[text] = (buf[:-1].decode().strip(), time.perf_counter() - t)
        return self.cache[text]


BREAKS = "，。？！；、,.?!;:؟،؛"
ENDS = "。？！?!."


def clauses(text, lang, mn, breaks=BREAKS):
    """同 LiveDraft.clauses：遇到标点、这截够长、而且标点后面还有字才断"""
    toks = tokens(text, lang)
    solid = [bool(key(t)) for t in toks]
    last = max([i for i, z in enumerate(solid) if z], default=-1)
    out, cur, n = [], "", 0
    for i, t in enumerate(toks):
        cur += t
        n += solid[i]
        e = t.strip()[-1:] if t.strip() else ""
        if e and e in breaks and n >= mn and i < last:
            out.append(cur.strip()); cur, n = "", 0
    return out, cur.strip()


def join_tr(parts, tgt):
    return ("" if tgt in CHAR_LANGS else " ").join(z for z in parts if z)


def replay(log, mt, src, tgt, policy, scale=1.0):
    """返回 (每段 {a0,a1,shows:[(时刻,译文)]}, 翻译总秒数)"""
    m = re.match(r"s(\d+)g(\d+)", policy)
    start, grow = (int(m.group(1)), int(m.group(2))) if m else (8, 4)
    if src not in CHAR_LANGS:
        start, grow = max(2, start // 2), max(1, grow // 2)
    flags = policy[m.end():] if m else ""
    mk = re.search(r"K(\d+)", flags)
    mask = int(mk.group(1)) if mk else 0
    agree_t, cancel, merge = "A" in flags, "C" in flags, "M" in flags
    draft, show_tail, breaks = "D" in flags, "T" in flags, (ENDS if "S" in flags else BREAKS)
    mu = re.search(r"U(\d+)", flags)
    eager = int(mu.group(1)) if mu else 0
    if eager and src not in CHAR_LANGS:
        eager = max(1, eager // 2)
    cu = 8 if src in CHAR_LANGS else 4
    fx_src, fx_tr, tail_units = [], [], 0
    segs, free, used = [], 0.0, 0.0
    gray, tgt_agree, last, last_out, spec = GrayAgreement(src), GrayAgreement(tgt), 0, ("", ""), None
    shows = []
    waiting = []          # 定稿了还没翻的段

    def run_finals(until):
        nonlocal free, used, waiting
        while waiting and max(free, waiting[0]["t"]) < until:
            t0 = max(free, waiting[0]["t"])
            ready = [w for w in waiting if w["t"] <= t0]
            waiting = [w for w in waiting if w["t"] > t0]
            use = ready if merge else ready[-1:]
            sep = "" if src in CHAR_LANGS else " "
            todo = sep.join(w["text"] for w in use if w["text"])
            out, dt = mt(todo) if todo else ("", 0.0)
            out = join_tr([w.get("pre", "") for w in use] + [out], tgt)
            free = t0 + dt * scale
            used += dt * scale
            for w in ready:
                w["seg"]["done"] = w in use
            tail = use[-1]["seg"]
            if len(use) > 1:      # 并成一次翻的：算成一段（起点取最早那句）
                tail["a0"] = use[0]["seg"]["a0"]
                tail["shows"] = []
                for w in use[:-1]:
                    w["seg"]["merged"] = True
            tail["shows"].append((free, out))

    for t, kind, a0, a1, raw in log:
        run_finals(t)
        text = drop_fillers(raw.strip(), src)
        if spec and spec[0] <= t:                     # 先翻的那次在这之前出来了
            sh = spec[1]
            if agree_t:
                sh = tgt_agree.feed(spec[1])[0]
            if mask:
                tk = tokens(spec[1], tgt)
                sh = "".join(tk[:max(0, len(tk) - mask)]).rstrip()
            if sh and (not shows or shows[-1][1] != sh):
                shows.append((spec[0], sh))
            spec = None
        if kind == "gray" and draft:
            s = gray.feed(text)[0]
            if free <= t and not waiting:
                done, tail = clauses(s, src, cu, breaks)
                fresh = done[len(fx_src):]
                un = len(units(tail, src))
                go = (bool(fresh) or un - tail_units >= cu // 2) and un >= cu // 2
                now = t
                for c in fresh:
                    out, dt = mt(c)
                    now += dt * scale; used += dt * scale
                    fx_src.append(c); fx_tr.append(out)
                    shows.append((now, join_tr(fx_tr, tgt)))
                if fresh or go:
                    tail_units = un if go else 0
                if eager:
                    # U：尾巴不等两次一致，直接拿最新一次识别里固定部分之后的话去翻（淡色显示，更早但更会变）
                    rd, rt = clauses(text, src, cu, breaks)
                    k = 0
                    while k < len(rd) and k < len(fx_src) and units(rd[k], src) == units(fx_src[k], src):
                        k += 1
                    tail = ("" if src in CHAR_LANGS else " ").join(rd[k:] + ([rt] if rt else [])) if k == len(fx_src) else tail
                    un = len(units(tail, src))
                    go = un >= eager and un != tail_units
                    if go:
                        tail_units = un
                if go and show_tail:
                    out, dt = mt(tail)
                    now += dt * scale; used += dt * scale
                    shows.append((now, join_tr(fx_tr + [out], tgt)))
                free = max(free, now)
        elif kind == "gray":
            s = gray.feed(text)[0]
            n = len(units(s, src))
            if n >= start and n - last >= grow and spec is None and free <= t and not waiting:
                out, dt = mt(s)
                last, last_out, free = n, (s, out), t + dt * scale
                used += dt * scale
                spec = (free, out)
        else:
            seg = dict(a0=a0, a1=a1, shows=shows, text=text)
            shows = []
            if spec is not None and cancel:
                used -= max(0.0, free - t)
                free = min(free, t)
            if text and draft:
                segs.append(seg)
                done, tail = clauses(text, src, cu, breaks)
                allc = done + ([tail] if tail else [])
                k = 0
                while k < len(allc) and k < len(fx_src) and units(allc[k], src) == units(fx_src[k], src):
                    k += 1
                seg["kept"] = k
                seg["fixed"] = len(fx_src)
                rest = ("" if src in CHAR_LANGS else " ").join(allc[k:])
                if not rest:
                    seg["shows"].append((max(t, free), join_tr(fx_tr[:k], tgt))); seg["done"] = True
                else:
                    waiting.append(dict(t=t, text=rest, pre=join_tr(fx_tr[:k], tgt), seg=seg))
                fx_src, fx_tr, tail_units = [], [], 0
            elif text:
                segs.append(seg)
                if cancel and spec is None and units(text, src) == units(last_out[0], src) and last_out[0]:
                    seg["shows"].append((t, last_out[1])); seg["done"] = True
                else:
                    waiting.append(dict(t=t, text=text, seg=seg))
            spec, last, last_out = None, 0, ("", "")
            gray.reset(); tgt_agree.reset()
    run_finals(1e9)
    return segs, used


def measure(segs, tgt):
    first, seen, stable, era, final_n, miss = [], [], [], 0, 0, 0
    for g in segs:
        if g.get("merged"):
            continue
        if not g.get("done"):
            miss += 1
        if not g["shows"]:
            continue
        us = [(t, units(x, tgt)) for t, x in g["shows"]]
        fin = us[-1][1]
        if not fin:
            continue
        first.append(us[0][0] - g["a0"])
        final_n += len(fin)
        for (_, p), (_, q) in zip(us, us[1:]):
            n = 0
            while n < min(len(p), len(q)) and p[n] == q[n]:
                n += 1
            era += len(p) - n
        for j in range(len(fin)):
            src_t = g["a0"] + (j + 0.5) / len(fin) * (g["a1"] - g["a0"])
            seen.append(next(t for t, u in us if len(u) > j) - src_t)
            st = us[-1][0]
            for t, u in reversed(us):
                if u[:j + 1] != fin[:j + 1]:
                    break
                st = t
            stable.append(st - src_t)
    return dict(first=first, seen=seen, stable=stable, era=era, n=final_n, miss=miss,
                kept=sum(g.get("kept", 0) for g in segs), fixed=sum(g.get("fixed", 0) for g in segs),
                segs=sum(1 for g in segs if not g.get("merged")))


def cmd_asr(a):
    import caption_bench as cb
    mc = Path(a.mc)
    rows = [json.loads(x) for x in open(mc / "manifest.jsonl", encoding="utf-8")]
    rows = [r for r in rows if r["lang"] == a.lang and r["scene"] in a.scenes.split(",")]
    asr = cb.Asr(Path(a.models), a.lang, "standard")
    with open(a.out, "w", encoding="utf-8") as fo:
        for r in rows:
            x = cb.read_wav(mc / r["wav"])
            log = []
            cb.simulate(x, cb.vad_segments_timed(x, str(Path(a.models) / "silero_vad.onnx")), asr, a.lang, "roll", log=log)
            log.sort(key=lambda z: z[0])
            fo.write(json.dumps(dict(id=r["id"], lang=a.lang, scene=r["scene"], dur=r["dur"], log=log), ensure_ascii=False) + "\n")
            fo.flush()
            print(r["id"], len(log), flush=True)


def cmd_mt(a):
    rows = [json.loads(x) for x in open(a.log, encoding="utf-8")]
    src = rows[0]["lang"]
    mt = Mt(a.vnx, src, a.to)
    with open(a.out, "w", encoding="utf-8") as fo:
        for p in a.policies.split(","):
            for r in rows:
                segs, used = replay(r["log"], mt, src, a.to, p, a.scale)
                m = measure(segs, a.to)
                fo.write(json.dumps(dict(id=r["id"], pair=f"{src}-{a.to}", scene=r["scene"], policy=p, scale=a.scale, dur=r["dur"], used=round(used, 2),
                                         **{k: [round(z, 2) for z in v] if isinstance(v, list) else v for k, v in m.items()},
                                         out=[g["shows"][-1][1] for g in segs if g["shows"] and not g.get("merged")]), ensure_ascii=False) + "\n")


def cmd_report(a):
    g = defaultdict(lambda: defaultdict(list))
    tot = defaultdict(lambda: defaultdict(float))
    for f in a.files:
        for r in map(json.loads, open(f, encoding="utf-8")):
            k = (r["pair"], r["scale"], r["policy"])
            for z in ("first", "seen", "stable"):
                g[k][z] += r[z]
            for z in ("era", "n", "miss", "segs", "dur", "used", "kept", "fixed"):
                tot[k][z] += r[z]
    out = ["| 方向 | 翻译慢几倍 | 做法 | 首次出译文 中位/九成 | 看得到 中位/九成 | 不再变 中位/九成 | 改写率 | 漏翻 | 翻译占用 | 固定的小半句定稿时沿用 |", "|---|---|---|---|---|---|---|---|---|---|"]
    for k, v in g.items():
        t = tot[k]
        out.append("| {} | {} | {} | ".format(*k) + " | ".join(f"{pct(v[z], 50)}/{pct(v[z], 90)}" for z in ("first", "seen", "stable"))
                   + f" | {t['era'] / max(1, t['n']):.2f} | {int(t['miss'])}/{int(t['segs'])} | {t['used'] / t['dur']:.2f} | {int(t['kept'])}/{int(t['fixed'])} |")
    s = "\n".join(out)
    print(s)
    if a.md:
        Path(a.md).write_text(s + "\n", encoding="utf-8")


def main():
    ap = argparse.ArgumentParser()
    sp = ap.add_subparsers(dest="cmd", required=True)
    p = sp.add_parser("asr"); p.set_defaults(f=cmd_asr)
    for o in ("--mc", "--models", "--lang", "--out"):
        p.add_argument(o, required=True)
    p.add_argument("--scenes", default="dialog,music")
    p = sp.add_parser("mt"); p.set_defaults(f=cmd_mt)
    for o in ("--log", "--vnx", "--to", "--out", "--policies"):
        p.add_argument(o, required=True)
    p.add_argument("--scale", type=float, default=1.0)
    p = sp.add_parser("report"); p.set_defaults(f=cmd_report)
    p.add_argument("files", nargs="+"); p.add_argument("--md")
    a = ap.parse_args()
    a.f(a)


if __name__ == "__main__":
    main()
