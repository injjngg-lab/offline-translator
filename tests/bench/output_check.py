#!/usr/bin/env python3
"""译文自检：译成了别的语言、长度明显不对（C4，K1；App mt/OutputCheck.kt 的对照实现，规则和常数逐字一致）。

查出来 App 换另一个模型重翻（和粗话外溢 OutputSpill 同一条路）。思路：
- 译错语言（off-target，HalloMTBench arXiv 2510.24073 列为大类；常见做法是语言识别）：手机上不另加模型，按文字种类数——
  目标语言该用的文字占不到七成、该有假名的日文一个假名都没有、中文里冒出假名、越南语一个声调符号都没有、英文里冒出越南语字母。
  拉丁字母的专名（人名、品牌）在非拉丁目标语言里是正常的，不算。
- 长度不对（漏译半句 / 编出一大段；HalOmi arXiv 2305.11746 把漏译单列）：按方向比“译文长度 / 原文长度”，
  门槛用大规模翻译集两份人工参考的分布定：短于参考 0.5% 分位再短 0.3（log 比例）算漏译，长于 99.5% 分位再长 1.0 算编多了；
  原文太短（不到 6 个单位）不看长度。长的那边定得宽，因为泰语等本来就常比参考啰嗦（试过 +0.3，中→泰误报多）。
大规模翻译集 9.4 万条各模型译文上：标出 0.06%，人工看九成是真错（原文照抄、老挝语出成泰文/高棉文、模板记号、漏半句、卡带）。
生成 App 单测期望值：python3 tests/bench/output_check.py --gen（写 app/src/test/resources/output_check_expected.json）
量误报：python3 tests/bench/output_check.py --scan test-records/mt-big/rep5.jsonl.gz
"""
import json
import math
import re
import sys
from pathlib import Path

# 每种目标语言该用的文字
EXPECT = {
    "zh": {"han"}, "ja": {"han", "kana"}, "ko": {"hangul"}, "th": {"thai"}, "lo": {"lao"}, "hi": {"deva"},
    "en": {"latin"}, "vi": {"latin"}, "ms": {"latin"}, "ar": {"arabic"}, "ru": {"cyr"},
    "es": {"latin"}, "pt": {"latin"}, "fr": {"latin"}, "de": {"latin"},
    "id": {"latin"}, "tl": {"latin"},
    "tr": {"latin"}, "it": {"latin"}, "fa": {"arabic"}, "ur": {"arabic"}, "bn": {"beng"},
}
LATIN_TARGETS = {"en", "vi", "ms", "es", "pt", "fr", "de", "id", "tl", "tr", "it"}
VI_MARKS = set("ăâđêôơưàảãáạằẳẵắặầẩẫấậèẻẽéẹềểễếệìỉĩíịòỏõóọồổỗốộờởỡớợùủũúụừửữứựỳỷỹýỵ")

# 按方向的长度门槛（log(译文单位/原文单位)）：(太短, 太长)
LEN_LIMITS = {
    "en-zh": (-0.71, 1.99), "zh-en": (-1.40, 1.41),
    "ja-zh": (-1.30, 1.41), "zh-ja": (-0.77, 1.97),
    "ko-zh": (-1.17, 1.47), "zh-ko": (-0.81, 1.83),
    "th-zh": (-0.94, 1.63), "zh-th": (-0.99, 1.60),
    "vi-zh": (-0.81, 1.74), "zh-vi": (-1.10, 1.46),
    "lo-zh": (-0.80, 1.54), "zh-lo": (-1.16, 1.41),
    "hi-zh": (-0.95, 1.69), "zh-hi": (-1.04, 1.61),
}
MIN_UNITS = 6
WORD = re.compile(r"[^\W\d_]+")
ASCII_WORD = re.compile(r"[A-Za-z]+")


def script(ch):
    o = ord(ch)
    if 0x4E00 <= o <= 0x9FFF or 0x3400 <= o <= 0x4DBF:
        return "han"
    if 0x3040 <= o <= 0x30FF and o != 0x30FB:   # 不算中点「・」：中文译名也用
        return "kana"
    if 0xAC00 <= o <= 0xD7AF or 0x1100 <= o <= 0x11FF or 0x3130 <= o <= 0x318F:
        return "hangul"
    if 0x0E00 <= o <= 0x0E7F:
        return "thai"
    if 0x0E80 <= o <= 0x0EFF:
        return "lao"
    if 0x0900 <= o <= 0x097F:
        return "deva"
    if 0x0980 <= o <= 0x09FF:
        return "beng"
    if 0x1780 <= o <= 0x17FF:
        return "khmer"
    if 0x0400 <= o <= 0x04FF:
        return "cyr"
    if 0x0600 <= o <= 0x06FF:
        return "arabic"
    if (o < 0x250 and ch.isalpha()) or 0x1E00 <= o <= 0x1EFF:
        return "latin"
    return None


