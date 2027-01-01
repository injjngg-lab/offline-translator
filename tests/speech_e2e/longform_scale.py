#!/usr/bin/env python3
"""长段边说边译的大规模测评（D-016，12-21）：真人长段（longform_fetch.py → lf-{lang}-{scene}）+ 合成长段播报/讲解
（longform-synth.yml → synth-lf-{lang}），每条 1–3 分钟，按 App 的方式切段、识别、翻译，比几种做法。

用户 12-21：“这个翻译分数是不是太低了”“同意，去补充样本，再提升，长对话通常是普通场景，广播，说明，演讲等等”；
规模：每语×每场景 ≥100 段 1–3 分钟；“重点场景是英文和中文”。

三步（都在 CI 上分片跑，longform-scale.yml）：
  run    识别 + 翻译：每条测试流、每个识别模型：
           A0 逐段识别；A1-W 整轮重识别（App 现用，W = open_seconds：中文 10 秒、英语 20 秒定稿）。
           翻译（只比外→中/中→英这一对方向，其他语言以后加）：
             M0   原做法（并成一个气泡整段重翻，≤160 字/480 字母，混元 1.8B）
             M4p  App 现用（整轮重识别 + 按段增量翻、带前 2 段原文，混元 1.8B；高质量档 7B 同理）
             V0   标准档英↔中原做法（VoxNexus 小模型，并气泡整段重翻，不能带上文）
             VP   标准档英↔中 App 现用（VoxNexus，按段增量翻，不带上文）
             VS   VoxNexus 按句（识别结果句末标点）重译、句子没变沿用（候选：整句比半截段好翻）
             M4p4 M4p 但带前 4 段原文（J7 候选：上文 2→4）
             VH   D-016 App 标准档英↔中新做法：同一轮第 1 段 VoxNexus，第 2 段起混元带前 2 段原文替换（定稿）
  refs   参考译文：有人工译文的（ACL 60/60 中文、合成台词的对照文）直接用；没有的用 --mt-model（高质量档 7B）
         把人工转写逐句带前两句上文翻（贪心），整条接起来。
  score  打分：chrF（整条）+ COMET（wmt22-comet-da；整条太长，先把译文按参考句对齐切开——中文按字、英文按词做编辑距离
         对齐，即 mwerSegmenter 的做法——再逐组打分，按参考长度加权平均）；有 --kiwi 再加不需参考的 CometKiwi。

用法：
  python3 longform_scale.py run --data <放 lf-*/、synth-lf-* 解压目录> --models <模型> --mt-cli build-host/mt_cli \
      --mt-model hy18.gguf [--vnx cli:model.gguf] --langs en,zh --shard 1/20 --out run-1.jsonl
  python3 longform_scale.py refs --data ... --mt-cli ... --mt-model hy7b.gguf --shard 1/10 --out refs-1.json
  python3 longform_scale.py score --refs refs.json --out report.json run-*.jsonl
"""
import argparse
import json
import random
import re
import sys
import time
from collections import defaultdict
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import longform_bench as lb  # noqa: E402
from longform_bench import ac, SR  # noqa: E402

SCENES = ("conv", "talk", "explain", "announce")
ASR_PACKS = {"en": ["voxnexus-en", ac.M_PARAKEET_EN], "zh": [ac.M_SENSEVOICE]}
PAUSES = (0.35, 0.6, 0.8, 1.2, 1.8)


# ---------------------------------------------------------------- 测试流
def real_streams(root: Path, lang):
    out = []
    for man in sorted(root.glob(f"lf-{lang}-*/{lang}/*/manifest.jsonl")) + sorted(root.glob(f"{lang}/*/manifest.jsonl")):
        d = man.parent
        for line in open(man):
            r = json.loads(line)
            tgt = "en" if lang == "zh" else "zh"
            refs = [s.get("refs", {}).get(tgt) for s in r["segs"]]
            out.append({"id": r["id"], "lang": lang, "scene": r["scene"], "corpus": r["corpus"], "real": True,
                        "wav": str(d / r["wav"]), "src": [s["text"] for s in r["segs"]],
                        "ref": refs if all(refs) else None})
    return out


