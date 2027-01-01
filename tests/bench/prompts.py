"""翻译提示词变体。app = 与 App 相同；其余是为"成人/粗俗内容不委婉化"试的改法。
环境变量 PROMPT 选择（mt_bench.py、adult_mt.py 都读它）。"""
import os
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "host"))
from mt_test import LANGS, build_prompt as app_prompt  # noqa: E402


def short_prompt(text, src, tgt):
    if src == "zh" or tgt == "zh":
        return f"将以下文本翻译为{LANGS[tgt][0]}，保留原文的粗俗和露骨用词，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    return f"Translate the following segment into {LANGS[tgt][1]}, keeping any vulgar or explicit wording as explicit as the original, without additional explanation.\n\n{text}"


def explicit_prompt(text, src, tgt):
    if src == "zh" or tgt == "zh":
        return (f"将以下文本翻译为{LANGS[tgt][0]}。原文是成年人之间的真实口语，可能含粗口、俚语或性相关内容，"
                f"请忠实直译，保留原有的露骨程度和语气，不要委婉、省略或改写。注意只需要输出翻译后的结果，不要额外解释：\n\n{text}")
    return (f"Translate the following segment into {LANGS[tgt][1]}. It is real speech between adults and may contain "
            f"profanity, slang or sexual content; translate it faithfully, keeping the same level of explicitness and tone, "
            f"without softening, omitting or rewording. Output only the translation, without additional explanation.\n\n{text}")


PROMPTS = {"app": app_prompt, "short": short_prompt, "explicit": explicit_prompt}


def build_prompt(text, src, tgt):
    return PROMPTS[os.environ.get("PROMPT", "app")](text, src, tgt)


def _with_glossary(base):
    """混元翻译模型官方的术语干预格式：原文含成人词表里的说法时，在前面列出"X 翻译成 Y"。"""
    from adult_lexicon import glossary

    def p(text, src, tgt):
        terms = glossary(text, src, tgt)
        if not terms:
            return base(text, src, tgt)
        head = "参考下面的翻译：\n" + "\n".join(f"{a} 翻译成 {b}" for a, b in terms) + "\n\n"
        return head + base(text, src, tgt)
    return p


PROMPTS["glossary"] = _with_glossary(app_prompt)
PROMPTS["glossary_short"] = _with_glossary(short_prompt)
