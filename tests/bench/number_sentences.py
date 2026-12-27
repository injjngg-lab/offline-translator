"""数字句模板（H1，D-008J）：number_tts.py 回听测试和 gen_number_spoken_expected.py（App 单测期望值）共用。
固定随机种子，同样的参数每次生成同样的句子。"""
import random


def number_sentences(lang, n, seed=20261227):
    rnd = random.Random(f"{seed}-{lang}")

    def price():
        return rnd.choice([rnd.randint(2, 99), rnd.randint(100, 999), rnd.randint(1000, 9999), rnd.randint(10000, 99999)])

    def hm():
        h = rnd.randint(1, 12)
        m = rnd.choice([0, 5, 10, 15, 20, 25, 30, 40, 45, 50, rnd.randint(1, 59)])
        return h, m

    def phone():
        return rnd.choice([f"0{rnd.randint(900, 999)} {rnd.randint(100, 999)} {rnd.randint(100, 999)}",
                           f"{rnd.randint(130, 199)} {rnd.randint(1000, 9999)} {rnd.randint(1000, 9999)}",
                           f"0{rnd.randint(20, 99)} {rnd.randint(1000, 9999)} {rnd.randint(1000, 9999)}"])

    def code():
        return rnd.choice([f"{rnd.choice('ABCDEFGHJKLMNPQRSTUVWXYZ')}{rnd.choice('ABCDEFGHJKLMNPQRSTUVWXYZ')}{rnd.randint(100, 999)}",
                           f"{rnd.choice('ABCDEFGH')}{rnd.randint(1, 30)}",
                           f"{rnd.randint(1, 9)}0{rnd.randint(1, 9)}"])

    def dec():
        return f"{rnd.randint(1, 99)}.{rnd.randint(1, 9)}"

    def pct():
        return rnd.choice([rnd.randint(1, 99), rnd.randint(1, 9) * 10])

    def year():
        return rnd.randint(1990, 2035)

    def md():
        return rnd.randint(1, 12), rnd.randint(1, 28)

    def cnt():
        return rnd.randint(2, 60)

    T_ = {
        "en": [
            lambda: f"That will be {price()} dollars, please.",
            lambda: "The train leaves at {}:{:02d} from platform {}.".format(*hm(), cnt() % 12 + 1),
            lambda: f"My phone number is {phone()}.",
            lambda: f"Your flight {code()} boards at gate {rnd.choice('ABCDE')}{cnt()}.",
            lambda: "Let's meet on {}/{} at {}:{:02d}.".format(*md(), *hm()),
            lambda: f"The battery is at {pct()} percent.",
            lambda: f"Her temperature is {dec()} degrees.",
            lambda: f"I was born in {year()}.",
            lambda: f"We need {cnt()} tickets for room {rnd.randint(101, 1999)}.",
            lambda: f"It costs {price()}.{rnd.randint(10, 99)} euros in total.",
            lambda: (lambda f: f"The room is on the {f}{'th' if 10 <= f % 100 <= 20 else {1: 'st', 2: 'nd', 3: 'rd'}.get(f % 10, 'th')} floor, number {rnd.randint(101, 3099)}.")(cnt() % 30 + 1),
            lambda: f"Turn left after {rnd.randint(100, 900)} meters.",
        ],
        "zh": [
            lambda: f"一共{price()}块，可以扫码。",
            lambda: "火车{}点{}发车，在{}号站台。".format(*(lambda h, m: (h, m if m else "整"))(*hm()), cnt() % 12 + 1),
            lambda: f"我的电话是{phone()}。",
            lambda: f"您的航班{code()}在{rnd.choice('ABCDE')}{cnt()}登机口登机。",
            lambda: "我们{}月{}号{}点{}见。".format(*md(), *(lambda h, m: (h, m if m else "整"))(*hm())),
            lambda: f"手机电量还剩{pct()}%。",
            lambda: f"他发烧{dec()}度。",
            lambda: f"我是{year()}年出生的。",
            lambda: f"我们要{cnt()}张票，房间号{rnd.randint(101, 1999)}。",
            lambda: f"总共{price()}.{rnd.randint(1, 9)}元。",
            lambda: f"房间在{cnt() % 30 + 1}楼，{rnd.randint(101, 3099)}号。",
            lambda: f"往前走{rnd.randint(100, 900)}米左转。",
        ],
        "ja": [
            lambda: f"全部で{price()}円です。",
            lambda: "電車は{}時{}分に{}番線から出ます。".format(*hm(), cnt() % 12 + 1),
            lambda: f"私の電話番号は{phone()}です。",
            lambda: f"{code()}便は{rnd.choice('ABCDE')}{cnt()}番ゲートから搭乗です。",
            lambda: "{}月{}日の{}時{}分に会いましょう。".format(*md(), *hm()),
            lambda: f"バッテリーは残り{pct()}%です。",
            lambda: f"熱が{dec()}度あります。",
            lambda: f"{year()}年生まれです。",
            lambda: f"チケットを{cnt()}枚お願いします。部屋は{rnd.randint(101, 1999)}号室です。",
            lambda: f"合計{price()}.{rnd.randint(1, 9)}ドルです。",
            lambda: f"部屋は{cnt() % 30 + 1}階の{rnd.randint(101, 3099)}号室です。",
            lambda: f"{rnd.randint(100, 900)}メートル先を左に曲がってください。",
        ],
        "ko": [
            lambda: f"모두 {price()}원입니다.",
            lambda: "기차는 {}시 {}분에 {}번 승강장에서 출발합니다.".format(*hm(), cnt() % 12 + 1),
            lambda: f"제 전화번호는 {phone()}입니다.",
            lambda: f"{code()}편은 {rnd.choice('ABCDE')}{cnt()}번 게이트에서 탑승합니다.",
            lambda: "{}월 {}일 {}시 {}분에 만나요.".format(*md(), *hm()),
            lambda: f"배터리가 {pct()}% 남았어요.",
            lambda: f"열이 {dec()}도예요.",
            lambda: f"저는 {year()}년생이에요.",
            lambda: f"표 {cnt()}장 주세요. 방은 {rnd.randint(101, 1999)}호예요.",
            lambda: f"합계 {price()}.{rnd.randint(1, 9)}달러입니다.",
            lambda: f"방은 {cnt() % 30 + 1}층 {rnd.randint(101, 3099)}호입니다.",
            lambda: f"{rnd.randint(100, 900)}미터 가서 왼쪽으로 도세요.",
        ],
        "vi": [
            lambda: f"Tổng cộng {price()} đồng ạ.",
            lambda: "Tàu chạy lúc {} giờ {} ở sân ga số {}.".format(*hm(), cnt() % 12 + 1),
            lambda: f"Số điện thoại của tôi là {phone()}.",
            lambda: f"Chuyến bay {code()} lên máy bay ở cửa {rnd.choice('ABCDE')}{cnt()}.",
            lambda: "Hẹn gặp ngày {}/{} lúc {} giờ {}.".format(*md()[::-1], *hm()),
            lambda: f"Pin còn {pct()} phần trăm.",
            lambda: f"Cháu sốt {dec()} độ.",
            lambda: f"Tôi sinh năm {year()}.",
            lambda: f"Cho tôi {cnt()} vé, phòng số {rnd.randint(101, 1999)}.",
            lambda: f"Hết {price()}.{rnd.randint(1, 9)} đô la.",
            lambda: f"Phòng ở tầng {cnt() % 30 + 1}, số {rnd.randint(101, 3099)}.",
            lambda: f"Đi thẳng {rnd.randint(100, 900)} mét rồi rẽ trái.",
        ],
        "lo": [
            lambda: f"ທັງໝົດ {price()} ກີບ.",
            lambda: "ລົດໄຟອອກເວລາ {}:{:02d} ທີ່ຊານຊາລາ {}.".format(*hm(), cnt() % 12 + 1),
            lambda: f"ເບີໂທຂອງຂ້ອຍແມ່ນ {phone()}.",
            lambda: f"ຖ້ຽວບິນ {code()} ຂຶ້ນເຄື່ອງທີ່ປະຕູ {rnd.choice('ABCDE')}{cnt()}.",
            lambda: "ພົບກັນວັນທີ {}/{} ເວລາ {}:{:02d}.".format(*md()[::-1], *hm()),
            lambda: f"ແບັດເຕີຣີເຫຼືອ {pct()} ເປີເຊັນ.",
            lambda: f"ລາວເປັນໄຂ້ {dec()} ອົງສາ.",
            lambda: f"ຂ້ອຍເກີດປີ {year()}.",
            lambda: f"ຂໍປີ້ {cnt()} ໃບ, ຫ້ອງເບີ {rnd.randint(101, 1999)}.",
            lambda: f"ລວມ {price()}.{rnd.randint(1, 9)} ໂດລາ.",
            lambda: f"ຫ້ອງຢູ່ຊັ້ນ {cnt() % 30 + 1}, ເບີ {rnd.randint(101, 3099)}.",
            lambda: f"ຍ່າງໄປ {rnd.randint(100, 900)} ແມັດແລ້ວລ້ຽວຊ້າຍ.",
        ],
    }
    T_["th"] = [
        lambda: f"ทั้งหมด {price()} บาทครับ",
        lambda: "รถไฟออกเวลา {}:{:02d} ที่ชานชาลา {}".format(*hm(), cnt() % 12 + 1),
        lambda: f"เบอร์โทรของฉันคือ {phone()}",
        lambda: f"เที่ยวบิน {code()} ขึ้นเครื่องที่ประตู {rnd.choice('ABCDE')}{cnt()}",
        lambda: f"แบตเหลือ {pct()} เปอร์เซ็นต์",
        lambda: f"เขามีไข้ {dec()} องศา",
        lambda: f"ฉันเกิดปี {year()}",
        lambda: f"ขอตั๋ว {cnt()} ใบ ห้อง {rnd.randint(101, 1999)}",
    ]
    ts = T_[lang]
    return [ts[i % len(ts)]() for i in range(n)]
