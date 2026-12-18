#!/usr/bin/env python3
"""英语合成语音盲比（D-011，用户 12-17：“合成终究不如真人的”“用最拟人的英语语音快速读出来，然后测试”）。

几款候选合成引擎念同一批英语台词（成年人设定的亲密台词 20 句 + 长得像的普通台词 4 句），
没有人听，用客观代理指标比：
  UTMOS（SpeechMOS utmos22_strong，自然度预测）、DNSMOS（P.835 SIG/BAK/OVRL 和 P.808）、
  回听识别错误率（Whisper turbo，太高说明念错/吞字）、语速（词/秒，去掉首尾静音），
  另外把真人口语录音（real-en 里能确认成年的对话语料）用同样的尺子量一遍当参照。
再导出一个给人听的小样包：每款同 10 句，每句里各款的文件名随机打乱成 A/B/C…，对照表另存。

只在 GitHub Actions 里跑（.github/workflows/tts-blind.yml）：
  python3 tests/speech_e2e/tts_blind.py pick-real --real real                      # 挑真人口语参照（EdAcc/AMI 已解出来）
  python3 tests/speech_e2e/tts_blind.py refs --real real --out refs                # Expresso 参考片段 + 真人参照
  python3 tests/speech_e2e/tts_blind.py synth --engine chatterbox --refs refs --real real --out out
  python3 tests/speech_e2e/tts_blind.py eval --in out --asr asr-model --report report --pack pack
"""
import argparse
import collections
import json
import os
import random
import re
import shutil
import sys
import time
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import synth  # noqa: E402
import tts_engines as te  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(HERE))
SEED = 20261217
# 盲比台词：dev 组 + 老台词（不用 held/held2 封存组），按场景各取一两句；后 4 句是长得像的普通台词
BLIND_IDS = [
    "en-i01-01", "en-i02-04", "en-i05-04", "en-i06-02", "en-i07-08", "en-i08-06", "en-i09-05", "en-i10-07",
    "en-sflirt1-05", "en-smeetup1-02", "en-sforeplay1-03", "en-soral1-04", "en-sposition1-05", "en-sdirty1-04",
    "en-sroleplay1-04", "en-sdomsub1-05", "en-sclimax1-01", "en-safter1-01", "en-ssafety1-01", "en-spaid1-04",
    "en-slook1-04", "en-slook2-05", "en-slook3-03", "en-slook3-04",
]
# 给人听的小样包：其中 10 句（8 句亲密、2 句普通）
PACK_IDS = ["en-i02-04", "en-i06-02", "en-i07-08", "en-sforeplay1-03", "en-soral1-04", "en-sdirty1-04",
            "en-sdomsub1-05", "en-safter1-01", "en-slook1-04", "en-slook3-04"]
EXPRESSO_STYLES = ["default", "whisper", "laughing", "happy"]
# Expresso 四位演员的性别：Parler-TTS Expresso 版给的名字 ex01 Jerry、ex02 Elisabeth、ex03 Thomas、ex04 Talia
# （ylacombe/expresso-tagged-v2 的描述里 Talia 用 her）。用音高猜不可靠：ex01 笑着读、默认风格中位 197 Hz 会被当成女声。
EXPRESSO_GENDER = {"ex01": "male", "ex02": "female", "ex03": "male", "ex04": "female"}
CONV_CORPORA = ("edacc", "ami")   # real-en 里的自然对话来源（EdAcc 对话、AMI 会议近讲；都能确认成年）


def load_lines():
    rows = {r["id"]: r for r in synth.read_jsonl(os.path.join(ROOT, "tests/speech_e2e/scripts/en.jsonl"))}
    out = []
    pat = re.compile(synth.MINOR_RE["en"], re.I)
    for i in BLIND_IDS:
        r = rows[i]
        if pat.search(r["text"]):          # 未成年相关词：不念（这批 0 句）
            continue
        out.append(r)
    return out


