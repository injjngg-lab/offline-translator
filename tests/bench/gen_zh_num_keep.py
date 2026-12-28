"""生成 app/src/main/assets/asr/zh_num_keep.txt：中文数字统一成阿拉伯数字时不许动的说法（R87）。
来源：各词表里“照规则会被改到”的中文词条（人名地名、新词、菜名）+ 下面的成语/固定说法。
改了词表或想加固定说法就重跑：python3 tests/bench/gen_zh_num_keep.py，再跑 gen_zh_numbers_expected.py。
"""
import glob
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import zh_numbers  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "app/src/main/assets/asr/zh_num_keep.txt")
IDIOMS = """五十岚 五十嵐 五十铃 五十步笑百步 十万八千里 三百六十行 九九八十一 三十而立 四十不惑 五十知天命 十二分 一百个不 一百个放心 一万个不
七十二变 三十六计 十八般武艺 十三太保 十三香 十八禁 双十一 双十二 一千零一夜 二十四史 二十四孝 二十四节气 十二生肖 十二星座
十八层地狱 十八罗汉 十三陵 十三行 十六国 五代十国 三十六行 七十二行 八千里路 三千世界 三千宠爱 弱水三千 一笑千金 一诺千金
九十九朵 三K党 二十一世纪 十九世纪 二十世纪 十八世纪 十七世纪 十六世纪 十五世纪""".split()
LEX = ["proper_names.json", "proper_names_asia.json", "new_words.json", "menu_terms.json", "scene_terms.json", "adult_lexicon.json"]
HAN = re.compile(r"^[\u3400-\u9fff·]{2,12}$")   # 只收纯汉字的短词条（人名地名、词），句子和解释不收
PURE = re.compile("^[" + zh_numbers._DIG + "十百千万]+" + zh_numbers._UNITS + "?$")   # “八折”“一小时”这种本来就该改的不收


def walk(o, acc):
    if isinstance(o, str):
        for w in re.split(r"[|｜/、，,；;（）()\s]+", o):
            if HAN.match(w) and not PURE.match(w) and zh_numbers._normalize(w) != w:
                acc.add(w)
    elif isinstance(o, dict):
        for k, v in o.items():
            walk(k, acc)
            walk(v, acc)
    elif isinstance(o, list):
        for v in o:
            walk(v, acc)


def main():
    acc = set(IDIOMS)
    for name in LEX:
        for f in glob.glob(os.path.join(ROOT, "app/src/main/assets/lexicon", name)):
            walk(json.load(open(f, encoding="utf-8")), acc)
    # 世纪、年代照常理也可以写数字，这里按“21世纪”统一：不保留
    acc = {w for w in acc if not w.endswith("世纪")}
    ws = sorted(acc, key=lambda w: (-len(w), w))
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write("# 中文数字统一成阿拉伯数字时整词保留的说法（gen_zh_num_keep.py 生成，别手改）\n" + "\n".join(ws) + "\n")
    print(len(ws), "条 →", os.path.relpath(OUT, ROOT))


if __name__ == "__main__":
    main()
