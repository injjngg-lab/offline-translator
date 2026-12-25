"""越/泰/老挝/日/韩 ↔ 中 专名词表（D-007N）：src/ 原料 → app/src/main/assets/lexicon/proper_names_asia.json
（App: mt/ProperNamesAsia.kt 待接；对照 tests/bench/proper_names_asia.py）。做法和英语线 tests/bench/proper_names/build.py 一致：
- 原料：src/wikidata.tsv（extract.py 从维基数据 / ParaNames 抽，CC0）+ src/manual.tsv（手写补充、改正，优先）。
- 先到先得：手写 > 知名度高的 > 知名度低的；同一写法对应不同中文译法（或反过来）= 歧义，这个写法不查。
- 和普通词撞车：
  中文：结巴词典常用词（src/zh_common.txt，和英语线同一份）+ 维基词典中文普通词 → 中文一侧不查；
  日/韩/泰/老挝：写法是维基词典里的普通词（不是专名）→ 这一侧不查；
  越南语：写法是普通词（Hồng、Bình An）→ 加 ^，只在原文大写且不在句首时算。
  撞车词表只存和候选写法同形的那部分：src/stop-<语言>.txt（gen_stop.py 生成，来源维基词典 kaikki.org 导出，CC BY-SA）。
- 太短的不收：中/日/韩 至少 2 个字，泰/老挝 至少 3 个字母，越南语至少 2 个音节（单音节名字几乎都和普通词撞）。
用法：python3 tests/bench/proper_names_asia/build.py 版本号
"""
import json
import re
import sys
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
LS = ["vi", "th", "lo", "ja", "ko"]
ZH_OK_TAGS = {"ns", "nr", "nrt", "nrfg", "nz", "nt"}
# 前缀/后缀：多收一个去掉它的写法（ประเทศไทย → ไทย、临沧市 → 临沧、臨滄市 → 臨滄）
TH_PRE = ("ประเทศ", "จังหวัด", "เมือง", "อำเภอ", "เกาะ")
LO_PRE = ("ປະເທດ", "ແຂວງ", "ເມືອງ", "ນະຄອນ")
VI_PRE = ("Thành phố ", "Tỉnh ", "Quận ", "Huyện ")
ZH_SUF = ("市", "省", "县", "府")
JA_SUF = ("市", "県", "府", "都")
KO_SUF = ("특별시", "광역시", "시", "도", "군")


def load_set(p):
    return {l.strip().lower() for l in p.read_text(encoding="utf-8").splitlines() if l.strip() and not l.startswith("#")} if p.exists() else set()


def variants(lang, label, kind):
    """一个名字的写法：[原写法, 去前后缀的写法…]；第一个是输出译法"""
    out = []
    for part in re.split(r"\|" if "|" in label else (r"/" if lang == "ko" else r"\x00"), label):
        part = part.strip()
        if not part:
            continue
        out.append(part)
        if kind in ("地", "名胜"):
            if lang == "th":
                out += [part[len(p):] for p in TH_PRE if part.startswith(p) and len(part) - len(p) >= 3]
            elif lang == "lo":
                out += [part[len(p):] for p in LO_PRE if part.startswith(p) and len(part) - len(p) >= 3]
            elif lang == "vi":
                out += [part[len(p):] for p in VI_PRE if part.startswith(p)]
            elif lang == "ja":
                out += [part[:-1] for s in JA_SUF if part.endswith(s) and len(part) >= 3]
            elif lang == "ko":
                out += [part[:-len(s)] for s in KO_SUF if part.endswith(s) and len(part) - len(s) >= 2][:1]
            elif lang == "zh":
                out += [part[:-1] for s in ZH_SUF if part.endswith(s) and len(part) >= 3]
    return list(dict.fromkeys(out))


