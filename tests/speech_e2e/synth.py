#!/usr/bin/env python3
"""整链路测试：合成语音补缺——克隆真人母语者音色，把口语台词念得像真人、语速接近/快于真人口语。

只在 GitHub Actions 里跑（本地容器拦了 huggingface.co）。真人录音是主力（fetch_real.py），
这里只补真人语料里少见的内容（日常闲聊、连珠炮、旅行、方言、亲密类台词），量不大。

模型：k2-fsa/OmniVoice（小米，Apache-2.0，600+ 语言零样本音色克隆，CPU float32 可跑）。
音色：release speech-e2e 里 real-{lang}.tar.gz 的 {lang}/voices.jsonl（每语 16 条真人片段，男女各半）。
台词：先找 tests/speech_e2e/scripts/{lang}.jsonl，再找 tests/asian4/scripts/{lang}.jsonl，都没有就跳过。

用法：
  python3 tests/speech_e2e/synth.py --lang ja --real real --out synth            # 合成一种语言
  python3 tests/speech_e2e/synth.py --lang ja --out synth --check --asr 模型目录   # 回听抽查
  python3 tests/speech_e2e/synth.py --summary synth synth-summary.md             # 汇总各语 stats.json
  python3 tests/speech_e2e/synth.py --list-langs "ja ko xx"                      # 列出有台词的语言（JSON）

输出（每种语言，wav 路径相对 synth/{lang}/）：
  synth/{lang}/manifest.jsonl  每行 {"id":"<台词id>@n","lang","corpus":"synth","style":<cat>,"text","zh","en",
                                "keys","dlg","spk","rate":"n|f|vf","voice":<参考片段id>,"gender","dur","wav",
                                "speed":<相对真人口语语速的倍率>,"spoken":<送进模型的文本>,"model","gen"}
  synth/{lang}/failed.jsonl    重试后仍失败/时长异常的句子
  synth/{lang}/check.jsonl     回听抽查明细（原文、识别结果、错几个）
  synth/{lang}/stats.json      句数、时长、语速、实时率、回听错误率、真人语速对照
  synth/{lang}/wav/{id}@{rate}.wav   16 kHz 单声道 16-bit

语速三档：n = 该语种真人口语的平均语速；f = 1.3 倍；vf = 1.5 倍（只给 cat 为 fast 的台词）。
OmniVoice 默认按参考片段的语速估时长，而参考片段多是朗读、偏慢，所以这里直接指定目标时长：
时长 = 文本权重 ÷（真人口语语料的“权重/秒”中位数 × 档位倍率 × 音色个体系数）。

可重复：音色分配、抽样、每句的随机种子都由 SEED 和 id 决定。已存在且生成参数相同的句子跳过（可续跑）。
"""
import argparse
import collections
import json
import os
import random
import re
import statistics
import sys
import time
import unicodedata
import wave
import zlib

SEED = 20261214
LANGS = ["zh", "en", "ja", "ko", "vi", "th", "hi", "ms"]
LANG_ZH = {"zh": "中文", "en": "英语", "ja": "日语", "ko": "韩语", "vi": "越南语", "th": "泰语", "hi": "印地语",
           "ms": "马来语"}
RATE_MULT = {"n": 1.0, "f": 1.3, "vf": 1.5}
CHAR_LANGS = {"zh", "ja", "th", "ko"}      # 语速和错误率按“字”算的语言；其余按空格分的“词”
OUT_SR = 16000
GEN_VER = 3                                 # 改了生成方式就加一，旧结果会重做
MODEL_ID = "k2-fsa/OmniVoice"
ENGINE = {lang: "omnivoice" for lang in LANGS}   # 每语用哪个模型；某语种质量不行时在这里换
SCRIPT_DIRS = ["tests/speech_e2e/scripts", "tests/asian4/scripts"]
INTIMATE_CATS = {"intimate", "adult", "nsfw", "sexual", "erotic"}
# 亲密类台词只用能确认是成年人的音色。下列来源是众包或网络/电视抓取，voices.jsonl 里没有年龄，
# 其中 Common Voice 允许 19 岁以下（teens）投稿，所以这些来源的音色不念亲密类台词。
UNVERIFIED_AGE = {"commonvoice", "jsut_jvs_cv", "nigerian_en", "reazonspeech", "wenetspeech_net", "gigaspeech2",
                  "peoples_speech", "bud500"}
READ_TO_CONV = 1.25    # 没有口语语料的语种（泰语）：朗读语速 × 1.25 当口语语速（其余七语口语/朗读比在 1.1–1.5）


# ---------------------------------------------------------------- 文本
def units(text, lang):
    """语速/错误率的计数单位：zh ja th ko 数字符（不含标点、空白、泰文上下标调号），其余数空格分的词。"""
    t = unicodedata.normalize("NFKC", text)
    if lang in CHAR_LANGS:
        return len([c for c in t if unicodedata.category(c)[0] in "LN"])
    return len([w for w in t.split() if re.search(r"\w", w)])


_ZH_D = "零一二三四五六七八九"


def _zh_num(n):
    if n < 0 or n >= 10 ** 12:
        return "".join(_ZH_D[int(c)] for c in str(abs(n)))
    if n < 10:
        return _ZH_D[n]

    def sec(x):  # 0..9999
        out, zero = "", False
        for u, name in ((1000, "千"), (100, "百"), (10, "十"), (1, "")):
            d, x = divmod(x, u)
            if d:
                out += ("零" if zero and out else "") + _ZH_D[d] + name
                zero = False
            else:
                zero = True
        return out

    out, parts = "", [(10 ** 8, "亿"), (10 ** 4, "万"), (1, "")]
    for i, (u, name) in enumerate(parts):
        d, n = divmod(n, u)
        if d:
            s = sec(d)
            if out and d < 1000:
                s = "零" + s
            out += s + name
    return re.sub(r"^一十", "十", out)