# ---------------------------------------------------------------- 真人参照、参考片段
def pick_real(args):
    man = synth.read_jsonl(os.path.join(args.real, "en", "manifest.jsonl"))
    cand = [r for r in man if any(c in (r.get("corpus") or "").lower() for c in CONV_CORPORA)
            and not synth.age_unverified(r.get("corpus")) and 2.5 <= (r.get("dur") or 0) <= 9.0
            and te.words(r.get("text")) >= 6 and os.path.exists(os.path.join(args.real, "en", r["wav"]))]
    rng = random.Random(SEED)
    rng.shuffle(cand)
    by = collections.defaultdict(list)
    for r in cand:
        by[r["corpus"]].append(r)
    pick, ks = [], sorted(by)
    while len(pick) < args.n and any(by[k] for k in ks):
        for k in ks:
            if by[k] and len(pick) < args.n:
                pick.append(by[k].pop())
    synth.write_jsonl(os.path.join(args.real, "en", "realref.jsonl"), pick)
    print(f"真人口语参照 {len(pick)} 条：{dict(collections.Counter(r['corpus'] for r in pick))}")


def _f0_median(x, sr):
    import librosa
    import numpy as np
    f0, vflag, _ = librosa.pyin(x, fmin=60, fmax=400, sr=sr)
    f0 = f0[vflag] if vflag is not None else f0
    f0 = f0[~np.isnan(f0)]
    return float(np.median(f0)) if len(f0) else 0.0


def refs(args):
    """Expresso（ylacombe/expresso 的 read 子集，CC BY-NC 4.0）：每位演员每种风格拼一段 9–15 秒的参考片段。"""
    import io
    import numpy as np
    import pyarrow.parquet as pq
    import soundfile as sf
    from huggingface_hub import hf_hub_download, list_repo_files
    odir = os.path.join(args.out, "en")
    os.makedirs(os.path.join(odir, "expresso"), exist_ok=True)
    files = sorted(f for f in list_repo_files("ylacombe/expresso", repo_type="dataset")
                   if f.endswith(".parquet") and ("read" in f or "default" in f or "train" in f))
    print(f"Expresso parquet：{files}", flush=True)
    clips = collections.defaultdict(list)    # (spk, style) → [(text, audio, sr)]
    need = {(s, st) for s in ("ex01", "ex02", "ex03", "ex04") for st in EXPRESSO_STYLES}

    def full(k):
        return sum(len(a) / sr for _, a, sr in clips[k]) >= 15.0
    for f in files:
        if all(full(k) for k in need):
            break
        p = hf_hub_download("ylacombe/expresso", f, repo_type="dataset")
        t = pq.read_table(p, columns=["speaker_id", "style", "text"])
        sp, st = t.column("speaker_id").to_pylist(), t.column("style").to_pylist()
        rows = [i for i in range(len(sp)) if (sp[i], st[i]) in need and not full((sp[i], st[i]))]
        print(f"  {f}：{t.num_rows} 行，风格 {dict(collections.Counter(st))}，要用 {len(rows)} 行", flush=True)
        if rows:
            ta = pq.read_table(p, columns=["audio", "text", "speaker_id", "style", "id"])
            for i in rows:
                k = (sp[i], st[i])
                if full(k):
                    continue
                au = ta.column("audio")[i].as_py()
                txt = ta.column("text")[i].as_py()
                a, sr = sf.read(io.BytesIO(au["bytes"]), dtype="float32", always_2d=True)
                a = a.mean(axis=1)
                d = len(a) / sr
                if 1.5 <= d <= 12.0 and te.words(txt) >= 3:
                    clips[k].append((txt.strip(), a, sr))
        os.remove(p) if os.path.exists(p) and os.path.getsize(p) > 50e6 else None
    voices = []
    for spk in ("ex01", "ex02", "ex03", "ex04"):
        styles = {}
        for st in EXPRESSO_STYLES:
            lst = clips.get((spk, st)) or []
            if not lst:
                continue
            seg, txt, tot = [], [], 0.0
            for t_, a, sr in lst:
                if tot >= 9.0:
                    break
                seg.append(synth_resample(a, sr, 24000))
                seg.append(np.zeros(int(0.25 * 24000), np.float32))
                txt.append(t_)
                tot += len(a) / sr
            x = np.concatenate(seg[:-1])
            rel = f"expresso/{spk}_{st}.wav"
            sf.write(os.path.join(odir, rel), x, 24000)
            styles[st] = {"wav": rel, "text": " ".join(txt), "dur": round(len(x) / 24000, 2)}
        if "default" not in styles:
            continue
        x, _ = sf.read(os.path.join(odir, styles["default"]["wav"]), dtype="float32")
        f0 = _f0_median(x, 24000)
        g = EXPRESSO_GENDER.get(spk) or ("male" if 0 < f0 < 160 else "female")
        voices.append({"id": spk, "gender": g, "f0": round(f0, 1), "corpus": "expresso",
                       "wav": styles["default"]["wav"], "text": styles["default"]["text"], "styles": styles})
        print(f"  {spk}：{g}（F0 中位 {f0:.0f} Hz），风格 {sorted(styles)}", flush=True)
    synth.write_jsonl(os.path.join(odir, "voices.jsonl"), voices)
    # 真人口语参照：直接从 real 里拷
    rr = synth.read_jsonl(os.path.join(args.real, "en", "realref.jsonl"))
    os.makedirs(os.path.join(odir, "realref"), exist_ok=True)
    out = []
    for r in rr:
        src = os.path.join(args.real, "en", r["wav"])
        if os.path.exists(src):
            dst = f"realref/{r['id']}.wav"
            shutil.copy(src, os.path.join(odir, dst))
            out.append(dict(r, wav=dst))
    synth.write_jsonl(os.path.join(odir, "realref.jsonl"), out)
    print(f"真人参照 {len(out)} 条：{dict(collections.Counter(r['corpus'] for r in out))}", flush=True)


