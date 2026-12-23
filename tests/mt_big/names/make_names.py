"""D-006E 专名测试句：中↔英 名胜、城市、名人、品牌句，外加词表里没有的专名（看退回时翻得怎样）。
生成 tests/mt_big/gen/zh-en/normal-names.jsonl、gen/en-zh/normal-names.jsonl（run_eval 当普通句跑，亲密模式关）。
句式故意避开快模型地名训练句式（tests/kaggle/vnx/add_landmarks.py 的“我想去{z}看看”等）。
must：每句一组，专名的标准译法及可接受写法（中→英另收汉语拼音全拼，如 周杰伦→Jay Chou/Zhou Jielun）；
held-out（held=True）里的专名都不在词表里（脚本会检查），must 手写。
用法：python3 tests/mt_big/names/make_names.py
"""
import json
import random
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import proper_names as pn   # noqa: E402

from pypinyin import lazy_pinyin   # noqa: E402

ZH_T = {
    "place": ["我们明天去{X}玩吧。", "你去过{X}吗？", "听说{X}最近人很多。", "从酒店到{X}打车要多久？", "我朋友上个月刚从{X}回来。",
              "下次带你去{X}。", "{X}的门票多少钱？", "周末去{X}的人多不多？"],
    "city": ["我老家在{X}。", "他下周要出差去{X}。", "{X}的天气怎么样？", "你们是从{X}来的吗？", "我在{X}住了三年。", "去{X}的高铁几点开？"],
    "person": ["你喜欢{X}吗？", "我昨天看了一个关于{X}的视频。", "{X}真的很厉害。", "我小时候特别崇拜{X}。", "你知道{X}吗？"],
    "brand": ["我更喜欢{X}。", "{X}的东西贵不贵？", "他在{X}上班。", "这附近有{X}吗？"],
}
EN_T = {
    "place": ["Let's visit {X} tomorrow.", "Have you ever been to {X}?", "I heard {X} is really crowded these days.",
              "How long does it take to get to {X} by taxi?", "My friend just got back from {X}.", "We should go to {X} next time.",
              "How much is a ticket for {X}?"],
    "city": ["I grew up in {X}.", "He's flying to {X} next week.", "What's the weather like in {X}?", "Are you guys from {X}?",
             "I lived in {X} for three years.", "When does the train to {X} leave?"],
    "person": ["Do you like {X}?", "I watched a video about {X} yesterday.", "I think {X} is really amazing.", "I used to look up to {X} when I was a kid.",
               "Have you heard of {X}?"],
    "brand": ["I prefer {X}.", "Is {X} expensive?", "He works at {X}.", "Is there a {X} near here?"],
}
ZH_REF = {"我们明天去{X}玩吧。": "Let's go to {X} tomorrow.", "你去过{X}吗？": "Have you been to {X}?", "听说{X}最近人很多。": "I heard {X} has been crowded lately.",
          "从酒店到{X}打车要多久？": "How long does it take to get from the hotel to {X} by taxi?", "我朋友上个月刚从{X}回来。": "My friend just came back from {X} last month.",
          "下次带你去{X}。": "I'll take you to {X} next time.", "{X}的门票多少钱？": "How much is a ticket to {X}?", "周末去{X}的人多不多？": "Are there a lot of people at {X} on weekends?",
          "我老家在{X}。": "My hometown is {X}.", "他下周要出差去{X}。": "He's going on a business trip to {X} next week.", "{X}的天气怎么样？": "What's the weather like in {X}?",
          "你们是从{X}来的吗？": "Are you from {X}?", "我在{X}住了三年。": "I lived in {X} for three years.", "去{X}的高铁几点开？": "What time does the high-speed train to {X} leave?",
          "你喜欢{X}吗？": "Do you like {X}?", "我昨天看了一个关于{X}的视频。": "I watched a video about {X} yesterday.", "{X}真的很厉害。": "{X} is really amazing.",
          "我小时候特别崇拜{X}。": "I really looked up to {X} when I was a kid.", "你知道{X}吗？": "Do you know {X}?",
          "我更喜欢{X}。": "I prefer {X}.", "{X}的东西贵不贵？": "Is {X} stuff expensive?", "他在{X}上班。": "He works at {X}.", "这附近有{X}吗？": "Is there a {X} near here?"}