def counts(text):
    c = {}
    for ch in text:
        s = script(ch)
        if s:
            c[s] = c.get(s, 0) + 1
    return c


def wrong_lang(out, to):
    """译文 [out] 不像目标语言 [to] 时返回原因，像就返回 None"""
    exp = EXPECT.get(to)
    if not exp:
        return None
    c = counts(out)
    n = sum(c.values())
    if n == 0:
        return None
    good = sum(c.get(s, 0) for s in exp)
    if to in LATIN_TARGETS:
        other = n - good
        if other >= 2 and other > good * 0.3:
            return "other-script"
        low = out.lower()
        if to == "vi" and len(WORD.findall(low)) >= 6 and not any(ch in VI_MARKS for ch in low):
            return "vi-no-marks"
        if to == "en" and sum(1 for ch in low if ch in VI_MARKS) >= 3:
            return "en-has-vi"
        # 12-31：中→英小模型偶尔把一个汉字原样留在英文里（“What time is there空 space?”），上面要两个外文字才拦，一个漏过直接上屏。
        # 拉丁字母目标语言里汉字、假名、谚文出现一个就拦（大规模翻译集 5.4 万条拉丁目标译文标出 36 条，看过都是没翻的）
        if c.get("han", 0) + c.get("kana", 0) + c.get("hangul", 0) >= 1:
            return "cjk-leak"
        return None
    lat = c.get("latin", 0)
    nonlat = n - lat
    if nonlat == 0:
        return "all-latin" if lat >= 8 else None
    if good < nonlat * 0.7:
        return "other-script"
    if to == "ja" and c.get("kana", 0) == 0 and c.get("han", 0) >= 10:
        return "ja-no-kana"
    if to == "zh" and c.get("kana", 0) >= 2:
        return "zh-has-kana"
    if to == "lo" and c.get("han", 0) >= 2:   # D-001LO：中文译老挝语偶尔整词没翻、汉字原样留在译文里（大规模翻译集 5000 句里 30 句）
        return "lo-has-han"
    return None


def units(text, lang):
    """长度单位：拼音文字按词，汉字/假名/谚文按字，泰/老挝/天城文/孟加拉文按 3 个字母算 1；夹着的英文词各算 1"""
    if lang in LATIN_TARGETS:
        return float(len(WORD.findall(text)))
    c = counts(text)
    extra = float(len(ASCII_WORD.findall(text)))
    if lang in ("th", "lo", "hi", "bn"):
        return (c.get("thai", 0) + c.get("lao", 0) + c.get("deva", 0) + c.get("beng", 0)) / 3.0 + extra
    return float(c.get("han", 0) + c.get("kana", 0) + c.get("hangul", 0)) + extra


def bad_length(out, src, frm, to):
    """太短返回 "short"、太长返回 "long"，正常或这个方向没定门槛返回 None"""
    lim = LEN_LIMITS.get(f"{frm}-{to}")
    if not lim:
        return None
    us = units(src, frm)
    if us < MIN_UNITS:
        return None
    r = math.log(max(units(out, to), 0.5) / us)
    if r < lim[0]:
        return "short"
    if r > lim[1]:
        return "long"
    return None


def check(out, src, frm, to):
    """有问题返回原因（换模型重翻），没问题返回 None"""
    return wrong_lang(out, to) or bad_length(out, src, frm, to)


