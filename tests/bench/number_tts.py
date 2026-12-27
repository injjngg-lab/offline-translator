"""朗读念数字回听测试（H1，D-008J）：带价格、钟点、电话、型号/航班号、日期、百分比、小数的句子，
用 App 同款离线朗读念出来，再用 Whisper turbo（指定语言）听回来，比数字有没有念对。

指标：
- 数字错误率：原文里所有数字按顺序连成一串，和听回来的数字串（中日韩的汉字/谚文数字、泰老数字先换成阿拉伯数字）比字符编辑距离。
- 数字全对句占比：一句里每组数字都按顺序听对。
- 整句错误率：整句按字（中日韩泰老）或词（英越）比，看把数字写成词以后别的地方有没有变差。
回听只作相对比较（同一识别器、同一批句子，比“原样念”和“数字先写成读法再念”）。

句子由 number_sentences() 按模板和固定随机种子生成，每种语言 [N] 句（默认 80）。
用法：python3 tests/bench/number_tts.py 模型目录 输出目录 报告.md [每语句数] [语言,逗号隔开] [--spoken]
  --spoken：同时测“数字先写成读法”（tests/bench/number_spoken.py，和 App tts/NumberSpoken.kt 同步）；--only-spoken 只测写成读法
  --sid=N：英日韩越 Supertonic 音色（默认 0 女声 F1；9 男声 M5）；--rescore：按输出目录里的逐条结果重算
"""
import json
import os
import random
import re
import sys
import time
import unicodedata
from pathlib import Path

import numpy as np
import sherpa_onnx
import soundfile as sf

sys.path.insert(0, str(Path(__file__).resolve().parent))
from number_spoken import verbalize  # noqa: E402

args = [a for a in sys.argv[1:] if not a.startswith("--")]
MODELS, OUT, REPORT = map(Path, args[:3])
N = int(args[3]) if len(args) > 3 else 80
LANGS = args[4].split(",") if len(args) > 4 else ["en", "zh", "ja", "ko", "vi", "lo"]
WITH_SPOKEN = "--spoken" in sys.argv
ONLY_SPOKEN = "--only-spoken" in sys.argv
# --sid=N：Supertonic 音色（0–4 女声 F1–F5，5–9 男声 M1–M5；App 默认 0，“我的性别”选男时 9，见 TtsVoice）
SID = int(next((a.split("=", 1)[1] for a in sys.argv if a.startswith("--sid=")), "0"))
T = os.cpu_count() or 4
OUT.mkdir(parents=True, exist_ok=True)


from number_sentences import number_sentences  # noqa: E402


# ---------- 朗读（App 同款） ----------
def anyfile(d, pat):
    hits = sorted(Path(d).rglob(pat), key=lambda p: (".int8." not in p.name, len(str(p))))
    return str(hits[0]) if hits else ""


_tts = {}


def tts_for(lang):
    """App ttsPackFor：英日韩越 Supertonic 3、中文 Matcha、老挝 MMS、泰语（可选包）MMS"""
    key = {"en": "st", "ja": "st", "ko": "st", "vi": "st", "zh": "zh", "lo": "lo", "th": "th"}[lang]
    if key in _tts:
        return _tts[key]
    if key == "st":
        d = next(MODELS.glob("sherpa-onnx-supertonic-3*"))
        cfg = sherpa_onnx.OfflineTtsModelConfig(supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
            duration_predictor=anyfile(d, "duration_predictor*.onnx"), text_encoder=anyfile(d, "text_encoder*.onnx"),
            vector_estimator=anyfile(d, "vector_estimator*.onnx"), vocoder=anyfile(d, "vocoder*.onnx"),
            tts_json=anyfile(d, "tts.json"), unicode_indexer=anyfile(d, "unicode_indexer.bin"), voice_style=anyfile(d, "voice.bin")),
            num_threads=T)
    elif key == "zh":
        d = MODELS / "matcha-icefall-zh-en"
        cfg = sherpa_onnx.OfflineTtsModelConfig(matcha=sherpa_onnx.OfflineTtsMatchaModelConfig(
            acoustic_model=anyfile(d, "model-steps-3.onnx"), vocoder=str(MODELS / "vocos-16khz-univ.onnx"),
            lexicon=str(d / "lexicon.txt"), tokens=str(d / "tokens.txt"), data_dir=str(d / "espeak-ng-data")), num_threads=T)
    else:
        d = MODELS / {"lo": "vits-mms-lao", "th": "vits-mms-tha"}[key]
        cfg = sherpa_onnx.OfflineTtsModelConfig(vits=sherpa_onnx.OfflineTtsVitsModelConfig(
            model=anyfile(d, "*.onnx"), tokens=str(d / "tokens.txt")), num_threads=T)
    fsts = ""
    if key == "zh":
        d = MODELS / "matcha-icefall-zh-en"
        fsts = ",".join(str(d / f) for f in ("phone-zh.fst", "date-zh.fst", "number-zh.fst") if (d / f).exists())
    _tts[key] = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=cfg, rule_fsts=fsts))
    return _tts[key]