EN_REF = {"Let's visit {X} tomorrow.": "我们明天去{X}吧。", "Have you ever been to {X}?": "你去过{X}吗？", "I heard {X} is really crowded these days.": "听说{X}最近人特别多。",
          "How long does it take to get to {X} by taxi?": "打车去{X}要多久？", "My friend just got back from {X}.": "我朋友刚从{X}回来。", "We should go to {X} next time.": "下次我们应该去{X}。",
          "How much is a ticket for {X}?": "{X}的门票多少钱？", "I grew up in {X}.": "我在{X}长大。", "He's flying to {X} next week.": "他下周要飞去{X}。",
          "What's the weather like in {X}?": "{X}天气怎么样？", "Are you guys from {X}?": "你们是从{X}来的吗？", "I lived in {X} for three years.": "我在{X}住了三年。",
          "When does the train to {X} leave?": "去{X}的火车什么时候开？", "Do you like {X}?": "你喜欢{X}吗？", "I watched a video about {X} yesterday.": "我昨天看了一个关于{X}的视频。",
          "I think {X} is really amazing.": "我觉得{X}真的很厉害。", "I used to look up to {X} when I was a kid.": "我小时候很崇拜{X}。", "Have you heard of {X}?": "你听说过{X}吗？",
          "I prefer {X}.": "我更喜欢{X}。", "Is {X} expensive?": "{X}贵吗？", "He works at {X}.": "他在{X}工作。", "Is there a {X} near here?": "这附近有{X}吗？"}