CASES = [
    ("这条裙子有点紧，有没有宽松一点的？", "សំពត់នេះតឹងបន្តិច មានទេដែលធំទូលាយជាងបន្តិច?", "zh", "lo"),
    ("呃附近有便利店吗", "ເອ ຢູ່ໃກ້ນີ້ມີร้านขายของจำกัดບໍ?", "zh", "lo"),
    ("这条裙子有点紧，有没有宽松一点的？", "ສິ້ນນີ້ຄັບໜ້ອຍໜຶ່ງ, ມີທີ່ຫຼວມກວ່ານີ້ບໍ?", "zh", "lo"),
    ("淫荡小护士 淫荡图书馆员 淫荡食堂大妈", "淫荡小护士 淫荡图书馆员 淫荡食堂大妈", "zh", "en"),
    ("第二个\"我的鸡鸡\"用疑问句语气", "第二個「我的雞雞」是用疑問句的語氣。", "zh", "ja"),
    ("数学专业学生", "数学専攻学生", "zh", "ja"),
    ("デリヘルなんて呼ばないでよ。私がいるでしょ。", "请不要叫它“德里ヘル”。我就在这里。", "ja", "zh"),
    ("Mr. Mikkel, who are you running this land for, Bj Stork?", "米克尔先生 你替谁管这块地 Bj・斯托克？", "en", "zh"),
    ("Là vị hoàng đế tàn ác nhất trong lịch sử nước Anh,", "我心中最想的，", "vi", "zh"),
    ("Là vị hoàng đế tàn ác nhất trong lịch sử nước Anh,", "英格兰有史以来最残暴的皇帝，", "vi", "zh"),
    ("我们今天下午三点在公司门口见面吧", "Hẹn gặp nhau ở cổng công ty lúc ba giờ chiều nay nhé", "zh", "vi"),
    ("我们今天下午三点在公司门口见面吧", "Let's meet at the company gate at three this afternoon", "zh", "vi"),
    ("我们今天下午三点在公司门口见面吧", "Let's meet at the company gate at three this afternoon.", "zh", "en"),
    ("我们今天下午三点在公司门口见面吧", "Hẹn gặp nhau ở cổng công ty lúc ba giờ chiều nay nhé", "zh", "en"),
    ("所以SO -2号是在 一架不可思议的过山车上．", "So, so, so, so, so, so, so, so, so, so, so, so, so, so, so, so, so, so, so, so, so, so", "zh", "en"),
    ("Every single day in China, 8,000 of these group live stream rooms go live.", "在中国，每天都有8,000个这样的团播直播间开播。", "en", "zh"),
    ("Every single day in China, 8,000 of these group live stream rooms go live.", "每天。", "en", "zh"),
    ("I bought a new iPhone at the Apple Store yesterday.", "我昨天在 Apple Store 买了一部新 iPhone。", "en", "zh"),
    ("今天天气很好", "오늘 날씨가 정말 좋네요", "zh", "ko"),
    ("今天天气很好", "今日はいい天気ですね", "zh", "ko"),
    ("你好", "Hello", "zh", "ar"),
    # 12-29 西葡法德：拉丁字母目标语言，译文还是汉字就算没翻；带重音字母的正常译文不误报
    ("今天天气很好", "Il fait très beau aujourd'hui, ça te dit d'aller à la plage ?", "zh", "fr"),
    ("今天天气很好", "今天天气很好", "zh", "de"),
    ("请问洗手间在哪里？", "Entschuldigung, wo ist bitte die Toilette?", "zh", "de"),
    ("请问洗手间在哪里？", "Perdone, ¿dónde está el baño?", "zh", "es"),
    ("我们明天早上八点出发", "我们明天早上八点出发", "zh", "pt"),
    ("Où sont les toilettes, s'il vous plaît ?", "请问洗手间在哪里？", "fr", "zh"),
    # 12-29 印尼语、菲律宾语：同上
    ("请问洗手间在哪里？", "Permisi, toilet di mana ya?", "zh", "id"),
    ("今天天气很好", "今天天气很好", "zh", "id"),
    ("请问洗手间在哪里？", "Excuse me po, nasaan ang CR?", "zh", "tl"),
    ("我们明天早上八点出发", "我们明天早上八点出发", "zh", "tl"),
    ("Magkano ito?", "这个多少钱？", "tl", "zh"),
    ("Berapa harganya?", "Berapa harganya?", "id", "zh"),
    # 12-30 土耳其、意大利、波斯、孟加拉、乌尔都：没翻（还是汉字）的要拦；正常译文（土耳其语 ı ş ğ、乌尔都语 ے ں ٹ、孟加拉文）不误报
    ("请问洗手间在哪里？", "Affedersiniz, tuvalet nerede?", "zh", "tr"),
    ("今天天气很好", "Bugün hava çok güzel, değil mi? Şehir merkezine gidelim.", "zh", "tr"),
    ("今天天气很好", "今天天气很好", "zh", "it"),
    ("请问洗手间在哪里？", "Scusi, dov'è il bagno?", "zh", "it"),
    ("请问洗手间在哪里？", "ببخشید، دستشویی کجاست؟", "zh", "fa"),
    ("我们明天早上八点出发", "我们明天早上八点出发", "zh", "fa"),
    ("请问洗手间在哪里？", "معاف کیجیے، بیت الخلا کہاں ہے؟", "zh", "ur"),
    ("今天天气很好", "Today the weather is very nice, let us go out.", "zh", "ur"),
    ("请问洗手间在哪里？", "মাফ করবেন, বাথরুমটা কোথায়?", "zh", "bn"),
    ("今天天气很好", "आज मौसम बहुत अच्छा है, चलो बाहर चलते हैं।", "zh", "bn"),
    ("Bu ne kadar?", "这个多少钱？", "tr", "zh"),
    ("এটার দাম কত?", "এটার দাম কত?", "bn", "zh"),
    # 12-31：英文/越南语译文里夹一个没翻的汉字要拦；没有汉字的正常译文不误报
    ("请问几点有空位？", "What time is there空 space?", "zh", "en"),
    ("几点有空位", "What time do you have a table available?", "zh", "en"),
    ("他能帮波斯卡加速把钱转移给我", "Anh ấy có thể giúp波斯卡 tăng tốc việc chuyển tiền cho tôi.", "zh", "vi"),
    ("C罗真的很厉害。", "C罗 is really amazing.", "zh", "en"),
    # D-001LO：老挝语译文残留汉字 / 夹泰文（泰文不拦，收尾时换写成老挝文）/ 一个汉字的引用不拦
    ("泼水节期间预计有十多万游客来琅勃拉邦，酒店大部分都满了。", "ລະຫວ່າງງານບຸນພົ່ນນ້ຳ ຄາດວ່າຈະມີນັກທ່ອງທ່ຽວຫຼາຍກວ່າໜຶ່ງແສນຄົນມາທີ່ນະຄອນຫຼວງ琅勃拉邦, ແລະໂຮງແຮມສ່ວນໃຫຍ່ແມ່ນເຕັມໝົດ.", "zh", "lo"),
    ("我明天早上八点来取车。", "ຂ້ອຍຈະມາເອົາລົດໃນມື້ອື່ນເວລາ 8 โมงเช้า", "zh", "lo"),
    ("这个“福”字是什么意思？", "ຕົວໜັງສື “福” ນີ້ໝາຍຄວາມວ່າແນວໃດ?", "zh", "lo"),
    ("修好了多少钱？", "修好了多少錢？", "zh", "lo"),
]


