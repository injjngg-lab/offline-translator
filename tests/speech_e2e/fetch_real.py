#!/usr/bin/env python3
"""整链路测试：下载各语言母语者真人录音（人工转写），统一成 16 kHz 单声道 wav + 清单。

只在 GitHub Actions 里跑（本地容器拦了 huggingface.co）。数据全部来自 Hugging Face 上
公开、免登录（非 gated）的数据集，经 https://huggingface.co/api/datasets/<repo>/parquet/<config>/<split>
拿 parquet 分片；个别是 tar 包（RAMC）。

用法：
  python3 tests/speech_e2e/fetch_real.py --lang zh --out real          # 下载一种语言
  python3 tests/speech_e2e/fetch_real.py --summary real-stats real-summary.md   # 汇总各语 stats.json

输出（每种语言）：
  real/{lang}/manifest.jsonl  每行 {"id","lang","corpus","style","text","zh","en","dur","wav",
                               "speaker"?, "gender"?, "accent"?, "env"?}
  real/{lang}/voices.jsonl    ≥12 条干净、5–12 秒、男女都有、口音多样的片段（给合成补缺做音色参考）
  real/{lang}/stats.json      每源句数、时长、风格、说话人数、失败原因
  real/{lang}/wav/{corpus}/{id}.wav

可重复：分片挑选、行抽样都用固定种子 SEED（再按来源名做 crc32 偏移）。
"""
import argparse
import collections
import json
import os
import random
import re
import shutil
import subprocess
import sys
import tarfile
import time
import urllib.request
import wave
import zlib

SEED = 20261214
HF = "https://huggingface.co"
MAX_DUR = 30.0     # 长于 30 秒丢弃
MIN_DUR = 1.0      # 太短的（"嗯""yeah"）对翻译测试没意义
STYLES = {"read", "conversational", "spontaneous", "accented", "noisy", "phone", "adult"}

FLEURS_CFG = {"zh": "cmn_hans_cn", "en": "en_us", "ja": "ja_jp", "vi": "vi_vn",
              "th": "th_th", "hi": "hi_in", "ko": "ko_kr", "ms": "ms_my", "lo": "lo_la", "ru": "ru_ru",
              # 12-27 七种新语言（只备测试集，没接进 App）：西班牙语用拉美西语、葡萄牙语用巴西、阿拉伯语用埃及
              "es": "es_419", "pt": "pt_br", "fr": "fr_fr", "de": "de_de", "ar": "ar_eg", "id": "id_id", "tl": "fil_ph",
              # 12-30 第一拨再扩充（土耳其、意大利、波斯、孟加拉、乌尔都；只备测试集，接 App 另做）
              "tr": "tr_tr", "it": "it_it", "fa": "fa_ir", "bn": "bn_in", "ur": "ur_pk"}
# 中文源句要译成的外语（FLEURS 跨语言平行，各语人工译文都能当参考；12-14 用户：产品重心是各语言↔中文）
ZH_TARGETS = ("en", "ja", "ko", "vi", "th", "lo")
# FLEURS 用哪些切分：老挝语真人语料少，测试集外把验证集、训练集也用上（App 的老挝语识别不是用 FLEURS 训练的）
FLEURS_SPLITS = {"lo": ("test", "validation", "train")}

# ---------------------------------------------------------------- 未成年相关词过滤
# 成人向（style="adult"）来源的句子，只要转写里出现下列任何词就整句剔除。
# 宁可错杀：亲属称谓里的“妹妹/弟弟”等设定词也一律算命中。
MINOR_TERMS = {
    "zh": ["小学", "中学", "初中", "高中生", "学生妹", "女学生", "男学生", "萝莉", "正太", "幼女", "幼童", "儿童",
           "小孩", "孩子", "未成年", "少女", "女童", "男童", "妹妹", "弟弟", "小妹", "侄女", "外甥女", "女儿",
           "校服", "jk", "初恋萌妹", "岁的", "十几岁", "小朋友", "婴", "宝宝"],
    "ja": ["小学", "中学", "高校生", "女子高生", "女子中学生", "ＪＫ", "JK", "JC", "JS", "ロリ", "ショタ", "幼女",
           "幼児", "児童", "子供", "子ども", "こども", "未成年", "少女", "妹", "いもうと", "弟", "おとうと",
           "娘", "ランドセル", "制服", "スク水", "園児", "歳", "才", "お兄ちゃん", "おにいちゃん", "お姉ちゃん",
           "おねえちゃん", "赤ちゃん", "ガキ", "がき", "ちびっ子"],
    "en": ["child", "children", "kid", "kids", "minor", "underage", "under age", "teen", "teens", "teenager",
           "schoolgirl", "schoolboy", "school girl", "school boy", "high school", "middle school", "elementary",
           "loli", "lolita", "shota", "little girl", "little boy", "young girl", "young boy", "daughter",
           "stepdaughter", "sister", "stepsister", "brother", "stepbrother", "niece", "nephew", "baby", "babies",
           "toddler", "infant", "years old", "year old", "uniform", "girl scout", "jailbait", "barely legal"],
    "ko": ["초등", "중학", "고등학생", "여고생", "여중생", "학생", "미성년", "어린이", "아이", "애기", "아기",
           "소녀", "소년", "로리", "쇼타", "여동생", "남동생", "동생", "딸", "교복", "살짜리", "오빠"],
    "vi": ["học sinh", "trẻ em", "trẻ con", "con nít", "em bé", "vị thành niên", "bé gái", "bé trai",
           "thiếu nữ", "em gái", "em trai", "con gái", "đồng phục", "tiểu học", "trung học", "tuổi teen"],
    "th": ["นักเรียน", "เด็ก", "ผู้เยาว์", "เยาวชน", "น้องสาว", "น้องชาย", "ลูกสาว", "ชุดนักเรียน",
           "ประถม", "มัธยม", "โลลิ", "ทารก", "วัยรุ่น"],
    "hi": ["बच्चा", "बच्ची", "बच्चे", "बच्चों", "नाबालिग", "स्कूल", "छात्रा", "छात्र", "लड़की", "बेटी",
           "बहन", "भाई", "किशोर", "बालक", "बालिका", "शिशु", "school", "teen", "minor", "kid"],
    "ms": ["kanak-kanak", "budak", "pelajar", "murid", "sekolah", "bawah umur", "remaja", "adik",
           "anak perempuan", "anak", "bayi", "gadis sunti", "pakaian seragam"],
}


def is_minor_related(text, lang):
    t = text.lower()
    terms = MINOR_TERMS.get(lang, []) + MINOR_TERMS["en"]
    for w in terms:
        w = w.lower()
        if re.fullmatch(r"[a-z \-]+", w):
            if re.search(r"(?<![a-z])" + re.escape(w) + r"(?![a-z])", t):
                return True
        elif w in t:
            return True
    return False


# 成人向真人语料：目前不启用任何来源，原因见 README-real.md / 运行汇总：
# - joujiboi/japanese-anime-speech-v2 的 nsfw 分割（非 gated，可下载）是美少女游戏/动画配音，
#   角色年龄无法核实，抽样首行就是“妹”设定台词；只靠转写词表无法排除未成年角色 → 不用。
# - 日语/中文 ASMR 存档（DeliberatorArchiver/*、OmniAICreator/ASMR-Archive-Processed、jasonfan/asmr-zh-r18）
#   要么没有人工转写（机器转写），要么内容设定无法核实 → 不用。
# 以后若找到明确全员成年、带人工转写的来源，加进 SOURCES 并把 style 设成 "adult"，
# 下载时会自动套用 is_minor_related() 过滤。

# ---------------------------------------------------------------- 转写清理规则
CJK_LANGS = {"zh", "ja", "th", "lo"}  # 不按空格分词的语言（韩语有空格，按词算）


def clean_text(t, lang):
    """去掉标注符号，保留说出来的词。规则依次：
    1) Whisper 式时间戳 <|0.00|>；2) 方括号标注 [noise] [laughter] [其他]；
    3) 尖括号标注 <unk> <inaudible> <overlap>；4) 花括号 {xx}；5) 双圆括号 ((不确定))；
    6) KsponSpeech 式双转写 (70%)/(칠십 퍼센트) 取前一个（书写形式），及噪声标记 b/ n/ o/ l/ u/ 和 +、*；
    7) 日语 CV 尾部的 "。." 去掉多余的点；8) 剩余 #、*、~、^ 等符号；9) 空白归一；
    10) 英语全大写转写（AMI/EDACC）转成句首大写的小写。"""
    if not t:
        return ""
    t = str(t)
    t = re.sub(r"<\|[\d.]+\|>", " ", t)
    t = re.sub(r"\[[^\]]*\]", " ", t)
    t = re.sub(r"<[^>]*>", " ", t)
    t = re.sub(r"\{[^}]*\}", " ", t)
    t = re.sub(r"\(\([^)]*\)\)", " ", t)
    t = re.sub(r"\(([^()/]*)\)/\(([^()]*)\)", r"\1", t)
    t = re.sub(r"(?<![^\s])[bnoluBNOLU]/", " ", t)
    if lang == "ko":
        t = re.sub(r"(?<=\S)[+*/](?=\s|$)", "", t)
    t = re.sub(r"。\.+$", "。", t)
    t = re.sub(r"[#*~^_|]+", " ", t)
    t = t.replace("\t", " ").replace("​", "")
    t = re.sub(r"\s+", " ", t).strip()
    t = t.strip('"').strip()
    if lang == "en" and re.search(r"[A-Z]", t) and not re.search(r"[a-z]", t):
        t = t.lower()
        t = re.sub(r"\bi\b", "I", t)
        t = re.sub(r"\bi'(m|ll|ve|d)\b", lambda m: "I'" + m.group(1), t)
        t = t[:1].upper() + t[1:]
    return t


def text_ok(t, lang):
    if not t:
        return False
    if re.search(r"IGNORE_TIME_SEGMENT|[<>\[\]{}]", t):
        return False
    if lang in CJK_LANGS:
        return len(re.sub(r"[\s\W\d_]", "", t)) >= 4
    return len([w for w in t.split() if re.search(r"\w", w)]) >= 3


def norm_gender(g):
    if g is None:
        return None
    s = str(g).strip().lower()
    if not s or s in ("nan", "none", "other", "unknown"):
        return None
    if s.startswith(("female", "woman", "f", "女")) or "female" in s or s.startswith("女"):
        return "female"
    if s.startswith(("male", "man", "m", "男")) or "male" in s:
        return "male"
    return None


# ---------------------------------------------------------------- 网络
def _hf_headers(url):
    """有 HF_TOKEN 环境变量（CI 仓库密钥）就带上：不带令牌按 IP 限流（429），门控数据集也取不到。"""
    h = {"User-Agent": "speech-e2e"}
    tok = os.environ.get("HF_TOKEN")
    if tok and url.startswith(HF):
        h["Authorization"] = f"Bearer {tok}"
    return h


def _curl_auth(url):
    return ["-H", "Authorization: Bearer " + os.environ["HF_TOKEN"]] if os.environ.get("HF_TOKEN") and url.startswith(HF) else []


def http_json(url, tries=5):
    last = None
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=_hf_headers(url)), timeout=60) as r:
                return json.loads(r.read())
        except Exception as e:  # noqa
            last = e
            time.sleep(3 * (i + 1))
    raise RuntimeError(f"{url}: {last}")


def download(url, dst):
    if os.path.exists(dst) and os.path.getsize(dst) > 0:
        return dst
    tmp = dst + ".part"
    for i in range(4):
        r = subprocess.run(["curl", "-fsSL", "--retry", "5", "--retry-delay", "5"] + _curl_auth(url) + ["-o", tmp, url])
        if r.returncode == 0:
            os.replace(tmp, dst)
            return dst
        time.sleep(10 * (i + 1))
    raise RuntimeError(f"下载失败 {url}")


def shard_urls(repo, cfg, split):
    urls = http_json(f"{HF}/api/datasets/{repo}/parquet/{cfg}/{split}")
    if not isinstance(urls, list) or not urls:
        raise RuntimeError(f"{repo} {cfg}/{split} 没有 parquet 分片")
    return urls


def rng_for(name):
    return random.Random(SEED + zlib.crc32(name.encode()))