def synth_streams(root: Path, lang):
    """synth-lf：同一篇台词（dlg）按句号顺序接，句间停顿按固定随机序列取；scene=announce（广播）或 explain（讲解）"""
    out = []
    for man in sorted(root.glob(f"synth-lf-{lang}/{lang}/manifest.jsonl")) + sorted(root.glob(f"synth/{lang}/manifest.jsonl")):
        d = man.parent
        groups = defaultdict(list)
        for line in open(man):
            r = json.loads(line)
            if "-lf-" in r["id"]:
                groups[r["dlg"]].append(r)
        tgt = "en" if lang == "zh" else "zh"
        for dlg, rs in sorted(groups.items()):
            rs.sort(key=lambda r: int(re.search(r"-(\d+)@", r["id"]).group(1)))
            scene = "announce" if "lf-announce" in (rs[0].get("topic") or rs[0].get("scene") or rs[0].get("style", "")) else None
            out.append({"id": dlg, "lang": lang, "scene": scene, "corpus": "synth", "real": False, "synth_rows": [str(d / r["wav"]) for r in rs],
                        "src": [r.get("text", "") for r in rs], "ref": [r.get(tgt, "") for r in rs]})
    return out


def scene_of_synth(stream, script_dir: Path):
    """合成台词的场景：看台词文件里的 scene（lf-announce-* = 广播，lf-guide-* = 讲解）"""
    if stream["scene"]:
        return stream["scene"]
    sid = stream["id"]
    lang = stream["lang"]
    for line in open(script_dir / f"{lang}.jsonl"):
        r = json.loads(line)
        if r["dlg"] == sid:
            return "announce" if r["scene"].startswith("lf-announce") else "explain"
    return "announce"


def load_audio(st):
    if "wav" in st:
        return lb.read_wav(st["wav"])
    rnd = random.Random(st["id"])
    parts = []
    for i, p in enumerate(st["synth_rows"]):
        if i:
            parts.append(np.zeros(int(rnd.choice(PAUSES) * SR), dtype=np.float32))
        parts.append(lb.read_wav(p))
    parts.append(np.zeros(2 * SR, dtype=np.float32))
    return np.concatenate(parts)


def all_streams(root, langs, script_dir):
    out = []
    for lang in langs:
        for st in real_streams(root, lang) + synth_streams(root, lang):
            st["scene"] = st["scene"] or scene_of_synth(st, script_dir)
            out.append(st)
    out.sort(key=lambda s: s["id"])
    return out


def shard(items, spec):
    if not spec:
        return items
    k, n = (int(x) for x in spec.split("/"))
    return [x for i, x in enumerate(items) if i % n == k - 1]


def freeze(pieces, entries, src):
    """新定稿的那几段换成冻结的段：整片定稿就沿用原来的段；只定了前半（半句留到下一段，App TurnWindow.commit 的 hold）时
    按原来的段对齐切出前半，不能把整片（含半句）都冻住——否则半句会被翻两次（D-037L 前这里有这个毛病）"""
    done = lb.join_all(entries, src)
    if not pieces or lb.join_all(pieces, src) == done:
        return [p for p in pieces if p]
    return [x for x in lb.split_prev(done, pieces, src) if x] or [done]


# ---------------------------------------------------------------- 翻译做法
def run_pieces(tr, steps, src, tgt, ctx_n=2):
    """按段增量（App TurnWindow.splitOpen）：tr(段, 上文元组) → (译文, ms)；上文为空元组时不带上文"""
    sep = "" if tgt in ("zh", "ja", "th") else " "
    memo, displays, step_ms = {}, [], []
    frozen, prev_committed, pieces = [], 0, []
    for committed, open_text, _, ids in steps:
        if len(committed) > prev_committed:
            frozen += freeze(pieces, committed[prev_committed:], src)
            prev_committed = len(committed)
            pieces = []
        new = [x for x in lb.split_prev(open_text, pieces, src) if x] if pieces and len(ids) > 1 else [open_text.strip()]
        pieces = new or [open_text.strip()]
        allu = frozen + pieces
        outs, ms = [], 0.0
        for i, u in enumerate(allu):
            if not u:
                continue
            ctx = tuple(lb.tail(x, src, 60) for x in allu[max(0, i - ctx_n):i]) if ctx_n else ()
            key = (u, ctx)
            if key not in memo:
                memo[key], m = tr(u, ctx)
                ms += m
            outs.append(memo[key])
        displays.append(sep.join(o for o in outs if o))
        step_ms.append(ms)
    return displays, step_ms


