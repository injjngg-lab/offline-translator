#!/usr/bin/env python3
"""实时字幕量尺（R55，V0，D-002V）：按真实速度“播放”一条媒体录音，复刻 App 的切段/识别，记下每次字幕更新的时刻，
算延迟、准确率、改写率。用户 12-21：“重点是实时和准”。

两步：
  build  从整链路测试的真人对话集（release speech-e2e 的 conv-{lang}）拼“媒体流”：一条 60–90 秒，句间只停 0.15–0.9 秒
         （视频、播客里说话很密，不像面对面对话会停很久）；同一批语音再做两种条件：混背景音乐（noise-bank 的 music_tv，
         默认人声比音乐高 10 dB）、语音消息（Opus 16 kbps 压一遍）；歌曲另由 fetch_songs.py 准备。
         输出 <out>/<lang>/<scene>/<id>.wav + <out>/manifest.jsonl（每条带每句的起止时刻和参考文本）。
  run    对每条流跑几种做法（--variants），每种记下屏幕上每次文字变化 (时刻, 已定稿, 灰字)，再按参考算指标：
           now   现状：说话检测停顿 0.5 秒（App“停顿时先出灰字”那一路）切出一段才识别、出字；连续说不停就一直等（最长 25 秒）
           roll  V2 候选：说话中每 0.5 秒把还没定稿的录音重识别一次出灰字；没定稿的超过 6 秒就在最近 2 秒里最安静处切一刀定稿；
                 停顿 0.5 秒时定稿
           rollO10/rollO20  强制切后下一段从切点前 1/2 秒开始、按词去掉开头重复（SeamMerge.trimHead；只英越韩；12-23 量过字幕不接）
           rollK  到点时识别还没做完就在做完那一刻补这一拍（不干等下一个整拍；12-24 App 采用）；rollT3 = 灰字每 0.3 秒一拍（更闪、多算四成，不用）
           rollW10/rollW20/rollW30  在 roll 上加“回头改”：每次定稿时把最近 W 秒内定稿过的几段连同这段一起重识别、原地替换
                 （回答用户“20 秒够吗”：看 W 从 0 到 30 秒错误率降多少、改写率涨多少）
           rollLA / rollLAW20  灰字“两次一致才显示”（live_caption.GrayAgreement，同 App LiveCaption）：只显示连续两次
                 重识别开头相同的部分、显示过的不往回收——治跳字，代价是新字晚约一拍
         识别器只有一个“工人”：上一个识别没做完，新的灰字刷新就跳过（定稿任务排队），所以算出来的延迟包含排队。
         识别耗时用本机实测（云端 4 核 x86，手机大核单线程速度不同，真机看 App“显示每句耗时”）。
  report 汇总成 Markdown + JSON，逐条结果写进 tests/acceptance/history（case_history.py record）。

指标（每种语言 × 场景 × 做法）：
  出字延迟    参考里每个字/词（按所在句的起止时刻均匀摊开估它被说出的时刻）第一次正确出现在屏幕上（灰字也算）距它被说出多久；
              只统计最后定稿时也对的字。中位 / 九成。
  定稿延迟    每句最后一个对的字定稿的时刻距这句说完多久（翻译要等定稿，译文延迟 ≈ 定稿延迟 + 翻译耗时）。中位 / 九成。
  错误率      最终定稿文字 vs 参考（去标点；中日泰老按字，其余按词）。老挝语标准档用泰语模型，打分前按字母换写成老挝文。
  改写率      屏幕文字每次变化被改掉的字数之和 ÷ 最终字数（越小越不闪）。
  实时率      识别总耗时 ÷ 录音时长。

用法（CI：.github/workflows/media-cap.yml）：
  python3 tests/media_cap/caption_bench.py build --data data --noise noise --songs songs --langs "en zh" --out mc
  python3 tests/media_cap/caption_bench.py run --mc mc --models models --lang en --out res-en.jsonl
  python3 tests/media_cap/caption_bench.py report res-*.jsonl --md report.md --json summary.json
"""
import argparse
import os
import difflib
import json
import math
import random
import re
import subprocess
import sys
import time
import unicodedata
import wave
from collections import defaultdict
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
sys.path.insert(0, str(HERE.parent / "speech_e2e"))
import app_chain as ac  # noqa: E402
from seam_merge import trim_head  # noqa: E402
sys.path.insert(0, str(HERE))
from live_caption import GrayAgreement  # noqa: E402