# ---------------------------------------------------------------- 音频
def to_wav16k(data, dst):
    """任意编码（wav/flac/mp3/opus）字节 → 16 kHz 单声道 16-bit wav；返回时长（秒）或 None。"""
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    src = dst + ".src"  # 写临时文件而不是走管道：m4a/mp4 的 moov 在文件尾，管道读不了
    with open(src, "wb") as fo:
        fo.write(data)
    r = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-y", "-i", src,
                        "-ac", "1", "-ar", "16000", "-sample_fmt", "s16", "-f", "wav", dst],
                       stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
    os.remove(src)
    if r.returncode != 0 or not os.path.exists(dst):
        global _FFMPEG_ERRS
        if _FFMPEG_ERRS < 5:
            _FFMPEG_ERRS += 1
            print(f"    ffmpeg 失败（{data[:16]!r}）：{r.stderr.decode(errors='ignore')[-300:]}", flush=True)
        return None
    return wav_dur(dst)


_FFMPEG_ERRS = 0


def wav_dur(path):
    try:
        with wave.open(path) as w:
            return w.getnframes() / float(w.getframerate())
    except Exception:  # noqa
        return None


def median_f0(path):
    """语音帧中位基频（Hz），自相关法；用来核对/补全性别（标注缺失或明显不可靠时）。"""
    import numpy as np
    with wave.open(path) as w:
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768.0
    sr, fl, hop = 16000, 640, 160
    n = (len(x) - fl) // hop
    if n < 10:
        return None
    fr = np.stack([x[i * hop: i * hop + fl] for i in range(n)])
    fr = fr - fr.mean(1, keepdims=True)
    e = (fr ** 2).mean(1)
    fr = fr[e > np.percentile(e, 50)] * np.hanning(fl)
    spec = np.fft.rfft(fr, 2 * fl)
    ac = np.fft.irfft(np.abs(spec) ** 2)[:, :fl]
    ac = ac / (ac[:, :1] + 1e-9)
    lo, hi = sr // 400, sr // 60
    lag = ac[:, lo:hi].argmax(1) + lo
    peak = ac[np.arange(len(ac)), lag]
    f0 = sr / lag[peak > 0.45]
    if len(f0) < 10:
        return None
    return float(np.median(f0))


def pitch_gender(f0):
    if f0 is None:
        return None
    if f0 < 155:
        return "male"
    if f0 > 175:
        return "female"
    return None


def wav_quality(path):
    """粗略干净度：帧能量 95 分位 − 10 分位（dB）当 SNR 近似；削波比例；峰值 dBFS。"""
    import numpy as np
    with wave.open(path) as w:
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768.0
    if len(x) < 16000:
        return 0.0, 1.0, -99.0
    f = 400
    n = len(x) // f
    e = (x[: n * f].reshape(n, f) ** 2).mean(1) + 1e-10
    db = 10 * np.log10(e)
    snr = float(np.percentile(db, 95) - np.percentile(db, 10))
    clip = float((np.abs(x) > 0.99).mean())
    peak = float(20 * np.log10(np.abs(x).max() + 1e-9))
    return snr, clip, peak


# ---------------------------------------------------------------- 来源定义
def S(corpus, repo, cfg, split, n, style, text, **kw):
    d = dict(corpus=corpus, repo=repo, cfg=cfg, split=split, n=n, style=style, text=text)
    d.update(kw)
    return d


def cv(lang_cfg, corpus, n, **kw):
    """Common Voice 17（fixie-ai 转存，非 gated；mp3 48 kHz）。众包朗读，说话人/口音多。"""
    return S(corpus, "fixie-ai/common_voice_17_0", lang_cfg, "test", n, "read", "sentence",
             speaker="client_id", gender="gender", accent="accent", max_shards=3,
             note="Common Voice 17 众包朗读（fixie-ai 转存，非 gated）", **kw)


def words_to_segments(segs, gap=0.6, max_s=15.0, lead=0.15, tail=0.6):
    """YouTube 自动字幕（每条带 words: [{t: 相对毫秒, w: 词}]）→ 按词间停顿重新断句：[(起秒, 止秒, 文字)]。"""
    ws = []
    for g in segs:
        b0 = (g.get("start") or 0) / 1000
        for w in g.get("words") or []:
            txt = str(w.get("w") or "").strip()
            if txt:
                ws.append((b0 + (w.get("t") or 0) / 1000, txt))
    ws.sort()
    out, cur = [], []
    for i, (t, w) in enumerate(ws):
        if cur and (t - cur[-1][0] >= gap or t - cur[0][0] >= max_s):
            out.append(cur)
            cur = []
        cur.append((t, w))
    if cur:
        out.append(cur)
    res = []
    for k, c in enumerate(out):
        nxt = out[k + 1][0][0] if k + 1 < len(out) else c[-1][0] + tail
        prv = out[k - 1][-1][0] if k else 0.0
        b = max(prv + 0.05, c[0][0] - lead, 0.0)
        e = min(c[-1][0] + tail, nxt - 0.05)
        res.append((round(b, 2), round(e, 2), " ".join(w for _, w in c)))
    return res


def _not_chant(t):
    """念白/节奏声（“دوم تتك دوم تتك”）：不同的词不到一半就不要"""
    w = str(t or "").split()
    return len(w) >= 3 and len(set(w)) / len(w) >= 0.5


def shrutilipi_text(v):
    m = re.search(r":\n(.*)\nTransliteration", v or "", re.S)
    return m.group(1) if m else ""


