"""整链路测试：真人录音 + 合成补缺 → 声学条件模拟 → App 方式切段 → App 识别模型 + 后处理 → App 翻译（mt_cli，同提示词/上文/成人语境规则）→ 打分。

三步（CI 里分开跑，可分片并行）：
  asr  ：python3 e2e_bench.py asr --lang en --data data --models models --out asr-en-1.jsonl [--shard 1/4]
         data/real/{lang}/manifest.jsonl（真人，fetch_real.py 产出）、data/synth/{lang}/manifest.jsonl（合成，synth.py 产出）
  mt   ：python3 e2e_bench.py mt --lang en --mt-cli build-host/mt_cli --model hy-mt3-1.8b.gguf --out mt-en.jsonl asr-en-*.jsonl
  score：python3 e2e_bench.py score --out-dir report [--comet] asr-*.jsonl mt-*.jsonl
指标：
  识别：字错误率（中日韩泰）/ 词错误率（英越印地马来），整句漏掉的比例，自动模式判断语种的正确率，关键信息词识别出来的比例，实时率；
  整链路：从录音翻出来的译文 vs 从正确原文翻出来的译文，各自与参考译文的 COMET/chrF（没有参考译文的真人语料用“正确原文的译文”当参考），
         差值 = 识别造成的损失；关键信息词在译文里的命中率。
"""
import argparse
import collections
import json
import os
import random
import re
import subprocess
import sys
import time
import unicodedata
import zlib
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))
import app_chain as ac  # noqa: E402
import fair_norm  # noqa: E402
import refgrade  # noqa: E402
import denoise_front  # noqa: E402

DNV = denoise_front.variants()   # D-001DN：识别前降噪的接法（E2E_DN），默认 ["base"]


def tn(t, v):
    """结果里的档位名：base 照旧；降噪变体写成 standard~gtcrn.ndag 这样"""
    return t if v == "base" else f"{t}~{v}"

SR = 16000
WORD_LANGS = {"en", "vi", "hi", "ms", "ar", "ru"}  # 按空格分词算错误率的语言（阿拉伯语、俄语按词算 WER）
LANG_ZH = {"zh": "中文", "en": "英语", "ja": "日语", "ko": "韩语", "vi": "越南语", "th": "泰语", "hi": "印地语", "ms": "马来语", "lo": "老挝语", "ar": "阿拉伯语", "ru": "俄语"}
SYNTH_MAX_CHECK_ERR = 0.5   # 合成回听整句没对上的（多半是合成念错了）不算


def read_jsonl(p):
    p = Path(p)
    if not p.exists():
        return []
    return [json.loads(l) for l in p.read_text("utf-8").splitlines() if l.strip()]


def target_of(lang, r=None):
    """翻译方向：外语 → 中文；中文 → 这句指定的外语（refgrade.target_and_ref 按人工参考选），默认英语"""
    if r is not None and r.get("tgt"):
        return r["tgt"]
    return "en" if lang == "zh" else "zh"


def ref_of(r, lang):
    """人工参考译文（没有就是空）"""
    if "ref_tgt" in r:
        return r.get("ref_tgt") or ""
    return refgrade.target_and_ref(r)[1]


def annotate(it):
    """给语料标参考来源/等级和翻译方向（12-14：每条标参考答案来源和质量等级）"""
    g, src = refgrade.grade(it)
    tgt, ref = refgrade.target_and_ref(it)
    it.update(ref_grade=g, ref_src=src, tgt=tgt, ref_tgt=ref)
    return it


# ---------------------------------------------------------------- 文本规范化 / 错误率
_TH2LO = None


def norm_tokens(s, lang):
    if lang == "lo" and s and re.search(r"[\u0e00-\u0e7f]", s):
        # App 用泰语模型识别老挝语、输出泰文（见 newlang 选型）：打分前按字母对应换写成老挝文，否则错误率全是 100%
        global _TH2LO
        if _TH2LO is None:
            sys.path.insert(0, str(ROOT / "tests/bench"))
            from th2lo import th2lo as _f  # noqa
            _TH2LO = _f
        s = _TH2LO(s)
    if lang == "lo" and s:
        # D-001LO：ນ້ໍາ / ນໍ້າ / ນ້ຳ 是同一个字的三种打法，声调符号前后顺序不同会被算成错字，先统一
        s = ac.lo_norm(s)
    s = unicodedata.normalize("NFKC", s or "").lower()
    if lang == "ru":
        # 俄语（D-004R，口径同选型时的 hims_asr.norm_text）：ё 当 е；数字写成俄语词再比——
        # 快速档 GigaAM v4 直接出阿拉伯数字，参考多数写词，不换会把听对的数字算成错
        s = s.replace("ё", "е")
        s = re.sub(r"(\d+)[.,](\d+)", r"\1 \2", s)
        try:
            from num2words import num2words
            s = re.sub(r"\d+", lambda m: " " + num2words(int(m.group()), lang="ru") + " ", s)
        except ImportError:
            pass
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    s = re.sub(r"\s+", " ", s).strip()
    if lang in WORD_LANGS:
        return s.split()
    return list(s.replace(" ", ""))


def edit_ops(r, h):
    n, m = len(r), len(h)
    D = np.zeros((n + 1, m + 1), dtype=np.int32)
    D[:, 0] = np.arange(n + 1)
    D[0, :] = np.arange(m + 1)
    for i in range(1, n + 1):
        ri = r[i - 1]
        row, prev = D[i], D[i - 1]
        for j in range(1, m + 1):
            row[j] = min(prev[j] + 1, row[j - 1] + 1, prev[j - 1] + (ri != h[j - 1]))
    i, j, de, ins, sub = n, m, 0, 0, 0
    while i > 0 or j > 0:
        if i > 0 and j > 0 and D[i, j] == D[i - 1, j - 1] + (r[i - 1] != h[j - 1]):
            sub += r[i - 1] != h[j - 1]
            i, j = i - 1, j - 1
        elif i > 0 and D[i, j] == D[i - 1, j] + 1:
            de += 1
            i -= 1
        else:
            ins += 1
            j -= 1
    return de, ins, sub


def key_in(fragment, text, lang):
    """关键信息词是否出现在文本里（规范化后子串；按词的语言两边加空格）"""
    a, b = norm_tokens(fragment, lang), norm_tokens(text, lang)
    if not a:
        return True
    if lang in WORD_LANGS:
        return f" {' '.join(a)} " in f" {' '.join(b)} "
    return "".join(a) in "".join(b)


def alt_in(alts, text, lang):
    t = unicodedata.normalize("NFKC", text or "").lower().replace(" ", "")
    return any(unicodedata.normalize("NFKC", a).lower().replace(" ", "") in t for a in alts)


# 报告里各条件的先后；后三种是 D-011 第 6 项加的“卧室里”的条件（acoustics.EXTRA_CONDITIONS），asr --conds 点名才跑
ALL_CONDS = ("clean", "phone", "noisy", "close", "muffled", "room", "whisper", "near", "far", "phone_noecho", "scene_near", "scene_far", "quiet6", "quiet12", "quiet24", "quiet32", "quiet40")   # G7：小声两栏；12-29 加真机那种极小声两栏（点名才跑）


# ---------------------------------------------------------------- asr
def load_items(data: Path, lang, limit_real=0, seed=20261214):
    items = []
    rdir = data / "real" / lang
    import text_fix   # E5：文字和录音配错的句子按修正表改，修不了的先不打分
    real = text_fix.apply(read_jsonl(rdir / "manifest.jsonl"))
    if limit_real < 0:   # 只测合成台词（真人录音照样要在 data 里：人声嘈杂、room 条件拿它当素材）
        real = []
    if limit_real > 0:
        by = collections.defaultdict(list)
        for r in real:
            by[r["corpus"]].append(r)
        rng = random.Random(seed)
        real = [x for v in by.values() for x in (rng.sample(v, limit_real) if len(v) > limit_real else v)]
    for r in real:
        items.append(annotate(dict(r, source="real", group=f"real:{r['corpus']}", wav_path=str(rdir / r["wav"]))))
    sdir = data / "synth" / lang
    for r in read_jsonl(sdir / "manifest.jsonl"):
        if (r.get("check_err") or 0) > SYNTH_MAX_CHECK_ERR:
            continue
        items.append(annotate(dict(r, source="synth", group=f"synth:{r.get('style') or r.get('cat')}", wav_path=str(sdir / r["wav"]))))
    return items