SR = 16000
SEAM_LANGS = {"en", "vi", "ko"}   # 强制切时带重叠录音、按词去重（SeamMerge 只支持按空格分词的语言）
CHAR_LANGS = {"zh", "ja", "ko", "th", "lo"}   # 按字算（同 e2e_bench / hims_asr；韩语按词会被空格写法拖高）
GAPS = (0.15, 0.3, 0.45, 0.6, 0.9)
VARIANTS = ("now", "roll", "rollLA", "rollW10", "rollW20", "rollW30", "rollLAW20")
CAPTION_VAD = "0.5"     # App CaptionEngine 的 Silero 门槛（"高/低" = 双门槛；环境变量 CAPTION_VAD 可改，做对比）
EARLY_SILENCE = 0.5     # App EarlyCut：停顿 0.5 秒先出灰字
TICK = 0.5              # roll：灰字刷新间隔
FRAME_S = 0.032          # App 每 512 个采样（32 毫秒）看一次要不要刷新灰字
CUT_SEC = 6.0           # roll：没定稿的录音最长多少秒就强制切
CUT_SEARCH = 2.0        # roll：在最近几秒里找最安静处切
DETECT_DELAY = 0.3      # 说话检测发现“开始说话”要的时间


# ---------------------------------------------------------------- 小工具
def read_wav(p):
    with wave.open(str(p)) as w:
        assert w.getframerate() == SR and w.getnchannels() == 1, p
        return np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768


def write_wav(p, x):
    p.parent.mkdir(parents=True, exist_ok=True)
    y = np.clip(x, -1, 1)
    with wave.open(str(p), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes((y * 32767).astype(np.int16).tobytes())


_TH2LO = None


def units(text, lang):
    """打分单位：去标点，中日泰老按字，其余按词。老挝语识别结果是泰文时先换写成老挝文（同 e2e_bench.norm_tokens）"""
    global _TH2LO
    s = text or ""
    if lang == "lo" and re.search(r"[\u0e00-\u0e7f]", s):
        if _TH2LO is None:
            sys.path.insert(0, str(ROOT / "tests/bench"))
            from th2lo import th2lo as f  # noqa
            _TH2LO = f
        s = _TH2LO(s)
    s = unicodedata.normalize("NFKC", s).lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    s = re.sub(r"\s+", " ", s).strip()
    return list(s.replace(" ", "")) if lang in CHAR_LANGS else s.split()


def edit_distance(a, b):
    prev = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i] + [0] * len(b)
        for j, y in enumerate(b, 1):
            cur[j] = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (x != y))
        prev = cur
    return prev[-1]


def pct(v, q):
    return round(float(np.percentile(v, q)), 3) if len(v) else None


# ---------------------------------------------------------------- build：拼媒体流
def conv_rows(data: Path, lang):
    d = data / f"conv-{lang}" / lang
    m = d / "manifest.jsonl"
    if not m.exists():
        return [], d
    rows = [json.loads(x) for x in open(m, encoding="utf-8")]
    seen, out = set(), []
    for r in rows:
        t = (r.get("text") or "").strip()
        k = (r.get("dlg"), t)
        if not t or k in seen or not (0.6 <= float(r.get("dur", 0)) <= 25):
            continue
        seen.add(k)
        out.append(r)
    if out and all(r.get("dlg") and r.get("t0") is not None for r in out):
        out.sort(key=lambda r: (str(r["dlg"]), float(r["t0"])))
    return out, d