SOURCES = {
    "zh": [
        S("wenetspeech_net", "TwinkStart/WenetSpeech", "default", "test_net", 300, "spontaneous", "text",
          note="WenetSpeech test_net：网络视频/播客，多场景含噪"),
        S("wenetspeech_meeting", "TwinkStart/WenetSpeech", "default", "test_meeting", 250, "conversational", "text",
          env="meeting", note="WenetSpeech test_meeting：真实会议远场"),
        S("kespeech", "TwinkStart/KeSpeech", "default", "test", 400, "accented", "Text", speaker_fn="kespeech",
          accent="Dialect", max_shards=4, balance="Dialect",
          note="KeSpeech：8 大方言区口音普通话（东北/西南/江淮/中原/冀鲁/兰银/胶辽/北京）"),
        dict(corpus="magicdata_ramc", kind="ramc", n=250, style="conversational",
             note="MagicData-RAMC：手机录制的自由对话（EaseZh 转存）"),
        S("covost_zh_en", "fixie-ai/covost2", "zh-CN_en", "test", 400, "read", "sentence", speaker="client_id",
          en_col="translation", max_shards=2,
          note="CoVoST 2 中→英：Common Voice 中文朗读 + 专业人工英文译文（中文作源语言的人工参考）"),
    ],
    "en": [
        S("edacc", "edinburghcstr/edacc", "default", "test", 350, "accented", "text", speaker="speaker",
          gender="gender", accent="accent", max_shards=6, balance="accent",
          note="EdAcc：40+ 种口音英语的自然对话（视频通话）"),
        S("ami_ihm", "edinburghcstr/ami", "ihm", "test", 200, "conversational", "text", speaker="speaker_id",
          max_shards=2, env="meeting", note="AMI 会议（头戴麦）"),
        S("earnings22", "distil-whisper/earnings22", "chunked", "test", 200, "phone", "transcription",
          speaker="file_id", max_shards=3, note="Earnings-22：全球公司财报电话会，多国口音"),
        S("svarah", "Bhargav0044/svarah1", "default", "train", 200, "accented", "text", accent_const="Indian English",
          max_shards=3, note="Svarah（印度 65 地区口音英语；ai4bharat 原版 gated，用公开转存）"),
        S("nigerian_en", "benjaminogbonna/nigerian_accented_english_dataset", "default", "test", 120, "accented",
          "sentence", speaker="client_id", accent_const="Nigerian English", note="尼日利亚口音英语朗读"),
        S("peoples_speech", "MLCommons/peoples_speech", "clean", "test", 150, "spontaneous", "text",
          max_shards=2, note="People's Speech：公开演讲/访谈录音"),
        S("chime6", "addyo07/noisy-hinglish-asr", "golden_v1", "en_real_noisy_chime6", 120, "noisy", "transcription",
          env="dinner-party", note="CHiME-6 家庭聚餐真实噪声对话（addyo07 汇编）"),
        S("covost_en_zh", "fixie-ai/covost2", "en_zh-CN", "test", 500, "read", "sentence", speaker="client_id",
          zh_col="translation", max_shards=3,
          note="CoVoST 2 英→中：Common Voice 英语朗读（多口音）+ 专业人工中文译文"),
    ],
    "ja": [
        S("reazonspeech", "japanese-asr/ja_asr.reazonspeech_test", "default", "test", 400, "spontaneous",
          "transcription", max_shards=3, note="ReazonSpeech：电视节目真人语音"),
        S("commonvoice", "japanese-asr/ja_asr.common_voice_8_0", "default", "test", 250, "read", "transcription",
          note="Common Voice 8 日语朗读"),
        S("hth_casual", "HTH-inc/japanese-casual-conversational-speech-golden-dataset-preview", "default", "train",
          100, "conversational", "transcription", speaker="speaker_id", gender="gender",
          note="日常口语（含方言），说话人带性别/年龄"),
        S("jsut_jvs_cv", "sin2piusc/CSS10_jsss_jvs_cv", "default", "train", 150, "read", "sentence", max_shards=2,
          note="JSUT/JSSS/JVS/CV 混合朗读"),
    ],
    "vi": [
        S("bud500", "Nampfiev1995/viet_bud500-opus", "default", "train", 250, "spontaneous", "transcription",
          max_shards=2, note="Bud500：播客/YouTube，南北中口音（原版 gated，用公开 opus 转存）"),
        S("gigaspeech2", "doof-ferb/gigaspeech2_vie", "default", "test", 250, "spontaneous", "transcription",
          max_shards=2, note="GigaSpeech2 越南语测试集（YouTube，人工校对）"),
        S("lsvsc", "doof-ferb/LSVSC", "default", "test", 200, "accented", "transcription", gender="gender",
          accent="dialect", max_shards=3, balance="dialect", note="LSVSC：标注南/北/中方言、性别"),
        S("vietmed", "doof-ferb/VietMed_labeled", "default", "test", 150, "conversational", "transcription",
          speaker="Speaker ID", note="VietMed：医疗场景真实对话"),
        S("fpt_fosd", "doof-ferb/fpt_fosd", "default", "train", 150, "noisy", "transcription", max_shards=2,
          note="FPT Open Speech：自然环境录音"),
        S("vivos", "nam24082003/viet_vivos", "default", "test", 150, "read", "transcription",
          note="VIVOS 安静环境朗读"),
    ],
    "th": [
        S("lotusdis", "nectec/LOTUSDIS", "default", "test", 300, "noisy", "sentence", speaker="speaker_id",
          gender_fn="lotus", env_col="mic", max_shards=2, note="LOTUSDIS：远场麦克风自然对话"),
        cv("th", "commonvoice", 250),
        S("gowajee", "huangjianbyte2024/thai_gowajee_corpus", "default", "train", 150, "read", "transcription",
          max_shards=2, note="Gowajee：语音助手指令"),
        S("thai_elderly", "huangjianbyte2024/thai_Elderly_Speech_dataset", "default", "train", 150, "accented",
          "transcription", accent_const="elderly", max_shards=2, note="泰国老年人语音（医疗/智能家居）"),
    ],
    "hi": [
        S("mucs_hinglish", "dianavdavidson/MUCS-Hinglish", "default", "test", 350, "spontaneous", "transcript",
          speaker="speaker_id", accent_const="Hinglish code-switch", note="MUCS 2021 印地语-英语夹杂"),
        S("indicvoices_conv", "addyo07/noisy-hinglish-asr", "golden_v1", "hi_conv_clean", 300, "conversational",
          "transcription", speaker="speaker_id", note="IndicVoices 测试集即兴/对话（addyo07 汇编，干净版）"),
        S("lahaja", "tiny-aya-translate/lahaja-eval", "default", "test", 300, "accented", "text",
          speaker="fname", gender="gender", accent="native_state", balance="native_state",
          note="Lahaja：印度各邦口音印地语（原版 gated，用公开转存）"),
        S("indicvoices_r", "SPRINGLab/IndicVoices-R_Hindi", "default", "train", 150, "conversational", "text",
          speaker="speaker_id", gender="gender", gender_map={0: "female", 1: "male"}, max_shards=2, note="IndicVoices-R 印地语（即兴+朗读）"),
        S("csfleurs_hineng", "Trelis/cs-fleurs-hineng-read-test", "default", "test", 200, "read", "transcription",
          accent_const="Hinglish code-switch", note="CS-FLEURS 印英夹杂朗读"),
        cv("hi", "commonvoice", 200),
        S("shrutilipi", "cmeraki/shrutilipi_hi", "default", "train", 100, "read", "hi_original",
          text_fn=shrutilipi_text, max_shards=1, note="Shrutilipi：全印广播电台新闻"),
    ],
    "ko": [
        S("ksponspeech_clean", "jubang0219/KsponSpeech", "default", "eval_clean", 350, "conversational",
          "transcription", note="KsponSpeech 评测集：自由对话（clean）"),
        S("ksponspeech_other", "jubang0219/KsponSpeech", "default", "eval_other", 250, "spontaneous",
          "transcription", note="KsponSpeech 评测集：自由对话（other，难）"),
        S("zeroth", "kresnik/zeroth_korean", "default", "test", 300, "read", "text", speaker="speaker_id",
          note="Zeroth 韩语朗读"),
        cv("ko", "commonvoice", 200),
    ],
    "lo": [
        S("lao_thesis", "SiangLao/lao-asr-thesis-dataset", "default", "test", 600, "accented", "text",
          speaker="speaker_id", gender="gender", gender_map={"M": "male", "F": "female"}, accent="accent", balance="accent",
          note="SiangLao 老挝语 ASR 数据集测试集：南/中/北口音、说话人标注、人工转写"),
        S("lao_thesis_dev", "SiangLao/lao-asr-thesis-dataset", "default", "dev", 300, "accented", "text",
          speaker="speaker_id", gender="gender", gender_map={"M": "male", "F": "female"}, accent="accent", balance="accent",
          note="SiangLao 老挝语 ASR 数据集 dev 集"),
        S("lao_stt", "KitTzk/lao_stt_training_data", "default", "validation", 200, "spontaneous", "sentence",
          note="KitTzk 老挝语 STT 数据（口语句子，来源未说明，弱参考）"),
    ],
    # 俄语（12-26 新增第十一种语言，先选型）：日常说话为主（电话、对智能音箱说话、远讲），朗读只留 Common Voice 当口音参照
    "ru": [
        S("opencalls", "Joarnixon/open-stt-calls", "default", "train", 350, "phone", "sentence", max_shards=2, env="telephone",
          note="Open STT 电话录音（真实通话口语，含口头语、脏话）"),
        S("golos_crowd", "bond005/sberdevices_golos_10h_crowd", "default", "test", 300, "spontaneous", "transcription",
          max_shards=2, note="Golos 众包：普通人用手机对语音助手说话（人工转写）"),
        S("golos_far", "bond005/sberdevices_golos_100h_farfield", "default", "test", 300, "noisy", "transcription",
          env="farfield", note="Golos 远讲：离智能音箱几米说话（真实房间混响）"),
        cv("ru", "commonvoice", 300),
    ],
    # ---- 12-27 七种新语言（西葡法德阿印尼菲，只备测试集，没接进 App）。和其他语言同一套：FLEURS 朗读 + 母语者口音朗读
    #      （Common Voice 按口音轮转）+ 母语者日常/自发说话；连续对话（带 dlg/t0）放 SOURCES_CONV。参考文字统一走
    #      ref_clean 多模型交叉核对（见 tests/speech_e2e/NEWLANG-STANDARD.md）。
    "es": [
        cv("es", "commonvoice", 450, balance="accent"),
        dict(corpus="ciempiess", kind="tar_tsv", repo="ciempiess/ciempiess_test", tsv="corpus/files/metadata_test.tsv",
             tar="corpus/speech/test.tar.gz", text="normalized_text", n=500, style="spontaneous", accent_const="México",
             env="radio", note="CIEMPIESS 测试集：墨西哥电台节目里的自发对话（人工转写，无标点小写），CC BY-SA 4.0"),
    ],
    "pt": [
        cv("pt", "commonvoice", 400, balance="accent"),
        S("coraa_mupe", "nilc-nlp/CORAA-MUPE-ASR", "default", "test", 600, "spontaneous", "original_text",
          speaker="speaker_code", gender="speaker_gender", gender_map={"M": "male", "F": "female"}, accent="birth_state",
          balance="birth_state", max_shards=4, where=lambda r: r.get("speaker_type") == "R",
          note="CORAA-MUPE：巴西各州出生的普通人口述访谈（只取受访者，按出生州轮转），人工转写"),
    ],
    "fr": [
        cv("fr", "commonvoice", 600, balance="accent"),
    ],
    "de": [
        cv("de", "commonvoice", 600, balance="accent"),
    ],
    "ar": [
        cv("ar", "commonvoice", 400, balance="accent"),
    ] + [S(f"casa_{c.lower()}", "UBC-NLP/Casablanca", c, "test", 100, "accented", "transcription", gender="gender",
           gender_map={"M": "male", "F": "female"}, accent_const=c, max_shards=1,
           note=f"Casablanca：{c} 电视剧/节目里的方言对白（人工转写，方言单列，不算口音）")
         for c in ("Egypt", "Jordan", "Palestine", "UAE", "Morocco", "Algeria", "Yemen", "Mauritania")] + [
        S("sada", "MohamedRashad/SADA22", "default", "test", 400, "accented", "cleaned_text", gender="speaker_gender",
          accent="speaker_dialect", balance="speaker_dialect", max_shards=2,
          where=lambda r: "Adult" in str(r.get("speaker_age")) and _not_chant(r.get("cleaned_text")),
          note="SADA：沙特电视节目对白（海湾/汉志/纳季德等方言，按方言轮转；只要成年人；去掉“咚咚哒”节奏念白）"),
    ],
    "id": [
        S("shunya_id", "shunyalabs/indonesian-speech-dataset", "default", "test", 500, "read", "transcript",
          note="shunyalabs 印尼语语音测试集（朗读句子，补说话人；来源未写明）"),
    ],
    "tl": [
        S("fsc_spont", "sapinsapin/filipinospeechcorpus", "default", "test", 600, "spontaneous", "sentence",
          speaker="speaker_id", gender="gender", max_shards=16, where=lambda r: r.get("speech_type") == "spontaneous",
          note="FSC 菲律宾语语料：录音室里自由说话（人工转写），MIT"),
        S("fsc_read", "sapinsapin/filipinospeechcorpus", "default", "test", 300, "read", "sentence",
          speaker="speaker_id", gender="gender", max_shards=16, where=lambda r: r.get("speech_type") == "read",
          note="FSC 菲律宾语语料：朗读句子"),
        S("magichub_tl", "keeve101/magic-hub-ms-tl-datasets", "tl", "test", 400, "read", "sentence",
          speaker="speaker_id", gender="gender", gender_map={"M": "male", "F": "female"}, accent="region_city",
          note="MagicHub 菲律宾语：照着聊天短信式的口语句子念（各地区说话人，人工转写）"),
    ],
    # ---- 12-30 第一拨再扩充（土耳其、意大利、波斯、孟加拉、乌尔都）：同一套——FLEURS 朗读 + Common Voice 口音朗读
    #      + 母语者日常/自发说话；连续对话放 SOURCES_CONV。调研见共享目录 newlang-wave1/research/。
    #      没收（要登录/申请）：IndicVoices、Kathbath（HF 门控）、KIParla 音频（要发邮件）、CLIPS（付费）、OOD-Speech 原版。
    "tr": [
        cv("tr", "commonvoice", 450, balance="accent"),
        S("mediaspeech_tr", "ymoslem/MediaSpeech", "tr", "train", 500, "spontaneous", "sentence",
          env="broadcast", note="MediaSpeech 土耳其语：新闻/媒体节目口语（人工转写），CC BY 4.0"),
    ],
    "it": [
        cv("it", "commonvoice", 450, balance="accent"),
        S("voxpopuli_it", "facebook/voxpopuli", "it", "test", 600, "spontaneous", "raw_text", speaker="speaker_id",
          gender="gender", balance="speaker_id", max_shards=2, where=lambda r: r.get("is_gold_transcript") is not False,
          note="VoxPopuli 意大利语：欧洲议会发言（半即兴演讲，人工转写），CC0"),
    ],
    "fa": [
        cv("fa", "commonvoice", 450, balance="accent"),
        dict(corpus="psrb", kind="files_csv", repo="PartAI/PSRB", csv="Labels.csv", n=344, style="spontaneous",
             note="PSRB 公开 1 小时样本：动画/播客/访谈/脱口秀/电话，口语非正式为主（人工转写）；仅研究用"),
    ],
    "bn": [
        cv("bn", "commonvoice", 450, balance="accent"),
        S("bengaliai", "arif11/Bengali_AI_Speech", "default", "train", 600, "spontaneous", "transcription",
          max_shards=2, where=lambda r: str(r.get("split")) != "train",
          note="Bengali.AI 竞赛集验证部分（众包录音，含口语对白式句子，人工审核）"),
    ],
    "ur": [
        cv("ur", "commonvoice", 600, balance="accent"),
    ],
    "ms": [
        S("malay_conv", "malaysia-ai/malay-conversational-speech-corpus", "default", "train", 800,
          "conversational", "Y", speaker="id", gender="gender", accent_fn="malay_conv",
          note="马来西亚人自由对话（MagicData 开源，malaysia-ai 转存）"),
    ],
}

# 12-15（D-006L）用户：“日常口语为主，可以加些长对话”“多补充对应语言的口语，地道语音表达测试集语音”。
# 补充的母语日常口语对话录音，单独打包 conv-{lang}.tar.gz（real-{lang} 不动，别的线程的基线不受影响）；
# 带 dlg/t0 的来源是按时间顺序取的连续句子，长对话测试按它拼成多轮来回的整段录音。
def callhome(lang, n):
    return S(f"callhome_{lang}", "BrunoHays/callhome-telephony", lang, "test", n, "conversational", "transcription",
             speaker="call_id", dlg_col="call_id", env="telephone", max_shards=4,
             note="CallHome：亲友之间的国际长途电话自由聊天（LDC，CC BY-NC-SA 转存）")


# 印度口音英语（R115，用户 12-28：“印度口音英语最难听出来翻译了”→ 以识别为主，补几百段真人测试）。
# 打包成 accent-{lang}.tar.gz，只在 run-cands.txt 写 accent=1 时并进识别测试，不动 real-/conv- 两个包（别的线程基线不变）。
# 来源都在 Hugging Face、不用登录：
#   equal-ai/conversational_english 验证集：印度人两人电话对话（客服/订票/银行等情景，33 段对话、约 3 小时，人工转写），
#     训练集（48k 句、约 43 小时）留给微调，测试只用验证集；language 列是说话人母语（Hindi/English_India），全是英语
#   Svarah（ai4bharat，印度 19 个邦 117 人：朗读 + 即兴回答 + 日常情景），公开转存全量 6656 句里抽
#   Common Voice 印度口音子集（WillHeld/india_accent_cv，众包朗读 9 万句）：只当朗读对照，句数少放
SOURCES_ACCENT = {
    "en": [
        S("inen_call", "equal-ai/conversational_english", "default", "validation", 900, "conversational", "sentence",
          speaker="episode_id", gender="gender", accent_const="Indian English", max_shards=1, env="mobile-phone",
          note="印度人两人电话情景对话（验证集，人工转写；训练集留作微调）"),
        S("inen_svarah", "Bhargav0044/svarah1", "default", "train", 900, "accented", "text", accent_const="Indian English",
          max_shards=3, note="Svarah 全量里抽（印度 19 邦 117 人，朗读+即兴+日常情景）"),
        S("inen_cv", "WillHeld/india_accent_cv", "default", "train", 400, "read", "sentence", speaker="client_id",
          gender="gender", accent_const="Indian English", max_shards=2, note="Common Voice 印度口音众包朗读（对照）"),
    ],
}


