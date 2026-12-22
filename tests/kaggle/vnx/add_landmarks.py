"""快速翻译第二版（vnxadult-r2）训练语料：补地名/景点句（D-023，用户 12-22 真机截图“故宫→Forb Palace”，RW13）。

成人微调第一版把中国名胜翻坏（故宫→Forb City、天坛→the Tianjin；英→中 Summer Palace→颯城），
原因之一是训练语料里几乎没有专有名词。这里用人工核对过的地名对照表套几种日常句式，中→英、英→中两个方向都出。

句式故意避开评测用的“我们明天去X玩吧 / Let's visit X tomorrow”（/tmp 地名评测句），免得训练和评测同句。
地名英文以官方/通行译名为准（混元 1.8B 输出里错的已改：大三巴、宽窄巷子、太平山顶等）。

用法：python3 add_landmarks.py train.jsonl.gz   （原地追加，已有 cat=landmark 的行先去掉再加，可重复跑）
"""
import gzip
import json
import sys

# 中文名 → 英文（带冠词的写上 the）
ZH = {
    "故宫": "the Forbidden City", "紫禁城": "the Forbidden City", "天坛": "the Temple of Heaven", "天坛公园": "Temple of Heaven Park",
    "颐和园": "the Summer Palace", "长城": "the Great Wall", "八达岭长城": "the Badaling Great Wall", "兵马俑": "the Terracotta Army",
    "布达拉宫": "the Potala Palace", "圆明园": "the Old Summer Palace", "天安门": "Tiananmen", "天安门广场": "Tiananmen Square",
    "西湖": "West Lake", "黄山": "Mount Huangshan", "泰山": "Mount Tai", "华山": "Mount Hua", "峨眉山": "Mount Emei",
    "九寨沟": "Jiuzhaigou", "张家界": "Zhangjiajie", "桂林": "Guilin", "漓江": "the Li River", "鼓浪屿": "Gulangyu Island",
    "外滩": "the Bund", "东方明珠": "the Oriental Pearl Tower", "豫园": "Yu Garden", "南京路": "Nanjing Road",
    "夫子庙": "the Confucius Temple", "中山陵": "the Sun Yat-sen Mausoleum", "秦淮河": "the Qinhuai River",
    "乐山大佛": "the Leshan Giant Buddha", "都江堰": "Dujiangyan", "宽窄巷子": "Kuanzhai Alley", "洪崖洞": "Hongyadong",
    "武侯祠": "Wuhou Shrine", "大雁塔": "the Giant Wild Goose Pagoda", "回民街": "the Muslim Quarter", "少林寺": "the Shaolin Temple",
    "龙门石窟": "the Longmen Grottoes", "莫高窟": "the Mogao Caves", "西双版纳": "Xishuangbanna", "丽江古城": "the Old Town of Lijiang",
    "大理": "Dali", "洱海": "Erhai Lake", "玉龙雪山": "Jade Dragon Snow Mountain", "拙政园": "the Humble Administrator's Garden",
    "寒山寺": "Hanshan Temple", "周庄": "Zhouzhuang", "乌镇": "Wuzhen", "雍和宫": "the Lama Temple", "什刹海": "Shichahai",
    "南锣鼓巷": "Nanluoguxiang", "王府井": "Wangfujing", "三里屯": "Sanlitun", "798艺术区": "the 798 Art District",
    "鸟巢": "the Bird's Nest", "水立方": "the Water Cube", "明十三陵": "the Ming Tombs", "北海公园": "Beihai Park",
    "景山公园": "Jingshan Park", "香山": "the Fragrant Hills", "维多利亚港": "Victoria Harbour", "太平山顶": "Victoria Peak",
    "迪士尼": "Disneyland", "澳门塔": "the Macau Tower", "大三巴": "the Ruins of St. Paul's", "日月潭": "Sun Moon Lake",
    "阿里山": "Alishan", "台北101": "Taipei 101",
}
# 外国地名：英文 → 中文
EN = {
    "the Statue of Liberty": "自由女神像", "Central Park": "中央公园", "the Golden Gate Bridge": "金门大桥", "Times Square": "时代广场",
    "the Eiffel Tower": "埃菲尔铁塔", "the Louvre": "卢浮宫", "Big Ben": "大本钟", "the Sydney Opera House": "悉尼歌剧院",
    "Buckingham Palace": "白金汉宫", "the Grand Canyon": "大峡谷", "Niagara Falls": "尼亚加拉大瀑布", "Yellowstone": "黄石公园",
    "the Empire State Building": "帝国大厦", "Hollywood": "好莱坞", "the Colosseum": "罗马斗兽场", "Angkor Wat": "吴哥窟",
    "Mount Fuji": "富士山", "the Taj Mahal": "泰姬陵", "Bondi Beach": "邦迪海滩", "the Great Barrier Reef": "大堡礁",
    "the Smithsonian": "史密森尼博物馆",
}
# (中文句式, 英文句式)；{z} 中文名，{e} 英文名
TPL = [
    ("我想去{z}看看。", "I'd like to go see {e}."),
    ("{z}离这里远吗？", "Is {e} far from here?"),
    ("去{z}坐几号线？", "Which subway line goes to {e}?"),
    ("{z}几点关门？", "What time does {e} close?"),
    ("昨天我们去了{z}，人特别多。", "We went to {e} yesterday, and it was packed."),
]


def cap(s):
    return s[0].upper() + s[1:]


def rows():
    out = []
    pairs = [(z, e) for z, e in ZH.items()] + [(z, e) for e, z in EN.items()]
    for z, e in pairs:
        for zt, et in TPL:
            zs = zt.format(z=z)
            es = et.format(e=e)
            if et.startswith("{e}"):
                es = cap(es)
            out.append({"src": zs, "tgt": es, "s": "zh", "t": "en", "cat": "landmark", "dlg": "", "from_": "template-checked", "split": "train"})
            out.append({"src": es, "tgt": zs, "s": "en", "t": "zh", "cat": "landmark", "dlg": "", "from_": "template-checked", "split": "train"})
    return out


def main():
    p = sys.argv[1]
    old = [json.loads(l) for l in gzip.open(p, "rt", encoding="utf-8") if l.strip()]
    keep = [r for r in old if r.get("cat") != "landmark"]
    new = rows()
    with gzip.open(p, "wt", encoding="utf-8") as f:
        for r in keep + new:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    print(f"原 {len(old)} 行，去掉旧地名 {len(old) - len(keep)}，加地名句 {len(new)} → {len(keep) + len(new)} 行")


if __name__ == "__main__":
    main()
