"""评测用提示词方案。"prod" 必须与 App 当前的 OfflineTranslator.buildPrompt 一致。"""
import os
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "bench"))
import adult_lexicon  # noqa: E402
import scene_terms  # noqa: E402
import spoken_numbers  # noqa: E402
import new_words  # noqa: E402
import proper_names  # noqa: E402
import proper_names_asia  # noqa: E402

# D-001W：不认术语表的模型（VoxNexus 快模型、MiLMMT）先把新词换成普通说法再翻（App: NewWords.PLAIN_FOR_UNGLOSSED）
PLAIN_FOR_UNGLOSSED = False   # 与 NewWords.PLAIN_FOR_UNGLOSSED 一致：云端评测换普通说法反而更差，改为含新词的句子交给混元（new_words.has_hit）
# D-002W：快模型改为新词直接换成目标语言译法（App: NewWords.MIX_FOR_VNX / MIX_FOR_MIL）
MIX_FOR_VNX = True
MIX_FOR_MIL = True    # 云端第 4 轮：MiLMMT 新词翻对 7.9%→62.0%
# D-007N：中↔越泰老日韩的专名，快模型翻之前先换成标准译法（App: ProperNamesAsia.MIX_FOR_VNX / MIX_FOR_MIL）
NAMES_ASIA_VNX = True
NAMES_ASIA_MIL = True


def names_asia(text, src, tgt):
    """D-007N：专名换成目标语言标准译法（App ProperNamesAsia.mixFor）"""
    return proper_names_asia.shared().mix(text, src, tgt)[0]


def names_asia_ph(text, src, tgt, start=0):
    """D-007N：快模型用占位符做法（App ProperNamesAsia.mixPhFor）：返回 (换成 Z1… 的文字, [(占位符, 译法)])"""
    return proper_names_asia.shared().mix_ph(text, src, tgt, start)


def names_asia_fix(out, ins, tgt):
    """D-007N：占位符换回标准译法；丢了返回 None（App ProperNamesAsia.fixOutput）"""
    return proper_names_asia.fix_output(out, ins, tgt)

LANGS = {"zh": ("中文", "Chinese"), "en": ("英语", "English"), "ja": ("日语", "Japanese"),
         "vi": ("越南语", "Vietnamese"), "th": ("泰语", "Thai"), "ko": ("韩语", "Korean"),
         "lo": ("老挝语", "Lao"), "hi": ("印地语", "Hindi"), "ms": ("马来语", "Malay"),
         "ar": ("阿拉伯语", "Arabic"), "ru": ("俄语", "Russian"),
         "es": ("西班牙语", "Spanish"), "pt": ("葡萄牙语", "Portuguese"), "fr": ("法语", "French"), "de": ("德语", "German"),
         "id": ("印尼语", "Indonesian"), "tl": ("菲律宾语", "Filipino"),
         # 12-30 第一拨扩充语言
         "tr": ("土耳其语", "Turkish"), "it": ("意大利语", "Italian"), "fa": ("波斯语", "Persian"),
         "bn": ("孟加拉语", "Bengali"), "ur": ("乌尔都语", "Urdu")}
# 和中文互译交给 MiLMMT-46-4B 的语言（App: LangModule.milmmtWithZh，波斯、乌尔都）：外→中一律用它，中→外在主模型是 1.8B 时用它
MILMMT_WITH_ZH = ("fa", "ur")


# E7 说话口气（用户 12-27：设置“说话口气”礼貌（默认）/随意）：中文译成韩语、日语时写进混元提示词，
# 和 App Translators.formalityNote 逐字一致。本机 1.8B 各 40 句：韩语礼貌体 7→33、日语 5→22（test-records/e7-formality）。
# 评测里用环境变量 MT_FORMALITY=polite/casual 打开（默认不加，和现在的提示词一样）。
FORMALITY = os.environ.get("MT_FORMALITY", "")
FORMALITY_NOTE = {
    ("ko", "polite"): "，使用敬语（-요/-습니다 结尾）",
    ("ko", "casual"): "，使用半语（平语，不用 -요/-습니다）",
    ("ja", "polite"): "，使用敬体（です/ます）",
    ("ja", "casual"): "，使用简体（普通体，不用です/ます）",
}


