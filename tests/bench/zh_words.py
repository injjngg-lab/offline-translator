"""中文词边界判断（D-009W）对照实现，与 App mt/ZhWords.kt 一致；用 App 自带的 jieba 词典 assets/zh_fix/jieba_words.gz.dat，不另加文件。
用户 12-25：“词表不能影响这个要求”（整句意思没错最重要）。中文没有空格，词表原来按子串认：
三明治→“Sanming治”、会安排→“Hoi An排”、合同里→“合Tongli”、仓库里→“仓Stephen Curry”。
做法：整句按最大概率分词（和同音纠错同一个分词器），词表命中的一段和分词对不上就不换，拿不准宁可不用词表：
- 从常见的词中间切开（会|安排 里的“会安”）→ 不换；三个字以上的（旧金山|市）不会是凑巧，除外；
- 只是一个更长的词里的一截（三明治、古龙水、阿瓦隆、美国人）→ 不换；多出来的部分自己也是词（美国|政府）或只是 市/省/河 的照旧。
"""
import gzip
from functools import lru_cache
from math import log
from pathlib import Path

DICT = Path(__file__).resolve().parents[2] / "app/src/main/assets/zh_fix/jieba_words.gz.dat"
PLACE_TAIL = set("市省州县区镇村岛山河江湖湾城路")
LOC_TAIL = set("上里下中内外")
CUT_FREQ = 20   # 被切开的那个词要常见才算数（新词“剧透”词典里没有，“剧|透下”的“透下”很少见，不算）
_D = None


def _load():
    global _D
    if _D is None:
        words, total, pre = {}, 0, set()
        for l in gzip.open(DICT, "rt", encoding="utf-8"):
            w, _, f = l.rstrip("\n").partition("\t")
            if not f:
                continue
            if w == "#total":
                total = int(f)
                continue
            words[w] = int(f)
            for k in range(1, len(w)):
                pre.add(w[:k])
        _D = words, log(total), pre
    return _D


def _han(c):
    return "一" <= c <= "鿕"


@lru_cache(maxsize=4096)
def spans(text):
    """每个字属于哪个词：返回 (词起点, 词终点) 列表，按字下标取"""
    words, lt, pre = _load()
    out, i, n = [], 0, len(text)
    while i < n:
        if not _han(text[i]):
            out.append((i, i + 1))
            i += 1
            continue
        e = i
        while e < n and _han(text[e]):
            e += 1
        L = e - i
        prob, nxt = [0.0] * (L + 1), [0] * L
        for k in range(L - 1, -1, -1):
            best = None
            j = k + 1
            while True:
                w = text[i + k:i + j]
                f = words.get(w, 0)
                if f or j == k + 1:
                    p = (log(f or 1) - lt + prob[j], j)
                    if best is None or p > best:
                        best = p
                j += 1
                if j > L or w not in pre:
                    break
            prob[k], nxt[k] = best
        k = 0
        while k < L:
            out += [(i + k, i + nxt[k])] * (nxt[k] - k)
            k = nxt[k]
        i = e
    return tuple(out)


def fits(text, a, b):
    """词表命中的 text[a:b] 是不是一个（或几个）完整的词"""
    words = _load()[0]
    sp = spans(text)
    (s1, e1), (s2, e2) = sp[a], sp[b - 1]
    if s1 == a and e2 == b:
        return True
    if s1 <= a and e1 >= b:   # 长词里的一截：多出来的部分自己也是词（美国|政府、上海|浦东）或只是 市/省/河 才算
        left, right = text[s1:a], text[b:e1]
        return (not left or left in words and len(left) > 1) and \
            (not right or right in PLACE_TAIL or right in words and len(right) > 1)
    if b - a >= 3:            # 三个字以上又不在一个长词里，不会是凑巧（旧金山|市、小红|书上）
        return True
    if s1 == a and text[b:e2] in LOC_TAIL:   # 快|手上、快手|上：后面只是方位字
        return True
    if text[a:b] not in words:   # 词典里都没有的两字写法被切开：多半是凑巧（能|代订 里的“能代”）
        return False
    return not (s1 < a and words.get(text[s1:e1], 0) >= CUT_FREQ or e2 > b and words.get(text[s2:e2], 0) >= CUT_FREQ)


def accident(text, a, b):
    """新词用的宽一点的判断：只拦一个常见长词里的一截（拜【金主】义、【干】净）和两个常见词中间凑出来的两个字。
    新词多半不在词典里（小红书、拼单、网约车），被分词切开很正常，不能照 fits 拦"""
    words = _load()[0]
    sp = spans(text)
    (s1, e1), (s2, e2) = sp[a], sp[b - 1]
    if s1 <= a and e1 >= b:
        return e1 - s1 > b - a and words.get(text[s1:e1], 0) >= CUT_FREQ
    # 两个字、一左一右把两个常见词都切开（诵【经期】间、结【伴游】泳）：凑巧
    return b - a == 2 and s1 < a and e2 > b and words.get(text[s1:e1], 0) >= CUT_FREQ and words.get(text[s2:e2], 0) >= CUT_FREQ


# 中文没有词边界：音译名里的片段（加西亚里的“西亚”、阿曼达里的“阿曼”、索尼娅里的“索尼”）不算。
# 写法的头/尾是音译常用字，且紧挨着的字也是音译常用字（去掉单独成词很常见的字），就跳过。
_ZH_TRANS = set("阿埃艾安奥巴贝比波布查达德迪蒂杜多厄恩法菲费弗福伽盖戈格哈汉赫亨胡霍基吉加贾卡凯坎科克库奎拉莱兰朗劳勒雷里利莉丽列林琳隆卢鲁路伦罗洛马麦曼梅门米敏莫默姆穆纳奈南内尼妮娜诺欧帕佩彭皮普奇齐乔切丘萨塞桑瑟森沙莎尚舍什斯索苏塔泰坦汤特提图托瓦万威韦维温沃乌伍西希锡夏谢辛休雅亚扬耶伊因尤约泽扎詹兹佐娅")
_ZH_NEAR = _ZH_TRANS - set("达多南西万塔巴比法安马米林路沙特门因约休谢夏汤提图托普内利列隆默恩杜查布温雅扬朗福汉胡基吉科库乌伍")


def inside_name(text, a, b):
    return (a > 0 and text[a] in _ZH_TRANS and text[a - 1] in _ZH_NEAR) or \
        (b < len(text) and text[b - 1] in _ZH_TRANS and text[b] in _ZH_NEAR)


LONGER = ("阿曼达", "安东尼")   # 音译字规则漏掉的人名（“达、东”平时太常用，没放进上面的字表）


def ok(text, a, b):
    """词表命中的 text[a:b] 能不能用：是完整的词，也不是音译名里的一截"""
    for w in LONGER:
        i = text.find(w, max(0, a - len(w) + 1))
        if 0 <= i <= a and i + len(w) > b:
            return False
    return not inside_name(text, a, b) and fits(text, a, b)