def synth_resample(a, sr, to):
    import numpy as np
    if sr == to:
        return a.astype(np.float32)
    import torch
    import torchaudio
    return torchaudio.functional.resample(torch.from_numpy(np.ascontiguousarray(a, dtype=np.float32)), sr, to).numpy()


# ---------------------------------------------------------------- 合成
def engine_voices(kind, args):
    if kind == "omni-real":
        vs = synth.read_jsonl(os.path.join(args.real, "en", "voices.jsonl"))
        return [v for v in vs if not synth.age_unverified(v.get("corpus"))], os.path.join(args.real, "en")
    if kind in ("omni-expresso", "chatterbox"):
        return synth.read_jsonl(os.path.join(args.refs, "en", "voices.jsonl")), os.path.join(args.refs, "en")
    return te.preset_voices(kind), ""


def pick_voice(voices, gender, i):
    pool = [v for v in voices if v.get("gender") == gender] or voices
    return pool[i % len(pool)]


def do_synth(args):
    import soundfile as sf
    kind = args.engine
    lines = load_lines()[: args.n] if args.n else load_lines()
    voices, vdir = engine_voices(kind, args)
    if not voices:
        raise RuntimeError(f"{kind}: 没有可用音色")
    print(f"== {kind}：{len(lines)} 句，音色 {[(v['id'], v.get('gender'), v.get('corpus')) for v in voices]}", flush=True)
    t0 = time.time()
    eng = te.make(kind, args.steps)
    load_sec = time.time() - t0
    target = None
    if kind.startswith("omni"):
        rs = synth.real_speed(synth.read_jsonl(os.path.join(args.real, "en", "manifest.jsonl")), "en", eng.weight)
        target = rs["target_weight_rate"]
        print(f"  目标语速 {target} 权重/秒（{rs['target_basis']}），真人口语 {rs.get('conv')} 词/秒", flush=True)
    odir = os.path.join(args.out, kind)
    os.makedirs(os.path.join(odir, "hq"), exist_ok=True)
    meta, gi = [], collections.Counter()
    for r in lines:
        g = r.get("spk_gender") or ("female" if r["spk"] == "B" else "male")
        v = pick_voice(voices, g, gi[g])
        gi[g] += 1
        style = te.line_style(r)
        txt = synth.spoken(r["text"], "en")
        wp = os.path.join(vdir, v["wav"]) if v.get("wav") else ""
        dur = synth.target_seconds(eng.weight(txt), target) if target else None
        seed = (SEED + zlib.crc32(r["id"].encode())) % (2 ** 31)
        t1 = time.time()
        try:
            kw = {"style": style} if kind != "omni-real" else {}
            audio, sr = eng.synth(txt, "en", v, wp, seed, duration=dur, **kw)
        except Exception as e:  # noqa
            print(f"  !! {r['id']}：{type(e).__name__}: {str(e)[:300]}", flush=True)
            meta.append({"id": r["id"], "error": f"{type(e).__name__}: {str(e)[:300]}"})
            continue
        sec = time.time() - t1
        d = synth.save_wav16k(audio, sr, os.path.join(odir, f"{r['id']}.wav"))
        if r["id"] in PACK_IDS:
            import numpy as np
            x = np.asarray(audio, np.float32).reshape(-1)
            pk = float(np.abs(x).max()) if len(x) else 0
            sf.write(os.path.join(odir, "hq", f"{r['id']}.wav"), x * (0.95 / pk) if pk > 0.95 else x, sr)
        m = {"id": r["id"], "text": r["text"], "spoken": txt, "style": style, "cat": r.get("cat"),
             "scene": r.get("scene"), "voice": v["id"], "voice_corpus": v.get("corpus"), "gender": v.get("gender"),
             "dur": round(d, 2), "synth_sec": round(sec, 2), "rtf": round(sec / max(d, 0.1), 2),
             "model": eng.name}
        meta.append(m)
        print(f"  {r['id']} [{style}] {v['id']} {d:.2f}s 用时 {sec:.1f}s（实时率 {sec / max(d, .1):.2f}）", flush=True)
    synth.write_jsonl(os.path.join(odir, "meta.jsonl"), meta)
    ok = [m for m in meta if "dur" in m]
    st = {"engine": kind, "model": eng.name, "lines": len(lines), "ok": len(ok), "load_sec": round(load_sec, 1),
          "rtf": round(sum(m["synth_sec"] for m in ok) / max(sum(m["dur"] for m in ok), 0.1), 2) if ok else None,
          "cpus": os.cpu_count()}
    with open(os.path.join(odir, "stats.json"), "w", encoding="utf-8") as f:
        json.dump(st, f, ensure_ascii=False, indent=1)
    print(json.dumps(st, ensure_ascii=False), flush=True)
    if hasattr(eng, "close"):
        eng.close()
    return 0 if ok else 1