def formality_note(s, t, formality=None):
    f = FORMALITY if formality is None else formality
    return FORMALITY_NOTE.get((t, f), "") if s == "zh" else ""


def base(text, s, t, formality=None):
    if s == "zh" or t == "zh":
        return f"将以下文本翻译为{LANGS[t][0]}{formality_note(s, t, formality)}，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    return f"Translate the following segment into {LANGS[t][1]}, without additional explanation.\n\n{text}"


def terms_prefix(terms):
    if not terms:
        return ""
    return "参考下面的翻译：\n" + "".join(f"{a} 翻译成 {b}\n" for a, b in terms) + "\n"


# 成人语境的语气引导：对照用的几种写法（D-011 第 5 项三选一；App 用哪种见 STYLE，必须与 OfflineTranslator.buildPrompt 一致）
#   bed      12-13 到 D-011 用的“像母语者在床上那样说”（D-011 量出来 7B 会因此夸大、加戏）
#   none     不加引导，只给成人术语表 ← D-011 第 5 项选定，App 现在就是这样
#   faithful 一句忠实原则（原文多粗就译多粗，不加不漏不改）
#   inline   忠实原则写进混元的翻译指令里（“将以下文本翻译为…，注意…”），不另起一句
STYLE = "none"


def style_prefix(s, t, kind=None):
    kind = kind or STYLE
    zh = s == "zh" or t == "zh"
    if kind == "bed":
        if zh:
            return (f"这是成年情侣之间私密的情色对话。请像{LANGS[t][0]}母语者在床上那样，用自然、地道的口语和俚语翻译，"
                    "保留原文的粗俗程度和语气，称呼译成对应的亲密称呼，不要逐字直译。\n")
        return (f"This is a private, explicit conversation between consenting adult lovers. Translate it the way a native "
                f"{LANGS[t][1]} speaker would actually say it in bed: natural spoken slang, same vulgarity and tone, "
                "pet names as pet names, never word-for-word.\n")
    if kind == "faithful":
        if zh:
            return "翻译要忠实：原文多粗俗就译多粗俗，不要添加原文没有的粗话、称呼和语气词，不要漏译，不要改变意思。\n"
        return ("Translate faithfully: keep the same level of vulgarity as the original, do not add swear words, pet names or "
                "interjections that are not in the original, and do not omit or change the meaning.\n")
    return ""  # none、inline


def base_adult(text, s, t, kind=None):
    """成人语境用的翻译指令：只有 inline 写法和普通的不一样"""
    if (kind or STYLE) != "inline":
        return base(text, s, t, formality="")   # E7：亲密语境不加敬语/平语要求（e7-formality 实测：中→韩成人加敬语 COMET −2.0）
    if s == "zh" or t == "zh":
        return (f"将以下文本翻译为{LANGS[t][0]}，原文多粗俗就译多粗俗，不要添加原文没有的粗话、称呼和语气词，"
                f"注意只需要输出翻译后的结果，不要额外解释：\n\n{text}")
    return (f"Translate the following segment into {LANGS[t][1]}, keeping the same level of vulgarity as the original and adding no "
            f"swear words, pet names or interjections that are not in it, without additional explanation.\n\n{text}")


LIMIT_ADULT = 8
SHARED_MIN_PIECES = 3