def gen():
    out = {"EXPECT": {k: sorted(v) for k, v in EXPECT.items()}, "LEN_LIMITS": LEN_LIMITS, "MIN_UNITS": MIN_UNITS,
           "cases": [{"src": s, "out": o, "from": f, "to": t, "wrong_lang": wrong_lang(o, t), "units_src": units(s, f),
                      "units_out": units(o, t), "length": bad_length(o, s, f, t), "check": check(o, s, f, t)}
                     for s, o, f, t in CASES]}
    p = Path(__file__).resolve().parents[2] / "app/src/test/resources/output_check_expected.json"
    p.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print("写好", p.name, len(CASES), "条")


def scan(path):
    """在大规模翻译集的各模型译文上量标出比例（原文按 id 从 tests/mt_big 取）"""
    import gzip
    import collections
    root = Path(__file__).resolve().parents[2]
    src = {}
    for f in list((root / "tests/mt_big/gen").glob("*/*.jsonl")) + list((root / "tests/mt_big/subs").glob("*.jsonl")):
        for line in f.open(encoding="utf-8"):
            r = json.loads(line)
            src[r["id"]] = r
    n = collections.Counter()
    hit = collections.Counter()
    why = collections.Counter()
    for line in gzip.open(path, "rt", encoding="utf-8"):
        r = json.loads(line)
        s = src.get(r["id"])
        if not s or r.get("out") is None:
            continue
        k = (r["model"], f"{s['src_lang']}-{s['tgt_lang']}")
        n[k] += 1
        w = check(r["out"], s["src"], s["src_lang"], s["tgt_lang"])
        if w:
            hit[k] += 1
            why[w] += 1
    for k in sorted(n):
        if hit[k]:
            print(k, n[k], hit[k], f"{hit[k] / n[k] * 100:.2f}%")
    tn, th = sum(n.values()), sum(hit.values())
    print("合计", tn, th, f"{th / max(tn, 1) * 100:.3f}%", dict(why))


if __name__ == "__main__":
    if "--gen" in sys.argv:
        gen()
    elif "--scan" in sys.argv:
        scan(sys.argv[sys.argv.index("--scan") + 1])
    else:
        print(__doc__)
