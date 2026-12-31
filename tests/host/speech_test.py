"""用真实模型测试：朗读→识别往返、断句、各环节耗时。配置方式与 App（Speaker.kt / SpeechRecognizer.kt）一致。

用法：python3 speech_test.py 模型目录 [报告.md]
"""
import json
import re
import sys
import time
import unicodedata
from pathlib import Path

import numpy as np
import sherpa_onnx

ROOT = Path(sys.argv[1])
REPORT = Path(sys.argv[2]) if len(sys.argv) > 2 else None
THREADS = 2
results = []
failures = []


def find(pattern: str) -> Path:
    hits = sorted(ROOT.rglob(pattern), key=lambda p: len(str(p)))
    if not hits:
        raise FileNotFoundError(pattern)
    return hits[0]


def find_onnx(dir_glob: str, prefix: str) -> str:
    d = next(p for p in ROOT.rglob(dir_glob) if p.is_dir())
    int8 = sorted(d.rglob(f"{prefix}*.int8.onnx"))
    plain = sorted(d.rglob(f"{prefix}*.onnx"))
    return str((int8 or plain)[0])


def resample(x: np.ndarray, sr: int, target: int = 16000) -> np.ndarray:
    if sr == target:
        return x.astype(np.float32)
    n = int(len(x) * target / sr)
    return np.interp(np.linspace(0, len(x) - 1, n), np.arange(len(x)), x).astype(np.float32)


# ---------- 比较前的规范化（参考文本和识别结果做完全相同的处理） ----------
# 识别模型开了逆文本规范化（ITN），会把“十時”写成“10時”、“ten”写成“10”。这只是写法不同，
# 不是识别错误，所以比较前把数字统一成阿拉伯数字：全角/半角先统一（NFKC），
# 再把汉字数字（〇零一…九十百千，两）和英语数词（zero … ninety-nine）换成阿拉伯数字。
# “万/億”等大单位不换，两边保持原样（“一万”→“1万”，“1万”→“1万”），依然一致。
_CN_DIGIT = {"〇": 0, "零": 0, "一": 1, "二": 2, "两": 2, "兩": 2, "三": 3, "四": 4, "五": 5,
             "六": 6, "七": 7, "八": 8, "九": 9}
_CN_UNIT = {"十": 10, "百": 100, "千": 1000}
_CN_NUM_RE = re.compile("[" + "".join(_CN_DIGIT) + "".join(_CN_UNIT) + "]+")


def _cn_to_int(run: str) -> str:
    """汉字数字串 → 阿拉伯数字串。没有单位的（如“二〇二六”）逐位转换。"""
    if not any(c in _CN_UNIT for c in run):
        return "".join(str(_CN_DIGIT[c]) for c in run)
    total, cur = 0, None
    for c in run:
        if c in "〇零" and total and cur is None:  # “一百零五”里的“零”只是占位
            continue
        if c in _CN_DIGIT:
            if cur is not None:  # 连续两个数字（如“三四十”），无法按单位解析，退回逐位
                return "".join(str(_CN_DIGIT[x]) if x in _CN_DIGIT else x for x in run)
            cur = _CN_DIGIT[c]
        else:
            total += (1 if cur is None else cur) * _CN_UNIT[c]
            cur = None
    return str(total + (cur or 0))


_EN_ONES = ["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"]
_EN_TENS = {"twenty": 20, "thirty": 30, "forty": 40, "fifty": 50, "sixty": 60, "seventy": 70, "eighty": 80, "ninety": 90}
_EN_NUM_RE = re.compile(
    r"\b(?:(" + "|".join(_EN_TENS) + r")(?:[\s-]+(" + "|".join(_EN_ONES[1:10]) + r"))?|(" + "|".join(_EN_ONES) + r"))\b")


def _en_to_int(m: "re.Match") -> str:
    if m.group(3):
        return str(_EN_ONES.index(m.group(3)))
    return str(_EN_TENS[m.group(1)] + (_EN_ONES.index(m.group(2)) if m.group(2) else 0))


