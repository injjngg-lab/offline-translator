"""生成 app/src/test/resources/menu_terms_expected.json：菜名词表匹配的期望值（Kotlin MenuTermsMirrorTest 逐条比对，G-mirror）。
用例：旧测试集和盲测集菜单里的全部菜名、标题、分类、说明，加几条边界句。"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import menu_terms as MT  # noqa: E402

OUT = os.path.join(HERE, "..", "..", "app", "src", "test", "resources", "menu_terms_expected.json")
EXTRA = [("en", "Grilled cheese sandwich with fries"), ("en", "Cheeseboard"), ("en", "FISH AND CHIPS"),
         ("vi", "Pho bo tai"), ("vi", "Bạc xỉu đá, Quẩy"), ("zh", "杨枝甘露 大杯少冰"), ("th", "ข้าวผัดกะเพราหมูสับไข่ดาว"),
         ("hi", "बटर नान और दाल मखनी"), ("ms", "Teh Tarik Ais kurang manis"), ("ja", "唐揚げ定食 大盛り"),
         ("ko", "라볶이 1인분"), ("lo", "ຕຳໝາກຫຸ່ງ ແລະ ເຂົ້າໜຽວ"), ("en", ""), ("xx", "hello")]


def texts():
    for d in ("content", "content_blind"):
        for f in sorted(os.listdir(os.path.join(HERE, d))):
            if not f.endswith(".json"):
                continue
            lang = f[:-5]
            j = json.load(open(os.path.join(HERE, d, f), encoding="utf-8"))
            for m in j.get("menus", []):
                yield lang, m.get("title", "")
                for s in m.get("sections", []):
                    yield lang, s.get("name", "")
                    for it in s.get("items", []):
                        yield lang, it.get("name", "")
                        if it.get("desc"):
                            yield lang, it["desc"]
                for n in m.get("notes", []):
                    yield lang, n.get("text", "")
    yield from EXTRA


def main():
    cases = []
    for lang, t in texts():
        tgt = "en" if lang == "zh" else "zh"
        cases.append({"lang": lang, "tgt": tgt, "text": t, "terms": [list(x) for x in MT.lookup(t, lang, tgt)], "exact": MT.exact(t, lang, tgt)})
    pages = [[True, False, True, False, True, False], [True, True, False] + [False] * 20, [False] * 5, [True] * 3 + [False] * 17]
    texts_pages = [[], [], ["煎饼果子 7元 加火腿肠 +2元 鸡蛋灌饼 8元 手抓饼 6元", "肉夹馍 10元 豆浆 3元 油条 2元 茶叶蛋 2元"],
                   ["1 ชม. $300 / 2 ชม. $500", "1ชม. $300", "1 ชม. $500 / 1.5 ชม. $700", "1 ชม. $450 30 นาที $200"],
                   ["月租金 ¥2,400，押金 ¥4,800", "违约金 500元"], ["Rent $2,400 per month", "bond 4 weeks", "RM 12.50 dan Rp 15.000"]]
    mp = [{"prices": p, "texts": t, "out": MT.is_menu_page(p, t)} for p, t in zip(pages + [[False] * 5] * 2, texts_pages)]
    out = {"cases": cases, "menu_page": mp}
    json.dump(out, open(OUT, "w", encoding="utf-8"), ensure_ascii=False)
    print("写入", os.path.normpath(OUT), len(cases), "条，命中", sum(1 for c in cases if c["terms"]), "整块命中", sum(1 for c in cases if c["exact"]))


if __name__ == "__main__":
    main()