_KO_ONES = ["", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉"]
_KO_TENS = ["", "열", "스물", "서른", "마흔", "쉰", "예순", "일흔", "여든", "아흔"]
_KO_NATIVE_UNITS = "시간|시|명|개|살|잔|병|마리|번째|가지|그릇"


def _ko_native(n):
    if not 1 <= n <= 99:
        return None
    if n == 20:
        return "스무"
    return _KO_TENS[n // 10] + _KO_ONES[n % 10]


def _n2w(n, lang):
    """整数 → 该语言的读法；不支持的语言返回 None（保留数字让模型自己读）。"""
    if lang == "zh":
        return _zh_num(n)
    try:
        from num2words import num2words
        w = num2words(n, lang={"ms": "id"}.get(lang, lang))
    except Exception:  # noqa  没装 num2words 或该语言没实现（hi）
        return None
    if lang == "ms":   # num2words 没有马来语，用印尼语再换成马来语说法
        w = re.sub(r"\bdelapan\b", "lapan", w)
        w = re.sub(r"\bnol\b", "kosong", w)
    if lang == "en":
        w = w.replace(",", "")
    return w


def spoken(text, lang):
    """把阿拉伯数字换成读法（OmniVoice 对数字建议先转成文字）。只处理整数和千分位；manifest 的 text 仍是原文。"""
    t = unicodedata.normalize("NFKC", text) if re.search(r"[０-９]", text) else text
    if not re.search(r"\d", t):
        return t
    if lang == "vi":   # 越南语千分位用点（25.000），其余用逗号
        t = re.sub(r"(?<!\d)(\d{1,3})((?:\.\d{3})+)(?!\d)", lambda m: m.group(1) + m.group(2).replace(".", ""), t)
    else:
        t = re.sub(r"(?<!\d)(\d{1,3})((?:,\d{3})+)(?!\d)", lambda m: m.group(1) + m.group(2).replace(",", ""), t)
    if lang == "ko":   # 几点、几个、几名……用固有数词
        def ko(m):
            w = _ko_native(int(m.group(1)))
            return (w + " " + m.group(2)) if w else m.group(0)
        t = re.sub(r"(?<!\d)(\d{1,2})\s*(" + _KO_NATIVE_UNITS + ")", ko, t)
    if lang == "ja":   # “10分”写成汉字会被读成“じゅうぶん”
        t = re.sub(r"(?<!\d)([1-5]?)0分", lambda m: ("" if m.group(1) in ("", "1") else _ZH_D[int(m.group(1))])
                   + "じゅっぷん", t)

    def rep(m):
        w = _n2w(int(m.group()), lang)
        if w is None:
            return m.group()
        if lang in ("zh", "ja", "ko", "th"):
            return w
        return " " + w + " "
    t = re.sub(r"\d+", rep, t)
    t = re.sub(r"\s+([,.!?;:])", r"\1", t)
    return re.sub(r"\s+", " ", t).strip()


# ---------------------------------------------------------------- 数据
def find_script(lang, root="."):
    for d in SCRIPT_DIRS:
        p = os.path.join(root, d, f"{lang}.jsonl")
        if os.path.exists(p):
            return p
    return None


def read_jsonl(path):
    if not path or not os.path.exists(path):
        return []
    rows = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                rows.append(json.loads(line))
    return rows


def write_jsonl(path, rows):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    os.replace(tmp, path)


def wav_dur(path):
    try:
        with wave.open(path) as w:
            return w.getnframes() / float(w.getframerate())
    except Exception:  # noqa
        return None


def real_speed(real_rows, lang, weight=None):
    """真人语速。返回 {"conv": 口语, "read": 朗读, "all": 全部}（字或词/秒，总字数÷总时长，含停顿）；
    给了 weight 函数时再返回口语句子“权重/秒”的中位数（合成用的目标语速）和它的来源说明。"""
    g = collections.defaultdict(lambda: [0, 0.0])
    for r in real_rows:
        u = units(r["text"], lang)
        if not r.get("dur") or u == 0:
            continue
        ks = ["all"]
        if r["style"] in ("conversational", "spontaneous"):
            ks.append("conv")
        if r["style"] == "read":
            ks.append("read")
        for k in ks:
            g[k][0] += u
            g[k][1] += r["dur"]
    out = {k: round(a / b, 2) for k, (a, b) in g.items() if b > 0}
    if weight is None:
        return out
    conv = [r for r in real_rows if r["style"] in ("conversational", "spontaneous") and r.get("dur", 0) >= 2.0]
    basis, mult = "conv", 1.0
    if len(conv) < 30:
        conv = [r for r in real_rows if r["style"] == "read" and r.get("dur", 0) >= 2.0]
        basis, mult = "read", READ_TO_CONV
    if len(conv) < 30:
        conv = [r for r in real_rows if r.get("dur", 0) >= 2.0]
        basis, mult = "all", 1.0
    rng = random.Random(SEED)
    if len(conv) > 600:
        conv = rng.sample(conv, 600)
    ws = [weight(r["text"]) / r["dur"] for r in conv if r["text"]]
    out["target_weight_rate"] = round(statistics.median(ws) * mult, 3)
    out["target_basis"] = basis if mult == 1.0 else f"{basis}×{mult}"
    return out


def is_intimate(cat):
    c = (cat or "").lower()
    return c in INTIMATE_CATS or "intim" in c or "adult" in c


# 台词里能看出说话人性别的用词（男, 女），每项是 (正则, 权重)。泰语句末的 ครับ/ค่ะ 最明显：男声说 ค่ะ 一听就假。
GENDER_CUES = {
    "th": ([(r"ครับ|คร้าบ|ฮะ(?![ก-๙])", 2), (r"ผม", 1)], [(r"ค่ะ|คะ|ค่า(?![ก-๙])|ดิฉัน", 2), (r"หนู", 1)]),
    "ja": ([(r"俺|僕|ぼく|おれ", 2)], [(r"あたし|わよ|のよ|かしら|だわ", 2)]),
    "ko": ([(r"누나|형님|형[,!?\s아]", 2)], [(r"오빠|언니", 2)]),
    "vi": ([(r"\bem ơi|\bem à|vợ ơi|bà xã", 2)], [(r"\banh ơi|\banh à|chồng ơi|ông xã", 2)]),
    "hi": ([(r"रहा हूँ|ता हूँ|ूँगा|रहा हूं|ता हूं|ूंगा", 2)], [(r"रही हूँ|ती हूँ|ूँगी|रही हूं|ती हूं|ूंगी", 2)]),
    "zh": ([(r"老婆|媳妇儿?", 2)], [(r"老公", 2)]),
    "en": ([(r"\bmy (wife|girlfriend)\b", 2)], [(r"\bmy (husband|boyfriend)\b", 2)]),
    "ms": ([(r"\bisteri saya\b", 2)], [(r"\bsuami saya\b|\babang\b", 2)]),
}


def guess_gender(text, lang):
    """从一个说话人的全部台词猜性别：返回 (性别或 None, 把握)。"""
    cues = GENDER_CUES.get(lang)
    if not cues:
        return None, 0
    m = sum(w * len(re.findall(p, text, re.I)) for p, w in cues[0])
    f = sum(w * len(re.findall(p, text, re.I)) for p, w in cues[1])
    if m == f:
        return None, 0
    return ("male" if m > f else "female"), abs(m - f)


def assign_voices(rows, voices, lang, log=None):
    """按对话分配音色：同一 dlg 里每个说话人固定一个真人音色，A、B 性别不同；不同 dlg 轮换全部音色。
    台词用词能看出性别的照台词来（两人明显同性别时用同性别的两个不同音色）。
    含亲密类台词的 dlg 只用能确认成年的来源。返回 {(dlg, spk): voice}。"""
    rng = random.Random(SEED + zlib.crc32(lang.encode()))
    pools = {}
    for g in ("female", "male"):
        vs = [v for v in voices if v.get("gender") == g]
        rng.shuffle(vs)
        pools[g] = vs
    if not pools["female"] or not pools["male"]:   # 只有一种性别时两边共用
        both = pools["female"] + pools["male"]
        pools = {"female": both, "male": both}
    adult = {g: [v for v in vs if v["corpus"] not in UNVERIFIED_AGE] for g, vs in pools.items()}
    other = {"female": "male", "male": "female"}
    cnt = collections.Counter()
    dlgs = list(dict.fromkeys(r["dlg"] for r in rows))
    out = {}
    for d in dlgs:
        drows = [r for r in rows if r["dlg"] == d]
        spks = list(dict.fromkeys(r["spk"] for r in drows))
        intimate = any(is_intimate(r.get("cat")) for r in drows)
        first = "female" if rng.random() < 0.5 else "male"
        genders = {s: [first, other[first]][i % 2] for i, s in enumerate(spks)}
        guess = {s: guess_gender(" ".join(r["text"] for r in drows if r["spk"] == s), lang) for s in spks}
        known = sorted((s for s in spks if guess[s][0]), key=lambda s: -guess[s][1])
        if known:
            lead = known[0]
            flip = genders[lead] != guess[lead][0]
            if flip:
                genders = {s: other[g] for s, g in genders.items()}
            for s in known[1:]:   # 另一位也有明确用词且和“取反”矛盾：照台词（两人同性别）
                if guess[s][1] >= 2 and genders[s] != guess[s][0]:
                    genders[s] = guess[s][0]
                    if log is not None:
                        log.append(f"{d}：{lead}、{s} 的用词都是{'女' if guess[s][0] == 'female' else '男'}性，同性别两个音色")
        used = set()
        for s in spks:
            g = genders[s]
            pool = adult[g] if intimate else pools[g]
            key = (g, intimate)
            if intimate and not pool:   # 该性别没有可确认成年的音色：用另一性别里可确认成年的
                pool, key = adult[other[g]], (other[g], True)
            if not pool:
                raise RuntimeError(f"{lang}: 对话 {d} 没有可用音色（亲密类={intimate}）")
            for _ in range(len(pool)):
                v = pool[cnt[key] % len(pool)]
                cnt[key] += 1
                if v["id"] not in used:
                    break
            used.add(v["id"])
            out[(d, s)] = v
    return out


# ---------------------------------------------------------------- 合成引擎
class OmniVoiceEngine:
    """k2-fsa/OmniVoice，CPU float32。音色提示每个参考片段只编码一次。"""

    def __init__(self, steps):
        import torch
        from omnivoice import OmniVoice
        self.torch = torch
        torch.set_num_threads(os.cpu_count() or 4)
        t0 = time.time()
        self.model = OmniVoice.from_pretrained(MODEL_ID, device_map="cpu", dtype=torch.float32)
        self.sr = int(self.model.sampling_rate)
        self.fps = float(self.model.audio_tokenizer.config.frame_rate)
        self.steps = steps
        self.name = MODEL_ID
        self.prompts = {}
        print(f"  模型加载 {time.time() - t0:.0f}s，采样率 {self.sr}，帧率 {self.fps}，线程 {torch.get_num_threads()}",
              flush=True)

    def weight(self, text):
        return float(self.model.duration_estimator.calculate_total_weight(text))

    def prompt(self, voice, wav_path):
        """返回 (提示, 参考片段去静音后的“权重/秒”)。"""
        if voice["id"] not in self.prompts:
            p = self.model.create_voice_clone_prompt(ref_audio=wav_path, ref_text=voice["text"])
            sec = p.ref_audio_tokens.shape[-1] / self.fps
            self.prompts[voice["id"]] = (p, self.weight(p.ref_text) / max(sec, 0.1))
        return self.prompts[voice["id"]]

    def synth(self, text, lang, voice, wav_path, seed, duration=None, speed=None):
        p, _ = self.prompt(voice, wav_path)
        self.torch.manual_seed(seed)
        kw = {"duration": duration} if duration else {"speed": speed or 1.0}
        with self.torch.inference_mode():
            audio = self.model.generate(text=text, language=lang, voice_clone_prompt=p, num_step=self.steps, **kw)
        return audio[0], self.sr


class DummyEngine:
    """本地调流程用（SYNTH_ENGINE=dummy）：不加载模型，按目标时长输出一段正弦波。"""

    def __init__(self, steps):
        self.name, self.sr, self.steps = "dummy", 24000, steps

    def weight(self, text):
        return float(sum(3.0 if ord(c) > 0x2E80 else 1.0 for c in text if not c.isspace()))

    def prompt(self, voice, wav_path):
        return None, self.weight(voice["text"]) / max(voice.get("dur", 5.0), 0.1)

    def synth(self, text, lang, voice, wav_path, seed, duration=None, speed=None):
        import numpy as np
        n = int(self.sr * (duration or 2.0))
        return (0.2 * np.sin(2 * np.pi * 220 * np.arange(n) / self.sr)).astype(np.float32), self.sr


def make_engine(lang, steps):
    kind = os.environ.get("SYNTH_ENGINE") or ENGINE[lang]
    if kind == "dummy":
        return DummyEngine(steps)
    if kind == "omnivoice":
        return OmniVoiceEngine(steps)
    raise RuntimeError(f"未知引擎 {kind}")


def save_wav16k(audio, sr, path):
    """任意采样率的 float 波形 → 16 kHz 单声道 16-bit wav；返回时长（秒）。"""
    import numpy as np
    x = np.asarray(audio, dtype=np.float32).reshape(-1)
    if sr != OUT_SR:
        try:
            import torch
            import torchaudio
            x = torchaudio.functional.resample(torch.from_numpy(x), sr, OUT_SR, lowpass_filter_width=64,
                                               rolloff=0.95, resampling_method="sinc_interp_kaiser",
                                               beta=14.77).numpy()
        except ImportError:   # dummy 引擎本地调试时没有 torch
            idx = np.linspace(0, len(x) - 1, int(len(x) * OUT_SR / sr))
            x = np.interp(idx, np.arange(len(x)), x).astype(np.float32)
    peak = float(np.abs(x).max()) if len(x) else 0.0
    if peak > 0.99:
        x = x * (0.99 / peak)
    pcm = (x * 32767.0).round().astype("<i2")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = path + ".tmp"
    with wave.open(tmp, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(OUT_SR)
        w.writeframes(pcm.tobytes())
    os.replace(tmp, path)
    return len(pcm) / float(OUT_SR)


def target_seconds(weight, rate):
    """目标时长（秒）。很短的句子（不到 1.6 秒）适当放宽：模型生成太短的音频不稳，真人说短句也不会更快。"""
    sec = weight / rate
    if sec < 1.6:
        sec = 1.6 * (sec / 1.6) ** 0.6
    return max(sec, 0.45)


# ---------------------------------------------------------------- 合成一种语言
def synth_lang(args):
    lang = args.lang
    script = find_script(lang, args.root)
    if not script:
        print(f"{lang}: 没有台词文件（{' / '.join(SCRIPT_DIRS)}），跳过", flush=True)
        return 0
    rows = [r for r in read_jsonl(script) if r.get("text", "").strip()]
    total_lines = len(rows)
    if args.limit and args.limit < len(rows):   # 小样：均匀取 N 句，覆盖各类台词
        step = len(rows) / float(args.limit)
        rows = [rows[int(i * step)] for i in range(args.limit)]
    rdir = os.path.join(args.real, lang)
    voices = read_jsonl(os.path.join(rdir, "voices.jsonl"))
    if not voices:
        raise RuntimeError(f"{rdir}/voices.jsonl 不存在或为空")
    real_rows = read_jsonl(os.path.join(rdir, "manifest.jsonl"))
    odir = os.path.join(args.out, lang)
    os.makedirs(os.path.join(odir, "wav"), exist_ok=True)
    print(f"== {lang}：台词 {script}，{len(rows)}/{total_lines} 句；音色 {len(voices)} 个"
          f"（{dict(collections.Counter(v.get('gender') for v in voices))}）", flush=True)

    eng = make_engine(lang, args.steps)
    rs = real_speed(real_rows, lang, eng.weight)
    target = rs["target_weight_rate"]
    print(f"  真人语速（{'字' if lang in CHAR_LANGS else '词'}/秒）：{ {k: v for k, v in rs.items() if k in ('conv', 'read', 'all')} }；"
          f"目标语速 {target} 权重/秒（依据 {rs['target_basis']}）", flush=True)

    notes = []
    amap = assign_voices(rows, voices, lang, notes)
    for x in notes:
        print("  音色分配：" + x, flush=True)
    used = {v["id"]: v for v in amap.values()}
    vrate = {}
    for vid, v in used.items():
        _, vrate[vid] = eng.prompt(v, os.path.join(rdir, v["wav"]))
    med = statistics.median(vrate.values())
    # 音色个体系数：说话快的人略快、慢的人略慢（±10% 以内），不让所有人一个节拍
    vfac = {vid: min(1.1, max(0.9, (r / med) ** 0.5)) for vid, r in vrate.items()}
    print("  音色：" + "；".join(f"{vid}({used[vid]['gender'][0]},{used[vid]['corpus']},参考语速 {vrate[vid]:.1f},"
                                 f"系数 {vfac[vid]:.2f})" for vid in used), flush=True)

    sig = f"{eng.name}|v{GEN_VER}|{args.mode}|s{args.steps}"
    old = {r["id"]: r for r in read_jsonl(os.path.join(odir, "manifest.jsonl"))}
    jobs = []
    for r in rows:
        rates = ["n", "f"] + (["vf"] if r.get("cat") == "fast" else [])
        for k in rates:
            jobs.append((r, k))
    done, failed, kept = {}, [], 0
    t_all, audio_sec, n_new = time.time(), 0.0, 0
    for ji, (r, k) in enumerate(jobs, 1):
        oid = f"{r['id']}@{k}"
        v = amap[(r["dlg"], r["spk"])]
        rel = f"wav/{oid}.wav"
        path = os.path.join(odir, rel)
        o = old.get(oid)
        if o and o.get("gen") == sig and o.get("text") == r["text"] and o.get("voice") == v["id"] \
                and os.path.exists(path) and os.path.getsize(path) > 2000:
            done[oid] = o
            kept += 1
            continue
        txt = spoken(r["text"], lang)
        w = eng.weight(txt)
        speed = RATE_MULT[k] * vfac[v["id"]]
        exp = target_seconds(w, target * speed)
        err, dur = None, None
        for attempt in (0, 1):
            seed = (SEED + zlib.crc32(oid.encode()) + attempt * 7919) % (2 ** 31)
            try:
                if args.mode == "dur":
                    audio, sr = eng.synth(txt, lang, v, os.path.join(rdir, v["wav"]), seed, duration=exp)
                else:   # speed：按参考片段语速估时长（OmniVoice 默认做法）
                    audio, sr = eng.synth(txt, lang, v, os.path.join(rdir, v["wav"]), seed, speed=RATE_MULT[k])
                dur = save_wav16k(audio, sr, path)
                lim = 3.0 * max(exp + 0.2, 0.8)
                if dur < 0.3 or dur > lim or (args.mode == "dur" and dur < 0.45 * exp):
                    err = f"时长异常 {dur:.2f}s（预期 {exp:.2f}s）"
                else:
                    err = None
                    break
            except Exception as e:  # noqa
                err = f"{type(e).__name__}: {str(e)[:200]}"
            print(f"    !! {oid} 第 {attempt + 1} 次：{err}", flush=True)
        if err:
            failed.append({"id": oid, "text": r["text"], "voice": v["id"], "error": err})
            if os.path.exists(path):
                os.remove(path)
            continue
        n_new += 1
        audio_sec += dur
        done[oid] = {"id": oid, "lang": lang, "corpus": "synth", "style": r.get("cat", ""), "text": r["text"],
                     "zh": r.get("zh", ""), "en": r.get("en", ""), "keys": r.get("keys", []), "dlg": r["dlg"],
                     "spk": r["spk"], "rate": k, "voice": v["id"], "gender": v.get("gender"),
                     "dur": round(dur, 2), "wav": rel, "speed": round(speed, 2), "spoken": txt,
                     "model": eng.name, "gen": sig}
        if r.get("src"):
            done[oid]["src"] = r["src"]
        if n_new % 20 == 0 or ji == len(jobs):
            el = time.time() - t_all
            print(f"  [{ji}/{len(jobs)}] 新合成 {n_new} 条，音频 {audio_sec:.0f}s，用时 {el:.0f}s，"
                  f"实时率 {el / max(audio_sec, 0.01):.2f}，失败 {len(failed)}；最近：{oid} {dur:.2f}s "
                  f"（预期 {exp:.2f}s）", flush=True)
            write_jsonl(os.path.join(odir, "manifest.jsonl"), [done[f"{a['id']}@{b}"] for a, b in jobs
                                                               if f"{a['id']}@{b}" in done])
    el = time.time() - t_all
    man = [done[f"{a['id']}@{b}"] for a, b in jobs if f"{a['id']}@{b}" in done]
    write_jsonl(os.path.join(odir, "manifest.jsonl"), man)
    write_jsonl(os.path.join(odir, "failed.jsonl"), failed)
    keep = {os.path.basename(r["wav"]) for r in man}
    for fn in os.listdir(os.path.join(odir, "wav")):   # 台词删改后留下的旧文件
        if fn not in keep:
            os.remove(os.path.join(odir, "wav", fn))

    prev = {}
    sp = os.path.join(odir, "stats.json")
    if os.path.exists(sp):
        with open(sp, encoding="utf-8") as f:
            prev = json.load(f)
    stats = {"lang": lang, "model": eng.name, "steps": args.steps, "mode": args.mode, "gen": sig,
             "script": script, "lines": len(rows), "lines_total": total_lines, "wavs": len(man),
             "minutes": round(sum(r["dur"] for r in man) / 60, 1), "failed": len(failed),
             "unit": "字" if lang in CHAR_LANGS else "词",
             "voices_used": len({r["voice"] for r in man}),
             "voice_genders": dict(collections.Counter(used[v]["gender"] for v in {r["voice"] for r in man}
                                                       if v in used)),
             "styles": dict(collections.Counter(r["style"] for r in man if r["rate"] == "n")),
             "real": rs, "rates": {}, "new": n_new, "kept": kept,
             "rtf": round(el / audio_sec, 2) if audio_sec > 5 else prev.get("rtf"),
             "sec_per_wav": round(el / n_new, 1) if n_new else prev.get("sec_per_wav")}
    for k in RATE_MULT:
        rs_k = [r for r in man if r["rate"] == k]
        if rs_k:
            u, d = sum(units(r["text"], lang) for r in rs_k), sum(r["dur"] for r in rs_k)
            stats["rates"][k] = {"n": len(rs_k), "minutes": round(d / 60, 1), "ups": round(u / d, 2)}
    with open(sp, "w", encoding="utf-8") as f:
        json.dump(stats, f, ensure_ascii=False, indent=1)
    print(f"  完成：{len(man)} 条（新 {n_new}，沿用 {kept}），{stats['minutes']} 分钟，失败 {len(failed)}，"
          f"实时率 {stats['rtf']}，语速 { {k: v['ups'] for k, v in stats['rates'].items()} } "
          f"vs 真人口语 {rs.get('conv')} / 朗读 {rs.get('read')}", flush=True)
    return 1 if (failed and len(failed) > 0.2 * len(jobs)) else 0


# ---------------------------------------------------------------- 回听检查
_KKS = None


def score_tokens(text, lang):
    """回听比对用的规范化：数字统一成读法、NFKC、小写、去标点；中文转简体；日语转平假名（避开汉字/假名写法差异）。"""
    global _KKS
    t = re.sub(r"<\|[^|]*\|>", "", text or "")
    t = re.sub(r"\[[a-z\-]+\]", " ", t)
    t = unicodedata.normalize("NFKC", spoken(t, lang)).lower()
    t = "".join(c if unicodedata.category(c)[0] not in "PSC" else " " for c in t)
    t = re.sub(r"\s+", " ", t).strip()
    if lang == "zh":
        try:
            import zhconv
            t = zhconv.convert(t, "zh-cn")
        except ImportError:
            pass
    if lang == "ja":
        try:
            if _KKS is None:
                import pykakasi
                _KKS = pykakasi.kakasi()
            t = "".join(x["hira"] for x in _KKS.convert(t))
        except ImportError:
            pass
    if lang in CHAR_LANGS:
        return list(t.replace(" ", ""))
    return t.split()


def edit_ops(r, h):
    """返回 (删, 插, 替)：删=漏念/漏识，插=多出来的，替=念错/听错。"""
    n, m = len(r), len(h)
    D = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n + 1):
        D[i][0] = i
    for j in range(m + 1):
        D[0][j] = j
    for i in range(1, n + 1):
        ri, Di, Dp = r[i - 1], D[i], D[i - 1]
        for j in range(1, m + 1):
            Di[j] = min(Dp[j] + 1, Di[j - 1] + 1, Dp[j - 1] + (ri != h[j - 1]))
    i, j, de, ins, sub = n, m, 0, 0, 0
    while i > 0 or j > 0:
        if i > 0 and j > 0 and D[i][j] == D[i - 1][j - 1] + (r[i - 1] != h[j - 1]):
            sub += r[i - 1] != h[j - 1]
            i, j = i - 1, j - 1
        elif i > 0 and D[i][j] == D[i - 1][j] + 1:
            de += 1
            i -= 1
        else:
            ins += 1
            j -= 1
    return de, ins, sub


def load_asr(model_dir, lang, threads):
    import glob
    import sherpa_onnx

    def f(pat):
        hits = sorted(glob.glob(os.path.join(model_dir, "**", pat), recursive=True),
                      key=lambda p: (".int8." not in os.path.basename(p), len(p)))
        if not hits:
            raise FileNotFoundError(f"{model_dir}/{pat}")
        return hits[0]
    return sherpa_onnx.OfflineRecognizer.from_whisper(
        encoder=f("*encoder*.onnx"), decoder=f("*decoder*.onnx"), tokens=f("*tokens.txt"),
        language=lang, task="transcribe", num_threads=threads)


def transcribe(rec, path):
    import numpy as np
    with wave.open(path) as w:
        sr = w.getframerate()
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768.0
    s = rec.create_stream()
    s.accept_waveform(sr, x)
    rec.decode_stream(s)
    return s.result.text.strip()


def check_lang(args):
    lang = args.lang
    odir = os.path.join(args.out, lang)
    man = read_jsonl(os.path.join(odir, "manifest.jsonl"))
    if not man:
        print(f"{lang}: 没有合成结果，跳过回听", flush=True)
        return 0
    by_line = collections.defaultdict(list)
    for r in man:
        by_line[r["id"].rsplit("@", 1)[0]].append(r)
    # 抽 N 句台词（按类别分层），每句的各档语速都回听
    rng = random.Random(SEED + zlib.crc32(("check/" + lang).encode()))
    cats = collections.defaultdict(list)
    for lid, rs in by_line.items():
        cats[rs[0]["style"]].append(lid)
    n = len(by_line) if args.check_n <= 0 else min(args.check_n, len(by_line))
    picked = []
    for c in sorted(cats):
        ids = sorted(cats[c])
        rng.shuffle(ids)
        cats[c] = ids
    while len(picked) < n:
        for c in sorted(cats):
            if cats[c] and len(picked) < n:
                picked.append(cats[c].pop())
    rec = load_asr(args.asr, lang, os.cpu_count() or 4)
    out, t0 = [], time.time()
    for lid in sorted(picked):
        for r in by_line[lid]:
            hyp = transcribe(rec, os.path.join(odir, r["wav"]))
            rt, ht = score_tokens(r["text"], lang), score_tokens(hyp, lang)
            de, ins, sub = edit_ops(rt, ht)
            out.append({"id": r["id"], "rate": r["rate"], "style": r["style"], "voice": r["voice"],
                        "dur": r["dur"], "ref": r["text"], "hyp": hyp, "n": len(rt), "del": de, "ins": ins,
                        "sub": sub, "err": round((de + ins + sub) / max(len(rt), 1), 3)})
    write_jsonl(os.path.join(odir, "check.jsonl"), out)

    def agg(rows):
        nn = sum(x["n"] for x in rows)
        if not rows or nn == 0:
            return None
        de, ins, sub = (sum(x[k] for x in rows) for k in ("del", "ins", "sub"))
        return {"wavs": len(rows), "units": nn, "err": round(100.0 * (de + ins + sub) / nn, 1),
                "del": round(100.0 * de / nn, 1), "ins": round(100.0 * ins / nn, 1),
                "sub": round(100.0 * sub / nn, 1), "bad": sum(1 for x in rows if x["err"] > 0.5)}
    chk = {"asr": "Whisper large-v3-turbo（sherpa-onnx int8）", "lines": len(picked), "all": agg(out),
           "plain": agg([x for x in out if x["style"] != "dialect" and not is_intimate(x["style"])]),
           "by_rate": {k: agg([x for x in out if x["rate"] == k]) for k in RATE_MULT},
           "by_style": {c: agg([x for x in out if x["style"] == c]) for c in sorted({x["style"] for x in out})},
           "by_voice": {v: agg([x for x in out if x["voice"] == v]) for v in sorted({x["voice"] for x in out})}}
    chk["by_rate"] = {k: v for k, v in chk["by_rate"].items() if v}
    sp = os.path.join(odir, "stats.json")
    stats = {}
    if os.path.exists(sp):
        with open(sp, encoding="utf-8") as f:
            stats = json.load(f)
    stats["check"] = chk
    with open(sp, "w", encoding="utf-8") as f:
        json.dump(stats, f, ensure_ascii=False, indent=1)
    unit = "字" if lang in CHAR_LANGS else "词"
    print(f"== {lang} 回听（{chk['asr']}，{len(picked)} 句 {len(out)} 条，用时 {time.time() - t0:.0f}s）："
          f"{unit}错误率 {chk['all']['err']}%（漏 {chk['all']['del']} 多 {chk['all']['ins']} 错 {chk['all']['sub']}）；"
          f"不含方言/亲密 {chk['plain'] and chk['plain']['err']}%", flush=True)
    print("  按语速：" + "；".join(f"{k} {v['err']}%" for k, v in chk["by_rate"].items()), flush=True)
    print("  按类别：" + "；".join(f"{k} {v['err']}%" for k, v in chk["by_style"].items() if v), flush=True)
    print("  按音色：" + "；".join(f"{k} {v['err']}%" for k, v in chk["by_voice"].items() if v), flush=True)
    worst = sorted(out, key=lambda x: -x["err"])[: args.show]
    print(f"  错得最多的 {len(worst)} 条：", flush=True)
    for x in worst:
        if x["err"] <= 0:
            break
        print(f"    {x['id']} [{x['style']}] {x['dur']}s 错 {x['err']:.0%}（漏{x['del']} 多{x['ins']} 错{x['sub']}）"
              f"\n      原文：{x['ref']}\n      识别：{x['hyp']}", flush=True)
    return 0


# ---------------------------------------------------------------- 汇总
def summary(root, dst):
    lines = ["# 整链路测试：合成语音补缺汇总", "",
             "每种语言打包为 release `speech-e2e` 下的 `synth-{lang}.tar.gz`（解开是 `{lang}/manifest.jsonl`、"
             "`{lang}/wav/{台词id}@{n|f|vf}.wav`、`{lang}/check.jsonl`、`{lang}/failed.jsonl`、`{lang}/stats.json`）。"
             "用零样本音色克隆模型照着真人母语者片段（`real-{lang}.tar.gz` 的 `voices.jsonl`）的音色念口语台词，"
             "16 kHz 单声道 wav。同一段对话里 A、B 各固定一个真人音色且性别不同，不同对话轮换音色；"
             "含亲密类台词的对话只用能确认成年的来源的音色。", "",
             "语速三档：n = 该语种真人口语平均语速，f = 1.3 倍，vf = 1.5 倍（只给“连珠炮”类台词）。"
             "语速 = 总字（词）数 ÷ 总时长（含句首尾各约 0.1 秒静音），中日韩泰按字、其余按词，真人语速同口径。"
             "回听 = 每语抽 40 句台词（各类别均摊，每句各档语速都听）用 Whisper large-v3-turbo 识别回来，"
             "和原文比的字/词错误率；“常规”不含方言和亲密类（这两类识别模型本身就不擅长）。", "",
             "| 语言 | 模型 | 台词 | 音频条数 | 分钟 | 音色 | 语速 n / f / vf | 真人口语 / 朗读 | 回听错误率：全部（常规） "
             "| n / f / vf | 失败 | CPU 实时率 |", "|---|---|---|---|---|---|---|---|---|---|---|---|"]
    detail, missing = [], []
    for lang in LANGS:
        p = os.path.join(root, lang, "stats.json")
        if not os.path.exists(p):
            missing.append(lang)
            continue
        with open(p, encoding="utf-8") as f:
            st = json.load(f)
        unit = st.get("unit", "")
        rates = st.get("rates", {})
        ups = " / ".join(str(rates[k]["ups"]) if k in rates else "—" for k in RATE_MULT)
        real = st.get("real", {})
        chk = st.get("check") or {}
        allc, plain = chk.get("all"), chk.get("plain")
        ctxt = f"{allc['err']}%（{plain['err'] if plain else '—'}%）" if allc else "未回听"
        crate = " / ".join(f"{chk['by_rate'][k]['err']}%" if k in chk.get("by_rate", {}) else "—"
                           for k in RATE_MULT) if allc else "—"
        lines.append(f"| {LANG_ZH[lang]} {lang} | {st.get('model', '')} | {st.get('lines')} | {st.get('wavs')}"
                     f"（{' / '.join(str(rates[k]['n']) if k in rates else '0' for k in RATE_MULT)}） "
                     f"| {st.get('minutes')} | {st.get('voices_used')} | {ups} {unit}/秒 "
                     f"| {real.get('conv', '—')} / {real.get('read', '—')} | {ctxt} | {crate} "
                     f"| {st.get('failed')} | {st.get('rtf')} |")
        d = [f"## {LANG_ZH[lang]}（{lang}）", "",
             f"- 台词 `{st.get('script')}`：{st.get('lines')} 句，类别 {st.get('styles')}；"
             f"音色 {st.get('voices_used')} 个（{st.get('voice_genders')}）。",
             f"- 目标语速依据：{real.get('target_basis')}（{real.get('target_weight_rate')} 权重/秒）；"
             f"真人全部语料平均 {real.get('all')} {unit}/秒。"]
        if "f" in rates and real.get("conv"):
            ok = rates["f"]["ups"] >= real["conv"]
            d.append(f"- 快档 {rates['f']['ups']} {unit}/秒 {'≥' if ok else '<'} 真人口语 {real['conv']} {unit}/秒"
                     f"{'' if ok else '（偏慢，需要调）'}。")
        if allc:
            d.append(f"- 回听（{chk.get('asr')}，{chk.get('lines')} 句 {allc['wavs']} 条）：错误率 {allc['err']}%"
                     f"（漏 {allc['del']}%、多 {allc['ins']}%、错 {allc['sub']}%），整句基本没对上的 {allc['bad']} 条。"
                     " 按类别：" + "；".join(f"{k} {v['err']}%" for k, v in chk.get("by_style", {}).items() if v) + "。")
        detail += d + [""]
    if missing:
        lines += ["", "还没有合成结果的语言：" + "、".join(f"{LANG_ZH[m]} {m}" for m in missing)
                  + "（台词文件还没有，或合成没跑完）。"]
    lines += [""] + detail
    with open(dst, "w", encoding="utf-8") as f:
        f.write("\n".join(lines).rstrip() + "\n")
    print("\n".join(lines))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--lang", choices=LANGS)
    ap.add_argument("--root", default=".", help="仓库根目录（找台词用）")
    ap.add_argument("--real", default="real", help="真人数据目录，里面是 {lang}/voices.jsonl 等")
    ap.add_argument("--out", default="synth")
    ap.add_argument("--limit", type=int, default=0, help="只合成 N 句（小样），0 为全部")
    ap.add_argument("--steps", type=int, default=16, help="OmniVoice 迭代步数")
    ap.add_argument("--mode", choices=["dur", "speed"], default="dur",
                    help="dur：按真人口语语速指定时长；speed：按参考片段语速估时长")
    ap.add_argument("--check", action="store_true", help="回听抽查")
    ap.add_argument("--check-n", type=int, default=40, help="回听抽多少句台词，0 为全部")
    ap.add_argument("--show", type=int, default=25, help="回听后打印错得最多的几条")
    ap.add_argument("--asr", default="asr-model", help="sherpa-onnx Whisper 模型目录")
    ap.add_argument("--summary", nargs=2, metavar=("SYNTH_DIR", "OUT_MD"))
    ap.add_argument("--list-langs", metavar="LANGS", help="输出给定语言里有台词文件的（JSON 数组）")
    args = ap.parse_args()
    if args.summary:
        return summary(*args.summary)
    if args.list_langs is not None:
        want = [x for x in re.split(r"[\s,]+", args.list_langs.strip()) if x] or LANGS
        print(json.dumps([x for x in LANGS if x in want and find_script(x, args.root)]))
        return 0
    if not args.lang:
        ap.error("需要 --lang")
    if args.check:
        return check_lang(args)
    return synth_lang(args)


if __name__ == "__main__":
    sys.exit(main())