def smart_steps(pieces, texts, rule, lang, carry_old=False, mode="new"):
    """按意思切段（D-001D）的每一步：每段单独定稿，停在半句上的半句留到下一段（TurnWindow + SentenceJoin）。格式同 window_steps
    carry_old：D-037L 之前的接法（中文没句号整段当半句、上限 60 字、可连环接），做对照用
    mode（只看中文）：new = App 现在（没句号整片当半句、上限 60 字、接过的不再接、停顿规则、按句末切的整句不接）；clause = D-037L 试过的只留最后一个 ≤20 字小句
    （12-28 长段 COMET 78.0 对 new 80.6）；nopause = 不用停顿规则；nochain = D-040L（12-29 之前：按句末切的整句照样接、接时不留逗号）"""
    import seam_merge
    import smart_cut as sc
    steps, committed, tail, end, carry, why = [], [], "", -10 * SR, "", ""
    for i, (p, (t, dt)) in enumerate(zip(pieces, texts)):
        t = t.strip()
        if tail and t:
            head, half = sc.split_tail(tail, lang, clause=mode == "clause" and not carry_old)
            chained = bool(carry) and half.startswith(carry) and not carry_old   # 接上来的半句整片还没说完：不再往下接（D-037L）
            carry = ""
            zh_max = 20 if mode == "clause" and not carry_old else 60
            # 中文上一段在真停顿处切的（pause-*，人至少停了 0.45 秒）、半句又收得住：不接（TurnWindow.endPaused，12-27 真机 cb24401）
            paused = lang == "zh" and not carry_old and mode != "nopause" and why.startswith("pause") and rule.finished(half)
            # 中文上一段按句末切的（sentence）、片尾句号收住又收得住：也不接（TurnWindow.endSentence，12-29 真机 92d7847 31 段接 9 次里 8 次是这样）
            stop = half.rstrip()[-1:] in ("。", "！", "？", "?", "!")
            if lang == "zh" and mode == "new" and not carry_old and why == "sentence" and stop and rule.finished(half):
                paused = True
            if not chained and not paused and (p["b"] - end) / SR < 2 and sc.joins(rule, tail, t) and (len(half) <= zh_max if lang == "zh" else len(half.split()) <= 40):
                if head:
                    committed.append(head)
                comma = lang == "zh" and mode == "new" and not carry_old and stop and rule.finished(half)
                half = half.rstrip(". ?!…,。！？，、")
                carry = half
                if lang == "zh":
                    t = half + ("，" if comma else "") + t   # 原来句号收住的：接上时留逗号（TurnWindow.carryStop）
                else:
                    w = t.split(" ", 1)
                    if w[0][:1].isupper() and w[0][1:] == w[0][1:].lower() and seam_merge.is_function_word(w[0]):
                        w[0] = w[0].lower()
                    t = half + " " + " ".join(w)
            else:
                committed.append(tail)
        tail, end, why = t or tail, p["e"], p.get("why", "")
        steps.append((list(committed), tail, dt, [i]))
    return steps


def miss_counts(steps, src, ctx_n=2):
    """每一步按 App 做法（TurnWindow.splitOpen + 段/上文缓存）要真翻几段、几个字/词：整轮重识别把前面的段改了字也要重翻"""
    seen, out = set(), []
    frozen, prev_committed, pieces = [], 0, []
    for committed, open_text, _, ids in steps:
        if len(committed) > prev_committed:
            frozen += freeze(pieces, committed[prev_committed:], src)
            prev_committed = len(committed)
            pieces = []
        new = [x for x in lb.split_prev(open_text, pieces, src) if x] if pieces and len(ids) > 1 else [open_text.strip()]
        pieces = new or [open_text.strip()]
        allu = frozen + pieces
        n = u_n = 0
        for i, u in enumerate(allu):
            if not u:
                continue
            ctx = tuple(lb.tail(x, src, 60) for x in allu[max(0, i - ctx_n):i])
            if (u, ctx) not in seen:
                seen.add((u, ctx))
                n += 1
                u_n += lb.units(u, src)
        out.append([n, u_n, len([p for p in pieces if p])])
    return out