def say(lang, text):
    tts = tts_for(lang)
    g = sherpa_onnx.GenerationConfig()
    if lang in ("en", "ja", "ko", "vi"):
        g.sid = SID
        g.extra["lang"] = lang
        g.extra["seed"] = "20260101"
    a = tts.generate(text, g)
    return np.asarray(a.samples, dtype=np.float32), a.sample_rate


# ---------- 回听 ----------
_rec = {}


def listen(lang, x, sr):
    if lang == "lo":
        return listen_tiny(lang, x, sr)
    if lang not in _rec:
        d = MODELS / "sherpa-onnx-whisper-turbo"
        _rec[lang] = sherpa_onnx.OfflineRecognizer.from_whisper(
            encoder=anyfile(d, "*encoder*.onnx"), decoder=anyfile(d, "*decoder*.onnx"), tokens=anyfile(d, "*tokens.txt"),
            language=lang, task="transcribe", num_threads=T)
    r = _rec[lang]
    if sr != 16000:
        from scipy.signal import resample_poly
        x = resample_poly(x, 16000, sr).astype(np.float32)
    s = r.create_stream()
    s.set_option("max_tokens_per_second", "40")   # 默认每秒 6 个词元，中日韩泰老念数字的句子会被截断
    s.accept_waveform(16000, x)
    r.decode_stream(s)
    return re.sub(r"<\|[^|]*\|>", "", s.result.text).strip()


def listen_tiny(lang, x, sr):
    """老挝语：Whisper turbo 听老挝语几乎全错（出泰文），改用 App 同款 TinyASR（环境变量 TINYASR_LIB、TINYASR_DIR）"""
    if "tiny" not in _rec:
        sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "speech_e2e"))
        from hims_asr_tiny import Tiny
        _rec["tiny"] = Tiny(Path(os.environ["TINYASR_DIR"]), lang, threads=T)
    if sr != 16000:
        from scipy.signal import resample_poly
        x = resample_poly(x, 16000, sr).astype(np.float32)
    return _rec["tiny"].decode(x)


# ---------- 数字抽取 ----------
# 泰/老挝数词（识别结果常写成词）：个位、十、百、千、万、十万、百万
TL_D = {"ศูนย์": 0, "หนึ่ง": 1, "เอ็ด": 1, "สอง": 2, "ยี่": 2, "สาม": 3, "สี่": 4, "ห้า": 5, "หก": 6, "เจ็ด": 7, "แปด": 8, "เก้า": 9,
        "ສູນ": 0, "ໜຶ່ງ": 1, "ນຶ່ງ": 1, "ເອັດ": 1, "ສອງ": 2, "ຍີ່": 2, "ສາມ": 3, "ສີ່": 4, "ຫ້າ": 5, "ຫົກ": 6, "ເຈັດ": 7, "ແປດ": 8, "ເກົ້າ": 9}
TL_U = {"สิบ": 10, "ร้อย": 100, "พัน": 1000, "หมื่น": 10000, "แสน": 100000, "ล้าน": 1000000,
        "ສິບ": 10, "ຊາວ": 20, "ຮ້ອຍ": 100, "ພັນ": 1000, "ໝື່ນ": 10000, "ແສນ": 100000, "ລ້ານ": 1000000}
TL_D.update({unicodedata.normalize("NFKC", k): v for k, v in list(TL_D.items())})   # ໜ/ໝ 经 NFKC 会拆成 ຫນ/ຫມ
TL_U.update({unicodedata.normalize("NFKC", k): v for k, v in list(TL_U.items())})
_TL_RE = re.compile("(?:" + "|".join(sorted(map(re.escape, list(TL_D) + list(TL_U)), key=len, reverse=True)) + ")+")


