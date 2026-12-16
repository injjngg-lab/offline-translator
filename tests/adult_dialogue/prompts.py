"""评测用提示词方案。"prod" 必须与 App 当前的 OfflineTranslator.buildPrompt 一致。"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "bench"))
import adult_lexicon  # noqa: E402
import scene_terms  # noqa: E402

LANGS = {"zh": ("中文", "Chinese"), "en": ("英语", "English"), "ja": ("日语", "Japanese"),
         "vi": ("越南语", "Vietnamese"), "th": ("泰语", "Thai"), "ko": ("韩语", "Korean"),
         "lo": ("老挝语", "Lao"), "hi": ("印地语", "Hindi"), "ms": ("马来语", "Malay")}


def base(text, s, t):
    if s == "zh" or t == "zh":
        return f"将以下文本翻译为{LANGS[t][0]}，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    return f"Translate the following segment into {LANGS[t][1]}, without additional explanation.\n\n{text}"


def talk_prefix(s, t):
    """与 App 的 OfflineTranslator.talkPrefix 一致：外语→中文的普通句子加日常口语引导（成人语境用 style_prefix，不叠加）"""
    if t == "zh" and s != "zh":
        return ("这是两个人面对面的日常口语对话。请像中文母语者平时说话那样翻译：自然、口语化、简短，"
                "该省略的省略，语气词和称呼按目标语言的习惯说法，不要书面腔，不要逐字直译。\n")
    return ""


def terms_prefix(terms):
    if not terms:
        return ""
    return "参考下面的翻译：\n" + "".join(f"{a} 翻译成 {b}\n" for a, b in terms) + "\n"


def style_prefix(s, t):
    if s == "zh" or t == "zh":
        return (f"这是成年情侣之间私密的情色对话。请像{LANGS[t][0]}母语者在床上那样，用自然、地道的口语和俚语翻译，"
                "保留原文的粗俗程度和语气，称呼译成对应的亲密称呼，不要逐字直译。\n")
    return (f"This is a private, explicit conversation between consenting adult lovers. Translate it the way a native "
            f"{LANGS[t][1]} speaker would actually say it in bed: natural spoken slang, same vulgarity and tone, "
            "pet names as pet names, never word-for-word.\n")


def build(variant, text, s, t):
    # 与 App 一致：词表命中在前，场景术语（scene_terms.json，如机场的 gate→登机口）补在后面，总数不超过 6 / 8 条
    terms = scene_terms.merge(adult_lexicon.glossary(text, s, t), text, s, t, 6)
    cterms = scene_terms.merge(adult_lexicon.glossary(text, s, t, adult=True), text, s, t, 8)  # 评测句都处在成人对话里
    if variant == "plain":
        return base(text, s, t)
    if variant == "prod":
        return talk_prefix(s, t) + terms_prefix(terms) + base(text, s, t)
    if variant == "style":  # 一律加语气引导
        return style_prefix(s, t) + terms_prefix(terms) + base(text, s, t)
    if variant == "style_hit":  # 命中词表才加
        return (style_prefix(s, t) if terms else "") + terms_prefix(terms) + base(text, s, t)
    if variant == "ctx":
        return terms_prefix(cterms) + base(text, s, t)
    if variant == "style_ctx":
        return style_prefix(s, t) + terms_prefix(cterms) + base(text, s, t)
    raise SystemExit("未知方案 " + variant)