def run_sents(tr, steps, src, tgt, ctx_n=0):
    """按句（识别结果的句末标点）重译、句子没变就沿用：给不能带上文的 VoxNexus 试——整句翻比半截段落翻更完整"""
    sep = "" if tgt in ("zh", "ja", "th") else " "
    memo, displays, step_ms = {}, [], []
    for committed, open_text, _, _ in steps:
        sents = lb.sentences(lb.join_all(committed + [open_text], src), src)
        outs, ms = [], 0.0
        for i, snt in enumerate(sents):
            ctx = tuple(lb.tail(x, src, 60) for x in sents[max(0, i - ctx_n):i]) if ctx_n else ()
            if (snt, ctx) not in memo:
                memo[(snt, ctx)], m = tr(snt, ctx)
                ms += m
            outs.append(memo[(snt, ctx)])
        displays.append(sep.join(o for o in outs if o))
        step_ms.append(ms)
    return displays, step_ms


def cmd_run(a):
    root, models = Path(a.data), Path(a.models)
    vad_model = str(models / "silero_vad.onnx")
    langs = a.langs.split(",")
    streams = all_streams(root, langs, Path(a.scripts))
    if a.only:
        streams = [x for x in streams if re.search(a.only, x["id"])]
    streams = shard(streams, a.shard)
    if a.limit:
        streams = streams[: a.limit]
    mt = lb.Mt(a.mt_cli, a.mt_model, cache_file=a.mt_cache) if a.mt_cli else None
    vnx = lb.Vnx(*a.vnx.split(":", 1)) if a.vnx else None
    asrs = {}
    out = open(a.out, "a")
    done = set()
    if Path(a.out).exists():
        for line in open(a.out):
            try:
                d = json.loads(line)
                done.add((d["id"], d["pack"]))
            except Exception:  # noqa
                pass
    print(f"本分片 {len(streams)} 条测试流", flush=True)
    for st in streams:
        lang = st["lang"]
        tgt = "en" if lang == "zh" else "zh"
        audio = load_audio(st)
        seg_ends = []
        smart = None
        if ac.SMART_CUT and lang in ac.SMART_LANGS and (models / ac.draft_pack(lang)).exists():   # D-001D 按意思切段
            dp = ac.draft_pack(lang)
            asrs.setdefault(dp, None)
            asrs[dp] = asrs[dp] or lb.Asr(models, lang, dp)
            smart = ac.smart_segments(audio, lang, asrs[dp].rec, ends=seg_ends)
            segs = [p["core"] for p in smart]
        else:
            segs = ac.vad_segments(audio, vad_model, lang=lang, ends=seg_ends)
        seg_times = [e / SR for e in seg_ends]
        if not segs:
            continue
        for pack in ASR_PACKS[lang]:
            if (st["id"], pack) in done or (a.packs and pack not in a.packs.split(",")):
                continue
            if pack not in asrs:
                if not (models / pack).exists():
                    print("缺模型", pack, file=sys.stderr)
                    asrs[pack] = None
                else:
                    asrs[pack] = lb.Asr(models, lang, pack)
            asr = asrs[pack]
            if asr is None:
                continue
            t0 = time.time()
            r = {"id": st["id"], "lang": lang, "scene": st["scene"], "corpus": st["corpus"], "real": st["real"], "pack": pack,
                 "dur": round(len(audio) / SR, 1), "n_seg": len(segs), "src_ref": st["src"], "ref": st["ref"]}
            if smart is not None:
                seg_out = []
                for p in smart:
                    t1 = time.perf_counter()
                    txt = ac.post(ac.decode_piece(asr.rec, pack, lang, p, " ".join(t for t, _ in seg_out)), lang, pack)
                    seg_out.append((txt, (time.perf_counter() - t1) * 1000))
            else:
                seg_out = [asr(s) for s in segs]
            seg_texts = [t for t, _ in seg_out]
            win = lb.open_seconds(lang)   # App TurnWindow.openSecondsFor（D-016：中文 10 秒，英语 20 秒）
            steps = smart_steps(smart, seg_out, ac._smart[lang][1], lang, a.carry_old, a.carry_mode) if smart is not None else lb.window_steps(segs, asr, win)
            ref_src = lb.join_all(st["src"], lang)
            a0 = lb.join_all(seg_texts, lang)
            a1 = lb.join_all(steps[-1][0] + [steps[-1][1]], lang)
            r["asr"] = {"A0": {"text": a0, "err": lb.err_rate(a0, ref_src, lang), "last_ms": round(seg_out[-1][1])},
                        f"A1-{win}": {"text": a1, "err": lb.err_rate(a1, ref_src, lang), "last_ms": round(steps[-1][2]),
                                  "src_erasure": round(lb.erasure([lb.join_all(c + [o], lang) for c, o, _, _ in steps]), 3)}}
            for w2 in (int(x) for x in (a.extra_win or "").split(",") if x):
                if w2 != win:   # 对照别的整轮窗口（D-017L：英语 10 秒行不行）
                    st2 = lb.window_steps(segs, asr, w2)
                    t2 = lb.join_all(st2[-1][0] + [st2[-1][1]], lang)
                    r["asr"][f"A1-{w2}"] = {"text": t2, "err": lb.err_rate(t2, ref_src, lang), "last_ms": round(st2[-1][2]),
                                            "total_ms": round(sum(x[2] for x in st2))}
            r["asr"][f"A1-{win}"]["total_ms"] = round(sum(x[2] for x in steps))
            r["mt"] = {}
            runs = {}
            if a.asr_only:
                mt_ = vnx_ = None
            else:
                mt_, vnx_ = mt, vnx
            want = (lambda k: not a.runs or k in a.runs.split(","))   # --runs：只跑这几种（D-018L 排队模拟只要 App 那几种）
            if mt_ and pack in ASR_PACKS[lang][: (2 if a.mt_all_packs else 1)]:
                if want("M0"):
                    runs["M0"] = lb.run_m0(mt, seg_texts, lang, tgt)
                if want("M4p") or (want("VH") and lang == "zh"):
                    runs["M4p"] = run_pieces(lambda u, c: lb.translate(mt, u, lang, tgt, list(c)), steps, lang, tgt)
                if want("M4p4"):
                    runs["M4p4"] = run_pieces(lambda u, c: lb.translate4(mt, u, lang, tgt, list(c)), steps, lang, tgt, ctx_n=4)
            if vnx_ and f"{lang}-{tgt}" in ("en-zh", "zh-en"):
                if want("V0"):
                    runs["V0"] = lb.vnx_runs(vnx, seg_texts, steps, lang, tgt)["V0"]
                if want("VP") or want("VH"):
                    runs["VP"] = run_pieces(lambda u, c: lb.vnx_chunks(vnx, u, lang, tgt), steps, lang, tgt, ctx_n=0)
                if want("VS"):
                    runs["VS"] = run_sents(lambda u, c: lb.vnx_chunks(vnx, u, lang, tgt), steps, lang, tgt)
                if mt and "M4p" in runs and lang == "zh" and want("VH"):   # App LONG_TURN_REFINE_FROM（D-016 COMET 后只留中文说话）
                    # App D-016（Translators.LONG_TURN_REFINE）：同一轮第 1 段没有前文 → VoxNexus；第 2 段起带前 2 段原文 → 混元替换
                    # （草稿也是 VoxNexus 先出，这里只算定稿；和 M4p 同样的 (段, 上文) 命中混元缓存）
                    runs["VH"] = run_pieces(lambda u, c: lb.translate(mt, u, lang, tgt, list(c)) if c else lb.vnx_chunks(vnx, u, lang, tgt),
                                            steps, lang, tgt)
            # D-018L 排队模拟用：每段交出的时刻、长度，每一步整轮识别和各种翻译的耗时（只算真翻的段）
            r["timeline"] = {"t": [round(x, 2) for x in seg_times], "dur": [round(len(x) / SR, 2) for x in segs],
                             "asr_ms": [round(x[2]) for x in steps],
                             "miss": miss_counts(steps, lang),
                             "mt_ms": {k: [round(x) for x in ms] for k, (_, ms) in runs.items()}}
            for name, (disp, ms) in runs.items():
                r["mt"][name] = {"final": disp[-1], "erasure": round(lb.erasure(disp), 3), "last_ms": round(ms[-1]),
                                 "total_ms": round(sum(ms))}
            r["sec"] = round(time.time() - t0, 1)
            out.write(json.dumps(r, ensure_ascii=False) + "\n")
            out.flush()
            print(st["id"], pack, f"{r['sec']}s", "识别", r["asr"]["A0"]["err"], r["asr"][f"A1-{win}"]["err"],
                  {k: v["final"][:30] for k, v in r["mt"].items()}, flush=True)


