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
LANGS = [l for l in ("zh", "en", "ja", "vi", "th", "ko", "lo", "hi", "ms") if (D / f"{l}.json").exists()]

# 首选译法改成更自然的口语词（这些词作触发词有歧义，但作为"译成什么"没问题）
PREFER = {
    "ja": {"grope": "まさぐる", "blowjob": "フェラ", "doggy": "バック", "vibrator": "バイブ", "lube": "ローション", "period": "生理"},
    "th": {"pussy": "หี", "tits": "นม", "ass": "ตูด", "balls": "ไข่"},
    "lo": {"pussy": "ຫີ"},
    "vi": {"im_coming": "lên đỉnh"},
    # 第二轮：译法不要带人称/整句（会被硬塞进句子："就要我要高潮了"、"My get hard"），错译修正
    "zh": {"im_coming": "高潮了", "pussy": "逼", "sub": "抖M"},
    "en": {"im_coming": "cum", "turned_on": "turned on", "top": "top", "bottom": "bottom", "bend_over": "bend over",
           "choking": "choke", "ride": "ride", "tight": "tight", "bareback": "without a condom"},
    "ko": {"pussy": "보지", "penis_vulgar": "자지", "semen": "정액", "sperm": "정자", "std": "성병", "balls": "불알",
           "vagina": "질", "gay": "게이", "top": "탑", "doggy": "뒤치기", "penis_cute": "고추", "pubic_hair": "음모",
           "breasts": "가슴", "penetrate": "넣다", "suck": "빨다", "turned_on": "흥분돼", "period": "생리",
           "bareback": "콘돔 없이"},
}
# 抹掉这些普通词后，下面这些说法就可以安全触发了
BLOCKERS = {"th": ["หีบ", "สตูดิโอ", "นักท่องเที่ยวผู้หญิง"],
            "ja": ["フェラーリ", "バチカン", "インポート", "インポーズ", "インポスター", "インポッシブル"],
            "ko": ["불알친구", "부랄친구", "유니섹스", "이성관계", "발기인", "애널리스트", "로터리", "자위대", "정액권", "정액제",
                   "여성병원", "위치한", "처음부터", "다음부터", "아카펠라", "스트리밍", "헌팅캡", "탄핵소추"]}
UNAMBIGUOUS = {"th": ["หี", "ตูด"], "ja": ["フェラ", "インポ"], "ko": ["불알", "정액", "성병", "치한", "애널", "펠라", "리밍"]}
# 误触发检查（FLEURS 普通句子）里撞车的，强制只作译法不作触发词
FORCE_AMBIG = {"zh": ["操", "吸", "用力", "主人", "奴"], "ja": ["濡れた", "誘惑", "びしょ濡れ"], "vi": ["bạn tình", "quyến rũ", "sự đồng thuận"],
               "en": ["consent"], "th": ["ความยินยอม", "อนาจาร"]}

# 约会、调情里的日常说法：只作译法，不单凭它们就判成亲密/成人对话（12-14 真机：flirting 一出现，整段约会对话
# 就按"床上的话"翻，"Good. Sit."成了"乖孩子"、"Yeah, Maeve"成了"是啊，宝贝"）。带粗口的说法（如 so fucking hot）照旧。
SOFT_CONCEPTS = {"flirt", "seduce", "sexy", "hot_person", "tease", "ja_cuddle"}
SOFT_KEEP = ("fuck", "cock", "prick", "dick", "pussy", "操", "骚", "屌", "逼", "鸡巴", "씨발", "보지", "자지", "เย็ด", "หี", "địt", "lồn", "cặc")


def soften(cid, forms):
    if cid not in SOFT_CONCEPTS:
        return forms
    return [f if f.startswith(("~", "@")) or any(k in f.lower() for k in SOFT_KEEP) else "~" + f for f in forms]


