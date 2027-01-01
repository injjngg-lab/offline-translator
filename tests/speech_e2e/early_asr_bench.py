#!/usr/bin/env python3
"""“停顿时提前识别”的离线实测（R29 提速，D-006 第 14 项）。

App 现在要等说话检测连续听到 [silence]（默认 1.0 秒）安静才切出一句话，然后才开始识别。想法：同一路录音再喂给第二个
说话检测（停顿判断短一些，比如 0.5 秒），它先切出来时就在后台先识别这一段；等正式的那段切出来，如果两段是“同一句话”
（起点相同、正式那段里只有这一段话、后面只多了安静），就直接用提前识别好的结果，省掉识别耗时（最多省 silence−early 秒的等待）。
用户继续说话（停顿在 early～silence 之间）时提前识别的结果作废，只多花了一次识别的电。

这个脚本在真人录音上量三件事：
  1. 正式切出的句子里，有多少能直接用提前识别的结果（命中率）；
  2. 提前识别的结果和正式识别的结果是否一字不差（不一样的话准确率会变，必须接近 100%）；
  3. 作废的提前识别有多少（白算的比例）。
模拟方式：每条测试流 = 录音 A + 句中停顿 g + 录音 B + 2 秒安静，g 轮流取 0.3/0.6/0.8/1.5 秒（0.6、0.8 是“提前切了但其实还没说完”的情况）。
说话检测、往前补 1 秒录音（PreRoll）、识别模型都按 App 的参数（Silero，阈值 0.5，窗口 512，最短 0.25 秒；SenseVoice int8）。

用法：python3 tests/speech_e2e/early_asr_bench.py --data <目录，内有 <语言>/manifest.jsonl 和 wav/> --models <含 silero_vad.onnx
      和 sherpa-onnx-sense-voice-* 的目录> [--langs zh] [--n 120] [--early 0.4,0.5,0.6] [--silence 1.0] [--mt-ms 260,700,1200]
--early 是提前那路的停顿判断秒数（App 里 = 正式停顿 − EARLY_ASR_LEAD_SECONDS，不短于 0.4 秒），提前量 = silence − early。
--mt-ms 给几档翻译耗时（短/中/长句，本机 mt_cli 量），就按“命中时识别 + 翻译在停顿里已经做掉的部分 = min(识别 + 翻译, 实际提前量)”
算每档平均每句省下多少（D-006 起连翻译也提前做；只算识别的那列是 D-005 的口径）。
需要 sherpa-onnx（pip，2.x）和 numpy。数据和模型来自 release speech-e2e / k2-fsa（见 auto-lid 的 lid_bench.py 说明）。
"""
import argparse
import json
import random
import time
import wave
from pathlib import Path

import numpy as np
import sherpa_onnx

SR = 16000
WIN = 512
PRE = SR  # PRE_ROLL_SAMPLES
GAPS = (0.3, 0.6, 0.8, 1.5)


def read_wav(p):
    with wave.open(str(p)) as w:
        assert w.getframerate() == SR and w.getnchannels() == 1, p
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768
    return x


def vad(models, silence):
    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = str(Path(models) / "silero_vad.onnx")
    cfg.silero_vad.threshold = 0.5
    cfg.silero_vad.min_silence_duration = silence
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.max_speech_duration = 25
    cfg.silero_vad.window_size = WIN
    cfg.sample_rate = SR
    cfg.num_threads = 1
    return sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=60)


def segments(v, stream):
    """逐窗喂录音，返回 [(起点采样, 采样, 切出时刻采样)]（和 App 的收音循环一样：每喂一窗就取已切好的段）"""
    v.reset()
    out = []
    for i in range(0, len(stream) - WIN + 1, WIN):
        v.accept_waveform(stream[i:i + WIN])
        while not v.empty():
            f = v.front
            out.append((int(f.start), np.array(f.samples, dtype=np.float32), i + WIN))
            v.pop()
    return out


