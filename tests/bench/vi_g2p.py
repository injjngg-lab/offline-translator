#!/usr/bin/env python3
"""越南语朗读 VietTiny 的文字转读音：App 里 tts/ViG2p.kt 的对照实现（D-002R）。

读音转换就是模型仓库自带的 data/vi/g2p.py（Apache-2.0，只要 regex 和 onnxruntime），这里不抄一份，
直接从模型仓库目录加载它，把结果写成和 App 一样的形式，用来逐句核对 Kotlin 那份：

    python3 tests/bench/vi_g2p.py <VietTiny-TTS 仓库目录> <句子文件，一行一句> <输出文件> [生词读音表输出]
    python3 tests/bench/vi_g2p.py <VietTiny-TTS 仓库目录> --expected   # 重写单元测试/整机测试用的期望值

每行输出：写成词之后的样子 ## 各句读音符号（" | " 隔开）。
“生词读音表”是按字母猜读音的小模型（letters.onnx）对这批句子里每个生词给的结果（字母串\t读音），
电脑上核对 Kotlin 版时没有 onnxruntime，用它代替小模型。
"""
from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
EXPECTED = ROOT / "app/src/test/resources/vi_g2p_expected.json"   # 词典另存一份在同目录 vi_lexicon.txt.gz（只给单元测试用，不进安装包）
SAMPLES = [
    "Xin chào, rất vui được gặp bạn.",
    "Giá vé là 1.250.000 đồng, giảm 20%.",
    "Chuyến bay VN123 cất cánh lúc 14:30 ngày 25/12/2026.",
    "Số điện thoại của tôi là 0912 345 678.",
    "Tôi dùng iPhone và Wi-Fi ở khách sạn.",
    "TP. HCM cách Hà Nội khoảng 1.700 km.",
    "Học sinh lớp 5 học máy in 3D.",
    "I read the book yesterday. It costs $12.50.",
    "Nhiệt độ hôm nay là 32°C, độ ẩm 75%.",
    "Anh ấy cao 1m75, nặng 68kg.",
]


# 数字、日期、钟点、电话、单位、缩写、网址、英文句子等各种写法
EDGE = [
    "Giá 1.250.000đ, giảm 20% còn 1 triệu.",
    "Chuyến bay VN123 lúc 14:30 ngày 25/12/2026, cổng B12.",
    "SĐT: 0912 345 678 hoặc 028-3822-1234.",
    "Hôm nay 24/7, mai 15/8, tháng 3/2025.",
    "Email abc.def@gmail.com, web www.vnexpress.net/tin-tuc.",
    "TP. HCM, TP. Huế, Q. 1, P. 5, GS. TS. Nguyễn Văn A, Th.S Lan, BS. Hùng v.v.",
    "Thế kỷ XXI, chương IV, vua Lê Thánh Tông đời thứ II.",
    "Nhiệt độ 32°C, 5km/h, 3m2, 2 m³, 1m75, 68kg, 500ml, 2h30, 7g15 phút.",
    "$100, €50, 5 triệu $, 3 tỷ đ, 200k, 1,5 tr.",
    "iPhone 15 Pro Max, Wi-Fi, USB, CEO, WHO, ATM, GDP, UNESCO, AI, VIP.",
    "A.R.G.U.S. là gì? U.S.A. đó.",
    "XIN CHÀO CÁC BẠN!",
    "Tôi nói: \"Không!\" - rồi đi... (thật đấy).",
    "2 + 2 = 4, 5 - 3 = 2, 3 x 4 = 12, -5 độ, 10 – 20 người.",
    "I read the book yesterday, and I will read it again at 7:45 p.m.",
    "Dr. Smith moved to the U.S. in 1998; it costs $12.50, about 20% off.",
    "The 1990s were great. On March 3rd, 2024 we met at 10:00.",
    "He's 6 ft tall, drives 60 mph, 1/2 cup, 3/4 done.",
    "McDonald's is on the 3rd floor, call 505-127-5223.",
    "VietTiny-TTS đọc tiếng Việt, VietTiny TTS.",
    "Anh yêu em nhiều lắm, em có biết không?",
    "Cái này bao nhiêu tiền vậy chị ơi?",
    "Mình đi ăn phở bò nhé, 50.000 đồng một tô.",
    "1900 1234 là tổng đài, 1800 2000.",
    "Tỉ lệ 3/4, 1/2, 100%, 0,5 và 3.14.",
    "Xin lỗi, tôi không hiểu. Bạn nói lại được không?",
    "ok bạn, thanks nhé, bye bye, see you later.",
    "Facebook, YouTube, Google, TikTok, Zalo, Shopee, Grab.",
    "Phòng 302, tầng 3, số 12/5 đường Lê Lợi.",
    "Ngày 2026-12-27 lúc 08:05:30.",
    "10000000 đồng, 0123456789, 123456, 1234567.",
    "abc xyz qwrt bcd",
]


def load(folder: Path):
    spec = importlib.util.spec_from_file_location("viettiny_g2p", folder / "data/vi/g2p.py")
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod, mod.G2P(folder / "web")


def line(g, text: str) -> str:
    return g.normalize(text) + " ## " + " | ".join(g(text))


def main() -> None:
    folder = Path(sys.argv[1])
    mod, g = load(folder)
    if sys.argv[2] == "--expected":
        fixed = [json.loads(l)["text"] for l in open(ROOT / "tests/bench/tts_compare/sent/vi.jsonl", encoding="utf-8")]
        rows = [{"text": s, "out": line(g, s)} for s in SAMPLES + EDGE + fixed]
        learned = {mod.plain_letters(k): v[0] for k, v in g.learned.items()}
        EXPECTED.write_text(json.dumps({"sentences": rows, "learned": learned}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print(f"写了 {len(rows)} 句（前 {len(SAMPLES)} 句整机测试也核对），生词 {len(learned)} 个")
        return
    with open(sys.argv[3], "w", encoding="utf-8") as o:
        for s in open(sys.argv[2], encoding="utf-8").read().split("\n"):
            o.write(line(g, s).replace("\n", " ") + "\n")
    if len(sys.argv) > 4:
        with open(sys.argv[4], "w", encoding="utf-8") as o:
            for k, v in g.learned.items():
                o.write(f"{mod.plain_letters(k)}\t{v[0]}\n")


if __name__ == "__main__":
    main()