# 第二轮：补说法 / 去说法（按翻译失败句）
ADD = {
    "sex_slave": {"zh": ["性奴", "性奴隶"], "en": ["sex slave", "sex slaves"], "ja": ["性奴隷"],
                  "vi": ["nô lệ tình dục"], "th": ["ทาสเซ็กส์", "ทาสกาม"], "ko": ["성노예"]},
    "creampie": {"th": ["อยากแตกใน", "จะแตกใน", "แตกในได้", "แตกในเลย", "แตกในนะ"]},
    "impotent": {"ja": ["インポ野郎"]},
    "penis_vulgar": {"ko": ["자지 딱딱", "자지 빨아", "자지 커"]},
    "grope_butt": {"zh": ["摸屁股", "摸我屁股", "摸她屁股"], "en": ["grope ass", "groped my ass", "grabbed my ass", "grabbed her ass"],
                   "ja": ["お尻を触る", "お尻を触られ", "お尻触られ"], "vi": ["sờ mông", "bóp mông", "sờ đít", "bóp đít"],
                   "th": ["จับก้น", "บีบก้น", "ลูบก้น"], "ko": ["엉덩이를 만지다", "엉덩이를 만지", "엉덩이 만지"]},
}
REMOVE = {
    "sub": {"zh": ["性奴"], "en": ["sex slave"], "ja": ["性奴隷"], "vi": ["~nô lệ tình dục"], "th": ["ทาสกาม", "ทาสเซ็กส์"],
            "ko": ["~성노예"]},
    "get_hard": {"ko": ["자지 딱딱"]},
    "grope": {"zh": ["摸屁股"], "vi": ["sờ mông", "bóp mông"], "th": ["จับก้น"], "ko": ["~엉덩이를 만지"]},
}
# 这些意思的长说法如果包含别的意思的可触发说法（鸡巴硬了 ⊃ 鸡巴、จับก้น ⊃ ก้น、อยากเย็ด ⊃ เย็ด），去掉长说法，
# 让里面的关键词各自命中、动词留给模型翻；否则译法会吞掉关键词（"My erection is erect"、"I just want to horny"）
SPLIT = {"horny", "erection", "get_hard", "grope", "lick", "doggy", "sleep_with"}
SPLIT_KEEP = {"hard-ons", "อวัยวะเพศแข็งตัว", "องคชาตแข็งตัว", "精虫上脑", "性欲旺盛"}


def split_compounds(concepts):
    word = {"en", "vi", "ms"}
    dropped = []
    for l in LANGS:
        trig = [(f.lower(), c["id"]) for c in concepts for f in c["forms"].get(l, []) if not f.startswith("~")]
        norm = (lambda s: " " + "".join(ch if ch.isalnum() else " " for ch in s) + " ") if l in word else (lambda s: s)
        others = [(norm(g), b) for g, b in trig if len(g) >= 2]
        for c in concepts:
            if c["id"] not in SPLIT or l not in c["forms"]:
                continue
            keep = []
            for f in c["forms"][l]:
                nf = norm(f.lower().lstrip("~"))
                hit = next((g.strip() for g, b in others if b != c["id"] and g != nf and g in nf), None)
                if hit and not f.startswith("~") and f not in SPLIT_KEEP:
                    dropped.append(f"{l} {c['id']}: {f} ⊃ {hit}")
                else:
                    keep.append(f)
            c["forms"][l] = keep
    return dropped


