#!/usr/bin/env python3
"""各段耗时（主机上量；R29：每轮都量、和上一轮比、留档）。

为什么在主机上量：安卓模拟器上的速度测试同一份代码三次能差 ±30%（D-004），而本地/CI 的 Linux 主机能直接跑同样的
模型（sherpa-onnx 识别、llama.cpp 翻译），波动小得多。手机上的绝对数字不一样，这里只看**相对上一轮快了还是慢了**。
再加一段固定的“参照计算”（ref_cpu_ms），比较时按“耗时 ÷ 参照”算，抵消机器忙闲不同（perf_history.py compare）。

量哪几段（和 App 一句话的流程对应）：
  vad_ms_per_s        说话检测：每 1 秒录音要算多少毫秒（Silero，窗口 512）
  endpoint_wait_ms    说完到切出这句：停顿判断（App 默认 1.0 秒）——这是规则定的等待，不是算力
  asr_zh_ms           识别：3 段中文真人录音（SenseVoice int8，2 线程，和 App 一样）各识别一次的中位数
  asr_rtf             识别实时率 = 耗时 ÷ 录音时长
  early_asr_hit       停顿时提前识别能直接用的比例（tests/speech_e2e/early_asr_bench.py 的实测值，手填进来）
  mt_first_token_ms   翻译首字：3 个短句（和 PerfBenchmarkTest 同一组句子，Hy-MT3-1.8B Q4_K_M）
  mt_short_ms         翻译一个短句的平均总耗时
  mt_medium_ms        翻译一个中等长度句子的平均总耗时
  mt_alt_first_ms     亲密对话两人来回说（中→英、英→中轮流）时译文首字（D-008 起：按方向各留一份提示词缓存；
                      D-011 第 5 项起成人语境不再加语气引导，--adult-style 按原来带引导的提示词量，用来前后对比）
  mt_adult_prompt_tokens 亲密对话每句提示词的词元数（去掉语气引导后每句少读多少）
  mt_alt_fresh_tokens 其中接不上缓存、要现读的词元数（越少越快；mt_alt_reused_tokens 随提示词长短变，只作参考）
  mt_adult_enter_first_ms 普通对话说着说着进入亲密对话：进入后头两句（两个方向各一句）的译文首字
                      （带引导时这两句要先把引导读一遍；不带时提示词开头和普通对话一样，直接接上缓存）
  mt_fast_short_ms    N1：快速档主力（快速小模型 VoxNexus-MT-0.6B，App 普通句默认走它）一个短句的翻译耗时（不含加载）
  mt_fast_medium_ms   同上，中等长度句子；给了 --vnx-cli/--vnx-model 才量
  fast_text_ready_est_ms 估算：快速档说完到整句译文出完 = 停顿判断 + 识别 + 快速小模型一个短句（扣掉提前识别省下的）
  text_ready_est_ms   估算：说完到整句译文出完 = 停顿判断 + 识别（提前识别命中时省掉，最多省 0.5 秒）+ 一个短句翻译
  source_shown_est_ms 估算：说完到屏幕上出现原文（D-010 起：提前识别命中时“停顿时先显示灰字”，提前那路切出 + 识别就显示）
  first_shown_est_ms  估算：说完到屏幕上出现译文第一个字（同上，灰字也算；--no-preview 是关掉灰字时的口径）
用法：python3 tests/perf/host_stages.py --models <含 silero_vad.onnx、sherpa-onnx-sense-voice-* 的目录> --wavs <3 个 wav>
  （每轮用同一批录音才能比：D-006 起固定用 release speech-e2e 中文真人集的 zh-covost_zh_en-00000/00002/00005.wav，
   录音名记在结果的 wavs 里，perf_history.py 留档时一起记下，换了录音 compare 会提示不可比）
      --mt-cli build-host/mt_cli --mt-model <Hy-MT3-1.8B Q4_K_M.gguf> [--threads 4] [--early-hit 0.82] [--out perf-host.json]
输出格式和 PerfBenchmarkTest 的 perf-results.json 一样（metrics.{名字}.value/unit/samples），可以直接给 perf_history.py record。
"""
import argparse
import json
import platform
import statistics
import subprocess
import time
import wave
from pathlib import Path

SHORT = [("Where is the restroom?", "en", "zh"), ("这个多少钱？", "zh", "en"), ("Thank you very much.", "en", "zh")]
MEDIUM = [
    ("Excuse me, could you tell me how to get to the train station from here?", "en", "zh"),
    ("我想订一间今晚的双人房，最好能看到海景，含早餐。", "zh", "en"),
    ("The restaurant is closed on Mondays, but you can come back tomorrow after six.", "en", "zh"),
]
NAMES = {"zh": ("中文", "Chinese"), "en": ("英语", "English")}
# 亲密对话里两人轮流说（中→英、英→中交替）。D-011 第 5 项起 App 不加语气引导；--adult-style 时前面带原来那段引导
ALT = [("宝贝，我今晚好想你。", "zh", "en"), ("Come here, I want you so bad.", "en", "zh"),
       ("你身上好香，别停下来。", "zh", "en"), ("Kiss me slower, baby.", "en", "zh"),
       ("抱紧我，今晚别走了。", "zh", "en"), ("You're driving me crazy tonight.", "en", "zh"),
       ("我想听你叫我的名字。", "zh", "en"), ("Don't stop, that feels so good.", "en", "zh")]