def smoke_pick(items, n):
    """快测用：有人工参考译文的真人、其余真人、合成 各取前 n 条（按编号，每次一样），让识别→翻译→打分每一步都有东西可跑"""
    by = collections.defaultdict(list)
    for x in sorted(items, key=lambda x: x["id"]):
        by[(x["source"], x["source"] == "real" and x.get("ref_grade") == "A")].append(x)
    return [x for v in by.values() for x in v[:n]]


def in_shard(key, shard):
    if not shard:
        return True
    k, n = (int(x) for x in shard.split("/"))
    return zlib.crc32(key.encode()) % n == k - 1


def read_wav(p):
    import soundfile as sf
    w, sr = sf.read(p, dtype="float32")
    w = w.mean(axis=1) if w.ndim > 1 else w
    if sr != SR:
        w = np.interp(np.linspace(0, len(w) - 1, int(len(w) * SR / sr)), np.arange(len(w)), w).astype(np.float32)
    return w


def noise_only_items(lang, per_cat, shard=""):
    """M4（12-27）：只有噪声、没人说话的录音（噪声库每类固定挑 per_cat 段、每段 8 秒，各语言、各轮都是同一批），
    按 App 同样的切段和识别跑一遍，量“只有噪声时乱出字”。以前只给俄语、韩语、老挝语单独量过，现在每轮整链路都带。"""
    import acoustics
    nb = acoustics.bank()
    out = []
    for cat in acoustics.NOISE_CATS + ("talker",):
        rows = sorted(nb.by.get(cat, []), key=lambda r: r["file"])
        rng = random.Random(f"noise-only|{cat}")
        for k, r in enumerate(rng.sample(rows, min(per_cat, len(rows)))):
            key = f"noise-{cat}-{k:02d}"
            if in_shard(key, shard):
                out.append({"id": key, "lang": lang, "source": "noise", "group": "noise", "cat": cat, "text": "",
                            "noise_row": r})
    return out


def noise_only_wav(it):
    import acoustics
    r = it["noise_row"]
    return acoustics.bank().clip_row(r, SR * 8, np.random.default_rng(zlib.crc32(it["id"].encode())))


