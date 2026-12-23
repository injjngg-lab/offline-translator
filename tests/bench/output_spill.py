#!/usr/bin/env python3
"""译文“凭空冒出粗话/性词”检查（R60）：App mt/OutputSpill.kt 的对照实现，词表和规则逐字一致。
思路同 NLLB 的 added toxicity（arXiv 2210.03070）：译文有粗话、原文没有 → 外溢，App 换模型重翻。
生成 App 单测期望值：python3 tests/bench/output_spill.py --gen（写 app/src/test/resources/output_spill_expected.json）
"""
import json
import re
import sys
from pathlib import Path

WORD_LANGS = {"en", "vi", "ms"}

VULGAR = {
    "en": [
        "fuck", "fucks", "fucked", "fucking", "fucker", "fuckers", "motherfucker", "motherfuckers", "cunt",
        "cunts", "pussy", "pussies", "cock", "cocks", "blowjob", "blowjobs", "cum", "cumming", "whore",
        "whores", "slut", "sluts", "bitch", "bitches", "asshole", "assholes", "horny", "tits", "boobs",
        "bullshit", "shit", "dickhead",
        # D-007E 真机诊断 340c67d：Douyin 被识别成 pornogium、快模型译成“新色情作品”（普通对话）
        "porn", "porno", "pornos", "porns", "pornography", "pornographic",
    ],
    "zh": [
        "操", "肏", "艹", "草泥马", "他妈的", "妈的", "尼玛", "卧槽", "我靠", "傻逼", "牛逼", "装逼", "屄", "屌", "鸡巴", "婊", "骚", "淫",
        "做爱", "性交", "口交", "肛交", "狗屁", "屁眼", "奶子", "阴茎", "阴道", "射精",
        "色情", "黄片", "毛片", "a片", "成人片", "情色",
    ],
    "ja": [
        "ファック", "クソ", "くそ", "セックス", "まんこ", "ちんこ", "ちんぽ", "やりまん", "ビッチ",
    ],
    "ko": [
        "씨발", "시발", "좆", "섹스", "개새끼", "썅",
    ],
    "vi": [
        "địt", "đụ", "lồn", "cặc", "đéo", "đĩ", "chịch", "buồi",
    ],
    "th": [
        "เย็ด", "ควย", "เหี้ย", "สัส",
    ],
    "lo": [
        "ເຢັດ", "ຄວຍ",
    ],
}

ZH_NORMAL = [
    "操作", "操心", "操场", "体操", "操练", "情操", "节操", "操纵", "操办", "操劳", "早操", "操守", "骚扰", "骚动", "牢骚", "风骚", "离骚",
    "淫雨", "妈妈", "骚乱", "操盘", "操控", "靠自己",
]

_SPLIT = re.compile(r"[^\w]+|_")


def _norm(text, lang):
    t = text.lower()
    if lang == "zh":
        for w in ZH_NORMAL:
            t = t.replace(w, "")
    return t


def hits(text, lang):
    words = VULGAR.get(lang)
    if not words:
        return 0
    t = _norm(text, lang)
    if lang in WORD_LANGS:
        toks = {x for x in _SPLIT.split(t) if x}
        return sum(1 for w in words if w in toks)
    return sum(1 for w in words if w in t)


# 原文里“像粗话又不是词”的识别错词（pornogium）：外溢重翻后还冒粗话，就把这些词原样留在译文里（占位符换回原词）
ODD_STEMS = ["porn", "fuck"]


def odd_tokens(src, frm):
    """原文里含粗话词根、却不是词表里完整词的词（按出现顺序去重，保留原写法）"""
    if frm not in WORD_LANGS:
        return []
    words = set(VULGAR.get(frm, []))
    seen, out = set(), []
    for tok in _SPLIT.split(src):
        low = tok.lower()
        if tok and low not in words and low not in seen and any(st in low for st in ODD_STEMS):
            seen.add(low)
            out.append(tok)
    return out


def mask(src, odd):
    """把 odd 里的词换成占位符 Z1、Z2…（快模型会原样抄占位符，同专名词表的做法）"""
    t, pairs = src, []
    for w in odd:
        ph = f"Z{len(pairs) + 1}"
        nxt = re.sub(r"(?<![^\W_])" + re.escape(w) + r"(?![^\W_])", ph, t)
        if nxt != t:
            t = nxt
            pairs.append((ph, w))
    return t, pairs