# 词表里没有的专名（看词表外的专名退回时翻得怎样）：中文 → (类, [可接受的英文写法])
ZH_HELD = {
    "晋祠": ("place", ["Jinci"]), "镇远古镇": ("place", ["Zhenyuan"]), "稻城亚丁": ("place", ["Daocheng", "Yading"]), "大足石刻": ("place", ["Dazu"]),
    "白马寺": ("place", ["White Horse Temple", "Baima"]), "南浔古镇": ("place", ["Nanxun"]), "黄姚古镇": ("place", ["Huangyao"]), "喀拉峻草原": ("place", ["Kalajun"]),
    "四姑娘山": ("place", ["Siguniang", "Four Girls Mountain", "Mount Siguniang"]), "郭亮村": ("place", ["Guoliang"]), "云台山": ("place", ["Yuntai"]),
    "老君山": ("place", ["Laojun"]), "坝上草原": ("place", ["Bashang"]), "篁岭": ("place", ["Huangling"]), "霞浦": ("place", ["Xiapu"]),
    "大理古城": ("place", ["Dali"]), "西江千户苗寨": ("place", ["Xijiang"]), "东极岛": ("place", ["Dongji"]), "涠洲岛": ("place", ["Weizhou"]),
    "壶口瀑布": ("place", ["Hukou"]), "德天瀑布": ("place", ["Detian"]), "可可西里": ("place", ["Hoh Xil", "Kekexili"]), "额济纳": ("place", ["Ejina", "Ejin"]),
    "长沙文和友": ("place", ["Wenheyou"]), "淄博烧烤一条街": ("place", ["Zibo"]), "王子坟": ("place", ["Wangzifen"]),
    "刘洋": ("person", ["Liu Yang"]), "陈静": ("person", ["Chen Jing"]), "杨帆": ("person", ["Yang Fan"]), "赵磊": ("person", ["Zhao Lei"]),
    "黄敏": ("person", ["Huang Min"]), "吴刚": ("person", ["Wu Gang"]), "王芳": ("person", ["Wang Fang"]), "张伟": ("person", ["Zhang Wei"]),
    "李秀英": ("person", ["Li Xiuying"]), "孙浩然": ("person", ["Sun Haoran"]), "林晓燕": ("person", ["Lin Xiaoyan"]), "郑凯": ("person", ["Zheng Kai"]),
    "何雨涵": ("person", ["He Yuhan"]), "马思远": ("person", ["Ma Siyuan"]), "徐子豪": ("person", ["Xu Zihao"]), "高婷婷": ("person", ["Gao Tingting"]),
}
# 英文 → (类, [可接受的中文写法])
EN_HELD = {
    "the Getty Center": ("place", ["盖蒂"]), "the Space Needle": ("place", ["太空针"]), "Pike Place Market": ("place", ["派克市场", "派克街市场", "派克"]),
    "the Alamo": ("place", ["阿拉莫"]), "Mount Rushmore": ("place", ["拉什莫尔"]), "the Gateway Arch": ("place", ["拱门", "大拱门"]),
    "the French Quarter": ("place", ["法国区"]), "Fisherman's Wharf": ("place", ["渔人码头"]), "the Hollywood Bowl": ("place", ["好莱坞露天剧场", "好莱坞碗"]),
    "Lake Louise": ("place", ["露易丝湖", "路易斯湖"]), "the CN Tower": ("place", ["加拿大国家电视塔", "CN塔", "西恩塔"]), "Ha'penny Bridge": ("place", ["半便士桥"]),
    "Arthur's Seat": ("place", ["亚瑟王座"]), "the Royal Mile": ("place", ["皇家一英里", "皇家英里"]), "Camden Market": ("place", ["卡姆登"]),
    "Borough Market": ("place", ["博罗市场", "伯勒市场"]), "Hyde Park": ("place", ["海德公园"]), "Notting Hill": ("place", ["诺丁山"]),
    "Emma Thompson": ("person", ["艾玛·汤普森", "汤普森"]), "Hugh Jackman": ("person", ["休·杰克曼", "杰克曼"]), "Ryan Gosling": ("person", ["瑞恩·高斯林", "高斯林"]),
    "Margot Robbie": ("person", ["玛格特·罗比", "罗比"]), "Timothée Chalamet": ("person", ["提莫西·查拉梅", "甜茶", "查拉梅"]), "Pedro Pascal": ("person", ["佩德罗·帕斯卡", "帕斯卡"]),
    "Olivia Rodrigo": ("person", ["奥利维亚·罗德里戈", "罗德里戈"]), "Dua Lipa": ("person", ["杜阿·利帕", "杜娃·黎波", "利帕"]), "Post Malone": ("person", ["波兹·马龙", "马龙"]),
    "Jimmy Fallon": ("person", ["吉米·法伦", "法伦"]), "Gordon Ramsay": ("person", ["戈登·拉姆齐", "拉姆齐"]), "Jamie Oliver": ("person", ["杰米·奥利弗", "奥利弗"]),
    "Trader Joe's": ("brand", ["乔氏超市", "缺德舅"]), "Whole Foods": ("brand", ["全食超市", "全食"]), "Chipotle": ("brand", ["墨式烧烤", "Chipotle"]),
    "Dunkin'": ("brand", ["唐恩都乐", "Dunkin"]), "Patagonia": ("brand", ["巴塔哥尼亚"]), "Lululemon": ("brand", ["露露乐蒙", "Lululemon", "lululemon"]),
}


def pinyin_name(z):
    p = lazy_pinyin(z)
    if len(z) in (2, 3):
        return p[0].capitalize() + " " + "".join(p[1:]).capitalize()
    return "".join(p).capitalize()


def bucket(zo, eo, src):
    if src == "people.tsv":
        return "person"
    if src == "brands.tsv":
        return "brand"
    if src in ("geo-city", "geo-region", "cldr"):
        return "city"
    return "place"