def norm(s: str) -> str:
    s = unicodedata.normalize("NFKC", s).lower()  # 全角→半角、兼容字符统一、大小写统一
    s = _CN_NUM_RE.sub(lambda m: _cn_to_int(m.group(0)), s)
    s = _EN_NUM_RE.sub(_en_to_int, s)
    return "".join(ch for ch in s if unicodedata.category(ch)[0] in "LN")  # 去掉标点和空白


def cer(ref: str, hyp: str) -> float:
    r, h = norm(ref), norm(hyp)
    if not r:
        return 0.0
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)] / len(r)


# ---------- 加载模型（与 App 相同的文件查找规则） ----------
t = time.time()
sense = sherpa_onnx.OfflineRecognizer.from_sense_voice(
    model=find_onnx("sherpa-onnx-sense-voice*", "model"), tokens=str(find("sherpa-onnx-sense-voice*/tokens.txt")),
    language="auto", use_itn=True, num_threads=THREADS)
# 越南语（两档相同）：Zipformer 30M；其 decoder 只有 decoder.onnx（非 int8），find_onnx 会回退
vi_dir = "sherpa-onnx-zipformer-vi*"
asr_vi = sherpa_onnx.OfflineRecognizer.from_transducer(
    encoder=find_onnx(vi_dir, "encoder"), decoder=find_onnx(vi_dir, "decoder"), joiner=find_onnx(vi_dir, "joiner"),
    tokens=str(find("sherpa-onnx-zipformer-vi*/tokens.txt")), num_threads=THREADS, model_type="transducer")
th_dir = "sherpa-onnx-zipformer-thai*"
asr_th = sherpa_onnx.OfflineRecognizer.from_transducer(
    encoder=find_onnx(th_dir, "encoder"), decoder=find_onnx(th_dir, "decoder"), joiner=find_onnx(th_dir, "joiner"),
    tokens=str(find("sherpa-onnx-zipformer-thai*/tokens.txt")), num_threads=THREADS, model_type="transducer")
ja_dir = find("sherpa-onnx-nemo-haas-ja*/tokens.txt").parent
# D-013L：日语换 HAAS v1.5（decoder/joiner 只有普通 .onnx，128 维特征，同 App ModelCatalog.NEMO_FEAT128）
asr_ja = sherpa_onnx.OfflineRecognizer.from_transducer(
    encoder=find_onnx("sherpa-onnx-nemo-haas-ja*", "encoder"), decoder=find_onnx("sherpa-onnx-nemo-haas-ja*", "decoder"),
    joiner=find_onnx("sherpa-onnx-nemo-haas-ja*", "joiner"), tokens=str(ja_dir / "tokens.txt"),
    model_type="nemo_transducer", num_threads=THREADS,
    feature_dim=128 if "v1.5" in ja_dir.name else 80)
asr_load = time.time() - t

# 中文朗读：Piper 小雅（VITS），配置与 App 的 Speaker.engineFor 一致（D-001R：发音表只有拼音，英文词和字母不念）。
# 若模型目录里没有小雅（例如只准备了部分模型），跳过中文朗读相关测试。
t = time.time()
tts_zh = None
try:
    mdir = find("vits-piper-zh_CN-xiao_ya-medium-int8/lexicon.txt").parent
    tts_zh = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(
        model=sherpa_onnx.OfflineTtsModelConfig(
            vits=sherpa_onnx.OfflineTtsVitsModelConfig(
                model=str(mdir / "zh_CN-xiao_ya-medium.onnx"), lexicon=str(mdir / "lexicon.txt"), tokens=str(mdir / "tokens.txt")),
            num_threads=THREADS),
        rule_fsts=",".join(str(mdir / f) for f in ["phone.fst", "date.fst", "number.fst"])))
except FileNotFoundError:
    pass