SOURCES_CONV = {
    # D-009L（12-17 用户：软件主要是日常交流，包括成人场景/话题，“不是用来学术，论文之类的”）：英语日常对聊以前只有
    # CHiME-6 聚会 + EDACC → 加 Santa Barbara 美式英语口语语料（60 段真实生活录音：家里聊天、打电话、吃饭、吵架、
    # 讲故事；MIT 许可；分句时间来自 mmaciej2/sbcsae_preparation 的 STM，Apache-2.0）
    "en": [dict(corpus="sbcsae", kind="stm_parquet", repo="dklement/SBCSAE", cfg="default", split="test",
                stm_git="https://github.com/mmaciej2/sbcsae_preparation", stm_dir="ASR", n=900, per_episode=15,
                style="conversational", note="Santa Barbara 美式英语日常口语（家里/电话/饭桌真实对话，按 STM 分句）"),
           # D-013E（用户 12-25：英语也要测不那么标准的，方言不测）：real-en 里 EdAcc 每种口音只有约 24 句，报不准；
           # 验证集和 real-en 用的测试集不重叠，按口音轮转多取。没收：L2-ARCTIC（要填姓名邮箱才能下、以朗读为主）
           S("edacc_val", "edinburghcstr/edacc", "default", "validation", 900, "accented", "text", speaker="speaker",
             gender="gender", accent="accent", max_shards=12, balance="accent",
             note="EdAcc 验证集：各国口音英语的视频通话闲聊，按口音轮转")],
    # CallHome 中/英的转存是 5–10 分钟一整段、没有分句时间，切不出句子（12-15 实测），只留日语（日语那份是短段）
    "zh": [
           dict(corpus="ramc_long", kind="ramc", n=600, episodes=True, style="conversational",
                note="MagicData-RAMC 手机自由对话：每段对话取连续 ~40 句（长对话测试用；可能和 real 里随机抽的 magicdata_ramc 有少量同句）"),
           # D-009L 语料线第四轮（12-17 20:31）：车内多人自由对话（AISHELL-5 开发集转存，按 LJSpeech 格式切好的短句 + train.csv），
           # 车内噪声/多人抢话，补中文噪声环境（用户 R35 噪声范围含中文）；原句很碎，只要 ≥4 个字的，按顺序每段取连续 40 句
           dict(corpus="aishell5_dev", kind="zip_csv", url="https://huggingface.co/datasets/gitpull/AISHELL-5-Dev/resolve/main/Dev.zip",
                csv="Dev/train.csv", wav_dir="Dev/", n=400, per_episode=40, style="conversational", env="car",
                note="AISHELL-5 开发集：车内多人自由对话（噪声、抢话），按文件顺序取连续句")],
    "ja": [callhome("ja", 500),
           dict(corpus="magichub_ja", kind="dialog_files", repo="MagicDataTech/Japanese_Spontaneous_Conversation_Training_Dataset",
                n=500, per_episode=40, style="conversational", env="mobile-phone",
                note="MagicData 日语自由对话（两人手机对聊，整段对话 + 时间戳转写，Apache-2.0）"),
           # D-007L（用户 12-16 13:53 问）：动画配音只用 SFW 分割——情绪夸张、语速快的口语，HAAS 在这类录音上错 17–25%；
           # NSFW 分割角色年龄无法核实，不用（见上面“成人向真人语料”）
           S("anime_sfw", "joujiboi/japanese-anime-speech-v2", "default", "sfw", 400, "spontaneous", "transcription",
             max_shards=2, note="动画/游戏配音（仅 SFW 分割），情绪夸张的口语")],
    "th": [S("lotusdis_val", "nectec/LOTUSDIS", "default", "validation", 400, "conversational", "sentence",
             speaker="speaker_id", gender_fn="lotus", env_col="mic", max_shards=2, note="LOTUSDIS 验证集：远场自然对话"),
           S("porjai_korat", "CMKL/Porjai-Thai-voice-dataset-korat", "default", "train", 300, "accented", "sentence",
             accent="dialect_type", max_shards=1, note="Porjai 呵叻（Korat）方言泰语"),
           dict(corpus="nexdata_th", kind="dialog_files",
                repo="Nexdata-AI/211-Hours-Thai-Full-Duplex-Spontaneous-Dialogue-Smartphone-speech-Data-Sample",
                n=150, per_episode=150, style="conversational", env="mobile-phone", note="Nexdata 泰语全双工自由对话样例"),
           S("tvspeech", "typhoon-ai/TVSpeech", "default", "test", 570, "spontaneous", "sentence", max_shards=4,
             note="Typhoon TVSpeech：YouTube 财经/科技/综艺 vlog，真实环境口语（有噪声、抢话）"),
           S("isan", "typhoon-ai/thai-dialect-isan-dataset", "default", "test", 500, "accented", "isan_spelling", max_shards=4,
             accent_const="Isan", note="伊森话（泰东北，和老挝语同源）看提示自由回答，泰文拼写；也当老挝语口语的代理参考")],
    # D-010L（12-18，语料线第四轮候选表 search2/vi-th-lo.md）：越南语是第二优先语言，conv 集原来空着。
    # ViMD（EMNLP 2024）：63 个省电视台新闻/采访，人工转写，按省份轮转抽样 → 补口音和播报类（用户 12-17：广播/新闻也可以）；
    # 测试集 14 个分片随机取 4 个（约 1.7 GB）。0 = 女、1 = 男。CC-BY-NC-ND-4.0（只记录）。
    # 没收：VietSuperSpeech（伪标签是 Zipformer 打的，和现用越南识别同源，量不出真错）；vi-conversation-300h 无转写（要先清洗）。
    "vi": [S("vimd", "nguyendv02/ViMD_Dataset", "default", "test", 400, "accented", "text",
             speaker="speakerID", gender="gender", gender_map={0: "female", 1: "male"}, accent="province_name",
             balance="province_name", max_shards=4, note="ViMD：63 省电视台新闻/采访（各省口音，人工转写）")],
    # D-007L（12-16）：用户最终目标纳入韩语，补韩语日常口语对话（原来 real-ko 只有 zeroth 朗读、Common Voice）
    "ko": [dict(corpus="magichub_ko", kind="dialog_files", repo="MagicHub/korean-conversational-speech-corpus",
                n=500, per_episode=40, style="conversational", env="mobile-phone",
                note="MagicHub 韩语自由对话（两人手机对聊，22 段 5.2 小时，时间戳转写；仅限学术研究）")],
    # D-009L（12-17 用户“老挝语再找”）：YODAS3 老挝语 YouTube 长视频（96 段，带分段时间戳字幕，CC-BY-4.0）——
    # 目前唯一能免登录拿到的老挝语真人非朗读录音；字幕可能是上传者手打也可能是自动的，算弱参考（R35 交叉清洗后再定）。
    # 有些行 locale 标错（sr/hu 等），按字幕里老挝文字符比例过滤。shunyalabs 测试集是朗读句子，补说话人。
    "lo": [dict(corpus="yodas3_lo", kind="yodas3", repo="espnet/yodas3", cfg="lo_metadata", n=900, per_episode=30,
                style="spontaneous", note="YODAS3 老挝语 YouTube 视频（vlog/访谈/广播类，按字幕时间戳切句，弱参考）"),
           S("shunya_lo", "shunyalabs/lao-speech-dataset", "default", "test", 405, "read", "transcript",
             note="shunyalabs 老挝语语音测试集（朗读句子，补说话人；来源未写明）")],
    # 12-27 七种新语言的连续对话 / 视频口语。YODAS3.1 的字幕带逐词时刻，多半是 YouTube 自动字幕 → 弱参考，必须经
    # ref_clean 多模型交叉核对后才进主表（德语、菲律宾语没有公开的日常对话录音，主要靠它）。CallHome 只有一部分是短段。
    "es": [S("callhome_es", "BrunoHays/callhome-telephony", "es", "test", 300, "conversational", "transcription",
             dlg_col="call_id", env="telephone", where=lambda r: float(r.get("dur") or 99) <= MAX_DUR,
             note="CallHome 西语：亲友国际长途电话（8 kHz；original_transcription 和音频对不上，用 transcription）"),
           dict(corpus="yodas_es", kind="yodas3", repo="espnet/yodas3.1", cfg="es_metadata", n=600, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 西语 YouTube 视频口语（按字幕时刻切句，弱参考）")],
    "pt": [dict(corpus="yodas_pt", kind="yodas3", repo="espnet/yodas3.1", cfg="pt_metadata", n=600, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 葡语 YouTube 视频口语（弱参考）")],
    "fr": [dict(corpus="yodas_fr", kind="yodas3", repo="espnet/yodas3.1", cfg="fr_metadata", n=700, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 法语 YouTube 视频口语（弱参考）")],
    "de": [S("callhome_de", "BrunoHays/callhome-telephony", "de", "test", 300, "conversational", "transcription",
             dlg_col="call_id", env="telephone", where=lambda r: float(r.get("dur") or 99) <= MAX_DUR,
             note="CallHome 德语：亲友国际长途电话（8 kHz；只有约 100 段是 30 秒内的短段）"),
           dict(corpus="yodas_de", kind="yodas3", repo="espnet/yodas3.1", cfg="de_metadata", n=900, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 德语 YouTube 视频口语（弱参考，德语日常口语主要靠它）")],
    "ar": [dict(corpus="yodas_ar", kind="yodas3", repo="espnet/yodas3.1", cfg="ar_metadata", n=600, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 阿语 YouTube 视频口语（弱参考，标准语和方言混杂）")],
    "id": [dict(corpus="yodas_id", kind="yodas3", repo="espnet/yodas3.1", cfg="id_metadata", n=900, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 印尼语 YouTube 视频口语（弱参考，印尼语日常口语主要靠它）")],
    "tl": [dict(corpus="yodas_tl", kind="yodas3", repo="espnet/yodas3.1", cfg="fil_metadata", n=900, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 菲律宾语 YouTube 视频口语（弱参考，常夹英语）")],
    # 12-30 第一拨：土耳其语有真人视频通话自由对话（每人单独一路音频）；其余四种只有 YouTube 视频口语（弱参考，按逐词时刻重切）
    "tr": [dict(corpus="turnturk", kind="turnturk", repo="tugrulbayrak/Real-TurnTurk", n=900, style="conversational",
                env="video-call", note="Real-TurnTurk：两人视频通话自由聊天，每人单独一路音频，按停顿并句（转写时刻对齐），Apache-2.0"),
           dict(corpus="yodas_tr", kind="yodas3", repo="espnet/yodas3.1", cfg="tr_metadata", n=600, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 土耳其语 YouTube 视频口语（弱参考）")],
    "it": [dict(corpus="yodas_it", kind="yodas3", repo="espnet/yodas3.1", cfg="it_metadata", n=900, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 意大利语 YouTube 视频口语（弱参考，KIParla 音频没申请到前顶上）")],
    "fa": [dict(corpus="yodas_fa", kind="yodas3", repo="espnet/yodas3.1", cfg="fa_metadata", n=900, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 波斯语 YouTube 视频口语（弱参考）")],
    "bn": [dict(corpus="yodas_bn", kind="yodas3", repo="espnet/yodas3.1", cfg="bn_metadata", n=900, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 孟加拉语 YouTube 视频口语（弱参考）")],
    "ur": [dict(corpus="yodas_ur", kind="yodas3", repo="espnet/yodas3.1", cfg="ur_metadata", n=900, per_episode=30,
                max_meta=1, style="spontaneous", note="YODAS3.1 乌尔都语 YouTube 视频口语（弱参考，乌尔都语日常口语主要靠它）")],
    "hi": [S("conv_hindi", "equal-ai/conversational_hindi", "default", "validation", 600, "conversational", "sentence",
             speaker="speaker_id", gender="gender", dlg_col="episode_id", t0_col="start_time", episodes=True,
             per_episode=30, env="telephone", max_shards=3, note="印地语客服/调查电话两人对话（按通话顺序取连续句）")],
}


# ---------------------------------------------------------------- 选样
def pick_balanced(cands, n, rng, key):
    """按 key（说话人或口音）轮转抽样，尽量覆盖更多说话人/口音。"""
    groups = collections.defaultdict(list)
    for c in cands:
        groups[key(c)].append(c)
    keys = sorted(groups, key=str)
    rng.shuffle(keys)
    for k in keys:
        rng.shuffle(groups[k])
    out = []
    while len(out) < n and keys:
        nxt = []
        for k in keys:
            if groups[k]:
                out.append(groups[k].pop())
                if len(out) >= n:
                    break
            if groups[k]:
                nxt.append(k)
        keys = nxt
    return out


def _sources(set_):
    return {"conv": SOURCES_CONV, "accent": SOURCES_ACCENT}.get(set_, SOURCES)


class Builder:
    def __init__(self, lang, out, cache, set_="real"):
        self.lang, self.out, self.cache, self.set = lang, out, cache, set_

    def sources(self):
        return _sources(self.set).get(self.lang, [])

    def _init_dirs(self):
        self.rows, self.errors, self.ids = [], {}, set()
        os.makedirs(os.path.join(self.out, self.lang), exist_ok=True)
        os.makedirs(self.cache, exist_ok=True)

    def add(self, corpus, style, text, data, dur_hint=None, **meta):
        """写 wav 并记一行；成功返回 True。"""
        assert style in STYLES
        idx = sum(1 for r in self.rows if r["corpus"] == corpus)
        rid = f"{self.lang}-{corpus}-{idx:05d}"
        rel = f"wav/{corpus}/{rid}.wav"
        dst = os.path.join(self.out, self.lang, rel)
        dur = to_wav16k(data, dst) if isinstance(data, (bytes, bytearray)) else data(dst)
        if dur is None or dur < MIN_DUR or dur > MAX_DUR:
            if os.path.exists(dst):
                os.remove(dst)
            return False
        row = {"id": rid, "lang": self.lang, "corpus": corpus, "style": style, "text": text,
               "zh": meta.pop("zh", "") or "", "en": meta.pop("en", "") or "", "dur": round(dur, 2), "wav": rel}
        refs = {k: v for k, v in (meta.pop("refs", None) or {}).items() if v}
        if refs:
            row["refs"] = refs
        for k in ("speaker", "gender", "accent", "env", "dlg", "t0"):
            v = meta.get(k)
            if v not in (None, "", "nan"):
                row[k] = str(v)
        self.rows.append(row)
        return True

    # ---------------- FLEURS（八语都有，句子跨语言平行）
    def fleurs(self):
        lang = self.lang
        cfg = FLEURS_CFG[lang]
        import pyarrow.parquet as pq

        def table(c, cols, split):
            ts = []
            for i, u in enumerate(shard_urls("google/fleurs", c, split)):
                p = download(u, os.path.join(self.cache, f"fleurs_{c}_{split}_{i}.parquet"))
                ts.append(pq.read_table(p, columns=cols).to_pylist())
            return [r for t in ts for r in t]

        ok = 0
        for split in FLEURS_SPLITS.get(lang, ("test",)):
            # 参考译文：同一切分里同 id 的别种语言转写（FLoRes 专业人工译文）。中文源句取全部目标外语
            refs = {}
            for rl in (ZH_TARGETS if lang == "zh" else ("zh", "en")):
                if rl == lang:
                    continue
                refs[rl] = {}
                try:
                    for r in table(FLEURS_CFG[rl], ["id", "raw_transcription"], split):
                        refs[rl].setdefault(r["id"], r["raw_transcription"].strip())
                except Exception as e:  # noqa
                    print(f"  fleurs 参考 {rl}/{split} 取不到：{e}", flush=True)
            rows = table(cfg, ["id", "raw_transcription", "gender", "audio"], split)
            for r in sorted(rows, key=lambda r: (r["id"], (r["audio"] or {}).get("path") or "")):
                text = clean_text(r["raw_transcription"], lang)
                a = r.get("audio") or {}
                if not text or not a.get("bytes"):
                    continue
                ok += self.add("fleurs", "read", text, a["bytes"], zh=refs.get("zh", {}).get(r["id"], ""),
                               en=refs.get("en", {}).get(r["id"], ""), gender={0: "male", 1: "female"}.get(r.get("gender")),
                               speaker=None, refs={k: v.get(r["id"], "") for k, v in refs.items()})
        print(f"  fleurs: {ok} 句（参考译文 zh {sum(1 for x in self.rows if x['corpus']=='fleurs' and x['zh'])}"
              f" / en {sum(1 for x in self.rows if x['corpus']=='fleurs' and x['en'])}）", flush=True)

    # ---------------- 一般 parquet 来源
    def parquet_source(self, s):
        import pyarrow.parquet as pq
        lang, corpus = self.lang, s["corpus"]
        rng = rng_for(f"{lang}/{corpus}")
        urls = shard_urls(s["repo"], s["cfg"], s["split"])
        idx = list(range(len(urls)))
        ms = s.get("max_shards")
        if ms and len(idx) > ms:
            idx = sorted(rng.sample(idx, ms))
        paths = []
        for i in idx:
            paths.append(download(urls[i], os.path.join(self.cache, f"{corpus}_{i}.parquet")))
        # 先只读元数据列，选好样本再读音频
        cands = []
        for pi, p in enumerate(paths):
            f = pq.ParquetFile(p)
            names = f.schema_arrow.names
            audio_col = next((c for c in ("audio", "Audio", "filename", "audio_filepath") if c in names
                              and str(f.schema_arrow.field(c).type).startswith("struct")), None)
            if audio_col is None:
                raise RuntimeError(f"找不到音频列：{names}")
            meta_cols = [c for c in names if c != audio_col and not str(f.schema_arrow.field(c).type).startswith(("list", "large_list"))]
            t = f.read(columns=meta_cols).to_pylist()
            for ri, r in enumerate(t):
                if s.get("where") and not s["where"](r):   # 只要某些行（如 FSC 只要自发说话、CallHome 只要短段）
                    continue
                raw = r.get(s["text"])
                if s.get("text_fn"):
                    raw = s["text_fn"](raw)
                text = clean_text(raw, lang)
                if not text_ok(text, lang):
                    continue
                if s["style"] == "adult" and is_minor_related(text, lang):
                    continue
                dur = r.get("duration") or r.get("duration_s") or r.get("dur") or (r.get("duration_ms") or 0) / 1000 or None
                try:
                    dur = float(dur) if dur not in (None, "") else None
                except (TypeError, ValueError):
                    dur = None
                if dur and (dur < MIN_DUR or dur > MAX_DUR):
                    continue
                if r.get("end_time") is not None and r.get("begin_time") is not None:
                    d2 = r["end_time"] - r["begin_time"]
                    if d2 < MIN_DUR or d2 > MAX_DUR:
                        continue
                c = {"p": pi, "r": ri, "text": text, "audio_col": audio_col}
                c["speaker"] = r.get(s["speaker"]) if s.get("speaker") else None
                if s.get("speaker_fn") == "kespeech":
                    c["speaker"] = str(r.get("ID", "")).split("_")[0]
                g = r.get(s["gender"]) if s.get("gender") else None
                if s.get("gender_map") and g is not None:
                    g = s["gender_map"].get(g, g)
                if s.get("gender_fn") == "lotus":
                    g = {"M": "male", "F": "female"}.get(str(r.get("speaker_id", ""))[:1])
                c["gender"] = norm_gender(g)
                acc = s.get("accent_const") or (r.get(s["accent"]) if s.get("accent") else None)
                if s.get("accent_fn") == "malay_conv":
                    gs = str(r.get("gender") or "")
                    acc = gs.split(",", 1)[1].strip() if "," in gs else None
                c["accent"] = acc
                c["env"] = s.get("env") or (r.get(s["env_col"]) if s.get("env_col") else None)
                c["dlg"] = str(r.get(s["dlg_col"])) if s.get("dlg_col") else None      # 同一段对话（长对话测试按它拼接）
                try:
                    c["t0"] = round(float(r.get(s["t0_col"])), 2) if s.get("t0_col") else None
                except (TypeError, ValueError):
                    c["t0"] = None
                # 平行人工译文列（CoVoST 2 的 translation）
                for rl in ("zh", "en"):
                    col = s.get(f"{rl}_col")
                    c[rl] = str(r.get(col) or "").strip() if col else ""
                cands.append(c)
        if not cands:
            try:   # 打印前几行，方便查是字段名、时长还是文字过滤掉的
                f0 = pq.ParquetFile(paths[0])
                cols = [c for c in f0.schema_arrow.names if not str(f0.schema_arrow.field(c).type).startswith("struct")]
                print("    前 3 行：", [{k: str(v)[:80] for k, v in r.items()} for r in f0.read(columns=cols).slice(0, 3).to_pylist()], flush=True)
            except Exception as e:  # noqa
                print("    读样例行失败", e, flush=True)
            raise RuntimeError("没有可用候选（转写/时长过滤后为空）")
        bal = s.get("balance")
        if s.get("episodes"):
            # 长对话：整段对话按时间顺序取连续的句子（每段最多 per_episode 句），段的先后用固定种子打乱
            by_ep = collections.defaultdict(list)
            for c in cands:
                by_ep[c["dlg"]].append(c)
            eps = sorted(by_ep, key=str)
            rng.shuffle(eps)
            chosen = []
            for e in eps:
                chosen += sorted(by_ep[e], key=lambda c: (c["t0"] is None, c["t0"] or 0))[: s.get("per_episode", 40)]
                if len(chosen) >= int(s["n"] * 1.25) + 20:
                    break
        elif bal:
            # 先按口音轮转，再在口音内按说话人轮转
            by_acc = collections.defaultdict(list)
            for c in cands:
                by_acc[c["accent"] or ""].append(c)
            pool = []
            for a in sorted(by_acc):
                pool += pick_balanced(by_acc[a], len(by_acc[a]), rng,
                                      lambda c: c["speaker"] if c["speaker"] not in (None, "") else (c["p"], c["r"]))
            # 口音间轮转
            chosen = pick_balanced(pool, int(s["n"] * 1.25) + 20, rng, lambda c: c["accent"] or "")
        else:
            chosen = pick_balanced(cands, int(s["n"] * 1.25) + 20, rng,
                                   lambda c: c["speaker"] if c["speaker"] not in (None, "") else (c["p"], c["r"]))
        # 读音频（多取 25% 作备份，解码失败/超时长时补上）
        want = collections.defaultdict(list)
        for k, c in enumerate(chosen):
            want[c["p"]].append((k, c))
        audio = {}
        for pi, items in want.items():
            f = pq.ParquetFile(paths[pi])
            col = items[0][1]["audio_col"]
            rows_needed = sorted(set(c["r"] for _, c in items))
            # 按 row group 读，省内存
            rg_start, need_set = 0, set(rows_needed)
            for g in range(f.num_row_groups):
                nrows = f.metadata.row_group(g).num_rows
                hit = [r for r in range(rg_start, rg_start + nrows) if r in need_set]
                if hit:
                    col_data = f.read_row_group(g, columns=[col]).column(0).to_pylist()
                    for r in hit:
                        audio[(pi, r)] = col_data[r - rg_start]
                rg_start += nrows
        ok = 0
        for c in chosen:
            if ok >= s["n"]:
                break
            a = audio.get((c["p"], c["r"])) or {}
            data = a.get("bytes") if isinstance(a, dict) else None
            if not data and isinstance(a, dict) and a.get("array") is not None:   # 有的数据集存的是采样数组
                import io
                import numpy as np
                arr = np.clip(np.asarray(a["array"], np.float32), -1, 1)
                bio = io.BytesIO()
                with wave.open(bio, "wb") as wo:
                    wo.setnchannels(1)
                    wo.setsampwidth(2)
                    wo.setframerate(int(a.get("sampling_rate") or 16000))
                    wo.writeframes((arr * 32767).astype(np.int16).tobytes())
                data = bio.getvalue()
            hp = (a.get("path") or "") if isinstance(a, dict) else ""
            if not data and hp.startswith("hf://datasets/"):
                # 音频没内嵌进 parquet，只给了仓库内路径：hf://datasets/<repo>@<rev>/<file> → resolve 直链
                m = re.match(r"hf://datasets/([^@]+/[^@/]+)@([^/]+)/(.+)$", hp)
                if m:
                    tmp = os.path.join(self.cache, "hfpath_" + os.path.basename(m[3]))
                    try:
                        download(f"{HF}/datasets/{m[1]}/resolve/{m[2]}/{m[3]}", tmp)
                        data = open(tmp, "rb").read()
                        os.remove(tmp)
                    except Exception as e:  # noqa
                        print(f"    取音频失败 {hp}: {e}", flush=True)
            if not data:
                if not getattr(self, "_warned_" + corpus, False):
                    setattr(self, "_warned_" + corpus, True)
                    print(f"    无音频字节：{str(a)[:200]}", flush=True)
                continue
            ok += self.add(corpus, s["style"], c["text"], data, speaker=c["speaker"], gender=c["gender"],
                           accent=c["accent"], env=c["env"], zh=c.get("zh"), en=c.get("en"), dlg=c.get("dlg"), t0=c.get("t0"),
                           refs={k: c[k] for k in ("zh", "en") if c.get(k)})
        for p in paths:
            os.remove(p)
        print(f"  {corpus}: {ok} 句（候选 {len(cands)}，分片 {len(paths)}/{len(urls)}）", flush=True)
        if ok == 0:
            raise RuntimeError("音频全部解码失败")

    # ---------------- MagicData-RAMC（tar.gz：整段对话 wav + 带时间戳转写）
    def ramc(self, s):
        import pyarrow.parquet as pq
        import numpy as np
        rng = rng_for(f"{self.lang}/{s['corpus']}")
        repo = "EaseZh/magicdata_ramc"
        txt = {}
        for i, u in enumerate(shard_urls(repo, "default", "test")):
            p = download(u, os.path.join(self.cache, f"ramc_txt_{i}.parquet"))
            for r in pq.read_table(p, columns=["txt", "__key__"]).to_pylist():
                key = r["__key__"].split("/")[-1]
                body = r["txt"]
                if not body:
                    continue
                if body.startswith('"'):
                    body = json.loads(body)
                segs = []
                for line in body.splitlines():
                    m = re.match(r"\[([\d.]+),([\d.]+)\]\t(\S+)\t([^\t]*)\t(.*)$", line)
                    if not m:
                        continue
                    b, e, spk, info, t = float(m[1]), float(m[2]), m[3], m[4], m[5]
                    t = clean_text(t, "zh")
                    if "爱数智慧" in t or not text_ok(t, "zh") or not (MIN_DUR <= e - b <= MAX_DUR):
                        continue
                    segs.append((b, e, spk, info, t))
                txt[key] = segs
        convs = sorted(k for k in txt if txt[k])
        per = max(2, s["n"] // max(1, len(convs)) + 1)
        plan = {}
        for k in convs:
            segs = list(txt[k])
            if s.get("episodes"):   # 长对话：取每段对话中间一截连续的句子（按时间顺序）
                segs.sort()
                st = rng.randrange(max(1, len(segs) - per))
                plan[k] = segs[st:st + per]
            else:
                rng.shuffle(segs)
                plan[k] = segs[:per]
        tar_path = download(f"{HF}/datasets/{repo}/resolve/main/test.tar.gz", os.path.join(self.cache, "ramc_test.tar.gz"))
        ok = 0
        with tarfile.open(tar_path, "r|gz") as tf:
            for m in tf:
                if not m.isfile() or not m.name.endswith(".wav"):
                    continue
                key = os.path.basename(m.name)[:-4]
                if key not in plan:
                    continue
                f = tf.extractfile(m)
                raw = f.read()
                tmp = os.path.join(self.cache, "ramc_conv.wav")
                with open(tmp, "wb") as fo:
                    fo.write(raw)
                with wave.open(tmp) as w:
                    sr, ch, sw = w.getframerate(), w.getnchannels(), w.getsampwidth()
                    x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16 if sw == 2 else np.uint8)
                if ch > 1:
                    x = x.reshape(-1, ch)[:, 0]
                for b, e, spk, info, t in plan[key]:
                    if ok >= s["n"]:
                        break
                    seg = x[int(b * sr): int(e * sr)]
                    import io
                    bio = io.BytesIO()
                    with wave.open(bio, "wb") as wo:
                        wo.setnchannels(1)
                        wo.setsampwidth(2)
                        wo.setframerate(sr)
                        wo.writeframes(seg.astype(np.int16).tobytes())
                    g = norm_gender(info.split(",")[0])
                    acc = info.split(",", 1)[1] if "," in info else None
                    ok += self.add(s["corpus"], s["style"], t, bio.getvalue(), speaker=spk, gender=g,
                                   accent=acc, env="mobile-phone", dlg=key if s.get("episodes") else None,
                                   t0=round(b, 2) if s.get("episodes") else None)
                os.remove(tmp)
        os.remove(tar_path)
        print(f"  {s['corpus']}: {ok} 句（对话 {len(convs)} 段）", flush=True)
        if ok == 0:
            raise RuntimeError("RAMC 没切出句子")

    # ---------------- 整段录音在 parquet、分句时间在另一个 git 仓库的 STM 里（SBCSAE）
    def zip_csv(self, s):
        """整包 zip：里面一个 csv（audio,text）+ 切好的短句 wav（LJSpeech 格式）。文件按录音顺序编号，
        每 per_episode 句连成一段（dlg=第几段），各段从文件里均匀取开头位置。"""
        import csv
        import io
        import zipfile
        rng = rng_for(f"{self.lang}/{s['corpus']}")
        pth = download(s["url"], os.path.join(self.cache, s["corpus"] + ".zip"))
        z = zipfile.ZipFile(pth)
        rows = list(csv.DictReader(io.StringIO(z.read(s["csv"]).decode("utf-8-sig"))))
        rows = [r for r in rows if text_ok(clean_text(r.get("text", ""), self.lang), self.lang)]
        per = s.get("per_episode", 40)
        n_ep = max(1, s["n"] // per)
        step = max(per, len(rows) // n_ep)
        cands = list(range(0, max(1, len(rows) - per + 1), step))
        starts = sorted(rng.sample(cands, min(n_ep, len(cands))))
        ok = 0
        for ei, st in enumerate(starts):
            for k, r in enumerate(rows[st:st + per]):
                if ok >= s["n"]:
                    break
                name = s["wav_dir"] + r["audio"].replace("\\", "/")
                try:
                    data = z.read(name)
                except KeyError:
                    continue
                if self.add(s["corpus"], s["style"], clean_text(r["text"], self.lang), data,
                            env=s.get("env"), dlg=f"{s['corpus']}-{ei:03d}", t0=k):
                    ok += 1
        print(f"  {s['corpus']}：{len(rows)} 句可用，取 {ok} 句（{len(starts)} 段）", flush=True)

    def stm_parquet(self, s):
        """STM 行：文件 声道 说话人 起 止 [<标签>] 文本。按录音取中间一截连续句子（dlg=录音名、t0=开始秒）。
        转写里的 <LAUGH>/<YELL> 去掉；含 <UNK>、<L2 外语、#（匿名化听不清）的句子整句不要；~/$ 匿名名字前缀去掉。"""
        import glob
        import io
        import numpy as np
        import pyarrow.parquet as pq
        rng = rng_for(f"{self.lang}/{s['corpus']}")
        gdir = os.path.join(self.cache, s["corpus"] + "_stm")
        if not os.path.isdir(gdir):
            subprocess.run(["git", "clone", "--depth", "1", s["stm_git"], gdir], check=True)
        segs = collections.defaultdict(list)
        stm_files = glob.glob(os.path.join(gdir, s.get("stm_dir", ""), "**", "*.stm"), recursive=True)
        # sbcsae_preparation 每段录音有三版同一份转写（aligned_for_asr / aligned_for_diar / original，起止略不同），
        # 全读会每句切成 3 条（长段线 8xeymh 12-21 发现）→ 有 aligned_for_asr 就只读它
        asr_only = [f for f in stm_files if "aligned_for_asr" in os.path.basename(f)]
        if asr_only:
            stm_files = asr_only
        for fn in stm_files:
            for line in open(fn, encoding="utf-8", errors="replace"):
                if line.startswith(";;") or not line.strip():
                    continue
                parts = line.split(None, 5)
                if len(parts) < 6:
                    continue
                rec, _ch, spk, b, e, rest = parts
                rest = re.sub(r"^<[^>]*>\s*", "", rest.strip())   # 可选的 <o,f0,male> 标签
                if re.search(r"<UNK>|<L2|#", rest):
                    continue
                t = re.sub(r"<[A-Z]+>", " ", rest).replace("~", "").replace("$", "")
                t = clean_text(t, self.lang)
                try:
                    b, e = float(b), float(e)
                except ValueError:
                    continue
                if text_ok(t, self.lang) and len(t.split()) >= 3 and MIN_DUR <= e - b <= MAX_DUR:
                    segs[os.path.splitext(os.path.basename(rec))[0]].append((b, e, spk, t))
        print(f"  STM {len(stm_files)} 个文件，{len(segs)} 段录音有可用句子", flush=True)
        if not segs:
            raise RuntimeError("STM 里没读到句子")
        ok, recs = 0, 0
        for i, u in enumerate(shard_urls(s["repo"], s["cfg"], s["split"])):
            if ok >= s["n"]:
                break
            pth = download(u, os.path.join(self.cache, f"{s['corpus']}_{i}.parquet"))
            f = pq.ParquetFile(pth)
            base = 0
            for rg in range(f.num_row_groups):
                tab = f.read_row_group(rg)
                for row in tab.to_pylist():
                    a = row.get("audio") or {}
                    cand_ids = [str(v) for k, v in row.items() if k != "audio" and isinstance(v, str)]
                    if isinstance(a, dict) and a.get("path"):
                        cand_ids.append(os.path.splitext(os.path.basename(a["path"]))[0])
                    key = next((c for c in cand_ids if c in segs), None)
                    if key is None:
                        key = next((k for k in segs for c in cand_ids if k.lower() in c.lower()), None)
                    if key is None or ok >= s["n"]:
                        continue
                    raw = a.get("bytes") if isinstance(a, dict) else None
                    if not raw:
                        continue
                    full = os.path.join(self.cache, "stm_full.wav")
                    if to_wav16k(raw, full) is None:
                        continue
                    with wave.open(full) as w:
                        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16)
                    lst = sorted(segs[key])
                    st = rng.randrange(max(1, len(lst) - s["per_episode"]))
                    recs += 1
                    for b, e, spk, t in lst[st:st + s["per_episode"]]:
                        bio = io.BytesIO()
                        with wave.open(bio, "wb") as wo:
                            wo.setnchannels(1)
                            wo.setsampwidth(2)
                            wo.setframerate(16000)
                            wo.writeframes(x[int(b * 16000): int(e * 16000)].tobytes())
                        ok += self.add(s["corpus"], s["style"], t, bio.getvalue(), speaker=f"{key}-{spk}",
                                       dlg=key, t0=round(b, 2))
                    os.remove(full)
                base += tab.num_rows
            os.remove(pth)
        print(f"  {s['corpus']}: {ok} 句（录音 {recs} 段）", flush=True)
        if ok == 0:
            raise RuntimeError("STM+parquet 没切出句子（录音名对不上？）")

    # ---------------- YODAS3：一行一整段 YouTube 视频 + JSON 分段字幕（start/duration 毫秒）
    def yodas3(self, s):
        """元数据 data/<lang>/metadata/NNNN.parquet（一行一段视频：id、分段字幕 JSON），音频在同号 data/<lang>/audio/NNNN.tar
        （成员 <id>.webm）。按字幕时间戳切句；每段视频取中间一截连续句子（dlg=视频 id、t0=开始秒）；
        老挝文字符占比不够的视频/句子丢掉（有些视频 locale 标错）。"""
        import io
        import numpy as np
        import pyarrow.parquet as pq
        rng = rng_for(f"{self.lang}/{s['corpus']}")
        script = {"lo": (0x0E80, 0x0EFF), "ar": (0x0600, 0x06FF), "fa": (0x0600, 0x06FF), "ur": (0x0600, 0x06FF),
                  "bn": (0x0980, 0x09FF)}.get(self.lang)
        if self.lang in ("es", "pt", "fr", "de", "id", "tl", "tr", "it"):   # 拉丁字母语言：拉丁字母（含带符号字母）占比
            script = (0x41, 0x24F)

        def ratio(t):
            letters = [c for c in t if c.isalpha()]
            if not letters or not script:
                return 1.0 if letters else 0.0
            return sum(script[0] <= ord(c) <= script[1] for c in letters) / len(letters)
        plan = collections.defaultdict(dict)   # 分片号 → {视频 id: 句子列表}
        metas = shard_urls(s["repo"], s["cfg"], "train")
        if s.get("max_meta"):   # 大语种元数据几百个分片，只读前几个（每个分片对应同号音频包，音频包 8 GB 左右）
            metas = metas[: s["max_meta"]]
        for i, u in enumerate(metas):
            pth = download(u, os.path.join(self.cache, f"{s['corpus']}_meta_{i}.parquet"))
            f = pq.ParquetFile(pth)
            cols = [c for c in ("id", "shard", "transcript") if c in f.schema_arrow.names]
            for r in f.read(columns=cols).to_pylist():
                try:
                    segs = json.loads(r.get("transcript") or "[]")
                except (TypeError, ValueError):
                    continue
                good = []
                if any(g.get("words") for g in segs):
                    # 12-27：带逐词时刻的是 YouTube 自动/滚动字幕——每条字幕的显示时长和真正说这几个词的时间对不上
                    # （菲律宾语 919 句里 2 个核对模型都对不上的占 99%），而且一条字幕常从半句切起。改成按逐词时刻
                    # 把整段视频的词连起来，在词间停顿 ≥0.6 秒处断句（最长 15 秒），起点提前 0.15 秒、终点到最后一个词后 0.6 秒
                    good = [(b, e, clean_text(t, self.lang)) for b, e, t in words_to_segments(segs)]
                    good = [(b, e, t) for b, e, t in good if text_ok(t, self.lang) and ratio(t) >= 0.8
                            and MIN_DUR <= e - b <= MAX_DUR]
                    segs = good or segs
                else:
                    for g in segs:
                        t = clean_text(g.get("text", ""), self.lang)
                        b, d = (g.get("start") or 0) / 1000, (g.get("duration") or 0) / 1000
                        if text_ok(t, self.lang) and ratio(t) >= 0.8 and MIN_DUR <= d <= MAX_DUR:
                            good.append((b, b + d, t))
                if len(good) < 5 or len(good) < 0.5 * max(1, len(segs)):
                    continue   # 这段视频大半不是老挝文字幕，整段不要
                good.sort()
                st = rng.randrange(max(1, len(good) - s["per_episode"]))
                sh = r.get("shard")
                sh = f"{int(sh):04d}" if str(sh).isdigit() else str(sh or "0000")
                plan[sh][str(r["id"])] = good[st:st + s["per_episode"]]
        print(f"  字幕可用的视频 {sum(len(v) for v in plan.values())} 段，分片 {sorted(plan)}", flush=True)
        ok, vids, seen = 0, 0, set()
        lang_dir = s["cfg"].replace("_metadata", "")
        for sh in sorted(plan):
            if ok >= s["n"]:
                break
            url = f"{HF}/datasets/{s['repo']}/resolve/main/data/{lang_dir}/audio/{sh}.tar"
            for attempt in range(4):   # 8 GB 的包边下边解，代理偶尔中途断流：从头再读，已切过的视频跳过
                proc = subprocess.Popen(["curl", "-fsSL", "--retry", "5"] + _curl_auth(url) + [url], stdout=subprocess.PIPE)
                try:
                    with tarfile.open(fileobj=proc.stdout, mode="r|") as tf:
                        for m in tf:
                            if ok >= s["n"]:   # 够数就停，别把整个 8 GB 音频包读完
                                break
                            vid, ext = os.path.splitext(os.path.basename(m.name))
                            if ext.lower() in (".json", ".txt"):   # yodas3.1 每段视频旁边还有个同名 .json（元数据），不是音频
                                continue
                            if not m.isfile() or vid not in plan[sh] or vid in seen:
                                continue
                            full = os.path.join(self.cache, "yodas3_full.wav")
                            if to_wav16k(tf.extractfile(m).read(), full) is None:
                                continue
                            seen.add(vid)
                            with wave.open(full) as w:
                                x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16)
                            vids += 1
                            for b, e, t in plan[sh][vid]:
                                bio = io.BytesIO()
                                with wave.open(bio, "wb") as wo:
                                    wo.setnchannels(1)
                                    wo.setsampwidth(2)
                                    wo.setframerate(16000)
                                    wo.writeframes(x[int(b * 16000): int(e * 16000)].tobytes())
                                ok += self.add(s["corpus"], s["style"], t, bio.getvalue(), speaker=vid, env="youtube",
                                               dlg=vid, t0=round(b, 2))
                            os.remove(full)
                    proc.kill()
                    break
                except (tarfile.TarError, OSError, EOFError) as e:
                    proc.kill()
                    print(f"    音频包读到一半断了（第 {attempt + 1} 次，已 {ok} 句）：{e}", flush=True)
                    time.sleep(10)
        print(f"  {s['corpus']}: {ok} 句（视频 {vids} 段）", flush=True)
        if ok == 0:
            raise RuntimeError("YODAS3 没切出句子")

    # ---------------- 元数据 tsv + 一个大 tar.gz（CIEMPIESS 这类老式 HF 脚本数据集，没有 parquet）
    def tar_tsv(self, s):
        """tsv 列：audio_id / speaker_id / gender / duration / 文字列；音频在 tar.gz 里，成员名去掉扩展名 = audio_id。
        先按说话人轮转选好，再边下边解只取选中的。"""
        import csv
        import io
        rng = rng_for(f"{self.lang}/{s['corpus']}")
        tsv = download(f"{HF}/datasets/{s['repo']}/resolve/main/{s['tsv']}", os.path.join(self.cache, s["corpus"] + ".tsv"))
        cands = []
        with open(tsv, encoding="utf-8") as f:
            for r in csv.DictReader(f, delimiter="\t"):
                text = clean_text(r.get(s["text"]), self.lang)
                try:
                    dur = float(r.get("duration") or 0)
                except ValueError:
                    dur = 0
                if not text_ok(text, self.lang) or not (MIN_DUR <= dur <= MAX_DUR):
                    continue
                cands.append({"id": r["audio_id"], "text": text, "speaker": r.get("speaker_id"),
                              "gender": norm_gender(r.get("gender"))})
        chosen = pick_balanced(cands, int(s["n"] * 1.25) + 20, rng, lambda c: c["speaker"] or c["id"])
        want = {c["id"]: c for c in chosen}
        ok = 0
        proc = subprocess.Popen(["curl", "-fsSL", "--retry", "5", f"{HF}/datasets/{s['repo']}/resolve/main/{s['tar']}"],
                                stdout=subprocess.PIPE)
        with tarfile.open(fileobj=proc.stdout, mode="r|gz") as tf:
            for m in tf:
                if ok >= s["n"]:
                    break
                c = want.get(os.path.splitext(os.path.basename(m.name))[0])
                if not m.isfile() or c is None:
                    continue
                ok += self.add(s["corpus"], s["style"], c["text"], tf.extractfile(m).read(), speaker=c["speaker"],
                               gender=c["gender"], accent=s.get("accent_const"), env=s.get("env"))
        proc.kill()
        print(f"  {s['corpus']}: {ok} 句（候选 {len(cands)}）", flush=True)
        if ok == 0:
            raise RuntimeError("tar 里没取到选中的音频")

    # ---------------- 仓库里直接放 wav + 一个 csv 清单（PSRB 公开样本：Files/audio_N.wav + Labels.csv）
    def files_csv(self, s):
        """csv 第一列是音频路径；文字列按内容认（PSRB 的表头和数据列顺序对不上：表头写 duration 在前，数据是文字在前），
        取含本语言字母最多的那一列。"""
        import csv
        import io
        rng = rng_for(f"{self.lang}/{s['corpus']}")
        pth = download(f"{HF}/datasets/{s['repo']}/resolve/main/{s['csv']}", os.path.join(self.cache, s["corpus"] + ".csv"))
        with open(pth, encoding="utf-8-sig") as f:
            rows = list(csv.reader(f))[1:]
        cands = []
        for r in rows:
            if not r:
                continue
            txt = max(r[1:], key=lambda c: sum(ch.isalpha() and ord(ch) > 0x5FF for ch in c), default="")
            text = clean_text(txt, self.lang)
            if text_ok(text, self.lang):
                cands.append((r[0], text))
        rng.shuffle(cands)
        ok = 0
        for rel, text in cands:
            if ok >= s["n"]:
                break
            try:
                p = download(f"{HF}/datasets/{s['repo']}/resolve/main/{rel}", os.path.join(self.cache, "f_" + os.path.basename(rel)))
            except RuntimeError:
                continue
            with open(p, "rb") as f:
                ok += self.add(s["corpus"], s["style"], text, f.read(), env=s.get("env"))
            os.remove(p)
        print(f"  {s['corpus']}: {ok} 句（候选 {len(cands)}）", flush=True)
        if ok == 0:
            raise RuntimeError("csv 清单里一个音频都没取到")

    # ---------------- Real-TurnTurk：每段录音两路单人音频（webm）+ 带说话人和起止时刻的转写
    def turnturk(self, s):
        """转写是按固定窗口切的碎行（常在半句处断），同一人相邻行间隔 < 0.6 秒且合起来 ≤ 15 秒就并成一句，
        遇到句末标点断开；按时间顺序取，dlg=录音号、t0=开始秒。每人一路音频，不用分人。"""
        import csv
        import io
        import numpy as np
        tree = http_json(f"{HF}/api/datasets/{s['repo']}/tree/main?recursive=1")
        files = [x["path"] for x in tree if x.get("type") == "file"]
        recs = sorted({p.split("/")[0] for p in files if p.endswith("__text.csv")})

        def sec(t):
            h, m, x = t.split(":")
            return int(h) * 3600 + int(m) * 60 + float(x)
        ok = 0
        per = max(1, s["n"] // max(1, len(recs)))
        for rec in recs:
            txt = download(f"{HF}/datasets/{s['repo']}/resolve/main/{rec}/{rec}__text.csv", os.path.join(self.cache, rec + ".csv"))
            with open(txt, encoding="utf-8-sig") as f:
                lines = [(sec(r["start_time"]), sec(r["end_time"]), r["speaker"], r["text"].strip()) for r in csv.DictReader(f)]
            audio = {}
            for p in files:
                m = re.match(rf"{rec}/{rec}__[LR]_(p\d+)\.webm$", p)
                if m:
                    w = os.path.join(self.cache, f"{rec}_{m.group(1)}.wav")
                    if to_wav16k(open(download(f"{HF}/datasets/{s['repo']}/resolve/main/{p}", w + ".webm"), "rb").read(), w) is None:
                        continue
                    with wave.open(w) as wf:
                        audio[m.group(1)] = np.frombuffer(wf.readframes(wf.getnframes()), dtype=np.int16)
                    os.remove(w + ".webm")
            sents = []
            for b, e, spk, t in sorted(lines):
                last = sents[-1] if sents else None
                if (last and last[2] == spk and b - last[1] < 0.6 and e - last[0] <= 15.0
                        and not re.search(r"[.!?…]$", last[3])):
                    sents[-1] = (last[0], e, spk, last[3] + " " + t)
                else:
                    sents.append((b, e, spk, t))
            got = 0
            for b, e, spk, t in sents:
                if got >= per or spk not in audio:
                    continue
                text = clean_text(t, self.lang)
                if not text_ok(text, self.lang):
                    continue
                bio = io.BytesIO()
                with wave.open(bio, "wb") as wo:
                    wo.setnchannels(1)
                    wo.setsampwidth(2)
                    wo.setframerate(16000)
                    wo.writeframes(audio[spk][int(max(0, b - 0.1) * 16000): int((e + 0.3) * 16000)].tobytes())
                if self.add(s["corpus"], s["style"], text, bio.getvalue(), speaker=spk, env=s.get("env"), dlg=rec, t0=round(b, 2)):
                    got += 1
            ok += got
        print(f"  {s['corpus']}: {ok} 句（录音 {len(recs)} 段）", flush=True)
        if ok == 0:
            raise RuntimeError("Real-TurnTurk 没切出句子")

    # ---------------- 整段对话录音 + 带时间戳转写（MagicHub/Nexdata 样例：仓库里直接放 wav + txt）
    def dialog_files(self, s):
        """每段对话一个 wav + 一个同名 txt（每行 “[起,止]\t说话人\t信息\t文本” 或 “起\t止\t说话人\t文本”）。
        按时间顺序取连续句子（长对话测试要拼接），每句记 dlg=对话名、t0=开始秒。"""
        import numpy as np
        import io
        repo = s["repo"]
        tree = http_json(f"{HF}/api/datasets/{repo}/tree/main?recursive=true")
        files = [t["path"] for t in tree if t.get("type") == "file"] if isinstance(tree, list) else []
        stem = lambda f: os.path.splitext(os.path.basename(f))[0]  # noqa: E731
        wavs = {stem(f): f for f in files if f.lower().endswith((".wav", ".flac", ".mp3"))}
        txts = {stem(f): f for f in files if f.lower().endswith(".txt") and stem(f) in wavs}
        if not txts:
            raise RuntimeError(f"没找到成对的 wav/txt：{files[:20]}")
        rng = rng_for(f"{self.lang}/{s['corpus']}")
        keys = sorted(txts)
        rng.shuffle(keys)
        tag = re.compile(r"\[[A-Za-z/_*+ ]*\]|<[^>]*>|\[/?OVERLAP/?\]")
        ok = 0
        for k in keys:
            if ok >= s["n"]:
                break
            # 每段对话的转写各自一个文件名：以前固定叫 dlg.txt，download() 见文件已存在就不再下载，
            # 结果第 2 段起全用第 1 段的转写配别的录音（D-007L 发现：MagicHub 韩/日语句子和录音对不上，识别错 92%）
            tp = download(f"{HF}/datasets/{repo}/resolve/main/{txts[k]}",
                          os.path.join(self.cache, "dlg-" + re.sub(r"[^\w.-]", "_", k) + ".txt"))
            segs = []
            for line in open(tp, encoding="utf-8", errors="replace"):
                line = line.rstrip("\n")
                m = re.match(r"\[([\d.]+),([\d.]+)\]\t(\S+)\t([^\t]*)\t(.*)$", line)
                if m:
                    b, e, spk, info, t = float(m[1]), float(m[2]), m[3], m[4], m[5]
                else:
                    m = re.match(r"([\d.]+)\t([\d.]+)\t(\S+)\t(.*)$", line)
                    m2 = re.match(r"\[([\d.]+),([\d.]+)\]\s+(\S+)\s+(\S+)\s+(.*)$", line)   # 空格分隔的 MagicHub 版
                    if m:
                        b, e, spk, info, t = float(m[1]), float(m[2]), m[3], "", m[4]
                    elif m2:
                        b, e, spk, info, t = float(m2[1]), float(m2[2]), m2[3], m2[4], m2[5]
                    else:
                        continue
                if "[*]" in t or "[UNK]" in t.upper():
                    continue
                t = clean_text(tag.sub("", t), self.lang)
                if text_ok(t, self.lang) and MIN_DUR <= e - b <= MAX_DUR:
                    segs.append((b, e, spk, info, t))
            if not segs:
                continue
            segs.sort()
            segs = segs[: s.get("per_episode", 40)]
            wp = download(f"{HF}/datasets/{repo}/resolve/main/{wavs[k]}", os.path.join(self.cache, "dlg.src"))
            r = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", wp, "-ac", "1", "-ar", "16000",
                                "-f", "s16le", "-"], stdout=subprocess.PIPE)
            os.remove(wp)
            x = np.frombuffer(r.stdout, dtype=np.int16)
            for b, e, spk, info, t in segs:
                if ok >= s["n"]:
                    break
                bio = io.BytesIO()
                with wave.open(bio, "wb") as wo:
                    wo.setnchannels(1)
                    wo.setsampwidth(2)
                    wo.setframerate(16000)
                    wo.writeframes(x[int(b * 16000): int(e * 16000)].tobytes())
                g = norm_gender(info.split(",")[0]) if info else None
                ok += self.add(s["corpus"], s["style"], t, bio.getvalue(), speaker=f"{k}/{spk}", gender=g,
                               env=s.get("env"), dlg=k, t0=round(b, 2))
        print(f"  {s['corpus']}: {ok} 句（对话 {len(txts)} 段）", flush=True)
        if ok == 0:
            raise RuntimeError("没切出句子")

    # ---------------- 音色参考
    def pick_voices(self, k=16):
        rng = rng_for(f"{self.lang}/voices")
        cands = []
        for r in self.rows:
            if not (5.0 <= r["dur"] <= 12.0) or r["style"] in ("noisy", "phone", "adult"):
                continue
            if r.get("env") and r["corpus"] != "magicdata_ramc":
                continue
            snr, clip, peak = wav_quality(os.path.join(self.out, self.lang, r["wav"]))
            if snr < 20 or clip > 0.001 or peak < -25:
                continue
            f0 = median_f0(os.path.join(self.out, self.lang, r["wav"]))
            pg = pitch_gender(f0)
            lg = r.get("gender")
            if pg is None:
                continue
            if lg and lg != pg and r["corpus"] != "fleurs":  # 标注与音高不符就不当音色参考
                continue
            r = dict(r, gender=pg, f0=round(f0))
            if lg != pg:  # 无标注，或 FLEURS 标注与音高不符（FLEURS 部分语言性别标注明显不可靠）→ 以音高为准
                r["gender_src"] = "pitch"
            cands.append((snr, r))
        rng.shuffle(cands)
        cands.sort(key=lambda x: -x[0])
        cands = [r for _, r in cands[: max(200, k * 10)]]
        chosen, used_spk = [], set()
        # 依次：女/男交替；同一说话人只取一次；优先没用过的 (语料, 口音)
        groups_used = collections.Counter()
        need = {"female": k // 2, "male": k // 2}
        for g in ("female", "male"):
            pool = [r for r in cands if r.get("gender") == g]
            while need[g] > 0 and pool:
                pool.sort(key=lambda r: (groups_used[(r["corpus"], r.get("accent"))], rng.random()))
                r = pool.pop(0)
                sk = r.get("speaker") or r["id"]
                if sk in used_spk:
                    continue
                used_spk.add(sk)
                groups_used[(r["corpus"], r.get("accent"))] += 1
                chosen.append(r)
                need[g] -= 1
        pool = [r for r in cands if r not in chosen]
        while len(chosen) < k and pool:
            pool.sort(key=lambda r: (groups_used[(r["corpus"], r.get("accent"))], rng.random()))
            r = pool.pop(0)
            sk = r.get("speaker") or r["id"]
            if sk in used_spk:
                continue
            used_spk.add(sk)
            groups_used[(r["corpus"], r.get("accent"))] += 1
            chosen.append(r)
        return chosen

    def run(self):
        self._init_dirs()
        print(f"== {self.lang}（{self.set}）", flush=True)
        srcs = self.sources()
        jobs = ([] if self.set in ("conv", "accent") else [("fleurs", None)]) + [(s["corpus"], s) for s in srcs]
        for name, s in jobs:
            t0 = time.time()
            try:
                if s is None:
                    self.fleurs()
                elif s.get("kind") == "ramc":
                    self.ramc(s)
                elif s.get("kind") == "dialog_files":
                    self.dialog_files(s)
                elif s.get("kind") == "yodas3":
                    self.yodas3(s)
                elif s.get("kind") == "stm_parquet":
                    self.stm_parquet(s)
                elif s.get("kind") == "zip_csv":
                    self.zip_csv(s)
                elif s.get("kind") == "tar_tsv":
                    self.tar_tsv(s)
                elif s.get("kind") == "files_csv":
                    self.files_csv(s)
                elif s.get("kind") == "turnturk":
                    self.turnturk(s)
                else:
                    self.parquet_source(s)
            except Exception as e:  # noqa  一个来源失败不影响其他来源
                self.errors[name] = str(e)[:300]
                print(f"  !! {name} 失败：{e}", flush=True)
            print(f"     用时 {time.time() - t0:.0f}s，累计 {len(self.rows)} 句", flush=True)
        d = os.path.join(self.out, self.lang)
        with open(os.path.join(d, "manifest.jsonl"), "w", encoding="utf-8") as f:
            for r in self.rows:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")
        voices = self.pick_voices()
        with open(os.path.join(d, "voices.jsonl"), "w", encoding="utf-8") as f:
            for r in voices:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")
        stats = {"lang": self.lang, "total": len(self.rows), "hours": round(sum(r["dur"] for r in self.rows) / 3600, 2),
                 "voices": len(voices), "voice_genders": dict(collections.Counter(r.get("gender") for r in voices)),
                 "errors": self.errors, "corpora": {}, "notes": {}}
        for s in [{"corpus": "fleurs", "repo": "google/fleurs", "note": "FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）"}] + srcs:
            rs = [r for r in self.rows if r["corpus"] == s["corpus"]]
            stats["notes"][s["corpus"]] = f"{s.get('repo', 'EaseZh/magicdata_ramc')} — {s.get('note', '')}"
            if not rs:
                continue
            stats["corpora"][s["corpus"]] = {
                "n": len(rs), "minutes": round(sum(r["dur"] for r in rs) / 60, 1),
                "styles": dict(collections.Counter(r["style"] for r in rs)),
                "speakers": len({r["speaker"] for r in rs if r.get("speaker")}),
                "genders": dict(collections.Counter(r.get("gender") or "?" for r in rs)),
                "accents": len({r["accent"] for r in rs if r.get("accent")}),
                "with_zh": sum(1 for r in rs if r["zh"]), "with_en": sum(1 for r in rs if r["en"]),
            }
        with open(os.path.join(d, "stats.json"), "w", encoding="utf-8") as f:
            json.dump(stats, f, ensure_ascii=False, indent=1)
        print(json.dumps(stats, ensure_ascii=False, indent=1))
        return stats


# ---------------------------------------------------------------- 汇总
LANG_ZH = {"zh": "中文", "en": "英语", "ja": "日语", "vi": "越南语", "th": "泰语", "hi": "印地语", "ko": "韩语", "ms": "马来语", "lo": "老挝语",
           "ru": "俄语", "es": "西班牙语", "pt": "葡萄牙语", "fr": "法语", "de": "德语", "ar": "阿拉伯语", "id": "印尼语", "tl": "菲律宾语",
           "tr": "土耳其语", "it": "意大利语", "fa": "波斯语", "bn": "孟加拉语", "ur": "乌尔都语"}


def summary(stats_dir, out_md):
    lines = ["# 整链路测试：真人录音数据集汇总", "",
             "每种语言打包为 release `speech-e2e` 下的 `real-{lang}.tar.gz`（解开是 `{lang}/manifest.jsonl`、"
             "`{lang}/voices.jsonl`、`{lang}/wav/...`）。全部为母语者真人录音 + 人工转写，16 kHz 单声道 wav，"
             "长于 30 秒、短于 1 秒的已丢弃。抽样种子固定（%d），可重复。" % SEED, "",
             "| 语言 | 句数 | 小时 | 音色参考 | 风格分布 |", "|---|---|---|---|---|"]
    all_stats = []
    for lang in LANG_ZH:
        p = os.path.join(stats_dir, lang, "stats.json")
        if not os.path.exists(p):
            p = os.path.join(stats_dir, f"stats-{lang}", "stats.json")
        if not os.path.exists(p):
            lines.append(f"| {LANG_ZH[lang]} {lang} | 缺 | | | |")
            continue
        st = json.load(open(p, encoding="utf-8"))
        all_stats.append(st)
        sty = collections.Counter()
        for c in st["corpora"].values():
            sty.update(c["styles"])
        lines.append(f"| {LANG_ZH[lang]} {lang} | {st['total']} | {st['hours']} | {st['voices']}"
                     f"（{', '.join(f'{k}:{v}' for k, v in st['voice_genders'].items())}） | "
                     f"{', '.join(f'{k} {v}' for k, v in sty.most_common())} |")
    for st in all_stats:
        lines += ["", f"## {LANG_ZH[st['lang']]}（{st['lang']}）", "",
                  "| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |",
                  "|---|---|---|---|---|---|---|---|---|"]
        for name, c in st["corpora"].items():
            lines.append(f"| {name} | {c['n']} | {c['minutes']} | {', '.join(f'{k} {v}' for k, v in c['styles'].items())} | "
                         f"{c['speakers'] or '—'} | {', '.join(f'{k} {v}' for k, v in c['genders'].items())} | "
                         f"{c['accents'] or '—'} | {c['with_zh']} | {c['with_en']} |")
        lines.append("")
        for name, note in st["notes"].items():
            lines.append(f"- `{name}`：{note}")
        for name, err in st["errors"].items():
            lines.append(f"- ⚠ `{name}` 失败：{err}")
    lines += ["", "说话人数“—”表示该来源没有说话人标注（FLEURS 只有性别）。",
              "成人向真人语料本轮未纳入：唯一可公开下载的成人向带转写语料是动画/美少女游戏配音"
              "（joujiboi/japanese-anime-speech-v2 nsfw），角色年龄无法核实，按“拿不准宁可不用”排除；"
              "过滤词表 MINOR_TERMS 已写在 fetch_real.py，以后加入成人来源会自动套用。"]
    open(out_md, "w", encoding="utf-8").write("\n".join(lines) + "\n")
    print("\n".join(lines))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang")
    ap.add_argument("--out", default="real")
    ap.add_argument("--cache", default="hf-cache")
    ap.add_argument("--summary", nargs=2, metavar=("STATS_DIR", "OUT_MD"))
    ap.add_argument("--set", default="real", choices=["real", "conv", "accent"],
                    help="conv = 补充的日常口语对话录音（SOURCES_CONV），打包成 conv-{lang}.tar.gz，不动 real-{lang}；"
                         "accent = 口音专项（SOURCES_ACCENT，accent-{lang}.tar.gz）")
    a = ap.parse_args()
    if a.summary:
        summary(*a.summary)
        return
    if a.lang not in _sources(a.set):
        sys.exit(f"--lang 取 {sorted(_sources(a.set))}")
    st = Builder(a.lang, a.out, a.cache, a.set).run()
    shutil.rmtree(a.cache, ignore_errors=True)
    if st["total"] < 1000 and a.set == "real":
        print(f"::warning::{a.lang} 只有 {st['total']} 句（目标 ≥1000）")


if __name__ == "__main__":
    main()
