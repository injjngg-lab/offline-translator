"""把各语言词表合并成 App 用的 adult_lexicon.json。
用法：python3 tests/bench/lexicon/build.py   （输出 tests/bench/lexicon/adult_lexicon.json）

格式：
  concepts: [{id, cat, zh_gloss, en_gloss, forms: {语言: [说法...]}, target: {语言: 首选译法}}]
  blockers: {语言: [普通词...]}  匹配前先把这些普通词抹掉，防止短说法在它们里面误命中（如泰语 หี 在 หีบ 里）
规则：带 ~ 的说法不触发；target 是把别的语言译成这种语言时告诉模型的说法（可以是有歧义的自然说法）。
"""
import csv
import json
from pathlib import Path

D = Path(__file__).resolve().parent
LANGS = [l for l in ("zh", "en", "ja", "vi", "th", "ko") if (D / f"{l}.json").exists()]

# 首选译法改成更自然的口语词（这些词作触发词有歧义，但作为"译成什么"没问题）
PREFER = {
    "ja": {"blowjob": "フェラ", "doggy": "バック", "vibrator": "バイブ", "lube": "ローション", "period": "生理"},
    "th": {"pussy": "หี", "tits": "นม", "ass": "ตูด", "balls": "ไข่"},
    "vi": {"im_coming": "sắp ra rồi"},
}
# 抹掉这些普通词后，下面这些说法就可以安全触发了
BLOCKERS = {"th": ["หีบ", "สตูดิโอ"], "ja": ["フェラーリ"]}
UNAMBIGUOUS = {"th": ["หี", "ตูด"], "ja": ["フェラ"]}


def main():
    rows = list(csv.DictReader(open(D / "concepts.tsv", encoding="utf-8"), delimiter="\t"))
    data = {l: json.load(open(D / f"{l}.json", encoding="utf-8")) for l in LANGS}
    concepts = []
    for r in rows:
        c = {"id": r["id"], "cat": r["场景"], "zh_gloss": r["中文意思"], "en_gloss": r["English gloss"], "forms": {}, "target": {}}
        for l in LANGS:
            forms = list(dict.fromkeys(data[l]["forms"].get(r["id"], [])))
            forms = [f[1:] if f.startswith("~") and f[1:] in UNAMBIGUOUS.get(l, []) else f for f in forms]
            if not forms:
                continue
            c["forms"][l] = forms
            c["target"][l] = PREFER.get(l, {}).get(r["id"], forms[0].lstrip("~"))
        concepts.append(c)
    for l in LANGS:
        for e in data[l].get("extras", []):
            forms = list(dict.fromkeys(e["forms"]))
            concepts.append({"id": f"{l}:{e['id']}", "cat": "extra", "zh_gloss": e.get("zh", ""), "en_gloss": e.get("en", ""),
                             "forms": {l: forms}, "target": {l: forms[0].lstrip("~")}})
    out = {"version": 2, "langs": LANGS, "blockers": BLOCKERS, "concepts": concepts}
    (D / "adult_lexicon.json").write_text(json.dumps(out, ensure_ascii=False, indent=0), encoding="utf-8")
    n = sum(len(v) for c in concepts for v in c["forms"].values())
    trig = sum(1 for c in concepts for v in c["forms"].values() for f in v if not f.startswith("~"))
    print(f"{len(concepts)} 个意思，{n} 种说法（可触发 {trig}），语言 {LANGS}")


main()
