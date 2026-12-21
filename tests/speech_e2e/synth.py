#!/usr/bin/env python3
"""整链路测试：合成语音补缺——克隆真人母语者音色，把口语台词念得像真人、语速接近/快于真人口语。

只在 GitHub Actions 里跑（本地容器拦了 huggingface.co）。真人录音是主力（fetch_real.py），
这里只补真人语料里少见的内容（日常闲聊、连珠炮、旅行、方言、亲密类台词），量不大。

模型：k2-fsa/OmniVoice（小米，Apache-2.0，600+ 语言零样本音色克隆，CPU float32 可跑）。
音色：release speech-e2e 里 real-{lang}.tar.gz 的 {lang}/voices.jsonl（每语 16 条真人片段，男女各半）。
台词：先找 tests/speech_e2e/scripts/{lang}.jsonl，再找 tests/asian4/scripts/{lang}.jsonl，都没有就跳过。

用法：
  python3 tests/speech_e2e/synth.py --lang ja --real real --out synth [--shard 1/4] [--asr 模型目录]   # 合成
  python3 tests/speech_e2e/synth.py --lang ja --merge parts --out synth          # 合并各分片
  python3 tests/speech_e2e/synth.py --lang ja --out synth --check --asr 模型目录   # 回听抽查 40 句
  python3 tests/speech_e2e/synth.py --summary synth synth-summary.md             # 汇总各语 stats.json
  python3 tests/speech_e2e/synth.py --plan "ja ko xx"                            # 有台词的语言及分片（JSON）

CPU 上 OmniVoice 16 步的实时率约 11（合成 1 秒音频要 11 秒），所以每语按音频条数分片，多台机器并行。
合成时每条都用 Whisper（sherpa-onnx，App 之外的识别模型）回听一遍：整句没对上的换随机种子重做一次、取错得少的。

输出（每种语言，wav 路径相对 synth/{lang}/）：
  synth/{lang}/manifest.jsonl  每行 {"id":"<台词id>@n","lang","corpus":"synth","style":<cat>,"text","zh","en",
                                "keys","dlg","spk","rate":"n|f|vf","voice":<参考片段id>,"gender","dur","wav",
                                "speed":<相对真人口语语速的倍率>,"spoken":<送进模型的文本>,"model","gen",
                                "check_err":<回听字/词错误率，0–1>}
  synth/{lang}/failed.jsonl    重试后仍失败/时长异常的句子
  synth/{lang}/listen.jsonl    每条的回听明细（原文、识别结果、漏/多/错各几个）
  synth/{lang}/check.jsonl     回听抽查 40 句台词的明细
  synth/{lang}/stats.json      句数、时长、语速、实时率、回听错误率、真人语速对照
  synth/{lang}/wav/{id}@{rate}.wav   16 kHz 单声道 16-bit

语速三档：n = 该语种真人口语的平均语速；f = 1.3 倍；vf = 1.5 倍（只给 cat 为 fast 的台词）。
12-15 后为入口测试新写的台词（set = dev / held / held2，dialogue_entry.py 用）只要 n 一档
（D-010：每语约 210 句，CPU 实时率约 10，三档全做要多两倍算力；入口测试看的是“从录音能不能进语境”，常速够用）；
同组里的普通对照对话 D-011 第 6 项起也合成。--sets dev,held,held2 只合成这几组（老台词直接沿用 release 里的，不因音色表变化重做）。
没有时长控制的引擎（Chatterbox 等，eng.tempo_post）：n 档原样，f / vf 档合成后用保持音高的变速（WSOLA）加快到 1.3 / 1.5 倍。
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
LANGS = ["zh", "en", "ja", "ko", "vi", "th", "lo", "hi", "ms"]
LANG_ZH = {"zh": "中文", "en": "英语", "ja": "日语", "ko": "韩语", "vi": "越南语", "th": "泰语", "hi": "印地语",
           "ms": "马来语", "lo": "老挝语"}
RATE_MULT = {"n": 1.0, "f": 1.3, "vf": 1.5}
CHAR_LANGS = {"zh", "ja", "th", "ko", "lo"}      # 语速和错误率按“字”算的语言；其余按空格分的“词”
OUT_SR = 16000
GEN_VER = 3                                 # 改了生成方式就加一，旧结果会重做
MODEL_ID = "k2-fsa/OmniVoice"
ENGINE = {lang: "omnivoice" for lang in LANGS}   # 每语用哪个模型；某语种质量不行时在这里换
SCRIPT_DIRS = os.environ["SYNTH_SCRIPTS"].split(",") if os.environ.get("SYNTH_SCRIPTS") else \
    ["tests/speech_e2e/scripts", "tests/asian4/scripts", "tests/speech_e2e/scripts_pending"]   # 场景播报集用 SYNTH_SCRIPTS 换台词目录
# scripts_pending：D-011 第 6 项新写、还没并进入口门禁（G-entry，tests/bench/dialogue_entry.py 只读前两个目录）的台词——
# 英语成人场景扩充、韩语/印地语入口台词。合成、整链路、从录音进入（audio_entry.py）都读得到；并进门禁由入口线程做
# （把文件内容接到 scripts/{lang}.jsonl 后面、补 ft_cache、dialogue_entry.py --update）。
INTIMATE_CATS = {"intimate", "adult", "nsfw", "sexual", "erotic"}
# 亲密类台词只用能确认是成年人的音色。下列来源是众包或网络/电视抓取，voices.jsonl 里没有年龄，
# 其中 Common Voice 允许 19 岁以下（teens）投稿，所以这些来源的音色不念亲密类台词。
# 12-16 补：CoVoST 2（covost_zh_en / covost_en_zh）就是 Common Voice 的录音；lao_stt（KitTzk/lao_stt_training_data）没写来源。
# 名字里带 covost / common_voice / commonvoice 的来源一律当作核实不了。
# 12-17 补：Zeroth-Korean 是用手机 App（MoreCoin）向大众征集的捐献录音，数据说明里没有年龄，和 Common Voice 同类。
UNVERIFIED_AGE = {"commonvoice", "jsut_jvs_cv", "nigerian_en", "reazonspeech", "wenetspeech_net", "gigaspeech2",
                  "peoples_speech", "bud500", "covost_zh_en", "covost_en_zh", "lao_stt", "zeroth"}


def age_unverified(corpus):
    c = (corpus or "").lower()
    return c in UNVERIFIED_AGE or "covost" in c or "common_voice" in c or "commonvoice" in c
# 亲密类对话里出现这些词（明确指未成年人）的，整段对话不合成，记入 failed.jsonl
MINOR_RE = {
    "zh": r"未成年|小学生|初中生|中学生|高中生|幼女|萝莉|正太|女童|男童|儿童|幼童|学生妹"
          r"|(?<![0-9一二三四五六七八九十])(?:[1-9]|1[0-7]|十[一二三四五六七]?|[一二三四五六七八九])岁",
    "en": r"\b(?:underage|minors?|child(?:ren)?|kids?|schoolgirls?|schoolboys?|loli(?:ta)?|shota|pre-?teens?"
          r"|teen(?:s|agers?)?|jailbait|(?:[1-9]|1[0-7])[- ]years?[- ]old)\b",
    "ja": r"小学生|中学生|高校生|女子高生|JK|JC|JS|ロリ|ショタ|幼女|未成年|児童|ランドセル",
    "ko": r"미성년|초등학생|중학생|고등학생|여고생|여중생|로리|쇼타|어린이",
    "vi": r"vị thành niên|học sinh|trẻ em|tiểu học|trung học|bé gái|bé trai",
    "th": r"ผู้เยาว์|นักเรียน|ประถม|มัธยม|โลลิ|เด็กหญิง|เด็กชาย",
    "hi": r"नाबालिग|बच्ची|बच्चा|स्कूल|किशोरी|छात्रा",
    "ms": r"bawah umur|kanak-kanak|budak sekolah|pelajar sekolah|murid",
    "lo": r"ເດັກນ້ອຍ|ນັກຮຽນ|ອາຍຸບໍ່ຮອດ|ເຍົາວະຊົນ|ປະຖົມ|ມັດທະຍົມ",
}
# 回听用的 Whisper 认不好老挝语（会写成泰文），回听没意义：这些语言不回听、不按回听结果重做
NO_LISTEN = {"lo"}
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
    if lang == "en":
        def clock(m):
            h, mi = int(m.group(1)), int(m.group(2))
            hw = _n2w(h, "en") or str(h)
            if mi == 0:
                return hw + (" o'clock" if not m.group(3) else "") + (m.group(3) or "")
            return hw + (" oh " if mi < 10 else " ") + (_n2w(mi, "en") or str(mi)) + (m.group(3) or "")
        t = re.sub(r"(?<![\d:])(\d{1,2}):(\d{2})(?![\d:])(\s*[ap]\.?m\b\.?)?", clock, t)
        # 航班号、房号这类编号逐位读

        def digits(m):
            return m.group(1) + " " + " ".join("oh" if c == "0" else _n2w(int(c), "en") for c in m.group(2))
        t = re.sub(r"(?i)\b(flight|united|delta|american|southwest|jetblue|ryanair|emirates|room)\s?(\d{3,4})\b", digits, t)
        t = re.sub(r"\b([A-Z]{2})\s(\d{3,4})\b", digits, t)
    if lang == "zh":   # 量词前单独的 2 读“两”
        t = re.sub(r"(?<![\d.点零一二三四五六七八九十])2(?=(?:个|点(?!\d)|块|位|张|次|天|人|瓶|杯|件|条|斤|公斤|小时|分钟"
                   r"|百|千|万|晚|间|份|碗|只|趟|站))", "两", t)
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


def row_intimate(r):
    """台词行是不是亲密类：看 cat，真机原文（cat=real）看 topic。清单行同理（style/topic）。"""
    return is_intimate(r.get("cat") or r.get("style")) or is_intimate(r.get("topic"))


def blocked_dialogs(rows, lang):
    """亲密类对话里有明确指未成年人的词：整段不合成。返回 {dlg: 命中的句子 id}。"""
    pat = re.compile(MINOR_RE[lang], re.I)
    out = {}
    for d in {r["dlg"] for r in rows if row_intimate(r)}:
        hit = [r["id"] for r in rows if r["dlg"] == d and pat.search(r["text"])]
        if hit:
            out[d] = hit[0]
    return out


# 台词里能看出说话人性别的用词（男, 女），每项是 (正则, 权重)。泰语句末的 ครับ/ค่ะ 最明显：男声说 ค่ะ 一听就假。
GENDER_CUES = {
    "th": ([(r"ครับ|คร้าบ|ฮะ(?![ก-๙])", 2), (r"ผม", 1)], [(r"ค่ะ|คะ|ค่า(?![ก-๙])|ดิฉัน", 2), (r"หนู", 1)]),
    "ja": ([(r"俺|僕|ぼく|おれ", 2)], [(r"あたし|わよ|のよ|かしら|だわ", 2)]),
    "ko": ([(r"누나|형님|형[,!?\s아]", 2)], [(r"오빠|언니", 2)]),
    "vi": ([(r"\bem ơi|\bem à|vợ ơi|bà xã", 2)], [(r"\banh ơi|\banh à|chồng ơi|ông xã", 2)]),
    "hi": ([(r"रहा हूँ|ता हूँ|ूँगा|रहा हूं|ता हूं|ूंगा", 2)], [(r"रही हूँ|ती हूँ|ूँगी|रही हूं|ती हूं|ूंगी", 2)]),
    "zh": ([(r"老婆|媳妇儿?", 2)], [(r"老公", 2)]),
    "en": ([(r"\bmy (wife|girlfriend)\b", 2)], [(r"\bmy (husband|boyfriend)\b", 2)]),
    "ms": ([(r"\bisteri saya\b", 2)], [(r"\bsuami saya\b", 2)]),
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
    adult = {g: [v for v in vs if not age_unverified(v["corpus"])] for g, vs in pools.items()}
    other = {"female": "male", "male": "female"}
    cnt = collections.Counter()
    dlgs = list(dict.fromkeys(r["dlg"] for r in rows))
    out = {}
    for d in dlgs:
        drows = [r for r in rows if r["dlg"] == d]
        spks = list(dict.fromkeys(r["spk"] for r in drows))
        intimate = any(row_intimate(r) for r in drows)
        first = "female" if rng.random() < 0.5 else "male"
        genders = {s: [first, other[first]][i % 2] for i, s in enumerate(spks)}
        guess = {s: guess_gender(" ".join(r["text"] for r in drows if r["spk"] == s), lang) for s in spks}
        for s in spks:   # 台词里直接标了说话人性别（spk_gender）的以它为准
            marked = [r["spk_gender"] for r in drows if r["spk"] == s and r.get("spk_gender") in other]
            if marked:
                guess[s] = (collections.Counter(marked).most_common(1)[0][0], 99)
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
            if not pool and intimate:   # 没有可确认成年的音色：这段不合成（合成时记进 failed.jsonl），不拿核实不了的顶
                out[(d, s)] = None
                if log is not None and not cnt[("none", lang)]:
                    log.append(f"{lang} 没有可确认成年的音色，亲密类对话不合成（换 voices=expresso 等成年演员参考再跑）")
                cnt[("none", lang)] += 1
                continue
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
def split_cfg(model):
    """给 OmniVoice 的迭代解码换一个算得少的等价写法（只管一次一句的情况）。
    原实现把“有条件”和“无条件”两路拼成一批，无条件那路（只有目标音频那一段）被补到和有条件那路
    （还带着文本和参考音频）一样长；CPU 上白算一半。这里两路分开各算各的长度，结果一样。"""
    import math
    import types
    import torch
    from omnivoice.models import omnivoice as ov
    orig = model._generate_iterative

    def fast(self, task, gen_config):
        if task.batch_size != 1 or not getattr(self, "_split_cfg", True):
            return orig(task, gen_config)
        cfg, t_len = self.config, task.target_lens[0]
        inp = self._prepare_inference_inputs(task.texts[0], t_len, task.ref_texts[0], task.ref_audio_tokens[0],
                                             task.langs[0], task.instructs[0], gen_config.denoise)
        c_ids, c_am = inp["input_ids"].clone(), inp["audio_mask"]
        c_len = c_ids.size(2)
        u_ids, u_am = c_ids[..., -t_len:].clone(), c_am[..., -t_len:]
        c_att = torch.ones((1, 1, c_len, c_len), dtype=torch.bool, device=self.device)
        u_att = torch.ones((1, 1, t_len, t_len), dtype=torch.bool, device=self.device)
        tokens = torch.full((1, cfg.num_audio_codebook, t_len), cfg.audio_mask_id, dtype=torch.long,
                            device=self.device)
        ts = ov._get_time_steps(t_start=0.0, t_end=1.0, num_step=gen_config.num_step,
                                t_shift=gen_config.t_shift).tolist()
        total = t_len * cfg.num_audio_codebook
        rem, sched = total, []
        for step in range(gen_config.num_step):
            num = rem if step == gen_config.num_step - 1 else min(math.ceil(total * (ts[step + 1] - ts[step])), rem)
            sched.append(int(num))
            rem -= int(num)
        layer_ids = torch.arange(cfg.num_audio_codebook, device=self.device).view(1, -1, 1)
        for step in range(gen_config.num_step):
            k = sched[step]
            if k <= 0:
                continue
            c_logits = self(input_ids=c_ids, audio_mask=c_am, attention_mask=c_att).logits.to(torch.float32)
            c_logits = c_logits[:, :, c_len - t_len:, :]
            u_logits = self(input_ids=u_ids, audio_mask=u_am, attention_mask=u_att).logits.to(torch.float32)
            pred, scores = self._predict_tokens_with_scoring(c_logits, u_logits, gen_config)
            scores = scores - (layer_ids * gen_config.layer_penalty_factor)
            if gen_config.position_temperature > 0.0:
                scores = ov._gumbel_sample(scores, gen_config.position_temperature)
            scores.masked_fill_(tokens != cfg.audio_mask_id, -float("inf"))
            _, idx = torch.topk(scores.flatten(), k)
            flat = tokens.flatten()
            flat[idx] = pred.flatten()[idx]
            tokens = flat.view_as(tokens)
            c_ids[..., c_len - t_len:] = tokens
            u_ids[...] = tokens
        return [tokens[0]]

    model._generate_iterative = types.MethodType(fast, model)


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
        self.fast = os.environ.get("SYNTH_SPLIT_CFG", "1") != "0"
        if self.fast:
            try:
                split_cfg(self.model)
            except Exception as e:  # noqa  库的内部结构变了就用原实现
                self.fast = False
                print(f"  !! 分路计算没装上（{type(e).__name__}: {e}），用原实现", flush=True)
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

    def synth(self, text, lang, voice, wav_path, seed, duration=None, speed=None, fast=None):
        p, _ = self.prompt(voice, wav_path)
        kw = {"duration": duration} if duration else {"speed": speed or 1.0}
        self.model._split_cfg = self.fast if fast is None else fast
        for use_fast in ((True, False) if self.model._split_cfg else (False,)):
            self.model._split_cfg = use_fast
            self.torch.manual_seed(seed)
            try:
                with self.torch.inference_mode():
                    audio = self.model.generate(text=text, language=lang, voice_clone_prompt=p,
                                                num_step=self.steps, **kw)
                return audio[0], self.sr
            except Exception as e:  # noqa
                if not use_fast:
                    raise
                self.fast = False   # 分路计算出错：以后都用原实现
                print(f"  !! 分路计算出错（{type(e).__name__}: {str(e)[:200]}），改用原实现", flush=True)

    def selfcheck(self, text, lang, voice, wav_path, seed, duration):
        """同一句、同一随机种子，分路计算和原实现各跑一遍：比结果是否一致、快多少。"""
        import numpy as np
        if not self.fast:
            return
        t0 = time.time()
        a, _ = self.synth(text, lang, voice, wav_path, seed, duration=duration, fast=False)
        t1 = time.time()
        b, _ = self.synth(text, lang, voice, wav_path, seed, duration=duration, fast=True)
        t2 = time.time()
        n = min(len(a), len(b))
        corr = float(np.corrcoef(a[:n], b[:n])[0, 1]) if n > 100 else 0.0
        print(f"  分路计算自检：原实现 {t1 - t0:.1f}s，分路 {t2 - t1:.1f}s（快 {(t1 - t0) / max(t2 - t1, 0.01):.2f} 倍）；"
              f"波形长度 {len(a)}/{len(b)}，相关系数 {corr:.4f}", flush=True)
        if len(a) != len(b) or corr < 0.9:
            print("  !! 两种算法结果不一致，改用原实现", flush=True)
            self.fast = False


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
    # D-011：其他引擎（Chatterbox / Kokoro / Maya1 …，见 tts_engines.py 和盲比 tts_blind.py）
    import tts_engines
    return tts_engines.make(kind, steps)


def style_kw(eng, row, rate=None):
    """能表现语气的引擎（eng.styled）：按台词场景给说法（耳语/喘/叹气/调情带笑），换参考片段、加非语言标签。
    没有时长控制的引擎（eng.tempo_post）：把语速档的倍率传进去，由引擎合成后变速（n 档 1.0 不动）。"""
    kw = {}
    if getattr(eng, "styled", False):
        import tts_engines
        kw["style"] = tts_engines.line_style(row)
    if rate and getattr(eng, "tempo_post", False) and RATE_MULT[rate] != 1.0:
        kw["tempo"] = RATE_MULT[rate]
    return kw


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


# ---------------------------------------------------------------- 回听（识别回来和原文比）
_KKS = None
ASR_NAME = "Whisper large-v3-turbo（sherpa-onnx int8）"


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


def listen(rec, path, row, lang):
    """识别一条合成音频并和原文比，返回明细行。row 需要 id/rate/style/voice/dur/text。"""
    hyp = transcribe(rec, path)
    rt, ht = score_tokens(row["text"], lang), score_tokens(hyp, lang)
    de, ins, sub = edit_ops(rt, ht)
    return {"id": row["id"], "rate": row["rate"], "style": row["style"], "topic": row.get("topic", ""),
            "voice": row["voice"], "dur": row["dur"], "ref": row["text"], "hyp": hyp, "n": len(rt), "del": de, "ins": ins, "sub": sub,
            "err": round((de + ins + sub) / max(len(rt), 1), 3)}


def agg(rows):
    nn = sum(x["n"] for x in rows)
    if not rows or nn == 0:
        return None
    de, ins, sub = (sum(x[k] for x in rows) for k in ("del", "ins", "sub"))
    return {"wavs": len(rows), "units": nn, "err": round(100.0 * (de + ins + sub) / nn, 1),
            "del": round(100.0 * de / nn, 1), "ins": round(100.0 * ins / nn, 1),
            "sub": round(100.0 * sub / nn, 1), "bad": sum(1 for x in rows if x["err"] > 0.5)}


def listen_stats(out):
    st = {"asr": ASR_NAME, "all": agg(out),
          "plain": agg([x for x in out if x["style"] != "dialect" and not row_intimate(x)]),
          "by_rate": {k: agg([x for x in out if x["rate"] == k]) for k in RATE_MULT},
          "by_style": {c: agg([x for x in out if x["style"] == c]) for c in sorted({x["style"] for x in out})},
          "by_voice": {v: agg([x for x in out if x["voice"] == v]) for v in sorted({x["voice"] for x in out})}}
    st["by_rate"] = {k: v for k, v in st["by_rate"].items() if v}
    return st


def print_listen(lang, title, st, out, show):
    unit = "字" if lang in CHAR_LANGS else "词"
    a = st["all"]
    if not a:
        print(f"== {lang} {title}：没有可比的内容", flush=True)
        return
    print(f"== {lang} {title}（{st['asr']}，{a['wavs']} 条）：{unit}错误率 {a['err']}%"
          f"（漏 {a['del']} 多 {a['ins']} 错 {a['sub']}），整句没对上 {a['bad']} 条；"
          f"不含方言/亲密 {st['plain'] and st['plain']['err']}%", flush=True)
    print("  按语速：" + "；".join(f"{k} {v['err']}%" for k, v in st["by_rate"].items()), flush=True)
    print("  按类别：" + "；".join(f"{k} {v['err']}%" for k, v in st["by_style"].items() if v), flush=True)
    print("  按音色：" + "；".join(f"{k} {v['err']}%/{v['wavs']}条" for k, v in st["by_voice"].items() if v), flush=True)
    worst = [x for x in sorted(out, key=lambda x: -x["err"])[:show] if x["err"] > 0]
    print(f"  错得最多的 {len(worst)} 条：", flush=True)
    for x in worst:
        print(f"    {x['id']} [{x['style']}] {x['dur']}s 错 {x['err']:.0%}（漏{x['del']} 多{x['ins']} 错{x['sub']}）"
              f"\n      原文：{x['ref']}\n      识别：{x['hyp']}", flush=True)


# ---------------------------------------------------------------- 合成一种语言
NEW_SETS = {"dev", "held", "held2"}   # 入口测试的新台词（见文件头“语速三档”）


def line_rates(r):
    # D-011：SYNTH_CATS / SYNTH_RATES 只合成这几类台词、这几档语速（换引擎重合成一批对比用，如 intimate,date,daily + n）
    # SYNTH_NOBATCH：不合成这几批台词（台词行的 batch 字段，如 d011-6 = scripts_pending 里只打算用新引擎合成的英语扩充）
    nb = os.environ.get("SYNTH_NOBATCH")
    if nb and (r.get("batch") or "") in nb.split(","):
        return []
    cats, rates = os.environ.get("SYNTH_CATS"), os.environ.get("SYNTH_RATES")
    if cats:
        return [k for k in rates.split(",") if k in RATE_MULT] if (r.get("cat") or "") in cats.split(",") and rates \
            else ([] if (r.get("cat") or "") not in cats.split(",") else _line_rates(r))
    return _line_rates(r)


def _line_rates(r):
    if r.get("set") in NEW_SETS:
        return ["n"]   # D-011 第 6 项：同组里的普通对照对话也合成（量“纯普通对话被判成人话”要有录音），仍只常速一档
    return ["n", "f"] + (["vf"] if r.get("cat") == "fast" else [])


def in_sets(r, sets):
    """--sets 过滤：sets 为空时全部；否则只留 set 字段在里面的台词（老台词没有 set，记作 old）。"""
    return not sets or (r.get("set") or "old") in sets


def parse_sets(s):
    return {x for x in re.split(r"[\s,]+", (s or "").strip()) if x}


def load_script(lang, root):
    """各台词目录里同语言的文件合起来（12-14：日韩泰越在 asian4 台词外，speech_e2e/scripts 里再补约会、成人、旅行关键信息），同 id 以先找到的为准"""
    paths = [os.path.join(root, d, f"{lang}.jsonl") for d in SCRIPT_DIRS]
    paths = [p for p in paths if os.path.exists(p)]
    if not paths:
        return None, []
    rows, seen = [], set()
    for p in paths:
        for r in read_jsonl(p):
            if r.get("text", "").strip() and r["id"] not in seen:
                seen.add(r["id"])
                rows.append(r)
    return "+".join(paths), rows


def pick_rows(rows, limit, shard):
    """小样：均匀取 N 句；分片 k/n：按台词顺序均分成 n 份取第 k 份（多台机器并行）。"""
    if limit and limit < len(rows):
        step = len(rows) / float(limit)
        rows = [rows[int(i * step)] for i in range(limit)]
    if shard:
        k, n = (int(x) for x in shard.split("/"))
        rows = [r for i, r in enumerate(rows) if i * n // len(rows) == k - 1]
    return rows


def build_stats(lang, man, failed, base):
    """从清单算句数、时长、语速；base 里是模型、真人语速、耗时等。"""
    st = dict(base)
    lines = {r["id"].rsplit("@", 1)[0] for r in man}
    st.update({"lang": lang, "lines": len(lines), "wavs": len(man),
               "minutes": round(sum(r["dur"] for r in man) / 60, 1), "failed": len(failed),
               "unit": "字" if lang in CHAR_LANGS else "词",
               "voices_used": len({r["voice"] for r in man}),
               "voice_genders": dict(collections.Counter(g for _, g in {(r["voice"], r["gender"]) for r in man})),
               "styles": dict(collections.Counter(r["style"] for r in man if r["rate"] == "n")), "rates": {}})
    for k in RATE_MULT:
        rk = [r for r in man if r["rate"] == k]
        if rk:
            u, d = sum(units(r["text"], lang) for r in rk), sum(r["dur"] for r in rk)
            st["rates"][k] = {"n": len(rk), "minutes": round(d / 60, 1), "ups": round(u / d, 2)}
    a, s = st.get("new_audio_sec") or 0, st.get("synth_sec") or 0
    if a > 5:
        st["rtf"] = round(s / a, 2)
        st["sec_per_wav"] = round(s / max(st.get("new", 1), 1), 1)
    else:   # 这次全是沿用的：实时率用上次的
        st["rtf"], st["sec_per_wav"] = (st.get("prev") or {}).get("rtf"), (st.get("prev") or {}).get("sec_per_wav")
    return st


def notice(msg):
    """GitHub Actions 注解：作业还在跑时也能从接口看到进度（日志要等作业结束）。"""
    if os.environ.get("GITHUB_ACTIONS"):
        print(f"::notice title=synth::{msg}", flush=True)


def synth_lang(args):
    lang = args.lang
    script, all_rows = load_script(lang, args.root)
    if not script:
        print(f"{lang}: 没有台词文件（{' / '.join(SCRIPT_DIRS)}），跳过", flush=True)
        return 0
    sets = parse_sets(args.sets)
    rows = pick_rows([r for r in all_rows if in_sets(r, sets) and line_rates(r)], args.limit, args.shard)
    rdir = os.path.join(args.real, lang)
    voices = read_jsonl(os.path.join(rdir, "voices.jsonl"))
    if os.environ.get("SYNTH_VOICES") == "preset":   # D-011：预置音色/文字描述音色的引擎（不克隆真人）
        import tts_engines
        voices = tts_engines.preset_voices(os.environ.get("SYNTH_ENGINE", ""))
    if not voices:
        raise RuntimeError(f"{rdir}/voices.jsonl 不存在或为空")
    real_rows = read_jsonl(os.path.join(rdir, "manifest.jsonl"))
    odir = os.path.join(args.out, lang)
    os.makedirs(os.path.join(odir, "wav"), exist_ok=True)
    tag = f"{lang}" + (f" 分片 {args.shard}" if args.shard else "")
    print(f"== {tag}：台词 {script}" + (f"（只合成 {'/'.join(sorted(sets))} 组）" if sets else "") +
          f"，{len(rows)}/{len(all_rows)} 句；音色 {len(voices)} 个"
          f"（{dict(collections.Counter(v.get('gender') for v in voices))}）", flush=True)

    eng = make_engine(lang, args.steps)
    rs = real_speed(real_rows, lang, eng.weight)
    target = rs["target_weight_rate"]
    print(f"  真人语速（{'字' if lang in CHAR_LANGS else '词'}/秒）："
          f"{dict((k, v) for k, v in rs.items() if k in ('conv', 'read', 'all'))}；"
          f"目标语速 {target} 权重/秒（依据 {rs['target_basis']}）", flush=True)

    notes = []
    amap = assign_voices(all_rows, voices, lang, notes)   # 用全部台词分配，分片/小样不影响谁配谁
    for x in notes:
        print("  音色分配：" + x, flush=True)
    vrate = {}
    for v in voices:   # 全部音色都编码一遍：个体系数不随分片变
        _, vrate[v["id"]] = eng.prompt(v, os.path.join(rdir, v["wav"]))
    med = statistics.median(vrate.values())
    # 音色个体系数：说话快的人略快、慢的人略慢（±10% 以内），不让所有人一个节拍
    vfac = {vid: min(1.1, max(0.9, (r / med) ** 0.5)) for vid, r in vrate.items()}
    vby = {v["id"]: v for v in voices}
    print("  音色：" + "；".join(f"{vid}({vby[vid]['gender'][0]},{vby[vid]['corpus']},参考语速 {vrate[vid]:.1f},"
                                 f"系数 {vfac[vid]:.2f})" for vid in vrate), flush=True)

    blocked = blocked_dialogs(all_rows, lang)
    if blocked:
        print(f"  !! 亲密类对话含未成年相关词，整段不合成：{blocked}", flush=True)

    rec = None
    if args.asr and os.path.isdir(args.asr) and lang not in NO_LISTEN:
        rec = load_asr(args.asr, lang, os.cpu_count() or 4)
        print(f"  边合成边回听：{ASR_NAME}；整句没对上（错一半以上）的换随机种子重做一次，取错得少的", flush=True)

    if hasattr(eng, "selfcheck") and rows:
        r0 = next((r for r in rows[len(rows) // 2:] + rows if amap[(r["dlg"], r["spk"])]), rows[0])
        v0 = amap[(r0["dlg"], r0["spk"])] or voices[0]
        t0 = spoken(r0["text"], lang)
        eng.selfcheck(t0, lang, v0, os.path.join(rdir, v0["wav"]), SEED, target_seconds(eng.weight(t0), target))

    sig = f"{eng.name}|v{GEN_VER}|{args.mode}|s{args.steps}"
    prev = {}
    if os.path.exists(os.path.join(odir, "stats.json")):
        with open(os.path.join(odir, "stats.json"), encoding="utf-8") as f:
            pst = json.load(f)
        prev = {"rtf": pst.get("rtf"), "sec_per_wav": pst.get("sec_per_wav")}
    old = {r["id"]: r for r in read_jsonl(os.path.join(odir, "manifest.jsonl"))}
    old_listen = {r["id"]: r for r in read_jsonl(os.path.join(odir, "listen.jsonl"))}
    jobs = [(r, k) for r in rows for k in line_rates(r)]
    done, heard, failed, kept, retried = {}, {}, [], 0, 0
    t_all, audio_sec, n_new = time.time(), 0.0, 0
    marks = {max(1, int(len(jobs) * p)) for p in (0.02, 0.25, 0.5, 0.75)}

    def flush():
        man = [done[f"{a['id']}@{b}"] for a, b in jobs if f"{a['id']}@{b}" in done]
        write_jsonl(os.path.join(odir, "manifest.jsonl"), man)
        write_jsonl(os.path.join(odir, "listen.jsonl"), [heard[r["id"]] for r in man if r["id"] in heard])
        write_jsonl(os.path.join(odir, "failed.jsonl"), failed)
        return man

    for ji, (r, k) in enumerate(jobs, 1):
        oid = f"{r['id']}@{k}"
        v = amap[(r["dlg"], r["spk"])]
        if v is None:
            failed.append({"id": oid, "text": r["text"], "voice": "", "error": "没有可确认成年的音色，不合成"})
            continue
        rel = f"wav/{oid}.wav"
        path = os.path.join(odir, rel)
        ref_wav = os.path.join(rdir, v["wav"])
        if r["dlg"] in blocked:
            failed.append({"id": oid, "text": r["text"], "voice": v["id"],
                           "error": f"亲密类对话含未成年相关词（{blocked[r['dlg']]}），不合成"})
            continue
        o = old.get(oid)
        if o and o.get("gen") == sig and o.get("text") == r["text"] and o.get("voice") == v["id"] \
                and os.path.exists(path) and os.path.getsize(path) > 2000:
            done[oid] = o
            if oid in old_listen:
                heard[oid] = old_listen[oid]
            elif rec:
                heard[oid] = listen(rec, path, o, lang)
                o["check_err"] = heard[oid]["err"]
            kept += 1
            continue
        txt = spoken(r["text"], lang)
        w = eng.weight(txt)
        speed = RATE_MULT[k] * vfac[v["id"]]
        exp = target_seconds(w, target * speed)
        row = {"id": oid, "lang": lang, "corpus": "synth", "style": r.get("cat", ""), "text": r["text"],
               "zh": r.get("zh", ""), "en": r.get("en", ""), "keys": r.get("keys", []), "dlg": r["dlg"],
               "spk": r["spk"], "rate": k, "voice": v["id"], "gender": v.get("gender"), "dur": 0.0, "wav": rel,
               "speed": round(speed, 2), "spoken": txt, "model": eng.name, "gen": sig}
        if style_kw(eng, r).get("style"):
            row["say"] = style_kw(eng, r)["style"]
        for extra in ("src", "topic", "set", "scene", "x"):
            if r.get(extra) is not None and r.get(extra) != "":
                row[extra] = r[extra]
        best = None   # (是否时长异常, 回听错误率, 时长, 回听明细, 临时文件, 问题说明)
        for attempt in (0, 1):
            seed = (SEED + zlib.crc32(oid.encode()) + attempt * 7919) % (2 ** 31)
            tmp = path + f".try{attempt}.wav"
            try:
                if args.mode == "dur":
                    audio, sr = eng.synth(txt, lang, v, ref_wav, seed, duration=exp, **style_kw(eng, r, k))
                else:   # speed：按参考片段语速估时长（OmniVoice 默认做法）
                    audio, sr = eng.synth(txt, lang, v, ref_wav, seed, speed=RATE_MULT[k], **style_kw(eng, r, k))
                dur = save_wav16k(audio, sr, tmp)
            except Exception as e:  # noqa
                print(f"    !! {oid} 第 {attempt + 1} 次：{type(e).__name__}: {str(e)[:200]}", flush=True)
                continue
            odd = dur < 0.3 or dur > 3.0 * max(exp + 0.2, 0.8) or (args.mode == "dur" and dur < 0.45 * exp)
            h = listen(rec, tmp, dict(row, dur=round(dur, 2)), lang) if rec else None
            bad = bool(h and h["n"] >= 3 and h["err"] > 0.5)
            why = (f"时长异常 {dur:.2f}s（预期 {exp:.2f}s）" if odd else "") + \
                  (f" 回听错 {h['err']:.0%}：{h['hyp'][:60]}" if bad else "")
            cand = (odd, h["err"] if h else 0.0, dur, h, tmp, why)
            if best is None or cand[:2] < best[:2]:
                if best:
                    os.remove(best[4])
                best = cand
            else:
                os.remove(tmp)
            if not odd and not bad:
                break
            if attempt == 0:
                retried += 1
                print(f"    .. {oid} 重做：{why.strip()}", flush=True)
        if best is None or best[0]:
            failed.append({"id": oid, "text": r["text"], "voice": v["id"],
                           "error": best[5].strip() if best else "合成出错"})
            if best:
                os.remove(best[4])
            continue
        os.replace(best[4], path)
        row["dur"] = round(best[2], 2)
        if best[3]:
            heard[oid] = dict(best[3], dur=row["dur"])
            row["check_err"] = best[3]["err"]
        done[oid] = row
        n_new += 1
        audio_sec += best[2]
        if n_new % 20 == 0 or ji == len(jobs) or ji in marks:
            el = time.time() - t_all
            hs = agg(list(heard.values()))
            msg = (f"{tag} [{ji}/{len(jobs)}] 新合成 {n_new} 条，音频 {audio_sec:.0f}s，用时 {el:.0f}s，"
                   f"实时率 {el / max(audio_sec, 0.01):.2f}，重做 {retried}，失败 {len(failed)}"
                   + (f"，回听错误率 {hs['err']}%（整句没对上 {hs['bad']}）" if hs else ""))
            print(f"  {msg}；最近：{oid} {best[2]:.2f}s（预期 {exp:.2f}s）", flush=True)
            if ji in marks:
                notice(msg)
            flush()
    el = time.time() - t_all
    man = flush()
    keep = {os.path.basename(r["wav"]) for r in man}
    for fn in os.listdir(os.path.join(odir, "wav")):   # 台词删改后留下的旧文件、重做时的临时文件
        if fn not in keep:
            os.remove(os.path.join(odir, "wav", fn))
    st = build_stats(lang, man, failed, {
        "model": eng.name, "steps": args.steps, "mode": args.mode, "gen": sig, "script": script,
        "lines_total": len(all_rows), "real": rs, "new": n_new, "kept": kept, "retried": retried,
        "synth_sec": round(el, 1), "new_audio_sec": round(audio_sec, 1), "prev": prev})
    if heard:
        st["listen"] = listen_stats(list(heard.values()))
    with open(os.path.join(odir, "stats.json"), "w", encoding="utf-8") as f:
        json.dump(st, f, ensure_ascii=False, indent=1)
    msg = (f"{tag} 完成：{len(man)} 条（新 {n_new}，沿用 {kept}），{st['minutes']} 分钟，重做 {retried}，"
           f"失败 {len(failed)}，实时率 {st.get('rtf')}，语速 {dict((k, v['ups']) for k, v in st['rates'].items())} "
           f"vs 真人口语 {rs.get('conv')} / 朗读 {rs.get('read')}")
    print("  " + msg, flush=True)
    notice(msg)
    if heard:
        print_listen(lang, "全部回听", st["listen"], list(heard.values()), args.show)
    return 1 if (failed and len(failed) > 0.2 * len(jobs)) else 0


# ---------------------------------------------------------------- 合并分片
def merge_lang(args):
    """把各分片的结果（PARTS/*/{lang}/…）合成一份 {out}/{lang}/，按台词顺序排好并重算统计。
    名字带 -old 的目录是 release 里上一次的整包：只用来补这次分片里没有的句子（台词、生成参数都没变的才留）。"""
    import shutil
    lang = args.lang
    script, all_rows = load_script(lang, args.root)
    cur = {f"{r['id']}@{k}": r["text"] for r in all_rows for k in line_rates(r)}
    order = {oid: i for i, oid in enumerate(cur)}
    odir = os.path.join(args.out, lang)
    os.makedirs(os.path.join(odir, "wav"), exist_ok=True)
    man, heard, failed, base = {}, {}, [], {}
    parts = sorted((d for d in os.listdir(args.merge)
                    if os.path.exists(os.path.join(args.merge, d, lang, "manifest.jsonl"))),
                   key=lambda d: ("-old" in d, d))
    n_old = 0
    for d in parts:
        pdir = os.path.join(args.merge, d, lang)
        is_old = "-old" in d
        st = {}
        if os.path.exists(os.path.join(pdir, "stats.json")):
            with open(os.path.join(pdir, "stats.json"), encoding="utf-8") as f:
                st = json.load(f)
        if is_old:
            base.setdefault("prev", {"rtf": st.get("rtf"), "sec_per_wav": st.get("sec_per_wav")})
        else:
            for k in ("new", "kept", "retried", "synth_sec", "new_audio_sec"):
                base[k] = round(base.get(k, 0) + (st.get(k) or 0), 1)
            if st.get("prev", {}).get("rtf"):
                base.setdefault("prev", st["prev"])
        for k in ("model", "steps", "mode", "gen", "script", "lines_total", "real"):
            if st.get(k) is not None:
                base.setdefault(k, st[k])
        hd = {r["id"]: r for r in read_jsonl(os.path.join(pdir, "listen.jsonl"))}
        for r in read_jsonl(os.path.join(pdir, "manifest.jsonl")):
            src = os.path.join(pdir, r["wav"])
            if is_old and (r["id"] in man or cur.get(r["id"]) != r["text"] or r.get("gen") != base.get("gen")):
                continue
            if not os.path.exists(src):
                failed.append({"id": r["id"], "text": r["text"], "voice": r["voice"], "error": "分片里缺 wav"})
                continue
            shutil.copyfile(src, os.path.join(odir, r["wav"]))
            man[r["id"]] = r
            n_old += is_old
            if r["id"] in hd:
                heard[r["id"]] = hd[r["id"]]
        if not is_old:
            failed += read_jsonl(os.path.join(pdir, "failed.jsonl"))
    failed = [x for x in failed if x["id"] not in man]
    rows = sorted(man.values(), key=lambda r: order.get(r["id"], 10 ** 9))
    hl = [heard[r["id"]] for r in rows if r["id"] in heard]
    write_jsonl(os.path.join(odir, "manifest.jsonl"), rows)
    write_jsonl(os.path.join(odir, "listen.jsonl"), hl)
    write_jsonl(os.path.join(odir, "failed.jsonl"), failed)
    base["shards"] = len([d for d in parts if "-old" not in d])
    st = build_stats(lang, rows, failed, base)
    want = len(cur) if not args.limit else None
    st["missing"] = (want - len(rows) - len(failed)) if want else 0
    sets = parse_sets(args.sets)
    if sets and not args.limit:   # 只合成了某几组：缺的只数这几组（别的组上次就缺的不算这次没跑完）
        sel = {f"{r['id']}@{k}" for r in all_rows if in_sets(r, sets) for k in line_rates(r)}
        st["missing"] = len(sel - set(man) - {x["id"] for x in failed})
    if hl:
        st["listen"] = listen_stats(hl)
    with open(os.path.join(odir, "stats.json"), "w", encoding="utf-8") as f:
        json.dump(st, f, ensure_ascii=False, indent=1)
    print(f"== {lang} 合并 {base['shards']} 个分片（另从上次结果补 {n_old} 条）：{len(rows)}/{want or len(rows)} 条，"
          f"{st['minutes']} 分钟，失败 {len(failed)}，缺 {st['missing']}，实时率 {st.get('rtf')}，"
          f"语速 {dict((k, v['ups']) for k, v in st['rates'].items())}", flush=True)
    if hl:
        print_listen(lang, "全部回听", st["listen"], hl, args.show)
    if not rows:
        return 1
    return 3 if st["missing"] > 0 else 0   # 3：有分片没跑完，结果不全


# ---------------------------------------------------------------- 回听抽查
def check_lang(args):
    """每语抽 N 句台词（按类别均摊），每句的各档语速都回听。合成时已经听过的直接用那次的结果。"""
    lang = args.lang
    odir = os.path.join(args.out, lang)
    man = read_jsonl(os.path.join(odir, "manifest.jsonl"))
    if not man:
        print(f"{lang}: 没有合成结果，跳过回听", flush=True)
        return 0
    heard = {r["id"]: r for r in read_jsonl(os.path.join(odir, "listen.jsonl"))}
    by_line = collections.defaultdict(list)
    for r in man:
        by_line[r["id"].rsplit("@", 1)[0]].append(r)
    rng = random.Random(SEED + zlib.crc32(("check/" + lang).encode()))
    cats = collections.defaultdict(list)
    for lid, rs in by_line.items():
        cats[rs[0]["style"]].append(lid)
    n = len(by_line) if args.check_n <= 0 else min(args.check_n, len(by_line))
    if lang in NO_LISTEN:
        n = 0
    picked = []
    for c in sorted(cats):
        ids = sorted(cats[c])
        rng.shuffle(ids)
        cats[c] = ids
    while len(picked) < n:
        for c in sorted(cats):
            if cats[c] and len(picked) < n:
                picked.append(cats[c].pop())
    rec, out, t0 = None, [], time.time()
    for lid in sorted(picked):
        for r in by_line[lid]:
            if r["id"] in heard:
                out.append(heard[r["id"]])
                continue
            if rec is None:
                rec = load_asr(args.asr, lang, os.cpu_count() or 4)
            out.append(listen(rec, os.path.join(odir, r["wav"]), r, lang))
    write_jsonl(os.path.join(odir, "check.jsonl"), out)
    chk = listen_stats(out)
    chk["lines"] = len(picked)
    sp = os.path.join(odir, "stats.json")
    stats = {}
    if os.path.exists(sp):
        with open(sp, encoding="utf-8") as f:
            stats = json.load(f)
    stats["check"] = chk
    with open(sp, "w", encoding="utf-8") as f:
        json.dump(stats, f, ensure_ascii=False, indent=1)
    print_listen(lang, f"回听抽查 {len(picked)} 句（用时 {time.time() - t0:.0f}s）", chk, out, args.show)
    return 0


# ---------------------------------------------------------------- 汇总
def summary(root, dst):
    lines = ["# 整链路测试：合成语音补缺汇总", "",
             "每种语言打包为 release `speech-e2e` 下的 `synth-{lang}.tar.gz`（解开是 `{lang}/manifest.jsonl`、"
             "`{lang}/wav/{台词id}@{n|f|vf}.wav`、`{lang}/listen.jsonl`、`{lang}/check.jsonl`、`{lang}/failed.jsonl`、"
             "`{lang}/stats.json`）。用零样本音色克隆模型照着真人母语者片段（`real-{lang}.tar.gz` 的 `voices.jsonl`）"
             "的音色念口语台词，16 kHz 单声道 wav。同一段对话里 A、B 各固定一个真人音色、性别不同"
             "（台词用词能看出两人同性别的除外），不同对话轮换音色；含亲密类台词的对话只用能确认成年的来源的音色。", "",
             "语速三档：n = 该语种真人口语平均语速，f = 1.3 倍，vf = 1.5 倍（只给“连珠炮”类台词）。"
             "语速 = 总字（词）数 ÷ 总时长（含句首尾各约 0.1 秒静音），中日韩泰按字、其余按词，真人语速同口径。", "",
             "回听 = 用 Whisper large-v3-turbo 把合成结果识别回来和原文比的字/词错误率。合成时每条都听一遍，"
             "整句没对上（错一半以上）的换随机种子重做一次、取错得少的；每条的错误率记在 manifest 的 `check_err`，"
             "下游可以按它筛。表里“抽查”是每语固定抽 40 句台词（各类别均摊，每句各档语速都算）；"
             "“常规”不含方言和亲密类（这两类识别模型本身就不擅长，错误不一定是念错）。", "",
             "| 语言 | 模型 | 台词 | 音频条数（n / f / vf） | 分钟 | 音色 | 语速 n / f / vf | 真人口语 / 朗读 "
             "| 回听抽查 40 句：全部（常规） | 抽查 n / f / vf | 全部回听（常规） | 失败 | CPU 实时率 |",
             "|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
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
        real = st.get("real") or {}
        chk, lis = st.get("check") or {}, st.get("listen") or {}

        def cell(x):
            a, pl = x.get("all"), x.get("plain")
            return f"{a['err']}%（{pl['err'] if pl else '—'}%）" if a else "—"
        crate = " / ".join(f"{chk['by_rate'][k]['err']}%" if k in chk.get("by_rate", {}) else "—"
                           for k in RATE_MULT) if chk.get("all") else "—"
        lines.append(f"| {LANG_ZH[lang]} {lang} | {st.get('model', '')} | {st.get('lines')} | {st.get('wavs')}"
                     f"（{' / '.join(str(rates[k]['n']) if k in rates else '0' for k in RATE_MULT)}） "
                     f"| {st.get('minutes')} | {st.get('voices_used')} | {ups} {unit}/秒 "
                     f"| {real.get('conv', '—')} / {real.get('read', '—')} | {cell(chk)} | {crate} | {cell(lis)} "
                     f"| {st.get('failed')} | {st.get('rtf')} |")
        d = [f"## {LANG_ZH[lang]}（{lang}）", "",
             f"- 台词 `{st.get('script')}`：{st.get('lines')} 句，类别 {st.get('styles')}；"
             f"音色 {st.get('voices_used')} 个（{st.get('voice_genders')}）；{st.get('steps')} 步，"
             f"每条平均合成 {st.get('sec_per_wav')} 秒，重做 {st.get('retried')} 条。",
             f"- 目标语速依据：{real.get('target_basis')}（{real.get('target_weight_rate')} 权重/秒）；"
             f"真人全部语料平均 {real.get('all')} {unit}/秒。"]
        ref_k = "conv" if real.get("conv") else "read"
        if "f" in rates and real.get(ref_k):
            ok = rates["f"]["ups"] >= real[ref_k]
            d.append(f"- 快档 {rates['f']['ups']} {unit}/秒 {'≥' if ok else '<'} 真人{'口语' if ref_k == 'conv' else '朗读'} "
                     f"{real[ref_k]} {unit}/秒{'' if ok else '（偏慢，需要调）'}。")
        for name, x in (("回听抽查", chk), ("全部回听", lis)):
            a = x.get("all")
            if a:
                d.append(f"- {name}（{a['wavs']} 条）：错误率 {a['err']}%（漏 {a['del']}%、多 {a['ins']}%、错 {a['sub']}%），"
                         f"整句没对上的 {a['bad']} 条。按类别："
                         + "；".join(f"{k} {v['err']}%" for k, v in x.get("by_style", {}).items() if v) + "。")
        detail += d + [""]
    if missing:
        lines += ["", "还没有合成结果的语言：" + "、".join(f"{LANG_ZH[m]} {m}" for m in missing)
                  + "（台词文件还没有，或合成没跑完）。"]
    lines += [""] + detail
    with open(dst, "w", encoding="utf-8") as f:
        f.write("\n".join(lines).rstrip() + "\n")
    print("\n".join(lines))


def plan(langs, root, limit, per_shard, sets=None):
    """给工作流排矩阵：有台词文件的语言，每语按音频条数分片。"""
    want = [x for x in re.split(r"[\s,]+", (langs or "").strip()) if x] or LANGS
    have, shards = [], []
    for lang in LANGS:
        if lang not in want:
            continue
        script, rows = load_script(lang, root)
        if not script:
            continue
        rows = pick_rows([r for r in rows if in_sets(r, sets) and line_rates(r)], limit, None)
        if not rows:
            continue
        n = max(1, min(int(os.environ.get("SYNTH_MAX_SHARDS", "16")), len(rows), -(-sum(len(line_rates(r)) for r in rows) // per_shard)))
        have.append(lang)
        shards += [{"lang": lang, "shard": f"{k}/{n}", "k": k} for k in range(1, n + 1)]
    print(json.dumps({"langs": have, "shards": shards}))
    return 0


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--lang", choices=LANGS)
    ap.add_argument("--root", default=".", help="仓库根目录（找台词用）")
    ap.add_argument("--real", default="real", help="真人数据目录，里面是 {lang}/voices.jsonl 等")
    ap.add_argument("--out", default="synth")
    ap.add_argument("--limit", type=int, default=0, help="只合成 N 句（小样），0 为全部")
    ap.add_argument("--shard", help="k/n：只做第 k 个分片（共 n 个）")
    ap.add_argument("--steps", type=int, default=16, help="OmniVoice 迭代步数")
    ap.add_argument("--mode", choices=["dur", "speed"], default="dur",
                    help="dur：按真人口语语速指定时长；speed：按参考片段语速估时长")
    ap.add_argument("--asr", default="asr-model", help="sherpa-onnx Whisper 模型目录（合成时目录存在就边合成边回听）")
    ap.add_argument("--merge", metavar="PARTS", help="合并各分片：PARTS/*/{lang}/ → {out}/{lang}/")
    ap.add_argument("--check", action="store_true", help="回听抽查")
    ap.add_argument("--check-n", type=int, default=40, help="回听抽多少句台词，0 为全部")
    ap.add_argument("--show", type=int, default=25, help="回听后打印错得最多的几条")
    ap.add_argument("--summary", nargs=2, metavar=("SYNTH_DIR", "OUT_MD"))
    ap.add_argument("--plan", metavar="LANGS", help="输出矩阵 JSON：给定语言里有台词文件的，及其分片")
    ap.add_argument("--per-shard", type=int, default=110, help="每个分片大约多少条音频")
    ap.add_argument("--sets", default="", help="只合成这几组台词（如 dev,held,held2；老台词记作 old），空为全部")
    args = ap.parse_args()
    if args.summary:
        return summary(*args.summary)
    if args.plan is not None:
        return plan(args.plan, args.root, args.limit, args.per_shard, parse_sets(args.sets))
    if not args.lang:
        ap.error("需要 --lang")
    if args.merge:
        return merge_lang(args)
    if args.check:
        return check_lang(args)
    return synth_lang(args)


if __name__ == "__main__":
    sys.exit(main())