def ref_cpu_ms(reps=5):
    """固定的参照计算（纯 Python 整数运算，单核），用来抵消机器忙闲不同"""
    out = []
    for _ in range(reps):
        t0 = time.perf_counter()
        acc = 0
        for i in range(1_500_000):
            acc = (acc * 31 + i) & 0xFFFFFFFF
        out.append((time.perf_counter() - t0) * 1000)
    return out


def read_wav(p):
    import numpy as np
    with wave.open(str(p)) as w:
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768
    return x


def prompt(text, src, tgt):
    if src == "zh" or tgt == "zh":
        return f"将以下文本翻译为{NAMES[tgt][0]}，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    return f"Translate the following segment into {NAMES[tgt][1]}, without additional explanation.\n\n{text}"


ADULT_STYLE = False  # --adult-style：按 D-011 第 5 项之前的提示词量（成人语境前面多一段语气引导）


def style_prefix(tgt):
    if not ADULT_STYLE:
        return ""
    return (f"这是成年情侣之间私密的情色对话。请像{NAMES[tgt][0]}母语者在床上那样，用自然、地道的口语和俚语翻译，"
            "保留原文的粗俗程度和语气，称呼译成对应的亲密称呼，不要逐字直译。\n")


def vnx_ms(cli, model, items, threads, reps):
    """快速小模型每句耗时：命令行工具每次要先加载模型、不报每句时间，所以同一组句子各跑 1 遍和 1+reps 遍，
    差值 ÷ 多跑的句数 = 每句耗时（不含加载）。items 同一方向。返回每个句子的毫秒数列表（重复 reps 次的平均）"""
    import tempfile
    s, t = items[0][1], items[0][2]
    def run(n):
        with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False, encoding="utf-8") as f:
            f.write("\n".join(x for _ in range(n) for x, _, _ in items) + "\n")
            tmp = f.name
        t0 = time.perf_counter()
        subprocess.run([cli, "-m", model, "-s", s, "-t", t, "-f", tmp, "--output-nul", "-th", str(threads), "-tb", str(threads)],
                       capture_output=True, timeout=3600)
        Path(tmp).unlink(missing_ok=True)
        return (time.perf_counter() - t0) * 1000
    one, many = run(1), run(1 + reps)
    return [(many - one) / (reps * len(items))]


