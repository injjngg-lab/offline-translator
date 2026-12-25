"""专名词表（D-006E，用户 12-23“可以做个专有名词词表，结合小模型”“词表规模别太小”）。
从 src/ 下的原料生成 app/src/main/assets/lexicon/proper_names.json（App: mt/ProperNames.kt；对照 tests/bench/proper_names.py）：
- src/people.tsv、brands.tsv、landmarks.tsv：手写（名人、品牌机构、名胜机场车站）
- tests/kaggle/vnx/add_landmarks.py 的 ZH/EN 表（名胜）
- CLDR 国家和地区名（babel）
- src/geo.tsv：GeoNames 城市、一级行政区、名胜山水（extract_geonames.py 生成）
先到先得：同一写法只归第一条（手写 > 名胜表 > 国家 > 城市 > 行政区 > GeoNames 名胜）。
一个写法对应几种不同译法（Georgia＝格鲁吉亚/佐治亚州）→ 这个写法不查（交回原来的路子）。
和普通词撞车的：中文看结巴词典的词性和词频（不是地名人名机构名、又常用 → 中文一侧不查）；
英文看 wordfreq 前 5 万常用词（全是常用词的写法 → 只在句中且大写时才算，Nice、Reading、the White House）。
用法：python3 tests/bench/proper_names/build.py 版本号
"""
import ast
import json
import re
import sys
import unicodedata
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import proper_names as pn   # noqa: E402  词形切分规则和 App 一致

MINOR = {"the", "of", "and", "de", "la", "le", "du", "des", "del", "da", "di", "von", "van", "der", "on", "upon", "at", "in", "a", "an", "&"}
ZH_OK_TAGS = {"ns", "nr", "nrt", "nrfg", "nz", "nt"}
# 中文一侧不查的写法（常用词、太泛、和别的意思撞车）。结巴词典查不出来的补在这里
ZH_STOP = {"秀英", "桂英", "建国", "建华", "国强", "志强", "海燕", "红梅", "丽华", "秀兰", "玉兰", "桂兰", "淑华", "金凤", "春梅", "永康", "海峰",
           "海伦", "安东", "哈罗", "贝拉", "卡利", "塞尔", "兰斯", "图尔", "巴斯", "高境", "马雷", "中国", "东方", "大同", "开封", "长治", "安康", "和平", "平安", "永安", "太平", "吉安", "长寿", "新华", "光明", "民主", "自由",
           "胜利", "团结", "红旗", "前进", "向阳", "东风", "复兴", "新城", "南方", "北方", "西方", "中央", "金山", "银川市区", "白城",
           "江南", "江北", "河西", "河东", "山南", "山北", "海口", "宜宾馆", "通化", "辽阳", "阳光", "海宁", "长乐", "普洱", "龙井",
           "铁岭", "丹东", "中山", "鞍山", "泰安", "延安", "淮南", "济宁", "德阳", "佛山", "黄山", "西湖", "文山", "保山", "乐山",
           "眉山", "白山", "马鞍山", "神农架", "三亚", "台州", "大连", "东营", "日照", "平顶山", "唐山", "华山", "泰山"}
# 上面这些里真是地名、又很少当普通词用的放回来（ZH_STOP 只为挡结巴把它标成普通词的）
ZH_STOP -= {"中山", "鞍山", "泰安", "延安", "淮南", "济宁", "德阳", "佛山", "黄山", "西湖", "文山", "保山", "乐山", "眉山", "白山",
            "马鞍山", "神农架", "三亚", "台州", "大连", "东营", "日照", "平顶山", "唐山", "华山", "泰山", "海口", "通化", "辽阳", "铁岭",
            "丹东", "海宁", "长乐", "普洱", "江南", "银川市区", "宜宾馆", "白城"}
# 结巴把这些地名标成普通词，但它们几乎只当地名用：放回来
ZH_PLACE_OK = {"孝感", "恩施", "大连", "保定", "烟台", "海口", "合肥", "平壤", "马里", "约旦", "银川", "加纳", "商丘", "也门", "海地", "酒泉",
               "河源", "包头", "宝鸡", "遵义", "本州", "信阳", "名古屋", "利马", "自贡"}
# 拼音对不上但英文是通行写法的中国地名
CN_PINYIN_EXC = {"陕西": "shaanxi", "内蒙古": "innermongolia", "香港": "hongkong", "澳门": "macau", "西藏": "tibet", "乌鲁木齐": "urumqi",
                 "呼和浩特": "hohhot", "哈尔滨": "harbin", "拉萨": "lhasa", "喀什": "kashgar", "日喀则": "shigatse", "海拉尔": "hailar"}
