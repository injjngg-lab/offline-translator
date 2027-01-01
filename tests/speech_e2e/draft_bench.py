#!/usr/bin/env python3
"""对话页“边说边出草稿”离线评估（R68，D-020L）：说话中途隔一会儿把还没切出来的录音重识别，两次一致的开头才显示
（core/LiveCaption.GrayAgreement，同实时字幕），再用快模型先翻。按真实时间轴模拟：识别/翻译耗时按本机实测 × --scale，
上一次没做完就跳过这一拍（App 同样只有一个“工人”）。

量什么（每条长录音）：
  等原文 / 等译文：说话过程中每个 0.1 秒时刻，“最早一段还没显示出来的话”已经说了多久（平均、90%）——越小越像同传。
  改写率：草稿里显示过、后来又被擦掉的字 ÷ 最终字数（一段内的草稿跳动；末次换成准确版单列）。
做法：off 现状（切出来才有）；raw 译文每次整句换；agree 两次译文一致的开头才显示；clause 说完的小半句翻一次就固定、只有尾巴会变（两次一致才显示）；clause_raw 尾巴直接显示。
（试过藏掉译文最后 2～3 块：改写率只从 197% 降到 165%，不行——整句重翻时变的是开头，不是尾巴。）

用法：python3 draft_bench.py --vad silero.onnx --models <目录> --vnx cli:gguf --set zh=<目录> --set en=<目录> [--n 6] [--tick 1.0] [--scale 2]
"""
import argparse
import json
import sys
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE), str(HERE.parent / "media_cap")]
import app_chain as ac  # noqa: E402
import live_caption as lc  # noqa: E402
import longform_bench as lb  # noqa: E402

SR = 16000
PACK = {"zh": ac.M_SENSEVOICE, "en": "voxnexus-en", "ja": ac.M_HAAS15_JA, "ko": ac.M_SENSEVOICE, "vi": ac.M_ZIP_VI, "th": ac.M_CHAOPHRAYA_TH, "lo": ac.M_ZIP_TH}

# sent / sent_raw：只在句末标点断（日语动词在句尾，逗号处的半句单独翻可能翻错方向，拿来对照）
NAMES = ("raw", "agree", "clause", "clause_raw", "clause_mix", "sent", "sent_raw", "sent_mix")
# 译文晚一点上屏（用户 12-25，App Settings.draftTrHoldMs）：只出说完的小半句（App 默认 steady），翻好后再等这么多秒才显示；
# 定稿时沿用原文没变的小半句译文（LiveDraft.finish），只补其余的。-1 = 只出准确版
HOLDS = (0.0, 1.0, 2.0, -1.0)   # clause_mix = App：尾巴短直接显示，长了只显示两次一致的开头
ALL_BREAKS = "，。？！；、,.?!;:؟،؛"
SENT_BREAKS = "。？！?!.؟"   # clause：说完的小半句翻一次就固定，尾巴两次一致才显示；clause_raw：尾巴直接显示


def content(t):
    return sum(1 for x in t if lc.key(x))


def erased(old, new):
    """old 里有字的块，有几块不在 new 的共同开头里 = 被擦掉的"""
    n = lc.agree(old, new)[0]
    return content(old[n:])


def wait_curve(shown, seg_start, seg_end, final_t):
    """shown: [(时刻, 已覆盖到录音哪一秒)]，返回这段说话期间（到定稿为止）每 0.1 秒“还没显示的话最早是多久前说的” """
    out, cov, i = [], seg_start, 0
    for t in np.arange(seg_start, final_t, 0.1):
        while i < len(shown) and shown[i][0] <= t:
            cov = max(cov, shown[i][1])
            i += 1
        out.append(max(0.0, t - cov) if cov < seg_end else 0.0)
    return out


