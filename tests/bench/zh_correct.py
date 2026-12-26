"""中文识别同音纠错：语音识别常把成人词听成同音的普通字（肛交→刚交、淋病→令病）。
做法：识别结果先用 jieba 分词，只看由完整词拼成的 2–4 字片段，按上下文读音转拼音（不分声调，in/ing、en/eng 视为同音），
与成人词表中文说法（可触发、纯汉字、2–4 字）的拼音比对；拼音相同、字不同、且这个窗口本身不是常用词
（jieba 词典里频次 ≥ MIN_FREQ 的词，如 小雪、小学、扣缴）时，替换成词表里的说法。
"""
import os
from functools import lru_cache
import re
import sys
from pathlib import Path

from pypinyin import Style, lazy_pinyin

sys.path.insert(0, str(Path(__file__).resolve().parent))
from adult_lexicon import hotwords  # noqa: E402

MIN_FREQ = int(os.environ.get("ZH_FIX_MIN_FREQ", "3"))
CJK = re.compile(r"^[一-鿿]+$")
# 含这些虚词的片段不改（FLEURS 检查里 是由→湿疣、其称为→骑乘位、猫是→毛虱 都是虚词凑出来的）
FUNC = set("是由的了其为在和与及而被把将对从向也都就才又这那之所以于着过吗呢吧啊")


def fuzzy(sy):
    return re.sub(r"(i|e)ng$", r"\1n", sy)


@lru_cache(maxsize=None)
def char_py(ch):
    """单字的默认读音（不看上下文，App 里用一张"字→拼音"表即可复现）。"""
    return fuzzy(lazy_pinyin(ch, style=Style.NORMAL, errors=lambda x: list(x))[0])


def syl(text):
    return [char_py(c) for c in text]


def _build():
    idx = {}
    for f in hotwords("zh"):
        if 2 <= len(f) <= 4 and CJK.match(f):
            idx.setdefault(tuple(syl(f)), []).append(f)
    return idx


IDX = _build()
FORMS = {f for v in IDX.values() for f in v}


_TONE = None


def char_py_tone(ch):
    """单字默认读音，带声调数字（ma1/ma2…，轻声 5），查 assets/zh_fix/char_pinyin_tone.tsv（App 读同一张表）；表里没有的字原样。
    新词同音纠错只认声调也一样的（团拨 tuan2 bo1 = 团播；搞得 ≠ 高德）"""
    global _TONE
    if _TONE is None:
        p = Path(__file__).resolve().parents[2] / "app/src/main/assets/zh_fix/char_pinyin_tone.tsv"
        _TONE = {l[0]: l[2:].strip() for l in p.read_text(encoding="utf-8").splitlines() if len(l) > 2 and l[1] == "\t"}
    return _TONE.get(ch, ch)


def syl_tone(text):
    return [char_py_tone(c) for c in text]


def tone_ok(w, to):
    """成人语境（或亲密模式）下、这句本身没有明确成人说法、一句只有一处同音成人词时的把关（D-001O，12-24 热词误听复查）：
    两个字整个换掉（两字都不同）时声调也要一样才改。识别乱写出来的两字（事有→湿疣、见施→捡尸、禁令→淋病、危胁→猥亵）
    声调几乎都对不上；真听错的（钢胶→肛交、淡淡→蛋蛋）声调一样。单字改（鼻→逼、设→射）和留了一个字的不受影响。
    真实识别结果 6.5 万句（亲密模式开）：真人日常句改错 91→25 句，亲密台词改错 62→1 句，改对的只少 2～3%。"""
    if len(w) != 2 or len(to) != 2 or any(a == b for a, b in zip(w, to)):
        return True
    return all(char_py_tone(a)[-1:] == char_py_tone(b)[-1:] for a, b in zip(w, to))


def build_index(words, sylf=None):
    """任意一组中文目标词（纯汉字 2–4 字）的读音索引：新词表的同音纠错用（new_words.zh_fixer，App: ChineseHomophoneFixer.withForms）"""
    idx = {}
    for f in words:
        if 2 <= len(f) <= 4 and CJK.match(f):
            idx.setdefault(tuple((sylf or syl)(f)), []).append(f)
    return idx, {f for v in idx.values() for f in v}


def _jieba_words():
    import jieba
    p = Path(jieba.__file__).parent / "dict.txt"
    out = {}
    for line in p.read_text(encoding="utf-8").splitlines():
        parts = line.split(" ")
        if len(parts) >= 2 and 2 <= len(parts[0]) <= 4:
            out[parts[0]] = int(parts[1])
    return out


