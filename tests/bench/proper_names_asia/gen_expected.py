"""生成 app/src/test/resources/proper_names_asia_expected.json：越泰老日韩↔中专名词表对照实现（tests/bench/proper_names_asia.py）
逐句的结果，ProperNamesAsiaTest 拿 App 的 ProperNamesAsia.kt 逐句核对（G-mirror）。改了词表、匹配规则或测试句后重跑：
  python3 tests/bench/proper_names_asia/gen_expected.py
"""
import json
import random
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import proper_names_asia as pna   # noqa: E402

# 边界例句：每条规则至少一句（中文音译字、韩语助词和撞车写法、日语片假名/汉字边界、越南语整词和大写、泰老空格）
EDGE = [
    ("zh", "vi", "我明天去河内，然后去胡志明市。"), ("zh", "th", "我想去曼谷和清迈玩。"), ("zh", "lo", "我想去琅勃拉邦和万象。"),
    ("zh", "ja", "我在东京住了三年，去过大阪。"), ("zh", "ko", "首尔比釜山冷。"), ("zh", "vi", "阿曼达和加西亚是朋友。"),
    ("zh", "ja", "你觉得索尼埃是因此才找你的吗？"), ("zh", "vi", "会死很多德国人。"), ("zh", "th", "即将到达万象站，请下车。"),
    ("zh", "ko", "我去法国、中国、罗马和莫斯科，还有威尔士和苏格兰。"), ("zh", "vi", "我吃了一个汉堡。"),
    ("ko", "zh", "서울에서 부산까지 얼마나 걸려요?"), ("ko", "zh", "패들로 엉덩이 세 대만. 세게 말고."), ("ko", "zh", "와 어제 진짜 홍콩 갔다 왔어"),
    ("ko", "zh", "대만에 가 봤어요?"), ("ko", "zh", "'다니엘'이란 이름이었어요."), ("ko", "zh", "이란은 중동에 있어요."), ("ko", "zh", "마시자, 고양이야."),
    ("ja", "zh", "パリパリのクッキーを食べた。パリに行きたい。"), ("ja", "zh", "東京都に住んでいる。東京に行く。"), ("ja", "zh", "商品の開封はご遠慮ください。"),
    ("vi", "zh", "Tôi muốn đi Hà Nội và Đà Nẵng."), ("vi", "zh", "Hà Nội, Sài Gòn, hà nội."), ("vi", "zh", "Bình An đến rồi. Tôi bình an."),
    ("th", "zh", "ฉันอยากไปเชียงใหม่ กับ กรุงเทพ ฯ"), ("th", "zh", "ฉันอยากไป เชียง ใหม่"), ("th", "zh", "ภาษาอังกฤษยากไหม"),
    ("lo", "zh", "ຂ້ອຍຢາກໄປຫຼວງພະບາງ ແລະ ວຽງຈັນ"), ("lo", "zh", "ໃສ່ບິກີນີຢູ່ຫ້ອງນອນ"), ("lo", "zh", "ໃຊ້ແຜງໂຊລາ ນ້ອຍໆ"),
    ("zh", "en", "我去北京。"), ("vi", "th", "Hà Nội"),
]

# 占位符换回（泰/老挝/日/中文去两边空格、韩语助词按收音改、占位符丢了 → null）
FIX = [
    ("เพื่อนของฉันเพิ่งกลับมาจาก Z1 เมื่อเดือนที่แล้ว", [("Z1", "มอนทรีออล")], "th"),
    ("저는 어렸을 때 Z1을 정말 좋아했어요. Z2로 가요. Z2이다", [("Z1", "시네이드 오코너"), ("Z2", "서울")], "ko"),
    ("Z1은 Z2과 가까워요. Z1으로 가요", [("Z1", "부산"), ("Z2", "도쿄")], "ko"),
    ("明天我们去 Z1 吧，Z10 不变", [("Z1", "岘港")], "zh"), ("去吧", [("Z1", "岘港")], "zh"),
    ("Ngày mai chúng ta đi Z1 và Z2 nhé.", [("Z1", "Hà Nội"), ("Z2", "Đà Nẵng")], "vi"),
    ("昨日 Z1 に行った。Wi-Fi Z1", [("Z1", "東京")], "ja"), ("ຂ້ອຍຢາກໄປ Z1", [("Z1", "ວຽງຈັນ")], "lo"),
]
PARTIAL = [("明天我们去Z", [("Z1", "岘港")]), ("明天我们去Z1", [("Z1", "岘港")]), ("Z1和Z2", [("Z1", "河内"), ("Z2", "岘港")]), ("明天去Z1吧，Z", [("Z1", "岘港")])]


def main():
    rnd = random.Random(11)
    P = pna.shared()
    sents = list(EDGE)
    for d in ("zh-vi", "zh-th", "zh-lo", "zh-ja", "zh-ko", "vi-zh", "th-zh", "lo-zh", "ja-zh", "ko-zh"):
        s, t = d.split("-")
        pool = []
        for p in [ROOT / "tests/mt_big/subs" / f"{d}.normal.jsonl", ROOT / "tests/mt_big/subs" / f"{d}.adult.jsonl"] + sorted((ROOT / "tests/mt_big/gen" / d).glob("*.jsonl")):
            if p.is_file():
                pool += [json.loads(l)["src"] for l in p.read_text(encoding="utf-8").splitlines() if l.strip()]
        hit = [x for x in pool if P.hits(x, s)]
        miss = [x for x in pool if x not in set(hit)]
        sents += [(s, t, x) for x in rnd.sample(hit, min(150, len(hit)))]
        sents += [(s, t, x) for x in rnd.sample(miss, min(50, len(miss)))]
    cases = []
    for s, t, x in sents:
        m, ins = P.mix(x, s, t)
        mp, pins = P.mix_ph(x, s, t)
        cases.append({"src": s, "tgt": t, "text": x, "mixed": m, "inserted": [list(p) for p in ins], "ph": mp, "ph_ins": [list(p) for p in pins]})
    fixes = [{"out": o, "ins": [list(p) for p in ins], "tgt": t, "fixed": pna.fix_output(o, ins, t)} for o, ins, t in FIX]
    partial = [{"part": p_, "ins": [list(x) for x in ins], "fixed": pna.fix_partial(p_, ins)} for p_, ins in PARTIAL]
    out = {"version": P.version, "cases": cases, "fix": fixes, "partial": partial}
    p = ROOT / "app/src/test/resources/proper_names_asia_expected.json"
    p.write_text(json.dumps(out, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
    print(len(cases), "句 →", p.relative_to(ROOT))


main()