def out_name(lang, label, kind):
    if "|" in label:
        return label.split("|")[0].strip()
    """译法：泰/老挝的国名去掉“国家”前缀（ประเทศญี่ปุ่น → ญี่ปุ่น），中文去掉“市”（临沧市 → 临沧）；其余用原写法"""
    v = variants(lang, label, kind)
    if lang in ("th", "lo") and len(v) > 1 and (label.startswith("ประเทศ") or label.startswith("ປະເທດ")):
        return v[1]
    if lang == "zh" and kind == "地" and len(v) > 1:
        return v[1]
    if lang == "vi" and kind in ("地", "名胜") and len(v) > 1:
        return v[1]   # Thành phố New York → New York
    if lang == "ko":   # 부산광역시 → 부산、제주특별자치도 → 제주도（口语都不带行政级别）
        m = re.match(r"^(.+?)(광역시|특별시|특별자치시)$", v[0])
        if m and kind == "地":
            return m.group(1)
        m = re.match(r"^(.+?)특별자치도$", v[0])
        return m.group(1) + "도" if m and kind == "地" else v[0]
    if lang == "ja" and kind == "地":   # 釜山広域市 → 釜山、開城特別市 → 開城
        m = re.match(r"^(.+?)(広域市|特別市)$", label.strip())
        if m:
            return m.group(1)
    return label.strip()


def too_short(lang, f):
    if lang == "vi":
        return len(f.split()) < 2
    if lang in ("th", "lo"):
        return len(re.sub(r"\s+", "", f)) < 3
    return len(f) < 2


KANJI = re.compile(r"[\u4e00-\u9fff]")


# 译法末尾的行政级别字 → 中文以这些字结尾就算带了级别（苏州 的“州”不是级别，蘇州市 照样去掉“市”）
ADMIN = {("ja", "市"): "市", ("ja", "県"): "县省府州", ("ja", "府"): "府省", ("ja", "都"): "都", ("ko", "시"): "市", ("ko", "도"): "道省府州岛", ("ko", "군"): "郡县"}

KNOWN = HERE.parent / "lexicon_known.json"   # 快模型不用词表也译得对的名字（tests/lexicon_ab/run.py known 逐个实测，known 子命令 merge 汇总）


def popular(kind, score, names):
    """用户 12-23：冷门专名砍掉（约砍一半）。知名度=维基站点数；外国小地方站点数虚高，所以地名门槛最高，
    日文写法带汉字的（中日韩本地地名）放宽。"""
    if kind == "人":
        return score >= 90
    if kind == "地":
        return score >= 120 or (score >= 60 and bool(KANJI.search(names.get("ja", ""))))
    return score >= 60


FREQ_SCORE = 250   # 词频很高的写法（src/freq-*.txt），条目知名度低于它就不查
SURNAMES = set("金李朴崔郑姜赵尹张林韩吴申徐权黄安宋柳洪全高文孙梁裴白曹许南沈卢河郭成车朱禹具任罗辛闵陈周刘王杨吕胡何马谢董苏叶程袁邓冯蔡潘杜戴夏钟汪田方石姚谭廖邹熊陆郝孔邵孟龙万段雷钱汤尹易常武乔贺赖龚严秦")
SEP = re.compile(r"[\s·・\-]")
KATA = re.compile(r"^[\u30a0-\u30ffー・]+$")
HIRA = re.compile(r"^[\u3040-\u309fー]+$")
HANGUL = re.compile(r"^[\uac00-\ud7a3]+$")


def zh_split_common(f, jieba):
    """中文写法能不能整个切成 ≥2 个常用普通词（我们可以 = 我们+可以 → 机构名“我们可以”不查）"""
    n = len(f)
    best = [None] * (n + 1)
    best[0] = 0
    for i in range(n):
        if best[i] is None:
            continue
        for j in range(i + 2, min(n, i + 4) + 1):
            w = f[i:j]
            fr, tag = jieba.get(w, (0, ""))
            if len(w) >= 2 and fr >= 50 and tag not in ZH_OK_TAGS and (best[j] is None or best[j] > best[i] + 1):
                best[j] = best[i] + 1
    return best[n] is not None and best[n] >= 2


