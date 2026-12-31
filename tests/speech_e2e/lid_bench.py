"""自动模式语种判断专项：同一段录音同时记下 SenseVoice 的语种标签和 Whisper 的语种标签，再按不同规则算判断正确率。

  NOISE_BANK=noise python3 lid_bench.py run --lang vi --data data --models models --n 300 --out lid-vi.jsonl
  python3 lid_bench.py report lid-vi.jsonl lid-th.jsonl lid-zh.jsonl > lid-report.md

起因（12-15 整链路测试）：自动模式（中文 + 越南语/泰语）只靠 SenseVoice 的语种标签，
而 SenseVoice 不认识越南语/泰语，把大部分越南语标成粤语 → App 当成中文识别。
规则：
  sv       = 改之前的做法（SpeechRecognizer.pickLang）：SenseVoice 标中文/粤语就算中文，否则算对方语言
  assisted = App 采用的（pickLangAssisted）：SenseVoice 说是中文时用 Whisper 复核，Whisper 认出是对方语言（泰语含近亲语种）才改判
  whisper / whisper_strict = 只看 Whisper（老挝/印地/马来现在的做法）
  hybrid / hybrid_loose    = SenseVoice 说不是中文 → 对方语言；说是中文 → 再问 Whisper
录音、条件（clean/phone/noisy）、切段和整链路测试相同（e2e_bench / acoustics / app_chain）。
"""
import argparse
import collections
import json
import os
import random
import re
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import acoustics  # noqa: E402
import app_chain as ac  # noqa: E402
from e2e_bench import load_items, read_jsonl, read_wav  # noqa: E402

LANG_ZH = {"zh": "中文", "en": "英语", "ja": "日语", "ko": "韩语", "vi": "越南语", "th": "泰语", "lo": "老挝语", "hi": "印地语"}


def sv_code(code):
    c = re.sub(r"[<|>]", "", code or "").strip().lower()
    return "zh" if c == "yue" else c


def rule_sv(r, partner):
    return "zh" if sv_code(r["sv"]) == "zh" else partner


def _wh(r, partner):
    w = (r["wh"] or "").strip().lower()
    w = "zh" if w == "yue" else w
    return "th" if (w == "lo" and partner == "th") else w


def rule_whisper(r, partner):
    """只看 Whisper：说是中文才算中文，其余都算对方语言（pickLangWhisper 对“少见语言”的做法）"""
    return "zh" if _wh(r, partner) == "zh" else partner


def rule_whisper_strict(r, partner):
    """只看 Whisper：说是对方语言才算对方语言，其余都算中文"""
    return partner if _wh(r, partner) == partner else "zh"


def rule_hybrid(r, partner):
    """SenseVoice 说不是中文 → 对方语言；说是中文 → Whisper 说是对方语言才改判"""
    if sv_code(r["sv"]) != "zh":
        return partner
    return partner if _wh(r, partner) == partner else "zh"


def rule_hybrid_loose(r, partner):
    """SenseVoice 说不是中文 → 对方语言；说是中文 → Whisper 也说是中文才算中文"""
    if sv_code(r["sv"]) != "zh":
        return partner
    return "zh" if _wh(r, partner) == "zh" else partner


def rule_assisted(r, partner):
    """App 采用的规则（SpeechRecognizer.pickLangAssisted ↔ app_chain.pick_lang_assisted）"""
    return ac.pick_lang_assisted(r["sv"], r.get("sv_text", ""), r["wh"], "zh", partner)


def rule_app(r, partner):
    """App 现在的选法：越南/泰 = pickLangAssisted；日/韩 = 只看 SenseVoice 标签+文字（pickLang，G6）；其余 = Whisper + SenseVoice 复核（pickLangWhisperChecked）"""
    if partner in ("ja", "ko", "en"):
        return ac.pick_lang(r["sv"], r.get("sv_text", ""), "zh", partner)
    if partner in ("vi", "th"):
        return rule_assisted(r, partner)
    # 老挝/印地/马来/俄/阿/西葡法德等：Whisper 判，Whisper 说的既不是中文也不是对方一族时再看 SenseVoice（pickLangWhisperChecked，D-006L）
    return ac.pick_lang_whisper_checked(r["wh"], r["sv"], "zh", partner)


def rule_app_wh(r, partner):
    """G6 候选一：日/韩时 SenseVoice 标成第三种语言（吵时中文常标成英语），问 Whisper；Whisper 说是这一对里的哪种就算哪种"""
    p = rule_app(r, partner)
    w = _wh(r, partner)
    if partner in ("ja", "ko") and sv_code(r["sv"]) not in ("zh", partner) and w in ("zh", partner):
        return w
    return p