CN_EN_FIX = {"Ürümqi": "Urumqi", "Xi’an": "Xi'an", "Lhasa": "Lhasa", "Hohhot": "Hohhot", "Inner Mongolia": "Inner Mongolia"}
COUNTRY_FIX = {"US": ("美国", "the United States", ["United States", "USA", "U.S.", "America", "United States of America"]),
               "GB": ("英国", "the UK", ["UK", "United Kingdom", "Britain", "Great Britain"]),
               "CN": ("中国", "China", ["China", "PRC"]),
               "HK": ("香港", "Hong Kong", ["Hong Kong"]), "MO": ("澳门", "Macau", ["Macau", "Macao"]), "TW": ("台湾", "Taiwan", ["Taiwan"]),
               "KR": ("韩国", "South Korea", ["South Korea", "Korea"]), "KP": ("朝鲜", "North Korea", ["North Korea"]),
               "MM": ("缅甸", "Myanmar", ["Myanmar", "Burma"]), "CD": ("刚果（金）", "the DR Congo", ["DR Congo", "Democratic Republic of the Congo"]),
               "CG": ("刚果（布）", "the Republic of the Congo", ["Republic of the Congo"]), "CI": ("科特迪瓦", "Côte d'Ivoire", ["Ivory Coast", "Côte d'Ivoire"]),
               "CZ": ("捷克", "the Czech Republic", ["Czech Republic", "Czechia"]), "NL": ("荷兰", "the Netherlands", ["Netherlands", "Holland"]),
               "PH": ("菲律宾", "the Philippines", ["Philippines"]), "AE": ("阿联酋", "the UAE", ["UAE", "United Arab Emirates"]),
               "VA": ("梵蒂冈", "the Vatican", ["Vatican"]), "PS": ("巴勒斯坦", "Palestine", ["Palestine"]), "TR": ("土耳其", "Turkey", ["Turkey", "Türkiye"])}
COUNTRY_ZH_ALIAS = {"US": ["美利坚", "美利坚合众国"], "GB": ["大不列颠", "英伦"], "KR": ["南韩"], "KP": ["北韩"], "AE": ["阿拉伯联合酋长国"],
                    "TH": ["泰国"], "VN": ["越南"], "LA": ["老挝", "寮国"], "DE": ["德意志"], "AU": ["澳洲"], "NZ": ["新西兰", "纽西兰"],
                    "SG": ["新加坡", "星加坡"], "MY": ["大马"], "RU": ["俄国", "俄罗斯联邦"]}


def clean_zh(z):
    z = re.sub(r"[（(][^）)]*[）)]", "", z).strip()
    return z if re.fullmatch(r"[一-鿿·・〇0-9A-Za-z]+", z) else ""


def pinyin_ok(z, e):
    from pypinyin import lazy_pinyin
    base = re.sub(r"(市|省|县|区|自治州|自治县|特别行政区|自治区|地区|盟)$", "", z)
    want = re.sub(r"[^a-z]", "", strip_acc(e).lower())
    wants = {want, re.sub(r"(shi|sheng|xian|municipality|province|autonomousregion|prefecture|city|district)$", "", want)}
    if CN_PINYIN_EXC.get(base) in wants:
        return True
    got = "".join(lazy_pinyin(base)).replace("ü", "v")
    return got in wants or got.replace("v", "u") in wants


def strip_acc(s):
    return "".join(c for c in unicodedata.normalize("NFD", s) if unicodedata.category(c) != "Mn")