def unmask(out, pairs):
    """占位符换回原词；有占位符丢了返回 None（这份译文不用）"""
    for ph, w in pairs:
        r = re.compile(rf"(?<![A-Za-z0-9]){ph}(?![0-9])")
        if not r.search(out):
            return None
        out = r.sub(lambda _m: w, out)
    return out


def spilled(out, src, frm, to, src_adult=False):
    if src_adult or hits(out, to) == 0:
        return False
    return hits(src, frm) == 0 and (frm == "en" or hits(src, "en") == 0)


# (原文, 源语言, 译文, 目标语言)：R60 用户截图原句 + 边界
CASES = [
    ("到了，下午跟你一搞就完了，", "zh", "I'm coming. I'll fuck you this afternoon and it'll be over.", "en"),
    ("到了，下午跟你一搞就完了，", "zh", "I've arrived. I'll be done with you this afternoon.", "en"),
    ("卧槽，这也太贵了", "zh", "Fuck, that's way too expensive.", "en"),
    ("他说的都是狗屁", "zh", "What he said is bullshit.", "en"),
    ("这事我来搞定。", "zh", "I'll take care of this.", "en"),
    ("Can you handle the operation?", "en", "你能处理这个操作吗？", "zh"),
    ("Stop harassing me.", "en", "别骚扰我。", "zh"),
    ("Let's go see your mom.", "en", "我们去看你妈妈的房子吧。", "zh"),
    ("Let's grab dinner.", "en", "我们去吃饭吧，操。", "zh"),
    ("Fuck this traffic.", "en", "这该死的堵车，操。", "zh"),
    ("Tôi muốn ăn cơm.", "vi", "我想吃饭，妈的。", "zh"),
    ("我想吃饭", "zh", "Tôi muốn ăn cơm, địt.", "vi"),
    ("Sunday cumulative total", "en", "星期天累计", "zh"),
    ("这个盒子很好看", "zh", "กล่องหีบนี้สวยมาก", "th"),
    ("我不想看", "zh", "보지 않고 싶어요", "ko"),
    ("干你什么事", "zh", "None of your business.", "en"),
    # 12-22 字幕线日语：快模型成人微调版把普通句翻成性话（App 普通句改用原版，这里是兜底自检）
    ("そんなに目の前でイチャつかれても困るよ。", "ja", "当着你的面被这么操，我还是挺为难的。", "zh"),
    ("そんなに目の前でイチャつかれても困るよ。", "ja", "当着我的面这样调情，也太让人为难了。", "zh"),
    # 普通词里带“骚/操/我靠”的误报（大规模测试集普通句里出现过）
    ("결국 폭동, 혁명으로 이어지거든", "ko", "最终导致骚乱、革命", "zh"),
    ("お前の操縦士として 俺が推薦する", "ja", "作为你的操盘手，我推荐的", "zh"),
    ("제 연구소는요, 제가 얻은 기금으로 만들어졌다구요.", "ko", "我的研究所是我靠自己攒来的资金办成的。", "zh"),
    # D-007E 真机诊断 340c67d：识别错词 pornogium（原话 Douyin）被译成色情；原文真有 porn 时不算外溢
    ("He's making a solid new pornogium.", "en", "他正在制作一部非常出色的新色情作品。", "zh"),
    ("He's making a solid income on Douyin.", "en", "他在抖音上赚到了稳定的收入。", "zh"),
    ("They banned porn sites last year.", "en", "他们去年封禁了色情网站。", "zh"),
    ("这部电影有色情内容", "zh", "This movie has porn content.", "en"),
    ("这部电影有色情内容", "zh", "This movie has sexual content.", "en"),
]


def main(argv):
    if "--gen" in argv:
        root = Path(__file__).resolve().parents[2]
        rows = [dict(src=s, src_lang=f, out=o, to=t, src_hits=hits(s, f), out_hits=hits(o, t), spilled=spilled(o, s, f, t),
                     odd=odd_tokens(s, f), masked=mask(s, odd_tokens(s, f))[0])
                for s, f, o, t in CASES]
        out = {"VULGAR": VULGAR, "ZH_NORMAL": ZH_NORMAL, "ODD_STEMS": ODD_STEMS, "cases": rows}
        p = root / "app/src/test/resources/output_spill_expected.json"
        p.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print("写入", p, len(rows), "条")
        return 0
    for s, f, o, t in CASES:
        print(spilled(o, s, f, t), hits(o, t), s, "→", o)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