def rule_app_third_zh(r, partner):
    """G6 候选二（不用 Whisper）：日/韩时 SenseVoice 标成第三种语言、写出来的又没有假名/韩文 → 算中文"""
    p = rule_app(r, partner)
    t = r.get("sv_text", "")
    if partner in ("ja", "ko") and sv_code(r["sv"]) not in ("zh", partner):
        own = any("\u3040" <= ch <= "\u30ff" for ch in t) if partner == "ja" else any("\uac00" <= ch <= "\ud7a3" for ch in t)
        return partner if own else "zh"
    return p


RULES = {"app（App 现在的选法）": rule_app, "app+whisper（G6 候选一）": rule_app_wh, "第三种标签算中文（G6 候选二）": rule_app_third_zh, "sv（改之前）": rule_sv, "assisted（App 采用）": rule_assisted, "whisper": rule_whisper, "whisper_strict": rule_whisper_strict,
         "hybrid": rule_hybrid, "hybrid_loose": rule_hybrid_loose}


CROPS = (2, 3, 4, 6)


def cmd_run(a):
    lang = a.lang
    models = Path(a.models)
    vad = str(next(models.rglob("silero_vad.onnx")))
    sv = ac.build_recognizer(models / ac.M_SENSEVOICE, lang, a.threads, lid=True)
    lid = ac.build_lid(models / ac.M_WHISPER_LID, a.threads)
    items = load_items(Path(a.data), lang, a.limit_real)
    real_paths = [x["wav_path"] for x in items if x["source"] == "real"]
    pool = [read_wav(p) for p in random.Random(7).sample(real_paths, min(40, len(real_paths)))]
    rng = random.Random(20261215)
    real = [x for x in items if x["source"] == "real"]
    synth = [x for x in items if x["source"] == "synth"]
    pick = rng.sample(real, min(a.n, len(real))) + rng.sample(synth, min(a.n_synth, len(synth)))
    done = {(r["id"], r["cond"]) for r in read_jsonl(a.out)} if os.path.exists(a.out) else set()
    fo = open(a.out, "a", encoding="utf-8")
    t0 = time.time()
    for i, it in enumerate(pick):
        try:
            wav = read_wav(it["wav_path"])
        except Exception as e:  # noqa
            print(f"  读不了 {it['wav_path']}：{e}", flush=True)
            continue
        for cond in a.conds.split(","):
            if (it["id"], cond) in done:
                continue
            x, _ = acoustics.apply_meta(wav, cond, it["id"], pool)
            segs = ac.vad_segments(x, vad)
            if not segs:
                continue
            longest = max(segs, key=len)
            t1 = time.time()
            txt, code = ac.decode(sv, longest)
            t2 = time.time()
            wh = ac.whisper_lang(lid, longest)
            t3 = time.time()
            crops = {}
            for cs in CROPS:   # 提速（D-006L）：只听开头几秒判断语种，记下各长度的标签和耗时
                if len(longest) > cs * ac.SR:
                    t4 = time.time()
                    crops[str(cs)] = [ac.whisper_lang(lid, longest[:int(cs * ac.SR)]), round((time.time() - t4) * 1000)]
                else:
                    crops[str(cs)] = [wh, round((t3 - t2) * 1000)]
            fo.write(json.dumps(dict(id=it["id"], lang=lang, source=it["source"], group=it["group"], cond=cond,
                                     dur=round(len(longest) / ac.SR, 2), sv=code, sv_text=txt, wh=wh,
                                     sv_ms=round((t2 - t1) * 1000), wh_ms=round((t3 - t2) * 1000), crops=crops),
                                ensure_ascii=False) + "\n")
            fo.flush()
        if (i + 1) % 50 == 0:
            print(f"  {lang} {i + 1}/{len(pick)} {time.time() - t0:.0f}s", flush=True)