WORDS = _jieba_words()


# 这些片段是很常见的普通说法，只是 jieba 词典里没有，读音又碰巧和成人词一样：任何时候都不改。
# 来自整链路测试集 2400 多句普通中文（真人转写 + 旅行/日常台词）里被误改的句子（12-15）。App 里 ChineseHomophoneFixer.PROTECT 必须一致。
PROTECT = {"取票", "他要", "她要", "它要", "人要", "一进", "新伙伴", "时候要", "好物", "千玺", "叫叫", "幺六",
           # D-001O（12-24 热词误听复查）：我操 本身就是对的写法（把我操爽了→把卧槽爽了 是改错）；新玩具→性玩具 只差 in/ing
           "我操", "新玩具",
           # D-009W（12-25“词表不能影响这个要求”）：4.2 万句普通中文按亲密模式过一遍被改坏的（快跑→快炮、件事→捡尸、蜜雪冰城→蜜穴冰城、安全起见→安全期见）
           "进虫", "安全起", "掉你", "快跑", "操腻", "吊人", "跑友", "车真", "二比", "搭飞机", "跳弹", "蜜雪", "见人", "拉兹", "手或", "基劳", "口鼻", "哎哎", "多太", "件事", "请扶", "报进", "赢我", "还洗", "越湿", "越近", "雨停", "神后", "事深", "营时", "还希", "要留", "因我", "门已"}
# 后面跟着这些字就是普通说法，不改（别听他的 ≠ 别停他的）；单说“别听”时照旧。App 里 ChineseHomophoneFixer.PROTECT_NEXT 必须一致。
PROTECT_NEXT = {"别听": "他她它你我那这人谁"}


def correct(text, cold=False, idx=None, forms=None, sylf=None, tone=False):
    """返回 (纠正后文本, [(原词, 改成)])。只看由完整 jieba 词拼成的 2–4 字片段，避免跨词误改（我们一起 ≠ 梦遗）。

    cold=True：这句话本身没有任何明确的成人说法、对话也不在成人语境里（App：AdultContext.peek 为假）。这时把普通话改成
    成人词风险很大（真机会出现“你取票了吗→你去嫖了吗”），只在证据足够时才改：一句里有两处不同的同音成人词，
    或者改成的词有 3 个字以上、且原文那几个字各自成词（小木狗→小母狗；新伙伴 里“伙伴”是词，不改）。

    tone=True：只因对话在成人语境 / 亲密模式开着才不按 cold 规则、这句本身没有明确成人说法时：一句只有一处同音成人词、
    又是两个字整个换掉的，声调也要一样才改（见 tone_ok）。这句本身就露骨时照旧（真机截图 迪拉→滴蜡 要改）。"""
    import jieba
    idx = IDX if idx is None else idx
    forms = FORMS if forms is None else forms
    toks = jieba.lcut(text, HMM=False)
    ys = (sylf or syl)(text)
    starts, pos = [], 0
    for t in toks:
        starts.append(pos)
        pos += len(t)
    plan, k = [], 0   # (起始词下标, 词数, 原词, 改成)
    while k < len(toks):
        done = False
        for m in (3, 2, 1):
            if k + m > len(toks):
                continue
            w = "".join(toks[k:k + m])
            if (not (2 <= len(w) <= 4) or not CJK.match(w) or w in forms or w in PROTECT or WORDS.get(w, 0) >= MIN_FREQ
                    or FUNC & set(w) or text[starts[k] + len(w):starts[k] + len(w) + 1] in tuple(PROTECT_NEXT.get(w, ()))):
                continue
            key = tuple(ys[starts[k]:starts[k] + len(w)])
            cand = idx.get(key)
            if cand:
                plan.append((k, m, w, cand[0]))
                k += m
                done = True
                break
        if not done:
            k += 1
    if cold and len({p[3] for p in plan}) < 2:
        plan = [p for p in plan if len(p[3]) >= 3 and all(len(t) == 1 for t in toks[p[0]:p[0] + p[1]])]
    elif tone and len({p[3] for p in plan}) < 2:
        plan = [p for p in plan if tone_ok(p[2], p[3])]
    by = {p[0]: p for p in plan}
    out, fixes, k = [], [], 0
    while k < len(toks):
        p = by.get(k)
        if p:
            out.append(p[3])
            fixes.append((p[2], p[3]))
            k += p[1]
        else:
            out.append(toks[k])
            k += 1
    return "".join(out), fixes