# ---------------------------------------------------------------- 参考译文
def cmd_refs(a):
    root = Path(a.data)
    streams = [s for s in all_streams(root, a.langs.split(","), Path(a.scripts)) if not s["ref"] and (not a.only or re.search(a.only, s["id"]))]
    streams = shard(streams, a.shard)
    if a.limit:
        streams = streams[: a.limit]
    mt = lb.Mt(a.mt_cli, a.mt_model, cache_file=a.mt_cache)
    got = json.loads(Path(a.out).read_text()) if Path(a.out).exists() else {}
    for st in streams:
        if st["id"] in got:
            continue
        lang = st["lang"]
        tgt = "en" if lang == "zh" else "zh"
        outs = []
        for i, sent in enumerate(st["src"]):
            o, _ = lb.translate(mt, sent, lang, tgt, st["src"][max(0, i - 2):i])
            outs.append(o)
        got[st["id"]] = outs
        Path(a.out).write_text(json.dumps(got, ensure_ascii=False))
        print(st["id"], len(outs), outs[0][:40] if outs else "", flush=True)


# ---------------------------------------------------------------- 打分
def toks(s, lang):
    return list(re.sub(r"\s+", "", s)) if lang in ("zh", "ja", "th") else s.split()


def align_split(hyp, refs, lang):
    """译文按参考句切开（mwerSegmenter 做法的简化版）：hyp 和参考接起来的序列做编辑距离对齐，参考句边界映射到 hyp 上。
    返回和 refs 一样多的片段。"""
    rt = [toks(r, lang) for r in refs]
    flat = [t for r in rt for t in r]
    ends, e = [], 0
    for r in rt:
        e += len(r)
        ends.append(e)
    ht = toks(hyp, lang)
    n, m = len(flat), len(ht)
    if not n or not m:
        return [""] * len(refs)
    # 带回溯的编辑距离（n·m 最多约 1500×1500，用 numpy 一行一行算）
    D = np.zeros((n + 1, m + 1), dtype=np.int32)
    D[0] = np.arange(m + 1)
    B = np.zeros((n + 1, m + 1), dtype=np.int8)   # 0 对角 1 上（删参考） 2 左（插 hyp）
    ha = np.array(ht, dtype=object)
    for i in range(1, n + 1):
        sub = D[i - 1, :-1] + (ha != flat[i - 1]).astype(np.int32)
        up = D[i - 1, 1:] + 1
        best = np.minimum(sub, up)
        B[i, 1:] = np.where(sub <= up, 0, 1)
        D[i, 0] = i
        B[i, 0] = 1
        row = D[i]
        row[1:] = best
        ar = np.arange(m + 1, dtype=np.int32)
        lft = np.minimum.accumulate(row - ar) + ar     # 左移（插入 hyp）：row[j] = min(row[j], row[j-1]+1) 的向量写法
        B[i, lft < row] = 2
        D[i] = np.minimum(row, lft)
    # 回溯：记下每个参考位置 i 对应到的 hyp 位置
    pos = [0] * (n + 1)
    i, j = n, m
    pos[n] = m
    while i > 0:
        if j > 0 and B[i, j] == 2:
            j -= 1
            continue
        if j > 0 and B[i, j] == 0:
            i -= 1
            j -= 1
        else:
            i -= 1
        pos[i] = j
    cuts = [pos[e] for e in ends]
    cuts[-1] = m
    out, fr = [], 0
    sep = "" if lang in ("zh", "ja", "th") else " "
    for c in cuts:
        out.append(sep.join(ht[fr:c]))
        fr = max(fr, c)
    return out