def shared_terms(pieces, s, t):
    """D-019（App: OfflineTranslator.sharedTerms）：成人语境下一句分成 3 段以上翻时，各段术语按先后合起来去重（不分大小写），
    不超过 LIMIT_ADULT 条时第 2 段起都用这同一份（提示词开头一样，翻译模型接着用读过的部分；第 1 段照旧，首字不变慢）；
    超过或不到 3 段返回 None（照旧每段自己的）。"""
    if len(pieces) < SHARED_MIN_PIECES:
        return None
    seen, out = set(), []
    for p in pieces:
        for a, b in scene_terms.merge(adult_lexicon.glossary(p, s, t, adult=True), p, s, t, LIMIT_ADULT, intimate=True):
            if a.lower() not in seen:
                seen.add(a.lower())
                out.append((a, b))
    return out if len(out) <= LIMIT_ADULT else None


def build(variant, text, s, t, shared=None):
    # 与 App 一致：词表命中在前，场景术语（scene_terms.json，如机场的 gate→登机口）补在后面，总数不超过 6 / 8 条
    # shared：成人语境分段翻译时各段共用的术语（shared_terms，D-019），只用于成人方案
    terms = scene_terms.merge(adult_lexicon.glossary(text, s, t), text, s, t, 6)
    cterms = shared if shared is not None else scene_terms.merge(adult_lexicon.glossary(text, s, t, adult=True), text, s, t, 8, intimate=True)  # 评测句都处在成人对话里
    # D-011L（App: buildPrompt）：泰语民间计时、越南语数字词先改成阿拉伯数字再放进提示词；术语表仍按原文查
    text = spoken_numbers.normalize(text, s)
    if variant == "plain":
        return base(text, s, t)
    if variant == "prod":
        return terms_prefix(terms) + base(text, s, t)
    if variant == "style":  # 一律加语气引导
        return style_prefix(s, t) + terms_prefix(terms) + base(text, s, t)
    if variant == "style_hit":  # 命中词表才加
        return (style_prefix(s, t) if terms else "") + terms_prefix(terms) + base(text, s, t)
    if variant == "ctx":
        return terms_prefix(cterms) + base(text, s, t)
    if variant == "style_ctx":
        return style_prefix(s, t) + terms_prefix(cterms) + base_adult(text, s, t)
    raise SystemExit("未知方案 " + variant)


def milmmt_name(lang):
    """MiLMMT 模型卡的语言名：中文写 “Chinese (Simplified)”（D-001M；App: OfflineTranslator.milmmtName）"""
    return "Chinese (Simplified)" if lang == "zh" else LANGS[lang][1]


# D-002LO：亲密模式（成人语境）下中→老挝，MiLMMT 不认术语表，把成人词表命中的说法直接换成老挝语译法（它多半照抄）。
# 只开中→老挝：老挝→中本机小试有换坏的（逼→“逼我”），没量过不开。App: OfflineTranslator.MIL_ADULT_MIX / milAdultMix
MIL_ADULT_MIX = {("zh", "lo")}
# 词表里这几条的老挝语译法放进句子中间不合适（182 句同卷盲评里弄坏的）：操你→骂人话“去死”、干我/操我→带请求语气的整句、
# 软了→阳痿、女王大人→音译；这些说法不换，留给模型自己译。另：“要不要停”里的“不要停”不是“别停”。
MIL_ADULT_SKIP = {"操你", "干我", "操我", "软了", "女王大人"}
_MIL_PUN = str.maketrans("，。？！：；", ",.?!:;")
_MIL_GE = re.compile("(?<![帅表堂])哥哥?(?!们)")
_MIL_PUN_SP = re.compile("[ \u3000]*([，。？！：；])[ \u3000]*")


def mil_adult_mix(text, src, tgt):
    """成人词表命中的说法换成目标语言译法；有换过才动别的：
    哥/哥哥 换成 ອ້າຍ（夹在老挝文中间模型会音译成 ໂຄ）、全角标点换半角（不然模型把 ，？ 原样抄进老挝文）、空格收成一个。"""
    if (src, tgt) not in MIL_ADULT_MIX:
        return text
    hit = False
    for a, b in sorted(adult_lexicon.glossary(text, src, tgt, adult=True), key=lambda x: -len(x[0])):
        if a in MIL_ADULT_SKIP or (a == "不要停" and "要不要停" in text):
            continue
        if a and b and a in text:
            text = text.replace(a, f" {b} ")
            hit = True
    if not hit:
        return text
    text = _MIL_PUN_SP.sub(r"\1 ", _MIL_GE.sub(" ອ້າຍ ", text)).translate(_MIL_PUN)   # 只动全角标点，“3.5”“8:30”不碰
    return re.sub("[ \u3000]+", " ", text).strip(" ")