def pack_mixed(rows, d: Path, n_streams, stream_sec, seed):
    """各来源（corpus）平分条数各自拼流：避免 10 条流全来自排在最前面的同一个视频/来源（老挝语 YODAS 字幕对齐松，
    全拼它会让错误率失真），报告里也能按来源分开看"""
    by = defaultdict(list)
    for r in rows:
        by[str(r.get("corpus", ""))].append(r)
    keys = sorted(by)
    per = max(1, -(-n_streams // max(1, len(keys))))
    out = []
    for ci, c in enumerate(keys):
        for sid, x, utts, corp in pack_streams(by[c], d, per, stream_sec, f"{seed}-{c}"):
            out.append((f"{sid}c{ci}" if len(keys) > 1 else sid, x, utts, corp))
    return out[:max(n_streams, len(keys))]


def pack_streams(rows, d: Path, n_streams, stream_sec, seed):
    rnd = random.Random(seed)
    streams, cur, cur_dur = [], [], 0.0
    for r in rows:
        cur.append(r)
        cur_dur += float(r["dur"]) + 0.4
        if cur_dur >= stream_sec:
            streams.append(cur)
            cur, cur_dur = [], 0.0
            if len(streams) >= n_streams:
                break
    out = []
    for i, rs in enumerate(streams):
        parts, utts, t = [np.zeros(int(0.5 * SR), dtype=np.float32)], [], 0.5
        for j, r in enumerate(rs):
            if j:
                g = rnd.choice(GAPS)
                parts.append(np.zeros(int(g * SR), dtype=np.float32))
                t += g
            x = read_wav(d / r["wav"])
            parts.append(x)
            utts.append([round(t, 3), round(t + len(x) / SR, 3), r["text"]])
            t += len(x) / SR
        parts.append(np.zeros(2 * SR, dtype=np.float32))
        out.append((f"s{i:02d}", np.concatenate(parts), utts, sorted({str(r.get("corpus", "")) for r in rs})))
    return out


def music_bed(noise: Path, seed):
    m = noise / "manifest.jsonl"
    if not m.exists():
        return []
    rows = [json.loads(x) for x in open(m, encoding="utf-8")]
    files = [noise / r["file"] for r in rows if r.get("cat") == "music_tv"]
    random.Random(seed).shuffle(files)
    return files


def decode_any(path):
    r = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", str(path), "-ac", "1", "-ar", str(SR),
                        "-f", "f32le", "pipe:1"], capture_output=True)
    return np.frombuffer(r.stdout, dtype=np.float32).copy() if r.returncode == 0 else None


def mix_music(x, utts, bed, snr_db):
    """人声（按句子时段算功率）比背景音乐高 snr_db；音乐循环铺满全程"""
    if bed is None or len(bed) < SR:
        return None
    b = np.resize(bed, len(x)).astype(np.float32)
    sp = np.concatenate([x[int(a * SR):int(e * SR)] for a, e, _ in utts])
    ps, pb = float(np.mean(sp ** 2)) + 1e-12, float(np.mean(b ** 2)) + 1e-12
    y = x + b * np.sqrt(ps / pb / (10 ** (snr_db / 10)))
    peak = float(np.abs(y).max())
    return y / peak * 0.9 if peak > 0.99 else y


def opus_roundtrip(x, tmp: Path, kbps=16):
    """语音消息：Opus 16 kbps（微信、WhatsApp 语音消息同一量级）压一遍再解开"""
    src, enc = tmp / "in.wav", tmp / "msg.ogg"
    write_wav(src, x)
    r = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-y", "-i", str(src), "-c:a", "libopus", "-b:a",
                        f"{kbps}k", "-ar", "16000", "-ac", "1", str(enc)], capture_output=True)
    if r.returncode != 0:
        return None
    y = decode_any(enc)
    if y is None:
        return None
    return np.pad(y, (0, max(0, len(x) - len(y))))[:len(x)]