sdir = "sherpa-onnx-supertonic-3*"
tts_st = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(
    model=sherpa_onnx.OfflineTtsModelConfig(
        supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
            duration_predictor=find_onnx(sdir, "duration_predictor"), text_encoder=find_onnx(sdir, "text_encoder"),
            vector_estimator=find_onnx(sdir, "vector_estimator"), vocoder=find_onnx(sdir, "vocoder"),
            tts_json=str(find(sdir + "/tts.json")), unicode_indexer=str(find(sdir + "/unicode_indexer.bin")),
            voice_style=str(find(sdir + "/voice.bin"))),
        num_threads=THREADS)))
tts_load = time.time() - t


def load_wav16k(path) -> np.ndarray:
    import wave
    with wave.open(str(path)) as f:
        sr = f.getframerate()
        x = np.frombuffer(f.readframes(f.getnframes()), dtype=np.int16).astype(np.float32) / 32768
    return resample(x, sr)


def speak(lang: str, text: str):
    t = time.time()
    if lang == "zh":
        if tts_zh is None:
            raise RuntimeError("电脑上没有中文离线朗读模型（小雅）")
        audio = tts_zh.generate(text, sid=0, speed=1.0)
    else:
        cfg = sherpa_onnx.GenerationConfig()
        cfg.extra["lang"] = lang
        # Supertonic 合成时会加随机噪声，默认每次结果不同，导致测试时好时坏；固定种子让测试可复现
        cfg.extra["seed"] = "20260101"
        audio = tts_st.generate(text, cfg)
    dt = time.time() - t
    samples = np.array(audio.samples, dtype=np.float32)
    return samples, audio.sample_rate, dt


def recognize(rec, samples16: np.ndarray):
    t = time.time()
    s = rec.create_stream()
    s.accept_waveform(16000, samples16)
    rec.decode_stream(s)
    text = re.sub(r"<\|[^|]*\|>", "", s.result.text).strip()
    # 与 App 的 SpeechRecognizer.cleanup 一致：全大写输出转成正常大小写
    letters = [c for c in text if c.isalpha()]
    if rec is not sense and len(letters) >= 3 and sum(c.isupper() for c in letters) > 0.8 * len(letters):
        text = text.lower()
        text = text[:1].upper() + text[1:]
    return text, time.time() - t


# ---------- 1. 朗读 → 识别 往返测试 ----------
SENTENCES = {
    "zh": ["你好，请问最近的地铁站怎么走？", "这个多少钱？可以便宜一点吗？", "我明天上午十点要去机场。"],
    "en": ["Excuse me, how do I get to the nearest subway station?", "How much is this? Can you give me a discount?",
           "I need to be at the airport at ten tomorrow morning."],
    "ja": ["すみません、一番近い駅はどこですか。", "これはいくらですか。少し安くなりますか。", "明日の朝十時に空港へ行きます。"],
    "vi": ["Xin lỗi, ga tàu điện ngầm gần nhất ở đâu?", "Cái này bao nhiêu tiền? Có thể bớt một chút không?",
           "Tôi cần đến sân bay lúc mười giờ sáng mai."],
    # 韩语句子不含数字（避免“열 시/10시”写法差异）
    "ko": ["실례합니다, 가장 가까운 지하철역이 어디예요?", "이거 얼마예요? 좀 깎아 주실 수 있어요?",
           "내일 아침에 공항에 가야 해요."],
}
# 与 App 标准档一致：中文/英语用 SenseVoice，日语用 HAAS，越南语用 Zipformer 30M，韩语也用 SenseVoice（2026-12-15 起）
REC = {"zh": sense, "en": sense, "ja": asr_ja, "vi": asr_vi, "ko": sense}
if tts_zh is None:
    del SENTENCES["zh"]
for lang, texts in SENTENCES.items():
    errs = []
    for text in texts:
        try:
            wav, sr, tts_dt = speak(lang, text)
            dur = len(wav) / sr
            hyp, asr_dt = recognize(REC[lang], resample(wav, sr))
            e = cer(text, hyp)
            errs.append(e)
            results.append(dict(test=f"朗读→识别 {lang}", ok=e < 0.5, ref=text, hyp=hyp, cer=round(e, 3),
                                audio_s=round(dur, 2), tts_s=round(tts_dt, 2), asr_s=round(asr_dt, 2)))
        except Exception as ex:  # noqa: BLE001
            errs.append(1.0)
            results.append(dict(test=f"朗读→识别 {lang}", ok=False, error=str(ex)))
    avg = sum(errs) / len(errs)
    results.append(dict(test=f"朗读→识别 {lang} 平均字错误率", ok=avg < 0.25, cer=round(avg, 3)))
    if avg >= 0.25:
        failures.append(f"{lang} 往返平均误差 {avg:.2f}")