def cmd_report(a):
    rows = [r for p in a.inputs for r in read_jsonl(p)]
    by = collections.defaultdict(list)
    for r in rows:
        by[r["lang"]].append(r)
    partners = [l for l in by if l != "zh"]
    L = ["# 自动模式语种判断专项（SenseVoice 标签 / Whisper 标签 / 两者结合）", "",
         "每格 = 判断正确率 %（句数）。“中文（对 X）”= 中文录音在“中文 + X”自动模式下有没有被判成 X。", ""]
    out = {}
    for rule, fn in RULES.items():
        L += [f"## 规则：{rule}", "", "| 录音 | 来源 | clean | phone | noisy |", "|---|---|---|---|---|"]
        for lang in partners:
            for src in ("real", "synth"):
                cells = []
                for c in ("clean", "phone", "noisy"):
                    x = [r for r in by[lang] if r["source"] == src and r["cond"] == c]
                    if not x:
                        cells.append("—")
                        continue
                    ok = sum(fn(r, lang) == lang for r in x)
                    cells.append(f"{100 * ok / len(x):.1f}（{len(x)}）")
                    out.setdefault(rule, {}).setdefault(lang, {}).setdefault(src, {})[c] = round(100 * ok / len(x), 1)
                L.append(f"| {LANG_ZH.get(lang, lang)} | {src} | " + " | ".join(cells) + " |")
            for src in ("real", "synth"):
                cells = []
                for c in ("clean", "phone", "noisy"):
                    x = [r for r in by.get("zh", []) if r["source"] == src and r["cond"] == c]
                    if not x:
                        cells.append("—")
                        continue
                    ok = sum(fn(r, lang) == "zh" for r in x)
                    cells.append(f"{100 * ok / len(x):.1f}（{len(x)}）")
                    out.setdefault(rule, {}).setdefault(f"zh|{lang}", {}).setdefault(src, {})[c] = round(100 * ok / len(x), 1)
                L.append(f"| 中文（对{LANG_ZH.get(lang, lang)}） | {src} | " + " | ".join(cells) + " |")
        L.append("")
    # 只听开头几秒（D-006L 提速）：越南/泰 用 App 的 assisted 规则，老挝/印地/马来 用只看 Whisper 的规则（App 的 pickLangWhisper）
    if any(r.get("crops") for r in rows):
        L += ["## 语种判断只听开头 N 秒（提速）", "",
              "每格 = 判断正确率 %（真人+合成，clean/phone/noisy 合计）· Whisper 平均耗时 ms。越南/泰 = assisted 规则，其余 = 只看 Whisper。", "",
              "| 录音 | 整段 | " + " | ".join(f"{c} 秒" for c in CROPS) + " |", "|---|---|" + "---|" * len(CROPS)]
        for lang in partners:
            fn = rule_assisted if lang in ("vi", "th") else rule_whisper
            for who, xs, want in [(LANG_ZH.get(lang, lang), by[lang], lang), (f"中文（对{LANG_ZH.get(lang, lang)}）", by.get("zh", []), "zh")]:
                xs = [r for r in xs if r.get("crops")]
                if not xs:
                    continue
                cells = []
                for key in ["full"] + [str(c) for c in CROPS]:
                    ok = ms = 0
                    for r in xs:
                        rr = dict(r)
                        if key != "full":
                            rr["wh"], m = r["crops"][key]
                        else:
                            m = r["wh_ms"]
                        ok += fn(rr, lang) == want
                        ms += m
                    cells.append(f"{100 * ok / len(xs):.1f} · {ms / len(xs):.0f}")
                    out.setdefault("crop", {}).setdefault(who, {})[key] = [round(100 * ok / len(xs), 1), round(ms / len(xs))]
                L.append(f"| {who}（{len(xs)}） | " + " | ".join(cells) + " |")
        L.append("")
    L += ["## 标签分布（clean，真人）", ""]
    for lang, x in by.items():
        x = [r for r in x if r["cond"] == "clean" and r["source"] == "real"]
        sv = collections.Counter(sv_code(r["sv"]) for r in x).most_common(6)
        wh = collections.Counter(r["wh"] for r in x).most_common(6)
        ms = [r["wh_ms"] for r in x]
        L.append(f"- {LANG_ZH.get(lang, lang)}：SenseVoice {sv}；Whisper {wh}；Whisper 每句 {sum(ms) / max(1, len(ms)):.0f} ms（本机 CPU）")
    print("\n".join(L))
    if a.json:
        Path(a.json).write_text(json.dumps(out, ensure_ascii=False, indent=1), "utf-8")


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("run")
    p.add_argument("--lang", required=True)
    p.add_argument("--data", required=True)
    p.add_argument("--models", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--n", type=int, default=300, help="真人录音抽多少句")
    p.add_argument("--n-synth", type=int, default=100, help="合成台词抽多少句")
    p.add_argument("--limit-real", type=int, default=600)
    p.add_argument("--conds", default="clean,phone,noisy")
    p.add_argument("--threads", type=int, default=os.cpu_count() or 4)
    p = sub.add_parser("report")
    p.add_argument("--json", default="")
    p.add_argument("inputs", nargs="+")
    a = ap.parse_args()
    {"run": cmd_run, "report": cmd_report}[a.cmd](a)


if __name__ == "__main__":
    main()