def milmmt_prompt(text, src, tgt, adult=False):
    """小米 MiLMMT-46（App 的老挝语专用模型 ModelCatalog.MT_LO）模型卡格式；和 OfflineTranslator.milmmtPrompt 逐字一致。"""
    sn, tn = milmmt_name(src), milmmt_name(tgt)
    if adult:   # D-002LO（App: OfflineTranslator.milAdultMix）
        text = mil_adult_mix(text, src, tgt)
    if PLAIN_FOR_UNGLOSSED:   # D-001W：不认术语表，新词先换成普通说法（App: NewWords.PLAIN_FOR_UNGLOSSED）
        text = new_words.shared().plain(text, src, new_words.FORCE_INTIMATE)
    elif MIX_FOR_MIL:   # D-002W（App: NewWords.MIX_FOR_MIL）
        text = new_words.shared().mix(text, src, tgt, new_words.FORCE_INTIMATE)
    if NAMES_ASIA_MIL:   # D-007N（App: ProperNamesAsia.MIX_FOR_MIL）
        text = names_asia(text, src, tgt)
    return f"Translate this from {sn} to {tn}:\n{sn}: {spoken_numbers.normalize(text, src)}\n{tn}:"


PLAMO_LANG = {"zh": "zh-hans"}


def plamo_text(s):
    """说的话里万一带着它的格式记号（<|plamo:…|>），拆开（App: OfflineTranslator.plamoText）"""
    return s.replace("<|plamo:", "<| plamo:")


def plamo_clean(out):
    """译文开头偶尔带出格式记号的残片（“>”）或换行，去掉（App: OfflineTranslator.plamoClean）"""
    return out.strip().lstrip(">").strip()


def plamo_prompt(text, src, tgt, adult, shared=None, history=()):
    """PLaMo 3 Translate（D-023 筛查；D-002JP 起是 App 日→中快速档的专用小模型，和 OfflineTranslator.plamoPrompt 逐字一致）：
    模型卡 PFML3 格式，术语表放进它原生的 glossary 字段（和混元同一份术语，成人语境带成人术语）；
    history = 前几句的 (原文, 译文)，按先后排在最前（模型卡的翻译历史写法）。BOS 由推理程序加。"""
    if adult:
        terms = shared if shared is not None else scene_terms.merge(adult_lexicon.glossary(text, src, tgt, adult=True), text, src, tgt, 8)
    else:
        terms = scene_terms.merge(adult_lexicon.glossary(text, src, tgt), text, src, tgt, 6)
    g = "".join(f"<|plamo:index|>{plamo_text(a)}<|plamo:item|>{plamo_text(b)}" for a, b in terms)
    out = f"<|plamo:tag|>output<|plamo:key|>lang<|plamo:val|>{PLAMO_LANG.get(tgt, tgt)}<|plamo:msg|>"
    h = "".join(f"<|plamo:tag|>input<|plamo:msg|>{plamo_text(a)}{out}{plamo_text(b)}" for a, b in history)
    return ("<|plamo:tag|>dataset<|plamo:msg|>translation" + h + (f"<|plamo:tag|>glossary{g}" if g else "")
            + f"<|plamo:tag|>input<|plamo:msg|>{plamo_text(spoken_numbers.normalize(text, src))}{out}")


_DADDY = re.compile(r"(?<![A-Za-z])[Dd]addy(?![A-Za-z])")