# ---------- 1a. 中文朗读里夹英文单词 ----------
# 12-27 起中文朗读换成 Piper 小雅：它的发音表只有拼音，英文词和字母不念（屏幕照常显示）。
# 用户看过说明后在卡片上选了“只用小雅”（D-002R），所以英文词念没念出来只记录、不算失败；
# 改成查：夹了英文词，前后的中文照样要念清楚，不能整句没声或念乱。
if tts_zh is not None:
    for text, words in [("我今天去了Starbucks，买了一杯coffee。", ["starbucks", "coffee"]),
                        ("帮我打开WiFi，然后发一个message给他。", ["wifi", "message"])]:
        wav, sr, _ = speak("zh", text)
        hyp, _ = recognize(sense, resample(wav, sr))
        flat = re.sub(r"[^a-z]", "", hyp.lower())
        got = [w for w in words if w in flat]
        zh_ref = "".join(c for c in text if "\u4e00" <= c <= "\u9fff")
        zh_hyp = "".join(c for c in hyp if "\u4e00" <= c <= "\u9fff")
        e = cer(zh_ref, zh_hyp)
        ok = e < 0.35
        results.append(dict(test="中文朗读夹英文单词（中文部分要念清楚；英文词只记录）", ok=ok, ref=text, hyp=hyp,
                            zh_cer=round(e, 3), english_heard=got))
        if not ok:
            failures.append(f"中文朗读夹英文词时中文部分没念清楚：{text} → {hyp}")

# ---------- 1b. 中文识别（中文没有离线朗读，用 SenseVoice 自带的测试录音） ----------
if tts_zh is None:
    zh_wav = find("sherpa-onnx-sense-voice*/test_wavs/zh.wav")
    x16 = load_wav16k(zh_wav)
    hyp, dt = recognize(sense, x16)
    ok = len(norm(hyp)) > 3 and any("\u4e00" <= c <= "\u9fff" for c in hyp)
    results.append(dict(test="中文识别 zh.wav（自带录音）", ok=ok, hyp=hyp, audio_s=round(len(x16) / 16000, 2), asr_s=round(dt, 2)))
    if not ok:
        failures.append("中文识别 zh.wav")

# ---------- 2. 泰语识别（没有离线朗读，用模型自带的测试录音） ----------
import wave
for w in sorted(next(p for p in ROOT.rglob(th_dir) if p.is_dir()).rglob("test_wavs/*.wav"))[:2]:
    with wave.open(str(w)) as f:
        sr = f.getframerate()
        x = np.frombuffer(f.readframes(f.getnframes()), dtype=np.int16).astype(np.float32) / 32768
    hyp, dt = recognize(asr_th, resample(x, sr))
    ok = len(norm(hyp)) > 3 and any("฀" <= c <= "๿" for c in hyp)
    results.append(dict(test=f"泰语识别 {w.name}", ok=ok, hyp=hyp, audio_s=round(len(x) / sr, 2), asr_s=round(dt, 2)))
    if not ok:
        failures.append(f"泰语识别 {w.name}")

# ---------- 2b. 老挝语 / 印地语 / 马来语（与 App 标准档一致）：朗读 → 识别往返 + Whisper 语种判断 ----------
# 印地语、马来语：Supertonic 3 朗读（马来语按印尼语 id 念）→ 各自的专用模型识别（D-001HM 起，原来是 Omnilingual 300M）；
# 老挝语：MMS 老挝语朗读 → 泰语 Zipformer 识别（App 同款，输出泰文）；比较时把泰文换写成老挝文（th2lo）只为算错误率。
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "bench"))
from th2lo import th2lo  # noqa: E402