def merge_phrases(concepts):
    """第三轮：合并 phrases/*.json（真实对话口语的称呼/指令/反应类说法，各语言分文件）。
    先加所有新意思，再按文件做 remove / add / prefer；@ 开头的说法只在成人语境触发。返回 ctx_exclude。"""
    files = sorted((D / "phrases").glob("*.json"))
    docs = [json.load(open(f, encoding="utf-8")) for f in files]
    by_id = {c["id"]: c for c in concepts}
    for doc in docs:
        for nc in doc.get("concepts", []):
            if nc["id"] in by_id:
                raise SystemExit(f"重复的意思 id：{nc['id']}")
            c = {"id": nc["id"], "cat": nc.get("cat", ""), "zh_gloss": nc.get("zh_gloss", ""), "en_gloss": nc.get("en_gloss", ""),
                 "forms": {l: list(v) for l, v in nc["forms"].items()}, "target": dict(nc.get("target", {}))}
            concepts.append(c)
            by_id[c["id"]] = c
    for doc in docs:
        for cid, langs in doc.get("remove", {}).items():
            for l, forms in langs.items():
                c = by_id[cid]
                missing = [f for f in forms if f not in c["forms"].get(l, [])]
                if missing:
                    print(f"提示：{cid}/{l} 里没有要删的 {missing}")
                c["forms"][l] = [f for f in c["forms"].get(l, []) if f not in forms]
                if not c["forms"][l]:
                    del c["forms"][l]
                    c["target"].pop(l, None)
        for cid, langs in doc.get("add", {}).items():
            c = by_id[cid]
            for l, forms in langs.items():
                c["forms"][l] = list(dict.fromkeys(c["forms"].get(l, []) + forms))
        for cid, langs in doc.get("prefer", {}).items():
            by_id[cid]["target"].update(langs)
    # 第三轮及以后的说法优先：同一个说法如果在别的意思里是 ~（只在成人语境触发），去掉那边的，
    # 否则同样长的说法按词表顺序先命中旧意思（母狗→submissive 而不是 little bitch）
    claimed = {}
    for doc in docs:
        for nc in doc.get("concepts", []):
            for l, forms in nc["forms"].items():
                for f in forms:
                    claimed.setdefault(l, {})[f.lstrip("~@").lower()] = nc["id"]
        for cid, langs in doc.get("add", {}).items():
            for l, forms in langs.items():
                for f in forms:
                    claimed.setdefault(l, {})[f.lstrip("~@").lower()] = cid
    for c in concepts:
        for l, forms in list(c["forms"].items()):
            cl = claimed.get(l, {})
            c["forms"][l] = [f for f in forms if not (f.startswith("~") and cl.get(f[1:].lower(), c["id"]) != c["id"])]
    for c in concepts:  # 没写译法的语言用第一个说法
        for l, forms in c["forms"].items():
            if l not in c["target"] and forms:
                c["target"][l] = forms[0].lstrip("~@")
    ctx = {}
    for doc in docs:
        for l, ws in doc.get("ctx_exclude", {}).items():
            ctx.setdefault(l, [])
            ctx[l] += [w for w in ws if w not in ctx[l]]
    return ctx


def main():
    rows = list(csv.DictReader(open(D / "concepts.tsv", encoding="utf-8"), delimiter="\t"))
    data = {l: json.load(open(D / f"{l}.json", encoding="utf-8")) for l in LANGS}
    concepts = []
    for r in rows:
        c = {"id": r["id"], "cat": r["场景"], "zh_gloss": r["中文意思"], "en_gloss": r["English gloss"], "forms": {}, "target": {}}
        for l in LANGS:
            rm = set(REMOVE.get(r["id"], {}).get(l, []))
            forms = [f for f in data[l]["forms"].get(r["id"], []) if f not in rm] + ADD.get(r["id"], {}).get(l, [])
            forms = list(dict.fromkeys(forms))
            forms = [f[1:] if f.startswith("~") and f[1:] in UNAMBIGUOUS.get(l, []) else f for f in forms]
            forms = ["~" + f if f in FORCE_AMBIG.get(l, []) else f for f in forms]
            forms = soften(r["id"], forms)
            if not forms:
                continue
            c["forms"][l] = forms
            c["target"][l] = PREFER.get(l, {}).get(r["id"], forms[0].lstrip("~"))
        concepts.append(c)
    dropped = split_compounds(concepts)
    (D / "split_dropped.txt").write_text("\n".join(dropped) + "\n", encoding="utf-8")
    for l in LANGS:
        for e in data[l].get("extras", []):
            forms = soften(e["id"], list(dict.fromkeys(e["forms"])))
            concepts.append({"id": f"{l}:{e['id']}", "cat": "extra", "zh_gloss": e.get("zh", ""), "en_gloss": e.get("en", ""),
                             "forms": {l: forms}, "target": {l: forms[0].lstrip("~")}})
    ctx_exclude = merge_phrases(concepts)
    out = {"version": 3, "langs": LANGS, "blockers": BLOCKERS, "ctx_exclude": ctx_exclude, "concepts": concepts}
    (D / "adult_lexicon.json").write_text(json.dumps(out, ensure_ascii=False, indent=0), encoding="utf-8")
    n = sum(len(v) for c in concepts for v in c["forms"].values())
    trig = sum(1 for c in concepts for v in c["forms"].values() for f in v if not f.startswith("~"))
    print(f"{len(concepts)} 个意思，{n} 种说法（可触发 {trig}），语言 {LANGS}；拆掉长说法 {len(dropped)} 条（split_dropped.txt）")


main()