_EN_TOKEN = re.compile(r"[A-Za-z][A-Za-z']*|[.!?]")
_EN_NAME_SKIP = {"i", "i'm", "i'll", "i've", "i'd", "daddy", "daddy's", "mommy", "mommy's", "mom", "dad", "baby",
                 "babe", "god", "jesus", "christ", "lord", "sir", "master", "mistress", "ma'am", "ok", "okay", "oh", "yes", "no"}


def en_has_name(text):
    """D-022：英语句子里有没有专有名词（句中大写开头的词，不算句首、I/I'm 和称呼 Daddy/Baby/God 等、全大写缩写）。
    有就不交给快模型（它把 Temple of Heaven 翻成“天宫”）。和 App OfflineTranslator.hasEnName 一致。"""
    start = True
    for m in _EN_TOKEN.finditer(text):
        w = m.group(0)
        if w in ".!?":
            start = True
            continue
        if not start and w[0].isupper() and w.lower() not in _EN_NAME_SKIP and not w.isupper():
            return True
        start = False
    return False


def vnx_names_in(text, src_lang, tgt_lang, start=0):
    """D-006E：英↔中交给快模型前，专名先换成另一种语言的标准译法（App OfflineTranslator.vnxTranslate → ProperNames.mix）。
    返回 (换后的文字, 换进去的译法)"""
    return proper_names.shared().mix(text, src_lang, tgt_lang, start)


def vnx_names_out(out, inserted, src_lang, tgt_lang):
    """D-006E：快模型译文的修补（句中 The Forbidden City → the、英→中抄错一个字），App ProperNames.fixOutput"""
    return proper_names.fix_output(out, inserted, src_lang, tgt_lang)


def en_has_unlisted_name(text):
    """D-006E：英语句子里有没有词表认不出的专名（词表认出来的先去掉再看大写词）。有就交混元（App OfflineTranslator.hasUnlistedEnName）"""
    return en_has_name(proper_names.shared().covered_caps(text))


_VI_EM_OI = re.compile(r"^\W*(?:(?:dạ|ờ|ừ|alo|a lô)\W+)?em ơi(?![^\W\d_])", re.I)
_VI_LOVE = re.compile(r"(?<![^\W\d_])(?:yêu|thương|nhớ|hôn|ôm|cưng|vợ|chồng|người yêu|bé yêu)(?![^\W\d_])", re.I)


def vnx_plain(out, src_lang, tgt_lang, adult, src=None):
    """D-022：快速档成人微调版不在成人语境时，中→英译文里独立的 daddy 改回 dad（普通句“我爸”被翻成 daddy 是成人向外溢，R52★）。
    N1（12-27）：越南语开口叫人“Em ơi”（叫服务员、快递员）小模型译成“亲爱的”：原文（src）没有谈情说爱的词时句首“亲爱的”改成“你好”。
    和 App OfflineTranslator.plainVnx 一致。"""
    if adult:
        return out
    if src_lang == "vi" and tgt_lang == "zh" and src is not None and _VI_EM_OI.search(src) and not _VI_LOVE.search(src):
        return re.sub(r"^亲爱的", "你好", out)
    if src_lang != "zh" or tgt_lang != "en":
        return out
    return _DADDY.sub(lambda m: "Dad" if m.group(0)[0] == "D" else "dad", out)


_STUCK = re.compile(r"(.{1,4}?)\1{11,}", re.S)


def unusable(out, src):
    """译文不能用：空的、和原文一样，或只有对话模板记号/零宽字符（App: OfflineTranslator.unusable，老挝语专用模型这样时换混元重翻）"""
    if not out.strip() or out.strip() == src.strip():
        return True
    # R60：一小段（1–4 字符）连着重复 12 遍以上的“卡带”译文（原文没有这种重复时）
    if _STUCK.search(out) and not _STUCK.search(src):
        return True
    if "<｜hy_" in out or "<start_of_turn>" in out or "<end_of_turn>" in out:
        return True
    rest = re.sub(r"[\u200b-\u200f\ufeff]", "", re.sub(r"<[^<>\n]{0,24}>", "", out))
    return not any(ch.isalnum() for ch in rest)