def with_preroll(stream, start, seg, prev_end):
    """App 的 PreRoll.extend：往前补最多 1 秒，不补到上一段里（段长 < 0.4 秒不补）"""
    if len(seg) < SR * 2 // 5:
        return seg
    frm = max(prev_end, start - PRE, 0)
    return np.concatenate([stream[frm:start], seg]) if frm < start else seg


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True)
    ap.add_argument("--models", required=True)
    ap.add_argument("--langs", default="zh")
    ap.add_argument("--n", type=int, default=120, help="每种语言多少条测试流")
    ap.add_argument("--early", default="0.4,0.5,0.6")
    ap.add_argument("--chain", action="store_true", help="候选音频从本句第一段提前段起点截起（D-009 App 做法）")
    ap.add_argument("--silence", type=float, default=1.0)
    ap.add_argument("--threads", type=int, default=2)
    ap.add_argument("--no-asr", dest="asr", action="store_false", help="只看说话检测（命中率、白算），不跑识别")
    ap.add_argument("--mt-ms", default="", help="逗号分隔的翻译耗时（毫秒），算连翻译也提前时每句平均省多少")
    ap.add_argument("--debug", action="store_true", help="打印每句的终点差和切出时刻差")
    a = ap.parse_args()
    sv = next(Path(a.models).glob("sherpa-onnx-sense-voice-*"))
    rec = None if not a.asr else sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(sv / "model.int8.onnx"), tokens=str(sv / "tokens.txt"), num_threads=a.threads, use_itn=True)
    cache = {}

    def asr(x, lang):
        k = (lang, x.tobytes())
        if k not in cache:
            s = rec.create_stream()
            s.accept_waveform(SR, x)
            t0 = time.perf_counter()
            rec.decode_stream(s)
            cache[k] = (s.result.text.strip(), time.perf_counter() - t0)
        return cache[k]

    early_list = [float(e) for e in a.early.split(",")]
    mt_list = [float(x) / 1000 for x in a.mt_ms.split(",") if x.strip()]
    rows = []
    for lang in a.langs.split(","):
        d = Path(a.data) / lang
        man = [json.loads(l) for l in open(d / "manifest.jsonl", encoding="utf-8")]
        man = [m for m in man if m.get("corpus") != "synth" and 2.0 <= m.get("dur", 0) <= 9.0 and (d / m["wav"]).exists()]
        rng = random.Random(7)
        rng.shuffle(man)
        pairs = [(man[2 * i], man[2 * i + 1]) for i in range(min(a.n, len(man) // 2))]
        vmain = vad(a.models, a.silence)
        vearly = {e: vad(a.models, e) for e in early_list}
        stat = {e: dict(final=0, hit=0, same=0, early=0, wasted=0, saved=[], lead=[], asr_hit=[], asr_main=[]) for e in early_list}
        for k, (m1, m2) in enumerate(pairs):
            g = GAPS[k % len(GAPS)]
            noise = (np.random.default_rng(k).standard_normal(int(SR * 3)) * 1e-4).astype(np.float32)
            x1, x2 = read_wav(d / m1["wav"]), read_wav(d / m2["wav"])
            stream = np.concatenate([noise[:SR // 2], x1, noise[:int(SR * g)], x2, noise[:SR * 2]])
            main = segments(vmain, stream)
            prev = 0
            main_full = []
            for st, seg, at in main:
                main_full.append((st, with_preroll(stream, st, seg, prev), at, len(seg)))
                prev = st + len(seg)
            for e in early_list:
                ear = segments(vearly[e], stream)
                s = stat[e]
                s["early"] += len(ear)
                used = set()
                # App 的做法：提前切出时，按“正式那路”的补录规则（上一段正式句子的终点）从完整录音里截出候选音频，
                # 终点按提前那路的终点 + END_SHIFT；正式切出时候选音频和正式音频逐个采样完全一样才用（识别结果因此必然一样）。
                cands = []
                shift = s.setdefault("shift", 0)
                for i, (es, seg, eat) in enumerate(ear):
                    prev_main = max([st + len(sg) for st, sg, at in main if at <= eat and st + len(sg) <= es] or [0])
                    # D-009：--chain 时候选音频从“正式那路上次切句以来第一段提前段”的起点截起（句中停顿 0.5～1.0 秒时，
                    # 提前那路会切成两段，正式那路是一整段；只截最后一段永远对不上）。正式那路最近一次切句的时刻按 at ≤ eat 算。
                    cs = es
                    if a.chain:
                        last_cut = max([at for st, sg, at in main if at <= eat] or [-1])
                        cs = min([es2 for es2, sg2, eat2 in ear[:i + 1] if eat2 > last_cut and es2 >= prev_main] or [es])
                    n_all = es + len(seg) - cs
                    frm = max(prev_main, cs - PRE, 0) if n_all >= SR * 2 // 5 else cs
                    cands.append((stream[frm:es + len(seg) + shift], eat, cs, n_all))
                for st, full, at, n in main_full:
                    s["final"] += 1
                    # 自校准（App 同样做）：正式那段和提前那段起点相同、终点只差一点点时，记下终点差，下一句起按它截候选音频。
                    # 实测这个差和提前判断的秒数有关（0.5 秒时 192 个采样），不同版本的说话检测也可能不同，所以不写死
                    for c, eat, es, en in cands:
                        if es == st and eat < at and 0 <= st + n - (es + en) <= SR // 10:
                            s["shift_seen"] = st + n - (es + en)
                    text_main, t_main = asr(full, lang) if a.asr else ("", 0.0)
                    s["asr_main"].append(t_main)
                    for j, (c, eat, _, _) in enumerate(cands):
                        if eat < at and len(c) == len(full) and np.array_equal(c, full):
                            used.add(j)
                            s["hit"] += 1
                            s["same"] += 1
                            s["saved"].append(min(t_main, (at - eat) / SR))
                            s["lead"].append((at - eat) / SR)
                            s["asr_hit"].append(t_main)
                            break
                    else:
                        if a.debug:
                            near = [(len(full) - len(c)) / SR for c, eat, _, _ in cands if eat < at]
                            print(f"    dbg 没对上 g={g} 正式长 {len(full) / SR:.2f}s 候选长差 {near}")
                s["wasted"] += len(cands) - len(used)
                if "shift_seen" in s:
                    s["shift"] = s["shift_seen"]
            if (k + 1) % 20 == 0:
                print(f"  {lang} {k + 1}/{len(pairs)}", flush=True)
        print(f"\n## {lang}：{len(pairs)} 条测试流（每条两句真人录音，句中停顿 {'/'.join(map(str, GAPS))} 秒轮流），正式停顿判断 {a.silence} 秒")
        mt_head = "".join(f" 连翻译（{x * 1000:.0f} ms）每句平均省 |" for x in mt_list)
        print("| 提前判断（提前量） | 正式句数 | 能用提前识别 | 结果一字不差 | 提前识别作废（白算） | 每句白算几次 | 命中时实际提前量 | 只算识别每句平均省 |"
              + mt_head + " 正式识别平均耗时（本机） | 校准出的终点差（采样） |")
        print("| --- " * (10 + len(mt_list)) + "|")
        for e in early_list:
            s = stat[e]
            fin = max(1, s["final"])
            # 每句平均省 = 命中句省下的总和 / 全部正式句（没命中的句子省 0）
            sv_ = sum(s["saved"]) / fin
            mt_cols = "".join(f" {sum(min(t + x, ld) for t, ld in zip(s['asr_hit'], s['lead'])) / fin * 1000:.0f} ms |" for x in mt_list)
            ld_ = np.mean(s["lead"]) if s["lead"] else 0
            print(f"| {e} 秒（{a.silence - e:.1f}） | {s['final']} | {s['hit']}（{s['hit'] / fin:.0%}） | {s['same']}/{s['hit']}（{s['same'] / max(1, s['hit']):.1%}） "
                  f"| {s['wasted']}/{s['early']}（{s['wasted'] / max(1, s['early']):.0%}） | {s['wasted'] / fin:.2f} | {ld_ * 1000:.0f} ms | {sv_ * 1000:.0f} ms |"
                  f"{mt_cols} {np.mean(s['asr_main']) * 1000:.0f} ms | {s.get('shift', 0)} |")
    if rows:
        print("\n提前识别和正式识别不一样的例子（语言、提前判断、句中停顿、正式、提前）：")
        for r in rows:
            print("- " + " ｜ ".join(map(str, r)))


if __name__ == "__main__":
    main()
