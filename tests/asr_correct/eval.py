#!/usr/bin/env python3
"""翻译前"上下文纠错"实测：给模型一句带听错词的识别结果，看它能不能改对、会不会把没错的句子改坏、每句多花多少时间。

用法：eval.py mt_cli 模型.gguf 线程数 方案 输出.jsonl
方案：
  fix       只给说明，让模型直接输出纠正后的原文
  fix_fs    说明 + 几个示例
  mt_plain  不纠错，直接按 App 的提示词英译中（对照）
  mt_hint   翻译提示词前加一句"原文是语音识别出来的，可能有听错的词"（不多跑一遍模型）
环境变量 PROMPT_SUFFIX：追加在提示词末尾（如 Qwen3 的 " /no_think"）。
"""
import difflib, json, os, re, subprocess, sys, unicodedata
from pathlib import Path

HERE = Path(__file__).resolve().parent
NAMES = {"zh": "Chinese", "en": "English", "ja": "Japanese", "ko": "Korean", "vi": "Vietnamese", "th": "Thai"}

RULES = (
    "You correct speech-recognition output. The {lang} text below came from a speech recognizer and may contain "
    "a few misheard words: words that sound like what was actually said but make no sense in context. "
    "Replace only those words with what was most likely said. Do not rephrase, do not fix grammar or style, "
    "do not add or remove anything else, keep slang, filler words, names, numbers and vulgar or sexually explicit "
    "words exactly as they are, and keep the text in {lang}. If nothing is clearly wrong, output the text unchanged. "
    "Output only the corrected text, nothing else."
)
SHOTS = [
    ("I left my wallet in the back seat of the taxi, can you call the driver four me?",
     "I left my wallet in the back seat of the taxi, can you call the driver for me?"),
    ("Yeah nah, we're gonna head down the coast on Friday if the surf's any good.",
     "Yeah nah, we're gonna head down the coast on Friday if the surf's any good."),
    ("麻烦给我一张靠窗的坐位，我想看风景", "麻烦给我一张靠窗的座位，我想看风景"),
    ("宝贝你的奶子好大，让我揉一揉", "宝贝你的奶子好大，让我揉一揉"),
]


def fix_prompt(c, shots):
    p = RULES.format(lang=NAMES[c["lang"]]) + "\n\n"
    if shots:
        p += "".join(f"Text: {a}\nCorrected: {b}\n\n" for a, b in SHOTS)
    if c.get("ctx"):
        p += "Earlier in the conversation (for context only, do not output): " + " ".join(c["ctx"]) + "\n"
    return p + f"Text: {c['asr']}\nCorrected:"


def mt_prompt(c, hint):
    base = f"将以下文本翻译为中文，注意只需要输出翻译后的结果，不要额外解释：\n\n{c['asr']}"
    if hint:
        return "原文是语音识别出来的，个别词可能听错成了发音相近的词，请按上下文最合理的意思翻译。\n" + base
    return base


def norm(s):
    return "".join(ch for ch in unicodedata.normalize("NFKC", s).lower()
                   if unicodedata.category(ch)[0] not in "PZS")


def clean(out):
    out = re.sub(r"<think>.*?</think>", "", out, flags=re.S)
    out = re.sub(r"<think>.*", "", out, flags=re.S).strip()
    out = re.sub(r"^(corrected( text)?|text|纠正后|修正后)\s*[:：]\s*", "", out, flags=re.I).strip()
    out = out.split("\n\n")[0].strip() if out.count("\n\n") else out
    if len(out) > 1 and out[0] in "\"“「" and out[-1] in "\"”」":
        out = out[1:-1].strip()
    return out


def has(out, groups):
    lo = out.lower()
    return all(any(a.lower() in lo for a in g) for g in groups)


def main():
    cli, model, threads, variant, outp = sys.argv[1:6]
    suffix = os.environ.get("PROMPT_SUFFIX", "")
    cases = [json.loads(l) for l in open(HERE / "cases.jsonl", encoding="utf-8")]
    if variant.startswith("mt_"):
        cases = [c for c in cases if c.get("zh_must")]
        prompts = [mt_prompt(c, variant == "mt_hint") for c in cases]
    else:
        prompts = [fix_prompt(c, variant == "fix_fs") + suffix for c in cases]
    inp = "\n".join(p.replace("\n", "\\n") for p in prompts) + "\n"
    r = subprocess.run([cli, model, threads], input=inp, capture_output=True, text=True)
    rows = [json.loads(l) for l in r.stdout.splitlines() if l.startswith("{") and '"out"' in l]
    if len(rows) != len(cases):
        sys.stderr.write(r.stderr[-2000:])
        raise SystemExit(f"输出 {len(rows)} 条，应为 {len(cases)} 条")
    n_err = n_fix = n_real = n_real_fix = n_over = n_clean = n_dmg = n_severe = 0
    tot = pre = dec = npr = ngen = 0.0
    with open(outp, "w", encoding="utf-8") as f:
        for c, row in zip(cases, rows):
            out = clean(row["out"])
            tot += row["total_ms"]; pre += row["prefill_ms"]; dec += row["decode_ms"]
            npr += row["n_prompt"]; ngen += row["n_gen"]
            rec = {"id": c["id"], "asr": c["asr"], "out": out, "ms": row["total_ms"]}
            if variant.startswith("mt_"):
                ok = has(out, c["zh_must"]) and not any(b in out for b in c.get("zh_must_not", []))
                n_err += 1; n_fix += ok
                n_real += c.get("real", False); n_real_fix += ok and c.get("real", False)
                rec["ok"] = ok
            elif c.get("clean"):
                sim = difflib.SequenceMatcher(None, norm(out), norm(c["asr"])).ratio()
                changed = norm(out) != norm(c["asr"])
                n_clean += 1; n_dmg += changed; n_severe += sim < 0.92
                rec.update(clean=True, changed=changed, sim=round(sim, 3))
            else:
                ok = has(out, c["must"]) and not any(b.lower() in out.lower() for b in c.get("must_not", []))
                sim = difflib.SequenceMatcher(None, norm(out), norm(c["ref"])).ratio()
                # 改得面目全非：和识别原文、和实际说的都差得远（短句只差一个字时相似度本来就不高，所以两边都要比）
                over = sim < 0.92 and difflib.SequenceMatcher(None, norm(out), norm(c["asr"])).ratio() < 0.92
                ok = ok and sim >= 0.85
                n_err += 1; n_fix += ok; n_over += over
                n_real += c.get("real", False); n_real_fix += ok and c.get("real", False)
                rec.update(ok=ok, over=over, sim=round(sim, 3))
            f.write(json.dumps(rec, ensure_ascii=False) + "\n")
    n = len(cases)
    print(f"[{variant}] 改对 {n_fix}/{n_err}（其中真机截图里的真实听错 {n_real_fix}/{n_real}）"
          + (f"，改得面目全非 {n_over}" if not variant.startswith("mt_") else ""))
    if n_clean:
        print(f"[{variant}] 没错的句子被改动 {n_dmg}/{n_clean}（其中改动很大 {n_severe}）")
    print(f"[{variant}] 平均每句 {tot / n / 1000:.2f}s（读提示词 {pre / n / 1000:.2f}s，{npr / n:.0f} token；"
          f"生成 {dec / n / 1000:.2f}s，{ngen / n:.0f} token）")


if __name__ == "__main__":
    main()