def cer_m(ref: str, hyp: str) -> float:
    """与 cer 相同，但保留组合符号（印地语元音符号、老挝语元音/声调符号是 M 类字符）"""
    k = lambda s: "".join(ch for ch in unicodedata.normalize("NFKC", s).lower() if unicodedata.category(ch)[0] in "LNM")  # noqa: E731
    r, h = k(ref), k(hyp)
    if not r:
        return 0.0
    d = list(range(len(h) + 1))
    for i, rc in enumerate(r, 1):
        prev, d[0] = d[0], i
        for j, hc in enumerate(h, 1):
            prev, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, prev + (rc != hc))
    return d[len(h)] / len(r)


NEW_SENT = {
    "hi": ["माफ़ कीजिए, सबसे नज़दीकी मेट्रो स्टेशन कहाँ है?", "यह कितने का है? क्या थोड़ा सस्ता कर सकते हैं?"],
    "ms": ["Maaf, di manakah stesen kereta api yang paling dekat?", "Berapa harga ini? Boleh kurang sedikit?"],
    "lo": ["ຂໍໂທດ, ສະຖານີລົດໄຟທີ່ໃກ້ທີ່ສຸດຢູ່ໃສ?", "ອັນນີ້ລາຄາເທົ່າໃດ? ຫຼຸດໄດ້ບໍ່?"],
    # 阿拉伯语（D-001A）：Supertonic 3 原生 ar 朗读；App 识别用 Cohere Transcribe Arabic（2.9 GB，超过 CI 模型缓存，不进清单，
    # 已在 arabic-bench 用同版本 sherpa-onnx 实测），这里用清单里有的 Omnilingual 300M 代替，只验证朗读清楚、语种判断对
    "ar": ["عفواً، أين أقرب محطة مترو؟", "كم سعر هذا؟ هل يمكن أن تخفض السعر قليلاً؟"],
    # 俄语（D-004R）：Supertonic 3 原生 ru 朗读 → App 快速档同款 GigaAM v4 识别（模型缓存里没有这个包时这一语言跳过）
    "ru": ["Извините, где находится ближайшая станция метро?", "Сколько это стоит? Можно немного дешевле?"],
}
# 印地语：Omnilingual 不能指定语种，有时把印地语写成乌尔都文（口语相同、文字不同）。App 遇到这种结果会用翻译模型
# 改写成天城文（OfflineTranslator.urduToHindi，整条流程测试 e2e_test.py 覆盖），所以这里单独记录、不计入字错误率
NEW_LIMIT = {"hi": 0.3, "ms": 0.3, "lo": 0.6, "ar": 0.3, "ru": 0.2}
try:
    t = time.time()
    omni = sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(
        model=find_onnx("sherpa-onnx-omnilingual-asr-1600-languages-300M*", "model"),
        tokens=str(find("sherpa-onnx-omnilingual-asr-1600-languages-300M*/tokens.txt")), num_threads=THREADS)
    # D-001HM：印地语、马来语用 App 现在真用的专用识别模型（IndicConformer / Scicom Tiny），阿拉伯语照旧用清单里的 Omnilingual
    rec_hi = sherpa_onnx.OfflineRecognizer.from_nemo_ctc(
        model=find_onnx("asr-hi-indicconf", "model"), tokens=str(find("asr-hi-indicconf/**/tokens.txt")), num_threads=THREADS)
    rec_ms = sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=find_onnx("asr-ms-scicom", "encoder"), decoder=find_onnx("asr-ms-scicom", "decoder"), joiner=find_onnx("asr-ms-scicom", "joiner"),
        tokens=str(find("asr-ms-scicom/**/tokens.txt")), num_threads=THREADS, model_type="transducer")
    NEW_REC = {"hi": rec_hi, "ms": rec_ms}
    mms_lo = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=str(find("vits-mms-lao/model.onnx")), tokens=str(find("vits-mms-lao/tokens.txt"))),
        num_threads=THREADS)))
    wd = next(p for p in ROOT.rglob("sherpa-onnx-whisper-base") if p.is_dir())
    slid = sherpa_onnx.SpokenLanguageIdentification(sherpa_onnx.SpokenLanguageIdentificationConfig(
        whisper=sherpa_onnx.SpokenLanguageIdentificationWhisperConfig(
            encoder=str(sorted(wd.glob("base-encoder*.onnx"), key=lambda p: ".int8." not in p.name)[0]),
            decoder=str(sorted(wd.glob("base-decoder*.onnx"), key=lambda p: ".int8." not in p.name)[0])),
        num_threads=THREADS))
    results.append(dict(test="新语言模型加载（Omnilingual 300M / MMS 老挝语 / Whisper base 语种）", ok=True,
                        load_s=round(time.time() - t, 1)))
    # 老挝语偶尔被判成缅甸语（my，CI 9342289）：App 的 pickLangWhisper 把不在这一对里的结果归给这一对里的新语言，照样对
    # 老挝语也被判成过越南语（vi，PR #16 run 49805534583，MMS 朗读每次不同）：App 的 WHISPER_FAMILY 里老挝一族本来就含 th/km/vi
    LID_OK = {"hi": {"hi", "ur"}, "ms": {"ms", "id", "jw"}, "lo": {"lo", "th", "km", "vi", "my"}, "ar": {"ar"}, "en": {"en"},
              "ru": {"ru", "uk", "be", "bg"}}   # App 的 pickLangWhisper：不在这一对里的结果归给这一对里的新语言
    asr_ru = None
    ru_dirs = [p for p in ROOT.glob("asr-ru-gigaam4") if p.is_dir()]
    if ru_dirs:
        asr_ru = sherpa_onnx.OfflineRecognizer.from_nemo_ctc(
            model=str(sorted(ru_dirs[0].rglob("model*.onnx"))[0]), tokens=str(next(ru_dirs[0].rglob("tokens.txt"))), num_threads=THREADS)
    for lang, texts in NEW_SENT.items():
        if lang == "ru" and asr_ru is None:
            results.append(dict(test="朗读→识别 ru", ok=True, note="模型缓存里没有 asr-ru-gigaam4，跳过"))
            continue
        errs = []
        for text in texts:
            t = time.time()
            if lang == "lo":
                audio = mms_lo.generate(text, sherpa_onnx.GenerationConfig())
            else:
                cfg = sherpa_onnx.GenerationConfig()
                cfg.extra["lang"] = "id" if lang == "ms" else lang
                cfg.extra["seed"] = "20260101"
                audio = tts_st.generate(text, cfg)
            tts_dt = time.time() - t
            x16 = resample(np.array(audio.samples, dtype=np.float32), audio.sample_rate)
            hyp, asr_dt = recognize(asr_th if lang == "lo" else asr_ru if lang == "ru" else NEW_REC.get(lang, omni), x16)
            hyp = hyp.replace("<unk>", "")
            if lang == "lo":
                hyp = th2lo(hyp)
            # 整句或部分写成乌尔都文（两种文字混着出也见过）：App 都会改写成天城文（SpeechRecognizer.hasArabicScript）
            urdu = lang == "hi" and sum("\u0600" <= c <= "\u06ff" for c in hyp) >= 2
            e = cer_m(text, hyp)
            if not urdu:
                errs.append(e)
            st = slid.create_stream()
            st.accept_waveform(16000, x16)
            got = slid.compute(st)
            results.append(dict(test=f"朗读→识别 {lang}", ok=urdu or e < 0.7, ref=text, hyp=hyp, cer=round(e, 3),
                                tts_s=round(tts_dt, 2), asr_s=round(asr_dt, 2), whisper_lang=got))
            results.append(dict(test=f"Whisper 语种判断 {lang}", ok=got in LID_OK[lang], got=got))
            if urdu:
                results.append(dict(test="印地语（部分）被写成乌尔都文（App 会用翻译模型改写成天城文，见 e2e）", ok=True, hyp=hyp))
            if got not in LID_OK[lang]:
                failures.append(f"Whisper 把 {lang} 判成 {got}")
        avg = sum(errs) / len(errs) if errs else 0.0
        # 印地语两句都被写成乌尔都文时没有可算的句子：这种情况 App 会改写成天城文（e2e 覆盖），不算失败
        all_urdu = not errs and lang == "hi"
        ok = all_urdu or (bool(errs) and avg < NEW_LIMIT[lang])
        results.append(dict(test=f"朗读→识别 {lang} 平均字错误率", ok=ok, cer=round(avg, 3),
                            note="全部被写成乌尔都文，未计入" if all_urdu else ""))
        if not ok:
            failures.append(f"{lang} 往返平均误差 {avg:.2f}")
