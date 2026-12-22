#!/usr/bin/env python3
"""按住说话松手时，能不能直接用“停顿时提前识别”的结果（R29 提速，D-002H 第 1 项）。

按住说话（D-001H）松手 = 用户明确说完。现在的流程：松手 → 补录 0.25 秒 → 停止收音 → 说话检测把最后半句整段交出 →
识别。如果用户说完最后一个字、停了半秒多才松手，提前那路（停顿 0.5 秒）其实已经把这句识别好了，
但正式那段比提前那段多了一截安静（到松手为止），逐个采样对不上（EarlyCut 的规则），提前识别的结果白算、再识别一次。

这个脚本量：同一句真人录音，提前那段 = 正式补录规则截出的音频（到提前切句点 + 校准终点差）；松手那段 = 同一起点、
一直到松手 + 0.25 秒（中间只有安静）。看两段识别结果是否一字不差、松手那段识别要多久（= 能省下的时间）。
松手时刻取提前切句之后 0.05 / 0.2 / 0.4 秒（再晚正式那路自己就切了，走原来的路）。

用法：python3 tests/speech_e2e/ptt_release_bench.py --data <目录，内有 <语言>/manifest.jsonl 和 wav/> --models <含
      silero_vad.onnx 和 sherpa-onnx-sense-voice-* 的目录> [--langs zh,en] [--n 150] [--early 0.5] [--silence 1.0] [--tail 0.25]
需要 sherpa-onnx（pip，2.x）和 numpy。数据和模型来自 release speech-e2e / k2-fsa。
"""
import argparse
import json
import random
import sys
import time
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
from early_asr_bench import PRE, SR, WIN, read_wav, segments, vad  # noqa: E402

import sherpa_onnx  # noqa: E402

RELEASE_AFTER_EARLY = (0.05, 0.2, 0.4)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True)
    ap.add_argument("--models", required=True)
    ap.add_argument("--langs", default="zh,en")
    ap.add_argument("--n", type=int, default=150)
    ap.add_argument("--early", type=float, default=0.5)
    ap.add_argument("--silence", type=float, default=1.0)
    ap.add_argument("--tail", type=float, default=0.25, help="松手后补录秒数（App PTT_TAIL_MS）")
    ap.add_argument("--threads", type=int, default=2)
    ap.add_argument("--out", default="", help="逐条结果 jsonl")
    a = ap.parse_args()

    sv = next(Path(a.models).glob("sherpa-onnx-sense-voice-*"))
    rec = sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(sv / "model.int8.onnx"), tokens=str(sv / "tokens.txt"), num_threads=a.threads, use_itn=True)

    def asr(x):
        s = rec.create_stream()
        s.accept_waveform(SR, x)
        t0 = time.perf_counter()
        rec.decode_stream(s)
        return s.result.text.strip(), time.perf_counter() - t0

    fo = open(a.out, "w", encoding="utf-8") if a.out else None
    for lang in a.langs.split(","):
        d = Path(a.data) / lang
        man = [json.loads(l) for l in open(d / "manifest.jsonl", encoding="utf-8")]
        man = [m for m in man if m.get("corpus") != "synth" and 2.0 <= m.get("dur", 0) <= 9.0 and (d / m["wav"]).exists()]
        random.Random(11).shuffle(man)
        man = man[:a.n]
        vmain, vearly = vad(a.models, a.silence), vad(a.models, a.early)
        stat = {r: dict(n=0, same=0, t_final=[], t_early=[], extra=[], diff=[]) for r in RELEASE_AFTER_EARLY}
        shift = 0
        skipped = 0
        for k, m in enumerate(man):
            x = read_wav(d / m["wav"])
            noise = (np.random.default_rng(k).standard_normal(SR * 3) * 1e-4).astype(np.float32)
            stream = np.concatenate([noise[:SR // 2], x, noise])
            main = segments(vmain, stream)
            ear = segments(vearly, stream)
            # 只看“一句话、提前那路和正式那路都只切一段”的情况（句中长停顿的交给 EarlyCut 的链式规则，这里不重复量）
            if len(main) != 1 or len(ear) != 1 or main[0][0] != ear[0][0]:
                skipped += 1
                continue
            st, seg_m, at_m = main[0]
            es, seg_e, at_e = ear[0]
            # 自校准终点差（App EarlyCut.shift）：正式终点 − 提前终点
            d_end = (st + len(seg_m)) - (es + len(seg_e))
            if 0 <= d_end <= SR // 10:
                shift = d_end
            frm = max(st - PRE, 0)
            early_audio = stream[frm:es + len(seg_e) + shift]
            text_e, t_e = asr(early_audio)
            for r in RELEASE_AFTER_EARLY:
                stop = at_e + int((r + a.tail) * SR)
                if stop >= at_m:  # 松手太晚，正式那路已经切了：走原来的路，不算
                    continue
                final_audio = stream[frm:stop]
                text_f, t_f = asr(final_audio)
                s = stat[r]
                s["n"] += 1
                s["t_final"].append(t_f)
                s["t_early"].append(t_e)
                s["extra"].append((len(final_audio) - len(early_audio)) / SR)
                if text_f == text_e:
                    s["same"] += 1
                else:
                    s["diff"].append((m["id"], text_e, text_f))
                if fo:
                    fo.write(json.dumps(dict(lang=lang, id=m["id"], release=r, same=text_f == text_e, early=text_e, final=text_f,
                                             t_final_ms=round(t_f * 1000), extra_s=round(s["extra"][-1], 3)), ensure_ascii=False) + "\n")
            if (k + 1) % 25 == 0:
                print(f"  {lang} {k + 1}/{len(man)}", flush=True)
        print(f"\n## {lang}：{len(man) - skipped} 句真人录音（跳过 {skipped} 句被切成多段的），提前判断 {a.early} 秒，正式 {a.silence} 秒，松手补录 {a.tail} 秒，校准终点差 {shift} 采样")
        print("| 松手时刻（提前切句后） | 句数 | 松手段和提前段识别一字不差 | 松手段多出的安静 | 松手段识别耗时（本机，= 能省的） | 提前段识别耗时 |")
        print("| --- | --- | --- | --- | --- | --- |")
        for r in RELEASE_AFTER_EARLY:
            s = stat[r]
            if not s["n"]:
                continue
            print(f"| +{r} 秒 | {s['n']} | {s['same']}/{s['n']}（{s['same'] / s['n']:.1%}） | {np.mean(s['extra']):.2f} 秒 "
                  f"| {np.mean(s['t_final']) * 1000:.0f} ms | {np.mean(s['t_early']) * 1000:.0f} ms |")
        diffs = [x for r in RELEASE_AFTER_EARLY for x in stat[r]["diff"]]
        if diffs:
            print("\n不一样的例子（id ｜ 提前段 ｜ 松手段）：")
            for i, (mid, te, tf) in enumerate(diffs[:12]):
                print(f"- {mid} ｜ {te} ｜ {tf}")
    if fo:
        fo.close()


if __name__ == "__main__":
    main()