def main():
    rnd = random.Random(20261223)
    # 从构建源取各类有代表性的专名（不全取：每类挑常用的）
    sys.argv = ["build.py", "0"]
    import importlib.util
    lex = json.loads(pn.ASSET.read_text(encoding="utf-8"))["entries"]
    P = pn.shared()
    src_of = {}
    for name in ("people.tsv", "brands.tsv", "landmarks.tsv"):
        for line in (ROOT / "tests/bench/proper_names/src" / name).read_text(encoding="utf-8").splitlines():
            if line and not line.startswith("#"):
                f = line.split("\t")
                src_of.setdefault(f[0], name)
    zh_items, en_items = [], []
    geo_cities_cn = [e for e in lex if any(z.endswith("市") for z in e[2]) and re.fullmatch(r"[A-Z][a-z']+( [A-Z][a-z']+)*", e[1])][:120]
    for e in lex:
        zo, eo, zf, ef = e
        if not zf:
            continue
        z0 = zf[0]
        b = bucket(zo, eo, src_of.get(z0, ""))
        if src_of.get(z0) or e in geo_cities_cn:
            zh_items.append((z0, b if src_of.get(z0) else "city", [pn.strip_the(eo)] + [pn.strip_the(x.lstrip("^")) for x in ef], False))
    for e in lex:
        zo, eo, zf, ef = e
        ef2 = [x.lstrip("^") for x in ef]
        if not ef2:
            continue
        b = bucket(zo, eo, src_of.get(zf[0] if zf else "", "")) if zf and src_of.get(zf[0]) else None
        if b is None:
            continue
        en_items.append((eo, b, [zo] + zf + [zo.replace("·", "")] + ([zo.split("·")[-1]] if "·" in zo else []), False))
    cities_en = ["Beijing", "Shanghai", "Xi'an", "Chongqing", "Chengdu", "Hangzhou", "Harbin", "Urumqi", "Hohhot", "Xiamen", "Guilin", "Lhasa",
                 "Inner Mongolia", "Shaanxi", "Shanxi", "Hong Kong", "Macau", "Tibet", "Sydney", "Melbourne", "London", "Paris", "Tokyo", "Seoul",
                 "Bangkok", "Hanoi", "Vientiane", "Singapore", "Los Angeles", "San Francisco", "Chicago", "Seattle", "Toronto", "Vancouver",
                 "Berlin", "Munich", "Rome", "Milan", "Barcelona", "Madrid", "Amsterdam", "Dubai", "Istanbul", "Cairo", "Moscow", "Rio de Janeiro"]
    for c in cities_en:
        hs = P.hits_en(c)
        if hs:
            z = hs[0][2]
            en_items.append((c, "city", [z, z.rstrip("市省")], False))
    for z, (b, ok) in ZH_HELD.items():
        if P.hits_zh(z):   # 词表外的专名里含有词表写法（稻城亚丁里的“亚丁”）：照样测，正好看会不会误换
            print("词表外专名含词表写法：", z, P.hits_zh(z))
        zh_items.append((z, b, ok, True))
    for e, (b, ok) in EN_HELD.items():
        en_items.append((e, b, ok, True))
    rnd.shuffle(zh_items)
    rnd.shuffle(en_items)
    out_zh, out_en = [], []
    n = 0
    for z, b, ok, held in zh_items[:700] + [x for x in zh_items[700:] if x[3]]:
        for t in rnd.sample(ZH_T[b], 2 if held else 1):
            n += 1
            okl = list(dict.fromkeys([x for x in ok if x] + ([pinyin_name(z)] if b in ("person", "city") and re.fullmatch(r"[一-鿿]{2,4}", z) else [])))
            out_zh.append({"id": f"names-zh-en-{n:04d}", "scene": "names-" + b + ("-held" if held else ""), "src_lang": "zh", "tgt_lang": "en",
                           "src": t.replace("{X}", z), "ref": [ZH_REF[t].replace("{X}", ok[0])], "must": [okl], "must_not": []})
    n = 0
    for e, b, ok, held in en_items[:700] + [x for x in en_items[700:] if x[3]]:
        for t in rnd.sample(EN_T[b], 2 if held else 1):
            n += 1
            okl = list(dict.fromkeys(x for x in ok if x))
            src = t.replace("{X}", e)
            src = src[0].upper() + src[1:]
            out_en.append({"id": f"names-en-zh-{n:04d}", "scene": "names-" + b + ("-held" if held else ""), "src_lang": "en", "tgt_lang": "zh",
                           "src": src, "ref": [EN_REF[t].replace("{X}", ok[0])], "must": [okl], "must_not": []})
    for d, rows in (("zh-en", out_zh), ("en-zh", out_en)):
        p = ROOT / "tests/mt_big/gen" / d / "normal-names.jsonl"
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
        print(d, len(rows), "句 →", p.relative_to(ROOT))


main()