def bad_form(l, f, e, jieba):
    """人名、短名字的额外规则（返回挡掉的原因，空 = 不挡）"""
    kind, score = e["kind"], e["score"]
    names = e["forms"]
    ja0 = (names.get("ja") or [""])[0]
    ja_core = re.sub(r"(郡|州|県|市|島|川|山|湖|区|村|町)$", "", ja0.replace(" ", ""))
    foreign = bool(ja_core) and bool(KATA.match(ja_core))   # 日文（去掉郡/州/市这类后缀）是纯片假名 = 外国（非汉字圈）的名字
    if l == "zh" and "·" not in f and kind in ("人", "机构") and "・" in ja0 and " " in (names.get("ko") or [""])[0]:
        return "只有名没有姓"   # 有点大→Little Big、詹姆斯→詹姆斯·麦卡特尼
    if l == "zh" and kind in ("地", "名胜") and e["src"] != "cldr" and ((foreign and score < (400 if len(f) <= 2 else 150)) or (len(f) <= 2 and score < 120)):
        return "外国小地方或两字小地名"   # 吉尔伯特、金斯、图尔、一关、福生
    if kind == "人":
        if l == "zh" and "·" not in f and foreign and not (len(f) <= 3 and f[0] in SURNAMES):
            return "外国人只有名"   # 保罗、彼得、爱丽丝；金钟国（韩国人，日文也是片假名）照收
        if l == "zh" and "·" not in f:
            # 中文名没有间隔号、但日文名带・且韩文名带空格 → 中文只是名字的一部分（詹姆斯→詹姆斯·麦卡特尼）
            ja, ko = (names.get("ja") or [""])[0], (names.get("ko") or [""])[0]
            if "・" in ja and " " in ko:
                return "只有名没有姓"
            if len(f) <= 2 and score < 100:
                return "两字人名"
        if l in ("vi", "th", "lo") and not SEP.search(f.strip()):
            return "单个词的人名"
        if l == "ja" and (HIRA.match(f) or (KATA.match(f) and "・" not in f)):
            return "单个词的人名"
        if l == "ko" and HANGUL.match(f) and len(f) < 3:
            return "两字人名"
    if l in ("ja", "ko", "th") and foreign and kind in ("地", "名胜") and not SEP.search(f) and len(f) <= 5 and score < 300 and e["src"] != "cldr":
        return "外国小地方短名"   # ベニー、코니、แบร์รี：外国小地名常和人名同形
    if l == "ko" and HANGUL.match(f) and len(f) <= 2 and score < 150:
        return "两字短名"
    if l == "ja" and ((KATA.match(f) and len(f) <= 2) or (HIRA.match(f) and len(f) <= 4)):
        return "短假名"
    if l == "zh" and len(f) <= 2 and kind in ("地", "名胜") and score < 200 and KATA.match((names.get("ja") or [""])[0] or "x"):
        return "外国小地方两字名"   # 塔克、赫尔、图尔：日文是片假名 = 外国音译名，两个字又常和人名、词撞
    if l == "zh" and len(f) <= 4 and kind in ("机构", "品牌", "人") and zh_split_common(f, jieba):
        return "普通词组合"
    if l in ("th", "lo") and len(re.sub(r"\s+", "", f)) < 4 and score < 150:
        return "太短"
    return ""


