"""第一拨再扩充语言（土耳其/意大利/波斯/孟加拉/乌尔都）朗读候选快测（12-30）。

每种语言念同一批句子：FLEURS 原文（新闻百科句）+ OpenSubtitles 字幕对白（tests/mt_fleurs/subs_<语言>.jsonl），
记每句合成耗时 / 实时率，再用这门语言识别快测里最好的、本机有的识别模型听回来，算词 / 字错误率（听不听得清）。
回听模型本身有错，只能比同一语言里各朗读候选的高低，不能跨语言比。自然度另做盲听。

用法：python3 newlang_tts_wave1.py <朗读模型目录> <识别模型目录> <real 数据目录（含 <语言>/manifest.jsonl）> <输出目录> [--n 30]
"""
import argparse
import json
import random
import sys
import time
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent / "speech_e2e"))

# 朗读候选：sherpa-onnx 官方 tts-models 里直接能跑的（App 现有朗读引擎就能读）
ENGINES = {
    "supertonic3": dict(kind="sherpa", family="supertonic", langs=["tr", "it"], dir="sherpa-onnx-supertonic-3-tts-int8-2026-05-11"),
    # Piper（tr dfki/fahrettin、it paola/riccardo、fa amir/gyro/reza_ibrahim）和 mimic3 孟加拉语都靠 eSpeak 读音前端，
    # sherpa-onnx 2.x 去掉了内置 eSpeak，App 用的 2.0.4 念出来是空的（phoneme_codepoints is empty），不测（俄语那次同样的坑）。
    # MMS（Meta，按字母念，不要读音前端）：willwade/mms-tts-multilingual-models-onnx 的 sherpa 格式
    "mms-fas": dict(kind="sherpa", family="vits", langs=["fa"], dir="mms-fas", model="model.onnx"),
    "mms-ben": dict(kind="sherpa", family="vits", langs=["bn"], dir="mms-ben", model="model.onnx"),
    "mms-urd": dict(kind="sherpa", family="vits", langs=["ur"], dir="mms-urd-script_arabic", model="model.onnx"),
    "coqui-bn-female": dict(kind="sherpa", family="vits", langs=["bn"], dir="vits-coqui-bn-custom_female", model="model.onnx"),
}
# 回听用的识别模型（hims_asr 候选名，取各语言快测最好、本机有的）
LISTEN = {"tr": "tr-kulak-tdt", "it": "it-parakeet3", "fa": "fa-omni300", "bn": "bn-omni300", "ur": "ur-omni300"}


def sentences(lang, real, n):
    fl = [json.loads(x) for x in open(real / lang / "manifest.jsonl", encoding="utf-8")]
    fl = sorted({r["text"] for r in fl if r.get("corpus") == "fleurs"})
    sub = [json.loads(x)[lang] for x in open(HERE.parent / "mt_fleurs" / f"subs_{lang}.jsonl", encoding="utf-8")]
    rnd = random.Random(20261230)
    rnd.shuffle(fl)
    rnd.shuffle(sub)
    k = n // 2
    return [("fleurs", t) for t in fl[:k]] + [("subs", t) for t in sub[:n - k]]


def ed(a, b):
    d = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        p, d[0] = d[0], i
        for j, y in enumerate(b, 1):
            p, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, p + (x != y))
    return d[-1]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("tts_dir")
    ap.add_argument("asr_dir")
    ap.add_argument("real")
    ap.add_argument("out")
    ap.add_argument("--n", type=int, default=30)
    ap.add_argument("--threads", type=int, default=2)
    ap.add_argument("--langs", default="tr,it,fa,bn")
    a = ap.parse_args()
    import soundfile as sf
    import tts_compare
    import hims_asr
    M, out = Path(a.tts_dir), Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    rows = []
    for lang in a.langs.split(","):
        sents = sentences(lang, Path(a.real), a.n)
        c = hims_asr.C[LISTEN[lang]]
        rec = hims_asr.Rec(c, Path(a.asr_dir) / c["opts"].get("dir", c["key"]), lang)
        for name, spec in ENGINES.items():
            if lang not in spec["langs"] or not (M / spec["dir"]).exists():
                continue
            t0 = time.time()
            say = tts_compare._sherpa(M, spec, a.threads)
            load = time.time() - t0
            for k, (src, text) in enumerate(sents):
                t1 = time.time()
                wav, sr = say(text, lang)
                syn = time.time() - t1
                wav = np.asarray(wav, dtype=np.float32)
                dur = len(wav) / sr
                if k < 6:
                    sf.write(out / f"{lang}-{name}-{k}.wav", wav, sr)
                if sr != hims_asr.SR:
                    from math import gcd
                    from scipy.signal import resample_poly
                    g = gcd(int(sr), hims_asr.SR)
                    wav = resample_poly(wav, hims_asr.SR // g, int(sr) // g).astype(np.float32)
                hyp = rec.decode(wav)
                r, h = hims_asr.norm_text(text, lang), hims_asr.norm_text(hyp, lang)
                rw, hw = r.split(), h.split()
                rc, hc = r.replace(" ", ""), h.replace(" ", "")
                rows.append(dict(lang=lang, eng=name, src=src, text=text, hyp=hyp, we=ed(rw, hw), wn=len(rw), ce=ed(rc, hc), cn=len(rc),
                                 syn=round(syn, 3), dur=round(dur, 2), load=round(load, 2)))
            print(lang, name, "完成", flush=True)
    (out / "rows.jsonl").write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
    md = ["# 第一拨新语言朗读候选快测（回听错误率 + 速度）", "",
          f"每语 {a.n} 句（FLEURS 一半、字幕对白一半）。回听：{', '.join(f'{k}={v}' for k, v in LISTEN.items())}。"
          f"回听模型自己也有错，只比同一语言内高低。实时率 = 合成耗时 ÷ 音频时长（{a.threads} 线程）。", "",
          "| 语言 | 朗读候选 | 回听词错 | 回听字错 | FLEURS 词错 | 字幕对白词错 | 实时率 | 加载 s |", "|---|---|---|---|---|---|---|---|"]
    keys = sorted({(r["lang"], r["eng"]) for r in rows})
    for lang, eng in keys:
        rs = [r for r in rows if r["lang"] == lang and r["eng"] == eng]

        def w(sub):
            return f"{100 * sum(r['we'] for r in sub) / max(1, sum(r['wn'] for r in sub)):.1f}"
        md.append(f"| {lang} | {eng} | {w(rs)} | {100 * sum(r['ce'] for r in rs) / max(1, sum(r['cn'] for r in rs)):.1f} | "
                  f"{w([r for r in rs if r['src'] == 'fleurs'])} | {w([r for r in rs if r['src'] == 'subs'])} | "
                  f"{sum(r['syn'] for r in rs) / max(1e-9, sum(r['dur'] for r in rs)):.3f} | {rs[0]['load']} |")
    (out / "report.md").write_text("\n".join(md) + "\n", encoding="utf-8")
    print("\n".join(md))


if __name__ == "__main__":
    main()