def group_refs(src, refs, lang, max_units=120):
    """参考句按顺序并成 ≤max_units（字/词）的组，COMET 一组打一次分（太碎的句子对齐容易错位）"""
    groups, cur_s, cur_r, cur_n = [], [], [], 0
    for s, r in zip(src, refs):
        n = len(toks(r, lang))
        if cur_r and cur_n + n > max_units:
            groups.append((cur_s, cur_r))
            cur_s, cur_r, cur_n = [], [], 0
        cur_s.append(s)
        cur_r.append(r)
        cur_n += n
    if cur_r:
        groups.append((cur_s, cur_r))
    return groups


ZH_PUNCT = str.maketrans({",": "，", "?": "？", "!": "！", ":": "：", ";": "；"})


def norm_out(t, tgt):
    """打分前统一写法：中文译文里的半角标点换全角（VoxNexus 出半角逗号，混元出全角；不统一的话 chrF/COMET 会因标点差几分）"""
    if tgt != "zh":
        return t
    t = re.sub(r"(?<=[\u4e00-\u9fff])\.(?!\d)", "。", t)
    return t.translate(ZH_PUNCT)


def cmd_score(a):
    import sacrebleu
    refs_mt = {}
    for f in (a.refs or "").split(","):
        if f and Path(f).exists():
            refs_mt.update(json.loads(Path(f).read_text()))
    rows = [json.loads(line) for f in a.inputs for line in open(f)]
    rows.sort(key=lambda r: (r["id"], r["pack"]))
    if a.only:
        rows = [r for r in rows if re.search(a.only, r["id"])]
    rows = shard(rows, a.shard)   # COMET 在 CI CPU 上慢（全量 1 台 5 小时跑不完），分片打分再用 merge 汇总
    jobs, owners = [], []
    for r in rows:
        tgt = "en" if r["lang"] == "zh" else "zh"
        refs = r.get("ref") or refs_mt.get(r["id"])
        if not refs:
            continue
        r["ref_kind"] = "human" if r.get("ref") else "model"
        sep = "" if tgt == "zh" else " "
        r["ref_text"] = sep.join(refs)
        groups = group_refs(r["src_ref"], refs, tgt)
        gref = [sep.join(g[1]) for g in groups]
        gsrc = [lb.join_all(g[0], r["lang"]) for g in groups]
        r["ref_text"] = norm_out(r["ref_text"], tgt)
        gref = [norm_out(x, tgt) for x in gref]
        for name, m in r["mt"].items():
            hyp = norm_out(m["final"], tgt)
            m["chrf"] = round(sacrebleu.sentence_chrf(hyp, [r["ref_text"]]).score, 2)
            parts = align_split(hyp, gref, tgt)
            for k, (s, h, rf) in enumerate(zip(gsrc, parts, gref)):
                jobs.append({"src": s, "mt": h, "ref": rf})
                owners.append((r, name, len(toks(rf, tgt))))
            m["_parts"] = len(parts)
    print(f"COMET 打分 {len(jobs)} 组", flush=True)
    if a.comet and jobs:
        from comet import download_model, load_from_checkpoint
        model = load_from_checkpoint(download_model(a.comet))
        sc = model.predict(jobs, batch_size=32, gpus=0, progress_bar=False).scores
        acc = defaultdict(lambda: [0.0, 0])
        for (r, name, w), s in zip(owners, sc):
            k = (id(r), name)
            acc[k][0] += s * w
            acc[k][1] += w
        for r in rows:
            for name, m in r.get("mt", {}).items():
                v = acc.get((id(r), name))
                if v and v[1]:
                    m["comet"] = round(100 * v[0] / v[1], 2)
    if a.kiwi and jobs:
        try:
            from comet import download_model, load_from_checkpoint
            km = load_from_checkpoint(download_model(a.kiwi))
            sc = km.predict([{"src": j["src"], "mt": j["mt"]} for j in jobs], batch_size=32, gpus=0, progress_bar=False).scores
            acc = defaultdict(lambda: [0.0, 0])
            for (r, name, w), x in zip(owners, sc):
                acc[(id(r), name)][0] += x * w
                acc[(id(r), name)][1] += w
            for r in rows:
                for name, m in r.get("mt", {}).items():
                    v = acc.get((id(r), name))
                    if v and v[1]:
                        m["kiwi"] = round(100 * v[0] / v[1], 2)
        except Exception as e:  # noqa
            print("CometKiwi 不可用：", type(e).__name__, str(e)[:200], flush=True)
    with open(a.out + ".items.jsonl", "w") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    report(rows, a.out)