def tl_to_int(run):
    """สามสิบเอ็ด → 31；ຊາວພັນ → 20000；没有十百千的（ศูนย์ แปด ...）逐个换"""
    toks = re.findall("|".join(sorted(map(re.escape, list(TL_D) + list(TL_U)), key=len, reverse=True)), run)
    if not any(t in TL_U for t in toks):
        return "".join(str(TL_D[t]) for t in toks)
    total, section, cur = 0, 0, None
    for t in toks:
        if t in TL_D:
            cur = TL_D[t]
            continue
        u = TL_U[t]
        if u == 20:                                   # ຊາວ = 二十
            section += 20
        elif u == 1000000:
            total = (total + section + (cur or 0) or 1) * u
            section = 0
        elif 0 < section < u:                         # ຊາວພັນ、ໜຶ່ງຮ້ອຍຫ້າສິບຫ້າພັນ：前面整段乘这个单位
            section = (section + (cur or 0)) * u
        else:
            section += (1 if cur is None else cur) * u
        cur = None
    return str(total + section + (cur or 0))



CJK_D = {"零": 0, "〇": 0, "一": 1, "二": 2, "两": 2, "兩": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9,
         "영": 0, "공": 0, "일": 1, "이": 2, "삼": 3, "사": 4, "오": 5, "육": 6, "륙": 6, "칠": 7, "팔": 8, "구": 9}
CJK_U = {"十": 10, "百": 100, "千": 1000, "万": 10000, "萬": 10000, "십": 10, "백": 100, "천": 1000, "만": 10000}


def cjk_to_int(run):
    """一千二百五十 → 1250；没有十百千万的（零九一二）逐个换"""
    if not any(c in CJK_U for c in run):
        return "".join(str(CJK_D[c]) for c in run if c in CJK_D)
    total, section, cur = 0, 0, 0
    for c in run:
        if c in CJK_D:
            cur = CJK_D[c]
        elif c in CJK_U:
            u = CJK_U[c]
            if u == 10000:
                total += (section + cur) * u
                section, cur = 0, 0
            else:
                section += (cur or 1) * u
                cur = 0
    return str(total + section + cur)


def digits(s, lang):
    s = unicodedata.normalize("NFKC", s)
    s = s.translate(str.maketrans("໐໑໒໓໔໕໖໗໘໙๐๑๒๓๔๕๖๗๘๙", "01234567890123456789"))
    if lang == "zh":
        s = s.replace("百分之", "%")    # “百分之五十七”里的“百”不是数
    if lang in ("zh", "ja"):
        s = re.sub(r"[零〇一二两兩三四五六七八九十百千万萬]+", lambda m: cjk_to_int(m.group()), s)
    if lang == "ko":
        # 只换连着的汉字数词（천이백오십），不碰单个谚文（이 = “这/二”太常见）
        s = re.sub(r"[영공일이삼사오육칠팔구십백천만]{2,}", lambda m: cjk_to_int(m.group()) if any(c in CJK_U for c in m.group()) else m.group(), s)
    if lang in ("th", "lo"):
        s = _TL_RE.sub(lambda m: " " + tl_to_int(m.group()) + " ", s)
    return "".join(re.findall(r"\d", s))


def groups(s, lang):
    s = unicodedata.normalize("NFKC", s)
    s = s.translate(str.maketrans("໐໑໒໓໔໕໖໗໘໙๐๑๒๓๔๕๖๗๘๙", "01234567890123456789"))
    return re.findall(r"\d+", s)


def edit(r, h):
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)]


def units(s, lang):
    """整句比较单位：英越按词，其他按字；数字统一成阿拉伯数字串后参与比较"""
    s = unicodedata.normalize("NFKC", s).lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    return s.split() if lang in ("en", "vi") else list(s.replace(" ", ""))


_REPEAT = re.compile(r"(.{4,}?)\1{2,}", re.S)


def collapse(hyp):
    """Whisper 偶尔把一句（或“、2”）重复几十遍：连续重复 3 次以上的片段只留一份，免得一句把整体错误率拉高"""
    prev = None
    while prev != hyp:
        prev, hyp = hyp, _REPEAT.sub(r"\1", hyp)
    return hyp


