"""生成 App 单测 NumberSpokenTest 的期望值：tests/bench/number_spoken.py（Python 对照）怎么写，App 的 NumberSpoken.kt 就必须逐字一样（G-mirror）。
用法：python3 tests/bench/gen_number_spoken_expected.py  → app/src/test/resources/number_spoken_expected.json"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from number_sentences import number_sentences  # noqa: E402
from number_spoken import verbalize  # noqa: E402

EXTRA = {
    "en": ["Meet at 9:05 pm.", "It is 75% done, in 1999 and since 2023.", "the 12th, 21st and 30th", "Call 555-0134 now.",
           "That is 1,250 dollars.", "No numbers here.", "Model X5 costs 3.50 each.", "In 2005 I paid 2005 dollars."],
    "zh": ["电量还剩57%，买了iPhone 15和5G套餐，OK吗", "总共459.1元。", "车牌是京A12345。", "没有数字。", "折扣 12.5％"],
    "ja": ["300円 8000円 10000円 120000円", "7月14日の9時45分に会いましょう。", "1時10分", "2024年生まれです。", "数字なし。", "１２３円"],
    "ko": ["10000원 11000원", "표 20장 주세요. 21명", "6월 10일 12시 30분에 만나요.", "기차는 9:25에 출발", "숫자 없음."],
    "vi": ["Tổng cộng 1.250.000 đồng ạ.", "Cháu sốt 38.5 độ, 38,5 độ.", "Tàu chạy lúc 9:05.", "Hẹn gặp ngày 28/3 lúc 10:30.", "Không có số."],
    "th": ["ขอน้ำ 2 ขวด", "ทำงานทุกวัน", "ราคา 1,250 บาท 12% ๓๒ บาท", "โทร 02-123-4567", "ไม่มีตัวเลข", "ปี 2567 ราคา 1000001 บาท"],
    "lo": ["ໜຶ່ງຄົນ ແລະ ນ້ຳ", "ເບີໂທຂອງຂ້ອຍແມ່ນ 0954 751 131. ປະຕູ A18.", "ລາຄາ 20000 ກີບ, 150000 ກີບ", "ແອດ WeChat ຂ້ອຍໄດ້ບໍ? ມີ WiFi ແລະ ATM ຢູ່ Check out.", "ຖ້ຽວບິນ QV917, ປະຕູ Arc de Triomphe, OK.", "ບໍ່ມີຕົວເລກ", "໑໒໓ ກີບ"],
    "ar": ["١٢٣"],
}

LONG = "99999999999999.5 88888888888888% 777777777777777"   # 超长数字逐位念，App 不能因溢出出错
cases = []
for lang in ("en", "zh", "ja", "ko", "vi", "th", "lo"):
    for text in number_sentences(lang, 48, seed=20261228) + EXTRA[lang] + [LONG]:
        cases.append({"lang": lang, "text": text, "spoken": verbalize(text, lang)})
for text in EXTRA["ar"]:
    cases.append({"lang": "ar", "text": text, "spoken": verbalize(text, "ar")})

out = HERE.parents[1] / "app/src/test/resources/number_spoken_expected.json"
out.write_text(json.dumps(cases, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
print(f"{len(cases)} 条 → {out.relative_to(HERE.parents[1])}")