def cmd_merge(a):
    rows = [json.loads(line) for f in a.inputs for line in open(f)]
    with open(a.out + ".items.jsonl", "w") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    report(rows, a.out)


def report(rows, out):
    agg = defaultdict(lambda: defaultdict(list))
    for r in rows:
        rk = "人工参考" if r.get("ref_kind") == "human" else ("7B参考" if r.get("ref_kind") else "无参考")
        keys = [(r["lang"], r["pack"], r["scene"], rk), (r["lang"], r["pack"], "全部", rk), (r["lang"], r["pack"], r["scene"], "全部"),
                (r["lang"], r["pack"], "全部", "全部")]
        for k in keys:
            g = agg[k]
            for an, v in r["asr"].items():
                g[f"识别 {an}"].append(v["err"][0] / max(1, v["err"][1]))
            for name, m in r.get("mt", {}).items():
                for f in ("chrf", "comet", "kiwi", "erasure", "last_ms"):
                    if f in m:
                        g[f"{name} {f}"].append(m[f])
            g["条数"].append(1)
    res = {" / ".join(k): {n: round(float(np.mean(v)) * (100 if n.startswith("识别") else 1), 2) if n != "条数" else len(v)
                           for n, v in g.items()} for k, g in sorted(agg.items())}
    Path(out).write_text(json.dumps(res, ensure_ascii=False, indent=1))
    for k, v in res.items():
        print("==", k, json.dumps(v, ensure_ascii=False))


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    for c in ("run", "refs"):
        p = sub.add_parser(c)
        p.add_argument("--data", required=True)
        p.add_argument("--langs", default="en,zh")
        p.add_argument("--scripts", default=str(HERE / "scripts_longform"))
        p.add_argument("--shard")
        p.add_argument("--mt-cli")
        p.add_argument("--mt-model")
        p.add_argument("--mt-cache")
        p.add_argument("--out", required=True)
        p.add_argument("--limit", type=int, default=0)
        p.add_argument("--only", help="只跑 id 匹配这个正则的测试流（如 ^lf-en-conv）")
    p = sub.choices["run"]
    p.add_argument("--models", required=True)
    p.add_argument("--vnx")
    p.add_argument("--packs")
    p.add_argument("--extra-win", help="另外再算这些整轮窗口秒数的识别（逗号分隔），对照 App 现用窗口")
    p.add_argument("--asr-only", action="store_true", help="只测识别，不翻译")
    p.add_argument("--carry-old", action="store_true", help="半句接续用 D-037L 之前的接法（对照）")
    p.add_argument("--carry-mode", default="new", choices=["new", "nochain", "clause", "nopause"], help="中文半句接续的几种对照（见 smart_steps）")
    p.add_argument("--runs", help="只跑这几种翻译做法（逗号分隔，如 VP,VH）；空为全部")
    p.add_argument("--mt-all-packs", action="store_true", help="高质量档识别结果也跑混元的 M0/M4p（默认只跑第一个识别模型）")
    p = sub.add_parser("score")
    p.add_argument("--refs")
    p.add_argument("--comet", default="Unbabel/wmt22-comet-da")
    p.add_argument("--kiwi", default="Unbabel/wmt22-cometkiwi-da", help="不需参考的 COMET（HF 门控，要 HF_TOKEN；不可用就跳过）")
    p.add_argument("--shard")
    p.add_argument("--only")
    p.add_argument("--out", required=True)
    p.add_argument("inputs", nargs="+")
    p = sub.add_parser("merge", help="把分片打分的 items.jsonl 合起来出报告")
    p.add_argument("--out", required=True)
    p.add_argument("inputs", nargs="+")
    a = ap.parse_args()
    {"run": cmd_run, "refs": cmd_refs, "score": cmd_score, "merge": cmd_merge}[a.cmd](a)


if __name__ == "__main__":
    main()