def score(ref, hyp, lang):
    hyp = collapse(hyp)
    rd, hd = digits(ref, lang), digits(hyp, lang)
    # 一句的数字错误最多算它自己数字个数那么多（多听出来的不无限累加）
    return dict(de=min(edit(rd, hd), len(rd)), dn=len(rd), ok=rd == hd,
                se=min(edit(units(ref, lang), units(hyp, lang)), len(units(ref, lang))), sn=len(units(ref, lang)))


def summary(rows):
    de = sum(r["de"] for r in rows) / max(sum(r["dn"] for r in rows), 1)
    se = sum(r["se"] for r in rows) / max(sum(r["sn"] for r in rows), 1)
    ok = sum(r["ok"] for r in rows) / len(rows)
    return dict(de=100 * de, se=100 * se, ok=100 * ok)


def run(lang, sents, variant):
    rows = []
    t_tts = dur = 0.0
    for i, ref in enumerate(sents):
        text = verbalize(ref, lang) if variant == "spoken" else ref
        t0 = time.time()
        x, sr = say(lang, text)
        t_tts += time.time() - t0
        dur += len(x) / sr
        if i < 8:
            sf.write(OUT / f"{lang}-{variant}-{i:02d}.wav", x, sr)
        hyp = listen(lang, x, sr)
        rows.append(dict(ref=ref, said=text, hyp=hyp, **score(ref, hyp, lang)))
    return dict(rows=rows, **summary(rows), rtf=t_tts / max(dur, 1e-6))


res = {}
RESCORE = "--rescore" in sys.argv   # 只按已有逐条结果（输出目录/*.jsonl）重算指标和报告，不重新念、不重新听
for lang in LANGS:
    sents = number_sentences(lang, N)
    for v in (["spoken"] if ONLY_SPOKEN else ["raw", "spoken"] if WITH_SPOKEN else ["raw"]):
        if RESCORE:
            rows = [json.loads(x) for x in open(OUT / f"{lang}-{v}.jsonl", encoding="utf-8")]
            rows = [dict(r, **score(r["ref"], r["hyp"], lang)) for r in rows]
            r = dict(rows=rows, **summary(rows), rtf=float("nan"))
        else:
            r = run(lang, sents, v)
        res[(lang, v)] = r
        print(f"{lang} {v}: 数字错 {r['de']:.1f}%  数字全对 {r['ok']:.0f}%  整句错 {r['se']:.1f}%  实时率 {r['rtf']:.2f}", flush=True)
        with open(OUT / f"{lang}-{v}.jsonl", "w", encoding="utf-8") as fo:
            for row in r["rows"]:
                fo.write(json.dumps(row, ensure_ascii=False) + "\n")

NAME = {"en": "英语", "zh": "中文", "ja": "日语", "ko": "韩语", "vi": "越南语", "lo": "老挝语", "th": "泰语"}
with open(REPORT, "w", encoding="utf-8") as fo:
    fo.write(f"# 朗读念数字回听测试（每种语言 {N} 句：价格、钟点、电话、航班/型号、日期、百分比、小数、年份、房号、距离）\n\n")
    fo.write("念：App 同款离线朗读（英日韩越 Supertonic 3、中文 Matcha、老挝/泰 MMS）；听：Whisper turbo 指定语言。只作相对比较。\n\n")
    fo.write("| 语言 | 念法 | 数字错误率 | 数字全对的句子 | 整句错误率 |\n|---|---|---|---|---|\n")
    for (lang, v), r in res.items():
        fo.write(f"| {NAME[lang]} | {'原样念' if v == 'raw' else '数字先写成读法'} | {r['de']:.1f}% | {r['ok']:.0f}% | {r['se']:.1f}% |\n")
    fo.write("\n## 听错的例子（每种念法前 8 条）\n")
    for (lang, v), r in res.items():
        bad = [x for x in r["rows"] if not x["ok"]][:8]
        if not bad:
            continue
        fo.write(f"\n**{NAME[lang]} · {'原样念' if v == 'raw' else '数字先写成读法'}**\n\n")
        for x in bad:
            fo.write(f"- {x['ref']} → {x['hyp']}\n")