def cmd_build(a):
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    tmp = out / ".tmp"
    tmp.mkdir(exist_ok=True)
    beds = music_bed(Path(a.noise), "media-cap") if a.noise else []
    rows_out = []
    for lang in a.langs.split():
        rows, d = conv_rows(Path(a.data), lang)
        if not rows:
            print(f"[{lang}] 没有 conv-{lang} 数据，跳过对白", flush=True)
        for k, (sid, x, utts, corp) in enumerate(pack_mixed(rows, d, a.streams, a.stream_sec, f"mc-{lang}")):
            base = dict(lang=lang, utts=utts, src="conv-" + lang + ":" + ",".join(corp))
            p = out / lang / "dialog" / f"{sid}.wav"
            write_wav(p, x)
            rows_out.append(dict(base, id=f"{lang}-dialog-{sid}", scene="dialog", wav=str(p.relative_to(out)), dur=round(len(x) / SR, 2)))
            if beds:
                bf = beds[k % len(beds)]
                y = mix_music(x, utts, decode_any(bf), a.music_snr)
                if y is not None:
                    p = out / lang / "music" / f"{sid}.wav"
                    write_wav(p, y)
                    rows_out.append(dict(base, id=f"{lang}-music-{sid}", scene="music", wav=str(p.relative_to(out)),
                                         dur=round(len(y) / SR, 2), bed=bf.name, snr=a.music_snr))
            y = opus_roundtrip(x, tmp)
            if y is not None:
                p = out / lang / "voicemsg" / f"{sid}.wav"
                write_wav(p, y)
                rows_out.append(dict(base, id=f"{lang}-voicemsg-{sid}", scene="voicemsg", wav=str(p.relative_to(out)),
                                     dur=round(len(y) / SR, 2), codec="opus16k"))
        # 歌曲：fetch_songs.py 准备的 songs/<lang>/manifest.jsonl（同样的 utts 格式）
        sm = Path(a.songs or "-") / lang / "manifest.jsonl"
        if sm.exists():
            for r in map(json.loads, open(sm, encoding="utf-8")):
                x = read_wav(sm.parent / r["wav"])
                p = out / lang / "song" / f"{r['id']}.wav"
                write_wav(p, x)
                rows_out.append(dict(lang=lang, utts=r["utts"], src=r.get("src", "song"), id=f"{lang}-song-{r['id']}",
                                     scene="song", wav=str(p.relative_to(out)), dur=round(len(x) / SR, 2),
                                     timing=r.get("timing", "line")))
        print(f"[{lang}] 累计 {len(rows_out)} 条", flush=True)
    with open(out / "manifest.jsonl", "w", encoding="utf-8") as f:
        for r in rows_out:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    stats = defaultdict(lambda: [0, 0.0])
    for r in rows_out:
        stats[f"{r['lang']}/{r['scene']}"][0] += 1
        stats[f"{r['lang']}/{r['scene']}"][1] += r["dur"] / 60
    for k, (n, m) in sorted(stats.items()):
        print(f"  {k}: {n} 条 {m:.1f} 分钟")


# ---------------------------------------------------------------- run：模拟“边放边出字”
class Asr:
    """App 同款模型选择（标准档；安静时换模型的同 App）+ 后处理；记每次识别的真实耗时"""

    def __init__(self, models: Path, lang, tier="standard"):
        self.models, self.lang, self.tier = models, lang, tier
        self.recs = {}
        self.ms = 0.0
        self.calls = 0

    def _rec(self, pack):
        if pack not in self.recs:
            self.recs[pack] = ac.build_recognizer(self.models / pack, self.lang, threads=4, assets=ROOT / "app/src/main/assets")
        return self.recs[pack]

    def __call__(self, x):
        if len(x) < SR // 5:
            return "", 0.0
        if ac.GATE_ON:
            g = ac.gate_bounds(x)
            if g is not None:
                x = x[g[0]:g[1]]
        pack = ac.quiet_pack(self.lang, x, self.tier) or ac.pack_for(self.lang, self.tier)
        if not (self.models / pack).exists():
            pack = ac.pack_for(self.lang, self.tier)
        t = time.perf_counter()
        text = ac.post(ac.decode(self._rec(pack), x)[0], self.lang, pack)
        dt = (time.perf_counter() - t) * 1000
        self.ms += dt
        self.calls += 1
        return text, dt


def vad_segments_timed(x, vad_model, silence=EARLY_SILENCE):
    """CAPTION_VAD="高/低"（如 0.5/0.2）= 双门槛：低门槛判“开始有人说话”（小声、压在背景音乐下的也能抓到），
    高门槛判“说完了”（停顿照常 0.5 秒定稿，不因低门槛被音乐拖长）。同 App CaptionEngine 的两只检测。"""
    v = str(os.environ.get("CAPTION_VAD", CAPTION_VAD))
    if "/" not in v:
        return _vad_segments(x, vad_model, float(v), silence)
    hi_t, lo_t = map(float, v.split("/"))
    hi = _vad_segments(x, vad_model, hi_t, silence)
    lo = _vad_segments(x, vad_model, lo_t, silence)
    out, used, covered = [], set(), 0
    for fr, to, now in lo:
        inner = [i for i, h in enumerate(hi) if i not in used and h[1] > fr and h[0] < to]
        start = max(covered, fr)
        if not inner:
            if to - start > SR // 4:
                out.append((start, to, now))   # 高门槛整段没认出来（小声、音乐压着）：按低门槛这段交
                covered = to
            continue
        start = max(covered, min(fr, hi[inner[0]][0]))
        for i in inner:
            used.add(i)
            if hi[i][1] > start:
                out.append((start, hi[i][1], hi[i][2]))   # 高门槛说完就定稿
                start = covered = hi[i][1]
        if to - start > SR:   # 高门槛说完后低门槛还长出一截（≥1 秒）：单独交
            out.append((start, to, now))
            covered = to
    out.sort(key=lambda s: s[2])
    return out