def main():
    ver = int(sys.argv[1])
    jieba = {}
    for line in (HERE.parent / "proper_names_asia/src/zh_common.txt").read_text(encoding="utf-8").splitlines():
        if line.startswith("#"):
            continue
        w, f, t = line.split(" ")
        jieba[w] = (int(f), t)
    stop = {l: load_set(HERE / f"src/stop-{l}.txt") for l in ["zh"] + LS}
    freq = {l: load_set(HERE / f"src/freq-{l}.txt") for l in ["zh"] + LS}
    hard = {l: load_set(HERE / f"src/freq-hard-{l}.txt") for l in ["zh"] + LS}
    manual_stop = {l: set() for l in ["zh"] + LS}   # 人工挡表对手写条目派生出的写法（去前缀后的短写法）也生效
    for line in (HERE / "src/stop-manual.tsv").read_text(encoding="utf-8").splitlines():
        if line.strip() and not line.startswith("#"):
            l, w = line.split("\t")
            hard[l].add(w.strip().lower())
            manual_stop[l].add(w.strip().lower())
    allow = set()
    for line in (HERE / "src/allow.tsv").read_text(encoding="utf-8").splitlines():
        if line.strip() and not line.startswith("#"):
            l, w = line.split("\t")
            stop[l].discard(w.strip().lower())
            freq[l].discard(w.strip().lower())
            hard[l].discard(w.strip().lower())
            allow.add(w.strip().lower())
    zh_fix = dict(l.split("\t") for l in (HERE / "src/zh_out_fix.tsv").read_text(encoding="utf-8").splitlines() if l.strip() and not l.startswith("#"))

    raw = []   # (来源, 类型, 知名度, {语言: 名字})
    man = HERE / "src/manual.tsv"
    if man.exists():
        for line in man.read_text(encoding="utf-8").splitlines():
            if not line.strip() or line.startswith("#"):
                continue
            f = line.split("\t")
            raw.append(("manual", f[0], 10 ** 6, dict(zip(["zh"] + LS, (f[1:] + [""] * 6)[:6]))))   # 一格里多个写法用 | 隔开，第一个是译法
    # 国家和地区名：CLDR（Unicode 通用区域数据，babel 带的；各语言的通行叫法，比维基数据的正式全称好）
    from babel import Locale
    loc = {l: Locale.parse({"zh": "zh_Hans"}.get(l, l)).territories for l in ["zh"] + LS}
    for k in sorted(loc["zh"]):
        if len(k) == 2 and k.isalpha() and k not in ("EU", "EZ", "UN", "QO", "XA", "XB", "ZZ"):
            raw.append(("cldr", "地", 10 ** 5, {l: re.sub(r"\s*[（(].*?[）)]", "", loc[l].get(k, "")) for l in ["zh"] + LS}))
    for line in (HERE / "src/wikidata.tsv").read_text(encoding="utf-8").splitlines():
        if line.startswith("#"):
            continue
        f = line.split("\t")
        names = dict(zip(["zh"] + LS, (x.replace("\u200b", "").strip() for x in f[3:9])))
        for l in ("th", "lo"):   # 泰/老挝栏里抄来的拉丁字母原名不收
            if re.search(r"[A-Za-z]", names.get(l, "")):
                names[l] = ""
        if popular(f[1], int(f[2]), names):
            raw.append((f[0], f[1], int(f[2]), names))

    # 写法 -> [(条目号, 译法键)]，用来判歧义
    entries = []
    form_owner = defaultdict(list)
    for src, kind, score, names in raw:
        zh = names.get("zh", "").strip()
        if not zh:
            continue
        e = {"src": src, "kind": kind, "score": score, "out": {}, "forms": {}}
        e["out"]["zh"] = zh_fix.get(zh) or out_name("zh", zh, kind)
        e["forms"]["zh"] = variants("zh", zh, kind)
        for l in LS:
            if names.get(l, "").strip():
                e["out"][l] = out_name(l, names[l], kind)
                v = variants(l, names[l], kind)
                # D-009W：中文没带行政级别，译法也不带（苏州→蘇州市、万象→ແຂວງວຽງຈັນ 万象省、普吉→จังหวัดภูเก็ต 普吉府 都会让整句意思走样）
                if kind == "地" and len(v) > 1 and "|" not in names[l] and e["out"][l] == names[l].strip() \
                        and e["out"]["zh"][-1] not in ADMIN.get((l, names[l].strip()[-1:]), "市省县州府道郡区") \
                        and not (l == "ko" and names.get("ja", " ")[-1:] not in tuple("市県府都省郡道州区")):   # 보르도（波尔多）、올랜도（奥兰多）的 도 不是“道”
                    e["out"][l] = v[1]
                e["forms"][l] = variants(l, names[l], kind)
                if l == "ko" and kind == "地" and names.get("ja", " ")[-1:] not in tuple("市県府都省郡道州区"):
                    e["forms"][l] = e["forms"][l][:1] if "/" not in names[l] and "|" not in names[l] else e["forms"][l]
        if len(e["out"]) < 2:
            continue
        i = len(entries)
        entries.append(e)
        for l, fs in e["forms"].items():
            for f in fs:
                k = re.sub(r"\s+", "", f.lower()) if l in ("th", "lo") else f.lower()
                form_owner[(l, k)].append(i)

    stats = defaultdict(int)
    drop = []
    used = set()
    sys.path.insert(0, str(HERE.parent))
    import lexicon_removed
    removed = {(l, re.sub(r"\s+", "", f) if l in ("th", "lo") else f) for l, f in lexicon_removed.forms("proper_names_asia")}   # D-009W 交叉评审删掉的写法
    out = []
    for i, e in enumerate(entries):
        rec = {}
        for l, fs in e["forms"].items():
            keep = []
            for f in fs:
                k = re.sub(r"\s+", "", f.lower()) if l in ("th", "lo") else f.lower()
                if (l, k) in used:
                    continue
                used.add((l, k))
                if (l, k) in removed:
                    stats[f"{l}-交叉评审删"] += 1
                    drop.append((l, f, "交叉评审删"))
                    continue
                # 歧义：同一写法别的条目给的译法不同，且对方知名度不比这条低 5 倍以上 → 不查
                other = "zh" if l != "zh" else None
                rivals = [j for j in form_owner[(l, k)] if j != i]

                def tgt_of(j):
                    return entries[j]["out"].get("zh") if l != "zh" else tuple(sorted(entries[j]["out"].items()))
                amb = [j for j in rivals if tgt_of(j) != tgt_of(i) and entries[j]["score"] * 3 > e["score"] and e["src"] != "manual"]
                if amb:
                    stats[f"{l}-歧义"] += 1
                    drop.append((l, f, "歧义", entries[amb[0]]["out"].get("zh", "")))
                    continue
                why = bad_form(l, f, e, jieba)
                if why and e["src"] not in ("manual", "cldr") and k not in allow:
                    stats[f"{l}-{why}"] += 1
                    drop.append((l, f, why))
                    continue
                if too_short(l, f):
                    stats[f"{l}-太短"] += 1
                    drop.append((l, f, "太短"))
                    continue
                if ((k in hard[l] and e["src"] != "manual") or k in manual_stop[l]) and k not in allow:
                    stats[f"{l}-人工挡/极常见"] += 1
                    drop.append((l, f, "人工挡/极常见"))
                    continue
                if e["src"] != "manual":
                    if l == "zh":
                        fr, tag = jieba.get(f, (0, ""))
                        # 国名、很有名的地方（法国、中国、罗马）维基词典也收作词条，不能当普通词挡
                        famous = e["src"] == "cldr" or e["score"] >= 300
                        if (k in stop["zh"] and not famous) or (fr >= 50 and tag not in ZH_OK_TAGS):
                            stats["zh-普通词"] += 1
                            drop.append((l, f, "普通词"))
                            continue
                    elif l == "vi":
                        if k in stop["vi"]:
                            f = "^" + f
                            stats["vi-只认大写"] += 1
                    elif k in stop[l] or (k in freq[l] and e["score"] < FREQ_SCORE and e["src"] != "cldr") or (k in hard[l] and (e["src"] != "cldr" or l == "th")):
                        stats[f"{l}-普通词"] += 1
                        drop.append((l, f, "普通词"))
                        continue
                keep.append(f)
            if keep:
                rec[l] = [e["out"][l], keep]
            elif l in e["out"]:
                rec[l] = [e["out"][l], []]   # 这一侧不查，但仍可作为译法（中文写法被认出后换成它）
        if sum(1 for v in rec.values() if v[1]) and len(rec) >= 2 and rec.get("zh"):
            out.append(rec)
    kn = json.loads(KNOWN.read_text(encoding="utf-8"))
    known = {}
    for l in LS:
        for s, t in (("zh", l), (l, "zh")):
            ks = set(kn.get(f"{s}-{t}", []))
            known[f"{s}-{t}"] = [i for i, r in enumerate(out) if t in r and r.get(s, [0, []])[1] and r[s][1][0].lstrip("^") in ks]
    known = {d: v for d, v in known.items() if v}
    data = {"_comment": "越/泰/老挝/日/韩↔中 专名词表（D-007N）：tests/bench/proper_names_asia/build.py 生成，别手改。"
                        "每条 {语言: [译法, [写法…]]}，写法前有 ^ = 只在原文大写且不在句首时算。名字来自维基数据（Wikidata，CC0）/ ParaNames；"
                        "撞车词来自维基词典（kaikki.org）和结巴词典。对照 tests/bench/proper_names_asia.py。",
            "format": 1, "version": ver, "langs": ["zh"] + LS, "entries": out,
            "_known": "known = 各方向快模型不用词表也译得对的条目号（D-009W 逐个实测）：占位符做法不换它们（换了反而丢语境）",
            "known": known}
    (ROOT / "app/src/main/assets/lexicon/proper_names_asia.json").write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    (HERE / "dropped.txt").write_text("\n".join("\t".join(map(str, d)) for d in drop) + "\n", encoding="utf-8")
    cnt = {l: sum(len(e[l][1]) for e in out if l in e) for l in ["zh"] + LS}
    pairs = {l: sum(1 for e in out if l in e and "zh" in e and (e[l][1] or e["zh"][1])) for l in LS}
    print(f"版本 {ver}：{len(out)} 条；可查写法 {cnt}；能用于 中↔该语言 的条目 {pairs}", dict(stats))


main()