# ---------------------------------------------------------------- 评测
def trimmed_dur(x, sr):
    """去掉首尾静音（比峰值低 35 dB 的 20 ms 帧）后的时长。"""
    import numpy as np
    n = int(0.02 * sr)
    if len(x) < n:
        return len(x) / sr
    fr = x[: len(x) // n * n].reshape(-1, n)
    e = 10 * np.log10((fr ** 2).mean(axis=1) + 1e-10)
    on = np.where(e > e.max() - 35)[0]
    return (on[-1] - on[0] + 1) * n / sr if len(on) else len(x) / sr


def do_eval(args):
    import numpy as np
    import soundfile as sf
    import torch
    torch.set_num_threads(os.cpu_count() or 4)
    utmos = torch.hub.load("tarepan/SpeechMOS:v1.2.0", "utmos22_strong", trust_repo=True)
    # torch.hub 的 SpeechMOS 仓库和 pip 的 speechmos（DNSMOS）同名：先加载 UTMOS，再把同名模块清掉、换回 pip 那个
    for k in [k for k in sys.modules if k == "speechmos" or k.startswith("speechmos.")]:
        del sys.modules[k]
    sys.path[:] = [p for p in sys.path if "SpeechMOS" not in p]
    from speechmos import dnsmos
    rec = synth.load_asr(args.asr, "en", os.cpu_count() or 4) if args.asr else None
    sets = {}
    for e in sorted(os.listdir(args.indir)):
        mp = os.path.join(args.indir, e, "meta.jsonl")
        if os.path.exists(mp):
            sets[e] = [dict(m, wavp=os.path.join(args.indir, e, f"{m['id']}.wav")) for m in synth.read_jsonl(mp)
                       if "dur" in m]
    rr = synth.read_jsonl(os.path.join(args.refs, "en", "realref.jsonl")) if args.refs else []
    if rr:
        sets["real-human"] = [{"id": r["id"], "text": r["text"], "cat": "real", "style": "real",
                               "wavp": os.path.join(args.refs, "en", r["wav"]), "voice": r["corpus"]} for r in rr]
    rows = []
    for e, lst in sets.items():
        for m in lst:
            x, sr = sf.read(m["wavp"], dtype="float32", always_2d=True)
            x = x.mean(axis=1)
            if sr != 16000:
                x, sr = synth_resample(x, sr, 16000), 16000
            with torch.inference_mode():
                u = float(utmos(torch.from_numpy(x).unsqueeze(0), sr)[0])
            dn = dnsmos.run(np.clip(x, -1, 1), sr=16000)
            hyp, err = "", None
            if rec:
                hyp = synth.transcribe(rec, m["wavp"]) if m["wavp"].endswith(".wav") else ""
                rt, ht = synth.score_tokens(m["text"], "en"), synth.score_tokens(hyp, "en")
                d_, i_, s_ = synth.edit_ops(rt, ht)
                err = (d_ + i_ + s_, len(rt))
            td = trimmed_dur(x, sr)
            rows.append({"engine": e, "id": m["id"], "cat": m.get("cat"), "style": m.get("style"), "voice": m.get("voice"),
                         "utmos": round(float(u), 3), "ovrl": round(float(dn["ovrl_mos"]), 3),
                         "sig": round(float(dn["sig_mos"]), 3), "bak": round(float(dn["bak_mos"]), 3),
                         "p808": round(float(dn["p808_mos"]), 3), "hyp": hyp,
                         "err_n": err[0] if err else None, "ref_n": err[1] if err else None,
                         "words": te.words(m["text"]), "tdur": round(float(td), 2), "wps": round(te.words(m["text"]) / max(float(td), .1), 2),
                         "rtf": m.get("rtf")})
        print(f"  {e}：{len(lst)} 条已评", flush=True)
    os.makedirs(args.report, exist_ok=True)
    with open(os.path.join(args.report, "rows.jsonl"), "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False, default=float) + "\n")
    stats = {}
    for e in sets:
        for sub, f in (("all", lambda r: True), ("intimate", lambda r: r["cat"] == "intimate"),
                       ("normal", lambda r: r["cat"] not in ("intimate", "real"))):
            rs = [r for r in rows if r["engine"] == e and f(r)]
            if not rs:
                continue
            en_ = sum(r["err_n"] or 0 for r in rs)
            rn = sum(r["ref_n"] or 0 for r in rs)
            stats.setdefault(e, {})[sub] = {
                "n": len(rs), "utmos": round(np.mean([r["utmos"] for r in rs]), 2),
                "ovrl": round(np.mean([r["ovrl"] for r in rs]), 2), "sig": round(np.mean([r["sig"] for r in rs]), 2),
                "p808": round(np.mean([r["p808"] for r in rs]), 2),
                "wer": round(100.0 * en_ / rn, 1) if rn else None,
                "wps": round(sum(r["words"] for r in rs) / max(sum(r["tdur"] for r in rs), .1), 2),
                "rtf": round(float(np.median([r["rtf"] for r in rs if r["rtf"] is not None])), 2)
                if any(r["rtf"] is not None for r in rs) else None}
    for e in sets:
        sp = os.path.join(args.indir, e, "stats.json")
        if os.path.exists(sp):
            with open(sp) as f:
                stats.setdefault(e, {})["synth"] = json.load(f)
    with open(os.path.join(args.report, "stats.json"), "w", encoding="utf-8") as f:
        json.dump(stats, f, ensure_ascii=False, indent=1, default=float)
    md = ["# 英语合成语音盲比（客观代理指标）", "",
          "| 引擎 | 句数 | UTMOS | DNSMOS 总分 | DNSMOS 语音 | P.808 | 回听词错误率 | 语速 词/秒 | 实时率(CPU) |",
          "| --- | --- | --- | --- | --- | --- | --- | --- | --- |"]
    for e, s in sorted(stats.items(), key=lambda kv: -(kv[1].get("all", {}).get("utmos") or 0)):
        a = s.get("all")
        if not a:
            continue
        md.append(f"| {e} | {a['n']} | {a['utmos']} | {a['ovrl']} | {a['sig']} | {a['p808']} | {a['wer']}% | {a['wps']} | {a['rtf']} |")
    md += ["", "亲密 / 普通 分开（UTMOS、回听错误率、语速）：", ""]
    for e, s in stats.items():
        i, n = s.get("intimate"), s.get("normal")
        if i:
            md.append(f"- {e}：亲密 {i['utmos']} / {i['wer']}% / {i['wps']}；普通 "
                      + (f"{n['utmos']} / {n['wer']}% / {n['wps']}" if n else "—"))
    with open(os.path.join(args.report, "report.md"), "w", encoding="utf-8") as f:
        f.write("\n".join(md) + "\n")
    print("\n".join(md), flush=True)
    if args.pack:
        make_pack(args, sets)


def do_score(args):
    """给合成流程的小样打自然度代理分（UTMOS、DNSMOS）：读 {dir}/manifest.jsonl，写 {dir}/quality.json。
    D-011 第 6 项：比较中/日/韩/印地几种“引擎 × 参考音色”组合用；回听错误率、语速、实时率在 stats.json 里已有。
    UTMOS 是拿英语/日语评分数据训的，别的语言只能横向比同一语言里的几种组合，不能跨语言比。"""
    import numpy as np
    import soundfile as sf
    import torch
    torch.set_num_threads(os.cpu_count() or 4)
    utmos = torch.hub.load("tarepan/SpeechMOS:v1.2.0", "utmos22_strong", trust_repo=True)
    for k in [k for k in sys.modules if k == "speechmos" or k.startswith("speechmos.")]:
        del sys.modules[k]
    sys.path[:] = [p for p in sys.path if "SpeechMOS" not in p]
    from speechmos import dnsmos
    man = synth.read_jsonl(os.path.join(args.dir, "manifest.jsonl"))
    listen = {r["id"]: r for r in synth.read_jsonl(os.path.join(args.dir, "listen.jsonl"))}
    rows = []
    for m in man:
        x, sr = sf.read(os.path.join(args.dir, m["wav"]), dtype="float32", always_2d=True)
        x = x.mean(axis=1)
        if sr != 16000:
            x, sr = synth_resample(x, sr, 16000), 16000
        with torch.inference_mode():
            u = float(utmos(torch.from_numpy(x).unsqueeze(0), sr)[0])
        dn = dnsmos.run(np.clip(x, -1, 1), sr=16000)
        h = listen.get(m["id"]) or {}
        rows.append({"id": m["id"], "style": m.get("style"), "say": m.get("say"), "voice": m.get("voice"),
                     "rate": m.get("rate"), "dur": m.get("dur"), "tdur": round(float(trimmed_dur(x, sr)), 2),
                     "utmos": round(u, 3), "ovrl": round(float(dn["ovrl_mos"]), 3), "sig": round(float(dn["sig_mos"]), 3),
                     "p808": round(float(dn["p808_mos"]), 3), "err": h.get("err"), "n": h.get("n"), "hyp": h.get("hyp"),
                     "text": m.get("text")})

    def agg(rs):
        if not rs:
            return None
        en_ = sum((r["err"] or 0) * (r["n"] or 0) for r in rs)
        n_ = sum(r["n"] or 0 for r in rs)
        return {"n": len(rs), "utmos": round(float(np.mean([r["utmos"] for r in rs])), 2),
                "ovrl": round(float(np.mean([r["ovrl"] for r in rs])), 2),
                "sig": round(float(np.mean([r["sig"] for r in rs])), 2),
                "p808": round(float(np.mean([r["p808"] for r in rs])), 2),
                "listen_err": round(100.0 * en_ / n_, 1) if n_ else None,
                "sec": round(sum(r["tdur"] for r in rs), 1)}

    out = {"all": agg(rows), "intimate": agg([r for r in rows if r["style"] in synth.INTIMATE_CATS]),
           "other": agg([r for r in rows if r["style"] not in synth.INTIMATE_CATS]), "rows": rows}
    sp = os.path.join(args.dir, "stats.json")
    if os.path.exists(sp):
        with open(sp, encoding="utf-8") as f:
            st = json.load(f)
        out["model"], out["rtf"] = st.get("model"), st.get("rtf")
    with open(os.path.join(args.dir, "quality.json"), "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1, default=float)
    print("小样自然度代理分：" + json.dumps({k: v for k, v in out.items() if k != "rows"}, ensure_ascii=False), flush=True)


def make_pack(args, sets):
    """小样包：pack/句子NN/{A,B,…}.wav，每句各款顺序独立打乱；对照表放 pack-key/（另存，别先看）。"""
    rng = random.Random(SEED)
    engines = [e for e in sets if e != "real-human"]
    lines = {r["id"]: r for r in load_lines()}
    os.makedirs(args.pack, exist_ok=True)
    kdir = args.pack.rstrip("/") + "-key"
    os.makedirs(kdir, exist_ok=True)
    key, texts = ["句子,文件,引擎"], []
    for k, lid in enumerate(PACK_IDS, 1):
        es = [e for e in engines if os.path.exists(os.path.join(args.indir, e, "hq", f"{lid}.wav"))]
        rng.shuffle(es)
        d = os.path.join(args.pack, f"句子{k:02d}")
        os.makedirs(d, exist_ok=True)
        for j, e in enumerate(es):
            letter = chr(ord("A") + j)
            shutil.copy(os.path.join(args.indir, e, "hq", f"{lid}.wav"), os.path.join(d, f"{letter}.wav"))
            key.append(f"句子{k:02d},{letter}.wav,{e}")
        texts.append(f"句子{k:02d}（{lid}）：{lines[lid]['text']}\n    中文：{lines[lid].get('zh', '')}")
    with open(os.path.join(args.pack, "台词.txt"), "w", encoding="utf-8") as f:
        f.write("每个文件夹是同一句台词，A/B/C… 是不同合成引擎念的（每句顺序都重新打乱）。听完再看 ../tts-blind-key/对照表.csv。\n\n"
                + "\n".join(texts) + "\n")
    with open(os.path.join(kdir, "对照表.csv"), "w", encoding="utf-8") as f:
        f.write("\n".join(key) + "\n")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("pick-real")
    p.add_argument("--real", default="real")
    p.add_argument("--n", type=int, default=24)
    p = sub.add_parser("refs")
    p.add_argument("--real", default="real")
    p.add_argument("--out", default="refs")
    p = sub.add_parser("synth")
    p.add_argument("--engine", choices=te.ENGINES, required=True)
    p.add_argument("--refs", default="refs")
    p.add_argument("--real", default="real")
    p.add_argument("--out", default="out")
    p.add_argument("--n", type=int, default=0)
    p.add_argument("--steps", type=int, default=16)
    p = sub.add_parser("score")
    p.add_argument("--dir", required=True)
    p = sub.add_parser("eval")
    p.add_argument("--in", dest="indir", default="out")
    p.add_argument("--refs", default="refs")
    p.add_argument("--asr", default="")
    p.add_argument("--report", default="report")
    p.add_argument("--pack", default="")
    a = ap.parse_args()
    if a.cmd == "pick-real":
        return pick_real(a)
    if a.cmd == "refs":
        return refs(a)
    if a.cmd == "synth":
        return do_synth(a)
    if a.cmd == "score":
        return do_score(a)
    return do_eval(a)


if __name__ == "__main__":
    sys.exit(main() or 0)
