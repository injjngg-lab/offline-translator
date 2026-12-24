"""实时字幕“没有内容的声音不出字幕”测评（用户 12-22：“喘息、尖叫、嚎叫这类没有内容的声音不出字幕，过滤掉，画面更干净，还能省下翻译时间”）。

把只有人声没有话的短片段（喘气、呻吟、尖叫、叹气、哭、笑、打哈欠、咳嗽……）前后各垫 1 秒静音，按 App 字幕同款流程走一遍：
  说话检测（CaptionEngine 双门槛，同 caption_bench.vad_segments_timed）→ 每段识别（同 caption_bench.Asr，标准档）
  → 去口头填充词（LiveCaption.dropFillers）→ 只有声音的整句滤掉（LiveCaption.isNoise）
最后还剩文字的就是“会出一行字幕、会送去翻译”的误报。逐类、逐语言报：
  检测触发率（说话检测认成有人说话的比例，决定要不要识别）、识别出文字率（滤之前）、误出字幕率（滤之后，越低越好）、误出的样子。

数据：OpenSLR 99 Deeply Nonverbal Vocalization（韩国众包、手机录、16 kHz，16 类约 800 条，许可 CC BY-NC-ND 4.0，只用于测试、
不进仓库；只取元数据里年龄 ≥18 的说话人）。下载：https://www.openslr.org/resources/99/NonverbalVocalization.tgz

用法：
  python3 tests/media_cap/nonverbal_bench.py --data <解开的 NonverbalVocalization 目录> --models <模型目录> --langs "en zh ja" \\
      --out res.jsonl --md report.md [--record <轮次>]
"""
import argparse
import json
import subprocess
import sys
from collections import defaultdict
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))
import caption_bench as cb  # noqa: E402
import live_caption as lc  # noqa: E402

SR = cb.SR
# 用户点名的（喘息、尖叫、嚎叫）和同类在前；咳嗽、喷嚏等日常杂声也测，看会不会误出字
LABELS = ["panting", "moaning", "screaming", "sighing", "crying", "laughing", "yawning",
          "coughing", "throat-clearing", "sneezing", "nose-blowing"]


def clips(data: Path, labels, limit=0):
    meta = json.loads((data / "Nonverbal_Vocalization.json").read_text(encoding="utf-8"))
    for lab in labels:
        k = 0
        for name, m in sorted(meta.get(lab, {}).items()):
            if limit and k >= limit:
                break
            if int(m.get("age", 0)) < 18:
                continue
            p = data / lab / name
            if p.exists():
                k += 1
                yield lab, p


def run(a):
    data, models = Path(a.data), Path(a.models)
    vad = str(models / "silero_vad.onnx")
    rows = []
    pad = np.zeros(SR, dtype=np.float32)
    items = list(clips(data, a.labels.split(), a.limit))
    for lang in a.langs.split():
        asr = cb.Asr(models, lang, "standard")
        for lab, p in items:
            x = np.concatenate([pad, cb.read_wav(p), pad])
            segs = cb.vad_segments_timed(x, vad)
            raw, shown = [], []
            for a0, a1, _ in segs:
                t, _ = asr(x[a0:a1])
                raw.append(t)
                f = lc.drop_fillers(t, lang)
                if f and not lc.is_noise(f, lang):
                    shown.append(f)
            rows.append(dict(lang=lang, label=lab, id=p.name, segs=len(segs), raw=" | ".join(r for r in raw if r),
                             shown=" | ".join(shown)))
        print(f"{lang}: {sum(1 for r in rows if r['lang'] == lang and r['shown'])} / {len(items)} 条误出字幕", flush=True)
    with open(a.out, "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    report(rows, a)


def report(rows, a):
    by = defaultdict(list)
    for r in rows:
        by[(r["lang"], r["label"])].append(r)
    langs = list(dict.fromkeys(r["lang"] for r in rows))
    out = ["# 实时字幕：没有内容的声音会不会出字幕", "",
           "数据 OpenSLR 99（只取成年说话人），流程同 App 字幕：说话检测 → 识别 → 去填充词 → isNoise。",
           "“检测”= 说话检测认成有人说话（会去识别）；“识别出字”= 滤之前有文字；“误出字幕”= 滤之后仍会出一行并送翻译（越低越好）。", ""]
    out.append("| 语言 | 声音 | 条数 | 检测 | 识别出字 | 误出字幕 |")
    out.append("|---|---|---|---|---|---|")
    tot = {}
    for lang in langs:
        n = d = rw = sh = 0
        for lab in a.labels.split():
            rs = by.get((lang, lab), [])
            if not rs:
                continue
            k = len(rs)
            kd = sum(1 for r in rs if r["segs"])
            kr = sum(1 for r in rs if r["raw"])
            ks = sum(1 for r in rs if r["shown"])
            n, d, rw, sh = n + k, d + kd, rw + kr, sh + ks
            out.append(f"| {lang} | {lab} | {k} | {kd / k:.0%} | {kr / k:.0%} | {ks / k:.0%} |")
        if n:
            out.append(f"| **{lang}** | **合计** | {n} | {d / n:.0%} | {rw / n:.0%} | **{sh / n:.0%}** |")
            tot[lang] = sh / n
    out += ["", "## 误出字幕的样子（每语言前 30 条）", ""]
    for lang in langs:
        bad = [r for r in rows if r["lang"] == lang and r["shown"]][:30]
        out.append(f"- {lang}：" + ("；".join(f"{r['label']}→“{r['shown']}”" for r in bad) or "无"))
    Path(a.md).write_text("\n".join(out) + "\n", encoding="utf-8")
    print("\n".join(out[:8 + len(out)]), flush=True)
    if a.record:
        res = {f"{r['lang']}/{r['label']}/{r['id']}": int(not r["shown"]) for r in rows}
        tmp = Path(a.out).with_suffix(".cases.json")
        tmp.write_text(json.dumps(res, ensure_ascii=False), encoding="utf-8")
        subprocess.run([sys.executable, str(ROOT / "tests/acceptance/case_history.py"), "record", "media-cap-nonverbal",
                        "--round", a.record, "--from", str(tmp)], check=False)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True)
    ap.add_argument("--models", required=True)
    ap.add_argument("--langs", default="en zh ja")
    ap.add_argument("--labels", default=" ".join(LABELS))
    ap.add_argument("--out", required=True)
    ap.add_argument("--md", required=True)
    ap.add_argument("--limit", type=int, default=0, help="每类最多几条（试跑用）")
    ap.add_argument("--record", default="")
    main_a = ap.parse_args()
    run(main_a)


if __name__ == "__main__":
    main()