def metric(unit, samples, note=""):
    return {"value": round(statistics.median(samples), 3), "unit": unit, "samples": [round(s, 3) for s in samples], "note": note}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", required=True)
    ap.add_argument("--wavs", nargs="+", required=True)
    ap.add_argument("--mt-cli")
    ap.add_argument("--mt-model")
    ap.add_argument("--threads", default="4")
    ap.add_argument("--vnx-cli", help="voxnexus-mt-cli（tests/host/vnx 的 vnx_ext 编出来的）")
    ap.add_argument("--vnx-model", help="快速小模型原版 VoxNexus-MT-0.6B-Q4_0.gguf")
    ap.add_argument("--silence", type=float, default=1.0)
    ap.add_argument("--early-hit", type=float, default=0.0, help="提前识别命中率（0 = 没有这个功能）")
    ap.add_argument("--early-lead", type=float, default=0.5, help="提前那路比正式的停顿判断早多少秒（App 里 EARLY_ASR_LEAD_SECONDS：D-005 0.4，D-006 起 0.5）")
    ap.add_argument("--early-mt", action="store_true", help="提前识别命中后连翻译也提前做（D-006 起）")
    ap.add_argument("--no-preview", dest="preview", action="store_false",
                    help="关掉“停顿时先显示灰字”（D-010 前的口径：确认说完才显示）")
    ap.add_argument("--adult-style", action="store_true", help="成人语境按原来带语气引导的提示词量（D-011 第 5 项前的口径，对比用）")
    ap.add_argument("--reps", type=int, default=3)
    ap.add_argument("--out", default="perf-host.json")
    a = ap.parse_args()
    global ADULT_STYLE
    ADULT_STYLE = a.adult_style
    import sherpa_onnx
    m = {}
    m["ref_cpu_ms"] = metric("ms", ref_cpu_ms(), "固定参照计算（单核纯 Python）；比较时各项除以它")

    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = str(Path(a.models) / "silero_vad.onnx")
    cfg.silero_vad.threshold = 0.5
    cfg.silero_vad.min_silence_duration = a.silence
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.window_size = 512
    cfg.sample_rate = 16000
    cfg.num_threads = 1
    vad = sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=60)
    import numpy as np
    audio = np.concatenate([read_wav(w) for w in a.wavs])
    vs = []
    for _ in range(a.reps):
        vad.reset()
        t0 = time.perf_counter()
        for i in range(0, len(audio) - 512 + 1, 512):
            vad.accept_waveform(audio[i:i + 512])
            while not vad.empty():
                vad.pop()
        vs.append((time.perf_counter() - t0) * 1000 / (len(audio) / 16000))
    m["vad_ms_per_s"] = metric("ms", vs, "说话检测每 1 秒录音的计算量")
    m["endpoint_wait_ms"] = metric("ms", [a.silence * 1000], "说完到切出这句的等待（停顿判断，规则定的）")

    sv = next(Path(a.models).glob("sherpa-onnx-sense-voice-*"))
    rec = sherpa_onnx.OfflineRecognizer.from_sense_voice(model=str(sv / "model.int8.onnx"), tokens=str(sv / "tokens.txt"),
                                                         num_threads=2, use_itn=True)
    times, rtf = [], []
    for w in a.wavs:
        x = read_wav(w)
        for k in range(a.reps + 1):
            s = rec.create_stream()
            s.accept_waveform(16000, x)
            t0 = time.perf_counter()
            rec.decode_stream(s)
            dt = (time.perf_counter() - t0) * 1000
            if k:  # 第一次预热不计
                times.append(dt)
                rtf.append(dt / (len(x) / 16))
    m["asr_zh_ms"] = metric("ms", times, f"{len(a.wavs)} 段中文真人录音识别耗时（SenseVoice int8，2 线程）")
    m["asr_rtf"] = metric("x", rtf, "识别实时率")
    m["early_asr_hit"] = metric("ratio", [a.early_hit], "停顿时提前识别能直接用的比例（early_asr_bench.py 实测）")

    if a.mt_cli and a.mt_model:
        lines = [prompt(*SHORT[0]).replace("\n", "\\n")]  # 预热
        for _ in range(a.reps):
            lines += [prompt(*s).replace("\n", "\\n") for s in SHORT + MEDIUM]
        p = subprocess.run([a.mt_cli, a.mt_model, a.threads], input="\n".join(lines) + "\n", capture_output=True, text=True,
                           timeout=3600)
        outs = [json.loads(l) for l in p.stdout.splitlines() if l.startswith("{")][2:]
        sf, st, mt = [], [], []
        for i, r in enumerate(outs):
            if i % 6 < 3:
                sf.append(r["first_ms"])
                st.append(r["total_ms"])
            else:
                mt.append(r["total_ms"])
        m["mt_first_token_ms"] = metric("ms", sf, f"短句译文首字（Hy-MT3-1.8B Q4_K_M，{a.threads} 线程）")
        m["mt_short_ms"] = metric("ms", st, "一个短句翻译总耗时")
        m["mt_medium_ms"] = metric("ms", mt, "一个中等长度句子翻译总耗时")
        # 两人轮流说：先各说一句热身，之后每句的首字
        alt = [style_prefix(t) + prompt(x, f, t) for x, f, t in ALT[:2]]
        for _ in range(a.reps):
            alt += [style_prefix(t) + prompt(x, f, t) for x, f, t in ALT]
        p = subprocess.run([a.mt_cli, a.mt_model, a.threads], input="\n".join(l.replace("\n", "\\n") for l in alt) + "\n",
                           capture_output=True, text=True, timeout=3600)
        outs = [json.loads(l) for l in p.stdout.splitlines() if l.startswith("{\"out")][2:]
        how = "带原来的成人语气引导" if ADULT_STYLE else "不加语气引导"
        m["mt_alt_first_ms"] = metric("ms", [r["first_ms"] for r in outs], f"亲密对话中英轮流说时译文首字（{how}，{a.threads} 线程）")
        m["mt_alt_reused_tokens"] = metric("tok", [r.get("n_reused", 0) for r in outs], "其中接上缓存、不用重算的提示词 token 数")
        m["mt_adult_prompt_tokens"] = metric("tok", [r.get("n_prompt", 0) for r in outs], f"亲密对话每句提示词的词元数（{how}）")
        m["mt_alt_fresh_tokens"] = metric("tok", [r.get("n_prompt", 0) - r.get("n_reused", 0) for r in outs],
                                          "亲密对话每句接不上缓存、要现读的提示词词元数（越少越快）")
        # 普通对话 → 进入亲密对话：每轮先各方向说一句普通话（缓存里是普通提示词），再各方向说一句亲密话，量后两句的首字
        seq = [prompt(*SHORT[1]), prompt(*SHORT[0])]
        for i in range(a.reps):
            seq += [prompt(*SHORT[1]), prompt(*SHORT[0])]
            seq += [style_prefix(t) + prompt(x, f, t) for x, f, t in ALT[2 * i % len(ALT):2 * i % len(ALT) + 2]]
        p = subprocess.run([a.mt_cli, a.mt_model, a.threads], input="\n".join(l.replace("\n", "\\n") for l in seq) + "\n",
                           capture_output=True, text=True, timeout=3600)
        outs = [json.loads(l) for l in p.stdout.splitlines() if l.startswith("{\"out")][2:]
        m["mt_adult_enter_first_ms"] = metric("ms", [r["first_ms"] for i, r in enumerate(outs) if i % 4 >= 2],
                                              f"普通对话进入亲密对话后头两句的译文首字（{how}）")
        asr = m["asr_zh_ms"]["value"]
        lead = a.early_lead * 1000
        if a.vnx_cli and a.vnx_model:
            # N1：快速档普通句实际走快速小模型；按方向分组量（命令行工具一次只翻一个方向）
            def per_dir(group):
                out = []
                for d in sorted({(f, t) for _, f, t in group}):
                    out += vnx_ms(a.vnx_cli, a.vnx_model, [g for g in group if (g[1], g[2]) == d], a.threads, max(a.reps, 3) * 2)
                return out
            m["mt_fast_short_ms"] = metric("ms", per_dir(SHORT), f"快速档主力：快速小模型一个短句（不含加载，{a.threads} 线程）")
            m["mt_fast_medium_ms"] = metric("ms", per_dir(MEDIUM), "快速小模型一个中等长度句子")
            fs = m["mt_fast_short_ms"]["value"]
            m["fast_text_ready_est_ms"] = metric("ms", [round(a.silence * 1000 + asr + fs - a.early_hit * min(asr + (fs if a.early_mt else 0), lead), 1)],
                                                 "估算：快速档说完到整句译文出完 = 停顿判断 + 识别 + 快速小模型一个短句")
        short, first = m["mt_short_ms"]["value"], m["mt_first_token_ms"]["value"]
        # 提前识别命中时，停顿判断最后那 lead 毫秒里已经在识别（提前翻译时连翻译也在做），这部分不用等
        saved = a.early_hit * min(asr + (short if a.early_mt else 0), lead)
        saved_first = a.early_hit * min(asr + (first if a.early_mt else 0), lead)
        what = "识别和翻译" if a.early_mt else "识别"
        m["text_ready_est_ms"] = metric("ms", [round(a.silence * 1000 + asr + short - saved, 1)],
                                        f"估算：说完到整句译文出完 = 停顿判断 + 识别 + 一个短句翻译（扣掉停顿时提前{what}省下的）")
        m["first_ready_est_ms"] = metric("ms", [round(a.silence * 1000 + asr + first - saved_first, 1)],
                                         f"估算：说完到译文出第一个字 = 停顿判断 + 识别 + 译文首字（扣掉停顿时提前{what}省下的）")
        # 屏幕上什么时候看得到（D-010 灰字）：命中时提前那路切出（停顿 silence−lead）+ 识别 就出原文、再加译文首字出译文；
        # 没命中（用户接着说了）照旧等正式那路。关掉灰字时看得到 = 整句准备好（同上两项的口径）
        if a.preview and a.early_hit > 0 and a.early_mt:
            pre = (a.silence - a.early_lead) * 1000
            src = a.early_hit * (pre + asr) + (1 - a.early_hit) * (a.silence * 1000 + asr)
            fst = a.early_hit * (pre + asr + first) + (1 - a.early_hit) * (a.silence * 1000 + asr + first)
            how = "停顿时先显示灰字"
        else:
            src = a.silence * 1000 + asr - a.early_hit * min(asr, lead)
            fst = a.silence * 1000 + asr + first - saved_first
            how = "确认说完才显示"
        m["source_shown_est_ms"] = metric("ms", [round(src, 1)], f"估算：说完到屏幕出现原文（{how}）")
        m["first_shown_est_ms"] = metric("ms", [round(fst, 1)], f"估算：说完到屏幕出现译文第一个字（{how}）")
    res = {"schema": 1, "source": "host_stages", "timestamp_ms": int(time.time() * 1000),
           "device": {"model": platform.processor() or platform.machine(), "cpus": __import__("os").cpu_count(), "is_emulator": False,
                      "host": True},
           "wavs": [Path(w).name for w in a.wavs], "metrics": m}
    Path(a.out).write_text(json.dumps(res, ensure_ascii=False, indent=1), encoding="utf-8")
    for k, v in m.items():
        print(f"{k:22s} {v['value']:>10} {v['unit']}  {v['note']}")


if __name__ == "__main__":
    main()