def clauses(toks, lang, min_units, breaks=ALL_BREAKS):
    """把稳定原文切成小半句：遇到标点且这截够长就断开。返回 [说完的小半句…], 还没说完的尾巴"""
    out, cur = [], []
    for i, t in enumerate(toks):
        cur.append(t)
        # 标点后面还有字才算说完了（最后一个标点常常是识别模型给没说完的话硬加的）
        if t.strip()[-1:] in breaks and content(cur) >= min_units and content(toks[i + 1:]) > 0:
            out.append("".join(cur).strip())
            cur = []
    return out, "".join(cur).strip()


def run_stream(x, lang, tgt, asr, vnx, vad, tick, scale, min_units, step_units, silence):
    ends = []
    segs = ac.vad_segments(x, vad, silence=silence, lang=lang, ends=ends)
    names = NAMES
    res = {"src_wait": [], "off_wait": [], "tr_wait": {k: [] for k in names}, "off_tr": [],
           "src_erase": 0, "src_final": 0, "tr_erase": {k: 0 for k in names}, "tr_swap": {k: 0 for k in names},
           "tr_final": 0, "asr_ms": [], "mt_ms": [], "cl_ms": [], "samples": [], "finals": [],
           "hold_wait": {h: [] for h in HOLDS}, "hold_swap": {h: 0 for h in HOLDS}, "hold_final": 0}
    for seg, end in zip(segs, ends):
        t1 = end / SR
        t0 = t1 - len(seg) / SR - 0.5 if t1 - len(seg) / SR - 0.5 > 0 else 0.0
        dur = len(seg) / SR
        ga, gt = lc.GrayAgreement(lang), lc.GrayAgreement(tgt)
        free_asr = free_mt = 0.0
        last_units, prev_src = 0, []
        fx = {b: {"src": [], "tr": [], "ct": lc.GrayAgreement(tgt)} for b in ("clause", "sent")}
        pieces = []   # 只出说完的小半句时：(翻好的时刻, 译文, 已覆盖到录音哪一秒)
        src_shown, tr_shown = [], {k: [] for k in names}
        disp = {k: [] for k in names}
        t = tick
        while t < dur:
            if t < free_asr:
                t += 0.1
                continue
            text, ms = asr(seg[:int(t * SR)])
            res["asr_ms"].append(ms)
            done = t + ms * scale / 1000
            free_asr = done
            stable, _ = ga.feed(text)
            st = lc.tokens(stable, lang)
            res["src_erase"] += erased(prev_src, st)
            prev_src = st
            u, total = content(st), max(1, content(lc.tokens(text, lang)))
            cov = t0 + t * u / total      # 稳定部分大约覆盖到录音哪里
            if u:
                src_shown.append((t0 + done, cov))
            if u >= min_units and u - last_units >= step_units and done >= free_mt:
                out, mms = lb.vnx_chunks(vnx, stable, lang, tgt)
                res["mt_ms"].append(mms)
                last_units, free_mt = u, done + mms * scale / 1000
                tt = lc.tokens(out, tgt)
                ag = lc.tokens(gt.feed(out)[0], tgt)
                # 小半句：说完的只翻一次就不动了
                sep = "" if tgt in lc.CHAR_LANGS else " "
                cand = {"raw": tt, "agree": ag}
                cms = 0.0
                for name, brk in (("clause", ALL_BREAKS), ("sent", SENT_BREAKS)):
                    f = fx[name]
                    done_cl, tail = clauses(st, lang, min_units, brk)
                    covered, pos, fresh = sum(content(lc.tokens(c, lang)) for c in f["src"]), 0, []
                    for c in done_cl:      # 同 LiveDraft.feed：按“说到第几个字”认新的小半句，前面断句变了也不重复、不漏
                        n = content(lc.tokens(c, lang))
                        if pos + n // 2 >= covered:
                            fresh.append(c)
                        pos += n
                    for c in fresh:
                        o, m = lb.vnx_chunks(vnx, c, lang, tgt)
                        cms += m if name == "clause" else 0
                        f["src"].append(c)
                        f["tr"].append(o)
                        if name == "clause":
                            covu = sum(content(lc.tokens(x, lang)) for x in f["src"])
                            pieces.append((t0 + done + cms * scale / 1000, o, t0 + t * min(1.0, covu / total)))
                        f["ct"] = lc.GrayAgreement(tgt)
                    tail_out = ""
                    if content(lc.tokens(tail, lang)) >= min_units // 2:
                        tail_out, m = lb.vnx_chunks(vnx, tail, lang, tgt)
                        cms += m if name == "clause" else 0
                    head = sep.join(f["tr"])
                    agreed = f["ct"].feed(tail_out)[0]
                    cand[name] = lc.tokens((head + sep + agreed).strip(), tgt)
                    if name == "clause":
                        long_tail = content(lc.tokens(tail, lang)) > 2 * min_units
                        cand["clause_mix"] = lc.tokens((head + sep + (agreed if long_tail else tail_out)).strip(), tgt)
                    if name == "sent":      # 日语、韩语 App 只在句末断（LiveDraft.breaksFor）
                        long_tail = content(lc.tokens(tail, lang)) > 2 * min_units
                        cand["sent_mix"] = lc.tokens((head + sep + (agreed if long_tail else tail_out)).strip(), tgt)
                    cand[name + "_raw"] = lc.tokens((head + sep + tail_out).strip(), tgt)
                res["cl_ms"].append(cms)
                for k, v in cand.items():
                    res["tr_erase"][k] += erased(disp[k], v)
                    disp[k] = v
                    if content(v):
                        tr_shown[k].append((t0 + free_mt, t0 + t * u / total * content(v) / max(1, content(tt))))
            t = max(t + tick, free_asr - 0.0 if free_asr > t + tick else t + tick)
        ftxt, fms = asr(seg)
        out, mms = lb.vnx_chunks(vnx, ftxt, lang, tgt) if ftxt.strip() else ("", 0)
        ts, tr = t1 + fms * scale / 1000, t1 + (fms + mms) * scale / 1000
        se = t0 + dur
        ft = lc.tokens(out, tgt)
        res["src_final"] += content(lc.tokens(ftxt, lang))
        res["tr_final"] += content(ft)
        res["src_wait"] += wait_curve(src_shown, t0, se, ts)
        res["off_wait"] += wait_curve([], t0, se, ts)
        res["off_tr"] += wait_curve([], t0, se, tr)
        for name in ("clause", "sent"):
            # 固定下来的小半句译文，和停顿时整段准确版有多不一样（字级编辑距离 ÷ 准确版长度，越小越说明草稿靠谱）
            if fx[name]["tr"]:
                res["samples"].append({"kind": name, "src": fx[name]["src"], "draft": fx[name]["tr"], "final_src": ftxt, "final": out})
        # 定稿：原文开头几个小半句没变就沿用草稿译文（LiveDraft.finish），其余的由准确版补
        sep = "" if tgt in lc.CHAR_LANGS else " "
        fdone, ftail = clauses(lc.tokens(ftxt, lang), lang, mu_ := (8 if lang in lc.CHAR_LANGS else 4), ALL_BREAKS)
        fall = fdone + ([ftail] if ftail else [])
        bare = lambda x: [lc.key(y) for y in lc.tokens(x, lang) if lc.key(y)]  # noqa: E731
        same = 0
        while same < min(len(fall), len(fx["clause"]["src"])) and bare(fall[same]) == bare(fx["clause"]["src"][same]):
            same += 1
        rest_src = sep.join(fall[same:]) if lang not in lc.CHAR_LANGS else "".join(fall[same:])
        rest_out = lb.vnx_chunks(vnx, rest_src, lang, tgt)[0] if rest_src.strip() else ""
        app_final = lc.tokens((sep.join(fx["clause"]["tr"][:same] + [rest_out])).strip(), tgt)
        if same:   # 盲评用：沿用草稿小半句译文的定稿 vs 整段重翻的定稿（同一段原文）
            res["finals"].append({"src": ftxt, "full": out, "reuse": "".join(app_final).strip(), "kept": same, "clauses": len(fall)})
        res["hold_final"] += content(app_final)
        for h in HOLDS:
            vis = [] if h < 0 else [p for p in pieces if p[0] + h <= tr]
            shown_h = lc.tokens(sep.join(p[1] for p in vis).strip(), tgt)
            res["hold_swap"][h] += erased(shown_h, app_final)
            res["hold_wait"][h] += wait_curve([(p[0] + h, p[2]) for p in vis], t0, se, tr)
        for k in names:
            res["tr_swap"][k] += erased(disp[k], ft)
            res["tr_wait"][k] += wait_curve(tr_shown[k], t0, se, tr)
    return res


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--vad", required=True)
    ap.add_argument("--models", required=True)
    ap.add_argument("--vnx", required=True)
    ap.add_argument("--set", action="append", required=True)
    ap.add_argument("--n", type=int, default=6)
    ap.add_argument("--max-sec", type=float, default=90)
    ap.add_argument("--tick", default="1.0")
    ap.add_argument("--scale", type=float, default=2.0, help="手机比本机慢几倍")
    ap.add_argument("--longest", action="store_true", help="挑最长的 n 条（没有长段集的语言，用对话集里最长的连续录音）")
    ap.add_argument("--out")
    a = ap.parse_args()
    cli, gguf = a.vnx.rsplit(":", 1)
    vnx, rows = lb.Vnx(cli, gguf), []
    for item in a.set:
        lang, d = item.split("=", 1)
        tgt = "zh" if lang != "zh" else "en"
        man = [json.loads(line) for line in open(Path(d) / "manifest.jsonl")]
        man = sorted(man, key=lambda r: -r.get("dur", 0))[:a.n] if a.longest else man[::max(1, len(man) // a.n)][:a.n]
        asr = lb.Asr(Path(a.models), lang, PACK[lang])
        mu, su = (8, 4) if lang in lc.CHAR_LANGS else (4, 2)
        for tick in (float(v) for v in a.tick.split(",")):
            allr = [run_stream(lb.read_wav(str(Path(d) / r["wav"]))[:int(a.max_sec * SR)], lang, tgt, asr, vnx, a.vad,
                               tick, a.scale, mu, su, ac.pause_default(lang)) for r in man]

            def cat(f):
                return np.concatenate([np.array(f(r)) for r in allr])

            def tot(f):
                return sum(f(r) for r in allr)
            show = lambda v: f"{v.mean():.2f}/{np.percentile(v, 90):.2f}"  # noqa: E731
            row = {"lang": lang, "tick": tick, "等原文 现状": show(cat(lambda r: r["off_wait"])), "等原文 草稿": show(cat(lambda r: r["src_wait"])),
                   "原文改写%": round(100 * tot(lambda r: r["src_erase"]) / max(1, tot(lambda r: r["src_final"])), 1),
                   "等译文 现状": show(cat(lambda r: r["off_tr"])),
                   "asr_ms": round(float(cat(lambda r: r["asr_ms"]).mean())), "mt_ms": round(float(cat(lambda r: r["mt_ms"]).mean())), "cl_ms": round(float(cat(lambda r: r["cl_ms"]).mean()))}
            fin = max(1, tot(lambda r: r["tr_final"]))
            for k in NAMES:
                row[k] = {"等译文": show(cat(lambda r: r["tr_wait"][k])), "改写%": round(100 * tot(lambda r: r["tr_erase"][k]) / fin, 1),
                          "定稿时换掉%": round(100 * tot(lambda r: r["tr_swap"][k]) / fin, 1)}
            hf = max(1, tot(lambda r: r["hold_final"]))
            for h in HOLDS:
                row[f"只出小半句 晚{h:g}秒" if h >= 0 else "只出准确版"] = {
                    "等译文": show(cat(lambda r: r["hold_wait"][h])), "定稿时改掉%": round(100 * tot(lambda r: r["hold_swap"][h]) / hf, 1)}
            row["samples"] = [x for r in allr for x in r["samples"]][:40]
            row["finals"] = [x for r in allr for x in r["finals"]]
            rows.append(row)
            print(json.dumps({k: v for k, v in row.items() if k not in ("samples", "finals")}, ensure_ascii=False), flush=True)
    if a.out:
        Path(a.out).write_text(json.dumps(rows, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