except Exception as ex:  # noqa: BLE001
    import traceback
    traceback.print_exc()
    results.append(dict(test="新语言（老挝/印地/马来）", ok=False, error=f"{type(ex).__name__}: {ex}"))
    failures.append(f"新语言测试出错：{ex}")

# ---------- 3. 断句测试：句内短停顿不应切开，句间长停顿应切开 ----------
def vad_segments(samples16: np.ndarray, silence: float):
    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = str(find("silero_vad.onnx"))
    cfg.silero_vad.threshold = 0.5
    cfg.silero_vad.min_silence_duration = silence
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.window_size = 512
    cfg.silero_vad.max_speech_duration = 25
    cfg.sample_rate = 16000
    vad = sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=60)
    segs = []
    for i in range(0, len(samples16), 512):
        chunk = samples16[i:i + 512]
        if len(chunk) < 512:
            chunk = np.pad(chunk, (0, 512 - len(chunk)))
        vad.accept_waveform(chunk)
        while not vad.empty():
            segs.append(np.array(vad.front.samples))
            vad.pop()
    vad.flush()
    while not vad.empty():
        segs.append(np.array(vad.front.samples))
        vad.pop()
    return [s for s in segs if len(s) > 16000 // 4]


a, sr, _ = speak("en", "Good morning. I would like to check in.")
b, _, _ = speak("en", "My reservation is under the name Wang.")
def trim(x: np.ndarray) -> np.ndarray:
    """去掉朗读音频首尾自带的静音，才能精确控制句间停顿"""
    idx = np.where(np.abs(x) > 0.01)[0]
    return x[idx[0]:idx[-1] + 1]


a, b = trim(resample(a, sr)), trim(resample(b, sr))
gap = lambda s: np.zeros(int(16000 * s), dtype=np.float32)  # noqa: E731
lead = gap(0.5)
for name, audio, expect in [
    ("两句之间停 1.5 秒 → 应切成 2 句", np.concatenate([lead, a, gap(1.5), b, gap(1.0)]), 2),
    ("句中停 0.3 秒 → 应保持 1 句", np.concatenate([lead, a, gap(0.3), b, gap(1.0)]), 1),
]:
    n = len(vad_segments(audio, 0.7))
    ok = n == expect
    results.append(dict(test=f"断句（停顿阈值 0.7 秒）：{name}", ok=ok, segments=n))
    if not ok:
        failures.append(f"断句：{name}，实际 {n} 段")

# ---------- 4. 整句识别后交给翻译的输入（供 MT 测试使用） ----------
summary = dict(asr_load_s=round(asr_load, 1), tts_load_s=round(tts_load, 1), results=results, failures=failures)
out = json.dumps(summary, ensure_ascii=False, indent=1)
print(out)
if REPORT:
    lines = ["## 语音识别 / 朗读 / 断句测试", "",
             f"模型加载：识别 {summary['asr_load_s']} 秒，朗读 {summary['tts_load_s']} 秒", "",
             "| 测试 | 结果 | 详情 |", "| --- | --- | --- |"]
    for r in results:
        detail = {k: v for k, v in r.items() if k not in ("test", "ok")}
        lines.append(f"| {r['test']} | {'通过' if r['ok'] else '失败'} | {json.dumps(detail, ensure_ascii=False)} |")
    REPORT.write_text("\n".join(lines) + "\n", encoding="utf-8")
sys.exit(1 if failures else 0)
