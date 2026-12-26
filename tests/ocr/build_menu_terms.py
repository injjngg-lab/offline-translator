"""把 menu_terms_draft/（第一批）、menu_terms_add/（第二批扩充）和 menu_terms_regional/（第三批地方菜）合成 App 用的词表 assets/lexicon/menu_terms.json。

规则：NFC；按小写去重，先来的（第一批）优先；去掉会到处误配的条目：
- 原文少于 2 个字符；
- 中/日/韩/泰/老挝（按包含匹配的语言）里全是 ASCII 的（如 1+1、500cc、GST），这类交给翻译模型；
- 功能词停用表（有/没有/和/加 之类，单独出现不是菜名）。
用法：python3 tests/ocr/build_menu_terms.py
"""
import json
import os
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "lexicon", "menu_terms.json")
LANGS = ["zh", "en", "ja", "ko", "vi", "th", "lo", "hi", "ms"]
SUBSTR_LANGS = {"zh", "ja", "ko", "th", "lo"}
STOP = {
    "vi": {"có", "không", "với", "và", "thêm", "ít", "nhiều"},
    "th": {"กับ", "และ", "ไม่", "ใส่", "เพิ่ม"},
    "lo": {"ກັບ", "ແລະ", "ບໍ່", "ໃສ່"},
    "en": {"with", "and", "or", "add", "hot", "up", "no", "extra", "sweet", "sour", "single", "double", "small", "large"},
    "ms": {"dan", "dengan", "tambah", "kosong", "kecil", "besar"},
    "zh": {"加", "大", "小", "宽", "斤", "串"},
    "ko": {"대", "중", "소"},
    "hi": {"और", "के", "साथ"},
}


def rows(path, tgt_key):
    if not os.path.exists(path):
        return []
    return [(e["s"], e[tgt_key]) for e in json.load(open(path, encoding="utf-8"))]


def main():
    out = {"_comment": "拍照翻译菜单页菜名词表（D-001P）。由 tests/ocr/build_menu_terms.py 从 tests/ocr/menu_terms_draft + menu_terms_add + menu_terms_regional 生成，别手改。",
           "version": 3, "langs": {}}
    for lang in LANGS:
        key = "en" if lang == "zh" else "zh"
        seen, terms, dropped = set(), [], 0
        for sub in ("menu_terms_draft", "menu_terms_add", "menu_terms_regional"):
            for s, t in rows(os.path.join(HERE, sub, f"{lang}.json"), key):
                s = unicodedata.normalize("NFC", s.strip())
                t = unicodedata.normalize("NFC", t.strip())
                low = s.lower()
                if not s or not t or low in seen:
                    continue
                if len(s) < 2 or low in STOP.get(lang, ()) or (lang in SUBSTR_LANGS and s.isascii()):
                    dropped += 1
                    continue
                seen.add(low)
                terms.append([s, t])
        out["langs"][lang] = {"target": "en" if lang == "zh" else "zh", "terms": terms}
        print(lang, len(terms), "去掉", dropped)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=0)
        f.write("\n")


if __name__ == "__main__":
    main()