def main():
    ver = int(sys.argv[1])
    from wordfreq import top_n_list
    common = set(top_n_list("en", 50000))
    jieba = {}
    for line in (HERE / "src/zh_common.txt").read_text(encoding="utf-8").splitlines():
        if line.startswith("#"):
            continue
        w, f, t = line.split(" ")
        jieba[w] = (int(f), t)

    entries = []   # [zh 译法, en 译法, [中文写法], [英文写法], 来源]

    def add(zh_out, en_out, zh_forms, en_forms, src, en_match=True, pop=0, cc=""):
        zh_out, en_out = zh_out.strip(), en_out.strip()
        if not zh_out or not en_out:
            return
        entries.append([zh_out, en_out, [z for z in dict.fromkeys(zh_forms) if z], [e for e in dict.fromkeys(en_forms) if e] if en_match else [], src, pop, cc])

    def tsv(name):
        for line in (HERE / "src" / name).read_text(encoding="utf-8").splitlines():
            if not line.strip() or line.startswith("#"):
                continue
            f = line.split("\t")
            if f[0] == "-":   # 反向条目：中文一侧不查，只作英→中译法
                add(f[-1], f[1].lstrip("!"), [], [x for x in f[1:-1] if not x.startswith("!")], name)
                continue
            en = f[1:]
            add(f[0], en[0].lstrip("!"), [f[0]], [x for x in en if not x.startswith("!")], name)

    tsv("people.tsv")
    tsv("brands.tsv")
    s = (ROOT / "tests/kaggle/vnx/add_landmarks.py").read_text(encoding="utf-8")
    for nm in ("ZH", "EN"):
        d = ast.literal_eval(re.search(nm + r"\s*=\s*(\{.*?\n\})", s, re.S).group(1))
        for a, b in d.items():
            if nm == "ZH":
                add(a, b, [a], [b], "add_landmarks")
            else:
                add(b, a, [b], [a], "add_landmarks")
    tsv("landmarks.tsv")

    from babel import Locale
    zh_t, en_t = Locale.parse("zh_Hans").territories, Locale.parse("en").territories
    for k in sorted(en_t):
        if not (len(k) == 2 and k.isalpha()) or k not in zh_t or k in ("EU", "EZ", "UN", "QO", "XA", "XB", "ZZ"):
            continue
        if k in COUNTRY_FIX:
            z, e, ens = COUNTRY_FIX[k]
        else:
            z, e = clean_zh(zh_t[k]), re.sub(r"\s*\(.*\)", "", en_t[k]).replace("’", "'")
            ens = [e, strip_acc(e)]
        add(z, e, [z] + COUNTRY_ZH_ALIAS.get(k, []), ens, "cldr")

    for line in (HERE / "src/geo.tsv").read_text(encoding="utf-8").splitlines():
        if line.startswith("#"):
            continue
        kind, cc, fco, n, pop, z, e, name, asc = line.split("\t")
        z = clean_zh(z)
        if len(z) < 2:
            continue
        if cc == "CN" and kind == "city" and fco == "PPLA3" and int(pop) < 500000:   # 区县以下的小地方（秀英、城中）：名字常和人名、普通词撞
            continue
        if cc == "CN" and kind == "nature":   # 地名库给的英文是拼音加类名（Weizhou Dao）：换成通行说法
            e = re.sub(r"^(.*) Dao$", r"\1 Island", e)
            e = re.sub(r"^(.*) Hu$", r"\1 Lake", e)
        e = e.replace("’", "'")
        if cc == "CN":
            e = CN_EN_FIX.get(e, strip_acc(e))
            if kind in ("city", "region") and not pinyin_ok(z, e):   # GeoNames 中国小地方的中文名常标错（青年→Linqing、园林→Qianjiang）
                continue
        e2 = re.sub(r"\s+(Province|Municipality|Prefecture|Shi|Sheng|Autonomous Region|Special Administrative Region)$", "", e)
        e2 = re.sub(r"-(fu|ken|to)$", "", e2)
        zf = [z]
        z = re.sub(r"(广域|特别|特别自治)市$", "", z) if cc == "KR" else z
        for suf in ("市", "省") if cc == "CN" else ("州", "县", "都", "府", "省", "市"):
            if z.endswith(suf) and len(z) - 1 >= (2 if cc == "CN" or suf == "市" else 3):
                zf.append(z[:-1])
        zout = zf[-1] if kind in ("city", "region") else z   # 广州市 → 广州
        ens = [e2, e, strip_acc(e2), name.replace("’", "'"), asc]
        # GeoNames 的名胜、山水：中文写法质量没人核过 → 只用于中→英，英文一侧不查（大写专名照旧交混元）
        add(zout, e2, zf, [x for x in ens if x], "geo-" + kind, en_match=kind in ("city", "region"), pop=int(pop), cc=cc)

    # 写法 → 条目；同一写法不同译法 = 歧义，不查
    zh_map, en_map = {}, {}
    def pinyin_cn(i):
        return entries[i][6] == "CN"

    def rival(i, j, side="en"):
        """条目 j 和先到的条目 i 抢同一写法时，算不算真歧义：同为 GeoNames 城市且人口不到 5 倍差距才算；其他情况先到的赢"""
        a, b = entries[i], entries[j]
        if a[4] == "geo-city" and b[4] == "geo-city":
            return b[5] * 5 > a[5]
        if side == "en" and a[4] == "cldr" and b[4] == "geo-region":   # Georgia：国家和美国州（中文两边写法不同，中文一侧不算）
            return True
        return False

    for i, (zo, eo, zf, ef, src, _, _) in enumerate(entries):
        for z in zf:
            zh_map.setdefault(z, []).append(i)
        for e in ef:
            k = pn.en_key(e)
            if k:
                en_map.setdefault(k, []).append(i)
    used_zh, used_en = set(), set()
    out, stats = [], {"zh_stop": 0, "zh_amb": 0, "en_amb": 0}
    drop_log = []
    import lexicon_removed
    removed = lexicon_removed.forms("proper_names")   # D-009W 交叉评审删掉的写法
    removed_en = {pn.en_key(f) for l, f in removed if l == "en"} - {None, ""}
    for i, (zo, eo, zf, ef, src, _, _) in enumerate(entries):
        zs, es = [], []
        for z in zf:
            if z in used_zh:
                continue
            if ("zh", z.lower()) in removed:
                drop_log.append(("zh-removed", z, eo))
                continue
            if any(entries[j][1].lower() != eo.lower() and rival(i, j, "zh") for j in zh_map[z] if j != i):
                stats["zh_amb"] += 1
                drop_log.append(("zh-amb", z, eo))
                continue
            used_zh.add(z)
            if len(z) < 2 or z in ZH_STOP:
                stats["zh_stop"] += 1
                drop_log.append(("zh", z, eo))
                continue
            f, t = jieba.get(z, (0, ""))
            if not src.endswith(".tsv") and src != "add_landmarks" and z not in ZH_PLACE_OK and f >= 50 and t not in ZH_OK_TAGS:
                stats["zh_stop"] += 1
                drop_log.append(("zh", z, eo, f, t))
                continue
            # 外国小城市的两字音译名多半也是人名（海伦、安东、贝拉、兰斯）：人口不到 100 万的不认中文
            if src in ("geo-city", "geo-region") and len(z) <= 2 and entries[i][5] < 1000000 and not pinyin_cn(i):
                stats["zh_stop"] += 1
                drop_log.append(("zh-short", z, eo))
                continue
            zs.append(z)
        for e in ef:
            k = pn.en_key(e)
            if not k or k in used_en:
                continue
            if ("en", e.lower()) in removed or k in removed_en:
                drop_log.append(("en-removed", e, zo))
                continue
            used_en.add(k)
            riv = [entries[j][0] for j in en_map[k] if j != i and entries[j][0] != zo and rival(i, j)]
            if riv:
                stats["en_amb"] += 1
                drop_log.append(("en-amb", e, zo, riv[:3]))
                continue
            toks = k.split(" ")
            content = [t for t in toks if t not in MINOR]
            cap = all(t in common for t in content) if content else True
            # 小地方的名字是常用词/常见人名（Mary、Tyler、Pool、the Valley）：英文一侧不认
            if cap and src.startswith("geo-") and entries[i][5] < 1000000:
                drop_log.append(("en-common", e, zo))
                continue
            es.append(("^" if cap else "") + e)
        if src.startswith("geo-") and zf and zf[0] not in zs and not any(z in zs for z in zf):
            continue
        if zs or es:
            out.append([zo, eo, zs, es])
    data = {"_comment": "专名词表（D-006E）：tests/bench/proper_names/build.py 生成，别手改。每条 [中文译法, 英文译法, [中文写法], [英文写法]]；"
                        "英文写法前有 ^ = 只在句中且大写时算（和普通词撞车）。App: mt/ProperNames.kt；对照 tests/bench/proper_names.py。"
                        "地名部分来自 GeoNames（CC BY 4.0）、国家名来自 CLDR。",
            "format": 1, "version": ver, "entries": out}
    # 快模型不用词表也译得对的名字，按方向（D-009W 逐个实测，tests/lexicon_ab/run.py known）：认得但不换
    kn = json.loads((HERE.parent / "lexicon_known.json").read_text(encoding="utf-8"))
    data["known"] = {d: [i for i, e in enumerate(out) if e[k] and e[k][0].lstrip("^") in set_] for d, k, set_ in (("zh-en", 2, set(kn.get("zh-en", []))), ("en-zh", 3, set(kn.get("en-zh", []))))}
    (ROOT / "app/src/main/assets/lexicon/proper_names.json").write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    (HERE / "dropped.txt").write_text("\n".join("\t".join(map(str, d)) for d in drop_log) + "\n", encoding="utf-8")
    nz = sum(len(e[2]) for e in out)
    ne = sum(len(e[3]) for e in out)
    print(f"版本 {ver}：{len(out)} 条，中文写法 {nz}，英文写法 {ne}（其中只认大写 {sum(1 for e in out for x in e[3] if x[0] == '^')}）", stats)


main()