def _vad_segments(x, vad_model, threshold, silence=EARLY_SILENCE):
    """流式说话检测：返回 [(起, 止, 切出时刻)]（采样点）。起点往前补最多 1 秒（不早于上一段止），同 App PreRoll"""
    import sherpa_onnx as so
    cfg = so.VadModelConfig()
    cfg.silero_vad.model = vad_model
    cfg.silero_vad.threshold = threshold
    cfg.silero_vad.min_silence_duration = silence
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.window_size = 512
    cfg.silero_vad.max_speech_duration = 25
    cfg.sample_rate = SR
    cfg.num_threads = 1
    vad = so.VoiceActivityDetector(cfg, buffer_size_in_seconds=300)
    out, prev_end = [], 0

    def take(now, min_len):
        nonlocal prev_end
        while not vad.empty():
            st, n = vad.front.start, len(vad.front.samples)
            vad.pop()
            if n <= min_len:
                continue
            fr = st if n < ac.PRE_ROLL_MIN else max(prev_end, st - ac.PRE_ROLL, 0)
            out.append((fr, st + n, now))
            prev_end = st + n

    for i in range(0, len(x) - 511, 512):
        vad.accept_waveform(x[i:i + 512])
        take(i + 512, SR // 4)
    vad.flush()
    take(len(x), SR // 2)
    return out


def quiet_cut(x, lo, hi):
    """[lo, hi) 里 100 毫秒能量最低处（采样点）"""
    f = SR // 10
    best, at = None, hi
    for s in range(lo, max(lo + 1, hi - f), f // 2):
        e = float(np.mean(x[s:s + f] ** 2))
        if best is None or e < best:
            best, at = e, s + f // 2
    return at


def simulate(x, segs, asr: Asr, lang, variant, asr_final: Asr = None, log=None):
    """返回屏幕文字的变化序列 [(时刻秒, 已定稿文字, 灰字)]，和每次定稿 (时刻, 段起, 段止)

    log 传一个列表：逐次记下 (出字时刻, "gray"/"final", 段起秒, 段止秒, 原样识别文字)，给译文量尺 caption_mt.py 用
    variant 带 H（如 rollH）：灰字照旧用标准档，定稿那一次改用高质量档识别（asr_final）——字幕定稿不急，准一点更要紧。"""
    events = []
    busy = 0.0               # 识别“工人”什么时候空下来（秒）
    pieces = []              # 已定稿：[起, 止, 文字]
    mw = re.search(r"W(\d+)", variant)
    revise_w = float(mw.group(1)) if mw else 0.0
    agree = GrayAgreement(lang) if "LA" in variant else None   # 灰字两次一致才显示（live_caption.py）
    mc = re.search(r"C(\d+)", variant)
    cut_sec = float(mc.group(1)) if mc else CUT_SEC          # rollC4 = 满 4 秒强制切（V2 调参）
    mp = re.search(r"P(\d+)", variant)
    soft_sec = float(mp.group(1)) if mp else 0.0             # rollP4 = 满 4 秒后遇到真停顿（比这段平均安静 10 倍）就提前切，否则照旧 6 秒硬切

    ma = re.search(r"A(\d+)", variant)
    anchor_sec = float(ma.group(1)) if ma else 0.0           # rollA3 = 灰字只重识别最后一截：没定稿的超过 3 秒就在安静处钉住前半截（单独识别一次），之后每拍只识别钉子之后的
    scale = float(os.environ.get("CAPTION_ASR_SCALE", "1"))  # 把识别耗时放大几倍，估慢手机（只影响模拟时钟）
    mo = re.search(r"O(\d+)", variant)
    seam_sec = float(mo.group(1)) / 10 if (mo and lang in SEAM_LANGS) else 0.0   # rollO10 = 强制切后下一段从切点前 1.0 秒开始，识别后按词去掉开头重复（CaptionEngine，SeamMerge.trimHead）
    seam = {"ov": 0.0}       # 当前没定稿这段开头带了多少秒重叠
    mt = re.search(r"T(\d+)", variant)
    tick = float(mt.group(1)) / 10 if mt else TICK           # rollT3 = 灰字每 0.3 秒刷新一次
    catchup = "K" in variant                                  # rollK = 到点时识别还没做完，就在做完那一刻（下一个 32 毫秒窗）补这一拍，不再干等到下一个整拍（CaptionEngine 12-24）

    def committed():
        return ac.join_recognized([p[2] for p in pieces if p[2]], lang) if pieces else ""

    fin_asr = asr_final if ("H" in variant and asr_final is not None) else asr

    def run_job(t_ready, audio, rec=None):
        nonlocal busy
        start = max(t_ready, busy)
        text, ms = (rec or asr)(audio)
        busy = start + ms * scale / 1000
        return text, busy

    def trim(text):
        if seam["ov"] > 0 and text and pieces and pieces[-1][2]:
            return trim_head(pieces[-1][2], text, seam["ov"])[0]
        return text

    def finalize(t_ready, a0, a1):
        text, done = run_job(t_ready, x[a0:a1], fin_asr)
        text = trim(text)
        seam["ov"] = 0.0
        if agree is not None:
            agree.reset()
        if log is not None:
            log.append((round(done, 3), "final", a0 / SR, a1 / SR, text))
        pieces.append([a0, a1, text])
        if revise_w > 0:
            # 回头改：最近 W 秒内定稿的几段（同一次说话里连着的）连同这段一起重识别，替换
            k = len(pieces) - 1
            while k > 0 and pieces[k - 1][0] >= a1 - revise_w * SR and pieces[k][0] - pieces[k - 1][1] < SR:
                k -= 1
            if k < len(pieces) - 1:
                t2, done = run_job(done, x[pieces[k][0]:a1], fin_asr)
                pieces[k:] = [[pieces[k][0], a1, t2]]
        events.append((done, committed(), ""))
        return done

    if variant == "now":
        for a0, a1, emit in segs:
            finalize(emit / SR, a0, a1)
        return events

    for a0, a1, emit in segs:
        open0 = a0
        seam["ov"] = 0.0
        anchor, frozen = a0, []
        t = a0 / SR + DETECT_DELAY
        t = (int(t / tick) + 1) * tick
        while t * SR < emit:
            now = int(t * SR)
            soft = None
            if soft_sec and soft_sec * SR <= now - open0 < cut_sec * SR:
                lo = max(open0, now - int(CUT_SEARCH * SR))
                c = quiet_cut(x, lo, now)
                f = SR // 10
                e_q = float(np.mean(x[c - f // 2:c + f // 2] ** 2))
                e_all = float(np.mean(x[open0:now] ** 2)) + 1e-12
                if e_q < 0.1 * e_all:
                    soft = c
            if soft is not None:
                finalize(t, open0, soft)
                open0 = soft
                anchor, frozen = open0, []
            elif now - open0 >= cut_sec * SR:
                c = quiet_cut(x, max(open0, now - int(CUT_SEARCH * SR)), now)
                finalize(t, open0, c)
                open0 = max(a0, c - int(seam_sec * SR))
                seam["ov"] = (c - open0) / SR
                anchor, frozen = open0, []
            elif catchup and busy > t:
                t = math.ceil(busy / FRAME_S) * FRAME_S   # 到点了但还在忙：忙完马上补
                continue
            elif busy <= t:     # 工人空着才刷新灰字（来不及就跳过这一拍）
                if anchor_sec and now - anchor >= anchor_sec * SR:
                    # 钉住前半截：在“钉子后 1 秒 … 现在前 0.8 秒”里最安静处切，前半截单独识别一次，以后不再重识别
                    lo, hi = anchor + SR, now - int(0.8 * SR)
                    if hi - lo > SR // 5:
                        q = quiet_cut(x, lo, hi)
                        ft, _ = run_job(t, x[anchor:q])
                        frozen.append(ft)
                        anchor = q
                g, done = run_job(t, x[anchor:now])
                if anchor == open0:
                    g = trim(g)
                if anchor_sec and frozen:
                    g = ac.join_recognized([f for f in frozen if f] + ([g] if g else []), lang)
                if log is not None:
                    log.append((round(done, 3), "gray", open0 / SR, now / SR, g))
                if agree is not None:
                    g = agree.feed(g)[0]
                events.append((done, committed(), g))
            t += tick
        if a1 - open0 > SR // 10:
            finalize(emit / SR, open0, a1)
    return events


def score(events, utts, lang, dur, timing="line"):
    ref_u, tau, utt_of = [], [], []
    for k, (t0, t1, text) in enumerate(utts):
        u = units(text, lang)
        for i, w in enumerate(u):
            ref_u.append(w)
            tau.append(t0 + (i + 0.5) / len(u) * (t1 - t0))
            utt_of.append(k)
    final = events[-1][1] if events else ""
    fin_u = units(final, lang)
    errs = edit_distance(fin_u, ref_u)

    def matched(hyp_u):
        sm = difflib.SequenceMatcher(None, ref_u, hyp_u, autojunk=False)
        s = set()
        for b in sm.get_matching_blocks():
            s.update(range(b.a, b.a + b.size))
        return s

    ok_final = matched(fin_u)
    first_seen, first_commit = {}, {}
    displays, last = [], None
    for t, c, g in events:
        shown = ac.join_recognized([z for z in (c, g) if z], lang) if g else c
        if shown != last:
            displays.append(" ".join(units(shown, lang)))
            for i in matched(units(shown, lang)):
                first_seen.setdefault(i, t)
            last = shown
        for i in matched(units(c, lang)):
            first_commit.setdefault(i, t)
    show_d = [first_seen[i] - tau[i] for i in ok_final if i in first_seen]
    per_utt = defaultdict(list)
    for i in ok_final:
        if i in first_commit:
            per_utt[utt_of[i]].append(first_commit[i])
    fin_d = []
    for k, ts in per_utt.items():
        n_k = sum(1 for z in utt_of if z == k)
        if len(ts) >= max(1, n_k // 2):
            fin_d.append(max(ts) - utts[k][1])
    era = 0.0
    if displays and displays[-1]:
        def lcp(p, q):
            n = 0
            for x1, y1 in zip(p, q):
                if x1 != y1:
                    break
                n += 1
            return n
        era = sum(len(p) - lcp(p, q) for p, q in zip(displays, displays[1:])) / len(displays[-1])
    if timing == "song":   # 只有整首歌词、没有逐行时间：字被唱出的时刻估不出来，只算准确率
        show_d, fin_d = [], []
    return dict(err=errs, n=len(ref_u), show=[round(v, 3) for v in show_d], fin=[round(v, 3) for v in fin_d],
                erasure=round(era, 3), updates=len(displays), hyp=final)


def cmd_run(a):
    mc = Path(a.mc)
    rows = [json.loads(x) for x in open(mc / "manifest.jsonl", encoding="utf-8")]
    rows = [r for r in rows if r["lang"] == a.lang and (not a.scenes or r["scene"] in a.scenes.split(","))]
    if a.shard:
        k, n = map(int, a.shard.split("/"))
        rows = rows[k - 1::n]
    variants = a.variants.split(",")
    asr = Asr(Path(a.models), a.lang, a.tier)
    asr_hi = Asr(Path(a.models), a.lang, "high") if any("H" in v for v in variants) else None
    vad = str(Path(a.models) / "silero_vad.onnx")
    with open(a.out, "w", encoding="utf-8") as fo:
        for r in rows:
            x = read_wav(mc / r["wav"])
            segs = vad_segments_timed(x, vad)
            for v in variants:
                ms0, c0 = asr.ms + (asr_hi.ms if asr_hi else 0), asr.calls + (asr_hi.calls if asr_hi else 0)
                ev = simulate(x, segs, asr, a.lang, v, asr_hi)
                s = score(ev, r["utts"], a.lang, len(x) / SR, r.get("timing", "line"))
                rec = dict(id=r["id"], lang=a.lang, scene=r["scene"], variant=v, tier=a.tier, dur=r["dur"],
                           asr_ms=round(asr.ms + (asr_hi.ms if asr_hi else 0) - ms0), asr_calls=asr.calls + (asr_hi.calls if asr_hi else 0) - c0, segs=len(segs), **s)
                fo.write(json.dumps(rec, ensure_ascii=False) + "\n")
                fo.flush()
                print(f"{r['id']} {v}: 错 {s['err']}/{s['n']} 出字中位 {pct(s['show'], 50)} 定稿中位 {pct(s['fin'], 50)} "
                      f"改写 {s['erasure']} 识别 {rec['asr_ms']} ms", flush=True)


# ---------------------------------------------------------------- report
def summarize(rows):
    g = defaultdict(lambda: dict(err=0, n=0, show=[], fin=[], era=[], ms=0, dur=0.0, k=0))
    for r in rows:
        for key in ((r["lang"], r["scene"], r["variant"]), ("全部", r["scene"], r["variant"])):
            s = g[key]
            s["err"] += r["err"]
            s["n"] += r["n"]
            s["show"] += r["show"]
            s["fin"] += r["fin"]
            s["era"].append(r["erasure"])
            s["ms"] += r["asr_ms"]
            s["dur"] += r["dur"]
            s["k"] += 1
    out = {}
    for (lang, scene, v), s in sorted(g.items()):
        out[f"{lang}/{scene}/{v}"] = dict(
            streams=s["k"], minutes=round(s["dur"] / 60, 1), err=round(100 * s["err"] / max(1, s["n"]), 2),
            show_p50=pct(s["show"], 50), show_p90=pct(s["show"], 90), fin_p50=pct(s["fin"], 50), fin_p90=pct(s["fin"], 90),
            erasure=round(float(np.mean(s["era"])), 3) if s["era"] else None, rtf=round(s["ms"] / 1000 / max(1e-9, s["dur"]), 3))
    return out


def cmd_report(a):
    rows = []
    for p in a.files:
        rows += [json.loads(x) for x in open(p, encoding="utf-8") if x.strip()]
    summ = summarize(rows)
    Path(a.json).write_text(json.dumps(summ, ensure_ascii=False, indent=1), encoding="utf-8")
    lines = ["# 实时字幕量尺 caption_bench（R55 V0）", "",
             f"{len({r['id'] for r in rows})} 条媒体流 × 做法 {sorted({r['variant'] for r in rows})}；识别耗时为云端 4 核实测。", "",
             "出字 = 字第一次正确出现在屏幕（灰字也算）距它被说出；定稿 = 每句最后一个对的字定稿距这句说完（译文还要再加翻译耗时）。单位秒。", "",
             "| 语言/场景/做法 | 条数 | 分钟 | 错误率% | 出字中位 | 出字九成 | 定稿中位 | 定稿九成 | 改写率 | 实时率 |",
             "|---|---|---|---|---|---|---|---|---|---|"]
    for k, s in summ.items():
        lines.append(f"| {k} | {s['streams']} | {s['minutes']} | {s['err']} | {s['show_p50']} | {s['show_p90']} | "
                     f"{s['fin_p50']} | {s['fin_p90']} | {s['erasure']} | {s['rtf']} |")
    Path(a.md).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    if a.record:
        # 逐条留档（R28）：每条流每种做法的错误率
        # 历史只收 0/1（case_history 约定：≥1 算过）：这条流错误率 ≤10% 记 1；完整指标在 test-records 的逐条结果里
        res = {f"{r['id']}/{r['variant']}": int(r["err"] / max(1, r["n"]) <= 0.1) for r in rows}
        tmp = Path(a.json).with_suffix(".cases.json")
        tmp.write_text(json.dumps(res, ensure_ascii=False), encoding="utf-8")
        subprocess.run([sys.executable, str(ROOT / "tests/acceptance/case_history.py"), "record", "media-cap", "--round", a.record,
                        "--from", str(tmp)], check=False)


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    b = sub.add_parser("build")
    b.add_argument("--data", required=True)
    b.add_argument("--noise", default="")
    b.add_argument("--songs", default="")
    b.add_argument("--langs", default="en zh vi th lo ja ko hi")
    b.add_argument("--streams", type=int, default=10)
    b.add_argument("--stream-sec", type=float, default=75)
    b.add_argument("--music-snr", type=float, default=10)
    b.add_argument("--out", required=True)
    r = sub.add_parser("run")
    r.add_argument("--mc", required=True)
    r.add_argument("--models", required=True)
    r.add_argument("--lang", required=True)
    r.add_argument("--tier", default="standard")
    r.add_argument("--scenes", default="")
    r.add_argument("--variants", default=",".join(VARIANTS))
    r.add_argument("--shard", default="")
    r.add_argument("--out", required=True)
    p = sub.add_parser("report")
    p.add_argument("files", nargs="+")
    p.add_argument("--md", required=True)
    p.add_argument("--json", required=True)
    p.add_argument("--record", default="")
    a = ap.parse_args()
    {"build": cmd_build, "run": cmd_run, "report": cmd_report}[a.cmd](a)


if __name__ == "__main__":
    main()
