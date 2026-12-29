#!/usr/bin/env python3
"""生成 app/src/test/resources/lao_text_expected.json：老挝文写法统一（tests/speech_e2e/app_chain.py lo_norm）和
泰文换写老挝文（tests/bench/th2lo.py）的对照结果，LaoTextTest 拿 App 的 core/LaoText.kt 逐句核对（G-mirror）。
改了这两处规则后重跑：python3 tests/bench/gen_lao_text_expected.py
"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path[:0] = [str(HERE), str(ROOT / "tests/speech_e2e")]
from th2lo import th2lo  # noqa: E402
from app_chain import lo_norm  # noqa: E402

NORM = [
    "ສໍາຄັນ", "ນ້ໍາ", "ນໍ້າ", "ຊັ້ນຫນຶ່ງ", "ຫມູ່ ເພື່ອນ", "ຫລາຍ ຫຼາຍ", "ກິນເຂົ້າ ຫນ້ອຍຫນຶ່ງ ທໍາມະ", "ສຳຄັນ ໜຶ່ງ ໝູ່",
    "ແມ່ນ້ໍາຂອງ", "ປໍ້າສາກ", "ຂ້ອຍຢາກຈອງຫ້ອງ ສໍາລັບສອງຄົນ", "ບໍ່ ມີ ຫຍັງ", "hello 你好 123", "", "ทำ น้ำ", "ຫ ນ", "ບໍາລຸງ ຫນັງສື ຫມໍ",
]
TH = [
    "ຂ້ອຍຈະມາເອົາລົດໃນມື້ອື່ນເວລາ 8 โมงเช้า", "ຫืม, ນັກນວດຄົນນີ້ເຮັດໄດ້ດີຫຼາຍ", "ນ້ຳທີ່ໄຫຼອອກຈາກກ๊ອກນັ້ນເປັນສີເຫຼືອງ",
    "ເລີ່ມເຂົ້າເຮັດວຽກຕອນ 8 โมงเช้า, ก่อนอื่นจะมีการประชุมสั้นๆ ประมาณ 10 นาที", "เรียน", "เป็น", "ตัว", "ไม่", "หลังจาก ที่ กระจาย",
    "ทาน 1963 ๑๙", "ประเทศ", "พร้อม", "เพราะ", "เรา", "เกาะ", "เขา", "เข้าใจ", "เสาร์", "อาหาร", "ดารา", "ปรัชญา", "ฤดู",
    "ສະບາຍດີ", "hello 你好", "", "วันนี้อากาศดีมาก ไปเที่ยวกันไหม", "ราคาเท่าไหร่", "ขอบคุณครับ",
]


def lo_out(text):
    """老挝语译文收尾（App: LaoText.out）"""
    return lo_norm(th2lo(text)) if any("\u0e00" <= c <= "\u0e7f" for c in text) else text


def main():
    out = {
        "norm": [{"text": t, "out": lo_norm(t)} for t in NORM + TH],
        "th2lo": [{"text": t, "out": th2lo(t)} for t in TH + NORM],
        "out": [{"text": t, "out": lo_out(t)} for t in TH + NORM],
    }
    p = ROOT / "app/src/test/resources/lao_text_expected.json"
    p.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(sum(len(v) for v in out.values()), "条 →", p.relative_to(ROOT))


if __name__ == "__main__":
    main()