# 成人语境下才做的纠错（这句或最近几句已经有明确的成人说法）：读音只是相近、或者被听成了常用词，
# 平时不能改，但在这种对话里几乎只可能是右边的意思。来自真机截图里的错例。App 里 ChineseHomophoneFixer.CTX_FIXES 必须逐条一致。
CTX_FIXES = [
    (r"玩[低滴]了", "玩滴蜡"),
    (r"那射(?![击手箭门线程])", "内射"),
    (r"内设(?![置计有立备机])", "内射"),
    (r"屁抬", "屁股抬"),
    (r"鼻(?=扒开|掰开)", "逼"),
    (r"(?<=[巴屌棒被想要狂猛狠劲力欠挨])草(?=[，。？！?!]|$)", "操"),
    (r"(?<![小青野花水稻干药起除割甘烟芳牧杂绿枯棵根颗株片种吃拔])草(?=[我你他她死哭翻烂爽]|的[你我]?[爽舒]|得[你我]?[爽舒])", "操"),
    (r"(?<=[要快到我你])高超|高超(?=了)", "高潮"),
    (r"(?<!发生)(?<!起了)(?<!发生了)口角(?!炎)", "口交"),
    (r"(?<=[己在想欢常你我着边])自卫|自卫(?=给|一下|的时候|过|吗|了|[，。？！?!]|$)", "自慰"),
    # 真机第三张截图
    (r"喜不信", "喜不喜欢"),
    (r"喜不想", "想不想"),
    (r"喜不喜(?!欢)", "喜不喜欢"),
    (r"(?<=[的个只条])小不够|小不够(?=[，。？！?!]|$)", "小母狗"),
    (r"会常开(?![心车门灯机着会放])", "嘴张开"),
    (r"(?<![手腿脚头舌往向里外出])[伸申]一点", "深一点"),
    (r"再[伸申身]点", "再深点"),
    (r"[稀西]蛋蛋", "吸蛋蛋"),
    # 用户 12-22 真机截图：“看你的淫水都流出来”识别成“烟水”（烟水平时只在“烟水茫茫”这种书面语里，后面跟着流/出来就是淫水）
    (r"烟水(?=都?(?:流|出来|好多|这么多|真多))", "淫水"),
]
SELF_DEFENCE = re.compile("正当|律师|暴力|声称|法庭|法律|警|枪|刀|攻击|防身|歹徒|坏人")
_CTX_RE = [(re.compile(a), b) for a, b in CTX_FIXES]


# 平时也做的纠错：只认上下文非常明确的几处（真机 12-14 第四组）。App 里 ChineseHomophoneFixer.COMMON_FIXES 必须逐条一致。
# 条件写在正则里；"清一下→亲一下"另外要求这段话别处说到了亲/吻（见 correct_common）。
COMMON_FIXES = [
    # 先清一下，行吗 → 先亲一下（只在这段话别处有"亲你/吻"时）
    (r"(?<=[先再就来想])清一下(?=[，。？！?!吧嘛呗呀啊]|$)", "亲一下"),
    # 前台补卡收五时 → 收五十（收/付/交/补/罚/赔 + 一位数 + 时，后面是句末或"块/元"）
    (r"(?<=[收付交补罚赔])([一二两三四五六七八九])时(?=[，。？！?!块元]|$)", r"\1十"),
    # 我想草你 → 我想操你（开场第一句、对话还不在成人语境时，同音纠错按 cold 规则不改两个字的词，这一句单独认）
    (r"(?<=[想要])草(?=你)", "操"),
]
_COMMON_RE = [(re.compile(a), b) for a, b in COMMON_FIXES]
_KISS = re.compile(r"亲[你我他她一个嘴吻亲]|[想要]亲|吻")


def correct_common(text):
    """平时也做的少量纠错，接在 correct() 之后用。"""
    for i, (r, b) in enumerate(_COMMON_RE):
        if i == 0 and not _KISS.search(text):
            continue
        text = r.sub(b, text)
    return text


def correct_ctx(text):
    """成人语境下的补充纠错，接在 correct() 之后用。"""
    for r, b in _CTX_RE:
        if b == "自慰" and SELF_DEFENCE.search(text):   # 律师声称自卫、用暴力自卫：真的在说自卫
            continue
        text = r.sub(b, text)
    return text


if __name__ == "__main__":
    for line in sys.stdin:
        t = line.strip()
        if t:
            print(t, "→", correct(t))