def cmd_asr(a):
    import acoustics
    lang = a.lang
    items = [x for x in load_items(Path(a.data), lang, a.limit_real) if in_shard(x["id"], a.shard)]
    if a.smoke:
        items = smoke_pick(items, a.smoke)
    if a.noise_only > 0:   # M4：只有噪声时乱出字（只跑原样一个条件）
        items += noise_only_items(lang, max(1, a.noise_only // 4) if a.smoke else a.noise_only, a.shard)
    # 成人语境窗口（App：AdultContext.windowActive，最近 6 句里有明确成人话）：用同一段对话前面各句的台词原文判断
    ctx_hot = {}
    if lang == "zh":
        sys.path.insert(0, str(ROOT / "tests/bench"))
        import adult_lexicon
        dlgs = collections.defaultdict(list)
        for x in load_items(Path(a.data), lang, a.limit_real):
            if x.get("dlg"):
                dlgs[(x["dlg"], x.get("rate"))].append(x)
        for lst in dlgs.values():
            lst.sort(key=lambda x: x["id"])
            flags = [adult_lexicon.is_adult(x["text"], lang) for x in lst]
            for i, x in enumerate(lst):
                ctx_hot[x["id"]] = any(flags[max(0, i - 6):i])
    conds = a.conds.split(",")
    tiers = [t for t in a.tiers.split(",") if t == "standard" or ac.pack_for(lang, t) != ac.pack_for(lang, "standard")]
    models = Path(a.models)
    vad = str(next(models.rglob("silero_vad.onnx")))
    dn_models = sorted({denoise_front.parse(v)["model"] for v in DNV if v != "base"})
    if dn_models:
        denoise_front.fetch(models, dn_models)
        print(f"  降噪变体 {DNV}", flush=True)
    assets = ROOT / "app/src/main/assets"
    recs = {}
    for t in tiers:
        p = ac.pack_for(lang, t)
        if p not in recs:
            t0 = time.time()
            recs[p] = ac.build_recognizer(models / p, lang, a.threads, assets)
            print(f"  加载 {p} {time.time() - t0:.0f}s", flush=True)
    for (ql, qt), (qp, qdb) in ac.QUIET_TIER.items():   # D-007L 老挝语 / D-010L 按档位：安静时换模型（同 App）
        if ql == lang and qt in tiers and qp not in recs and (models / qp).exists():
            recs[qp] = ac.build_recognizer(models / qp, lang, a.threads, assets)
            print(f"  加载 {qp}（{qt} 档安静时用，≥{qdb} dB）", flush=True)
    for (el, et), (ealt, ejudge, edb) in ac.ENSEMBLE.items():   # D-016L：很吵时几个快模型互相裁判
        if el == lang and et in tiers:
            for ep in (ealt, ejudge):
                if ep not in recs:
                    recs[ep] = ac.build_recognizer(models / ep, lang, a.threads, assets)
            print(f"  加载 {ealt} + 裁判 {ejudge}（{et} 档低于 {edb} dB 时互相裁判）", flush=True)
    smart_rec = None
    if ac.SMART_CUT and lang in ac.SMART_LANGS:   # 切段用的快识别（草稿那份）
        dp = ac.draft_pack(lang)
        smart_rec = recs.get(dp) or (ac.build_recognizer(models / dp, lang, a.threads, assets) if (models / dp).exists() else None)
        print(f"  切段：{'按意思切（' + dp + '）' if smart_rec else '缺 ' + dp + '，照旧按停顿切'}", flush=True)
    partner = "en" if lang == "zh" else "zh"
    lid = sv = sv_check = None
    if a.auto:
        if lang in ac.WHISPER_LID_LANGS:
            lid = ac.build_lid(models / ac.M_WHISPER_LID, a.threads)
            # D-006L：Whisper 说的不是中文也不是对方那一族时，App 再问 SenseVoice（pick_lang_whisper_checked）
            sv_check = (ac.build_recognizer(models / ac.M_SENSEVOICE, "zh", a.threads, lid=True)   # 判断语种要另建一份不固定语种的
                        if (models / ac.M_SENSEVOICE).exists() else None)
        else:
            sv = ac.build_recognizer(models / ac.M_SENSEVOICE, lang, a.threads, lid=True)
            if ac.needs_whisper_assist(lang, partner):   # 越南语/泰语：SenseVoice 说是中文时用 Whisper 复核
                lid = ac.build_lid(models / ac.M_WHISPER_LID, a.threads)
    ko_sv = None   # D-001Y 韩语补听用的 SenseVoice（固定听韩语，和自动判断语种的那份分开，同 App recognizerKey）
    if ac.M_TINY_KO in recs and (models / ac.M_SENSEVOICE).exists():
        ko_sv = recs.get(ac.M_SENSEVOICE) or ac.build_recognizer(models / ac.M_SENSEVOICE, "ko", a.threads)
    lo_fc = None   # D-001T 老挝语没出字时再听用的 FastConformer（没有这个模型包就不再听，同 App）
    if lang == "lo" and ac.M_TINY_LO in recs and (models / ac.M_LO_RESCUE).exists():
        lo_fc = recs.get(ac.M_LO_RESCUE) or ac.build_recognizer(models / ac.M_LO_RESCUE, "lo", a.threads)
    # 人声嘈杂用的真人录音（固定挑 40 条）
    real_paths = [x["wav_path"] for x in load_items(Path(a.data), lang) if x["source"] == "real"]
    rng = random.Random(7)
    pool = [read_wav(p) for p in rng.sample(real_paths, min(40, len(real_paths)))]
    print(f"== {lang} 分片 {a.shard or '全部'}：{len(items)} 条 × 条件 {conds} × 档位 {tiers}；人声嘈杂素材 {len(pool)} 条；"
          f"噪声库 {sum(len(v) for v in acoustics.bank().by.values())} 段 {sorted(acoustics.bank().by)}", flush=True)
    done = set()
    if os.path.exists(a.out):
        done = {(r["id"], r["cond"], r["tier"]) for r in read_jsonl(a.out)}
    fo = open(a.out, "a", encoding="utf-8")
    t_start, audio_s, asr_s, n = time.time(), 0.0, 0.0, 0
    for i, it in enumerate(items):
        try:
            wav = noise_only_wav(it) if it["source"] == "noise" else read_wav(it["wav_path"])
        except Exception as e:  # noqa
            print(f"  读不了 {it.get('wav_path') or it['id']}：{e}", flush=True)
            continue
        for cond in conds:
            if cond != "clean" and it["source"] == "real" and cond not in a.real_conds.split(","):
                continue
            if cond != "clean" and it["source"] == "noise":
                continue
            if all((it["id"], cond, tn(t, v)) in done for t in tiers for v in DNV):
                continue
            x0, nmeta0 = acoustics.apply_meta(wav, cond, it["id"], pool)
            for dnv in DNV:   # D-001DN：识别前降噪的各种接法（E2E_DN，默认只有 base = App 现在的样子）
                x, dninfo = denoise_front.apply(x0, dnv, models, ac, 2)
                nmeta = dict(nmeta0, **({"dn": dnv, **{k: w for k, w in dninfo.items() if k not in ("vad_y", "vad_union", "vad_xn", "vad_keep_db", "asr_y")}} if dnv != "base" else {}))
                seg_ends = []
                smart = None
                if smart_rec is not None:   # D-001D：中文、英语按意思切段（同 App 按钮方式）
                    smart = ac.smart_segments(x, lang, smart_rec, ends=seg_ends)
                    segs_raw = [p["core"] for p in smart]
                elif "vad_y" in dninfo:   # D-001DN vadn：切段看降噪声，识别从原声（同样的放大）里按同一起止取
                    sp = []
                    vy, vxn, keep_db = dninfo.pop("vad_y"), dninfo.pop("vad_xn", None), dninfo.pop("vad_keep_db", None)
                    segs_y = ac.vad_segments(vy, vad, lang=lang, ends=seg_ends, spans=sp)
                    sp = sp[-len(segs_y):] if segs_y else []
                    if dninfo.pop("vad_union", False):   # vadu：原声自己的切段也算上，取并集
                        sp0, ends0 = [], []
                        segs0 = ac.vad_segments(x, vad, lang=lang, ends=ends0, spans=sp0)
                        sp0 = sp0[-len(segs0):] if segs0 else []
                        sp, ndrop = denoise_front.extra_spans(sp0, sp, vxn, vy, keep_db)
                        nmeta["dn_drop"] = ndrop
                        sp = denoise_front.union_spans(sp0, sp)
                        seg_ends = [b for _, b in sp]
                    else:
                        sp = [(a, b) for a, b in sp if b - a >= denoise_front.EXTRA_MIN]
                    xg = np.asarray(ac.auto_gain(ac.low_cut(x) if ac.LOW_CUT else x), dtype=np.float32)
                    segs_raw = [xg[a:b] for a, b in sp]
                elif "asr_y" in dninfo:   # vado：切段看原声，识别从降噪声（同样的放大）里按同一起止取
                    sp = []
                    segs0 = ac.vad_segments(x, vad, lang=lang, ends=seg_ends, spans=sp)
                    sp = sp[-len(segs0):] if segs0 else []
                    ay = dninfo.pop("asr_y")
                    yg = np.asarray(ac.auto_gain(ac.low_cut(ay) if ac.LOW_CUT else ay), dtype=np.float32)
                    segs_raw = [yg[a:b] for a, b in sp]
                else:
                    segs_raw = ac.vad_segments(x, vad, lang=lang, ends=seg_ends)
                # App 同款：识别前切段首段尾旁人说话（AudioGate.trim），老挝安静判断仍按原段（SpeechRecognizer.quietPackFor）
                segs = ac.loudness_gate(segs_raw, lang=lang) if ac.GATE_ON else segs_raw
                lid_lang, lid_code = None, ""
                if segs and (lid or sv):
                    longest = max(segs, key=len)
                    if lid and not sv:
                        a_, b_ = ("zh", lang) if lang != "zh" else ("en", "zh")
                        lid_code = ac.whisper_lang(lid, longest, ac.lid_head(a_, b_))
                        lid_lang = ac.pick_lang_whisper(lid_code, a_, b_)
                        if sv_check is not None and ac.needs_sv_check(lid_code, a_, b_):
                            _, svc = ac.decode(sv_check, longest)
                            lid_lang = ac.pick_lang_whisper_checked(lid_code, svc, a_, b_)
                            lid_code = f"{lid_code}+sv{svc}"
                    else:
                        txt, lid_code = ac.decode(sv, longest)
                        a_, b_ = ("zh", lang) if lang != "zh" else ("zh", "en")
                        lid_lang = ac.pick_lang(lid_code, txt, a_, b_)
                        if lid and (lid_lang in ac.SENSEVOICE_LANGS or ac.tagged_third_lang(lid_code, a_, b_)):
                            wcode = ac.whisper_lang(lid, longest)
                            lid_lang = ac.pick_lang_assisted(lid_code, txt, wcode, a_, b_)
                            lid_code = f"{lid_code}+{wcode}"
                for t in tiers:
                    if (it["id"], cond, tn(t, dnv)) in done:
                        continue
                    pack = ac.pack_for(lang, t)
                    ac.DROPS.clear()
                    # D-017L：韩/越/老挝选模型还要看放大前的信噪比和放大倍数（App 里收音时就有，不计入识别耗时）
                    rg = ac.gain_at(x, seg_ends) if lang in ("ko", "vi", "lo") and (lang, t) in ac.QUIET_TIER \
                        and len(seg_ends) == len(segs_raw) else [(None, 1.0)] * len(segs_raw)
                    t0 = time.time()
                    used = []
                    for s, (rs, gn) in zip(segs_raw, rg):
                        q = ac.quiet_pack(lang, s, t, rs, gn)
                        used.append(q if q in recs else pack)
                    if smart is not None:
                        raws = []
                        for u, p in zip(used, smart):
                            raws.append(ac.decode_piece(recs[u], u, lang, p, " ".join(raws)))
                    else:
                        raws = [ac.decode(recs[u], s)[0] for u, s in zip(used, segs)]
                    if lang == "ko":   # D-001Y：耳语时 TinyASR 常不出字，换 SenseVoice 补听（App: SpeechRecognizer.decode）
                        raws = [ac.ko_rescue(r, s, ko_sv) if u == ac.M_TINY_KO else r for r, u, s in zip(raws, used, segs)]
                    if lang == "lo":   # D-001T：TinyASR 整段没出字时换老挝语 FastConformer 再听（App: SpeechRecognizer.decode）
                        raws = [ac.lo_rescue(r, s, lo_fc) if u == ac.M_TINY_LO else r for r, u, s in zip(raws, used, segs)]
                    ens = None
                    if (lang, t) in ac.ENSEMBLE:
                        ens = {"snr": [], "main": [], "alt": [], "judge": [], "pick": []}
                        for k, (u, s_raw, s) in enumerate(zip(used, segs_raw, segs)):
                            cfg = ac.ensemble_for(lang, s_raw, t) if u == pack else None
                            ens["snr"].append(ac.estimate_snr(s_raw))
                            if cfg is None:
                                for f in ("main", "alt", "judge", "pick"):
                                    ens[f].append(None)
                                continue
                            alt_raw, judge_raw = ac.decode(recs[cfg[0]], s)[0], ac.decode(recs[cfg[1]], s)[0]
                            pk = ac.ensemble_pick(raws[k], alt_raw, judge_raw)
                            ens["main"].append(raws[k]); ens["alt"].append(alt_raw); ens["judge"].append(judge_raw); ens["pick"].append(pk)
                            if pk:
                                raws[k] = alt_raw   # 后处理仍按主模型的规则走（同音纠错等）
                    drops = list(ac.DROPS)   # 12-29：这句里被“当没听清/当噪声”丢掉的字（后面多认一遍的 quiet_sweep 不算）
                    qcfg = ac.QUIET_TIER.get((lang, t))
                    sweep, ts = None, time.time()
                    if qcfg and qcfg[0] in recs and os.environ.get("E2E_QUIET_SWEEP") == "1":
                        gat = ac.gain_at(x, seg_ends) if len(seg_ends) == len(segs_raw) else None
                        # 找门槛用：每段两个模型都识别一遍，记下信噪比，事后离线扫门槛（不计入识别耗时）
                        sweep = {"snr": [ac.estimate_snr(s) for s in segs_raw],
                                 "lv": [ac.estimate_levels(s) for s in segs_raw],   # D-012L：（说话电平, 底噪）dBFS
                                 # D-009E：每段交出时 AudioCapture.segmentSnrRaw（放大前人声频段）和 inputBoost（记着的倍数）
                                 "raw": [g[0] for g in gat] if gat else None,
                                 "boost": [g[1] for g in gat] if gat else None,
                                 "base": [ac.post(ac.decode(recs[pack], s)[0], lang, pack, ctx_hot.get(it["id"], False)) for s in segs],
                                 "quiet": [ac.post(ac.decode(recs[qcfg[0]], s)[0], lang, qcfg[0], ctx_hot.get(it["id"], False)) for s in segs]}
                    ac.DROPS[:] = drops   # quiet_sweep 多认的那遍不算
                    texts = [ac.post(x_, lang, u, ctx_hot.get(it["id"], False)) for x_, u in zip(raws, used)]
                    dt = time.time() - t0 - (time.time() - ts if sweep else 0)
                    hyp = ac.join_recognized(texts, lang) if texts else ""
                    drops = list(ac.DROPS)
                    asr_s += dt
                    audio_s += sum(len(s) for s in segs) / SR
                    row = {k: it.get(k) for k in ("id", "lang", "source", "group", "corpus", "style", "cat", "topic", "rate", "dlg",
                                                  "spk", "voice", "text", "zh", "en", "refs", "keys", "dur", "check_err",
                                                  "ref_grade", "ref_src", "tgt", "ref_tgt", "speaker", "accent", "gender")}
                    row.update(nmeta)
                    if lang == "zh":   # 同音纠错前的原始识别结果（分析纠错得失用）
                        row["hyp_raw"] = ac.join_recognized([ac.cleanup(x_, lang) for x_ in raws], lang) if raws else ""
                    if smart is not None:
                        row["cut"] = [p["why"] for p in smart]
                    if any(u != pack for u in used):
                        row["quiet_segs"] = sum(u != pack for u in used)
                    if drops:
                        row["drops"] = drops
                    if sweep:
                        row["quiet_sweep"] = sweep
                    if ens:
                        row["ens"] = ens
                    row.update(cond=cond, tier=tn(t, dnv), pack=pack, hyp=hyp, nseg=len(segs), seg_s=[round(len(s) / SR, 2) for s in segs],
                               asr_ms=round(dt * 1000), lid=lid_lang, lid_code=lid_code, partner=partner,
                               urdu=lang == "hi" and ac.has_arabic_script(hyp))
                    fo.write(json.dumps(row, ensure_ascii=False) + "\n")
                    n += 1
        if (i + 1) % 50 == 0:
            fo.flush()
            print(f"  [{i + 1}/{len(items)}] {n} 条结果，用时 {time.time() - t_start:.0f}s，识别实时率 {asr_s / max(audio_s, 1e-9):.3f}", flush=True)
    fo.close()
    print(f"== 完成 {n} 条，用时 {time.time() - t_start:.0f}s，识别实时率 {asr_s / max(audio_s, 1e-9):.3f}", flush=True)


# ---------------------------------------------------------------- mt
def cmd_mt(a):
    sys.path.insert(0, str(ROOT / "tests/adult_dialogue"))
    sys.path.insert(0, str(ROOT / "tests/asian4"))
    import prompts  # noqa
    import segment  # noqa
    import adult_lexicon  # noqa
    from eval import app_plan_after, clean  # noqa
    from mt_eval import ctx_prompt  # noqa
    lang = a.lang
    rows = [r for f in a.inputs for r in read_jsonl(f) if r["lang"] == lang]
    for r in rows:
        if "ref_grade" not in r:
            annotate(r)
    tiers, conds = set(a.mt_tiers.split(",")), set(a.mt_conds.split(","))
    if a.mt_rates:   # 只翻合成台词的这几档语速（台词多、条件多时省时间；真人录音没有语速档，不受影响）
        rates = set(a.mt_rates.split(","))
        rows = [r for r in rows if r["source"] != "synth" or r.get("rate") in rates]
    # 真人语料：只翻有人工参考译文的（A 档，12-14 用户要求翻译打分只用人工参考），最多 mt_ref 句；
    # 没有人工参考的（B/C 档）只算识别分，除非 --mt-noref > 0（每个语料翻多少句，以正确原文的译文当参考，只看识别带来的偏差）
    rng = random.Random(11)
    real_ids = collections.defaultdict(list)
    for r in rows:
        if r["source"] == "real" and r["cond"] == "clean" and r["tier"] == "standard":
            real_ids[(r["corpus"], bool(ref_of(r, lang)) and r.get("ref_grade") == "A")].append(r)
    keep = set()
    for (corpus, has_ref), rs in real_ids.items():
        seen, uniq = set(), []
        for r in rs:
            if r["text"] not in seen:
                seen.add(r["text"])
                uniq.append(r)
        cap = a.mt_ref if has_ref else a.mt_noref
        if not cap:
            continue
        keep |= {r["id"] for r in (rng.sample(uniq, cap) if len(uniq) > cap else uniq)}
    rows = [r for r in rows if r["source"] == "synth" or r["id"] in keep]
    # 按条件/档位筛放在挑真人句之后：真人句按 干净+标准档 挑，按条件或档位拆成几个作业并行时每个作业挑到的才一样
    rows = [r for r in rows if r["tier"] in tiers and r["cond"] in conds]
    rows.sort(key=lambda r: (r.get("dlg") or "", r["id"]))

    def tail(s):
        if segment._len(s, lang) <= 40:
            return s
        return s[-40:] if lang in ("zh", "ja", "th") else " ".join(s.split()[-40:])

    def build(text, prev, tgt):
        """与 App 一致：成人语境判断（把同一段对话前面各句照 App 的规则逐句过一遍：词表规则 + 打分模型的热度）、
        分句、术语表、带前 2 句上文（非成人句去掉带成人说法的上文）"""
        adult, segs = app_plan_after(text, lang, prev)
        ctx = prev if adult else [p for p in prev if not adult_lexicon.is_adult(p, lang)]
        ctx = [tail(p) for p in ctx[-2:]] if a.context else []
        out = []
        # App 同款（OfflineTranslator.pick）：老挝语专用模型（--model-lo，没给就不分）——老挝→中一律用它，
        # 中→老挝在主模型是 1.8B（不大于 3GB）时用它；用它时按 MiLMMT 模型卡格式、不带术语表和上文
        small = os.path.getsize(a.model) <= 3 * 1024 ** 3
        # D-011L：中→印地同样（App ModelCatalog.MILMMT_ZH_TARGETS）
        # 12-30：波斯、乌尔都和中文互译同样（App LangModule.milmmtWithZh / prompts.MILMMT_WITH_ZH）
        lo = bool(a.model_lo) and ((tgt == "zh" and (lang == "lo" or lang in prompts.MILMMT_WITH_ZH))
                                   or (lang == "zh" and (tgt in ("lo", "hi") or tgt in prompts.MILMMT_WITH_ZH) and small))
        for x in segs:
            pre = (prompts.style_prefix(lang, tgt) if adult else "") + prompts.terms_prefix(
                adult_lexicon.glossary(x, lang, tgt, adult=adult))
            # App 同款（buildPrompt / milmmtPrompt）：泰语民间计时、越南语数字词先改成阿拉伯数字；术语表按原文查
            out.append((ctx_prompt(pre, prompts.spoken_numbers.normalize(x, lang), lang, tgt, ctx), lo,
                        prompts.milmmt_prompt(x, lang, tgt, adult=adult) if lo else None, x, tgt, adult))
        return adult, segs, out

    # 印地语被写成乌尔都文：先让翻译模型改写成天城文（App: OfflineTranslator.urduToHindi）
    urdu = [r for r in rows if r.get("urdu") and r["hyp"]]
    if urdu:
        lines = [f"Translate the following segment into Hindi, without additional explanation.\n\n{r['hyp']}".replace("\n", "\\n") for r in urdu]
        outs = run_cli(a, lines)
        for r, o in zip(urdu, outs):
            r["hyp_raw"], r["hyp"] = r["hyp"], (clean(o["out"]) or r["hyp"])
    jobs, meta = [], []
    hist = collections.defaultdict(list)
    gold_cache = {}
    gold_seen = {}
    for r in rows:
        key = (r.get("dlg") or r["id"], r.get("rate"), r["tier"], r["cond"])
        gkey = (r.get("dlg") or r["id"], r.get("rate"))
        if r["id"] not in gold_seen:   # 正确原文的上文：同一段对话里前面各句的原文（每句只记一次）
            gold_seen[r["id"]] = list(hist[("gold",) + gkey])
            hist[("gold",) + gkey].append(r["text"])
        prev_g = gold_seen[r["id"]]
        prev_h = hist[key]
        gk = (r["text"], tuple(prev_g), r["tgt"])
        if gk not in gold_cache:
            adult, segs, ps = build(r["text"], prev_g, r["tgt"])
            gold_cache[gk] = len(meta)
            jobs.extend(ps)
            meta.append(("gold", gk, adult, len(ps), r["tgt"]))
        if r["hyp"].strip() and not ac.is_unclear(r["hyp"]):
            adult, segs, ps = build(r["hyp"], prev_h, r["tgt"])
            r["_job"] = len(meta)
            jobs.extend(ps)
            meta.append(("hyp", r["id"], adult, len(ps), r["tgt"]))
        r["_gold"] = gold_cache[gk]
        prev_h.append(r["hyp"])
    print(f"== {lang}→{sorted({r['tgt'] for r in rows})}：{len(rows)} 条识别结果，翻译请求 {len(jobs)} 个（正确原文 {len(gold_cache)} 句）", flush=True)
    outs = [None] * len(jobs)
    tried = {}
    if a.route == "app":
        # N1：照 App 快速档路由，能交快速小模型的片段先给它（tests/adult_dialogue/app_route.py）；翻不出来、没过自检的再交混元
        sys.path.insert(0, str(ROOT / "tests/adult_dialogue"))
        import app_route
        runner = app_route.VnxRunner(a.vnx_cli, a.vnx_base, a.vnx_adult or None, a.threads)
        # App 先试小模型（Translators.vnxTranslate），没给出译文才 pick 到 MiLMMT/混元：12-30 波斯、乌尔都↔中两边都在路由里，
        # 所以交 MiLMMT 的片段（j[1]）也先试小模型（老挝、印地的方向不在 VNX_DIRECTIONS，结果不变）
        elig = [i for i, j in enumerate(jobs) if app_route.eligible(lang, j[4], j[5])]
        for i, (y, ms) in zip(elig, runner.translate([(jobs[i][3], lang, jobs[i][4], jobs[i][5]) for i in elig])):
            tried[i] = ms
            if y is not None:
                outs[i] = {"out": y, "total_ms": ms, "first_ms": None, "model": "vnx-adult" if jobs[i][5] else "vnx"}
        print(f"  快速档路由：{len(elig)} 段先交快速小模型，{sum(outs[i] is not None for i in elig)} 段用了它的译文", flush=True)
    for use_lo in (False, True):
        idx = [i for i, j in enumerate(jobs) if j[1] == use_lo and outs[i] is None]
        got = run_cli(a, [jobs[i][2 if use_lo else 0].replace("\n", "\\n") for i in idx], a.model_lo if use_lo else None)
        for i, o in zip(idx, got):
            if i in tried:
                o["total_ms"] += tried[i]   # 先试小模型的时间也算上
                o["model"] = "vnx→hy"
            outs[i] = o
    # 老挝语专用模型给空/原样返回的，换主模型重翻（App: OfflineTranslator.unusable）
    redo = [i for i, j in enumerate(jobs) if j[1] and prompts.unusable(clean(outs[i]["out"]), j[3])]
    if redo:
        print(f"  老挝语专用模型不能用的 {len(redo)} 段换主模型重翻", flush=True)
        for i, o in zip(redo, run_cli(a, [jobs[i][0].replace("\n", "\\n") for i in redo])):
            o["total_ms"] += outs[i]["total_ms"]
            outs[i] = o
    res, k = [], 0
    for kind, ref, adult, n, tgt in meta:
        part = outs[k:k + n]
        k += n
        text = segment.join([clean(o["out"]) for o in part], tgt) if n > 1 else clean(part[0]["out"])
        if a.route == "app":
            text = app_route.finish(text, tgt)
        res.append(dict(text=text, ms=sum(o["total_ms"] for o in part), first_ms=part[0].get("first_ms"), adult=adult,
                        model="+".join(dict.fromkeys(o.get("model", "hy") for o in part))))
    with open(a.out, "w", encoding="utf-8") as fo:
        for r in rows:
            g = res[r.pop("_gold")]
            r["mt_gold"], r["mt_gold_adult"] = g["text"], g["adult"]
            j = r.pop("_job", None)
            if j is not None:
                h = res[j]
                r.update(mt_hyp=h["text"], mt_ms=h["ms"], mt_first_ms=h["first_ms"], mt_adult=h["adult"], mt_model=h["model"])
            else:
                r.update(mt_hyp="", mt_ms=0, mt_first_ms=None, mt_adult=False)
            r["ref_tgt"] = ref_of(r, lang)
            r["dir"] = f"{lang}→{r['tgt']}"
            fo.write(json.dumps(r, ensure_ascii=False) + "\n")


def run_cli(a, lines, model=None):
    if not lines:
        return []
    p = subprocess.run([a.mt_cli, model or a.model, str(a.threads)], input="\n".join(lines) + "\n", capture_output=True, text=True,
                       errors="replace", timeout=6 * 3600)
    raw = [json.loads(l) for l in p.stdout.splitlines() if l.startswith("{\"out\"")]
    if len(raw) != len(lines):
        if os.environ.get("MT_DUMP"):
            open(os.environ["MT_DUMP"], "w", encoding="utf-8").write("\n".join(lines) + "\n")
        sys.exit(f"输出条数不对：{len(raw)}/{len(lines)}（退出码 {p.returncode}）\n{p.stderr[-2000:]}")
    return raw


# ---------------------------------------------------------------- score
def chrf(hyp, ref, n=6, beta=2.0):
    def grams(s, k):
        s = s.replace(" ", "").lower()
        return collections.Counter(s[i:i + k] for i in range(len(s) - k + 1))
    ps, rs = [], []
    for k in range(1, n + 1):
        h, r = grams(hyp, k), grams(ref, k)
        if not h or not r:
            continue
        m = sum((h & r).values())
        ps.append(m / sum(h.values()))
        rs.append(m / sum(r.values()))
    if not ps:
        return 0.0
    p, r = sum(ps) / len(ps), sum(rs) / len(rs)
    return 0.0 if p + r == 0 else 100 * (1 + beta ** 2) * p * r / (beta ** 2 * p + r)


def comet_scores(triples, batch=32):
    """triples: [(src, mt, ref)] → 分数列表（Unbabel/wmt22-comet-da，CPU）"""
    if not triples:
        return []
    from comet import download_model, load_from_checkpoint
    m = load_from_checkpoint(download_model("Unbabel/wmt22-comet-da"))
    data = [{"src": s, "mt": h or " ", "ref": r} for s, h, r in triples]
    out = m.predict(data, batch_size=batch, gpus=0, progress_bar=False)
    return [100 * x for x in out.scores]


def agg_asr(rows, lang):
    e = n = de = ins = sub = 0
    dropped = 0
    fe = fn = 0
    for r in rows:
        ref_t, hyp_t = r["text"], r["hyp"]
        if lang == "zh":   # R87：App 把中文数字统一成阿拉伯数字，参考文本按同一套规则统一后再比，免得写法不同算成错字
            ref_t, hyp_t = ac.zh_numbers.normalize(ref_t), ac.zh_numbers.normalize(hyp_t)
        rt, ht = norm_tokens(ref_t, lang), norm_tokens(hyp_t, lang)
        d, i, s = edit_ops(rt, ht)
        e, n, de, ins, sub = e + d + i + s, n + len(rt), de + d, ins + i, sub + s
        dropped += (not r["hyp"].strip())
        if lang in ("zh", "en"):   # D-001Q：业界口径另算一个数（fair_norm.py），原口径不变
            frt, fht = fair_norm.fair_tokens(r["text"], lang, True, norm_tokens), fair_norm.fair_tokens(r["hyp"], lang, False, norm_tokens)
            fd, fi, fs = edit_ops(frt, fht)
            fe, fn = fe + fd + fi + fs, fn + len(frt)
    out = dict(n=len(rows), err=round(100 * e / max(n, 1), 1), dele=round(100 * de / max(n, 1), 1), ins=round(100 * ins / max(n, 1), 1),
               sub=round(100 * sub / max(n, 1), 1), dropped=round(100 * dropped / max(len(rows), 1), 1))
    if lang in ("zh", "en"):
        out["err_fair"] = round(100 * fe / max(fn, 1), 1)
    return out


def entry_section(lang, mt_rows, s, key="entry", title=""):
    """从录音进入成人语境（tests/bench/intimacy/audio_entry.py 的同一套计算，规则在 dialogue_entry）：
    用识别结果逐句按 App 规则模拟，结果写进 s["entry"]，返回报告里的一节。算不了（语言不支持等）就跳过，不让打分失败。"""
    try:
        sys.path.insert(0, str(ROOT / "tests/bench/intimacy"))
        import audio_entry as ae
        res = ae.run(lang, mt_rows)
    except Exception as e:  # noqa: BLE001
        print(f"[entry] {lang} 跳过：{type(e).__name__}: {e}", file=sys.stderr)
        return []
    if not res:
        return []
    agg, notes = res
    ent = ae.summarize(agg)
    if not ent:
        return []
    s[key] = ent
    L = [f"### 从录音进入成人语境{title}（识别结果按 App 规则逐句模拟）", "",
         "从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。"
         "纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。", ""]
    L += ae.HEADER + ae.table_rows(lang, agg) + [""]
    if notes:
        notes = sorted(notes, key=lambda n: n.lstrip().startswith("没进"))  # 误判、带偏的排前面
        L += [f"<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 {len(notes)} 条）</summary>", ""]
        L += ["- " + n.strip().replace("|", "／") for n in notes[:30]]
        L += ["", "</details>", ""]
    return L


def noise_only_section(nr, lang, s):
    """M4：只有噪声的录音里，App 切出段又认出字的比例（越低越好）和总字数，按档位、按噪声类别"""
    import acoustics
    L = ["### 只有噪声时乱出字（没人说话的噪声录音，每段 8 秒；越低越好）", "",
         "| 档位 | 段数 | 切出说话段的 | 出字的段 | 出字比例 | 总字数 | " + " | ".join(acoustics.NOISE_CAT_ZH.get(c, c) for c in acoustics.NOISE_CATS + ("talker",)) + " |",
         "|---|---|---|---|---|---|" + "---|" * (len(acoustics.NOISE_CATS) + 1)]
    for t in sorted({r["tier"] for r in nr}, key=lambda t: t != "standard"):
        rt = [r for r in nr if r["tier"] == t]
        hit = [r for r in rt if norm_tokens(r["hyp"], lang)]
        chars = sum(len("".join(norm_tokens(r["hyp"], lang))) for r in rt)
        per = []
        for c in acoustics.NOISE_CATS + ("talker",):
            rc = [r for r in rt if r.get("cat") == c]
            per.append(f"{sum(1 for r in rc if norm_tokens(r['hyp'], lang))}/{len(rc)}" if rc else "—")
        rate = round(100 * len(hit) / max(len(rt), 1), 1)
        L.append(f"| {'快速档' if t == 'standard' else '高质量档'} | {len(rt)} | {sum(1 for r in rt if r.get('nseg'))} | {len(hit)} | {rate}% | {chars} | " + " | ".join(per) + " |")
        s.setdefault("noise_only", {})[t] = {"n": len(rt), "hit": len(hit), "rate": rate, "chars": chars}
    L += ["", "音乐电视类里背景常有真人在说话，那一栏出字不全是编出来的；其余几类出字基本都是乱编。"]
    ex = [r["hyp"] for r in nr if r["hyp"]][:8]
    if ex:
        L.append("")
        L.append("乱出的字举例：" + "；".join(x[:30] for x in ex))
    return L + [""]


def cmd_score(a):
    out_dir = Path(a.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    asr_rows, mt_rows = [], []
    for f in a.inputs:
        rs = read_jsonl(f)
        (mt_rows if rs and "mt_hyp" in rs[0] else asr_rows).extend(rs)
    langs = sorted({r["lang"] for r in asr_rows + mt_rows})
    # 每条识别结果的错误数（明细里留着，方便找错）
    for r in asr_rows:
        rt, ht = norm_tokens(r["text"], r["lang"]), norm_tokens(r["hyp"], r["lang"])
        d, i, s = edit_ops(rt, ht)
        r["err"] = round((d + i + s) / max(len(rt), 1), 3)
        r["keys_asr"] = [key_in(k[0], r["hyp"], r["lang"]) for k in (r.get("keys") or [])]
    # COMET：参考译文优先；没有参考的用“正确原文的译文”当参考（衡量识别造成的偏差）
    for r in mt_rows:
        human = r["ref_tgt"] and (r.get("ref_grade") in ("A", "S") or r["source"] == "synth")
        r["ref_used"] = r["ref_tgt"] if human else r["mt_gold"]
        r["ref_kind"] = "ref" if human else "gold"
    if a.comet:
        trip, idx = [], []
        for i, r in enumerate(mt_rows):
            trip.append((r["text"], r["mt_hyp"], r["ref_used"]))
            idx.append((i, "c_hyp"))
            if r["ref_kind"] == "ref":
                trip.append((r["text"], r["mt_gold"], r["ref_used"]))
                idx.append((i, "c_gold"))
        sc = comet_scores(trip)
        for (i, k), s in zip(idx, sc):
            mt_rows[i][k] = round(s, 2)
    for r in mt_rows:
        r["f_hyp"] = round(chrf(r["mt_hyp"], r["ref_used"]), 1)
        if r["ref_kind"] == "ref":
            r["f_gold"] = round(chrf(r["mt_gold"], r["ref_used"]), 1)
        keys = r.get("keys") or []
        tl = target_of(r["lang"], r)
        r["keys_mt"] = [alt_in(k[1], r["mt_hyp"], tl) for k in keys]
        r["keys_mt_gold"] = [alt_in(k[1], r["mt_gold"], tl) for k in keys]

    summary = {}
    L = ["# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）", "",
         "- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；"
         "noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。"
         "点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；"
         "room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。",
         "- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。",
         "- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。",
         "- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。",
         "- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。"
         "真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。", ""]
    for lang in langs:
        nr = [r for r in asr_rows if r["lang"] == lang and r["source"] == "noise"]
        ar = [r for r in asr_rows if r["lang"] == lang and r["source"] != "noise"]
        mr = [r for r in mt_rows if r["lang"] == lang]
        s = summary.setdefault(lang, {})
        L += [f"## {LANG_ZH.get(lang, lang)}（{lang}）", ""]
        if nr:
            L += noise_only_section(nr, lang, s)
        tiers = sorted({r["tier"] for r in ar}, key=lambda t: t != "standard")
        conds = [c for c in ALL_CONDS if any(r["cond"] == c for r in ar)]   # 卧室三种（close/muffled/room）点名跑了才有
        for t in tiers:
            rt = [r for r in ar if r["tier"] == t]
            if not rt:
                continue
            pack = rt[0]["pack"]
            L += [f"### 识别（{'标准档' if t == 'standard' else '高质量档'}：{pack}）", "",
                  "| 来源 | 句数 | " + " | ".join(f"{c} 错误率（删/插/替，整句漏）" for c in conds) + " |",
                  "|---|---|" + "---|" * len(conds)]
            groups = sorted({r["group"] for r in rt})
            for g in groups + ["real:全部", "synth:全部", "全部"]:
                sel = [r for r in rt if (r["group"] == g or g == "全部" or (g.endswith(":全部") and r["source"] == g.split(":")[0]))]
                if not sel:
                    continue
                cells = []
                for c in conds:
                    x = [r for r in sel if r["cond"] == c]
                    if not x:
                        cells.append("—")
                        continue
                    m = agg_asr(x, lang)
                    s.setdefault("asr", {}).setdefault(t, {}).setdefault(g, {})[c] = m
                    cells.append(f"{m['err']}（{m['dele']}/{m['ins']}/{m['sub']}，{m['dropped']}%）")
                L.append(f"| {g} | {len([r for r in sel if r['cond'] == conds[0]])} | " + " | ".join(cells) + " |")
            if lang in ("zh", "en"):   # D-001Q：业界口径（参考里不念的括号外文名、儿化、他她它、数字写法、语气词；英语用 Whisper 规范化）
                L += ["", "业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：", "",
                      "| 来源 | " + " | ".join(conds) + " |", "|---|" + "---|" * len(conds)]
                for g in ["real:全部", "synth:全部", "全部"] + groups:
                    sel = [r for r in rt if (r["group"] == g or g == "全部" or (g.endswith(":全部") and r["source"] == g.split(":")[0]))]
                    if sel:
                        L.append(f"| {g} | " + " | ".join(
                            (lambda x: f"{agg_asr(x, lang)['err']}→{agg_asr(x, lang)['err_fair']}" if x else "—")([r for r in sel if r["cond"] == c])
                            for c in conds) + " |")
            ms = sum(r["asr_ms"] for r in rt) / 1000
            au = sum(sum(r["seg_s"]) for r in rt)
            s.setdefault("rtf", {})[t] = round(ms / max(au, 1e-9), 3)
            L += ["", f"实时率 {s['rtf'][t]}（CI CPU）。", ""]
            # 按参考等级
            L += ["| 参考等级 | 句数 | " + " | ".join(conds) + " |", "|---|---|" + "---|" * len(conds)]
            for gr in ("A", "B", "C", "S"):
                sel = [r for r in rt if r.get("ref_grade", "S" if r["source"] == "synth" else "C") == gr]
                if not sel:
                    continue
                cells = []
                for c in conds:
                    x = [r for r in sel if r["cond"] == c]
                    m = agg_asr(x, lang) if x else None
                    if m:
                        s.setdefault("asr_grade", {}).setdefault(t, {}).setdefault(gr, {})[c] = m
                    cells.append(f"{m['err']}" if m else "—")
                L.append(f"| {refgrade.GRADE_ZH[gr]} | {len([r for r in sel if r['cond'] == conds[0]])} | " + " | ".join(cells) + " |")
            # R61 按场景（公交/地铁/车站/机场/餐厅/商场）× 近讲/远讲（scene_near / scene_far 条件）
            sc = [r for r in rt if r["cond"] in ("scene_near", "scene_far") and r.get("scene")]
            if sc:
                import acoustics
                L += ["", "按场景（R61；实录噪声，近讲 10–20 dB、远讲 5–15 dB；车站/机场六成句子叠广播；原口径 / 业界口径，括号内句数）：", "",
                      "| 场景 | 近讲 | 远讲 |", "|---|---|---|"]
                for name in list(acoustics.SCENES) + ["全部"]:
                    cells = []
                    for c in ("scene_near", "scene_far"):
                        x = [r for r in sc if r["cond"] == c and (name == "全部" or r["scene"] == name)]
                        m = agg_asr(x, lang) if x else None
                        if m:
                            s.setdefault("asr_scene", {}).setdefault(t, {}).setdefault(name, {})[c] = m
                        cells.append(f"{m['err']} / {m.get('err_fair', '—')}（{len(x)}）" if m else "—")
                    L.append(f"| {acoustics.SCENE_ZH.get(name, name)} | " + " | ".join(cells) + " |")
                miss = sorted({r.get("scene_src") for r in sc if "缺素材" in str(r.get("scene_src"))})
                if miss:
                    L.append(f"\n注意：这些场景缺实录素材、退回人声嘈杂：{miss}")
            # 噪声类别 × 信噪比（noisy 条件）
            nz = [r for r in rt if r["cond"] == "noisy" and r.get("noise")]
            if nz:
                import acoustics
                snrs = sorted({r["snr"] for r in nz if r.get("snr") is not None}, reverse=True)
                L += ["", f"噪声类别 × 信噪比（noisy，{'真人+合成'}，错误率 %，括号内句数）：", "",
                      "| 噪声 | " + " | ".join(f"{x} dB" for x in snrs) + " | 合计 |", "|---|" + "---|" * (len(snrs) + 1)]
                for cat in list(acoustics.NOISE_CATS) + ["synthetic"]:
                    sel = [r for r in nz if r["noise"] == cat]
                    if not sel:
                        continue
                    cells = []
                    for x in snrs:
                        xs = [r for r in sel if r.get("snr") == x]
                        if xs:
                            m = agg_asr(xs, lang)
                            s.setdefault("asr_noise", {}).setdefault(t, {}).setdefault(cat, {})[str(x)] = m["err"]
                            cells.append(f"{m['err']}（{len(xs)}）")
                        else:
                            cells.append("—")
                    m = agg_asr(sel, lang)
                    L.append(f"| {acoustics.NOISE_CAT_ZH.get(cat, cat)} | " + " | ".join(cells) + f" | {m['err']}（{len(sel)}） |")
                L.append("| 全部 | " + " | ".join(f"{agg_asr([r for r in nz if r.get('snr') == x], lang)['err']}" for x in snrs)
                         + f" | {agg_asr(nz, lang)['err']} |")
                for x in snrs:
                    s.setdefault("asr_snr", {}).setdefault(t, {})[str(x)] = agg_asr([r for r in nz if r.get("snr") == x], lang)["err"]
            L.append("")
        lid = [r for r in ar if r["tier"] == "standard" and r.get("lid")]
        if lid:
            L += ["### 自动模式语种判断（对方语言 vs 中文）", "", "| 来源 | " + " | ".join(conds) + " |", "|---|" + "---|" * len(conds)]
            for g in ("real", "synth"):
                cells = []
                for c in conds:
                    x = [r for r in lid if r["source"] == g and r["cond"] == c]
                    ok = sum(r["lid"] == lang for r in x)
                    if x:
                        s.setdefault("lid", {}).setdefault(g, {})[c] = round(100 * ok / len(x), 1)
                    cells.append(f"{100 * ok / len(x):.1f}%（{len(x) - ok} 句判错）" if x else "—")
                L.append(f"| {g} | " + " | ".join(cells) + " |")
            L.append("")
        ks = [(r, k) for r in ar if r["tier"] == "standard" for k in r.get("keys_asr") or []]
        if ks:
            L += ["关键信息词识别出来的比例（合成台词，标准档）：" + "，".join(
                f"{c} {100 * sum(k for r, k in ks if r['cond'] == c) / max(1, sum(1 for r, k in ks if r['cond'] == c)):.1f}%" for c in conds), ""]
        # D-010L：run-bench.txt 写 mt_tiers=standard,high 时高质量档的识别结果也用同一个翻译模型（1.8B）翻，只比识别带来的差别；
        # 各档单独出表，高质量档的汇总键带 _high
        mt_tiers = sorted({r["tier"] for r in mr}, key=lambda t: t != "standard")
        for mtier in mt_tiers:
            mr_all, mr = mr, [r for r in mr if r["tier"] == mtier]
            sfx = "" if mtier == "standard" else "_" + mtier
            tname = "标准档识别" if mtier == "standard" else f"{'高质量档' if mtier == 'high' else mtier}识别（{mr[0].get('pack', '')}）"
            L += [f"### 整链路翻译（{tname} + Hy-MT3-1.8B）", "",
                  "| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |",
                  "|---|---|---|---|---|---|---|---|---|"]
            def match(r, g):
                if g == "全部":
                    return True
                if g.startswith("方向 "):
                    return r.get("dir") == g[3:] and r["source"] == "real"
                return r["group"] == g
            dirs = [f"方向 {d}" for d in sorted({r.get("dir") for r in mr if r["source"] == "real" and r.get("dir")})]
            for g in sorted({r["group"] for r in mr}) + dirs + ["全部"]:
                for c in conds:
                    x = [r for r in mr if match(r, g) and r["cond"] == c]
                    if not x:
                        continue
                    xr = [r for r in x if r["ref_kind"] == "ref"]
                    cg = np.mean([r["c_gold"] for r in xr]) if xr and "c_gold" in xr[0] else None
                    ch = np.mean([r["c_hyp"] for r in x]) if "c_hyp" in x[0] else None
                    chr_ = np.mean([r["c_hyp"] for r in xr]) if xr and "c_hyp" in xr[0] else None
                    fg = np.mean([r["f_gold"] for r in xr]) if xr else None
                    fh = np.mean([r["f_hyp"] for r in x])
                    kg = [k for r in x for k in r["keys_mt_gold"]]
                    kh = [k for r in x for k in r["keys_mt"]]
                    loss = (cg - chr_) if cg is not None and chr_ is not None else None
                    ms = np.mean([r["mt_ms"] for r in x if r["mt_ms"]] or [0])
                    s.setdefault("mt" + sfx, {}).setdefault(g, {})[c] = dict(n=len(x), comet_gold=cg and round(float(cg), 2),
                                                                     comet_hyp=ch and round(float(ch), 2), loss=loss and round(float(loss), 2),
                                                                     chrf_hyp=round(float(fh), 1), key_hyp=kh and round(100 * sum(kh) / len(kh), 1),
                                                                     key_gold=kg and round(100 * sum(kg) / len(kg), 1), ms=round(float(ms)))
                    f = lambda v: "—" if v is None else f"{v:.1f}"  # noqa
                    L.append(f"| {g} | {c} | {len(x)} | {f(cg)} | {f(ch)}{'' if xr else '（以原文译文为参考）'} | {f(loss)} | {f(fg)} / {fh:.1f} | "
                             f"{(f'{100 * sum(kg) / len(kg):.0f}%' if kg else '—')} / {(f'{100 * sum(kh) / len(kh):.0f}%' if kh else '—')} | {ms:.0f}ms |")
            norm = [r for r in mr if r["source"] == "synth" and (r.get("style") in ("date", "travel", "daily", "work") or r.get("topic") in ("date", "travel", "daily"))
                    and r.get("mt_adult")]
            # 正确原文也被判成人 = 同一段对话前几句是亲密话，按 App 规则沿用亲密语境（设计如此，外溢另由 G-general 管）；
            # 只有从录音翻时才被判成人 = 识别错字/乱字带出来的，才算外溢
            leak = [r for r in norm if not r.get("mt_gold_adult")]
            L += ["", f"普通句（约会/旅行/日常）因识别错误被按成人语境翻的：{len(leak)} 条" +
                  ("（" + "；".join(f"{r['id']}/{r['cond']}：{r['hyp'][:30]} → {r.get('mt_hyp', '')[:30]}" for r in leak[:10]) + "）" if leak else "") +
                  f"；另有 {len(norm) - len(leak)} 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。", ""]
            s["leak_adult_ctx" + sfx] = len(leak)
            L += entry_section(lang, mr, s, "entry" + sfx, "" if not sfx else f"（{tname}）")
            mr = mr_all
        # 最差的例子（识别）
        worst = sorted([r for r in ar if r["tier"] == "standard" and r["cond"] == "clean"], key=lambda r: -r["err"])[:15]
        if worst:
            L += ["<details><summary>识别最差的 15 句（标准档，clean）</summary>", "", "| id | 原文 | 识别 | 错误率 |", "|---|---|---|---|"]
            for r in worst:
                L.append(f"| {r['id']} | {r['text'][:80]} | {r['hyp'][:80]} | {100 * r['err']:.0f}% |")
            L += ["", "</details>", ""]
    (out_dir / "report.md").write_text("\n".join(L) + "\n", "utf-8")
    (out_dir / "summary.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1), "utf-8")
    with open(out_dir / "detail-asr.jsonl", "w", encoding="utf-8") as f:
        for r in asr_rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    with open(out_dir / "detail-mt.jsonl", "w", encoding="utf-8") as f:
        for r in mt_rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    print("\n".join(L))


def main():
    ap = argparse.ArgumentParser()
    sp = ap.add_subparsers(dest="cmd", required=True)
    p = sp.add_parser("asr")
    p.add_argument("--lang", required=True)
    p.add_argument("--data", required=True)
    p.add_argument("--models", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--shard", default="")
    p.add_argument("--smoke", type=int, default=0, help="快测：每类录音只跑前几条（0 = 不限）")
    p.add_argument("--conds", default="clean,phone,noisy")
    p.add_argument("--real-conds", default="clean,phone,noisy,near,far,phone_noecho,scene_near,scene_far,quiet6,quiet12,quiet24,quiet32,quiet40", help="真人录音跑哪些条件（12-14 起真人也混真实噪声；D-001Q 加按真实用法的 near/phone_noecho，点名才跑）")
    p.add_argument("--tiers", default="standard,high")
    p.add_argument("--limit-real", type=int, default=0, help="每个真人语料最多多少句（0 = 全部；-1 = 不测真人录音，只测合成台词）")
    p.add_argument("--threads", type=int, default=os.cpu_count() or 4)
    p.add_argument("--no-auto", dest="auto", action="store_false")
    p.add_argument("--noise-only", type=int, default=25,
                   help="M4：只有噪声的录音每类最多挑几段（每段 8 秒，噪声库现有 6 类、不够的有几段算几段），量乱出字；0 = 不测。--smoke 时取四分之一")
    p = sp.add_parser("mt")
    p.add_argument("--lang", required=True)
    p.add_argument("--mt-cli", required=True)
    p.add_argument("--model", required=True)
    p.add_argument("--model-lo", "--model-zh2lo", dest="model_lo", default="",
                   help="老挝语专用翻译模型（App 的 ModelCatalog.MT_LO，MiLMMT-46-4B）：老挝→中、以及 1.8B 档的中→老挝用它翻")
    p.add_argument("--out", required=True)
    p.add_argument("--threads", type=int, default=os.cpu_count() or 4)
    p.add_argument("--mt-tiers", default="standard")
    p.add_argument("--route", default="hy", choices=["hy", "app"],
                   help="N1：app = 照 App 快速档路由（该交快速小模型的交它，其余混元）；hy = 全用混元（以前的口径，高质量档）")
    p.add_argument("--vnx-cli", default="", help="voxnexus-mt-cli（--route app 用）")
    p.add_argument("--vnx-base", default="", help="快速小模型原版 gguf（普通句）")
    p.add_argument("--vnx-adult", default="", help="快速小模型成人口语微调版 gguf（成人语境句；不给就用原版）")
    p.add_argument("--mt-conds", default=",".join(ALL_CONDS))
    p.add_argument("--mt-rates", default="", help="只翻合成台词的这几档语速（如 n；空 = 全部）")
    p.add_argument("--mt-ref", type=int, default=400, help="有参考译文的真人语料最多翻多少句（按原文去重）")
    p.add_argument("--mt-noref", type=int, default=0, help="没有人工参考译文的真人语料每个语料翻多少句（默认 0：只算识别分）")
    p.add_argument("--no-context", dest="context", action="store_false")
    p.add_argument("inputs", nargs="+")
    p = sp.add_parser("score")
    p.add_argument("--out-dir", required=True)
    p.add_argument("--comet", action="store_true")
    p.add_argument("inputs", nargs="+")
    a = ap.parse_args()
    {"asr": cmd_asr, "mt": cmd_mt, "score": cmd_score}[a.cmd](a)


if __name__ == "__main__":
    main()
